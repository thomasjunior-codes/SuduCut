package com.sudumann.sudu.cut.ui

import com.sudumann.sudu.cut.domain.model.OverlayItem
import com.sudumann.sudu.cut.domain.model.OverlayType
import com.sudumann.sudu.cut.domain.model.Tracks
import com.sudumann.sudu.cut.domain.model.VideoClip
import com.sudumann.sudu.cut.domain.model.VideoProject
import com.sudumann.sudu.cut.ui.editor.timeline.TimelineGeometry
import com.sudumann.sudu.cut.ui.editor.timeline.TimelineHit
import com.sudumann.sudu.cut.ui.editor.timeline.TimelineHitTester
import com.sudumann.sudu.cut.ui.editor.timeline.TimelineRows
import com.sudumann.sudu.cut.ui.editor.timeline.rulerStepMs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineGeometryTest {

    private val rows = TimelineRows.forDensity(1f)
    private val clips = listOf(
        VideoClip("a", "u1", 0, 4_000),
        VideoClip("b", "u2", 0, 6_000),
    )
    private val overlay = OverlayItem("o", OverlayType.TEXT, "hi", 1_000, 3_000)
    private val project = VideoProject(
        id = "p", title = "t", tracks = Tracks(video = clips), overlays = listOf(overlay), updatedAt = 0,
    )

    // 100 px per second -> 0.1 px/ms; viewport 400 px, playhead (centre) at x = 200.
    // At position 0: clip a spans x 200..600, clip b 600..1200 (10 s in total).
    private fun geometry(positionMs: Long = 0) = TimelineGeometry(400f, 0.1f, positionMs)

    private fun hit(x: Float, y: Float, positionMs: Long = 0, selectedClip: String? = null, selectedOverlay: String? = null) =
        TimelineHitTester.hit(project, geometry(positionMs), rows, selectedClip, selectedOverlay, x, y, handlePx = 20f, addButtonPx = 48f)

    private val videoY get() = rows.videoTop + rows.videoHeight / 2

    @Test
    fun timeAndXAreInverses() {
        val g = geometry(2_000)
        assertEquals(200f, g.xOf(2_000), 0.001f)
        assertEquals(300f, g.xOf(3_000), 0.001f)
        assertEquals(3_000, g.timeAt(300f))
    }

    @Test
    fun tapOnAClipBodyHitsThatClip() {
        assertEquals(TimelineHit.Clip("a"), hit(210f, videoY))
        assertEquals(TimelineHit.Clip("b"), hit(700f, videoY))
    }

    @Test
    fun selectedClipHandlesWinOverBodies() {
        assertEquals(TimelineHit.ClipHandle("a", isStart = true), hit(205f, videoY, selectedClip = "a"))
        assertEquals(TimelineHit.ClipHandle("a", isStart = false), hit(595f, videoY, selectedClip = "a"))
        // Unselected clips have no handles.
        assertEquals(TimelineHit.Clip("a"), hit(205f, videoY))
    }

    @Test
    fun spaceAfterTheLastClipIsTheAddButton() {
        assertEquals(TimelineHit.AddClip, hit(1210f, videoY))
        assertEquals(TimelineHit.Empty, hit(1300f, videoY))
    }

    @Test
    fun overlayRowHitsBodyAndHandles() {
        val y = rows.overlayTop + rows.overlayHeight / 2
        // Overlay (1 s to 3 s) spans x 300..500 at position 0.
        assertEquals(TimelineHit.Overlay("o"), hit(380f, y))
        assertEquals(TimelineHit.OverlayHandle("o", true), hit(302f, y, selectedOverlay = "o"))
        assertEquals(TimelineHit.Empty, hit(250f, y))
    }

    @Test
    fun scrollingMovesTheContentUnderThePlayhead() {
        // Position 4 s: the playhead is exactly on the boundary between the two clips.
        val atBoundary = hit(201f, videoY, positionMs = 4_000)
        assertEquals(TimelineHit.Clip("b"), atBoundary)
        assertEquals(TimelineHit.Clip("a"), hit(199f, videoY, positionMs = 4_000))
    }

    @Test
    fun rulerStepGrowsAsTheViewZoomsOut() {
        val zoomedIn = rulerStepMs(0.4f, minPx = 64f)
        val zoomedOut = rulerStepMs(0.01f, minPx = 64f)
        assertTrue(zoomedIn < zoomedOut)
        assertTrue(zoomedIn * 0.4f >= 64f)
    }
}
