package com.sudumann.sudu.cut.domain.collage

import com.sudumann.sudu.cut.domain.export.PixelSize
import com.sudumann.sudu.cut.domain.model.CollagePhoto
import com.sudumann.sudu.cut.domain.model.CollageRatio
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A rectangle in pixels (or any consistent unit), [left, right) by [top, bottom). */
data class PxRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f

    fun contains(x: Float, y: Float): Boolean = x >= left && x < right && y >= top && y < bottom
}

/** Pure geometry of the collage editor: cell rectangles, and what part of a photo a cell shows. */
object CollageMath {

    const val MIN_ZOOM = 1f
    const val MAX_ZOOM = 6f

    /** Canvas size whose longest side is [maxEdge], in the shape of [ratio]. */
    fun canvasSize(ratio: CollageRatio, maxEdge: Int): PixelSize {
        val aspect = ratio.widthOverHeight
        return if (aspect >= 1f) {
            PixelSize(maxEdge, max(1, (maxEdge / aspect).roundToInt()))
        } else {
            PixelSize(max(1, (maxEdge * aspect).roundToInt()), maxEdge)
        }
    }

    /**
     * The cells of [layout] on a canvas of [width] x [height], with a [border] around everything
     * and a [gap] between neighbours. A cell is pulled in by half the gap on each side it shares
     * with a neighbour, so the gap between two cells is exactly [gap] and the outer margin is
     * exactly [border].
     */
    fun cellRects(layout: CollageLayout, width: Float, height: Float, border: Float, gap: Float): List<PxRect> {
        val areaLeft = border
        val areaTop = border
        val areaWidth = max(1f, width - 2 * border)
        val areaHeight = max(1f, height - 2 * border)
        val half = gap / 2f
        return layout.cells.map { cell ->
            val left = areaLeft + cell.left * areaWidth + if (cell.left > EDGE) half else 0f
            val top = areaTop + cell.top * areaHeight + if (cell.top > EDGE) half else 0f
            val right = areaLeft + cell.right * areaWidth - if (cell.right < 1f - EDGE) half else 0f
            val bottom = areaTop + cell.bottom * areaHeight - if (cell.bottom < 1f - EDGE) half else 0f
            PxRect(left, top, max(left + 1f, right), max(top + 1f, bottom))
        }
    }

    /**
     * The part of a [photoWidth] x [photoHeight] picture shown in a [cellWidth] x [cellHeight]
     * cell: the largest window of the cell's shape (so the cell is always filled), divided by the
     * zoom, then slid by the pan.
     */
    fun sourceRect(
        cellWidth: Float,
        cellHeight: Float,
        photoWidth: Float,
        photoHeight: Float,
        zoom: Float,
        panX: Float,
        panY: Float,
    ): PxRect {
        val cellAspect = cellWidth / cellHeight
        val photoAspect = photoWidth / photoHeight
        val (baseW, baseH) = if (photoAspect > cellAspect) {
            Pair(photoHeight * cellAspect, photoHeight)
        } else {
            Pair(photoWidth, photoWidth / cellAspect)
        }
        val z = zoom.coerceIn(MIN_ZOOM, MAX_ZOOM)
        val w = baseW / z
        val h = baseH / z
        val travelX = (photoWidth - w) / 2f
        val travelY = (photoHeight - h) / 2f
        val cx = photoWidth / 2f + panX.coerceIn(-1f, 1f) * travelX
        val cy = photoHeight / 2f + panY.coerceIn(-1f, 1f) * travelY
        return PxRect(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
    }

    /**
     * Drags the picture inside its cell by ([dx], [dy]) screen pixels. The picture follows the
     * finger, so the window onto it moves the other way.
     */
    fun panned(
        photo: CollagePhoto,
        cellWidth: Float,
        cellHeight: Float,
        photoWidth: Float,
        photoHeight: Float,
        dx: Float,
        dy: Float,
    ): CollagePhoto {
        val window = sourceRect(cellWidth, cellHeight, photoWidth, photoHeight, photo.zoom, 0f, 0f)
        val travelX = (photoWidth - window.width) / 2f
        val travelY = (photoHeight - window.height) / 2f
        // Source pixels the window moves for one screen pixel.
        val perPixelX = window.width / cellWidth
        val perPixelY = window.height / cellHeight
        val newPanX = if (travelX > 0.5f) photo.panX - dx * perPixelX / travelX else 0f
        val newPanY = if (travelY > 0.5f) photo.panY - dy * perPixelY / travelY else 0f
        return photo.copy(panX = newPanX.coerceIn(-1f, 1f), panY = newPanY.coerceIn(-1f, 1f))
    }

    fun zoomed(photo: CollagePhoto, factor: Float): CollagePhoto =
        photo.copy(zoom = (photo.zoom * factor).coerceIn(MIN_ZOOM, MAX_ZOOM))

    /** Index of the cell under ([x], [y]), or -1. The last match wins if cells touch. */
    fun cellAt(cells: List<PxRect>, x: Float, y: Float): Int = cells.indexOfLast { it.contains(x, y) }

    /** [list] with the entries at [a] and [b] swapped. */
    fun <T> swapped(list: List<T>, a: Int, b: Int): List<T> {
        if (a == b || a !in list.indices || b !in list.indices) return list
        val copy = list.toMutableList()
        copy[a] = list[b]
        copy[b] = list[a]
        return copy
    }

    fun shortSide(size: PixelSize): Int = min(size.width, size.height)

    private const val EDGE = 1e-4f
}
