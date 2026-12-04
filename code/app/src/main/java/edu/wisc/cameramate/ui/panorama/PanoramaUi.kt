/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.ui.panorama

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.format.Formatter
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import edu.wisc.cameramate.R
import edu.wisc.cameramate.data.local.QueueState
import edu.wisc.cameramate.data.local.SphereSet
import edu.wisc.cameramate.data.local.SphereSetStatus
import edu.wisc.cameramate.data.local.StitchFailure
import edu.wisc.cameramate.domain.model.FieldOfView
import edu.wisc.cameramate.ui.CameraPalette
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlin.math.max
import kotlin.math.roundToInt

/** Shared look and wording of the 360° screens built in code (capture, album, set page). */
internal object PanoramaUi {
    fun dp(context: Context, value: Int) = (value * context.resources.displayMetrics.density).toInt()

    fun text(context: Context, size: Int, bold: Boolean = false) = TextView(context).apply {
        textSize = size.toFloat()
        setTextColor(Color.WHITE)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    fun button(context: Context, label: String, primary: Boolean, click: () -> Unit) = Button(context).apply {
        text = label
        isAllCaps = false
        setTextColor(if (primary) Color.BLACK else Color.WHITE)
        background = GradientDrawable().apply {
            cornerRadius = dp(context, 14).toFloat()
            setColor(if (primary) Color.WHITE else CameraPalette.control)
        }
        setOnClickListener { click() }
    }

    /** A top bar with a back arrow and a title, as on the other 360° screens. */
    fun bar(context: Context, title: String, back: () -> Unit): LinearLayout = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(Color.argb(150, 0, 0, 0))
        addView(
            button(context, "‹", false, back).apply { contentDescription = context.getString(R.string.viewer_back) },
            LinearLayout.LayoutParams(dp(context, 48), dp(context, 48))
        )
        addView(
            text(context, 16, bold = true).apply {
                this.text = title
                setPadding(dp(context, 12), 0, 0, 0)
            },
            LinearLayout.LayoutParams(0, -2, 1f)
        )
    }

    fun date(millis: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(millis))

    fun size(context: Context, bytes: Long): String = Formatter.formatShortFileSize(context, bytes)

    /** One line on where a set stands; the queue (waiting, stitching) wins over what the folder says. */
    fun status(context: Context, set: SphereSet, queue: QueueState?): String = when {
        queue is QueueState.Stitching -> context.getString(R.string.album_status_stitching, (queue.progress * 100).roundToInt())
        queue == QueueState.Waiting -> context.getString(R.string.album_status_waiting)
        set.status == SphereSetStatus.DONE ->
            context.getString(if (set.savedToPhotos) R.string.album_status_done_saved else R.string.album_status_done)
        set.status == SphereSetStatus.INTERRUPTED -> context.getString(R.string.album_status_interrupted, set.taken, set.total)
        set.status == SphereSetStatus.FAILED -> context.getString(R.string.album_status_failed)
        else -> context.getString(R.string.album_status_ready)
    }

    fun failure(failure: StitchFailure?): Int = when (failure) {
        StitchFailure.MEMORY -> R.string.sphere_stitch_memory
        StitchFailure.INCOMPLETE -> R.string.sphere_stitch_incomplete
        else -> R.string.sphere_stitch_failed
    }

    /** A shot decoded upright (EXIF orientation applied) within [maxSide] pixels, for the line-up overlay. */
    @SuppressLint("ExifInterface") // The framework reader is reliable from API 24; minSdk is 29.
    fun uprightShot(file: File, maxSide: Int): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val decoded = BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: error("Could not read ${file.name}.")
        val degrees = when (android.media.ExifInterface(file.absolutePath).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)) {
            6 -> 90f
            3 -> 180f
            8 -> 270f
            else -> 0f
        }
        if (degrees == 0f) return decoded
        val upright = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, Matrix().apply { setRotate(degrees) }, true)
        if (upright !== decoded) decoded.recycle()
        return upright
    }

    /**
     * The part of an equirectangular 360° photo a portrait shot facing the start direction would see (longitude 0 is the
     * centre column), for lining up again when a set's shots were deleted. Close enough near the horizon to line up by.
     */
    fun startView(photo: File, fov: FieldOfView): Bitmap {
        val decoder = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            BitmapRegionDecoder.newInstance(photo.absolutePath)
        } else {
            @Suppress("DEPRECATION")
            BitmapRegionDecoder.newInstance(photo.absolutePath, false)
        } ?: error("Could not read the 360° photo.")
        try {
            val w = decoder.width
            val h = decoder.height
            val halfW = (w * fov.horizontalDeg / 360.0 / 2).roundToInt()
            val halfH = (h * fov.verticalDeg / 180.0 / 2).roundToInt()
            val region = Rect(w / 2 - halfW, h / 2 - halfH, w / 2 + halfW, h / 2 + halfH)
            return decoder.decodeRegion(region, BitmapFactory.Options()) ?: error("Could not read the 360° photo.")
        } finally {
            decoder.recycle()
        }
    }
}
