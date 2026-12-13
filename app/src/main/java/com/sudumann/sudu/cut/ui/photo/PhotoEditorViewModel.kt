package com.sudumann.sudu.cut.ui.photo

import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.sudumann.sudu.cut.R
import com.sudumann.sudu.cut.SuduCutApp
import com.sudumann.sudu.cut.data.media.export.ImageOutcome
import com.sudumann.sudu.cut.data.media.photo.PhotoRenderer
import com.sudumann.sudu.cut.di.AppContainer
import com.sudumann.sudu.cut.domain.editor.EditHistory
import com.sudumann.sudu.cut.domain.model.CropRatio
import com.sudumann.sudu.cut.domain.model.CropState
import com.sudumann.sudu.cut.domain.model.FrameStyle
import com.sudumann.sudu.cut.domain.model.ImageExportSettings
import com.sudumann.sudu.cut.domain.model.OverlayItem
import com.sudumann.sudu.cut.domain.model.OverlayType
import com.sudumann.sudu.cut.domain.model.PhotoAdjust
import com.sudumann.sudu.cut.domain.model.PhotoEffect
import com.sudumann.sudu.cut.domain.model.PhotoProject
import com.sudumann.sudu.cut.domain.photo.CropMath
import com.sudumann.sudu.cut.domain.photo.FrameMath
import com.sudumann.sudu.cut.ui.common.ImageExportState
import com.sudumann.sudu.cut.ui.editor.EditorEvent
import com.sudumann.sudu.cut.ui.editor.EditorPhase
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Owns one open photo: the undo history, the decoded preview copy and the rendered preview.
 *
 * Edits go through [edit] (one undo step) or the live helpers ([applyLive] / [commitLive]) for
 * sliders and gestures, which fold many small changes into one undo step. Whenever something
 * that changes the picture itself is edited, the preview is re-rendered in the background; a
 * newer edit cancels an older render that has not finished.
 */
