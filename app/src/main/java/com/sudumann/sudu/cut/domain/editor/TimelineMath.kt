package com.sudumann.sudu.cut.domain.editor

import com.sudumann.sudu.cut.domain.model.VideoClip

/** Where a timeline position falls inside the main video track. */
data class ClipLocation(
    val index: Int,
    val clip: VideoClip,
    /** Timeline position where this clip starts. */
    val clipStartMs: Long,
    /** How far into the clip the position is, measured on the timeline (after speed). */
    val offsetInClipMs: Long,
) {
    /** The matching position inside the source file (before speed), including the trim. */
    val sourcePositionMs: Long
        get() = clip.sourceStartMs + (offsetInClipMs * clip.speed).toLong()

    /** Position inside the clipped media item the player holds (starts at 0 at the trim point). */
    val playerPositionMs: Long
        get() = (offsetInClipMs * clip.speed).toLong()
}

/** Pure timeline arithmetic shared by the player, the timeline view and the edit operations. */
object TimelineMath {

    /** Timeline start of every clip, in order. */
    fun clipStarts(clips: List<VideoClip>): List<Long> {
        var cursor = 0L
        return clips.map { clip ->
            val start = cursor
            cursor += clip.timelineDurationMs
            start
        }
    }

    fun totalDurationMs(clips: List<VideoClip>): Long = clips.sumOf { it.timelineDurationMs }

    /**
     * Clip under [timelineMs]. A position at or past the end resolves to the very end of the
     * last clip, so "seek to the end" has a sensible target. Null only for an empty track.
     */
    fun locate(clips: List<VideoClip>, timelineMs: Long): ClipLocation? {
        if (clips.isEmpty()) return null
        var start = 0L
        val target = timelineMs.coerceAtLeast(0L)
        clips.forEachIndexed { index, clip ->
            val duration = clip.timelineDurationMs
            if (target < start + duration) {
                return ClipLocation(index, clip, start, target - start)
            }
            start += duration
        }
        val last = clips.last()
        return ClipLocation(
            index = clips.lastIndex,
            clip = last,
            clipStartMs = start - last.timelineDurationMs,
            offsetInClipMs = last.timelineDurationMs,
        )
    }

    /** Timeline position for a player position inside clip [index] (player position is pre-speed). */
    fun toTimelineMs(clips: List<VideoClip>, index: Int, playerPositionMs: Long): Long {
        if (clips.isEmpty()) return 0L
        val safeIndex = index.coerceIn(0, clips.lastIndex)
        val clip = clips[safeIndex]
        val start = clips.take(safeIndex).sumOf { it.timelineDurationMs }
        val inClip = (playerPositionMs.coerceAtLeast(0L) / clip.speed).toLong()
        return start + inClip.coerceAtMost(clip.timelineDurationMs)
    }
}
