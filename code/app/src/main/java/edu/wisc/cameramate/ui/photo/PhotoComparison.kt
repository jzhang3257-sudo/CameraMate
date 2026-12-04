/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate.ui.photo

import android.graphics.Bitmap
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.lifecycle.LifecycleCoroutineScope
import edu.wisc.cameramate.R
import edu.wisc.cameramate.domain.model.EnhancementRules
import edu.wisc.cameramate.image.ImagePipeline
import edu.wisc.cameramate.ui.CameraPalette
import edu.wisc.cameramate.ui.viewmodel.SessionViewModel
import kotlinx.coroutines.*
import java.io.File

/** Four bounded bitmaps shared with the expanded image; expansion never decodes or requests again. */
class PhotoComparison(private val host: FrameLayout, private val scope: LifecycleCoroutineScope) {
    private var path: String? = null
    private var job: Job? = null
    private val bitmaps = linkedMapOf<String, Bitmap>()
    private var expanded: FrameLayout? = null
    private var expandedImage: ImageView? = null
    private var rail: ScrollView? = null

    fun show(model: SessionViewModel, onChange: () -> Unit, onError: () -> Unit) {
        val requested = model.variantsPath ?: return clear()
        if (path == requested) {
            expanded?.visibility = if (model.expandedPhoto) View.VISIBLE else View.GONE
            expandedImage?.setImageBitmap(bitmaps[model.selectedStyle])
            expandedImage?.contentDescription = name(model.selectedStyle)
            host.isEnabled = !model.saving
            return
        }
        clear()
        path = requested
        job = scope.launch {
            val loaded = linkedMapOf<String, Bitmap>()
            try {
                withContext(Dispatchers.IO) {
                    for (style in listOf("original") + EnhancementRules.styles) {
                        ensureActive()
                        loaded[style] = ImagePipeline.decode(File(requested, "$style.jpg"), 720)
                    }
                }
                ensureActive()
                if (path != requested) return@launch
                bitmaps.putAll(loaded)
                loaded.clear()
                build(model, onChange)
            } catch (e: CancellationException) { throw e
            } catch (_: Exception) { path = null; onError()
            } finally { loaded.values.forEach(Bitmap::recycle) }
        }
    }
    private fun name(style: String): String = host.context.getString(when (style) {
        "natural" -> R.string.enhance_natural
        "vivid" -> R.string.enhance_vivid
        "cinematic" -> R.string.enhance_cinematic
        else -> R.string.photo_original
    })
    private fun build(model: SessionViewModel, onChange: () -> Unit) {
        val context = host.context
        fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()
        fun image(style: String) = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageBitmap(bitmaps[style])
            contentDescription = name(style)
        }
        fun tile(style: String): LinearLayout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(6), dp(6), dp(6))
            addView(TextView(context).apply {
                text = name(style); setTextColor(Color.WHITE); gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
            addView(image(style), LinearLayout.LayoutParams(-1, 0, 1f))
            contentDescription = name(style)
            setOnClickListener {
                if (!model.saving) { model.selectVariant(style); onChange() }
            }
        }
        val columns = LinearLayout(context).apply { setPadding(dp(4), dp(4), dp(4), dp(4)) }
        columns.addView(tile("original"), LinearLayout.LayoutParams(0, -1, 1f))
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        EnhancementRules.styles.forEach { style ->
            list.addView(tile(style), LinearLayout.LayoutParams(-1, maxOf(dp(180), (host.height * 0.68).toInt())))
        }
        rail = ScrollView(context).apply {
            addView(list)
            setOnScrollChangeListener { _, _, y, _, _ -> model.comparisonScroll = y }
        }
        columns.addView(rail, LinearLayout.LayoutParams(0, -1, 1f))
        host.addView(columns, FrameLayout.LayoutParams(-1, -1))
        expandedImage = image(model.selectedStyle).apply {
            setOnClickListener { model.expandedPhoto = false; onChange() }
        }
        expanded = FrameLayout(context).apply {
            setBackgroundColor(CameraPalette.surface)
            addView(expandedImage, FrameLayout.LayoutParams(-1, -1))
            addView(Button(context).apply {
                text = context.getString(R.string.enhance_close)
                contentDescription = context.getString(R.string.enhance_return_compare)
                setOnClickListener { model.expandedPhoto = false; onChange() }
            }, FrameLayout.LayoutParams(dp(52), dp(52), Gravity.TOP or Gravity.END))
            visibility = if (model.expandedPhoto) View.VISIBLE else View.GONE
        }
        host.addView(expanded, FrameLayout.LayoutParams(-1, -1))
        val scroll = model.comparisonScroll
        rail?.post { rail?.scrollTo(0, scroll) }
    }
    fun clear() {
        job?.cancel()
        path = null
        host.removeAllViews()
        expanded = null
        expandedImage = null
        rail = null
        bitmaps.values.forEach(Bitmap::recycle)
        bitmaps.clear()
    }
}
