/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate.ui.camera

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import edu.wisc.cameramate.ui.CameraPalette
import edu.wisc.cameramate.ui.viewmodel.SessionViewModel

/** Compact camera toolbar matching the viewfinder header. */
class CameraControls(context: Context) : LinearLayout(context) {
    init { gravity = Gravity.CENTER_VERTICAL }

    fun render(model: SessionViewModel, enabled: Boolean, events: CameraScreen.Events, onMore: () -> Unit) {
        removeAllViews()
        val flash = when (model.flashMode) {
            ImageCapture.FLASH_MODE_AUTO -> "Auto"
            ImageCapture.FLASH_MODE_ON -> "On"
            else -> "Off"
        }
        tool("ϟ", "Flash $flash", enabled && model.hasFlash, events.flash)
        tool("▦", if (model.grid) "Grid on" else "Grid off", enabled, events.grid)
        tool("⊕", if (model.levelEnabled) "Horizon level on" else "Horizon level off", enabled && events.levelAvailable, events.level)
            .setTextColor(if (model.levelEnabled) CameraPalette.accent else Color.WHITE)
        tool("⇄", if (model.lensFacing == CameraSelector.LENS_FACING_BACK) "Switch to front camera" else "Switch to back camera", enabled && model.canFlip, events.flip)
        tool("☷", "Camera controls", enabled, onMore)
    }

    private fun tool(symbol: String, description: String, enabled: Boolean, action: () -> Unit): Button =
        Button(context).also { button ->
            button.text = symbol
            button.textSize = 20f
            button.isAllCaps = false
            button.contentDescription = description
            button.setTextColor(Color.WHITE)
            button.background = GradientDrawable().apply { setColor(Color.TRANSPARENT) }
            button.isEnabled = enabled
            button.alpha = if (enabled) 1f else 0.4f
            button.setOnClickListener { action() }
            addView(button, LayoutParams((42 * resources.displayMetrics.density).toInt(), (42 * resources.displayMetrics.density).toInt()))
        }
}
