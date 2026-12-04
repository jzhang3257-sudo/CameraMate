/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.ui.camera

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.view.View
import android.widget.ImageView
import edu.wisc.cameramate.domain.model.NormalizedBox
import kotlin.math.min

/**
 * Draws the Better frame box on a scored photo (T-27), so "Next time" advice that names the box can be followed.
 * Placed over [photo] at the same size; the box is mapped onto the image area that FIT_CENTER leaves visible.
 */
class PhotoTargetView(context: Context, private val photo: ImageView, private val box: NormalizedBox, private val label: String) :
    View(context) {
    private val density = resources.displayMetrics.density
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.rgb(127, 224, 200)
        strokeWidth = 2 * density
        pathEffect = DashPathEffect(floatArrayOf(10 * density, 6 * density), 0f)
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(127, 224, 200)
        textSize = 12 * resources.displayMetrics.scaledDensity
        setShadowLayer(2f, 0f, 0f, Color.BLACK)
    }

    init {
        isClickable = false
        contentDescription = label
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val drawable = photo.drawable ?: return
        val imageWidth = drawable.intrinsicWidth.toFloat()
        val imageHeight = drawable.intrinsicHeight.toFloat()
        if (imageWidth <= 0 || imageHeight <= 0) return
        if (width == 0 || height == 0) return
        val scale = min(width / imageWidth, height / imageHeight)
        val left0 = (width - imageWidth * scale) / 2
        val top0 = (height - imageHeight * scale) / 2
        val left = left0 + (box.left * imageWidth * scale).toFloat()
        val top = top0 + (box.top * imageHeight * scale).toFloat()
        val right = left0 + (box.right * imageWidth * scale).toFloat()
        val bottom = top0 + (box.bottom * imageHeight * scale).toFloat()
        val inset = stroke.strokeWidth
        val radius = 10 * density
        canvas.drawRoundRect(left + inset, top + inset, right - inset, bottom - inset, radius, radius, stroke)
        canvas.drawText(label, left + radius, top + text.textSize + radius / 2, text)
    }
}
