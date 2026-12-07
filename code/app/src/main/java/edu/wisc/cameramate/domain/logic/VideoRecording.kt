/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.domain.logic

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.atan
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * T-39: what the camera screen shoots. [PHOTO] and [VIDEO] are the user's switch on the main camera; [SCAN] is the
 * same screen opened from Walk In's New scan, recording a walk for a 3D model.
 */
enum class CaptureMode { PHOTO, VIDEO, SCAN }

/** The recording size asked of CameraX; it falls back to a smaller one when the camera cannot record it. */
enum class VideoSize { FHD, HD }

/**
 * How a mode records. Scan mode fixes everything that changes the picture between frames or between scans, so
 * COLMAP sees one camera: the back main lens at 1x, 1080p at 30 fps, SDR, without stabilisation (which crops and
 * warps each frame differently), sound, film look or effects.
 */
data class RecordingFormat(
    val size: VideoSize,
    /** Frames a second the camera is asked for; null leaves the camera's own choice. */
    val frameRate: Int?,
    /** Sound is recorded when the user allows the microphone. */
    val audio: Boolean,
    /** Photos can still be taken: ImageCapture stays bound when the camera allows three use cases. */
    val keepPhotoCapture: Boolean,
    /** Video stabilisation: false turns it off, null leaves the camera's default. */
    val stabilization: Boolean?,
    /** Only the back main camera: no front camera and no switch to the ultrawide. */
    val backMainOnly: Boolean,
    /** Zoom held at this ratio while recording; null lets the user zoom. */
    val fixedZoom: Double?,
    /** The chosen film roll's look is drawn into the preview and the recorded video. */
    val filmAllowed: Boolean,
    /** The recording stops by itself after this long; null records until the user stops. */
    val maxDurationMillis: Long?,
    /** Saved to the gallery (Movies/CameraMate); otherwise to the app's private files. */
    val toGallery: Boolean
) {
    companion object {
        /** Walk In keeps at most 300 frames, five a second at most: two minutes is still one frame every 0.4 s. */
        const val SCAN_MAX_MILLIS = 120_000L

        /** A recording shorter than this has too few frames for Walk In to place and is not imported. */
        const val SCAN_MIN_MILLIS = 3_000L

        /** Null for [CaptureMode.PHOTO], which records nothing. */
        fun forMode(mode: CaptureMode): RecordingFormat? = when (mode) {
            CaptureMode.PHOTO -> null
            CaptureMode.VIDEO -> RecordingFormat(
                size = VideoSize.FHD,
                frameRate = null,
                audio = true,
                keepPhotoCapture = true,
                stabilization = null,
                backMainOnly = false,
                fixedZoom = null,
                filmAllowed = true,
                maxDurationMillis = null,
                toGallery = true
            )
            CaptureMode.SCAN -> RecordingFormat(
                size = VideoSize.FHD,
                frameRate = 30,
                audio = false,
                keepPhotoCapture = false,
                stabilization = false,
                backMainOnly = true,
                fixedZoom = 1.0,
                filmAllowed = false,
                maxDurationMillis = SCAN_MAX_MILLIS,
                toGallery = false
            )
        }

        /** The camera a mode opens: scan mode always takes the back camera, whatever the user had chosen. */
        fun lensFacing(mode: CaptureMode, requested: Int, back: Int): Int = if (mode == CaptureMode.SCAN) back else requested

        /** "CameraMate_20261207_153012.mp4" in the phone's time zone, like the camera's photos. */
        fun galleryName(epochMillis: Long, zone: TimeZone = TimeZone.getDefault()): String =
            SimpleDateFormat("'CameraMate_'yyyyMMdd_HHmmss'.mp4'", Locale.US).apply { timeZone = zone }.format(Date(epochMillis))

        /** "0:07", "1:59", "12:03": the recording timer. */
        fun clock(millis: Long): String {
            val seconds = (millis.coerceAtLeast(0) / 1000)
            return String.format(Locale.US, "%d:%02d", seconds / 60, seconds % 60)
        }
    }
}

/**
 * T-39: warns while the phone turns too fast for Walk In. The gyroscope gives the turn rate in rad/s about the
 * phone's axes; both cameras look along z, so turning the view is rotation about x and y, and rolling about z keeps
 * what is in the picture. The rate is smoothed over about 0.15 s so a jolt of the hand does not flash the warning,
 * and the warning stays for [holdNanos] after the last fast moment so it can be read.
 *
 * Why 60 degrees a second: a two-minute scan keeps one frame every 0.4 s (300 frames at most). The P60's main
 * camera sees about 37 degrees across a portrait 1080p video (806 px focal length at 960 x 540: 2 atan(270 / 806)).
 * At 60 degrees a second kept frames are 24 degrees apart and share only a third of the picture, about the least
 * COLMAP's matching kept across the room video's plain walls; that video split where the camera turned faster past
 * white walls. Each frame is also smeared by about 1 degree (15 px at 960 px) at an indoor 1/60 s exposure, which
 * cost those frames most of their SIFT features.
 */
