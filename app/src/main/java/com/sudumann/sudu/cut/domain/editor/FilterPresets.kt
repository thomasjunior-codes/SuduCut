package com.sudumann.sudu.cut.domain.editor

/**
 * Colour filters as 4x4 RGBA matrices (column-major, the layout OpenGL and Media3's RgbMatrix
 * use). One definition drives the live preview, the export and the photo editor swatches.
 */
data class FilterPreset(val id: String, val matrix: FloatArray) {
    override fun equals(other: Any?): Boolean =
        other is FilterPreset && other.id == id && other.matrix.contentEquals(matrix)

    override fun hashCode(): Int = id.hashCode() * 31 + matrix.contentHashCode()
}

object FilterPresets {

    private const val LUMA_R = 0.2126f
    private const val LUMA_G = 0.7152f
    private const val LUMA_B = 0.0722f

    /** Builds a column-major matrix from three RGB rows. Alpha passes through. */
    private fun rows(
        r: FloatArray,
        g: FloatArray,
        b: FloatArray,
    ): FloatArray = floatArrayOf(
        r[0], g[0], b[0], 0f,
        r[1], g[1], b[1], 0f,
        r[2], g[2], b[2], 0f,
        0f, 0f, 0f, 1f,
    )

    /** s = 0 is greyscale, 1 is unchanged, above 1 is more saturated. */
    fun saturation(s: Float, gain: Float = 1f): FloatArray {
        val inv = 1f - s
        return rows(
            floatArrayOf((inv * LUMA_R + s) * gain, inv * LUMA_G * gain, inv * LUMA_B * gain),
            floatArrayOf(inv * LUMA_R * gain, (inv * LUMA_G + s) * gain, inv * LUMA_B * gain),
            floatArrayOf(inv * LUMA_R * gain, inv * LUMA_G * gain, (inv * LUMA_B + s) * gain),
        )
    }

    private fun channelGain(r: Float, g: Float, b: Float): FloatArray = rows(
        floatArrayOf(r, 0f, 0f),
        floatArrayOf(0f, g, 0f),
        floatArrayOf(0f, 0f, b),
    )

    private fun multiply(a: FloatArray, b: FloatArray): FloatArray {
        // result = a * b, column-major.
        val out = FloatArray(16)
        for (col in 0 until 4) for (row in 0 until 4) {
            var sum = 0f
            for (k in 0 until 4) sum += a[k * 4 + row] * b[col * 4 + k]
            out[col * 4 + row] = sum
        }
        return out
    }

    const val NONE_ID = "none"

    val all: List<FilterPreset> = listOf(
        FilterPreset("mono", saturation(0f)),
        FilterPreset("noir", saturation(0f, gain = 1.18f)),
        FilterPreset(
            "sepia",
            rows(
                floatArrayOf(0.393f, 0.769f, 0.189f),
                floatArrayOf(0.349f, 0.686f, 0.168f),
                floatArrayOf(0.272f, 0.534f, 0.131f),
            ),
        ),
        FilterPreset("warm", channelGain(1.10f, 1.02f, 0.86f)),
        FilterPreset("cool", channelGain(0.88f, 1.0f, 1.14f)),
        FilterPreset("vivid", saturation(1.55f)),
        FilterPreset("fade", saturation(0.65f, gain = 0.94f)),
        FilterPreset("dream", multiply(channelGain(1.07f, 0.97f, 1.07f), saturation(1.2f))),
    )

    fun byId(id: String?): FilterPreset? = id?.let { wanted -> all.firstOrNull { it.id == wanted } }
}
