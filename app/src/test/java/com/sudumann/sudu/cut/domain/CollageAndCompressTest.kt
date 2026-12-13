package com.sudumann.sudu.cut.domain

import com.sudumann.sudu.cut.domain.collage.CollageLayouts
import com.sudumann.sudu.cut.domain.collage.CollageMath
import com.sudumann.sudu.cut.domain.export.ImageCompressor
import com.sudumann.sudu.cut.domain.model.CollagePhoto
import com.sudumann.sudu.cut.domain.model.CollageRatio
import kotlin.math.abs
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CollageAndCompressTest {

    private val eps = 1e-3f

    // ---------------------------------------------------------------- layouts

    @Test
    fun everyPhotoCountHasLayoutsWithTheRightNumberOfCells() {
        for (count in 2..9) {
            val layouts = CollageLayouts.forCount(count)
            assertTrue("layouts for $count", layouts.isNotEmpty())
            layouts.forEach { assertEquals("${it.id} for $count", count, it.cells.size) }
        }
    }

    @Test
    fun layoutIdsAreUniqueAndLookupFallsBack() {
        for (count in 2..9) {
            val ids = CollageLayouts.forCount(count).map { it.id }
            assertEquals(ids.size, ids.toSet().size)
        }
        assertEquals(CollageLayouts.forCount(4).first().id, CollageLayouts.find(4, "no-such-layout").id)
        val second = CollageLayouts.forCount(4)[1]
        assertEquals(second.id, CollageLayouts.find(4, second.id).id)
    }

    @Test
    fun cellsTileTheCanvasWithoutOverlapOrHoles() {
        for (count in 2..9) {
            for (layout in CollageLayouts.forCount(count)) {
                val area = layout.cells.sumOf { (it.width * it.height).toDouble() }
                assertEquals("${layout.id} area for $count", 1.0, area, 1e-3)
                // No two cells overlap.
                for (i in layout.cells.indices) for (j in i + 1 until layout.cells.size) {
                    val a = layout.cells[i]
                    val b = layout.cells[j]
                    val overlapW = minOf(a.right, b.right) - maxOf(a.left, b.left)
                    val overlapH = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
                    assertFalse("${layout.id} cells $i/$j overlap", overlapW > 1e-4f && overlapH > 1e-4f)
                }
            }
        }
    }

    // ---------------------------------------------------------------- cell geometry

    @Test
    fun gapBetweenNeighboursAndBorderAreExact() {
        val layout = CollageLayouts.find(2, "c1-1") // two cells side by side
        val cells = CollageMath.cellRects(layout, 1000f, 500f, border = 20f, gap = 10f)
        assertEquals(20f, cells[0].left, eps)
        assertEquals(20f, cells[0].top, eps)
        assertEquals(980f, cells[1].right, eps)
        assertEquals(480f, cells[1].bottom, eps)
        assertEquals(10f, cells[1].left - cells[0].right, eps)
        // The two cells are the same size.
        assertEquals(cells[0].width, cells[1].width, eps)
    }

    @Test
    fun noGapAndNoBorderFillsTheCanvas() {
        val layout = CollageLayouts.find(4, "r2-2")
        val cells = CollageMath.cellRects(layout, 800f, 800f, border = 0f, gap = 0f)
        assertEquals(400f, cells[0].width, eps)
        assertEquals(400f, cells[3].right - cells[3].left, eps)
        assertEquals(800f, cells[3].right, eps)
    }

    @Test
    fun cellAtFindsTheCellUnderAPoint() {
        val layout = CollageLayouts.find(2, "c1-1")
        val cells = CollageMath.cellRects(layout, 1000f, 500f, 0f, 0f)
        assertEquals(0, CollageMath.cellAt(cells, 100f, 100f))
        assertEquals(1, CollageMath.cellAt(cells, 900f, 100f))
        assertEquals(-1, CollageMath.cellAt(cells, 2000f, 100f))
    }

    @Test
    fun canvasSizeFollowsTheRatioWithTheLongSideAtTheLimit() {
        assertEquals(1000, CollageMath.canvasSize(CollageRatio.SQUARE, 1000).width)
        val portrait = CollageMath.canvasSize(CollageRatio.RATIO_9_16, 1920)
        assertEquals(1920, portrait.height)
        assertEquals(1080, portrait.width)
        val landscape = CollageMath.canvasSize(CollageRatio.RATIO_16_9, 1920)
        assertEquals(1920, landscape.width)
        assertEquals(1080, landscape.height)
    }

    // ---------------------------------------------------------------- what a cell shows

    @Test
    fun aCellIsAlwaysFilledAndKeepsItsShape() {
        for ((pw, ph) in listOf(4000f to 3000f, 3000f to 4000f, 1000f to 1000f)) {
            for ((cw, ch) in listOf(300f to 300f, 400f to 200f, 200f to 400f)) {
                val rect = CollageMath.sourceRect(cw, ch, pw, ph, zoom = 1f, panX = 0f, panY = 0f)
                assertEquals(cw / ch, rect.width / rect.height, 1e-3f)
                assertTrue(rect.left >= -eps && rect.top >= -eps)
                assertTrue(rect.right <= pw + eps && rect.bottom <= ph + eps)
            }
        }
    }

    @Test
    fun zoomShrinksTheWindowAndPanStaysInsideThePhoto() {
        val full = CollageMath.sourceRect(300f, 300f, 4000f, 3000f, 1f, 0f, 0f)
        val zoomed = CollageMath.sourceRect(300f, 300f, 4000f, 3000f, 2f, 1f, -1f)
        assertEquals(full.width / 2f, zoomed.width, eps)
        assertEquals(4000f, zoomed.right, 0.01f) // pushed to the right edge
        assertEquals(0f, zoomed.top, 0.01f) // and the top edge
        // Out-of-range pan is clamped.
        val wild = CollageMath.sourceRect(300f, 300f, 4000f, 3000f, 2f, 9f, 9f)
        assertTrue(wild.right <= 4000f + eps && wild.bottom <= 3000f + eps)
    }

    @Test
    fun draggingRightShowsMoreOfTheLeft() {
        val photo = CollagePhoto("p", "uri", zoom = 2f)
        val moved = CollageMath.panned(photo, 300f, 300f, 4000f, 3000f, dx = 60f, dy = 0f)
        assertTrue(moved.panX < 0f)
        assertEquals(0f, moved.panY, eps)
    }

    @Test
    fun aPictureThatJustFitsCannotBePannedAcrossTheShortAxis() {
        // A square photo in a square cell at zoom 1 has no room to move at all.
        val photo = CollagePhoto("p", "uri", zoom = 1f)
        val moved = CollageMath.panned(photo, 300f, 300f, 1000f, 1000f, dx = 50f, dy = 50f)
        assertEquals(0f, moved.panX, eps)
        assertEquals(0f, moved.panY, eps)
    }

    @Test
    fun zoomIsClamped() {
        val photo = CollagePhoto("p", "uri")
        assertEquals(CollageMath.MAX_ZOOM, CollageMath.zoomed(photo, 100f).zoom, eps)
        assertEquals(CollageMath.MIN_ZOOM, CollageMath.zoomed(photo, 0.01f).zoom, eps)
    }

    @Test
    fun swappingExchangesTwoEntriesOnly() {
        val list = listOf("a", "b", "c", "d")
        assertEquals(listOf("a", "d", "c", "b"), CollageMath.swapped(list, 1, 3))
        assertEquals(list, CollageMath.swapped(list, 2, 2))
        assertEquals(list, CollageMath.swapped(list, 0, 9))
    }

    // ---------------------------------------------------------------- compress to size

    /** A made-up encoder: size grows with the pixel count and with quality, like a real one. */
    private fun fakeEncoder(fullSizeAtTop: Int, counter: IntArray? = null): (Int, Float) -> ByteArray =
        { quality, scale ->
            counter?.let { it[0]++ }
            val size = fullSizeAtTop * scale.pow(2) * (quality / 100f).pow(1.5f)
            ByteArray(size.toInt().coerceAtLeast(1))
        }

    @Test
    fun aPictureThatAlreadyFitsIsLeftAlone() {
        val result = ImageCompressor.compressToSize(2_000_000, 90, true, fakeEncoder(1_000_000))
        assertEquals(90, result.quality)
        assertEquals(1f, result.scale, 0f)
        assertTrue(result.fitsLimit)
    }

    @Test
    fun qualityIsLoweredBeforeThePictureIsShrunk() {
        val result = ImageCompressor.compressToSize(600_000, 95, true, fakeEncoder(1_000_000))
        assertTrue(result.fitsLimit)
        assertEquals(1f, result.scale, 0f)
        assertTrue(result.quality in ImageCompressor.MIN_QUALITY until 95)
        assertTrue(result.bytes.size <= 600_000)
    }

    @Test
    fun theChosenQualityIsTheHighestThatFits() {
        val limit = 600_000L
        val result = ImageCompressor.compressToSize(limit, 95, true, fakeEncoder(1_000_000))
        // One notch higher must not fit (otherwise the search stopped too early).
        val oneHigher = fakeEncoder(1_000_000)(result.quality + 1, 1f)
        assertTrue(oneHigher.size > limit)
    }

    @Test
    fun theSearchUsesFewEncodes() {
        val counter = intArrayOf(0)
        ImageCompressor.compressToSize(300_000, 95, true, fakeEncoder(1_000_000, counter))
        assertTrue("took ${counter[0]} encodes", counter[0] <= 20)
    }

    @Test
    fun whenQualityIsNotEnoughThePictureIsShrunkAndQualityRaisedAgain() {
        // Even at the lowest quality the full-size picture is far above the limit.
        val limit = 50_000L
        val result = ImageCompressor.compressToSize(limit, 95, true, fakeEncoder(1_000_000))
        assertTrue(result.fitsLimit)
        assertTrue(result.scale < 1f)
        assertTrue(result.bytes.size <= limit)
        // Close to the limit, not wastefully small.
        assertTrue(result.bytes.size > limit * 0.5)
        assertTrue(result.quality >= ImageCompressor.SHRINK_QUALITY)
    }

    @Test
    fun losslessFormatsOnlyShrinkTheSize() {
        val result = ImageCompressor.compressToSize(100_000, 100, false, fakeEncoder(1_000_000))
        assertTrue(result.fitsLimit)
        assertTrue(result.scale < 1f)
        assertEquals(100, result.quality)
        assertTrue(result.bytes.size <= 100_000)
        assertTrue(result.bytes.size > 60_000)
    }

    @Test
    fun anImpossibleLimitReturnsTheSmallestAttemptAndSaysSo() {
        val result = ImageCompressor.compressToSize(1, 95, true, fakeEncoder(1_000_000))
        assertFalse(result.fitsLimit)
        assertTrue(result.scale <= ImageCompressor.MIN_SCALE + 1e-4f)
    }

    @Test
    fun tighterLimitsNeverGiveBiggerFiles() {
        var previous = Int.MAX_VALUE
        for (limit in listOf(900_000L, 600_000L, 300_000L, 100_000L, 30_000L)) {
            val size = ImageCompressor.compressToSize(limit, 95, true, fakeEncoder(1_000_000)).bytes.size
            assertTrue("limit $limit gave $size after $previous", size <= previous)
            assertNotEquals(0, size)
            previous = size
        }
        assertTrue(abs(previous - 30_000) < 30_000)
    }
}
