/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate

import edu.wisc.cameramate.domain.logic.CentredHold
import edu.wisc.cameramate.domain.logic.LoopVerdict
import edu.wisc.cameramate.domain.logic.ScoreLoop
import edu.wisc.cameramate.domain.logic.TargetGuide
import edu.wisc.cameramate.domain.logic.TargetTracking
import edu.wisc.cameramate.domain.model.CameraSuggestion
import edu.wisc.cameramate.domain.model.IssueKind
import edu.wisc.cameramate.domain.model.LightingIssue
import edu.wisc.cameramate.domain.model.MoveHint
import edu.wisc.cameramate.domain.model.NormalizedBox
import edu.wisc.cameramate.domain.model.ScoreDimension
import edu.wisc.cameramate.domain.model.ShotIssue
import edu.wisc.cameramate.domain.model.ShotScore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** T-27: when "Score → adjust → Score again" is done, and the Better frame box following the scene. */
class ScoreLoopTest {
    private fun score(
        overall: Double = 8.0,
        box: NormalizedBox? = null,
        issues: List<ShotIssue> = emptyList(),
        light: LightingIssue = LightingIssue.NONE,
        camera: CameraSuggestion = CameraSuggestion(null, null)
    ) = ShotScore(
        overall = overall,
        lighting = overall,
        composition = overall,
        framing = overall,
        priority = ScoreDimension.COMPOSITION,
        lightingIssue = light,
        moves = listOf(MoveHint.HOLD),
        camera = camera,
        unsupported = emptySet(),
        targetBox = box,
        forPhoto = false,
        modelVersion = "test",
        issues = issues
    )

    private val box = NormalizedBox(0.1, 0.1, 0.65, 0.65)

    @Test
    fun nothingLeftToFixAndGoodScoreIsReady() {
        assertEquals(LoopVerdict.READY, ScoreLoop.verdict(score(overall = 7.5), 0))
    }

    @Test
    fun nothingLeftToFixButLowScoreAsksForAnotherAngle() {
        assertEquals(LoopVerdict.NOTHING_NEARBY, ScoreLoop.verdict(score(overall = 5.0), 0))
    }

    @Test
    fun anyRemainingAdviceKeepsGoing() {
        assertEquals(LoopVerdict.KEEP_GOING, ScoreLoop.verdict(score(box = box), 0))
        assertEquals(LoopVerdict.KEEP_GOING, ScoreLoop.verdict(score(overall = 5.0, light = LightingIssue.TOO_DARK), 0))
        assertEquals(LoopVerdict.KEEP_GOING, ScoreLoop.verdict(score(camera = CameraSuggestion(null, 1.0)), 0))
        val cut = ShotIssue(IssueKind.FACE_CUT, ScoreDimension.FRAMING, listOf(MoveHint.AIM_LEFT))
        assertEquals(LoopVerdict.KEEP_GOING, ScoreLoop.verdict(score(issues = listOf(cut)), 0))
    }

    @Test
    fun tipsAloneDoNotBlockReady() {
        val tilt = ShotIssue(IssueKind.TILTED, ScoreDimension.COMPOSITION, amount = 5.0)
        val small = ShotIssue(IssueKind.FACE_TOO_SMALL, ScoreDimension.FRAMING, listOf(MoveHint.MOVE_CLOSER))
        assertEquals(LoopVerdict.READY, ScoreLoop.verdict(score(issues = listOf(tilt, small)), 0))
    }

    @Test
    fun minorLightingIssueDoesNotBlockReady() {
        // Slightly flat light with a lighting score of 8: nothing worth fixing, so the shot is ready.
        assertEquals(LoopVerdict.READY, ScoreLoop.verdict(score(overall = 8.0, light = LightingIssue.FLAT), 0))
        // The same issue with a low lighting score is still something to fix.
        assertEquals(LoopVerdict.KEEP_GOING, ScoreLoop.verdict(score(overall = 5.0, light = LightingIssue.FLAT), 0))
    }

    @Test
    fun longPauseStartsANewRound() {
        assertTrue(ScoreLoop.newRound(null, 1_000))
        assertFalse(ScoreLoop.newRound(1_000, 1_000 + ScoreLoop.ROUND_TIMEOUT_MS))
        assertTrue(ScoreLoop.newRound(1_000, 1_001 + ScoreLoop.ROUND_TIMEOUT_MS))
    }

    @Test
    fun scoresThatStopRisingEndTheLoop() {
        var stalled = ScoreLoop.stalled(null, 5.0, 0)
        assertEquals(0, stalled)
        stalled = ScoreLoop.stalled(5.0, 6.0, stalled)
        assertEquals(0, stalled)
        stalled = ScoreLoop.stalled(6.0, 6.1, stalled)
        assertEquals(1, stalled)
        stalled = ScoreLoop.stalled(6.1, 5.9, stalled)
        assertEquals(2, stalled)
        assertEquals(LoopVerdict.PLATEAU, ScoreLoop.verdict(score(overall = 5.9, box = box), stalled))
        // A clear rise resets the count.
        assertEquals(0, ScoreLoop.stalled(5.9, 7.0, stalled))
    }

    @Test
    fun turningTowardTheBoxBringsItToTheCentre() {
        // Box on the left: the user aims left (positive yaw), the scene and the box move right.
        val left = NormalizedBox(0.0, 0.225, 0.55, 0.775)
        assertFalse(TargetTracking.centred(left))
        val (dx, dy) = TargetTracking.shift(yawDeg = 11.25, pitchDeg = 0.0, horizontalFovDeg = 50.0, verticalFovDeg = 64.0)
        assertEquals(0.225, dx, 1e-9)
        assertEquals(0.0, dy, 0.0)
        assertTrue(TargetTracking.centred(TargetTracking.moved(left, dx, dy)))
    }

    @Test
    fun tiltingUpMovesTheBoxDown() {
        val (_, dy) = TargetTracking.shift(yawDeg = 0.0, pitchDeg = 6.4, horizontalFovDeg = 50.0, verticalFovDeg = 64.0)
        assertEquals(0.1, dy, 1e-9)
    }

    @Test
    fun guidePointsTowardTheBox() {
        val upperLeft = TargetGuide.hint(NormalizedBox(0.0, 0.0, 0.55, 0.55))
        assertTrue(upperLeft.left && upperLeft.up)
        assertFalse(upperLeft.right || upperLeft.down)
        assertTrue(TargetGuide.hint(NormalizedBox(0.225, 0.225, 0.775, 0.775)).none)
    }

    @Test
    fun centredHoldFiresOnceAfterHoldingStill() {
        val hold = CentredHold(holdMs = 400)
        hold.reset(startsCentred = false)
        assertFalse(hold.update(centred = true, nowMs = 1_000))
        // Sweeping past the centre restarts the wait.
        assertFalse(hold.update(centred = false, nowMs = 1_200))
        assertFalse(hold.update(centred = true, nowMs = 1_300))
        assertFalse(hold.update(centred = true, nowMs = 1_600))
        assertTrue(hold.update(centred = true, nowMs = 1_700))
        // Only once per box.
        assertFalse(hold.update(centred = true, nowMs = 2_500))
    }

    @Test
    fun boxThatStartsCentredNeverAutoAligns() {
        val hold = CentredHold(holdMs = 400)
        hold.reset(startsCentred = true)
        assertFalse(hold.update(centred = true, nowMs = 1_000))
        assertFalse(hold.update(centred = true, nowMs = 5_000))
    }
}
