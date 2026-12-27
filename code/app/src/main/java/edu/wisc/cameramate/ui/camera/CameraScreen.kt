/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate.ui.camera

import android.app.AlertDialog
import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.ColorFilter
import android.graphics.drawable.Drawable
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.GestureDetector
import android.view.DragEvent
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.Animation
import android.view.animation.TranslateAnimation
import android.widget.*
import androidx.camera.view.PreviewView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import edu.wisc.cameramate.R
import edu.wisc.cameramate.data.local.AnalysisHistoryEntity
import edu.wisc.cameramate.domain.model.CameraSuggestion
import edu.wisc.cameramate.domain.logic.CaptureMode
import edu.wisc.cameramate.domain.logic.RecordingFormat
import edu.wisc.cameramate.domain.logic.ComposeGuide
import edu.wisc.cameramate.domain.logic.FilmColumnEdge
import edu.wisc.cameramate.domain.model.FocusPoint
import edu.wisc.cameramate.domain.model.NormalizedBox
import edu.wisc.cameramate.domain.model.ShotScore
import edu.wisc.cameramate.image.FilmStock
import edu.wisc.cameramate.ui.CameraPalette
import edu.wisc.cameramate.ui.SpectrumDrawable
import edu.wisc.cameramate.ui.WalkInStyle
import edu.wisc.cameramate.ui.PhotoHandlingText
import edu.wisc.cameramate.ui.viewmodel.AiEngine
import edu.wisc.cameramate.ui.viewmodel.AiExplainState
import edu.wisc.cameramate.ui.viewmodel.ScoringState
import edu.wisc.cameramate.ui.viewmodel.SessionViewModel
import java.util.Locale

