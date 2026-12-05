/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate

import edu.wisc.cameramate.domain.logic.ComposeGuide
import edu.wisc.cameramate.domain.model.NormalizedBox
import kotlin.math.PI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** T-35: the cross, ring and arrows of the composition guide, and the zoom-in once they meet. */
class ComposeGuideTest {
    private val eps = 1e-9

    @Test
    fun theRingSitsOnTheBoxCentreAndArrowsPointAtIt() {
        // Box centre (0.5, 0.25) in a 400×800 view: 200 px straight up from the cross at (200, 400).
        val aim = ComposeGuide.aim(NormalizedBox(0.3, 0.1, 0.7, 0.4), 400.0, 800.0, margin = 20.0, spacing = 30.0, gap = 20.0)
        assertEquals(200.0, aim.ringX, eps)
        assertEquals(200.0, aim.ringY, eps)
        assertFalse(aim.offScreen)
        assertEquals(200.0, aim.distance, eps)
        assertEquals(-PI / 2, aim.angle, eps)
        // Arrows from 20 px past the cross every 30 px, stopping 20 px before the ring: 20, 50, … 170.
        assertEquals(6, aim.chevrons.size)
        aim.chevrons.forEach { (x, _) -> assertEquals(200.0, x, eps) }
        assertEquals(380.0, aim.chevrons.first().second, eps)
        assertEquals(230.0, aim.chevrons.last().second, eps)
    }

    @Test
    fun aBoxOffScreenKeepsTheRingAtTheEdge() {
        val aim = ComposeGuide.aim(NormalizedBox(1.1, 0.4, 1.5, 0.6), 400.0, 800.0, margin = 24.0, spacing = 30.0, gap = 20.0)
        assertTrue(aim.offScreen)
        assertEquals(376.0, aim.ringX, eps)
        assertEquals(400.0, aim.ringY, eps)
        assertEquals(0.0, aim.angle, eps)
    }

    @Test
    fun noArrowsWhenTheRingIsAlmostOnTheCross() {
        val aim = ComposeGuide.aim(NormalizedBox(0.3, 0.3, 0.72, 0.7), 400.0, 800.0, margin = 20.0, spacing = 30.0, gap = 20.0)
        assertTrue(aim.chevrons.isEmpty())
        assertTrue(ComposeGuide.aligned(NormalizedBox(0.3, 0.3, 0.72, 0.7)))
        assertFalse(ComposeGuide.aligned(NormalizedBox(0.4, 0.3, 0.9, 0.7)))
    }

    @Test
    fun arrowsComeBackOnlyAfterTheBoxDriftsWellOff() {
        // Just past "aligned" is not yet drifted, so a shaky hand does not flicker the guide.
        val nearby = NormalizedBox(0.36, 0.3, 0.76, 0.7)
        assertFalse(ComposeGuide.aligned(nearby))
        assertFalse(ComposeGuide.drifted(nearby))
        assertTrue(ComposeGuide.drifted(NormalizedBox(0.45, 0.3, 0.85, 0.7)))
        assertTrue(ComposeGuide.drifted(NormalizedBox(0.3, 0.0, 0.7, 0.4)))
    }

    @Test
    fun zoomStepsAreEvenRatiosEndingOnTheTarget() {
        val steps = ComposeGuide.zoomSteps(1.0, 4.0, 4)
        assertEquals(listOf(4.0.pow(0.25), 4.0.pow(0.5), 4.0.pow(0.75), 4.0), steps)
        assertEquals(listOf(0.5), ComposeGuide.zoomSteps(1.0, 0.5, 1))
        for (i in 1 until steps.size) assertEquals(steps[1] / steps[0], steps[i] / steps[i - 1], 1e-9)
    }

    @Test
    fun theBoxGrowsToTheWholeView() {
        val box = NormalizedBox(0.2, 0.3, 0.6, 0.7)
        assertEquals(box, ComposeGuide.expand(box, 0.0))
        assertEquals(NormalizedBox(0.0, 0.0, 1.0, 1.0), ComposeGuide.expand(box, 1.0))
        val half = ComposeGuide.expand(box, 0.5)
        assertEquals(0.1, half.left, eps)
        assertEquals(0.8, half.right, eps)
    }

    @Test
    fun thePillMovesBelowTheFilmChipOnlyWhenItWouldCoverIt() {
        // Film chip at the top right of a 1080-wide view, from x 800 to 1056 and y 24 to 120.
        val chip = ComposeGuide.Area(800.0, 24.0, 1056.0, 120.0)
        // A wide pill from x 150 to 930 at the top reaches under the chip, so it drops below it.
        assertEquals(144.0, ComposeGuide.pillTop(42.0, 100.0, 150.0, 930.0, chip, gap = 24.0), eps)
        // A short pill from x 340 to 740 stays where it was, and so does any pill with no film loaded.
        assertEquals(42.0, ComposeGuide.pillTop(42.0, 100.0, 340.0, 740.0, chip, gap = 24.0), eps)
        assertEquals(42.0, ComposeGuide.pillTop(42.0, 100.0, 150.0, 930.0, null, gap = 24.0), eps)
        // Turned the other way, the chip sits at the bottom left, far from the pill.
        val sideways = ComposeGuide.Area(24.0, 1200.0, 120.0, 1456.0)
        assertEquals(42.0, ComposeGuide.pillTop(42.0, 100.0, 150.0, 930.0, sideways, gap = 24.0), eps)
    }

    @Test
    fun approachStagesFollowTheBoxTowardsTheCross() {
        // T-36: off screen, then in view, then close enough that the arrows would stop flickering back.
        assertEquals(ComposeGuide.Approach.OFF_SCREEN, ComposeGuide.approach(NormalizedBox(1.1, 0.4, 1.5, 0.6)))
        assertEquals(ComposeGuide.Approach.IN_VIEW, ComposeGuide.approach(NormalizedBox(0.6, 0.3, 0.9, 0.6)))
        assertEquals(ComposeGuide.Approach.CLOSE, ComposeGuide.approach(NormalizedBox(0.4, 0.35, 0.7, 0.75)))
        assertEquals(ComposeGuide.Approach.CLOSE, ComposeGuide.approach(NormalizedBox(0.3, 0.3, 0.7, 0.7)))
    }

    private fun Double.pow(p: Double) = Math.pow(this, p)
}
