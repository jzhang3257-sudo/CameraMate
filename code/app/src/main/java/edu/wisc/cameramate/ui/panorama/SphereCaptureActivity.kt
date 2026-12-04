/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.ui.panorama

import android.Manifest
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import edu.wisc.cameramate.R
import edu.wisc.cameramate.camera.PanoramaCamera
import edu.wisc.cameramate.camera.ParallaxTracker
import edu.wisc.cameramate.data.local.PanoramaCameraInfo
import edu.wisc.cameramate.data.local.PanoramaLibrary
import edu.wisc.cameramate.data.local.PanoramaStitching
import edu.wisc.cameramate.data.local.PanoramaStorage
import edu.wisc.cameramate.data.local.QueueState
import edu.wisc.cameramate.data.local.SphereSet
import edu.wisc.cameramate.data.local.SphereSetStatus
import edu.wisc.cameramate.data.local.StitchQueue
import edu.wisc.cameramate.data.local.TourStorage
import edu.wisc.cameramate.domain.logic.AimState
import edu.wisc.cameramate.domain.logic.CaptureGate
import edu.wisc.cameramate.domain.logic.PhoneOrientation
import edu.wisc.cameramate.domain.logic.SpherePlanner
import edu.wisc.cameramate.domain.logic.Tour
import edu.wisc.cameramate.domain.logic.TourSpot
import edu.wisc.cameramate.domain.logic.WalkThrough
import edu.wisc.cameramate.domain.logic.nearestPending
import edu.wisc.cameramate.domain.model.ShotPose
import edu.wisc.cameramate.domain.model.SphereShot
import edu.wisc.cameramate.domain.model.SphereTarget
import edu.wisc.cameramate.domain.model.Vec3
import edu.wisc.cameramate.ui.viewmodel.AlignPurpose
import edu.wisc.cameramate.ui.viewmodel.AlignTarget
import edu.wisc.cameramate.ui.viewmodel.SphereCaptureViewModel
import edu.wisc.cameramate.ui.viewmodel.SphereStep
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MAX_START_PITCH_DEG = 25.0
private const val MAX_METERING_WAIT_MS = 700L
private const val MAX_PLACEMENT_WAIT_MS = 1400L
private const val PLACEMENT_RESIDUAL_DEG = 1.25
private const val GHOST_MAX_SIDE = 1280
private const val GHOST_ALPHA = 0.5f

/**
 * Guided capture of a spherical panorama (T-18): the phone's rotation sensor places one dot per planned shot on the
 * viewfinder, and a shot is taken automatically when the centre ring rests on the next dot.
 *
 * Nothing on this screen has to be waited for or can be lost: Finish queues the set for stitching in the background
 * ([StitchQueue]) and the result appears in the 360° album; leaving mid-set keeps the shots, which can be continued
 * later after lining up with an earlier shot. A walk-through (T-32) is optional: "Add a next spot" starts a draft that
 * is only saved at Set spot, every step can go back one step, and the set's 360° photo is made whatever happens to it.
 */
class SphereCaptureActivity : ComponentActivity(), SensorEventListener {
    private val model: SphereCaptureViewModel by viewModels()
    private lateinit var camera: PanoramaCamera
    private lateinit var preview: PreviewView
    private lateinit var ghost: ImageView
    private lateinit var overlay: SphereGuideOverlay
    private lateinit var count: TextView
    private lateinit var status: TextView
    private lateinit var hint: TextView
    private lateinit var libraryButton: Button
    private lateinit var undoButton: Button
    private lateinit var primaryButton: Button
    private lateinit var finishButton: Button
    private lateinit var quitButton: Button
    private lateinit var sensorManager: SensorManager
    private var sensor: Sensor? = null

    private lateinit var finishedPanel: FrameLayout
    private lateinit var finishedStatus: TextView
    private lateinit var finishedActions: LinearLayout

    private val gate = CaptureGate()
    private val placement = ParallaxTracker()
    private var placementWaitStarted: Long? = null
    private var meteringWaitStarted: Long? = null
    private val matrix = FloatArray(9)
    private var hasPose = false
    private var ready = false
    private var binding: Job? = null
    private var hintRes = R.string.sphere_starting

    /** Shown instead of the step's hint when set (a hint with a measured distance in it). */
    private var hintText: String? = null
    private var sensorRegistered = false
    private var ghostBitmap: Bitmap? = null
    private var queue: Map<String, QueueState> = emptyMap()

    /** The set the status lines describe: the one just finished, or the walk-through's last spot. */
    private var statusSet: SphereSet? = null

