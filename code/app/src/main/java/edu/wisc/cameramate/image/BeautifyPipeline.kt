/* Generated with the assistance of DeepSeek */
package edu.wisc.cameramate.image

import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import androidx.core.graphics.scale
import edu.wisc.cameramate.data.ml.DetectedFace
import edu.wisc.cameramate.data.ml.FaceDetectionResult
import edu.wisc.cameramate.data.ml.FaceDetector
import edu.wisc.cameramate.domain.model.BeautifyAdvice
import edu.wisc.cameramate.domain.model.BeautifyPlan
import edu.wisc.cameramate.domain.model.FocusPoint
import edu.wisc.cameramate.domain.model.NormalizedBox
import java.io.File
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * On-device beauty pass: YuNet face boxes, feathered skin/face/eye/mouth masks, a guided-filter
 * smoothing stage at half resolution, tone LUTs and gentle eye brightening. The original bitmap
 * is never modified; callers receive a new bitmap and own both bitmaps.
 */
object BeautifyPipeline {
    data class Render(
        val original: Bitmap,
        val result: Bitmap,
        val plan: BeautifyPlan,
        val metrics: BeautifyQuality.Metrics,
        val degraded: Boolean
    )

    private const val PREVIEW_EDGE = 720
    private const val FULL_EDGE = 2048
    private const val THUMB_EDGE = 256
    private const val MAX_FACES = 3
    private const val TAG = "CameraMateBeautify"

    suspend fun prepare(
        source: File,
        strength: Float,
        detector: FaceDetector,
        advice: BeautifyAdvice? = null
    ): Render = withContext(Dispatchers.Default) {
        val started = SystemClock.elapsedRealtime()
        val original = withContext(Dispatchers.IO) { ImagePipeline.decode(source, PREVIEW_EDGE) }
        try {
            val detection = detectOrFallback(detector, original)
            val faces = detection.faces.take(MAX_FACES)
            val candidates = buildList {
                add(strength.coerceIn(0f, 1f))
                for (preset in listOf(0.75f, 0.55f, 0.35f)) {
                    if (preset < strength - 0.001f) add(preset)
                }
            }.distinct()
            var selected: Bitmap? = null
            var selectedStrength = candidates.first()
            var selectedMetrics: BeautifyQuality.Metrics? = null
            var degraded = false
            for ((index, candidate) in candidates.withIndex()) {
                val rendered = renderBitmap(original, faces, candidate, advice)
                val result = rendered.bitmap
                val metrics = measure(original, result, faces, checkBackground = !rendered.gpu)
                Log.i(TAG, "Strength $candidate metrics=$metrics")
                if (selected != null) selected.recycle()
                selected = result
                selectedStrength = candidate
                selectedMetrics = metrics
                degraded = index > 0
                if (metrics.passes()) break
            }
            val result = checkNotNull(selected)
            val plan = BeautifyPlan(
                strength = selectedStrength.toDouble(),
                faces = faces.map { it.box },
                detector = detection.detector,
                algorithm = if (advice != null) BeautifyPlan.REGION_ALGORITHM else BeautifyPlan.ALGORITHM,
                originalPreserved = true
            )
            Log.i(
                TAG,
                "Prepared preview in ${SystemClock.elapsedRealtime() - started} ms: faces=${faces.size}, " +
                    "strength=$selectedStrength, degraded=$degraded, metrics=$selectedMetrics"
            )
            Render(original, result, plan, checkNotNull(selectedMetrics), degraded)
        } catch (e: Exception) {
            original.recycle()
            throw e
        }
    }

