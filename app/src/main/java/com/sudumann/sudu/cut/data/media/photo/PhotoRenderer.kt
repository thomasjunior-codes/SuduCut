package com.sudumann.sudu.cut.data.media.photo

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.sudumann.sudu.cut.data.media.overlay.OverlayPainter
import com.sudumann.sudu.cut.domain.model.CropState
import com.sudumann.sudu.cut.domain.model.FrameStyle
import com.sudumann.sudu.cut.domain.model.OverlayType
import com.sudumann.sudu.cut.domain.model.PhotoEffect
import com.sudumann.sudu.cut.domain.model.PhotoProject
import com.sudumann.sudu.cut.domain.photo.ColorMath
import com.sudumann.sudu.cut.domain.photo.CropMath
import com.sudumann.sudu.cut.domain.photo.FrameMath
import java.util.Random
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Turns a [PhotoProject] and its source picture into the finished bitmap: crop (with rotation and
 * flips), colour (filter, Adjust sliders, matte), effect, vignette, frame and, for the export,
 * the text and stickers.
 *
 * The live preview and the export call the same [render] with different sizes, which is what
 * makes the two agree. Create one per render; it holds no state worth sharing between threads.
 */
class PhotoRenderer {

    private val overlayPainter by lazy { OverlayPainter() }

    /**
     * @param maxEdge longest side of the result before the frame is added, in pixels; 0 = no limit
     * @param withOverlays draw the text and stickers too (the preview draws them as a live layer)
     */
    fun render(source: Bitmap, project: PhotoProject, maxEdge: Int, withOverlays: Boolean): Bitmap {
        val photo = renderPhoto(source, project, maxEdge)
        val layout = FrameMath.layout(photo.width, photo.height, project.frame)

        val result = if (project.frame.style == FrameStyle.NONE) {
            photo
        } else {
            val framed = Bitmap.createBitmap(layout.canvasWidth, layout.canvasHeight, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(framed)
            canvas.drawColor(project.frame.colorArgb.toInt())
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            if (layout.cornerRadius > 0f) {
                // Draw through a shader so the rounded edge is anti-aliased.
                val shader = BitmapShader(photo, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                shader.setLocalMatrix(Matrix().apply { setTranslate(layout.photoLeft.toFloat(), layout.photoTop.toFloat()) })
                paint.shader = shader
                val rect = RectF(
                    layout.photoLeft.toFloat(),
                    layout.photoTop.toFloat(),
                    (layout.photoLeft + photo.width).toFloat(),
                    (layout.photoTop + photo.height).toFloat(),
                )
                canvas.drawRoundRect(rect, layout.cornerRadius, layout.cornerRadius, paint)
            } else {
                canvas.drawBitmap(photo, layout.photoLeft.toFloat(), layout.photoTop.toFloat(), paint)
            }
            photo.recycle()
            framed
        }

        if (withOverlays) {
            val canvas = Canvas(result)
            val width = result.width.toFloat()
            val height = result.height.toFloat()
            project.overlays
                .filter { it.type != OverlayType.PIP }
                .forEach { overlayPainter.draw(canvas, width, height, it) { null } }
        }
        return result
    }

    // ---------------------------------------------------------------- the photo itself

    private fun renderPhoto(source: Bitmap, project: PhotoProject, maxEdge: Int): Bitmap {
        val crop = project.crop
        val (rotatedW, rotatedH) = CropMath.rotatedSize(source.width, source.height, crop.rotation)
        val rect = CropMath.cropRect(crop, rotatedW, rotatedH)
        val (outW, outH) = CropMath.outputSize(source.width, source.height, crop, maxEdge)

        val photo = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(photo)

        // Source pixels -> upright picture -> crop window -> output pixels.
        val matrix = orientationMatrix(source.width, source.height, crop)
        matrix.postTranslate(-rect.left * rotatedW, -rect.top * rotatedH)
        matrix.postScale(outW / (rect.width * rotatedW), outH / (rect.height * rotatedH))

        val shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        shader.setLocalMatrix(matrix)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG).apply { this.shader = shader }
        val colour = ColorMath.photoMatrix(project.filterId, project.adjust, project.effect, project.effectStrength)
        if (!colour.contentEquals(ColorMath.IDENTITY)) {
            paint.colorFilter = ColorMatrixColorFilter(ColorMatrix(colour))
        }
        canvas.drawRect(0f, 0f, outW.toFloat(), outH.toFloat(), paint)

        applyEffect(photo, canvas, project.effect, project.effectStrength.coerceIn(0f, 1f))
        applyVignette(canvas, outW, outH, project.adjust.vignette)
        return photo
    }

    // ---------------------------------------------------------------- effects

    private fun applyEffect(photo: Bitmap, canvas: Canvas, effect: PhotoEffect, strength: Float) {
        val width = photo.width
        val height = photo.height
        when (effect) {
            PhotoEffect.NONE, PhotoEffect.MATTE -> Unit // matte is part of the colour matrix

            PhotoEffect.GRAIN -> {
                val shader = BitmapShader(noiseTile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
                // Keep the grain the same size relative to the picture at any resolution.
                val scale = max(1f, max(width, height) / 900f)
                shader.setLocalMatrix(Matrix().apply { setScale(scale, scale) })
                val paint = Paint().apply {
                    this.shader = shader
                    xfermode = PorterDuffXfermode(PorterDuff.Mode.OVERLAY)
                    alpha = (strength * 0.55f * 255).roundToInt()
                }
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
            }

            PhotoEffect.GLOW -> {
                val blurred = shrinkSmoothly(photo, max(1, max(width, height) / 18))
                // A tiny picture comes back unshrunk; drawing a bitmap onto itself is undefined.
                if (blurred === photo) return
                val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
                    xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
                    alpha = (strength * 0.75f * 255).roundToInt()
                }
                canvas.drawBitmap(blurred, null, RectF(0f, 0f, width.toFloat(), height.toFloat()), paint)
                if (blurred !== photo) blurred.recycle()
            }

            PhotoEffect.LIGHT_LEAK -> {
                val shader = LinearGradient(
                    width.toFloat(), 0f, width * 0.30f, height * 0.60f,
                    intArrayOf(0xFFFF6E40.toInt(), 0x99FFB74D.toInt(), 0x00FFE082),
                    floatArrayOf(0f, 0.45f, 1f),
                    Shader.TileMode.CLAMP,
                )
                val paint = Paint().apply {
                    this.shader = shader
                    xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
                    alpha = (strength * 0.9f * 255).roundToInt()
                }
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
            }

            PhotoEffect.PIXELATE -> {
                val blocksAlongLongSide = (170f - 140f * strength).roundToInt().coerceAtLeast(16)
                val longest = max(width, height)
                val scale = blocksAlongLongSide.toFloat() / longest
                val smallW = max(1, (width * scale).roundToInt())
                val smallH = max(1, (height * scale).roundToInt())
                val small = Bitmap.createScaledBitmap(photo, smallW, smallH, true)
                canvas.drawBitmap(small, null, RectF(0f, 0f, width.toFloat(), height.toFloat()), Paint())
                small.recycle()
            }
        }
    }

    /** Halves the picture repeatedly until its longest side is [targetEdge]; a cheap blur. */
    private fun shrinkSmoothly(bitmap: Bitmap, targetEdge: Int): Bitmap {
        var current = bitmap
        while (max(current.width, current.height) / 2 >= targetEdge) {
            val next = Bitmap.createScaledBitmap(current, max(1, current.width / 2), max(1, current.height / 2), true)
            if (current !== bitmap) current.recycle()
            current = next
        }
        return current
    }

    private fun applyVignette(canvas: Canvas, width: Int, height: Int, amount: Float) {
        if (amount <= 0f) return
        val alpha = (amount.coerceIn(0f, 1f) * 0.9f * 255).roundToInt()
        val shader = RadialGradient(
            width / 2f, height / 2f, hypot(width.toFloat(), height.toFloat()) / 2f,
            intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Color.argb(alpha, 0, 0, 0)),
            floatArrayOf(0f, 0.42f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), Paint().apply { this.shader = shader })
    }

