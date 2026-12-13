package com.sudumann.sudu.cut.domain.export

import com.sudumann.sudu.cut.domain.model.VideoProject
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Width and height in pixels. */
data class PixelSize(val width: Int, val height: Int)

/** A whole-pixel rectangle, [left, right) by [top, bottom). */
data class PixelRect(val left: Int, val top: Int, val right: Int, val bottom: Int)

/**
 * How a clip is laid over a blurred copy of itself when its shape does not match the canvas.
 *
 * [prescale] is the size the sharp clip is scaled to before the blur effect runs. Handing the
 * effect a frame that is already at output scale keeps the intermediate textures small (a 4K
 * source on a 9:16 canvas would otherwise blow up to a 3840 x 6800 texture).
 */
data class BlurPlan(
    val scaleSharpX: Float,
    val scaleSharpY: Float,
    val prescale: PixelSize,
)

/** Everything the export needs to know that can be worked out without touching Android. */
data class ExportPlan(
    val width: Int,
    val height: Int,
    val fps: Int,
    val videoBitrate: Int,
    val audioBitrate: Int,
    val durationMs: Long,
    val estimatedBytes: Long,
    /** A size limit was set and it lowered the bitrate below the normal one. */
    val limitedBySize: Boolean,
    /** The size limit is smaller than the lowest bitrate the exporter will use. */
    val limitUnreachable: Boolean,
)

/**
 * Pure arithmetic behind the exporter: output size, bitrate and size estimates, and the
 * geometry of the blurred / solid background. Kept free of Android types so it can be
 * unit-tested on the JVM.
 */
object ExportMath {

    const val AUDIO_BITRATE = 128_000
    const val MIN_VIDEO_BITRATE = 250_000
    const val MAX_VIDEO_BITRATE = 80_000_000
    const val MAX_LONG_SIDE_PX = 4096

    /** Bits per pixel per frame of the normal (no size limit) bitrate; fine for H.264. */
    private const val BITS_PER_PIXEL = 0.10f

    /** Container overhead and rate-control drift: aim for this share of the size limit. */
    private const val SIZE_SAFETY = 0.93

    private const val BYTES_PER_MB = 1_048_576L

    /** Aspect ratio of the exported picture: the chosen ratio, or the first clip's shape. */
    fun canvasAspect(project: VideoProject): Float =
        project.aspectRatio.widthOverHeight
            ?: project.tracks.video.firstOrNull()?.displayAspect
            ?: (16f / 9f)

    /**
     * Even-sized output whose short side is [shortSidePx] (as far as the long-side cap allows).
     * Video encoders want even dimensions.
     */
    fun outputSize(shortSidePx: Int, aspect: Float): PixelSize {
        val safeAspect = if (aspect.isFinite() && aspect > 0.05f) aspect else 16f / 9f
        var width: Float
        var height: Float
        if (safeAspect >= 1f) {
            height = shortSidePx.toFloat()
            width = height * safeAspect
        } else {
            width = shortSidePx.toFloat()
            height = width / safeAspect
        }
        val longSide = max(width, height)
        if (longSide > MAX_LONG_SIDE_PX) {
            val shrink = MAX_LONG_SIDE_PX / longSide
            width *= shrink
            height *= shrink
        }
        return PixelSize(evenAtLeastTwo(width), evenAtLeastTwo(height))
    }

    private fun evenAtLeastTwo(value: Float): Int = max(2, (value / 2f).roundToInt() * 2)

    /** True when two shapes differ enough that bars (or a blurred fill) would be visible. */
    fun aspectsDiffer(clipAspect: Float, canvasAspect: Float): Boolean =
        abs(clipAspect - canvasAspect) / canvasAspect > ASPECT_TOLERANCE

