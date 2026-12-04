/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.ui.panorama

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import edu.wisc.cameramate.R
import edu.wisc.cameramate.data.local.PanoramaStorage
import edu.wisc.cameramate.domain.logic.SphereViewState
import edu.wisc.cameramate.ui.CameraPalette
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Full-screen 360° viewer for a stitched photo (T-20, AC-17): drag to look around, pinch to zoom, double-tap to reset,
 * or switch to motion mode and turn the phone. Only photos inside the app's panorama folder are opened.
 */
class PanoramaViewerActivity : ComponentActivity(), SensorEventListener {
    private val state = SphereViewState()
    private val renderer = SphereRenderer(state)
    private lateinit var surface: GLSurfaceView
    private lateinit var modeButton: Button
    private lateinit var hint: TextView
    private lateinit var sensorManager: SensorManager
    private var sensor: Sensor? = null
    private var photo: Bitmap? = null
    private val matrix = FloatArray(9)
    private var wantsMotion = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val file = intent.getStringExtra(EXTRA_PHOTO)?.let(::File)
        if (file == null || !isPanoramaFile(file)) {
            Toast.makeText(this, R.string.viewer_error, Toast.LENGTH_LONG).show()
            finish()
            return
        }
        sensorManager = getSystemService(SensorManager::class.java)
        sensor = sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) ?: sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        setContentView(buildLayout())
        render()
        lifecycleScope.launch {
            try {
                val bitmap = withContext(Dispatchers.IO) { decode(file) }
                photo = bitmap
                renderer.photo = bitmap
                surface.requestRender()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                Toast.makeText(this@PanoramaViewerActivity, R.string.viewer_error, Toast.LENGTH_LONG).show()
                finish()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (!::surface.isInitialized) return
        surface.onResume()
        if (wantsMotion) registerSensor()
    }

    override fun onPause() {
        if (::surface.isInitialized) {
            sensorManager.unregisterListener(this)
            surface.onPause()
        }
        super.onPause()
    }

    override fun onDestroy() {
        renderer.photo = null
        photo?.recycle()
        photo = null
        super.onDestroy()
    }

    override fun onSensorChanged(event: SensorEvent) {
        SensorManager.getRotationMatrixFromVector(matrix, event.values)
        synchronized(state) {
            if (wantsMotion && !state.motion) state.startMotion(matrix) else state.updateMotion(matrix)
        }
        surface.requestRender()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun registerSensor() {
        sensor?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
    }

    private fun toggleMotion() {
        wantsMotion = !wantsMotion
        if (wantsMotion) {
            // The view switches on the first sensor sample, so it continues from where it is.
            registerSensor()
        } else {
            sensorManager.unregisterListener(this)
            synchronized(state) { state.stopMotion() }
            surface.requestRender()
        }
        render()
    }

    private fun render() {
        modeButton.visibility = if (sensor == null) View.GONE else View.VISIBLE
        modeButton.setText(if (wantsMotion) R.string.viewer_touch else R.string.viewer_motion)
        hint.setText(if (wantsMotion) R.string.viewer_motion_hint else R.string.viewer_hint)
    }

    /** Only the stitched photos this app wrote, never an arbitrary path from an intent. */
    private fun isPanoramaFile(file: File): Boolean {
        val root = PanoramaStorage.root(this).canonicalFile
        val target = file.canonicalFile
        return target.isFile && target.path.startsWith(root.path + File.separator)
    }

    /** Decodes the photo at most 4096 pixels wide. */
    private fun decode(file: File): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        var sample = 1
        while (bounds.outWidth / sample > MAX_WIDTH) sample *= 2
        return BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: error("Could not read the 360° photo.")
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildLayout(): FrameLayout {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        surface = GLSurfaceView(this).apply {
            setEGLContextClientVersion(2)
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
            contentDescription = getString(R.string.viewer_description)
        }
        val drag = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
                synchronized(state) { state.drag(-distanceX, -distanceY, surface.height) }
                surface.requestRender()
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                synchronized(state) { state.reset() }
                surface.requestRender()
                return true
            }

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean = surface.performClick()
        })
        val pinch = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                synchronized(state) { state.zoom(detector.scaleFactor) }
                surface.requestRender()
                return true
            }
        })
        // Gestures are handled by the detectors; a tap still goes through performClick for accessibility services.
        surface.setOnTouchListener { _, event ->
            pinch.onTouchEvent(event)
            if (!pinch.isInProgress) drag.onTouchEvent(event)
            true
        }
        root.addView(surface, FrameLayout.LayoutParams(-1, -1))

        val top = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.argb(140, 0, 0, 0))
        }
        top.addView(button("‹", false) { finish() }.apply { contentDescription = getString(R.string.viewer_back) }, LinearLayout.LayoutParams(dp(48), dp(48)))
        top.addView(TextView(this).apply {
            setText(R.string.viewer_title)
            textSize = 16f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(8), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(top, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))

        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.argb(140, 0, 0, 0))
        }
        hint = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        bottom.addView(hint, LinearLayout.LayoutParams(-1, -2))
        modeButton = button("", true) { toggleMotion() }
        bottom.addView(modeButton, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(10) })
        root.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            top.setPadding(dp(8) + safe.left, safe.top, dp(16) + safe.right, 0)
            bottom.setPadding(dp(16) + safe.left, dp(12), dp(16) + safe.right, dp(12) + safe.bottom)
            insets
        }
        return root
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

    companion object {
        private const val EXTRA_PHOTO = "photo"
        private const val MAX_WIDTH = 4096

        fun intent(context: Context, photo: File): Intent =
            Intent(context, PanoramaViewerActivity::class.java).putExtra(EXTRA_PHOTO, photo.absolutePath)
    }
}
