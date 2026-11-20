/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate

import edu.wisc.cameramate.domain.logic.PhotoAspect
import org.junit.Assert.assertEquals
import org.junit.Test

class PhotoAspectTest {
    @Test fun tallPhoneUsesFullWidth() {
        assertEquals(1080 to 1440, PhotoAspect.fit(1080, 1850, false))
    }

    @Test fun heightConstrainedWindowAndRotatedJpegKeepTheRatio() {
        assertEquals(750 to 1000, PhotoAspect.fit(1080, 1001, false))
        assertEquals(4000 to 3000, PhotoAspect.fit(4001, 3001, true))
    }
}
