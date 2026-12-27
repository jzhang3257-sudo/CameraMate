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
import edu.wisc.cameramate.R
import edu.wisc.cameramate.domain.logic.CaptureMode
import edu.wisc.cameramate.ui.CameraPalette
import edu.wisc.cameramate.ui.viewmodel.SessionViewModel

/** Compact camera toolbar matching the viewfinder header. */
class CameraControls(context: Context) : LinearLayout(context) {
    init { gravity = Gravity.CENTER_VERTICAL }

    private val filmIcon = FilmIconDrawable(resources.displayMetrics.density)

    fun render(
        model: SessionViewModel,
        enabled: Boolean,
        recording: Boolean,
        events: CameraScreen.Events,
        filmOpen: Boolean,
        onFilm: () -> Unit,
        onMore: () -> Unit
    ) {
        // T-39: Video mode has the same tools as Photo mode. The flash is a torch there, the film roll is recorded,
        // and only switching the camera waits until a video is stopped (it would end the recording).
        val video = model.captureMode == CaptureMode.VIDEO
        removeAllViews()
        if (video) {
            val torch = context.getString(if (model.torch) R.string.video_torch_on else R.string.video_torch_off)
            tool("ϟ", torch, enabled && model.hasFlash, events.flash)
                .setTextColor(if (model.torch) CameraPalette.accent else Color.WHITE)
        } else {
            val flash = when (model.flashMode) {
                ImageCapture.FLASH_MODE_AUTO -> "Auto"
                ImageCapture.FLASH_MODE_ON -> "On"
                else -> "Off"
            }
            tool("ϟ", "Flash $flash", enabled && model.hasFlash, events.flash)
        }
        tool("▦", if (model.grid) "Grid on" else "Grid off", enabled, events.grid)
        tool("⊕", if (model.levelEnabled) "Horizon level on" else "Horizon level off", enabled && events.levelAvailable, events.level)
            .setTextColor(if (model.levelEnabled) CameraPalette.accent else Color.WHITE)
        tool("⇄", if (model.lensFacing == CameraSelector.LENS_FACING_BACK) "Switch to front camera" else "Switch to back camera", enabled && !recording && model.canFlip, events.flip)
        filmTool(model, enabled && (!video || model.filmInFrames), filmOpen, onFilm)
        tool("☷", "Camera controls", enabled, onMore)
    }

    /* Generated with the assistance of Anthropic Claude */
    /** T-34: opens the film roll column; accent while a film is loaded or the column is open. */
    private fun filmTool(model: SessionViewModel, enabled: Boolean, filmOpen: Boolean, onFilm: () -> Unit) {
        filmIcon.iconColor = if (model.film != null || filmOpen) CameraPalette.accent else Color.WHITE
        val film = model.film?.let { filmName(context, it) }
        val description = if (film != null) context.getString(R.string.film_open_loaded, film) else context.getString(R.string.film_open)
        tool("", description, enabled, onFilm).foreground =
            android.graphics.drawable.InsetDrawable(filmIcon, (10 * resources.displayMetrics.density).toInt())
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
            // Six tools since T-34: narrower ones below 400 dp leave room for the CameraMate title.
            val width = if (resources.configuration.screenWidthDp < 400) 36 else 40
            button.setPadding(0, 0, 0, 0)
            addView(button, LayoutParams((width * resources.displayMetrics.density).toInt(), (42 * resources.displayMetrics.density).toInt()))
        }
}
