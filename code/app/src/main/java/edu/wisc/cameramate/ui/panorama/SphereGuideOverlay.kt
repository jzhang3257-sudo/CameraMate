/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.ui.panorama

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import androidx.core.graphics.withClip
import edu.wisc.cameramate.domain.logic.AimState
import edu.wisc.cameramate.domain.logic.PhoneOrientation
import edu.wisc.cameramate.domain.model.FieldOfView
import edu.wisc.cameramate.domain.model.SphereTarget
import edu.wisc.cameramate.ui.CameraPalette
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tan

/**
 * Draws the planned shots where they appear in the viewfinder: pending dots, captured dots, the next dot to aim at,
 * a centre ring, and an edge arrow when the next dot is out of view. The preview uses FIT_CENTER for a 3:4
 * portrait frame, so this overlay can compute exactly where the captured frame sits on screen.
 */
class SphereGuideOverlay(context: Context) : View(context) {
    var poseMatrix: FloatArray? = null
    var targets: List<SphereTarget> = emptyList()
    var captured: Set<Int> = emptySet()
    var next: SphereTarget? = null
    var startYawDeg = 0.0
    var fieldOfView = FieldOfView(50.0, 64.0)
    var aim = AimState.MOVE_TO_TARGET

    private val density = resources.displayMetrics.density
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.5f * density }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val frame = RectF()

    /** Screen rectangle of the captured 3:4 frame inside this view. */
    fun frameRect(): RectF {
        val w = width.toFloat()
        val h = height.toFloat()
        val frameW = min(w, h * 3f / 4f)
        val frameH = frameW * 4f / 3f
        frame.set((w - frameW) / 2, (h - frameH) / 2, (w + frameW) / 2, (h + frameH) / 2)
        return frame
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val box = frameRect()
        val cx = box.centerX().toDouble()
        val cy = box.centerY().toDouble()
        val focal = (box.width() / 2) / tan(Math.toRadians(fieldOfView.horizontalDeg / 2))
        val r = poseMatrix
        if (r != null) {
            // Dots belong to the captured frame, so they are not drawn over the bars around it.
            // Inside withClip `density`, `width` and `height` would mean the Canvas's, so take the view's first.
            val dotScale = density
            val viewWidth = width
            val viewHeight = height
            canvas.withClip(box) { targets.forEach { target ->
                val point = PhoneOrientation.project(r, PhoneOrientation.targetDirection(target, startYawDeg), focal, cx, cy) ?: return@forEach
                val x = point.first.toFloat()
                val y = point.second.toFloat()
                if (x < -50 || y < -50 || x > viewWidth + 50 || y > viewHeight + 50) return@forEach
                when {
                    target.index in captured -> {
                        fill.color = Color.argb(200, 255, 255, 255)
                        canvas.drawCircle(x, y, 9 * dotScale, fill)
                    }
                    target.index == next?.index -> {
                        fill.color = CameraPalette.accent
                        stroke.color = CameraPalette.accent
                        canvas.drawCircle(x, y, 7 * dotScale, fill)
                        canvas.drawCircle(x, y, 17 * dotScale, stroke)
                    }
                    else -> {
                        stroke.color = Color.argb(190, 255, 255, 255)
                        canvas.drawCircle(x, y, 10 * dotScale, stroke)
                    }
                }
            } }
            next?.let { target ->
                val direction = PhoneOrientation.targetDirection(target, startYawDeg)
                val point = PhoneOrientation.project(r, direction, focal, cx, cy)
                val visible = point != null && box.contains(point.first.toFloat(), point.second.toFloat())
                if (!visible) drawEdgeArrow(canvas, box, PhoneOrientation.screenDirection(r, direction))
            }
        }
        stroke.color = when (aim) {
            AimState.CAPTURE -> Color.rgb(76, 217, 100)
            AimState.HOLD_STILL -> CameraPalette.accent
            else -> Color.WHITE
        }
        canvas.drawCircle(cx.toFloat(), cy.toFloat(), 24 * density, stroke)
        canvas.drawLine(cx.toFloat() - 6 * density, cy.toFloat(), cx.toFloat() + 6 * density, cy.toFloat(), stroke)
        canvas.drawLine(cx.toFloat(), cy.toFloat() - 6 * density, cx.toFloat(), cy.toFloat() + 6 * density, stroke)
    }

    private fun drawEdgeArrow(canvas: Canvas, box: RectF, direction: Pair<Double, Double>) {
        val angle = atan2(direction.second, direction.first)
        val radius = min(box.width(), box.height()) / 2 - 36 * density
        val x = box.centerX() + (cos(angle) * radius).toFloat()
        val y = box.centerY() + (sin(angle) * radius).toFloat()
        val size = 16 * density
        val path = Path().apply {
            moveTo(x + (cos(angle) * size).toFloat(), y + (sin(angle) * size).toFloat())
            lineTo(x + (cos(angle + 2.5) * size).toFloat(), y + (sin(angle + 2.5) * size).toFloat())
            lineTo(x + (cos(angle - 2.5) * size).toFloat(), y + (sin(angle - 2.5) * size).toFloat())
            close()
        }
        fill.color = CameraPalette.accent
        canvas.drawPath(path, fill)
    }
}
