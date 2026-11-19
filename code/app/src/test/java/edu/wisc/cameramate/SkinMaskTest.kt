/* Generated with the assistance of DeepSeek */
package edu.wisc.cameramate

import edu.wisc.cameramate.domain.model.NormalizedBox
import edu.wisc.cameramate.image.SkinMask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SkinMaskTest {
    @Test
    fun lightAndDeepSkinTonesAreInRange() {
        assertTrue(SkinMask.probability(224, 172, 140) > 0.5f)
        assertTrue(SkinMask.probability(177, 124, 92) > 0.3f)
        assertTrue(SkinMask.probability(92, 62, 45) > 0.2f)
        assertTrue(SkinMask.probability(40, 130, 60) < 0.15f)
        assertTrue(SkinMask.probability(35, 60, 160) < 0.15f)
        assertTrue(SkinMask.probability(128, 128, 128) < 0.2f)
    }

    @Test
    fun faceEllipseIsSoftAndContained() {
        val box = NormalizedBox(0.3, 0.2, 0.7, 0.8)
        val mask = SkinMask.faceMask(100, 100, listOf(box))
        assertEquals(1f, mask[50 * 100 + 50], 0.02f)
        assertEquals(0f, mask[0], 0.01f)
        assertTrue(mask[50 * 100 + 29] < 0.5f)
        val dx = (0.5 - box.centerX) / (box.width * 0.475)
        val dy = (0.5 - box.centerY) / (box.height * 0.575)
        assertTrue(dx * dx + dy * dy <= 1.0)
    }

    @Test
    fun noFaceFallsBackToASoftCentre() {
        val mask = SkinMask.faceMask(100, 100, emptyList())
        assertEquals(1f, mask[50 * 100 + 50], 0.02f)
        assertTrue(mask[0] < mask[50 * 100 + 50])
    }

    @Test
    fun eyesAndMouthAreExcludedFromTheSmoothingWeight() {
        val size = 100 * 100
        val skin = FloatArray(size) { 1f }
        val face = FloatArray(size) { 1f }
        val eyes = FloatArray(size) { 0f }
        val mouth = FloatArray(size) { 0f }
        val plain = SkinMask.blend(skin, face, eyes, mouth, 0.55f)
        eyes[50 * 100 + 50] = 1f
        val withEye = SkinMask.blend(skin, face, eyes, mouth, 0.55f)
        assertTrue(withEye[50 * 100 + 50] < plain[50 * 100 + 50])
    }

    @Test
    fun strengthScalesTheWeight() {
        val size = 100 * 100
        val skin = FloatArray(size) { 1f }
        val face = FloatArray(size) { 1f }
        val none = SkinMask.blend(skin, face, FloatArray(size), FloatArray(size), 0f)
        val half = SkinMask.blend(skin, face, FloatArray(size), FloatArray(size), 0.5f)
        assertEquals(0f, none[0], 0.0001f)
        assertEquals(0.5f, half[0], 0.0001f)
    }
}
