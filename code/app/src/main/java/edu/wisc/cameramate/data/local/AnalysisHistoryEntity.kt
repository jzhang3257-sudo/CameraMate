/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** A score record; image bytes stay in app-private files or MediaStore. */
@Entity(
    tableName = "analysis_history",
    indices = [Index(value = ["createdAtMillis"])],
)
data class AnalysisHistoryEntity(
    @PrimaryKey val id: String,
    val createdAtMillis: Long,
    val source: String,
    val photoPath: String?,
    val resultKind: String,
    val overallScore: Double,
    val lightingScore: Double,
    val compositionScore: Double,
    val framingScore: Double,
    val priority: String,
    val advice: String,
)
