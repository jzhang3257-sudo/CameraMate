/* Generated with the assistance of DeepSeek */
package edu.wisc.cameramate.image

import edu.wisc.cameramate.data.ml.DetectedFace
import edu.wisc.cameramate.domain.model.NormalizedBox
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Skin, face, eye and mouth masks used to keep the beauty pass on people. Loose YCbCr and HSV
 * ranges cover light through deep skin; every edge is feathered so no hard oval appears.
 * Pure Kotlin so the masks can be measured on the JVM without a device.
 */
object SkinMask {
    /** Soft membership in the skin-tone range. Returns 0..1. */
    fun probability(red: Int, green: Int, blue: Int): Float {
        val r = red / 255f
        val g = green / 255f
        val b = blue / 255f
        val y = 0.299f * r + 0.587f * g + 0.114f * b
        val cb = -0.168736f * r - 0.331264f * g + 0.5f * b + 0.5f
        val cr = 0.5f * r - 0.418688f * g - 0.081312f * b + 0.5f
        val maximum = max(r, max(g, b))
        val minimum = min(r, min(g, b))
        val saturation = if (maximum <= 0f) 0f else (maximum - minimum) / maximum
        val value = maximum
        val ycbcr = skinBand(cb * 255f, 70f, 130f, 8f) * skinBand(cr * 255f, 133f, 180f, 10f) *
            skinBand(y * 255f, 22f, 250f, 8f) * skinSmoothstep(0.03f, 0.10f, saturation)
        val hue = skinHue(r, g, b)
        val hueScore = if (hue <= 55f) skinBand(hue, 0f, 55f, 10f) else if (hue >= 315f) skinBand(hue, 315f, 360f, 10f) else 0f
        val hsv = hueScore * skinBand(saturation, 0.08f, 0.82f, 0.06f) * skinBand(value, 0.15f, 0.98f, 0.04f)
        return max(ycbcr, hsv * 0.9f).coerceIn(0f, 1f)
    }

    fun build(pixels: IntArray, width: Int, height: Int): FloatArray {
        require(pixels.size >= width * height) { "Pixel buffer is smaller than the image." }
        return FloatArray(width * height) { index ->
            val pixel = pixels[index]
            probability((pixel shr 16) and 0xFF, (pixel shr 8) and 0xFF, pixel and 0xFF)
        }
    }

    /** Union of feathered ellipses around each face box, or a soft centre fallback when no face was found. */
    @Suppress("NestedBlockDepth")
    fun faceMask(width: Int, height: Int, faces: List<NormalizedBox>, feather: Float = 0.2f): FloatArray {
        require(width > 0 && height > 0)
        if (faces.isEmpty()) return centreMask(width, height)
        val mask = FloatArray(width * height)
        for (face in faces) paintBoxOval(mask, width, height, face, feather)
        return mask
    }

    /**
     * Face oval from YuNet landmarks: the eye line and mouth line give the centre and height, so a hat
     * or hair inside the detector's bounding box is not smoothed as skin. Falls back to the box oval.
     */
    @Suppress("NestedBlockDepth")
    fun faceMaskForDetections(width: Int, height: Int, faces: List<DetectedFace>, feather: Float = 0.2f): FloatArray {
        if (faces.isEmpty()) return centreMask(width, height)
        val mask = FloatArray(width * height)
        for (face in faces) {
            if (face.landmarks.size < 5) {
                paintBoxOval(mask, width, height, face.box, feather)
                continue
            }
            val rightEye = face.landmarks[0]
            val leftEye = face.landmarks[1]
            val mouthRight = face.landmarks[3]
            val mouthLeft = face.landmarks[4]
            val eyeY = (rightEye.y + leftEye.y) / 2
            val mouthY = (mouthRight.y + mouthLeft.y) / 2
            val eyeDistance = abs(rightEye.x - leftEye.x).coerceAtLeast(0.02)
            val centreX = ((rightEye.x + leftEye.x) / 2) * width
            val centreY = ((eyeY + mouthY) / 2) * height
            val radiusX = max(1.0, eyeDistance * 1.08 * width)
            val radiusY = max(1.0, max(0.07, (mouthY - eyeY) * 1.45) * height)
            paintEllipse(mask, width, height, centreX, centreY, radiusX, radiusY, feather)
        }
        return mask
    }

    /** Broad, soft fallback that keeps a no-face image from being treated as an edge-to-edge filter. */
    private fun centreMask(width: Int, height: Int, sigma: Float = 0.32f): FloatArray {
        require(width > 0 && height > 0 && sigma > 0f)
        return FloatArray(width * height) { index ->
            val x = (index % width + 0.5f) / width - 0.5f
            val y = (index / width + 0.5f) / height - 0.5f
            exp(-(x * x + y * y) / (2f * sigma * sigma)).coerceIn(0f, 1f)
        }
    }

    /** Small feathered ellipses over both eyes; empty when YuNet did not return landmarks. */
    fun eyesMask(width: Int, height: Int, faces: List<DetectedFace>): FloatArray =
        landmarkMask(width, height, faces) { face -> listOf(face.landmarks[0], face.landmarks[1]) to Pair(0.11f, 0.06f) }

    /** Feathered ellipse over the mouth from the two mouth-corner landmarks. */
    fun mouthMask(width: Int, height: Int, faces: List<DetectedFace>): FloatArray = landmarkMask(width, height, faces) { face ->
        val left = face.landmarks[3]
        val right = face.landmarks[4]
        listOf(
            edu.wisc.cameramate.domain.model.FocusPoint((left.x + right.x) / 2, (left.y + right.y) / 2)
        ) to Pair(0.16f, 0.07f)
    }

