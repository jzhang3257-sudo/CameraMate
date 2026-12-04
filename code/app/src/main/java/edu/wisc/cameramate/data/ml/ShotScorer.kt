/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.data.ml

import android.content.Context
import android.graphics.Bitmap
import edu.wisc.cameramate.domain.model.CameraLimits
import edu.wisc.cameramate.domain.model.ShotScore
import java.io.File

/**
 * Scores a camera view or photo on the device. The UI depends only on this interface and [ShotScore],
 * so a different model type (for example a context-aware ranker) is added as a new implementation.
 */
interface ShotScorer {
    /** Loads the model ahead of the first score; the first load can take several seconds on slower phones. */
    suspend fun warmUp()

    /**
     * Scores a live-view snapshot with the current camera [limits]; takes ownership of [frame] and recycles it.
     * [rollDegrees] is how far the phone is rotated from level, or null when unknown.
     */
    suspend fun scoreFrame(frame: Bitmap, limits: CameraLimits, rollDegrees: Double?): ShotScore

    /** Decodes and scores a saved photo for future-shot guidance; the file itself is never modified. */
    suspend fun scorePhoto(file: File): ShotScore
}

/** The single place that chooses which scorer and model the app uses. One instance per process. */
object ShotScorers {
    @Volatile private var instance: ShotScorer? = null

    fun get(context: Context): ShotScorer = instance ?: synchronized(this) {
        instance ?: CropRankerScorer(context.applicationContext.assets, CropRankerSpec.CURRENT, FaceDetectors.get(context))
            .also { instance = it }
    }
}
