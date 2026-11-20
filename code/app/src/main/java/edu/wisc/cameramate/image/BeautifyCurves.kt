/* Generated with the assistance of DeepSeek */
package edu.wisc.cameramate.image

import kotlin.math.exp
import kotlin.math.roundToInt

/**
 * 256-entry tone curves used only inside the skin mask. A small shadow lift, a compressed
 * highlight roll-off, a gentle midtone lift and a little warmth; endpoints stay at 0 and 255.
 */
object BeautifyCurves {
    data class Luts(val red: IntArray, val green: IntArray, val blue: IntArray) {
        init {
            require(red.size == 256 && green.size == 256 && blue.size == 256) { "A tone LUT must have 256 entries." }
        }

        fun redAt(value: Float): Int = red[(value.coerceIn(0f, 1f) * 255f).roundToInt()]
        fun greenAt(value: Float): Int = green[(value.coerceIn(0f, 1f) * 255f).roundToInt()]
        fun blueAt(value: Float): Int = blue[(value.coerceIn(0f, 1f) * 255f).roundToInt()]
    }

    fun build(strength: Float): Luts {
        val amount = strength.coerceIn(0f, 1f)
        val red = IntArray(256)
        val green = IntArray(256)
        val blue = IntArray(256)
        for (index in 0..255) {
            val x = index / 255f
            val shadow = 8f * (1f - smoothstep(0f, 0.15f, x))
            val highlight = -8f * smoothstep(0.9f, 1f, x)
            val midtone = 16f * exp(-((x - 0.54f) * (x - 0.54f)) / (2f * 0.24f * 0.24f))
            val base = index + (shadow + highlight + midtone) * amount
            red[index] = if (index == 0) 0 else if (index == 255) 255 else (base + 4f * amount).roundToInt().coerceIn(0, 255)
            green[index] = if (index == 0) 0 else if (index == 255) 255 else base.roundToInt().coerceIn(0, 255)
            blue[index] = if (index == 0) 0 else if (index == 255) 255 else (base - 2f * amount).roundToInt().coerceIn(0, 255)
        }
        return Luts(red, green, blue)
    }

    private fun smoothstep(edge0: Float, edge1: Float, value: Float): Float {
        if (edge1 <= edge0) return if (value >= edge1) 1f else 0f
        val t = ((value - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}
