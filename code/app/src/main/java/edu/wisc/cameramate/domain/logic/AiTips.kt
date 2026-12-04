/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.domain.logic

import edu.wisc.cameramate.domain.model.MoveHint
import edu.wisc.cameramate.domain.model.NormalizedBox
import edu.wisc.cameramate.domain.model.ShotScore
import java.util.Locale

/**
 * The on-device Gemma explanation of a score (T-33). The score and the Better frame box stay the single source of
 * direction: the prompt hands them to the model and asks only for reasons and scene-specific tips, and [filter]
 * drops any tip that still points another way, so the explanation can never disagree with the box.
 */
object AiTips {
    const val MAX_TIPS = 3
    private const val MAX_CHARS = 220

    private enum class Way { LEFT, RIGHT, UP, DOWN, CLOSER, BACK }

    // Only explicit camera moves count; "the left side of the frame" or "a lower angle" are descriptions, not moves.
    private val WAYS = listOf(
        Way.LEFT to Regex("""\b(aim|turn|pan|point|swing|shift|move)\b[^.]{0,40}?\bleft\b"""),
        Way.RIGHT to Regex("""\b(aim|turn|pan|point|swing|shift|move)\b[^.]{0,40}?\bright\b"""),
        Way.UP to Regex("""\btilt\b[^.]{0,15}?\bup\b"""),
        Way.DOWN to Regex("""\btilt\b[^.]{0,15}?\bdown\b"""),
        Way.CLOSER to Regex("""\b(move|step|get|walk)\b[^.]{0,15}?\bcloser\b|\bzoom (in|closer)\b"""),
        Way.BACK to Regex("""\b(step|move|walk|back) (back|away|up)\b|\bzoom out\b|\bwider\b""")
    )

    private val ALLOWED = mapOf(
        MoveHint.AIM_LEFT to Way.LEFT,
        MoveHint.AIM_RIGHT to Way.RIGHT,
        MoveHint.TILT_UP to Way.UP,
        MoveHint.TILT_DOWN to Way.DOWN,
        MoveHint.MOVE_CLOSER to Way.CLOSER,
        MoveHint.STEP_BACK to Way.BACK
    )

    /** The question for the model: what it sees, the app's own result, and strict limits on what it may add. */
    fun prompt(score: ShotScore): String = buildString {
        append("You are a friendly, practical photography coach. The image is ")
        append(if (score.forPhoto) "a photo the user took." else "the user's camera view before taking the photo.")
        append(" An on-device scorer rated it ")
        append(
            String.format(
                Locale.US,
                "%.1f out of 10 (lighting %.1f, composition %.1f, framing %.1f). ",
                score.overall,
                score.lighting,
                score.composition,
                score.framing
            )
        )
        append(framingSentence(score))
        append(
            " Give exactly $MAX_TIPS short tips, each under 25 words, about this specific scene: name things you can see " +
                "(the subject, the background, edges of the frame, the light) and say what to change for a better shot. "
        )
        append("Do not suggest any other camera direction or zoom than the one above. Do not mention scores or numbers. ")
        append("Answer with three lines, each starting with \"- \", and nothing else.")
    }

    private fun framingSentence(score: ShotScore): String {
        val box = score.targetBox
        val moves = score.moves.filter { it in ALLOWED }
        return when {
            box != null -> "Its better framing is the ${where(box)} of the frame, so the user should " +
                moves.joinToString(" and ") { describe(it) }.ifEmpty { "zoom in on it" } + "."
            moves.isNotEmpty() -> "It found that the user should " + moves.joinToString(" and ") { describe(it) } + "."
            else -> "It found no better framing nearby, so do not tell the user to aim, tilt or zoom."
        }
    }

    private fun where(box: NormalizedBox): String {
        val vertical = when {
            box.centerY < 0.45 -> "upper"
            box.centerY > 0.55 -> "lower"
            else -> ""
        }
        val horizontal = when {
            box.centerX < 0.45 -> "left"
            box.centerX > 0.55 -> "right"
            else -> ""
        }
        val place = listOf(vertical, horizontal).filter { it.isNotEmpty() }.joinToString("-").ifEmpty { "centre" }
        return String.format(Locale.US, "%s part (about %d%% of the width)", place, (box.width * 100).toInt())
    }

    private fun describe(move: MoveHint): String = when (move) {
        MoveHint.AIM_LEFT -> "aim left"
        MoveHint.AIM_RIGHT -> "aim right"
        MoveHint.TILT_UP -> "tilt up"
        MoveHint.TILT_DOWN -> "tilt down"
        MoveHint.MOVE_CLOSER -> "move closer"
        MoveHint.STEP_BACK -> "step back"
        MoveHint.HOLD -> "hold"
    }

    /** Splits the model's answer into tips: bullet or numbered lines, markdown removed, at most [MAX_TIPS]. */
    fun parse(answer: String): List<String> = answer.lines()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .map { it.replace(Regex("""^([-*•]|\d+[.)])\s*"""), "").replace("**", "").replace("__", "").trim() }
        .filter { it.length >= 8 }
        .map { if (it.length > MAX_CHARS) it.take(MAX_CHARS).trimEnd() + "…" else it }

    /**
     * Keeps tips whose camera moves all match the app's own moves for [score]. With no box and no moves, any tip
     * that tells the user to aim, tilt or zoom is dropped. Returns at most [MAX_TIPS].
     */
    fun filter(tips: List<String>, score: ShotScore): List<String> {
        // The box is always inside the frame, so getting closer to it (zoom in, step in) agrees with it.
        val allowed = score.moves.mapNotNull { ALLOWED[it] }.toSet() + if (score.targetBox != null) setOf(Way.CLOSER) else emptySet()
        return tips.filter { tip ->
            val text = tip.lowercase(Locale.US)
            WAYS.none { (way, pattern) -> way !in allowed && pattern.containsMatchIn(text) }
        }.take(MAX_TIPS)
    }
}
