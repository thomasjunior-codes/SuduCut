package com.sudumann.sudu.cut.domain

import com.sudumann.sudu.cut.domain.editor.AudioFades
import com.sudumann.sudu.cut.domain.editor.EditHistory
import com.sudumann.sudu.cut.domain.editor.EditOps
import com.sudumann.sudu.cut.domain.editor.FilterPresets
import com.sudumann.sudu.cut.domain.editor.TimelineMath
import com.sudumann.sudu.cut.domain.model.AudioClip
import com.sudumann.sudu.cut.domain.model.OverlayItem
import com.sudumann.sudu.cut.domain.model.OverlayType
import com.sudumann.sudu.cut.domain.model.Tracks
import com.sudumann.sudu.cut.domain.model.VideoClip
import com.sudumann.sudu.cut.domain.model.VideoProject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorDomainTest {

    private fun clip(id: String, start: Long, end: Long, speed: Float = 1f, total: Long = 0L) =
        VideoClip(id = id, uri = "content://$id", sourceStartMs = start, sourceEndMs = end, speed = speed, totalDurationMs = total)

    private fun project(vararg clips: VideoClip) = VideoProject(
        id = "p", title = "t", tracks = Tracks(video = clips.toList()), updatedAt = 0L,
    )

    private var idCounter = 0
    private fun nextId() = "new${++idCounter}"

    // ---------------------------------------------------------------- TimelineMath

    @Test
    fun locateFindsClipAndOffsetAcrossClips() {
        val clips = listOf(clip("a", 0, 4_000), clip("b", 1_000, 3_000))
        val inFirst = TimelineMath.locate(clips, 1_500)!!
        assertEquals(0, inFirst.index)
        assertEquals(1_500, inFirst.offsetInClipMs)
        val inSecond = TimelineMath.locate(clips, 4_500)!!
        assertEquals(1, inSecond.index)
        assertEquals(500, inSecond.offsetInClipMs)
        assertEquals(1_500, inSecond.sourcePositionMs)
        assertEquals(500, inSecond.playerPositionMs)
    }

    @Test
    fun locateAtOrPastTheEndResolvesToEndOfLastClip() {
        val clips = listOf(clip("a", 0, 4_000), clip("b", 0, 2_000))
        val end = TimelineMath.locate(clips, 99_000)!!
        assertEquals(1, end.index)
        assertEquals(2_000, end.offsetInClipMs)
        assertNull(TimelineMath.locate(emptyList(), 0))
    }

    @Test
    fun speedScalesBetweenTimelineAndPlayerTime() {
        val clips = listOf(clip("a", 0, 10_000, speed = 2f))
        assertEquals(5_000, clips[0].timelineDurationMs)
        assertEquals(2_000, TimelineMath.locate(clips, 1_000)!!.playerPositionMs)
        assertEquals(1_000, TimelineMath.toTimelineMs(clips, 0, 2_000))
    }

    @Test
    fun toTimelineAddsEarlierClips() {
        val clips = listOf(clip("a", 0, 3_000), clip("b", 0, 3_000))
        assertEquals(4_000, TimelineMath.toTimelineMs(clips, 1, 1_000))
    }

    // ---------------------------------------------------------------- split / trim / delete

    @Test
    fun splitKeepsTotalLengthAndSourceContinuity() {
        val p = project(clip("a", 1_000, 9_000))
        val s = EditOps.split(p, 3_000, ::nextId)
        val clips = s.tracks.video
        assertEquals(2, clips.size)
        assertEquals(1_000, clips[0].sourceStartMs)
        assertEquals(4_000, clips[0].sourceEndMs)
        assertEquals(4_000, clips[1].sourceStartMs)
        assertEquals(9_000, clips[1].sourceEndMs)
        assertEquals(p.durationMs, s.durationMs)
    }

    @Test
    fun splitAtDoubleSpeedCutsTheSourceAtTwiceTheTimelineOffset() {
        val p = project(clip("a", 0, 10_000, speed = 2f))
        val s = EditOps.split(p, 2_000, ::nextId)
        assertEquals(4_000, s.tracks.video[0].sourceEndMs)
        assertEquals(4_000, s.tracks.video[1].sourceStartMs)
    }

    @Test
    fun splitTooCloseToAnEdgeDoesNothing() {
        val p = project(clip("a", 0, 5_000))
        assertSame(p, EditOps.split(p, 50, ::nextId))
        assertSame(p, EditOps.split(p, 4_950, ::nextId))
    }

    @Test
    fun trimClampsToTheFileAndMinimumLength() {
        val p = project(clip("a", 1_000, 5_000, total = 8_000))
        val grown = EditOps.trim(p, "a", -500, 20_000).tracks.video[0]
        assertEquals(0, grown.sourceStartMs)
        assertEquals(8_000, grown.sourceEndMs)

        val tiny = EditOps.trim(p, "a", 4_900, 5_000).tracks.video[0]
        assertTrue(tiny.sourceDurationMs >= EditOps.MIN_CLIP_SOURCE_MS)
    }

    @Test
    fun trimWithUnknownFileLengthCannotGrowPastCurrentEnd() {
        val p = project(clip("a", 1_000, 5_000, total = 0))
        val t = EditOps.trim(p, "a", 0, 9_000).tracks.video[0]
        assertEquals(5_000, t.sourceEndMs)
    }

    @Test
    fun lastClipCannotBeDeleted() {
        val one = project(clip("a", 0, 1_000))
        assertSame(one, EditOps.deleteClip(one, "a"))
        val two = project(clip("a", 0, 1_000), clip("b", 0, 1_000))
        assertEquals(listOf("b"), EditOps.deleteClip(two, "a").tracks.video.map { it.id })
    }

    @Test
    fun speedIsClampedAndUnknownIdIsIgnored() {
        val p = project(clip("a", 0, 4_000))
        assertEquals(VideoClip.MAX_SPEED, EditOps.setSpeed(p, "a", 9f).tracks.video[0].speed)
        assertEquals(VideoClip.MIN_SPEED, EditOps.setSpeed(p, "a", 0.01f).tracks.video[0].speed)
        assertSame(p, EditOps.setSpeed(p, "zzz", 2f))
        assertSame(p, EditOps.setSpeed(p, "a", 1f))
    }

    @Test
    fun rotateCyclesThroughQuarterTurns() {
        var p = project(clip("a", 0, 1_000))
        val seen = (1..4).map { p = EditOps.rotateClip(p, "a"); p.tracks.video[0].rotation }
        assertEquals(listOf(90, 180, 270, 0), seen)
    }

    @Test
    fun moveClipReorders() {
        val p = project(clip("a", 0, 1_000), clip("b", 0, 1_000), clip("c", 0, 1_000))
        assertEquals(listOf("b", "c", "a"), EditOps.moveClip(p, "a", 2).tracks.video.map { it.id })
        assertSame(p, EditOps.moveClip(p, "a", 0))
    }

    @Test
    fun displayAspectAccountsForRotation() {
        val c = clip("a", 0, 1_000).copy(widthPx = 1920, heightPx = 1080)
        assertEquals(16f / 9f, c.displayAspect!!, 0.001f)
        assertEquals(9f / 16f, c.copy(rotation = 90).displayAspect!!, 0.001f)
        assertNull(clip("b", 0, 1_000).displayAspect)
    }

    // ---------------------------------------------------------------- overlays and audio

    private fun overlay(id: String, start: Long, end: Long) =
        OverlayItem(id = id, type = OverlayType.TEXT, content = "x", startTimeMs = start, endTimeMs = end)

    @Test
    fun defaultOverlayRangeStaysInsideTheProject() {
        assertEquals(1_000L to 4_000L, EditOps.defaultOverlayRange(10_000, 1_000))
        assertEquals(7_000L to 10_000L, EditOps.defaultOverlayRange(10_000, 9_900))
        val short = EditOps.defaultOverlayRange(1_000, 0)
        assertTrue(short.second <= 1_000 && short.first >= 0)
    }

    @Test
    fun overlayRangeIsClampedToTheProject() {
        val p = project(clip("a", 0, 10_000)).copy(overlays = listOf(overlay("o", 1_000, 2_000)))
        val moved = EditOps.setOverlayRange(p, "o", -500, 99_000).overlays[0]
        assertEquals(0, moved.startTimeMs)
        assertEquals(10_000, moved.endTimeMs)
        val squeezed = EditOps.setOverlayRange(p, "o", 5_000, 5_050).overlays[0]
        assertTrue(squeezed.endTimeMs - squeezed.startTimeMs >= EditOps.MIN_OVERLAY_MS)
    }

    @Test
    fun upsertAndRemoveOverlay() {
        val p = project(clip("a", 0, 10_000))
        val added = EditOps.upsertOverlay(p, overlay("o", 0, 1_000))
        assertEquals(1, added.overlays.size)
        val renamed = EditOps.upsertOverlay(added, overlay("o", 0, 1_000).copy(content = "y"))
        assertEquals(1, renamed.overlays.size)
        assertEquals("y", renamed.overlays[0].content)
        assertTrue(EditOps.removeOverlay(renamed, "o").overlays.isEmpty())
        assertSame(added, EditOps.removeOverlay(added, "missing"))
    }

    @Test
    fun audioMoveAndTrimStayInRange() {
        val audio = AudioClip("m", "content://m", startTimeOnTimelineMs = 0, trimStartMs = 0, trimEndMs = 4_000, totalDurationMs = 6_000)
        val p = project(clip("a", 0, 10_000)).copy(tracks = Tracks(video = listOf(clip("a", 0, 10_000)), audio = listOf(audio)))
        assertEquals(9_500, EditOps.moveAudio(p, "m", 50_000).tracks.audio[0].startTimeOnTimelineMs)
        assertEquals(0, EditOps.moveAudio(p, "m", -10).tracks.audio[0].startTimeOnTimelineMs)
        assertEquals(6_000, EditOps.trimAudio(p, "m", 0, 99_000).tracks.audio[0].trimEndMs)
    }

    @Test
    fun audioFadesRampLinearly() {
        val clip = AudioClip("m", "u", 0, 0, 10_000, volume = 0.8f, fadeInMs = 2_000, fadeOutMs = 2_000)
        assertEquals(0f, AudioFades.gainAt(clip, 0), 0.001f)
        assertEquals(0.4f, AudioFades.gainAt(clip, 1_000), 0.001f)
        assertEquals(0.8f, AudioFades.gainAt(clip, 5_000), 0.001f)
        assertEquals(0.4f, AudioFades.gainAt(clip, 9_000), 0.001f)
        assertEquals(0f, AudioFades.gainAt(clip, 10_500), 0.001f)
    }

    // ---------------------------------------------------------------- history

    @Test
    fun historyUndoRedoAndRedoIsClearedByNewEdit() {
        var h = EditHistory(1)
        h = h.push(2).push(3)
        assertEquals(3, h.present)
        h = h.undo()
        assertEquals(2, h.present)
        assertTrue(h.canRedo)
        h = h.redo()
        assertEquals(3, h.present)
        h = h.undo().push(9)
        assertEquals(9, h.present)
        assertFalse(h.canRedo)
        assertEquals(listOf(1, 2), h.past)
    }

    @Test
    fun historyIgnoresIdenticalPushAndCapsLength() {
        val h = EditHistory(1)
        assertSame(h, h.push(1))
        var capped = EditHistory(0)
        for (i in 1..10) capped = capped.push(i, limit = 3)
        assertEquals(3, capped.past.size)
        assertEquals(10, capped.present)
        assertNotSame(h, h.push(2))
    }

    @Test
    fun livePresentReplacementKeepsUndoStack() {
        val h = EditHistory(1).push(2).replacePresent(5)
        assertEquals(5, h.present)
        assertEquals(listOf(1), h.past)
    }

    // ---------------------------------------------------------------- filters

    @Test
    fun filterIdsAreUniqueAndMatricesAreFourByFour() {
        assertEquals(FilterPresets.all.size, FilterPresets.all.map { it.id }.toSet().size)
        FilterPresets.all.forEach { assertEquals(16, it.matrix.size) }
        assertNull(FilterPresets.byId("nope"))
        assertNull(FilterPresets.byId(null))
    }

    @Test
    fun saturationOneIsIdentityAndZeroIsGreyscale() {
        val identity = FilterPresets.saturation(1f)
        for (i in 0 until 4) for (j in 0 until 4) {
            assertEquals(if (i == j) 1f else 0f, identity[j * 4 + i], 0.0001f)
        }
        val grey = FilterPresets.saturation(0f)
        // Every output row is the same luma mix, so r = g = b for any input.
        assertEquals(grey[0], grey[1], 0.0001f)
        assertEquals(grey[1], grey[2], 0.0001f)
        assertEquals(1f, grey[0] + grey[4] + grey[8], 0.0001f)
    }
}
