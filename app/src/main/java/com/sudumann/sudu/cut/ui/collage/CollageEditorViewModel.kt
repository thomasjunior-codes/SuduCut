package com.sudumann.sudu.cut.ui.collage

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.runtime.mutableStateMapOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.sudumann.sudu.cut.R
import com.sudumann.sudu.cut.SuduCutApp
import com.sudumann.sudu.cut.data.media.export.ImageOutcome
import com.sudumann.sudu.cut.data.media.photo.CollageRenderer
import com.sudumann.sudu.cut.di.AppContainer
import com.sudumann.sudu.cut.domain.collage.CollageLayouts
import com.sudumann.sudu.cut.domain.collage.CollageMath
import com.sudumann.sudu.cut.domain.editor.EditHistory
import com.sudumann.sudu.cut.domain.model.CollagePhoto
import com.sudumann.sudu.cut.domain.model.CollageProject
import com.sudumann.sudu.cut.domain.model.CollageRatio
import com.sudumann.sudu.cut.domain.model.ImageExportSettings
import com.sudumann.sudu.cut.ui.common.ImageExportState
import com.sudumann.sudu.cut.ui.editor.EditorEvent
import com.sudumann.sudu.cut.ui.editor.EditorPhase
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Owns one open collage: the undo history, the small copies of every picture that the preview
 * draws, and the export. The preview and the export both draw through [CollageRenderer], so a
 * cell shows the same part of its picture in both.
 */