@OptIn(FlowPreview::class)
class PhotoEditorViewModel(
    private val container: AppContainer,
    private val projectId: String,
) : ViewModel() {

    private val repository = container.draftRepository
    private val loader = container.photoBitmapLoader

    private val _state = MutableStateFlow(PhotoEditorUiState())
    val state: StateFlow<PhotoEditorUiState> = _state.asStateFlow()

    private val eventChannel = Channel<EditorEvent>(Channel.BUFFERED)
    val events = eventChannel.receiveAsFlow()

    /** The cropped, coloured and framed picture, without text and stickers. */
    var previewBitmap by mutableStateOf<Bitmap?>(null)
        private set

    /** The picture turned and flipped but not cropped, which the Crop tab draws. */
    var orientedBitmap by mutableStateOf<Bitmap?>(null)
        private set

    /** A small square piece of the picture, for the filter swatches. */
    var thumbnail by mutableStateOf<Bitmap?>(null)
        private set

    private var history: EditHistory<PhotoProject>? = null
    private var liveBase: PhotoProject? = null
    private var source: Bitmap? = null
    private var fullSize: Pair<Int, Int>? = null
    private var exportJob: Job? = null

    private val project: PhotoProject? get() = history?.present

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
        val loaded = repository.getPhotoProject(projectId)
        if (loaded == null) {
            _state.update { it.copy(phase = EditorPhase.NOT_FOUND) }
            return
        }
        val decoded = withContext(Dispatchers.IO) { loader.decode(loaded.sourceUri, PREVIEW_SOURCE_EDGE) }
        if (decoded == null) {
            _state.update { it.copy(phase = EditorPhase.NOT_FOUND) }
            send(EditorEvent.Message(R.string.photo_source_missing))
            return
        }
        source = decoded
        fullSize = withContext(Dispatchers.IO) { loader.uprightSize(loaded.sourceUri, FULL_SOURCE_EDGE) }
            ?: Pair(decoded.width, decoded.height)
        thumbnail = withContext(Dispatchers.Default) { squareThumbnail(decoded) }
        history = EditHistory(loaded)
        startRenderPipelines()
        publish(loaded)
        _state.update {
            it.copy(
                phase = EditorPhase.READY,
                sourceWidth = decoded.width,
                sourceHeight = decoded.height,
            )
        }
    }

    private fun startRenderPipelines() {
        viewModelScope.launch {
            _state.map { it.project }
                .filterNotNull()
                .distinctUntilChangedBy { it.renderKey() }
                .collectLatest { project ->
                    val picture = source ?: return@collectLatest
                    previewBitmap = withContext(Dispatchers.Default) {
                        PhotoRenderer().render(picture, project, PREVIEW_EDGE, withOverlays = false)
                    }
                }
        }
        viewModelScope.launch {
            _state.map { it.project?.crop }
                .filterNotNull()
                .distinctUntilChangedBy { Triple(it.rotation, it.flipH, it.flipV) }
                .collectLatest { crop ->
                    val picture = source ?: return@collectLatest
                    orientedBitmap = withContext(Dispatchers.Default) { oriented(picture, crop) }
                }
        }
    }

    // ------------------------------------------------------------------ history

    private fun publish(project: PhotoProject) {
        val h = history
        _state.update {
            it.copy(
                project = project,
                canUndo = h?.canUndo == true,
                canRedo = h?.canRedo == true,
                exportSize = estimateExportSize(project),
            )
        }
    }

    private inline fun edit(transform: (PhotoProject) -> PhotoProject) {
        val h = history ?: return
        val next = transform(h.present)
        if (next == h.present) return
        history = h.push(next)
        publish(next)
    }

    private inline fun applyLive(transform: (PhotoProject) -> PhotoProject) {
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
        history = h.undo().keepingExport(h.present.export)
        project?.let(::publish)
        dropMissingSelection()
    }

    fun redo() {
        commitLive()
        val h = history ?: return
        if (!h.canRedo) return
        history = h.redo().keepingExport(h.present.export)
        project?.let(::publish)
        dropMissingSelection()
    }

    /** Export settings are not an edit of the picture, so undo and redo leave them alone. */
    private fun EditHistory<PhotoProject>.keepingExport(export: ImageExportSettings) =
        replacePresent(present.copy(export = export))

    private fun dropMissingSelection() {
        val id = _state.value.selectedOverlayId ?: return
        if (project?.overlays?.none { it.id == id } != false) _state.update { it.copy(selectedOverlayId = null) }
    }

    // ------------------------------------------------------------------ tabs

    fun setTab(tab: PhotoTab) {
        commitLive()
        _state.update {
            val keepsSelection = tab == PhotoTab.TEXT || tab == PhotoTab.STICKER
            it.copy(tab = tab, selectedOverlayId = if (keepsSelection) it.selectedOverlayId else null)
        }
    }

    // ------------------------------------------------------------------ crop

    private fun rotatedSizeOf(crop: CropState): Pair<Int, Int> {
        val s = _state.value
        return CropMath.rotatedSize(s.sourceWidth.coerceAtLeast(1), s.sourceHeight.coerceAtLeast(1), crop.rotation)
    }

    fun setCropRatio(ratio: CropRatio) = edit { project ->
        val crop = project.crop.copy(ratio = ratio, zoom = 1f)
        val (w, h) = rotatedSizeOf(crop)
        project.copy(crop = CropMath.normalized(crop, w, h))
    }

    fun rotateCrop() = edit { project ->
        val (w, h) = rotatedSizeOf(project.crop)
        project.copy(crop = CropMath.rotatedClockwise(project.crop, w, h))
    }

    fun flipCropHorizontally() = edit { it.copy(crop = CropMath.flippedHorizontally(it.crop)) }

    fun flipCropVertically() = edit { it.copy(crop = CropMath.flippedVertically(it.crop)) }

    fun resetCrop() = edit { it.copy(crop = CropState()) }

    /** Drags the picture under the crop window by a fraction of the window's size. */
    fun panCropLive(dxFraction: Float, dyFraction: Float) = applyLive { project ->
        val (w, h) = rotatedSizeOf(project.crop)
        project.copy(crop = CropMath.panned(project.crop, w, h, dxFraction, dyFraction))
    }

    fun zoomCropLive(factor: Float) = applyLive { project ->
        val (w, h) = rotatedSizeOf(project.crop)
        project.copy(crop = CropMath.zoomed(project.crop, w, h, factor))
    }

    // ------------------------------------------------------------------ filter, adjust, effect, frame

    fun setFilter(id: String?) = edit { it.copy(filterId = id) }

    fun setAdjustLive(adjust: PhotoAdjust) = applyLive { it.copy(adjust = adjust) }

    fun resetAdjust() = edit { it.copy(adjust = PhotoAdjust()) }

    fun setEffect(effect: PhotoEffect) = edit { it.copy(effect = effect) }

    fun setEffectStrengthLive(strength: Float) = applyLive { it.copy(effectStrength = strength.coerceIn(0f, 1f)) }

    fun setFrameStyle(style: FrameStyle) = edit { it.copy(frame = it.frame.copy(style = style)) }

    fun setFrameColor(colorArgb: Long) = edit { it.copy(frame = it.frame.copy(colorArgb = colorArgb)) }

    fun setFrameThicknessLive(thickness: Float) =
        applyLive { it.copy(frame = it.frame.copy(thickness = thickness.coerceIn(0.01f, 0.2f))) }

    // ------------------------------------------------------------------ text and stickers

    fun addText(text: String, colorArgb: Long) = addOverlay(OverlayType.TEXT, text, colorArgb)

    fun addSticker(emoji: String) = addOverlay(OverlayType.STICKER, emoji, 0xFFFFFFFFL)

    private fun addOverlay(type: OverlayType, content: String, colorArgb: Long) {
        val item = OverlayItem(
            id = UUID.randomUUID().toString(),
            type = type,
            content = content,
            startTimeMs = 0L,
            endTimeMs = 1L,
            colorArgb = colorArgb,
        )
        edit { it.copy(overlays = it.overlays + item) }
        _state.update { it.copy(selectedOverlayId = item.id) }
    }

    fun updateText(id: String, text: String, colorArgb: Long) = edit { project ->
        project.copy(overlays = project.overlays.map { if (it.id == id) it.copy(content = text, colorArgb = colorArgb) else it })
    }

    fun selectOverlay(id: String?) = _state.update { it.copy(selectedOverlayId = id) }

    fun transformOverlayLive(id: String, dxPercent: Float, dyPercent: Float, zoom: Float, rotationDeg: Float) =
        applyLive { project ->
            project.copy(
                overlays = project.overlays.map { item ->
                    if (item.id != id) item else item.copy(
                        xPercent = (item.xPercent + dxPercent).coerceIn(0f, 100f),
                        yPercent = (item.yPercent + dyPercent).coerceIn(0f, 100f),
                        scale = (item.scale * zoom).coerceIn(OVERLAY_MIN_SCALE, OVERLAY_MAX_SCALE),
                        rotation = item.rotation + rotationDeg,
                    )
                },
            )
        }

    fun setOverlayScaleLive(id: String, scale: Float) = applyLive { project ->
        project.copy(
            overlays = project.overlays.map {
                if (it.id == id) it.copy(scale = scale.coerceIn(OVERLAY_MIN_SCALE, OVERLAY_MAX_SCALE)) else it
            },
        )
    }

    fun duplicateOverlay(id: String) {
        val item = project?.overlays?.firstOrNull { it.id == id } ?: return
        val copy = item.copy(
            id = UUID.randomUUID().toString(),
            xPercent = (item.xPercent + 6f).coerceAtMost(100f),
            yPercent = (item.yPercent + 6f).coerceAtMost(100f),
        )
        edit { it.copy(overlays = it.overlays + copy) }
        _state.update { it.copy(selectedOverlayId = copy.id) }
    }

    fun deleteOverlay(id: String) {
        edit { project -> project.copy(overlays = project.overlays.filterNot { it.id == id }) }
        _state.update { if (it.selectedOverlayId == id) it.copy(selectedOverlayId = null) else it }
    }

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
        val next = h.present.copy(export = settings.copy(quality = settings.quality.coerceIn(1, 100)))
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

    private suspend fun renderAndSave(snapshot: PhotoProject): ImageExportState {
        val full = withContext(Dispatchers.IO) { loader.decode(snapshot.sourceUri, FULL_SOURCE_EDGE) }
            ?: return ImageExportState.Failed("The picture could not be opened.")
        val rendered = try {
            withContext(Dispatchers.Default) {
                PhotoRenderer().render(full, snapshot, snapshot.export.maxEdgePx, withOverlays = true)
            }
        } catch (error: OutOfMemoryError) {
            return ImageExportState.Failed("Not enough memory for this size. Try a smaller size.")
        } finally {
            full.recycle()
        }
        try {
            return when (val outcome = container.imageExporter.export(rendered, snapshot.export)) {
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
            rendered.recycle()
        }
    }

    fun cancelExport() {
        exportJob?.cancel()
    }

    /** What the export will measure with the current crop, frame and size setting. */
    private fun estimateExportSize(project: PhotoProject): Pair<Int, Int>? {
        val (fullW, fullH) = fullSize ?: return null
        val (w, h) = CropMath.outputSize(fullW, fullH, project.crop, project.export.maxEdgePx)
        val layout = FrameMath.layout(w, h, project.frame)
        return Pair(layout.canvasWidth, layout.canvasHeight)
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

    private suspend fun saveProject(project: PhotoProject) {
        runCatching { repository.savePhotoProject(project.copy(updatedAt = System.currentTimeMillis())) }
    }

    private fun send(event: EditorEvent) {
        eventChannel.trySend(event)
    }

    override fun onCleared() {
        project?.let { latest ->
            // The ViewModel scope is already cancelled here; the app scope finishes the save.
            container.applicationScope.launch {
                runCatching { repository.savePhotoProject(latest.copy(updatedAt = System.currentTimeMillis())) }
            }
        }
        super.onCleared()
    }

    // ------------------------------------------------------------------ helpers

    /** What the preview depends on; edits to anything else (text, export settings) skip the re-render. */
    private fun PhotoProject.renderKey(): List<Any?> =
        listOf(crop, filterId, adjust, effect, effectStrength, frame)

    private fun oriented(picture: Bitmap, crop: CropState): Bitmap {
        if (crop.rotation == 0 && !crop.flipH && !crop.flipV) return picture
        val matrix = PhotoRenderer.orientationMatrix(picture.width, picture.height, crop)
        return Bitmap.createBitmap(picture, 0, 0, picture.width, picture.height, matrix, true)
    }

    private fun squareThumbnail(picture: Bitmap): Bitmap {
        val side = minOf(picture.width, picture.height)
        val square = Bitmap.createBitmap(
            picture,
            (picture.width - side) / 2,
            (picture.height - side) / 2,
            side,
            side,
        )
        val scaled = Bitmap.createScaledBitmap(square, THUMBNAIL_EDGE, THUMBNAIL_EDGE, true)
        if (square !== picture && square !== scaled) square.recycle()
        return scaled
    }

    companion object {
        private const val AUTOSAVE_DELAY_MS = 800L
        private const val OVERLAY_MIN_SCALE = 0.2f
        private const val OVERLAY_MAX_SCALE = 6f

        /** The copy the editor works on; the export decodes the original at up to [FULL_SOURCE_EDGE]. */
        private const val PREVIEW_SOURCE_EDGE = 1600
        private const val PREVIEW_EDGE = 1080
        private const val FULL_SOURCE_EDGE = 4096
        private const val THUMBNAIL_EDGE = 144

        fun factory(projectId: String): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val application = this[APPLICATION_KEY] as SuduCutApp
                PhotoEditorViewModel(application.container, projectId)
            }
        }
    }
}
