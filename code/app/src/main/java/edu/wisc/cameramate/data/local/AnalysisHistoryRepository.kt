/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate.data.local

import java.util.UUID
import kotlinx.coroutines.flow.Flow

/** Stores score metadata locally without duplicating image files in SQLite. */
class AnalysisHistoryRepository(private val dao: AnalysisHistoryDao) {
    fun observeRecent(limit: Int = AnalysisHistoryDao.DEFAULT_HISTORY_LIMIT): Flow<List<AnalysisHistoryEntity>> =
        dao.observeRecent(limit)

    suspend fun clearAll() = dao.clearAll()

    suspend fun record(
        source: String,
        photoPath: String?,
        resultKind: String,
        overallScore: Double,
        lightingScore: Double,
        compositionScore: Double,
        framingScore: Double,
        priority: String,
        advice: String,
    ) {
        dao.insert(
            AnalysisHistoryEntity(
                id = UUID.randomUUID().toString(),
                createdAtMillis = System.currentTimeMillis(),
                source = source,
                photoPath = photoPath,
                resultKind = resultKind,
                overallScore = overallScore,
                lightingScore = lightingScore,
                compositionScore = compositionScore,
                framingScore = framingScore,
                priority = priority,
                advice = advice,
            ),
        )
        dao.keepMostRecent(AnalysisHistoryDao.DEFAULT_HISTORY_LIMIT)
    }
}
