/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate.ui.camera

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.widget.Button
import android.widget.LinearLayout
import androidx.camera.core.ImageCapture
import edu.wisc.cameramate.ui.viewmodel.SessionViewModel
import java.util.Locale

/** Local camera controls remain available without a network or AI provider. */
class CameraControls(context: Context) : LinearLayout(context) {
    init {
        orientation = VERTICAL
        background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.TRANSPARENT, Color.argb(135, 14, 20, 24))
        )
    }

    fun render(model: SessionViewModel, enabled: Boolean, events: CameraScreen.Events) {
        removeAllViews()
        val tools = row()
        item(tools, if (model.lensFacing == 1) "Front" else "Rear", enabled && model.canFlip, events.flip)
        val flash = when (model.flashMode) {
            ImageCapture.FLASH_MODE_AUTO -> "Auto"
            ImageCapture.FLASH_MODE_ON -> "On"
            else -> "Off"
        }
        item(tools, "Flash $flash", enabled && model.hasFlash, events.flash)
        item(tools, if (model.grid) "Grid on" else "Grid off", enabled, events.grid)
        val exposure = row()
        item(exposure, "EV -", enabled && model.desiredCamera.exposureEv > model.exposureMin + 0.001) { events.exposure(-model.exposureStep) }
        item(exposure, "Reset", enabled, events.reset)
        item(exposure, "EV +", enabled && model.desiredCamera.exposureEv < model.exposureMax - 0.001) { events.exposure(model.exposureStep) }
        val zoom = row()
        listOf(model.zoomMin, 1.0, 2.0, 5.0).filter { it in model.zoomMin..model.zoomMax }.distinct().forEach { value ->
            item(zoom, String.format(Locale.US, "%.1fx", value), enabled) { events.zoom(value) }
        }
    }

    private fun row() = LinearLayout(context).also { addView(it, LayoutParams(-1, -2)) }
    private fun item(row: LinearLayout, label: String, enabled: Boolean, click: () -> Unit) {
        row.addView(
            Button(context).apply {
                text = label
                isAllCaps = false
                textSize = 12f
                setTextColor(Color.WHITE)
                isEnabled = enabled
                alpha = if (enabled) 1f else 0.45f
                setBackgroundColor(Color.TRANSPARENT)
                setOnClickListener { click() }
            },
            LayoutParams(0, (48 * resources.displayMetrics.density).toInt(), 1f)
        )
    }
}
