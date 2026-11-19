/* Generated with the assistance of DeepSeek */
package edu.wisc.cameramate.data.ml

import edu.wisc.cameramate.domain.model.FocusPoint
import edu.wisc.cameramate.domain.model.NormalizedBox
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** One detected face in normalized image coordinates, with five YuNet landmarks (eyes, nose, mouth corners). */
data class DetectedFace(
    val box: NormalizedBox,
    val landmarks: List<FocusPoint>,
    val score: Float
)

data class FaceDetectionResult(val faces: List<DetectedFace>, val detector: String, val inputSize: Int)

/**
 * YuNet 2023mar decoding and non-maximum suppression. Kept free of Android types so the prior layout,
 * box decoding and NMS can be tested on the JVM with fixed tensors.
 *
 * Outputs are per stride (8, 16, 32): cls and obj in 0..1, bbox as centre offsets plus log size,
 * and five landmark pairs. Coordinates are in the detector input canvas.
 */
object YuNet {
    data class RawFace(
        val score: Float,
        val left: Float,
        val top: Float,
        val width: Float,
        val height: Float,
        val landmarks: FloatArray
    ) {
        override fun equals(other: Any?): Boolean = other is RawFace && score == other.score && left == other.left && top == other.top &&
            width == other.width && height == other.height && landmarks.contentEquals(other.landmarks)

        override fun hashCode(): Int = listOf(score, left, top, width, height).hashCode() * 31 + landmarks.contentHashCode()
    }

    /** Decodes one stride grid. [cls], [obj], [bbox] and [kps] are the flattened model outputs. */
    @Suppress("CyclomaticComplexMethod", "LoopWithTooManyJumpStatements")
    fun decode(stride: Int, cols: Int, rows: Int, cls: FloatArray, obj: FloatArray, bbox: FloatArray, kps: FloatArray, scoreThreshold: Float): List<RawFace> {
        require(cols > 0 && rows > 0 && stride > 0) { "Invalid YuNet grid." }
        val cells = cols * rows
        require(cls.size >= cells && obj.size >= cells && bbox.size >= cells * 4 && kps.size >= cells * 10) {
            "YuNet outputs are smaller than the stride grid."
        }
        val faces = ArrayList<RawFace>()
        for (row in 0 until rows) {
            for (col in 0 until cols) {
                val index = row * cols + col
                val classification = cls[index].coerceIn(0f, 1f)
                val objectness = obj[index].coerceIn(0f, 1f)
                val score = sqrt(classification * objectness)
                if (score < scoreThreshold) continue
                val centerX = (col + bbox[index * 4]) * stride
                val centerY = (row + bbox[index * 4 + 1]) * stride
                val width = exp(bbox[index * 4 + 2]) * stride
                val height = exp(bbox[index * 4 + 3]) * stride
                if (width <= 0f || height <= 0f) continue
                if (!width.isFinite() || !height.isFinite()) continue
                val landmarks = FloatArray(10) { landmark ->
                    val offset = index * 10 + landmark
                    val value = kps[offset]
                    if (!value.isFinite()) return@FloatArray 0f
                    (value + if (landmark % 2 == 0) col else row) * stride
                }
                faces.add(RawFace(score, centerX - width / 2f, centerY - height / 2f, width, height, landmarks))
            }
        }
        return faces
    }

    /** Greedy NMS in the detector canvas. Returns at most [topK] faces, highest score first. */
    fun nms(faces: List<RawFace>, threshold: Float, topK: Int): List<RawFace> {
        if (faces.isEmpty() || topK <= 0) return emptyList()
        val remaining = faces.sortedByDescending { it.score }.toMutableList()
        val kept = ArrayList<RawFace>(min(topK, remaining.size))
        while (remaining.isNotEmpty() && kept.size < topK) {
            val best = remaining.removeAt(0)
            kept.add(best)
            remaining.removeAll { iou(best, it) > threshold }
        }
        return kept
    }

    fun iou(a: RawFace, b: RawFace): Float {
        val left = max(a.left, b.left)
        val top = max(a.top, b.top)
        val right = min(a.left + a.width, b.left + b.width)
        val bottom = min(a.top + a.height, b.top + b.height)
        val intersection = max(0f, right - left) * max(0f, bottom - top)
        val union = a.width * a.height + b.width * b.height - intersection
        return if (union <= 0f) 0f else intersection / union
    }

    /**
     * Maps canvas coordinates back to normalized image coordinates. The image was drawn at the
     * top-left of the [inputSize] square with [scale], so the unused right/bottom padding is ignored.
     */
    fun normalize(faces: List<RawFace>, imageWidth: Int, imageHeight: Int, scale: Float, inputSize: Int): List<DetectedFace> {
        if (imageWidth <= 0 || imageHeight <= 0 || scale <= 0f) return emptyList()
        val drawnWidth = imageWidth * scale
        val drawnHeight = imageHeight * scale
        return faces.mapNotNull { face ->
            val left = (face.left / drawnWidth).toDouble()
            val top = (face.top / drawnHeight).toDouble()
            val right = ((face.left + face.width) / drawnWidth).toDouble()
            val bottom = ((face.top + face.height) / drawnHeight).toDouble()
            val centerX = (face.left + face.width / 2f) / inputSize
            val centerY = (face.top + face.height / 2f) / inputSize
            if (centerX !in 0f..1f || centerY !in 0f..1f) return@mapNotNull null
            val box = NormalizedBox(
                left = left.coerceIn(0.0, 1.0),
                top = top.coerceIn(0.0, 1.0),
                right = right.coerceIn(0.0, 1.0),
                bottom = bottom.coerceIn(0.0, 1.0)
            )
            if (box.width <= 0.0 || box.height <= 0.0) return@mapNotNull null
            val landmarks = (0 until 5).map { index ->
                FocusPoint(
                    x = ((face.landmarks[index * 2] / drawnWidth).toDouble()).coerceIn(0.0, 1.0),
                    y = ((face.landmarks[index * 2 + 1] / drawnHeight).toDouble()).coerceIn(0.0, 1.0)
                )
            }
            DetectedFace(box, landmarks, face.score)
        }.sortedByDescending { it.score }
    }
}
