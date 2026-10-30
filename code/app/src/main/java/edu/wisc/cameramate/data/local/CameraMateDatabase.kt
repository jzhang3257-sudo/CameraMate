/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [AnalysisHistoryEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class CameraMateDatabase : RoomDatabase() {
    abstract fun analysisHistoryDao(): AnalysisHistoryDao

    companion object {
        @Volatile
        private var instance: CameraMateDatabase? = null

        fun getInstance(context: Context): CameraMateDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    CameraMateDatabase::class.java,
                    "cameramate.db",
                ).build().also { instance = it }
            }
    }
}
