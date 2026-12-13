package com.sudumann.sudu.cut.domain.photo

import com.sudumann.sudu.cut.domain.editor.FilterPresets
import com.sudumann.sudu.cut.domain.model.PhotoAdjust
import com.sudumann.sudu.cut.domain.model.PhotoEffect

/**
 * Colour work for the photo editor as Android-style colour matrices: 20 numbers, row-major
 * 4 x 5, rows R, G, B, A, columns R, G, B, A and a constant (0..255). Kept free of Android
 * types so the maths can be unit-tested; the renderer hands the result to ColorMatrix.
 */
object ColorMath {

    val IDENTITY: FloatArray = floatArrayOf(
        1f, 0f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f, 0f,
        0f, 0f, 1f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f,
    )

    /** The matrix that does [first] and then [second]. */
    fun concat(first: FloatArray, second: FloatArray): FloatArray {
        val out = FloatArray(20)
        for (row in 0 until 4) {
            for (col in 0 until 5) {
                var sum = 0f
                for (k in 0 until 4) sum += second[row * 5 + k] * first[k * 5 + col]
                if (col == 4) sum += second[row * 5 + 4]
                out[row * 5 + col] = sum
            }
        }
        return out
    }

    /** Applies [matrix] to a colour given as 0..255 channels. Returns r, g, b, a. */
    fun apply(matrix: FloatArray, r: Float, g: Float, b: Float, a: Float = 255f): FloatArray {
        val input = floatArrayOf(r, g, b, a)
        return FloatArray(4) { row ->
            var sum = matrix[row * 5 + 4]
            for (k in 0 until 4) sum += matrix[row * 5 + k] * input[k]
            sum
        }
    }

    /** Converts the 4 x 4 column-major filter matrices of [FilterPresets] to this layout. */
    fun fromColumnMajor4x4(m: FloatArray): FloatArray {
        val out = FloatArray(20)
        for (row in 0 until 4) {
            for (col in 0 until 4) out[row * 5 + col] = m[col * 4 + row]
        }
        return out
    }

    fun saturation(amount: Float): FloatArray {
        val inverse = 1f - amount
        val r = 0.2126f * inverse
        val g = 0.7152f * inverse
        val b = 0.0722f * inverse
        return floatArrayOf(
            r + amount, g, b, 0f, 0f,
            r, g + amount, b, 0f, 0f,
            r, g, b + amount, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        )
    }

    /** Scales every channel by [scale] around mid grey. */
    fun contrast(scale: Float): FloatArray {
        val shift = 127.5f * (1f - scale)
        return floatArrayOf(
            scale, 0f, 0f, 0f, shift,
            0f, scale, 0f, 0f, shift,
            0f, 0f, scale, 0f, shift,
            0f, 0f, 0f, 1f, 0f,
        )
    }

    fun brightness(offset: Float): FloatArray = floatArrayOf(
        1f, 0f, 0f, 0f, offset,
        0f, 1f, 0f, 0f, offset,
        0f, 0f, 1f, 0f, offset,
        0f, 0f, 0f, 1f, 0f,
    )

    fun channelGain(r: Float, g: Float, b: Float): FloatArray = floatArrayOf(
        r, 0f, 0f, 0f, 0f,
        0f, g, 0f, 0f, 0f,
        0f, 0f, b, 0f, 0f,
        0f, 0f, 0f, 1f, 0f,
    )

    /** Lifts the blacks and softens the contrast, the "matte" look. */
    fun matte(strength: Float): FloatArray {
        val s = strength.coerceIn(0f, 1f)
        val scale = 1f - 0.18f * s
        val lift = 255f * 0.07f * s
        return concat(
            floatArrayOf(
                scale, 0f, 0f, 0f, lift,
                0f, scale, 0f, 0f, lift,
                0f, 0f, scale, 0f, lift,
                0f, 0f, 0f, 1f, 0f,
            ),
            saturation(1f - 0.15f * s),
        )
    }

    /**
     * Everything that is only a colour change, in the order the user thinks of it: the filter,
     * then the Adjust sliders, then the matte effect. Returns the identity for an untouched photo.
     */
    fun photoMatrix(
        filterId: String?,
        adjust: PhotoAdjust,
        effect: PhotoEffect,
        effectStrength: Float,
    ): FloatArray {
        var result = IDENTITY
        FilterPresets.byId(filterId)?.let { result = concat(result, fromColumnMajor4x4(it.matrix)) }
        if (adjust.saturation != 0f) {
            result = concat(result, saturation((1f + adjust.saturation).coerceIn(0f, 2f)))
        }
        if (adjust.contrast != 0f) {
            result = concat(result, contrast((1f + adjust.contrast).coerceIn(0f, 2f)))
        }
        if (adjust.warmth != 0f) {
            val w = adjust.warmth.coerceIn(-1f, 1f)
            result = concat(result, channelGain(1f + 0.18f * w, 1f + 0.02f * w, 1f - 0.18f * w))
        }
        if (adjust.brightness != 0f) {
            result = concat(result, brightness(adjust.brightness.coerceIn(-1f, 1f) * BRIGHTNESS_RANGE))
        }
        if (effect == PhotoEffect.MATTE) result = concat(result, matte(effectStrength))
        return result
    }

    /** Brightness slider at its extreme adds or removes this much, on the 0..255 scale. */
    const val BRIGHTNESS_RANGE = 80f
}