    /** Re-renders at 2048 for an explicit save, reusing the stored boxes and strength. */
    suspend fun renderFull(
        source: File,
        plan: BeautifyPlan,
        detector: FaceDetector,
        advice: BeautifyAdvice? = null
    ): Bitmap = withContext(Dispatchers.Default) {
        val original = withContext(Dispatchers.IO) { ImagePipeline.decode(source, FULL_EDGE) }
        try {
            val detected = runCatching { detector.detect(original) }.getOrNull()?.faces.orEmpty()
            val faces = plan.faces.take(MAX_FACES).map { box ->
                val match = detected.maxByOrNull { overlap(box, it.box) }
                if (match != null && overlap(box, match.box) >= 0.3) {
                    DetectedFace(box, match.landmarks, match.score)
                } else {
                    DetectedFace(box, emptyList(), 0f)
                }
            }
            renderBitmap(original, faces, plan.strength.toFloat(), advice).bitmap
        } finally {
            original.recycle()
        }
    }

    private suspend fun detectOrFallback(detector: FaceDetector, original: Bitmap): FaceDetectionResult = try {
        detector.detect(original)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Face detection failed; using the skin/centre mask", e)
        FaceDetectionResult(emptyList(), "skin-mask", 0)
    }

    /** Returns a new bitmap; [original] stays untouched. */
    private data class Rendered(val bitmap: Bitmap, val gpu: Boolean)

