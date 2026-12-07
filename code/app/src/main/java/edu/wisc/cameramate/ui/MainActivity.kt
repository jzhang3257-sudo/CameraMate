package edu.wisc.cameramate.ui

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.OrientationEventListener
import android.view.Surface
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.camera.core.CameraSelector
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.core.graphics.scale
import edu.wisc.cameramate.R
import edu.wisc.cameramate.camera.CameraSession
import edu.wisc.cameramate.camera.VideoRecorder
import edu.wisc.cameramate.data.local.AnalysisHistoryRepository
import edu.wisc.cameramate.data.local.CameraMateDatabase
import edu.wisc.cameramate.data.local.PhotoImport
import edu.wisc.cameramate.data.local.PhotoStorage
import edu.wisc.cameramate.data.ml.CropRankerScorer
import edu.wisc.cameramate.data.ml.FaceDetectors
import edu.wisc.cameramate.data.ml.GemmaExplainer
import edu.wisc.cameramate.data.ml.GemmaExplainers
import edu.wisc.cameramate.data.ml.GemmaModelStore
import edu.wisc.cameramate.data.ml.ModelProgress
import edu.wisc.cameramate.data.remote.FalBeautifyClient
import edu.wisc.cameramate.data.ml.ShotScorers
import edu.wisc.cameramate.data.remote.CloudTipsClient
import edu.wisc.cameramate.data.remote.EnhancementClient
import edu.wisc.cameramate.domain.logic.AiTips
import edu.wisc.cameramate.domain.logic.CaptureMode
import edu.wisc.cameramate.domain.logic.RecordingFormat
import edu.wisc.cameramate.domain.logic.TurnRateCheck
import edu.wisc.cameramate.domain.logic.CameraMotionFilter
import edu.wisc.cameramate.domain.logic.CameraFeedback
import edu.wisc.cameramate.domain.logic.CompositionGeometry
import edu.wisc.cameramate.domain.logic.SceneCheck
import edu.wisc.cameramate.domain.logic.ScoreLoop
import edu.wisc.cameramate.domain.logic.LensGeometry
import edu.wisc.cameramate.domain.model.CameraAdjustments
import edu.wisc.cameramate.domain.model.CameraLimits
import edu.wisc.cameramate.domain.model.FocusPoint
import edu.wisc.cameramate.domain.model.ShotScore
import edu.wisc.cameramate.image.GpupixelBeautifier
import edu.wisc.cameramate.image.ImagePipeline
import edu.wisc.cameramate.ui.camera.CameraScreen
import edu.wisc.cameramate.ui.camera.ScanDiscardPrompt
import edu.wisc.cameramate.ui.camera.ScoreText
import edu.wisc.cameramate.ui.photo.BeautifyComparison
import edu.wisc.cameramate.ui.photo.PhotoPreview
import edu.wisc.cameramate.ui.viewmodel.AiEngine
import edu.wisc.cameramate.ui.viewmodel.AiExplainState
import edu.wisc.cameramate.ui.viewmodel.ScoringViewModel
import edu.wisc.cameramate.ui.viewmodel.SessionViewModel
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray

class MainActivity : ComponentActivity() {
    private val session: SessionViewModel by viewModels()
    private val scoringModel: ScoringViewModel by viewModels()
    private val scoreHistory by lazy {
        AnalysisHistoryRepository(CameraMateDatabase.getInstance(applicationContext).analysisHistoryDao())
    }
    private lateinit var camera: CameraSession
    private lateinit var screen: CameraScreen
    private val sensors by lazy { getSystemService(SENSOR_SERVICE) as SensorManager }
    private var motion = CameraMotionFilter()
    private val ambientListener = object : SensorEventListener {
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        override fun onSensorChanged(event: SensorEvent) {
            val v = event.values
            when (event.sensor.type) {
                Sensor.TYPE_LIGHT -> screen.setAmbientLight(v[0])
                Sensor.TYPE_GYROSCOPE -> {
                    screen.observeMotion(motion.rotating(v[0], v[1], v[2], event.timestamp))
                    trackTarget(v[0], v[1], event.timestamp)
                    watchTurnRate(v[0], v[1], event.timestamp)
                }
                Sensor.TYPE_ACCELEROMETER -> screen.observeMotion(motion.accelerating(v[0], v[1], v[2], event.timestamp))
            }
        }
    }
    private var captureRotation: Int? = null
    private var lastGyroNanos = 0L

    /* Generated with the assistance of Anthropic Claude */
    /**
     * Moves the Better frame box with the scene while the phone turns (T-27). Gyroscope axes are the device's:
     * x points right and y up when held upright, so rotation about y turns the view left/right and about x up/down.
     */
    private fun trackTarget(pitchRate: Float, yawRate: Float, nanos: Long) {
        val dt = if (lastGyroNanos == 0L) 0.0 else (nanos - lastGyroNanos) / 1e9
        lastGyroNanos = nanos
        if (dt <= 0.0 || dt > 0.2 || !::camera.isInitialized) return
        val zoom = camera.effective.zoomRatio.coerceAtLeast(1.0)
        val fov = LensGeometry.FALLBACK
        screen.overlay.turnBy(
            Math.toDegrees(yawRate * dt),
            Math.toDegrees(pitchRate * dt),
            fov.horizontalDeg / zoom,
            fov.verticalDeg / zoom
        )
    }

    /** Phone roll from level for the scene check (T-27); null until the orientation sensor reports. */
    private var rollDegrees: Double? = null
    /* Generated with the assistance of OpenAI Codex */
    private val orientationListener by lazy {
        object : OrientationEventListener(this) {
            override fun onOrientationChanged(orientation: Int) {
                rollDegrees = SceneCheck.rollFromOrientation(orientation)
                val displayRotation = screen.display?.rotation ?: Surface.ROTATION_0
                screen.overlay.horizonDegrees = if (orientation == ORIENTATION_UNKNOWN) null else
                    (-orientation - displayRotation * 90).toFloat()
                // Leave a dead band around diagonals so small movements don't flip the icons.
                val rotation = when (orientation) {
                    in 0..30, in 330..359 -> Surface.ROTATION_0
                    in 60..120 -> Surface.ROTATION_270
                    in 150..210 -> Surface.ROTATION_180
                    in 240..300 -> Surface.ROTATION_90
                    else -> return
                }
                captureRotation = rotation
                screen.setControlRotation(((rotation - displayRotation + 4) % 4) * 90f)
            }
        }
    }
    private var ready = false
    private var busy = false
    private var work: Job? = null
    private var tapFocusJob: Job? = null
    private var binding: Job? = null

    private lateinit var photoComparison: edu.wisc.cameramate.ui.photo.PhotoComparison
    private lateinit var beautifyComparison: BeautifyComparison

