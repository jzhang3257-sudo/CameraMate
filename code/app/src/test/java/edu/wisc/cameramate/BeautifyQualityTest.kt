/* Generated with the assistance of DeepSeek */
package edu.wisc.cameramate

import edu.wisc.cameramate.image.BeautifyQuality
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BeautifyQualityTest {
    private val skin = IntArray(400) { 0xFFC89678.toInt() }
    private val mask = FloatArray(400) { 1f }
    private val face = FloatArray(400) { 1f }

    private fun brighten(amount: Int, onlySkin: Boolean = true): IntArray = IntArray(400) { index ->
        if (!onlySkin || mask[index] > 0.5f) {
            val pixel = skin[index]
            val red = (((pixel shr 16) and 0xFF) + amount).coerceAtMost(255)
            val green = (((pixel shr 8) and 0xFF) + amount).coerceAtMost(255)
            val blue = ((pixel and 0xFF) + amount).coerceAtMost(255)
            (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
        } else {
            skin[index]
        }
    }

    @Test
    fun visibleSkinChangePasses() {
        val metrics = BeautifyQuality.measure(skin, brighten(8), mask, face)
        assertTrue(metrics.passes())
        assertTrue(metrics.skinDifference >= BeautifyQuality.MIN_SKIN_DIFFERENCE)
    }

    @Test
    fun invisibleChangeFails() {
        val metrics = BeautifyQuality.measure(skin, brighten(0), mask, face)
        assertFalse(metrics.passes())
    }

    @Test
    fun globalFilterFailsBecauseTheBackgroundMoved() {
        val result = IntArray(400) { 0xFFE0E0E0.toInt() }
        val split = FloatArray(400) { if (it < 200) 1f else 0f }
        val metrics = BeautifyQuality.measure(skin, result, split, split)
        assertFalse(metrics.passes())
    }

    @Test
    fun addedClippingFails() {
        val result = IntArray(400) { 0xFFFFFFFF.toInt() }
        val metrics = BeautifyQuality.measure(skin, result, mask, face)
        assertFalse(metrics.passes())
    }

    @Test
    fun emptySkinSampleDoesNotBlockANoFaceResult() {
        val metrics = BeautifyQuality.measure(skin, skin, FloatArray(400), FloatArray(400))
        assertTrue(metrics.passes())
        assertFalse(metrics.hasSkinSample)
    }
}
