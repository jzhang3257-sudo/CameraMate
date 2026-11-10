/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate

import edu.wisc.cameramate.image.EnhancementQuality
import org.junit.Assert.*
import org.junit.Test

class EnhancementQualityTest {
    private fun gray(value: Int) = IntArray(100) { (255 shl 24) or (value shl 16) or (value shl 8) or value }
    @Test fun neutralOrDuplicateRendersFailRegardlessOfParameters() {
        assertThrows(IllegalArgumentException::class.java) { EnhancementQuality.validate(gray(100), listOf(gray(100), gray(130), gray(90))) }
        assertThrows(IllegalArgumentException::class.java) { EnhancementQuality.validate(gray(100), listOf(gray(120), gray(120), gray(90))) }
    }
    @Test fun distinctRendersPass() { EnhancementQuality.validate(gray(100), listOf(gray(110), gray(130), gray(90))) }
    @Test fun additionalClippingFailsButExistingClippingIsBaseline() {
        assertThrows(IllegalArgumentException::class.java) { EnhancementQuality.validate(gray(230), listOf(gray(240), gray(255), gray(210))) }
        val source = gray(100).also { it.fill(-1, 0, 50) }
        val variants = listOf(110, 130, 90).map { gray(it).also { p -> p.fill(-1, 0, 50) } }
        EnhancementQuality.validate(source, variants)
    }
}
