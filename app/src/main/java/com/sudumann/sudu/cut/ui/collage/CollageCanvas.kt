package com.sudumann.sudu.cut.ui.collage

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.unit.dp
import com.sudumann.sudu.cut.data.media.photo.CollageRenderer
import com.sudumann.sudu.cut.domain.collage.CollageMath
import com.sudumann.sudu.cut.domain.model.CollageProject
import com.sudumann.sudu.cut.ui.theme.AccentTeal
import com.sudumann.sudu.cut.ui.theme.Coral
import kotlin.math.min

/**
 * The collage as it will be exported. A tap selects a cell (or swaps, in swap mode); dragging on
 * a cell slides its picture inside it and pinching zooms.
 */
@Composable
fun CollageCanvas(
    project: CollageProject,
    bitmaps: Map<String, Bitmap>,
    selectedIndex: Int?,
    swapMode: Boolean,
    onTapCell: (Int) -> Unit,
    onTransformCell: (index: Int, cellWidth: Float, cellHeight: Float, dx: Float, dy: Float, zoom: Float) -> Unit,
    onTransformEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val renderer = remember { CollageRenderer() }
    val currentProject = rememberUpdatedState(project)

    Box(modifier = modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.Center) {
        Canvas(
            modifier = Modifier
                .aspectRatio(project.ratio.widthOverHeight)
                .pointerInput(Unit) {
                    val slop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val width = size.width.toFloat()
                        val height = size.height.toFloat()
                        val cells = renderer.cellRects(currentProject.value, width, height)
                        val index = CollageMath.cellAt(cells, down.position.x, down.position.y)

                        var travelled = 0f
                        var moved = false
                        do {
                            val event = awaitPointerEvent()
                            if (index >= 0) {
                                val pan = event.calculatePan()
                                val zoom = event.calculateZoom()
                                travelled += pan.getDistance()
                                if (moved || travelled > slop || zoom != 1f) {
                                    moved = true
                                    val cell = cells[index]
                                    onTransformCell(index, cell.width, cell.height, pan.x, pan.y, zoom)
                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                }
                            }
                        } while (event.changes.any { it.pressed })

                        if (moved) onTransformEnd() else onTapCell(index)
                    }
                },
        ) {
            drawIntoCanvas { canvas ->
                renderer.draw(canvas.nativeCanvas, size.width, size.height, project, { bitmaps[it.id] })
            }

            val index = selectedIndex ?: return@Canvas
            val cell = renderer.cellRects(project, size.width, size.height).getOrNull(index) ?: return@Canvas
            val radius = min(project.cornerRadius * min(size.width, size.height), min(cell.width, cell.height) / 2f)
            drawRoundRect(
                color = if (swapMode) AccentTeal else Coral,
                topLeft = Offset(cell.left, cell.top),
                size = Size(cell.width, cell.height),
                cornerRadius = CornerRadius(radius),
                style = Stroke(width = 3.dp.toPx()),
            )
        }
    }
}
