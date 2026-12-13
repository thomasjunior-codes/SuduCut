package com.sudumann.sudu.cut.ui.editor.timeline

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sudumann.sudu.cut.R
import com.sudumann.sudu.cut.domain.editor.TimelineMath
import com.sudumann.sudu.cut.domain.model.OverlayItem
import com.sudumann.sudu.cut.domain.model.OverlayType
import com.sudumann.sudu.cut.domain.model.VideoProject
import com.sudumann.sudu.cut.ui.common.formatDuration
import com.sudumann.sudu.cut.ui.editor.Selection
import com.sudumann.sudu.cut.ui.theme.AccentTeal
import com.sudumann.sudu.cut.ui.theme.AccentViolet
import com.sudumann.sudu.cut.ui.theme.Coral
import com.sudumann.sudu.cut.ui.theme.OnSurfaceVariant
import com.sudumann.sudu.cut.ui.theme.OutlineVariant
import com.sudumann.sudu.cut.ui.theme.SurfaceHigh
import com.sudumann.sudu.cut.ui.theme.SurfaceHighest
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.launch
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow

/** Everything the timeline can ask the editor to do. */
class TimelineActions(
    val onTouchStart: () -> Unit,
    val onScrubBy: (Long) -> Unit,
    val onTapClip: (String) -> Unit,
    val onTapOverlay: (String) -> Unit,
    val onTapAudio: (String) -> Unit,
    val onTapEmpty: () -> Unit,
    val onAddClip: () -> Unit,
    val onClipTrimStart: (String) -> Unit,
    val onClipTrimDrag: (isStart: Boolean, deltaMs: Float) -> Unit,
    val onClipTrimEnd: () -> Unit,
    val onOverlayRange: (id: String, startMs: Long, endMs: Long) -> Unit,
    val onAudioMove: (id: String, startMs: Long) -> Unit,
    val onLiveEditEnd: () -> Unit,
)

private enum class DragMode { UNDECIDED, SCRUB, ZOOM, CLIP_TRIM, OVERLAY_TRIM, OVERLAY_MOVE, AUDIO_MOVE }

private const val MIN_DP_PER_SECOND = 14f
private const val MAX_DP_PER_SECOND = 420f
private const val DEFAULT_DP_PER_SECOND = 72f

/**
 * The timeline: a ruler plus video, audio and overlay rows, scrolled under a fixed centre
 * playhead. Everything is drawn into one Canvas from the current position, so playback only
 * redraws; it never recomposes.
 */
