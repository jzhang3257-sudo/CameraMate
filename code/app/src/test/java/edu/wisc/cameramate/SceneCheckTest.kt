/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate

import edu.wisc.cameramate.domain.logic.FaceFact
import edu.wisc.cameramate.domain.logic.SceneCheck
import edu.wisc.cameramate.domain.logic.SceneFacts
import edu.wisc.cameramate.domain.logic.ShotScoring
import edu.wisc.cameramate.domain.model.CameraLimits
import edu.wisc.cameramate.domain.model.IssueKind
import edu.wisc.cameramate.domain.model.LightingIssue
import edu.wisc.cameramate.domain.model.MoveHint
import edu.wisc.cameramate.domain.model.NormalizedBox
import edu.wisc.cameramate.domain.model.ScoreDimension
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** T-27: scene problems the composition model cannot see, and that advice and the Better frame box stay consistent. */
class SceneCheckTest {
    private val boxes = ShotScoring.candidates()
    private val goodLight = ShotScoring.Lighting(9.0, LightingIssue.NONE, 0.0)
    private val phone = CameraLimits(1.0, 1.0, 8.0, 0.0, -2.0, 2.0, 1.0 / 3)
    private val calibration = ShotScoring.Calibration("test", rawLow = 1.5, rawHigh = 4.0, minGain = 0.15, framingPenaltyPerPoint = 8.0)

    private fun face(left: Double, top: Double, right: Double, bottom: Double, luma: Double = 0.5) = FaceFact(NormalizedBox(left, top, right, bottom), luma)

    private fun assemble(raw: FloatArray, scene: SceneFacts, limits: CameraLimits? = phone) =
        ShotScoring.assemble(boxes, raw, goodLight, limits, calibration, scene = scene)

    private val flat = FloatArray(37) { 3.0f }

    @Test
    fun wellPlacedFaceRaisesNoIssue() {
        val scene = SceneFacts(listOf(face(0.4, 0.2, 0.6, 0.4)))
        assertTrue(SceneCheck.issues(scene, forPhoto = false).isEmpty())
    }

    @Test
    fun faceAtLeftEdgeSaysAimLeftAndCapsFraming() {
        val scene = SceneFacts(listOf(face(0.0, 0.3, 0.15, 0.5)))
        val score = assemble(flat, scene)
        val issue = score.issues.first()
        assertEquals(IssueKind.FACE_CUT, issue.kind)
        assertEquals(listOf(MoveHint.AIM_LEFT), issue.moves)
        assertEquals(SceneCheck.FACE_CUT_CAP, score.framing, 0.0)
        assertEquals(ScoreDimension.FRAMING, score.priority)
        // The moves shown to the user are the fix for the cut face.
        assertEquals(listOf(MoveHint.AIM_LEFT), score.moves)
    }

    @Test
    fun largeCutFaceAsksToStepBack() {
        val scene = SceneFacts(listOf(face(0.1, 0.0, 0.7, 0.5)))
        val issue = SceneCheck.issues(scene, forPhoto = false).first()
        assertEquals(listOf(MoveHint.STEP_BACK), issue.moves)
    }

    @Test
    fun cutFaceHidesTheBetterFrameBox() {
        // Even when the model prefers a crop, no crop can bring a cut face back, so no box is shown.
        val target = boxes.indexOfFirst { it.width < 0.6 && it.left > 0.4 && it.top < 0.01 }
        val raw = FloatArray(boxes.size) { if (it == target) 3.6f else 3.0f }
        val scene = SceneFacts(listOf(face(0.0, 0.6, 0.15, 0.8)))
        val score = assemble(raw, scene)
        assertNull(score.targetBox)
        assertNull(score.guideBox)
        assertFalse(MoveHint.AIM_RIGHT in score.moves)
    }

    @Test
    fun candidateThatCutsAFaceIsNeverSuggested() {
        val faceBox = face(0.35, 0.3, 0.55, 0.5)
        val scene = SceneFacts(listOf(faceBox))
        // Right-hand crop at scale 0.55 starts at x = 0.45: it would cut the face in half.
        val cutting = boxes.indexOfFirst { it.width < 0.6 && it.left > 0.4 && it.top > 0.2 && it.top < 0.3 }
        assertTrue(SceneCheck.cutsFace(boxes[cutting], scene))
        val raw = FloatArray(boxes.size) { if (it == cutting) 3.8f else 3.0f }
        val score = assemble(raw, scene)
        assertTrue(score.targetBox == null || !SceneCheck.cutsFace(score.targetBox!!, scene))
    }

    @Test
    fun faceInShadowLowersLightingAndLeads() {
        val scene = SceneFacts(listOf(face(0.4, 0.2, 0.6, 0.4, luma = 0.15)), frameLuma = 0.55)
        val score = assemble(flat, scene)
        assertEquals(IssueKind.FACE_IN_SHADOW, score.issues.first().kind)
        assertEquals(SceneCheck.FACE_SHADOW_CAP, score.lighting, 0.0)
        assertEquals(ScoreDimension.LIGHTING, score.priority)
    }

