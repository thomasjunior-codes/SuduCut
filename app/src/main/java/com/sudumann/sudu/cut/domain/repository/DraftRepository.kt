package com.sudumann.sudu.cut.domain.repository

import com.sudumann.sudu.cut.domain.model.CollageProject
import com.sudumann.sudu.cut.domain.model.DraftMeta
import com.sudumann.sudu.cut.domain.model.DraftSummary
import com.sudumann.sudu.cut.domain.model.PhotoProject
import com.sudumann.sudu.cut.domain.model.VideoProject
import kotlinx.coroutines.flow.Flow

interface DraftRepository {

    /** Newest first. Emits again whenever any draft changes. */
    fun observeDrafts(): Flow<List<DraftSummary>>

    suspend fun getVideoProject(id: String): VideoProject?

    /**
     * Inserts or replaces a video draft. Pass [meta] when the thumbnail or dimensions
     * change (first save); leave it null on later saves to keep the stored values.
     */
    suspend fun saveVideoProject(project: VideoProject, meta: DraftMeta? = null)

    suspend fun getPhotoProject(id: String): PhotoProject?

    suspend fun savePhotoProject(project: PhotoProject, meta: DraftMeta? = null)

    suspend fun getCollageProject(id: String): CollageProject?

    suspend fun saveCollageProject(project: CollageProject, meta: DraftMeta? = null)

    /** Returns the id of the copy, or null if the draft is missing or cannot be copied. */
    suspend fun duplicateDraft(id: String): String?

    suspend fun deleteDraft(id: String)
}
