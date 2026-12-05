/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.domain.logic

import edu.wisc.cameramate.domain.model.NormalizedBox
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.pow

/**
 * Geometry of the composition guide (T-35): a fixed cross in the middle of the viewfinder, a ring on the centre of
 * the Better frame box that moves with the scene, arrows from the cross towards the ring, and the zoom-in once
 * they meet. Pure maths in view pixels so it can be tested; drawing lives in the viewfinder overlay.
 */
object ComposeGuide {
    /** One aiming step: where to draw the ring, which way to move, and where the arrows go. */
    data class Aim(
        val ringX: Double,
        val ringY: Double,
        /** True when the box centre is off screen and the ring waits at the edge, pointing the way. */
        val offScreen: Boolean,
        /** Direction from the cross to the ring in radians, 0 to the right and π/2 down. */
        val angle: Double,
        val distance: Double,
        val chevrons: List<Pair<Double, Double>>
    )

    /**
     * Places the ring on [box]'s centre in a [width]×[height] view, keeping it [margin] pixels inside the edges,
     * and spaces arrows every [spacing] pixels between the cross and the ring, leaving [gap] pixels clear at each end.
     */
    @Suppress("LongParameterList")
    fun aim(box: NormalizedBox, width: Double, height: Double, margin: Double, spacing: Double, gap: Double): Aim {
        val cx = width / 2
        val cy = height / 2
        val bx = box.centerX * width
        val by = box.centerY * height
        val ringX = bx.coerceIn(margin, (width - margin).coerceAtLeast(margin))
        val ringY = by.coerceIn(margin, (height - margin).coerceAtLeast(margin))
        val dx = ringX - cx
        val dy = ringY - cy
        val distance = hypot(dx, dy)
        val chevrons = if (spacing <= 0 || distance <= 2 * gap) {
            emptyList()
        } else {
            val count = ((distance - 2 * gap) / spacing).toInt() + 1
            List(count) { i ->
                val along = (gap + i * spacing) / distance
                cx + dx * along to cy + dy * along
            }
        }
        return Aim(ringX, ringY, ringX != bx || ringY != by, atan2(dy, dx), distance, chevrons)
    }

    /** The cross is on the ring: the same tolerance as "the box is centred" in [TargetTracking]. */
    fun aligned(box: NormalizedBox): Boolean = TargetTracking.centred(box)

    /**
     * The phone has wandered well off the box again after lining it up, so the arrows come back. The gap from
     * [aligned] keeps a shaky hand from flickering between the two.
     */
    fun drifted(box: NormalizedBox): Boolean = abs(box.centerX - 0.5) > DRIFT || abs(box.centerY - 0.5) > DRIFT

    private const val DRIFT = 0.12

    /** How far the user has come towards the box, for a short tick each time a stage is reached (T-36). */
    enum class Approach { OFF_SCREEN, IN_VIEW, CLOSE }

    /** [Approach] of [box]: its centre outside the view, inside it, or within the [drifted] distance of the cross. */
    fun approach(box: NormalizedBox): Approach = when {
        box.centerX !in 0.0..1.0 || box.centerY !in 0.0..1.0 -> Approach.OFF_SCREEN
        !drifted(box) -> Approach.CLOSE
        else -> Approach.IN_VIEW
    }

    /**
     * Zoom ratios that take the camera from [from] to [to] in [steps] even-looking steps (equal ratios, since
     * zoom is perceived logarithmically); the last value is exactly [to].
     */
    fun zoomSteps(from: Double, to: Double, steps: Int): List<Double> {
        require(from > 0 && to > 0 && steps >= 1) { "Zoom ratios must be positive and steps at least 1." }
        return List(steps) { i -> if (i == steps - 1) to else from * (to / from).pow((i + 1).toDouble() / steps) }
    }

    /** The box growing to fill the view while the camera zooms in: [t] 0 is the box, 1 the whole view. */
    fun expand(box: NormalizedBox, t: Double): NormalizedBox {
        val k = t.coerceIn(0.0, 1.0)
        return NormalizedBox(box.left * (1 - k), box.top * (1 - k), box.right + (1 - box.right) * k, box.bottom + (1 - box.bottom) * k)
    }

    /** A rectangle in view pixels that the guide's pill must not cover, such as the film chip (T-34). */
    data class Area(val left: Double, val top: Double, val right: Double, val bottom: Double)

    /**
     * Top of the pill spanning [left] to [right] and [height] tall: [preferred], or [gap] below [keepClear] when the
     * pill would cover it there.
     */
    @Suppress("LongParameterList")
    fun pillTop(preferred: Double, height: Double, left: Double, right: Double, keepClear: Area?, gap: Double): Double {
        val clear = keepClear ?: return preferred
        val covers = left < clear.right && right > clear.left && preferred < clear.bottom && preferred + height > clear.top
        return if (covers) clear.bottom + gap else preferred
    }
}
