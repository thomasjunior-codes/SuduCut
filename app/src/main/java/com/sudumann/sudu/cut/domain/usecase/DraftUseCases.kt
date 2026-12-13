package com.sudumann.sudu.cut.domain.usecase

import com.sudumann.sudu.cut.domain.collage.CollageLayouts
import com.sudumann.sudu.cut.domain.model.CollagePhoto
import com.sudumann.sudu.cut.domain.model.CollageProject
import com.sudumann.sudu.cut.domain.model.DraftMeta
import com.sudumann.sudu.cut.domain.model.DraftSummary
import com.sudumann.sudu.cut.domain.model.MediaInfo
import com.sudumann.sudu.cut.domain.model.PhotoProject
import com.sudumann.sudu.cut.domain.model.Tracks
import com.sudumann.sudu.cut.domain.model.VideoClip
import com.sudumann.sudu.cut.domain.model.VideoProject
import com.sudumann.sudu.cut.domain.repository.DraftRepository
import com.sudumann.sudu.cut.domain.repository.MediaImporter
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlinx.coroutines.flow.Flow

class ObserveDraftsUseCase(private val repository: DraftRepository) {
    operator fun invoke(): Flow<List<DraftSummary>> = repository.observeDrafts()
}

class DeleteDraftUseCase(private val repository: DraftRepository) {
    suspend operator fun invoke(id: String) = repository.deleteDraft(id)
}

class DuplicateDraftUseCase(private val repository: DraftRepository) {
    /** Returns the new draft's id, or null if it could not be duplicated. */
    suspend operator fun invoke(id: String): String? = repository.duplicateDraft(id)
}

/** One full-length clip for a probed video. */
fun MediaInfo.toClip(id: String): VideoClip = VideoClip(
    id = id,
    uri = uri,
    sourceStartMs = 0L,
    sourceEndMs = durationMs,
    totalDurationMs = durationMs,
    widthPx = width,
    heightPx = height,
)

class NoPlayableMediaException : Exception("None of the selected files could be read as video.")

/**
 * Turns the videos chosen in the Photo Picker into a saved draft whose main track holds
 * one full-length clip per video, in the order they were picked.
 */
class CreateVideoDraftUseCase(
    private val repository: DraftRepository,
    private val importer: MediaImporter,
    private val clock: () -> Long = System::currentTimeMillis,
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
) {
    /** Returns the new project id. Fails with [NoPlayableMediaException] if nothing was readable. */
    suspend operator fun invoke(uris: List<String>): Result<String> {
        val videos = uris
            .mapNotNull { importer.probe(it) }
            .filter { it.isVideo && it.durationMs > 0L }
        if (videos.isEmpty()) return Result.failure(NoPlayableMediaException())

        val now = clock()
        val projectId = idGenerator()
        val first = videos.first()

        val project = VideoProject(
            id = projectId,
            title = "Video ${TITLE_FORMAT.format(Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()))}",
            tracks = Tracks(
                video = videos.map { media ->
                    media.toClip(idGenerator())
                },
            ),
            updatedAt = now,
        )
        val thumbnailPath = importer.createThumbnail(first.uri, isVideo = true, fileName = projectId)

        repository.saveVideoProject(
            project = project,
            meta = DraftMeta(thumbnailPath = thumbnailPath, width = first.width, height = first.height),
        )
        return Result.success(projectId)
    }

    private companion object {
        val TITLE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM, HH:mm")
    }
}

class NoUsableImageException : Exception("None of the selected files could be read as pictures.")

/** Starts a photo draft from the one picture chosen in the Photo Picker. */
class CreatePhotoDraftUseCase(
    private val repository: DraftRepository,
    private val importer: MediaImporter,
    private val clock: () -> Long = System::currentTimeMillis,
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
) {
    /** Returns the new project id, or fails with [NoUsableImageException]. */
    suspend operator fun invoke(uri: String): Result<String> {
        val info = importer.probe(uri)?.takeIf { !it.isVideo }
            ?: return Result.failure(NoUsableImageException())

        val now = clock()
        val projectId = idGenerator()
        val project = PhotoProject(
            id = projectId,
            title = "Photo ${DRAFT_TITLE_FORMAT.format(Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()))}",
            sourceUri = uri,
            updatedAt = now,
        )
        val thumbnailPath = importer.createThumbnail(uri, isVideo = false, fileName = projectId)
        repository.savePhotoProject(
            project = project,
            meta = DraftMeta(thumbnailPath = thumbnailPath, width = info.width, height = info.height),
        )
        return Result.success(projectId)
    }
}

/** Starts a collage draft from 2 to 9 pictures, using the first layout for that many. */
class CreateCollageDraftUseCase(
    private val repository: DraftRepository,
    private val importer: MediaImporter,
    private val clock: () -> Long = System::currentTimeMillis,
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
) {
    /** Returns the new project id, or fails with [NoUsableImageException] if fewer than 2 can be read. */
    suspend operator fun invoke(uris: List<String>): Result<String> {
        val images = uris
            .take(CollageProject.MAX_PHOTOS)
            .mapNotNull { importer.probe(it) }
            .filter { !it.isVideo }
        if (images.size < CollageProject.MIN_PHOTOS) return Result.failure(NoUsableImageException())

        val now = clock()
        val projectId = idGenerator()
        val project = CollageProject(
            id = projectId,
            title = "Collage ${DRAFT_TITLE_FORMAT.format(Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()))}",
            photos = images.map { CollagePhoto(id = idGenerator(), uri = it.uri) },
            layoutId = CollageLayouts.forCount(images.size).first().id,
            updatedAt = now,
        )
        val first = images.first()
        val thumbnailPath = importer.createThumbnail(first.uri, isVideo = false, fileName = projectId)
        repository.saveCollageProject(
            project = project,
            meta = DraftMeta(thumbnailPath = thumbnailPath, width = first.width, height = first.height),
        )
        return Result.success(projectId)
    }
}

private val DRAFT_TITLE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM, HH:mm")
