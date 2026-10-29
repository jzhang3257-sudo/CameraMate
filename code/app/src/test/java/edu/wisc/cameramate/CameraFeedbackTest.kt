/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate

import edu.wisc.cameramate.domain.logic.CameraFeedback
import edu.wisc.cameramate.domain.model.CameraAdjustments
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CameraFeedbackTest {
    private val neutral = CameraAdjustments(1.0, 0.0, null)

    @Test
    fun unchangedControlsAreNotReportedAsAnImprovement() {
        val text = CameraFeedback.describe(neutral, neutral, result("zoomRatio", "applied"))
        assertTrue(text.contains("No change"))
        assertFalse(text.contains("Framing changed"))
    }

    @Test
    fun quantizedDeviceValuesAreShownInsteadOfRequestedValues() {
        val results = result("zoomRatio", "applied").put(JSONObject().put("control", "exposureEv").put("status", "clamped_or_quantized"))
        val text = CameraFeedback.describe(neutral, CameraAdjustments(1.5, -0.67, null), results)
        assertTrue(text.contains("1.00x to 1.50x"))
        assertTrue(text.contains("0.00 EV to -0.67 EV"))
        assertTrue(text.contains("next shot"))
    }

    @Test
    fun failedOrSubmittedControlsNeverClaimConfirmedChanges() {
        for (status in listOf("failed", "unconfirmed", "unsupported", "submitted")) {
            val text = CameraFeedback.describe(neutral, neutral.copy(zoomRatio = 2.0), result("zoomRatio", status))
            assertFalse(text.contains("Framing changed"))
            assertTrue(text.contains("could not be confirmed"))
        }
    }

    private fun result(control: String, status: String) = JSONArray().put(JSONObject().put("control", control).put("status", status))
}
