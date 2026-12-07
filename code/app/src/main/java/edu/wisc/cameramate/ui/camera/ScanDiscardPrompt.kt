/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.ui.camera

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import edu.wisc.cameramate.R
import edu.wisc.cameramate.ui.WalkInStyle

/**
 * T-39: "Discard this recording?" over scan mode's preview, drawn like Walk In's own prompts (the New scan sheet):
 * its card over a dimmed screen, its font, and its pills, Discard being the gradient one. It fades and grows in with
 * a light tick. Tapping outside the card keeps recording, like Keep recording.
 */
class ScanDiscardPrompt(context: Context) : FrameLayout(context) {
    /** Runs when Discard is tapped, after the prompt starts to close. */
    var onDiscard: () -> Unit = {}

    private val card = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = WalkInStyle.cardBackground(context, alpha = 245)
        val margin = dp(20)
        setPadding(margin, margin, margin, margin)
        isClickable = true
        elevation = dp(8).toFloat()
    }

    init {
        setBackgroundColor(Color.argb(150, 0, 0, 0))
        isClickable = true
        isFocusable = true
        setOnClickListener { dismiss() }
        visibility = GONE
        val font = WalkInStyle.font(context)
        card.addView(TextView(context).apply {
            text = context.getString(R.string.scan_discard_title)
            setTypeface(font, Typeface.BOLD)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
            setTextColor(WalkInStyle.text)
            androidx.core.view.ViewCompat.setAccessibilityHeading(this, true)
        })
        card.addView(TextView(context).apply {
            text = context.getString(R.string.scan_discard_message)
            typeface = font
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(WalkInStyle.muted)
        }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(4) })
        val pills = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        pills.addView(WalkInStyle.pill(context, context.getString(R.string.scan_discard), primary = true) {
            dismiss()
            onDiscard()
        }, LinearLayout.LayoutParams(-2, dp(40)))
        pills.addView(WalkInStyle.pill(context, context.getString(R.string.scan_keep_recording), primary = false) { dismiss() },
            LinearLayout.LayoutParams(-2, dp(40)).apply { marginStart = dp(8) })
        card.addView(pills, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(24) })
        addView(card, LayoutParams(-1, -2, Gravity.CENTER))
    }

    var isShowing = false
        private set

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // Walk In's modal width: the screen less 24 on each side, between 240 and 380.
        val available = MeasureSpec.getSize(widthMeasureSpec) / resources.displayMetrics.density
        val width = dp((available - 48f).coerceIn(240f, 380f).toInt())
        (card.layoutParams as LayoutParams).width = width
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    fun show() {
        if (isShowing) return
        isShowing = true
        animate().cancel()
        card.animate().cancel()
        visibility = VISIBLE
        bringToFront()
        alpha = 0f
        card.scaleX = START_SCALE
        card.scaleY = START_SCALE
        animate().alpha(1f).setDuration(ENTER_MS).setInterpolator(DecelerateInterpolator()).start()
        card.animate().scaleX(1f).scaleY(1f).setDuration(ENTER_MS).setInterpolator(DecelerateInterpolator()).start()
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        card.sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_FOCUSED)
    }

    fun dismiss() {
        if (!isShowing) return
        isShowing = false
        animate().cancel()
        card.animate().cancel()
        animate().alpha(0f).setDuration(EXIT_MS).withEndAction { visibility = GONE }.start()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val ENTER_MS = 180L
        private const val EXIT_MS = 120L
        private const val START_SCALE = 0.92f

        /** Adds a hidden prompt over [parent]. */
        fun attach(parent: ViewGroup, onDiscard: () -> Unit): ScanDiscardPrompt =
            ScanDiscardPrompt(parent.context).also {
                it.onDiscard = onDiscard
                parent.addView(it, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            }
    }
}
