/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate

import edu.wisc.cameramate.core.json.StrictJson
import edu.wisc.cameramate.domain.model.AdjustmentPlan
import org.junit.Assert.assertThrows
import org.junit.Test

class StrictJsonTest {
    @Test
    fun rejectsNonJsonSyntaxDuplicatesAndExcessiveNesting() {
        listOf(
            "{unquoted:1}", "{'single':1}", "{\"x\":.5}", "{\"x\":NaN}",
            "{\"x\":1,\"x\":2}", "{} /* comment */", "{}\u0000{}", "{} {}",
            "{\"x\":" + "[".repeat(10) + "0" + "]".repeat(10) + "}"
        ).forEach { value -> assertThrows(IllegalArgumentException::class.java) { StrictJson.objectFrom(value) } }
    }

    @Test
    fun rejectsRoundedOutOfRangeNumbers() {
        val raw = """{"version":1,"camera":{"zoomRatio":1,"exposureEv":0,"focusDistanceDiopters":null},
            "image":{"saturation":1,"contrast":1,"brightness":0.25000000000000000001,"warmth":0},"reason":"Test"}"""
        assertThrows(IllegalArgumentException::class.java) { AdjustmentPlan.parse(raw) }
        assertThrows(IllegalArgumentException::class.java) {
            AdjustmentPlan.parse(raw.replace("\"version\":1", "\"version\":1.000000000000000001").replace("0.25000000000000000001", "0"))
        }
    }
}
