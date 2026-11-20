/* Generated with the assistance of DeepSeek */
package edu.wisc.cameramate

import edu.wisc.cameramate.image.GuidedFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GuidedFilterTest {
    @Test
    fun constantImageIsUnchanged() {
        val width = 32
        val height = 24
        val guide = FloatArray(width * height) { 0.5f }
        val target = FloatArray(width * height) { 0.25f }
        val filtered = GuidedFilter.filter(guide, target, width, height, 4, 0.0001f)
        filtered.forEach { assertEquals(0.25f, it, 0.0005f) }
    }

    @Test
    fun boxMeanKeepsAConstant() {
        val width = 12
        val height = 9
        val source = FloatArray(width * height) { 3f }
        val mean = GuidedFilter.boxMean(source, width, height, 3)
        mean.forEach { assertEquals(3f, it, 0.0001f) }
    }

    @Test
    @Suppress("NestedBlockDepth")
    fun boxMeanMatchesANaiveWindowAverage() {
        val width = 7
        val height = 5
        val radius = 2
        val source = FloatArray(width * height) { (it * 13 % 17) / 17f }
        val mean = GuidedFilter.boxMean(source, width, height, radius)
        for (y in 0 until height) for (x in 0 until width) {
            var sum = 0f
            var count = 0
            for (windowY in (y - radius).coerceAtLeast(0)..(y + radius).coerceAtMost(height - 1)) {
                for (windowX in (x - radius).coerceAtLeast(0)..(x + radius).coerceAtMost(width - 1)) {
                    sum += source[windowY * width + windowX]
                    count++
                }
            }
            assertEquals(sum / count, mean[y * width + x], 0.00001f)
        }
    }

    @Test
    fun downsampleAveragesTwoByTwoBlocks() {
        val pixels = intArrayOf(
            0xFFFF0000.toInt(), 0xFFFF0000.toInt(), 0xFFFFFF00.toInt(), 0xFFFFFF00.toInt(),
            0xFFFF0000.toInt(), 0xFFFF0000.toInt(), 0xFFFFFF00.toInt(), 0xFFFFFF00.toInt(),
            0xFF00FF00.toInt(), 0xFF00FF00.toInt(), 0xFF0000FF.toInt(), 0xFF0000FF.toInt(),
            0xFF00FF00.toInt(), 0xFF00FF00.toInt(), 0xFF0000FF.toInt(), 0xFF0000FF.toInt()
        )
        val half = GuidedFilter.downsample2(pixels, 4, 4)
        assertEquals(2, half.width)
        assertEquals(2, half.height)
        assertEquals(0xFFFF0000.toInt(), half.pixels[0])
        assertEquals(0xFFFFFF00.toInt(), half.pixels[1])
        assertEquals(0xFF00FF00.toInt(), half.pixels[2])
        assertEquals(0xFF0000FF.toInt(), half.pixels[3])
    }

    @Test
    fun bilinearSampleInterpolatesAndClamps() {
        val values = floatArrayOf(0f, 10f, 20f, 30f)
        assertEquals(0f, GuidedFilter.sample(values, 2, 2, -5f, -5f), 0.0001f)
        assertEquals(15f, GuidedFilter.sample(values, 2, 2, 0.5f, 0.5f), 0.0001f)
        assertEquals(30f, GuidedFilter.sample(values, 2, 2, 9f, 9f), 0.0001f)
    }

    @Test
    fun filterKeepsAnEdgeBetterThanABoxMean() {
        val width = 16
        val height = 8
        val guide = FloatArray(width * height) { index -> if (index % width < width / 2) 0.1f else 0.9f }
        val target = guide.copyOf()
        val filtered = GuidedFilter.filter(guide, target, width, height, 3, 0.0001f)
        val left = filtered[4 * width + 3]
        val right = filtered[4 * width + 12]
        assertTrue(left < 0.2f)
        assertTrue(right > 0.8f)
    }
}
