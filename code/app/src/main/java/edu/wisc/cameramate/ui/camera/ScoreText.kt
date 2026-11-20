/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.ui.camera

import android.content.Context
import edu.wisc.cameramate.R
import edu.wisc.cameramate.domain.logic.ShotScoring
import edu.wisc.cameramate.domain.model.CameraAdjustments
import edu.wisc.cameramate.domain.model.CameraSuggestion
import edu.wisc.cameramate.domain.model.LightingIssue
import edu.wisc.cameramate.domain.model.MoveHint
import edu.wisc.cameramate.domain.model.ScoreDimension
import edu.wisc.cameramate.domain.model.ShotScore
import edu.wisc.cameramate.domain.model.UnsupportedControl
import java.util.Locale

/** Plain-language wording for a [ShotScore]; keeps user-facing text in resources. */
object ScoreText {
    fun dimension(context: Context, dimension: ScoreDimension): String = context.getString(
        when (dimension) {
            ScoreDimension.LIGHTING -> R.string.score_lighting
            ScoreDimension.COMPOSITION -> R.string.score_composition
            ScoreDimension.FRAMING -> R.string.score_framing
            ScoreDimension.SHARPNESS -> R.string.score_sharpness
        }
    )

    fun band(context: Context, overall: Double): String = context.getString(
        when (ShotScoring.band(overall)) {
            ShotScoring.Band.MAJOR_ISSUE -> R.string.score_major_issue
            ShotScoring.Band.NEEDS_IMPROVEMENT -> R.string.score_needs_improvement
            ShotScoring.Band.GOOD -> R.string.score_good
            ShotScoring.Band.STRONG -> R.string.score_strong
        }
    )

    /** The single prioritized action for the lowest dimension (AC-05). */
    fun advice(context: Context, score: ShotScore): String {
        val text = when (score.priority) {
            ScoreDimension.LIGHTING -> context.getString(
                when (score.lightingIssue) {
                    LightingIssue.TOO_DARK -> R.string.advice_light_dark
                    LightingIssue.TOO_BRIGHT -> R.string.advice_light_bright
                    LightingIssue.BLOWN_HIGHLIGHTS -> R.string.advice_light_highlights
                    LightingIssue.FLAT -> R.string.advice_light_flat
                    LightingIssue.NONE -> R.string.advice_light_ok
                }
            )
            // No better nearby view: the model cannot point anywhere, so give general composition advice.
            ScoreDimension.COMPOSITION, ScoreDimension.FRAMING -> when {
                score.targetBox == null -> context.getString(R.string.advice_composition_hold)
                score.moves.isEmpty() -> context.getString(R.string.advice_fill_frame)
                else -> moves(context, score.moves) + "."
            }
            ScoreDimension.SHARPNESS -> context.getString(R.string.advice_sharpness)
        }
        return if (fixHelps(score)) context.getString(R.string.advice_with_fix, text) else text
    }

    /** Mention Fix it only when the fix addresses the Start here dimension (exposure for lighting, zoom otherwise). */
    private fun fixHelps(score: ShotScore): Boolean {
        val camera = score.camera ?: return false
        return when (score.priority) {
            ScoreDimension.LIGHTING -> camera.exposureEv != null
            ScoreDimension.SHARPNESS -> false
            else -> camera.zoomRatio != null
        }
    }

    fun startHere(context: Context, score: ShotScore): String = context.getString(
        if (score.forPhoto) R.string.score_next_time else R.string.score_start_here,
        dimension(context, score.priority),
        advice(context, score)
    )

    fun moves(context: Context, moves: List<MoveHint>): String = moves.joinToString(", ") {
        context.getString(
            when (it) {
                MoveHint.AIM_LEFT -> R.string.move_aim_left
                MoveHint.AIM_RIGHT -> R.string.move_aim_right
                MoveHint.TILT_UP -> R.string.move_tilt_up
                MoveHint.TILT_DOWN -> R.string.move_tilt_down
                MoveHint.MOVE_CLOSER -> R.string.move_closer
                MoveHint.HOLD -> R.string.move_hold
            }
        )
    }

    /** "You move" and "Camera can adjust" lines shown in the expanded details (AC-06). */
    fun details(context: Context, score: ShotScore): List<String> = buildList {
        if (score.moves.isNotEmpty()) add(context.getString(R.string.score_you_move, moves(context, score.moves)))
        score.camera?.takeUnless { it.isEmpty }?.let { add(context.getString(R.string.score_camera_adjusts, fix(context, it))) }
        if (score.unsupported.isNotEmpty()) {
            val names = score.unsupported.joinToString(" or ") {
                context.getString(if (it == UnsupportedControl.ZOOM) R.string.control_zoom else R.string.control_exposure)
            }
            add(context.getString(R.string.score_camera_cannot, names))
        }
        add(context.getString(R.string.score_disclosure))
    }

    fun fix(context: Context, suggestion: CameraSuggestion): String = listOfNotNull(
        suggestion.zoomRatio?.let { String.format(Locale.US, context.getString(R.string.fix_zoom), it) },
        suggestion.exposureEv?.let { String.format(Locale.US, context.getString(R.string.fix_exposure), it) }
    ).joinToString(" · ")

    fun fixAction(context: Context, suggestion: CameraSuggestion): String = context.getString(R.string.fix_action, fix(context, suggestion))

    fun undoAction(context: Context, before: CameraAdjustments): String =
        String.format(Locale.US, context.getString(R.string.fix_undo_action), before.zoomRatio, before.exposureEv)
}
