/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.camera

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.provider.MediaStore
import android.util.Range
import androidx.annotation.RequiresPermission
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraInfo
import androidx.camera.core.DynamicRange
import androidx.camera.core.MirrorMode
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.PendingRecording
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.core.content.ContextCompat
import edu.wisc.cameramate.domain.logic.RecordingFormat
import edu.wisc.cameramate.domain.logic.VideoFocal
import edu.wisc.cameramate.domain.logic.VideoSize
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/**
 * T-39: the one video recorder of CameraMate. The camera's Video mode saves to the gallery under Movies/CameraMate;
 * Walk In's scan mode saves to the app's private files. [CameraSession] binds [useCase] beside the preview.
 */
class VideoRecorder(private val context: Context) {
    /** Where a recording goes. */
    sealed interface Target {
        data class Gallery(val name: String) : Target
        data class PrivateFile(val file: File) : Target
    }

    /** The bound use case, or null in Photo mode. */
    var bound: VideoCapture<Recorder>? = null
        private set
    private var format: RecordingFormat? = null
    private var recording: Recording? = null

    /** True from the start of a recording until its [VideoRecordEvent.Finalize], also while it is being stopped. */
    val isRecording: Boolean get() = recording != null

    /** Builds the use case for [format]; front-camera videos are mirrored like the preview, as photos are (T-31). */
    fun useCase(format: RecordingFormat, front: Boolean): VideoCapture<Recorder> {
        val quality = when (format.size) {
            VideoSize.FHD -> Quality.FHD
            VideoSize.HD -> Quality.HD
        }
        val recorder = Recorder.Builder()
            .setQualitySelector(QualitySelector.from(quality, FallbackStrategy.lowerQualityOrHigherThan(quality)))
            .build()
        val builder = VideoCapture.Builder(recorder)
            // SDR only: no HDR or Dolby Vision, which Walk In's decoders and many players read badly.
            .setDynamicRange(DynamicRange.SDR)
            .setMirrorMode(if (front) MirrorMode.MIRROR_MODE_ON_FRONT_ONLY else MirrorMode.MIRROR_MODE_OFF)
        format.frameRate?.let { builder.setTargetFrameRate(Range(it, it)) }
        format.stabilization?.let { builder.setVideoStabilizationEnabled(it) }
        this.format = format
        return builder.build().also { bound = it }
    }

    /** Whether sound can be recorded now: the mode wants it and the user allowed the microphone. */
    fun canRecordAudio(): Boolean = format?.audio == true &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /**
     * Starts recording to [target], turned for the phone's [rotation] (a Surface.ROTATION_ value); sound only when
     * [canRecordAudio]. Events arrive on the main thread; the last is a [VideoRecordEvent.Finalize].
     */
    fun start(target: Target, rotation: Int?, onEvent: (VideoRecordEvent) -> Unit): Boolean {
        val useCase = bound ?: return false
        if (recording != null) return false
        rotation?.let { useCase.targetRotation = it }
        val pending = when (target) {
            is Target.Gallery -> useCase.output.prepareRecording(context, galleryOptions(target.name))
            is Target.PrivateFile -> useCase.output.prepareRecording(context, fileOptions(target.file))
        }
        val withSound = if (canRecordAudio()) withAudio(pending) else pending
        recording = withSound.start(ContextCompat.getMainExecutor(context)) { event ->
            if (event is VideoRecordEvent.Finalize) recording = null
            onEvent(event)
        }
        return true
    }

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    private fun audioEnabled(pending: PendingRecording): PendingRecording = pending.withAudioEnabled()

