/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate.ui.camera

import android.content.Context
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.ViewConfiguration
import android.view.animation.Animation
import android.view.animation.TranslateAnimation
import android.widget.*
import androidx.camera.view.PreviewView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import edu.wisc.cameramate.R
import edu.wisc.cameramate.domain.model.CameraSuggestion
import edu.wisc.cameramate.domain.model.FocusPoint
import edu.wisc.cameramate.ui.viewmodel.SessionViewModel
import edu.wisc.cameramate.ui.viewmodel.ScoringState
import java.util.Locale

class CameraScreen(context: Context) : LinearLayout(context) {
    val preview = PreviewView(context).apply {
        scaleType = PreviewView.ScaleType.FILL_CENTER
        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        contentDescription = "Live camera preview"
    }
    val photo = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
    private val heading = label("CameraMate", 23).apply { setTypeface(typeface, Typeface.BOLD) }
    private val badge = label("", 12)
    private val scoreTitle = label("", 10).apply { setTypeface(typeface, Typeface.BOLD) }
    private val scoreValue = label("", 24).apply { setTypeface(typeface, Typeface.BOLD) }
    private val scoreBand = label("", 12)
    private val scoreDimensions = label("", 12)
    private val scorePriority = label("", 13)
    private val scoreDisclosure = label("", 11)
    private val scoreToggle = label("", 12)
    private var scoreDetailsExpanded = false
    private val scoreDetails = LinearLayout(context).apply {
        orientation = VERTICAL
        addView(scoreDisclosure, LayoutParams(-1, -2))
    }

