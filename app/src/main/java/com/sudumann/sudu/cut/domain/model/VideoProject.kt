package com.sudumann.sudu.cut.domain.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * Core editor models.
 *
 * Every class here is an immutable `data class`: an edit is `project.copy(...)`, so the
 * undo/redo stack is simply a list of previous VideoProject snapshots, and the whole
 * project serializes to a single JSON string stored in Room.
 *
 * Schema evolution: give every new field a default value. ProjectJson ignores unknown
 * keys and falls back to defaults, so old drafts keep loading after an app update.
 */

@Serializable
data class VideoProject(
    val id: String,
    val title: String,
    val aspectRatio: AspectRatio = AspectRatio.ORIGINAL,
    val backgroundStyle: BackgroundStyle = BackgroundStyle.Blur(),
    val tracks: Tracks = Tracks(),
    val overlays: List<OverlayItem> = emptyList(),
    val updatedAt: Long,
    val exportSettings: ExportSettings = ExportSettings(),
) {
    /** Length of the main video track on the timeline (clips play back to back). */
    val durationMs: Long
        get() = tracks.video.sumOf { it.timelineDurationMs }
}

@Serializable
data class Tracks(
    val video: List<VideoClip> = emptyList(),
    val audio: List<AudioClip> = emptyList(),
)

@Serializable
data class VideoClip(
    val id: String,
    /** Content URI string (Photo Picker result). */
    val uri: String,
    val sourceStartMs: Long,
    val sourceEndMs: Long,
    /** Playback speed, MIN_SPEED..MAX_SPEED. */
    val speed: Float = 1f,
    /** 0f (muted) .. 1f (original level). */
    val volume: Float = 1f,
    /** Clockwise degrees: 0, 90, 180 or 270. */
    val rotation: Int = 0,
    val filterId: String? = null,
    /** Transition applied between the previous clip and this one. */
    val transition: Transition = Transition.NONE,
    val flipH: Boolean = false,
    val flipV: Boolean = false,
    /** Full length of the source file; lets the trim handles grow a clip back out. 0 = unknown. */
    val totalDurationMs: Long = 0L,
    /** Display size of the source after its own rotation metadata. 0 = unknown. */
    val widthPx: Int = 0,
    val heightPx: Int = 0,
) {
    /** Length of the trimmed source range, before the speed change. */
    val sourceDurationMs: Long
        get() = (sourceEndMs - sourceStartMs).coerceAtLeast(0L)

    /** Length this clip occupies on the timeline, after the speed change. */
    val timelineDurationMs: Long
        get() = (sourceDurationMs / speed).toLong()

    /** Width over height as shown after the user's rotation, or null if the size is unknown. */
    val displayAspect: Float?
        get() {
            if (widthPx <= 0 || heightPx <= 0) return null
            val quarterTurn = rotation % 180 != 0
            return if (quarterTurn) heightPx.toFloat() / widthPx else widthPx.toFloat() / heightPx
        }

    companion object {
        const val MIN_SPEED = 0.2f
        const val MAX_SPEED = 4f
    }
}

@Serializable
data class AudioClip(
    val id: String,
    val uri: String,
    val startTimeOnTimelineMs: Long,
    val trimStartMs: Long,
    val trimEndMs: Long,
    val volume: Float = 1f,
    val fadeInMs: Long = 0L,
    val fadeOutMs: Long = 0L,
    /** File name shown on the timeline. */
    val title: String = "",
    /** Full length of the audio file. 0 = unknown. */
    val totalDurationMs: Long = 0L,
) {
    val durationMs: Long
        get() = (trimEndMs - trimStartMs).coerceAtLeast(0L)

    val endTimeOnTimelineMs: Long
        get() = startTimeOnTimelineMs + durationMs
}

@Serializable
data class OverlayItem(
    val id: String,
    val type: OverlayType,
    /** TEXT: the text. STICKER: the emoji. PIP: the content URI of the picture. */
    val content: String,
    val startTimeMs: Long,
    val endTimeMs: Long,
    /** Centre of the item, 0..100 as a percentage of the canvas width. */
    val xPercent: Float = 50f,
    /** Centre of the item, 0..100 as a percentage of the canvas height. */
    val yPercent: Float = 50f,
    val scale: Float = 1f,
    /** Clockwise degrees. */
    val rotation: Float = 0f,
    /** Text colour (TEXT only). */
    val colorArgb: Long = 0xFFFFFFFFL,
) {
    val durationMs: Long
        get() = (endTimeMs - startTimeMs).coerceAtLeast(0L)

    fun isVisibleAt(timeMs: Long): Boolean = timeMs >= startTimeMs && timeMs < endTimeMs
}

@Serializable
enum class OverlayType { TEXT, STICKER, PIP }

@Serializable
enum class Transition { NONE, FADE, DISSOLVE, SLIDE_LEFT, SLIDE_RIGHT, ZOOM }

@Serializable
enum class AspectRatio(val label: String, val widthOverHeight: Float?) {
    ORIGINAL("Original", null),
    RATIO_1_1("1:1", 1f),
    RATIO_9_16("9:16", 9f / 16f),
    RATIO_16_9("16:9", 16f / 9f),
    RATIO_4_5("4:5", 4f / 5f),
}

/** What fills the canvas around a clip that does not match the chosen aspect ratio. */
@Serializable
sealed interface BackgroundStyle {

    @Serializable
    @SerialName("blur")
    data class Blur(val intensity: Float = 0.6f) : BackgroundStyle

    @Serializable
    @SerialName("solid")
    data class Solid(val colorArgb: Long = 0xFF000000L) : BackgroundStyle
}

/** Short side of the exported video. */
@Serializable
enum class ExportResolution(val label: String, val shortSidePx: Int) {
    P720("720p", 720),
    P1080("1080p", 1080),
    P2160("4K", 2160),
}

@Serializable
data class ExportSettings(
    val resolution: ExportResolution = ExportResolution.P1080,
    /** 30 or 60. */
    val fps: Int = 30,
    /** 0 = no limit; otherwise the target size of the finished file, in megabytes. */
    val maxSizeMb: Int = 0,
)
