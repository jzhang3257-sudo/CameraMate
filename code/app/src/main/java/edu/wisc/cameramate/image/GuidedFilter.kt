/* Generated with the assistance of DeepSeek */
package edu.wisc.cameramate.image

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * O(N) edge-preserving guided filter with box means and a half-resolution smoothing stage.
 * Pure Kotlin: the phone, the JVM tests and the quality gate all use the same arithmetic.
 */
object GuidedFilter {
    data class HalfImage(val pixels: IntArray, val width: Int, val height: Int)

    /** q = meanA * guide + meanB, where a/b come from local covariance and variance. */
    fun filter(guide: FloatArray, target: FloatArray, width: Int, height: Int, radius: Int, eps: Float): FloatArray {
        require(guide.size >= width * height && target.size >= width * height)
        require(width > 0 && height > 0 && radius >= 0 && eps > 0f)
        val meanI = boxMean(guide, width, height, radius)
        val meanP = boxMean(target, width, height, radius)
        val corrI = FloatArray(width * height)
        val corrIP = FloatArray(width * height)
        for (index in 0 until width * height) {
            corrI[index] = guide[index] * guide[index]
            corrIP[index] = guide[index] * target[index]
        }
        val meanCorrI = boxMean(corrI, width, height, radius)
        val meanCorrIP = boxMean(corrIP, width, height, radius)
        val a = FloatArray(width * height)
        val b = FloatArray(width * height)
        for (index in 0 until width * height) {
            val variance = meanCorrI[index] - meanI[index] * meanI[index]
            a[index] = (meanCorrIP[index] - meanI[index] * meanP[index]) / (variance + eps)
            b[index] = meanP[index] - a[index] * meanI[index]
        }
        val meanA = boxMean(a, width, height, radius)
        val meanB = boxMean(b, width, height, radius)
        return FloatArray(width * height) { index -> meanA[index] * guide[index] + meanB[index] }
    }

    /** Separable moving-window mean, clipped at the image edges. */
    fun boxMean(source: FloatArray, width: Int, height: Int, radius: Int): FloatArray {
        require(source.size >= width * height)
        val window = radius.coerceAtLeast(0)
        val horizontal = FloatArray(width * height)
        for (y in 0 until height) {
            var sum = 0f
            var left = 0
            var right = -1
            val row = y * width
            for (x in 0 until width) {
                while (right < x + window && right + 1 < width) {
                    right++
                    sum += source[row + right]
                }
                while (left < x - window) {
                    sum -= source[row + left]
                    left++
                }
                val count = (right - left + 1).coerceAtLeast(1)
                horizontal[row + x] = sum / count
            }
        }
        val result = FloatArray(width * height)
        for (x in 0 until width) {
            var sum = 0f
            var top = 0
            var bottom = -1
            for (y in 0 until height) {
                while (bottom < y + window && bottom + 1 < height) {
                    bottom++
                    sum += horizontal[bottom * width + x]
                }
                while (top < y - window) {
                    sum -= horizontal[top * width + x]
                    top++
                }
                val count = (bottom - top + 1).coerceAtLeast(1)
                result[y * width + x] = sum / count
            }
        }
        return result
    }

    /** Averages each 2 x 2 block; odd edges keep the last full block only when at least one pixel remains. */
    fun downsample2(pixels: IntArray, width: Int, height: Int): HalfImage {
        require(pixels.size >= width * height)
        val halfWidth = max(1, width / 2)
        val halfHeight = max(1, height / 2)
        val output = IntArray(halfWidth * halfHeight)
        for (y in 0 until halfHeight) for (x in 0 until halfWidth) {
            val x0 = min(width - 1, x * 2)
            val x1 = min(width - 1, x * 2 + 1)
            val y0 = min(height - 1, y * 2)
            val y1 = min(height - 1, y * 2 + 1)
            val topLeft = pixels[y0 * width + x0]
            val topRight = pixels[y0 * width + x1]
            val bottomLeft = pixels[y1 * width + x0]
            val bottomRight = pixels[y1 * width + x1]
            val red = ((topLeft shr 16 and 0xFF) + (topRight shr 16 and 0xFF) + (bottomLeft shr 16 and 0xFF) + (bottomRight shr 16 and 0xFF)) / 4
            val green = ((topLeft shr 8 and 0xFF) + (topRight shr 8 and 0xFF) + (bottomLeft shr 8 and 0xFF) + (bottomRight shr 8 and 0xFF)) / 4
            val blue = ((topLeft and 0xFF) + (topRight and 0xFF) + (bottomLeft and 0xFF) + (bottomRight and 0xFF)) / 4
            output[y * halfWidth + x] = (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
        }
        return HalfImage(output, halfWidth, halfHeight)
    }

    /** Bilinear sample with edge clamping; [x] and [y] are in source pixel coordinates. */
    fun sample(values: FloatArray, width: Int, height: Int, x: Float, y: Float): Float {
        if (width <= 0 || height <= 0) return 0f
        val clampedX = x.coerceIn(0f, (width - 1).toFloat())
        val clampedY = y.coerceIn(0f, (height - 1).toFloat())
        val x0 = floor(clampedX).toInt()
        val y0 = floor(clampedY).toInt()
        val x1 = min(width - 1, x0 + 1)
        val y1 = min(height - 1, y0 + 1)
        val fx = clampedX - x0
        val fy = clampedY - y0
        val top = values[y0 * width + x0] * (1f - fx) + values[y0 * width + x1] * fx
        val bottom = values[y1 * width + x0] * (1f - fx) + values[y1 * width + x1] * fx
        return top * (1f - fy) + bottom * fy
    }

    /** Maps a full-resolution coordinate to the half-resolution Sampling grid. */
    fun halfCoordinate(value: Int, fullSize: Int, halfSize: Int): Float = (value + 0.5f) * halfSize / fullSize - 0.5f
}
