/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.camera

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.view.Surface
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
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
 * viewfinder), uses the widest zoom the phone offers, and can lock exposure and white balance so every shot of
 * one panorama has the same brightness and colour.
 *
 * It only unbinds its own use cases, so it never tears down the main camera screen's binding.
 */
@androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
class PanoramaCamera(private val context: Context) {
    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var capture: ImageCapture? = null
    private var preview: Preview? = null

    /** Field of view of one captured frame at [zoomRatio], held upright. */
    var fieldOfView: FieldOfView = LensGeometry.FALLBACK
        private set

    /** True when the field of view came from the camera's own sensor size and focal length. */
    var fieldOfViewMeasured = false
        private set

    var zoomRatio = 1.0
        private set

    var exposureLocked = false
        private set

    var whiteBalanceLocked = false
        private set

    suspend fun bind(owner: LifecycleOwner, view: PreviewView) {
        val cameraProvider = ProcessCameraProvider.getInstance(context).await()
        provider = cameraProvider
        val rotation = view.display?.rotation ?: Surface.ROTATION_0
        val resolution = ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY).build()
        val newPreview = Preview.Builder().setResolutionSelector(resolution).setTargetRotation(rotation).build()
            .also { it.surfaceProvider = view.surfaceProvider }
        val newCapture = ImageCapture.Builder().setResolutionSelector(resolution).setTargetRotation(rotation)
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).setJpegQuality(PANORAMA_JPEG_QUALITY)
            .setFlashMode(ImageCapture.FLASH_MODE_OFF).build()
        ownUseCases().takeIf { it.isNotEmpty() }?.let { cameraProvider.unbind(*it) }
        camera = cameraProvider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, newPreview, newCapture)
        preview = newPreview
        capture = newCapture
        exposureLocked = false
        whiteBalanceLocked = false
        applyWidestZoom()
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

    /** Locks auto exposure and auto white balance where the camera supports it; returns true if both locked. */
    suspend fun lockExposureAndWhiteBalance(): Boolean {
        val active = camera ?: return false
        val info = Camera2CameraInfo.from(active.cameraInfo)
        val aeAvailable = info.getCameraCharacteristic(CameraCharacteristics.CONTROL_AE_LOCK_AVAILABLE) == true
        val awbAvailable = info.getCameraCharacteristic(CameraCharacteristics.CONTROL_AWB_LOCK_AVAILABLE) == true
        val options = CaptureRequestOptions.Builder()
        if (aeAvailable) options.setCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK, true)
        if (awbAvailable) options.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_LOCK, true)
        val applied = runCatching { Camera2CameraControl.from(active.cameraControl).setCaptureRequestOptions(options.build()).await() }.isSuccess
        exposureLocked = applied && aeAvailable
        whiteBalanceLocked = applied && awbAvailable
        return exposureLocked && whiteBalanceLocked
    }

    /**
     * Gives the camera back in its normal state: clears the locks and returns to 1x. Called when the screen pauses,
     * before the main camera screen can bind again, so the locks never leak into it.
     */
    fun releaseControls() {
        val active = camera ?: return
        if (ownUseCases().none { provider?.isBound(it) == true }) return
        Camera2CameraControl.from(active.cameraControl).clearCaptureRequestOptions()
        active.cameraControl.setZoomRatio(1f)
        exposureLocked = false
        whiteBalanceLocked = false
    }

    /** Saves one full 4:3 frame; the JPEG keeps its orientation in EXIF like the main camera's captures. */
    suspend fun takePhoto(file: File, view: PreviewView) {
        val useCase = checkNotNull(capture) { "Camera is not ready." }
        useCase.targetRotation = view.display?.rotation ?: Surface.ROTATION_0
        suspendCancellableCoroutine { continuation ->
            useCase.takePicture(
                ImageCapture.OutputFileOptions.Builder(file).build(),
                ContextCompat.getMainExecutor(context),
                object : ImageCapture.OnImageSavedCallback {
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
        ownUseCases().takeIf { it.isNotEmpty() }?.let { provider?.unbind(*it) }
        camera = null
        capture = null
        preview = null
    }

    private fun ownUseCases(): Array<UseCase> = listOfNotNull<UseCase>(preview, capture).toTypedArray()
}
