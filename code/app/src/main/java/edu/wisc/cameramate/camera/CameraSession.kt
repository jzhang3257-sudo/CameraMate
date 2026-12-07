package edu.wisc.cameramate.camera

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.graphics.Bitmap
import android.graphics.BitmapRegionDecoder
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import android.media.ExifInterface
import androidx.camera.core.ImageProxy
import kotlinx.coroutines.Dispatchers
import android.view.Surface
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.core.UseCaseGroup
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import edu.wisc.cameramate.domain.logic.CaptureMode
import edu.wisc.cameramate.domain.logic.CompositionGeometry
import edu.wisc.cameramate.domain.logic.RecordingFormat
import edu.wisc.cameramate.domain.model.CameraAdjustments
import edu.wisc.cameramate.domain.model.ComposePlan
import edu.wisc.cameramate.domain.model.FocusPoint
import edu.wisc.cameramate.image.FilmLuts
import edu.wisc.cameramate.image.FilmProcessor
import edu.wisc.cameramate.image.FilmStock
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

private const val FOCUS_TIMEOUT_MILLIS = 5000L
private const val TAP_FOCUS_FEEDBACK_MILLIS = 1200L
private const val FOCUS_AUTO_CANCEL_SECONDS = 15L
private const val FOCUS_RELEASE_TIMEOUT_MILLIS = 1500L

/**
 * CameraX controls use a logical camera selected by lens facing and runtime capability discovery.
 *
 * Focus metering (normalized point mapping through `PreviewView.meteringPointFactory`, AF/AE flags,
 * capability check, awaited result, cancellation) follows Google Jetpack Camera App's
 * `core/camera/src/main/java/com/google/jetpackcamera/core/camera/FocusMetering.kt`
 * (Apache-2.0, Copyright (C) 2025 The Android Open Source Project); see THIRD_PARTY_NOTICES.md.
 * CameraMate modifications: normalized [FocusPoint] input, bounded timeout, string status result,
 * and composition plans applied without clearing an active focus lock.
 */
@androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
class CameraSession(private val context: Context) {
    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var capture: ImageCapture? = null
    private var previewUseCase: Preview? = null

    /** T-39: the recorder of Video and Scan mode; one implementation for the camera and Walk In. */
    val recorder = VideoRecorder(context)

    /** T-39: Video mode's film roll, drawn into the preview and the recorded video; made on the first Video bind. */
    private var filmEffect: FilmVideoEffect? = null

    /** The use cases now bound, and whether [filmEffect] is bound with them; the ultrawide switch binds them again. */
    private var boundUseCases: List<UseCase> = emptyList()

    /** T-39: true while the bound camera draws the film into its frames, so the preview's own film look is not added. */
    var filmInFrames: Boolean = false
        private set

    /** T-39: the film roll Video mode records; it changes without a rebind, also while recording. */
    var videoFilm: FilmStock? = null
        set(value) {
            field = value
            filmEffect?.film = value
        }

    /** T-39: the torch Video mode asks for; it is on only while a Video mode camera with a flash is bound. */
    var torch: Boolean = false
        private set

    /** What the bound use cases shoot (T-39). */
    var mode: CaptureMode = CaptureMode.PHOTO
        private set

    private var owner: LifecycleOwner? = null
    private var primary: CameraInfo? = null
    private var wide: CameraInfo? = null
    private var nativeScale = 1f

    /** Bumped on every successful [bind] and every [close]; lets the host drop stale results. */
    var generation: Int = 0
        private set

    var lensFacing: Int = CameraSelector.LENS_FACING_BACK
        private set

    /** Flash mode actually accepted by the bound [ImageCapture] use case. */
    var flashMode: Int = ImageCapture.FLASH_MODE_OFF
        private set

    var effective = CameraAdjustments(1.0, 0.0, null)
        private set

