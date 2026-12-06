/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate

import edu.wisc.cameramate.data.remote.DirectAiRequest
import edu.wisc.cameramate.domain.logic.ShotScoring
import edu.wisc.cameramate.domain.model.CameraLimits
import edu.wisc.cameramate.domain.model.LightingIssue
import edu.wisc.cameramate.domain.model.MoveHint
import edu.wisc.cameramate.domain.model.NormalizedBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** T-38: scoring from Gemini's answer (composition, framing, view box, tips). */
class CloudScoreTest {
    private val light = ShotScoring.Lighting(9.0, LightingIssue.NONE, 0.0)
    private val phone = CameraLimits(1.0, 1.0, 8.0, 0.0, -2.0, 2.0, 1.0 / 3)

    @Test
    fun parsesGeminiAnswerWithFences() {
        val view = DirectAiRequest.parseFraming(
            "```json\n{\"composition\": 4, \"framing\": 3, \"subject\": [400,600,700,900], \"view\": [200,450,900,1000], " +
                "\"tips\": [\"The cup sits at the right edge.\", \"Plain wall fills the left.\"]}\n```"
        )
        assertEquals(4.0, view.composition, 0.0)
        assertEquals(0.45, view.view!!.left, 1e-9)
        assertEquals(2, view.tips.size)
    }

    @Test
    fun viewBecomesASameShapeBoxInsideTheFrame() {
        val box = ShotScoring.cloudTarget(NormalizedBox(0.45, 0.2, 1.0, 0.9))!!
        assertEquals(box.width, box.height, 1e-9)
        assertTrue(box.left >= 0 && box.right <= 1.0 + 1e-9 && box.top >= 0 && box.bottom <= 1.0 + 1e-9)
        // Nearly the whole frame means "keep this framing": no box.
        assertNull(ShotScoring.cloudTarget(NormalizedBox(0.02, 0.02, 0.98, 0.98)))
    }

    @Test
    fun weakCompositionCannotHideBehindGoodLight() {
        val score = ShotScoring.assembleCloud(ShotScoring.CloudView(2.0, 6.0, null, emptyList()), light, phone, "test")
        // Composition 1.0 after scaling: the overall stays within 3 points of it.
        assertTrue(score.overall <= score.composition + 3.0)
        assertTrue(score.overall < 5.0)
    }

    @Test
    fun boxOnTheRightSaysAimRight() {
        val view = NormalizedBox(0.4, 0.2, 1.0, 0.8)
        val score = ShotScoring.assembleCloud(ShotScoring.CloudView(5.0, 4.0, view, listOf("tip")), light, phone, "test")
        assertTrue(MoveHint.AIM_RIGHT in score.moves)
        assertEquals(listOf("tip"), score.tips)
    }

    @Test
    fun geminiBoxLeadsTheLiveGuide() {
        // The live guide (T-35) is drawn from guideBox, so a cloud score fills it, with the zoom that frames it.
        val view = NormalizedBox(0.4, 0.2, 1.0, 0.8)
        val score = ShotScoring.assembleCloud(ShotScoring.CloudView(5.0, 4.0, view, emptyList()), light, phone, "test")
        assertNotNull(score.guideBox)
        assertEquals(score.targetBox, score.guideBox)
        assertNotNull(score.guideZoom)
        assertEquals(score.camera?.zoomRatio, score.guideZoom)
        // Gemini keeps the current framing: no box for the guide either.
        val keep = ShotScoring.assembleCloud(ShotScoring.CloudView(8.0, 8.0, null, emptyList()), light, phone, "test")
        assertNull(keep.guideBox)
        assertNull(keep.guideZoom)
    }

    @Test
    fun expertBestAndWorstLandInTheRightBands() {
        // Gemini averaged 5.6 on expert-best CADB photos and 3.2 on expert-worst ones.
        assertTrue(ShotScoring.cloudScale(5.6) >= 6.5)
        assertTrue(ShotScoring.cloudScale(3.2) <= 3.5)
    }
}