    /**
     * Scale factors for the blur-with-frame-overlaid effect, or null when the clip already fits
     * the canvas (or its shape is unknown) and no background is needed.
     *
     * The effect's output is the input size divided by the factors, and the sharp copy is drawn
     * centred at the factors' scale. So: a clip wider than the canvas keeps its width and grows
     * taller (sy < 1); a clip narrower than the canvas keeps its height and grows wider (sx < 1).
     */
    fun blurPlan(clipAspect: Float?, canvasAspect: Float, output: PixelSize): BlurPlan? {
        if (clipAspect == null || clipAspect <= 0f || !aspectsDiffer(clipAspect, canvasAspect)) return null
        val sx: Float
        val sy: Float
        if (canvasAspect < clipAspect) {
            sx = 1f
            sy = canvasAspect / clipAspect
        } else {
            sx = clipAspect / canvasAspect
            sy = 1f
        }
        val prescale = PixelSize(
            width = max(2, (output.width * sx).roundToInt()),
            height = max(2, (output.height * sy).roundToInt()),
        )
        return BlurPlan(sx, sy, prescale)
    }

    /** Blur sigma in pixels of the output frame; [intensity] is the 0..1 slider. */
    fun blurSigma(output: PixelSize, intensity: Float): Float {
        val shortSide = min(output.width, output.height)
        val fraction = 0.008f + 0.04f * intensity.coerceIn(0f, 1f)
        return (shortSide * fraction).coerceIn(2f, MAX_BLUR_SIGMA)
    }

    /**
     * The rectangle of the output frame the clip itself covers, shrunk by one pixel on the sides
     * that border a bar. Painting the solid colour everywhere except this hole never leaves a
     * hairline of the wrong colour at the seam. Null when there are no bars.
     */
    fun solidHole(clipAspect: Float?, canvasAspect: Float, output: PixelSize): PixelRect? {
        if (clipAspect == null || clipAspect <= 0f || !aspectsDiffer(clipAspect, canvasAspect)) return null
        val width = output.width
        val height = output.height
        return if (clipAspect > canvasAspect) {
            // Clip is wider than the canvas: bars above and below.
            val contentHeight = (width / clipAspect).roundToInt().coerceIn(2, height)
            val bar = (height - contentHeight) / 2
            PixelRect(0, bar + 1, width, height - bar - 1)
        } else {
            val contentWidth = (height * clipAspect).roundToInt().coerceIn(2, width)
            val bar = (width - contentWidth) / 2
            PixelRect(bar + 1, 0, width - bar - 1, height)
        }
    }

    /** Bitrate used when there is no size limit. */
    fun naturalVideoBitrate(width: Int, height: Int, fps: Int): Int =
        (width.toLong() * height * fps * BITS_PER_PIXEL).toLong()
            .coerceIn(1_000_000L, MAX_VIDEO_BITRATE.toLong())
            .toInt()

    /** Output size, bitrate and size estimate for [project], given its export settings. */
    fun plan(project: VideoProject): ExportPlan {
        val settings = project.exportSettings
        val size = outputSize(settings.resolution.shortSidePx, canvasAspect(project))
        val natural = naturalVideoBitrate(size.width, size.height, settings.fps)
        val durationMs = project.durationMs
        val seconds = max(durationMs, 1L) / 1000.0

        var videoBitrate = natural
        var limited = false
        var unreachable = false
        if (settings.maxSizeMb > 0) {
            val budgetBits = settings.maxSizeMb * BYTES_PER_MB * 8.0 * SIZE_SAFETY
            val allowedVideo = (budgetBits / seconds - AUDIO_BITRATE).toLong()
            when {
                allowedVideo < MIN_VIDEO_BITRATE -> {
                    videoBitrate = MIN_VIDEO_BITRATE
                    limited = true
                    unreachable = true
                }
                allowedVideo < natural -> {
                    videoBitrate = allowedVideo.toInt()
                    limited = true
                }
            }
        }
        val estimated = ((videoBitrate + AUDIO_BITRATE) * seconds / 8.0).toLong()
        return ExportPlan(
            width = size.width,
            height = size.height,
            fps = settings.fps,
            videoBitrate = videoBitrate,
            audioBitrate = AUDIO_BITRATE,
            durationMs = durationMs,
            estimatedBytes = estimated,
            limitedBySize = limited,
            limitUnreachable = unreachable,
        )
    }

    private const val ASPECT_TOLERANCE = 0.01f
    private const val MAX_BLUR_SIGMA = 80f
}
