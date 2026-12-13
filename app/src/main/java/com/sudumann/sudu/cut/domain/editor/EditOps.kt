package com.sudumann.sudu.cut.domain.editor

import com.sudumann.sudu.cut.domain.model.AudioClip
import com.sudumann.sudu.cut.domain.model.OverlayItem
import com.sudumann.sudu.cut.domain.model.Transition
import com.sudumann.sudu.cut.domain.model.VideoClip
import com.sudumann.sudu.cut.domain.model.VideoProject
import kotlin.math.abs

/**
 * Every timeline edit as a pure function of the project.
 *
 * Contract: an operation that cannot be applied (bad id, too short, out of range) returns the
 * same instance it was given, so callers can compare with `===` to skip an undo entry.
 */
object EditOps {

    /** Shortest source range a clip may have. */
    const val MIN_CLIP_SOURCE_MS = 200L
    const val MIN_OVERLAY_MS = 300L
    const val DEFAULT_OVERLAY_MS = 3_000L

    private fun VideoProject.withVideo(clips: List<VideoClip>): VideoProject =
        copy(tracks = tracks.copy(video = clips))

    private fun VideoProject.mapClip(clipId: String, transform: (VideoClip) -> VideoClip): VideoProject {
        val index = tracks.video.indexOfFirst { it.id == clipId }
        if (index < 0) return this
        val updated = transform(tracks.video[index])
        if (updated == tracks.video[index]) return this
        return withVideo(tracks.video.toMutableList().also { it[index] = updated })
    }

    // ---------------------------------------------------------------- main video track

    /** Cuts the clip under [timelineMs] in two. Both halves must stay at least the minimum long. */
    fun split(project: VideoProject, timelineMs: Long, newId: () -> String): VideoProject {
        val location = TimelineMath.locate(project.tracks.video, timelineMs) ?: return project
        val clip = location.clip
        val cut = location.sourcePositionMs
        if (cut - clip.sourceStartMs < MIN_CLIP_SOURCE_MS) return project
        if (clip.sourceEndMs - cut < MIN_CLIP_SOURCE_MS) return project

        val first = clip.copy(sourceEndMs = cut)
        val second = clip.copy(id = newId(), sourceStartMs = cut, transition = Transition.NONE)
        val clips = project.tracks.video.toMutableList()
        clips[location.index] = first
        clips.add(location.index + 1, second)
        return project.withVideo(clips)
    }

    /** Sets a clip's source range, clamped to the file and to the minimum length. */
    fun trim(project: VideoProject, clipId: String, newStartMs: Long, newEndMs: Long): VideoProject =
        project.mapClip(clipId) { clip ->
            val upper = if (clip.totalDurationMs > 0L) clip.totalDurationMs else clip.sourceEndMs
            var start = newStartMs.coerceIn(0L, upper)
            var end = newEndMs.coerceIn(0L, upper)
            if (end - start < MIN_CLIP_SOURCE_MS) {
                // Keep the edge that was not dragged, move the other one back.
                if (start != clip.sourceStartMs) start = (end - MIN_CLIP_SOURCE_MS).coerceAtLeast(0L)
                else end = (start + MIN_CLIP_SOURCE_MS).coerceAtMost(upper)
            }
            if (end - start < MIN_CLIP_SOURCE_MS) clip else clip.copy(sourceStartMs = start, sourceEndMs = end)
        }

    /** Removes a clip. The last remaining clip cannot be deleted. */
    fun deleteClip(project: VideoProject, clipId: String): VideoProject {
        val clips = project.tracks.video
        if (clips.size <= 1 || clips.none { it.id == clipId }) return project
        return project.withVideo(clips.filterNot { it.id == clipId })
    }

    fun duplicateClip(project: VideoProject, clipId: String, newId: () -> String): VideoProject {
        val index = project.tracks.video.indexOfFirst { it.id == clipId }
        if (index < 0) return project
        val clips = project.tracks.video.toMutableList()
        clips.add(index + 1, clips[index].copy(id = newId()))
        return project.withVideo(clips)
    }

    fun moveClip(project: VideoProject, clipId: String, toIndex: Int): VideoProject {
        val clips = project.tracks.video.toMutableList()
        val from = clips.indexOfFirst { it.id == clipId }
        if (from < 0) return project
        val target = toIndex.coerceIn(0, clips.lastIndex)
        if (target == from) return project
        clips.add(target, clips.removeAt(from))
        return project.withVideo(clips)
    }

    fun appendClips(project: VideoProject, clips: List<VideoClip>): VideoProject =
        if (clips.isEmpty()) project else project.withVideo(project.tracks.video + clips)

    fun setSpeed(project: VideoProject, clipId: String, speed: Float): VideoProject =
        project.mapClip(clipId) { clip ->
            val clamped = speed.coerceIn(VideoClip.MIN_SPEED, VideoClip.MAX_SPEED)
            if (abs(clamped - clip.speed) < 0.001f) clip else clip.copy(speed = clamped)
        }

