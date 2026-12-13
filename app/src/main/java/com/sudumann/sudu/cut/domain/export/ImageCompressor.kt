package com.sudumann.sudu.cut.domain.export

/** A finished encode: its bytes, and what it took to get there. */
class EncodedImage(
    val bytes: ByteArray,
    /** Quality used, 1..100 (100 for lossless formats). */
    val quality: Int,
    /** Share of the original size the picture was shrunk to; 1 = not shrunk. */
    val scale: Float,
    /** False if even the smallest attempt was bigger than the limit. */
    val fitsLimit: Boolean,
)

/**
 * Finds the best picture that fits in a size limit.
 *
 * It never decides how to encode; the caller hands in [encode], which turns a (quality, scale)
 * pair into file bytes. That keeps this a plain function that can be tested with a made-up
 * encoder. The strategy, in order of preference:
 *  1. The picture as it is, at the requested quality, if it already fits.
 *  2. The same size at the highest quality that fits (binary search), for lossy formats.
 *  3. Otherwise shrink the picture (binary search on the scale) at a middling quality, then
 *     spend whatever room is left raising the quality again.
 *  4. If even the smallest attempt does not fit, return it and say so.
 */
object ImageCompressor {

    const val MIN_QUALITY = 30
    const val SHRINK_QUALITY = 65
    const val MIN_SCALE = 0.08f

    /** Stop searching the scale once the bracket is narrower than this. */
    private const val SCALE_PRECISION = 0.015f

    fun compressToSize(
        maxBytes: Long,
        startQuality: Int,
        lossy: Boolean,
        encode: (quality: Int, scale: Float) -> ByteArray,
    ): EncodedImage {
        require(maxBytes > 0) { "maxBytes must be positive" }
        val top = startQuality.coerceIn(MIN_QUALITY, 100)

        if (!lossy) return shrinkLossless(maxBytes, encode)

        val asRequested = encode(top, 1f)
        if (asRequested.size <= maxBytes) return EncodedImage(asRequested, top, 1f, true)

        val lowest = encode(MIN_QUALITY, 1f)
        if (lowest.size <= maxBytes) {
            return raiseQuality(maxBytes, MIN_QUALITY, lowest, top, 1f, encode)
        }

        // Quality alone cannot get there: shrink the picture.
        val floorQuality = minOf(SHRINK_QUALITY, top)
        var lo = MIN_SCALE
        var hi = 1f
        var best: ByteArray? = null
        var bestScale = lo
        val smallest = encode(floorQuality, lo)
        if (smallest.size > maxBytes) return EncodedImage(smallest, floorQuality, lo, false)
        best = smallest
        while (hi - lo > SCALE_PRECISION) {
            val mid = (lo + hi) / 2f
            val bytes = encode(floorQuality, mid)
            if (bytes.size <= maxBytes) {
                lo = mid
                best = bytes
                bestScale = mid
            } else {
                hi = mid
            }
        }
        return raiseQuality(maxBytes, floorQuality, best!!, top, bestScale, encode)
    }

    /** Highest quality in ([fitting], [top]] that still fits, at a fixed [scale]. */
    private fun raiseQuality(
        maxBytes: Long,
        fitting: Int,
        fittingBytes: ByteArray,
        top: Int,
        scale: Float,
        encode: (Int, Float) -> ByteArray,
    ): EncodedImage {
        var lo = fitting
        var hi = top
        var best = fittingBytes
        while (hi - lo > 1) {
            val mid = (lo + hi) / 2
            val bytes = encode(mid, scale)
            if (bytes.size <= maxBytes) {
                lo = mid
                best = bytes
            } else {
                hi = mid
            }
        }
        return EncodedImage(best, lo, scale, true)
    }

    private fun shrinkLossless(maxBytes: Long, encode: (Int, Float) -> ByteArray): EncodedImage {
        val full = encode(100, 1f)
        if (full.size <= maxBytes) return EncodedImage(full, 100, 1f, true)
        var lo = MIN_SCALE
        var hi = 1f
        val smallest = encode(100, lo)
        if (smallest.size > maxBytes) return EncodedImage(smallest, 100, lo, false)
        var best = smallest
        var bestScale = lo
        while (hi - lo > SCALE_PRECISION) {
            val mid = (lo + hi) / 2f
            val bytes = encode(100, mid)
            if (bytes.size <= maxBytes) {
                lo = mid
                best = bytes
                bestScale = mid
            } else {
                hi = mid
            }
        }
        return EncodedImage(best, 100, bestScale, true)
    }
}
