package edu.wisc.cameramate.camera

import org.junit.Assert.assertEquals
import org.junit.Test

class CaptureOrientationTest {
    @Test
    fun selfiesReflectTheUprightImageAcrossItsVerticalAxis() {
        // Corner order after decoding a JPEG whose sensor pixels are arranged AB / CD.
        val exifCorners = listOf("", "ABCD", "BADC", "DCBA", "CDAB", "ACBD", "CADB", "DBCA", "BDAC")
        for ((rotation, upright) in listOf(0 to "ABCD", 90 to "CADB", 180 to "DCBA", 270 to "BDAC")) {
            assertEquals(upright, exifCorners[captureExifOrientation(rotation, false)])
            val mirrored = upright.chunked(2).joinToString("") { it.reversed() }
            assertEquals(mirrored, exifCorners[captureExifOrientation(rotation, true)])
        }
    }
}
