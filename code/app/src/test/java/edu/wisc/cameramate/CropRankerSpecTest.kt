/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate

import edu.wisc.cameramate.data.ml.CropRankerSpec
import java.io.File
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CropRankerSpecTest {
    @Test
    fun shippedModelAssetExists() {
        // Gradle runs unit tests from the app module directory.
        val asset = File("src/main/assets", CropRankerSpec.CURRENT.asset)
        assertTrue("Missing model asset ${asset.path}", asset.isFile && asset.length() > 0)
    }

    @Test
    fun malformedSpecIsRejected() {
        val base = CropRankerSpec.FRAMESENSE_BASELINE
        assertThrows(IllegalArgumentException::class.java) { base.copy(inputSize = 0) }
        assertThrows(IllegalArgumentException::class.java) { base.copy(mean = listOf(0.5f)) }
        assertThrows(IllegalArgumentException::class.java) { base.copy(std = listOf(0.2f, 0.2f, 0f)) }
    }
}
