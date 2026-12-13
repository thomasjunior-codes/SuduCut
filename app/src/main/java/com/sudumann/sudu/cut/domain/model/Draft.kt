package com.sudumann.sudu.cut.domain.model

enum class ProjectType { VIDEO, PHOTO, COLLAGE }

/** Lightweight row shown on the Home screen. Never carries the full project JSON. */
data class DraftSummary(
    val id: String,
    val type: ProjectType,
    val title: String,
    val thumbnailPath: String?,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val updatedAt: Long,
)

/** Display data stored next to a project: thumbnail file and source dimensions. */
data class DraftMeta(
    val thumbnailPath: String?,
    val width: Int,
    val height: Int,
)

/** Result of inspecting a media file chosen in the Photo Picker. */
data class MediaInfo(
    val uri: String,
    val isVideo: Boolean,
    val durationMs: Long,
    /** Display width, after applying the file's rotation metadata. */
    val width: Int,
    val height: Int,
)

/** Result of inspecting an audio file chosen for the music track. */
data class AudioInfo(
    val uri: String,
    val name: String,
    val durationMs: Long,
)
