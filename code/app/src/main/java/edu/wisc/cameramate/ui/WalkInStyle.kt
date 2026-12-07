/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import edu.wisc.cameramate.R

/**
 * T-39: Walk In's look for the Android views that belong to Walk In: scan mode's header and hint and the discard
 * prompt. The colours, radii and sizes come from Walk In's own screens (walk_shell.rs in the brush patch), and the
 * font is the one they draw with, egui's Ubuntu Light.
 */
object WalkInStyle {
    val card = Color.rgb(21, 25, 34)
    val cardEdge = Color.rgb(40, 46, 60)
    val text = Color.rgb(242, 244, 248)
    val muted = Color.rgb(140, 149, 168)

    /** Text on the gradient pill. */
    val onGradient = Color.rgb(12, 14, 20)

    /** The colour loop of Walk In's gradient bars: cyan, violet, pink, amber. */
    private val spectrum = intArrayOf(Color.rgb(79, 209, 255), Color.rgb(139, 108, 255), Color.rgb(255, 111, 181), Color.rgb(255, 194, 102))

    fun font(context: Context): Typeface = ResourcesCompat.getFont(context, R.font.walk_in_ubuntu_light) ?: Typeface.DEFAULT

    /** The spectrum at [t] around the loop (1 is once round). */
    fun spectrum(t: Float): Int {
        val position = (t - kotlin.math.floor(t)) * 4f
        val index = position.toInt() % 4
        val fraction = position - position.toInt()
        val from = spectrum[index]
        val to = spectrum[(index + 1) % 4]
        fun mix(a: Int, b: Int) = (a + (b - a) * fraction).toInt()
        return Color.rgb(mix(Color.red(from), Color.red(to)), mix(Color.green(from), Color.green(to)), mix(Color.blue(from), Color.blue(to)))
    }

    /** Walk In's modal card: [card] at [alpha], a 1 dp [cardEdge] line and 22 dp corners. */
    fun cardBackground(context: Context, alpha: Int = 255): GradientDrawable = GradientDrawable().apply {
        setColor(Color.argb(alpha, Color.red(card), Color.green(card), Color.blue(card)))
        setStroke(dp(context, 1), cardEdge)
        cornerRadius = dp(context, 22).toFloat()
    }

    /** Walk In's pill: 40 dp high (set by the caller's layout), 18 dp either side, 15 sp text. */
    fun pill(context: Context, label: String, primary: Boolean, onClick: () -> Unit): TextView = TextView(context).apply {
        text = label
        typeface = font(context)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        gravity = Gravity.CENTER
        isAllCaps = false
        setPadding(dp(context, 18), 0, dp(context, 18), 0)
        setTextColor(if (primary) onGradient else WalkInStyle.text)
        background = if (primary) {
            SpectrumDrawable(animated = true)
        } else {
            GradientDrawable().apply {
                setColor(Color.argb(22, 255, 255, 255))
                setStroke(dp(context, 1), Color.argb(40, 255, 255, 255))
                cornerRadius = dp(context, 20).toFloat()
            }
        }
        // Pressed, as on Walk In: a black film over the pill.
        foreground = android.graphics.drawable.StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), GradientDrawable().apply {
                setColor(Color.argb(60, 0, 0, 0))
                cornerRadius = dp(context, 20).toFloat()
            })
        }
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

    fun dp(context: Context, value: Int): Int = (value * context.resources.displayMetrics.density).toInt()
}

/**
 * Walk In's gradient bar: a capsule whose colour runs through 0.55 of [WalkInStyle.spectrum] from left to right. When
 * [animated], the colours slide slowly (a twentieth of the loop a second), as on Walk In's primary pills.
 */
class SpectrumDrawable(private val animated: Boolean = false) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val colors = IntArray(STOPS)
    private val positions = FloatArray(STOPS) { it / (STOPS - 1f) }
    private val start = SystemClock.uptimeMillis()

    override fun draw(canvas: Canvas) {
        val area = bounds
        if (area.isEmpty) return
        val phase = if (animated) (SystemClock.uptimeMillis() - start) / 1000f * PHASE_PER_SECOND else 0f
        for (i in 0 until STOPS) colors[i] = WalkInStyle.spectrum(phase + 0.55f * positions[i])
        paint.shader = LinearGradient(area.left.toFloat(), 0f, area.right.toFloat(), 0f, colors, positions, Shader.TileMode.CLAMP)
        rect.set(area)
        val radius = area.height() / 2f
        canvas.drawRoundRect(rect, radius, radius, paint)
        if (animated && isVisible) scheduleSelf({ invalidateSelf() }, SystemClock.uptimeMillis() + FRAME_MS)
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    private companion object {
        const val STOPS = 12
        const val PHASE_PER_SECOND = 0.05f
        const val FRAME_MS = 50L
    }
}
