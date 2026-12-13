package com.sudumann.sudu.cut.ui.editor

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.runtime.mutableStateMapOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.media3.common.util.UnstableApi
import com.sudumann.sudu.cut.R
import com.sudumann.sudu.cut.SuduCutApp
import com.sudumann.sudu.cut.data.media.FilmstripGenerator
import com.sudumann.sudu.cut.data.media.export.ExportOutcome
import com.sudumann.sudu.cut.data.media.player.PreviewPlayer
import com.sudumann.sudu.cut.di.AppContainer
import com.sudumann.sudu.cut.domain.editor.EditHistory
import com.sudumann.sudu.cut.domain.editor.EditOps
import com.sudumann.sudu.cut.domain.editor.TimelineMath
import com.sudumann.sudu.cut.domain.model.AspectRatio
import com.sudumann.sudu.cut.domain.model.AudioClip
import com.sudumann.sudu.cut.domain.model.BackgroundStyle
import com.sudumann.sudu.cut.domain.model.ExportResolution
import com.sudumann.sudu.cut.domain.model.OverlayItem
import com.sudumann.sudu.cut.domain.model.OverlayType
import com.sudumann.sudu.cut.domain.model.VideoProject
import com.sudumann.sudu.cut.domain.usecase.toClip
import com.sudumann.sudu.cut.ui.editor.timeline.FilmstripStore
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Owns everything about one open project: the undo history, the playhead, selection, the
 * preview player and the caches the timeline draws from.
 *
 * All state changes happen on the main thread. Edits go through [edit] (one undo step) or
 * through the live helpers ([beginLive] / [applyLive] / [commitLive]) for drags and sliders,
 * which fold many small changes into one undo step.
 */
