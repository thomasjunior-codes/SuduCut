package com.sudumann.sudu.cut.domain

import com.sudumann.sudu.cut.domain.export.ExportMath
import com.sudumann.sudu.cut.domain.export.PixelSize
import com.sudumann.sudu.cut.domain.model.AspectRatio
import com.sudumann.sudu.cut.domain.model.ExportResolution
import com.sudumann.sudu.cut.domain.model.ExportSettings
import com.sudumann.sudu.cut.domain.model.Tracks
import com.sudumann.sudu.cut.domain.model.VideoClip
import com.sudumann.sudu.cut.domain.model.VideoProject
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportMathTest {

    private fun clip(
        durationMs: Long = 10_000,
        width: Int = 1920,
        height: Int = 1080,
        rotation: Int = 0,
    ) = VideoClip(
        id = "c",
        uri = "content://x",
        sourceStartMs = 0,
        sourceEndMs = durationMs,
        rotation = rotation,
        totalDurationMs = durationMs,
        widthPx = width,
        heightPx = height,
    )

    private fun project(
        clips: List<VideoClip> = listOf(clip()),
        ratio: AspectRatio = AspectRatio.ORIGINAL,
        settings: ExportSettings = ExportSettings(),
    ) = VideoProject(
        id = "p",
        title = "t",
        aspectRatio = ratio,
        tracks = Tracks(video = clips),
        updatedAt = 0,
        exportSettings = settings,
    )

    // ---------------------------------------------------------------- output size

    @Test
    fun portraitCanvasKeepsTheShortSideOnWidth() {
        assertEquals(PixelSize(1080, 1920), ExportMath.outputSize(1080, 9f / 16f))
    }

    @Test
    fun landscapeCanvasKeepsTheShortSideOnHeight() {
        assertEquals(PixelSize(1920, 1080), ExportMath.outputSize(1080, 16f / 9f))
    }

    @Test
    fun squareAndFourByFive() {
        assertEquals(PixelSize(720, 720), ExportMath.outputSize(720, 1f))
        assertEquals(PixelSize(1080, 1350), ExportMath.outputSize(1080, 4f / 5f))
    }

    @Test
    fun outputSizesAreAlwaysEven() {
        for (shortSide in listOf(720, 1080, 2160)) {
            for (aspect in listOf(0.5625f, 0.8f, 1f, 1.33333f, 1.7777f, 2.39f, 0.4166f)) {
                val size = ExportMath.outputSize(shortSide, aspect)
                assertEquals("width of $shortSide @ $aspect", 0, size.width % 2)
                assertEquals("height of $shortSide @ $aspect", 0, size.height % 2)
            }
        }
    }

    @Test
    fun veryWideCanvasIsCappedToTheEncoderLimit() {
        val size = ExportMath.outputSize(2160, 2.39f)
        assertTrue(size.width <= ExportMath.MAX_LONG_SIDE_PX)
        // The shape is kept while shrinking.
        assertTrue(abs(size.width.toFloat() / size.height - 2.39f) < 0.02f)
    }

    @Test
    fun garbageAspectFallsBackToSixteenByNine() {
        assertEquals(PixelSize(1920, 1080), ExportMath.outputSize(1080, Float.NaN))
        assertEquals(PixelSize(1920, 1080), ExportMath.outputSize(1080, 0f))
    }

    @Test
    fun canvasAspectUsesTheChosenRatioElseTheFirstClip() {
        assertEquals(1f, ExportMath.canvasAspect(project(ratio = AspectRatio.RATIO_1_1)), 1e-6f)
        assertEquals(1920f / 1080f, ExportMath.canvasAspect(project()), 1e-6f)
        // A clip turned a quarter turn is portrait.
        assertEquals(1080f / 1920f, ExportMath.canvasAspect(project(clips = listOf(clip(rotation = 90)))), 1e-6f)
        // Unknown size falls back to 16:9.
        assertEquals(16f / 9f, ExportMath.canvasAspect(project(clips = listOf(clip(width = 0, height = 0)))), 1e-6f)
    }

    // ---------------------------------------------------------------- blur background

    @Test
    fun noBlurWhenTheClipAlreadyFitsOrIsUnknown() {
        val out = PixelSize(1920, 1080)
        assertNull(ExportMath.blurPlan(16f / 9f, 16f / 9f, out))
        assertNull(ExportMath.blurPlan(1.78f, 16f / 9f, out)) // within 1%
        assertNull(ExportMath.blurPlan(null, 16f / 9f, out))
    }

    @Test
    fun wideClipOnPortraitCanvasGrowsTallerAndKeepsItsWidth() {
        val out = PixelSize(1080, 1920)
        val plan = ExportMath.blurPlan(16f / 9f, 9f / 16f, out)!!
        assertEquals(1f, plan.scaleSharpX, 1e-6f)
        assertEquals((9f / 16f) / (16f / 9f), plan.scaleSharpY, 1e-6f)
        // The sharp frame is brought to output width and 9:16 of the output height.
        assertEquals(1080, plan.prescale.width)
        assertEquals(608, plan.prescale.height)
    }

    @Test
    fun portraitClipOnLandscapeCanvasGrowsWiderAndKeepsItsHeight() {
        val out = PixelSize(1920, 1080)
        val plan = ExportMath.blurPlan(9f / 16f, 16f / 9f, out)!!
        assertEquals((9f / 16f) / (16f / 9f), plan.scaleSharpX, 1e-6f)
        assertEquals(1f, plan.scaleSharpY, 1e-6f)
        assertEquals(1080, plan.prescale.height)
        assertEquals(608, plan.prescale.width)
    }

    @Test
    fun effectOutputHasTheCanvasShape() {
        // The effect outputs prescale / scale; that must match the canvas aspect.
        val out = PixelSize(1080, 1350)
        val clipAspect = 1920f / 1080f
        val plan = ExportMath.blurPlan(clipAspect, 4f / 5f, out)!!
        val effectWidth = plan.prescale.width / plan.scaleSharpX
        val effectHeight = plan.prescale.height / plan.scaleSharpY
        assertEquals(4f / 5f, effectWidth / effectHeight, 0.01f)
    }

    @Test
    fun blurSigmaGrowsWithIntensityAndIsBounded() {
        val out = PixelSize(1080, 1920)
        val soft = ExportMath.blurSigma(out, 0f)
        val strong = ExportMath.blurSigma(out, 1f)
        assertTrue(soft < strong)
        assertTrue(soft >= 2f)
        assertTrue(ExportMath.blurSigma(PixelSize(4000, 4000), 1f) <= 80f)
        // Out-of-range input is clamped, not extrapolated.
        assertEquals(strong, ExportMath.blurSigma(out, 5f), 1e-4f)
    }

    // ---------------------------------------------------------------- solid bars

    @Test
    fun noHoleWhenThereAreNoBars() {
        assertNull(ExportMath.solidHole(16f / 9f, 16f / 9f, PixelSize(1920, 1080)))
        assertNull(ExportMath.solidHole(null, 1f, PixelSize(1080, 1080)))
    }

    @Test
    fun wideClipInSquareCanvasLeavesBarsAboveAndBelow() {
        val hole = ExportMath.solidHole(16f / 9f, 1f, PixelSize(1080, 1080))!!
        assertEquals(0, hole.left)
        assertEquals(1080, hole.right)
        // Content is 1080 x 608, centred: bars of 236 px, hole inset by one pixel.
        assertEquals(236 + 1, hole.top)
        assertEquals(1080 - 236 - 1, hole.bottom)
    }

    @Test
    fun tallClipInSquareCanvasLeavesBarsLeftAndRight() {
        val hole = ExportMath.solidHole(9f / 16f, 1f, PixelSize(1080, 1080))!!
        assertEquals(0, hole.top)
        assertEquals(1080, hole.bottom)
        assertEquals(236 + 1, hole.left)
        assertEquals(1080 - 236 - 1, hole.right)
    }

    @Test
    fun holeIsAlwaysInsideTheFrameAndNonEmpty() {
        val out = PixelSize(1080, 1920)
        for (aspect in listOf(0.3f, 0.5f, 1f, 1.5f, 2.4f, 4f)) {
            val hole = ExportMath.solidHole(aspect, 9f / 16f, out) ?: continue
            assertTrue(hole.left >= 0 && hole.top >= 0)
            assertTrue(hole.right <= out.width && hole.bottom <= out.height)
            assertTrue(hole.right > hole.left && hole.bottom > hole.top)
        }
    }

    // ---------------------------------------------------------------- bitrate and size

    @Test
    fun naturalBitrateScalesWithPixelsAndFrameRate() {
        val hd = ExportMath.naturalVideoBitrate(1920, 1080, 30)
        val hd60 = ExportMath.naturalVideoBitrate(1920, 1080, 60)
        val uhd = ExportMath.naturalVideoBitrate(3840, 2160, 30)
        assertTrue(hd60 > hd)
        assertTrue(uhd > hd)
        assertTrue(hd in 4_000_000..9_000_000)
        assertTrue(ExportMath.naturalVideoBitrate(2, 2, 30) >= 1_000_000)
    }

    @Test
    fun withoutALimitTheNaturalBitrateIsUsed() {
        val plan = ExportMath.plan(project())
        assertFalse(plan.limitedBySize)
        assertFalse(plan.limitUnreachable)
        assertEquals(ExportMath.naturalVideoBitrate(plan.width, plan.height, 30), plan.videoBitrate)
    }

    @Test
    fun aLimitBelowTheNaturalSizeLowersTheBitrate() {
        val natural = ExportMath.plan(project())
        val limited = ExportMath.plan(project(settings = ExportSettings(maxSizeMb = 5)))
        assertTrue(limited.limitedBySize)
        assertFalse(limited.limitUnreachable)
        assertTrue(limited.videoBitrate < natural.videoBitrate)
        // The estimate stays under the limit.
        assertTrue(limited.estimatedBytes <= 5L * 1_048_576)
    }

    @Test
    fun aLimitAboveTheNaturalSizeChangesNothing() {
        val natural = ExportMath.plan(project())
        val roomy = ExportMath.plan(project(settings = ExportSettings(maxSizeMb = 5000)))
        assertFalse(roomy.limitedBySize)
        assertEquals(natural.videoBitrate, roomy.videoBitrate)
    }

    @Test
    fun anImpossiblyTightLimitIsFlaggedAndFloored() {
        val plan = ExportMath.plan(
            project(
                clips = listOf(clip(durationMs = 600_000)),
                settings = ExportSettings(maxSizeMb = 1),
            ),
        )
        assertTrue(plan.limitUnreachable)
        assertTrue(plan.limitedBySize)
        assertEquals(ExportMath.MIN_VIDEO_BITRATE, plan.videoBitrate)
        assertTrue(plan.estimatedBytes > 1_048_576)
    }

    @Test
    fun longerVideosGetLowerBitratesUnderTheSameLimit() {
        fun bitrate(seconds: Long) = ExportMath.plan(
            project(
                clips = listOf(clip(durationMs = seconds * 1000)),
                settings = ExportSettings(maxSizeMb = 20),
            ),
        ).videoBitrate
        assertTrue(bitrate(60) < bitrate(30))
    }

    @Test
    fun resolutionAndFrameRateFeedThePlan() {
        val plan = ExportMath.plan(
            project(
                ratio = AspectRatio.RATIO_9_16,
                settings = ExportSettings(resolution = ExportResolution.P720, fps = 60),
            ),
        )
        assertEquals(720, plan.width)
        assertEquals(1280, plan.height)
        assertEquals(60, plan.fps)
        assertNotNull(plan.estimatedBytes)
        assertTrue(plan.estimatedBytes > 0)
    }

    @Test
    fun anEmptyProjectDoesNotDivideByZero() {
        val plan = ExportMath.plan(project(clips = emptyList(), settings = ExportSettings(maxSizeMb = 10)))
        assertEquals(0L, plan.durationMs)
        assertTrue(plan.videoBitrate > 0)
    }
}
