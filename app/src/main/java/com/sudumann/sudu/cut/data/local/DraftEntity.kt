package com.sudumann.sudu.cut.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.sudumann.sudu.cut.domain.model.ProjectType

/**
 * One saved project.
 *
 * The columns besides [projectJson] are a denormalised copy of the facts the Home list
 * needs, so listing drafts never has to load or parse the (potentially large) JSON.
 * [projectJson] is the single source of truth for the project's contents.
 */
@Entity(
    tableName = "drafts",
    indices = [Index(value = ["updatedAt"])],
)
data class DraftEntity(
    @PrimaryKey val id: String,
    val type: ProjectType,
    val title: String,
    val thumbnailPath: String?,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val projectJson: String,
    val createdAt: Long,
    val updatedAt: Long,
)

/** Query projection for the Home list: every [DraftEntity] column except the JSON. */
data class DraftSummaryRow(
    val id: String,
    val type: ProjectType,
    val title: String,
    val thumbnailPath: String?,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val updatedAt: Long,
)