@OptIn(FlowPreview::class)
@Composable
fun TimelineView(
    project: VideoProject,
    positionState: State<Long>,
    selection: Selection,
    filmstrip: FilmstripStore,
    waveforms: Map<String, FloatArray>,
    actions: TimelineActions,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val rows = remember(density.density) { TimelineRows.forDensity(density.density) }
    var dpPerSecond by rememberSaveable { mutableFloatStateOf(DEFAULT_DP_PER_SECOND) }
    val pxPerMs = dpPerSecond * density.density / 1000f

    val currentProject by rememberUpdatedState(project)
    val currentSelection by rememberUpdatedState(selection)
    val currentActions by rememberUpdatedState(actions)
    val currentPxPerMs by rememberUpdatedState(pxPerMs)
    val scope = rememberCoroutineScope()
    val flingJob = remember { arrayOfNulls<Job>(1) }

    val textMeasurer = rememberTextMeasurer(cacheSize = 96)
    val hintAudio = stringResource(R.string.timeline_hint_audio)
    val hintOverlay = stringResource(R.string.timeline_hint_overlay)

    var viewportWidth by remember { mutableFloatStateOf(0f) }

    // Ask for frames that are on screen (plus a tile of margin), nearest the playhead first.
    LaunchedEffect(project.tracks.video, pxPerMs, viewportWidth) {
        if (viewportWidth <= 0f) return@LaunchedEffect
        snapshotFlow { positionState.value }
            .sample(120)
            .distinctUntilChanged()
            .collect { position ->
                val geometry = TimelineGeometry(viewportWidth, pxPerMs, position)
                val tileW = rows.videoHeight
                val wanted = ArrayList<Pair<Float, Pair<String, Long>>>()
                val starts = TimelineMath.clipStarts(project.tracks.video)
                project.tracks.video.forEachIndexed { index, clip ->
                    val left = geometry.xOf(starts[index])
                    val right = geometry.xOf(starts[index] + clip.timelineDurationMs)
                    if (right < -tileW || left > viewportWidth + tileW) return@forEachIndexed
                    val first = max(0, floor((-tileW - left) / tileW).toInt())
                    val last = ceil((min(right, viewportWidth + tileW) - left) / tileW).toInt()
                    for (k in first..last) {
                        val tileCenterX = left + (k + 0.5f) * tileW
                        val timeInClipMs = ((k + 0.5f) * tileW / pxPerMs * clip.speed).toLong()
                        val sourceTime = (clip.sourceStartMs + timeInClipMs).coerceAtMost(clip.sourceEndMs - 1)
                        wanted += abs(tileCenterX - geometry.centerX) to (clip.uri to sourceTime)
                    }
                }
                wanted.sortBy { it.first }
                for ((_, request) in wanted) filmstrip.load(request.first, request.second)
            }
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { viewportWidth = it.width.toFloat() }
            .pointerInput(Unit) {
                val handlePx = 22.dp.toPx()
                val addPx = 48.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    flingJob[0]?.cancel()
                    currentActions.onTouchStart()

                    val project = currentProject
                    val selection = currentSelection
                    val geometry = TimelineGeometry(size.width.toFloat(), currentPxPerMs, positionState.value)
                    val hit = TimelineHitTester.hit(
                        project = project,
                        geometry = geometry,
                        rows = rows,
                        selectedClipId = (selection as? Selection.Clip)?.id,
                        selectedOverlayId = (selection as? Selection.Overlay)?.id,
                        x = down.position.x,
                        y = down.position.y,
                        handlePx = handlePx,
                        addButtonPx = addPx,
                    )

                    var mode = DragMode.UNDECIDED
                    var traveledPx = 0f
                    var scrubRemainderMs = 0f
                    var accumulatedMs = 0f
                    var trimIsStart = false
                    var overlayBase: OverlayItem? = null
                    var audioBaseStart = 0L
                    val tracker = VelocityTracker()
                    tracker.addPosition(down.uptimeMillis, down.position)

                    when (hit) {
                        is TimelineHit.ClipHandle -> {
                            mode = DragMode.CLIP_TRIM
                            trimIsStart = hit.isStart
                            currentActions.onClipTrimStart(hit.clipId)
                        }
                        is TimelineHit.OverlayHandle -> {
                            mode = DragMode.OVERLAY_TRIM
                            trimIsStart = hit.isStart
                            overlayBase = project.overlays.firstOrNull { it.id == hit.overlayId }
                        }
                        else -> Unit
                    }

                    var event = awaitPointerEvent()
                    while (true) {
                        val pressedCount = event.changes.count { it.pressed }
                        if (pressedCount >= 2 && (mode == DragMode.UNDECIDED || mode == DragMode.SCRUB || mode == DragMode.ZOOM)) {
                            mode = DragMode.ZOOM
                            val zoom = event.calculateZoom()
                            if (zoom != 1f) {
                                dpPerSecond = (dpPerSecond * zoom).coerceIn(MIN_DP_PER_SECOND, MAX_DP_PER_SECOND)
                            }
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        } else if (mode != DragMode.ZOOM) {
                            val change: PointerInputChange = event.changes.firstOrNull { it.id == down.id } ?: event.changes.first()
                            val dx = change.positionChange().x
                            val dxMs = dx / currentPxPerMs

                            if (mode == DragMode.UNDECIDED) {
                                traveledPx += dx
                                if (abs(traveledPx) > viewConfiguration.touchSlop) {
                                    mode = when {
                                        hit is TimelineHit.Overlay && (selection as? Selection.Overlay)?.id == hit.overlayId ->
                                            DragMode.OVERLAY_MOVE
                                        hit is TimelineHit.Audio && (selection as? Selection.Audio)?.id == hit.audioId ->
                                            DragMode.AUDIO_MOVE
                                        else -> DragMode.SCRUB
                                    }
                                    if (mode == DragMode.OVERLAY_MOVE) {
                                        overlayBase = project.overlays.firstOrNull { it.id == (hit as TimelineHit.Overlay).overlayId }
                                    }
                                    if (mode == DragMode.AUDIO_MOVE) {
                                        audioBaseStart = project.tracks.audio.firstOrNull { it.id == (hit as TimelineHit.Audio).audioId }
                                            ?.startTimeOnTimelineMs ?: 0L
                                    }
                                    // Count the distance travelled before the slop was crossed.
                                    scrubRemainderMs += -traveledPx / currentPxPerMs
                                    accumulatedMs += traveledPx / currentPxPerMs
                                }
                            } else {
                                accumulatedMs += dxMs
                                scrubRemainderMs += -dxMs
                            }

                            when (mode) {
                                DragMode.SCRUB -> {
                                    val whole = scrubRemainderMs.toLong()
                                    if (whole != 0L) {
                                        currentActions.onScrubBy(whole)
                                        scrubRemainderMs -= whole
                                    }
                                    tracker.addPosition(change.uptimeMillis, change.position)
                                }
                                DragMode.CLIP_TRIM -> currentActions.onClipTrimDrag(trimIsStart, dxMs)
                                DragMode.OVERLAY_TRIM -> overlayBase?.let { base ->
                                    val delta = accumulatedMs.toLong()
                                    if (trimIsStart) currentActions.onOverlayRange(base.id, base.startTimeMs + delta, base.endTimeMs)
                                    else currentActions.onOverlayRange(base.id, base.startTimeMs, base.endTimeMs + delta)
                                }
                                DragMode.OVERLAY_MOVE -> overlayBase?.let { base ->
                                    val delta = accumulatedMs.toLong()
                                    currentActions.onOverlayRange(base.id, base.startTimeMs + delta, base.endTimeMs + delta)
                                }
                                DragMode.AUDIO_MOVE -> (hit as? TimelineHit.Audio)?.let {
                                    currentActions.onAudioMove(it.audioId, audioBaseStart + accumulatedMs.toLong())
                                }
                                else -> Unit
                            }
                            if (mode != DragMode.UNDECIDED && change.positionChanged()) change.consume()
                        }
                        if (event.changes.none { it.pressed }) break
                        event = awaitPointerEvent()
                    }

                    when (mode) {
                        DragMode.UNDECIDED -> when (hit) {
                            is TimelineHit.Clip -> currentActions.onTapClip(hit.clipId)
                            is TimelineHit.Overlay -> currentActions.onTapOverlay(hit.overlayId)
                            is TimelineHit.Audio -> currentActions.onTapAudio(hit.audioId)
                            TimelineHit.AddClip -> currentActions.onAddClip()
                            else -> currentActions.onTapEmpty()
                        }
                        DragMode.SCRUB -> {
                            val velocityX = tracker.calculateVelocity().x
                            if (abs(velocityX) > 200f) {
                                flingJob[0] = scope.launch {
                                    var last = 0f
                                    AnimationState(0f, velocityX).animateDecay(exponentialDecay(frictionMultiplier = 1.6f)) {
                                        val delta = value - last
                                        last = value
                                        currentActions.onScrubBy((-delta / currentPxPerMs).toLong())
                                    }
                                }
                            }
                        }
                        DragMode.CLIP_TRIM -> currentActions.onClipTrimEnd()
                        DragMode.OVERLAY_TRIM, DragMode.OVERLAY_MOVE, DragMode.AUDIO_MOVE -> currentActions.onLiveEditEnd()
                        DragMode.ZOOM -> Unit
                    }
                }
            },
    ) {
        val geometry = TimelineGeometry(size.width, pxPerMs, positionState.value)
        drawRuler(geometry, rows, textMeasurer, project.durationMs)
        drawVideoRow(project, geometry, rows, selection, filmstrip, textMeasurer, density.density)
        drawAudioRow(project, geometry, rows, selection, waveforms, textMeasurer, hintAudio, density.density)
        drawOverlayRow(project, geometry, rows, selection, textMeasurer, hintOverlay, density.density)
        drawPlayhead(geometry, rows, density.density)
    }
}

