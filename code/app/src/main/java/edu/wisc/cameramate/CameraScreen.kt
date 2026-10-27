/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.widget.*
import androidx.camera.view.PreviewView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

class CameraScreen(context: Context) : LinearLayout(context) {
    val preview = PreviewView(context).apply {
        scaleType = PreviewView.ScaleType.FIT_CENTER
        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        contentDescription = "Live camera preview"
    }
    val photo = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
    private val heading = label("CameraMate", 23).apply { setTypeface(typeface, Typeface.BOLD) }
    private val badge = label("", 12)
    private val suggestion = label("", 15).apply {
        background = GradientDrawable().apply {
            setColor(Color.rgb(35, 44, 50))
            cornerRadius = dp(12).toFloat()
        }
    }
    private val message = label("", 13)
    private val actions = LinearLayout(context).apply { orientation = VERTICAL }
    private val tabs = LinearLayout(context)
    private val progress = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply { isIndeterminate = true }
    private val body = LinearLayout(context)
    private val rail = LinearLayout(context).apply { orientation = VERTICAL }
    private val footer = LinearLayout(context).apply { orientation = VERTICAL }
    private val frame = FrameLayout(context)
    val overlay = ViewfinderOverlay(context)
    private val cameraControls = CameraControls(context)
    private var currentEvents: Events? = null
    private var gesturesEnabled = false
    private var zoomAtGesture = 1.0
    private var gestureZoom = 1.0
    private var multiTouchGesture = false
    private val taps = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onSingleTapUp(e: MotionEvent): Boolean {
                if (gesturesEnabled && preview.width > 0 && preview.height > 0) {
                    currentEvents?.focus(FocusPoint((e.x / preview.width).toDouble(), (e.y / preview.height).toDouble()))
                    preview.performClick()
                }
                return true
            }
        }
    )
    private val pinch = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                gestureZoom = zoomAtGesture
                return gesturesEnabled
            }
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                gestureZoom *= detector.scaleFactor
                return true
            }
            override fun onScaleEnd(detector: ScaleGestureDetector) {
                if (gesturesEnabled) currentEvents?.zoom(gestureZoom)
            }
        }
    )

    init {
        orientation = VERTICAL
        setBackgroundColor(Color.rgb(14, 20, 24))
        ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(dp(16) + safe.left, dp(8) + safe.top, dp(16) + safe.right, dp(8) + safe.bottom)
            insets
        }
        addView(heading, LayoutParams(-1, dp(42)))
        addView(badge, LayoutParams(-1, dp(24)))
        frame.setBackgroundColor(Color.BLACK)
        frame.addView(preview, FrameLayout.LayoutParams(-1, -1))
        frame.addView(photo, FrameLayout.LayoutParams(-1, -1))
        frame.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        frame.addView(cameraControls, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        preview.setOnTouchListener { _, event ->
            if (gesturesEnabled) {
                if (event.actionMasked == MotionEvent.ACTION_DOWN) multiTouchGesture = false
                if (event.pointerCount > 1) multiTouchGesture = true
                pinch.onTouchEvent(event)
                if (!multiTouchGesture) taps.onTouchEvent(event)
            }
            true
        }
        footer.addView(progress, LayoutParams(-1, dp(3)))
        footer.addView(actions, LayoutParams(-1, -2))
        val advice = LinearLayout(context).apply {
            orientation = VERTICAL
            addView(suggestion, LayoutParams(-1, -2))
            addView(message, LayoutParams(-1, -2))
        }
        footer.addView(ScrollView(context).apply { addView(advice) }, LayoutParams(-1, 0, 1f))
        rail.addView(tabs, LayoutParams(-1, dp(48)).apply { topMargin = dp(8) })
        rail.addView(footer, LayoutParams(-1, 0, 1f))
        body.addView(frame)
        body.addView(rail)
        addView(body, LayoutParams(-1, 0, 1f))
        updateLayout(resources.configuration.screenWidthDp > resources.configuration.screenHeightDp)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w != oldw || h != oldh) updateLayout(w > h)
    }

    private fun updateLayout(wide: Boolean) {
        body.orientation = if (wide) HORIZONTAL else VERTICAL
        frame.layoutParams = if (wide) LayoutParams(0, -1, 1f) else LayoutParams(-1, 0, 1f)
        rail.layoutParams = if (wide) LayoutParams(dp(300), -1) else LayoutParams(-1, dp(264))
    }

    fun render(model: SessionModel, busy: Boolean, ready: Boolean, events: Events) {
        val hasPhoto = model.original != null
        val hasEdit = model.adjusted != null
        val live = !hasPhoto || model.liveResult
        currentEvents = events
        gesturesEnabled = live && ready && !busy
        zoomAtGesture = model.desiredCamera.zoomRatio
        cameraControls.visibility = if (live) VISIBLE else GONE
        cameraControls.render(model, gesturesEnabled, events)
        overlay.visibility = if (live) VISIBLE else GONE
        overlay.grid = model.grid
        renderPresentation(model, busy, ready, hasPhoto, hasEdit, live)
        renderTabs(model, busy, ready, events, hasPhoto, hasEdit, live)
        actions.removeAllViews()
        when {
            busy -> busyActions(model, live, events)
            !hasPhoto -> {
                action(if (ready) "Take photo" else "Enable camera", true, events.capture)
                action("AI compose", false, events.compose).isEnabled = ready
                action("Choose photo", false, events.choose)
                if (model.hasRecentPhoto) action("Resume last photo", false, events.resume)
            }
            live -> {
                action(if (ready) "Take photo" else "Start camera", true, events.capture)
                action("AI compose", false, events.compose).isEnabled = ready
                action("Back to photo", false) { events.compare(model.showAdjusted) }
            }
            else -> resultActions(model, hasEdit, events)
        }
    }

    private fun busyActions(model: SessionModel, live: Boolean, events: Events) {
        if (live) action("AI compose · Working...", false, events.compose).isEnabled = false
        action(if (model.saving) "Saving..." else "Cancel", false, events.cancel).isEnabled = !model.saving
    }

    private fun renderPresentation(model: SessionModel, busy: Boolean, ready: Boolean, hasPhoto: Boolean, hasEdit: Boolean, live: Boolean) {
        heading.text = if (hasPhoto) "Your photo" else "CameraMate"
        photo.visibility = if (live) GONE else VISIBLE
        // Keep the preview surface laid out while hidden so controls can complete before showing it.
        preview.alpha = if (live) 1f else 0f
        badge.text = when {
            live && !ready -> "Camera unavailable  ·  Choose a photo or enable camera"
            live -> "Live camera  ·  ${"%.1f".format(model.desiredCamera.zoomRatio)}x  ·  ${"%+.1f".format(model.desiredCamera.exposureEv)} EV"
            model.showAdjusted && hasEdit -> "Enhanced photo"
            else -> "Original photo"
        }
        suggestion.text = if (live) model.composeAdvice else model.suggestion
        suggestion.visibility = if (suggestion.text.isBlank()) GONE else VISIBLE
        suggestion.setPadding(dp(12), dp(10), dp(12), dp(10))
        message.text = if (live) "${model.focusStatus}\n${model.message}" else model.message
        message.setPadding(dp(4), dp(6), dp(4), dp(8))
        progress.visibility = if (busy) VISIBLE else GONE
    }

    private fun renderTabs(model: SessionModel, busy: Boolean, ready: Boolean, events: Events, hasPhoto: Boolean, hasEdit: Boolean, live: Boolean) {
        tabs.removeAllViews()
        tabs.visibility = if (hasPhoto) VISIBLE else GONE
        if (hasPhoto) {
            tab("Original", !live && !model.showAdjusted, busy) { events.compare(false) }
            if (hasEdit) tab("Enhanced", !live && model.showAdjusted, busy) { events.compare(true) }
            if (!model.imported) tab(if (ready) "Live camera" else "Start camera", live, busy, events.live)
        }
    }

    private fun resultActions(model: SessionModel, hasEdit: Boolean, events: Events) {
        if (!hasEdit) {
            action("Enhance photo", true, events.enhance)
            actions.addView(label("Enhance sends this photo for AI editing. Your original stays safe.", 11))
        } else {
            val selected = if (model.showAdjusted) "enhanced" else "original"
            val saved = if (model.showAdjusted) model.savedEnhanced else model.savedOriginal
            val savedLabel = if (model.imported && !model.showAdjusted) "Original file kept" else "Saved to Photos"
            action(if (saved) savedLabel else "Save $selected", true, events.save).isEnabled = !saved
        }
        val row = LinearLayout(context)
        row.addView(button(if (model.imported) "Choose another" else "Take another", false, events.next), LayoutParams(0, dp(48), 1f))
        if (!hasEdit && !model.savedOriginal) row.addView(button("Save original", false, events.save), LayoutParams(0, dp(48), 1f))
        actions.addView(row)
    }

    private fun tab(text: String, selected: Boolean, busy: Boolean, click: () -> Unit) {
        tabs.addView(button(text, selected, click).apply { isEnabled = !busy }, LayoutParams(0, -1, 1f))
    }
    private fun action(text: String, primary: Boolean, click: () -> Unit) = button(text, primary, click).also {
        actions.addView(it, LayoutParams(-1, dp(48)).apply { bottomMargin = dp(4) })
    }
    private fun button(text: String, primary: Boolean, click: () -> Unit) = Button(context).apply {
        this.text = text
        isAllCaps = false
        textSize = 14f
        setTextColor(if (primary) Color.rgb(12, 32, 30) else Color.WHITE)
        background = GradientDrawable().apply {
            setColor(if (primary) Color.rgb(127, 224, 200) else Color.rgb(35, 44, 50))
            cornerRadius = dp(18).toFloat()
        }
        setOnClickListener { click() }
    }
    private fun label(text: String, size: Int) = TextView(context).apply {
        this.text = text
        textSize = size.toFloat()
        setTextColor(Color.rgb(229, 237, 240))
        gravity = Gravity.CENTER_VERTICAL
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    data class Events(
        val capture: () -> Unit,
        val compose: () -> Unit,
        val zoom: (Double) -> Unit,
        val exposure: (Double) -> Unit,
        val focus: (FocusPoint) -> Unit,
        val flip: () -> Unit,
        val flash: () -> Unit,
        val grid: () -> Unit,
        val choose: () -> Unit,
        val enhance: () -> Unit,
        val compare: (Boolean) -> Unit,
        val live: () -> Unit,
        val save: () -> Unit,
        val next: () -> Unit,
        val resume: () -> Unit,
        val cancel: () -> Unit,
        val reset: () -> Unit
    )
}