    /** Two feathered cheek ellipses used for a subtle rosy tint. No landmarks are required. */
    @Suppress("NestedBlockDepth")
    fun cheeksMask(width: Int, height: Int, faces: List<DetectedFace>): FloatArray {
        val mask = FloatArray(width * height)
        for (face in faces) {
            val faceWidth = face.box.width * width
            if (faceWidth <= 0.0) continue
            val centerX = face.box.centerX * width
            val centerY = (face.box.centerY + face.box.height * 0.10) * height
            val radiusX = max(1.0, faceWidth * 0.21)
            val radiusY = max(1.0, faceWidth * 0.12)
            paintEllipse(mask, width, height, centerX - faceWidth * 0.20, centerY, radiusX, radiusY, 0.7f)
            paintEllipse(mask, width, height, centerX + faceWidth * 0.20, centerY, radiusX, radiusY, 0.7f)
        }
        return mask
    }

    @Suppress("NestedBlockDepth", "LoopWithTooManyJumpStatements")
    private fun landmarkMask(
        width: Int,
        height: Int,
        faces: List<DetectedFace>,
        points: (DetectedFace) -> Pair<List<edu.wisc.cameramate.domain.model.FocusPoint>, Pair<Float, Float>>
    ): FloatArray {
        val mask = FloatArray(width * height)
        for (face in faces) {
            if (face.landmarks.size < 5) continue
            val (centres, radii) = points(face)
            val faceWidth = face.box.width * width
            if (faceWidth <= 0.0) continue
            for (centre in centres) {
                val centerX = centre.x * width
                val centerY = centre.y * height
                val radiusX = max(1.0, faceWidth * radii.first)
                val radiusY = max(1.0, faceWidth * radii.second)
                val feather = 0.4f
                val left = max(0, (centerX - radiusX * (1.0 + feather)).roundToInt())
                val right = min(width - 1, (centerX + radiusX * (1.0 + feather)).roundToInt())
                val top = max(0, (centerY - radiusY * (1.0 + feather)).roundToInt())
                val bottom = min(height - 1, (centerY + radiusY * (1.0 + feather)).roundToInt())
                for (y in top..bottom) for (x in left..right) {
                    val dx = ((x + 0.5 - centerX) / radiusX).toFloat()
                    val dy = ((y + 0.5 - centerY) / radiusY).toFloat()
                    val distance = sqrt(dx * dx + dy * dy)
                    val value = 1f - skinSmoothstep(1f - feather, 1f, distance)
                    val index = y * width + x
                    if (value > mask[index]) mask[index] = value
                }
            }
        }
        return mask
    }

    /** Final per-pixel blend weight; eyes and mouth are excluded from smoothing so features stay sharp. */
    fun blend(skin: FloatArray, face: FloatArray, eyes: FloatArray, mouth: FloatArray, strength: Float): FloatArray {
        require(skin.size == face.size && skin.size == eyes.size && skin.size == mouth.size)
        return FloatArray(skin.size) { index ->
            val weight = skin[index] * (0.02f + 0.98f * face[index]) * strength.coerceIn(0f, 1f) *
                (1f - 0.85f * eyes[index]) * (1f - 0.85f * mouth[index])
            weight.coerceIn(0f, 1f)
        }
    }
}

/** Box-only oval, used by the contract tests and when landmarks are unavailable. */
private fun paintBoxOval(mask: FloatArray, width: Int, height: Int, face: NormalizedBox, feather: Float) {
    paintEllipse(
        mask,
        width,
        height,
        face.centerX * width,
        (face.top + face.height * 0.70) * height,
        max(1.0, face.width * width * 0.36),
        max(1.0, face.height * height * 0.32),
        feather
    )
}

@Suppress("NestedBlockDepth")
private fun paintEllipse(mask: FloatArray, width: Int, height: Int, centerX: Double, centerY: Double, radiusX: Double, radiusY: Double, feather: Float) {
    val left = max(0, (centerX - radiusX * (1.0 + feather)).roundToInt())
    val right = min(width - 1, (centerX + radiusX * (1.0 + feather)).roundToInt())
    val top = max(0, (centerY - radiusY * (1.0 + feather)).roundToInt())
    val bottom = min(height - 1, (centerY + radiusY * (1.0 + feather)).roundToInt())
    for (y in top..bottom) for (x in left..right) {
        val dx = ((x + 0.5 - centerX) / radiusX).toFloat()
        val dy = ((y + 0.5 - centerY) / radiusY).toFloat()
        val value = 1f - skinSmoothstep(1f - feather, 1f, sqrt(dx * dx + dy * dy))
        val index = y * width + x
        if (value > mask[index]) mask[index] = value
    }
}

private fun skinHue(r: Float, g: Float, b: Float): Float {
    val maximum = max(r, max(g, b))
    val minimum = min(r, min(g, b))
    val delta = maximum - minimum
    if (delta <= 0.0001f) return 0f
    val raw = when (maximum) {
        r -> 60f * (((g - b) / delta) % 6f)
        g -> 60f * ((b - r) / delta + 2f)
        else -> 60f * ((r - g) / delta + 4f)
    }
    return if (raw < 0f) raw + 360f else raw
}

private fun skinBand(value: Float, low: Float, high: Float, feather: Float): Float {
    if (high <= low) return 0f
    val lower = skinSmoothstep(low - feather, low, value)
    val upper = 1f - skinSmoothstep(high, high + feather, value)
    return (lower * upper).coerceIn(0f, 1f)
}

private fun skinSmoothstep(edge0: Float, edge1: Float, value: Float): Float {
    if (edge1 <= edge0) return if (value >= edge1) 1f else 0f
    val t = ((value - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}
