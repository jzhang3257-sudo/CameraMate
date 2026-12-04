/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.domain.logic

import edu.wisc.cameramate.domain.model.LightingIssue
import edu.wisc.cameramate.domain.model.NormalizedBox
import edu.wisc.cameramate.domain.model.ScoreDimension
import edu.wisc.cameramate.domain.model.ShotScore
import kotlin.math.abs

/** Where the user is in "Score → adjust → Score again" (T-27). */
enum class LoopVerdict {
    /** There is advice to follow. */
    KEEP_GOING,

    /** Nothing left to fix and the score is Good or better: take the shot. */
    READY,

    /** Nothing nearby would score higher, but the score is still low: another angle or subject is needed. */
    NOTHING_NEARBY,

    /** Several Score again results in a row did not rise: this is about as good as this spot gets. */
    PLATEAU
}

/**
 * Decides when the score loop is done. "Good enough" comes from the model, not a fixed number alone:
 * the shot is ready when the model finds no better view nearby and no scene or lighting problem is left.
 */
object ScoreLoop {
    const val GOOD = 7.0
    const val MIN_GAIN = 0.3
    const val PLATEAU_ROUNDS = 2

    /** A score more than this long after the previous one starts a new round (the user has probably moved on). */
    const val ROUND_TIMEOUT_MS = 60_000L

    /**
     * True when the score still has a concrete action: a better view, a scene problem, a camera change, or a
     * lighting problem that actually costs points. Tips (tilt, small subject) never hold back "take the shot".
     */
    fun hasFix(score: ShotScore): Boolean = score.targetBox != null ||
        score.issues.any { !it.kind.tipOnly } ||
        score.camera?.isEmpty == false ||
        (score.lightingIssue != LightingIssue.NONE && score.lighting < GOOD) ||
        score.priority == ScoreDimension.SHARPNESS

    /** True when a camera score should start a new round instead of comparing with [lastScoredAtMillis]. */
    fun newRound(lastScoredAtMillis: Long?, nowMillis: Long): Boolean = lastScoredAtMillis == null || nowMillis - lastScoredAtMillis > ROUND_TIMEOUT_MS

    /** Consecutive rounds that rose by less than [MIN_GAIN]; the first score of a round starts at 0. */
    fun stalled(previous: Double?, current: Double, stalledBefore: Int): Int = if (previous != null && current - previous < MIN_GAIN) stalledBefore + 1 else 0

    fun verdict(score: ShotScore, stalledRounds: Int): LoopVerdict = when {
        !hasFix(score) && score.overall >= GOOD -> LoopVerdict.READY
        !hasFix(score) -> LoopVerdict.NOTHING_NEARBY
        stalledRounds >= PLATEAU_ROUNDS -> LoopVerdict.PLATEAU
        else -> LoopVerdict.KEEP_GOING
    }
}

/**
 * Keeps the Better frame box on the same part of the scene while the user turns the phone, so "turn until the
 * box is centred" can be followed. Angles are small, so a turn moves the image by angle / field of view.
 */
object TargetTracking {
    private const val CENTRED = 0.04

    /**
     * Image shift, as a fraction of the frame, for a turn of the phone held upright.
     * @param yawDeg turn to the left (positive) or right; the scene, and the box, move right when aiming left.
     * @param pitchDeg tilt up (positive) or down; the scene moves down when tilting up.
     */
    fun shift(yawDeg: Double, pitchDeg: Double, horizontalFovDeg: Double, verticalFovDeg: Double): Pair<Double, Double> =
        yawDeg / horizontalFovDeg to pitchDeg / verticalFovDeg

    fun moved(box: NormalizedBox, dx: Double, dy: Double) = NormalizedBox(box.left + dx, box.top + dy, box.right + dx, box.bottom + dy)

    fun centred(box: NormalizedBox): Boolean = abs(box.centerX - 0.5) <= CENTRED && abs(box.centerY - 0.5) <= CENTRED
}

/* Generated with the assistance of Anthropic Claude */
/** Which way to turn the phone so the Better frame box reaches the centre (T-34 guide arrow). */
data class GuideHint(val left: Boolean, val right: Boolean, val up: Boolean, val down: Boolean) {
    val none: Boolean get() = !left && !right && !up && !down
}

/** Guide arrow and auto-align timing for the Better frame box (T-34). */
object TargetGuide {
    private const val CENTRED = 0.04

    /** The box is left of centre: turn left so it slides in; above centre: tilt up. */
    fun hint(box: NormalizedBox): GuideHint = GuideHint(
        left = box.centerX < 0.5 - CENTRED,
        right = box.centerX > 0.5 + CENTRED,
        up = box.centerY < 0.5 - CENTRED,
        down = box.centerY > 0.5 + CENTRED
    )
}

/**
 * Fires once when the box has stayed centred for [holdMs], so a turn that only sweeps past the centre does not
 * trigger a zoom and a new score while the phone is still moving. A box that starts centred never fires: the user
 * did not turn toward it, so nothing happens without their tap.
 */
class CentredHold(private val holdMs: Long = 400) {
    private var armed = false
    private var since: Long? = null

    /** Call when a new box appears. */
    fun reset(startsCentred: Boolean) {
        armed = !startsCentred
        since = null
    }

    /** Call on every movement update; returns true exactly once, when the hold completes. */
    fun update(centred: Boolean, nowMs: Long): Boolean {
        if (!armed) return false
        if (!centred) {
            since = null
            return false
        }
        val start = since ?: nowMs.also { since = it }
        if (nowMs - start < holdMs) return false
        armed = false
        return true
    }
}
