/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate.ui.camera

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import edu.wisc.cameramate.R
import edu.wisc.cameramate.domain.logic.CentredHold
import edu.wisc.cameramate.domain.logic.ComposeGuide
import edu.wisc.cameramate.domain.logic.TargetGuide
import edu.wisc.cameramate.domain.logic.TargetTracking
import edu.wisc.cameramate.domain.model.FocusPoint
import edu.wisc.cameramate.domain.model.NormalizedBox
import edu.wisc.cameramate.ui.CameraPalette

/** Composition grid and short-lived focus feedback; never intercepts camera gestures. */
class ViewfinderOverlay(context: Context) : View(context) {
    var grid = false
        set(value) {
            field = value
            invalidate()
        }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    var levelEnabled = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }
    var horizonDegrees: Float? = null
        set(value) {
            if (field == value) return
            field = value
            if (levelEnabled && isShown) invalidate()
        }
    private val levelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 2f
        setShadowLayer(2f, 0f, 0f, Color.BLACK)
    }

    private fun drawLevel(canvas: Canvas, degrees: Float) {
        val density = resources.displayMetrics.density
        val levelError = kotlin.math.abs(degrees - 90f * kotlin.math.round(degrees / 90f))
        levelPaint.color = if (levelError <= 2f) CameraPalette.accent else Color.WHITE
        canvas.save()
        canvas.translate(width / 2f, height / 2f)
        canvas.scale(density, density)
        canvas.drawCircle(0f, 0f, 24f, levelPaint)
        canvas.drawLine(-5f, 0f, 5f, 0f, levelPaint)
        canvas.drawLine(0f, -5f, 0f, 5f, levelPaint)
        canvas.rotate(degrees)
        canvas.drawLine(-34f, 0f, -20f, 0f, levelPaint)
        canvas.drawLine(20f, 0f, 34f, 0f, levelPaint)
        canvas.restore()
    }
    private val guide = ComposeGuideDrawer(this)

    /** True while a live score is running: the guide shows its scanning dots and asks the user to hold still. */
    var analyzing = false
        set(value) {
            if (field == value) return
            field = value
            if (value) guide.startScan() else guide.endScan()
            invalidate()
        }

    /** Text in the guide's pill while scanning (T-35). */
    var analyzingLabel = ""

    /** Called once per Better frame box when the user has turned the cross onto its ring (T-35). */
    var onAligned: ((NormalizedBox) -> Unit)? = null
    private var alignedTarget: NormalizedBox? = null

    /** The box grows to fill the view while the camera zooms in, then the frame glows with [message] (T-35). */
    fun playZoomIn(box: NormalizedBox, message: String) {
        guide.zoomIn(box, message)
        invalidate()
        // T-36: a tick when the zoom lands on the box and the frame lights up.
        removeCallbacks(zoomLanded)
        postDelayed(zoomLanded, ComposeGuideDrawer.ZOOM_MS)
    }

    /** Keeps the guide's pill off [area], the film chip in view pixels, or null when no chip is shown (T-34). */
    fun keepGuideClear(area: ComposeGuide.Area?) {
        if (guide.keepClear == area) return
        guide.keepClear = area
        invalidate()
    }

    /** The frame glows and the pill shows [message], e.g. "take the shot" (T-35). */
    fun showDone(message: String) {
        guide.done(message)
        invalidate()
    }
    private var target: NormalizedBox? = null
    private var targetLabel = ""
    private var point: FocusPoint? = null
    private var title = ""
    private val clearMarker = Runnable {
        point = null
        invalidate()
    }

    fun showFocus(value: FocusPoint?, label: String, durationMillis: Long = 3000) {
        removeCallbacks(clearMarker)
        point = value
        title = label
        invalidate()
        if (value != null) postDelayed(clearMarker, durationMillis)
    }

    /* Generated with the assistance of Anthropic Claude */
    /**
     * Dashed "better frame" suggested by the on-device score; null hides it. A new score's box (a different
     * instance) starts where the model put it; [centredLabel] replaces [label] once the user has turned it to the centre.
     */
    fun showTarget(value: NormalizedBox?, label: String, centredLabel: String = label) {
        if (value === target && label == targetLabel && centredLabel == targetCentredLabel) return
        if (value !== target) {
            shiftX = 0.0
            shiftY = 0.0
            approach = null
            // T-36: a light tap and a short pulse say a new Better frame box has appeared.
            if (value != null) {
                performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                guide.boxAppeared()
            }
        }
        if (value !== target) centredHold.reset(value == null || TargetTracking.centred(value))
        target = value
        targetLabel = label
        targetCentredLabel = centredLabel
        describeTarget()
        invalidate()
    }

    /* Generated with the assistance of Anthropic Claude */
    /** T-38: called once when the user has turned the Better frame box to the centre and held it there. */
    var onTargetCentred: (() -> Unit)? = null
    private val centredHold = CentredHold()

    /** Moves the box with the scene as the phone turns (T-27); see [TargetTracking.shift] for the directions. */
    fun turnBy(yawDeg: Double, pitchDeg: Double, horizontalFovDeg: Double, verticalFovDeg: Double) {
        if (target == null) return
        val (dx, dy) = TargetTracking.shift(yawDeg, pitchDeg, horizontalFovDeg, verticalFovDeg)
        shiftX += dx
        shiftY += dy
        describeTarget()
        invalidate()
        val box = shownTarget() ?: return
        if (centredHold.update(TargetTracking.centred(box), android.os.SystemClock.uptimeMillis())) post { onTargetCentred?.invoke() }
    }

    private var shiftX = 0.0
    private var shiftY = 0.0
    private var targetCentredLabel = ""

    private fun shownTarget(): NormalizedBox? = target?.let { TargetTracking.moved(it, shiftX, shiftY) }

    private fun shownLabel(box: NormalizedBox) = if (TargetTracking.centred(box)) targetCentredLabel else targetLabel

    private fun describeTarget() {
        val label = shownTarget()?.let(::shownLabel)
        if (contentDescription?.toString() != label) contentDescription = label
        checkAligned()
    }

    /** The last [ComposeGuide.Approach] stage reached for the current box, so each stage ticks once (T-36). */
    private var approach: ComposeGuide.Approach? = null

    /** Fires [onAligned] the first time the cross reaches the ring of this box (T-35). */
    private fun checkAligned() {
        val box = target ?: return
        val shown = shownTarget() ?: return
        noteApproach(shown)
        if (alignedTarget === box) {
            // Lined up before, then wandered off: show the ring and arrows again.
            if (ComposeGuide.drifted(shown)) alignedTarget = null
            return
        }
        if (!ComposeGuide.aligned(shown)) return
        alignedTarget = box
        performHapticFeedback(confirmHaptic)
        guide.collapseRing()
        post { onAligned?.invoke(shown) }
    }

    /**
     * T-36: a tick and a ring pulse when the box comes into view and again when the cross gets close, so the user
     * feels they are turning the right way. Moving back does not tick; reaching a stage again after leaving does.
     */
    private fun noteApproach(shown: NormalizedBox) {
        val stage = ComposeGuide.approach(shown)
        val last = approach
        approach = stage
        if (last == null || stage.ordinal <= last.ordinal) return
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        guide.pulseRing()
    }

    private val zoomLanded = Runnable { performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }

    private val confirmHaptic =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY

    /**
     * T-38: which way to turn ("← Turn left · ↑ Tilt up") under the cross, until the box is centred. The arrows
     * themselves are the T-35 guide's, so there is one set of arrows on screen.
     */
    private fun drawGuide(canvas: Canvas, box: NormalizedBox) {
        val hint = TargetGuide.hint(box)
        if (hint.none) return
        val density = resources.displayMetrics.density
        val cx = width / 2f
        val cy = height / 2f
        val tx = (box.centerX * width).toFloat()
        val ty = (box.centerY * height).toFloat()
        if (kotlin.math.hypot(tx - cx, ty - cy) < 24 * density) return
        val words = listOfNotNull(
            context.getString(R.string.guide_left).takeIf { hint.left },
            context.getString(R.string.guide_right).takeIf { hint.right },
            context.getString(R.string.guide_up).takeIf { hint.up },
            context.getString(R.string.guide_down).takeIf { hint.down }
        ).joinToString("  ·  ")
        paint.color = CameraPalette.accent
        paint.textSize = 15 * resources.displayMetrics.scaledDensity
        paint.setShadowLayer(3f, 0f, 0f, Color.BLACK)
        val textWidth = paint.measureText(words)
        canvas.drawText(words, (cx - textWidth / 2).coerceIn(8 * density, width - textWidth - 8 * density), cy + 36 * density, paint)
        paint.clearShadowLayer()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        paint.style = Paint.Style.FILL
        paint.strokeWidth = resources.displayMetrics.density
        paint.color = Color.argb(130, 255, 255, 255)
        if (grid) {
            for (line in 1..2) {
                canvas.drawLine(width * line / 3f, 0f, width * line / 3f, height.toFloat(), paint)
                canvas.drawLine(0f, height * line / 3f, width.toFloat(), height * line / 3f, paint)
            }
        }
        if (levelEnabled) horizonDegrees?.let { drawLevel(canvas, it) }
        // T-35: scanning dots, then the cross, ring and arrows that lead onto the Better frame box, then the zoom-in.
        val box = shownTarget()
        val animating = guide.draw(
            canvas,
            analyzing = analyzing,
            analyzingLabel = analyzingLabel,
            box = box,
            boxAligned = box != null && alignedTarget === target,
            aimLabel = box?.let(::shownLabel).orEmpty()
        )
        if (animating) postInvalidateOnAnimation()
        // T-38: "Turn left / Tilt up" words toward the same box.
        box?.let { drawGuide(canvas, it) }
        point?.let {
            paint.color = CameraPalette.accent
            val x = (it.x * width).toFloat()
            val y = (it.y * height).toFloat()
            val radius = 24 * resources.displayMetrics.density
            paint.style = Paint.Style.STROKE
            canvas.drawCircle(x, y, radius, paint)
            paint.style = Paint.Style.FILL
            paint.textSize = 13 * resources.displayMetrics.scaledDensity
            canvas.drawText(title, (x - radius).coerceAtLeast(0f), (y - radius - 8).coerceAtLeast(paint.textSize), paint)
        }
    }
}
