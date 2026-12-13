package com.sudumann.sudu.cut.data.repository

import com.sudumann.sudu.cut.data.local.DraftDao
import com.sudumann.sudu.cut.data.local.DraftEntity
import com.sudumann.sudu.cut.data.local.DraftSummaryRow
import com.sudumann.sudu.cut.data.local.ProjectJson
import com.sudumann.sudu.cut.domain.model.CollageProject
import com.sudumann.sudu.cut.domain.model.DraftMeta
import com.sudumann.sudu.cut.domain.model.DraftSummary
import com.sudumann.sudu.cut.domain.model.PhotoProject
import com.sudumann.sudu.cut.domain.model.ProjectType
import com.sudumann.sudu.cut.domain.model.VideoProject
import com.sudumann.sudu.cut.domain.repository.DraftRepository
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json

class DraftRepositoryImpl(
    private val dao: DraftDao,
    private val json: Json = ProjectJson.instance,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis,
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
) : DraftRepository {

    override fun observeDrafts(): Flow<List<DraftSummary>> =
        dao.observeSummaries().map { rows -> rows.map(DraftSummaryRow::toDomain) }

    override suspend fun getVideoProject(id: String): VideoProject? =
        load(id, ProjectType.VIDEO, VideoProject.serializer())

    override suspend fun saveVideoProject(project: VideoProject, meta: DraftMeta?) {
        save(
            id = project.id,
            type = ProjectType.VIDEO,
            title = project.title,
            durationMs = project.durationMs,
            updatedAt = project.updatedAt,
            json = json.encodeToString(VideoProject.serializer(), project),
            meta = meta,
        )
    }

    override suspend fun getPhotoProject(id: String): PhotoProject? =
        load(id, ProjectType.PHOTO, PhotoProject.serializer())

    override suspend fun savePhotoProject(project: PhotoProject, meta: DraftMeta?) {
        save(
            id = project.id,
            type = ProjectType.PHOTO,
            title = project.title,
            durationMs = 0L,
            updatedAt = project.updatedAt,
            json = json.encodeToString(PhotoProject.serializer(), project),
            meta = meta,
        )
    }

    override suspend fun getCollageProject(id: String): CollageProject? =
        load(id, ProjectType.COLLAGE, CollageProject.serializer())

    override suspend fun saveCollageProject(project: CollageProject, meta: DraftMeta?) {
        save(
            id = project.id,
            type = ProjectType.COLLAGE,
            title = project.title,
            durationMs = 0L,
            updatedAt = project.updatedAt,
            json = json.encodeToString(CollageProject.serializer(), project),
            meta = meta,
        )
    }

    private suspend fun save(
        id: String,
        type: ProjectType,
        title: String,
        durationMs: Long,
        updatedAt: Long,
        json: String,
        meta: DraftMeta?,
    ) {
        withContext(ioDispatcher) {
            val existing = dao.getById(id)
            dao.upsert(
                DraftEntity(
                    id = id,
                    type = type,
                    title = title,
                    thumbnailPath = meta?.thumbnailPath ?: existing?.thumbnailPath,
                    durationMs = durationMs,
                    width = meta?.width ?: existing?.width ?: 0,
                    height = meta?.height ?: existing?.height ?: 0,
                    projectJson = json,
                    createdAt = existing?.createdAt ?: updatedAt,
                    updatedAt = updatedAt,
                ),
            )
        }
    }

    private suspend fun <T> load(id: String, type: ProjectType, serializer: KSerializer<T>): T? =
        withContext(ioDispatcher) {
            val entity = dao.getById(id)?.takeIf { it.type == type } ?: return@withContext null
            decode(entity, serializer)
        }

    override suspend fun duplicateDraft(id: String): String? = withContext(ioDispatcher) {
        val source = dao.getById(id) ?: return@withContext null
        val newId = idGenerator()
        val now = clock()
        val copyTitle = source.title + COPY_SUFFIX

        val copyJson = when (source.type) {
            ProjectType.VIDEO -> decode(source, VideoProject.serializer())?.let {
                json.encodeToString(
                    VideoProject.serializer(),
                    it.copy(id = newId, title = copyTitle, updatedAt = now),
                )
            }
            ProjectType.PHOTO -> decode(source, PhotoProject.serializer())?.let {
                json.encodeToString(
                    PhotoProject.serializer(),
                    it.copy(id = newId, title = copyTitle, updatedAt = now),
                )
            }
            ProjectType.COLLAGE -> decode(source, CollageProject.serializer())?.let {
                json.encodeToString(
                    CollageProject.serializer(),
                    it.copy(id = newId, title = copyTitle, updatedAt = now),
                )
            }
        } ?: return@withContext null

        dao.upsert(
            source.copy(
                id = newId,
                title = copyTitle,
                thumbnailPath = source.thumbnailPath?.let { copyThumbnail(it, newId) },
                projectJson = copyJson,
                createdAt = now,
                updatedAt = now,
            ),
        )
        newId
    }

    override suspend fun deleteDraft(id: String) {
        withContext(ioDispatcher) {
            dao.getById(id)?.thumbnailPath?.let { File(it).delete() }
            dao.deleteById(id)
        }
    }

    /** Returns null for a corrupted row instead of crashing the caller. */
    private fun <T> decode(entity: DraftEntity, serializer: KSerializer<T>): T? =
        try {
            json.decodeFromString(serializer, entity.projectJson)
        } catch (error: IllegalArgumentException) {
            // kotlinx.serialization's SerializationException extends IllegalArgumentException.
            null
        }

    private fun copyThumbnail(path: String, newId: String): String? {
        val source = File(path)
        if (!source.exists()) return null
        val target = File(source.parentFile, "$newId.jpg")
        return try {
            source.copyTo(target, overwrite = true)
            target.absolutePath
        } catch (error: IOException) {
            null
        }
    }

    private companion object {
        const val COPY_SUFFIX = " (copy)"
    }
}

private fun DraftSummaryRow.toDomain() = DraftSummary(
    id = id,
    type = type,
    title = title,
    thumbnailPath = thumbnailPath,
    durationMs = durationMs,
    width = width,
    height = height,
    updatedAt = updatedAt,
)
