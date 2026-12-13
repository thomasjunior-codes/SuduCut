package com.sudumann.sudu.cut.domain.collage

import com.sudumann.sudu.cut.domain.photo.NormRect
import kotlin.math.abs

/** A way to cut the canvas into cells. Each cell is a 0..1 rectangle of the canvas. */
data class CollageLayout(val id: String, val cells: List<NormRect>)

/**
 * The grid templates for 2 to 9 photos. A template is described as rows or columns that are
 * split evenly, or as one big "hero" cell next to the rest; the rectangles are worked out here
 * so the picker, the preview and the export all read the same numbers.
 */
object CollageLayouts {

    private sealed interface Spec {
        val id: String
        fun cells(count: Int): List<NormRect>
    }

    /** Rows from top to bottom; row i holds counts[i] cells side by side. */
    private class Rows(val counts: List<Int>) : Spec {
        override val id = "r" + counts.joinToString("-")
        override fun cells(count: Int): List<NormRect> {
            val rowHeight = 1f / counts.size
            return counts.flatMapIndexed { row, perRow ->
                val cellWidth = 1f / perRow
                List(perRow) { col ->
                    NormRect(col * cellWidth, row * rowHeight, (col + 1) * cellWidth, (row + 1) * rowHeight)
                }
            }
        }
    }

    /** Columns from left to right; column i holds counts[i] cells stacked. */
    private class Cols(val counts: List<Int>) : Spec {
        override val id = "c" + counts.joinToString("-")
        override fun cells(count: Int): List<NormRect> {
            val colWidth = 1f / counts.size
            return counts.flatMapIndexed { col, perCol ->
                val cellHeight = 1f / perCol
                List(perCol) { row ->
                    NormRect(col * colWidth, row * cellHeight, (col + 1) * colWidth, (row + 1) * cellHeight)
                }
            }
        }
    }

    /** One tall cell on the left, the others stacked beside it. */
    private data object HeroLeft : Spec {
        override val id = "hl"
        override fun cells(count: Int): List<NormRect> {
            val others = count - 1
            val cellHeight = 1f / others
            return listOf(NormRect(0f, 0f, HERO_SHARE, 1f)) + List(others) { i ->
                NormRect(HERO_SHARE, i * cellHeight, 1f, (i + 1) * cellHeight)
            }
        }
    }

    /** One wide cell on top, the others in a row beneath it. */
    private data object HeroTop : Spec {
        override val id = "ht"
        override fun cells(count: Int): List<NormRect> {
            val others = count - 1
            val cellWidth = 1f / others
            return listOf(NormRect(0f, 0f, 1f, HERO_SHARE)) + List(others) { i ->
                NormRect(i * cellWidth, HERO_SHARE, (i + 1) * cellWidth, 1f)
            }
        }
    }

    private const val HERO_SHARE = 0.6f

    private fun specsFor(count: Int): List<Spec> = when (count) {
        2 -> listOf(Cols(listOf(1, 1)), Rows(listOf(1, 1)))
        3 -> listOf(
            Rows(listOf(1, 2)), Rows(listOf(2, 1)), Cols(listOf(1, 2)), Cols(listOf(2, 1)),
            Cols(listOf(1, 1, 1)), Rows(listOf(1, 1, 1)), HeroLeft, HeroTop,
        )
        4 -> listOf(
            Rows(listOf(2, 2)), Rows(listOf(1, 3)), Rows(listOf(3, 1)), Cols(listOf(1, 3)),
            Cols(listOf(3, 1)), HeroLeft, HeroTop, Cols(listOf(1, 1, 1, 1)),
        )
        5 -> listOf(
            Rows(listOf(2, 3)), Rows(listOf(3, 2)), Rows(listOf(1, 2, 2)), Rows(listOf(2, 1, 2)),
            Cols(listOf(2, 3)), HeroLeft, HeroTop,
        )
        6 -> listOf(
            Rows(listOf(3, 3)), Rows(listOf(2, 2, 2)), Rows(listOf(2, 4)), Cols(listOf(2, 2, 2)),
            Cols(listOf(3, 3)), HeroLeft, HeroTop,
        )
        7 -> listOf(
            Rows(listOf(3, 4)), Rows(listOf(2, 3, 2)), Rows(listOf(1, 3, 3)), Cols(listOf(3, 4)),
            HeroLeft, HeroTop,
        )
        8 -> listOf(
            Rows(listOf(4, 4)), Rows(listOf(3, 2, 3)), Rows(listOf(2, 3, 3)), Rows(listOf(2, 2, 2, 2)),
            Cols(listOf(2, 2, 2, 2)), HeroLeft, HeroTop,
        )
        9 -> listOf(
            Rows(listOf(3, 3, 3)), Rows(listOf(2, 3, 4)), Rows(listOf(2, 2, 2, 3)), Rows(listOf(4, 1, 4)),
            HeroLeft, HeroTop,
        )
        else -> emptyList()
    }

    /** Layouts for exactly [count] photos (2..9). Duplicates (a 2 x 2 grid read either way) are dropped. */
    fun forCount(count: Int): List<CollageLayout> {
        val seen = mutableListOf<List<NormRect>>()
        val result = mutableListOf<CollageLayout>()
        for (spec in specsFor(count)) {
            val cells = spec.cells(count)
            if (cells.size != count) continue
            if (seen.any { same(it, cells) }) continue
            seen += cells
            result += CollageLayout(spec.id, cells)
        }
        return result
    }

    /** The layout with [id] for [count] photos, or the first one if that id does not exist. */
    fun find(count: Int, id: String): CollageLayout {
        val all = forCount(count)
        return all.firstOrNull { it.id == id } ?: all.first()
    }

    private fun same(a: List<NormRect>, b: List<NormRect>): Boolean =
        a.size == b.size && a.indices.all { i ->
            abs(a[i].left - b[i].left) < EPS && abs(a[i].top - b[i].top) < EPS &&
                abs(a[i].right - b[i].right) < EPS && abs(a[i].bottom - b[i].bottom) < EPS
        }

    private const val EPS = 1e-4f
}
