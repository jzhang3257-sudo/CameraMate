package edu.wisc.cameramate.ui

import android.Manifest
import android.app.AlertDialog
import android.graphics.Bitmap
import android.os.SystemClock
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.camera.core.CameraSelector
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import edu.wisc.cameramate.R
import edu.wisc.cameramate.camera.CameraSession
import edu.wisc.cameramate.data.local.AnalysisHistoryRepository
import edu.wisc.cameramate.data.local.CameraMateDatabase
import edu.wisc.cameramate.data.local.PhotoImport
import edu.wisc.cameramate.data.local.PhotoStorage
import edu.wisc.cameramate.data.remote.EnhancementClient
import edu.wisc.cameramate.domain.logic.CompositionGeometry
import edu.wisc.cameramate.domain.model.CameraAdjustments
import edu.wisc.cameramate.ui.camera.CameraScreen
import edu.wisc.cameramate.ui.photo.PhotoPreview
import edu.wisc.cameramate.ui.viewmodel.SampleScore
import edu.wisc.cameramate.ui.viewmodel.SessionViewModel
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray

class MainActivity : ComponentActivity() {
    private val session: SessionViewModel by viewModels()
    private val scoreHistory by lazy {
        AnalysisHistoryRepository(CameraMateDatabase.getInstance(applicationContext).analysisHistoryDao())
    }
    private lateinit var camera: CameraSession
    private lateinit var screen: CameraScreen
    private var ready = false
    private var busy = false
    private var work: Job? = null
    private var binding: Job? = null
    private lateinit var photoPreview: PhotoPreview
    private val pickPhoto = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            lifecycleScope.launch {
                lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) }
                importPhoto(uri)
            }
        }
    }
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) {
            startCamera()
        } else {
            session.message = "Camera access is off. You can still choose a photo. Tap Enable camera to open settings."
            render()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        camera = CameraSession(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        screen = CameraScreen(this)
        photoPreview = PhotoPreview(screen.photo, lifecycleScope)
        setContentView(screen)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { session.savingState.collect { render() } }
        }
        /* Generated with the assistance of OpenAI Codex */
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    delay(3000)
                    if (session.liveGuidance && !session.liveGuidancePaused && ready && !busy &&
                        !session.saving && (session.original == null || session.liveResult) &&
                        screen.preview.previewStreamState.value == PreviewView.StreamState.STREAMING
                    ) {
                        previewSampleScore()
                    }
                }
            }
        }
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    when {
                        session.saving -> Unit
                        busy -> cancelWork()
                        session.original != null -> nextPhoto(false)
                        else -> finish()
                    }
                }
            }
        )
        render()
    }

    override fun onStart() {
        super.onStart()
        if ((!session.imported || session.liveResult) && hasPermission()) startCamera() else render()
    }

    override fun onStop() {
        val cameraWasReady = ready
        ready = false
        if (busy) session.message = "Paused. Your photo and previous edit are safe. Try again when ready."
        work?.cancel()
        binding?.cancel()
        photoPreview.clear()
        if (cameraWasReady) session.desiredCamera = camera.effective
        camera.close()
        super.onStop()
    }

    private fun hasPermission() = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun startCamera() {
        if ((session.imported && !session.liveResult) || binding?.isActive == true) return
        session.message = "Starting camera..."
        render()
        binding = lifecycleScope.launch {
            try {
                val desired = session.desiredCamera
                camera.bind(this@MainActivity, screen.preview, session.lensFacing, session.flashMode)
                if (desired != CameraAdjustments(1.0, 0.0, null)) {
                    val results = camera.apply(desired)
                    if (hasControlFailure(results)) session.message = "Some camera adjustments could not be restored. You can still take a photo."
                }
                kotlin.coroutines.coroutineContext.ensureActive()
                check(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
                updateCameraState()
                ready = true
                if (session.message == "Starting camera...") session.message = "Camera ready. Find your frame."
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                session.message = "Camera isn't available. Close other camera apps, or choose a photo."
                ready = false
            } finally {
                render()
            }
        }
    }

    private fun render() {
        if (!::screen.isInitialized) return
        if (lifecycle.currentState == Lifecycle.State.DESTROYED) return
        screen.render(
            session,
            busy || session.saving,
            ready,
            CameraScreen.Events(
                capture = ::requestCapture, compose = ::compose, score = { previewSampleScore(recordHistory = true) },
                mode = ::selectGuidanceMode,
                pauseGuidance = ::toggleLiveGuidance,
                zoom = { value ->
                    cameraAction("Changing framing...") {
                        camera.cancelFocus()
                        camera.setZoom(value)
                        session.focusStatus = "Continuous autofocus"
                        screen.overlay.showFocus(null, "")
                    }
                },
                exposure = { delta -> cameraAction("Changing exposure...") { camera.setExposure(camera.effective.exposureEv + delta) } },
                focus = { point ->
                    cameraAction("Focusing...") {
                        session.focusStatus = "Tap focus: ${camera.focus(screen.preview, point).replace('_', ' ')}"
                        screen.overlay.showFocus(point, session.focusStatus)
                    }
                },
                flip = ::flipCamera,
                flash = {
                    if (ready && !busy) {
                        session.flashMode = camera.setFlash((session.flashMode + 1) % 3)
                        render()
                    }
                },
                grid = {
                    session.grid = !session.grid
                    render()
                },
                choose = { pickPhoto.launch("image/*") }, enhance = ::enhance,
                compare = { adjusted ->
                    if (session.liveResult || session.showAdjusted != adjusted) session.sampleScore = null
                    session.showAdjusted = adjusted
                    session.liveResult = false
                    render()
                },
                live = ::returnToCamera, save = ::savePhoto,
                next = { nextPhoto(session.imported) }, resume = ::resumePhoto, cancel = ::cancelWork, reset = ::resetCamera
            )
        )
        val file = if (session.showAdjusted) session.adjusted ?: session.original else session.original
        if (file != null && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) showPhoto(file)
    }

    private fun requestCapture() {
        when {
            ready -> capture()
            hasPermission() -> startCamera()
            getPreferences(MODE_PRIVATE).getBoolean("cameraRequested", false) && !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) ->
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            else -> {
                getPreferences(MODE_PRIVATE).edit().putBoolean("cameraRequested", true).apply()
                permission.launch(Manifest.permission.CAMERA)
            }
        }
    }

    /* Generated with the assistance of OpenAI Codex */
    private fun selectGuidanceMode(live: Boolean) {
        if (busy || session.saving || session.liveGuidance == live) return
        session.liveGuidance = live
        session.liveGuidancePaused = false
        session.sampleScore = null
        session.message = getString(if (live) R.string.guidance_live_demo_status else R.string.guidance_manual_demo_status)
        if (live && ready) previewSampleScore() else render()
    }

    private fun toggleLiveGuidance() {
        if (busy || session.saving || !session.liveGuidance) return
        session.liveGuidancePaused = !session.liveGuidancePaused
        session.message = getString(
            if (session.liveGuidancePaused) R.string.guidance_paused_status else R.string.guidance_live_demo_status
        )
        if (!session.liveGuidancePaused && ready) previewSampleScore() else render()
    }

    private fun returnToCamera() {
        if (busy || session.saving) return
        session.liveResult = true
        session.sampleScore = null
        session.message = getString(if (session.liveGuidance) R.string.guidance_live_demo_status else R.string.guidance_manual_demo_status)
        if (!ready && hasPermission()) startCamera() else render()
    }

    /* Generated with the assistance of OpenAI Codex */
    private fun previewSampleScore(recordHistory: Boolean = false) {
        if (busy || session.saving) return
        val forPhoto = session.original != null && !session.liveResult
        if (!forPhoto && !ready) return

        val lighting = sampleDimensionScore()
        val composition = sampleDimensionScore()
        val framing = sampleDimensionScore()
        val priority = listOf(
            getString(R.string.sample_score_lighting) to lighting,
            getString(R.string.sample_score_composition) to composition,
            getString(R.string.sample_score_framing) to framing
        ).minBy { it.second }.first
        val advice = when (priority) {
            getString(R.string.sample_score_lighting) -> getString(R.string.sample_advice_lighting)
            getString(R.string.sample_score_composition) -> getString(R.string.sample_advice_composition)
            else -> getString(R.string.sample_advice_framing)
        }
        val overall = ((lighting + composition + framing) / 3.0 * 10.0).roundToInt() / 10.0
        val generatedScore = SampleScore(overall, lighting, composition, framing, priority, advice, forPhoto)
        session.sampleScore = generatedScore
        session.message = getString(R.string.sample_score_generated_message)
        if (recordHistory) {
            val photoPath = if (forPhoto) {
                (if (session.showAdjusted) session.adjusted else session.original)?.absolutePath
            } else {
                null
            }
            lifecycleScope.launch {
                try {
                    scoreHistory.record(
                        source = if (forPhoto) "PHOTO" else "CAMERA_VIEW",
                        photoPath = photoPath,
                        resultKind = "DEMO_RANDOMIZED",
                        overallScore = overall,
                        lightingScore = lighting,
                        compositionScore = composition,
                        framingScore = framing,
                        priority = priority,
                        advice = advice,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    if (session.sampleScore == generatedScore) {
                        session.message = "Demo score shown; local history could not be saved."
                        render()
                    }
                }
            }
        }
        render()
    }

    private fun sampleDimensionScore(): Double = (Random.nextDouble(6.0, 10.01) * 10.0).roundToInt() / 10.0

    /* Generated with the assistance of OpenAI Codex */
    private fun capture() = runWork("Taking your photo...") {
        val directory = File(filesDir, "shots/${UUID.randomUUID()}").apply { check(mkdirs()) }
        camera.takePhoto(directory.resolve("original.jpg"), screen.preview)
        selectPhoto(directory, false)
    }

    private fun importPhoto(uri: Uri) = runWork("Opening your photo...") {
        val file = PhotoImport.copy(this@MainActivity, uri, filesDir)
        binding?.cancel()
        session.desiredCamera = camera.effective
        camera.close()
        ready = false
        selectPhoto(checkNotNull(file.parentFile), true)
    }

    private fun selectPhoto(directory: File, imported: Boolean) {
        session.rememberPhoto()
        session.shotPath = directory.absolutePath
        session.resultPath = null
        session.sampleScore = null
        session.imported = imported
        session.showAdjusted = false
        session.liveResult = false
        session.suggestion = ""
        session.cameraSummary = ""
        session.savedOriginal = imported
        session.savedEnhanced = false
        session.message = if (imported) {
            "Photo ready. Its working copy stays in app storage."
        } else {
            "Photo ready. It stays in app storage until you save it to Photos."
        }
        photoPreview.clear()
    }

    private fun enhance() {
        AlertDialog.Builder(this)
            .setMessage("Photo enhancement is currently unavailable. This action does not upload your photo.")
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun updateCameraState() {
        session.desiredCamera = camera.effective
        val caps = camera.capabilities()
        session.zoomMin = caps.getDouble("zoomMin")
        session.zoomMax = caps.getDouble("zoomMax")
        session.exposureMin = caps.getDouble("exposureMinEv")
        session.exposureMax = caps.getDouble("exposureMaxEv")
        session.exposureStep = caps.getDouble("exposureStepEv")
        session.hasFlash = camera.hasFlash()
        session.flashMode = camera.flashMode
        session.canFlip = camera.hasCamera(if (session.lensFacing == CameraSelector.LENS_FACING_BACK) 0 else 1)
    }

    private fun cameraAction(message: String, action: suspend () -> Unit) {
        if (!ready) return
        runWork(message) {
            val generation = camera.generation
            try {
                action()
            } finally {
                if (ready && camera.generation == generation) updateCameraState()
            }
            if (camera.generation != generation) return@runWork
            session.message = "Camera ready. Settings apply to your next shot."
        }
    }

    private fun flipCamera() {
        if (!ready || busy || session.saving) return
        val target = if (session.lensFacing == CameraSelector.LENS_FACING_BACK) CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
        if (!camera.hasCamera(target)) return
        camera.close()
        ready = false
        session.lensFacing = target
        session.desiredCamera = CameraAdjustments(1.0, 0.0, null)
        session.composeAdvice = ""
        session.focusStatus = "Continuous autofocus"
        screen.overlay.showFocus(null, "")
        startCamera()
    }

    private fun compose() {
        AlertDialog.Builder(this)
            .setTitle("AI Compose uses the cloud")
            .setMessage("A snapshot of your camera preview will be sent to OpenRouter and Gemini for analysis. It is not automatically saved as a photo. Continue?")
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton("Continue") { _, _ -> composeConfirmed() }
            .show()
    }

    private fun composeConfirmed() = runWork("Hold your frame steady. AI is choosing focus, framing and exposure...") {
        /* Generated with the assistance of OpenAI Codex */
        session.sampleScore = null
        check(ready && screen.preview.previewStreamState.value == PreviewView.StreamState.STREAMING)
        val snapshot = checkNotNull(screen.preview.bitmap)
        val width = screen.preview.width
        val height = screen.preview.height
        val rotation = screen.preview.display?.rotation
        val generation = camera.generation
        val before = camera.effective
        val caps = camera.capabilities()
        val started = SystemClock.elapsedRealtime()
        val jpeg = withContext(Dispatchers.Default) {
            try {
                val scale = minOf(1.0, 1280.0 / maxOf(snapshot.width, snapshot.height))
                val scaled = Bitmap.createScaledBitmap(
                    snapshot,
                    (snapshot.width * scale).toInt().coerceAtLeast(1),
                    (snapshot.height * scale).toInt().coerceAtLeast(1),
                    true
                )
                try {
                    ByteArrayOutputStream().use {
                        scaled.compress(Bitmap.CompressFormat.JPEG, 80, it)
                        it.toByteArray()
                    }
                } finally {
                    if (scaled !== snapshot) scaled.recycle()
                }
            } finally {
                snapshot.recycle()
            }
        }
        val plan = EnhancementClient().compose(jpeg, caps)
        check(
            ready && generation == camera.generation && camera.effective == before &&
                width == screen.preview.width && height == screen.preview.height && rotation == screen.preview.display?.rotation &&
                SystemClock.elapsedRealtime() - started < 60000
        ) { "The viewfinder changed. Compose again." }
        session.message = "Applying focus, framing and exposure..."
        render()
        try {
            val results = camera.applyComposition(plan, screen.preview)
            kotlin.coroutines.coroutineContext.ensureActive()
            updateCameraState()
            session.composeAdvice = plan.reason
            val focus = results.getJSONObject(0).optString("focusStatus", "unconfirmed")
            session.focusStatus = "AI subject focus: ${focus.replace('_', ' ')}"
            screen.overlay.showFocus(CompositionGeometry.remap(plan.focusPoint, before.zoomRatio, camera.effective.zoomRatio), "AI: ${focus.replace('_', ' ')}")
            val partial = (0 until results.length()).any {
                results.getJSONObject(it).optString("status") !in listOf("focused", "applied", "clamped_or_quantized")
            }
            session.message = if (partial) {
                "Some controls were not confirmed. Check the viewfinder; you can still take a photo."
            } else {
                "AI camera settings applied. Take your photo when ready."
            }
            withContext(Dispatchers.IO) {
                File(filesDir, "composition-last.json").writeText(
                    plan.toJson().put("results", results)
                        .put("actualZoom", camera.effective.zoomRatio).put("actualEv", camera.effective.exposureEv).toString(2)
                )
            }
        } catch (e: Exception) {
            if (camera.generation == generation) restoreAfterFailure(before)
            throw e
        }
    }

    private suspend fun restoreAfterFailure(previous: CameraAdjustments) = withContext(kotlinx.coroutines.NonCancellable) {
        session.desiredCamera = previous
        if (ready && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            try {
                kotlinx.coroutines.withTimeout(3000) { camera.apply(previous) }
            } catch (_: Exception) {
                session.message = "Your photo is safe. Camera settings will be restored when the camera restarts."
            }
        }
    }

    private fun hasControlFailure(controls: JSONArray) = (0 until controls.length()).any {
        controls.getJSONObject(it).optString("status") !in listOf("applied", "clamped_or_quantized")
    }

    private fun resetCamera() = runWork("Restoring camera settings...") {
        check(ready) { "Camera isn't ready yet. Please try again." }
        val results = camera.apply(CameraAdjustments(1.0, 0.0, null))
        session.desiredCamera = camera.effective
        session.liveResult = true
        session.cameraSummary = ""
        session.composeAdvice = ""
        session.focusStatus = "Continuous autofocus"
        screen.overlay.showFocus(null, "")
        session.message = if (hasControlFailure(results)) "Some camera settings could not be restored." else "Camera restored. Your photo edit is kept."
    }

    private fun savePhoto() = runWork("Saving to Photos...") {
        val enhanced = session.showAdjusted && session.adjusted != null
        val source = checkNotNull(if (enhanced) session.adjusted else session.original)
        publishPhoto(source, enhanced)
    }

    private suspend fun publishPhoto(source: File, enhanced: Boolean) = withContext(kotlinx.coroutines.NonCancellable) {
        session.saving = true
        render()
        try {
            PhotoStorage.save(applicationContext, source, enhanced)
            if (enhanced) session.savedEnhanced = true else session.savedOriginal = true
            session.message = "Saved to Photos in the CameraMate album."
        } finally {
            session.saving = false
        }
    }

    private fun nextPhoto(choose: Boolean) {
        if (busy || session.saving) return
        if (choose) {
            pickPhoto.launch("image/*")
            return
        }
        session.rememberPhoto()
        photoPreview.clear()
        session.sampleScore = null
        session.imported = false
        session.shotPath = null
        session.resultPath = null
        session.suggestion = ""
        session.cameraSummary = ""
        session.savedOriginal = false
        session.savedEnhanced = false
        session.showAdjusted = false
        session.liveResult = false
        screen.photo.setImageDrawable(null)
        session.message = "Find your next frame."
        if (!ready && hasPermission()) startCamera()
        render()
    }

    private fun resumePhoto() {
        if (busy || session.saving) return
        session.restorePhoto()
        if (session.imported) {
            binding?.cancel()
            camera.close()
            ready = false
        }
        photoPreview.clear()
        render()
    }

    private fun runWork(message: String, operation: suspend () -> Unit) {
        if (busy || session.saving || work?.isCompleted == false) return
        busy = true
        session.message = message
        render()
        work = lifecycleScope.launch {
            try {
                operation()
            } catch (e: CancellationException) {
                throw e
            } catch (_: java.io.IOException) {
                session.message = "The service or photo storage is unavailable right now. Please try again. Your photo is safe."
            } catch (_: Exception) {
                session.message = "Couldn't finish. Check the viewfinder or selected photo and try again. Your previous photo edit is safe."
            } finally {
                busy = false
                render()
            }
        }
    }

    private fun cancelWork() {
        work?.cancel()
        session.desiredCamera = camera.effective
        session.message = "Cancelled. Your photo and previous edit are safe."
    }

    private fun showPhoto(file: File) {
        photoPreview.show(file, session.showAdjusted) {
            session.message = "Couldn't display this photo. Choose another photo to continue."
            render()
        }
    }
}
