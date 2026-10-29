/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate.domain.logic

import edu.wisc.cameramate.domain.model.FocusPoint

/** Remaps a subject through a centered zoom on a stable, centered preview. */
object CompositionGeometry {
    fun insideFitCenter(point: FocusPoint, imageWidth: Int, imageHeight: Int, viewWidth: Int, viewHeight: Int): Boolean {
        if (listOf(imageWidth, imageHeight, viewWidth, viewHeight).any { it <= 0 }) return false
        val scale = minOf(viewWidth.toDouble() / imageWidth, viewHeight.toDouble() / imageHeight)
        val halfWidth = imageWidth * scale / viewWidth / 2
        val halfHeight = imageHeight * scale / viewHeight / 2
        return point.x in (0.5 - halfWidth)..(0.5 + halfWidth) && point.y in (0.5 - halfHeight)..(0.5 + halfHeight)
    }

    fun remap(point: FocusPoint, oldZoom: Double, newZoom: Double): FocusPoint? {
        if (!listOf(oldZoom, newZoom).all { it.isFinite() && it > 0 }) return null
        val ratio = newZoom / oldZoom
        val x = 0.5 + (point.x - 0.5) * ratio
        val y = 0.5 + (point.y - 0.5) * ratio
        return if (x in 0.0..1.0 && y in 0.0..1.0) FocusPoint(x, y) else null
    }
}