    suspend fun bind(
        owner: LifecycleOwner,
        view: PreviewView,
        lensFacing: Int = CameraSelector.LENS_FACING_BACK,
        flashMode: Int = ImageCapture.FLASH_MODE_OFF,
        mode: CaptureMode = CaptureMode.PHOTO
    ) {
        val cameraProvider = ProcessCameraProvider.getInstance(context).await()
        provider = cameraProvider
        val format = RecordingFormat.forMode(mode)
        this.lensFacing = RecordingFormat.lensFacing(mode, lensFacing, CameraSelector.LENS_FACING_BACK)
        this.mode = mode
        val preview = Preview.Builder().setTargetAspectRatio(androidx.camera.core.AspectRatio.RATIO_16_9)
            .setTargetRotation(view.display?.rotation ?: Surface.ROTATION_0)
            .build().also { it.surfaceProvider = view.surfaceProvider }
        val imageCapture = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .setTargetAspectRatio(androidx.camera.core.AspectRatio.RATIO_16_9)
            .setTargetRotation(view.display?.rotation ?: Surface.ROTATION_0).build()
        cameraProvider.unbindAll()
        val selector = selectorFor(this.lensFacing)
        val video = format?.let { recorder.useCase(it, this.lensFacing == CameraSelector.LENS_FACING_FRONT) }
        val photo = imageCapture.takeIf { format == null || format.keepPhotoCapture }
        // T-39: a camera that cannot stream the preview, a photo and a video together records without photos, and
        // one that cannot run the film effect records without the film.
        val withFilm = video != null && format.filmAllowed
        val attempts = buildList {
            val all = listOfNotNull<UseCase>(preview, photo, video)
            val withoutPhoto = listOfNotNull<UseCase>(preview, video).takeIf { video != null && photo != null }
            if (withFilm) {
                add(all to true)
                withoutPhoto?.let { add(it to true) }
            }
            add(all to false)
            withoutPhoto?.let { add(it to false) }
        }
        var bound: Camera? = null
        for ((index, attempt) in attempts.withIndex()) {
            try {
                bound = bindUseCases(owner, selector, attempt.first, attempt.second)
                boundUseCases = attempt.first
                filmInFrames = attempt.second
                break
            } catch (failure: RuntimeException) {
                if (index == attempts.lastIndex || failure is CancellationException) throw failure
                android.util.Log.i("CameraMate", "Cannot bind ${attempt.first.size} use cases (film ${attempt.second}); trying fewer", failure)
                cameraProvider.unbindAll()
            }
        }
        camera = bound
        val photoBound = photo != null && cameraProvider.isBound(photo)
        this.owner = owner
        val main = checkNotNull(camera).cameraInfo
        primary = main
        nativeScale = 1f
        val mainMin = main.zoomState.value?.minZoomRatio ?: 1f
        // Some phones expose the ultrawide as a separate CameraX camera. Scan mode keeps to the main camera.
        wide = if (this.lensFacing == CameraSelector.LENS_FACING_BACK && mainMin > 0.5f && format?.backMainOnly != true) {
            selectorFor(this.lensFacing).filter(cameraProvider.availableCameraInfos)
                .filter { candidate ->
                    val scale = candidate.intrinsicZoomRatio
                    val limits = candidate.zoomState.value
                    scale > 0 && scale < 1 && limits != null &&
                        scale * limits.minZoomRatio < mainMin && scale * limits.maxZoomRatio >= mainMin
                }.minByOrNull { it.intrinsicZoomRatio * it.zoomState.value!!.minZoomRatio }
        } else null
        capture = imageCapture.takeIf { photoBound }
        previewUseCase = preview
        effective = CameraAdjustments(1.0, 0.0, null)
        setFlash(flashMode)
        setTorch(torch)
        generation++
    }

    private fun bindUseCases(owner: LifecycleOwner, selector: CameraSelector, useCases: List<UseCase>, withFilm: Boolean): Camera {
        val cameraProvider = checkNotNull(provider)
        if (!withFilm) return cameraProvider.bindToLifecycle(owner, selector, *useCases.toTypedArray())
        val effect = filmEffect ?: FilmVideoEffect(context).also { filmEffect = it }
        effect.film = videoFilm
        val group = UseCaseGroup.Builder().apply {
            useCases.forEach(::addUseCase)
            addEffect(effect)
        }.build()
        return cameraProvider.bindToLifecycle(owner, selector, group)
    }

