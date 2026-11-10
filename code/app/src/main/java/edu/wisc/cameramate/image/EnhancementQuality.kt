/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate.image

import kotlin.math.abs

/** Pixel-domain policy, in 8-bit sRGB units. Provisional pending representative phone-photo calibration. */
object EnhancementQuality {
    const val MIN_SOURCE_DIFFERENCE = 1.5
    const val MIN_PAIR_DIFFERENCE = 2.0
    const val MAX_ADDED_HIGHLIGHTS = 0.08
    const val MAX_ADDED_SHADOWS = 0.08

    fun difference(a: IntArray, b: IntArray): Double {
        require(a.isNotEmpty() && a.size == b.size)
        var total = 0.0
        for (i in a.indices) for (shift in listOf(0, 8, 16)) {
            total += abs(((a[i] shr shift) and 255) - ((b[i] shr shift) and 255))
        }
        return total / (a.size * 3.0)
    }
    private fun clipped(pixels: IntArray, high: Boolean): Double = pixels.count { pixel ->
        // Count a pixel if any channel reaches an extreme; compare to the source baseline.
        listOf(0, 8, 16).any { shift ->
            val channel = (pixel shr shift) and 255
            if (high) channel >= 254 else channel <= 1
        }
    }.toDouble() / pixels.size

    fun validate(original: IntArray, variants: List<IntArray>) {
        require(variants.size == 3)
        variants.forEachIndexed { index, image ->
            require(difference(original, image) >= MIN_SOURCE_DIFFERENCE) { "Edit too similar to original" }
            require(clipped(image, true) - clipped(original, true) <= MAX_ADDED_HIGHLIGHTS) { "Additional highlight clipping" }
            require(clipped(image, false) - clipped(original, false) <= MAX_ADDED_SHADOWS) { "Additional shadow clipping" }
            for (previous in 0 until index) {
                require(difference(variants[previous], image) >= MIN_PAIR_DIFFERENCE) { "Styles too similar" }
            }
        }
    }
}
