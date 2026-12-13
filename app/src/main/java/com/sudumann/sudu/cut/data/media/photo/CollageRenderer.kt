package com.sudumann.sudu.cut.data.media.photo

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import com.sudumann.sudu.cut.domain.collage.CollageLayouts
import com.sudumann.sudu.cut.domain.collage.CollageMath
import com.sudumann.sudu.cut.domain.collage.PxRect
import com.sudumann.sudu.cut.domain.model.CollagePhoto
import com.sudumann.sudu.cut.domain.model.CollageProject
import kotlin.math.min

/**
 * Draws a collage. The on-screen preview and the exported bitmap both come through [draw], so a
 * cell shows exactly the same part of its picture in both.
 */
class CollageRenderer {

    private val cellPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = EMPTY_CELL_COLOR }
    private val sourceRect = RectF()
    private val cellRect = RectF()
    private val matrix = Matrix()

    /** The cells of [project] on a canvas of [width] x [height] (used for drawing and hit-testing). */
    fun cellRects(project: CollageProject, width: Float, height: Float): List<PxRect> {
        val short = min(width, height)
        val layout = CollageLayouts.find(project.photos.size, project.layoutId)
        return CollageMath.cellRects(
            layout = layout,
            width = width,
            height = height,
            border = project.border * short,
            gap = project.spacing * short,
        )
    }

    /**
     * @param bitmapFor the picture for a cell, or null if it has not loaded yet (a grey cell is drawn)
     * @param release called after a cell is drawn, so the export can free big pictures one by one
     */
    fun draw(
        canvas: Canvas,
        width: Float,
        height: Float,
        project: CollageProject,
        bitmapFor: (CollagePhoto) -> Bitmap?,
        release: (CollagePhoto, Bitmap) -> Unit = { _, _ -> },
    ) {
        canvas.drawColor(project.backgroundArgb.toInt())
        val short = min(width, height)
        val radius = project.cornerRadius * short
        val cells = cellRects(project, width, height)

        project.photos.forEachIndexed { index, photo ->
            val cell = cells.getOrNull(index) ?: return@forEachIndexed
            cellRect.set(cell.left, cell.top, cell.right, cell.bottom)
            val effectiveRadius = min(radius, min(cell.width, cell.height) / 2f)
            val bitmap = bitmapFor(photo)
            if (bitmap == null) {
                canvas.drawRoundRect(cellRect, effectiveRadius, effectiveRadius, emptyPaint)
                return@forEachIndexed
            }
            val source = CollageMath.sourceRect(
                cellWidth = cell.width,
                cellHeight = cell.height,
                photoWidth = bitmap.width.toFloat(),
                photoHeight = bitmap.height.toFloat(),
                zoom = photo.zoom,
                panX = photo.panX,
                panY = photo.panY,
            )
            sourceRect.set(source.left, source.top, source.right, source.bottom)
            matrix.setRectToRect(sourceRect, cellRect, Matrix.ScaleToFit.FILL)
            val shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            shader.setLocalMatrix(matrix)
            cellPaint.shader = shader
            canvas.drawRoundRect(cellRect, effectiveRadius, effectiveRadius, cellPaint)
            cellPaint.shader = null
            release(photo, bitmap)
        }
    }

    private companion object {
        const val EMPTY_CELL_COLOR = 0xFF3A3A3A.toInt()
    }
}
