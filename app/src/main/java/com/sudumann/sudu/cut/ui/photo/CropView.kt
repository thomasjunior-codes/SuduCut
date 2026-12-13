package com.sudumann.sudu.cut.ui.photo

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.sudumann.sudu.cut.domain.model.CropState
import com.sudumann.sudu.cut.domain.photo.CropMath
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The Crop tab's picture. The crop frame stays still, the picture moves under it (drag to move,
 * pinch to zoom), and everything outside the frame is dimmed so the cut is easy to judge.
 *
 * [oriented] is the picture already turned and flipped, [sourceWidth] x [sourceHeight] the size
 * of the picture before turning, which is what the crop maths is based on.
 */
@Composable
fun CropView(
    oriented: Bitmap?,
    crop: CropState,
    sourceWidth: Int,
    sourceHeight: Int,
    onPan: (dxFraction: Float, dyFraction: Float) -> Unit,
    onZoom: (factor: Float) -> Unit,
    onGestureEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (oriented == null || sourceWidth <= 0 || sourceHeight <= 0) return
    val image = remember(oriented) { oriented.asImageBitmap() }
    val (rotatedW, rotatedH) = CropMath.rotatedSize(sourceWidth, sourceHeight, crop.rotation)
    val rect = CropMath.cropRect(crop, rotatedW, rotatedH)
    val windowAspect = CropMath.windowAspect(crop, rotatedW, rotatedH)

    val frameSize = remember { FrameSize() }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var moved = false
                    do {
                        val event = awaitPointerEvent()
                        val pan = event.calculatePan()
                        val zoom = event.calculateZoom()
                        if (frameSize.width > 0f && (pan != Offset.Zero || zoom != 1f)) {
                            moved = true
                            if (zoom != 1f) onZoom(zoom)
                            if (pan != Offset.Zero) onPan(pan.x / frameSize.width, pan.y / frameSize.height)
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                    if (moved) onGestureEnd()
                }
            },
    ) {
        val margin = 20.dp.toPx()
        val availableW = size.width - 2 * margin
        val availableH = size.height - 2 * margin
        if (availableW <= 0f || availableH <= 0f) return@Canvas

        // The frame: the crop window's shape, as large as fits.
        val fit = min(availableW / windowAspect, availableH)
        val frameH = fit
        val frameW = fit * windowAspect
        val frameLeft = (size.width - frameW) / 2f
        val frameTop = (size.height - frameH) / 2f
        frameSize.width = frameW
        frameSize.height = frameH

        // The picture, scaled and placed so the crop window lands exactly on the frame.
        val scale = frameW / (rect.width * rotatedW)
        val imageLeft = frameLeft - rect.left * rotatedW * scale
        val imageTop = frameTop - rect.top * rotatedH * scale
        drawImage(
            image = image,
            srcSize = IntSize(image.width, image.height),
            dstOffset = IntOffset(imageLeft.roundToInt(), imageTop.roundToInt()),
            dstSize = IntSize((rotatedW * scale).roundToInt(), (rotatedH * scale).roundToInt()),
        )

        // Dim everything outside the frame.
        val dim = Color.Black.copy(alpha = 0.6f)
        drawRect(dim, Offset.Zero, Size(size.width, frameTop))
        drawRect(dim, Offset(0f, frameTop + frameH), Size(size.width, size.height - frameTop - frameH))
        drawRect(dim, Offset(0f, frameTop), Size(frameLeft, frameH))
        drawRect(dim, Offset(frameLeft + frameW, frameTop), Size(size.width - frameLeft - frameW, frameH))

        // Frame outline and rule-of-thirds guides.
        drawRect(Color.White, Offset(frameLeft, frameTop), Size(frameW, frameH), style = Stroke(1.5.dp.toPx()))
        val guide = Color.White.copy(alpha = 0.35f)
        for (i in 1..2) {
            val x = frameLeft + frameW * i / 3f
            val y = frameTop + frameH * i / 3f
            drawLine(guide, Offset(x, frameTop), Offset(x, frameTop + frameH), 1.dp.toPx())
            drawLine(guide, Offset(frameLeft, y), Offset(frameLeft + frameW, y), 1.dp.toPx())
        }

        // Corner handles (decorative; the whole picture is the touch target).
        val arm = 18.dp.toPx()
        val thick = 3.dp.toPx()
        val corners = listOf(
            Triple(Offset(frameLeft, frameTop), 1f, 1f),
            Triple(Offset(frameLeft + frameW, frameTop), -1f, 1f),
            Triple(Offset(frameLeft, frameTop + frameH), 1f, -1f),
            Triple(Offset(frameLeft + frameW, frameTop + frameH), -1f, -1f),
        )
        corners.forEach { (corner, dx, dy) ->
            drawLine(Color.White, corner, Offset(corner.x + dx * arm, corner.y), thick)
            drawLine(Color.White, corner, Offset(corner.x, corner.y + dy * arm), thick)
        }
    }
}

/** The frame's size on screen, shared between drawing and the gesture handler. */
private class FrameSize {
    var width = 0f
    var height = 0f
}