    private fun withAudio(pending: PendingRecording): PendingRecording = try {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            audioEnabled(pending)
        } else {
            pending
        }
    } catch (denied: SecurityException) {
        android.util.Log.w(TAG, "Microphone refused; recording without sound", denied)
        pending
    }

    private fun galleryOptions(name: String): MediaStoreOutputOptions {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            put(MediaStore.MediaColumns.RELATIVE_PATH, GALLERY_FOLDER)
        }
        return MediaStoreOutputOptions.Builder(context.contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            .setContentValues(values)
            .build()
    }

    private fun fileOptions(file: File): FileOutputOptions {
        val builder = FileOutputOptions.Builder(file)
        format?.maxDurationMillis?.let { builder.setDurationLimitMillis(it) }
        return builder.build()
    }

    /** Stops the recording; its [VideoRecordEvent.Finalize] follows, and only then can another one start. */
    fun stop() {
        recording?.stop()
    }

    /** Forgets the use case once it is unbound. */
    fun release() {
        stop()
        bound = null
        format = null
    }

    /**
     * T-39: the focal length of the recorded video in pixels, with what it was worked out from, for the JSON saved
     * beside a scan. Camera2's intrinsic calibration is used when the camera reports it; otherwise the lens focal
     * length and the sensor's size. Null when the video size is not known yet.
     */
    @androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
    fun calibration(info: CameraInfo): JSONObject? {
        val size = bound?.resolutionInfo?.resolution ?: return null
        val camera2 = Camera2CameraInfo.from(info)
        val focals = camera2.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
        val physical = camera2.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        val pixels = camera2.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
        val active = camera2.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
        val preCorrection = camera2.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PRE_CORRECTION_ACTIVE_ARRAY_SIZE)
        val intrinsics = camera2.getCameraCharacteristic(CameraCharacteristics.LENS_INTRINSIC_CALIBRATION)
        val distortion = camera2.getCameraCharacteristic(CameraCharacteristics.LENS_DISTORTION)
        val fromLens = if (focals != null && focals.isNotEmpty() && physical != null && pixels != null && active != null) {
            VideoFocal.fromLens(
                focals[0].toDouble(), physical.width.toDouble(), pixels.width,
                VideoFocal.Area(active.width(), active.height()), size.width, size.height
            )
        } else {
            null
        }
        val calibrated = if (intrinsics != null && intrinsics.size >= 2 && preCorrection != null) {
            VideoFocal.fromCalibration(
                intrinsics[0].toDouble(), VideoFocal.Area(preCorrection.width(), preCorrection.height()), size.width, size.height
            )
        } else {
            null
        }
        val focal = calibrated ?: fromLens
        return JSONObject()
            .put("cameraId", camera2.cameraId)
            .put("videoWidth", size.width)
            .put("videoHeight", size.height)
            .put("focalPx", focal ?: JSONObject.NULL)
            .put("focalSource", if (calibrated != null) "LENS_INTRINSIC_CALIBRATION" else if (fromLens != null) "LENS_INFO_AVAILABLE_FOCAL_LENGTHS" else "none")
            .put("focalPxAt960", focal?.let { VideoFocal.atLongSide(it, size.width, size.height) } ?: JSONObject.NULL)
            .put("focalPxFromLens", fromLens ?: JSONObject.NULL)
            .put("focalPxFromCalibration", calibrated ?: JSONObject.NULL)
            .put("focalLengthsMm", JSONArray(focals?.map { it.toDouble() }.orEmpty()))
            .put("sensorPhysicalSizeMm", physical?.let { JSONArray(listOf(it.width.toDouble(), it.height.toDouble())) } ?: JSONObject.NULL)
            .put("pixelArraySize", pixels?.let { JSONArray(listOf(it.width, it.height)) } ?: JSONObject.NULL)
            .put("activeArraySize", active?.let { JSONArray(listOf(it.width(), it.height())) } ?: JSONObject.NULL)
            .put("preCorrectionActiveArraySize", preCorrection?.let { JSONArray(listOf(it.width(), it.height())) } ?: JSONObject.NULL)
            .put("intrinsicCalibration", intrinsics?.let { values -> JSONArray(values.map { it.toDouble() }) } ?: JSONObject.NULL)
            .put("lensDistortion", distortion?.let { values -> JSONArray(values.map { it.toDouble() }) } ?: JSONObject.NULL)
            .put("frameRate", format?.frameRate ?: JSONObject.NULL)
            .put("stabilization", format?.stabilization ?: JSONObject.NULL)
    }

    companion object {
        private const val TAG = "CameraMate"
        const val GALLERY_FOLDER = "Movies/CameraMate"
    }
}
