package com.sudumann.sudu.cut.ui.editor.timeline

import com.sudumann.sudu.cut.domain.editor.TimelineMath
import com.sudumann.sudu.cut.domain.model.VideoProject
import kotlin.math.abs

/**
 * Maps between timeline time and screen x for a view whose playhead is fixed at the centre.
 * Plain floats, no Compose, so the hit testing below can be unit-tested.
 */
class TimelineGeometry(
    val viewportWidthPx: Float,
    val pxPerMs: Float,
    val positionMs: Long,
) {
    val centerX: Float get() = viewportWidthPx / 2f

    fun xOf(timeMs: Long): Float = centerX + (timeMs - positionMs) * pxPerMs

    fun timeAt(x: Float): Long = positionMs + ((x - centerX) / pxPerMs).toLong()
}

/** Vertical layout of the timeline rows, in pixels from the top of the view. */
data class TimelineRows(
    val rulerHeight: Float,
    val videoTop: Float,
    val videoHeight: Float,
    val audioTop: Float,
    val audioHeight: Float,
    val overlayTop: Float,
    val overlayHeight: Float,
) {
    val totalHeight: Float get() = overlayTop + overlayHeight

    companion object {
        const val RULER_DP = 20f

        fun forDensity(density: Float): TimelineRows {
            val ruler = RULER_DP * density
            val video = 52f * density
            val audio = 30f * density
            val overlay = 28f * density
            val gap = 4f * density
            val videoTop = ruler
            val audioTop = videoTop + video + gap
            val overlayTop = audioTop + audio + gap
            return TimelineRows(ruler, videoTop, video, audioTop, audio, overlayTop, overlay)
        }
    }
}

sealed interface TimelineHit {
    data class Clip(val clipId: String) : TimelineHit
    data class ClipHandle(val clipId: String, val isStart: Boolean) : TimelineHit
    data object AddClip : TimelineHit
    data class Overlay(val overlayId: String) : TimelineHit
    data class OverlayHandle(val overlayId: String, val isStart: Boolean) : TimelineHit
    data class Audio(val audioId: String) : TimelineHit
    data object Empty : TimelineHit
}

object TimelineHitTester {

    /** Width of the grab zone for a trim handle, and of the add button, in pixels. */
    fun hit(
        project: VideoProject,
        geometry: TimelineGeometry,
        rows: TimelineRows,
        selectedClipId: String?,
        selectedOverlayId: String?,
        x: Float,
        y: Float,
        handlePx: Float,
        addButtonPx: Float,
    ): TimelineHit {
        val clips = project.tracks.video
        val starts = TimelineMath.clipStarts(clips)

        if (y in rows.videoTop..(rows.videoTop + rows.videoHeight)) {
            // Handles of the selected clip win over the clip body.
            val selectedIndex = clips.indexOfFirst { it.id == selectedClipId }
            if (selectedIndex >= 0) {
                val left = geometry.xOf(starts[selectedIndex])
                val right = geometry.xOf(starts[selectedIndex] + clips[selectedIndex].timelineDurationMs)
                if (abs(x - left) <= handlePx) return TimelineHit.ClipHandle(clips[selectedIndex].id, true)
                if (abs(x - right) <= handlePx) return TimelineHit.ClipHandle(clips[selectedIndex].id, false)
            }
            clips.forEachIndexed { index, clip ->
                val left = geometry.xOf(starts[index])
                val right = geometry.xOf(starts[index] + clip.timelineDurationMs)
                if (x in left..right) return TimelineHit.Clip(clip.id)
            }
            val end = geometry.xOf(project.durationMs)
            if (x >= end && x <= end + addButtonPx * 1.6f) return TimelineHit.AddClip
            return TimelineHit.Empty
        }

        if (y in rows.audioTop..(rows.audioTop + rows.audioHeight)) {
            project.tracks.audio.forEach { clip ->
                val left = geometry.xOf(clip.startTimeOnTimelineMs)
                val right = geometry.xOf(clip.endTimeOnTimelineMs)
                if (x in left..right) return TimelineHit.Audio(clip.id)
            }
            return TimelineHit.Empty
        }

        if (y in rows.overlayTop..(rows.overlayTop + rows.overlayHeight)) {
            // Selected overlay's handles first, then bodies from the top-most (last) item down.
            project.overlays.firstOrNull { it.id == selectedOverlayId }?.let { item ->
                val left = geometry.xOf(item.startTimeMs)
                val right = geometry.xOf(item.endTimeMs)
                if (abs(x - left) <= handlePx) return TimelineHit.OverlayHandle(item.id, true)
                if (abs(x - right) <= handlePx) return TimelineHit.OverlayHandle(item.id, false)
            }
            project.overlays.asReversed().forEach { item ->
                val left = geometry.xOf(item.startTimeMs)
                val right = geometry.xOf(item.endTimeMs)
                if (x in left..right) return TimelineHit.Overlay(item.id)
            }
        }
        return TimelineHit.Empty
    }
}

/** Picks a ruler tick spacing (ms) that keeps labels at least [minPx] apart. */
fun rulerStepMs(pxPerMs: Float, minPx: Float): Long {
    val steps = longArrayOf(100, 200, 500, 1_000, 2_000, 5_000, 10_000, 15_000, 30_000, 60_000, 120_000, 300_000, 600_000)
    return steps.firstOrNull { it * pxPerMs >= minPx } ?: steps.last()
}
