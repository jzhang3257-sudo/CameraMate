/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate.ui.photo

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.AppCompatButton
import androidx.lifecycle.LifecycleCoroutineScope
import edu.wisc.cameramate.R
import edu.wisc.cameramate.domain.model.EnhancementRules
import edu.wisc.cameramate.image.ImagePipeline
import edu.wisc.cameramate.ui.CameraPalette
import edu.wisc.cameramate.ui.viewmodel.SessionViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Keeps one decoded preview per style so switching and comparing never request another render. */
class PhotoComparison(private val host: FrameLayout, private val scope: LifecycleCoroutineScope) {
    private val context get() = host.context
    private val styles = listOf("original") + EnhancementRules.styles
    private val bitmaps = linkedMapOf<String, Bitmap>()
    private val tiles = linkedMapOf<String, ImageButton>()
    private var path: String? = null
    private var job: Job? = null
    private var preview: ImageView? = null
    private var styleLabel: TextView? = null
    private var holdButton: HoldOriginalButton? = null
    private var selectedStyle = "original"

    fun show(model: SessionViewModel, onChange: () -> Unit, onError: () -> Unit) {
        val requested = model.variantsPath ?: return clear()
        if (path == requested) {
            updateSelection(model)
            return
        }
        clear()
        path = requested
        job = scope.launch {
            val loaded = linkedMapOf<String, Bitmap>()
            try {
                withContext(Dispatchers.IO) {
                    for (style in styles) {
                        ensureActive()
                        loaded[style] = ImagePipeline.decode(File(requested, "$style.jpg"), 720)
                    }
                }
                ensureActive()
                if (path != requested) return@launch
                bitmaps.putAll(loaded)
                loaded.clear()
                build(model, onChange)
                updateSelection(model)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                clear()
                onError()
            } finally {
                loaded.values.forEach(Bitmap::recycle)
            }
        }
    }

    private fun build(model: SessionViewModel, onChange: () -> Unit) {
        val viewport = FrameLayout(context).apply {
            background = shape(CameraPalette.surface, 13)
            clipToOutline = true
        }
        preview = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
            .also { viewport.addView(it, FrameLayout.LayoutParams(-1, -1)) }
        holdButton = HoldOriginalButton(context, ::showPreview).apply {
            setText(R.string.enhance_hold_original)
            setTextColor(Color.WHITE)
            textSize = 12f
            isAllCaps = false
            background = RippleDrawable(ColorStateList.valueOf(0x33ffffff), shape(0xe81a1a1a.toInt(), 10, CameraPalette.muted), null)
        }.also {
            viewport.addView(it, FrameLayout.LayoutParams(-2, dp(48), Gravity.BOTTOM or Gravity.END).apply {
                setMargins(dp(8), dp(8), dp(8), dp(8))
            })
        }

        val picker = LinearLayout(context).apply { setPadding(dp(12), dp(12), dp(12), 0) }
        for ((index, style) in styles.withIndex()) {
            val tile = styleTile(style) {
                model.selectVariant(style)
                updateSelection(model)
                onChange()
            }
            tiles[style] = tile
            picker.addView(tile, LinearLayout.LayoutParams(0, dp(56), 1f).apply {
                if (index > 0) marginStart = dp(8)
            })
        }

        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(viewport, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(picker, LinearLayout.LayoutParams(-1, -2))
        }
        styleLabel = TextView(context).apply {
            gravity = Gravity.CENTER
            textSize = 14f
            setTextColor(Color.WHITE)
            setPadding(0, dp(8), 0, dp(6))
        }.also { panel.addView(it, LinearLayout.LayoutParams(-1, -2)) }
        host.addView(panel, FrameLayout.LayoutParams(-1, -1))
    }

    private fun styleTile(style: String, onClick: () -> Unit) = ImageButton(context).apply {
        val icon = when (style) {
            "natural" -> R.drawable.ic_enhance_natural
            "vivid" -> R.drawable.ic_enhance_vivid
            "cinematic" -> R.drawable.ic_enhance_cinematic
            else -> R.drawable.ic_enhance_original
        }
        contentDescription = name(style)
        setImageResource(icon)
        scaleType = ImageView.ScaleType.CENTER
        imageTintList = ColorStateList.valueOf(Color.WHITE)
        val fill = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_selected), shape(0xff303030.toInt(), 10, Color.WHITE, 2))
            addState(intArrayOf(android.R.attr.state_focused), shape(CameraPalette.control, 10, CameraPalette.muted, 2))
            addState(intArrayOf(), shape(CameraPalette.control, 10, CameraPalette.outline))
        }
        background = RippleDrawable(ColorStateList.valueOf(0x33ffffff), fill, null)
        setPadding(0, 0, 0, 0)
        setOnClickListener { onClick() }
    }

    private fun updateSelection(model: SessionViewModel) {
        selectedStyle = model.selectedStyle
        for ((style, tile) in tiles) {
            tile.isSelected = style == selectedStyle
            tile.isEnabled = !model.saving
        }
        holdButton?.visibility = if (selectedStyle == "original") View.GONE else View.VISIBLE
        showPreview(holdButton?.isPressed == true)
    }

    private fun showPreview(holdingOriginal: Boolean) {
        val style = if (holdingOriginal) "original" else selectedStyle
        preview?.setImageBitmap(bitmaps[style])
        preview?.contentDescription = name(style)
        styleLabel?.text = if (holdingOriginal) context.getString(R.string.enhance_original_preview) else name(style)
    }

    private fun name(style: String): String = context.getString(when (style) {
        "natural" -> R.string.enhance_natural
        "vivid" -> R.string.enhance_vivid
        "cinematic" -> R.string.enhance_cinematic
        else -> R.string.photo_original
    })

    private fun shape(fill: Int, radius: Int, stroke: Int? = null, strokeWidth: Int = 1) =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(radius).toFloat()
            if (stroke != null) setStroke(dp(strokeWidth), stroke)
        }

    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()

    fun clear() {
        job?.cancel()
        job = null
        path = null
        host.removeAllViews()
        preview?.setImageDrawable(null)
        preview = null
        holdButton = null
        styleLabel = null
        tiles.clear()
        bitmaps.values.forEach(Bitmap::recycle)
        bitmaps.clear()
    }
}

/** The held preview is transient and never updates the selected style used for export. */
private class HoldOriginalButton(context: Context, private val onHold: (Boolean) -> Unit) :
    AppCompatButton(context, null, android.R.attr.buttonStyle) {
    private var pointerId = -1

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pointerId = event.getPointerId(0)
                parent?.requestDisallowInterceptTouchEvent(true)
                setHolding(true)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                if (event.getPointerId(event.actionIndex) == pointerId) release()
            }
            MotionEvent.ACTION_CANCEL -> release()
        }
        return true
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (!isEnabled || !isConfirmationKey(keyCode)) return super.onKeyDown(keyCode, event)
        if (event.repeatCount == 0) setHolding(true)
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (!isConfirmationKey(keyCode)) return super.onKeyUp(keyCode, event)
        release()
        return true
    }

    override fun onFocusChanged(focused: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(focused, direction, previouslyFocusedRect)
        if (!focused) release()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (!hasWindowFocus) release()
    }

    override fun onDetachedFromWindow() {
        release()
        super.onDetachedFromWindow()
    }

    private fun release() {
        pointerId = -1
        setHolding(false)
    }

    private fun setHolding(holding: Boolean) {
        if (isPressed == holding) return
        isPressed = holding
        onHold(holding)
    }

    private fun isConfirmationKey(keyCode: Int) = when (keyCode) {
        KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_BUTTON_A -> true
        else -> false
    }
}
