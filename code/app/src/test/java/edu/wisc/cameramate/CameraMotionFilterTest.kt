/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate

import edu.wisc.cameramate.domain.logic.CameraMotionFilter
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraMotionFilterTest {
    @Test fun normalGripAndIsolatedBumpsDoNotDarkenTheSurround() {
        val filter = CameraMotionFilter()
        repeat(50) { sample ->
            val time = sample * 20_000_000L
            val jitter = if (sample % 2 == 0) 0.3f else -0.3f
            assertFalse(filter.accelerating(if (sample == 20) 3f else jitter, 9.8f, 0f, time))
            assertFalse(filter.rotating(if (sample == 20) 1.5f else jitter, 0f, 0f, time))
        }
    }

    @Test fun sustainedTurnDarkensAndStoppingClearsMotion() {
        val filter = CameraMotionFilter()
        repeat(7) { assertFalse(filter.rotating(0f, 1f, 0f, it * 20_000_000L)) }
        assertTrue(filter.rotating(0f, 1f, 0f, 140_000_000L))
        assertFalse(filter.rotating(0f, 0f, 0f, 160_000_000L))
    }
}
