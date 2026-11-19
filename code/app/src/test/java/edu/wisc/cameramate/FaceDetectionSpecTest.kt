/* Generated with the assistance of DeepSeek */
package edu.wisc.cameramate

import edu.wisc.cameramate.data.ml.FaceDetectionSpec
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceDetectionSpecTest {
    @Test
    fun shippedModelAssetExists() {
        val asset = File("src/main/assets", FaceDetectionSpec.CURRENT.asset)
        assertTrue("Missing model asset ${asset.path}", asset.isFile && asset.length() > 0)
        assertEquals(640, FaceDetectionSpec.CURRENT.inputSize)
    }

    @Test
    fun malformedSpecIsRejected() {
        val base = FaceDetectionSpec.YUNET_2023MAR
        assertThrows(IllegalArgumentException::class.java) { base.copy(inputSize = 0) }
        assertThrows(IllegalArgumentException::class.java) { base.copy(inputSize = 630) }
        assertThrows(IllegalArgumentException::class.java) { base.copy(scoreThreshold = 1.5f) }
        assertThrows(IllegalArgumentException::class.java) { base.copy(asset = "") }
    }
}
