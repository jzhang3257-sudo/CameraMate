/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.domain.logic

import edu.wisc.cameramate.domain.model.IssueKind
import edu.wisc.cameramate.domain.model.MoveHint
import edu.wisc.cameramate.domain.model.NormalizedBox
import edu.wisc.cameramate.domain.model.ScoreDimension
import edu.wisc.cameramate.domain.model.ShotIssue
import kotlin.math.abs

/** A detected face in normalized frame coordinates and its mean luminance (0-1). */
data class FaceFact(val box: NormalizedBox, val luma: Double)

/**
 * What the phone knows about the scene besides the composition model's scores (T-27).
 * @param frameLuma mean luminance of the whole frame, 0-1.
 * @param rollDegrees how far the phone is rotated from level, -45..45, or null when unknown (saved photos).
 */
data class SceneFacts(
    val faces: List<FaceFact> = emptyList(),
    val frameLuma: Double = 0.5,
    val rollDegrees: Double? = null
)

/**
 * Finds concrete problems the composition model cannot name: a face cut by the frame edge, a face in shadow,
 * a subject too small to read, and a tilted phone. A cut face or a face in shadow caps the score it belongs to,
 * so the lowest dimension (Start here) points at it and the score rises once it is fixed. A small subject and a
 * tilt are tips only ([IssueKind.tipOnly]), because they can be intended.
 */
object SceneCheck {
    /** Faces smaller than this (fraction of frame height) are background people and are ignored. */
    private const val MAIN_FACE = 0.04

    /** Faces less than this fraction of the largest face's height are bystanders, not the subject. */
    private const val SUBJECT_RATIO = 0.5
    private const val EDGE = 0.01
    private const val LARGE_FACE = 0.35
    private const val SMALL_FACE = 0.06
    private const val SHADOW_LUMA = 0.30
    private const val SHADOW_RATIO = 0.65
    private const val MIN_TILT = 2.0
    private const val MAX_TILT = 15.0

    const val FACE_CUT_CAP = 4.0
    const val FACE_SHADOW_CAP = 5.0

    /** The subject's faces: big enough to matter and at least half the size of the largest face. */
    fun mainFaces(scene: SceneFacts): List<FaceFact> {
        val largest = scene.faces.maxOfOrNull { it.box.height } ?: return emptyList()
        return scene.faces.filter { it.box.height >= MAIN_FACE && it.box.height >= largest * SUBJECT_RATIO }
    }

    /** Problems in importance order. [forPhoto] skips the tilt check: a saved photo's roll is unknown. */
    fun issues(scene: SceneFacts, forPhoto: Boolean): List<ShotIssue> = buildList {
        val faces = mainFaces(scene)
        faces.firstNotNullOfOrNull(::cut)?.let(::add)
        faces.maxByOrNull { it.box.height }?.takeIf { it.luma < SHADOW_LUMA && it.luma < scene.frameLuma * SHADOW_RATIO }?.let {
            add(ShotIssue(IssueKind.FACE_IN_SHADOW, ScoreDimension.LIGHTING))
        }
        val largest = scene.faces.maxByOrNull { it.box.height }
        if (largest != null && largest.box.height < SMALL_FACE && none { it.kind == IssueKind.FACE_CUT }) {
            add(ShotIssue(IssueKind.FACE_TOO_SMALL, ScoreDimension.FRAMING, listOf(MoveHint.MOVE_CLOSER)))
        }
        val tilt = scene.rollDegrees?.takeUnless { forPhoto }?.let(::abs)
        if (tilt != null && tilt in MIN_TILT..MAX_TILT) {
            add(ShotIssue(IssueKind.TILTED, ScoreDimension.COMPOSITION, amount = tilt))
        }
    }

    /** A face touching an edge is cut off: aim toward that edge, or step back when the face is already large. */
    private fun cut(face: FaceFact): ShotIssue? {
        val box = face.box
        val moves = buildList {
            if (box.left <= EDGE) add(MoveHint.AIM_LEFT)
            if (box.right >= 1 - EDGE) add(MoveHint.AIM_RIGHT)
            if (box.top <= EDGE) add(MoveHint.TILT_UP)
            if (box.bottom >= 1 - EDGE) add(MoveHint.TILT_DOWN)
        }
        if (moves.isEmpty()) return null
        val opposite = (MoveHint.AIM_LEFT in moves && MoveHint.AIM_RIGHT in moves) || (MoveHint.TILT_UP in moves && MoveHint.TILT_DOWN in moves)
        val back = opposite || box.height >= LARGE_FACE
        return ShotIssue(IssueKind.FACE_CUT, ScoreDimension.FRAMING, if (back) listOf(MoveHint.STEP_BACK) else moves)
    }

    /** True when [candidate] would cut through a main face (overlaps it without containing it). */
    fun cutsFace(candidate: NormalizedBox, scene: SceneFacts): Boolean = mainFaces(scene).any { face ->
        val f = face.box
        val overlaps = f.left < candidate.right && f.right > candidate.left && f.top < candidate.bottom && f.bottom > candidate.top
        val contains = f.left >= candidate.left - EDGE && f.right <= candidate.right + EDGE &&
            f.top >= candidate.top - EDGE && f.bottom <= candidate.bottom + EDGE
        overlaps && !contains
    }

    /** Phone roll from [android.view.OrientationEventListener] degrees, folded so portrait and landscape are both level at 0. */
    fun rollFromOrientation(orientation: Int): Double? = if (orientation < 0) null else (((orientation % 90) + 45) % 90 - 45).toDouble()
}
