package com.sudumann.sudu.cut.domain.photo

import com.sudumann.sudu.cut.domain.model.FrameStyle
import com.sudumann.sudu.cut.domain.model.PhotoFrame
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Where the photo sits inside the finished picture once a frame is added. */
data class FrameLayout(
    val canvasWidth: Int,
    val canvasHeight: Int,
    val photoLeft: Int,
    val photoTop: Int,
    /** Corner radius for the photo, in pixels. 0 = square corners. */
    val cornerRadius: Float,
)

object FrameMath {

    /** A polaroid's bottom edge is this many times the side edges. */
    const val POLAROID_BOTTOM_FACTOR = 3.4f

    private const val ROUNDED_CORNER_FRACTION = 0.06f

    /** Layout of a [photoWidth] x [photoHeight] photo inside [frame]. */
    fun layout(photoWidth: Int, photoHeight: Int, frame: PhotoFrame): FrameLayout {
        val border = (frame.thickness.coerceIn(0f, 0.25f) * min(photoWidth, photoHeight)).roundToInt()
        return when (frame.style) {
            FrameStyle.NONE -> FrameLayout(photoWidth, photoHeight, 0, 0, 0f)
            FrameStyle.SOLID -> FrameLayout(
                photoWidth + 2 * border, photoHeight + 2 * border, border, border, 0f,
            )
            FrameStyle.POLAROID -> {
                val bottom = (border * POLAROID_BOTTOM_FACTOR).roundToInt()
                FrameLayout(photoWidth + 2 * border, photoHeight + border + bottom, border, border, 0f)
            }
            FrameStyle.ROUNDED -> FrameLayout(
                photoWidth + 2 * border,
                photoHeight + 2 * border,
                border,
                border,
                ROUNDED_CORNER_FRACTION * max(1, min(photoWidth, photoHeight)),
            )
        }
    }
}
