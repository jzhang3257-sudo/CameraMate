/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.ui.camera

import android.content.ClipData
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import edu.wisc.cameramate.R
import edu.wisc.cameramate.image.FilmLut
import edu.wisc.cameramate.image.FilmLuts
import edu.wisc.cameramate.image.FilmStock
import edu.wisc.cameramate.ui.CameraPalette
import kotlin.math.abs

/** T-34: drag payload; a null film is the "No film" roll, which clears the look when dropped. */
internal class FilmDrag(val film: FilmStock?)

internal fun filmName(context: Context, film: FilmStock?): String = context.getString(
    when (film) {
        null -> R.string.film_none
        FilmStock.WARM_400 -> R.string.film_warm_400
        FilmStock.VIVID_SLIDE_50 -> R.string.film_vivid_slide_50
        FilmStock.COOL_CHROME_100 -> R.string.film_cool_chrome_100
        FilmStock.FADED_INSTANT -> R.string.film_faded_instant
        FilmStock.CINEMA_500T -> R.string.film_cinema_500t
        FilmStock.CLASSIC_BW_400 -> R.string.film_classic_bw_400
        FilmStock.HARD_BW_3200 -> R.string.film_hard_bw_3200
    }
)

/**
 * T-34: the column of film rolls. It scrolls along its length; pulling a roll across the column (or a long press)
 * starts a drag-and-drop that the viewfinder accepts. Tapping a roll loads it too, for TalkBack users.
 * The screen stays portrait (T-24), so when the phone is held sideways the column becomes a strip along the
 * user's right edge and each roll turns with the toolbar icons.
 */
internal class FilmRollPicker(context: Context) : FrameLayout(context) {
    var onPick: (FilmStock?) -> Unit = {}
    private val items = LinearLayout(context).apply { setPadding(dp(6), dp(6), dp(6), dp(6)) }
    private val vertical = ScrollView(context).apply {
        isVerticalFadingEdgeEnabled = true
        setFadingEdgeLength(dp(16))
    }
    private val horizontal = HorizontalScrollView(context).apply {
        isHorizontalFadingEdgeEnabled = true
        setFadingEdgeLength(dp(16))
    }
    private val rolls = listOf<FilmStock?>(null) + FilmStock.entries
    private var across = true

    /** Degrees the roll contents turn so they read upright, matching the toolbar icons. */
    var angle = 0f
        set(value) {
            field = value
            for (i in 0 until items.childCount) (items.getChildAt(i) as FilmRoll).content.rotation = value
        }

    init {
        background = GradientDrawable().apply {
            setColor(Color.argb(200, 12, 12, 12))
            setStroke(dp(1), CameraPalette.outline)
            cornerRadius = dp(14).toFloat()
        }
        contentDescription = context.getString(R.string.film_picker_description)
        for (film in rolls) items.addView(FilmRoll(context, film))
        addView(vertical, LayoutParams(-1, -1))
        addView(horizontal, LayoutParams(-1, -1))
        setAlong(vertical = true)
    }

