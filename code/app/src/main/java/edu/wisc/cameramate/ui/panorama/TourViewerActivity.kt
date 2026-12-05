/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.ui.panorama

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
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
import edu.wisc.cameramate.data.local.TourStorage
import edu.wisc.cameramate.domain.logic.PhoneOrientation
import edu.wisc.cameramate.domain.logic.SpherePlanner
import edu.wisc.cameramate.domain.logic.SphereViewState
import edu.wisc.cameramate.domain.logic.Tour
import edu.wisc.cameramate.domain.logic.TourMarker
import edu.wisc.cameramate.domain.logic.WalkThrough
import kotlin.math.hypot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Walks through a saved walk-through (T-32, AC-19): the current spot is shown as in the 360° viewer, with a marker on
 * the floor towards every other spot. Tapping a marker turns towards it, then closes in on the current photo while the
 * next spot's photo fades in, facing the same way in the room.
 */
class TourViewerActivity : ComponentActivity() {
    private val state = SphereViewState()
    private val nextState = SphereViewState()
    private val renderer = SphereRenderer(state, nextState)
    private lateinit var surface: GLSurfaceView
    private lateinit var markersView: MarkersView
    private lateinit var title: TextView
    private lateinit var hint: TextView
    private var tour: Tour? = null
    private var current = 0
    private var photo: Bitmap? = null
    private var walking = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getStringExtra(EXTRA_TOUR)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        setContentView(buildLayout())
        lifecycleScope.launch {
            try {
                val saved = TourStorage.load(this@TourViewerActivity, checkNotNull(id))
                // Spots whose 360° photo is still being made (or failed) are left out until it exists.
                val loaded = withContext(Dispatchers.IO) {
                    saved.copy(spots = saved.spots.filter { TourStorage.photo(this@TourViewerActivity, it) != null })
                }
                check(loaded.spots.isNotEmpty())
                tour = loaded
                val bitmap = withContext(Dispatchers.IO) { decode(0, loaded) }
                photo = bitmap
                renderer.photo = bitmap
                current = 0
                showSpot()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                Toast.makeText(this@TourViewerActivity, R.string.tour_error, Toast.LENGTH_LONG).show()
                finish()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        surface.onResume()
    }

    override fun onPause() {
        surface.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        renderer.photo = null
        renderer.next = null
        photo?.recycle()
        photo = null
        super.onDestroy()
    }

    private fun showSpot() {
        val t = tour ?: return
        title.text = getString(R.string.tour_spot, current + 1, t.spots.size)
        markersView.markers = WalkThrough.markers(t, current)
        hint.setText(if (markersView.markers.isEmpty()) R.string.tour_no_markers else R.string.tour_hint)
        markersView.invalidate()
        surface.requestRender()
    }

    /** Turns to [marker], then steps to its spot with a zoom and a cross-fade. */
    private fun walk(marker: TourMarker) {
        val t = tour ?: return
        if (walking) return
        walking = true
        markersView.markers = emptyList()
        markersView.invalidate()
        lifecycleScope.launch {
            val next = try {
                withContext(Dispatchers.IO) { decode(marker.to, t) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                Toast.makeText(this@TourViewerActivity, R.string.tour_spot_error, Toast.LENGTH_LONG).show()
                walking = false
                showSpot()
                return@launch
            }
            val from = t.spots[marker.from]
            val to = t.spots[marker.to]
            val (yaw0, pitch0, fov0) = synchronized(state) { Triple(state.yawDeg, state.pitchDeg, state.fovDeg) }
            // Turn the short way round.
            val turn = SpherePlanner.normalizeYaw(marker.yawDeg - yaw0)
            val arriveYaw = WalkThrough.continueHeading(from, to, marker.yawDeg)
            renderer.next = next
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = WALK_MILLIS
                interpolator = AccelerateDecelerateInterpolator()
                addUpdateListener {
                    val f = it.animatedValue as Float
                    val turned = (f / TURN_SHARE).coerceAtMost(1f).toDouble()
                    val moved = ((f - TURN_SHARE) / (1 - TURN_SHARE)).coerceIn(0f, 1f).toDouble()
                    synchronized(state) {
                        state.look(yaw0 + turn * turned, pitch0 * (1 - turned), fov0 + (CLOSE_FOV - fov0) * moved)
                    }
                    synchronized(nextState) {
                        nextState.look(arriveYaw, 0.0, ARRIVE_FOV + (SphereViewState.DEFAULT_FOV - ARRIVE_FOV) * moved)
                    }
                    renderer.nextAlpha = moved.toFloat()
                    surface.requestRender()
                }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) {
                        synchronized(state) { state.look(arriveYaw, 0.0, SphereViewState.DEFAULT_FOV) }
                        renderer.promoteNext()
                        surface.requestRender()
                        // The old photo is left to the garbage collector: the renderer lets go of it on its next frame.
                        photo = next
                        current = marker.to
                        walking = false
                        showSpot()
                    }
                })
                start()
            }
        }
    }

    /** Decodes the photo of spot [index], at most 4096 pixels wide. */
    private fun decode(index: Int, t: Tour): Bitmap {
        val file = checkNotNull(TourStorage.photo(this, t.spots[index])) { "Missing photo." }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        var sample = 1
        while (bounds.outWidth / sample > MAX_WIDTH) sample *= 2
        return BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: error("Could not read the 360° photo.")
    }

    /** Draws the floor markers where the current view shows them; [hit] finds the one under a tap. */
    private inner class MarkersView(context: Context) : View(context) {
        var markers: List<TourMarker> = emptyList()
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(110, 255, 255, 255) }
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = dp(3).toFloat()
        }
        private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            textSize = dp(14).toFloat()
            typeface = Typeface.DEFAULT_BOLD
            setShadowLayer(dp(2).toFloat(), 0f, 0f, Color.BLACK)
        }

        /** Screen position and radius of each marker in view. */
        private fun placed(): List<Triple<TourMarker, Pair<Float, Float>, Float>> {
            if (width == 0 || height == 0) return emptyList()
            val mvp = synchronized(state) { state.mvp(width.toFloat() / height) }
            return markers.mapNotNull { m ->
                val ndc = SphereViewState.project(mvp, PhoneOrientation.direction(m.yawDeg, m.pitchDeg)) ?: return@mapNotNull null
                if (kotlin.math.abs(ndc.first) > 1.2 || kotlin.math.abs(ndc.second) > 1.2) return@mapNotNull null
                val x = ((ndc.first + 1) / 2 * width).toFloat()
                val y = ((1 - ndc.second) / 2 * height).toFloat()
                // Nearer spots get bigger markers, as a spot on the floor would.
                val radius = dp(30) * (2.0 / m.distance).coerceIn(0.6, 1.4).toFloat()
                Triple(m, x to y, radius)
            }
        }

        private val oval = RectF()

        override fun onDraw(canvas: Canvas) {
            for ((m, at, radius) in placed()) {
                // A circle lying on the floor looks flattened the more shallowly it is seen.
                val flat = radius * kotlin.math.sin(Math.toRadians(-m.pitchDeg)).toFloat().coerceIn(0.35f, 1f)
                oval.set(at.first - radius, at.second - flat, at.first + radius, at.second + flat)
                canvas.drawOval(oval, fill)
                canvas.drawOval(oval, ring)
                canvas.drawText(getString(R.string.tour_marker, m.to + 1, m.distance), at.first, at.second - flat - dp(8), label)
            }
        }

        fun hit(x: Float, y: Float): TourMarker? = placed()
            .filter { (_, at, radius) -> hypot(at.first - x, at.second - y) <= radius + dp(16) }
            .minByOrNull { (_, at, _) -> hypot(at.first - x, at.second - y) }?.first
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildLayout(): FrameLayout {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        surface = GLSurfaceView(this).apply {
            setEGLContextClientVersion(2)
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
            contentDescription = getString(R.string.tour_description)
        }
        markersView = MarkersView(this)
        val dragListener = object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
                if (walking) return true
                synchronized(state) { state.drag(-distanceX, -distanceY, surface.height) }
                refresh()
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (walking) return true
                synchronized(state) { state.reset() }
                refresh()
                return true
            }

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (!walking) markersView.hit(e.x, e.y)?.let { walk(it) }
                return surface.performClick()
            }
        }
        val drag = GestureDetector(this, dragListener)
        val pinchListener = object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                if (walking) return true
                synchronized(state) { state.zoom(detector.scaleFactor) }
                refresh()
                return true
            }
        }
        val pinch = ScaleGestureDetector(this, pinchListener)
        surface.setOnTouchListener { _, event ->
            pinch.onTouchEvent(event)
            if (!pinch.isInProgress) drag.onTouchEvent(event)
            true
        }
        root.addView(surface, FrameLayout.LayoutParams(-1, -1))
        root.addView(markersView, FrameLayout.LayoutParams(-1, -1))

        val top = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.argb(140, 0, 0, 0))
        }
        top.addView(button("‹") { finish() }.apply { contentDescription = getString(R.string.viewer_back) }, LinearLayout.LayoutParams(dp(48), dp(48)))
        title = TextView(this).apply {
            setText(R.string.tour_title)
            textSize = 16f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(8), 0, 0, 0)
        }
        top.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(top, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))

        hint = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setBackgroundColor(Color.argb(140, 0, 0, 0))
        }
        root.addView(hint, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            top.setPadding(dp(8) + safe.left, safe.top, dp(16) + safe.right, 0)
            hint.setPadding(dp(16) + safe.left, dp(12), dp(16) + safe.right, dp(12) + safe.bottom)
            insets
        }
        return root
    }

    private fun refresh() {
        surface.requestRender()
        markersView.invalidate()
    }

    private fun button(label: String, click: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setTextColor(Color.WHITE)
        background = GradientDrawable().apply {
            cornerRadius = dp(14).toFloat()
            setColor(Color.rgb(52, 70, 77))
        }
        setOnClickListener { click() }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val EXTRA_TOUR = "tour"
        private const val MAX_WIDTH = 4096
        private const val WALK_MILLIS = 1300L

        /** Share of the step spent turning towards the marker before moving. */
        private const val TURN_SHARE = 0.35f

        /** How far the old spot is zoomed in, and from how wide the new one settles, while stepping. */
        private const val CLOSE_FOV = 40.0
        private const val ARRIVE_FOV = 100.0

        fun intent(context: Context, tourId: String): Intent = Intent(context, TourViewerActivity::class.java).putExtra(EXTRA_TOUR, tourId)
    }
}
