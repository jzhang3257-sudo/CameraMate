/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.ui.camera

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.View
import edu.wisc.cameramate.domain.logic.ComposeGuide
import edu.wisc.cameramate.domain.model.NormalizedBox
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Draws the composition guide (T-35) on the viewfinder overlay: scanning dots while a score runs, a fixed cross with
 * arrows leading to a colour ring on the Better frame box, the box growing to fill the view while the camera zooms,
 * and a glowing frame with a short message once the shot is lined up. Geometry comes from [ComposeGuide].
 */
internal class ComposeGuideDrawer(private val view: View) {
    private val density = view.resources.displayMetrics.density
    private fun dp(value: Float) = value * density

    /** The film chip's place on screen, which the pill moves below instead of covering; null when no film is loaded. */
    var keepClear: ComposeGuide.Area? = null

    /** Start of the current scan, for the dot wave; 0 when not scanning. */
    private var analyzingSince = 0L

    /** On-device scoring can finish in a fraction of a second; the scan stays up at least this long so it reads. */
    private var scanUntil = 0L

    fun startScan() {
        analyzingSince = SystemClock.uptimeMillis()
        scanUntil = Long.MAX_VALUE
    }

    fun endScan() {
        if (analyzingSince > 0) scanUntil = maxOf(SystemClock.uptimeMillis(), analyzingSince + MIN_SCAN_MS)
    }

