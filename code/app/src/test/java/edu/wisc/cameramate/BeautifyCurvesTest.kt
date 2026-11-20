/* Generated with the assistance of DeepSeek */
package edu.wisc.cameramate

import edu.wisc.cameramate.image.BeautifyCurves
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BeautifyCurvesTest {
    @Test
    fun endpointsAreProtected() {
        val luts = BeautifyCurves.build(1f)
        for (lut in listOf(luts.red, luts.green, luts.blue)) {
            assertEquals(0, lut.first())
            assertEquals(255, lut.last())
        }
    }

    @Test
    fun everyChannelIsMonotonic() {
        for (strength in listOf(0f, 0.35f, 0.55f, 0.75f, 1f)) {
            val luts = BeautifyCurves.build(strength)
            for (lut in listOf(luts.red, luts.green, luts.blue)) {
                for (index in 1 until lut.size) assertTrue("Non-monotonic at $index", lut[index] >= lut[index - 1])
            }
        }
    }

    @Test
    fun zeroStrengthIsTheIdentity() {
        val luts = BeautifyCurves.build(0f)
        for (index in 0..255) {
            assertEquals(index, luts.red[index])
            assertEquals(index, luts.green[index])
            assertEquals(index, luts.blue[index])
        }
    }

    @Test
    fun warmthRaisesRedAndLowersBlue() {
        val luts = BeautifyCurves.build(0.75f)
        assertTrue(luts.red[128] > luts.green[128])
        assertTrue(luts.blue[128] < luts.green[128])
    }

    @Test
    fun lookupsClampOutOfRangeInputs() {
        val luts = BeautifyCurves.build(0.55f)
        assertEquals(luts.red[0], luts.redAt(-1f))
        assertEquals(luts.red[255], luts.redAt(2f))
    }
}
