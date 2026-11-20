/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate.domain.logic

/** Largest whole-pixel 4:3 photograph that fits the available bounds. */
internal object PhotoAspect {
    fun fit(width: Int, height: Int, landscape: Boolean): Pair<Int, Int> {
        val x = if (landscape) 4 else 3
        val y = if (landscape) 3 else 4
        val unit = minOf(width / x, height / y).coerceAtLeast(0)
        return unit * x to unit * y
    }
}
