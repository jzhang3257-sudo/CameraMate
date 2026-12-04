/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.camera

import android.content.Context
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.os.SystemClock
import android.util.Size
import android.view.Surface
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import edu.wisc.cameramate.domain.logic.LensGeometry
import edu.wisc.cameramate.domain.model.FieldOfView
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.suspendCancellableCoroutine

private const val PANORAMA_JPEG_QUALITY = 92

/**
 * Back camera for spherical panorama capture. Unlike [CameraSession] it keeps the full 4:3 frame (no crop to the
 * viewfinder) and uses the widest zoom the phone offers. Exposure and white balance stay automatic for every shot, as
 * in the normal camera (T-21); stitching evens out brightness and colour between shots.
 *
 * It only unbinds its own use cases, so it never tears down the main camera screen's binding.
 */
@androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
class PanoramaCamera(private val context: Context) {
    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var capture: ImageCapture? = null
    private var preview: Preview? = null
    private var analysis: ImageAnalysis? = null
    @Volatile private var metering = MeteringState()

    private data class MeteringState(val awaiting: Boolean = false, val observedAt: Long = 0)

    /** True only when a recent Camera2 result explicitly reports metering is still adjusting. */
    fun isMetering(nowMillis: Long): Boolean {
        val state = metering
        return state.awaiting && nowMillis - state.observedAt in 0..200
    }

    /** Field of view of one captured frame at [zoomRatio], held upright. */
    var fieldOfView: FieldOfView = LensGeometry.FALLBACK
        private set

    /** True when the field of view came from the camera's own sensor size and focal length. */
    var fieldOfViewMeasured = false
        private set

    var zoomRatio = 1.0
        private set

    suspend fun bind(owner: LifecycleOwner, view: PreviewView, placement: ParallaxTracker) {
        val cameraProvider = ProcessCameraProvider.getInstance(context).await()
        provider = cameraProvider
        val rotation = view.display?.rotation ?: Surface.ROTATION_0
        val resolution = ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY).build()
        val previewBuilder = Preview.Builder().setResolutionSelector(resolution).setTargetRotation(rotation)
        Camera2Interop.Extender(previewBuilder).setSessionCaptureCallback(object : CameraCaptureSession.CaptureCallback() {
            override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
                val ae = result.get(CaptureResult.CONTROL_AE_STATE)
                val awb = result.get(CaptureResult.CONTROL_AWB_STATE)
                metering = MeteringState(
                    ae == CaptureResult.CONTROL_AE_STATE_SEARCHING ||
                        ae == CaptureResult.CONTROL_AE_STATE_PRECAPTURE ||
                        awb == CaptureResult.CONTROL_AWB_STATE_SEARCHING,
                    SystemClock.elapsedRealtime()
                )
            }
        })
        val newPreview = previewBuilder.build()
            .also { it.surfaceProvider = view.surfaceProvider }
        val newCapture = ImageCapture.Builder().setResolutionSelector(resolution).setTargetRotation(rotation)
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).setJpegQuality(PANORAMA_JPEG_QUALITY)
            .setFlashMode(ImageCapture.FLASH_MODE_OFF).build()
        ownUseCases().takeIf { it.isNotEmpty() }?.let { cameraProvider.unbind(*it) }
        val smallResolution = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
            .setResolutionStrategy(ResolutionStrategy(Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
            .build()
        val newAnalysis = ImageAnalysis.Builder().setResolutionSelector(smallResolution)
            .setTargetRotation(rotation).setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build().also { it.setAnalyzer(placement.executor, placement) }
        camera = try {
            cameraProvider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, newPreview, newCapture, newAnalysis)
                .also { analysis = newAnalysis }
        } catch (_: IllegalArgumentException) {
            newAnalysis.clearAnalyzer()
            analysis = null
            cameraProvider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, newPreview, newCapture)
        }
        preview = newPreview
        capture = newCapture
        applyWidestZoom()
        placement.fieldOfView = fieldOfView
    }

    /** Chooses the smallest zoom ratio (ultra-wide when the phone exposes it) and measures the resulting field of view. */
    suspend fun applyWidestZoom() {
        val active = camera ?: return
        val minZoom = active.cameraInfo.zoomState.value?.minZoomRatio ?: 1f
        runCatching { active.cameraControl.setZoomRatio(minZoom).await() }
        zoomRatio = active.cameraInfo.zoomState.value?.zoomRatio?.toDouble() ?: minZoom.toDouble()
        val info = Camera2CameraInfo.from(active.cameraInfo)
        val size = info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        val focal = info.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull()
        fieldOfViewMeasured = size != null && focal != null
        fieldOfView = if (size != null && focal != null) {
            LensGeometry.fieldOfView(size.width.toDouble(), size.height.toDouble(), focal.toDouble(), zoomRatio)
        } else {
            LensGeometry.FALLBACK
        }
    }

    /**
     * Gives the camera back in its normal state at 1x. Called when the screen pauses, before the main camera screen can
     * bind again, so the widest zoom never leaks into it.
     */
    fun releaseControls() {
        val active = camera ?: return
        if (ownUseCases().none { provider?.isBound(it) == true }) return
        active.cameraControl.setZoomRatio(1f)
    }

    /**
     * Saves one full 4:3 frame; the JPEG keeps its orientation in EXIF like the main camera's captures. [onStarted] runs
     * on the main thread when the camera starts the exposure, which can be a good fraction of a second after this call.
     */
    suspend fun takePhoto(file: File, view: PreviewView, onStarted: () -> Unit = {}) {
        val useCase = checkNotNull(capture) { "Camera is not ready." }
        useCase.targetRotation = view.display?.rotation ?: Surface.ROTATION_0
        suspendCancellableCoroutine { continuation ->
            useCase.takePicture(
                ImageCapture.OutputFileOptions.Builder(file).build(),
                ContextCompat.getMainExecutor(context),
                object : ImageCapture.OnImageSavedCallback {
                    override fun onCaptureStarted() = onStarted()

                    override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                        if (continuation.isActive) continuation.resume(Unit)
                    }
                    override fun onError(exception: ImageCaptureException) {
                        if (continuation.isActive) continuation.resumeWithException(exception)
                    }
                }
            )
        }
    }

    fun close() {
        releaseControls()
        analysis?.clearAnalyzer()
        ownUseCases().takeIf { it.isNotEmpty() }?.let { provider?.unbind(*it) }
        camera = null
        capture = null
        preview = null
        analysis = null
        metering = MeteringState()
    }

    private fun ownUseCases(): Array<UseCase> = listOfNotNull<UseCase>(preview, capture, analysis).toTypedArray()
}