    /** T-39: turns Video mode's torch on or off; returns whether it is on. Other modes keep it off. */
    fun setTorch(on: Boolean): Boolean {
        val actual = on && mode == CaptureMode.VIDEO && hasFlash()
        torch = actual
        camera?.cameraControl?.enableTorch(actual)
        return actual
    }

    /** Ends Video mode's film thread; call once when the screen is destroyed. */
    fun release() {
        filmEffect?.release()
        filmEffect = null
    }

    fun close() {
        // Unbind only this screen's use cases: another screen (360° capture) may already own the camera.
        recorder.stop()
        listOfNotNull(previewUseCase, capture, recorder.bound).takeIf { it.isNotEmpty() }
            ?.let { provider?.unbind(*it.toTypedArray()) }
        recorder.release()
        boundUseCases = emptyList()
        filmInFrames = false
        torch = false
        owner = null
        primary = null
        wide = null
        camera = null
        capture = null
        previewUseCase = null
        generation++
    }

    fun hasFlash(): Boolean = camera?.cameraInfo?.hasFlashUnit() == true

    /** T-39: the bound camera's focal length in pixels for the video size, and what it came from; see [VideoRecorder]. */
    fun scanCalibration(): JSONObject? = camera?.cameraInfo?.let { recorder.calibration(it) }

    /** True when the provider reports a camera for [lensFacing], without binding it. */
    fun hasCamera(lensFacing: Int): Boolean {
        val cameraProvider = provider ?: return false
        return runCatching {
            cameraProvider.hasCamera(CameraSelector.Builder().requireLensFacing(lensFacing).build())
        }.getOrDefault(false)
    }

    /** Falls back to flash off if the mode or hardware is unsupported. */
    fun setFlash(mode: Int): Int {
        val actual = if (mode in SUPPORTED_FLASH_MODES && hasFlash()) mode else ImageCapture.FLASH_MODE_OFF
        capture?.flashMode = actual
        flashMode = actual
        return actual
    }

    fun capabilities(): JSONObject {
        val active = checkNotNull(camera) { "Camera is not ready." }
        val info = active.cameraInfo
        val zoom = info.zoomState.value
        val exposure = info.exposureState
        val focus = manualFocusLimit(active)
        val primaryZoom = primary?.zoomState?.value
        val wideMin = wide?.let { it.zoomState.value?.minZoomRatio?.times(it.intrinsicZoomRatio) }
        return JSONObject().put("zoomMin", wideMin ?: primaryZoom?.minZoomRatio ?: 1f)
            .put("zoomMax", primaryZoom?.maxZoomRatio ?: 1f)
            .put("zoomCurrent", (zoom?.zoomRatio ?: 1f) * nativeScale)
            .put("exposureSupported", exposure.isExposureCompensationSupported)
            .put("exposureMinEv", exposure.exposureCompensationRange.lower * exposure.exposureCompensationStep.toDouble())
            .put("exposureMaxEv", exposure.exposureCompensationRange.upper * exposure.exposureCompensationStep.toDouble())
            .put("exposureCurrentEv", exposure.exposureCompensationIndex * exposure.exposureCompensationStep.toDouble())
            .put("exposureStepEv", exposure.exposureCompensationStep.toDouble())
            .put("manualFocusSupported", focus != null)
            .put("focusMaxDiopters", focus ?: JSONObject.NULL)
            .put("hasFlash", hasFlash())
            .put("flashMode", flashMode)
            .put("lensFacing", lensFacing)
            .put(
                "focalLengthsMm",
                JSONArray(
                    Camera2CameraInfo.from(info)
                        .getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.map { it.toDouble() }.orEmpty()
                )
            )
    }

    /* Generated with the assistance of OpenAI Codex */
    private data class FramedJpeg(val bytes: ByteArray, val region: Rect, val rotation: Int)

