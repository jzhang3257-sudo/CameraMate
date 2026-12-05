/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate

import edu.wisc.cameramate.domain.logic.ShotScoring
import edu.wisc.cameramate.domain.model.CameraLimits
import edu.wisc.cameramate.domain.model.CameraSuggestion
import edu.wisc.cameramate.domain.model.LightingIssue
import edu.wisc.cameramate.domain.model.MoveHint
import edu.wisc.cameramate.domain.model.ScoreDimension
import edu.wisc.cameramate.domain.model.ShotScore
import edu.wisc.cameramate.domain.model.UnsupportedControl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ShotScoringTest {
    private val boxes = ShotScoring.candidates()
    private val goodLight = ShotScoring.Lighting(9.0, LightingIssue.NONE, 0.0)
    private val phone = CameraLimits(1.0, 1.0, 8.0, 0.0, -2.0, 2.0, 1.0 / 3)

    // Same values as the shipped FrameSense baseline, kept here so the tests do not depend on Android classes.
    private val calibration = ShotScoring.Calibration("test", rawLow = 1.5, rawHigh = 4.0, minGain = 0.15, framingPenaltyPerPoint = 8.0)

    private fun assemble(raw: FloatArray, light: ShotScoring.Lighting, limits: CameraLimits?) = ShotScoring.assemble(boxes, raw, light, limits, calibration)

    private fun grey(level: Int) = (0xFF shl 24) or (level shl 16) or (level shl 8) or level

    /** Raw scores where the candidate matching [predicate] beats the full frame by [gain]. */
    private fun rawWithBest(gain: Float, predicate: (Int) -> Boolean): FloatArray =
        FloatArray(boxes.size) { if (it != 0 && predicate(it)) 3.0f + gain else 3.0f }

    @Test
    fun candidatesStartWithFullFrameAndStayInside() {
        assertEquals(37, boxes.size)
        assertEquals(ShotScoring.FULL_FRAME, boxes[0])
        boxes.forEach {
            assertTrue(it.left >= 0 && it.top >= 0 && it.right <= 1.0 + 1e-9 && it.bottom <= 1.0 + 1e-9)
            assertEquals(it.width, it.height, 1e-9)
        }
    }

    @Test
    fun wellExposedFrameNeedsNoExposureChange() {
        val pixels = IntArray(1000) { grey(if (it % 2 == 0) 70 else 170) }
        val light = ShotScoring.lighting(ShotScoring.lightStats(pixels))
        assertEquals(LightingIssue.NONE, light.issue)
        assertEquals(0.0, light.evDelta, 0.0)
        assertTrue(light.score >= 9.0)
    }

    @Test
    fun darkFrameAsksForMoreExposure() {
        val pixels = IntArray(1000) { grey(if (it % 2 == 0) 15 else 60) }
        val light = ShotScoring.lighting(ShotScoring.lightStats(pixels))
        assertEquals(LightingIssue.TOO_DARK, light.issue)
        assertTrue(light.evDelta > 0.3)
        assertTrue(light.score < 7.0)
    }

    @Test
    fun clippedHighlightsAreNeverBrightened() {
        val pixels = IntArray(1000) { grey(if (it % 5 == 0) 255 else 40) }
        val light = ShotScoring.lighting(ShotScoring.lightStats(pixels))
        assertEquals(0.0, light.evDelta, 0.0)
        assertTrue(light.score < 8.0)
    }

    @Test
    fun compositionScoreMapsModelRangeToTen() {
        assertEquals(0.0, ShotScoring.compositionScore(1.0f, calibration), 0.0)
        assertEquals(5.0, ShotScoring.compositionScore(2.75f, calibration), 0.0)
        assertEquals(10.0, ShotScoring.compositionScore(4.5f, calibration), 0.0)
    }

    @Test
    fun noMeaningfulGainKeepsCurrentFrame() {
        val score = assemble(rawWithBest(0.1f) { it == 5 }, goodLight, phone)
        assertNull(score.targetBox)
        assertEquals(listOf(MoveHint.HOLD), score.moves)
        assertTrue(score.camera!!.isEmpty)
        assertTrue(score.framing >= 9.0)
    }

    @Test
    fun theGuideAlwaysHasABoxAndAZoom() {
        // T-35: no clearly better frame, but the guide still leads to the model's best candidate.
        val wide = boxes.indices.first { it != 0 && boxes[it].width > 0.85 && boxes[it].left < 0.01 && boxes[it].bottom > 0.99 }
        val small = assemble(rawWithBest(0.1f) { it == wide }, goodLight, phone)
        assertNull(small.targetBox)
        assertEquals(boxes[wide], small.guideBox)
        assertEquals(1.1, small.guideZoom!!, 1e-9)
        // Even when the full frame beats every candidate.
        val raw = FloatArray(boxes.size) { if (it == 0) 3.5f else if (it == wide) 3.2f else 3.0f }
        assertEquals(boxes[wide], assemble(raw, goodLight, phone).guideBox)
        // A clearly better frame is the guide's box too, with the score's zoom.
        val target = boxes.indexOfFirst { it.width < 0.6 && it.left > 0.4 && it.top < 0.01 }
        val big = assemble(rawWithBest(0.6f) { it == target }, goodLight, phone)
        assertEquals(big.targetBox, big.guideBox)
        assertEquals(big.camera!!.zoomRatio, big.guideZoom)
    }

    @Test
    fun betterOffCentreViewGivesDirectionAndZoom() {
        // Right-hand, upper candidate at scale 0.55.
        val target = boxes.indexOfFirst { it.width < 0.6 && it.left > 0.4 && it.top < 0.01 }
        val score = assemble(rawWithBest(0.6f) { it == target }, goodLight, phone)
        assertEquals(boxes[target], score.targetBox)
        assertTrue(MoveHint.AIM_RIGHT in score.moves)
        assertTrue(MoveHint.TILT_UP in score.moves)
        assertEquals(1.8, score.camera!!.zoomRatio!!, 1e-9)
        assertEquals(5.2, score.framing, 1e-9)
        assertEquals(ScoreDimension.FRAMING, score.priority)
    }

    @Test
    fun unsupportedZoomIsNamedAndUserMovesInstead() {
        val fixedLens = phone.copy(zoomMax = 1.0)
        val target = boxes.indexOfFirst { it.width < 0.6 && it.left > 0.2 && it.left < 0.3 && it.top > 0.2 && it.top < 0.3 }
        val score = assemble(rawWithBest(0.5f) { it == target }, goodLight, fixedLens)
        assertNull(score.camera!!.zoomRatio)
        assertTrue(UnsupportedControl.ZOOM in score.unsupported)
        assertEquals(listOf(MoveHint.MOVE_CLOSER), score.moves)
    }

    @Test
    fun zoomBeyondDeviceRangeIsClampedAndUserAlsoMovesCloser() {
        val nearMax = phone.copy(zoomRatio = 1.5, zoomMax = 2.0)
        val target = boxes.indexOfFirst { it.width < 0.6 && it.left > 0.2 && it.left < 0.3 && it.top > 0.2 && it.top < 0.3 }
        val score = assemble(rawWithBest(0.5f) { it == target }, goodLight, nearMax)
        assertEquals(2.0, score.camera!!.zoomRatio!!, 1e-9)
        assertTrue(MoveHint.MOVE_CLOSER in score.moves)
    }

    @Test
    fun exposureSuggestionIsSteppedAndClamped() {
        val dark = ShotScoring.Lighting(5.0, LightingIssue.TOO_DARK, 1.9)
        val score = assemble(rawWithBest(0f) { false }, dark, phone.copy(exposureEv = 1.0))
        assertEquals(2.0, score.camera!!.exposureEv!!, 1e-9)
        assertEquals(ScoreDimension.LIGHTING, score.priority)

        val fixedExposure = phone.copy(exposureMin = 0.0, exposureMax = 0.0)
        val unsupported = assemble(rawWithBest(0f) { false }, dark, fixedExposure)
        assertNull(unsupported.camera!!.exposureEv)
        assertTrue(UnsupportedControl.EXPOSURE in unsupported.unsupported)
    }

    @Test
    fun photoGetsFutureShotGuidanceButNoCameraChange() {
        val target = boxes.indexOfFirst { it.width < 0.6 && it.left > 0.2 && it.left < 0.3 && it.top > 0.2 && it.top < 0.3 }
        val score = assemble(rawWithBest(0.5f) { it == target }, goodLight, null)
        assertTrue(score.forPhoto)
        assertNull(score.camera)
        assertTrue(MoveHint.MOVE_CLOSER in score.moves)
    }

    @Test
    fun overallIsMeanAndLowestDimensionLeads() {
        val raw = FloatArray(boxes.size) { 3.0f }
        val score = assemble(raw, ShotScoring.Lighting(4.0, LightingIssue.FLAT, 0.0), phone)
        assertEquals(6.0, score.composition, 1e-9)
        assertEquals(10.0, score.framing, 1e-9)
        assertEquals(6.7, score.overall, 1e-9)
        assertEquals(ScoreDimension.LIGHTING, score.priority)
        assertNotNull(score.camera)
    }

    @Test
    fun invalidModelOutputIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            assemble(FloatArray(boxes.size) { Float.NaN }, goodLight, phone)
        }
        assertThrows(IllegalArgumentException::class.java) {
            assemble(FloatArray(3), goodLight, phone)
        }
    }

    @Test
    fun documentedExampleResult() {
        // design.md "Example result" shows exactly this output; change both together.
        val target = boxes.indexOfFirst { it.width < 0.6 && it.left > 0.4 && it.top < 0.01 }
        val score = assemble(rawWithBest(0.6f) { it == target }, goodLight, phone)
        val expected = ShotScore(
            overall = 6.7,
            lighting = 9.0,
            composition = 6.0,
            framing = 5.2,
            priority = ScoreDimension.FRAMING,
            lightingIssue = LightingIssue.NONE,
            moves = listOf(MoveHint.AIM_RIGHT, MoveHint.TILT_UP),
            camera = CameraSuggestion(zoomRatio = 1.8, exposureEv = null),
            unsupported = emptySet(),
            targetBox = null,
            forPhoto = false,
            modelVersion = "test"
        )
        assertEquals(expected, score.copy(targetBox = null, guideBox = null, guideZoom = null))
        val box = score.targetBox!!
        assertEquals(listOf(0.45, 0.0, 1.0, 0.55), listOf(box.left, box.top, box.right, box.bottom).map { Math.round(it * 100) / 100.0 })
    }

    @Test
    fun anotherModelUsesItsOwnCalibration() {
        // A retrained model on a 0-1 output scale: same code, different spec values.
        val unitScale = ShotScoring.Calibration("unit", rawLow = 0.0, rawHigh = 1.0, minGain = 0.05, framingPenaltyPerPoint = 30.0)
        val raw = FloatArray(boxes.size) { if (it == 5) 0.7f else 0.6f }
        val score = ShotScoring.assemble(boxes, raw, goodLight, phone, unitScale)
        assertEquals(6.0, score.composition, 1e-9)
        assertEquals(7.0, score.framing, 1e-6)
        assertNotNull(score.targetBox)
        assertEquals("unit", score.modelVersion)
    }

    private fun stripes(width: Int, height: Int, period: Int) =
        IntArray(width * height) { grey(if ((it % width) / period % 2 == 0) 40 else 210) }

    private fun smooth(width: Int, height: Int) =
        IntArray(width * height) { grey(60 + 120 * (it % width) / width) }

    @Test
    fun sharpEdgesScoreHigherThanSmoothGradient() {
        val sharp = ShotScoring.sharpness(stripes(64, 64, 2), 64, 64)
        val blurry = ShotScoring.sharpness(smooth(64, 64), 64, 64)
        assertEquals(10.0, sharp, 0.0)
        assertEquals(0.0, blurry, 0.0)
    }

    @Test
    fun withoutSharpnessOverallStaysMeanOfThree() {
        val raw = FloatArray(boxes.size) { 3.0f }
        val light = ShotScoring.Lighting(4.0, LightingIssue.FLAT, 0.0)
        val three = assemble(raw, light, phone)
        assertNull(three.sharpness)
        assertEquals(6.7, three.overall, 1e-9)
    }

    @Test
    fun blurryPhotoMakesSharpnessTheFirstThingToFix() {
        val raw = FloatArray(boxes.size) { 3.0f }
        val score = ShotScoring.assemble(boxes, raw, goodLight, null, calibration, sharpness = 2.0)
        assertEquals(2.0, score.sharpness!!, 0.0)
        // Below the sharpness gate the overall is the sharpness score itself.
        assertEquals(2.0, score.overall, 1e-9)
        assertEquals(ScoreDimension.SHARPNESS, score.priority)
        assertEquals(2.0, score.scoreOf(ScoreDimension.SHARPNESS), 0.0)
    }

    @Test
    fun sharpPhotoIsScoredOnTheOtherThree() {
        val raw = FloatArray(boxes.size) { 3.0f }
        val score = ShotScoring.assemble(boxes, raw, goodLight, null, calibration, sharpness = 9.0)
        // Lighting 9, composition 6, framing 10: sharpness passes and does not enter the average.
        assertEquals(8.3, score.overall, 1e-9)
        assertEquals(ScoreDimension.COMPOSITION, score.priority)
    }

    @Test
    fun sharpnessExactlyAtGatePasses() {
        val raw = FloatArray(boxes.size) { 3.0f }
        val score = ShotScoring.assemble(boxes, raw, goodLight, null, calibration, sharpness = 4.0)
        assertEquals(8.3, score.overall, 1e-9)
        assertEquals(ScoreDimension.COMPOSITION, score.priority)
    }

    @Test
    fun invalidCalibrationIsRejected() {
        assertThrows(IllegalArgumentException::class.java) { ShotScoring.Calibration("bad", 4.0, 1.5, 0.15, 8.0) }
        assertThrows(IllegalArgumentException::class.java) { ShotScoring.Calibration("bad", 1.5, 4.0, 0.15, 0.0) }
    }

    @Test
    fun bandsFollowSpecification() {
        assertEquals(ShotScoring.Band.MAJOR_ISSUE, ShotScoring.band(3.9))
        assertEquals(ShotScoring.Band.NEEDS_IMPROVEMENT, ShotScoring.band(4.0))
        assertEquals(ShotScoring.Band.GOOD, ShotScoring.band(7.0))
        assertEquals(ShotScoring.Band.STRONG, ShotScoring.band(9.0))
        assertFalse(ShotScoring.band(8.9) == ShotScoring.Band.STRONG)
    }
}
