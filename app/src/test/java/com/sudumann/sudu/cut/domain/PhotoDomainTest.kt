package com.sudumann.sudu.cut.domain

import com.sudumann.sudu.cut.domain.model.CropRatio
import com.sudumann.sudu.cut.domain.model.CropState
import com.sudumann.sudu.cut.domain.model.FrameStyle
import com.sudumann.sudu.cut.domain.model.PhotoAdjust
import com.sudumann.sudu.cut.domain.model.PhotoEffect
import com.sudumann.sudu.cut.domain.model.PhotoFrame
import com.sudumann.sudu.cut.domain.photo.ColorMath
import com.sudumann.sudu.cut.domain.photo.CropMath
import com.sudumann.sudu.cut.domain.photo.FrameMath
import kotlin.math.abs
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoDomainTest {

    private val eps = 1e-4f

    // ---------------------------------------------------------------- crop window

    @Test
    fun originalRatioAtZoomOneCoversTheWholePhoto() {
        val rect = CropMath.cropRect(CropState(), 4000, 3000)
        assertEquals(0f, rect.left, eps)
        assertEquals(0f, rect.top, eps)
        assertEquals(1f, rect.right, eps)
        assertEquals(1f, rect.bottom, eps)
    }

    @Test
    fun squareWindowOnALandscapePhotoKeepsFullHeight() {
        val rect = CropMath.cropRect(CropState(ratio = CropRatio.SQUARE), 4000, 3000)
        assertEquals(1f, rect.height, eps)
        // 3000 of 4000 pixels wide.
        assertEquals(0.75f, rect.width, eps)
        // Centred.
        assertEquals(0.5f, (rect.left + rect.right) / 2f, eps)
    }

    @Test
    fun wideWindowOnAPortraitPhotoKeepsFullWidth() {
        val rect = CropMath.cropRect(CropState(ratio = CropRatio.RATIO_16_9), 3000, 4000)
        assertEquals(1f, rect.width, eps)
        // 3000 / (16/9) = 1687.5 of 4000 pixels tall.
        assertEquals(1687.5f / 4000f, rect.height, eps)
    }

    @Test
    fun windowAlwaysHasTheRequestedShapeInPixels() {
        for (ratio in CropRatio.entries) {
            for ((w, h) in listOf(4000 to 3000, 3000 to 4000, 1000 to 1000, 4000 to 1000)) {
                val rect = CropMath.cropRect(CropState(ratio = ratio, zoom = 2f), w, h)
                val pixelAspect = rect.width * w / (rect.height * h)
                val expected = ratio.widthOverHeight ?: (w.toFloat() / h)
                assertEquals("$ratio on ${w}x$h", expected, pixelAspect, expected * 0.001f)
            }
        }
    }

    @Test
    fun zoomShrinksTheWindowAndTheCentreStaysInside() {
        val crop = CropState(zoom = 4f, centerX = 0.99f, centerY = 0.01f)
        val rect = CropMath.cropRect(crop, 4000, 3000)
        assertEquals(0.25f, rect.width, eps)
        assertTrue(rect.right <= 1f + eps && rect.left >= -eps)
        assertTrue(rect.bottom <= 1f + eps && rect.top >= -eps)
    }

    @Test
    fun draggingMovesThePhotoSoTheWindowGoesTheOtherWay() {
        val zoomed = CropState(zoom = 2f)
        val moved = CropMath.panned(zoomed, 4000, 3000, dxFraction = 0.2f, dyFraction = 0f)
        // The window is half the photo wide; 20% of it is 10% of the photo, to the left.
        assertEquals(0.5f - 0.1f, moved.centerX, eps)
        assertEquals(0.5f, moved.centerY, eps)
    }

    @Test
    fun draggingPastTheEdgeStopsAtTheEdge() {
        val zoomed = CropState(zoom = 2f)
        val moved = CropMath.panned(zoomed, 4000, 3000, dxFraction = -10f, dyFraction = 10f)
        val rect = CropMath.cropRect(moved, 4000, 3000)
        assertEquals(1f, rect.right, eps)
        assertEquals(0f, rect.top, eps)
    }

    @Test
    fun zoomIsClampedAndKeepsTheCentre() {
        val start = CropState(zoom = 2f, centerX = 0.3f, centerY = 0.6f)
        val centreBefore = CropMath.cropRect(start, 4000, 3000).let { (it.left + it.right) / 2f }
        val zoomedIn = CropMath.zoomed(start, 4000, 3000, 2f)
        assertEquals(4f, zoomedIn.zoom, eps)
        assertEquals(centreBefore, zoomedIn.centerX, eps)
        assertEquals(CropMath.MAX_ZOOM, CropMath.zoomed(start, 4000, 3000, 100f).zoom, eps)
        assertEquals(CropMath.MIN_ZOOM, CropMath.zoomed(start, 4000, 3000, 0.001f).zoom, eps)
    }

    @Test
    fun outputSizeIsTheCropInSourcePixelsAndNeverEnlarged() {
        assertEquals(3000 to 3000, CropMath.outputSize(4000, 3000, CropState(ratio = CropRatio.SQUARE), 0))
        // Rotated a quarter turn: the photo is 3000 x 4000 when cut.
        assertEquals(3000 to 4000, CropMath.outputSize(4000, 3000, CropState(rotation = 90), 0))
        // Smaller than the limit: unchanged.
        assertEquals(4000 to 3000, CropMath.outputSize(4000, 3000, CropState(), 8000))
        // Larger: shrunk, shape kept.
        assertEquals(2000 to 1500, CropMath.outputSize(4000, 3000, CropState(), 2000))
    }

    @Test
    fun aQuarterTurnMovesTheCentreWithThePicture() {
        // A window near the top-left, after a clockwise turn, is near the top-right.
        val before = CropState(zoom = 2f, centerX = 0.25f, centerY = 0.25f)
        val after = CropMath.rotatedClockwise(before, 4000, 3000)
        assertEquals(90, after.rotation)
        assertEquals(0.75f, after.centerX, eps)
        assertEquals(0.25f, after.centerY, eps)
    }

    @Test
    fun fourQuarterTurnsComeBackToTheStart() {
        var crop = CropState(zoom = 2f, centerX = 0.3f, centerY = 0.6f, flipH = true)
        var w = 4000
        var h = 3000
        repeat(4) {
            crop = CropMath.rotatedClockwise(crop, w, h)
            val (nw, nh) = CropMath.rotatedSize(w, h, 90)
            w = nw
            h = nh
        }
        assertEquals(0, crop.rotation)
        assertEquals(0.3f, crop.centerX, 1e-3f)
        assertEquals(0.6f, crop.centerY, 1e-3f)
        assertTrue(crop.flipH)
        assertFalse(crop.flipV)
    }

    @Test
    fun aFlipBeforeAQuarterTurnChangesAxis() {
        val turned = CropMath.rotatedClockwise(CropState(flipH = true), 4000, 3000)
        assertTrue(turned.flipV)
        assertFalse(turned.flipH)
    }

    @Test
    fun flippingMirrorsTheWindowCentre() {
        val flipped = CropMath.flippedHorizontally(CropState(centerX = 0.2f))
        assertTrue(flipped.flipH)
        assertEquals(0.8f, flipped.centerX, eps)
        val back = CropMath.flippedHorizontally(flipped)
        assertFalse(back.flipH)
        assertEquals(0.2f, back.centerX, eps)
    }

    // ---------------------------------------------------------------- colour

    @Test
    fun anUntouchedPhotoHasTheIdentityMatrix() {
        val matrix = ColorMath.photoMatrix(null, PhotoAdjust(), PhotoEffect.NONE, 0.6f)
        assertArrayEquals(ColorMath.IDENTITY, matrix, eps)
    }

    @Test
    fun brightnessAddsAndContrastPivotsOnMidGrey() {
        val brighter = ColorMath.photoMatrix(null, PhotoAdjust(brightness = 0.5f), PhotoEffect.NONE, 0f)
        val out = ColorMath.apply(brighter, 100f, 100f, 100f)
        assertEquals(100f + 0.5f * ColorMath.BRIGHTNESS_RANGE, out[0], 0.01f)

        val punchy = ColorMath.photoMatrix(null, PhotoAdjust(contrast = 0.5f), PhotoEffect.NONE, 0f)
        val grey = ColorMath.apply(punchy, 127.5f, 127.5f, 127.5f)
        assertEquals(127.5f, grey[0], 0.01f) // mid grey does not move
        val dark = ColorMath.apply(punchy, 50f, 50f, 50f)
        assertTrue(dark[0] < 50f) // darks get darker
        val light = ColorMath.apply(punchy, 200f, 200f, 200f)
        assertTrue(light[0] > 200f)
    }

    @Test
    fun fullDesaturationGivesEqualChannels() {
        val matrix = ColorMath.photoMatrix(null, PhotoAdjust(saturation = -1f), PhotoEffect.NONE, 0f)
        val out = ColorMath.apply(matrix, 200f, 80f, 40f)
        assertEquals(out[0], out[1], 0.01f)
        assertEquals(out[1], out[2], 0.01f)
    }

    @Test
    fun warmthShiftsRedUpAndBlueDown() {
        val warm = ColorMath.photoMatrix(null, PhotoAdjust(warmth = 1f), PhotoEffect.NONE, 0f)
        val out = ColorMath.apply(warm, 100f, 100f, 100f)
        assertTrue(out[0] > 100f)
        assertTrue(out[2] < 100f)
        val cool = ColorMath.photoMatrix(null, PhotoAdjust(warmth = -1f), PhotoEffect.NONE, 0f)
        val cold = ColorMath.apply(cool, 100f, 100f, 100f)
        assertTrue(cold[0] < 100f && cold[2] > 100f)
    }

    @Test
    fun concatDoesTheFirstMatrixThenTheSecond() {
        val double = ColorMath.channelGain(2f, 2f, 2f)
        val plusTen = ColorMath.brightness(10f)
        val doubleThenAdd = ColorMath.concat(double, plusTen)
        assertEquals(60f, ColorMath.apply(doubleThenAdd, 25f, 25f, 25f)[0], 0.01f)
        val addThenDouble = ColorMath.concat(plusTen, double)
        assertEquals(70f, ColorMath.apply(addThenDouble, 25f, 25f, 25f)[0], 0.01f)
    }

    @Test
    fun filterMatricesConvertWithoutChangingTheirMeaning() {
        // The mono filter must give equal channels, whatever layout it is stored in.
        val mono = ColorMath.photoMatrix("mono", PhotoAdjust(), PhotoEffect.NONE, 0f)
        val out = ColorMath.apply(mono, 220f, 40f, 90f)
        assertEquals(out[0], out[1], 0.5f)
        assertEquals(out[1], out[2], 0.5f)
        // Sepia leaves red brightest and blue darkest.
        val sepia = ColorMath.photoMatrix("sepia", PhotoAdjust(), PhotoEffect.NONE, 0f)
        val brown = ColorMath.apply(sepia, 120f, 120f, 120f)
        assertTrue(brown[0] > brown[1] && brown[1] > brown[2])
    }

    @Test
    fun matteLiftsBlacksAndOnlyWhenChosen() {
        val none = ColorMath.photoMatrix(null, PhotoAdjust(), PhotoEffect.GRAIN, 1f)
        assertEquals(0f, ColorMath.apply(none, 0f, 0f, 0f)[0], 0.01f)
        val matte = ColorMath.photoMatrix(null, PhotoAdjust(), PhotoEffect.MATTE, 1f)
        assertTrue(ColorMath.apply(matte, 0f, 0f, 0f)[0] > 5f)
        // Whites come down a little.
        assertTrue(ColorMath.apply(matte, 255f, 255f, 255f)[0] < 255f)
    }

    // ---------------------------------------------------------------- frames

    @Test
    fun noFrameLeavesThePhotoAlone() {
        val layout = FrameMath.layout(800, 600, PhotoFrame())
        assertEquals(800, layout.canvasWidth)
        assertEquals(600, layout.canvasHeight)
        assertEquals(0, layout.photoLeft)
    }

    @Test
    fun solidFrameAddsAnEvenBorderMeasuredOnTheShortSide() {
        val layout = FrameMath.layout(800, 600, PhotoFrame(FrameStyle.SOLID, thickness = 0.1f))
        assertEquals(60, layout.photoLeft)
        assertEquals(60, layout.photoTop)
        assertEquals(920, layout.canvasWidth)
        assertEquals(720, layout.canvasHeight)
    }

    @Test
    fun polaroidHasAThickBottom() {
        val layout = FrameMath.layout(800, 600, PhotoFrame(FrameStyle.POLAROID, thickness = 0.1f))
        assertEquals(60, layout.photoLeft)
        val bottom = layout.canvasHeight - layout.photoTop - 600
        assertTrue(bottom > 3 * 60)
        assertEquals(920, layout.canvasWidth)
    }

    @Test
    fun roundedFrameHasRoundedCorners() {
        val layout = FrameMath.layout(800, 600, PhotoFrame(FrameStyle.ROUNDED, thickness = 0.02f))
        assertTrue(layout.cornerRadius > 0f)
        assertTrue(abs(layout.cornerRadius - 0.06f * 600) < 0.01f)
    }
}
