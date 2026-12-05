/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.ui.camera

import android.content.Context
import edu.wisc.cameramate.R
import edu.wisc.cameramate.domain.logic.LoopVerdict
import edu.wisc.cameramate.domain.logic.ScoreLoop
import edu.wisc.cameramate.domain.model.IssueKind
import edu.wisc.cameramate.domain.model.MoveHint
import edu.wisc.cameramate.domain.model.ShotIssue
import edu.wisc.cameramate.domain.model.ShotScore
import java.util.Locale

/**
 * Wording for scene problems, the Better frame box and the score loop (T-27). Every sentence is built from the
 * same [ShotScore] as the box and the "You move" line, so the advice and the box cannot disagree.
 */
object AdviceText {
    private val AIM_MOVES = setOf(MoveHint.AIM_LEFT, MoveHint.AIM_RIGHT, MoveHint.TILT_UP, MoveHint.TILT_DOWN)

    /** The scene problem Start here talks about: the first non-tip issue in the priority dimension. */
    fun primaryIssue(score: ShotScore): ShotIssue? = score.issues.firstOrNull { it.dimension == score.priority && !it.kind.tipOnly }

    /** Advice for one scene problem; also used for the "Also:" tips. */
    fun issueAdvice(context: Context, issue: ShotIssue): String = when (issue.kind) {
        IssueKind.FACE_CUT ->
            if (MoveHint.STEP_BACK in issue.moves) {
                context.getString(R.string.advice_face_cut_back)
            } else {
                context.getString(R.string.advice_face_cut, ScoreText.moves(context, issue.moves))
            }
        IssueKind.FACE_IN_SHADOW -> context.getString(R.string.advice_face_shadow)
        IssueKind.FACE_TOO_SMALL -> context.getString(R.string.advice_face_small)
        IssueKind.TILTED -> String.format(Locale.US, context.getString(R.string.advice_tilted), issue.amount)
    }

    /** Points the user at the Better frame box: turn until it is centred, then zoom or step in until it fills the view. */
    fun boxAdvice(context: Context, score: ShotScore): String {
        // A saved photo cannot be re-aimed: the box drawn on it shows what the next shot should look like.
        if (score.forPhoto) {
            val steps = score.moves.filter { it != MoveHint.HOLD }
            return if (steps.isEmpty()) {
                context.getString(R.string.advice_box_photo_plain)
            } else {
                context.getString(R.string.advice_box_photo, ScoreText.moves(context, steps))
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
        val turn = context.getString(R.string.advice_box_aim, ScoreText.moves(context, aim))
        return when {
            zoom != null -> String.format(Locale.US, context.getString(R.string.advice_box_then_zoom), turn, zoom)
            closer -> context.getString(R.string.advice_box_then_closer, turn)
            else -> context.getString(R.string.advice_box_then_hold, turn)
        }
    }

    /** Scene problems not used for Start here, as "Also: …" lines. */
    fun tips(context: Context, score: ShotScore): List<String> {
        val primary = primaryIssue(score)
        return score.issues.filter { it != primary }.map { context.getString(R.string.score_also, issueAdvice(context, it)) }
    }

    /** Score change since the last Score again, e.g. "▲ +1.2 since last score". */
    fun change(context: Context, delta: Double): String = when {
        delta >= 0.05 -> String.format(Locale.US, context.getString(R.string.score_change_up), delta)
        delta <= -0.05 -> String.format(Locale.US, context.getString(R.string.score_change_down), delta)
        else -> context.getString(R.string.score_change_same)
    }

    /**
     * Replaces Start here when the score loop is done: ready to shoot, nothing better nearby, or no longer
     * improving. Null while there is still advice to follow. Photos always get their Next time advice.
     */
    fun loopHeadline(context: Context, score: ShotScore, stalledRounds: Int): String? {
        if (score.forPhoto) return null
        return when (ScoreLoop.verdict(score, stalledRounds)) {
            LoopVerdict.READY -> context.getString(R.string.loop_ready)
            LoopVerdict.NOTHING_NEARBY -> context.getString(R.string.loop_nothing_nearby)
            LoopVerdict.PLATEAU -> context.getString(R.string.loop_plateau) + " " + ScoreText.startHere(context, score)
            LoopVerdict.KEEP_GOING -> null
        }
    }
}
