/* Generated with the assistance of DeepSeek */
package edu.wisc.cameramate.data.ml

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.content.Context
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.util.Log
import androidx.core.graphics.createBitmap
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * On-device YuNet face detector using the ONNX Runtime already shipped for FrameSense.
 * The bitmap is letterboxed to the model's fixed square input, never stored or uploaded.
 * A failure is reported to the caller so [edu.wisc.cameramate.image.BeautifyPipeline] can fall
 * back to a skin/centre mask instead of disabling the button.
 */
class FaceDetector(
    private val assets: AssetManager,
    private val spec: FaceDetectionSpec = FaceDetectionSpec.CURRENT
) {
    private val mutex = Mutex()
    private var session: OrtSession? = null
    private val size = spec.inputSize
    private val plane = size * size
    private val strides = intArrayOf(8, 16, 32)
    private val canvasBitmap = createBitmap(size, size)
    private val canvas = Canvas(canvasBitmap)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { isAntiAlias = true }
    private val pixels = IntArray(plane)
    private val input: FloatBuffer = ByteBuffer.allocateDirect(3 * plane * Float.SIZE_BYTES)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()

    suspend fun warmUp() = withContext(Dispatchers.Default) {
        mutex.withLock { if (session == null) session = open() }
    }

    suspend fun detect(bitmap: Bitmap): FaceDetectionResult = withContext(Dispatchers.Default) {
        require(bitmap.width > 0 && bitmap.height > 0) { "Cannot detect faces in an empty image." }
        mutex.withLock {
            val started = SystemClock.elapsedRealtime()
            val scale = min(size.toFloat() / bitmap.width, size.toFloat() / bitmap.height)
            val drawnWidth = max(1, (bitmap.width * scale).toInt())
            val drawnHeight = max(1, (bitmap.height * scale).toInt())
            canvas.drawColor(Color.BLACK)
            canvas.drawBitmap(bitmap, null, RectF(0f, 0f, drawnWidth.toFloat(), drawnHeight.toFloat()), paint)
            canvasBitmap.getPixels(pixels, 0, size, 0, 0, size, size)
            for (index in pixels.indices) {
                val pixel = pixels[index]
                // OpenCV's blobFromImage on a BGR Mat: channel 0 is blue, then green, then red, 0..255.
                input.put(index, (pixel and 0xFF).toFloat())
                input.put(plane + index, ((pixel shr 8) and 0xFF).toFloat())
                input.put(2 * plane + index, ((pixel shr 16) and 0xFF).toFloat())
            }
            input.position(0)
            val model = session ?: open().also { session = it }
            val environment = OrtEnvironment.getEnvironment()
            val raw = ArrayList<YuNet.RawFace>()
            OnnxTensor.createTensor(environment, input, longArrayOf(1, 3, size.toLong(), size.toLong())).use { tensor ->
                model.run(mapOf(spec.inputName to tensor)).use { output ->
                    for (stride in strides) {
                        val cols = size / stride
                        val rows = size / stride
                        val cells = cols * rows
                        val cls = floats(output.get("cls_$stride").orElse(null), "cls_$stride", cells)
                        val obj = floats(output.get("obj_$stride").orElse(null), "obj_$stride", cells)
                        val bbox = floats(output.get("bbox_$stride").orElse(null), "bbox_$stride", cells * 4)
                        val kps = floats(output.get("kps_$stride").orElse(null), "kps_$stride", cells * 10)
                        raw += YuNet.decode(stride, cols, rows, cls, obj, bbox, kps, spec.scoreThreshold)
                    }
                }
            }
            val kept = YuNet.nms(raw, spec.nmsThreshold, MAX_FACES)
            val faces = YuNet.normalize(kept, bitmap.width, bitmap.height, scale, size)
            Log.i(TAG, "Detected ${faces.size} face(s) in ${SystemClock.elapsedRealtime() - started} ms with ${spec.modelVersion}")
            FaceDetectionResult(faces, spec.modelVersion, size)
        }
    }

    private fun floats(value: ai.onnxruntime.OnnxValue?, name: String, expected: Int): FloatArray {
        val tensor = value as? OnnxTensor ?: error("${spec.asset} has no output named '$name'.")
        val buffer = tensor.floatBuffer
        check(buffer.remaining() >= expected) { "${spec.asset} output '$name' is smaller than expected." }
        val result = FloatArray(expected)
        buffer.get(result)
        return result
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

    /** Fails fast with a clear message when a replaced .onnx file does not match its [FaceDetectionSpec]. */
    private fun checkMatchesSpec(model: OrtSession) {
        val inputInfo = model.inputInfo[spec.inputName]?.info as? TensorInfo
        checkNotNull(inputInfo) { "${spec.asset} has no input named '${spec.inputName}'; inputs are ${model.inputNames}." }
        val shape = inputInfo.shape
        check(shape.size == 4 && shape[0] == 1L && shape[1] == 3L && shape[2] == size.toLong() && shape[3] == size.toLong()) {
            "${spec.asset} input shape ${shape.toList()} does not match [1, 3, $size, $size]."
        }
        for (stride in strides) {
            val cells = (size / stride) * (size / stride)
            for ((prefix, channels) in listOf("cls" to 1, "obj" to 1, "bbox" to 4, "kps" to 10)) {
                val name = "${prefix}_$stride"
                check(model.outputInfo.containsKey(name)) { "${spec.asset} has no output named '$name'." }
                val info = model.outputInfo[name]?.info as? TensorInfo
                val outputShape = info?.shape
                check(
                    outputShape != null && outputShape.size == 3 && outputShape[0] == 1L &&
                        outputShape[1] == cells.toLong() && outputShape[2] == channels.toLong()
                ) {
                    "${spec.asset} output '$name' shape ${outputShape?.toList()} does not match [1, $cells, $channels]."
                }
            }
        }
    }

    private companion object {
        const val TAG = "CameraMateFace"
        const val MAX_FACES = 8
    }
}

/** The single place that chooses which face detector the app uses. One instance per process. */
object FaceDetectors {
    @Volatile private var instance: FaceDetector? = null

    fun get(context: Context): FaceDetector = instance ?: synchronized(this) {
        instance ?: FaceDetector(context.applicationContext.assets, FaceDetectionSpec.CURRENT).also { instance = it }
    }
}