    private fun renderBitmap(
        original: Bitmap,
        faces: List<DetectedFace>,
        strength: Float,
        advice: BeautifyAdvice? = null
    ): Rendered {
        val amount = strength.coerceIn(0f, 1f)
        val width = original.width
        val height = original.height
        require(width > 0 && height > 0) { "Cannot beautify an empty image." }
        if (amount <= 0f) return Rendered(original.copy(Bitmap.Config.ARGB_8888, false), false)
        val gpu = if (advice == null && GpupixelBeautifier.isSupportedAbi()) GpupixelBeautifier.render(original, amount) else null
        if (gpu != null) {
            val composited = compositeSkin(original, gpu, faces)
            if (composited !== gpu) gpu.recycle()
            val detailed = applyFaceDetails(composited, faces, amount)
            if (detailed !== composited) composited.recycle()
            return Rendered(detailed, true)
        }
        val pixels = IntArray(width * height)
        original.getPixels(pixels, 0, width, 0, 0, width, height)
        val half = GuidedFilter.downsample2(pixels, width, height)
        val halfWidth = half.width
        val halfHeight = half.height
        val skin = SkinMask.build(half.pixels, halfWidth, halfHeight)
        val face = advice?.facePolygon?.let { polygonMask(it, halfWidth, halfHeight, 0.15f) }
            ?: SkinMask.faceMaskForDetections(halfWidth, halfHeight, faces)
        val eyes = SkinMask.eyesMask(halfWidth, halfHeight, faces)
        val mouth = SkinMask.mouthMask(halfWidth, halfHeight, faces)
        val cheeks = SkinMask.cheeksMask(halfWidth, halfHeight, faces)
        val region = advice?.let { regionMasks(it, halfWidth, halfHeight, skin, face) }
        val tone = FloatArray(halfWidth * halfHeight) { index -> (skin[index] * face[index]).coerceIn(0f, 1f) }
        val weight = if (region != null) {
            FloatArray(region.weight.size) { index ->
                (region.weight[index] * amount * (1f - 0.85f * eyes[index]) * (1f - 0.85f * mouth[index])).coerceIn(0f, 1f)
            }
        } else {
            SkinMask.blend(skin, face, eyes, mouth, amount)
        }
        val y = FloatArray(halfWidth * halfHeight)
        val cb = FloatArray(halfWidth * halfHeight)
        val cr = FloatArray(halfWidth * halfHeight)
        for (index in half.pixels.indices) {
            val pixel = half.pixels[index]
            val red = ((pixel shr 16) and 0xFF) / 255f
            val green = ((pixel shr 8) and 0xFF) / 255f
            val blue = (pixel and 0xFF) / 255f
            y[index] = 0.299f * red + 0.587f * green + 0.114f * blue
            cb[index] = -0.168736f * red - 0.331264f * green + 0.5f * blue + 0.5f
            cr[index] = 0.5f * red - 0.418688f * green - 0.081312f * blue + 0.5f
        }
        val smoothY = GuidedFilter.filter(y, y, halfWidth, halfHeight, 10, 0.0001f)
        val smoothCb = GuidedFilter.filter(y, cb, halfWidth, halfHeight, 12, 0.0004f)
        val smoothCr = GuidedFilter.filter(y, cr, halfWidth, halfHeight, 12, 0.0004f)
        val whiteStrength = advice?.let { 0.45f + 0.55f * it.whitening.toFloat() } ?: 1f
        val luts = BeautifyCurves.build(amount * whiteStrength)
        val output = IntArray(width * height)
        for (row in 0 until height) {
            val halfY = GuidedFilter.halfCoordinate(row, height, halfHeight)
            for (column in 0 until width) {
                val index = row * width + column
                val halfX = GuidedFilter.halfCoordinate(column, width, halfWidth)
                val blend = GuidedFilter.sample(weight, halfWidth, halfHeight, halfX, halfY).coerceIn(0f, 1f)
                val toneBlend = if (advice != null) {
                    GuidedFilter.sample(tone, halfWidth, halfHeight, halfX, halfY).coerceIn(0f, 1f) * amount
                } else {
                    blend
                }
                val cheek = GuidedFilter.sample(cheeks, halfWidth, halfHeight, halfX, halfY).coerceIn(0f, 1f) *
                    amount * (advice?.let { 0.2f + 0.8f * it.blush.toFloat() } ?: 1f)
                val lip = GuidedFilter.sample(mouth, halfWidth, halfHeight, halfX, halfY).coerceIn(0f, 1f) *
                    amount * (advice?.let { 0.3f + 0.7f * it.lipColor.toFloat() } ?: 1f)
                if (blend <= 0.0001f && cheek <= 0.0001f && lip <= 0.0001f) {
                    output[index] = pixels[index]
                    continue
                }
                val eye = GuidedFilter.sample(eyes, halfWidth, halfHeight, halfX, halfY) *
                    amount * (advice?.let { 0.3f + 0.7f * it.eyeBrightening.toFloat() } ?: 1f)
                val originalPixel = pixels[index]
                val red = ((originalPixel shr 16) and 0xFF) / 255f
                val green = ((originalPixel shr 8) and 0xFF) / 255f
                val blue = (originalPixel and 0xFF) / 255f
                val originalY = 0.299f * red + 0.587f * green + 0.114f * blue
                val originalCb = -0.168736f * red - 0.331264f * green + 0.5f * blue + 0.5f
                val originalCr = 0.5f * red - 0.418688f * green - 0.081312f * blue + 0.5f
                val smooth = GuidedFilter.sample(smoothY, halfWidth, halfHeight, halfX, halfY)
                val smoothBlue = GuidedFilter.sample(smoothCb, halfWidth, halfHeight, halfX, halfY)
                val smoothRed = GuidedFilter.sample(smoothCr, halfWidth, halfHeight, halfX, halfY)
                val texture = if (region != null) {
                    GuidedFilter.sample(region.texture, halfWidth, halfHeight, halfX, halfY).coerceIn(0f, 1f)
                } else {
                    1f - 0.80f * amount
                }
                var toneY = smooth + (originalY - smooth) * texture
                val toneCb = smoothBlue + (originalCb - smoothBlue) * texture
                var toneCr = smoothRed + (originalCr - smoothRed) * texture
                toneCr = 0.5f + (toneCr - 0.5f) * (1f - 0.25f * amount)
                toneY += 0.10f * (1f - toneY) * eye
                if (advice != null) {
                    toneY += 0.10f * (1f - toneY) * toneBlend
                } else {
                    toneY += 0.05f * (1f - toneY) * blend
                }
                val toneRed = (toneY + 1.402f * (toneCr - 0.5f)).coerceIn(0f, 1f)
                val toneGreen = (toneY - 0.344136f * (toneCb - 0.5f) - 0.714136f * (toneCr - 0.5f)).coerceIn(0f, 1f)
                val toneBlue = (toneY + 1.772f * (toneCb - 0.5f)).coerceIn(0f, 1f)
                var redOut = toneRed * (1f - toneBlend) + luts.redAt(toneRed) / 255f * toneBlend
                var greenOut = toneGreen * (1f - toneBlend) + luts.greenAt(toneGreen) / 255f * toneBlend
                var blueOut = toneBlue * (1f - toneBlend) + luts.blueAt(toneBlue) / 255f * toneBlend
                redOut += 0.02f * cheek * (1f - redOut)
                greenOut *= 1f - 0.005f * cheek
                blueOut *= 1f - 0.005f * cheek
                redOut += 0.18f * lip * (1f - redOut)
                greenOut *= 1f - 0.10f * lip
                blueOut *= 1f - 0.08f * lip
                output[index] = (0xFF shl 24) or
                    (redOut.coerceIn(0f, 1f) * 255f).roundToInt().shl(16) or
                    (greenOut.coerceIn(0f, 1f) * 255f).roundToInt().shl(8) or
                    (blueOut.coerceIn(0f, 1f) * 255f).roundToInt()
            }
        }
        val warped = warp(
            output,
            width,
            height,
            faces,
            amount * (advice?.let { 0.1f + 0.9f * it.faceSlim.toFloat() } ?: 1f),
            amount * (advice?.let { 0.1f + 0.9f * it.eyeEnlarge.toFloat() } ?: 1f)
        )
        return Rendered(Bitmap.createBitmap(warped, width, height, Bitmap.Config.ARGB_8888), false)
    }

