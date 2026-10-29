/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate.ui.camera

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import edu.wisc.cameramate.domain.model.FocusPoint

/** Composition grid and short-lived focus feedback; never intercepts camera gestures. */
class ViewfinderOverlay(context: Context) : View(context) {
    var grid = false
        set(value) {
            field = value
            invalidate()
        }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var point: FocusPoint? = null
    private var title = ""
    private val clearMarker = Runnable {
        point = null
        invalidate()
    }

    fun showFocus(value: FocusPoint?, label: String) {
        removeCallbacks(clearMarker)
        point = value
        title = label
        invalidate()
        if (value != null) postDelayed(clearMarker, 3000)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        paint.strokeWidth = resources.displayMetrics.density
        paint.color = Color.argb(130, 255, 255, 255)
        if (grid) {
            for (line in 1..2) {
                canvas.drawLine(width * line / 3f, 0f, width * line / 3f, height.toFloat(), paint)
                canvas.drawLine(0f, height * line / 3f, width.toFloat(), height * line / 3f, paint)
            }
        }
        point?.let {
            paint.color = Color.rgb(127, 224, 200)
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
