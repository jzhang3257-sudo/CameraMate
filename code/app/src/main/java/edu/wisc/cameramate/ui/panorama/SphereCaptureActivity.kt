/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.ui.panorama

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.viewModels
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import edu.wisc.cameramate.R
import edu.wisc.cameramate.camera.PanoramaCamera
import edu.wisc.cameramate.data.local.PanoramaCameraInfo
import edu.wisc.cameramate.data.local.PanoramaStorage
import edu.wisc.cameramate.domain.logic.AimState
import edu.wisc.cameramate.domain.logic.CaptureGate
import edu.wisc.cameramate.domain.logic.PhoneOrientation
import edu.wisc.cameramate.domain.logic.SpherePlanner
import edu.wisc.cameramate.domain.logic.nearestPending
import edu.wisc.cameramate.domain.model.ShotPose
import edu.wisc.cameramate.domain.model.SphereShot
import edu.wisc.cameramate.domain.model.SphereTarget
import edu.wisc.cameramate.ui.viewmodel.SphereCaptureViewModel
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MAX_START_PITCH_DEG = 25.0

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
    private lateinit var undoButton: Button
    private lateinit var finishButton: Button
    private lateinit var sensorManager: SensorManager
    private var sensor: Sensor? = null

    private val gate = CaptureGate()
    private val matrix = FloatArray(9)
    private var hasPose = false
    private var ready = false
    private var binding: Job? = null
    private var hintRes = R.string.sphere_starting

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
    }

    override fun onStart() {
        super.onStart()
        if (!::camera.isInitialized) return
        binding = lifecycleScope.launch {
            try {
                camera.bind(this@SphereCaptureActivity, preview)
                if (model.started) camera.lockExposureAndWhiteBalance()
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
        sensor?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
        // After a pause without a stop (for example a system dialog), restore the widest zoom and the locks.
        if (ready) {
            lifecycleScope.launch {
                camera.applyWidestZoom()
                if (model.started) camera.lockExposureAndWhiteBalance()
            }
        }
    }

    override fun onPause() {
        if (::camera.isInitialized) {
            sensorManager.unregisterListener(this)
            gate.reset()
            // Release before the main camera screen can bind again, so the locks never leak into it.
            camera.releaseControls()
        }
        super.onPause()
    }

    override fun onStop() {
        if (::camera.isInitialized) {
            binding?.cancel()
            ready = false
            camera.close()
        }
        super.onStop()
    }

    override fun onSensorChanged(event: SensorEvent) {
        SensorManager.getRotationMatrixFromVector(matrix, event.values)
        hasPose = true
        val axis = PhoneOrientation.cameraAxis(matrix)
        overlay.poseMatrix = matrix
        if (!model.started) {
            overlay.aim = AimState.MOVE_TO_TARGET
            overlay.invalidate()
            return
        }
        val next = nearestPending(model.targets, model.capturedTargets, axis, model.startYawDeg)
        overlay.next = next
        overlay.captured = model.capturedTargets
        if (next == null) {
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
            setHint(hintFor(aim, next))
            if (aim == AimState.CAPTURE && ready) capture(next, matrix.copyOf())
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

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
        if (!ready || !hasPose || model.started) return
        val axis = PhoneOrientation.cameraAxis(matrix)
        if (abs(PhoneOrientation.pitchDeg(axis)) > MAX_START_PITCH_DEG) {
            setHint(R.string.sphere_start_level)
            return
        }
        val startYaw = PhoneOrientation.yawDeg(axis)
        startButton.isEnabled = false
        lifecycleScope.launch {
            try {
                val locked = camera.lockExposureAndWhiteBalance()
                val dir = withContext(Dispatchers.IO) { PanoramaStorage.newSession(this@SphereCaptureActivity) }
                val info = PanoramaCameraInfo(
                    camera.fieldOfView, camera.fieldOfViewMeasured, camera.zoomRatio, camera.exposureLocked, camera.whiteBalanceLocked, startYaw
                )
                model.start(dir, info)
                PanoramaStorage.writeManifest(dir, info, model.targets, model.shots)
                gate.reset()
                overlay.targets = model.targets
                overlay.startYawDeg = model.startYawDeg
                overlay.fieldOfView = info.fieldOfView
                if (!locked) Toast.makeText(this@SphereCaptureActivity, R.string.sphere_lock_unavailable, Toast.LENGTH_LONG).show()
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
        overlay.performHapticFeedback(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY)
        val axis = PhoneOrientation.cameraAxis(r)
        val pose = ShotPose(
            yawDeg = SpherePlanner.normalizeYaw(PhoneOrientation.yawDeg(axis) - model.startYawDeg),
            pitchDeg = PhoneOrientation.pitchDeg(axis),
            rollDeg = PhoneOrientation.rollDeg(r),
            rotationMatrix = r.toList()
        )
        val file = File(dir, PanoramaStorage.shotFileName(target))
        render()
        lifecycleScope.launch {
            try {
                camera.takePhoto(file, preview)
                model.add(SphereShot(target, file.name, pose, System.currentTimeMillis()))
                PanoramaStorage.writeManifest(dir, info, model.targets, model.shots)
                if (model.complete) overlay.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            } catch (e: CancellationException) {
                file.delete()
                throw e
            } catch (_: Exception) {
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
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { File(dir, shot.fileName).delete() }
            runCatching { PanoramaStorage.writeManifest(dir, info, model.targets, model.shots) }
            render()
        }
    }

    private fun showFinished() {
        val dir = model.sessionDir ?: return
        model.finished = true
        AlertDialog.Builder(this)
            .setTitle(R.string.sphere_done_title)
            .setMessage(resources.getQuantityString(R.plurals.sphere_done_message, model.shots.size, model.shots.size, dir.name))
            .setPositiveButton(R.string.sphere_done) { _, _ -> finish() }
            .setNeutralButton(R.string.sphere_share) { _, _ -> share(dir) }
            .setOnCancelListener { finish() }
            .show()
    }

    /** Hands the ZIP to the system share sheet only when the user asks; nothing is uploaded automatically. */
    private fun share(dir: File) {
        lifecycleScope.launch {
            try {
                val zip = PanoramaStorage.zip(dir)
                val uri = FileProvider.getUriForFile(this@SphereCaptureActivity, "$packageName.files", zip)
                val send = Intent(Intent.ACTION_SEND).setType("application/zip").putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                startActivity(Intent.createChooser(send, getString(R.string.sphere_share_chooser)))
                finish()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Toast.makeText(this@SphereCaptureActivity, R.string.sphere_share_error, Toast.LENGTH_LONG).show()
                showFinished()
            }
        }
    }

    private fun leave() {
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
        if (hintRes == res) return
        hintRes = res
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
        hint.setText(hintRes)
        startButton.visibility = if (started) android.view.View.GONE else android.view.View.VISIBLE
        startButton.isEnabled = ready && sensor != null
        undoButton.visibility = if (started) android.view.View.VISIBLE else android.view.View.GONE
        undoButton.isEnabled = model.shots.isNotEmpty() && !model.capturing
        finishButton.visibility = if (started) android.view.View.VISIBLE else android.view.View.GONE
        finishButton.isEnabled = model.complete && !model.capturing
        // The custom backgrounds have no disabled state, so dim disabled buttons explicitly.
        listOf(startButton, undoButton, finishButton).forEach { it.alpha = if (it.isEnabled) 1f else 0.4f }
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
        listOf(undoButton, startButton, finishButton).forEach {
            actions.addView(it, LinearLayout.LayoutParams(0, dp(50), 1f).apply { setMargins(dp(4), 0, dp(4), 0) })
        }
        bottom.addView(actions, LinearLayout.LayoutParams(-1, -2))
        root.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            top.setPadding(dp(8) + safe.left, safe.top, dp(16) + safe.right, 0)
            bottom.setPadding(dp(16) + safe.left, dp(12), dp(16) + safe.right, dp(12) + safe.bottom)
            insets
        }
        return root
    }

    private fun text(size: Int) = TextView(this).apply {
        textSize = size.toFloat()
        setTextColor(Color.WHITE)
    }

    private fun button(label: String, primary: Boolean, click: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setTextColor(Color.WHITE)
        background = GradientDrawable().apply {
            cornerRadius = dp(14).toFloat()
            setColor(if (primary) Color.rgb(8, 127, 117) else Color.rgb(52, 70, 77))
        }
        setOnClickListener { click() }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