    /** Background stitching reports progress and the result in a notification (Android 13+ asks first). */
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, R.string.sphere_no_permission, Toast.LENGTH_LONG).show()
            finish()
            return
        }
        camera = PanoramaCamera(this)
        sensorManager = getSystemService(SensorManager::class.java)
        // Game rotation vector ignores the magnetometer, so nearby metal cannot make the dots jump.
        sensor = sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) ?: sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        setContentView(buildLayout())
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() = leave()
            }
        )
        if (savedInstanceState == null) maybeAskNotifications()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                StitchQueue.states(this@SphereCaptureActivity).collect {
                    queue = it
                    refreshStatus()
                }
            }
        }
        handleIntent()
        render()
    }

    override fun onStart() {
        super.onStart()
        if (::camera.isInitialized) bindCamera()
    }

    private fun bindCamera() {
        if (binding?.isActive == true || ready) return
        binding = lifecycleScope.launch {
            try {
                camera.bind(this@SphereCaptureActivity, preview, placement)
                ready = true
                hintRes = R.string.sphere_intro
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ready = false
                hintRes = R.string.sphere_camera_unavailable
            } finally {
                render()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (!::camera.isInitialized) return
        registerSensor()
        // After a pause without a stop (for example a system dialog), restore the widest zoom.
        if (ready) lifecycleScope.launch { camera.applyWidestZoom() }
        // The sensor may have restarted with another heading: line up again before the next shot of this set.
        if (model.step == SphereStep.CAPTURING && model.captureEpoch != model.sensorEpoch) {
            if (model.shots.isEmpty()) model.captureEpoch = model.sensorEpoch else beginResumeAlign()
        }
        // Set spot needs the walk-through frame; later steps are corrected by the look back instead.
        if (model.step == SphereStep.AIM && model.tourEpoch != model.sensorEpoch) beginTourAlign()
    }

    /** "New 360° set" in the album brings this screen back: after a finished set, it starts a new one. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (model.step == SphereStep.FINISHED && (model.tour == null || model.tourDraft)) {
            model.endTour()
            model.lastSet = null
            goTo(SphereStep.READY)
        }
    }

    override fun onPause() {
        if (::camera.isInitialized) {
            unregisterSensor()
            // Release before the main camera screen can bind again, so the locks never leak into it.
            camera.releaseControls()
        }
        super.onPause()
    }

    override fun onStop() {
        if (::camera.isInitialized) stopCamera()
        super.onStop()
    }

    override fun onDestroy() {
        placement.close()
        if (::ghost.isInitialized) ghost.setImageDrawable(null)
        ghostBitmap?.recycle()
        ghostBitmap = null
        super.onDestroy()
    }

    private fun stopCamera() {
        binding?.cancel()
        ready = false
        placement.enabled = false
        camera.close()
    }

    private fun registerSensor() {
        if (sensorRegistered) return
        sensor?.let { sensorRegistered = sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
    }

    private fun unregisterSensor() {
        if (sensorRegistered) {
            sensorManager.unregisterListener(this)
            // Its heading may start from somewhere else next time.
            model.sensorEpoch++
        }
        sensorRegistered = false
        hasPose = false
        gate.reset()
        placementWaitStarted = null
        meteringWaitStarted = null
    }

    private fun maybeAskNotifications() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        if (prefs.getBoolean(ASKED_NOTIFICATIONS, false)) return
        prefs.edit { putBoolean(ASKED_NOTIFICATIONS, true) }
        askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    /** Continue an interrupted set, or a walk-through, when the album asked for it. */
    private fun handleIntent() {
        if (model.intentHandled) return
        model.intentHandled = true
        intent.getStringExtra(EXTRA_RESUME)?.let { id ->
            lifecycleScope.launch {
                try {
                    val dir = checkNotNull(PanoramaLibrary.dir(this@SphereCaptureActivity, id))
                    val session = PanoramaStorage.readSession(dir)
                    model.resume(dir, session.camera, session.targets, session.shots)
                    model.step = SphereStep.CAPTURING
                    beginResumeAlign()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    Toast.makeText(this@SphereCaptureActivity, R.string.album_set_missing, Toast.LENGTH_LONG).show()
                    finish()
                }
            }
        }
        intent.getStringExtra(EXTRA_TOUR)?.let { id ->
            lifecycleScope.launch {
                try {
                    val tour = TourStorage.load(this@SphereCaptureActivity, id).copy(finished = false)
                    TourStorage.save(this@SphereCaptureActivity, tour)
                    model.tour = tour
                    model.tourDraft = false
                    model.tourEpoch = -1
                    refreshStatus()
                    beginTourAlign()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    Toast.makeText(this@SphereCaptureActivity, R.string.tour_error, Toast.LENGTH_LONG).show()
                    finish()
                }
            }
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        SensorManager.getRotationMatrixFromVector(matrix, event.values)
        val shooting = model.step == SphereStep.CAPTURING && model.captureEpoch == model.sensorEpoch
        placement.enabled = shooting && model.started && !model.complete && ready
        if (placement.enabled) placement.onPose(event.timestamp, matrix)
        val firstPose = !hasPose
        hasPose = true
        val axis = PhoneOrientation.cameraAxis(matrix)
        overlay.poseMatrix = matrix
        if (!shooting) {
            overlay.aim = AimState.MOVE_TO_TARGET
            overlay.next = null
            overlay.invalidate()
            if (model.step == SphereStep.AIM || model.step == SphereStep.LOOK_BACK) aimAtFloor(axis)
            if (firstPose) render()
            return
        }
        val start = model.liveStartYawDeg
        val next = nearestPending(model.targets, model.capturedTargets, axis, start)
        overlay.next = next
        overlay.captured = model.capturedTargets
        if (next == null) {
            placementWaitStarted = null
            meteringWaitStarted = null
            overlay.aim = AimState.MOVE_TO_TARGET
            overlay.invalidate()
            setHint(R.string.sphere_done_hint)
            return
        }
        val aim = if (model.capturing) {
            AimState.HOLD_STILL
        } else {
            gate.update(axis, PhoneOrientation.rollDeg(matrix), next, PhoneOrientation.targetDirection(next, start), event.timestamp / 1_000_000)
        }
        overlay.aim = aim
        overlay.invalidate()
        if (model.capturing) {
            setHint(R.string.sphere_taking)
            return
        }
        if (aim != AimState.CAPTURE || !ready) {
            placementWaitStarted = null
            meteringWaitStarted = null
            setHint(hintFor(aim, next))
            return
        }
        val now = SystemClock.elapsedRealtime()
        val placementStarted = placementWaitStarted ?: now.also { placementWaitStarted = it }
        val check = placement.status
        if (now - placementStarted < MAX_PLACEMENT_WAIT_MS && check != null &&
            SystemClock.elapsedRealtimeNanos() - check.checkedAtNanos in 0..450_000_000L &&
            check.axis.angleTo(axis) < 3.0 && (check.worst?.misalignmentDeg ?: 0.0) > PLACEMENT_RESIDUAL_DEG
        ) {
            meteringWaitStarted = null
            setHint(R.string.sphere_check_placement)
            return
        }
        val meteringStarted = meteringWaitStarted ?: now.also { meteringWaitStarted = it }
        if (camera.isMetering(now) && now - meteringStarted < MAX_METERING_WAIT_MS) {
            setHint(R.string.sphere_wait_for_metering)
            return
        }
        placementWaitStarted = null
        meteringWaitStarted = null
        setHint(R.string.sphere_taking)
        capture(next, matrix.copyOf())
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    /** T-32: while aiming at a spot's floor, says how far away the floor under the centre ring is. */
    private fun aimAtFloor(axis: Vec3) {
        val distance = WalkThrough.floorDistance(PhoneOrientation.pitchDeg(axis))
        val format = if (model.step == SphereStep.AIM) R.string.tour_aim_distance else R.string.tour_look_back_distance
        val text = distance?.let { getString(format, it) }
        if (text != hintText) {
            hintText = text
            hint.text = text ?: getString(if (model.step == SphereStep.AIM) R.string.tour_aim else R.string.tour_look_back)
        }
        val enabled = distance != null && ready
        if (primaryButton.isEnabled != enabled) {
            primaryButton.isEnabled = enabled
            primaryButton.alpha = if (enabled) 1f else 0.4f
        }
    }

    private fun vibrateShot() {
        overlay.performHapticFeedback(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY
        )
    }

    private fun hintFor(aim: AimState, target: SphereTarget): Int = when (aim) {
        AimState.MOVE_TO_TARGET -> when {
            target.isPole && target.pitchDeg > 0 -> R.string.sphere_move_up
            target.isPole -> R.string.sphere_move_down
            else -> R.string.sphere_move
        }
        AimState.KEEP_UPRIGHT -> R.string.sphere_upright
        AimState.HOLD_STILL -> R.string.sphere_hold
        AimState.CAPTURE -> R.string.sphere_taking
    }

    /** The main button of each step. */
    private fun primary() {
        when (model.step) {
            SphereStep.READY, SphereStep.CALIBRATED -> start()
            SphereStep.ALIGN -> aligned()
            SphereStep.AIM -> setSpot()
            SphereStep.WALK -> goTo(SphereStep.LOOK_BACK)
            SphereStep.LOOK_BACK -> lookedBack()
            SphereStep.CAPTURING, SphereStep.FINISHED -> Unit
        }
    }

    private fun goTo(step: SphereStep) {
        model.step = step
        hintText = null
        render()
        refreshStatus()
    }

    private fun start() {
        if (!ready || !hasPose || model.started) return
        if (model.step == SphereStep.CALIBRATED) {
            val lookBack = model.lookBack ?: return goTo(SphereStep.LOOK_BACK)
            if (lookBackTooLarge()) return goTo(SphereStep.LOOK_BACK)
            if (model.tourEpoch != model.sensorEpoch) {
                Toast.makeText(this, R.string.tour_heading_lost, Toast.LENGTH_LONG).show()
                return goTo(SphereStep.LOOK_BACK)
            }
        }
        placement.clear()
        val axis = PhoneOrientation.cameraAxis(matrix)
        if (abs(PhoneOrientation.pitchDeg(axis)) > MAX_START_PITCH_DEG) {
            hintText = null
            hint.setText(R.string.sphere_start_level)
            return
        }
        val startYaw = PhoneOrientation.yawDeg(axis)
        primaryButton.isEnabled = false
        lifecycleScope.launch {
            var dir: File? = null
            try {
                dir = withContext(Dispatchers.IO) { PanoramaStorage.newSession(this@SphereCaptureActivity) }
                val info = PanoramaCameraInfo(
                    camera.fieldOfView,
                    camera.fieldOfViewMeasured,
                    camera.zoomRatio,
                    // Exposure and white balance stay automatic for every shot, as in the normal camera (T-21).
                    exposureLocked = false,
                    whiteBalanceLocked = false,
                    startYawDeg = startYaw
                )
                model.start(dir, info)
                PanoramaStorage.writeManifest(dir, info, model.targets, model.shots)
                val lookBack = model.lookBack
                if (model.step == SphereStep.CALIBRATED && lookBack != null) {
                    model.tourOffsetDeg += lookBack.headingCorrectionDeg
                    model.lookBackApplied = true
                    model.pendingPosition = lookBack.x to lookBack.y
                }
                model.step = SphereStep.CAPTURING
                hintRes = R.string.sphere_move
                gate.reset()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                dir?.deleteRecursively()
                model.resetCapture()
                Toast.makeText(this@SphereCaptureActivity, R.string.sphere_save_error, Toast.LENGTH_LONG).show()
            } finally {
                hintText = null
                render()
            }
        }
    }

    private fun capture(target: SphereTarget, r: FloatArray) {
        val dir = model.sessionDir ?: return
        val info = model.cameraInfo ?: return
        model.capturing = true
        val file = File(dir, PanoramaStorage.shotFileName(target))
        val triggeredAt = SystemClock.elapsedRealtime()
        // T-22: the exposure starts a moment after the shot is triggered. The pose is read then, and the vibration that
        // tells the user to move on comes then too, so the phone is still where the photo was actually taken.
        var exposed: FloatArray? = null
        var exposedAt = 0L
        render()
        lifecycleScope.launch {
            try {
                camera.takePhoto(file, preview) {
                    exposed = matrix.copyOf()
                    exposedAt = SystemClock.elapsedRealtime()
                    placement.keep(target.index)
                    vibrateShot()
                }
                val raw = exposed ?: r.also { vibrateShot() }
                // In the set's own frame: after lining up again the sensor's heading differs by captureOffsetDeg.
                val used = PhoneOrientation.rotateYaw(raw, model.captureOffsetDeg)
                val axis = PhoneOrientation.cameraAxis(used)
                val pose = ShotPose(
                    yawDeg = SpherePlanner.normalizeYaw(PhoneOrientation.yawDeg(axis) - model.startYawDeg),
                    pitchDeg = PhoneOrientation.pitchDeg(axis),
                    rollDeg = PhoneOrientation.rollDeg(used),
                    rotationMatrix = used.toList()
                )
                val shot = SphereShot(
                    target,
                    file.name,
                    pose,
                    System.currentTimeMillis(),
                    shutterDelayMillis = exposed?.let { exposedAt - triggeredAt },
                    turnBeforeShutterDeg = exposed?.let { PhoneOrientation.turnDeg(r, it) }
                )
                model.add(shot)
                PanoramaStorage.writeManifest(dir, info, model.targets, model.shots)
                if (model.complete) overlay.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            } catch (e: CancellationException) {
                placement.remove(target.index)
                file.delete()
                throw e
            } catch (_: Exception) {
                placement.remove(target.index)
                file.delete()
                Toast.makeText(this@SphereCaptureActivity, R.string.sphere_shot_failed, Toast.LENGTH_SHORT).show()
            } finally {
                model.capturing = false
                gate.reset()
                render()
            }
        }
    }

    private fun undo() {
        if (model.capturing) return
        val dir = model.sessionDir ?: return
        val info = model.cameraInfo ?: return
        val shot = model.undo() ?: return
        placement.remove(shot.target.index)
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { File(dir, shot.fileName).delete() }
            runCatching { PanoramaStorage.writeManifest(dir, info, model.targets, model.shots) }
            render()
        }
    }

    /** Finish: the set goes to the background queue at once; a walk-through spot is added to its walk-through. */
    private fun finishSet() {
        if (!model.complete || model.capturing) return
        val dir = model.sessionDir ?: return
        StitchQueue.enqueue(this, dir.name)
        val tour = model.tour
        val position = model.pendingPosition
        if (tour != null && !model.tourDraft && position != null) {
            if (model.setFrameEpoch == model.tourEpoch) {
                val spot = TourSpot(dir.name, SpherePlanner.normalizeYaw(model.startYawDeg - model.tourOffsetDeg), position.first, position.second)
                val updated = tour.copy(spots = tour.spots + spot)
                model.tour = updated
                saveTour(updated, getString(R.string.tour_spot_added, updated.spots.size))
            } else {
                Toast.makeText(this, R.string.tour_spot_not_added, Toast.LENGTH_LONG).show()
            }
        }
        model.pendingPosition = null
        model.lookBack = null
        model.lookBackApplied = false
        model.lastSet = dir
        model.lastSetStartYawDeg = model.startYawDeg
        model.lastSetEpoch = model.setFrameEpoch
        model.resetCapture()
        goTo(SphereStep.FINISHED)
    }

    private fun saveTour(tour: Tour, done: String?) {
        lifecycleScope.launch {
            try {
                TourStorage.save(this@SphereCaptureActivity, tour)
                done?.let { Toast.makeText(this@SphereCaptureActivity, it, Toast.LENGTH_SHORT).show() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Toast.makeText(this@SphereCaptureActivity, R.string.tour_save_error, Toast.LENGTH_LONG).show()
            }
        }
    }

    /** "Add a next spot": a draft walk-through holding the set just finished; nothing is saved before Set spot. */
    private fun startDraftTour() {
        val dir = model.lastSet ?: return
        model.tour = Tour(TourStorage.newId(), System.currentTimeMillis(), listOf(TourSpot(dir.name, model.lastSetStartYawDeg, 0.0, 0.0)))
        model.tourDraft = true
        model.tourOffsetDeg = 0.0
        model.tourEpoch = model.lastSetEpoch
        goAim()
    }

    /** To Set spot; first lines up with the last spot if the sensor's heading may have changed since it was taken. */
    private fun goAim() {
        if (model.tour == null) return
        if (model.tourEpoch != model.sensorEpoch) beginTourAlign() else goTo(SphereStep.AIM)
    }

    private fun setSpot() {
        val tour = model.tour ?: return
        val axis = PhoneOrientation.cameraAxis(matrix)
        val distance = WalkThrough.floorDistance(PhoneOrientation.pitchDeg(axis)) ?: return
        model.setYawDeg = SpherePlanner.normalizeYaw(PhoneOrientation.yawDeg(axis) - model.tourOffsetDeg)
        model.setDistance = distance
        model.setSpotEpoch = model.sensorEpoch
        if (model.tourDraft) {
            model.tourDraft = false
            saveTour(tour, getString(R.string.tour_started))
        }
        goTo(SphereStep.WALK)
    }

    private fun lookedBack() {
        val tour = model.tour ?: return
        val axis = PhoneOrientation.cameraAxis(matrix)
        val distance = WalkThrough.floorDistance(PhoneOrientation.pitchDeg(axis)) ?: return
        val back = SpherePlanner.normalizeYaw(PhoneOrientation.yawDeg(axis) - model.tourOffsetDeg)
        model.lookBack = WalkThrough.lookBack(tour.spots.last(), model.setYawDeg, model.setDistance, back, distance)
        model.lookBackLimited = model.setSpotEpoch == model.sensorEpoch
        // The look back measures any change of heading since Set spot, so the walk-through frame holds again from here.
        model.tourEpoch = model.sensorEpoch
        goTo(SphereStep.CALIBRATED)
    }

    /** No more spots. A draft is simply dropped; the set's 360° photo is made either way. */
    private fun endTour() {
        val tour = model.tour ?: return
        if (model.tourDraft) {
            model.endTour()
            Toast.makeText(this, R.string.tour_draft_cancelled, Toast.LENGTH_LONG).show()
            goTo(if (model.lastSet != null) SphereStep.FINISHED else SphereStep.READY)
            return
        }
        lifecycleScope.launch {
            runCatching { TourStorage.save(this@SphereCaptureActivity, tour.copy(finished = true)) }
            Toast.makeText(this@SphereCaptureActivity, getString(R.string.tour_ended, tour.spots.size), Toast.LENGTH_LONG).show()
            model.endTour()
            startActivity(PanoramaLibraryActivity.intent(this@SphereCaptureActivity))
            finish()
        }
    }

    private fun beginTourAlign() {
        val spot = model.tour?.spots?.lastOrNull() ?: return
        lifecycleScope.launch {
            val target = alignTargetFor(spot.folder, AlignPurpose.TOUR, spot.startYawDeg)
            if (target == null) {
                Toast.makeText(this@SphereCaptureActivity, R.string.align_unavailable, Toast.LENGTH_LONG).show()
                if (model.lastSet != null) goTo(SphereStep.FINISHED) else finish()
            } else {
                showAlign(target)
            }
        }
    }

    /** The set being shot was interrupted (or the sensor restarted): line up with one of its shots before going on. */
    private fun beginResumeAlign() {
        val dir = model.sessionDir ?: return
        model.step = SphereStep.ALIGN
        render()
        lifecycleScope.launch {
            val target = alignTargetFor(dir.name, AlignPurpose.RESUME, model.startYawDeg)
            if (target == null) {
                // Nothing taken yet, so there is nothing to line up with: the plan simply starts from here.
                model.captureEpoch = model.sensorEpoch
                goTo(SphereStep.CAPTURING)
            } else {
                showAlign(target)
            }
        }
    }

    /**
     * What to line up with in set [folder]: its shot nearest the start direction on the horizon, or the start view cut
     * from its 360° photo when the shots were deleted. [frameStartYawDeg] is that set's start yaw in the frame to restore.
     */
    private suspend fun alignTargetFor(folder: String, purpose: AlignPurpose, frameStartYawDeg: Double): AlignTarget? = withContext(Dispatchers.IO) {
        runCatching {
            val dir = PanoramaLibrary.dir(this@SphereCaptureActivity, folder) ?: return@runCatching null
            val session = PanoramaStorage.readSession(dir)
            val shot = session.shots.filter { !it.target.isPole && File(dir, it.fileName).isFile }
                .minByOrNull { abs(it.pose.pitchDeg) * 2 + abs(it.pose.yawDeg) }
            val photo = File(dir, PanoramaStitching.OUTPUT)
            when {
                shot != null -> AlignTarget(purpose, File(dir, shot.fileName), false, frameStartYawDeg + shot.pose.yawDeg, session.camera.fieldOfView)
                photo.isFile -> AlignTarget(purpose, photo, true, frameStartYawDeg, session.camera.fieldOfView)
                else -> null
            }
        }.getOrNull()
    }

    private fun showAlign(target: AlignTarget) {
        model.align = target
        goTo(SphereStep.ALIGN)
        lifecycleScope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                runCatching {
                    if (target.fromPhoto) PanoramaUi.startView(target.ghost, target.fieldOfView) else PanoramaUi.uprightShot(target.ghost, GHOST_MAX_SIDE)
                }.getOrNull()
            }
            ghost.setImageBitmap(bitmap)
            ghostBitmap?.recycle()
            ghostBitmap = bitmap
            render()
        }
    }

    private fun hideGhost() {
        ghost.setImageDrawable(null)
        ghostBitmap?.recycle()
        ghostBitmap = null
    }

    /** "Lined up": the difference between where the phone faces now and where the shot faced is the heading offset. */
    private fun aligned() {
        val target = model.align ?: return
        if (!hasPose) return
        val offset = SpherePlanner.normalizeYaw(PhoneOrientation.yawDeg(PhoneOrientation.cameraAxis(matrix)) - target.referenceYawDeg)
        model.align = null
        hideGhost()
        when (target.purpose) {
            AlignPurpose.RESUME -> {
                model.captureOffsetDeg = offset
                model.captureEpoch = model.sensorEpoch
                placement.clear()
                gate.reset()
                hintRes = R.string.sphere_move
                goTo(SphereStep.CAPTURING)
            }
            AlignPurpose.TOUR -> {
                model.tourOffsetDeg = offset
                model.tourEpoch = model.sensorEpoch
                goTo(SphereStep.AIM)
            }
        }
    }

    /** Back goes one step; leaving never loses shots or a saved walk-through. */
    private fun leave() {
        when (model.step) {
            SphereStep.READY -> finish()
            SphereStep.CAPTURING -> leaveCapture()
            SphereStep.FINISHED -> if (model.tour != null && !model.tourDraft) askLeaveTour() else finish()
            SphereStep.ALIGN -> {
                val target = model.align
                model.align = null
                hideGhost()
                if (target?.purpose == AlignPurpose.TOUR) tourBack() else leaveCapture()
            }
            SphereStep.AIM -> tourBack()
            SphereStep.WALK -> goTo(SphereStep.AIM)
            SphereStep.LOOK_BACK -> goTo(SphereStep.WALK)
            SphereStep.CALIBRATED -> goTo(SphereStep.LOOK_BACK)
        }
    }

    /** Back from the first walk-through step: a draft is dropped, a saved walk-through stays to be continued. */
    private fun tourBack() {
        if (model.tourDraft) {
            model.endTour()
            Toast.makeText(this, R.string.tour_draft_cancelled, Toast.LENGTH_LONG).show()
            goTo(SphereStep.FINISHED)
        } else if (model.lastSet != null) {
            goTo(SphereStep.FINISHED)
        } else {
            Toast.makeText(this, R.string.tour_kept, Toast.LENGTH_LONG).show()
            finish()
        }
    }

    /** Leaving a set: shots taken are kept for the album; a set without shots is removed. */
    private fun leaveCapture() {
        if (model.capturing) return
        val dir = model.sessionDir
        if (model.shots.isEmpty()) {
            dir?.deleteRecursively()
            model.resetCapture()
            if (model.tour != null && model.lookBackApplied) {
                // Back to the measured look back; its correction is applied again at the next Start.
                model.lookBack?.let { model.tourOffsetDeg -= it.headingCorrectionDeg }
                model.lookBackApplied = false
                model.pendingPosition = null
                goTo(SphereStep.CALIBRATED)
            } else {
                goTo(SphereStep.READY)
            }
            return
        }
        Toast.makeText(this, getString(R.string.sphere_kept, model.shots.size, model.targets.size), Toast.LENGTH_LONG).show()
        if (model.tour != null && !model.tourDraft) Toast.makeText(this, R.string.tour_kept, Toast.LENGTH_LONG).show()
        finish()
    }

    private fun askLeaveTour() {
        val tour = model.tour ?: return finish()
        AlertDialog.Builder(this)
            .setTitle(R.string.tour_leave_title)
            .setMessage(resources.getQuantityString(R.plurals.tour_leave_message, tour.spots.size, tour.spots.size))
            .setPositiveButton(R.string.tour_keep_going, null)
            .setNegativeButton(R.string.tour_end) { _, _ -> endTour() }
            .setNeutralButton(R.string.tour_leave_later) { _, _ -> finish() }
            .show()
    }

    /** Reloads the set the status lines describe; called when the queue changes and when the step changes. */
    private fun refreshStatus() {
        val id = model.lastSet?.name ?: model.tour?.spots?.lastOrNull()?.folder
        lifecycleScope.launch {
            statusSet = id?.let { PanoramaLibrary.load(this@SphereCaptureActivity, it) }
            renderStatus()
        }
    }

    private fun renderStatus() {
        val set = statusSet
        val line = set?.let { PanoramaUi.status(this, it, queue[it.id]) }
        finishedStatus.text = when {
            set == null -> ""
            queue[set.id] == null && set.status == SphereSetStatus.FAILED -> getString(PanoramaUi.failure(set.failure))
            else -> line
        }
        status.text = line?.let { getString(R.string.tour_previous_status, it) } ?: ""
        status.visibility = if (tourStep() && status.text.isNotEmpty()) View.VISIBLE else View.GONE
    }

    private fun setHint(res: Int) {
        if (hintRes == res && hintText == null) return
        hintRes = res
        hintText = null
        hint.setText(res)
    }

    private fun render() {
        val step = model.step
        val shooting = step == SphereStep.CAPTURING
        overlay.targets = if (shooting) model.targets else emptyList()
        overlay.captured = model.capturedTargets
        overlay.startYawDeg = model.liveStartYawDeg
        model.cameraInfo?.let { overlay.fieldOfView = it.fieldOfView }
        overlay.visibility = if (step == SphereStep.ALIGN) View.GONE else View.VISIBLE
        overlay.invalidate()
        ghost.visibility = if (step == SphereStep.ALIGN) View.VISIBLE else View.GONE
        count.text = if (shooting && model.started) getString(R.string.sphere_count, model.shots.size, model.targets.size) else ""
        if (sensor == null) hintRes = R.string.sphere_no_sensor else if (shooting && model.complete) hintRes = R.string.sphere_done_hint
        hint.text = hintText ?: stepHint()
        val tourStep = tourStep()
        status.visibility = if (tourStep && status.text.isNotEmpty()) View.VISIBLE else View.GONE

        libraryButton.visibility = visibleIf(step == SphereStep.READY)
        undoButton.visibility = visibleIf(shooting)
        finishButton.visibility = visibleIf(shooting)
        primaryButton.visibility = visibleIf(!shooting && step != SphereStep.FINISHED)
        quitButton.visibility = visibleIf(tourStep)
        quitButton.setText(if (model.tourDraft) R.string.tour_quit_draft else R.string.tour_quit)
        primaryButton.text = getString(primaryLabel())
        primaryButton.isEnabled = when (step) {
            SphereStep.READY, SphereStep.CALIBRATED -> ready && sensor != null
            SphereStep.ALIGN -> hasPose && ghostBitmap != null
            SphereStep.AIM, SphereStep.LOOK_BACK -> ready && hintText != null
            else -> true
        }
        undoButton.isEnabled = model.shots.isNotEmpty() && !model.capturing
        finishButton.isEnabled = model.complete && !model.capturing
        // The custom backgrounds have no disabled state, so dim disabled buttons explicitly.
        listOf(libraryButton, undoButton, primaryButton, finishButton, quitButton).forEach { it.alpha = if (it.isEnabled) 1f else 0.4f }
        renderFinished()
    }

    private fun stepHint(): String = when (model.step) {
        SphereStep.READY, SphereStep.CAPTURING -> getString(hintRes)
        SphereStep.FINISHED -> ""
        SphereStep.ALIGN -> getString(if (model.align?.purpose == AlignPurpose.TOUR) R.string.align_tour_hint else R.string.align_resume_hint)
        SphereStep.AIM -> getString(R.string.tour_aim)
        SphereStep.WALK -> getString(R.string.tour_walk_there)
        SphereStep.LOOK_BACK -> getString(R.string.tour_look_back)
        SphereStep.CALIBRATED -> model.lookBack?.let {
            if (lookBackTooLarge()) {
                getString(R.string.tour_calibrated_large, abs(it.headingCorrectionDeg))
            } else {
                getString(R.string.tour_calibrated, it.headingCorrectionDeg, model.setDistance, it.distance)
            }
        }.orEmpty()
    }

    private fun primaryLabel(): Int = when (model.step) {
        SphereStep.ALIGN -> R.string.align_done
        SphereStep.AIM -> R.string.tour_set_spot
        SphereStep.WALK -> R.string.tour_arrived
        SphereStep.LOOK_BACK -> R.string.tour_aimed_back
        SphereStep.CALIBRATED -> if (lookBackTooLarge()) R.string.tour_aim_back_again else R.string.tour_start_spot
        else -> R.string.sphere_start
    }

    /**
     * A look back far from where Set spot pointed means one of the two was aimed at the wrong floor, unless the sensor
     * restarted in between: then the difference is the restart's heading change, which the look back corrects.
     */
    private fun lookBackTooLarge(): Boolean {
        val lookBack = model.lookBack ?: return true
        return model.lookBackLimited && abs(lookBack.headingCorrectionDeg) > WalkThrough.MAX_LOOK_BACK_CORRECTION_DEG
    }

    private fun tourStep() = model.step in TOUR_STEPS || (model.step == SphereStep.ALIGN && model.align?.purpose == AlignPurpose.TOUR)

    /** The page after Finish: the set is already queued, so it only offers what to do next. */
    private fun renderFinished() {
        val show = model.step == SphereStep.FINISHED
        finishedPanel.visibility = if (show) View.VISIBLE else View.GONE
        if (!show) return
        finishedActions.removeAllViews()
        val dir = model.lastSet
        val tour = model.tour
        if (tour != null) {
            addFinishedAction(R.string.tour_set_next_spot, true) { goAim() }
            dir?.let { addFinishedAction(R.string.finished_view_set, false) { startActivity(SphereSetActivity.intent(this, it.name)) } }
            addFinishedAction(R.string.tour_end, false) { endTour() }
        } else {
            dir?.let { addFinishedAction(R.string.finished_view_set, true) { startActivity(SphereSetActivity.intent(this, it.name)) } }
            addFinishedAction(R.string.tour_add_spot, false) { startDraftTour() }
            addFinishedAction(R.string.finished_another_set, false) {
                model.lastSet = null
                goTo(SphereStep.READY)
            }
            addFinishedAction(R.string.finished_leave, false) { finish() }
        }
        renderStatus()
    }

    private fun addFinishedAction(label: Int, primary: Boolean, click: () -> Unit) {
        finishedActions.addView(PanoramaUi.button(this, getString(label), primary, click), LinearLayout.LayoutParams(-1, dp(50)).apply { topMargin = dp(8) })
    }

    private fun visibleIf(visible: Boolean) = if (visible) View.VISIBLE else View.GONE

    private fun buildLayout(): FrameLayout {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        preview = PreviewView(this).apply { scaleType = PreviewView.ScaleType.FIT_CENTER }
        root.addView(preview, FrameLayout.LayoutParams(-1, -1))
        // The earlier shot to line up with, laid over the preview in the same place and scale (both are 3:4, FIT_CENTER).
        ghost = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            alpha = GHOST_ALPHA
            visibility = View.GONE
            contentDescription = getString(R.string.align_ghost_description)
        }
        root.addView(ghost, FrameLayout.LayoutParams(-1, -1))
        overlay = SphereGuideOverlay(this)
        root.addView(overlay, FrameLayout.LayoutParams(-1, -1))

        val top = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.argb(150, 0, 0, 0))
            setPadding(dp(8), 0, dp(16), 0)
        }
        top.addView(
            PanoramaUi.button(this, "‹", false) {
                leave()
            }.apply { contentDescription = getString(R.string.sphere_back) },
            LinearLayout.LayoutParams(dp(48), dp(48))
        )
        top.addView(PanoramaUi.text(this, 16, bold = true).apply { setText(R.string.sphere_title) }, LinearLayout.LayoutParams(0, -2, 1f))
        count = PanoramaUi.text(this, 16)
        top.addView(count, LinearLayout.LayoutParams(-2, -2))
        root.addView(top, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))

        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.argb(150, 0, 0, 0))
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        status = PanoramaUi.text(this, 13).apply {
            gravity = Gravity.CENTER
            setTextColor(Color.argb(200, 255, 255, 255))
        }
        bottom.addView(status, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
        hint = PanoramaUi.text(this, 15).apply {
            gravity = Gravity.CENTER
            minLines = 2
        }
        bottom.addView(hint, LinearLayout.LayoutParams(-1, -2))
        // Spacing goes in the row's padding: with centred gravity a child's top margin is applied twice and clips the buttons.
        val actions = LinearLayout(this).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            isBaselineAligned = false
            setPadding(0, dp(10), 0, 0)
        }
        libraryButton = PanoramaUi.button(this, getString(R.string.album_title), false) { startActivity(PanoramaLibraryActivity.intent(this)) }
            .apply { contentDescription = getString(R.string.album_open_description) }
        undoButton = PanoramaUi.button(this, getString(R.string.sphere_undo), false) { undo() }
        primaryButton = PanoramaUi.button(this, getString(R.string.sphere_start), true) { primary() }
        finishButton = PanoramaUi.button(this, getString(R.string.sphere_finish), true) { finishSet() }
        listOf(libraryButton, undoButton, primaryButton, finishButton).forEach {
            actions.addView(it, LinearLayout.LayoutParams(0, dp(50), 1f).apply { setMargins(dp(4), 0, dp(4), 0) })
        }
        bottom.addView(actions, LinearLayout.LayoutParams(-1, -2))
        quitButton = PanoramaUi.button(this, getString(R.string.tour_quit), false) { endTour() }
        bottom.addView(
            quitButton,
            LinearLayout.LayoutParams(-1, dp(46)).apply {
                topMargin = dp(8)
                leftMargin = dp(4)
                rightMargin = dp(4)
            }
        )
        root.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

        root.addView(buildFinishedPanel(), FrameLayout.LayoutParams(-1, -1))

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            top.setPadding(dp(8) + safe.left, safe.top, dp(16) + safe.right, 0)
            bottom.setPadding(dp(16) + safe.left, dp(12), dp(16) + safe.right, dp(12) + safe.bottom)
            finishedPanel.setPadding(dp(20) + safe.left, dp(20) + safe.top, dp(20) + safe.right, dp(20) + safe.bottom)
            insets
        }
        return root
    }

    /** Full-screen page after Finish; it covers the preview, which stays on for the next spot. */
    private fun buildFinishedPanel(): FrameLayout {
        finishedPanel = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            isClickable = true
            visibility = View.GONE
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        column.addView(
            PanoramaUi.text(this, 20, bold = true).apply {
                setText(R.string.finished_title)
                gravity = Gravity.CENTER
            },
            LinearLayout.LayoutParams(-1, -2)
        )
        finishedStatus = PanoramaUi.text(this, 16, bold = true).apply { gravity = Gravity.CENTER }
        column.addView(finishedStatus, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
        column.addView(
            PanoramaUi.text(this, 15).apply {
                setText(R.string.finished_message)
                gravity = Gravity.CENTER
                setTextColor(Color.argb(210, 255, 255, 255))
            },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) }
        )
        finishedActions = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        column.addView(finishedActions, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(24) })
        finishedPanel.addView(column, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        return finishedPanel
    }

    private fun dp(value: Int) = PanoramaUi.dp(this, value)

    companion object {
        private const val EXTRA_RESUME = "resume"
        private const val EXTRA_TOUR = "tour"
        private const val PREFS = "sphere_capture"
        private const val ASKED_NOTIFICATIONS = "asked_notifications"
        private val TOUR_STEPS = setOf(SphereStep.AIM, SphereStep.WALK, SphereStep.LOOK_BACK, SphereStep.CALIBRATED)

        /** Continues the interrupted set [id] after lining up with one of its shots. */
        fun resumeIntent(context: Context, id: String): Intent = Intent(context, SphereCaptureActivity::class.java).putExtra(EXTRA_RESUME, id)
            // One 360° screen at a time: an earlier one underneath (its sets are on disk) is replaced.
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)

        /** Continues walk-through [tourId] from its last spot. */
        fun continueTourIntent(context: Context, tourId: String): Intent = Intent(context, SphereCaptureActivity::class.java).putExtra(EXTRA_TOUR, tourId)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }
}
