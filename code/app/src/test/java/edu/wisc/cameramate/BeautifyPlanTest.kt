/* Generated with the assistance of DeepSeek */
package edu.wisc.cameramate

import edu.wisc.cameramate.domain.model.BeautifyPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BeautifyPlanTest {
    private val valid = """
        {"version":1,"strength":0.55,"faceCount":1,
         "faces":[{"x":0.31,"y":0.18,"w":0.38,"h":0.46}],
         "detector":"yunet-2023mar","algorithm":"beautify-hybrid-v1","originalPreserved":true}
    """.trimIndent()

    @Test
    fun validPlanRoundTrips() {
        val plan = BeautifyPlan.parse(valid)
        assertEquals(0.55, plan.strength, 0.0001)
        assertEquals(1, plan.faces.size)
        assertEquals(0.31, plan.faces.single().left, 0.0001)
        val parsed = BeautifyPlan.parse(plan.toJson().toString())
        assertEquals(plan, parsed)
    }

    @Test
    fun noFacePlanIsValid() {
        val plan = BeautifyPlan.parse(
            """{"version":1,"strength":0.35,"faceCount":0,"faces":[],"detector":"skin-mask","algorithm":"beautify-hybrid-v1","originalPreserved":true}"""
        )
        assertTrue(plan.faces.isEmpty())
    }

    @Test
    fun strictFieldsAndRangesAreRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            BeautifyPlan.parse(valid.replace("\"version\":1", "\"version\":2"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            BeautifyPlan.parse(valid.replace("\"strength\":0.55", "\"strength\":1.2"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            BeautifyPlan.parse(valid.replace("\"faceCount\":1", "\"faceCount\":2"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            BeautifyPlan.parse(valid.replace("\"w\":0.38", "\"w\":0"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            BeautifyPlan.parse(valid.replace("\"x\":0.31", "\"x\":0.8"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            BeautifyPlan.parse(valid.replace("\"detector\":\"yunet-2023mar\",", ""))
        }
        assertThrows(IllegalArgumentException::class.java) {
            BeautifyPlan.parse(valid.replace("\"originalPreserved\":true", "\"originalPreserved\":false"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            BeautifyPlan.parse(valid.replace("\"algorithm\":\"beautify-hybrid-v1\"", "\"algorithm\":\"beautify-hybrid-v1\",\"extra\":1"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            BeautifyPlan.parse(valid.replace("\"strength\":0.55", "\"strength\":0.55,\"strength\":0.4"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            BeautifyPlan.parse(valid.replace("\"strength\":0.55", "\"strength\":1e999"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            BeautifyPlan.parse("x".repeat(BeautifyPlan.MAX_RAW_CHARS + 1))
        }
    }
}
