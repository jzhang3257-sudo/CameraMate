/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.ui.panorama

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import edu.wisc.cameramate.R
import edu.wisc.cameramate.camera.PanoramaCamera
import edu.wisc.cameramate.camera.ParallaxTracker
import edu.wisc.cameramate.data.local.NotPanoramaException
import edu.wisc.cameramate.data.local.PanoramaCameraInfo
import edu.wisc.cameramate.data.local.PanoramaStitching
import edu.wisc.cameramate.data.local.PanoramaStorage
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
import edu.wisc.cameramate.ui.CameraPalette
import edu.wisc.cameramate.ui.viewmodel.SphereCaptureViewModel
import edu.wisc.cameramate.ui.viewmodel.StitchState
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

/**
 * Guided capture of a spherical panorama (T-18): the phone's rotation sensor places one dot per planned shot
 * on the viewfinder, and a shot is taken automatically when the centre ring rests on the next dot.
 * Shots and `capture.json` stay in app-private storage; stitching is a separate step.
 */
class SphereCaptureActivity : ComponentActivity(), SensorEventListener {
    private val model: SphereCaptureViewModel by viewModels()
    private lateinit var camera: PanoramaCamera
    private lateinit var preview: PreviewView
    private lateinit var overlay: SphereGuideOverlay
    private lateinit var count: TextView
    private lateinit var hint: TextView
    private lateinit var startButton: Button
    private lateinit var openButton: Button
    private lateinit var toursButton: Button

