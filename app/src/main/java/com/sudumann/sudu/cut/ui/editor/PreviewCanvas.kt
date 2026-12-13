package com.sudumann.sudu.cut.ui.editor

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import com.sudumann.sudu.cut.data.media.overlay.OverlayPainter
import com.sudumann.sudu.cut.domain.editor.TimelineMath
import com.sudumann.sudu.cut.domain.model.BackgroundStyle
import com.sudumann.sudu.cut.domain.model.VideoProject
import com.sudumann.sudu.cut.ui.editor.timeline.FilmstripStore
import com.sudumann.sudu.cut.ui.theme.Coral
import kotlin.math.max

/** Aspect ratio of the editing canvas for [project]. "Original" follows the first clip. */
fun canvasAspect(project: VideoProject): Float =
    project.aspectRatio.widthOverHeight
        ?: project.tracks.video.firstOrNull()?.displayAspect
        ?: (16f / 9f)

/**
 * The preview: background, video, and the text/sticker/photo overlays on top, with a gesture
 * layer that moves, pinches and rotates the selected overlay.
 */
@OptIn(UnstableApi::class)
@Composable
fun PreviewCanvas(
    project: VideoProject,
    player: Player,
    positionState: State<Long>,
    selection: Selection,
    pipBitmaps: Map<String, Bitmap>,
    filmstrip: FilmstripStore,
    onOverlayTap: (String?) -> Unit,
    onOverlayTransform: (id: String, dxPercent: Float, dyPercent: Float, zoom: Float, rotationDeg: Float) -> Unit,
    onOverlayTransformEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ratio = canvasAspect(project)
    BoxWithConstraints(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val boxRatio = maxWidth / maxHeight
        val canvasWidth = if (boxRatio > ratio) maxHeight * ratio else maxWidth
        val canvasHeight = if (boxRatio > ratio) maxHeight else maxWidth / ratio

        Box(
            modifier = Modifier
                .size(canvasWidth, canvasHeight)
                .clipToBounds()
                .background(Color.Black),
        ) {
            PreviewBackground(project, positionState, filmstrip)

            ContentFrame(
                player = player,
                modifier = Modifier.fillMaxSize(),
                surfaceType = SURFACE_TYPE_TEXTURE_VIEW,
                contentScale = ContentScale.Fit,
                shutter = {},
            )

            OverlayLayer(
                project = project,
                positionState = positionState,
                selection = selection,
                pipBitmaps = pipBitmaps,
                onOverlayTap = onOverlayTap,
                onOverlayTransform = onOverlayTransform,
                onOverlayTransformEnd = onOverlayTransformEnd,
            )
        }
    }
}

@Composable
private fun PreviewBackground(
    project: VideoProject,
    positionState: State<Long>,
    filmstrip: FilmstripStore,
) {
    when (val style = project.backgroundStyle) {
        is BackgroundStyle.Solid -> Box(Modifier.fillMaxSize().background(Color(style.colorArgb.toInt())))
        is BackgroundStyle.Blur -> {
            // The clip under the playhead; only recomposes when the playhead crosses into another clip.
            val clipIndex by remember(project.tracks.video) {
                derivedStateOf { TimelineMath.locate(project.tracks.video, positionState.value)?.index ?: 0 }
            }
            val clip = project.tracks.video.getOrNull(clipIndex)
            if (clip != null) {
                LaunchedEffect(clip.uri, clip.sourceStartMs) { filmstrip.load(clip.uri, clip.sourceStartMs) }
                val frame = filmstrip.get(clip.uri, clip.sourceStartMs)
                if (frame != null) {
                    Image(
                        bitmap = frame,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().blur((8 + style.intensity * 40).dp),
                    )
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)))
                }
            }
        }
    }
}

@Composable
private fun OverlayLayer(
    project: VideoProject,
    positionState: State<Long>,
    selection: Selection,
    pipBitmaps: Map<String, Bitmap>,
    onOverlayTap: (String?) -> Unit,
    onOverlayTransform: (String, Float, Float, Float, Float) -> Unit,
    onOverlayTransformEnd: () -> Unit,
) {
    val painter = remember { OverlayPainter() }
    val density = LocalDensity.current
    val currentProject by rememberUpdatedState(project)
    val currentSelection by rememberUpdatedState(selection)
    val currentPips by rememberUpdatedState(pipBitmaps)

    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                val slop = 20.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val width = size.width.toFloat()
                    val height = size.height.toFloat()
                    val time = positionState.value
                    val items = currentProject.overlays

                    val selectedId = (currentSelection as? Selection.Overlay)?.id
                    val selected = items.firstOrNull { it.id == selectedId && it.isVisibleAt(time) }
                    val grabbed = selected != null && painter.contains(
                        selected, width, height, down.position.x, down.position.y,
                        currentPips[selected.content], slop,
                    )

                    var transformed = false
                    do {
                        val event = awaitPointerEvent()
                        if (selected != null && (grabbed || event.changes.count { it.pressed } >= 2)) {
                            val pan = event.calculatePan()
                            val zoom = event.calculateZoom()
                            val rotation = event.calculateRotation()
                            if (pan != Offset.Zero || zoom != 1f || rotation != 0f) {
                                transformed = true
                                onOverlayTransform(selected.id, pan.x / width * 100f, pan.y / height * 100f, zoom, rotation)
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })

                    if (transformed) {
                        onOverlayTransformEnd()
                    } else {
                        // A tap: pick the top-most visible overlay under the finger, or clear.
                        val tapped = items.lastOrNull {
                            it.isVisibleAt(time) &&
                                painter.contains(it, width, height, down.position.x, down.position.y, currentPips[it.content], slop / 2)
                        }
                        onOverlayTap(tapped?.id)
                    }
                }
            },
    ) {
        val time = positionState.value
        drawIntoCanvas { canvas ->
            painter.drawVisible(canvas.nativeCanvas, size.width, size.height, project.overlays, time) { pipBitmaps[it] }
        }

        val selectedId = (selection as? Selection.Overlay)?.id
        val selected = project.overlays.firstOrNull { it.id == selectedId && it.isVisibleAt(time) } ?: return@Canvas
        val (w, h) = painter.measure(selected, size.width, pipBitmaps[selected.content]) ?: return@Canvas
        val pad = 6.dp.toPx()
        val center = Offset(selected.xPercent / 100f * size.width, selected.yPercent / 100f * size.height)
        rotate(selected.rotation, pivot = center) {
            drawRect(
                color = Coral,
                topLeft = Offset(center.x - w / 2 - pad, center.y - h / 2 - pad),
                size = Size(max(w + 2 * pad, 8f), max(h + 2 * pad, 8f)),
                style = Stroke(
                    width = 1.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)),
                ),
            )
            val handle = 4.dp.toPx()
            listOf(
                Offset(center.x - w / 2 - pad, center.y - h / 2 - pad),
                Offset(center.x + w / 2 + pad, center.y - h / 2 - pad),
                Offset(center.x - w / 2 - pad, center.y + h / 2 + pad),
                Offset(center.x + w / 2 + pad, center.y + h / 2 + pad),
            ).forEach { drawCircle(Coral, radius = handle, center = it) }
        }
    }
}