    companion object {
        /**
         * Maps source pixels to the upright picture: turned clockwise by the crop's rotation,
         * then flipped as seen on screen. Shared with the crop screen so both agree.
         */
        fun orientationMatrix(sourceWidth: Int, sourceHeight: Int, crop: CropState): Matrix {
            val (rotatedW, rotatedH) = CropMath.rotatedSize(sourceWidth, sourceHeight, crop.rotation)
            return Matrix().apply {
                setTranslate(-sourceWidth / 2f, -sourceHeight / 2f)
                postRotate(crop.rotation.toFloat())
                postTranslate(rotatedW / 2f, rotatedH / 2f)
                postScale(
                    if (crop.flipH) -1f else 1f,
                    if (crop.flipV) -1f else 1f,
                    rotatedW / 2f,
                    rotatedH / 2f,
                )
            }
        }

        /** One 256 px tile of grey noise, drawn repeatedly for the grain effect. */
        private val noiseTile: Bitmap by lazy {
            val size = 256
            val random = Random(NOISE_SEED)
            val pixels = IntArray(size * size) {
                val grey = (128 + random.nextGaussian() * 42).roundToInt().coerceIn(0, 255)
                Color.rgb(grey, grey, grey)
            }
            Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
        }

        private const val NOISE_SEED = 20_26L
    }
}

/** Brings an arbitrary rectangle of a photo into view; a small helper for the crop screen. */
fun fitInside(contentWidth: Float, contentHeight: Float, boxWidth: Float, boxHeight: Float): RectF {
    val scale = min(boxWidth / contentWidth, boxHeight / contentHeight)
    val w = contentWidth * scale
    val h = contentHeight * scale
    val left = (boxWidth - w) / 2f
    val top = (boxHeight - h) / 2f
    return RectF(left, top, left + w, top + h)
}