    private var ringCollapseAt = 0L
    private var zoomBox: NormalizedBox? = null
    private var zoomStart = 0L
    private var doneStart = 0L
    private var message = ""

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 14 * view.resources.displayMetrics.scaledDensity
    }
    private val path = Path()
    private val rect = RectF()
    private val matrix = Matrix()
    private var pillLayout: StaticLayout? = null
    private var pillText = ""

    private var boxAppearedAt = 0L
    private var ringPulseAt = 0L

    /** The new Better frame box flashes in a little brighter and thicker (T-36). */
    fun boxAppeared() {
        boxAppearedAt = SystemClock.uptimeMillis()
    }

    /** The ring swells briefly when the user reaches the next stage on the way to it (T-36). */
    fun pulseRing() {
        ringPulseAt = SystemClock.uptimeMillis()
    }

    /** 1 at the start of a pulse started at [since], easing to 0 after [length] ms. */
    private fun pulse(since: Long, now: Long, length: Long): Float {
        if (since <= 0) return 0f
        val t = (now - since).toFloat() / length
        return if (t in 0f..1f) (1f - t) * (1f - t) else 0f
    }

    fun collapseRing() {
        ringCollapseAt = SystemClock.uptimeMillis()
    }

    fun zoomIn(box: NormalizedBox, text: String) {
        zoomBox = box
        zoomStart = SystemClock.uptimeMillis()
        doneStart = zoomStart + ZOOM_MS
        message = text
    }

    fun done(text: String) {
        zoomBox = null
        doneStart = SystemClock.uptimeMillis()
        message = text
    }

    /** Draws the current stage; true while something is moving and another frame is needed. */
    @Suppress("LongParameterList")
    fun draw(canvas: Canvas, analyzing: Boolean, analyzingLabel: String, box: NormalizedBox?, boxAligned: Boolean, aimLabel: String): Boolean {
        val now = SystemClock.uptimeMillis()
        val w = view.width.toFloat()
        val h = view.height.toFloat()
        if (w <= 0 || h <= 0) return false
        var animating = false
        val scanning = analyzingSince > 0 && (analyzing || now < scanUntil)
        if (scanning) {
            drawScan(canvas, w, h, now - analyzingSince)
            drawPill(canvas, w, analyzingLabel)
            animating = true
        } else {
            analyzingSince = 0L
        }
        val zoom = zoomBox?.takeIf { now - zoomStart < ZOOM_MS }
        val zooming = zoom != null
        // Turned off the box again: "Lined up" no longer holds, so its glow and pill give way to the arrows.
        if (box != null && !boxAligned && !zooming) doneStart = 0L
        if (zoom != null) {
            drawZoom(canvas, w, h, zoom, (now - zoomStart).toFloat() / ZOOM_MS)
            animating = true
        } else if (box != null && !scanning) {
            drawAim(canvas, w, h, box, boxAligned, now)
            if (!boxAligned) drawPill(canvas, w, aimLabel)
            animating = true
        }
        val doneAge = now - doneStart
        if (!zooming && doneStart > 0 && doneAge in 0 until DONE_MS) {
            val fade = if (doneAge > DONE_MS - FADE_MS) (DONE_MS - doneAge).toFloat() / FADE_MS else 1f
            drawGlow(canvas, w, h, fade)
            drawPill(canvas, w, message, fade)
            animating = true
        }
        return animating
    }

    /** Coloured dots across the view, lit by a wave that sweeps from the top left. */
    private fun drawScan(canvas: Canvas, w: Float, h: Float, age: Long) {
        val step = dp(28f)
        val wave = (age % SCAN_MS).toFloat() / SCAN_MS * (w + h) * 1.4f - h * 0.2f
        var y = step / 2
        while (y < h) {
            var x = step / 2
            while (x < w) {
                val near = 1f - (kotlin.math.abs(x + y - wave) / (step * 6)).coerceAtMost(1f)
                fill.color = blend(x / w)
                fill.alpha = (70 + 185 * near).toInt()
                canvas.drawCircle(x, y, dp(1.6f) + dp(1.2f) * near, fill)
                x += step
            }
            y += step
        }
    }

    /** Faint box, arrows from the fixed cross to the ring, the ring itself, and the cross. */
    private fun drawAim(canvas: Canvas, w: Float, h: Float, box: NormalizedBox, aligned: Boolean, now: Long) {
        val aim = ComposeGuide.aim(box, w.toDouble(), h.toDouble(), dp(RING_DP + 10f).toDouble(), dp(18f).toDouble(), dp(16f).toDouble())
        val cx = w / 2
        val cy = h / 2
        // The Better frame box: clear enough to read on a busy scene, but lighter than the zoom frame (T-36).
        val appear = pulse(boxAppearedAt, now, APPEAR_MS)
        rect.set((box.left * w).toFloat(), (box.top * h).toFloat(), (box.right * w).toFloat(), (box.bottom * h).toFloat())
        stroke.setShadowLayer(dp(3f), 0f, 0f, Color.argb(110, 0, 0, 0))
        gradientStroke(rect, dp(2.5f) + dp(2f) * appear, 215 + (40 * appear).toInt())
        canvas.drawRoundRect(rect, dp(14f), dp(14f), stroke)
        stroke.shader = null
        stroke.clearShadowLayer()
        if (!aligned) {
            // Arrows flow from the cross towards the ring.
            val flow = (now % FLOW_MS).toFloat() / FLOW_MS
            aim.chevrons.forEachIndexed { i, (x, y) ->
                val along = (i + flow) / aim.chevrons.size.coerceAtLeast(1)
                drawChevron(canvas, x.toFloat(), y.toFloat(), aim.angle.toFloat(), blend(along), (90 + 165 * along).toInt())
            }
        }
        // The ring spins slowly; once aligned it shrinks onto the cross.
        val collapse = if (aligned && ringCollapseAt > 0) ((now - ringCollapseAt).toFloat() / COLLAPSE_MS).coerceIn(0f, 1f) else 0f
        val radius = dp(RING_DP) * (1f - collapse) * (1f + RING_PULSE * pulse(ringPulseAt, now, PULSE_MS))
        if (radius > 0.5f) {
            matrix.setRotate((now % SPIN_MS) * 360f / SPIN_MS, aim.ringX.toFloat(), aim.ringY.toFloat())
            val sweep = SweepGradient(aim.ringX.toFloat(), aim.ringY.toFloat(), GUIDE_COLORS + GUIDE_COLORS[0], null)
            sweep.setLocalMatrix(matrix)
            stroke.shader = sweep
            stroke.strokeWidth = dp(3.5f)
            canvas.drawCircle(aim.ringX.toFloat(), aim.ringY.toFloat(), radius, stroke)
            stroke.shader = null
        }
        // The cross stays in the middle of the view.
        stroke.color = Color.WHITE
        stroke.strokeWidth = dp(2f)
        stroke.setShadowLayer(dp(2f), 0f, 0f, Color.argb(120, 0, 0, 0))
        canvas.drawCircle(cx, cy, dp(7f), stroke)
        for (k in 0 until 4) {
            val a = k * PI.toFloat() / 2
            canvas.drawLine(cx + cos(a) * dp(10f), cy + sin(a) * dp(10f), cx + cos(a) * dp(15f), cy + sin(a) * dp(15f), stroke)
        }
        stroke.clearShadowLayer()
    }

    private fun drawChevron(canvas: Canvas, x: Float, y: Float, angle: Float, color: Int, alpha: Int) {
        val size = dp(5f)
        path.reset()
        path.moveTo(x - size * 0.8f, y - size)
        path.lineTo(x + size * 0.4f, y)
        path.lineTo(x - size * 0.8f, y + size)
        canvas.save()
        canvas.rotate(Math.toDegrees(angle.toDouble()).toFloat(), x, y)
        stroke.shader = null
        stroke.color = color
        stroke.alpha = alpha
        stroke.strokeWidth = dp(2.5f)
        canvas.drawPath(path, stroke)
        canvas.restore()
        stroke.alpha = 255
    }

    /** The rest of the view darkens while the box grows to fill it. */
    private fun drawZoom(canvas: Canvas, w: Float, h: Float, box: NormalizedBox, t: Float) {
        val eased = 1f - (1f - t) * (1f - t)
        val grown = ComposeGuide.expand(box, eased.toDouble())
        rect.set((grown.left * w).toFloat(), (grown.top * h).toFloat(), (grown.right * w).toFloat(), (grown.bottom * h).toFloat())
        path.reset()
        path.fillType = Path.FillType.EVEN_ODD
        path.addRect(0f, 0f, w, h, Path.Direction.CW)
        path.addRoundRect(rect, dp(16f), dp(16f), Path.Direction.CW)
        fill.shader = null
        fill.color = Color.argb((150 * (1f - eased)).toInt(), 0, 0, 0)
        canvas.drawPath(path, fill)
        path.fillType = Path.FillType.WINDING
        gradientStroke(rect, dp(3f), 255)
        canvas.drawRoundRect(rect, dp(16f), dp(16f), stroke)
        stroke.shader = null
    }

    /** A colour frame around the whole view once the shot is lined up. */
    private fun drawGlow(canvas: Canvas, w: Float, h: Float, fade: Float) {
        val inset = dp(2f)
        rect.set(inset, inset, w - inset, h - inset)
        gradientStroke(rect, dp(3f), (255 * fade).toInt())
        canvas.drawRoundRect(rect, dp(18f), dp(18f), stroke)
        stroke.shader = null
    }

    /** Dark pill near the top with a colour outline, like the scan and aim prompts. */
    private fun drawPill(canvas: Canvas, w: Float, label: String, fade: Float = 1f) {
        if (label.isBlank()) return
        val maxWidth = (w * 0.78f).toInt()
        val layout = pillLayout?.takeIf { label == pillText && it.width == maxWidth }
            ?: StaticLayout.Builder.obtain(label, 0, label.length, text, maxWidth)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setMaxLines(3)
                .build()
                .also {
                    pillLayout = it
                    pillText = label
                }
        var lineWidth = 0f
        for (i in 0 until layout.lineCount) lineWidth = maxOf(lineWidth, layout.getLineWidth(i))
        val padX = dp(18f)
        val padY = dp(10f)
        val left = w / 2 - lineWidth / 2 - padX
        val right = w / 2 + lineWidth / 2 + padX
        val height = layout.height + padY * 2
        val top = ComposeGuide.pillTop(dp(14f).toDouble(), height.toDouble(), left.toDouble(), right.toDouble(), keepClear, dp(8f).toDouble()).toFloat()
        rect.set(left, top, right, top + height)
        fill.shader = null
        fill.color = Color.argb((175 * fade).toInt(), 18, 22, 28)
        canvas.drawRoundRect(rect, dp(22f), dp(22f), fill)
        gradientStroke(rect, dp(1.5f), (230 * fade).toInt())
        canvas.drawRoundRect(rect, dp(22f), dp(22f), stroke)
        stroke.shader = null
        text.alpha = (255 * fade).toInt()
        canvas.save()
        canvas.translate(w / 2 - maxWidth / 2f, top + padY)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun gradientStroke(area: RectF, width: Float, alpha: Int) {
        stroke.color = Color.WHITE
        stroke.strokeWidth = width
        stroke.shader = LinearGradient(area.left, area.top, area.right, area.bottom, GUIDE_COLORS, null, Shader.TileMode.CLAMP)
        stroke.alpha = alpha.coerceIn(0, 255)
    }

    /** A colour along the guide gradient, [t] from 0 to 1. */
    private fun blend(t: Float): Int {
        val scaled = t.coerceIn(0f, 1f) * (GUIDE_COLORS.size - 1)
        val i = scaled.toInt().coerceAtMost(GUIDE_COLORS.size - 2)
        val f = scaled - i
        val a = GUIDE_COLORS[i]
        val b = GUIDE_COLORS[i + 1]
        return Color.rgb(
            (Color.red(a) + (Color.red(b) - Color.red(a)) * f).toInt(),
            (Color.green(a) + (Color.green(b) - Color.green(a)) * f).toInt(),
            (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f).toInt()
        )
    }

    companion object {
        /** How long the box takes to grow to fill the view while the camera zooms in. */
        const val ZOOM_MS = 520L
        private val GUIDE_COLORS = intArrayOf(
            Color.rgb(94, 234, 212),
            Color.rgb(96, 165, 250),
            Color.rgb(244, 114, 182),
            Color.rgb(251, 191, 36)
        )
        private const val RING_DP = 14f
        private const val SCAN_MS = 1600L
        private const val MIN_SCAN_MS = 1200L
        private const val FLOW_MS = 900L
        private const val SPIN_MS = 2400L
        private const val COLLAPSE_MS = 260L
        private const val DONE_MS = 3200L
        private const val FADE_MS = 600L
        private const val APPEAR_MS = 450L
        private const val PULSE_MS = 360L
        private const val RING_PULSE = 0.45f
    }
}
