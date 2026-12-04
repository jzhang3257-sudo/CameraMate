/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate

import edu.wisc.cameramate.domain.logic.AiTips
import edu.wisc.cameramate.domain.model.CameraSuggestion
import edu.wisc.cameramate.domain.model.LightingIssue
import edu.wisc.cameramate.domain.model.MoveHint
import edu.wisc.cameramate.domain.model.NormalizedBox
import edu.wisc.cameramate.domain.model.ScoreDimension
import edu.wisc.cameramate.domain.model.ShotScore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** T-33: the Gemma prompt carries the app's own direction, and tips that disagree with the box are dropped. */
class AiTipsTest {
    private fun score(moves: List<MoveHint>, box: NormalizedBox?, forPhoto: Boolean = false) = ShotScore(
        overall = 6.0,
        lighting = 8.0,
        composition = 5.0,
        framing = 5.0,
        priority = ScoreDimension.COMPOSITION,
        lightingIssue = LightingIssue.NONE,
        moves = moves,
        camera = if (forPhoto) null else CameraSuggestion(1.8, null),
        unsupported = emptySet(),
        targetBox = box,
        forPhoto = forPhoto,
        modelVersion = "test"
    )

    private val leftBox = NormalizedBox(0.0, 0.0, 0.55, 0.55)

    @Test
    fun promptStatesTheBoxDirectionAndForbidsOthers() {
        val prompt = AiTips.prompt(score(listOf(MoveHint.AIM_LEFT, MoveHint.TILT_UP), leftBox))
        assertTrue(prompt.contains("upper-left part"))
        assertTrue(prompt.contains("aim left and tilt up"))
        assertTrue(prompt.contains("Do not suggest any other camera direction"))
        val noBox = AiTips.prompt(score(listOf(MoveHint.HOLD), null))
        assertTrue(noBox.contains("no better framing nearby"))
    }

    @Test
    fun parseReadsBulletsAndNumbersWithoutMarkdown() {
        val tips = AiTips.parse("Here are tips:\n- **Lower** the horizon line\n2. Wait for the person to look up\n* ok\n• Use the window light on her face")
        assertEquals(
            listOf("Here are tips:", "Lower the horizon line", "Wait for the person to look up", "Use the window light on her face"),
            tips
        )
    }

    @Test
    fun tipThatPointsTheOtherWayIsDropped() {
        val s = score(listOf(MoveHint.AIM_LEFT), leftBox)
        val kept = AiTips.filter(
            listOf(
                "Turn the phone slightly to the right to include the tree.",
                "Aim a little left so the umbrella is not cut off.",
                "The bright window on the right pulls attention away.",
                "Zoom in so the deck fills less of the frame."
            ),
            s
        )
        assertEquals(
            listOf(
                "Aim a little left so the umbrella is not cut off.",
                "The bright window on the right pulls attention away.",
                "Zoom in so the deck fills less of the frame."
            ),
            kept
        )
    }

    @Test
    fun withoutABoxNoCameraMoveIsKept() {
        val s = score(listOf(MoveHint.HOLD), null)
        val kept = AiTips.filter(listOf("Tilt up to show more sky.", "Step back to fit the whole building.", "Wait for softer evening light."), s)
        assertEquals(listOf("Wait for softer evening light."), kept)
    }

    @Test
    fun atMostThreeTips() {
        val s = score(listOf(MoveHint.HOLD), null)
        assertEquals(3, AiTips.filter(List(5) { "Tip number $it about the light" }, s).size)
        assertFalse(AiTips.filter(listOf("Move closer to the dog."), s).isNotEmpty())
    }
}
