/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AnalysisHistoryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(record: AnalysisHistoryEntity)

    @Query("SELECT * FROM analysis_history ORDER BY createdAtMillis DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<AnalysisHistoryEntity>>

    @Query(
        """
        DELETE FROM analysis_history
        WHERE id NOT IN (
            SELECT id FROM analysis_history
            ORDER BY createdAtMillis DESC
            LIMIT :keepCount
        )
        """,
    )
    suspend fun keepMostRecent(keepCount: Int)

    @Query("DELETE FROM analysis_history")
    suspend fun clearAll()

    companion object {
        const val DEFAULT_HISTORY_LIMIT = 100
    }
}
