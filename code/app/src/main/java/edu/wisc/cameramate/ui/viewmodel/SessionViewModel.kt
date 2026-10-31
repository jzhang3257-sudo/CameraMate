/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate.ui.viewmodel

import android.os.Bundle
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import edu.wisc.cameramate.domain.model.CameraAdjustments
import edu.wisc.cameramate.domain.model.CameraLimits
import edu.wisc.cameramate.domain.model.ShotScore
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Retains camera settings and photo selection across activity recreation. */
class SessionViewModel(private val savedState: SavedStateHandle) : ViewModel() {
    var lensFacing: Int
        get() = savedState["lensFacing"] ?: 1
        set(value) {
            savedState["lensFacing"] = value
        }
    var flashMode: Int
        get() = savedState["flashMode"] ?: 2
        set(value) {
            savedState["flashMode"] = value
        }
    var grid: Boolean
        get() = savedState["grid"] ?: false
        set(value) {
            savedState["grid"] = value
        }
    var composeAdvice: String
        get() = savedState["composeAdvice"] ?: ""
        set(value) {
            savedState["composeAdvice"] = value
        }
    /* Generated with the assistance of Anthropic Claude */
    /** Latest on-device score; transient, so a recreated activity starts unscored. */
    var shotScore: ShotScore? = null

    /** Camera settings the [shotScore] frame was taken with; the target box is only valid while they still match. */
    var scoredCamera: CameraAdjustments? = null

    /** Settings before the one-tap fix, so Undo can restore them; null when no fix is active. */
    var fixBefore: CameraAdjustments?
        get() = savedState.get<DoubleArray>("fixBefore")?.let { readCamera("fixBefore") }
        set(value) {
            if (value == null) savedState.remove<DoubleArray>("fixBefore") else writeCamera("fixBefore", value)
        }
    var liveGuidance: Boolean
        get() = savedState["liveGuidance"] ?: false
        set(value) {
            savedState["liveGuidance"] = value
        }
    var liveGuidancePaused: Boolean
        get() = savedState["liveGuidancePaused"] ?: false
        set(value) {
            savedState["liveGuidancePaused"] = value
        }
    var focusStatus: String = "Continuous autofocus"
    var zoomMin: Double = 1.0
    var zoomMax: Double = 1.0
    var exposureMin: Double = 0.0
    var exposureMax: Double = 0.0
    var exposureStep: Double = 0.3333333333
    var hasFlash: Boolean = false
    var canFlip: Boolean = false

    /* Generated with the assistance of Anthropic Claude */
    /** Supported range of the bound camera, combined with its current [effective] values, for scoring. */
    fun cameraLimits(effective: CameraAdjustments) = CameraLimits(
        zoomRatio = effective.zoomRatio,
        zoomMin = zoomMin,
        zoomMax = zoomMax,
        exposureEv = effective.exposureEv,
        exposureMin = exposureMin,
        exposureMax = exposureMax,
        exposureStep = exposureStep
    )

    private val savingMutable = MutableStateFlow(false)
    val savingState = savingMutable.asStateFlow()
    var saving: Boolean
        get() = savingMutable.value
        set(value) {
            savingMutable.value = value
        }
    var liveResult: Boolean
        get() = savedState["liveResult"] ?: false
        set(value) {
            savedState["liveResult"] = value
        }
    var suggestion: String
        get() = savedState["suggestion"] ?: ""
        set(value) {
            savedState["suggestion"] = value
        }
    var cameraSummary: String
        get() = savedState["cameraSummary"] ?: ""
        set(value) {
            savedState["cameraSummary"] = value
        }
    var savedOriginal: Boolean
        get() = savedState["savedOriginal"] ?: false
        set(value) {
            savedState["savedOriginal"] = value
        }
    var savedEnhanced: Boolean
        get() = savedState["savedEnhanced"] ?: false
        set(value) {
            savedState["savedEnhanced"] = value
        }
    var shotPath: String?
        get() = savedState["shotPath"]
        set(value) {
            savedState["shotPath"] = value
        }

    /** True when the current photo came from the gallery, so no camera is bound or adjusted. */
    var imported: Boolean
        get() = savedState["imported"] ?: false
        set(value) {
            savedState["imported"] = value
        }
    var showAdjusted: Boolean
        get() = savedState["showAdjusted"] ?: false
        set(value) {
            savedState["showAdjusted"] = value
        }
    var message: String
        get() = savedState["message"] ?: "Find your frame."
        set(value) {
            savedState["message"] = value
        }
    var desiredCamera: CameraAdjustments
        get() = readCamera("desiredCamera")
        set(value) {
            writeCamera("desiredCamera", value)
        }
    var resultPath: String?
        get() = savedState["resultPath"]
        set(value) {
            savedState["resultPath"] = value
        }
    val directory: File? get() = shotPath?.let(::File)
    val original: File? get() = directory?.resolve("original.jpg")?.takeIf(File::exists)
    val adjusted: File? get() = resultPath?.let(::File)?.resolve("adjusted.jpg")?.takeIf { it.exists() && report != null }
    val report: File? get() = resultPath?.let(::File)?.resolve("applied.json")?.takeIf(File::exists)

    val hasRecentPhoto: Boolean
        get() = savedState.get<Bundle>("recentPhoto")?.getString("shotPath")
            ?.let { File(it, "original.jpg").exists() } == true

    /** Retains one recoverable photo without exporting an edit the user has not chosen. */
    fun rememberPhoto() {
        if (original == null) return
        savedState["recentPhoto"] = Bundle().apply {
            for (key in PHOTO_STRINGS) putString(key, savedState.get<String>(key))
            for (key in PHOTO_FLAGS) putBoolean(key, savedState.get<Boolean>(key) ?: false)
        }
    }

    fun restorePhoto() {
        if (!hasRecentPhoto) return
        val recent = savedState.get<Bundle>("recentPhoto") ?: return
        for (key in PHOTO_STRINGS) savedState[key] = recent.getString(key)
        for (key in PHOTO_FLAGS) savedState[key] = recent.getBoolean(key)
        liveResult = false
        message = "Your last photo and edit are ready."
    }

    private companion object {
        val PHOTO_STRINGS = listOf("shotPath", "resultPath", "suggestion", "cameraSummary")
        val PHOTO_FLAGS = listOf("imported", "showAdjusted", "savedOriginal", "savedEnhanced")
    }

    private fun readCamera(key: String): CameraAdjustments {
        val values = savedState.get<DoubleArray>(key) ?: return CameraAdjustments(1.0, 0.0, null)
        return CameraAdjustments(values[0], values[1], values[2].takeUnless { it.isNaN() })
    }
    private fun writeCamera(key: String, values: CameraAdjustments) {
        savedState[key] = doubleArrayOf(values.zoomRatio, values.exposureEv, values.focusDistanceDiopters ?: Double.NaN)
    }
}
