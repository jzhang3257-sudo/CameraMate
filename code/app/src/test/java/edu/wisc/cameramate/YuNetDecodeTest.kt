/* Generated with the assistance of DeepSeek */
package edu.wisc.cameramate

import edu.wisc.cameramate.data.ml.YuNet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class YuNetDecodeTest {
    @Test
    fun decodesOnePriorAtTheExpectedCenter() {
        val faces = YuNet.decode(
            stride = 8,
            cols = 1,
            rows = 1,
            cls = floatArrayOf(0.81f),
            obj = floatArrayOf(1f),
            bbox = floatArrayOf(0.5f, 0.5f, 0f, 0f),
            kps = FloatArray(10) { if (it % 2 == 0) 0.25f else 0.75f },
            scoreThreshold = 0.6f
        )
        val face = faces.single()
        assertEquals(0.9f, face.score, 0.0001f)
        assertEquals(0f, face.left, 0.0001f)
        assertEquals(0f, face.top, 0.0001f)
        assertEquals(8f, face.width, 0.0001f)
        assertEquals(8f, face.height, 0.0001f)
        assertEquals(2f, face.landmarks[0], 0.0001f)
        assertEquals(6f, face.landmarks[1], 0.0001f)
    }

    @Test
    fun lowScoreIsDropped() {
        val faces = YuNet.decode(
            stride = 8,
            cols = 1,
            rows = 1,
            cls = floatArrayOf(0.2f),
            obj = floatArrayOf(0.2f),
            bbox = floatArrayOf(0.5f, 0.5f, 0f, 0f),
            kps = FloatArray(10),
            scoreThreshold = 0.6f
        )
        assertTrue(faces.isEmpty())
    }

    @Test
    fun nmsKeepsTheBestOverlappingFaceAndTheSeparateOne() {
        val first = YuNet.RawFace(0.9f, 0f, 0f, 100f, 100f, FloatArray(10))
        val second = YuNet.RawFace(0.8f, 10f, 10f, 100f, 100f, FloatArray(10))
        val third = YuNet.RawFace(0.7f, 300f, 300f, 50f, 50f, FloatArray(10))
        val kept = YuNet.nms(listOf(first, second, third), 0.3f, 8)
        assertEquals(listOf(first, third), kept)
    }

    @Test
    fun normalizationIgnoresLetterboxPadding() {
        val raw = YuNet.RawFace(0.9f, 0f, 0f, 320f, 320f, FloatArray(10) { 160f })
        val faces = YuNet.normalize(listOf(raw), imageWidth = 100, imageHeight = 50, scale = 6.4f, inputSize = 640)
        val face = faces.single()
        assertEquals(0.0, face.box.left, 0.0001)
        assertEquals(0.0, face.box.top, 0.0001)
        assertEquals(0.5, face.box.width, 0.0001)
        assertEquals(1.0, face.box.height, 0.0001)
        assertEquals(0.25, face.landmarks[0].x, 0.0001)
        assertEquals(0.5, face.landmarks[0].y, 0.0001)
    }

    @Test
    fun outputSmallerThanTheGridIsRejected() {
        assertTrue(
            runCatching {
                YuNet.decode(8, 2, 2, floatArrayOf(1f), floatArrayOf(1f), FloatArray(4), FloatArray(10), 0.6f)
            }.isFailure
        )
    }
}