@Suppress("TooManyFunctions")
class CameraScreen(context: Context) : LinearLayout(context) {
    val preview = PreviewView(context).apply {
        scaleType = PreviewView.ScaleType.FILL_CENTER
        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        contentDescription = "Live camera preview"
    }
    val comparison = FrameLayout(context)
    private var enhancementSaveButton: Button? = null
    val beautifyHost = FrameLayout(context)
    val photo = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
    private val heading = label("CameraMate", 18).apply {
        setTypeface(typeface, Typeface.BOLD)
        maxLines = 1
        // Shrink instead of truncating when a narrow screen or a large system font leaves too little room.
        setAutoSizeTextTypeUniformWithConfiguration(10, 18, 1, TypedValue.COMPLEX_UNIT_SP)
    }
    private val header = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }

    /** T-39: scan mode belongs to Walk In, so its header is Walk In's title: its font and the gradient bar below. */
    private val scanHeading = LinearLayout(context).apply {
        visibility = GONE
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_VERTICAL
        addView(TextView(context).apply {
            text = context.getString(R.string.scan_title)
            setTypeface(WalkInStyle.font(context), Typeface.BOLD)
            textSize = 20f
            setTextColor(WalkInStyle.text)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            androidx.core.view.ViewCompat.setAccessibilityHeading(this, true)
        })
        addView(android.view.View(context).apply { background = SpectrumDrawable(animated = true) }, LayoutParams(dp(64), dp(4)).apply { topMargin = dp(3) })
    }
    private val badge = label("", 12)
    private val scoreTitle = label("", 11).apply { setTypeface(typeface, Typeface.BOLD) }
    private val scoreValue = label("", 24).apply { setTypeface(typeface, Typeface.BOLD) }
    private val scoreBand = label("", 11)
    private val scoreDimensions = label("", 12)
    private val scorePriority = label("", 13)
    private val expandedAdvice = label("", 13)
    private val scoreDisclosure = label("", 11)
    private val moveAdvice = label("", 12)
    private val cameraAdvice = label("", 12)

    /* Generated with the assistance of Anthropic Claude */
    // T-33: on-device Gemma tips in the expanded score card, and on the photo feedback page while it is open.
    private val aiTitle = label("", 10).apply { setTextColor(Color.rgb(140, 201, 217)) }
    private val aiText = label("", 13)
    private val aiButton = button("", false) { aiClick() }
    private var aiClick: () -> Unit = {}
    private var photoAiText: TextView? = null
    private var photoAiButton: Button? = null
    private val scoreToggle = object : android.view.View(context) {
        private val arrowPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = dp(2).toFloat()
            strokeCap = android.graphics.Paint.Cap.ROUND
            strokeJoin = android.graphics.Paint.Join.ROUND
        }
        private val arrow = android.graphics.Path()

        override fun onDraw(canvas: android.graphics.Canvas) {
            super.onDraw(canvas)
            val centerX = width / 2f
            val centerY = height / 2f
            val halfWidth = dp(7).toFloat()
            val halfHeight = 3.5f * resources.displayMetrics.density
            val outsideY = if (scoreDetailsExpanded) centerY - halfHeight else centerY + halfHeight
            val tipY = if (scoreDetailsExpanded) centerY + halfHeight else centerY - halfHeight
            arrow.apply {
                reset()
                moveTo(centerX - halfWidth, outsideY)
                lineTo(centerX, tipY)
                lineTo(centerX + halfWidth, outsideY)
            }
            canvas.drawPath(arrow, arrowPaint)
        }
    }.apply {
        background = GradientDrawable().apply {
            setColor(CameraPalette.control)
            shape = GradientDrawable.OVAL
        }
    }
    private val scoreStatus = label("", 13)
    private val retryScore = button("Try again", true) { currentEvents?.score?.invoke() }
    private val dismissScore: Button = button("Shoot without score", false) {
        scoreCardOpen = false
        scoreCard.visibility = GONE
    }
    private var scoreDetailsExpanded = false
    private var fixAvailable = false
    private var controlsOpen = false
    private var scoreCardOpen = false
    private var shownSource: String? = null
    private var shownGuidance: Boolean? = null
    private var currentScoringState: ScoringState = ScoringState.Idle
    private var scoreMatchesSource = false
    private val scoreDetails = LinearLayout(context).apply {
        orientation = VERTICAL
    }
    private val scoreBars = LinearLayout(context).apply { orientation = VERTICAL }
    private val errorActions = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        addView(retryScore, LayoutParams(0, dp(40), 1f).apply { rightMargin = dp(4) })
        addView(dismissScore, LayoutParams(0, dp(40), 1f).apply { leftMargin = dp(4) })
    }
    private val sheetScrim = android.view.View(context).apply {
        setBackgroundColor(Color.TRANSPARENT)
        visibility = GONE
        setOnClickListener {
            scoreDetailsExpanded = false
            renderScoreDetails()
        }
    }
    private val cloudButton = button("☁  Ask cloud AI", false) { currentEvents?.compose?.invoke() }.apply { textSize = 12f }
    private val expandedFix = button("", true) { currentEvents?.fix?.invoke() }.apply { textSize = 13f }

    /* Generated with the assistance of Anthropic Claude */
    // The one-tap camera fix lives on the score card so it does not add another swipe action.
    private val fixButton = button("", true) { currentEvents?.fix?.invoke() }.apply {
        textSize = 13f
        minHeight = dp(40)
        minimumHeight = dp(40)
    }
    private val scoreCard: LinearLayout = LinearLayout(context).apply {
        orientation = VERTICAL
        setPadding(dp(12), dp(9), dp(12), dp(9))
        background = GradientDrawable().apply {
            setColor(Color.argb(58, 40, 40, 40))
            setStroke(dp(1), Color.argb(64, 100, 100, 100))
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
                    addView(scorePriority, LayoutParams(-1, -2))
                },
                LayoutParams(0, -2, 1f).apply {
                    leftMargin = dp(8)
                    rightMargin = dp(8)
                }
            )
            addView(scoreToggle, LayoutParams(dp(38), dp(38)))
        }
        addView(header, LayoutParams(-1, -2))
        addView(expandedAdvice, LayoutParams(-1, -2).apply { topMargin = dp(5) })
        addView(scoreStatus, LayoutParams(-1, -2).apply { topMargin = dp(4) })
        addView(errorActions, LayoutParams(-1, dp(40)).apply { topMargin = dp(7) })
        addView(fixButton, LayoutParams(-1, dp(40)).apply { topMargin = dp(6) })
        scoreDetails.addView(aiTitle, LayoutParams(-1, dp(30)).apply { topMargin = dp(8) })
        scoreDetails.addView(aiText, LayoutParams(-1, -2))
        scoreDetails.addView(aiButton, LayoutParams(-1, dp(42)).apply { topMargin = dp(6) })
        scoreDetails.addView(scoreBars, LayoutParams(-1, -2).apply { topMargin = dp(14) })
        scoreDetails.addView(label("YOU MOVE", 10).apply { setTextColor(CameraPalette.muted) }, LayoutParams(-1, dp(30)))
        scoreDetails.addView(moveAdvice, LayoutParams(-1, -2))
        scoreDetails.addView(label("CAMERA CAN ADJUST", 10).apply { setTextColor(CameraPalette.muted) }, LayoutParams(-1, dp(30)))
        scoreDetails.addView(cameraAdvice, LayoutParams(-1, -2))
        scoreDetails.addView(android.view.View(context), LayoutParams(-1, 0, 1f))
        scoreDetails.addView(expandedFix, LayoutParams(-1, dp(44)).apply { topMargin = dp(10) })
        scoreDetails.addView(cloudButton, LayoutParams(-1, dp(42)).apply { topMargin = dp(8) })
        scoreDetails.addView(scoreDisclosure.apply { gravity = Gravity.CENTER }, LayoutParams(-1, dp(38)))
        addView(scoreDetails, LayoutParams(-1, 0, 1f).apply { topMargin = dp(6) })
        listOf(scoreTitle, scoreValue, scoreBand, scoreDimensions, scorePriority, scoreDisclosure).forEach {
            it.setShadowLayer(dp(2).toFloat(), 0f, dp(1).toFloat(), Color.BLACK)
        }
        scoreToggle.setOnClickListener {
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
    private val quickActions = FrameLayout(context)
    private var actionMode = ""
    private val guidanceModes = CameraModeStrip(context)

    /* Generated with the assistance of Anthropic Claude */
    // T-39: Photo | Video above the shutter, the recording timer, and scan mode's hint and fast-turn warning.
    private val captureModes = LinearLayout(context).apply { gravity = Gravity.CENTER }

    /** Scan mode records at 1x, so the zoom control is not shown. */
    private var zoomLocked = false
    private val recordChip = label("", 14).apply {
        visibility = GONE
        gravity = Gravity.CENTER
        setTypeface(typeface, Typeface.BOLD)
        setPadding(dp(12), 0, dp(12), 0)
        background = GradientDrawable().apply {
            setColor(Color.argb(170, 12, 12, 12))
            cornerRadius = dp(16).toFloat()
        }
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_NONE
    }
    /** T-39: scan mode's hint, as a Walk In card: its font, the advice in its text colour and the note muted. */
    private val scanHint = label("", 13).apply {
        visibility = GONE
        gravity = Gravity.START
        typeface = WalkInStyle.font(context)
        setTextColor(WalkInStyle.text)
        setLineSpacing(dp(2).toFloat(), 1f)
        setPadding(dp(16), dp(12), dp(16), dp(12))
        background = WalkInStyle.cardBackground(context, alpha = 215)
    }
    /** T-39: where the video just recorded went, with Open; it replaces the timer for a few seconds after Stop. */
    // Drawn like the camera's film chip: the same dark fill, accent outline, corners and text size.
    private val savedText = label("", 12)
    private val savedOpen = label("", 12).apply {
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(CameraPalette.accent)
        setPadding(dp(12), 0, 0, 0)
    }
    private val savedChip = LinearLayout(context).apply {
        visibility = GONE
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(12), 0, dp(12), 0)
        isClickable = true
        isFocusable = true
        background = GradientDrawable().apply {
            setColor(Color.argb(170, 12, 12, 12))
            setStroke(dp(1), CameraPalette.accent)
            cornerRadius = dp(16).toFloat()
        }
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        addView(savedText)
        addView(savedOpen)
    }
    private val turnWarning = label("", 17).apply {
        visibility = GONE
        gravity = Gravity.CENTER
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(Color.BLACK)
        setPadding(dp(16), dp(10), dp(16), dp(10))
        background = GradientDrawable().apply {
            setColor(CameraPalette.accent)
            cornerRadius = dp(14).toFloat()
        }
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_ASSERTIVE
    }
    private val tabs = LinearLayout(context)
    private val progress = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply { isIndeterminate = true }
    private val body = object : LinearLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            if (shownSource == "camera") {
                measureCameraLayout(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec), orientation == HORIZONTAL)
            }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }
    private val page = LinearLayout(context).apply {
        orientation = VERTICAL
        visibility = GONE
        setPadding(dp(16), dp(16), dp(16), dp(16))
    }
    private var pageTitle = ""
    private val rail = LinearLayout(context).apply { orientation = VERTICAL }
    private val footer = LinearLayout(context).apply { orientation = VERTICAL }
    // The center window defines the photograph. The taller preview can also show the scene behind the controls.
    val frame = FrameLayout(context)
    private val bandPaint = Paint().apply { color = Color.BLACK }
    private val bands = object : Drawable() {
        override fun draw(canvas: Canvas) {
            val cut = shotBounds()
            canvas.save()
            canvas.clipOutRect(cut)
            canvas.drawPaint(bandPaint)
            canvas.restore()
        }
        override fun setAlpha(alpha: Int) { bandPaint.alpha = alpha; invalidateSelf() }
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit
        @Deprecated("Deprecated in Android") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
    private var shadeAnimator: ValueAnimator? = null
    private var targetShade = -1

    private var lux = 0f
    private var stable = false
    private val settle = Runnable {
        settlePending = false
        stable = true
        updateShade()
    }

    fun setAmbientLight(value: Float) {
        lux = value
        updateShade()
    }

    fun resetSurround() {
        if (settlePending) removeCallbacks(settle)
        settlePending = false
        stable = false
        if (targetShade == 255 && bandPaint.alpha == 255) return
        shadeAnimator?.cancel()
        targetShade = 255
        bands.alpha = 255
    }

    fun observeMotion(moving: Boolean) {
        if (!isShown || isPageOpen || shownSource != "camera" ||
            preview.previewStreamState.value != PreviewView.StreamState.STREAMING) {
            resetSurround()
            return
        }
        if (moving) { resetSurround(); return }
        if (!stable && !settlePending) {
            settlePending = true
            postDelayed(settle, 280)
        }
    }

    private var settlePending = false

    // COMPATIBLE mode uses a TextureView. Sample a tiny copy only on phones without a light sensor.
    private val lightSample by lazy { Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888) }
    private val sampleScene = object : Runnable {
        override fun run() {
            if (!isPageOpen && shownSource == "camera" && preview.previewStreamState.value == PreviewView.StreamState.STREAMING) {
                val texture = (0 until preview.childCount).map { preview.getChildAt(it) }
                    .filterIsInstance<android.view.TextureView>().firstOrNull()
                val sample = texture?.getBitmap(lightSample)
                if (sample != null) {
                    var sum = 0f
                    for (y in 0 until 8) for (x in 0 until 8) {
                        val pixel = sample.getPixel(x, y)
                        sum += 0.2126f * Color.red(pixel) + 0.7152f * Color.green(pixel) + 0.0722f * Color.blue(pixel)
                    }
                    val luma = sum / (64f * 255f)
                    setAmbientLight(500f * luma * luma)
                }
            }
            postDelayed(this, 600)
        }
    }

    fun useSceneLight(enabled: Boolean) {
        removeCallbacks(sampleScene)
        if (enabled) post(sampleScene)
    }

    private fun updateShade() {
        val brightness = (kotlin.math.ln(1f + lux.coerceAtLeast(0f)) / kotlin.math.ln(501f)).coerceIn(0f, 1f)
        val target = if (stable && lux >= 1f) (215 - 140 * brightness).toInt() else 255
        if (kotlin.math.abs(target - targetShade) < 3) return
        targetShade = target
        shadeAnimator?.cancel()
        shadeAnimator = ValueAnimator.ofInt(bandPaint.alpha, target).apply {
            duration = if (target == 255) 160 else 550
            addUpdateListener { bands.alpha = it.animatedValue as Int }
            start()
        }
    }

    fun shotBounds() = android.graphics.Rect(frame.left + body.left, frame.top + body.top,
        frame.right + body.left, frame.bottom + body.top)

    fun toPreviewPoint(point: FocusPoint): FocusPoint {
        val rect = shotBounds()
        return FocusPoint((rect.left + point.x * rect.width()) / preview.width,
            (rect.top + point.y * rect.height()) / preview.height)
    }

    fun framedBitmap(): Bitmap? {
        val rect = shotBounds()
        val full = preview.bitmap ?: return null
        if (!rect.intersect(0, 0, full.width, full.height)) { full.recycle(); return null }
        val crop = Bitmap.createBitmap(full, rect.left, rect.top, rect.width(), rect.height())
        if (crop !== full) full.recycle()
        return crop
    }
    val overlay = ViewfinderOverlay(context)
    private val cameraControls = CameraControls(context)
    private val controlsPanel = LinearLayout(context).apply {
        orientation = VERTICAL
        setPadding(dp(12), dp(10), dp(12), dp(10))
        background = GradientDrawable().apply {
            setColor(CameraPalette.surface)
            cornerRadius = dp(14).toFloat()
            setStroke(dp(1), CameraPalette.outline)
        }
        visibility = GONE
    }
    private val zoomRow = CameraZoomControl(context)

    /* Generated with the assistance of Anthropic Claude */
    // T-34: film rolls. The column opens from the toolbar; a roll dropped on the viewfinder loads its look.
    private val filmPreview = FilmPreviewEffect(preview)
    private val filmOverlay = FilmOverlayView(context).apply { visibility = GONE }
    private val filmPicker = FilmRollPicker(context).apply {
        visibility = GONE
        onPick = { pickFilm(it, closeColumn = false) }
    }
    private val filmChip = label("", 12).apply {
        visibility = GONE
        setPadding(dp(12), 0, dp(10), 0)
        background = GradientDrawable().apply {
            setColor(Color.argb(170, 12, 12, 12))
            setStroke(dp(1), CameraPalette.accent)
            cornerRadius = dp(16).toFloat()
        }
        setOnClickListener { pickFilm(null, closeColumn = false) }
    }

    // The label turns with the icons; the dashed outline marks the whole viewfinder as the drop target.
    private val dropLabel = label("", 15).apply {
        gravity = Gravity.CENTER
        setTypeface(typeface, Typeface.BOLD)
        setShadowLayer(dp(2).toFloat(), 0f, dp(1).toFloat(), Color.BLACK)
    }
    private val dropHint = FrameLayout(context).apply {
        visibility = GONE
        background = GradientDrawable().apply {
            setColor(Color.argb(70, 0, 0, 0))
            setStroke(dp(3), CameraPalette.accent, dp(12).toFloat(), dp(8).toFloat())
            cornerRadius = dp(16).toFloat()
        }
        addView(dropLabel, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
    }
    private var filmOpen = false
    private var filmEdge: FilmColumnEdge? = null
    private var filmChipArea: ComposeGuide.Area? = null
    private var controlRotation = 0f
    private var targetRotation = 0f
    private var turnAnimator: ValueAnimator? = null

    fun setControlRotation(degrees: Float) {
        if (targetRotation == degrees) return
        targetRotation = degrees
        placeFilmColumn()
        turnAnimator?.cancel()
        val delta = ((degrees - controlRotation + 540f) % 360f) - 180f
        turnAnimator = ValueAnimator.ofFloat(controlRotation, controlRotation + delta).apply {
            duration = 220
            addUpdateListener {
                controlRotation = ((it.animatedValue as Float) + 360f) % 360f
                applyControlRotation()
            }
            start()
        }
    }

    private fun applyControlRotation() {
        for (i in 0 until cameraControls.childCount) cameraControls.getChildAt(i).rotation = controlRotation
        zoomRow.angle = controlRotation
        filmPicker.angle = controlRotation
        filmChip.rotation = controlRotation
        dropLabel.rotation = controlRotation
    }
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
                    currentEvents?.focus(FocusPoint((e.x / frame.width).toDouble(), (e.y / frame.height).toDouble()))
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
        setBackgroundColor(Color.BLACK)
        ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(safe.left, dp(4) + safe.top, safe.right, dp(4) + safe.bottom)
            insets
        }
        header.setPadding(dp(8), 0, dp(8), 0)
        rail.setPadding(dp(8), 0, dp(8), 0)
        header.addView(heading, LayoutParams(0, dp(48), 1f))
        header.addView(scanHeading, LayoutParams(0, dp(48), 1f))
        header.addView(cameraControls, LayoutParams(-2, dp(48)))
        addView(header, LayoutParams(-1, dp(48)))
        addView(badge, LayoutParams(-1, dp(18)).apply { bottomMargin = dp(4) })
        frame.background = GradientDrawable().apply {
            setColor(CameraPalette.surface)
            cornerRadius = dp(16).toFloat()
        }
        frame.clipToOutline = true
        clipChildren = false
        body.clipChildren = false
        header.translationZ = dp(1).toFloat()
        // The outer FrameLayout hosts the edge-to-edge preview below this control layout.
        preview.foreground = bands
        frame.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> bands.invalidateSelf() }
        frame.addView(photo, FrameLayout.LayoutParams(-1, -1))
        frame.addView(filmOverlay, FrameLayout.LayoutParams(-1, -1))
        frame.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        frame.addView(sheetScrim, FrameLayout.LayoutParams(-1, -1))
        frame.addView(
            controlsPanel,
            FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply {
                leftMargin = dp(8)
                rightMargin = dp(8)
                topMargin = dp(8)
            }
        )
        frame.addView(
            scoreCard,
            FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
                leftMargin = dp(8)
                bottomMargin = dp(46)
                rightMargin = dp(8)
            }
        )
        frame.addView(zoomRow, FrameLayout.LayoutParams(-1, -1))
        frame.addView(dropHint, FrameLayout.LayoutParams(-1, -1).apply { setMargins(dp(6), dp(6), dp(6), dp(6)) })
        frame.addView(filmChip, FrameLayout.LayoutParams(-2, dp(32), Gravity.TOP or Gravity.START))
        filmChip.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> placeFilmChip(animate = false) }
        frame.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> placeFilmChip(animate = false) }
        frame.addView(filmPicker)
        frame.addView(recordChip, FrameLayout.LayoutParams(-2, dp(32), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(10) })
        frame.addView(savedChip, FrameLayout.LayoutParams(-2, dp(32), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(10) })
        frame.addView(turnWarning, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER).apply { setMargins(dp(24), 0, dp(24), 0) })
        frame.addView(scanHint, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { setMargins(dp(16), 0, dp(16), dp(14)) })
        placeFilmColumn()
        frame.setOnDragListener { _, event -> onFilmDrag(event) }
        overlay.setOnTouchListener { _, event ->
            if (gesturesEnabled) {
                if (event.actionMasked == MotionEvent.ACTION_DOWN) multiTouchGesture = false
                if (event.pointerCount > 1) multiTouchGesture = true
                pinch.onTouchEvent(event)
                if (!multiTouchGesture) taps.onTouchEvent(event)
            }
            true
        }
        footer.addView(progress, LayoutParams(-1, dp(3)))
        footer.addView(guidanceModes, LayoutParams(-1, dp(38)).apply { bottomMargin = dp(8) })
        footer.addView(captureModes, LayoutParams(-1, dp(34)).apply { bottomMargin = dp(2) })
        footer.addView(quickActions, LayoutParams(-1, dp(70)))
        footer.addView(actionRow, LayoutParams(-1, -2).apply { topMargin = dp(8) })
        footer.addView(message, LayoutParams(-1, dp(22)))
        rail.addView(tabs, LayoutParams(-1, dp(48)).apply { topMargin = dp(8) })
        rail.addView(footer, LayoutParams(-1, 0, 1f))
        body.addView(frame)
        body.addView(rail)
        addView(body, LayoutParams(-1, 0, 1f))
        addView(page, LayoutParams(-1, 0, 1f))
        updateLayout(resources.configuration.screenWidthDp > resources.configuration.screenHeightDp)
    }

    private fun openPage(title: String) {
        resetSurround()
        setBackgroundColor(Color.BLACK)
        pageTitle = title
        restorePhoto()
        page.removeAllViews()
        photoAiText = null
        photoAiButton = null
        page.setPadding(dp(16), dp(16), dp(16), dp(16))
        header.visibility = GONE
        badge.visibility = GONE
        body.visibility = GONE
        page.visibility = VISIBLE
        page.addView(label(title, 24).apply { setTypeface(typeface, Typeface.BOLD) }, LayoutParams(-1, dp(58)))
    }

    fun closePage() {
        restorePhoto()
        photoAiText = null
        photoAiButton = null
        pageTitle = ""
        page.visibility = GONE
        header.visibility = VISIBLE
        badge.visibility = VISIBLE
        body.visibility = VISIBLE
    }
    val isPageOpen: Boolean get() = page.visibility == VISIBLE
    val isPermissionPage: Boolean get() = isPageOpen && pageTitle == "Camera access is off"
    val isPhotoPage: Boolean get() = isPageOpen && pageTitle == "Your photo"

    /* Generated with the assistance of Anthropic Claude */
    /** Closes the camera controls panel or the expanded score sheet; false when neither is open (#19). */
    fun closeOverlay(): Boolean = when {
        filmOpen -> {
            filmOpen = false
            filmPicker.visibility = GONE
            true
        }
        controlsOpen -> {
            controlsOpen = false
            controlsPanel.visibility = GONE
            true
        }
        scoreDetailsExpanded -> {
            scoreDetailsExpanded = false
            renderScoreDetails()
            true
        }
        else -> false
    }

    private fun restorePhoto() {
        if (photo.parent === frame) return
        (photo.parent as? ViewGroup)?.removeView(photo)
        frame.addView(photo, 0, FrameLayout.LayoutParams(-1, -1))
    }

    private fun movePhotoTo(container: FrameLayout) {
        (photo.parent as? ViewGroup)?.removeView(photo)
        container.addView(photo, FrameLayout.LayoutParams(-1, -1))
    }

    /* Generated with the assistance of Anthropic Claude */
    /** Shows the photo score's Better frame box over the photo, so the "Next time" advice has something to point at. */
    private fun addPhotoTarget(container: FrameLayout, box: edu.wisc.cameramate.domain.model.NormalizedBox) {
        container.addView(PhotoTargetView(context, photo, box, context.getString(R.string.score_target_label)), FrameLayout.LayoutParams(-1, -1))
    }

    private fun renderEnhancementEditor(model: SessionViewModel, events: Events) {
        val toolbar = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        val title = label(context.getString(R.string.photo_ai_enhance), 16).apply {
            gravity = Gravity.CENTER
            setTypeface(typeface, Typeface.BOLD)
            ViewCompat.setAccessibilityHeading(this, true)
        }
        toolbar.addView(FrameLayout(context).apply {
            addView(button(context.getString(android.R.string.cancel), false, events.closeEnhancement).apply {
                background = null
                minHeight = dp(48)
                isEnabled = !model.saving
            }, FrameLayout.LayoutParams(-2, -1, Gravity.START))
        }, LayoutParams(0, dp(48), 1f))
        toolbar.addView(title, LayoutParams(-2, dp(48)))
        toolbar.addView(FrameLayout(context).apply {
            val save = button("", true, events.save).apply { minHeight = dp(48) }
            enhancementSaveButton = save
            addView(save, FrameLayout.LayoutParams(-2, -1, Gravity.END))
        }, LayoutParams(0, dp(48), 1f))
        page.addView(toolbar, LayoutParams(-1, dp(48)).apply { bottomMargin = dp(8) })
        updateEnhancementSave(model)

        (comparison.parent as? ViewGroup)?.removeView(comparison)
        page.addView(comparison, LayoutParams(-1, 0, 1f))
        if (!model.saving && model.enhancementState.value == SessionViewModel.EnhancementStatus.SAVE_ERROR) {
            page.addView(label(context.getString(R.string.enhance_save_error), 13).apply {
                gravity = Gravity.CENTER
                accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
            }, LayoutParams(-1, -2))
        }
    }

    fun updateEnhancementSave(model: SessionViewModel) {
        enhancementSaveButton?.apply {
            setText(when {
                model.saving -> R.string.enhance_saving
                model.selectedSaved -> R.string.enhance_saved_short
                else -> R.string.enhance_save_short
            })
            val style = when (model.selectedStyle) {
                "natural" -> R.string.enhance_natural
                "vivid" -> R.string.enhance_vivid
                "cinematic" -> R.string.enhance_cinematic
                else -> R.string.photo_original
            }
            contentDescription = when {
                model.saving -> text
                model.selectedSaved -> context.getString(R.string.enhance_saved)
                else -> context.getString(R.string.enhance_save, context.getString(style))
            }
            isEnabled = !model.saving && !model.selectedSaved
        }
    }

    @Suppress("CyclomaticComplexMethod")
    private fun renderPhotoConfirmation(model: SessionViewModel, events: Events) {
        val editorTitle = when {
            model.beautifyStarted -> "AI Beautify"
            model.enhancementStarted -> "AI Enhance"
            else -> null
        }
        val previousScroll = (page.getChildAt(page.childCount - 1) as? ScrollView)
            ?.takeIf { isPhotoPage && it.tag == editorTitle }?.scrollY ?: 0
        openPage("Your photo")
        page.removeAllViews()
        page.setPadding(dp(8), dp(4), dp(8), dp(14))
        enhancementSaveButton = null
        if (!model.beautifyStarted && model.hasVariants) {
            renderEnhancementEditor(model, events)
            return
        }
        val top = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(
            label("‹", 27).apply {
                gravity = Gravity.CENTER
                setOnClickListener { events.live() }
                contentDescription = "Back to camera"
            },
            LayoutParams(dp(40), dp(42))
        )
        top.addView(label(editorTitle ?: "Your photo", 16).apply { setTypeface(typeface, Typeface.BOLD) }, LayoutParams(0, dp(42), 1f))
        val selectedSaved = when {
            model.beautifyStarted -> model.savedBeautified
            model.enhancementStarted -> model.selectedSaved
            else -> model.savedOriginal
        }
        top.addView(
            label(if (selectedSaved) "Saved" else "Not saved", 11).apply {
                gravity = Gravity.CENTER
                setTextColor(CameraPalette.accent)
                background = GradientDrawable().apply {
                    setColor(CameraPalette.surface)
                    cornerRadius = dp(20).toFloat()
                }
            },
            LayoutParams(dp(82), dp(28))
        )
        page.addView(top, LayoutParams(-1, dp(48)))

        val viewport = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                setColor(CameraPalette.surface)
                cornerRadius = dp(13).toFloat()
            }
            clipToOutline = true
        }
        when {
            model.beautifyStarted && model.hasBeautify -> {
                (beautifyHost.parent as? ViewGroup)?.removeView(beautifyHost)
                viewport.addView(beautifyHost, FrameLayout.LayoutParams(-1, -1))
            }
            else -> {
                movePhotoTo(viewport)
                model.shotScore?.takeIf { it.forPhoto }?.targetBox?.let { addPhotoTarget(viewport, it) }
            }
        }
        if (!model.beautifyStarted && !model.enhancementStarted) viewport.addView(scoreStrip(model, events), FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        page.addView(viewport, LayoutParams(-1, 0, 1f))
        if (editorTitle != null) {
            val controls = LinearLayout(context).apply {
                orientation = VERTICAL
                setPadding(dp(6), dp(12), dp(6), dp(8))
                dividerDrawable = GradientDrawable().apply {
                    setColor(Color.TRANSPARENT)
                    setSize(1, dp(10))
                }
                showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
            }
            val scroll = ScrollView(context).apply {
                tag = editorTitle
                addView(controls)
            }
            page.addView(scroll, LayoutParams(-1, 0, 0.8f))
            if (model.beautifyStarted) renderBeautifyResult(controls, model, events)
            else renderEnhancementResult(controls, model, events)
            if (previousScroll > 0) scroll.post { scroll.scrollTo(0, previousScroll) }
            return
        }
        val notice = if (model.imported) {
            "This photo stays in your library unless you choose to save an edit."
        } else {
            "Not in Photos yet. It stays in CameraMate until you save it or leave the app."
        }
        page.addView(
            label(notice, 11).apply {
                gravity = Gravity.CENTER
                setTextColor(CameraPalette.muted)
            },
            LayoutParams(-1, dp(34))
        )
        // T-33: AI tips for the photo just taken, under its score; renderAi fills them in.
        if (model.shotScore?.forPhoto == true) {
            photoAiText = label("", 13).apply { setPadding(dp(4), 0, dp(4), dp(6)) }.also { page.addView(it, LayoutParams(-1, -2)) }
            photoAiButton = button("", false, events.explain).also { page.addView(it, LayoutParams(-1, dp(44)).apply { bottomMargin = dp(8) }) }
            renderAi(model, events)
        }
        val actions = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        actions.addView(
            button(if (model.imported) "Choose another" else "↶  Retake", false) { events.next() },
            LayoutParams(0, dp(50), 1f).apply { rightMargin = dp(5) }
        )
        actions.addView(
            button(if (model.savedOriginal) "Saved to Photos" else "↓  Save to Photos", true, events.save)
                .apply { isEnabled = !model.savedOriginal },
            LayoutParams(0, dp(50), 1f).apply { leftMargin = dp(5) }
        )
        page.addView(actions, LayoutParams(-1, dp(52)))
        page.addView(editPair(model, events), LayoutParams(-1, dp(44)).apply { topMargin = dp(8) })
        page.addView(keepShooting(events), LayoutParams(-1, dp(48)))
    }

    @Suppress("NestedBlockDepth")
    private fun scoreStrip(model: SessionViewModel, events: Events): LinearLayout {
        val score = model.shotScore?.takeIf { it.forPhoto }
        return LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dp(10), dp(10), dp(10), dp(10))
            setBackgroundColor(CameraPalette.surface)
            if (score == null) {
                addView(button("☆  Score this photo", false, events.score), LayoutParams(-1, dp(48)))
            } else {
                val card = LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(10), dp(6), dp(10), dp(6))
                    background = GradientDrawable().apply {
                        setColor(Color.BLACK)
                        cornerRadius = dp(12).toFloat()
                    }
                }
                card.addView(label(String.format(Locale.US, "%.1f", score.overall), 25).apply { setTypeface(typeface, Typeface.BOLD) }, LayoutParams(-2, -1))
                card.addView(label("/10", 10), LayoutParams(dp(30), -1))
                card.addView(
                    label("${ScoreText.band(context, score.overall)}\n${ScoreText.startHere(context, score)}", 11).apply {
                        setTextColor(Color.WHITE)
                    },
                    LayoutParams(0, -1, 1f)
                )
                addView(card, LayoutParams(-1, dp(74)))
            }
        }
    }

    @Suppress("CyclomaticComplexMethod")
    private fun renderEnhancementResult(controls: LinearLayout, model: SessionViewModel, events: Events) {
        val status = when {
            model.saving -> R.string.enhance_saving
            model.enhancing -> R.string.enhance_loading
            model.enhancementState.value == SessionViewModel.EnhancementStatus.ERROR -> R.string.enhance_error
            model.enhancementState.value == SessionViewModel.EnhancementStatus.CANCELLED -> R.string.enhance_cancelled
            model.enhancementState.value == SessionViewModel.EnhancementStatus.SAVE_ERROR -> R.string.enhance_save_error
            else -> R.string.enhance_loading
        }
        controls.addView(label(context.getString(status), 14), LayoutParams(-1, -2))
        val pendingAction = if (model.enhancing) R.string.enhance_cancel else R.string.enhance_retry
        controls.addView(button(
            context.getString(pendingAction), false, if (model.enhancing) events.cancel else events.enhance
        ).apply { isEnabled = !model.saving })
        controls.addView(button(context.getString(R.string.photo_ai_beautify), false, events.beautify).apply {
            isEnabled = !model.saving && !model.hasBeautify && !model.beautifying
        })
        controls.addView(
            button(context.getString(R.string.enhance_another), false, events.next).apply { isEnabled = !model.saving },
            LayoutParams(-1, -2)
        )
    }

    private fun beautifyStatus(model: SessionViewModel): Int = when {
        model.saving -> R.string.beautify_saving
        model.beautifying -> R.string.beautify_running
        model.beautifyState.value == SessionViewModel.BeautifyStatus.ERROR -> R.string.beautify_error
        model.beautifyState.value == SessionViewModel.BeautifyStatus.CANCELLED -> R.string.beautify_cancelled
        model.beautifyState.value == SessionViewModel.BeautifyStatus.SAVE_ERROR -> R.string.beautify_save_error
        else -> R.string.beautify_ready
    }

    @Suppress("CyclomaticComplexMethod")
    private fun renderBeautifyResult(controls: LinearLayout, model: SessionViewModel, events: Events) {
        val status = beautifyStatus(model)
        controls.addView(label(context.getString(status), 14), LayoutParams(-1, -2))
        if (model.beautifyState.value == SessionViewModel.BeautifyStatus.ERROR && model.message.isNotBlank()) {
            controls.addView(label(model.message, 11).apply { setTextColor(CameraPalette.accent) }, LayoutParams(-1, -2))
        }
        if (model.hasBeautify && !model.beautifying) {
            controls.addView(
                label(context.getString(R.string.beautify_privacy), 10).apply {
                    gravity = Gravity.CENTER
                    setTextColor(CameraPalette.muted)
                },
                LayoutParams(-1, -2)
            )
        }
        controls.addView(
            button(
                if (model.savedBeautified) context.getString(R.string.beautify_saved) else context.getString(R.string.beautify_save),
                true,
                events.save
            ).apply {
                isEnabled = model.hasBeautify && model.beautifyState.value == SessionViewModel.BeautifyStatus.READY &&
                    !model.saving && !model.beautifying && !model.savedBeautified
            },
            LayoutParams(-1, -2)
        )
        if (!model.hasBeautify || model.beautifyState.value != SessionViewModel.BeautifyStatus.READY) {
            val retrySave = model.beautifyState.value == SessionViewModel.BeautifyStatus.SAVE_ERROR
            val retryLabel = when {
                retrySave -> R.string.beautify_save
                model.beautifying -> R.string.beautify_cancel
                else -> R.string.beautify_retry
            }
            val retryAction = when {
                retrySave -> events.save
                model.beautifying -> events.cancel
                else -> events.beautify
            }
            controls.addView(button(context.getString(retryLabel), false, retryAction).apply { isEnabled = !model.saving })
        }
        controls.addView(button(context.getString(R.string.photo_ai_enhance), false, events.enhance).apply {
            isEnabled = !model.saving && !model.hasVariants && !model.enhancing
        })
        controls.addView(
            button(context.getString(R.string.beautify_another), false, events.next)
                .apply { isEnabled = !model.saving && !model.beautifying },
            LayoutParams(-1, -2)
        )
    }

    private fun editPair(model: SessionViewModel, events: Events): LinearLayout = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        addView(
            button(context.getString(R.string.photo_ai_enhance), false, events.enhance).apply {
                isEnabled = !model.saving && !model.enhancing && !model.hasVariants
            },
            LayoutParams(0, dp(44), 1f).apply { rightMargin = dp(4) }
        )
        addView(
            button(context.getString(R.string.photo_ai_beautify), false, events.beautify).apply {
                isEnabled = !model.saving && !model.beautifying && !model.hasBeautify
            },
            LayoutParams(0, dp(44), 1f).apply { leftMargin = dp(4) }
        )
    }

    private fun keepShooting(events: Events): TextView = label("Keep shooting", 12).apply {
        gravity = Gravity.CENTER
        paintFlags = paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
        setOnClickListener { events.live() }
    }

    fun showWelcome(onGuidance: () -> Unit, onCameraOnly: () -> Unit) {
        openPage("CameraMate")
        page.removeAllViews()
        page.setPadding(dp(20), dp(24), dp(20), dp(20))
        page.addView(
            LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(
                    label("◎", 19).apply {
                        gravity = Gravity.CENTER
                        setTextColor(Color.BLACK)
                        background = GradientDrawable().apply {
                            setColor(CameraPalette.accent)
                            cornerRadius = dp(9).toFloat()
                        }
                    },
                    LayoutParams(dp(42), dp(42))
                )
                addView(label("CameraMate", 16).apply { setTypeface(typeface, Typeface.BOLD) }, LayoutParams(-2, dp(42)).apply { leftMargin = dp(12) })
            },
            LayoutParams(-1, dp(56))
        )
        page.addView(label("Get one tip before you take the shot", 25).apply { setTypeface(typeface, Typeface.BOLD) }, LayoutParams(-1, dp(98)))
        page.addView(label("◎    Manual", 15).apply { setTypeface(typeface, Typeface.BOLD) }, LayoutParams(-1, dp(30)))
        page.addView(
            label("        Tap Score to rate one view and see the one\n        thing to fix first.", 12).apply {
                setTextColor(CameraPalette.muted)
            },
            LayoutParams(-1, dp(54))
        )
        page.addView(label("▷    Live", 15).apply { setTypeface(typeface, Typeface.BOLD) }, LayoutParams(-1, dp(30)))
        page.addView(
            label("        The score updates about every 3 seconds.\n        Pause any time.", 12).apply {
                setTextColor(CameraPalette.muted)
            },
            LayoutParams(-1, dp(56))
        )
        page.addView(
            LinearLayout(context).apply {
                orientation = VERTICAL
                setPadding(dp(16), dp(12), dp(16), dp(12))
                background = GradientDrawable().apply {
                    setColor(CameraPalette.surface)
                    cornerRadius = dp(14).toFloat()
                }
                addView(label("♧  Scoring runs on this phone. Frames are not\n     uploaded or saved.", 12), LayoutParams(-1, dp(52)))
                addView(
                    label("☁  Cloud AI framing is off. If you turn it on in\n     Settings, it uploads one frame only after you\n     confirm.", 12).apply {
                        setTextColor(CameraPalette.muted)
                    },
                    LayoutParams(-1, dp(68))
                )
            },
            LayoutParams(-1, -2).apply { topMargin = dp(18) }
        )
        page.addView(android.view.View(context), LayoutParams(-1, 0, 1f))
        page.addView(button("Start with guidance", true, onGuidance), LayoutParams(-1, dp(52)))
        page.addView(button("Camera only", false, onCameraOnly), LayoutParams(-1, dp(52)).apply { topMargin = dp(8) })
        page.addView(
            label("You can change this later in Settings.", 10).apply {
                gravity = Gravity.CENTER
                setTextColor(CameraPalette.muted)
            },
            LayoutParams(-1, dp(30))
        )
    }

    fun showPermission(onSettings: () -> Unit, onChoose: () -> Unit, onRetry: () -> Unit) {
        openPage("Camera access is off")
        page.removeAllViews()
        page.setPadding(dp(20), dp(12), dp(20), dp(18))
        page.addView(label("CameraMate", 16).apply { setTypeface(typeface, Typeface.BOLD) }, LayoutParams(-1, dp(50)))
        page.addView(android.view.View(context), LayoutParams(-1, 0, 1f))
        page.addView(
            label("▧", 40).apply {
                gravity = Gravity.CENTER
                setTextColor(CameraPalette.muted)
                background = GradientDrawable().apply {
                    setColor(CameraPalette.surface)
                    shape = GradientDrawable.OVAL
                }
            },
            LayoutParams(dp(86), dp(86)).apply { gravity = Gravity.CENTER_HORIZONTAL }
        )
        page.addView(
            label("Camera access is off", 22).apply {
                gravity = Gravity.CENTER
                setTypeface(typeface, Typeface.BOLD)
            },
            LayoutParams(-1, dp(58))
        )
        page.addView(
            label("CameraMate needs the camera to score your\nview. You can still get feedback on a photo\nyou already took.", 14).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                setTextColor(CameraPalette.muted)
            },
            LayoutParams(-1, dp(100))
        )
        page.addView(android.view.View(context), LayoutParams(-1, 0, 1f))
        page.addView(button("Open settings", true, onSettings), LayoutParams(-1, dp(52)))
        page.addView(button("Choose a photo", false, onChoose), LayoutParams(-1, dp(52)).apply { topMargin = dp(8) })
        page.addView(
            label("Try again", 13).apply {
                gravity = Gravity.CENTER
                paintFlags = paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
                setOnClickListener { onRetry() }
            },
            LayoutParams(-1, dp(48)).apply { topMargin = dp(8) }
        )
    }

    fun showSettings(
        history: List<AnalysisHistoryEntity>,
        cloudEnabled: Boolean,
        onBack: () -> Unit,
        aiEngine: String?,
        onAiEngine: () -> Unit,
        onCloud: () -> Unit,
        onReset: () -> Unit,
        onClear: () -> Unit
    ) {
        openPage("Settings")
        page.removeAllViews()
        page.setPadding(dp(16), dp(4), dp(16), dp(14))
        val top = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(
            label("‹", 27).apply {
                gravity = Gravity.CENTER
                setOnClickListener { onBack() }
                contentDescription = "Back to camera"
            },
            LayoutParams(dp(38), dp(44))
        )
        top.addView(label("Settings", 16).apply { setTypeface(typeface, Typeface.BOLD) }, LayoutParams(-1, dp(44)))
        page.addView(top, LayoutParams(-1, dp(48)))
        val sections = ScrollView(context).apply { isFillViewport = true }
        val rows = LinearLayout(context).apply { orientation = VERTICAL }
        rows.addView(label("GUIDANCE", 11).apply { setTextColor(CameraPalette.muted) }, LayoutParams(-1, dp(42)))
        // T-33: where AI tips run; replaces the old "Score guidance" and "Live updates" placeholders.
        aiEngine?.let {
            rows.addView(
                settingsRow(context.getString(R.string.ai_settings_title), context.getString(R.string.ai_settings_subtitle), it, true, onAiEngine),
                LayoutParams(-1, dp(64))
            )
        }
        rows.addView(
            settingsRow("Cloud AI framing", "Uploads one preview frame after you confirm", if (cloudEnabled) "●" else "○", cloudEnabled, onCloud),
            LayoutParams(-1, dp(64))
        )
        rows.addView(
            divider(),
            LayoutParams(-1, dp(1)).apply {
                topMargin = dp(12)
                bottomMargin = dp(8)
            }
        )
        rows.addView(label("HELP AND CAMERA", 11).apply { setTextColor(CameraPalette.muted) }, LayoutParams(-1, dp(38)))
        rows.addView(
            settingsRow("How CameraMate handles photos", "", "›", false) {
                AlertDialog.Builder(context).setMessage(PhotoHandlingText.SETTINGS_MESSAGE).setPositiveButton(android.R.string.ok, null).show()
            },
            LayoutParams(-1, dp(48))
        )
        rows.addView(
            settingsRow("About the scoring model", "Experimental · scores are guidance only", "›", false) {
                AlertDialog.Builder(
                    context
                ).setMessage(
                    "CameraMate uses an experimental on-device FrameSense model. Scores are guidance, not an objective photography standard."
                ).setPositiveButton(android.R.string.ok, null).show()
            },
            LayoutParams(-1, dp(54))
        )
        // T-34: the film LUTs are CC BY-SA 4.0 and need visible credit.
        rows.addView(
            settingsRow(context.getString(R.string.film_credits_title), context.getString(R.string.film_credits_subtitle), "›", false) {
                AlertDialog.Builder(context)
                    .setTitle(R.string.film_credits_title)
                    .setMessage(R.string.film_credits_message)
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
            },
            LayoutParams(-1, dp(54))
        )
        rows.addView(settingsRow("Restore default camera", "1x zoom, 0 EV, auto focus", "↶", false, onReset), LayoutParams(-1, dp(58)))
        rows.addView(
            divider(),
            LayoutParams(-1, dp(1)).apply {
                topMargin = dp(12)
                bottomMargin = dp(8)
            }
        )
        rows.addView(label("SCORE HISTORY", 11).apply { setTextColor(CameraPalette.muted) }, LayoutParams(-1, dp(38)))
        history.take(2).forEach { entry ->
            val item = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
            item.addView(
                label(if (entry.source == "PHOTO") "▧" else "◎", 18).apply {
                    gravity = Gravity.CENTER
                    background = GradientDrawable().apply {
                        setColor(CameraPalette.control)
                        cornerRadius = dp(7).toFloat()
                    }
                },
                LayoutParams(dp(38), dp(38)).apply { rightMargin = dp(12) }
            )
            val date = java.text.SimpleDateFormat("MMM d HH:mm", Locale.getDefault()).format(java.util.Date(entry.createdAtMillis))
            item.addView(
                label("$date · ${if (entry.source == "PHOTO") "Photo" else "Camera view"}\nStart here: ${entry.priority}", 12),
                LayoutParams(0, dp(54), 1f)
            )
            item.addView(
                label(String.format(Locale.US, "%.1f", entry.overallScore), 15).apply {
                    gravity = Gravity.CENTER_VERTICAL or Gravity.END
                    setTypeface(typeface, Typeface.BOLD)
                },
                LayoutParams(dp(48), dp(54))
            )
            rows.addView(item, LayoutParams(-1, dp(58)))
        }
        if (history.isEmpty()) rows.addView(label("No scores saved yet.", 14))
        val historyActions = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        historyActions.addView(
            label("See all scores", 12).apply {
                setTextColor(CameraPalette.accent)
                paintFlags = paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
                setOnClickListener {
                    AlertDialog.Builder(context).setTitle("Score history")
                        .setMessage(
                            if (history.isEmpty()) {
                                "No scores saved yet."
                            } else {
                                history.joinToString("\n\n") { entry ->
                                    String.format(
                                        Locale.US,
                                        "%s · %.1f/10 · %s",
                                        if (entry.source == "PHOTO") "Photo" else "Camera view",
                                        entry.overallScore,
                                        entry.advice
                                    )
                                }
                            }
                        ).setPositiveButton(android.R.string.ok, null).show()
                }
            },
            LayoutParams(0, dp(50), 1f)
        )
        historyActions.addView(
            label("♧  Clear history", 12).apply {
                gravity = Gravity.CENTER_VERTICAL or Gravity.END
                setTextColor(Color.rgb(255, 148, 136))
                setOnClickListener { onClear() }
            },
            LayoutParams(-2, dp(50))
        )
        rows.addView(historyActions, LayoutParams(-1, dp(54)))
        sections.addView(rows)
        page.addView(sections, LayoutParams(-1, 0, 1f))
    }

    private fun settingsRow(title: String, subtitle: String, trailing: String, selected: Boolean, click: () -> Unit): LinearLayout =
        LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            val copy = LinearLayout(context).apply {
                orientation = VERTICAL
                gravity = Gravity.CENTER_VERTICAL
            }
            copy.addView(label(title, 13).apply { setTypeface(typeface, Typeface.BOLD) }, LayoutParams(-1, -2))
            if (subtitle.isNotEmpty()) copy.addView(label(subtitle, 10).apply { setTextColor(CameraPalette.muted) }, LayoutParams(-1, -2))
            addView(copy, LayoutParams(0, -1, 1f))
            if (trailing == "●" || trailing == "○") {
                addView(
                    FrameLayout(context).apply {
                        background = GradientDrawable().apply {
                            setColor(if (selected) CameraPalette.accent else CameraPalette.control)
                            cornerRadius = dp(16).toFloat()
                        }
                        addView(
                            android.view.View(context).apply {
                                background = GradientDrawable().apply {
                                    setColor(if (selected) Color.BLACK else Color.WHITE)
                                    shape = GradientDrawable.OVAL
                                }
                            },
                            FrameLayout.LayoutParams(
                                dp(18),
                                dp(18),
                                if (selected) Gravity.END or Gravity.CENTER_VERTICAL else Gravity.START or Gravity.CENTER_VERTICAL
                            ).apply {
                                if (selected) rightMargin = dp(4) else leftMargin = dp(4)
                            }
                        )
                    },
                    LayoutParams(dp(44), dp(26)).apply { rightMargin = dp(2) }
                )
            } else if (trailing.startsWith("Every 3 s")) {
                val choices = LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    background = GradientDrawable().apply {
                        setColor(CameraPalette.control)
                        cornerRadius = dp(18).toFloat()
                    }
                }
                choices.addView(
                    label("Every 3 s", 10).apply {
                        gravity = Gravity.CENTER
                        setTextColor(Color.BLACK)
                        background = GradientDrawable().apply {
                            setColor(Color.WHITE)
                            cornerRadius = dp(18).toFloat()
                        }
                    },
                    LayoutParams(dp(75), dp(28))
                )
                choices.addView(
                    label("6 s · saves battery", 10).apply {
                        gravity = Gravity.CENTER
                        setTextColor(CameraPalette.muted)
                    },
                    LayoutParams(dp(120), dp(28))
                )
                addView(choices, LayoutParams(dp(195), dp(30)))
            } else {
                addView(
                    label(trailing, 21).apply {
                        gravity = Gravity.CENTER
                        setTextColor(CameraPalette.muted)
                    },
                    LayoutParams(dp(46), -1)
                )
            }
            setOnClickListener { click() }
        }

    private fun divider() = android.view.View(context).apply { setBackgroundColor(CameraPalette.outline) }

    fun showPhotoFeedback(
        score: edu.wisc.cameramate.domain.model.ShotScore,
        onBack: () -> Unit,
        onShoot: () -> Unit,
        onChoose: () -> Unit,
        onExplain: () -> Unit
    ) {
        openPage("Photo feedback")
        page.removeAllViews()
        page.setPadding(dp(8), dp(4), dp(8), dp(12))
        val top = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(
            label("‹", 27).apply {
                gravity = Gravity.CENTER
                setOnClickListener { onBack() }
                contentDescription = "Back to photo"
            },
            LayoutParams(dp(40), dp(42))
        )
        top.addView(label("Photo feedback", 16).apply { setTypeface(typeface, Typeface.BOLD) }, LayoutParams(0, dp(42), 1f))
        top.addView(
            label("From your photos", 11).apply {
                gravity = Gravity.CENTER
                setTextColor(CameraPalette.muted)
                background = GradientDrawable().apply {
                    setColor(Color.BLACK)
                    cornerRadius = dp(20).toFloat()
                    setStroke(dp(1), CameraPalette.outline)
                }
            },
            LayoutParams(dp(112), dp(29))
        )
        page.addView(top, LayoutParams(-1, dp(48)))
        val viewport = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                setColor(CameraPalette.surface)
                cornerRadius = dp(13).toFloat()
            }
            clipToOutline = true
        }
        movePhotoTo(viewport)
        score.targetBox?.let { addPhotoTarget(viewport, it) }
        page.addView(viewport, LayoutParams(-1, 0, 1f).apply { bottomMargin = dp(12) })
        val summary = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        summary.addView(label(String.format(Locale.US, "%.1f", score.overall), 28).apply { setTypeface(typeface, Typeface.BOLD) }, LayoutParams(-2, dp(50)))
        summary.addView(label("/10", 12), LayoutParams(dp(32), dp(50)))
        summary.addView(
            label(ScoreText.band(context, score.overall), 12).apply {
                setTextColor(if (score.overall < 7.0) CameraPalette.accent else Color.WHITE)
            },
            LayoutParams(0, dp(50), 1f)
        )
        page.addView(summary, LayoutParams(-1, dp(50)))
        page.addView(
            label(
                String.format(
                    Locale.US,
                    "Lighting %.1f · Composition %.1f · Framing %.1f",
                    score.lighting,
                    score.composition,
                    score.framing
                ) + (score.sharpness?.let { String.format(Locale.US, " · Sharpness %.1f", it) } ?: ""),
                11
            ).apply { setTextColor(CameraPalette.muted) },
            LayoutParams(-1, dp(36))
        )
        page.addView(
            label(ScoreText.startHereWithTips(context, score), 14).apply {
                minHeight = dp(80)
                setPadding(dp(12), dp(8), dp(12), dp(8))
                background = GradientDrawable().apply {
                    setColor(CameraPalette.surface)
                    cornerRadius = dp(12).toFloat()
                }
            },
            // Wraps to fit any "Also: …" tips under Next time (T-27); never shorter than the old fixed card.
            LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
        )
        // T-33: on-device Gemma tips for this photo; text and button are kept up to date by renderAi.
        photoAiText = label("", 13).apply { setPadding(dp(12), 0, dp(12), 0) }.also { page.addView(it, LayoutParams(-1, -2)) }
        photoAiButton = button("", false, onExplain).also { page.addView(it, LayoutParams(-1, dp(44)).apply { bottomMargin = dp(10) }) }
        page.addView(button("Shoot with this tip", true, onShoot), LayoutParams(-1, dp(50)))
        page.addView(button("Choose another photo", false, onChoose), LayoutParams(-1, dp(50)).apply { topMargin = dp(8) })
        page.addView(
            label("Read once from your photos. Not copied or changed.", 11).apply {
                gravity = Gravity.CENTER
                setTextColor(CameraPalette.muted)
            },
            LayoutParams(-1, dp(28))
        )
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w != oldw || h != oldh) updateLayout(w > h)
    }

    private fun measureCameraLayout(width: Int, height: Int, wide: Boolean) {
        val gap = if (wide) 0 else (width / 24).coerceAtMost(dp(18))
        val controlsHeight = if (message.visibility == VISIBLE) dp(147) else dp(125)
        val availableWidth = if (wide) width - dp(300) else width
        val availableHeight = if (wide) height else height - gap - controlsHeight
        val (w, h) = edu.wisc.cameramate.domain.logic.PhotoAspect.fit(availableWidth, availableHeight, wide)
        (frame.layoutParams as LayoutParams).apply {
            this.width = w
            this.height = h
            weight = 0f
            topMargin = gap
            gravity = if (wide) Gravity.CENTER_VERTICAL else Gravity.CENTER_HORIZONTAL
        }
        if (!wide) (rail.layoutParams as LayoutParams).apply {
            this.height = 0
            weight = 1f
            topMargin = ((availableHeight - h) / 6).coerceIn(0, dp(14))
        }
    }

    private fun updateLayout(wide: Boolean) {
        body.orientation = if (wide) HORIZONTAL else VERTICAL
        val railHeight = if (message.visibility == VISIBLE) 147 else 125
        frame.layoutParams = if (wide) LayoutParams(0, -1, 1f) else LayoutParams(-1, 0, 1f)
        rail.layoutParams = if (wide) LayoutParams(dp(300), -1) else LayoutParams(-1, dp(railHeight))
    }

    @Suppress("ComplexCondition")
    fun render(model: SessionViewModel, busy: Boolean, ready: Boolean, scoringState: ScoringState, events: Events) {
        val hasPhoto = model.original != null
        val hasEdit = model.adjusted != null
        val live = !hasPhoto || model.liveResult
        if (live && pageTitle == "Your photo") closePage()
        val source = if (live) "camera" else "${model.original?.absolutePath}:${model.showAdjusted}"
        if (shownSource != source || shownGuidance != model.liveGuidance) {
            scoreCardOpen = false
            scoreDetailsExpanded = false
            shownSource = source
            shownGuidance = model.liveGuidance
        }
        currentScoringState = scoringState
        scoreMatchesSource = (scoringState as? ScoringState.Result)?.score?.forPhoto == !live
        if (live && model.liveGuidance && scoringState is ScoringState.Result && scoreMatchesSource) scoreCardOpen = true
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
        val scan = model.captureMode == CaptureMode.SCAN
        zoomLocked = scan
        // T-39: scan mode fixes the camera, so neither the toolbar nor the zoom is offered.
        cameraControls.visibility = if (live && !scan) VISIBLE else GONE
        if (scan) controlsOpen = false
        renderToolbar(model, events, live)
        renderControlsPanel(model, events)
        zoomRow.visibility = if (live && !scan) VISIBLE else GONE
        zoomRow.commitZoom = events.zoom
        zoomRow.previewZoom = events.previewZoom
        zoomRow.bind(model.zoomMin, model.zoomMax, model.desiredCamera.zoomRatio, gesturesEnabled)
        applyControlRotation()
        overlay.visibility = if (live) VISIBLE else GONE
        overlay.grid = model.grid
        overlay.levelEnabled = live && model.levelEnabled && events.levelAvailable
        renderFilm(model, live)
        renderPresentation(model, busy, ready, hasEdit, live)
        renderProgress(busy, scoringState == ScoringState.Loading && (model.original != null && !model.liveResult || !model.liveGuidance))
        renderScore(model, busy, ready, live, scoringState)
        renderAi(model, events)
        renderGuidanceModes(model, busy, events, live)
        renderCaptureModes(model, busy, ready, live, events)
        renderRecording(model, live, events)
        renderQuickActions(model, busy, ready, live, events)
        tabs.removeAllViews()
        tabs.visibility = GONE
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
        if (!live && (!busy || model.enhancementStarted || model.beautifyStarted) &&
            (pageTitle.isEmpty() || pageTitle == "Your photo")
        ) {
            renderPhotoConfirmation(model, events)
        }
    }

    private fun busyActions(model: SessionViewModel, live: Boolean, events: Events) {
        action(if (model.saving) "Saving..." else "Cancel", live, events.cancel).isEnabled = !model.saving
    }

    private fun updateActionPages() {
        actionPages.text = (0 until actionPager.childCount).joinToString("  ") {
            if (it == actionPager.displayedChild) "●" else "○"
        }
        val currentPage: Int = actionPager.displayedChild + 1
        actionPager.contentDescription = context.getString(
            R.string.camera_action_pages, currentPage, actionPager.childCount
        )
        message.text = context.getString(
            R.string.camera_status_summary, actionPager.currentView?.tag as? String ?: statusSummary
        )
    }

    private fun renderPresentation(model: SessionViewModel, busy: Boolean, ready: Boolean, hasEdit: Boolean, live: Boolean) {
        heading.text = if (live) "CameraMate" else "Your photo"
        val scanHeader = live && model.captureMode == CaptureMode.SCAN
        heading.visibility = if (scanHeader) GONE else VISIBLE
        scanHeading.visibility = if (scanHeader) VISIBLE else GONE
        photo.visibility = if (live) GONE else VISIBLE
        // Keep the preview surface laid out while hidden so controls can complete before showing it.
        preview.alpha = if (live) 1f else 0f
        setBackgroundColor(if (live && !isPageOpen) Color.TRANSPARENT else Color.BLACK)
        frame.background.alpha = if (live) 0 else 255
        if (!live || !ready || isPageOpen) resetSurround()
        badge.text = when {
            live && !ready -> "Camera unavailable  ·  Choose a photo or enable camera"
            live -> ""
            model.beautifyStarted -> context.getString(R.string.photo_beautified)
            model.showAdjusted && hasEdit -> "Enhanced photo"
            else -> context.getString(R.string.photo_original)
        }
        badge.visibility = if (live) GONE else VISIBLE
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
        message.visibility = if (live && ready) GONE else VISIBLE
    }

    private fun renderProgress(busy: Boolean, requestedScore: Boolean) {
        progress.visibility = if (busy || requestedScore) VISIBLE else GONE
    }

    /* Generated with the assistance of Anthropic Claude */
    private fun renderScore(model: SessionViewModel, busy: Boolean, ready: Boolean, live: Boolean, state: ScoringState) {
        val score = (state as? ScoringState.Result)?.score?.takeIf { it == model.shotScore && it.forPhoto != live }
        val loading = state == ScoringState.Loading
        val error = state == ScoringState.RecoverableError
        val current = score != null && model.scoredCamera == model.desiredCamera
        // T-35: scanning dots while the view is scored, then the cross-and-ring guide onto the Better frame box.
        overlay.analyzing = live && loading && shownSource == "camera"
        overlay.analyzingLabel = context.getString(R.string.guide_analyzing)
        overlay.showTarget(
            score?.guideBox?.takeIf { live && current },
            context.getString(R.string.guide_aim),
            context.getString(if (score?.guideZoom != null) R.string.score_target_centred_fix else R.string.score_target_centred)
        )
        overlay.onAligned = { box -> onGuideAligned(model, score, box) }
        scoreCard.visibility = if (!scoreCardOpen || score == null && !loading && !error) GONE else VISIBLE
        scoreStatus.visibility = if (loading || error) VISIBLE else GONE
        scoreStatus.text = if (error) "⚠  Couldn't score this view\n     Your camera settings are unchanged. Try again, or\n     keep shooting without a score." else context.getString(R.string.score_running)
        errorActions.visibility = if (error) VISIBLE else GONE
        retryScore.isEnabled = !busy && (if (live) ready else model.original != null)
        scoreValue.visibility = if (score != null) VISIBLE else GONE
        scoreTitle.visibility = if (score != null) VISIBLE else GONE
        scoreBand.visibility = if (score != null) VISIBLE else GONE
        scoreDimensions.visibility = if (score != null) VISIBLE else GONE
        scorePriority.visibility = if (score != null) VISIBLE else GONE
        scoreToggle.visibility = if (score != null) VISIBLE else GONE
        if (score == null) {
            scoreDetailsExpanded = false
            scoreDetails.visibility = GONE
            fixButton.visibility = GONE
            fixAvailable = false
            scoreCard.contentDescription = if (error) context.getString(R.string.score_failed) + ". " + context.getString(R.string.score_retry) else context.getString(R.string.score_running)
            renderScoreDetails()
            return
        }
        scoreTitle.text = "/10"
        scoreValue.text = String.format(Locale.US, "%.1f", score.overall)
        scoreBand.text = listOfNotNull(
            ScoreText.band(context, score.overall),
            model.scoreDelta?.takeIf { !score.forPhoto }?.let { AdviceText.change(context, it) }
        ).joinToString("   ")
        scoreBand.setTextColor(if (score.overall < 7.0) CameraPalette.accent else Color.WHITE)
        scoreDimensions.text = String.format(
            Locale.US,
            context.getString(R.string.score_dimensions),
            score.lighting,
            score.composition,
            score.framing
        ) + (score.sharpness?.let { String.format(Locale.US, context.getString(R.string.score_sharpness_suffix), it) } ?: "")
        scoreBars.removeAllViews()
        listOf(
            context.getString(R.string.score_lighting) to score.lighting,
            context.getString(R.string.score_composition) to score.composition,
            context.getString(R.string.score_framing) to score.framing,
            score.sharpness?.let { context.getString(R.string.score_sharpness) to it }
        ).filterNotNull().forEach { (title, value) ->
            val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
            row.addView(label(title, 11), LayoutParams(dp(92), dp(24)))
            row.addView(
                ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
                    max = 100
                    progress = (value * 10).toInt().coerceIn(0, 100)
                    progressTintList = android.content.res.ColorStateList.valueOf(CameraPalette.accent)
                    contentDescription = String.format(Locale.US, "%s %.1f out of 10", title, value)
                },
                LayoutParams(0, dp(8), 1f)
            )
            row.addView(label(String.format(Locale.US, "%.1f", value), 11), LayoutParams(dp(38), dp(24)).apply { leftMargin = dp(8) })
            scoreBars.addView(row)
        }
        scorePriority.text = AdviceText.loopHeadline(context, score, model.stalledRounds) ?: ScoreText.startHere(context, score)
        // The expanded card also lists the "Also: …" tips (tilt, small subject, other scene problems).
        expandedAdvice.text = (listOf(scorePriority.text) + AdviceText.tips(context, score)).joinToString("\n")
        moveAdvice.text = if (score.moves.isEmpty()) "Hold this view." else ScoreText.moves(context, score.moves)
        cameraAdvice.text = score.camera?.takeUnless { it.isEmpty }?.let { ScoreText.fix(context, it) } ?: "Exposure is fine."
        scoreDisclosure.text = context.getString(R.string.score_disclosure)
        scoreCard.contentDescription = listOf(scoreTitle.text, scoreValue.text, scoreBand.text, scoreDimensions.text, scorePriority.text)
            .joinToString(". ")
        scoreValue.contentDescription = scoreValue.text
        scoreDimensions.contentDescription = scoreDimensions.text
        scorePriority.contentDescription = scorePriority.text
        renderFixButton(model, score.camera?.takeIf { live && current && !it.isEmpty }, live, ready && !busy)
        renderScoreDetails()
    }

    /* Generated with the assistance of Anthropic Claude */
    /** T-33: the on-device Gemma section; hidden on phones without enough memory or when there is no score. */
    private fun renderAi(model: SessionViewModel, events: Events) {
        aiClick = events.explain
        val shown = model.aiSupported && model.shotScore != null
        val text = aiStatus(model.aiState)
        val action = context.getString(aiAction(model))
        aiTitle.text = context.getString(R.string.ai_title)
        aiTitle.visibility = if (shown) VISIBLE else GONE
        listOfNotNull(aiText, photoAiText).forEach {
            it.text = text
            it.visibility = if (shown && text.isNotEmpty()) VISIBLE else GONE
        }
        listOfNotNull(aiButton, photoAiButton).forEach {
            it.text = action
            it.isEnabled = model.aiState !is AiExplainState.Verifying
            it.visibility = if (shown) VISIBLE else GONE
        }
    }

    private fun aiStatus(state: AiExplainState): String = when (state) {
        AiExplainState.Idle -> ""
        is AiExplainState.Downloading -> String.format(
            Locale.US,
            context.getString(R.string.ai_downloading),
            state.percent,
            state.bytes / 1e9,
            state.total / 1e9
        )
        is AiExplainState.Verifying -> String.format(Locale.US, context.getString(R.string.ai_verifying), state.percent)
        is AiExplainState.Thinking -> context.getString(if (state.cloud) R.string.ai_thinking_cloud else R.string.ai_thinking)
        is AiExplainState.Tips -> state.tips.joinToString("\n") { "✦ $it" }
        is AiExplainState.Failed -> state.message
    }

    private fun aiAction(model: SessionViewModel): Int = when {
        model.aiState is AiExplainState.Downloading -> R.string.ai_cancel_download
        model.aiState.busy -> R.string.ai_cancel
        model.aiState is AiExplainState.Tips -> R.string.ai_again
        model.aiEngine == null -> R.string.ai_get_any
        model.aiEngine == AiEngine.CLOUD -> R.string.ai_explain_cloud
        model.aiModelReady -> R.string.ai_explain
        else -> R.string.ai_get
    }

    /* Generated with the assistance of Anthropic Claude */
    /**
     * T-35: the cross reached the ring. With a zoom to apply, the box grows to fill the view while the camera zooms
     * in steps; otherwise the frame just glows. Either way the message says the shot is lined up.
     */
    private fun onGuideAligned(model: SessionViewModel, score: ShotScore?, box: NormalizedBox) {
        val zoom = score?.guideZoom
        if (zoom != null && model.fixBefore == null) {
            overlay.playZoomIn(box, String.format(Locale.US, context.getString(R.string.guide_zoomed), zoom))
            currentEvents?.guideZoom?.invoke()
        } else {
            overlay.showDone(context.getString(R.string.guide_done))
        }
    }

    /** One button, two states: apply the latest supported suggestion, or undo the fix that is active. */
    private fun renderFixButton(model: SessionViewModel, suggestion: CameraSuggestion?, live: Boolean, enabled: Boolean) {
        val before = model.fixBefore
        fixButton.visibility = if (live && (before != null || suggestion != null)) VISIBLE else GONE
        fixAvailable = fixButton.visibility == VISIBLE
        fixButton.text = when {
            before != null -> ScoreText.undoAction(context, before)
            suggestion != null -> ScoreText.fixAction(context, suggestion)
            else -> ""
        }
        fixButton.isEnabled = enabled
        fixButton.contentDescription = fixButton.text
        expandedFix.text = fixButton.text
        expandedFix.visibility = fixButton.visibility
        expandedFix.isEnabled = enabled
    }

    private fun renderScoreDetails() {
        scoreDetails.visibility = if (scoreDetailsExpanded) VISIBLE else GONE
        sheetScrim.visibility = if (scoreDetailsExpanded) VISIBLE else GONE
        scorePriority.visibility = if (scoreDetailsExpanded) GONE else if (currentScoringState is ScoringState.Result) VISIBLE else GONE
        expandedAdvice.visibility = if (scoreDetailsExpanded) VISIBLE else GONE
        zoomRow.visibility = if (scoreDetailsExpanded || shownSource != "camera" || zoomLocked) GONE else VISIBLE
        fixButton.visibility = if (scoreDetailsExpanded || !fixAvailable) GONE else VISIBLE
        scoreToggle.invalidate()
        scoreToggle.contentDescription = if (scoreDetailsExpanded) "Collapse score details" else "Expand score details"
        val params = scoreCard.layoutParams as FrameLayout.LayoutParams
        params.height = if (scoreDetailsExpanded) (height * 0.72f).toInt().coerceAtLeast(dp(420)) else -2
        params.bottomMargin = if (scoreDetailsExpanded) 0 else dp(46)
        params.leftMargin = if (scoreDetailsExpanded) 0 else dp(8)
        params.rightMargin = if (scoreDetailsExpanded) 0 else dp(8)
        scoreCard.layoutParams = params
        rail.visibility = if (scoreDetailsExpanded) GONE else VISIBLE
        expandedAdvice.background = if (scoreDetailsExpanded) {
            GradientDrawable().apply {
                setColor(Color.argb(42, 34, 34, 34))
                cornerRadius = dp(10).toFloat()
            }
        } else {
            null
        }
        expandedAdvice.setPadding(
            if (scoreDetailsExpanded) dp(10) else 0,
            if (scoreDetailsExpanded) dp(10) else 0,
            if (scoreDetailsExpanded) dp(10) else 0,
            if (scoreDetailsExpanded) dp(10) else 0
        )
        if (scoreDetailsExpanded) scoreCard.bringToFront()
    }

    private fun renderControlsPanel(model: SessionViewModel, events: Events) {
        controlsPanel.visibility = if (controlsOpen) VISIBLE else GONE
        if (!controlsOpen) return
        controlsPanel.removeAllViews()
        controlsPanel.addView(label("CAMERA CONTROLS", 11).apply { setTextColor(CameraPalette.muted) }, LayoutParams(-1, dp(26)))
        val exposure = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        exposure.addView(button("EV −", false) { events.exposure(-model.exposureStep) }, LayoutParams(0, dp(40), 1f).apply { rightMargin = dp(4) })
        exposure.addView(button("Reset", false) { events.reset() }, LayoutParams(0, dp(40), 1f).apply { rightMargin = dp(4) })
        exposure.addView(button("EV +", false) { events.exposure(model.exposureStep) }, LayoutParams(0, dp(40), 1f))
        controlsPanel.addView(exposure, LayoutParams(-1, dp(42)))
        // T-39: while a video records only the exposure works here; the rest would leave the camera.
        val idle = model.recordingMillis == null
        val links = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        links.addView(
            button("Choose photo", false) {
                controlsOpen = false
                controlsPanel.visibility = GONE
                events.choose()
            }.apply { isEnabled = idle },
            LayoutParams(0, dp(40), 1f).apply { rightMargin = dp(4) }
        )
        links.addView(
            button("Settings", false) {
                controlsOpen = false
                controlsPanel.visibility = GONE
                events.settings()
            }.apply { isEnabled = idle },
            LayoutParams(0, dp(40), 1f)
        )
        controlsPanel.addView(links, LayoutParams(-1, dp(44)).apply { topMargin = dp(6) })
        val spatialModes = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        spatialModes.addView(
            button(context.getString(R.string.sphere_open), false) {
                controlsOpen = false
                controlsPanel.visibility = GONE
                events.sphere()
            }
                .apply {
                    contentDescription = context.getString(R.string.sphere_open_description)
                    isEnabled = idle
                },
            LayoutParams(0, dp(40), 1f).apply { rightMargin = dp(4) }
        )
        spatialModes.addView(
            button(context.getString(R.string.walk_in_open), false) {
                controlsOpen = false
                controlsPanel.visibility = GONE
                events.walkIn()
            }
                .apply {
                    contentDescription = context.getString(R.string.walk_in_open_description)
                    isEnabled = idle
                },
            LayoutParams(0, dp(40), 1f)
        )
        controlsPanel.addView(spatialModes, LayoutParams(-1, dp(44)))
        controlsPanel.bringToFront()
    }

    /* Generated with the assistance of Anthropic Claude */
    private fun renderToolbar(model: SessionViewModel, events: Events, live: Boolean) {
        cameraControls.render(
            model,
            gesturesEnabled,
            model.recordingMillis != null,
            events,
            filmOpen,
            onFilm = {
                filmOpen = !filmOpen
                if (filmOpen) {
                    controlsOpen = false
                    controlsPanel.visibility = GONE
                }
                renderFilm(model, live)
                renderToolbar(model, events, live)
            },
            onMore = {
                controlsOpen = !controlsOpen
                if (controlsOpen) filmOpen = false
                renderFilm(model, live)
                renderControlsPanel(model, events)
                renderToolbar(model, events, live)
            }
        )
        applyControlRotation()
    }

    /** T-34: the film look on the preview, its vignette and grain, the active-film chip and the roll column. */
    private fun renderFilm(model: SessionViewModel, live: Boolean) {
        // T-39: Photo mode draws the film over the preview and bakes it into the photo; Video mode's camera draws it
        // into the frames themselves (preview and video), so the screen adds nothing there. Scan mode has none.
        val photoMode = model.captureMode == CaptureMode.PHOTO
        val filmAvailable = photoMode || (model.captureMode == CaptureMode.VIDEO && model.filmInFrames)
        val film = model.film?.takeIf { filmAvailable }
        if (!live || !filmAvailable) filmOpen = false
        val onScreen = film?.takeIf { photoMode }
        filmPreview.film = onScreen
        filmOverlay.film = onScreen
        filmOverlay.visibility = if (live && onScreen != null) VISIBLE else GONE
        filmPicker.bind(film)
        filmPicker.visibility = if (filmOpen) VISIBLE else GONE
        if (filmOpen) filmPicker.bringToFront()
        filmChip.visibility = if (live && film != null) VISIBLE else GONE
        syncGuideClear()
        if (film != null) {
            val name = filmName(context, film)
            filmChip.text = context.getString(R.string.film_chip, name)
            filmChip.contentDescription = context.getString(R.string.film_chip_description, name)
        }
    }

    private fun pickFilm(film: FilmStock?, closeColumn: Boolean) {
        if (closeColumn) filmOpen = false
        currentEvents?.film?.invoke(film)
    }

    /**
     * T-34: portrait puts the column on the left edge; held sideways it moves to the user's right edge and becomes a
     * strip, so the film is always pulled from the side the user expects. The chip takes a corner the column leaves free.
     */
    private fun placeFilmColumn() {
        val edge = FilmColumnEdge.forControlRotation(targetRotation)
        val bottomGap = dp(60)
        filmPicker.setAlong(edge.runsVertically)
        filmPicker.layoutParams = when (edge) {
            FilmColumnEdge.LEFT, FilmColumnEdge.RIGHT -> FrameLayout.LayoutParams(
                dp(FILM_COLUMN_DP),
                -1,
                if (edge == FilmColumnEdge.LEFT) Gravity.START else Gravity.END
            )
            FilmColumnEdge.TOP, FilmColumnEdge.BOTTOM -> FrameLayout.LayoutParams(
                -1,
                dp(FILM_COLUMN_DP),
                if (edge == FilmColumnEdge.TOP) Gravity.TOP else Gravity.BOTTOM
            )
        }.apply { setMargins(dp(8), dp(8), dp(8), if (edge == FilmColumnEdge.TOP) dp(8) else bottomGap) }
        // Like a stock camera, an open column fades in at its new edge instead of jumping there.
        if (filmEdge != null && filmEdge != edge && filmPicker.visibility == VISIBLE) {
            filmPicker.alpha = 0f
            filmPicker.animate().alpha(1f).setDuration(FILM_FADE_MS).start()
        }
        filmEdge = edge
        placeFilmChip(animate = true)
    }

    /** Moves the chip to the free corner for the current edge; it turns in place with the icons. */
    private fun placeFilmChip(animate: Boolean) {
        if (frame.width == 0 || filmChip.width == 0) return
        val edge = FilmColumnEdge.forControlRotation(targetRotation)
        val (x, y) = edge.chipCentre(
            frame.width.toFloat(),
            frame.height.toFloat(),
            filmChip.width.toFloat(),
            filmChip.height.toFloat(),
            dp(8).toFloat()
        )
        val dx = x - filmChip.width / 2f
        val dy = y - filmChip.height / 2f
        if (animate && filmChip.visibility == VISIBLE) {
            filmChip.animate().translationX(dx).translationY(dy).setDuration(FILM_FADE_MS).start()
        } else {
            filmChip.animate().cancel()
            filmChip.translationX = dx
            filmChip.translationY = dy
        }
        // Turned a quarter, the chip's footprint swaps width and height, as in chipCentre.
        val halfWidth = (if (edge.runsVertically) filmChip.width else filmChip.height) / 2.0
        val halfHeight = (if (edge.runsVertically) filmChip.height else filmChip.width) / 2.0
        filmChipArea = ComposeGuide.Area(x - halfWidth, y - halfHeight, x + halfWidth, y + halfHeight)
        syncGuideClear()
    }

    /** The guide's pill moves below the film chip while the chip is shown, instead of covering it. */
    private fun syncGuideClear() {
        overlay.keepGuideClear(filmChipArea.takeIf { filmChip.visibility == VISIBLE })
    }

    /** The whole viewfinder window is the drop target, except the roll column itself. */
    private fun onFilmDrag(event: DragEvent): Boolean {
        val drag = event.localState as? FilmDrag ?: return false
        val column = android.graphics.Rect()
        filmPicker.getHitRect(column)
        column.inset(-dp(4), -dp(4))
        val overColumn = filmPicker.visibility == VISIBLE && column.contains(event.x.toInt(), event.y.toInt())
        return when (event.action) {
            DragEvent.ACTION_DRAG_STARTED -> shownSource == "camera" && !isPageOpen
            DragEvent.ACTION_DRAG_LOCATION -> {
                dropLabel.text = context.getString(R.string.film_drop_hint, filmName(context, drag.film))
                dropLabel.maxWidth = minOf(frame.width, frame.height) - dp(32)
                dropHint.visibility = if (overColumn) GONE else VISIBLE
                true
            }
            DragEvent.ACTION_DROP -> {
                dropHint.visibility = GONE
                if (!overColumn) pickFilm(drag.film, closeColumn = true)
                !overColumn
            }
            DragEvent.ACTION_DRAG_EXITED, DragEvent.ACTION_DRAG_ENDED -> {
                dropHint.visibility = GONE
                true
            }
            else -> true
        }
    }

    private fun renderGuidanceModes(model: SessionViewModel, busy: Boolean, events: Events, live: Boolean) {
        // Live guidance is hidden for M4 (T-27); Manual is the only mode, so the strip is not shown.
        guidanceModes.visibility = GONE
        guidanceModes.select = events.mode
        guidanceModes.bind(model.liveGuidance, !busy)
    }

    private fun renderQuickActions(model: SessionViewModel, busy: Boolean, ready: Boolean, live: Boolean, events: Events) {
        quickActions.removeAllViews()
        quickActions.visibility = if (!busy) VISIBLE else GONE
        actionRow.visibility = if (!busy) GONE else VISIBLE
        if (busy) return
        if (!live) {
            val photoActions = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
            quickActions.addView(photoActions, FrameLayout.LayoutParams(-1, -1))
            photoActions.addView(button("Score", false, ::toggleScoreCard), LayoutParams(0, dp(54), 1f).apply { rightMargin = dp(5) })
            val saved = when {
                model.beautifyStarted -> model.savedBeautified
                model.showAdjusted -> model.savedEnhanced
                else -> model.savedOriginal
            }
            photoActions.addView(
                button(if (saved) "Saved" else "Save", true, events.save).apply {
                    isEnabled = !saved && (!model.beautifyStarted || model.hasBeautify)
                },
                LayoutParams(0, dp(54), 1f).apply { rightMargin = dp(5) }
            )
            photoActions.addView(button(if (model.imported) "Another" else "Retake", false, events.next), LayoutParams(0, dp(54), 1f))
            photoActions.addView(
                button("⋯", false) {
                    val anchor = photoActions.getChildAt(3)
                    PopupMenu(context, anchor).apply {
                        menu.add("Back to camera").setOnMenuItemClickListener {
                            events.live()
                            true
                        }
                        menu.add("Settings and history").setOnMenuItemClickListener {
                            events.settings()
                            true
                        }
                        if (model.adjusted == null && !model.beautifyStarted) {
                            menu.add(context.getString(R.string.enhance_title)).setOnMenuItemClickListener {
                                events.enhance()
                                true
                            }
                        }
                        if (!model.hasBeautify && !model.beautifyStarted) {
                            menu.add(context.getString(R.string.beautify_title)).setOnMenuItemClickListener {
                                events.beautify()
                                true
                            }
                        }
                        show()
                    }
                }.apply { contentDescription = "More photo actions" },
                LayoutParams(dp(46), dp(54)).apply { leftMargin = dp(5) }
            )
            return
        }
        val mode = model.captureMode
        if (mode != CaptureMode.PHOTO) {
            renderRecordActions(model, ready, events)
            return
        }
        quickActions.addView(
            ImageButton(context).apply {
                setImageResource(android.R.drawable.ic_menu_gallery)
                setColorFilter(Color.WHITE)
                setPadding(dp(8), dp(8), dp(8), dp(8))
                setOnClickListener { events.choose() }
                contentDescription = "Choose photo"
                background = GradientDrawable().apply {
                    setColor(CameraPalette.control)
                    cornerRadius = dp(12).toFloat()
                    setStroke(dp(1), Color.WHITE)
                }
            },
            FrameLayout.LayoutParams(dp(48), dp(48), Gravity.START or Gravity.CENTER_VERTICAL).apply { marginStart = dp(12) }
        )
        addPhotoThumb(model, events)
        quickActions.addView(
            FrameLayout(context).apply {
                contentDescription = if (ready) "Take photo" else "Enable camera"
                isFocusable = true
                setOnClickListener {
                    performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                    events.capture()
                }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.BLACK)
                    setStroke(dp(2), Color.WHITE)
                }
                addView(
                    android.view.View(context).apply {
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(Color.WHITE)
                        }
                    },
                    FrameLayout.LayoutParams(dp(54), dp(54), Gravity.CENTER)
                )
            },
            FrameLayout.LayoutParams(dp(68), dp(68), Gravity.CENTER)
        )
        quickActions.addView(
            button(
                if (model.liveGuidance) "Ⅱ Pause" else "☆ Score",
                false,
                if (model.liveGuidance) events.pauseGuidance else ::scoreNow
            ).apply { isEnabled = ready },
            FrameLayout.LayoutParams(dp(92), dp(46), Gravity.END or Gravity.CENTER_VERTICAL).apply { marginEnd = dp(12) }
        )
    }

    /* Generated with the assistance of Anthropic Claude */
    /** T-39: Photo | Video above the shutter; hidden in scan mode and fixed while a video records. */
    private fun renderCaptureModes(model: SessionViewModel, busy: Boolean, ready: Boolean, live: Boolean, events: Events) {
        captureModes.removeAllViews()
        val shown = live && !busy && ready && model.captureMode != CaptureMode.SCAN
        captureModes.visibility = if (shown) VISIBLE else GONE
        if (!shown) return
        val enabled = model.recordingMillis == null
        listOf(CaptureMode.PHOTO to R.string.capture_mode_photo, CaptureMode.VIDEO to R.string.capture_mode_video).forEach { (mode, title) ->
            val selected = model.captureMode == mode
            captureModes.addView(label(context.getString(title), 14).apply {
                gravity = Gravity.CENTER
                setTypeface(typeface, if (selected) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(if (selected) CameraPalette.accent else Color.LTGRAY)
                alpha = if (enabled || selected) 1f else 0.4f
                isSelected = selected
                isEnabled = enabled
                contentDescription = context.getString(R.string.capture_mode_description, context.getString(title))
                setOnClickListener { if (!selected) events.captureMode(mode) }
            }, LayoutParams(dp(84), -1))
        }
    }

    /** T-39: the timer while recording; in scan mode the hint to walk and the warning when the phone turns fast. */
    private fun renderRecording(model: SessionViewModel, live: Boolean, events: Events) {
        val elapsed = model.recordingMillis
        val scan = model.captureMode == CaptureMode.SCAN
        recordChip.visibility = if (live && elapsed != null) VISIBLE else GONE
        if (elapsed != null) {
            val clock = RecordingFormat.clock(elapsed)
            recordChip.text = "●  " + if (scan) {
                context.getString(R.string.scan_timer, clock, RecordingFormat.clock(RecordingFormat.SCAN_MAX_MILLIS))
            } else {
                clock
            }
            recordChip.setTextColor(Color.rgb(255, 82, 82))
            recordChip.contentDescription = context.getString(R.string.video_recording_status) + " " + clock
        }
        val saved = model.savedVideo
        savedChip.visibility = if (live && saved != null && elapsed == null && model.captureMode == CaptureMode.VIDEO) VISIBLE else GONE
        savedText.text = context.getString(R.string.video_saved_notice)
        savedOpen.text = context.getString(R.string.video_open)
        savedChip.contentDescription = context.getString(R.string.video_saved_notice) + ". " + context.getString(R.string.video_open_description)
        savedChip.setOnClickListener { saved?.let(events.openVideo) }
        scanHint.text = scanHintText()
        scanHint.visibility = if (live && scan) VISIBLE else GONE
        turnWarning.text = context.getString(R.string.scan_too_fast)
        turnWarning.visibility = if (live && scan && model.turningFast) VISIBLE else GONE
        if (turnWarning.visibility == VISIBLE) turnWarning.bringToFront()
    }

    /** The advice line in Walk In's text colour, the note under it muted. */
    private fun scanHintText(): CharSequence {
        val hint = context.getString(R.string.scan_hint)
        val split = hint.indexOf('\n')
        if (split < 0) return hint
        return android.text.SpannableString(hint).apply {
            setSpan(android.text.style.ForegroundColorSpan(WalkInStyle.muted), split + 1, hint.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(android.text.style.RelativeSizeSpan(0.92f), split + 1, hint.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    /** T-39: Video and Scan mode: the red record button, which turns into a stop square while recording. */
    private fun renderRecordActions(model: SessionViewModel, ready: Boolean, events: Events) {
        val recording = model.recordingMillis != null
        if (model.captureMode == CaptureMode.SCAN) {
            quickActions.addView(
                button(context.getString(R.string.scan_cancel), false, events.cancelScan),
                FrameLayout.LayoutParams(dp(92), dp(46), Gravity.START or Gravity.CENTER_VERTICAL).apply { marginStart = dp(12) }
            )
        } else if (!recording) {
            addPhotoThumb(model, events)
        }
        quickActions.addView(
            FrameLayout(context).apply {
                contentDescription = context.getString(if (recording) R.string.record_stop else R.string.record_start)
                isFocusable = true
                isEnabled = ready
                alpha = if (ready) 1f else 0.5f
                setOnClickListener {
                    performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                    events.capture()
                }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.BLACK)
                    setStroke(dp(2), Color.WHITE)
                }
                val side = if (recording) dp(26) else dp(54)
                addView(
                    android.view.View(context).apply {
                        background = GradientDrawable().apply {
                            if (recording) cornerRadius = dp(6).toFloat() else shape = GradientDrawable.OVAL
                            setColor(Color.rgb(235, 52, 52))
                        }
                    },
                    FrameLayout.LayoutParams(side, side, Gravity.CENTER)
                )
            },
            FrameLayout.LayoutParams(dp(68), dp(68), Gravity.CENTER)
        )
    }

    /* Generated with the assistance of Anthropic Claude */
    private var thumbKey: String? = null
    private var thumbBitmap: Bitmap? = null
    private var thumbView: ImageView? = null

    /** The photo just left with Back or Retake stays one tap away, like the thumbnail of a camera app (T-36). */
    private fun addPhotoThumb(model: SessionViewModel, events: Events) {
        val pending = model.original
        val shown = pending ?: model.recentPhoto ?: return
        quickActions.addView(
            photoThumb(shown) { if (pending != null) events.compare(model.showAdjusted) else events.resume() },
            FrameLayout.LayoutParams(dp(48), dp(48), Gravity.START or Gravity.CENTER_VERTICAL).apply { marginStart = dp(70) }
        )
    }

    /** A small rounded thumbnail of [file]; it is decoded once off the main thread and reused across redraws. */
    private fun photoThumb(file: java.io.File, open: () -> Unit): ImageView = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        contentDescription = context.getString(R.string.open_last_photo)
        background = GradientDrawable().apply {
            setColor(CameraPalette.control)
            cornerRadius = dp(12).toFloat()
            setStroke(dp(2), Color.WHITE)
        }
        clipToOutline = true
        setPadding(dp(2), dp(2), dp(2), dp(2))
        setOnClickListener {
            performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK)
            open()
        }
        thumbView = this
        val key = "${file.absolutePath}:${file.lastModified()}"
        if (key == thumbKey) {
            setImageBitmap(thumbBitmap)
            return@apply
        }
        val side = dp(96)
        Thread {
            val bitmap = runCatching { android.media.ThumbnailUtils.createImageThumbnail(file, android.util.Size(side, side), null) }.getOrNull()
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                if (bitmap == null) return@post
                thumbKey = key
                thumbBitmap = bitmap
                thumbView?.takeIf { it.isAttachedToWindow }?.setImageBitmap(bitmap)
            }
        }.apply { name = "PhotoThumb" }.start()
    }

    /* Generated with the assistance of Anthropic Claude */
    /**
     * T-38: the camera's Score button always scores the current view again (Score -> adjust -> Score again) and opens
     * the card; the card closes with Back. Before, a second tap only hid the card and never scored again.
     */
    private fun scoreNow() {
        scoreCardOpen = true
        if (currentScoringState == ScoringState.Loading) return
        currentEvents?.score?.invoke()
    }

    private fun toggleScoreCard() {
        scoreCardOpen = !scoreCardOpen
        if (!scoreCardOpen) scoreDetailsExpanded = false
        if (scoreCardOpen && (currentScoringState == ScoringState.Idle || currentScoringState == ScoringState.RecoverableError || !scoreMatchesSource && currentScoringState != ScoringState.Loading)) {
            currentEvents?.score?.invoke()
        } else {
            scoreCard.visibility = if (scoreCardOpen) VISIBLE else GONE
            renderScoreDetails()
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

    private fun resultActions(model: SessionViewModel, hasEdit: Boolean, events: Events) {
        action(
            context.getString(
                if (model.shotScore?.forPhoto == true) {
                    R.string.guidance_score_again
                } else {
                    R.string.guidance_score_photo
                }
            ),
            false,
            events.score
        )
        if (!hasEdit) {
            action(context.getString(R.string.enhance_title), true, events.enhance)
            if (!model.hasBeautify && !model.beautifyStarted) action(context.getString(R.string.beautify_title), false, events.beautify)
        } else {
            val selected = if (model.showAdjusted) "enhanced" else "original"
            val saved = if (model.showAdjusted) model.savedEnhanced else model.savedOriginal
            val savedLabel = if (model.imported && !model.showAdjusted) "Original file kept" else "Saved to Photos"
            action(if (saved) savedLabel else "Save $selected", true, events.save).isEnabled = !saved
        }
        action(if (model.imported) "Choose another" else "Take another", false, events.next)
        if (!hasEdit && !model.savedOriginal) action("Save original", false, events.save)
    }

    private fun action(text: String, primary: Boolean, click: () -> Unit) = button(text, primary, click).also {
        actionPager.addView(it, FrameLayout.LayoutParams(-1, -1))
    }
    private fun button(text: String, primary: Boolean, click: () -> Unit) = Button(context).apply {
        this.text = text
        isAllCaps = false
        textSize = 14f
        val states = arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf())
        setTextColor(android.content.res.ColorStateList(states, intArrayOf(CameraPalette.muted, if (primary) Color.BLACK else Color.WHITE)))
        background = GradientDrawable().apply {
            setColor(android.content.res.ColorStateList(states, intArrayOf(CameraPalette.surface, if (primary) Color.WHITE else CameraPalette.control)))
            cornerRadius = dp(28).toFloat()
        }
        setOnClickListener { click() }
    }
    private fun label(text: String, size: Int) = TextView(context).apply {
        this.text = text
        textSize = size.toFloat()
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER_VERTICAL
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private companion object {
        const val FILM_COLUMN_DP = 84
        const val FILM_FADE_MS = 220L
    }

    data class Events(
        val capture: () -> Unit,
        val compose: () -> Unit,
        val score: () -> Unit,
        val mode: (Boolean) -> Unit,
        val pauseGuidance: () -> Unit,
        val zoom: (Double) -> Unit,
        val previewZoom: (Double) -> Unit,
        val exposure: (Double) -> Unit,
        val focus: (FocusPoint) -> Unit,
        val flip: () -> Unit,
        val flash: () -> Unit,
        val grid: () -> Unit,
        val levelAvailable: Boolean,
        val level: () -> Unit,
        val choose: () -> Unit,
        val enhance: () -> Unit,
        val beautify: () -> Unit,
        val compare: (Boolean) -> Unit,
        val live: () -> Unit,
        val save: () -> Unit,
        val next: () -> Unit,
        val resume: () -> Unit,
        val cancel: () -> Unit,
        val closeEnhancement: () -> Unit,
        val reset: () -> Unit,
        val fix: () -> Unit,
        /** T-35: zooms in to the Better frame box in small steps once the guide has lined it up. */
        val guideZoom: () -> Unit = {},
        val explain: () -> Unit,
        val settings: () -> Unit,
        val sphere: () -> Unit,
        val walkIn: () -> Unit,
        val film: (FilmStock?) -> Unit,
        /** T-39: switches the main camera between Photo and Video. */
        val captureMode: (CaptureMode) -> Unit = {},
        /** T-39: leaves scan mode without a recording. */
        val cancelScan: () -> Unit = {},
        /** T-39: opens a video just saved to the gallery. */
        val openVideo: (android.net.Uri) -> Unit = {}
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
        Animation.RELATIVE_TO_PARENT,
        from,
        Animation.RELATIVE_TO_PARENT,
        to,
        Animation.RELATIVE_TO_PARENT,
        0f,
        Animation.RELATIVE_TO_PARENT,
        0f
    ).apply { duration = 160 }
}