    /** Lays the rolls out top to bottom ([vertical]) or left to right on screen. */
    fun setAlong(vertical: Boolean) {
        if (items.parent != null && across == vertical) return
        across = vertical
        (items.parent as? ViewGroup)?.removeView(items)
        items.orientation = if (vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        for (i in 0 until items.childCount) {
            items.getChildAt(i).layoutParams = LinearLayout.LayoutParams(dp(ROLL_DP), dp(ROLL_DP)).apply {
                if (i > 0) if (vertical) topMargin = dp(6) else leftMargin = dp(6)
            }
        }
        this.vertical.visibility = if (vertical) VISIBLE else GONE
        horizontal.visibility = if (vertical) GONE else VISIBLE
        (if (vertical) this.vertical else horizontal).addView(items)
    }

    fun bind(selected: FilmStock?) {
        for (i in 0 until items.childCount) (items.getChildAt(i) as FilmRoll).chosen = rolls[i] == selected
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private inner class FilmRoll(context: Context, private val film: FilmStock?) : FrameLayout(context) {
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private val frame = GradientDrawable().apply { cornerRadius = dp(10).toFloat() }
        val content = LinearLayout(context)
        var chosen = false
            set(value) {
                field = value
                frame.setColor(if (value) CameraPalette.control else Color.TRANSPARENT)
                frame.setStroke(dp(if (value) 2 else 1), if (value) CameraPalette.accent else CameraPalette.outline)
                isSelected = value
            }

        init {
            background = frame
            chosen = false
            isClickable = true
            isFocusable = true
            val name = filmName(context, film)
            contentDescription = context.getString(R.string.film_roll_description, name)
            content.orientation = LinearLayout.VERTICAL
            content.gravity = Gravity.CENTER_HORIZONTAL
            content.setPadding(dp(5), dp(5), dp(5), dp(3))
            content.addView(
                ImageView(context).apply {
                    setImageBitmap(swatch(film?.let { FilmLuts.get(context, it) }))
                    scaleType = ImageView.ScaleType.FIT_XY
                    clipToOutline = true
                    background = GradientDrawable().apply { cornerRadius = dp(6).toFloat() }
                },
                LinearLayout.LayoutParams(-1, dp(34))
            )
            content.addView(
                TextView(context).apply {
                    text = name
                    textSize = 10f
                    maxLines = 2
                    gravity = Gravity.CENTER
                    setTextColor(Color.WHITE)
                },
                LinearLayout.LayoutParams(-1, -1).apply { topMargin = dp(2) }
            )
            addView(content, LayoutParams(-1, -1))
            setOnClickListener { onPick(film) }
            setOnLongClickListener { startFilmDrag() }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = abs(event.x - downX)
                    val dy = abs(event.y - downY)
                    // Moves along the column scroll it; a pull across the column lifts the roll out.
                    val pull = if (across) dx else dy
                    if (pull > slop && pull > (if (across) dy else dx)) {
                        val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
                        super.onTouchEvent(cancel)
                        cancel.recycle()
                        startFilmDrag()
                        return true
                    }
                }
            }
            return super.onTouchEvent(event)
        }

        private fun startFilmDrag(): Boolean {
            cancelLongPress()
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            return startDragAndDrop(ClipData.newPlainText("film", film?.id.orEmpty()), DragShadowBuilder(this), FilmDrag(film), 0)
        }
    }

    private companion object {
        const val ROLL_DP = 72
        const val SWATCH_WIDTH = 48
        const val SWATCH_HEIGHT = 30

        /** A hue sweep over a grey ramp, run through the roll's LUT, so each roll previews its colour. */
        fun swatch(lut: FilmLut?): Bitmap {
            val colors = IntArray(SWATCH_WIDTH * SWATCH_HEIGHT) { index ->
                val x = index % SWATCH_WIDTH
                val y = index / SWATCH_WIDTH
                val base = if (y < SWATCH_HEIGHT * 2 / 3) {
                    Color.HSVToColor(floatArrayOf(x * 360f / SWATCH_WIDTH, 0.55f, 0.6f + 0.35f * y / SWATCH_HEIGHT))
                } else {
                    val grey = x * 255 / (SWATCH_WIDTH - 1)
                    Color.rgb(grey, grey, grey)
                }
                lut?.mapColor(base) ?: base
            }
            return Bitmap.createBitmap(colors, SWATCH_WIDTH, SWATCH_HEIGHT, Bitmap.Config.ARGB_8888)
        }
    }
}

/** T-34: toolbar icon, a short film strip with sprocket holes, drawn so it matches the other white line icons. */
internal class FilmIconDrawable(private val density: Float) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * density
        color = Color.WHITE
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    var iconColor: Int
        get() = paint.color
        set(value) {
            paint.color = value
            fill.color = value
            invalidateSelf()
        }

    override fun getIntrinsicWidth() = (22 * density).toInt()
    override fun getIntrinsicHeight() = (22 * density).toInt()

    override fun draw(canvas: Canvas) {
        val b = bounds
        val size = minOf(b.width(), b.height()).toFloat()
        val left = b.exactCenterX() - size * 0.42f
        val top = b.exactCenterY() - size * 0.3f
        val strip = RectF(left, top, left + size * 0.84f, top + size * 0.6f)
        canvas.drawRoundRect(strip, 2.5f * density, 2.5f * density, paint)
        val hole = size * 0.09f
        for (i in 0 until 4) {
            val x = strip.left + strip.width() * (0.17f + 0.22f * i) - hole / 2f
            canvas.drawRect(x, strip.top + hole * 0.6f, x + hole, strip.top + hole * 1.6f, fill)
            canvas.drawRect(x, strip.bottom - hole * 1.6f, x + hole, strip.bottom - hole * 0.6f, fill)
        }
        canvas.drawRect(strip.left + strip.width() * 0.2f, strip.top + hole * 2.3f, strip.right - strip.width() * 0.2f, strip.bottom - hole * 2.3f, paint)
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
        fill.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        fill.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Android")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
