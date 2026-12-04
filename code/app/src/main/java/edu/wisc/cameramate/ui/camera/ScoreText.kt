/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.ui.camera

import android.content.Context
import edu.wisc.cameramate.R
import edu.wisc.cameramate.domain.logic.LoopVerdict
import edu.wisc.cameramate.domain.logic.ScoreLoop
import edu.wisc.cameramate.domain.logic.ShotScoring
import edu.wisc.cameramate.domain.model.CameraAdjustments
import edu.wisc.cameramate.domain.model.CameraSuggestion
import edu.wisc.cameramate.domain.model.IssueKind
import edu.wisc.cameramate.domain.model.LightingIssue
import edu.wisc.cameramate.domain.model.MoveHint
import edu.wisc.cameramate.domain.model.ScoreDimension
import edu.wisc.cameramate.domain.model.ShotIssue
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

    /* Generated with the assistance of Anthropic Claude */
    /**
     * The scene problem Start here talks about: the first issue in the priority dimension. A tilt is only named
     * when nothing else explains a low composition score, and never instead of the Better frame box.
     */
    fun primaryIssue(score: ShotScore): ShotIssue? {
        val inDimension = score.issues.filter { it.dimension == score.priority }
        return inDimension.firstOrNull { it.kind != IssueKind.TILTED }
            ?: inDimension.firstOrNull { score.targetBox == null }
    }

    /**
     * The single prioritized action for the lowest dimension (AC-05). Every sentence is built from the same
     * [ShotScore] as the Better frame box and the "You move" line, so the advice and the box cannot disagree.
     */
    fun advice(context: Context, score: ShotScore): String {
        val issue = primaryIssue(score)
        val text = when {
            score.priority == ScoreDimension.SHARPNESS -> context.getString(R.string.advice_sharpness)
            issue != null && (issue.kind != IssueKind.FACE_TOO_SMALL || score.targetBox == null) -> issueAdvice(context, issue)
            score.priority == ScoreDimension.LIGHTING -> context.getString(
                when (score.lightingIssue) {
                    LightingIssue.TOO_DARK -> R.string.advice_light_dark
                    LightingIssue.TOO_BRIGHT -> R.string.advice_light_bright
                    LightingIssue.BLOWN_HIGHLIGHTS -> R.string.advice_light_highlights
                    LightingIssue.FLAT -> R.string.advice_light_flat
                    LightingIssue.NONE -> R.string.advice_light_ok
                }
            )
            score.targetBox != null -> return boxAdvice(context, score)
            // No better nearby view: the model cannot point anywhere, so give general composition advice.
            else -> context.getString(R.string.advice_composition_hold)
        }
        return if (fixHelps(score)) context.getString(R.string.advice_with_fix, text) else text
    }

    /** Advice for one scene problem; also used for the "Also:" tips. */
    fun issueAdvice(context: Context, issue: ShotIssue): String = when (issue.kind) {
        IssueKind.FACE_CUT ->
            if (MoveHint.STEP_BACK in issue.moves) {
                context.getString(R.string.advice_face_cut_back)
            } else {
                context.getString(R.string.advice_face_cut, moves(context, issue.moves))
            }
        IssueKind.FACE_IN_SHADOW -> context.getString(R.string.advice_face_shadow)
        IssueKind.FACE_TOO_SMALL -> context.getString(R.string.advice_face_small)
        IssueKind.TILTED -> String.format(Locale.US, context.getString(R.string.advice_tilted), issue.amount)
    }

    /** Points the user at the Better frame box: turn until it is centred, then zoom or step in until it fills the view. */
    private fun boxAdvice(context: Context, score: ShotScore): String {
        // A saved photo cannot be re-aimed: the box drawn on it shows what the next shot should look like.
        if (score.forPhoto) {
            val steps = score.moves.filter { it != MoveHint.HOLD }
            return if (steps.isEmpty()) {
                context.getString(R.string.advice_box_photo_plain)
            } else {
                context.getString(R.string.advice_box_photo, moves(context, steps))
            }
        }
        val aim = score.moves.filter { it in AIM_MOVES }
        val zoom = score.camera?.zoomRatio
        val closer = MoveHint.MOVE_CLOSER in score.moves
        if (aim.isEmpty()) {
            return when {
                zoom != null -> String.format(Locale.US, context.getString(R.string.advice_box_zoom), zoom)
                closer -> context.getString(R.string.advice_box_closer)
                else -> context.getString(R.string.advice_fill_frame)
            }
        }
        val turn = context.getString(R.string.advice_box_aim, moves(context, aim))
        return when {
            zoom != null -> String.format(Locale.US, context.getString(R.string.advice_box_then_zoom), turn, zoom)
            closer -> context.getString(R.string.advice_box_then_closer, turn)
            else -> "$turn."
        }
    }

    /** Scene problems not used for Start here, shown as short extra tips in the details. */
    fun tips(context: Context, score: ShotScore): List<String> {
        val primary = primaryIssue(score)
        return score.issues.filter { it != primary }.map { context.getString(R.string.score_also, issueAdvice(context, it)) }
    }

    private val AIM_MOVES = setOf(MoveHint.AIM_LEFT, MoveHint.AIM_RIGHT, MoveHint.TILT_UP, MoveHint.TILT_DOWN)

    /** Mention Fix it only when the fix addresses the Start here dimension (exposure for lighting, zoom otherwise). */
    private fun fixHelps(score: ShotScore): Boolean {
        val camera = score.camera ?: return false
        return when (score.priority) {
            ScoreDimension.LIGHTING -> camera.exposureEv != null
            ScoreDimension.SHARPNESS -> false
            else -> camera.zoomRatio != null
        }
    }

    /* Generated with the assistance of Anthropic Claude */
    /** Score change since the last Score again, e.g. "▲ +1.2 since last score". */
    fun change(context: Context, delta: Double): String = when {
        delta >= 0.05 -> String.format(Locale.US, context.getString(R.string.score_change_up), delta)
        delta <= -0.05 -> String.format(Locale.US, context.getString(R.string.score_change_down), delta)
        else -> context.getString(R.string.score_change_same)
    }

    /**
     * Replaces Start here when the score loop is done (T-27): ready to shoot, nothing better nearby, or no
     * longer improving. Null while there is still advice to follow. Photos always get their Next time advice.
     */
    fun loopHeadline(context: Context, score: ShotScore, stalledRounds: Int): String? {
        if (score.forPhoto) return null
        return when (ScoreLoop.verdict(score, stalledRounds)) {
            LoopVerdict.READY -> context.getString(R.string.loop_ready)
            LoopVerdict.NOTHING_NEARBY -> context.getString(R.string.loop_nothing_nearby)
            LoopVerdict.PLATEAU -> context.getString(R.string.loop_plateau) + " " + startHere(context, score)
            LoopVerdict.KEEP_GOING -> null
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

    /** "You move" and "Camera can adjust" lines shown in the expanded details (AC-06). */
    fun details(context: Context, score: ShotScore): List<String> = buildList {
        if (score.moves.isNotEmpty()) add(context.getString(R.string.score_you_move, moves(context, score.moves)))
        addAll(tips(context, score))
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