// ---------------------------------------------------------------------------------- drawing

private val RulerLabelStyle = TextStyle(fontSize = 10.sp, color = OnSurfaceVariant)
private val ClipLabelStyle = TextStyle(fontSize = 10.sp, color = Color.White)
private val HintStyle = TextStyle(fontSize = 11.sp, color = Color(0xFF7A7A7A))

private fun DrawScope.drawRuler(
    geometry: TimelineGeometry,
    rows: TimelineRows,
    textMeasurer: TextMeasurer,
    durationMs: Long,
) {
    val density = rows.rulerHeight / TimelineRows.RULER_DP
    val step = rulerStepMs(geometry.pxPerMs, minPx = 64f * density)
    val firstTime = max(0L, (geometry.timeAt(0f) / step) * step - step)
    val lastTime = min(durationMs + step, geometry.timeAt(size.width) + step)
    var t = firstTime
    while (t <= lastTime) {
        val x = geometry.xOf(t)
        if (x in -40f..(size.width + 40f)) {
            drawLine(OnSurfaceVariant.copy(alpha = 0.6f), Offset(x, rows.rulerHeight - 8f * density), Offset(x, rows.rulerHeight - 2f * density), strokeWidth = 1.2f * density)
            val label = formatDuration(t)
            drawText(textMeasurer, label, Offset(x + 3f * density, 1f * density), RulerLabelStyle)
        }
        val mid = geometry.xOf(t + step / 2)
        if (mid in 0f..size.width) {
            drawCircle(OnSurfaceVariant.copy(alpha = 0.4f), radius = 1.2f * density, center = Offset(mid, rows.rulerHeight - 5f * density))
        }
        t += step
    }
}

