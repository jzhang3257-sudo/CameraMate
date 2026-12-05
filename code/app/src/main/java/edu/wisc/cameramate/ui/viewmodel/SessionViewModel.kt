/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate.ui.viewmodel

import android.os.Bundle
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import edu.wisc.cameramate.data.local.PhotoStorage
import edu.wisc.cameramate.data.ml.FaceDetector
import edu.wisc.cameramate.data.remote.BeautifyAdviceClient
import edu.wisc.cameramate.data.remote.FalBeautifyClient
import edu.wisc.cameramate.data.remote.EnhancementClient
import edu.wisc.cameramate.domain.model.BeautifyAdvice
import edu.wisc.cameramate.domain.model.BeautifyPlan
import edu.wisc.cameramate.domain.model.CameraAdjustments
import edu.wisc.cameramate.domain.model.CameraLimits
import edu.wisc.cameramate.domain.model.EnhancementRules
import edu.wisc.cameramate.domain.model.ShotScore
import edu.wisc.cameramate.image.ImagePipeline
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Retains camera settings and photo selection across activity recreation. */
class SessionViewModel(private val savedState: SavedStateHandle) : ViewModel() {
    enum class EnhancementStatus { IDLE, LOADING, READY, ERROR, CANCELLED, SAVED, SAVE_ERROR }
    enum class BeautifyStatus { IDLE, LOADING, READY, ERROR, CANCELLED, SAVE_ERROR }
    private val enhancementMutable = MutableStateFlow(EnhancementStatus.IDLE)
    val enhancementState = enhancementMutable.asStateFlow()
    private var enhancementJob: Job? = null
    private var generation = 0L
    private val beautifyMutable = MutableStateFlow(BeautifyStatus.IDLE)
    val beautifyState = beautifyMutable.asStateFlow()
    private var beautifyJob: Job? = null
    private var beautifyGeneration = 0L
    private var beautifyPreviousStrength: Float? = null
    var enhancementStarted: Boolean
        get() = savedState["enhancementStarted"] ?: false
        private set(value) {
            savedState["enhancementStarted"] = value
        }
    var variantsPath: String?
        get() = savedState["variantsPath"]
        private set(value) {
            savedState["variantsPath"] = value
        }
    var selectedStyle: String
        get() = savedState["selectedStyle"] ?: "original"
        private set(value) {
            savedState["selectedStyle"] = value
        }
    var expandedPhoto: Boolean
        get() = savedState["expandedPhoto"] ?: false
        set(value) {
            savedState["expandedPhoto"] = value
        }
    var comparisonScroll: Int
        get() = savedState["comparisonScroll"] ?: 0
        set(value) {
            savedState["comparisonScroll"] = value
        }
    private var savedStyles: String
        get() = savedState["savedStyles"] ?: ""
        set(value) {
            savedState["savedStyles"] = value
        }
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
    var beautifyStarted: Boolean
        get() = savedState["beautifyStarted"] ?: false
        private set(value) {
            savedState["beautifyStarted"] = value
        }
    var beautifyPath: String?
        get() = savedState["beautifyPath"]
        private set(value) {
            savedState["beautifyPath"] = value
        }
    var beautifyStrength: Float
        get() = savedState["beautifyStrength"] ?: 0.75f
        private set(value) {
            savedState["beautifyStrength"] = value.coerceIn(0f, 1f)
        }
    var beautifyExpanded: Boolean
        get() = savedState["beautifyExpanded"] ?: false
        set(value) {
            savedState["beautifyExpanded"] = value
        }
    var savedBeautified: Boolean
        get() = savedState["savedBeautified"] ?: false
        set(value) {
            savedState["savedBeautified"] = value
        }
    var beautifyFaceCount: Int
        get() = savedState["beautifyFaceCount"] ?: 0
        private set(value) {
            savedState["beautifyFaceCount"] = value.coerceIn(0, 8)
        }
    val beautifying get() = beautifyMutable.value == BeautifyStatus.LOADING
    val hasBeautify: Boolean get() = beautifyPath?.let { path ->
        File(path, "beautify.json").isFile && File(path, "original.jpg").isFile && File(path, "beautified.jpg").isFile
    } == true

