/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate.ui.viewmodel

import android.os.Bundle
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import edu.wisc.cameramate.data.remote.EnhancementClient
import edu.wisc.cameramate.data.local.PhotoStorage
import edu.wisc.cameramate.image.ImagePipeline
import edu.wisc.cameramate.domain.model.EnhancementSet
import edu.wisc.cameramate.domain.model.EnhancementRules
import edu.wisc.cameramate.domain.model.CameraAdjustments
import edu.wisc.cameramate.domain.model.CameraLimits
import edu.wisc.cameramate.domain.model.ShotScore
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Retains camera settings and photo selection across activity recreation. */
class SessionViewModel(private val savedState: SavedStateHandle) : ViewModel() {
    enum class EnhancementStatus { IDLE, LOADING, READY, ERROR, CANCELLED, SAVED, SAVE_ERROR }
    private val enhancementMutable = MutableStateFlow(EnhancementStatus.IDLE)
    val enhancementState = enhancementMutable.asStateFlow()
    private var enhancementJob: Job? = null
    private var generation = 0L
    var enhancementStarted: Boolean
        get() = savedState["enhancementStarted"] ?: false
        private set(value) { savedState["enhancementStarted"] = value }
    var variantsPath: String?
        get() = savedState["variantsPath"]
        private set(value) { savedState["variantsPath"] = value }
    var selectedStyle: String
        get() = savedState["selectedStyle"] ?: "original"
        private set(value) { savedState["selectedStyle"] = value }
    var expandedPhoto: Boolean
        get() = savedState["expandedPhoto"] ?: false
        set(value) { savedState["expandedPhoto"] = value }
    var comparisonScroll: Int
        get() = savedState["comparisonScroll"] ?: 0
        set(value) { savedState["comparisonScroll"] = value }
    private var savedStyles: String
        get() = savedState["savedStyles"] ?: ""
        set(value) { savedState["savedStyles"] = value }
    val enhancing get() = enhancementMutable.value == EnhancementStatus.LOADING
    val hasVariants: Boolean get() = variantsPath?.let { path ->
        File(path, "variants.json").isFile && (EnhancementRules.styles + "original").all { File(path, "$it.jpg").isFile }
    } == true
    val selectedSaved get() = if (selectedStyle == "original") savedOriginal else selectedStyle in savedStyles.split(",")
    fun selectVariant(style: String) {
        if (saving || style !in EnhancementRules.styles + "original") return
        selectedStyle = style
        expandedPhoto = true
    }
    fun validateRestoredEnhancement() {
        if (enhancing) return
        if (enhancementStarted && (original == null || !hasVariants)) {
            variantsPath = null
            selectedStyle = "original"
            expandedPhoto = false
            enhancementMutable.value = EnhancementStatus.ERROR
        } else if (hasVariants && enhancementMutable.value == EnhancementStatus.IDLE) {
            enhancementMutable.value = EnhancementStatus.READY
        }
    }
    fun enhance(client: EnhancementClient) {
        val source = original ?: return
        if (enhancing || saving || hasVariants) return
        enhancementStarted = true
        val token = ++generation
        val path = shotPath
        enhancementMutable.value = EnhancementStatus.LOADING
        enhancementJob = viewModelScope.launch {
            var prepared: File? = null
            try {
                val jpeg = withContext(Dispatchers.IO) { ImagePipeline.encodeJpegForAnalysis(source) }
                for (attempt in 0..1) {
                    try {
                        val plan = client.analyze(jpeg, repair = attempt == 1)
                        prepared = PhotoStorage.prepareVariants(source, plan)
                        break
                    } catch (e: IllegalArgumentException) {
                        if (attempt == 1) throw e
                    }
                }
                ensureActive()
                if (generation != token || shotPath != path) return@launch
                variantsPath = checkNotNull(prepared).absolutePath
                prepared = null
                selectedStyle = "original"
                expandedPhoto = false
                comparisonScroll = 0
                enhancementMutable.value = EnhancementStatus.READY
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) {
                android.util.Log.e("CameraMateEnhance", "Enhancement failed", e)
                if (generation == token && shotPath == path) enhancementMutable.value = EnhancementStatus.ERROR
            } finally { prepared?.deleteRecursively() }
        }
    }
    fun cancelEnhancement() {
        generation++
        enhancementJob?.cancel()
        enhancementJob = null
        if (enhancing) enhancementMutable.value = EnhancementStatus.CANCELLED
    }
    private fun clearEnhancement() {
        cancelEnhancement()
        variantsPath = null
        enhancementStarted = false
        selectedStyle = "original"
        expandedPhoto = false
        comparisonScroll = 0
        savedStyles = ""
        enhancementMutable.value = EnhancementStatus.IDLE
    }
    fun saveSelected(context: android.content.Context) {
        val source = original ?: return
        if (saving || enhancing || selectedSaved) return
        val style = selectedStyle
        val directory = variantsPath?.let(::File)
        val photoIdentity = shotPath
        saving = true
        viewModelScope.launch {
            try {
                val output = if (style == "original") source else PhotoStorage.renderSelected(source, checkNotNull(directory), style)
                PhotoStorage.save(context.applicationContext, output, style != "original")
                if (shotPath == photoIdentity) {
                    if (style == "original") savedOriginal = true else savedStyles = (savedStyles.split(",") + style).filter { it.isNotBlank() }.distinct().joinToString(",")
                    enhancementMutable.value = EnhancementStatus.SAVED
                }
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) { enhancementMutable.value = EnhancementStatus.SAVE_ERROR
            } finally { saving = false }
        }
    }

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
            if (shotPath != value) clearEnhancement()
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
        validateRestoredEnhancement()
    }

    private companion object {
        val PHOTO_STRINGS = listOf("shotPath", "resultPath", "suggestion", "cameraSummary", "variantsPath", "selectedStyle", "savedStyles")
        val PHOTO_FLAGS = listOf("imported", "showAdjusted", "savedOriginal", "savedEnhanced", "enhancementStarted")
    }

    private fun readCamera(key: String): CameraAdjustments {
        val values = savedState.get<DoubleArray>(key) ?: return CameraAdjustments(1.0, 0.0, null)
        return CameraAdjustments(values[0], values[1], values[2].takeUnless { it.isNaN() })
    }
    private fun writeCamera(key: String, values: CameraAdjustments) {
        savedState[key] = doubleArrayOf(values.zoomRatio, values.exposureEv, values.focusDistanceDiopters ?: Double.NaN)
    }
}