    /** T-20: the system photo picker shares only the photo the user chooses. */
    private val pickPhoto = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        picking = false
        if (uri != null) openPhoto(uri)
    }

    /** True while the picker is open, so repeated taps open it only once. */
    private var picking = false
    private lateinit var undoButton: Button
    private lateinit var finishButton: Button
    private lateinit var sensorManager: SensorManager
    private var sensor: Sensor? = null

    private val gate = CaptureGate()
    private val placement = ParallaxTracker()
    private var placementWaitStarted: Long? = null
    private var meteringWaitStarted: Long? = null
    private val matrix = FloatArray(9)
    private var hasPose = false
    private var ready = false
    private var binding: Job? = null
    private var hintRes = R.string.sphere_starting

    /** Shown instead of [hintRes] when set (a hint with a number in it). */
    private var hintText: String? = null
    private var sensorRegistered = false

    private lateinit var stitchPanel: FrameLayout
    private lateinit var stitchTitle: TextView
    private lateinit var stitchStatus: TextView
    private lateinit var stitchProgress: ProgressBar
    private lateinit var stitchImage: ImageView
    private lateinit var stitchActions: LinearLayout
    private var stitchPreview: Bitmap? = null
    private var stitchPreviewFile: File? = null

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
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = leave()
        })
        render()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { model.stitch.collect { renderStitch(it) } }
        }
    }

    override fun onStart() {
        super.onStart()
        if (!::camera.isInitialized) return
        // While stitching or showing the result the camera stays off: it would only cost memory and battery.
        if (model.stitch.value == StitchState.Idle) bindCamera()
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
        if (!::camera.isInitialized || model.stitch.value != StitchState.Idle) return
        registerSensor()
        // After a pause without a stop (for example a system dialog), restore the widest zoom.
        if (ready) lifecycleScope.launch { camera.applyWidestZoom() }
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
        if (::camera.isInitialized) {
            stopCamera()
            // Leaving the screen cancels stitching (AC-16); the shots stay and the user can try again.
            if (!isChangingConfigurations && model.stitch.value is StitchState.Running) model.cancelStitch()
        }
        super.onStop()
    }

    override fun onDestroy() {
        placement.close()
        stitchPreview?.recycle()
        stitchPreview = null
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
        sensorManager.unregisterListener(this)
        sensorRegistered = false
        gate.reset()
        placementWaitStarted = null
        meteringWaitStarted = null
    }

    override fun onSensorChanged(event: SensorEvent) {
        SensorManager.getRotationMatrixFromVector(matrix, event.values)
        placement.enabled = model.started && !model.complete && ready
        if (placement.enabled) placement.onPose(event.timestamp, matrix)
        hasPose = true
        val axis = PhoneOrientation.cameraAxis(matrix)
        overlay.poseMatrix = matrix
        if (!model.started) {
            overlay.aim = AimState.MOVE_TO_TARGET
            overlay.invalidate()
            if (model.settingSpot) aimAtFloor(axis)
            return
        }
        val next = nearestPending(model.targets, model.capturedTargets, axis, model.startYawDeg)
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
            gate.update(axis, PhoneOrientation.rollDeg(matrix), next, PhoneOrientation.targetDirection(next, model.startYawDeg), event.timestamp / 1_000_000)
        }
        overlay.aim = aim
        overlay.invalidate()
        if (model.capturing) {
            setHint(R.string.sphere_taking)
        } else {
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
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    /** T-25: while the next spot is being set, says how far away the floor under the centre ring is. */
    private fun aimAtFloor(axis: edu.wisc.cameramate.domain.model.Vec3) {
        val distance = WalkThrough.floorDistance(PhoneOrientation.pitchDeg(axis))
        val text = distance?.let { getString(R.string.tour_aim_distance, it) }
        if (text != hintText) {
            hintText = text
            hint.text = text ?: getString(R.string.tour_aim)
        }
        val enabled = distance != null && ready
        if (startButton.isEnabled != enabled) {
            startButton.isEnabled = enabled
            startButton.alpha = if (enabled) 1f else 0.4f
        }
    }

    /** T-25: records the floor spot under the centre ring as where the next spot of the walk-through will be. */
    private fun setSpot() {
        val tour = model.tour ?: return
        val axis = PhoneOrientation.cameraAxis(matrix)
        val distance = WalkThrough.floorDistance(PhoneOrientation.pitchDeg(axis)) ?: return
        val last = tour.spots.last()
        model.pendingSpot = WalkThrough.step(last.x, last.y, PhoneOrientation.yawDeg(axis), distance)
        model.settingSpot = false
        hintText = null
        hintRes = R.string.tour_walk_there
        render()
    }

    /** T-25: starts a walk-through with the spot just made, or keeps the current one, and sets up the next spot. */
    private fun addNextSpot() {
        val dir = model.sessionDir ?: return
        val tour = model.tour ?: Tour(TourStorage.newId(), System.currentTimeMillis(), listOf(TourSpot(dir.name, model.startYawDeg, 0.0, 0.0)))
        model.tour = tour
        lifecycleScope.launch {
            runCatching { TourStorage.save(this@SphereCaptureActivity, tour) }
            model.reset()
            model.settingSpot = true
            hintText = null
            hintRes = R.string.tour_aim
            render()
        }
    }

    /** T-25: adds the spot whose photo was just made to the walk-through, once. */
    private fun addMadeSpot() {
        val tour = model.tour ?: return
        val dir = model.sessionDir ?: return
        val at = model.pendingSpot ?: return
        if (tour.spots.any { it.folder == dir.name }) return
        val updated = tour.copy(spots = tour.spots + TourSpot(dir.name, model.startYawDeg, at.first, at.second))
        model.tour = updated
        model.pendingSpot = null
        lifecycleScope.launch {
            try {
                TourStorage.save(this@SphereCaptureActivity, updated)
                Toast.makeText(this@SphereCaptureActivity, getString(R.string.tour_spot_added, updated.spots.size), Toast.LENGTH_SHORT).show()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Toast.makeText(this@SphereCaptureActivity, R.string.tour_save_error, Toast.LENGTH_LONG).show()
            }
        }
    }

    /** T-25: lists the saved walk-throughs and opens the one picked. */
    private fun openTours() {
        lifecycleScope.launch {
            val tours = runCatching { TourStorage.list(this@SphereCaptureActivity) }.getOrDefault(emptyList())
            if (tours.isEmpty()) {
                Toast.makeText(this@SphereCaptureActivity, R.string.tour_list_empty, Toast.LENGTH_LONG).show()
                return@launch
            }
            val format = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT)
            val labels = tours.map {
                resources.getQuantityString(R.plurals.tour_list_item, it.spots.size, format.format(java.util.Date(it.createdAtMillis)), it.spots.size)
            }
            val context = this@SphereCaptureActivity
            AlertDialog.Builder(context)
                .setTitle(R.string.tour_list_title)
                .setItems(labels.toTypedArray()) { _, which -> startActivity(TourViewerActivity.intent(context, tours[which].id)) }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }

    private fun vibrateShot() {
        overlay.performHapticFeedback(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY)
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

    private fun start() {
        if (model.settingSpot) return setSpot()
        if (!ready || !hasPose || model.started) return
        placement.clear()
        val axis = PhoneOrientation.cameraAxis(matrix)
        if (abs(PhoneOrientation.pitchDeg(axis)) > MAX_START_PITCH_DEG) {
            setHint(R.string.sphere_start_level)
            return
        }
        val startYaw = PhoneOrientation.yawDeg(axis)
        startButton.isEnabled = false
        lifecycleScope.launch {
            try {
                val dir = withContext(Dispatchers.IO) { PanoramaStorage.newSession(this@SphereCaptureActivity) }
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
                gate.reset()
                overlay.targets = model.targets
                overlay.startYawDeg = model.startYawDeg
                overlay.fieldOfView = info.fieldOfView
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                model.sessionDir?.deleteRecursively()
                model.reset()
                Toast.makeText(this@SphereCaptureActivity, R.string.sphere_save_error, Toast.LENGTH_LONG).show()
            } finally {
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
                val used = exposed ?: r.also { vibrateShot() }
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

    private fun showFinished() {
        val dir = model.sessionDir ?: return
        model.finished = true
        // After Back from the result page the photo already exists: show it again instead of stitching twice.
        val made = model.made != null
        AlertDialog.Builder(this)
            .setTitle(R.string.sphere_done_title)
            .setMessage(resources.getQuantityString(R.plurals.sphere_done_message, model.shots.size, model.shots.size, dir.name))
            .setPositiveButton(if (made) R.string.sphere_show_photo else R.string.sphere_make_photo) { _, _ ->
                if (made) showResult() else beginStitch()
            }
            .setNeutralButton(R.string.sphere_share) { _, _ -> share(dir) }
            .setNegativeButton(R.string.sphere_done) { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }

    /** Stitches on the phone (AC-16). The camera and sensor are switched off meanwhile to leave memory for stitching. */
    private fun beginStitch() {
        if (!model.complete) return
        // The rotation sensor stays on (T-25): a walk-through relies on its heading carrying over from one spot to the next.
        stopCamera()
        model.startStitch()
    }

    /** Back to the result page of the photo already made from this set; the camera is off there, as while stitching. */
    private fun showResult() {
        stopCamera()
        model.reopenResult()
    }

    private fun renderStitch(state: StitchState) {
        stitchPanel.visibility = if (state == StitchState.Idle) View.GONE else View.VISIBLE
        stitchActions.removeAllViews()
        when (state) {
            StitchState.Idle -> {
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) bindCamera()
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) registerSensor()
                render()
            }
            is StitchState.Running -> {
                stitchTitle.setText(R.string.sphere_stitch_title)
                stitchStatus.text = getString(R.string.sphere_stitch_progress, (state.progress * 100).toInt())
                stitchProgress.visibility = View.VISIBLE
                stitchProgress.progress = (state.progress * 1000).toInt()
                stitchImage.visibility = View.GONE
                addStitchAction(getString(R.string.sphere_stitch_cancel), false) { cancelStitch() }
            }
            is StitchState.Done -> {
                addMadeSpot()
                stitchTitle.setText(R.string.sphere_stitch_done_title)
                stitchStatus.setText(R.string.sphere_stitch_done)
                stitchProgress.visibility = View.GONE
                stitchImage.visibility = View.VISIBLE
                showStitchPreview(state.photo)
                // T-25: a walk-through of several spots.
                val tour = model.tour
                if (tour != null && tour.spots.size >= 2) {
                    addStitchAction(getString(R.string.tour_view, tour.spots.size), true) { startActivity(TourViewerActivity.intent(this, tour.id)) }
                }
                addStitchAction(getString(R.string.tour_add_spot), tour == null || tour.spots.size < 2) { addNextSpot() }
                // T-20: look around the result inside the app.
                addStitchAction(getString(R.string.sphere_view_360), false) {
                    startActivity(PanoramaViewerActivity.intent(this, state.photo))
                }
                addStitchAction(getString(if (state.saved) R.string.sphere_saved else R.string.sphere_save_photos), false) { savePhoto(state.photo) }
                    .apply { isEnabled = !state.saved; alpha = if (state.saved) 0.5f else 1f }
                addStitchAction(getString(R.string.sphere_share_photo), false) { sharePhoto(state.photo) }
                // The Finish dialog is gone once the photo is made, so the shot set can still be shared from here.
                model.sessionDir?.let { dir -> addStitchAction(getString(R.string.sphere_share), false) { share(dir, leave = false) } }
                addStitchAction(getString(R.string.sphere_done), false) { finish() }
            }
            is StitchState.Failed -> {
                stitchTitle.setText(R.string.sphere_stitch_title)
                stitchStatus.setText(state.message)
                stitchProgress.visibility = View.GONE
                stitchImage.visibility = View.GONE
                addStitchAction(getString(R.string.sphere_try_again), true) { model.startStitch() }
                addStitchAction(getString(R.string.sphere_done), false) { finish() }
            }
        }
    }

    /** Copies a picked 360° photo into app-private storage and opens it in the viewer (T-20). */
    private fun openPhoto(uri: android.net.Uri) {
        lifecycleScope.launch {
            try {
                val photo = PanoramaStorage.openForViewing(this@SphereCaptureActivity, uri)
                startActivity(PanoramaViewerActivity.intent(this@SphereCaptureActivity, photo))
            } catch (e: CancellationException) {
                throw e
            } catch (_: NotPanoramaException) {
                Toast.makeText(this@SphereCaptureActivity, R.string.sphere_not_360, Toast.LENGTH_LONG).show()
            } catch (_: Exception) {
                Toast.makeText(this@SphereCaptureActivity, R.string.viewer_error, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun cancelStitch() {
        model.cancelStitch()
        showFinished()
    }

    private fun showStitchPreview(photo: File) {
        if (stitchPreviewFile == photo && stitchPreview != null) return
        stitchPreviewFile = photo
        lifecycleScope.launch {
            try {
                val bitmap = PanoramaStitching.preview(photo)
                stitchPreview?.recycle()
                stitchPreview = bitmap
                stitchImage.setImageBitmap(bitmap)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                stitchImage.visibility = View.GONE
            }
        }
    }

    private fun savePhoto(photo: File) {
        lifecycleScope.launch {
            try {
                PanoramaStitching.saveToPhotos(this@SphereCaptureActivity, photo)
                model.markSaved()
                Toast.makeText(this@SphereCaptureActivity, R.string.sphere_saved, Toast.LENGTH_SHORT).show()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Toast.makeText(this@SphereCaptureActivity, R.string.sphere_save_failed, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun sharePhoto(photo: File) {
        try {
            val uri = FileProvider.getUriForFile(this, "$packageName.files", photo)
            val send = Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(send, getString(R.string.sphere_share_photo_chooser)))
        } catch (_: Exception) {
            Toast.makeText(this, R.string.sphere_share_error, Toast.LENGTH_LONG).show()
        }
    }

    /**
     * Hands the ZIP to the system share sheet only when the user asks; nothing is uploaded automatically.
     * From the Finish dialog the screen closes afterwards; from the stitched result ([leave] false) it stays open.
     */
    private fun share(dir: File, leave: Boolean = true) {
        lifecycleScope.launch {
            try {
                val zip = PanoramaStorage.zip(dir)
                val uri = FileProvider.getUriForFile(this@SphereCaptureActivity, "$packageName.files", zip)
                val send = Intent(Intent.ACTION_SEND).setType("application/zip").putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                startActivity(Intent.createChooser(send, getString(R.string.sphere_share_chooser)))
                if (leave) finish()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Toast.makeText(this@SphereCaptureActivity, R.string.sphere_share_error, Toast.LENGTH_LONG).show()
                if (leave) showFinished()
            }
        }
    }

    private fun leave() {
        when (model.stitch.value) {
            is StitchState.Running, is StitchState.Failed -> return cancelStitch()
            // Back goes one step: from the result to the dialog with the shots (Share ZIP, Done).
            is StitchState.Done -> {
                model.closeResult()
                return showFinished()
            }
            StitchState.Idle -> Unit
        }
        when {
            !model.started || model.finished -> finish()
            model.complete -> showFinished()
            model.shots.isEmpty() -> {
                model.sessionDir?.deleteRecursively()
                model.reset()
                finish()
            }
            else -> AlertDialog.Builder(this)
                .setTitle(R.string.sphere_leave_title)
                .setMessage(resources.getQuantityString(R.plurals.sphere_leave_message, model.targets.size, model.shots.size, model.targets.size))
                .setPositiveButton(R.string.sphere_keep_shooting, null)
                .setNegativeButton(R.string.sphere_discard) { _, _ ->
                    if (model.capturing) return@setNegativeButton
                    model.sessionDir?.deleteRecursively()
                    model.reset()
                    finish()
                }
                .setNeutralButton(R.string.sphere_keep_leave) { _, _ ->
                    model.finished = true
                    finish()
                }
                .show()
        }
    }

    private fun setHint(res: Int) {
        if (hintRes == res && hintText == null) return
        hintRes = res
        hintText = null
        hint.setText(res)
    }

    private fun render() {
        val started = model.started
        overlay.targets = model.targets
        overlay.captured = model.capturedTargets
        overlay.startYawDeg = model.startYawDeg
        model.cameraInfo?.let { overlay.fieldOfView = it.fieldOfView }
        overlay.invalidate()
        count.text = if (started) getString(R.string.sphere_count, model.shots.size, model.targets.size) else ""
        if (sensor == null) hintRes = R.string.sphere_no_sensor else if (model.complete) hintRes = R.string.sphere_done_hint
        val text = hintText
        if (text != null) hint.text = text else hint.setText(hintRes)
        startButton.visibility = if (started) android.view.View.GONE else android.view.View.VISIBLE
        startButton.setText(if (model.settingSpot) R.string.tour_set_spot else R.string.sphere_start)
        startButton.isEnabled = ready && sensor != null && (!model.settingSpot || hintText != null)
        // While a walk-through is being made, the next spot comes first; opening photos waits.
        openButton.visibility = if (started || model.tour != null) android.view.View.GONE else android.view.View.VISIBLE
        toursButton.visibility = openButton.visibility
        undoButton.visibility = if (started) android.view.View.VISIBLE else android.view.View.GONE
        undoButton.isEnabled = model.shots.isNotEmpty() && !model.capturing
        finishButton.visibility = if (started) android.view.View.VISIBLE else android.view.View.GONE
        finishButton.isEnabled = model.complete && !model.capturing
        // The custom backgrounds have no disabled state, so dim disabled buttons explicitly.
        listOf(startButton, openButton, toursButton, undoButton, finishButton).forEach { it.alpha = if (it.isEnabled) 1f else 0.4f }
    }

    private fun buildLayout(): FrameLayout {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        preview = PreviewView(this).apply { scaleType = PreviewView.ScaleType.FIT_CENTER }
        root.addView(preview, FrameLayout.LayoutParams(-1, -1))
        overlay = SphereGuideOverlay(this)
        root.addView(overlay, FrameLayout.LayoutParams(-1, -1))

        val top = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.argb(150, 0, 0, 0))
            setPadding(dp(8), 0, dp(16), 0)
        }
        top.addView(button("‹", false) { leave() }.apply { contentDescription = getString(R.string.sphere_back) }, LinearLayout.LayoutParams(dp(48), dp(48)))
        top.addView(text(16).apply { setText(R.string.sphere_title); setTypeface(typeface, Typeface.BOLD) }, LinearLayout.LayoutParams(0, -2, 1f))
        count = text(16)
        top.addView(count, LinearLayout.LayoutParams(-2, -2))
        root.addView(top, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))

        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.argb(150, 0, 0, 0))
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        hint = text(15).apply { gravity = Gravity.CENTER; minLines = 2 }
        bottom.addView(hint, LinearLayout.LayoutParams(-1, -2))
        // Spacing goes in the row's padding: with centred gravity a child's top margin is applied twice and clips the buttons.
        val actions = LinearLayout(this).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            isBaselineAligned = false
            setPadding(0, dp(10), 0, 0)
        }
        undoButton = button(getString(R.string.sphere_undo), false) { undo() }
        startButton = button(getString(R.string.sphere_start), true) { start() }
        finishButton = button(getString(R.string.sphere_finish), true) { showFinished() }
        openButton = button(getString(R.string.sphere_open_photo), false) {
            if (!picking) {
                picking = true
                pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
        }.apply { contentDescription = getString(R.string.sphere_open_photo_description) }
        toursButton = button(getString(R.string.tour_open), false) { openTours() }.apply { contentDescription = getString(R.string.tour_open_description) }
        listOf(openButton, toursButton, undoButton, startButton, finishButton).forEach {
            actions.addView(it, LinearLayout.LayoutParams(0, dp(50), 1f).apply { setMargins(dp(4), 0, dp(4), 0) })
        }
        bottom.addView(actions, LinearLayout.LayoutParams(-1, -2))
        root.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

        root.addView(buildStitchPanel(), FrameLayout.LayoutParams(-1, -1))

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            top.setPadding(dp(8) + safe.left, safe.top, dp(16) + safe.right, 0)
            bottom.setPadding(dp(16) + safe.left, dp(12), dp(16) + safe.right, dp(12) + safe.bottom)
            stitchPanel.setPadding(dp(20) + safe.left, dp(20) + safe.top, dp(20) + safe.right, dp(20) + safe.bottom)
            insets
        }
        return root
    }

    /** Full-screen page for stitching progress and the finished photo; it covers (and blocks) the capture screen. */
    private fun buildStitchPanel(): FrameLayout {
        stitchPanel = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            isClickable = true
            visibility = View.GONE
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        stitchTitle = text(20).apply { setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER }
        column.addView(stitchTitle, LinearLayout.LayoutParams(-1, -2))
        stitchImage = ImageView(this).apply {
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = getString(R.string.sphere_stitch_preview_description)
        }
        column.addView(stitchImage, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(20) })
        stitchStatus = text(15).apply { gravity = Gravity.CENTER }
        column.addView(stitchStatus, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
        stitchProgress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 1000 }
        column.addView(stitchProgress, LinearLayout.LayoutParams(-1, dp(12)).apply { topMargin = dp(16) })
        stitchActions = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        column.addView(stitchActions, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(24) })
        stitchPanel.addView(column, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        return stitchPanel
    }

    private fun addStitchAction(label: String, primary: Boolean, click: () -> Unit): Button =
        button(label, primary, click).also { stitchActions.addView(it, LinearLayout.LayoutParams(-1, dp(50)).apply { topMargin = dp(8) }) }

    private fun text(size: Int) = TextView(this).apply {
        textSize = size.toFloat()
        setTextColor(Color.WHITE)
    }

    private fun button(label: String, primary: Boolean, click: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setTextColor(if (primary) Color.BLACK else Color.WHITE)
        background = GradientDrawable().apply {
            cornerRadius = dp(14).toFloat()
            setColor(if (primary) Color.WHITE else CameraPalette.control)
        }
        setOnClickListener { click() }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
