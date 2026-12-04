/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate.ui.camera

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.view.View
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
    private val targetPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = CameraPalette.accent
        strokeWidth = 2 * resources.displayMetrics.density
        pathEffect = DashPathEffect(floatArrayOf(10 * resources.displayMetrics.density, 6 * resources.displayMetrics.density), 0f)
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
    /** Dashed "better frame" suggested by the on-device score; null hides it. */
    fun showTarget(value: NormalizedBox?, label: String) {
        if (value == target && label == targetLabel) return
        target = value
        targetLabel = label
        contentDescription = if (value == null) null else label
        invalidate()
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
        target?.let {
            val inset = targetPaint.strokeWidth
            val left = (it.left * width).toFloat() + inset
            val top = (it.top * height).toFloat() + inset
            val radius = 10 * resources.displayMetrics.density
            canvas.drawRoundRect(left, top, (it.right * width).toFloat() - inset, (it.bottom * height).toFloat() - inset, radius, radius, targetPaint)
            paint.color = targetPaint.color
            paint.textSize = 12 * resources.displayMetrics.scaledDensity
            canvas.drawText(targetLabel, left + radius, top + paint.textSize + radius / 2, paint)
        }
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
