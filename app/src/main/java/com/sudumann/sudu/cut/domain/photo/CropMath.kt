package com.sudumann.sudu.cut.domain.photo

import com.sudumann.sudu.cut.domain.model.CropState
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A rectangle with every side as a 0..1 position in some image. */
data class NormRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
}

/** Pure geometry of the photo editor's crop window. */
object CropMath {

    const val MIN_ZOOM = 1f
    const val MAX_ZOOM = 8f

    /** Width and height after turning the photo by [rotation] degrees (90 and 270 swap them). */
    fun rotatedSize(width: Int, height: Int, rotation: Int): Pair<Int, Int> =
        if (rotation % 180 != 0) Pair(height, width) else Pair(width, height)

    /** Shape of the crop window: the chosen ratio, or the rotated photo's own shape. */
    fun windowAspect(crop: CropState, rotatedWidth: Int, rotatedHeight: Int): Float =
        crop.ratio.widthOverHeight ?: (rotatedWidth.toFloat() / rotatedHeight)

    /** Size of the crop window as a share of the rotated photo, at zoom 1 (before [CropState.zoom]). */
    private fun baseWindow(crop: CropState, rotatedWidth: Int, rotatedHeight: Int): Pair<Float, Float> {
        val photoAspect = rotatedWidth.toFloat() / rotatedHeight
        val aspect = windowAspect(crop, rotatedWidth, rotatedHeight)
        return if (aspect > photoAspect) {
            // Window is wider than the photo: full width, less height.
            Pair(1f, photoAspect / aspect)
        } else {
            Pair(aspect / photoAspect, 1f)
        }
    }

    /** The crop window as a 0..1 rectangle in the rotated photo, with its centre kept inside. */
    fun cropRect(crop: CropState, rotatedWidth: Int, rotatedHeight: Int): NormRect {
        val zoom = crop.zoom.coerceIn(MIN_ZOOM, MAX_ZOOM)
        val (baseW, baseH) = baseWindow(crop, rotatedWidth, rotatedHeight)
        val w = baseW / zoom
        val h = baseH / zoom
        val cx = crop.centerX.coerceIn(w / 2f, 1f - w / 2f)
        val cy = crop.centerY.coerceIn(h / 2f, 1f - h / 2f)
        return NormRect(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
    }

    /** Same crop with zoom and centre pulled back into range, e.g. after the ratio changed. */
    fun normalized(crop: CropState, rotatedWidth: Int, rotatedHeight: Int): CropState {
        val rect = cropRect(crop, rotatedWidth, rotatedHeight)
        return crop.copy(
            zoom = crop.zoom.coerceIn(MIN_ZOOM, MAX_ZOOM),
            centerX = (rect.left + rect.right) / 2f,
            centerY = (rect.top + rect.bottom) / 2f,
        )
    }

    /**
     * The photo slides under a fixed window: dragging by ([dxFraction], [dyFraction]) of the
     * window's own width and height moves the photo that far, so the window's centre moves the
     * opposite way across the photo.
     */
    fun panned(
        crop: CropState,
        rotatedWidth: Int,
        rotatedHeight: Int,
        dxFraction: Float,
        dyFraction: Float,
    ): CropState {
        val rect = cropRect(crop, rotatedWidth, rotatedHeight)
        val moved = crop.copy(
            centerX = (rect.left + rect.right) / 2f - dxFraction * rect.width,
            centerY = (rect.top + rect.bottom) / 2f - dyFraction * rect.height,
        )
        return normalized(moved, rotatedWidth, rotatedHeight)
    }

    /** Multiplies the zoom by [factor], keeping the window's centre where it was. */
    fun zoomed(crop: CropState, rotatedWidth: Int, rotatedHeight: Int, factor: Float): CropState {
        val rect = cropRect(crop, rotatedWidth, rotatedHeight)
        val centred = crop.copy(
            zoom = (crop.zoom * factor).coerceIn(MIN_ZOOM, MAX_ZOOM),
            centerX = (rect.left + rect.right) / 2f,
            centerY = (rect.top + rect.bottom) / 2f,
        )
        return normalized(centred, rotatedWidth, rotatedHeight)
    }

    /**
     * Pixel size of the cropped picture, taken from a source of [sourceWidth] x [sourceHeight]
     * and shrunk (never enlarged) so its longest side is at most [maxEdge] (0 = no limit).
     */
    fun outputSize(sourceWidth: Int, sourceHeight: Int, crop: CropState, maxEdge: Int): Pair<Int, Int> {
        val (rotW, rotH) = rotatedSize(sourceWidth, sourceHeight, crop.rotation)
        val rect = cropRect(crop, rotW, rotH)
        var width = rect.width * rotW
        var height = rect.height * rotH
        if (maxEdge > 0) {
            val longest = max(width, height)
            if (longest > maxEdge) {
                val shrink = maxEdge / longest
                width *= shrink
                height *= shrink
            }
        }
        return Pair(max(1, width.roundToInt()), max(1, height.roundToInt()))
    }

    /**
     * Turns the picture a quarter turn clockwise as seen on screen, and re-fits the window to the
     * new shape. [rotatedWidth] x [rotatedHeight] is the size *before* this turn.
     *
     * The window's centre follows the picture: (x, y) becomes (1 - y, x). Flips are stored as
     * "rotate first, then flip", so a flip made before this turn changes axis: a horizontal flip
     * followed by a quarter turn equals a quarter turn followed by a vertical flip.
     */
    fun rotatedClockwise(crop: CropState, rotatedWidth: Int, rotatedHeight: Int): CropState {
        val turned = crop.copy(
            rotation = (crop.rotation + 90) % 360,
            flipH = crop.flipV,
            flipV = crop.flipH,
            centerX = 1f - crop.centerY,
            centerY = crop.centerX,
        )
        return normalized(turned, rotatedHeight, rotatedWidth)
    }

    /** Mirrors the picture left to right; the window's centre mirrors with it. */
    fun flippedHorizontally(crop: CropState): CropState =
        crop.copy(flipH = !crop.flipH, centerX = 1f - crop.centerX)

    /** Mirrors the picture top to bottom; the window's centre mirrors with it. */
    fun flippedVertically(crop: CropState): CropState =
        crop.copy(flipV = !crop.flipV, centerY = 1f - crop.centerY)

    /** Smallest of the two sides, handy for sizes given as a fraction of the short side. */
    fun shortSide(width: Int, height: Int): Int = min(width, height)
}
