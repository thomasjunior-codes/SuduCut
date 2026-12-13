package com.sudumann.sudu.cut.data.local

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface DraftDao {

    @Query(
        """
        SELECT id, type, title, thumbnailPath, durationMs, width, height, updatedAt
        FROM drafts
        ORDER BY updatedAt DESC
        """,
    )
    fun observeSummaries(): Flow<List<DraftSummaryRow>>

    @Query("SELECT * FROM drafts WHERE id = :id")
    suspend fun getById(id: String): DraftEntity?

    @Upsert
    suspend fun upsert(entity: DraftEntity)

    @Query("DELETE FROM drafts WHERE id = :id")
    suspend fun deleteById(id: String)
}