    /* Generated with the assistance of Anthropic Claude */
    // The one-tap camera fix lives on the score card so it does not add another swipe action.
    private val fixButton = button("", true) { currentEvents?.fix?.invoke() }.apply {
        textSize = 13f
        minHeight = dp(40)
        minimumHeight = dp(40)
    }
    private val scoreCard = LinearLayout(context).apply {
        orientation = VERTICAL
        setPadding(dp(10), dp(8), dp(10), dp(8))
        background = GradientDrawable().apply {
            setColor(Color.argb(140, 14, 20, 24))
            setStroke(dp(1), Color.argb(45, 229, 237, 240))
            cornerRadius = dp(12).toFloat()
        }
        val header = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(scoreValue, LayoutParams(-2, -2))
            addView(
                LinearLayout(context).apply {
                    orientation = VERTICAL
                    addView(scoreTitle, LayoutParams(-1, -2))
                    addView(scoreBand, LayoutParams(-1, -2))
                },
                LayoutParams(0, -2, 1f).apply {
                    leftMargin = dp(8)
                    rightMargin = dp(8)
                }
            )
            addView(scoreToggle, LayoutParams(-2, -2))
        }
        addView(header, LayoutParams(-1, -2))
        addView(scoreDimensions, LayoutParams(-1, -2).apply { topMargin = dp(3) })
        addView(scorePriority, LayoutParams(-1, -2).apply { topMargin = dp(4) })
        addView(fixButton, LayoutParams(-1, dp(40)).apply { topMargin = dp(6) })
        addView(scoreDetails, LayoutParams(-1, -2).apply { topMargin = dp(6) })
        listOf(scoreTitle, scoreValue, scoreBand, scoreDimensions, scorePriority, scoreDisclosure, scoreToggle).forEach {
            it.setShadowLayer(dp(2).toFloat(), 0f, dp(1).toFloat(), Color.BLACK)
        }
        isFocusable = true
        setOnClickListener {
            scoreDetailsExpanded = !scoreDetailsExpanded
            renderScoreDetails()
        }
    }
    private var statusDetails = ""
    private var statusSummary = ""
    private val message = label("", 12).apply {
        setOnClickListener {
            AlertDialog.Builder(context)
                .setTitle(R.string.camera_status_title)
                .setMessage(statusDetails)
                .setPositiveButton(android.R.string.ok, null)
                .show()
        }
    }
    private val actionPages = label("", 11).apply { gravity = Gravity.CENTER }
    private val actionPager = SwipeActionPager(context).apply {
        onPageChanged = { updateActionPages() }
    }
    private val actionRow = LinearLayout(context).apply {
        orientation = VERTICAL
        addView(actionPager, LayoutParams(-1, dp(48)))
        addView(actionPages, LayoutParams(-1, dp(18)))
    }
    private var actionMode = ""
    private val guidanceModes = LinearLayout(context)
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
            view.setPadding(dp(8) + safe.left, dp(4) + safe.top, dp(8) + safe.right, dp(4) + safe.bottom)
            insets
        }
        addView(heading, LayoutParams(-1, dp(36)))
        addView(badge, LayoutParams(-1, dp(20)))
        addView(guidanceModes, LayoutParams(-1, dp(48)).apply { bottomMargin = dp(4) })
        frame.setBackgroundColor(Color.BLACK)
        frame.addView(preview, FrameLayout.LayoutParams(-1, -1))
        frame.addView(photo, FrameLayout.LayoutParams(-1, -1))
        frame.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        frame.addView(
            scoreCard,
            FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply {
                leftMargin = dp(8)
                topMargin = dp(8)
                rightMargin = dp(8)
            }
        )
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
        footer.addView(actionRow, LayoutParams(-1, -2).apply { topMargin = dp(8) })
        footer.addView(message, LayoutParams(-1, dp(28)))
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
        val railHeight = 104 + (if (tabs.visibility == VISIBLE) 56 else 0)
        rail.layoutParams = if (wide) LayoutParams(dp(300), -1) else LayoutParams(-1, dp(railHeight))
    }

    fun render(model: SessionViewModel, busy: Boolean, ready: Boolean, scoringState: ScoringState, events: Events) {
        val hasPhoto = model.original != null
        val hasEdit = model.adjusted != null
        val live = !hasPhoto || model.liveResult
        val nextActionMode = when {
            busy -> "busy-$live"
            !hasPhoto -> "camera"
            live -> "camera-with-photo"
            else -> "photo"
        }
        val previousPage = if (actionMode == nextActionMode) actionPager.displayedChild else 0
        actionMode = nextActionMode
        currentEvents = events
        gesturesEnabled = live && ready && !busy
        zoomAtGesture = model.desiredCamera.zoomRatio
        cameraControls.visibility = if (live) VISIBLE else GONE
        cameraControls.render(model, gesturesEnabled, events)
        overlay.visibility = if (live) VISIBLE else GONE
        overlay.grid = model.grid
        renderPresentation(model, busy, ready, hasEdit, live)
        renderProgress(busy, scoringState == ScoringState.Loading && (model.original != null && !model.liveResult || !model.liveGuidance))
        renderScore(model, busy, ready, live)
        renderGuidanceModes(model, busy, events, live)
        renderTabs(model, busy, events, hasPhoto, hasEdit, live)
        updateLayout(body.orientation == HORIZONTAL)
        actionPager.removeAllViews()
        when {
            busy -> busyActions(model, live, events)
            !hasPhoto -> {
                action(if (ready) "Take photo" else "Enable camera", true, events.capture)
                guidanceAction(model, ready, events)
                action("AI compose", false, events.compose).isEnabled = ready
                action("Choose photo", false, events.choose)
                if (model.hasRecentPhoto) action("Resume last photo", false, events.resume)
            }
            live -> {
                action(if (ready) "Take photo" else "Start camera", true, events.capture)
                guidanceAction(model, ready, events)
                action("AI compose", false, events.compose).isEnabled = ready
                action("Back to photo", false) { events.compare(model.showAdjusted) }
            }
            else -> resultActions(model, hasEdit, events)
        }
        actionPager.selectPage(previousPage)
        updateActionPages()
    }

    private fun busyActions(model: SessionViewModel, live: Boolean, events: Events) {
        action(if (model.saving) "Saving..." else "Cancel", live, events.cancel).isEnabled = !model.saving
    }

    private fun updateActionPages() {
        actionPages.text = (0 until actionPager.childCount).joinToString("  ") {
            if (it == actionPager.displayedChild) "●" else "○"
        }
        actionPager.contentDescription = context.getString(
            R.string.camera_action_pages, actionPager.displayedChild + 1, actionPager.childCount
        )
        message.text = context.getString(
            R.string.camera_status_summary, actionPager.currentView?.tag as? String ?: statusSummary
        )
    }

    private fun renderPresentation(model: SessionViewModel, busy: Boolean, ready: Boolean, hasEdit: Boolean, live: Boolean) {
        heading.text = if (live) "CameraMate" else "Your photo"
        photo.visibility = if (live) GONE else VISIBLE
        // Keep the preview surface laid out while hidden so controls can complete before showing it.
        preview.alpha = if (live) 1f else 0f
        badge.text = when {
            live && !ready -> "Camera unavailable  ·  Choose a photo or enable camera"
            live -> context.getString(
                R.string.guidance_camera_badge,
                context.getString(if (model.liveGuidance) R.string.guidance_live else R.string.guidance_manual),
                model.desiredCamera.zoomRatio,
                model.desiredCamera.exposureEv
            )
            model.showAdjusted && hasEdit -> "Enhanced photo"
            else -> context.getString(R.string.photo_original)
        }
        statusDetails = listOf(
            if (live) model.focusStatus else "",
            model.message,
            if (live) model.composeAdvice else model.suggestion
        ).filter { it.isNotBlank() }.joinToString("\n\n")
        message.maxLines = 1
        message.ellipsize = TextUtils.TruncateAt.END
        statusSummary = when {
            busy || live && !ready -> model.message
            live && model.liveGuidancePaused && model.liveGuidance -> context.getString(R.string.guidance_paused_status)
            live && model.liveGuidance -> context.getString(R.string.guidance_live_status)
            model.message == context.getString(R.string.score_view_done) ||
                model.message == context.getString(R.string.score_photo_done) -> context.getString(R.string.camera_score_status)
            !live && model.suggestion.isNotBlank() -> model.suggestion
            !live && model.message.startsWith("Original saved to Photos.") -> context.getString(R.string.photo_saved_status)
            !live && model.message.startsWith("Ready to enhance.") -> context.getString(R.string.photo_ready_status)
            live && model.composeAdvice.isNotBlank() -> model.composeAdvice
            model.message.startsWith("Camera ready.") || model.message == "Find your next frame." -> context.getString(R.string.camera_ready_status)
            else -> model.message
        }
        message.setPadding(dp(4), dp(2), dp(4), dp(2))
    }

    private fun renderProgress(busy: Boolean, requestedScore: Boolean) {
        progress.visibility = if (busy || requestedScore) VISIBLE else GONE
    }

    /* Generated with the assistance of Anthropic Claude */
    private fun renderScore(model: SessionViewModel, busy: Boolean, ready: Boolean, live: Boolean) {
        val score = model.shotScore?.takeIf { it.forPhoto != live }
        val current = score != null && model.scoredCamera == model.desiredCamera
        overlay.showTarget(score?.targetBox?.takeIf { live && current }, context.getString(R.string.score_target_label))
        scoreCard.visibility = if (score == null) GONE else VISIBLE
        if (score == null) {
            scoreDetailsExpanded = false
            fixButton.visibility = GONE
            return
        }
        scoreTitle.text = context.getString(if (score.forPhoto) R.string.score_photo_title else R.string.score_view_title)
        scoreValue.text = String.format(Locale.US, context.getString(R.string.score_value), score.overall)
        scoreBand.text = ScoreText.band(context, score.overall)
        scoreDimensions.text = String.format(
            Locale.US,
            context.getString(R.string.score_dimensions),
            score.lighting,
            score.composition,
            score.framing
        )
        scorePriority.text = ScoreText.startHere(context, score)
        scoreDisclosure.text = ScoreText.details(context, score).joinToString("\n")
        scoreCard.contentDescription = listOf(scoreTitle.text, scoreValue.text, scoreBand.text, scoreDimensions.text, scorePriority.text)
            .joinToString(". ")
        renderFixButton(model, score.camera?.takeIf { live && current && !it.isEmpty }, live, ready && !busy)
        renderScoreDetails()
    }

    /** One button, two states: apply the latest supported suggestion, or undo the fix that is active. */
    private fun renderFixButton(model: SessionViewModel, suggestion: CameraSuggestion?, live: Boolean, enabled: Boolean) {
        val before = model.fixBefore
        fixButton.visibility = if (live && (before != null || suggestion != null)) VISIBLE else GONE
        fixButton.text = when {
            before != null -> ScoreText.undoAction(context, before)
            suggestion != null -> ScoreText.fixAction(context, suggestion)
            else -> ""
        }
        fixButton.isEnabled = enabled
    }

    private fun renderScoreDetails() {
        scoreDetails.visibility = if (scoreDetailsExpanded) VISIBLE else GONE
        scoreToggle.text = context.getString(if (scoreDetailsExpanded) R.string.score_less else R.string.score_details)
    }

    private fun renderGuidanceModes(model: SessionViewModel, busy: Boolean, events: Events, live: Boolean) {
        guidanceModes.removeAllViews()
        guidanceModes.visibility = if (live) VISIBLE else GONE
        if (!live) return
        listOf(false, true).forEach { liveMode ->
            guidanceModes.addView(
                button(
                    context.getString(if (liveMode) R.string.guidance_live else R.string.guidance_manual),
                    model.liveGuidance == liveMode
                ) { events.mode(liveMode) }.apply {
                    isEnabled = !busy
                    isSelected = model.liveGuidance == liveMode
                },
                LayoutParams(0, -1, 1f).apply {
                    if (liveMode) leftMargin = dp(4) else rightMargin = dp(4)
                }
            )
        }
    }

    private fun guidanceAction(model: SessionViewModel, ready: Boolean, events: Events) {
        val label = when {
            model.liveGuidancePaused && model.liveGuidance -> R.string.guidance_resume
            model.liveGuidance -> R.string.guidance_pause
            model.shotScore?.forPhoto == false -> R.string.guidance_score_again
            else -> R.string.guidance_score_view
        }
        val click = if (model.liveGuidance) events.pauseGuidance else events.score
        action(context.getString(label), false, click).isEnabled = ready
    }

    private fun renderTabs(model: SessionViewModel, busy: Boolean, events: Events, hasPhoto: Boolean, hasEdit: Boolean, live: Boolean) {
        tabs.removeAllViews()
        tabs.visibility = if (hasPhoto) VISIBLE else GONE
        if (hasPhoto) {
            tab(context.getString(R.string.photo_original), !live && !model.showAdjusted, busy) { events.compare(false) }
            if (hasEdit) tab(context.getString(R.string.photo_enhanced), !live && model.showAdjusted, busy) { events.compare(true) }
            tab(context.getString(R.string.photo_live_camera), live, busy, events.live)
        }
    }

    private fun resultActions(model: SessionViewModel, hasEdit: Boolean, events: Events) {
        action(
            context.getString(
                if (model.shotScore?.forPhoto == true) R.string.guidance_score_again
                else R.string.guidance_score_photo
            ),
            false,
            events.score
        )
        if (!hasEdit) {
            action("Enhance photo", true, events.enhance).tag = context.getString(R.string.photo_enhance_notice)
        } else {
            val selected = if (model.showAdjusted) "enhanced" else "original"
            val saved = if (model.showAdjusted) model.savedEnhanced else model.savedOriginal
            val savedLabel = if (model.imported && !model.showAdjusted) "Original file kept" else "Saved to Photos"
            action(if (saved) savedLabel else "Save $selected", true, events.save).isEnabled = !saved
        }
        action(if (model.imported) "Choose another" else "Take another", false, events.next)
        if (!hasEdit && !model.savedOriginal) action("Save original", false, events.save)
    }

    private fun tab(text: String, selected: Boolean, busy: Boolean, click: () -> Unit) {
        tabs.addView(button(text, selected, click).apply { isEnabled = !busy }, LayoutParams(0, -1, 1f))
    }
    private fun action(text: String, primary: Boolean, click: () -> Unit) = button(text, primary, click).also {
        actionPager.addView(it, FrameLayout.LayoutParams(-1, -1))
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
        val score: () -> Unit,
        val mode: (Boolean) -> Unit,
        val pauseGuidance: () -> Unit,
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
        val reset: () -> Unit,
        val fix: () -> Unit
    )
}