private fun DrawScope.drawVideoRow(
    project: VideoProject,
    geometry: TimelineGeometry,
    rows: TimelineRows,
    selection: Selection,
    filmstrip: FilmstripStore,
    textMeasurer: TextMeasurer,
    density: Float,
) {
    val clips = project.tracks.video
    val starts = TimelineMath.clipStarts(clips)
    val top = rows.videoTop
    val height = rows.videoHeight
    val tileW = height
    val corner = CornerRadius(6f * density)

    clips.forEachIndexed { index, clip ->
        val left = geometry.xOf(starts[index])
        val right = geometry.xOf(starts[index] + clip.timelineDurationMs)
        if (right < 0f || left > size.width) return@forEachIndexed
        val selected = (selection as? Selection.Clip)?.id == clip.id
        val inset = 1f * density

        drawRoundRect(SurfaceHigh, Offset(left + inset, top), Size(max(1f, right - left - 2 * inset), height), corner)

        clipRect(left + inset, top, right - inset, top + height) {
            val firstTile = max(0, floor((0f - left) / tileW).toInt())
            val lastTile = ceil((min(right, size.width) - left) / tileW).toInt()
            for (k in firstTile..lastTile) {
                val tileLeft = left + k * tileW
                val timeInClipMs = ((k + 0.5f) * tileW / geometry.pxPerMs * clip.speed).toLong()
                val sourceTime = (clip.sourceStartMs + timeInClipMs).coerceAtMost(clip.sourceEndMs - 1)
                val image = filmstrip.get(clip.uri, sourceTime)
                if (image != null) {
                    val side = min(image.width, image.height)
                    drawImage(
                        image = image,
                        srcOffset = IntOffset((image.width - side) / 2, (image.height - side) / 2),
                        srcSize = IntSize(side, side),
                        dstOffset = IntOffset(tileLeft.toInt(), top.toInt()),
                        dstSize = IntSize(ceil(tileW).toInt() + 1, height.toInt()),
                    )
                } else {
                    drawRect(SurfaceHighest, Offset(tileLeft, top), Size(tileW - 1f, height))
                }
            }
            // Darken slightly so the labels stay readable on bright frames.
            drawRect(Color.Black.copy(alpha = 0.18f), Offset(left, top), Size(right - left, height))
            if (clip.speed != 1f) {
                drawText(textMeasurer, formatSpeed(clip.speed), Offset(left + 6f * density, top + 4f * density), ClipLabelStyle)
            }
            val label = formatDuration(clip.timelineDurationMs)
            val layout = textMeasurer.measure(label, ClipLabelStyle)
            drawText(textMeasurer, label, Offset(right - layout.size.width - 6f * density, top + height - layout.size.height - 3f * density), ClipLabelStyle)
        }

        if (selected) {
            drawRoundRect(Coral, Offset(left + inset, top), Size(right - left - 2 * inset, height), corner, style = Stroke(2.5f * density))
            val handleW = 12f * density
            drawRoundRect(Coral, Offset(left, top), Size(handleW, height), CornerRadius(5f * density))
            drawRoundRect(Coral, Offset(right - handleW, top), Size(handleW, height), CornerRadius(5f * density))
            val gripH = height * 0.4f
            val gripTop = top + (height - gripH) / 2
            drawRoundRect(Color.White, Offset(left + handleW / 2 - 1f * density, gripTop), Size(2f * density, gripH), CornerRadius(1f * density))
            drawRoundRect(Color.White, Offset(right - handleW / 2 - 1f * density, gripTop), Size(2f * density, gripH), CornerRadius(1f * density))
        } else {
            drawRoundRect(OutlineVariant, Offset(left + inset, top), Size(right - left - 2 * inset, height), corner, style = Stroke(1f * density))
        }
    }

    // The "+" button after the last clip.
    val endX = geometry.xOf(project.durationMs) + 8f * density
    if (endX < size.width) {
        val side = height * 0.78f
        val buttonTop = top + (height - side) / 2
        drawRoundRect(Coral, Offset(endX, buttonTop), Size(side, side), CornerRadius(10f * density))
        val cx = endX + side / 2
        val cy = buttonTop + side / 2
        val arm = side * 0.2f
        drawLine(Color(0xFF1A0510), Offset(cx - arm, cy), Offset(cx + arm, cy), strokeWidth = 2.6f * density)
        drawLine(Color(0xFF1A0510), Offset(cx, cy - arm), Offset(cx, cy + arm), strokeWidth = 2.6f * density)
    }
}

