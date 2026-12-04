package edu.wisc.cameramate.ui.camera

import edu.wisc.cameramate.ui.CameraPalette
import edu.wisc.cameramate.R
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt

internal class CameraModeStrip(context: Context) : LinearLayout(context) {
    private val step = (84 * resources.displayMetrics.density).roundToInt()
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var down = 0f
    private var live = false
    var select: (Boolean) -> Unit = {}

    init {
        gravity = Gravity.CENTER
        listOf(R.string.guidance_manual, R.string.guidance_live).forEachIndexed { index, title ->
            addView(TextView(context).apply {
                setText(title)
                gravity = Gravity.CENTER
                textSize = 16f
                isFocusable = true
                setOnClickListener { select(index == 1) }
            }, LayoutParams(step, -1))
        }
    }

    fun bind(selected: Boolean, enabled: Boolean) {
        live = selected
        isEnabled = enabled
        for (i in 0 until childCount) {
            val item = getChildAt(i) as TextView
            item.isEnabled = enabled
            item.isSelected = (i == 1) == live
            item.setTextColor(if (item.isSelected) CameraPalette.accent else Color.LTGRAY)
            item.animate().translationX(if (live) -step / 2f else step / 2f).setDuration(150).start()
        }
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) down = event.x
        return isEnabled && event.actionMasked == MotionEvent.ACTION_MOVE && abs(event.x - down) > slop
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        val dx = event.x - down
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val offset = ((if (live) -step / 2f else step / 2f) + dx).coerceIn(-step / 2f, step / 2f)
                for (i in 0 until childCount) getChildAt(i).apply { animate().cancel(); translationX = offset }
            }
            MotionEvent.ACTION_UP -> {
                val next = if (abs(dx) > slop * 2) dx < 0 else live
                bind(next, true)
                if (abs(dx) > slop * 2) select(next)
            }
            MotionEvent.ACTION_CANCEL -> bind(live, true)
        }
        return true
    }
}

internal class CameraZoomControl(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var low = 1.0
    private var high = 1.0
    private var ratio = 1.0
    private var startRatio = 1.0
    private var down = 0f
    private var dragging = false
    private var tracking = false
    private var presets = listOf(1.0)
    var angle = 0f
        set(value) { field = value; invalidate() }
    var previewZoom: (Double) -> Unit = {}
    var commitZoom: (Double) -> Unit = {}
    private val span get() = (width - 56 * density).coerceAtLeast(1f)

    init { isFocusable = true; isClickable = true }

    fun bind(minimum: Double, maximum: Double, current: Double, enabled: Boolean) {
        if (tracking && (!enabled || low != minimum || high != maximum)) cancelDrag()
        low = minimum
        high = maximum
        if (!tracking) ratio = current.coerceIn(low, high)
        presets = listOf(0.5, 1.0, 2.0, 5.0, 10.0).filter { it in low..high }
        isEnabled = enabled && high > low
        contentDescription = "Zoom ${label(ratio)}"
        invalidate()
    }

    private fun label(value: Double) = String.format(Locale.US, "%.1f", value).removeSuffix(".0") + "×"

    private fun cancelDrag() {
        if (dragging) previewZoom(startRatio)
        tracking = false
        dragging = false
        invalidate()
    }

    override fun performClick(): Boolean {
        if (presets.isEmpty() || !isEnabled) return false
        super.performClick()
        commitZoom(presets.firstOrNull { it > ratio + 0.01 } ?: presets.first())
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!isEnabled || event.y < height - 52 * density || abs(event.x - width / 2f) > 76 * density) return false
                down = event.x
                startRatio = ratio
                tracking = true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!tracking) return false
                val dx = event.x - down
                if (abs(dx) > slop) dragging = true
                if (dragging) {
                    val value = (startRatio * exp(dx / span * ln(high / low))).coerceIn(low, high)
                    if (value != ratio) { ratio = value; previewZoom(value); invalidate() }
                }
            }
            MotionEvent.ACTION_UP -> {
                if (!tracking) return false
                tracking = false
                if (dragging) {
                    dragging = false
                    commitZoom(ratio)
                } else if (presets.isNotEmpty() && event.x < width / 2f - 22 * density) {
                    commitZoom(presets.lastOrNull { it < ratio - 0.01 } ?: presets.last())
                } else performClick()
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> cancelDrag()
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        val x = width / 2f
        val y = height - 26 * density
        paint.color = Color.WHITE
        if (!dragging) {
            paint.color = 0x80000000.toInt()
            canvas.drawCircle(x, y, 19 * density, paint)
            paint.color = Color.WHITE
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = density
            canvas.drawCircle(x, y, 19 * density, paint)
            paint.style = Paint.Style.FILL
            if (isEnabled) for (side in listOf(-1, 1)) canvas.drawCircle(x + side * 44 * density, y, 2.5f * density, paint)
            canvas.save()
            canvas.rotate(angle, x, y)
            drawLabel(canvas, x, y, 13f, ratio)
            canvas.restore()
            return
        }
        drawLabel(canvas, x, height / 2f, 28f, ratio)
        val left = x - span / 2
        paint.color = 0x99000000.toInt()
        canvas.drawRoundRect(left - 8 * density, y - 10 * density, left + span + 8 * density, y + 10 * density, 10 * density, 10 * density, paint)
        paint.color = Color.WHITE
        for (tick in 0..48) {
            val tx = left + span * tick / 48
            canvas.drawLine(tx, y - 2 * density, tx, y + 2 * density, paint)
        }
        val marker = left + span * (ln(ratio / low) / ln(high / low)).toFloat()
        paint.color = CameraPalette.accent
        canvas.drawRect(marker - density, y - 9 * density, marker + density, y + 9 * density, paint)
        paint.color = Color.WHITE
        drawLabel(canvas, left, y + 17 * density, 10f, low)
        drawLabel(canvas, left + span, y + 17 * density, 10f, high)
    }

    private fun drawLabel(canvas: Canvas, x: Float, y: Float, size: Float, value: Double) {
        paint.textSize = size * density
        canvas.drawText(label(value), x, y - (paint.ascent() + paint.descent()) / 2, paint)
    }
}
