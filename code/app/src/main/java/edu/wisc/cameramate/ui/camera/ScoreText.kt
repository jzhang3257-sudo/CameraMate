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

    /* Generated with the assistance of Anthropic Claude */
    /**
     * The single prioritized action for the lowest dimension (AC-05). A scene problem (T-27) comes first, then the
     * Better frame box; see [AdviceText] for how the box and the advice are kept consistent.
     */
    fun advice(context: Context, score: ShotScore): String {
        val issue = AdviceText.primaryIssue(score)
        val text = when {
            score.priority == ScoreDimension.SHARPNESS -> context.getString(R.string.advice_sharpness)
            issue != null -> AdviceText.issueAdvice(context, issue)
            score.priority == ScoreDimension.LIGHTING -> context.getString(
                when (score.lightingIssue) {
                    LightingIssue.TOO_DARK -> R.string.advice_light_dark
                    LightingIssue.TOO_BRIGHT -> R.string.advice_light_bright
                    LightingIssue.BLOWN_HIGHLIGHTS -> R.string.advice_light_highlights
                    LightingIssue.FLAT -> R.string.advice_light_flat
                    LightingIssue.NONE -> R.string.advice_light_ok
                }
            )
            score.targetBox != null -> return AdviceText.boxAdvice(context, score)
            // No better nearby view: the model cannot point anywhere, so give general composition advice.
            else -> context.getString(R.string.advice_composition_hold)
        }
        return if (fixHelps(score)) context.getString(R.string.advice_with_fix, text) else text
    }

    /* Generated with the assistance of Anthropic Claude */
    /** Start here (or Next time for a photo) followed by any "Also: …" tips, one per line. */
    fun startHereWithTips(context: Context, score: ShotScore): String = (listOf(startHere(context, score)) + AdviceText.tips(context, score)).joinToString("\n")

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
                MoveHint.STEP_BACK -> R.string.move_step_back
                MoveHint.HOLD -> R.string.move_hold
            }
        )
    }

    fun fix(context: Context, suggestion: CameraSuggestion): String = listOfNotNull(
        suggestion.zoomRatio?.let { String.format(Locale.US, context.getString(R.string.fix_zoom), it) },
        suggestion.exposureEv?.let { String.format(Locale.US, context.getString(R.string.fix_exposure), it) }
    ).joinToString(" · ")

    fun fixAction(context: Context, suggestion: CameraSuggestion): String = context.getString(R.string.fix_action, fix(context, suggestion))

    fun undoAction(context: Context, before: CameraAdjustments): String =
        String.format(Locale.US, context.getString(R.string.fix_undo_action), before.zoomRatio, before.exposureEv)
}
