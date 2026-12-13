package com.sudumann.sudu.cut.ui.photo

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.sudumann.sudu.cut.data.media.overlay.OverlayPainter
import com.sudumann.sudu.cut.domain.model.OverlayItem
import com.sudumann.sudu.cut.ui.theme.Coral
import kotlin.math.max

/**
 * The finished picture with its text and stickers on top. When [interactive] the overlays can be
 * selected, dragged, pinched and twisted; otherwise they are only drawn.
 */
@Composable
fun PhotoPreview(
    bitmap: Bitmap?,
    overlays: List<OverlayItem>,
    selectedId: String?,
    interactive: Boolean,
    onOverlayTap: (String?) -> Unit,
    onOverlayTransform: (String, Float, Float, Float, Float) -> Unit,
    onOverlayTransformEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.Center) {
        if (bitmap == null) return@Box
        val image = remember(bitmap) { bitmap.asImageBitmap() }
        Box(Modifier.aspectRatio(bitmap.width.toFloat() / bitmap.height.toFloat())) {
            Image(
                bitmap = image,
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize(),
            )
            OverlayLayer(
                overlays = overlays,
                selectedId = selectedId,
                interactive = interactive,
                onOverlayTap = onOverlayTap,
                onOverlayTransform = onOverlayTransform,
                onOverlayTransformEnd = onOverlayTransformEnd,
            )
        }
    }
}

@Composable
private fun OverlayLayer(
    overlays: List<OverlayItem>,
    selectedId: String?,
    interactive: Boolean,
    onOverlayTap: (String?) -> Unit,
    onOverlayTransform: (String, Float, Float, Float, Float) -> Unit,
    onOverlayTransformEnd: () -> Unit,
) {
    val painter = remember { OverlayPainter() }
    val currentOverlays = rememberUpdatedState(overlays)
    val currentSelected = rememberUpdatedState(selectedId)

    val gestureModifier = if (!interactive) Modifier else Modifier.pointerInput(Unit) {
        val slop = 20.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val width = size.width.toFloat()
            val height = size.height.toFloat()
            val items = currentOverlays.value
            val selected = items.firstOrNull { it.id == currentSelected.value }
            val grabbed = selected != null && painter.contains(
                selected, width, height, down.position.x, down.position.y, null, slop,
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
                // A tap picks the top-most item under the finger, or clears the selection.
                val tapped = items.lastOrNull {
                    painter.contains(it, width, height, down.position.x, down.position.y, null, slop / 2)
                }
                onOverlayTap(tapped?.id)
            }
        }
    }

    Canvas(modifier = Modifier.fillMaxSize().then(gestureModifier)) {
        drawIntoCanvas { canvas ->
            overlays.forEach { painter.draw(canvas.nativeCanvas, size.width, size.height, it) { null } }
        }
        if (!interactive) return@Canvas
        val selected = overlays.firstOrNull { it.id == selectedId } ?: return@Canvas
        val (w, h) = painter.measure(selected, size.width, null) ?: return@Canvas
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
