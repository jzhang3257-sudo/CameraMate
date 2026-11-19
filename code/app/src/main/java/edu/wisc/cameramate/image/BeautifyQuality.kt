/* Generated with the assistance of DeepSeek */
package edu.wisc.cameramate.image

import kotlin.math.abs

/**
 * Pixel-domain gate for the beauty pass. It proves the result actually changed the skin, did not
 * become a global filter, did not add clipping, and kept local contrast. Thresholds are
 * provisional pending representative phone-photo calibration.
 */
object BeautifyQuality {
    const val MIN_SKIN_DIFFERENCE = 2.0
    const val MIN_SKIN_OVER_BACKGROUND = 1.0
    const val MAX_BACKGROUND_DIFFERENCE = 2.8
    const val MAX_ADDED_CLIPPING = 0.02
    const val MIN_VARIANCE_RETENTION = 0.55

    data class Metrics(
        val skinDifference: Double,
        val backgroundDifference: Double,
        val addedHighlights: Double,
        val addedShadows: Double,
        val varianceRetention: Double,
        val skinPixels: Int,
        val backgroundPixels: Int
    ) {
        val hasSkinSample: Boolean get() = skinPixels >= 16
        val hasBackgroundSample: Boolean get() = backgroundPixels >= 100

        fun passes(): Boolean {
            if (!hasSkinSample) return true
            val visible = skinDifference >= MIN_SKIN_DIFFERENCE
            val targeted = !hasBackgroundSample || skinDifference - backgroundDifference >= MIN_SKIN_OVER_BACKGROUND
            val backgroundClean = !hasBackgroundSample || backgroundDifference <= MAX_BACKGROUND_DIFFERENCE
            val extremesClean = addedHighlights <= MAX_ADDED_CLIPPING && addedShadows <= MAX_ADDED_CLIPPING
            return visible && targeted && backgroundClean && extremesClean && varianceRetention >= MIN_VARIANCE_RETENTION
        }
    }

    @Suppress("CyclomaticComplexMethod")
    fun measure(original: IntArray, result: IntArray, skin: FloatArray, face: FloatArray? = null, checkBackground: Boolean = true): Metrics {
        require(original.isNotEmpty() && original.size == result.size && original.size == skin.size)
        face?.let { require(it.size == original.size) }
        var skinDifference = 0.0
        var skinCount = 0
        var backgroundDifference = 0.0
        var backgroundCount = 0
        var originalVariance = 0.0
        var resultVariance = 0.0
        var originalMean = 0.0
        var resultMean = 0.0
        for (index in original.indices) {
            val faceWeight = face?.get(index) ?: 1f
            val skinRegion = skin[index] >= 0.5f && faceWeight >= 0.5f
            val background = skin[index] <= 0.1f && faceWeight <= 0.1f
            val difference = channelDifference(original[index], result[index])
            if (skinRegion) {
                skinDifference += difference
                skinCount++
                val before = luminance(original[index])
                val after = luminance(result[index])
                originalMean += before
                resultMean += after
                originalVariance += before * before
                resultVariance += after * after
            }
            if (checkBackground && background) {
                backgroundDifference += difference
                backgroundCount++
            }
        }
        val skinPixels = skinCount
        val backgroundPixels = backgroundCount
        val meanSkin = if (skinPixels == 0) 0.0 else skinDifference / skinPixels
        val meanBackground = if (backgroundPixels == 0) 0.0 else backgroundDifference / backgroundPixels
        val beforeMean = if (skinPixels == 0) 0.0 else originalMean / skinPixels
        val afterMean = if (skinPixels == 0) 0.0 else resultMean / skinPixels
        val beforeVariance = if (skinPixels == 0) 0.0 else (originalVariance / skinPixels - beforeMean * beforeMean).coerceAtLeast(0.0)
        val afterVariance = if (skinPixels == 0) 0.0 else (resultVariance / skinPixels - afterMean * afterMean).coerceAtLeast(0.0)
        val retention = if (beforeVariance <= 1e-9) 1.0 else (afterVariance / beforeVariance).coerceIn(0.0, 1.0)
        return Metrics(
            skinDifference = meanSkin,
            backgroundDifference = meanBackground,
            addedHighlights = addedClipping(original, result, high = true),
            addedShadows = addedClipping(original, result, high = false),
            varianceRetention = retention,
            skinPixels = skinPixels,
            backgroundPixels = backgroundPixels
        )
    }

    fun validate(original: IntArray, result: IntArray, skin: FloatArray, face: FloatArray? = null): Metrics {
        val metrics = measure(original, result, skin, face)
        require(metrics.passes()) { "Beauty result did not pass the pixel quality gate: $metrics" }
        return metrics
    }

    private fun addedClipping(original: IntArray, result: IntArray, high: Boolean): Double {
        var added = 0
        for (index in original.indices) {
            if (!clipped(result[index], high)) continue
            if (!clipped(original[index], high)) added++
        }
        return added.toDouble() / original.size
    }

    private fun clipped(pixel: Int, high: Boolean): Boolean = listOf(0, 8, 16).any { shift ->
        val channel = (pixel shr shift) and 0xFF
        if (high) channel >= 254 else channel <= 1
    }

    private fun channelDifference(first: Int, second: Int): Double {
        var total = 0
        for (shift in listOf(0, 8, 16)) total += abs(((first shr shift) and 0xFF) - ((second shr shift) and 0xFF))
        return total / 3.0
    }

    private fun luminance(pixel: Int): Double = 0.299 * ((pixel shr 16) and 0xFF) + 0.587 * ((pixel shr 8) and 0xFF) + 0.114 * (pixel and 0xFF)
}