    @Test
    fun darkFaceInDarkSceneIsNotCalledShadow() {
        val scene = SceneFacts(listOf(face(0.4, 0.2, 0.6, 0.4, luma = 0.2)), frameLuma = 0.22)
        assertTrue(SceneCheck.issues(scene, forPhoto = false).none { it.kind == IssueKind.FACE_IN_SHADOW })
    }

    @Test
    fun tinyFaceIsOnlyATip() {
        // A small figure can be intended (a landscape with a hiker): it is named but costs nothing.
        val scene = SceneFacts(listOf(face(0.48, 0.4, 0.52, 0.45)))
        val score = assemble(flat, scene)
        val plain = assemble(flat, SceneFacts())
        assertEquals(IssueKind.FACE_TOO_SMALL, score.issues.single().kind)
        assertTrue(score.issues.single().kind.tipOnly)
        assertEquals(plain.overall, score.overall, 0.0)
        assertEquals(plain.priority, score.priority)
        assertEquals(plain.moves, score.moves)
    }

    @Test
    fun onTieTheDimensionWithANamedProblemLeads() {
        // Raw 2.5 gives composition 4.0, the same as the cut-face framing cap; framing must lead.
        val raw = FloatArray(boxes.size) { 2.5f }
        val score = assemble(raw, SceneFacts(listOf(face(0.0, 0.3, 0.15, 0.5))))
        assertEquals(4.0, score.composition, 1e-9)
        assertEquals(4.0, score.framing, 0.0)
        assertEquals(ScoreDimension.FRAMING, score.priority)
    }

    @Test
    fun bystanderAtTheEdgeIsNotTheSubject() {
        // The subject is centred; a much smaller face at the edge belongs to someone walking past.
        val subject = face(0.4, 0.2, 0.6, 0.5)
        val bystander = face(0.0, 0.4, 0.06, 0.48)
        val scene = SceneFacts(listOf(subject, bystander))
        assertEquals(listOf(subject), SceneCheck.mainFaces(scene))
        assertTrue(SceneCheck.issues(scene, forPhoto = false).none { it.kind == IssueKind.FACE_CUT })
    }

    @Test
    fun tiltIsATipThatDoesNotChangeTheScore() {
        val level = assemble(flat, SceneFacts(rollDegrees = 0.0))
        val tilted = assemble(flat, SceneFacts(rollDegrees = 6.0))
        assertEquals(level.overall, tilted.overall, 0.0)
        assertEquals(IssueKind.TILTED, tilted.issues.single().kind)
        assertEquals(6.0, tilted.issues.single().amount, 0.0)
        // A big rotation is treated as intended, and a saved photo has no roll.
        assertTrue(SceneCheck.issues(SceneFacts(rollDegrees = 30.0), forPhoto = false).isEmpty())
        assertTrue(SceneCheck.issues(SceneFacts(rollDegrees = 6.0), forPhoto = true).isEmpty())
    }

    @Test
    fun rollFoldsPortraitAndLandscapeToLevel() {
        assertEquals(0.0, SceneCheck.rollFromOrientation(0)!!, 0.0)
        assertEquals(5.0, SceneCheck.rollFromOrientation(5)!!, 0.0)
        assertEquals(-5.0, SceneCheck.rollFromOrientation(355)!!, 0.0)
        assertEquals(0.0, SceneCheck.rollFromOrientation(90)!!, 0.0)
        assertNull(SceneCheck.rollFromOrientation(-1))
    }

    @Test
    fun withoutFacesScoringIsUnchanged() {
        val target = boxes.indexOfFirst { it.width < 0.6 && it.left > 0.4 && it.top < 0.01 }
        val raw = FloatArray(boxes.size) { if (it == target) 3.6f else 3.0f }
        val before = ShotScoring.assemble(boxes, raw, goodLight, phone, calibration)
        val after = assemble(raw, SceneFacts())
        assertEquals(before, after)
    }

    @Test
    fun boxDirectionAlwaysMatchesTheMoves() {
        // Whatever box is chosen, the moves point toward it: the advice text is built from these moves.
        for (target in 1 until boxes.size) {
            val raw = FloatArray(boxes.size) { if (it == target) 3.6f else 3.0f }
            val score = assemble(raw, SceneFacts())
            val box = score.targetBox ?: continue
            val dx = box.centerX - 0.5
            val dy = box.centerY - 0.5
            assertEquals(dx < -0.04, MoveHint.AIM_LEFT in score.moves)
            assertEquals(dx > 0.04, MoveHint.AIM_RIGHT in score.moves)
            assertEquals(dy < -0.04, MoveHint.TILT_UP in score.moves)
            assertEquals(dy > 0.04, MoveHint.TILT_DOWN in score.moves)
        }
    }
}