    /** Saves the framed shot to [file]; a [film] look (T-34) is baked into the pixels before the JPEG is written. */
    suspend fun takePhoto(file: File, view: PreviewView, frame: Rect, captureRotation: Int?, film: FilmStock? = null) {
        val useCase = checkNotNull(capture) { "Camera is not ready." }
        val mirrorSelfie = lensFacing == CameraSelector.LENS_FACING_FRONT
        useCase.targetRotation = captureRotation ?: view.display?.rotation ?: Surface.ROTATION_0
        val viewToSensor = Matrix()
        check(view.sensorToViewTransform?.invert(viewToSensor) == true && !frame.isEmpty) { "Preview is not ready." }
        val sensorRegion = RectF(frame)
        viewToSensor.mapRect(sensorRegion)
        val shot = suspendCancellableCoroutine<FramedJpeg> { continuation ->
            useCase.takePicture(ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    image.use {
                        if (!continuation.isActive) return
                        continuation.resumeWith(runCatching {
                            val region = RectF(sensorRegion)
                            image.imageInfo.sensorToBufferTransformMatrix.mapRect(region)
                            val crop = Rect().also { region.round(it) }
                            check(crop.intersect(image.cropRect)) { "Capture does not cover the viewfinder." }
                            // Mapping to sensor pixels can round the frame edges independently.
                            val (width, height) = edu.wisc.cameramate.domain.logic.PhotoAspect.fit(
                                crop.width(), crop.height(), crop.width() > crop.height()
                            )
                            check(width > 0 && height > 0)
                            val left = crop.left + (crop.width() - width) / 2
                            val top = crop.top + (crop.height() - height) / 2
                            crop.set(left, top, left + width, top + height)
                            val buffer = image.planes[0].buffer
                            FramedJpeg(ByteArray(buffer.remaining()).also { buffer.get(it) }, crop, image.imageInfo.rotationDegrees)
                        })
                    }
                }
                override fun onError(exception: ImageCaptureException) {
                    if (continuation.isActive) continuation.resumeWithException(exception)
                }
            })
        }
        withContext(Dispatchers.IO) {
            val decoder = checkNotNull(BitmapRegionDecoder.newInstance(shot.bytes, 0, shot.bytes.size, false))
            val decoded = try { checkNotNull(decoder.decodeRegion(shot.region, null)) } finally { decoder.recycle() }
            val bitmap = if (film != null) FilmProcessor.editable(decoded) else decoded
            try {
                if (film != null) FilmProcessor.apply(bitmap, FilmLuts.get(context, film), film.look, Random.nextInt())
                file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 97, it)) }
                val exif = ExifInterface(file)
                val source = ExifInterface(shot.bytes.inputStream())
                for (tag in listOf(ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_MAKE,
                    ExifInterface.TAG_MODEL, ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_F_NUMBER,
                    ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_ISO_SPEED_RATINGS,
                    ExifInterface.TAG_FLASH, ExifInterface.TAG_WHITE_BALANCE)) {
                    source.getAttribute(tag)?.let { exif.setAttribute(tag, it) }
                }
                val orientation = captureExifOrientation(shot.rotation, mirrorSelfie)
                exif.setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
                exif.saveAttributes()
            } finally { bitmap.recycle() }
        }
    }
    /**
     * Focuses at normalized view coordinates. Letterbox points return `unsupported`;
     * an unavailable preview or timeout returns `unconfirmed`. A tap stops waiting for feedback sooner;
     * CameraX can still finish the request or replace it with the next tap.
     */
    suspend fun focus(view: PreviewView, point: FocusPoint, fromTap: Boolean = false): String {
        val active = camera ?: return "unconfirmed"
        if (!listOf(point.x, point.y).all { it.isFinite() && it in 0.0..1.0 }) return "unsupported"
        if (!canMeter(view)) return "unconfirmed"
        val width = view.width
        val height = view.height
        // The captured bitmap and the preview share the same view coordinates, so the point is
        // mapped once. PreviewView already mirrors the front preview; no extra mirroring here.
        val meteringPoint = view.meteringPointFactory
            .createPoint((point.x * width).toFloat(), (point.y * height).toFloat())
        if (!insidePreview(view, point)) return "unsupported"
        val action = FocusMeteringAction.Builder(
            meteringPoint,
            FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
        ).setAutoCancelDuration(FOCUS_AUTO_CANCEL_SECONDS, TimeUnit.SECONDS).build()
        if (!active.cameraInfo.isFocusMeteringSupported(action)) return "unsupported"
        return try {
            val outcome = withTimeout(if (fromTap) TAP_FOCUS_FEEDBACK_MILLIS else FOCUS_TIMEOUT_MILLIS) {
                active.cameraControl.startFocusAndMetering(action).await()
            }
            if (outcome.isFocusSuccessful) "focused" else "not_focused"
        } catch (_: TimeoutCancellationException) {
            // Compose must release a timed-out lock. A short tap-feedback deadline leaves AF running.
            if (!fromTap) releaseMetering(active)
            "unconfirmed"
        } catch (e: CancellationException) {
            // Canceling a tap's observer must not clear a newer tap's metering request.
            if (!fromTap) releaseMetering(active)
            throw e
        } catch (_: Exception) {
            "not_focused"
        }
    }

    /** Releases AF/AE metering with a timeout. */
    suspend fun cancelFocus() {
        val active = camera ?: return
        releaseMetering(active)
    }

    private suspend fun releaseMetering(active: Camera) = withContext(NonCancellable) {
        try {
            withTimeout(FOCUS_RELEASE_TIMEOUT_MILLIS) { active.cameraControl.cancelFocusAndMetering().await() }
        } catch (_: Exception) {
            // The session may already be closed. Never block cancellation indefinitely.
        }
    }

    private fun canMeter(view: PreviewView): Boolean = view.previewStreamState.value == PreviewView.StreamState.STREAMING && view.width > 0 && view.height > 0

    private fun insidePreview(view: PreviewView, point: FocusPoint): Boolean {
        /* Generated with the assistance of OpenAI Codex */
        if (view.scaleType == PreviewView.ScaleType.FILL_CENTER) {
            return point.x in 0.0..1.0 && point.y in 0.0..1.0
        }
        val info = previewUseCase?.resolutionInfo ?: return false
        val swapped = info.rotationDegrees % 180 != 0
        val width = if (swapped) info.cropRect.height() else info.cropRect.width()
        val height = if (swapped) info.cropRect.width() else info.cropRect.height()
        return CompositionGeometry.insideFitCenter(point, width, height, view.width, view.height)
    }

    /**
     * Changes zoom, maps the chosen subject around the centered viewport, then focuses and applies EV.
     * The current PreviewView must retain the submitted frame geometry. The focus entry uses control `focusPoint`.
     */
    suspend fun applyComposition(plan: ComposePlan, view: PreviewView, toPreview: (FocusPoint) -> FocusPoint): JSONArray {
        /* Generated with the assistance of OpenAI Codex */
        val beforeZoom = effective.zoomRatio
        cancelFocus()
        val zoomResults = setZoom(plan.zoomRatio)
        val mapped = CompositionGeometry.remap(plan.focusPoint, beforeZoom, effective.zoomRatio)
        val status = if (mapped == null) "outside_frame" else focus(view, toPreview(mapped))
        val results = JSONArray().put(focusResult(mapped ?: plan.focusPoint, status, "Focus evaluated after framing changed."))
        for (index in 0 until zoomResults.length()) results.put(zoomResults.get(index))
        val exposureResults = setExposure(plan.exposureEv)
        for (index in 0 until exposureResults.length()) results.put(exposureResults.get(index))
        return results
    }

    private fun cameraForZoom(value: Double): Camera? {
        val active = camera ?: return null
        val main = primary ?: return active
        val alternate = wide ?: return active
        val mainMin = main.zoomState.value?.minZoomRatio ?: return active
        val target = if (value < mainMin) alternate else main
        val scale = if (target === main) 1f else alternate.intrinsicZoomRatio
        if (scale == nativeScale) return active
        val provider = provider ?: return active
        val lifecycle = owner ?: return active
        if (previewUseCase == null || boundUseCases.isEmpty()) return active
        // T-39: changing lens would end a recording, so the zoom stays on the lens it started on.
        if (recorder.isRecording) return active
        val useCases = boundUseCases
        provider.unbind(*useCases.toTypedArray())
        camera = try {
            bindUseCases(lifecycle, target.cameraSelector, useCases, filmInFrames)
        } catch (failure: IllegalArgumentException) {
            wide = null
            nativeScale = 1f
            return bindUseCases(lifecycle, main.cameraSelector, useCases, filmInFrames).also { camera = it; setTorch(torch) }
        }
        nativeScale = scale
        setTorch(torch)
        return camera
    }

    fun previewZoom(value: Double) {
        val active = cameraForZoom(value) ?: return
        val bounds = active.cameraInfo.zoomState.value ?: return
        active.cameraControl.setZoomRatio((value.toFloat() / nativeScale).coerceIn(bounds.minZoomRatio, bounds.maxZoomRatio))
    }

    /** Applies one zoom ratio, leaving an active focus/metering request untouched. */
    suspend fun setZoom(value: Double): JSONArray = only("zoomRatio", apply(effective.copy(zoomRatio = value), resetFocus = false))

    /** Applies one exposure value, leaving an active focus/metering request untouched. */
    suspend fun setExposure(value: Double): JSONArray = only("exposureEv", apply(effective.copy(exposureEv = value), resetFocus = false))

    /**
     * Each result distinguishes requested, device-limited, and device-confirmed values.
     *
     * @param resetFocus when false, a null [CameraAdjustments.focusDistanceDiopters] leaves the
     * running focus/metering request alone instead of clearing capture request options.
     */
    suspend fun apply(values: CameraAdjustments, resetFocus: Boolean = true): JSONArray {
        val active = checkNotNull(cameraForZoom(values.zoomRatio)) { "Camera is not ready." }
        val results = JSONArray()
        val zoom = active.cameraInfo.zoomState.value
        if (zoom == null || zoom.minZoomRatio == zoom.maxZoomRatio) {
            results.put(result("zoomRatio", values.zoomRatio, null, "unsupported"))
        } else {
            val target = (values.zoomRatio.toFloat() / nativeScale).coerceIn(zoom.minZoomRatio, zoom.maxZoomRatio)
            results.put(
                attempt("zoomRatio", values.zoomRatio, (target * nativeScale).toDouble()) {
                    active.cameraControl.setZoomRatio(target).await()
                    // The future completes only when the repeating capture result contains this ratio.
                    val actual = (target * nativeScale).toDouble()
                    effective = effective.copy(zoomRatio = actual)
                    actual
                }
            )
        }
        val exposure = active.cameraInfo.exposureState
        val step = exposure.exposureCompensationStep.toDouble()
        if (!exposure.isExposureCompensationSupported || step <= 0) {
            results.put(result("exposureEv", values.exposureEv, null, "unsupported"))
        } else {
            val index = (values.exposureEv / step).roundToInt().coerceIn(
                exposure.exposureCompensationRange.lower,
                exposure.exposureCompensationRange.upper
            )
            results.put(
                attempt("exposureEv", values.exposureEv, index * step) {
                    val actualIndex = active.cameraControl.setExposureCompensationIndex(index).await()
                    effective = effective.copy(exposureEv = actualIndex * step)
                    actualIndex * step
                }
            )
        }
        val focus = values.focusDistanceDiopters
        val maxFocus = manualFocusLimit(active)
        if (focus == null && !resetFocus) {
            // Composition path: keep the AF/AE lock established by focus().
            return results
        }
        if (focus == null) {
            results.put(
                attempt("focusDistanceDiopters", null, null) {
                    active.cameraControl.cancelFocusAndMetering().await()
                    Camera2CameraControl.from(active.cameraControl).clearCaptureRequestOptions().await()
                    effective = effective.copy(focusDistanceDiopters = null)
                    null
                }
            )
        } else if (maxFocus == null) {
            results.put(result("focusDistanceDiopters", focus, null, "unsupported"))
        } else {
            val target = focus.coerceIn(0.0, maxFocus.toDouble())
            val focusResult = attempt("focusDistanceDiopters", focus, target) {
                Camera2CameraControl.from(active.cameraControl).setCaptureRequestOptions(
                    CaptureRequestOptions.Builder().setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
                        .setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, target.toFloat()).build()
                ).await()
                effective = effective.copy(focusDistanceDiopters = target)
                target
            }
            if (focusResult.getString("status") in listOf("applied", "clamped_or_quantized")) {
                focusResult.put("status", "submitted").put("submitted", target).put("actual", JSONObject.NULL)
                    .put("detail", "Request acknowledged; physical lens distance is not measured by this app.")
            }
            results.put(focusResult)
        }
        return results
    }

    @Suppress("SwallowedException")
    private suspend fun attempt(name: String, requested: Double?, target: Double?, apply: suspend () -> Double?): JSONObject = try {
        val actual = withTimeout(7000) { apply() }
        val adjusted = requested != null && target != null && kotlin.math.abs(requested - target) > 0.0001
        result(name, requested, actual, if (adjusted) "clamped_or_quantized" else "applied")
    } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
        result(name, requested, null, "unconfirmed", "Device did not confirm within 7 seconds.")
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        result(name, requested, null, "failed", "Device rejected this control; image adjustments remain available.")
    }

    private fun result(name: String, requested: Double?, actual: Double?, status: String, detail: String = ""): JSONObject =
        JSONObject().put("control", name).put("requested", requested ?: JSONObject.NULL)
            .put("actual", actual ?: JSONObject.NULL).put("status", status).put("detail", detail)

    private fun focusResult(point: FocusPoint, status: String, detail: String): JSONObject {
        val coordinates = JSONObject().put("x", point.x).put("y", point.y)
        return JSONObject().put("control", "focusPoint")
            .put("requested", coordinates)
            .put("actual", if (status == "focused") coordinates else JSONObject.NULL)
            .put("status", if (status == "focused") "focused" else "failed")
            .put("focusStatus", status)
            .put("detail", detail)
    }

    private fun only(name: String, results: JSONArray): JSONArray {
        val filtered = JSONArray()
        for (index in 0 until results.length()) {
            val entry = results.optJSONObject(index) ?: continue
            if (entry.optString("control") == name) filtered.put(entry)
        }
        return filtered
    }

    private fun selectorFor(lensFacing: Int): CameraSelector {
        val facing = if (lensFacing == CameraSelector.LENS_FACING_FRONT) {
            CameraSelector.LENS_FACING_FRONT
        } else {
            CameraSelector.LENS_FACING_BACK
        }
        return CameraSelector.Builder().requireLensFacing(facing).build()
    }

    private fun manualFocusLimit(active: Camera): Float? {
        val info = Camera2CameraInfo.from(active.cameraInfo)
        val modes = info.getCameraCharacteristic(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES) ?: intArrayOf()
        val capabilities = info.getCameraCharacteristic(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: intArrayOf()
        val minimum = info.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: return null
        val calibration = info.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION)
        return minimum.takeIf {
            it > 0 && CaptureRequest.CONTROL_AF_MODE_OFF in modes &&
                CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR in capabilities &&
                calibration != null && calibration != CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_UNCALIBRATED
        }
    }

    private companion object {
        val SUPPORTED_FLASH_MODES = setOf(
            ImageCapture.FLASH_MODE_OFF,
            ImageCapture.FLASH_MODE_ON,
            ImageCapture.FLASH_MODE_AUTO
        )
    }
}

// Match the preview by reflecting the upright image, after applying the sensor rotation.
internal fun captureExifOrientation(rotation: Int, mirror: Boolean): Int = when (rotation) {
    90 -> if (mirror) ExifInterface.ORIENTATION_TRANSPOSE else ExifInterface.ORIENTATION_ROTATE_90
    180 -> if (mirror) ExifInterface.ORIENTATION_FLIP_VERTICAL else ExifInterface.ORIENTATION_ROTATE_180
    270 -> if (mirror) ExifInterface.ORIENTATION_TRANSVERSE else ExifInterface.ORIENTATION_ROTATE_270
    else -> if (mirror) ExifInterface.ORIENTATION_FLIP_HORIZONTAL else ExifInterface.ORIENTATION_NORMAL
}