    /**
     * GPUPixel's beauty filter is global. Keep its result only on face skin, so walls, hair and
     * clothes keep their original brightness and texture. The matte is feathered twice: by the skin
     * probability and by the landmark-derived face oval.
     */
    private fun compositeSkin(original: Bitmap, gpu: Bitmap, faces: List<DetectedFace>): Bitmap {
        if (gpu.width != original.width || gpu.height != original.height) return gpu.copy(Bitmap.Config.ARGB_8888, false)
        val width = original.width
        val height = original.height
        val before = IntArray(width * height)
        val after = IntArray(width * height)
        original.getPixels(before, 0, width, 0, 0, width, height)
        gpu.getPixels(after, 0, width, 0, 0, width, height)
        val half = GuidedFilter.downsample2(before, width, height)
        val halfWidth = half.width
        val halfHeight = half.height
        val skin = SkinMask.build(half.pixels, halfWidth, halfHeight)
        val face = SkinMask.faceMaskForDetections(halfWidth, halfHeight, faces)
        val matte = FloatArray(halfWidth * halfHeight) { index ->
            (skin[index] * face[index]).coerceIn(0f, 1f)
        }
        val output = IntArray(before.size)
        for (row in 0 until height) {
            val halfY = GuidedFilter.halfCoordinate(row, height, halfHeight)
            for (column in 0 until width) {
                val index = row * width + column
                val halfX = GuidedFilter.halfCoordinate(column, width, halfWidth)
                val weight = GuidedFilter.sample(matte, halfWidth, halfHeight, halfX, halfY).coerceIn(0f, 1f)
                val source = before[index]
                val beautified = after[index]
                fun mix(shift: Int): Int {
                    val a = (source shr shift) and 0xFF
                    val b = (beautified shr shift) and 0xFF
                    return (a + (b - a) * weight).roundToInt().coerceIn(0, 255)
                }
                output[index] = (0xFF shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
            }
        }
        return Bitmap.createBitmap(output, width, height, Bitmap.Config.ARGB_8888)
    }

    private data class RegionMasks(val weight: FloatArray, val texture: FloatArray)

    /** Rasterizes the AI's smoothing/protect polygons and blemish boxes into per-pixel strengths. */
    private fun regionMasks(
        advice: BeautifyAdvice,
        width: Int,
        height: Int,
        skin: FloatArray,
        face: FloatArray
    ): RegionMasks {
        val weight = FloatArray(width * height)
        val texture = FloatArray(width * height) { 0.45f }
        for (region in advice.smoothingRegions) {
            val mask = polygonMask(region.points, width, height, region.feather.toFloat())
            for (index in mask.indices) {
                val candidate = mask[index] * sqrt(region.strength.toFloat()).coerceIn(0f, 1f)
                if (candidate > weight[index]) {
                    weight[index] = candidate
                    texture[index] = region.texture.toFloat()
                }
            }
        }
        for (blemish in advice.blemishes) {
            val points = listOf(
                FocusPoint(blemish.box.left, blemish.box.top),
                FocusPoint(blemish.box.right, blemish.box.top),
                FocusPoint(blemish.box.right, blemish.box.bottom),
                FocusPoint(blemish.box.left, blemish.box.bottom)
            )
            val mask = polygonMask(points, width, height, 0.2f)
            for (index in mask.indices) {
                val candidate = mask[index] * blemish.strength.toFloat()
                if (candidate > weight[index]) {
                    weight[index] = candidate
                    texture[index] = 0.3f
                }
            }
        }
        val protect = FloatArray(width * height)
        for (region in advice.protectRegions) {
            // Hair is already rejected by the skin probability; a broad hair rectangle from the
            // planner would cut a hard horizontal line across the forehead.
            if (region.name.contains("hair", ignoreCase = true)) continue
            val mask = polygonMask(region.points, width, height, 0.15f)
            for (index in mask.indices) if (mask[index] > protect[index]) protect[index] = mask[index]
        }
        for (index in weight.indices) {
            weight[index] = (weight[index] * skin[index] * face[index] * (1f - protect[index])).coerceIn(0f, 1f)
        }
        return RegionMasks(weight, texture)
    }

    /** Hard polygon fill followed by a box blur, giving a feathered mask without a raster library. */
    private fun polygonMask(points: List<FocusPoint>, width: Int, height: Int, feather: Float): FloatArray {
        if (points.size < 3 || width <= 0 || height <= 0) return FloatArray(width * height)
        val pixelPoints = points.map { it.x * width to it.y * height }
        val minX = pixelPoints.minOf { it.first }.toInt().coerceIn(0, width - 1)
        val maxX = pixelPoints.maxOf { it.first }.toInt().coerceIn(0, width - 1)
        val minY = pixelPoints.minOf { it.second }.toInt().coerceIn(0, height - 1)
        val maxY = pixelPoints.maxOf { it.second }.toInt().coerceIn(0, height - 1)
        val mask = FloatArray(width * height)
        for (y in minY..maxY) {
            for (x in minX..maxX) {
                if (inside(pixelPoints, x + 0.5, y + 0.5)) mask[y * width + x] = 1f
            }
        }
        val radius = (feather * minOf(width, height)).toInt().coerceIn(1, maxOf(1, minOf(width, height) / 4))
        return GuidedFilter.boxMean(mask, width, height, radius)
    }

    private fun inside(points: List<Pair<Double, Double>>, x: Double, y: Double): Boolean {
        var inside = false
        var previous = points.last()
        for (current in points) {
            if ((current.second > y) != (previous.second > y)) {
                val cross = (previous.first - current.first) * (y - current.second) /
                    (previous.second - current.second) + current.first
                if (x < cross) inside = !inside
            }
            previous = current
        }
        return inside
    }

    /**
     * Adds the parts GPUPixel does not cover here: a small lip/cheek tint, eye brightening and the
     * five-landmark shaping warp. The heavy smoothing and whitening already happened on the GPU.
     */
    private fun applyFaceDetails(source: Bitmap, faces: List<DetectedFace>, amount: Float): Bitmap {
        if (faces.isEmpty() || amount <= 0f) return source
        val width = source.width
        val height = source.height
        val pixels = IntArray(width * height)
        source.getPixels(pixels, 0, width, 0, 0, width, height)
        val half = GuidedFilter.downsample2(pixels, width, height)
        val halfWidth = half.width
        val halfHeight = half.height
        val eyes = SkinMask.eyesMask(halfWidth, halfHeight, faces)
        val mouth = SkinMask.mouthMask(halfWidth, halfHeight, faces)
        val cheeks = SkinMask.cheeksMask(halfWidth, halfHeight, faces)
        val output = IntArray(pixels.size)
        for (row in 0 until height) {
            val halfY = GuidedFilter.halfCoordinate(row, height, halfHeight)
            for (column in 0 until width) {
                val index = row * width + column
                val halfX = GuidedFilter.halfCoordinate(column, width, halfWidth)
                val eye = GuidedFilter.sample(eyes, halfWidth, halfHeight, halfX, halfY).coerceIn(0f, 1f) * amount
                val lip = GuidedFilter.sample(mouth, halfWidth, halfHeight, halfX, halfY).coerceIn(0f, 1f) * amount
                val cheek = GuidedFilter.sample(cheeks, halfWidth, halfHeight, halfX, halfY).coerceIn(0f, 1f) * amount
                val pixel = pixels[index]
                var red = ((pixel shr 16) and 0xFF) / 255f
                var green = ((pixel shr 8) and 0xFF) / 255f
                var blue = (pixel and 0xFF) / 255f
                if (eye > 0f) {
                    val y = 0.299f * red + 0.587f * green + 0.114f * blue
                    val lift = 0.10f * (1f - y) * eye
                    red += lift
                    green += lift
                    blue += lift
                }
                red += 0.02f * cheek * (1f - red)
                green *= 1f - 0.005f * cheek
                blue *= 1f - 0.005f * cheek
                red += 0.18f * lip * (1f - red)
                green *= 1f - 0.10f * lip
                blue *= 1f - 0.08f * lip
                output[index] = (0xFF shl 24) or
                    (red.coerceIn(0f, 1f) * 255f).roundToInt().shl(16) or
                    (green.coerceIn(0f, 1f) * 255f).roundToInt().shl(8) or
                    (blue.coerceIn(0f, 1f) * 255f).roundToInt()
            }
        }
        val warped = warp(output, width, height, faces, amount, amount)
        return Bitmap.createBitmap(warped, width, height, Bitmap.Config.ARGB_8888)
    }

    /**
     * Gentle face shaping: the lower face is compressed horizontally and each eye gets a small radial
     * enlargement. Both are scaled by strength and feathered, so Natural stays close to the source.
     */
    @Suppress("CyclomaticComplexMethod", "NestedBlockDepth")
    private fun warp(
        input: IntArray,
        width: Int,
        height: Int,
        faces: List<DetectedFace>,
        slimAmount: Float,
        eyeAmount: Float
    ): IntArray {
        if (faces.isEmpty() || (slimAmount <= 0f && eyeAmount <= 0f)) return input
        val output = IntArray(input.size)
        val slim = 0.055f * slimAmount
        val eyeScale = 0.07f * eyeAmount
        for (y in 0 until height) {
            for (x in 0 until width) {
                var sourceX = x.toFloat()
                var sourceY = y.toFloat()
                for (face in faces) {
                    val landmarks = face.landmarks
                    if (landmarks.size < 5) continue
                    val rightEye = landmarks[0]
                    val leftEye = landmarks[1]
                    val mouthRight = landmarks[3]
                    val mouthLeft = landmarks[4]
                    val eyeX = ((rightEye.x + leftEye.x) / 2 * width).toFloat()
                    val eyeY = ((rightEye.y + leftEye.y) / 2 * height).toFloat()
                    val mouthY = ((mouthRight.y + mouthLeft.y) / 2 * height).toFloat()
                    val faceWidth = (face.box.width * width).toFloat()
                    val faceHeight = (face.box.height * height).toFloat()
                    val chinY = mouthY + faceHeight * 0.22f
                    if (faceWidth > 0f && y >= eyeY && y <= chinY) {
                        val vertical = when {
                            y < mouthY -> smoothstep(eyeY, mouthY, y.toFloat())
                            else -> 1f - smoothstep(mouthY, chinY, y.toFloat()) * 0.4f
                        }
                        val dx = (x - eyeX) / (faceWidth * 0.55f)
                        val horizontal = (1f - dx * dx).coerceIn(0f, 1f)
                        val weight = vertical * horizontal * slim
                        sourceX = eyeX + (sourceX - eyeX) * (1f + weight)
                    }
                    val radius = faceWidth * 0.14f
                    if (radius > 1f) {
                        for (eye in listOf(rightEye, leftEye)) {
                            val centerX = (eye.x * width).toFloat()
                            val centerY = (eye.y * height).toFloat()
                            val distance = sqrt((x - centerX) * (x - centerX) + (y - centerY) * (y - centerY))
                            if (distance < radius) {
                                val weight = (1f - distance / radius).let { it * it } * eyeScale
                                sourceX = centerX + (sourceX - centerX) / (1f + weight)
                                sourceY = centerY + (sourceY - centerY) / (1f + weight)
                            }
                        }
                    }
                }
                output[y * width + x] = sample(input, width, height, sourceX, sourceY)
            }
        }
        return output
    }

    private fun sample(input: IntArray, width: Int, height: Int, x: Float, y: Float): Int {
        val clampedX = x.coerceIn(0f, (width - 1).toFloat())
        val clampedY = y.coerceIn(0f, (height - 1).toFloat())
        val x0 = floor(clampedX).toInt()
        val y0 = floor(clampedY).toInt()
        val x1 = (x0 + 1).coerceAtMost(width - 1)
        val y1 = (y0 + 1).coerceAtMost(height - 1)
        val fx = clampedX - x0
        val fy = clampedY - y0
        val topLeft = input[y0 * width + x0]
        val topRight = input[y0 * width + x1]
        val bottomLeft = input[y1 * width + x0]
        val bottomRight = input[y1 * width + x1]
        fun channel(shift: Int): Int {
            val top = ((topLeft shr shift and 0xFF) * (1f - fx) + (topRight shr shift and 0xFF) * fx)
            val bottom = ((bottomLeft shr shift and 0xFF) * (1f - fx) + (bottomRight shr shift and 0xFF) * fx)
            return (top * (1f - fy) + bottom * fy).roundToInt().coerceIn(0, 255)
        }
        return (0xFF shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    private fun smoothstep(edge0: Float, edge1: Float, value: Float): Float {
        if (edge1 <= edge0) return if (value >= edge1) 1f else 0f
        val t = ((value - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun overlap(first: NormalizedBox, second: NormalizedBox): Double {
        val left = maxOf(first.left, second.left)
        val top = maxOf(first.top, second.top)
        val right = minOf(first.right, second.right)
        val bottom = minOf(first.bottom, second.bottom)
        val intersection = maxOf(0.0, right - left) * maxOf(0.0, bottom - top)
        val union = first.width * first.height + second.width * second.height - intersection
        return if (union <= 0.0) 0.0 else intersection / union
    }

    private fun measure(original: Bitmap, result: Bitmap, faces: List<DetectedFace>, checkBackground: Boolean = true): BeautifyQuality.Metrics {
        val scale = THUMB_EDGE.toFloat() / maxOf(original.width, original.height)
        val width = maxOf(1, (original.width * scale).roundToInt())
        val height = maxOf(1, (original.height * scale).roundToInt())
        val before = original.scale(width, height)
        val after = result.scale(width, height)
        return try {
            val beforePixels = IntArray(width * height).also { before.getPixels(it, 0, width, 0, 0, width, height) }
            val afterPixels = IntArray(width * height).also { after.getPixels(it, 0, width, 0, 0, width, height) }
            val skin = SkinMask.build(beforePixels, width, height)
            val face = SkinMask.faceMaskForDetections(width, height, faces)
            BeautifyQuality.measure(beforePixels, afterPixels, skin, face, checkBackground)
        } finally {
            before.recycle()
            after.recycle()
        }
    }
}