class TurnRateCheck(
    private val limitDegreesPerSecond: Double = LIMIT_DEGREES_PER_SECOND,
    private val holdNanos: Long = HOLD_NANOS,
    private val smoothingNanos: Long = SMOOTHING_NANOS
) {
    private var smoothed = 0.0
    private var lastNanos: Long? = null
    private var lastFastNanos: Long? = null

    /** The smoothed turn rate, in degrees a second. */
    val degreesPerSecond: Double get() = Math.toDegrees(smoothed)

    /** Adds one gyroscope reading about x and y (roll about z is left out); returns whether the warning shows. */
    fun update(x: Float, y: Float, nanos: Long): Boolean {
        val rate = sqrt((x * x + y * y).toDouble())
        val previous = lastNanos
        lastNanos = nanos
        val dt = if (previous == null) 0L else nanos - previous
        smoothed = when {
            previous == null || dt <= 0 || dt > MAX_GAP_NANOS -> rate
            else -> smoothed + (rate - smoothed) * (dt.toDouble() / (smoothingNanos + dt))
        }
        if (degreesPerSecond > limitDegreesPerSecond) lastFastNanos = nanos
        return warning(nanos)
    }

    /** Whether the warning shows at [nanos], without a new reading. */
    fun warning(nanos: Long): Boolean = lastFastNanos?.let { nanos - it in 0..holdNanos } ?: false

    fun reset() {
        smoothed = 0.0
        lastNanos = null
        lastFastNanos = null
    }

    companion object {
        const val LIMIT_DEGREES_PER_SECOND = 60.0
        const val HOLD_NANOS = 1_000_000_000L
        const val SMOOTHING_NANOS = 150_000_000L

        /** A longer gap between readings (the app paused) starts the smoothing again. */
        private const val MAX_GAP_NANOS = 500_000_000L
    }
}

/**
 * T-39: the focal length of a recorded video in pixels, from the camera's own description. Walk In does not use it
 * yet; it is saved beside each scan so a wrong focal length found by COLMAP can be recognised (see the Walk In
 * README).
 */
object VideoFocal {
    /** A rectangle of sensor pixels, as Camera2 reports the active arrays. */
    data class Area(val width: Int, val height: Int)

    /**
     * The focal length in pixels of a [videoWidth] x [videoHeight] video, given the lens [focalMm], the sensor's
     * [physicalWidthMm] across its full [pixelArrayWidth], and the [activeArray] the output is cut from. The camera
     * cuts the largest centred area of the video's shape from the active array and scales it to the video, so the
     * scale is the video's width over that area's width.
     */
    fun fromLens(
        focalMm: Double,
        physicalWidthMm: Double,
        pixelArrayWidth: Int,
        activeArray: Area,
        videoWidth: Int,
        videoHeight: Int
    ): Double? {
        if (focalMm <= 0 || physicalWidthMm <= 0 || pixelArrayWidth <= 0 || activeArray.width <= 0) return null
        // Some sensors (the P60's main camera) report the full 8000-pixel array but an active array of 4000 binned
        // pixels; the physical width then spans the binned pixels, so count those.
        val binning = (pixelArrayWidth.toDouble() / activeArray.width).roundToInt().coerceAtLeast(1)
        val focalSensorPixels = focalMm * (pixelArrayWidth / binning) / physicalWidthMm
        return focalSensorPixels * (scale(activeArray, videoWidth, videoHeight) ?: return null)
    }

    /**
     * The same from Camera2's intrinsic calibration [fx], given in pixels of [calibrationArray] (the
     * pre-correction active array): the video is cut from it and scaled the same way.
     */
    fun fromCalibration(fx: Double, calibrationArray: Area, videoWidth: Int, videoHeight: Int): Double? {
        if (fx <= 0) return null
        return fx * (scale(calibrationArray, videoWidth, videoHeight) ?: return null)
    }

    /** Video pixels per sensor pixel, for the video's centred crop of [array]; null for an empty size. */
    fun scale(array: Area, videoWidth: Int, videoHeight: Int): Double? {
        if (array.width <= 0 || array.height <= 0 || videoWidth <= 0 || videoHeight <= 0) return null
        // Video sizes are given landscape, like the sensor; a portrait size is turned to match.
        val long = maxOf(videoWidth, videoHeight).toDouble()
        val short = minOf(videoWidth, videoHeight).toDouble()
        val videoAspect = long / short
        val arrayAspect = array.width.toDouble() / array.height
        val cropWidth = if (videoAspect >= arrayAspect) array.width.toDouble() else array.height * videoAspect
        return long / cropWidth
    }

    /** The focal length for the frame size Walk In works at, whose long side is [side] pixels. */
    fun atLongSide(focalPx: Double, videoWidth: Int, videoHeight: Int, side: Int = 960): Double =
        focalPx * side / maxOf(videoWidth, videoHeight)

    /** The field of view across [pixels] at [focalPx], in degrees. */
    fun fieldOfView(focalPx: Double, pixels: Int): Double = Math.toDegrees(2 * atan(pixels / (2 * focalPx)))
}