/* Generated with the assistance of OpenAI Codex */
private class SwipeActionPager(context: Context) : ViewFlipper(context) {
    var onPageChanged: () -> Unit = {}
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = kotlin.math.abs(event.x - downX)
                return childCount > 1 && dx > touchSlop && dx > kotlin.math.abs(event.y - downY)
            }
        }
        return false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_UP) {
            val distance = event.x - downX
            if (kotlin.math.abs(distance) > touchSlop * 2) {
                val direction = if (distance < 0) 1 else -1
                val next = (displayedChild + direction).coerceIn(0, (childCount - 1).coerceAtLeast(0))
                if (next != displayedChild) {
                    inAnimation = slide(direction.toFloat(), 0f)
                    outAnimation = slide(0f, -direction.toFloat())
                    displayedChild = next
                    onPageChanged()
                }
            }
        }
        return true
    }

    fun selectPage(page: Int) {
        inAnimation = null
        outAnimation = null
        displayedChild = page.coerceIn(0, (childCount - 1).coerceAtLeast(0))
    }

    private fun slide(from: Float, to: Float) = TranslateAnimation(
        Animation.RELATIVE_TO_PARENT, from, Animation.RELATIVE_TO_PARENT, to,
        Animation.RELATIVE_TO_PARENT, 0f, Animation.RELATIVE_TO_PARENT, 0f
    ).apply { duration = 160 }
}