    fun validateRestoredBeautify() {
        if (beautifying) return
        if (beautifyStarted && (original == null || !hasBeautify)) {
            beautifyPath = null
            beautifyExpanded = false
            beautifyFaceCount = 0
            beautifyMutable.value = BeautifyStatus.ERROR
        } else if (hasBeautify) {
            beautifyFaceCount = try {
                BeautifyPlan.parse(File(checkNotNull(beautifyPath), "beautify.json").readText()).faces.size
            } catch (e: Exception) {
                android.util.Log.w("CameraMateBeautify", "Restored beauty JSON is invalid", e)
                beautifyPath = null
                beautifyStarted = false
                beautifyMutable.value = BeautifyStatus.ERROR
                0
            }
            if (beautifyMutable.value == BeautifyStatus.IDLE) beautifyMutable.value = BeautifyStatus.READY
        }
    }

    /** Runs the on-device beauty pass; the caller confirms any replacement of an enhancement first. */
    @Suppress("ComplexCondition")
    fun beautify(detector: FaceDetector, strength: Float = beautifyStrength) {
        val source = original ?: return
        if (enhancing || saving || beautifying || hasVariants || hasBeautify) return
        startBeautify(source, detector, strength, replace = false)
    }

    /** Uploads one preview for an AI region plan, then renders the plan locally. */
    @Suppress("ComplexCondition")
    fun beautifyWithAdvice(client: BeautifyAdviceClient, detector: FaceDetector, strength: Float = beautifyStrength) {
        val source = original ?: return
        if (enhancing || saving || beautifying || hasVariants || hasBeautify) return
        val token = ++beautifyGeneration
        val path = shotPath
        beautifyStarted = true
        beautifyStrength = strength
        beautifyExpanded = false
        savedBeautified = false
        beautifyMutable.value = BeautifyStatus.LOADING
        beautifyJob = viewModelScope.launch {
            var prepared: File? = null
            try {
                val jpeg = withContext(kotlinx.coroutines.Dispatchers.IO) { ImagePipeline.encodeJpegForAnalysis(source) }
                val advice = client.analyze(jpeg)
                prepared = PhotoStorage.prepareBeautify(source, strength, detector, advice)
                ensureActive()
                if (beautifyGeneration != token || shotPath != path) return@launch
                val committed = checkNotNull(prepared)
                beautifyPath = committed.absolutePath
                val plan = BeautifyPlan.parse(File(committed, "beautify.json").readText())
                beautifyFaceCount = plan.faces.size
                beautifyStrength = plan.strength.toFloat()
                prepared = null
                beautifyMutable.value = BeautifyStatus.READY
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("CameraMateBeautify", "AI advice or beauty render failed", e)
                if (beautifyGeneration == token && shotPath == path) {
                    message = e.message ?: "AI Beautify couldn't analyze this photo. Your original is safe."
                    beautifyMutable.value = BeautifyStatus.ERROR
                }
            } finally {
                prepared?.deleteRecursively()
            }
        }
    }

