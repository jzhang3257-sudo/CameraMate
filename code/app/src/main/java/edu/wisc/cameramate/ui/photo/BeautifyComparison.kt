/* Generated with the assistance of DeepSeek */
package edu.wisc.cameramate.ui.photo

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import androidx.core.graphics.withSave
import androidx.core.view.isNotEmpty
import androidx.lifecycle.LifecycleCoroutineScope
import edu.wisc.cameramate.R
import edu.wisc.cameramate.data.local.PhotoStorage
import edu.wisc.cameramate.image.ImagePipeline
import edu.wisc.cameramate.ui.viewmodel.SessionViewModel
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Before/after beauty preview: one bounded original and one result, a drag divider, and an
 * accessible "Show original / Show result" toggle for TalkBack users who cannot drag.
 */
class BeautifyComparison(private val host: FrameLayout, private val scope: LifecycleCoroutineScope) {
    private var path: String? = null
    private var job: Job? = null
    private var original: Bitmap? = null
    private var result: Bitmap? = null
    private var splitView: SplitView? = null
    private var toggle: Button? = null

    fun show(model: SessionViewModel, onChange: () -> Unit, onError: () -> Unit) {
        val requested = model.beautifyPath ?: return clear()
        if (path == requested && host.isNotEmpty()) {
            splitView?.contentDescription = description()
            val showingOriginal = splitView?.mode == SplitView.Mode.ORIGINAL
            toggle?.text = host.context.getString(
                if (showingOriginal) R.string.beautify_show_result else R.string.beautify_show_original
            )
            return
        }
        clear()
        path = requested
        job = scope.launch {
            var before: Bitmap? = null
            var after: Bitmap? = null
            try {
                withContext(Dispatchers.IO) {
                    before = ImagePipeline.decode(File(requested, "original.jpg"), 720)
                    after = ImagePipeline.decode(PhotoStorage.beautifyResultFile(File(requested)), 720)
                }
                ensureActive()
                if (path != requested) return@launch
                original = before
                result = after
                before = null
                after = null
                build(onChange)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                path = null
                onError()
            } finally {
                before?.recycle()
                after?.recycle()
            }
        }
    }

    private fun build(onChange: () -> Unit) {
        val context = host.context
        val split = SplitView(context, checkNotNull(original), checkNotNull(result)).apply {
            contentDescription = description()
        }
        splitView = split
        host.addView(split, FrameLayout.LayoutParams(-1, -1))
        val button = Button(context).apply {
            text = context.getString(R.string.beautify_show_original)
            isAllCaps = false
            textSize = 12f
            setPadding(dp(16), dp(6), dp(16), dp(6))
            minimumHeight = dp(48)
            setTextColor(Color.WHITE)
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.argb(180, 0, 0, 0))
                cornerRadius = (18 * resources.displayMetrics.density)
                setStroke((1 * resources.displayMetrics.density).toInt(), Color.argb(120, 255, 255, 255))
            }
            contentDescription = context.getString(R.string.beautify_compare_accessibility)
            setOnClickListener {
                split.mode = if (split.mode == SplitView.Mode.ORIGINAL) SplitView.Mode.RESULT else SplitView.Mode.ORIGINAL
                text = context.getString(if (split.mode == SplitView.Mode.ORIGINAL) R.string.beautify_show_result else R.string.beautify_show_original)
                split.contentDescription = description()
                onChange()
            }
        }
        toggle = button
        host.addView(
            button,
            FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply {
                rightMargin = dp(8)
                bottomMargin = dp(8)
            }
        )
    }

    private fun description(): String = host.context.getString(R.string.beautify_compare_description)

    private fun dp(value: Int): Int = (value * host.resources.displayMetrics.density).toInt()

    fun clear() {
        job?.cancel()
        path = null
        host.removeAllViews()
        splitView = null
        toggle = null
        original?.recycle()
        result?.recycle()
        original = null
        result = null
    }

    private class SplitView(context: android.content.Context, private val before: Bitmap, private val after: Bitmap) : View(context) {
        enum class Mode { COMPARE, ORIGINAL, RESULT }

        var mode = Mode.COMPARE
            set(value) {
                field = value
                invalidate()
            }
        private var split = 0.5f
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { isAntiAlias = true }
        private val divider = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            strokeWidth = 2f * resources.displayMetrics.density
        }
        private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 11f * resources.displayMetrics.scaledDensity
            setShadowLayer(3f, 0f, 1f, Color.BLACK)
        }
        private val destination = RectF()
        private val resultDestination = RectF()

        private fun fit(bitmap: Bitmap, bounds: RectF) {
            val scale = minOf(width.toFloat() / bitmap.width, height.toFloat() / bitmap.height)
            val drawWidth = bitmap.width * scale
            val drawHeight = bitmap.height * scale
            val left = (width - drawWidth) / 2f
            val top = (height - drawHeight) / 2f
            bounds.set(left, top, left + drawWidth, top + drawHeight)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            fit(before, destination)
            fit(after, resultDestination)
            when (mode) {
                Mode.ORIGINAL -> canvas.drawBitmap(before, null, destination, paint)
                Mode.RESULT -> canvas.drawBitmap(after, null, resultDestination, paint)
                Mode.COMPARE -> {
                    val x = destination.left + destination.width() * split
                    canvas.withSave {
                        clipRect(0f, 0f, x, height.toFloat())
                        drawBitmap(before, null, destination, paint)
                    }
                    canvas.withSave {
                        clipRect(x, 0f, width.toFloat(), height.toFloat())
                        drawBitmap(after, null, resultDestination, paint)
                    }
                    canvas.drawLine(
                        x, minOf(destination.top, resultDestination.top),
                        x, maxOf(destination.bottom, resultDestination.bottom), divider
                    )
                }
            }
            canvas.drawText(context.getString(R.string.beautify_compare_original), destination.left + 10f, destination.top + 20f, label)
            val resultText = context.getString(R.string.beautify_compare_result)
            canvas.drawText(resultText, resultDestination.right - label.measureText(resultText) - 10f, resultDestination.top + 20f, label)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    if (destination.width() > 0f) {
                        split = ((event.x - destination.left) / destination.width()).coerceIn(0f, 1f)
                        mode = Mode.COMPARE
                        invalidate()
                    }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    performClick()
                    return true
                }
            }
            return super.onTouchEvent(event)
        }

        override fun performClick(): Boolean {
            super.performClick()
            return true
        }
    }
}
