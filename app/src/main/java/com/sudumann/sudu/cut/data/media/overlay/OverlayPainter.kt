package com.sudumann.sudu.cut.data.media.overlay

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import com.sudumann.sudu.cut.domain.model.OverlayItem
import com.sudumann.sudu.cut.domain.model.OverlayType
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Draws text, stickers and picture-in-picture photos onto an Android canvas.
 *
 * One painter serves both the live preview and the export, so an overlay is laid out
 * identically in both. Sizes are fractions of the canvas width, which is what makes a
 * 360 dp preview and a 3840 px export agree.
 *
 * Not thread-safe: keep one instance per thread (the exporter creates its own).
 */
class OverlayPainter {

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val emojiPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xFFFFFFFF.toInt()
    }
    private val clipPath = Path()
    private val rect = RectF()

    /** Unrotated size of [item] on a canvas [canvasWidth] wide, or null if it cannot be drawn yet. */
    fun measure(item: OverlayItem, canvasWidth: Float, pip: Bitmap?): Pair<Float, Float>? =
        when (item.type) {
            OverlayType.TEXT -> {
                configureText(item, canvasWidth)
                val lines = item.content.split('\n')
                val widest = lines.maxOf { textPaint.measureText(it) }
                Pair(widest, lineHeight() * lines.size)
            }
            OverlayType.STICKER -> {
                configureEmoji(item, canvasWidth)
                Pair(emojiPaint.measureText(item.content), emojiPaint.descent() - emojiPaint.ascent())
            }
            OverlayType.PIP -> pip?.let {
                val width = PIP_WIDTH_FRACTION * canvasWidth * item.scale
                Pair(width, width * it.height / it.width)
            }
        }

    /** Draws every item that is visible at [timeMs]. Items are drawn in list order, last on top. */
    fun drawVisible(
        canvas: Canvas,
        width: Float,
        height: Float,
        items: List<OverlayItem>,
        timeMs: Long,
        pipFor: (String) -> Bitmap?,
    ) {
        for (item in items) {
            if (item.isVisibleAt(timeMs)) draw(canvas, width, height, item, pipFor)
        }
    }

    fun draw(canvas: Canvas, width: Float, height: Float, item: OverlayItem, pipFor: (String) -> Bitmap?) {
        val centerX = item.xPercent / 100f * width
        val centerY = item.yPercent / 100f * height
        canvas.save()
        canvas.translate(centerX, centerY)
        canvas.rotate(item.rotation)
        when (item.type) {
            OverlayType.TEXT -> drawText(canvas, item, width)
            OverlayType.STICKER -> drawEmoji(canvas, item, width)
            OverlayType.PIP -> pipFor(item.content)?.let { drawPip(canvas, item, width, it) }
        }
        canvas.restore()
    }

    // ---------------------------------------------------------------- text

    private fun configureText(item: OverlayItem, canvasWidth: Float) {
        textPaint.textSize = max(1f, TEXT_SIZE_FRACTION * canvasWidth * item.scale)
        textPaint.color = item.colorArgb.toInt()
        val size = textPaint.textSize
        textPaint.setShadowLayer(size * 0.08f, 0f, size * 0.04f, SHADOW_COLOR)
    }

    private fun lineHeight(): Float = (textPaint.descent() - textPaint.ascent()) * 1.08f

    private fun drawText(canvas: Canvas, item: OverlayItem, canvasWidth: Float) {
        configureText(item, canvasWidth)
        val lines = item.content.split('\n')
        val height = lineHeight() * lines.size
        var baseline = -height / 2f - textPaint.ascent()
        for (line in lines) {
            canvas.drawText(line, 0f, baseline, textPaint)
            baseline += lineHeight()
        }
    }

    // ---------------------------------------------------------------- stickers

    private fun configureEmoji(item: OverlayItem, canvasWidth: Float) {
        emojiPaint.textSize = max(1f, STICKER_SIZE_FRACTION * canvasWidth * item.scale)
    }

    private fun drawEmoji(canvas: Canvas, item: OverlayItem, canvasWidth: Float) {
        configureEmoji(item, canvasWidth)
        val baseline = -(emojiPaint.ascent() + emojiPaint.descent()) / 2f
        canvas.drawText(item.content, 0f, baseline, emojiPaint)
    }

    // ---------------------------------------------------------------- picture in picture

    private fun drawPip(canvas: Canvas, item: OverlayItem, canvasWidth: Float, bitmap: Bitmap) {
        val width = PIP_WIDTH_FRACTION * canvasWidth * item.scale
        val height = width * bitmap.height / bitmap.width
        rect.set(-width / 2f, -height / 2f, width / 2f, height / 2f)
        val radius = width * 0.06f
        clipPath.reset()
        clipPath.addRoundRect(rect, radius, radius, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(clipPath)
        canvas.drawBitmap(bitmap, null, rect, bitmapPaint)
        canvas.restore()
        borderPaint.strokeWidth = max(2f, width * 0.012f)
        canvas.drawRoundRect(rect, radius, radius, borderPaint)
    }

    // ---------------------------------------------------------------- hit testing

    /** True if the canvas point ([x], [y]) lies inside the rotated box of [item]. */
    fun contains(
        item: OverlayItem,
        canvasWidth: Float,
        canvasHeight: Float,
        x: Float,
        y: Float,
        pip: Bitmap?,
        slopPx: Float = 0f,
    ): Boolean {
        val (w, h) = measure(item, canvasWidth, pip) ?: return false
        val dx = x - item.xPercent / 100f * canvasWidth
        val dy = y - item.yPercent / 100f * canvasHeight
        val radians = Math.toRadians(-item.rotation.toDouble())
        val localX = (dx * cos(radians) - dy * sin(radians)).toFloat()
        val localY = (dx * sin(radians) + dy * cos(radians)).toFloat()
        return kotlin.math.abs(localX) <= w / 2f + slopPx && kotlin.math.abs(localY) <= h / 2f + slopPx
    }

    companion object {
        const val TEXT_SIZE_FRACTION = 0.07f
        const val STICKER_SIZE_FRACTION = 0.16f
        const val PIP_WIDTH_FRACTION = 0.40f
        private const val SHADOW_COLOR = 0x99000000.toInt()
    }
}