    /** Uploads one preview to fal Nano Banana and stores the returned beauty image locally. */
    @Suppress("ComplexCondition")
    fun beautifyWithFal(client: FalBeautifyClient, detector: FaceDetector, strength: Float = beautifyStrength) {
        val source = original ?: return
        if (enhancing || saving || beautifying || hasVariants || hasBeautify) return
        val token = ++beautifyGeneration
        val path = shotPath
        beautifyStarted = true
        beautifyStrength = strength
        beautifyExpanded = false
        savedBeautified = false
        beautifyMutable.value = BeautifyStatus.LOADING
        beautifyJob = viewModelScope.launch {
            var prepared: File? = null
            try {
                val jpeg = withContext(kotlinx.coroutines.Dispatchers.IO) { ImagePipeline.encodeJpegForAnalysis(source) }
                val cloud = client.beautify(jpeg)
                prepared = PhotoStorage.prepareFalBeautify(source, cloud, strength, detector)
                ensureActive()
                if (beautifyGeneration != token || shotPath != path) return@launch
                val committed = checkNotNull(prepared)
                beautifyPath = committed.absolutePath
                val plan = BeautifyPlan.parse(File(committed, "beautify.json").readText())
                beautifyFaceCount = plan.faces.size
                beautifyStrength = plan.strength.toFloat()
                prepared = null
                beautifyMutable.value = BeautifyStatus.READY
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("CameraMateBeautify", "fal beauty failed", e)
                if (beautifyGeneration == token && shotPath == path) {
                    message = e.message ?: "AI Beautify couldn't process this photo. Your original is safe."
                    beautifyMutable.value = BeautifyStatus.ERROR
                }
            } finally {
                prepared?.deleteRecursively()
            }
        }
    }

    /** Re-renders the preview at a new strength after a short UI debounce. */
    fun applyBeautifyStrength(detector: FaceDetector, strength: Float) {
        val source = original ?: return
        beautifyStrength = strength
        if (saving || beautifying || !hasBeautify) return
        val directory = beautifyPath
        val cloud = directory?.let { path ->
            val file = File(path, "cloud.jpg")
            if (file.isFile) file.readBytes() else null
        }
        val advice = if (cloud == null) {
            directory?.let { path ->
                val file = File(path, "advice.json")
                if (file.isFile) runCatching { BeautifyAdvice.parse(file.readText()) }.getOrNull() else null
            }
        } else {
            null
        }
        startBeautify(source, detector, strength, replace = true, advice = advice, cloud = cloud)
    }

    private fun startBeautify(
        source: File,
        detector: FaceDetector,
        strength: Float,
        replace: Boolean,
        advice: BeautifyAdvice? = null,
        cloud: ByteArray? = null
    ) {
        val previousPath = if (replace) beautifyPath else null
        val previousStrength = beautifyStrength
        beautifyPreviousStrength = if (replace) previousStrength else null
        val token = ++beautifyGeneration
        val path = shotPath
        beautifyStarted = true
        beautifyStrength = strength
        beautifyExpanded = false
        savedBeautified = false
        beautifyMutable.value = BeautifyStatus.LOADING
        beautifyJob = viewModelScope.launch {
            var prepared: File? = null
            try {
                prepared = if (cloud != null) {
                    PhotoStorage.prepareFalBeautify(source, cloud, strength, detector)
                } else {
                    PhotoStorage.prepareBeautify(source, strength, detector, advice)
                }
                ensureActive()
                if (beautifyGeneration != token || shotPath != path) return@launch
                val committed = checkNotNull(prepared)
                beautifyPath = committed.absolutePath
                val plan = BeautifyPlan.parse(File(committed, "beautify.json").readText())
                beautifyFaceCount = plan.faces.size
                beautifyStrength = plan.strength.toFloat()
                beautifyPreviousStrength = null
                prepared = null
                if (previousPath != null && previousPath != committed.absolutePath) File(previousPath).deleteRecursively()
                beautifyMutable.value = BeautifyStatus.READY
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("CameraMateBeautify", "Beautify failed", e)
                if (beautifyGeneration == token && shotPath == path) {
                    if (previousPath != null && hasBeautify) {
                        beautifyStrength = previousStrength
                        beautifyPreviousStrength = null
                        beautifyMutable.value = BeautifyStatus.READY
                    } else {
                        beautifyMutable.value = BeautifyStatus.ERROR
                    }
                }
            } finally {
                prepared?.deleteRecursively()
            }
        }
    }