private fun DrawScope.drawAudioRow(
    project: VideoProject,
    geometry: TimelineGeometry,
    rows: TimelineRows,
    selection: Selection,
    waveforms: Map<String, FloatArray>,
    textMeasurer: TextMeasurer,
    hint: String,
    density: Float,
) {
    val top = rows.audioTop
    val height = rows.audioHeight
    val corner = CornerRadius(6f * density)
    val audio = project.tracks.audio

    if (audio.isEmpty()) {
        drawRoundRect(OutlineVariant.copy(alpha = 0.35f), Offset(0f, top), Size(size.width, height), corner, style = Stroke(1f * density))
        drawText(textMeasurer, hint, Offset(10f * density, top + (height - 14f * density) / 2), HintStyle)
        return
    }

    audio.forEach { clip ->
        val left = geometry.xOf(clip.startTimeOnTimelineMs)
        val right = geometry.xOf(clip.endTimeOnTimelineMs)
        if (right < 0f || left > size.width) return@forEach
        val selected = (selection as? Selection.Audio)?.id == clip.id
        drawRoundRect(AccentTeal.copy(alpha = 0.22f), Offset(left, top), Size(max(2f, right - left), height), corner)

        val peaks = waveforms[clip.uri]
        if (peaks != null) {
            clipRect(left, top, right, top + height) {
                val barStep = 3f * density
                var x = max(left, 0f)
                val endX = min(right, size.width)
                val mid = top + height / 2
                while (x < endX) {
                    val timeInFileMs = clip.trimStartMs + ((x - left) / geometry.pxPerMs).toLong()
                    val index = (timeInFileMs / com.sudumann.sudu.cut.data.media.WaveformExtractor.PEAK_WINDOW_MS).toInt()
                    val peak = peaks.getOrElse(index) { 0f }
                    val barH = max(2f * density, peak * (height - 8f * density))
                    drawLine(AccentTeal.copy(alpha = 0.85f), Offset(x, mid - barH / 2), Offset(x, mid + barH / 2), strokeWidth = 1.6f * density)
                    x += barStep
                }
            }
        }
        if (clip.title.isNotBlank()) {
            clipRect(left, top, right, top + height) {
                drawText(textMeasurer, clip.title, Offset(left + 6f * density, top + 2f * density), ClipLabelStyle.copy(fontSize = 9.sp), overflow = TextOverflow.Clip, maxLines = 1)
            }
        }
        drawRoundRect(
            if (selected) AccentTeal else AccentTeal.copy(alpha = 0.5f),
            Offset(left, top), Size(max(2f, right - left), height), corner,
            style = Stroke((if (selected) 2.5f else 1f) * density),
        )
    }
}