@OptIn(FlowPreview::class)
class CollageEditorViewModel(
    private val container: AppContainer,
    private val projectId: String,
) : ViewModel() {

    private val repository = container.draftRepository
    private val loader = container.photoBitmapLoader

    private val _state = MutableStateFlow(CollageEditorUiState())
    val state: StateFlow<CollageEditorUiState> = _state.asStateFlow()

    private val eventChannel = Channel<EditorEvent>(Channel.BUFFERED)
    val events = eventChannel.receiveAsFlow()

    /** Preview-size pictures by [CollagePhoto.id], filled in the background. */
    val bitmaps = mutableStateMapOf<String, Bitmap>()
    private val loading = HashSet<String>()
    private var reportedMissing = false

    private var history: EditHistory<CollageProject>? = null
    private var liveBase: CollageProject? = null
    private var exportJob: Job? = null

    private val project: CollageProject? get() = history?.present

    init {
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
        val loaded = repository.getCollageProject(projectId)
        if (loaded == null || loaded.photos.size < CollageProject.MIN_PHOTOS) {
            _state.update { it.copy(phase = EditorPhase.NOT_FOUND) }
            return
        }
        history = EditHistory(loaded)
        publish(loaded)
        _state.update { it.copy(phase = EditorPhase.READY) }
    }

    private fun ensureBitmap(photo: CollagePhoto) {
        if (bitmaps.containsKey(photo.id) || !loading.add(photo.id)) return
        viewModelScope.launch {
            val decoded = withContext(Dispatchers.IO) { loader.decode(photo.uri, PREVIEW_EDGE) }
            loading.remove(photo.id)
            if (decoded != null) {
                bitmaps[photo.id] = decoded
            } else if (!reportedMissing) {
                reportedMissing = true
                send(EditorEvent.Message(R.string.collage_photos_missing))
            }
        }
    }

    // ------------------------------------------------------------------ history

    private fun publish(project: CollageProject) {
        project.photos.forEach(::ensureBitmap)
        val h = history
        _state.update {
            it.copy(
                project = project,
                canUndo = h?.canUndo == true,
                canRedo = h?.canRedo == true,
                exportSize = exportSizeOf(project),
                selectedIndex = it.selectedIndex?.takeIf { index -> index in project.photos.indices },
            )
        }
    }

    private inline fun edit(transform: (CollageProject) -> CollageProject) {
        val h = history ?: return
        val next = transform(h.present)
        if (next == h.present) return
        history = h.push(next)
        publish(next)
    }

    private inline fun applyLive(transform: (CollageProject) -> CollageProject) {
        val h = history ?: return
        if (liveBase == null) liveBase = h.present
        val next = transform(h.present)
        if (next == h.present) return
        history = h.replacePresent(next)
        publish(next)
    }

    /** Ends a drag or slider move: everything since the start becomes one undo step. */
    fun commitLive() {
        val base = liveBase ?: return
        liveBase = null
        val h = history ?: return
        val latest = h.present
        history = h.replacePresent(base).push(latest)
        publish(latest)
    }

    fun undo() {
        commitLive()
        val h = history ?: return
        if (!h.canUndo) return
        val export = h.present.export
        history = h.undo().let { it.replacePresent(it.present.copy(export = export)) }
        project?.let(::publish)
    }

    fun redo() {
        commitLive()
        val h = history ?: return
        if (!h.canRedo) return
        val export = h.present.export
        history = h.redo().let { it.replacePresent(it.present.copy(export = export)) }
        project?.let(::publish)
    }

    // ------------------------------------------------------------------ tabs and selection

    fun setTab(tab: CollageTab) {
        commitLive()
        _state.update { it.copy(tab = tab) }
    }

    /** A tap on cell [index], or on empty space (-1). */
    fun tapCell(index: Int) {
        val current = _state.value
        val selected = current.selectedIndex
        when {
            index < 0 -> _state.update { it.copy(selectedIndex = null, swapMode = false) }
            current.swapMode && selected != null && selected != index -> {
                edit { it.copy(photos = CollageMath.swapped(it.photos, selected, index)) }
                _state.update { it.copy(selectedIndex = index, swapMode = false) }
            }
            else -> _state.update { it.copy(selectedIndex = index, swapMode = false) }
        }
    }

    fun clearSelection() = _state.update { it.copy(selectedIndex = null, swapMode = false) }

    fun toggleSwapMode() = _state.update {
        if (it.selectedIndex == null) it else it.copy(swapMode = !it.swapMode)
    }

    // ------------------------------------------------------------------ cell editing

    /** Moves and zooms the picture in cell [index]; dx and dy are screen pixels in a [cellWidth] x [cellHeight] cell. */
    fun transformCellLive(index: Int, cellWidth: Float, cellHeight: Float, dx: Float, dy: Float, zoom: Float) {
        if (_state.value.selectedIndex != index) _state.update { it.copy(selectedIndex = index, swapMode = false) }
        applyLive { project ->
            val photo = project.photos.getOrNull(index) ?: return@applyLive project
            val bitmap = bitmaps[photo.id] ?: return@applyLive project
            var updated = photo
            if (zoom != 1f) updated = CollageMath.zoomed(updated, zoom)
            if (dx != 0f || dy != 0f) {
                updated = CollageMath.panned(
                    updated, cellWidth, cellHeight, bitmap.width.toFloat(), bitmap.height.toFloat(), dx, dy,
                )
            }
            project.copy(photos = project.photos.toMutableList().also { it[index] = updated })
        }
    }

    fun resetSelectedCell() {
        val index = _state.value.selectedIndex ?: return
        edit { project ->
            val photo = project.photos.getOrNull(index) ?: return@edit project
            project.copy(
                photos = project.photos.toMutableList().also {
                    it[index] = photo.copy(zoom = 1f, panX = 0f, panY = 0f)
                },
            )
        }
    }

    /** Swaps the selected cell's picture for [uri]. */
    fun replaceSelected(uri: String) {
        val index = _state.value.selectedIndex ?: return
        viewModelScope.launch {
            val info = container.mediaImporter.probe(uri)
            if (info == null || info.isVideo) {
                send(EditorEvent.Message(R.string.collage_replace_failed))
                return@launch
            }
            edit { project ->
                if (index !in project.photos.indices) return@edit project
                project.copy(
                    photos = project.photos.toMutableList().also {
                        it[index] = CollagePhoto(id = UUID.randomUUID().toString(), uri = uri)
                    },
                )
            }
        }
    }

    // ------------------------------------------------------------------ look

    fun setLayout(id: String) = edit { it.copy(layoutId = id) }

    fun setRatio(ratio: CollageRatio) = edit { it.copy(ratio = ratio) }

    fun setBorderLive(value: Float) = applyLive { it.copy(border = value.coerceIn(0f, CollageProject.MAX_BORDER)) }

    fun setSpacingLive(value: Float) = applyLive { it.copy(spacing = value.coerceIn(0f, CollageProject.MAX_SPACING)) }

    fun setCornerRadiusLive(value: Float) =
        applyLive { it.copy(cornerRadius = value.coerceIn(0f, CollageProject.MAX_CORNER_RADIUS)) }

    fun setBackground(colorArgb: Long) = edit { it.copy(backgroundArgb = colorArgb) }

    // ------------------------------------------------------------------ export

    fun openExport() {
        commitLive()
        _state.update {
            it.copy(
                showExportSheet = true,
                export = if (it.export is ImageExportState.Running) it.export else ImageExportState.Idle,
            )
        }
    }

    /** Closes the export sheet. Ignored while a save is running; cancel it first. */
    fun dismissExport() {
        if (_state.value.export is ImageExportState.Running) return
        _state.update { it.copy(showExportSheet = false, export = ImageExportState.Idle) }
    }

    fun setExportSettings(settings: ImageExportSettings) {
        val h = history ?: return
        val edge = settings.maxEdgePx.takeIf { it > 0 } ?: DEFAULT_EXPORT_EDGE
        val next = h.present.copy(export = settings.copy(maxEdgePx = edge, quality = settings.quality.coerceIn(1, 100)))
        history = h.replacePresent(next)
        publish(next)
    }

    fun onStoragePermissionDenied() = send(EditorEvent.Message(R.string.export_msg_permission))

    fun startExport() {
        val snapshot = project ?: return
        if (exportJob?.isActive == true) return
        saveNow()
        _state.update { it.copy(showExportSheet = true, export = ImageExportState.Running) }
        exportJob = viewModelScope.launch {
            try {
                val outcome = renderAndSave(snapshot)
                _state.update { it.copy(export = outcome) }
            } catch (cancelled: CancellationException) {
                _state.update { it.copy(export = ImageExportState.Idle) }
                throw cancelled
            }
        }
    }

    private suspend fun renderAndSave(snapshot: CollageProject): ImageExportState {
        val edge = snapshot.export.maxEdgePx.takeIf { it > 0 } ?: DEFAULT_EXPORT_EDGE
        val size = CollageMath.canvasSize(snapshot.ratio, edge)
        val canvasBitmap = try {
            withContext(Dispatchers.Default) {
                val bitmap = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
                CollageRenderer().draw(
                    canvas = Canvas(bitmap),
                    width = size.width.toFloat(),
                    height = size.height.toFloat(),
                    project = snapshot,
                    // One picture at a time, at the size its cell needs, freed right after it is drawn.
                    bitmapFor = { photo ->
                        val wanted = (max(size.width, size.height) * max(1f, photo.zoom)).roundToInt()
                        loader.decode(photo.uri, wanted.coerceIn(256, MAX_SOURCE_EDGE))
                    },
                    release = { _, picture -> picture.recycle() },
                )
                bitmap
            }
        } catch (error: OutOfMemoryError) {
            return ImageExportState.Failed("Not enough memory for this size. Try a smaller size.")
        }

        try {
            return when (val outcome = container.imageExporter.export(canvasBitmap, snapshot.export)) {
                is ImageOutcome.Success -> ImageExportState.Done(
                    uri = outcome.media.uri.toString(),
                    fileName = outcome.media.displayName,
                    sizeBytes = outcome.media.sizeBytes,
                    width = outcome.width,
                    height = outcome.height,
                    shrunk = outcome.scale < 0.999f,
                    fitsLimit = outcome.fitsLimit,
                    limitKb = snapshot.export.maxSizeKb,
                    mimeType = snapshot.export.format.mimeType,
                )
                is ImageOutcome.Failure -> ImageExportState.Failed(outcome.message)
            }
        } finally {
            canvasBitmap.recycle()
        }
    }

    fun cancelExport() {
        exportJob?.cancel()
    }

    private fun exportSizeOf(project: CollageProject): Pair<Int, Int> {
        val edge = project.export.maxEdgePx.takeIf { it > 0 } ?: DEFAULT_EXPORT_EDGE
        val size = CollageMath.canvasSize(project.ratio, edge)
        return Pair(size.width, size.height)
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

    private suspend fun saveProject(project: CollageProject) {
        runCatching { repository.saveCollageProject(project.copy(updatedAt = System.currentTimeMillis())) }
    }

    private fun send(event: EditorEvent) {
        eventChannel.trySend(event)
    }

    override fun onCleared() {
        project?.let { latest ->
            // The ViewModel scope is already cancelled here; the app scope finishes the save.
            container.applicationScope.launch {
                runCatching { repository.saveCollageProject(latest.copy(updatedAt = System.currentTimeMillis())) }
            }
        }
        super.onCleared()
    }

    /** The layouts that fit this collage's picture count, for the Layout tab. */
    fun layouts() = project?.let { CollageLayouts.forCount(it.photos.size) }.orEmpty()

    companion object {
        private const val AUTOSAVE_DELAY_MS = 800L
        private const val PREVIEW_EDGE = 1280
        private const val DEFAULT_EXPORT_EDGE = 3072
        private const val MAX_SOURCE_EDGE = 4096

        fun factory(projectId: String): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val application = this[APPLICATION_KEY] as SuduCutApp
                CollageEditorViewModel(application.container, projectId)
            }
        }
    }
}