    fun cancelBeautify() {
        beautifyGeneration++
        beautifyJob?.cancel()
        beautifyJob = null
        if (beautifying) {
            val previousStrength = beautifyPreviousStrength
            beautifyPreviousStrength = null
            if (hasBeautify) {
                if (previousStrength != null) beautifyStrength = previousStrength
                beautifyMutable.value = BeautifyStatus.READY
            } else {
                beautifyMutable.value = BeautifyStatus.CANCELLED
            }
        }
    }

    /** Clears the beauty preview without touching the original; used when switching edits or photos. */
    fun clearBeautify() {
        cancelBeautify()
        beautifyPath = null
        beautifyStarted = false
        beautifyStrength = 0.75f
        beautifyExpanded = false
        savedBeautified = false
        beautifyFaceCount = 0
        beautifyPreviousStrength = null
        beautifyMutable.value = BeautifyStatus.IDLE
    }

    fun clearBeautifyPreview() = clearBeautify()

    fun clearEnhancementPreview() = clearEnhancement()

    fun saveBeautified(context: android.content.Context, detector: FaceDetector) {
        val source = original ?: return
        val directory = beautifyPath?.let(::File) ?: return
        if (saving || beautifying || savedBeautified) return
        val photoIdentity = shotPath
        val started = android.os.SystemClock.elapsedRealtime()
        saving = true
        viewModelScope.launch {
            try {
                val output = PhotoStorage.renderBeautifyFull(source, directory, detector)
                PhotoStorage.save(context.applicationContext, output, "beautified")
                if (shotPath == photoIdentity) {
                    savedBeautified = true
                    beautifyMutable.value = BeautifyStatus.READY
                    android.util.Log.i(
                        "CameraMateBeautify",
                        "Saved beautified photo in ${android.os.SystemClock.elapsedRealtime() - started} ms"
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("CameraMateBeautify", "Saving beautified photo failed", e)
                beautifyMutable.value = BeautifyStatus.SAVE_ERROR
            } finally {
                saving = false
            }
        }
    }

    @Suppress("CyclomaticComplexMethod", "ComplexCondition")
    fun enhance(client: EnhancementClient) {
        val source = original ?: return
        if (enhancing || saving || hasVariants || beautifyStarted) return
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
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("CameraMateEnhance", "Enhancement failed", e)
                if (generation == token && shotPath == path) enhancementMutable.value = EnhancementStatus.ERROR
            } finally {
                prepared?.deleteRecursively()
            }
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

    @Suppress("ComplexCondition")
    fun saveSelected(context: android.content.Context) {
        val source = original ?: return
        if (saving || enhancing || selectedSaved || beautifyStarted) return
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
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                enhancementMutable.value = EnhancementStatus.SAVE_ERROR
            } finally {
                saving = false
            }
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

    /* Generated with the assistance of Anthropic Claude */
    /** T-34: the film roll loaded on the viewfinder; null shoots without a film look. */
    var film: edu.wisc.cameramate.image.FilmStock?
        get() = edu.wisc.cameramate.image.FilmStock.fromId(savedState["film"])
        set(value) {
            savedState["film"] = value?.id
        }

    /* Generated with the assistance of OpenAI Codex */
    var levelEnabled: Boolean
        get() = savedState["levelEnabled"] ?: false
        set(value) {
            savedState["levelEnabled"] = value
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
    /* Generated with the assistance of Anthropic Claude */
    /**
     * Live guidance is hidden for M4 (T-27): the mode strip is gone and this always starts false, so a saved
     * Live choice from an older version cannot bring it back. The Live code paths stay in place for now.
     */
    var liveGuidance: Boolean = false

    /** Overall of the previous camera-view score in this round of Score again (T-27); null before the first. */
    var previousViewScore: Double? = null

    /** Change from [previousViewScore] to the current score; null for the first score of a round. */
    var scoreDelta: Double? = null

    /** Consecutive Score again results that did not rise enough; see [edu.wisc.cameramate.domain.logic.ScoreLoop]. */
    var stalledRounds: Int = 0

    /** When the previous camera score arrived ([android.os.SystemClock.elapsedRealtime]); null before the first. */
    var previousViewScoreAt: Long? = null

    /* Generated with the assistance of Anthropic Claude */
    /** On-device Gemma explanation of [shotScore] (T-33); transient, it is redone after the activity is recreated. */
    var aiState: AiExplainState = AiExplainState.Idle

    /** True when AI tips can be offered at all: on this phone, in the cloud, or both. */
    var aiSupported: Boolean = false

    /** True when this phone has enough memory for the on-device model. */
    var aiDeviceSupported: Boolean = false

    /** The engine the user chose for AI tips; null until they choose (they are asked on first use). */
    var aiEngine: AiEngine? = null

    /** True when the model file is downloaded and verified. */
    var aiModelReady: Boolean = false

    /** Small copy of the camera frame that [shotScore] was computed from, for the explanation; null for photos. */
    var scoredFrame: android.graphics.Bitmap? = null

    fun resetScoreRound() {
        previousViewScore = null
        previousViewScoreAt = null
        scoreDelta = null
        stalledRounds = 0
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
            if (shotPath != value) {
                clearEnhancement()
                clearBeautify()
            }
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

    /** The photo kept by [rememberPhoto], while its file still exists. */
    val recentPhoto: File?
        get() = savedState.get<Bundle>("recentPhoto")?.getString("shotPath")
            ?.let { File(it, "original.jpg") }?.takeIf(File::exists)

    val hasRecentPhoto: Boolean get() = recentPhoto != null

    /* Generated with the assistance of Anthropic Claude */
    /** A photo taken in the app that no version of has been saved to Photos yet (T-36). */
    val photoUnsaved: Boolean
        get() = original != null && !imported && !savedOriginal && !savedEnhanced && !savedBeautified && savedStyles.isEmpty()

    /** Retains one recoverable photo without exporting an edit the user has not chosen. */
    fun rememberPhoto() {
        if (original == null) return
        savedState["recentPhoto"] = Bundle().apply {
            for (key in PHOTO_STRINGS) putString(key, savedState.get<String>(key))
            for (key in PHOTO_FLAGS) putBoolean(key, savedState.get<Boolean>(key) ?: false)
            for (key in PHOTO_FLOATS) putFloat(key, savedState.get<Float>(key) ?: 0.75f)
        }
    }

    fun restorePhoto() {
        if (!hasRecentPhoto) return
        val recent = savedState.get<Bundle>("recentPhoto") ?: return
        for (key in PHOTO_STRINGS) savedState[key] = recent.getString(key)
        for (key in PHOTO_FLAGS) savedState[key] = recent.getBoolean(key)
        for (key in PHOTO_FLOATS) savedState[key] = recent.getFloat(key, 0.75f)
        liveResult = false
        message = "Your last photo and edit are ready."
        validateRestoredEnhancement()
        validateRestoredBeautify()
    }

    private companion object {
        val PHOTO_STRINGS = listOf("shotPath", "resultPath", "suggestion", "cameraSummary", "variantsPath", "selectedStyle", "savedStyles", "beautifyPath")
        val PHOTO_FLAGS = listOf(
            "imported",
            "showAdjusted",
            "savedOriginal",
            "savedEnhanced",
            "enhancementStarted",
            "beautifyStarted",
            "beautifyExpanded",
            "savedBeautified"
        )
        val PHOTO_FLOATS = listOf("beautifyStrength")
    }

    private fun readCamera(key: String): CameraAdjustments {
        val values = savedState.get<DoubleArray>(key) ?: return CameraAdjustments(1.0, 0.0, null)
        return CameraAdjustments(values[0], values[1], values[2].takeUnless { it.isNaN() })
    }
    private fun writeCamera(key: String, values: CameraAdjustments) {
        savedState[key] = doubleArrayOf(values.zoomRatio, values.exposureEv, values.focusDistanceDiopters ?: Double.NaN)
    }
}
