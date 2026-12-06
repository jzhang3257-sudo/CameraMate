/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.data.ml

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.SystemClock
import android.util.Log
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import edu.wisc.cameramate.data.remote.CloudTipsClient
import edu.wisc.cameramate.data.remote.DirectAiRequest
import edu.wisc.cameramate.domain.logic.FaceFact
import edu.wisc.cameramate.domain.logic.SceneFacts
import edu.wisc.cameramate.domain.logic.ShotScoring
import edu.wisc.cameramate.domain.model.CameraLimits
import edu.wisc.cameramate.domain.model.NormalizedBox
import edu.wisc.cameramate.domain.model.ShotScore
import edu.wisc.cameramate.image.ImagePipeline
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Runs a crop-ranking model described by [spec] on the phone with ONNX Runtime: each candidate view is cropped,
 * resized and scored independently. Frames never leave the device and are not stored. Keep one instance per
 * process (see [ShotScorers]) so Live sampling does not reload the model.
 */
class CropRankerScorer(
    private val assets: AssetManager,
    private val spec: CropRankerSpec,
    private val faces: FaceDetector? = null
) : ShotScorer {
    private val mutex = Mutex()
    private var session: OrtSession? = null
    private val size = spec.inputSize
    private val plane = size * size
    private val mean = spec.mean.toFloatArray()
    private val std = spec.std.toFloatArray()
    private val tile = createBitmap(size, size)
    private val tileCanvas = Canvas(tile)
    private val tilePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val tilePixels = IntArray(plane)
    private val batch: FloatBuffer = ByteBuffer.allocateDirect(BATCH * plane * 3 * Float.SIZE_BYTES)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()

    override suspend fun warmUp() = withContext(Dispatchers.Default) {
        mutex.withLock { if (session == null) session = open() }
    }

    override suspend fun scoreFrame(frame: Bitmap, limits: CameraLimits, rollDegrees: Double?): ShotScore = try {
        score(frame, limits, rollDegrees)
    } finally {
        frame.recycle()
    }

    override suspend fun scorePhoto(file: File): ShotScore {
        val bitmap = withContext(Dispatchers.IO) { ImagePipeline.decode(file, PHOTO_EDGE) }
        return try {
            score(bitmap, null, null)
        } finally {
            bitmap.recycle()
        }
    }

    /**
     * @param limits current camera range, or null when scoring an existing photo.
     * @param rollDegrees phone roll from level, or null when unknown.
     */
    private suspend fun score(frame: Bitmap, limits: CameraLimits?, rollDegrees: Double?): ShotScore = withContext(Dispatchers.Default) {
        mutex.withLock {
            val started = SystemClock.elapsedRealtime()
            val small = downscale(frame)
            try {
                val pixels = IntArray(small.width * small.height)
                small.getPixels(pixels, 0, small.width, 0, 0, small.width, small.height)
                val stats = ShotScoring.lightStats(pixels)
                val light = ShotScoring.lighting(stats)
                val boxes = ShotScoring.candidates()
                // Sharpness is scored for saved photos only; Live frames keep the original three dimensions.
                val sharp = if (limits == null) ShotScoring.sharpness(pixels, small.width, small.height) else null
                val scene = SceneFacts(detectFaces(small, pixels), stats.meanLuma, rollDegrees)
                // T-38: with Cloud chosen, Gemini judges composition and framing and gives the Better frame box;
                // the on-device model is the fallback when the cloud cannot answer.
                val result = cloudScore(frame, light, limits, sharp, scene)
                    ?: ShotScoring.assemble(boxes, infer(small, boxes), light, limits, spec.calibration, sharp, scene)
                Log.i(
                    TAG,
                    "Scored ${boxes.size} views and ${scene.faces.size} face(s) with ${spec.calibration.modelVersion} " +
                        "in ${SystemClock.elapsedRealtime() - started} ms"
                )
                result
            } finally {
                if (small !== frame) small.recycle()
            }
        }
    }

    /* Generated with the assistance of Anthropic Claude */
    /** Set by the app when the user chose Cloud for AI scoring and tips (T-38); null scores on the phone only. */
    @Volatile var cloud: CloudTipsClient? = null

    private suspend fun cloudScore(
        frame: Bitmap,
        light: ShotScoring.Lighting,
        limits: CameraLimits?,
        sharp: Double?,
        scene: SceneFacts
    ): ShotScore? {
        val client = cloud ?: return null
        return try {
            val view = client.frame(frame)
            ShotScoring.assembleCloud(view, light, limits, DirectAiRequest.TIPS_MODEL, sharp, scene)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Cloud score unavailable, scoring on the phone: ${e.message}")
            null
        }
    }

    /* Generated with the assistance of Anthropic Claude */
    /** Faces with the mean luminance inside each box. A detector failure only drops the face checks, never the score. */
    private suspend fun detectFaces(bitmap: Bitmap, pixels: IntArray): List<FaceFact> {
        val detector = faces ?: return emptyList()
        val found = try {
            detector.detect(bitmap).faces
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Face check skipped: ${e.message}")
            return emptyList()
        }
        val width = bitmap.width
        val height = bitmap.height
        return found.map { face ->
            val box = face.box
            val left = (box.left * width).toInt().coerceIn(0, width - 1)
            val right = (box.right * width).toInt().coerceIn(left + 1, width)
            val top = (box.top * height).toInt().coerceIn(0, height - 1)
            val bottom = (box.bottom * height).toInt().coerceIn(top + 1, height)
            var sum = 0.0
            for (y in top until bottom) {
                for (x in left until right) sum += ShotScoring.luma(pixels[y * width + x])
            }
            FaceFact(box, sum / ((right - left) * (bottom - top)))
        }
    }

    private fun infer(bitmap: Bitmap, boxes: List<NormalizedBox>): FloatArray {
        val model = session ?: open().also { session = it }
        val environment = OrtEnvironment.getEnvironment()
        val scores = FloatArray(boxes.size)
        for (start in boxes.indices step BATCH) {
            val chunk = boxes.subList(start, minOf(start + BATCH, boxes.size))
            batch.clear()
            for (box in chunk) writeTile(bitmap, box)
            batch.flip()
            OnnxTensor.createTensor(environment, batch, longArrayOf(chunk.size.toLong(), 3, size.toLong(), size.toLong())).use { input ->
                model.run(mapOf(spec.inputName to input)).use { output ->
                    val values = output[0].value as FloatArray
                    check(values.size == chunk.size) { "Unexpected model output size." }
                    values.copyInto(scores, start)
                }
            }
        }
        return scores
    }

    /** Matches training: resize the crop to the input size (no aspect padding), normalize per channel, NCHW. */
    private fun writeTile(bitmap: Bitmap, box: NormalizedBox) {
        val source = Rect(
            (box.left * bitmap.width).roundToInt(),
            (box.top * bitmap.height).roundToInt(),
            (box.right * bitmap.width).roundToInt().coerceAtLeast(1),
            (box.bottom * bitmap.height).roundToInt().coerceAtLeast(1)
        )
        tileCanvas.drawBitmap(bitmap, source, Rect(0, 0, size, size), tilePaint)
        tile.getPixels(tilePixels, 0, size, 0, 0, size, size)
        val base = batch.position()
        for (i in tilePixels.indices) {
            val pixel = tilePixels[i]
            batch.put(base + i, ((pixel shr 16 and 0xFF) / 255f - mean[0]) / std[0])
            batch.put(base + plane + i, ((pixel shr 8 and 0xFF) / 255f - mean[1]) / std[1])
            batch.put(base + 2 * plane + i, ((pixel and 0xFF) / 255f - mean[2]) / std[2])
        }
        batch.position(base + 3 * plane)
    }

    private fun open(): OrtSession {
        val bytes = assets.open(spec.asset).use { it.readBytes() }
        val options = OrtSession.SessionOptions().apply {
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            setIntraOpNumThreads(2)
        }
        val created = OrtEnvironment.getEnvironment().createSession(bytes, options)
        try {
            checkMatchesSpec(created)
        } catch (e: IllegalStateException) {
            created.close()
            throw e
        }
        return created
    }

    /** Fails fast with a clear message when a replaced .onnx file does not match its [CropRankerSpec]. */
    private fun checkMatchesSpec(model: OrtSession) {
        val input = model.inputInfo[spec.inputName]?.info as? TensorInfo
        checkNotNull(input) { "${spec.asset} has no input named '${spec.inputName}'; inputs are ${model.inputNames}." }
        val shape = input.shape
        val sizeMatches = shape.size == 4 && shape[1] == 3L && shape.drop(2).all { it == -1L || it == size.toLong() }
        check(sizeMatches) { "${spec.asset} input shape ${shape.toList()} does not match [N, 3, $size, $size]." }
        val output = model.outputInfo.values.firstOrNull()?.info as? TensorInfo
        check(output != null && output.shape.size == 1) { "${spec.asset} must output one score per crop, shape [N]." }
    }

    /** Returns [frame] itself only when it is already small and ARGB_8888; otherwise a new bitmap the scorer owns. */
    private fun downscale(frame: Bitmap): Bitmap {
        val factor = MAX_EDGE.toDouble() / max(frame.width, frame.height)
        if (factor >= 1.0) return if (frame.config == Bitmap.Config.ARGB_8888) frame else frame.copy(Bitmap.Config.ARGB_8888, false)
        val scaled = frame.scale((frame.width * factor).roundToInt().coerceAtLeast(1), (frame.height * factor).roundToInt().coerceAtLeast(1))
        return if (scaled.config == Bitmap.Config.ARGB_8888) scaled else scaled.copy(Bitmap.Config.ARGB_8888, false).also { scaled.recycle() }
    }

    private companion object {
        const val TAG = "FrameSense"
        const val BATCH = 8
        const val MAX_EDGE = 448
        const val PHOTO_EDGE = 1024
    }
}