private fun DrawScope.drawOverlayRow(
    project: VideoProject,
    geometry: TimelineGeometry,
    rows: TimelineRows,
    selection: Selection,
    textMeasurer: TextMeasurer,
    hint: String,
    density: Float,
) {
    val top = rows.overlayTop
    val height = rows.overlayHeight
    val corner = CornerRadius(6f * density)

    if (project.overlays.isEmpty()) {
        drawRoundRect(OutlineVariant.copy(alpha = 0.35f), Offset(0f, top), Size(size.width, height), corner, style = Stroke(1f * density))
        drawText(textMeasurer, hint, Offset(10f * density, top + (height - 14f * density) / 2), HintStyle)
        return
    }

    val selectedId = (selection as? Selection.Overlay)?.id
    // The selected bar is drawn last so it stays on top and its handles stay reachable.
    val ordered = project.overlays.sortedBy { if (it.id == selectedId) 1 else 0 }
    ordered.forEach { item ->
        val left = geometry.xOf(item.startTimeMs)
        val right = geometry.xOf(item.endTimeMs)
        if (right < 0f || left > size.width) return@forEach
        val color = when (item.type) {
            OverlayType.TEXT -> Coral
            OverlayType.STICKER -> Color(0xFFFFB74D)
            OverlayType.PIP -> AccentViolet
        }
        val selected = item.id == selectedId
        val width = max(4f, right - left)
        drawRoundRect(color.copy(alpha = if (selected) 0.9f else 0.55f), Offset(left, top), Size(width, height), corner)
        val label = when (item.type) {
            OverlayType.TEXT -> item.content.lineSequence().firstOrNull().orEmpty()
            OverlayType.STICKER -> item.content
            OverlayType.PIP -> "PIP"
        }
        clipRect(left, top, left + width, top + height) {
            drawText(textMeasurer, label, Offset(left + 8f * density, top + (height - 14f * density) / 2), ClipLabelStyle.copy(color = Color(0xFF1A0510)), overflow = TextOverflow.Clip, maxLines = 1)
        }
        if (selected) {
            drawRoundRect(Color.White, Offset(left, top), Size(width, height), corner, style = Stroke(2f * density))
            val gripH = height * 0.5f
            val gripTop = top + (height - gripH) / 2
            drawRoundRect(Color.White, Offset(left - 3f * density, gripTop), Size(5f * density, gripH), CornerRadius(2f * density))
            drawRoundRect(Color.White, Offset(right - 2f * density, gripTop), Size(5f * density, gripH), CornerRadius(2f * density))
        }
    }
}

private fun DrawScope.drawPlayhead(geometry: TimelineGeometry, rows: TimelineRows, density: Float) {
    val x = geometry.centerX
    drawLine(Color.White, Offset(x, 0f), Offset(x, rows.totalHeight + 4f * density), strokeWidth = 2f * density)
    drawCircle(Color.White, radius = 4f * density, center = Offset(x, 4f * density))
}

private fun formatSpeed(speed: Float): String {
    val rounded = (speed * 100).toInt() / 100f
    return if (rounded == rounded.toInt().toFloat()) "${rounded.toInt()}x" else "${rounded}x"
}

private fun PointerInputChange.positionChanged(): Boolean = positionChange() != Offset.Zero