@OptIn(FlowPreview::class, UnstableApi::class)
class EditorViewModel(
    application: Application,
    private val container: AppContainer,
    private val projectId: String,
) : ViewModel() {

    private val repository = container.draftRepository
    private val importer = container.mediaImporter

    val player = PreviewPlayer(application)
    private val filmstripGenerator = FilmstripGenerator(application)
    val filmstrip = FilmstripStore(filmstripGenerator)

    /** Decoded PIP photos and music waveforms, filled in the background for the UI to draw. */
    val pipBitmaps = mutableStateMapOf<String, Bitmap>()
    val waveforms = mutableStateMapOf<String, FloatArray>()
    private val pendingPip = HashSet<String>()
    private val pendingWaveforms = HashSet<String>()

    private val _state = MutableStateFlow(EditorUiState())
    val state: StateFlow<EditorUiState> = _state.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val eventChannel = Channel<EditorEvent>(Channel.BUFFERED)
    val events = eventChannel.receiveAsFlow()

    private var history: EditHistory<VideoProject>? = null
    private var liveBase: VideoProject? = null
    private var tickerJob: Job? = null
    private var exportJob: Job? = null

    private val project: VideoProject? get() = history?.present
    private val durationMs: Long get() = project?.durationMs ?: 0L

    init {
        player.listener = object : PreviewPlayer.Listener {
            override fun onPlayingChanged(isPlaying: Boolean) {
                _state.update { it.copy(isPlaying = isPlaying) }
                if (isPlaying) startTicker() else stopTicker()
            }

            override fun onEnded() {
                _positionMs.value = durationMs
                _state.update { it.copy(isPlaying = false) }
                stopTicker()
            }

            override fun onError(message: String) {
                send(EditorEvent.Message(R.string.editor_msg_playback_error, message))
            }
        }
        viewModelScope.launch { load() }
        viewModelScope.launch {
            _state.map { it.project }
                .filterNotNull()
                .distinctUntilChanged()
                .drop(1)
                .debounce(AUTOSAVE_DELAY_MS)
                .collect { saveProject(it) }
        }
    }

    // ------------------------------------------------------------------ loading

    private suspend fun load() {
        val loaded = repository.getVideoProject(projectId)
        if (loaded == null || loaded.tracks.video.isEmpty()) {
            _state.update { it.copy(phase = EditorPhase.NOT_FOUND) }
            return
        }
        history = EditHistory(loaded)
        publish(loaded)
        _state.update { it.copy(phase = EditorPhase.READY) }
        player.setClips(loaded.tracks.video, 0L)
        loaded.tracks.audio.forEach { ensureWaveform(it.uri) }
        loaded.overlays.filter { it.type == OverlayType.PIP }.forEach { ensurePip(it.content) }
        backfillClipMetadata(loaded)
    }

    /** Drafts made before clips carried their file length and size get them filled in here. */
    private suspend fun backfillClipMetadata(loaded: VideoProject) {
        val needs = loaded.tracks.video.filter { it.totalDurationMs <= 0L || it.widthPx <= 0 }
        if (needs.isEmpty()) return
        val probed = needs.mapNotNull { clip -> importer.probe(clip.uri)?.let { clip.id to it } }.toMap()
        if (probed.isEmpty()) return
        val current = history?.present ?: return
        val updated = current.copy(
            tracks = current.tracks.copy(
                video = current.tracks.video.map { clip ->
                    val info = probed[clip.id] ?: return@map clip
                    clip.copy(
                        totalDurationMs = maxOf(info.durationMs, clip.sourceEndMs),
                        widthPx = info.width,
                        heightPx = info.height,
                    )
                },
            ),
        )
        history = history?.replacePresent(updated)
        publish(updated)
    }

    // ------------------------------------------------------------------ state plumbing

    private fun send(event: EditorEvent) {
        eventChannel.trySend(event)
    }

    private fun publish(project: VideoProject) {
        val h = history
        _state.update {
            it.copy(
                project = project,
                canUndo = h?.canUndo == true,
                canRedo = h?.canRedo == true,
            )
        }
    }

    /** Pushes a finished edit onto the undo stack and brings the player in line with it. */
    private inline fun edit(transform: (VideoProject) -> VideoProject) {
        val h = history ?: return
        val current = h.present
        val next = transform(current)
        if (next === current || next == current) return
        history = h.push(next)
        afterProjectChanged(next, updatePlayer = true)
    }

    private fun afterProjectChanged(project: VideoProject, updatePlayer: Boolean) {
        publish(project)
        validateSelection(project)
        if (updatePlayer) {
            val position = _positionMs.value.coerceIn(0L, project.durationMs)
            _positionMs.value = position
            player.setClips(project.tracks.video, position)
            player.syncMusic(project.tracks.audio, position, _state.value.isPlaying, forceSeek = true)
        }
    }

    private fun validateSelection(project: VideoProject) {
        val selection = _state.value.selection
        val stillThere = when (selection) {
            Selection.None -> true
            is Selection.Clip -> project.tracks.video.any { it.id == selection.id }
            is Selection.Overlay -> project.overlays.any { it.id == selection.id }
            is Selection.Audio -> project.tracks.audio.any { it.id == selection.id }
        }
        if (!stillThere) _state.update { it.copy(selection = Selection.None) }
    }

    // Live edits (sliders, drags): many changes, one undo step.

    private fun beginLive() {
        if (liveBase == null) liveBase = history?.present
    }

    private inline fun applyLive(updatePlayer: Boolean = true, transform: (VideoProject) -> VideoProject) {
        val h = history ?: return
        beginLive()
        val next = transform(h.present)
        if (next === h.present) return
        history = h.replacePresent(next)
        afterProjectChanged(next, updatePlayer = updatePlayer)
    }

    fun commitLive() {
        val base = liveBase ?: return
        liveBase = null
        val h = history ?: return
        val latest = h.present
        history = h.replacePresent(base).push(latest)
        afterProjectChanged(latest, updatePlayer = true)
    }

    // ------------------------------------------------------------------ playback

    fun togglePlayback() {
        if (_state.value.isPlaying) pause() else play()
    }

    fun play() {
        player.play()
    }

    fun pause() {
        player.pause()
        project?.let { player.syncMusic(it.tracks.audio, _positionMs.value, false) }
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = viewModelScope.launch {
            while (isActive) {
                val current = project ?: break
                val position = player.currentTimelineMs().coerceIn(0L, current.durationMs)
                _positionMs.value = position
                player.syncMusic(current.tracks.audio, position, playing = true)
                delay(TICK_MS)
            }
        }
    }

    private fun stopTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }

    /** Moves the playhead (and the picture) to [timelineMs]. */
    fun seekTo(timelineMs: Long) {
        val position = timelineMs.coerceIn(0L, durationMs)
        _positionMs.value = position
        player.seekToTimeline(position)
        project?.let { player.syncMusic(it.tracks.audio, position, _state.value.isPlaying, forceSeek = true) }
    }

    fun scrubBy(deltaMs: Long) = seekTo(_positionMs.value + deltaMs)

    fun toggleFullscreen() = _state.update { it.copy(isFullscreen = !it.isFullscreen) }

    // ------------------------------------------------------------------ selection and tools

    fun selectClip(id: String) = _state.update { it.copy(selection = Selection.Clip(id)) }

    fun selectOverlay(id: String) {
        val type = project?.overlays?.firstOrNull { it.id == id }?.type
        val tool = when (type) {
            OverlayType.TEXT -> EditorTool.TEXT
            OverlayType.STICKER -> EditorTool.STICKER
            OverlayType.PIP -> EditorTool.PIP
            null -> null
        }
        _state.update { it.copy(selection = Selection.Overlay(id), activeTool = tool ?: it.activeTool) }
    }

    fun selectAudio(id: String) =
        _state.update { it.copy(selection = Selection.Audio(id), activeTool = EditorTool.MUSIC) }

    fun clearSelection() = _state.update { it.copy(selection = Selection.None) }

    fun onToolClicked(tool: EditorTool) {
        when (tool) {
            EditorTool.SPLIT -> splitAtPlayhead()
            EditorTool.DELETE -> deleteSelection()
            else -> _state.update { it.copy(activeTool = if (it.activeTool == tool) null else tool) }
        }
    }

    fun closePanel() = _state.update { it.copy(activeTool = null) }

    /** The clip a clip-level tool acts on: the selected one, else the one under the playhead. */
    fun targetClipId(): String? {
        val current = project ?: return null
        (state.value.selection as? Selection.Clip)?.let { selected ->
            if (current.tracks.video.any { it.id == selected.id }) return selected.id
        }
        return TimelineMath.locate(current.tracks.video, _positionMs.value)?.clip?.id
    }

    // ------------------------------------------------------------------ undo / redo

    fun undo() {
        val h = history ?: return
        if (!h.canUndo) return
        liveBase = null
        history = h.undo()
        afterProjectChanged(history!!.present, updatePlayer = true)
    }

    fun redo() {
        val h = history ?: return
        if (!h.canRedo) return
        liveBase = null
        history = h.redo()
        afterProjectChanged(history!!.present, updatePlayer = true)
    }

    // ------------------------------------------------------------------ video track edits

    fun splitAtPlayhead() {
        val before = project ?: return
        edit { EditOps.split(it, _positionMs.value) { UUID.randomUUID().toString() } }
        if (project === before || project == before) send(EditorEvent.Message(R.string.editor_msg_split_too_short))
    }

    fun deleteSelection() {
        when (val selection = _state.value.selection) {
            is Selection.Clip -> {
                val before = project
                edit { EditOps.deleteClip(it, selection.id) }
                if (project == before) send(EditorEvent.Message(R.string.editor_msg_last_clip))
            }
            is Selection.Overlay -> edit { EditOps.removeOverlay(it, selection.id) }
            is Selection.Audio -> edit { EditOps.removeAudio(it, selection.id) }
            Selection.None -> send(EditorEvent.Message(R.string.editor_msg_nothing_selected))
        }
    }

    fun duplicateSelectedClip() {
        val id = targetClipId() ?: return
        edit { EditOps.duplicateClip(it, id) { UUID.randomUUID().toString() } }
    }

    fun setSpeedLive(speed: Float) {
        val id = targetClipId() ?: return
        applyLive { EditOps.setSpeed(it, id, speed) }
    }

    fun setVolumeLive(volume: Float) {
        val id = targetClipId() ?: return
        applyLive { EditOps.setVolume(it, id, volume) }
    }

    fun rotateClip() {
        val id = targetClipId() ?: return
        edit { EditOps.rotateClip(it, id) }
    }

    fun flipClipHorizontal() {
        val id = targetClipId() ?: return
        edit { EditOps.flipHorizontal(it, id) }
    }

    fun flipClipVertical() {
        val id = targetClipId() ?: return
        edit { EditOps.flipVertical(it, id) }
    }

    fun setFilter(filterId: String?, applyToAll: Boolean) {
        val id = targetClipId() ?: return
        edit { if (applyToAll) EditOps.setFilterForAll(it, filterId) else EditOps.setFilter(it, id, filterId) }
    }

    /** Sets the trim range of the target clip from the Pre-cut panel. */
    fun setTrimLive(startMs: Long, endMs: Long) {
        val id = targetClipId() ?: return
        applyLive(updatePlayer = false) { EditOps.trim(it, id, startMs, endMs) }
    }

    // On-timeline trim handles. The head handle also slides the view so it follows the finger.
    private var trimBase: com.sudumann.sudu.cut.domain.model.VideoClip? = null
    private var trimAccumulatedMs = 0.0
    private var trimPositionBase = 0L

    fun onTrimStart(clipId: String) {
        trimBase = project?.tracks?.video?.firstOrNull { it.id == clipId }
        trimAccumulatedMs = 0.0
        trimPositionBase = _positionMs.value
        selectClip(clipId)
        beginLive()
    }

    fun onTrimDrag(isStart: Boolean, deltaTimelineMs: Float) {
        val base = trimBase ?: return
        trimAccumulatedMs += deltaTimelineMs
        val sourceDelta = (trimAccumulatedMs * base.speed).toLong()
        applyLive(updatePlayer = false) {
            if (isStart) EditOps.trim(it, base.id, base.sourceStartMs + sourceDelta, base.sourceEndMs)
            else EditOps.trim(it, base.id, base.sourceStartMs, base.sourceEndMs + sourceDelta)
        }
        if (isStart) {
            // Whatever the clamps allowed, the head really moved by this much on the timeline.
            val after = project?.tracks?.video?.firstOrNull { it.id == base.id } ?: return
            val movedMs = (after.sourceStartMs - base.sourceStartMs) / base.speed
            _positionMs.value = trimPositionBase - movedMs.toLong()
        }
    }

    fun onTrimEnd() {
        trimBase = null
        val clamped = _positionMs.value.coerceIn(0L, durationMs)
        _positionMs.value = clamped
        commitLive()
    }

    // ------------------------------------------------------------------ appending media

    fun appendVideos(uris: List<String>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _state.update { it.copy(isImporting = true) }
            val clips = uris.mapNotNull { importer.probe(it) }
                .filter { it.isVideo && it.durationMs > 0L }
                .map { it.toClip(UUID.randomUUID().toString()) }
            _state.update { it.copy(isImporting = false) }
            if (clips.isEmpty()) {
                send(EditorEvent.Message(R.string.editor_msg_import_failed))
            } else {
                edit { EditOps.appendClips(it, clips) }
            }
        }
    }

    // ------------------------------------------------------------------ canvas

    fun setAspectRatio(ratio: AspectRatio) = edit { if (it.aspectRatio == ratio) it else it.copy(aspectRatio = ratio) }

    fun setBackground(style: BackgroundStyle) = edit { if (it.backgroundStyle == style) it else it.copy(backgroundStyle = style) }

    fun setBlurIntensityLive(intensity: Float) =
        applyLive(updatePlayer = false) { it.copy(backgroundStyle = BackgroundStyle.Blur(intensity)) }

    // ------------------------------------------------------------------ overlays

    fun addText(text: String, colorArgb: Long) {
        val current = project ?: return
        val (start, end) = EditOps.defaultOverlayRange(current.durationMs, _positionMs.value)
        val item = OverlayItem(
            id = UUID.randomUUID().toString(),
            type = OverlayType.TEXT,
            content = text,
            startTimeMs = start,
            endTimeMs = end,
            colorArgb = colorArgb,
        )
        edit { EditOps.upsertOverlay(it, item) }
        _state.update { it.copy(selection = Selection.Overlay(item.id)) }
    }

    fun addSticker(emoji: String) {
        val current = project ?: return
        val (start, end) = EditOps.defaultOverlayRange(current.durationMs, _positionMs.value)
        val item = OverlayItem(
            id = UUID.randomUUID().toString(),
            type = OverlayType.STICKER,
            content = emoji,
            startTimeMs = start,
            endTimeMs = end,
        )
        edit { EditOps.upsertOverlay(it, item) }
        _state.update { it.copy(selection = Selection.Overlay(item.id)) }
    }

    fun addPipPhoto(uri: String) {
        val current = project ?: return
        viewModelScope.launch {
            importer.probe(uri)?.takeIf { !it.isVideo } ?: run {
                send(EditorEvent.Message(R.string.editor_msg_import_failed))
                return@launch
            }
            ensurePip(uri)
            val (start, end) = EditOps.defaultOverlayRange(current.durationMs, _positionMs.value)
            val item = OverlayItem(
                id = UUID.randomUUID().toString(),
                type = OverlayType.PIP,
                content = uri,
                startTimeMs = start,
                endTimeMs = end,
                xPercent = 72f,
                yPercent = 24f,
                scale = 0.8f,
            )
            edit { EditOps.upsertOverlay(it, item) }
            _state.update { it.copy(selection = Selection.Overlay(item.id)) }
        }
    }

    fun updateText(overlayId: String, text: String, colorArgb: Long) = edit { project ->
        val item = project.overlays.firstOrNull { it.id == overlayId } ?: return@edit project
        EditOps.upsertOverlay(project, item.copy(content = text, colorArgb = colorArgb))
    }

    /** Called continuously while the user drags/pinches/rotates the selected overlay on the canvas. */
    fun transformOverlayLive(overlayId: String, dxPercent: Float, dyPercent: Float, zoom: Float, rotationDeg: Float) {
        applyLive(updatePlayer = false) { project ->
            val item = project.overlays.firstOrNull { it.id == overlayId } ?: return@applyLive project
            EditOps.upsertOverlay(
                project,
                item.copy(
                    xPercent = (item.xPercent + dxPercent).coerceIn(0f, 100f),
                    yPercent = (item.yPercent + dyPercent).coerceIn(0f, 100f),
                    scale = (item.scale * zoom).coerceIn(OVERLAY_MIN_SCALE, OVERLAY_MAX_SCALE),
                    rotation = item.rotation + rotationDeg,
                ),
            )
        }
    }

    fun setOverlayRangeLive(overlayId: String, startMs: Long, endMs: Long) =
        applyLive(updatePlayer = false) { EditOps.setOverlayRange(it, overlayId, startMs, endMs) }

    fun setOverlayScaleLive(overlayId: String, scale: Float) = applyLive(updatePlayer = false) { project ->
        val item = project.overlays.firstOrNull { it.id == overlayId } ?: return@applyLive project
        EditOps.upsertOverlay(project, item.copy(scale = scale.coerceIn(OVERLAY_MIN_SCALE, OVERLAY_MAX_SCALE)))
    }

    fun duplicateOverlay(overlayId: String) = edit { project ->
        val item = project.overlays.firstOrNull { it.id == overlayId } ?: return@edit project
        val copy = item.copy(
            id = UUID.randomUUID().toString(),
            xPercent = (item.xPercent + 6f).coerceAtMost(100f),
            yPercent = (item.yPercent + 6f).coerceAtMost(100f),
        )
        EditOps.upsertOverlay(project, copy)
    }

    // ------------------------------------------------------------------ audio

    fun addMusic(uri: String) {
        viewModelScope.launch {
            val info = importer.probeAudio(uri)
            if (info == null) {
                send(EditorEvent.Message(R.string.editor_msg_audio_failed))
                return@launch
            }
            val current = project ?: return@launch
            val start = _positionMs.value.coerceIn(0L, current.durationMs)
            val room = (current.durationMs - start).coerceAtLeast(1_000L)
            val clip = AudioClip(
                id = UUID.randomUUID().toString(),
                uri = uri,
                startTimeOnTimelineMs = start,
                trimStartMs = 0L,
                trimEndMs = minOf(info.durationMs, room),
                title = info.name,
                totalDurationMs = info.durationMs,
            )
            ensureWaveform(uri)
            edit { EditOps.upsertAudio(it, clip) }
            _state.update { it.copy(selection = Selection.Audio(clip.id)) }
        }
    }

    fun setAudioVolumeLive(audioId: String, volume: Float) = applyLive { project ->
        val clip = project.tracks.audio.firstOrNull { it.id == audioId } ?: return@applyLive project
        EditOps.upsertAudio(project, clip.copy(volume = volume.coerceIn(0f, 1f)))
    }

    fun setAudioFadesLive(audioId: String, fadeInMs: Long, fadeOutMs: Long) = applyLive { project ->
        val clip = project.tracks.audio.firstOrNull { it.id == audioId } ?: return@applyLive project
        val limit = clip.durationMs / 2
        EditOps.upsertAudio(project, clip.copy(fadeInMs = fadeInMs.coerceIn(0L, limit), fadeOutMs = fadeOutMs.coerceIn(0L, limit)))
    }

    fun moveAudioLive(audioId: String, startOnTimelineMs: Long) =
        applyLive { EditOps.moveAudio(it, audioId, startOnTimelineMs) }

    fun trimAudioLive(audioId: String, trimStartMs: Long, trimEndMs: Long) =
        applyLive { EditOps.trimAudio(it, audioId, trimStartMs, trimEndMs) }

    // ------------------------------------------------------------------ export settings

    fun openExport() {
        val current = project ?: return
        if (current.tracks.video.isEmpty()) return
        pause()
        _state.update {
            it.copy(
                showExportSheet = true,
                export = if (it.export is ExportState.Running) it.export else ExportState.Idle,
            )
        }
    }

    /** Closes the export sheet. Ignored while a render is running; cancel it first. */
    fun dismissExport() {
        if (_state.value.export is ExportState.Running) return
        _state.update { it.copy(showExportSheet = false, export = ExportState.Idle) }
    }

    fun onStoragePermissionDenied() = send(EditorEvent.Message(R.string.export_msg_permission))

    fun startExport() {
        val snapshot = project ?: return
        if (exportJob?.isActive == true) return
        pause()
        saveNow()
        _state.update { it.copy(showExportSheet = true, export = ExportState.Running(0)) }
        exportJob = viewModelScope.launch {
            try {
                // The export draws photos at the full output size, so decode them a bit larger
                // than the preview needs.
                val photos = withContext(Dispatchers.IO) {
                    snapshot.overlays
                        .filter { it.type == OverlayType.PIP }
                        .map { it.content }
                        .distinct()
                        .mapNotNull { uri ->
                            container.pipBitmapLoader.decode(uri, EXPORT_PHOTO_MAX_EDGE)?.let { uri to it }
                        }
                        .toMap()
                }
                val outcome = container.videoExporter.export(snapshot, photos) { percent ->
                    _state.update { current ->
                        if (current.export is ExportState.Running) {
                            current.copy(export = ExportState.Running(percent))
                        } else {
                            current
                        }
                    }
                }
                _state.update {
                    it.copy(
                        export = when (outcome) {
                            is ExportOutcome.Success -> ExportState.Done(
                                uri = outcome.media.uri.toString(),
                                sizeBytes = outcome.media.sizeBytes,
                                fileName = outcome.media.displayName,
                            )
                            is ExportOutcome.Failure -> ExportState.Failed(outcome.message)
                        },
                    )
                }
            } catch (cancelled: CancellationException) {
                _state.update { it.copy(export = ExportState.Idle) }
                throw cancelled
            }
        }
    }

    fun cancelExport() {
        exportJob?.cancel()
    }

    fun setExportResolution(resolution: ExportResolution) = edit { project ->
        project.copy(exportSettings = project.exportSettings.copy(resolution = resolution))
    }

    fun setExportFps(fps: Int) = edit { project ->
        project.copy(exportSettings = project.exportSettings.copy(fps = fps))
    }

    fun setExportMaxSizeMb(megabytes: Int) = edit { project ->
        project.copy(exportSettings = project.exportSettings.copy(maxSizeMb = megabytes.coerceAtLeast(0)))
    }

    // ------------------------------------------------------------------ caches

    private fun ensurePip(uri: String) {
        if (pipBitmaps.containsKey(uri) || !pendingPip.add(uri)) return
        viewModelScope.launch {
            val bitmap = withContext(Dispatchers.IO) { container.pipBitmapLoader.decode(uri) }
            if (bitmap != null) pipBitmaps[uri] = bitmap
            pendingPip.remove(uri)
        }
    }

    private fun ensureWaveform(uri: String) {
        if (waveforms.containsKey(uri) || !pendingWaveforms.add(uri)) return
        viewModelScope.launch {
            container.waveformExtractor.peaks(uri)?.let { waveforms[uri] = it }
            pendingWaveforms.remove(uri)
        }
    }

    // ------------------------------------------------------------------ saving

    fun saveNow() {
        val current = project ?: return
        viewModelScope.launch { saveProject(current) }
    }

    fun saveAndNotify() {
        saveNow()
        send(EditorEvent.Message(R.string.editor_msg_saved))
    }

    private suspend fun saveProject(project: VideoProject) {
        runCatching { repository.saveVideoProject(project.copy(updatedAt = System.currentTimeMillis())) }
    }

    override fun onCleared() {
        stopTicker()
        project?.let { latest ->
            // The ViewModel scope is already cancelled here; the app scope finishes the save.
            container.applicationScope.launch {
                runCatching { repository.saveVideoProject(latest.copy(updatedAt = System.currentTimeMillis())) }
            }
        }
        player.release()
        filmstrip.close(container.applicationScope)
        super.onCleared()
    }

    companion object {
        private const val TICK_MS = 16L
        private const val AUTOSAVE_DELAY_MS = 800L
        private const val OVERLAY_MIN_SCALE = 0.2f
        private const val OVERLAY_MAX_SCALE = 6f
        private const val EXPORT_PHOTO_MAX_EDGE = 2048

        fun factory(projectId: String): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val application = this[APPLICATION_KEY] as SuduCutApp
                EditorViewModel(application, application.container, projectId)
            }
        }
    }
}