    private lateinit var photoPreview: PhotoPreview
    private val pickPhoto = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        picking = false
        if (uri != null) {
            lifecycleScope.launch {
                lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) }
                importPhoto(uri)
            }
        }
    }
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (!allowed && scanMode) {
            // T-39: without the camera there is no scan; Walk In imports nothing.
            setResult(RESULT_CANCELED)
            finish()
        } else if (allowed) {
            screen.closePage()
            startCamera()
        } else {
            session.message = "Camera access is off. You can still choose a photo. Tap Enable camera to open settings."
            render()
            showPermissionPage()
        }
    }

    /* Generated with the assistance of Anthropic Claude */
    /** T-39: asked once a video with sound starts; a refusal records without sound. */
    private val microphone = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (!allowed) {
            session.message = getString(R.string.video_no_sound)
            Toast.makeText(this, R.string.video_no_sound, Toast.LENGTH_SHORT).show()
        }
        if (ready && session.captureMode == CaptureMode.VIDEO) startRecording()
    }

    /** T-39: this camera was opened by Walk In's New scan to record a walk, and returns the video to it. */
    private var scanMode = false
    private val turnCheck = TurnRateCheck()

    /** The scan being recorded, and whether Back or Cancel asked to throw it away. */
    private var scanFile: File? = null
    private var discardScan = false
    private var discardPrompt: ScanDiscardPrompt? = null

    /** The focal length and sensor facts of the scan being recorded, read while its camera is bound. */
    private var scanCalibration: org.json.JSONObject? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Only CameraMate's own Walk In may open scan mode: it hands back a path in the app's private files.
        scanMode = intent?.action == ACTION_RECORD_SCAN && callingActivity?.packageName == packageName
        if (scanMode) session.captureMode = CaptureMode.SCAN
        else if (session.captureMode == CaptureMode.SCAN) session.captureMode = CaptureMode.PHOTO
        camera = CameraSession(this)
        // T-33: offer the on-device AI only on phones with enough memory; the model check reads two small file facts.
        session.aiDeviceSupported = GemmaExplainer.deviceCanRun(this)
        session.aiSupported = session.aiDeviceSupported || cloudTips.available
        session.aiModelReady = GemmaExplainers.store(this).isReady()
        session.aiEngine = getPreferences(MODE_PRIVATE).getString(AI_ENGINE_KEY, null)
            ?.let { name -> AiEngine.entries.firstOrNull { it.name == name } }
        useCloudScoring()
        if (GpupixelBeautifier.isSupportedAbi()) GpupixelBeautifier.initialize(applicationContext)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        screen = CameraScreen(this)
        // T-38: once the user turns the Better frame box to the centre and holds still, score again (the T-35 guide zooms).
        screen.overlay.onTargetCentred = ::alignToBox
        photoPreview = PhotoPreview(screen.photo, lifecycleScope)
        photoComparison = edu.wisc.cameramate.ui.photo.PhotoComparison(screen.comparison, lifecycleScope)
        beautifyComparison = BeautifyComparison(screen.beautifyHost, lifecycleScope)
        session.validateRestoredEnhancement()
        session.validateRestoredBeautify()
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        window.isStatusBarContrastEnforced = false
        window.isNavigationBarContrastEnforced = false
        setContentView(android.widget.FrameLayout(this).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            addView(screen.preview)
            addView(screen)
        })
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { session.enhancementState.collect { render() } }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { session.beautifyState.collect { render() } }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { session.savingState.collect { render() } }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { scoringModel.state.collect { render() } }
        }
        // Scan mode never scores, so the model is not loaded for it.
        if (!scanMode) lifecycleScope.launch {
            // A failed preload is not shown; the first score request reports its own error.
            runCatching { ShotScorers.get(this@MainActivity).warmUp() }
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
                        scoreCurrent()
                    }
                }
            }
        }
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    when {
                        // T-39: Back leaves scan mode without a video; in Video mode it stops and keeps the video.
                        scanMode -> cancelScan()
                        camera.recorder.isRecording -> camera.recorder.stop()
                        session.beautifying -> {
                            session.cancelBeautify()
                            render()
                        }
                        session.enhancing -> {
                            session.cancelEnhancement()
                            render()
                        }
                        session.enhancementStarted && !session.liveResult && session.original != null && !session.saving ->
                            closeEnhancement()
                        session.saving -> Unit
                        // Photo pages that return to the camera keep their edit behind the thumbnail (T-36).
                        screen.isPhotoPage -> returnToCamera()
                        screen.isPageOpen -> closePage()
                        screen.closeOverlay() -> render()
                        busy -> cancelWork()
                        // Back cancels a requested score; an automatic Live refresh must not swallow Back.
                        scoringModel.isScoring && !(session.liveGuidance && (session.original == null || session.liveResult)) -> {
                            cancelScoring()
                            session.message = getString(R.string.score_cancelled)
                            render()
                        }
                        session.original != null && !session.liveResult -> returnToCamera()
                        session.photoUnsaved -> confirmLeave()
                        else -> finish()
                    }
                }
            }
        )
        if (scanMode) {
            // A second camera screen over Walk In: the photos of the camera screen behind it are not its to prune,
            // and the welcome is not shown.
            session.message = getString(R.string.scan_ready_status)
            render()
            if (!hasPermission()) permission.launch(Manifest.permission.CAMERA)
            return
        }
        pruneShots()
        render()
        if (!getPreferences(MODE_PRIVATE).getBoolean("welcomeSeen", false)) {
            screen.showWelcome(::completeWelcome, ::completeWelcome)
        } else if (!hasPermission() && !session.enhancementStarted && !session.beautifyStarted) {
            showPermissionPage()
        }
    }

    /* Generated with the assistance of Anthropic Claude */
    /** Once no CameraMate screen is visible, the on-device AI model is let go; the next tip loads it again (T-36). */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            lifecycleScope.launch { GemmaExplainers.release() }
        }
    }

    override fun onStart() {
        super.onStart()
        motion = CameraMotionFilter()
        val light = sensors.getDefaultSensor(Sensor.TYPE_LIGHT)
        screen.resetSurround()
        screen.setAmbientLight(0f)
        screen.useSceneLight(light == null || !sensors.registerListener(ambientListener, light, SensorManager.SENSOR_DELAY_NORMAL))
        for (type in listOf(Sensor.TYPE_ACCELEROMETER, Sensor.TYPE_GYROSCOPE)) {
            sensors.getDefaultSensor(type)?.let { sensors.registerListener(ambientListener, it, SensorManager.SENSOR_DELAY_GAME) }
        }
        if (orientationListener.canDetectOrientation()) orientationListener.enable()
        if (hasPermission() && screen.isPermissionPage) screen.closePage()
        resumeCamera()
    }

    /* Generated with the assistance of Anthropic Claude */
    /**
     * Full-screen pages hide the preview, and a preview bound while hidden stays black, so the camera is
     * (re)bound only when no page covers it and it is not already streaming (#19).
     */
    private fun resumeCamera() {
        val wantsCamera = (!session.imported || session.liveResult) && hasPermission() && !screen.isPageOpen
        val streaming = ready && screen.preview.previewStreamState.value == PreviewView.StreamState.STREAMING
        if (wantsCamera && !streaming) startCamera() else render()
    }

    private fun closePage() {
        screen.closePage()
        resumeCamera()
    }

    override fun onDestroy() {
        camera.release()
        super.onDestroy()
    }

    override fun onStop() {
        // T-39: a video stops when the camera goes away; Video mode keeps it in the gallery, scan mode returns it.
        if (camera.recorder.isRecording) camera.recorder.stop()
        turnCheck.reset()
        setTurning(false)
        orientationListener.disable()
        sensors.unregisterListener(ambientListener)
        screen.useSceneLight(false)
        screen.resetSurround()
        screen.overlay.horizonDegrees = null
        val cameraWasReady = ready
        ready = false
        if (busy) session.message = "Paused. Your photo and previous edit are safe. Try again when ready."
        stopTapFocus()
        work?.cancel()
        cancelScoring()
        binding?.cancel()
        photoPreview.clear()
        photoComparison.clear()
        beautifyComparison.clear()
        if (!isChangingConfigurations) {
            session.cancelEnhancement()
            session.cancelBeautify()
        }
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
                val mode = session.captureMode
                // T-39: Video mode records the film roll; scan mode never has one.
                camera.videoFilm = session.film.takeIf { mode == CaptureMode.VIDEO }
                camera.bind(this@MainActivity, screen.preview, session.lensFacing, session.flashMode, mode)
                // T-39: scan mode records at 1x; the user's zoom and exposure are not carried into it.
                if (mode != CaptureMode.SCAN && desired != CameraAdjustments(1.0, 0.0, null)) {
                    val results = camera.apply(desired)
                    if (hasControlFailure(results)) session.message = "Some camera adjustments could not be restored. You can still take a photo."
                }
                kotlin.coroutines.coroutineContext.ensureActive()
                // A warm camera provider can bind without suspending, still inside onStart (#19).
                lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.STARTED) }
                updateCameraState()
                ready = true
                if (session.message == "Starting camera...") session.message = when (mode) {
                    CaptureMode.PHOTO -> "Camera ready. Find your frame."
                    CaptureMode.VIDEO -> getString(R.string.video_ready_status)
                    CaptureMode.SCAN -> getString(R.string.scan_ready_status)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w(TAG, "Camera start failed", e)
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
            busy || session.saving || session.enhancing || session.beautifying,
            ready,
            scoringModel.state.value,
            CameraScreen.Events(
                capture = ::requestCapture, compose = ::compose, score = { scoreCurrent(recordHistory = true) },
                mode = ::selectGuidanceMode,
                pauseGuidance = ::toggleLiveGuidance,
                previewZoom = { value -> if (session.captureMode != CaptureMode.SCAN) camera.previewZoom(value) },
                zoom = { value ->
                    if (session.captureMode != CaptureMode.SCAN) cameraAction("Changing framing...") {
                        camera.cancelFocus()
                        camera.setZoom(value)
                        session.fixBefore = null
                        session.focusStatus = "Continuous autofocus"
                        screen.overlay.showFocus(null, "")
                    }
                },
                exposure = { delta ->
                    cameraAction("Changing exposure...") {
                        camera.setExposure(camera.effective.exposureEv + delta)
                        session.fixBefore = null
                    }
                },
                focus = ::tapFocus,
                flip = ::flipCamera,
                flash = {
                    if (ready && !busy) {
                        // T-39: in Video mode the flash is a torch, which can change while recording.
                        if (session.captureMode == CaptureMode.VIDEO) {
                            session.torch = camera.setTorch(!session.torch)
                        } else {
                            session.flashMode = camera.setFlash((session.flashMode + 1) % 3)
                        }
                        render()
                    }
                },
                grid = {
                    session.grid = !session.grid
                    render()
                },
                levelAvailable = orientationListener.canDetectOrientation(),
                level = {
                    session.levelEnabled = !session.levelEnabled
                    render()
                },
                choose = { choosePhoto() }, enhance = ::enhance, beautify = ::beautify,
                compare = { adjusted ->
                    if (session.liveResult || session.showAdjusted != adjusted) {
                        cancelScoring()
                        session.shotScore = null
                    }
                    session.showAdjusted = adjusted
                    session.liveResult = false
                    render()
                },
                live = ::returnToCamera, save = ::savePhoto,
                next = { nextPhoto(session.imported && !session.enhancementStarted) }, resume = ::resumePhoto, cancel = ::cancelWork,
                closeEnhancement = ::closeEnhancement, reset = ::resetCamera,
                fix = ::fixCamera,
                guideZoom = ::guideZoom,
                explain = ::onAiAction,
                settings = ::openSettings,
                sphere = ::openSphereCapture,
                walkIn = ::openWalkIn,
                film = { film ->
                    session.film = film
                    // T-39: Video mode draws the film into the preview and the video, also while recording.
                    camera.videoFilm = film.takeIf { session.captureMode == CaptureMode.VIDEO }
                    render()
                },
                captureMode = ::selectCaptureMode,
                cancelScan = ::cancelScan,
                openVideo = ::openVideo
            )
        )
        val file = if (session.showAdjusted) session.adjusted ?: session.original else session.original
        val started = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        when {
            session.beautifyStarted && session.hasBeautify && !session.liveResult && started -> {
                photoPreview.clear()
                photoComparison.clear()
                beautifyComparison.show(session, ::render) {
                    session.validateRestoredBeautify()
                    session.message = getString(R.string.beautify_error)
                }
            }
            session.hasVariants && !session.liveResult && started -> {
                photoPreview.clear()
                beautifyComparison.clear()
                photoComparison.show(session, { screen.updateEnhancementSave(session) }, session::rejectEnhancementPreview)
            }
            else -> {
                photoComparison.clear()
                beautifyComparison.clear()
                if (file != null && started) showPhoto(file)
            }
        }
    }

    private fun requestCapture() {
        when {
            ready && session.captureMode != CaptureMode.PHOTO -> toggleRecording()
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

    private fun completeWelcome() {
        getPreferences(MODE_PRIVATE).edit().putBoolean("welcomeSeen", true).apply()
        screen.closePage()
        if (hasPermission()) resumeCamera() else showPermissionPage()
    }

    private fun showPermissionPage() {
        screen.showPermission(
            onSettings = { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) },
            onChoose = {
                screen.closePage()
                choosePhoto()
            },
            onRetry = ::requestCapture
        )
    }

    /* Generated with the assistance of Anthropic Claude */
    /** Opens spherical panorama capture (T-18); this screen releases the camera in onStop and rebinds in onStart. */
    private fun openSphereCapture() {
        if (busy || session.saving || !hasPermission() || scanMode || camera.recorder.isRecording) return
        startActivity(Intent(this, edu.wisc.cameramate.ui.panorama.SphereCaptureActivity::class.java))
    }

    private fun openWalkIn() {
        if (busy || session.saving || scanMode || camera.recorder.isRecording) return
        val message = com.splats.app.WalkInActivity.getUnavailableReason(this)
        if (message != 0) {
            AlertDialog.Builder(this)
                .setTitle(R.string.walk_in_open)
                .setMessage(message)
                .setPositiveButton(android.R.string.ok, null)
                .show()
            return
        }
        // Walk In comes forward as the camera sinks back, instead of sliding in.
        val transition = android.app.ActivityOptions.makeCustomAnimation(this, R.anim.walk_in_open_enter, R.anim.walk_in_open_exit)
        // Walk In starts its own process behind a splash screen; show its ring there, not a plain colour.
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            transition.setSplashScreenStyle(android.window.SplashScreen.SPLASH_SCREEN_STYLE_ICON)
        }
        startActivity(Intent(this, com.splats.app.WalkInActivity::class.java), transition.toBundle())
    }

    private fun openSettings() {
        lifecycleScope.launch {
            val history = scoreHistory.observeRecent().first()
            val prefs = getPreferences(MODE_PRIVATE)
            screen.showSettings(
                history,
                prefs.getBoolean("cloudCompose", false),
                onBack = ::closePage,
                aiEngine = aiEngineLabel().takeIf { session.aiSupported },
                onAiEngine = ::cycleAiEngine,
                onCloud = {
                    val enabled = !prefs.getBoolean("cloudCompose", false)
                    prefs.edit().putBoolean("cloudCompose", enabled).apply()
                    openSettings()
                },
                onReset = {
                    closePage()
                    lifecycleScope.launch {
                        binding?.join()
                        resetCamera()
                    }
                },
                onClear = {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("Clear score history?")
                        .setMessage("This removes saved scores from this phone. Photos are not deleted.")
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton("Clear") { _, _ ->
                            lifecycleScope.launch {
                                scoreHistory.clearAll()
                                openSettings()
                            }
                        }.show()
                }
            )
        }
    }

    /* Generated with the assistance of OpenAI Codex */
    private fun selectGuidanceMode(live: Boolean) {
        if (busy || session.saving || session.liveGuidance == live) return
        cancelScoring()
        session.liveGuidance = live
        session.liveGuidancePaused = false
        session.shotScore = null
        session.message = getString(if (live) R.string.guidance_live_status else R.string.guidance_manual_status)
        if (live && ready) scoreCurrent() else render()
    }

    private fun toggleLiveGuidance() {
        if (busy || session.saving || !session.liveGuidance) return
        session.liveGuidancePaused = !session.liveGuidancePaused
        if (session.liveGuidancePaused) cancelScoring()
        session.message = getString(
            if (session.liveGuidancePaused) R.string.guidance_paused_status else R.string.guidance_live_status
        )
        if (!session.liveGuidancePaused && ready) scoreCurrent() else render()
    }

    /* Generated with the assistance of Anthropic Claude */
    /** Back on the camera with a photo that was never saved: the app storage copy goes when the app closes (T-36). */
    private fun confirmLeave() {
        AlertDialog.Builder(this)
            .setTitle(R.string.leave_unsaved_title)
            .setMessage(R.string.leave_unsaved_message)
            .setNegativeButton(R.string.leave_unsaved_stay, null)
            .setNeutralButton(R.string.leave_unsaved_open) { _, _ ->
                session.liveResult = false
                render()
            }
            .setPositiveButton(R.string.leave_unsaved_leave) { _, _ -> finish() }
            .show()
    }

    private fun returnToCamera() {
        if (busy || session.saving) return
        session.cancelEnhancement()
        session.cancelBeautify()
        cancelScoring()
        session.liveResult = true
        session.shotScore = null
        session.message = getString(if (session.liveGuidance) R.string.guidance_live_status else R.string.guidance_manual_status)
        if (!ready && hasPermission()) startCamera() else render()
    }

    /* Generated with the assistance of Anthropic Claude */
    /**
     * Scores the live view or the displayed photo with the on-device FrameSense model (AC-04, AC-05, AC-08).
     * The preview, capture and camera controls stay available; a result is dropped if the view changed meanwhile.
     */
    private fun scoreCurrent(recordHistory: Boolean = false) {
        if (busy || session.saving || scoringModel.isScoring) return
        if (session.original != null && !session.liveResult) {
            val photo = (if (session.showAdjusted) session.adjusted else null) ?: session.original ?: return
            launchScore(null, photo, null, recordHistory)
        } else if (ready && screen.preview.previewStreamState.value == PreviewView.StreamState.STREAMING) {
            val frame = screen.framedBitmap() ?: return
            launchScore(frame, null, session.cameraLimits(camera.effective), recordHistory)
        }
    }

    /** Scores [frame] (live view, with [limits]) or decodes and scores [photo] (no camera guidance). */
    private fun launchScore(frame: Bitmap?, photo: File?, limits: CameraLimits?, recordHistory: Boolean) {
        val generation = camera.generation
        val settings = camera.effective
        if (photo != null || !session.liveGuidance) session.message = getString(R.string.score_running)
        // T-33: the scorer recycles the frame, so keep a small copy for the on-device AI explanation.
        val explainCopy = frame?.let { scaledCopy(it) }
        scoringModel.score(
            scorer = ShotScorers.get(this),
            frame = frame,
            photo = photo,
            limits = limits,
            rollDegrees = if (photo == null) rollDegrees else null,
            isCurrent = {
                if (photo != null) {
                    session.original != null && !session.liveResult
                } else {
                    (session.original == null || session.liveResult) && ready && camera.generation == generation && camera.effective == settings
                }
            },
            onResult = {
                session.scoredFrame?.recycle()
                session.scoredFrame = explainCopy
                showScore(it, settings, photo, recordHistory)
            },
            onError = {
                explainCopy?.recycle()
                session.shotScore = null
                session.message = getString(R.string.score_failed)
            },
            onChanged = ::render
        )
    }

    /* Generated with the assistance of Anthropic Claude */
    private var aiDownload: Job? = null
    private var aiExplain: Job? = null

    private val AiExplainState.downloading get() = this is AiExplainState.Downloading || this is AiExplainState.Verifying

    private fun scaledCopy(frame: Bitmap): Bitmap {
        val factor = AI_IMAGE_EDGE.toDouble() / maxOf(frame.width, frame.height)
        return if (factor >= 1) frame.copy(Bitmap.Config.ARGB_8888, false) else frame.scale((frame.width * factor).toInt(), (frame.height * factor).toInt())
    }

    private val cloudTips by lazy { CloudTipsClient() }

    /** Engines this phone and build can offer, phone first. */
    private fun aiEngines(): List<AiEngine> = buildList {
        if (session.aiDeviceSupported) add(AiEngine.DEVICE)
        if (cloudTips.available) add(AiEngine.CLOUD)
    }

    private fun setAiEngine(engine: AiEngine?) {
        session.aiEngine = engine
        getPreferences(MODE_PRIVATE).edit().putString(AI_ENGINE_KEY, engine?.name).apply()
        useCloudScoring()
    }

    /* Generated with the assistance of Anthropic Claude */
    /** T-38: with Cloud chosen, scores come from Gemini (score, box and tips in one answer); otherwise on the phone. */
    private fun useCloudScoring() {
        (ShotScorers.get(this) as? CropRankerScorer)?.cloud = cloudTips.takeIf { session.aiEngine == AiEngine.CLOUD && it.available }
    }

    /**
     * T-33: the AI tips button. Cancels what is running; otherwise asks which engine to use (first time), downloads
     * the on-device model after a yes, or explains the score.
     */
    private fun onAiAction() {
        val state = session.aiState
        if (state is AiExplainState.Verifying) return
        if (state.busy) {
            if (state is AiExplainState.Downloading) aiDownload?.cancel() else aiExplain?.cancel()
            session.aiState = AiExplainState.Idle
            render()
            return
        }
        val store = GemmaExplainers.store(this)
        when (session.aiEngine?.takeIf { it in aiEngines() }) {
            null -> chooseAiEngine()
            AiEngine.CLOUD -> explainScore(AiEngine.CLOUD)
            AiEngine.DEVICE -> if (store.isReady()) explainScore(AiEngine.DEVICE) else confirmAiDownload(store)
        }
    }

    /** Lets the user pick where AI tips run; picking Cloud is the consent to upload the photo for each request. */
    private fun chooseAiEngine() {
        val engines = aiEngines()
        if (engines.isEmpty()) return
        val labels = engines.map { getString(if (it == AiEngine.DEVICE) R.string.ai_engine_device_long else R.string.ai_engine_cloud_long) }
        AlertDialog.Builder(this)
            .setTitle(R.string.ai_choose_title)
            .setItems(labels.toTypedArray()) { _, which ->
                setAiEngine(engines[which])
                onAiAction()
            }
            .setNegativeButton(R.string.ai_download_no, null)
            .show()
    }

    /** Settings: Ask each time → On this phone → Cloud → Ask each time, skipping engines this phone cannot use. */
    private fun cycleAiEngine() {
        val order = listOf<AiEngine?>(null) + aiEngines()
        setAiEngine(order[(order.indexOf(session.aiEngine).coerceAtLeast(0) + 1) % order.size])
        openSettings()
    }

    private fun aiEngineLabel(): String = getString(
        when (session.aiEngine) {
            AiEngine.DEVICE -> R.string.ai_engine_device
            AiEngine.CLOUD -> R.string.ai_engine_cloud
            null -> R.string.ai_engine_ask
        }
    )

    private fun confirmAiDownload(store: GemmaModelStore) {
        if (!store.hasSpaceFor()) {
            session.aiState = AiExplainState.Failed(getString(R.string.ai_no_space))
            render()
            return
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.ai_download_title)
            .setMessage(R.string.ai_download_message)
            .setPositiveButton(R.string.ai_download_yes) { _, _ -> downloadAi(store) }
            .setNegativeButton(R.string.ai_download_no, null)
            .show()
    }

    /** Downloads and verifies the model, then explains the current score. Leaving the app stops it; it resumes later. */
    private fun downloadAi(store: GemmaModelStore) {
        aiDownload?.cancel()
        session.aiState = AiExplainState.Downloading(store.downloadedBytes(), store.size)
        render()
        aiDownload = lifecycleScope.launch {
            try {
                store.download { progress ->
                    runOnUiThread {
                        if (!session.aiState.downloading) return@runOnUiThread
                        session.aiState = when (progress) {
                            is ModelProgress.Downloading -> AiExplainState.Downloading(progress.bytes, progress.total)
                            is ModelProgress.Verifying -> AiExplainState.Verifying((progress.bytes * 100 / progress.total).toInt())
                        }
                        render()
                    }
                }
                session.aiModelReady = true
                session.aiState = AiExplainState.Idle
                if (session.shotScore != null) explainScore(AiEngine.DEVICE) else render()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                session.aiState = AiExplainState.Failed(getString(R.string.ai_failed, e.message ?: "the download failed"))
                render()
            }
        }
    }

    /**
     * Asks the chosen model about the current score's frame or photo; the answer is filtered so it never contradicts
     * the box. If the cloud cannot be reached and the on-device model is ready, the phone answers instead (never the
     * other way round: a photo the user kept on the phone is not uploaded without their choice).
     */
    private fun explainScore(engine: AiEngine) {
        val score = session.shotScore ?: return
        aiExplain?.cancel()
        session.aiState = AiExplainState.Thinking(cloud = engine == AiEngine.CLOUD)
        render()
        val frame = session.scoredFrame?.takeIf { !score.forPhoto && !it.isRecycled }?.copy(Bitmap.Config.ARGB_8888, false)
        val photo = if (score.forPhoto) (if (session.showAdjusted) session.adjusted else null) ?: session.original else null
        aiExplain = lifecycleScope.launch {
            val result = try {
                val image = frame ?: withContext(Dispatchers.IO) { ImagePipeline.decode(checkNotNull(photo), AI_IMAGE_EDGE) }
                try {
                    val prompt = AiTips.prompt(score)
                    val answer = if (engine == AiEngine.CLOUD) cloudAnswer(image, prompt) else GemmaExplainers.get(this@MainActivity).explain(image, prompt)
                    val tips = AiTips.filter(AiTips.parse(answer), score)
                    if (tips.isEmpty()) AiExplainState.Failed(getString(R.string.ai_no_tips)) else AiExplainState.Tips(tips)
                } finally {
                    image.recycle()
                }
            } catch (e: TimeoutCancellationException) {
                android.util.Log.w(TAG, "On-device AI timed out", e)
                AiExplainState.Failed(getString(R.string.ai_failed, "it took too long"))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AiExplainState.Failed(getString(R.string.ai_failed, e.message ?: "unknown error"))
            }
            if (session.shotScore === score) {
                session.aiState = result
                render()
            }
        }
    }

    private suspend fun cloudAnswer(image: Bitmap, prompt: String): String = try {
        cloudTips.explain(image, prompt)
    } catch (e: java.io.IOException) {
        if (!session.aiDeviceSupported || !GemmaExplainers.store(this).isReady()) throw e
        android.util.Log.w(TAG, "Cloud AI unavailable; answering on the phone", e)
        GemmaExplainers.get(this).explain(image, prompt)
    }

    private fun showScore(result: ShotScore, settings: CameraAdjustments, photo: File?, recordHistory: Boolean) {
        // T-33: tips belong to one score; a running download keeps going.
        aiExplain?.cancel()
        if (!session.aiState.downloading) session.aiState = AiExplainState.Idle
        // T-38: a cloud score already carries Gemini's tips; show them at once, filtered against the box.
        AiTips.filter(result.tips, result).takeIf { it.isNotEmpty() && !session.aiState.downloading }
            ?.let { session.aiState = AiExplainState.Tips(it) }
        if (photo == null) {
            // T-27: compare with the previous camera score so the card can show the change and when to stop.
            // After a long pause the user has probably moved to another scene, so a new round starts.
            val now = SystemClock.elapsedRealtime()
            if (ScoreLoop.newRound(session.previousViewScoreAt, now)) session.resetScoreRound()
            session.previousViewScoreAt = now
            val previous = session.previousViewScore
            session.scoreDelta = previous?.let { result.overall - it }
            session.stalledRounds = ScoreLoop.stalled(previous, result.overall, session.stalledRounds)
            session.previousViewScore = result.overall
        }
        session.shotScore = result
        session.scoredCamera = if (photo != null) null else settings
        if (photo != null || !session.liveGuidance) {
            session.message = getString(if (photo != null) R.string.score_photo_done else R.string.score_view_done)
        }
        if (recordHistory) recordScore(result, photo?.absolutePath)
        if (photo != null && session.imported) {
            screen.showPhotoFeedback(
                result,
                onBack = {
                    screen.closePage()
                    render()
                },
                onShoot = {
                    screen.closePage()
                    returnToCamera()
                },
                onChoose = {
                    screen.closePage()
                    choosePhoto()
                },
                onExplain = ::onAiAction
            )
        }
    }

    private fun cancelScoring() {
        scoringModel.clear()
    }

    private fun recordScore(result: ShotScore, photoPath: String?) {
        val priority = ScoreText.dimension(this, result.priority)
        val advice = ScoreText.advice(this, result)
        lifecycleScope.launch {
            try {
                scoreHistory.record(
                    source = if (result.forPhoto) "PHOTO" else "CAMERA_VIEW",
                    photoPath = photoPath,
                    resultKind = RESULT_KIND,
                    overallScore = result.overall,
                    lightingScore = result.lighting,
                    compositionScore = result.composition,
                    framingScore = result.framing,
                    priority = priority,
                    advice = advice
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (session.shotScore == result) {
                    session.message = getString(R.string.score_history_failed)
                    render()
                }
            }
        }
    }

    /* Generated with the assistance of Anthropic Claude */
    /**
     * T-38: the user turned the Better frame box to the centre and held still, so score this view again: Score ->
     * follow the arrows -> "take the shot" needs only one tap. While the T-35 guide is zooming in this does nothing,
     * because [guideZoom] scores the new view once the zoom has settled.
     */
    private fun alignToBox() {
        if (!ready || busy || session.saving || scoringModel.isScoring) return
        session.shotScore?.takeIf { !it.forPhoto } ?: return
        scoreCurrent(recordHistory = true)
    }

    /* Generated with the assistance of Anthropic Claude */
    /** One tap applies the score's supported zoom/EV (AC-07); the same button then undoes it. */
    private fun fixCamera() {
        if (!ready || busy || session.saving) return
        val before = session.fixBefore
        if (before == null && (session.shotScore?.camera?.isEmpty != false || session.scoredCamera != camera.effective)) return
        runWork(getString(if (before != null) R.string.fix_undoing else R.string.fix_applying)) {
            val (results, changed) = scoringModel.fixCamera(camera, session, ::updateCameraState, ::restoreAfterFailure) ?: return@runWork
            session.message = if (before != null) {
                getString(R.string.fix_undone) + limitedNotice(results, changed)
            } else {
                String.format(Locale.US, getString(R.string.fix_applied), camera.effective.zoomRatio, camera.effective.exposureEv) + limitedNotice(results, changed)
            }
        }
    }

    /* Generated with the assistance of Anthropic Claude */
    /**
     * T-35: the guide has the Better frame box centred, so apply the score's zoom (and EV) in small steps, the way
     * the box grows on screen. Fix it then reads Undo, exactly as if the user had tapped it.
     */
    private fun guideZoom() {
        if (!ready || busy || session.saving) return
        // A fix is already on: the button now reads Undo, so the guide leaves it alone.
        if (session.fixBefore != null) return
        if (session.shotScore?.guideZoom == null || session.scoredCamera != camera.effective) return
        runWork(getString(R.string.fix_applying)) {
            val (results, changed) = scoringModel.fixCamera(camera, session, ::updateCameraState, ::restoreAfterFailure, guide = true) ?: return@runWork
            session.message = String.format(Locale.US, getString(R.string.fix_applied), camera.effective.zoomRatio, camera.effective.exposureEv) +
                limitedNotice(results, changed)
        }
        // T-38: once the zoom has settled, score the new view so the score card and the guide match the screen.
        // No new score when the zoom failed or the user tapped Undo in the meantime.
        val zooming = work
        lifecycleScope.launch {
            zooming?.join()
            delay(ALIGN_SETTLE_MS)
            if (session.fixBefore != null && ready && !busy && !scoringModel.isScoring) scoreCurrent(recordHistory = true)
        }
    }

    /** Names a device limit only for controls this action actually tried to change. */
    private fun limitedNotice(results: JSONArray, controls: Set<String>) =
        if (CameraFeedback.limited(results, controls)) " " + getString(R.string.fix_partial) else ""

    /* Generated with the assistance of OpenAI Codex */
    private fun capture() = runWork("Taking your photo...") {
        // AC-04: taking a photo cancels a pending score.
        cancelScoring()
        val directory = File(filesDir, "shots/${UUID.randomUUID()}").apply { check(mkdirs()) }
        camera.takePhoto(directory.resolve("original.jpg"), screen.preview, screen.shotBounds(), captureRotation, session.film)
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
        cancelScoring()
        session.shotScore = null
        // A photo was taken or chosen: the next camera score starts a new round of Score again.
        session.resetScoreRound()
        session.imported = imported
        session.showAdjusted = false
        session.liveResult = false
        session.suggestion = ""
        session.cameraSummary = ""
        session.savedOriginal = imported
        session.savedEnhanced = false
        session.savedBeautified = false
        session.message = if (imported) {
            "Photo ready. Its working copy stays in app storage."
        } else {
            "Photo ready. It stays in app storage until you save it to Photos."
        }
        photoPreview.clear()
        pruneShots()
    }

    /* Generated with the assistance of Anthropic Claude */
    /**
     * Deletes the working copies under shots/ that can no longer be opened: every photo but the one on screen and
     * the one behind the thumbnail, with their AI edits. Saved photos are already in Photos (T-36).
     */
    private fun pruneShots() {
        val keep = listOfNotNull(session.directory, session.recentPhoto?.parentFile).map { it.canonicalPath }.toSet()
        // Listed now, so a photo being taken after this call is never part of the cleanup.
        val stale = File(filesDir, "shots").listFiles()?.filter { it.isDirectory && it.canonicalPath !in keep }.orEmpty()
        if (stale.isNotEmpty()) lifecycleScope.launch(Dispatchers.IO) { stale.forEach { it.deleteRecursively() } }
    }

    @Suppress("ComplexCondition")
    private fun enhance() {
        /* Generated with the assistance of OpenAI Codex */
        if (busy || session.saving || session.enhancing || session.beautifying || session.hasVariants || session.shotPath == null) return
        if (session.beautifyStarted) {
            if (session.hasBeautify) {
                AlertDialog.Builder(this)
                    .setTitle(getString(R.string.beautify_title))
                    .setMessage(getString(R.string.beautify_replace))
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.beautify_switch_enhance) { _, _ ->
                        session.clearBeautifyPreview()
                        startEnhancement()
                    }
                    .show()
            } else {
                session.clearBeautifyPreview()
                startEnhancement()
            }
            return
        }
        startEnhancement()
    }

    @Suppress("ComplexCondition")
    private fun startEnhancement() {
        if (busy || session.saving || session.enhancing || session.hasVariants || session.beautifyStarted) return
        cancelScoring()
        session.enhance(EnhancementClient())
        render()
    }

    @Suppress("ComplexCondition")
    private fun beautify() {
        if (busy || session.saving || session.enhancing || session.beautifying || session.shotPath == null) return
        if (session.hasVariants) {
            AlertDialog.Builder(this)
                .setTitle(getString(R.string.beautify_title))
                .setMessage(getString(R.string.beautify_replace))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.beautify_switch_beautify) { _, _ ->
                    session.clearEnhancementPreview()
                    startFalBeautify()
                }
                .show()
        } else if (session.hasBeautify) {
            render()
        } else {
            startFalBeautify()
        }
    }

    private fun startFalBeautify() {
        if (busy || session.saving || session.enhancing || session.beautifying || session.shotPath == null) return
        cancelScoring()
        session.beautifyWithFal(FalBeautifyClient())
        render()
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
        session.torch = camera.torch
        session.filmInFrames = camera.filmInFrames
        session.canFlip = camera.hasCamera(if (session.lensFacing == CameraSelector.LENS_FACING_BACK) 0 else 1)
    }

    private fun tapFocus(point: FocusPoint) {
        if (!ready || busy || session.saving) return
        tapFocusJob?.cancel()
        val generation = camera.generation
        val previewPoint = screen.toPreviewPoint(point)
        screen.overlay.showFocus(point, "")
        tapFocusJob = lifecycleScope.launch {
            val status = camera.focus(screen.preview, previewPoint, fromTap = true)
            if (!ready || camera.generation != generation) return@launch
            session.focusStatus = "Tap focus: ${status.replace('_', ' ')}"
            screen.overlay.showFocus(point, if (status == "focused") getString(R.string.focus_confirmed) else "", 850)
        }
    }

    private fun stopTapFocus() {
        if (tapFocusJob == null) return
        tapFocusJob?.cancel()
        tapFocusJob = null
        screen.overlay.showFocus(null, "")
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
        if (!ready || busy || session.saving || camera.recorder.isRecording || session.captureMode == CaptureMode.SCAN) return
        val target = if (session.lensFacing == CameraSelector.LENS_FACING_BACK) CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
        if (!camera.hasCamera(target)) return
        stopTapFocus()
        camera.close()
        ready = false
        session.lensFacing = target
        session.desiredCamera = CameraAdjustments(1.0, 0.0, null)
        cancelScoring()
        session.shotScore = null
        session.fixBefore = null
        session.composeAdvice = ""
        session.focusStatus = "Continuous autofocus"
        screen.overlay.showFocus(null, "")
        startCamera()
    }

    private fun compose() {
        if (!getPreferences(MODE_PRIVATE).getBoolean("cloudCompose", false)) {
            session.message = "Cloud AI Compose is off. Enable it in Settings to use it. On-device scoring still works."
            render()
            return
        }
        AlertDialog.Builder(this)
            .setTitle(PhotoHandlingText.COMPOSE_TITLE)
            .setMessage(PhotoHandlingText.COMPOSE_MESSAGE)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton("Continue") { _, _ -> composeConfirmed() }
            .show()
    }

    private fun composeConfirmed() = runWork("Hold your frame steady. AI is choosing focus, framing and exposure...") {
        /* Generated with the assistance of OpenAI Codex */
        cancelScoring()
        session.shotScore = null
        session.fixBefore = null
        check(ready && screen.preview.previewStreamState.value == PreviewView.StreamState.STREAMING)
        val snapshot = checkNotNull(screen.framedBitmap())
        val width = screen.frame.width
        val height = screen.frame.height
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
                width == screen.frame.width && height == screen.frame.height && rotation == screen.preview.display?.rotation &&
                SystemClock.elapsedRealtime() - started < 60000
        ) { "The viewfinder changed. Compose again." }
        session.message = "Applying focus, framing and exposure..."
        render()
        try {
            val results = camera.applyComposition(plan, screen.preview, screen::toPreviewPoint)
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
        session.fixBefore = null
        session.liveResult = true
        session.cameraSummary = ""
        session.composeAdvice = ""
        session.focusStatus = "Continuous autofocus"
        screen.overlay.showFocus(null, "")
        session.message = if (hasControlFailure(results)) "Some camera settings could not be restored." else "Camera restored. Your photo edit is kept."
    }

    private fun savePhoto() {
        if (session.beautifyStarted) {
            session.saveBeautified(applicationContext, FaceDetectors.get(this))
            return
        }
        if (session.enhancementStarted) {
            session.saveSelected(applicationContext)
            return
        }
        runWork("Saving to Photos...") {
            val enhanced = session.showAdjusted && session.adjusted != null
            val source = checkNotNull(if (enhanced) session.adjusted else session.original)
            publishPhoto(source, enhanced)
        }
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

    /* Generated with the assistance of Anthropic Claude */
    /** True while the photo picker is open, so repeated taps cannot stack several pickers (T-20). */
    private var picking = false

    private fun choosePhoto() {
        if (picking) return
        picking = true
        try {
            pickPhoto.launch("image/*")
        } catch (e: android.content.ActivityNotFoundException) {
            picking = false
            throw e
        }
    }

    private fun nextPhoto(choose: Boolean) {
        if (busy || session.saving) return
        if (choose) {
            choosePhoto()
            return
        }
        session.cancelBeautify()
        session.rememberPhoto()
        photoPreview.clear()
        cancelScoring()
        session.shotScore = null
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
        session.validateRestoredBeautify()
        if (session.imported) {
            binding?.cancel()
            camera.close()
            ready = false
        }
        photoPreview.clear()
        beautifyComparison.clear()
        render()
    }

    private fun runWork(message: String, operation: suspend () -> Unit) {
        if (busy || session.saving || work?.isCompleted == false) return
        stopTapFocus()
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

    private fun closeEnhancement() {
        if (session.saving) return
        session.clearEnhancementPreview()
        render()
    }

    private fun cancelWork() {
        if (session.enhancing) {
            session.cancelEnhancement()
            render()
            return
        }
        if (session.beautifying) {
            session.cancelBeautify()
            render()
            return
        }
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

    /* Generated with the assistance of Anthropic Claude */
    /** T-39: Photo <-> Video on the main camera. The camera is bound again with or without the video use case. */
    private fun selectCaptureMode(mode: CaptureMode) {
        if (scanMode || mode == CaptureMode.SCAN || mode == session.captureMode) return
        if (busy || session.saving || camera.recorder.isRecording) return
        cancelScoring()
        stopTapFocus()
        session.shotScore = null
        session.fixBefore = null
        session.captureMode = mode
        binding?.cancel()
        if (ready) session.desiredCamera = camera.effective
        camera.close()
        ready = false
        session.message = "Starting camera..."
        startCamera()
    }

    /** The red button: starts a video, or stops the one recording. */
    private fun toggleRecording() {
        if (camera.recorder.isRecording) {
            camera.recorder.stop()
            return
        }
        if (busy || session.saving) return
        // Sound is asked for only when the first video with sound starts; a refusal records without it.
        val format = RecordingFormat.forMode(session.captureMode) ?: return
        if (format.audio && ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED &&
            !getPreferences(MODE_PRIVATE).getBoolean(MIC_ASKED_KEY, false)
        ) {
            getPreferences(MODE_PRIVATE).edit { putBoolean(MIC_ASKED_KEY, true) }
            microphone.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        startRecording()
    }

    private fun startRecording() {
        if (!ready || camera.recorder.isRecording) return
        cancelScoring()
        hideSavedVideo()
        val target = if (session.captureMode == CaptureMode.SCAN) {
            val folder = File(filesDir, SCAN_FOLDER).apply { mkdirs() }
            val file = File(folder, "scan-${System.currentTimeMillis()}.mp4")
            scanFile = file
            discardScan = false
            scanCalibration = runCatching { camera.scanCalibration() }
                .onFailure { android.util.Log.w(TAG, "Could not read the camera's focal length", it) }.getOrNull()
            VideoRecorder.Target.PrivateFile(file)
        } else {
            VideoRecorder.Target.Gallery(RecordingFormat.galleryName(System.currentTimeMillis()))
        }
        val started = camera.recorder.start(target, captureRotation ?: screen.display?.rotation) { event -> onRecordEvent(event) }
        if (!started) {
            session.message = getString(if (session.captureMode == CaptureMode.SCAN) R.string.scan_failed else R.string.video_failed)
            render()
        }
    }

    private fun onRecordEvent(event: VideoRecordEvent) {
        when (event) {
            is VideoRecordEvent.Start -> {
                session.recordingMillis = 0L
                session.message = getString(R.string.video_recording_status)
                // The screen stays on while recording, as in a stock camera.
                window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                render()
            }
            is VideoRecordEvent.Status -> {
                val millis = event.recordingStats.recordedDurationNanos / 1_000_000
                // Redraw once a second, when the timer changes.
                if (millis / 1000 != (session.recordingMillis ?: -1000) / 1000) {
                    session.recordingMillis = millis
                    render()
                } else {
                    session.recordingMillis = millis
                }
            }
            is VideoRecordEvent.Finalize -> onRecordingFinished(event)
            else -> Unit
        }
    }

    private fun onRecordingFinished(event: VideoRecordEvent.Finalize) {
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        session.recordingMillis = null
        val millis = event.recordingStats.recordedDurationNanos / 1_000_000
        // The duration limit, leaving the camera and a full phone still end in a playable file.
        val usable = !event.hasError() || event.error in KEPT_ERRORS
        if (!usable) android.util.Log.w(TAG, "Recording failed with error ${event.error}", event.cause)
        if (session.captureMode != CaptureMode.SCAN) {
            session.message = getString(if (usable) R.string.video_saved else R.string.video_failed)
            val uri = event.outputResults.outputUri.takeIf { usable && it != android.net.Uri.EMPTY }
            if (uri != null && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                // Where the video went stays on the frame for a few seconds, with Open.
                showSavedVideo(uri)
            } else if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                Toast.makeText(this, session.message, Toast.LENGTH_SHORT).show()
            }
            render()
            return
        }
        discardPrompt?.dismiss()
        val file = scanFile
        scanFile = null
        when {
            discardScan || file == null -> {
                file?.delete()
                setResult(RESULT_CANCELED)
                finish()
            }
            !usable || !file.isFile || file.length() == 0L -> {
                file.delete()
                session.message = getString(R.string.scan_failed)
                render()
            }
            millis < RecordingFormat.SCAN_MIN_MILLIS -> {
                file.delete()
                session.message = getString(R.string.scan_too_short)
                Toast.makeText(this, R.string.scan_too_short, Toast.LENGTH_SHORT).show()
                render()
            }
            else -> returnScan(file, millis)
        }
    }

    /** Saves the camera's focal length beside the scan, logs it and hands the video back to Walk In. */
    private fun returnScan(file: File, millis: Long) {
        val calibration = scanCalibration
        scanCalibration = null
        if (calibration != null) {
            calibration.put("durationMillis", millis)
            runCatching { File(file.path.removeSuffix(".mp4") + ".json").writeText(calibration.toString(2)) }
            android.util.Log.i(
                TAG,
                String.format(
                    Locale.US, "Scan %s: %d x %d, focal %.1f px (%.1f px at 960, %s), %.1f s",
                    file.name, calibration.optInt("videoWidth"), calibration.optInt("videoHeight"),
                    calibration.optDouble("focalPx"), calibration.optDouble("focalPxAt960"),
                    calibration.optString("focalSource"), millis / 1000.0
                )
            )
        }
        setResult(RESULT_OK, Intent().putExtra(EXTRA_VIDEO_PATH, file.absolutePath))
        finish()
    }

    /**
     * Leaves scan mode without a video. Cancel, Back and the back gesture all come here; while recording they first
     * ask, and Keep recording carries on with the same recording.
     */
    private fun cancelScan() {
        if (!scanMode) return
        if (camera.recorder.isRecording) {
            val prompt = discardPrompt ?: ScanDiscardPrompt.attach(findViewById(android.R.id.content)) {
                if (camera.recorder.isRecording) {
                    discardScan = true
                    camera.recorder.stop()
                }
            }.also { discardPrompt = it }
            // Back while the prompt shows closes it, as Keep recording does.
            if (prompt.isShowing) prompt.dismiss() else prompt.show()
            return
        }
        setResult(RESULT_CANCELED)
        finish()
    }

    private fun showSavedVideo(uri: android.net.Uri) {
        session.savedVideo = uri
        screen.removeCallbacks(hideSavedVideoLater)
        screen.postDelayed(hideSavedVideoLater, SAVED_VIDEO_MS)
    }

    private val hideSavedVideoLater = Runnable { hideSavedVideo() }

    private fun hideSavedVideo() {
        screen.removeCallbacks(hideSavedVideoLater)
        if (session.savedVideo == null) return
        session.savedVideo = null
        render()
    }

    /** Opens the video just saved in the phone's gallery or video player. */
    private fun openVideo(uri: android.net.Uri) {
        hideSavedVideo()
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            startActivity(view)
        } catch (_: android.content.ActivityNotFoundException) {
            Toast.makeText(this, R.string.video_open_failed, Toast.LENGTH_LONG).show()
        }
    }

    /** T-39: scan mode's fast-turn warning, redrawn only when it comes or goes. */
    private fun watchTurnRate(x: Float, y: Float, nanos: Long) {
        if (session.captureMode != CaptureMode.SCAN) return
        setTurning(turnCheck.update(x, y, nanos))
    }

    private fun setTurning(fast: Boolean) {
        if (session.turningFast == fast) return
        session.turningFast = fast
        if (fast) screen.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        render()
    }

    companion object {
        /** T-39: Walk In opens the camera with this action, for a result carrying [EXTRA_VIDEO_PATH]. */
        const val ACTION_RECORD_SCAN = "edu.wisc.cameramate.action.RECORD_SCAN"
        const val EXTRA_VIDEO_PATH = "edu.wisc.cameramate.extra.VIDEO_PATH"

        /** Private folder of scan recordings, which Walk In deletes once imported. */
        const val SCAN_FOLDER = "walkin-recordings"

        private const val TAG = "CameraMate"

        /** How long the frame says where a video was saved. */
        private const val SAVED_VIDEO_MS = 6_000L
        private const val RESULT_KIND = "ON_DEVICE_FRAMESENSE"

        /** Longest edge of the image given to the on-device AI (T-33). */
        private const val AI_IMAGE_EDGE = 768

        /** Time for the preview to show the new zoom before the view is scored again (T-38). */
        private const val ALIGN_SETTLE_MS = 500L
        private const val AI_ENGINE_KEY = "aiEngine"
        private const val MIC_ASKED_KEY = "microphoneAsked"

        /** Finalize errors after which the file is still a playable recording. */
        private val KEPT_ERRORS = setOf(
            VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED,
            VideoRecordEvent.Finalize.ERROR_SOURCE_INACTIVE,
            VideoRecordEvent.Finalize.ERROR_INSUFFICIENT_STORAGE
        )
    }
}