    fun setVolume(project: VideoProject, clipId: String, volume: Float): VideoProject =
        project.mapClip(clipId) { it.copy(volume = volume.coerceIn(0f, 1f)) }

    fun rotateClip(project: VideoProject, clipId: String): VideoProject =
        project.mapClip(clipId) { it.copy(rotation = (it.rotation + 90) % 360) }

    fun flipHorizontal(project: VideoProject, clipId: String): VideoProject =
        project.mapClip(clipId) { it.copy(flipH = !it.flipH) }

    fun flipVertical(project: VideoProject, clipId: String): VideoProject =
        project.mapClip(clipId) { it.copy(flipV = !it.flipV) }

    fun setFilter(project: VideoProject, clipId: String, filterId: String?): VideoProject =
        project.mapClip(clipId) { it.copy(filterId = filterId) }

    fun setFilterForAll(project: VideoProject, filterId: String?): VideoProject {
        val clips = project.tracks.video
        if (clips.all { it.filterId == filterId }) return project
        return project.withVideo(clips.map { it.copy(filterId = filterId) })
    }

    // ---------------------------------------------------------------- overlays

    /** Default visibility window for a new overlay dropped at the playhead. */
    fun defaultOverlayRange(projectDurationMs: Long, playheadMs: Long): Pair<Long, Long> {
        val limit = projectDurationMs.coerceAtLeast(MIN_OVERLAY_MS)
        var start = playheadMs.coerceIn(0L, limit - MIN_OVERLAY_MS)
        var end = (start + DEFAULT_OVERLAY_MS).coerceAtMost(limit)
        if (end - start < DEFAULT_OVERLAY_MS) {
            // Too close to the end: pull the start back so the item is still readable.
            start = (end - DEFAULT_OVERLAY_MS).coerceAtLeast(0L)
            end = (start + DEFAULT_OVERLAY_MS).coerceAtMost(limit)
        }
        return start to end
    }

    /** Adds the item, or replaces the one with the same id. */
    fun upsertOverlay(project: VideoProject, item: OverlayItem): VideoProject {
        val existing = project.overlays.indexOfFirst { it.id == item.id }
        if (existing < 0) return project.copy(overlays = project.overlays + item)
        if (project.overlays[existing] == item) return project
        return project.copy(overlays = project.overlays.toMutableList().also { it[existing] = item })
    }

    fun removeOverlay(project: VideoProject, overlayId: String): VideoProject {
        if (project.overlays.none { it.id == overlayId }) return project
        return project.copy(overlays = project.overlays.filterNot { it.id == overlayId })
    }

    /** Moves/resizes an overlay in time, keeping it inside [0, project duration]. */
    fun setOverlayRange(project: VideoProject, overlayId: String, startMs: Long, endMs: Long): VideoProject {
        val item = project.overlays.firstOrNull { it.id == overlayId } ?: return project
        val limit = project.durationMs.coerceAtLeast(MIN_OVERLAY_MS)
        var start = startMs.coerceIn(0L, limit - MIN_OVERLAY_MS)
        var end = endMs.coerceIn(start + MIN_OVERLAY_MS, limit)
        if (end - start < MIN_OVERLAY_MS) start = (end - MIN_OVERLAY_MS).coerceAtLeast(0L)
        return upsertOverlay(project, item.copy(startTimeMs = start, endTimeMs = end))
    }

    // ---------------------------------------------------------------- audio

    fun upsertAudio(project: VideoProject, clip: AudioClip): VideoProject {
        val audio = project.tracks.audio
        val existing = audio.indexOfFirst { it.id == clip.id }
        val updated = if (existing < 0) audio + clip else audio.toMutableList().also {
            if (it[existing] == clip) return project
            it[existing] = clip
        }
        return project.copy(tracks = project.tracks.copy(audio = updated))
    }

    fun removeAudio(project: VideoProject, audioId: String): VideoProject {
        if (project.tracks.audio.none { it.id == audioId }) return project
        return project.copy(tracks = project.tracks.copy(audio = project.tracks.audio.filterNot { it.id == audioId }))
    }

    fun moveAudio(project: VideoProject, audioId: String, startOnTimelineMs: Long): VideoProject {
        val clip = project.tracks.audio.firstOrNull { it.id == audioId } ?: return project
        val latest = (project.durationMs - 500L).coerceAtLeast(0L)
        return upsertAudio(project, clip.copy(startTimeOnTimelineMs = startOnTimelineMs.coerceIn(0L, latest)))
    }

    /** Trims the audio file range used, keeping the clip start fixed. */
    fun trimAudio(project: VideoProject, audioId: String, trimStartMs: Long, trimEndMs: Long): VideoProject {
        val clip = project.tracks.audio.firstOrNull { it.id == audioId } ?: return project
        val upper = if (clip.totalDurationMs > 0L) clip.totalDurationMs else clip.trimEndMs
        val start = trimStartMs.coerceIn(0L, upper)
        val end = trimEndMs.coerceIn(start, upper)
        if (end - start < MIN_CLIP_SOURCE_MS) return project
        return upsertAudio(project, clip.copy(trimStartMs = start, trimEndMs = end))
    }
}
