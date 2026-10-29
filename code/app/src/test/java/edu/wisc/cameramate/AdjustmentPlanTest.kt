/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate

import edu.wisc.cameramate.domain.model.AdjustmentPlan
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AdjustmentPlanTest {

    private val valid = """
        {"version":1,
         "camera":{"zoomRatio":2.0,"exposureEv":-0.5,"focusDistanceDiopters":3.5},
         "image":{"saturation":1.1,"contrast":1.0,"brightness":0.05,"warmth":-0.2},
         "reason":"Closer framing, warmer tone."}
    """.trimIndent()

    private fun JSONObject.node(section: String?) = if (section == null) this else getJSONObject(section)

    /** Overwrites one field of [valid]; a null [section] targets the root object. */
    private fun variant(section: String?, key: String, value: Any?) = JSONObject(valid).also { it.node(section).put(key, value) }.toString()

    private fun without(section: String?, key: String) = JSONObject(valid).also { it.node(section).remove(key) }.toString()

    private fun rejected(vararg raws: String) = raws.forEach { raw ->
        try {
            AdjustmentPlan.parse(raw)
            fail("expected rejection of: $raw")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message?.isNotBlank() == true)
        }
    }

    @Test
    fun parsesValidPlan() {
        val plan = AdjustmentPlan.parse(valid)
        assertEquals(1, plan.version)
        assertEquals(2.0, plan.camera.zoomRatio, 0.0)
        assertEquals(-0.5, plan.camera.exposureEv, 0.0)
        assertEquals(3.5, plan.camera.focusDistanceDiopters!!, 0.0)
        assertEquals(1.1, plan.image.saturation, 0.0)
        assertEquals(-0.2, plan.image.warmth, 0.0)
        assertEquals("Closer framing, warmer tone.", plan.reason)
    }

    @Test
    fun acceptsNullFocusAndRoundTrips() {
        val plan = AdjustmentPlan.parse(variant("camera", "focusDistanceDiopters", JSONObject.NULL))
        assertNull(plan.camera.focusDistanceDiopters)
        assertEquals(plan, AdjustmentPlan.parse(plan.toJson().toString()))
    }

    @Test
    fun acceptsBoundariesAndIntegralVersionSpelling() {
        val plan = AdjustmentPlan.parse(variant("image", "brightness", 0.25))
        assertEquals(0.25, plan.image.brightness, 0.0)
        assertEquals(plan, AdjustmentPlan.parse(plan.toJson().toString()))
        // 1.0 in the raw JSON text is mathematically integral, so it is accepted.
        assertEquals(1, AdjustmentPlan.parse(valid.replace("\"version\":1", "\"version\":1.0")).version)
    }

    @Test
    fun rejectsMissingFields() = rejected(
        without(null, "version"),
        without(null, "camera"),
        without(null, "image"),
        without(null, "reason"),
        without("camera", "zoomRatio"),
        without("camera", "focusDistanceDiopters"),
        without("image", "warmth")
    )

    @Test
    fun rejectsUnknownKeys() = rejected(
        variant(null, "extra", 1),
        variant("camera", "iso", 100),
        variant("image", "sharpness", 1.0)
    )

    @Test
    fun rejectsWrongTypes() = rejected(
        variant("camera", "zoomRatio", "2.0"),
        variant("camera", "exposureEv", "0"),
        variant("image", "contrast", true),
        variant("image", "saturation", JSONObject.NULL),
        variant("camera", "focusDistanceDiopters", "3.5"),
        variant(null, "reason", 42)
    )

    @Test
    fun rejectsOutOfRangeValues() = rejected(
        variant("camera", "zoomRatio", 0.05), variant("camera", "zoomRatio", 20.5),
        variant("camera", "exposureEv", -6.5), variant("camera", "exposureEv", 6.5),
        variant("camera", "focusDistanceDiopters", -0.1), variant("camera", "focusDistanceDiopters", 100.5),
        variant("image", "saturation", -0.1), variant("image", "saturation", 2.1),
        variant("image", "contrast", 0.4), variant("image", "contrast", 1.6),
        variant("image", "brightness", -0.3), variant("image", "brightness", 0.3),
        variant("image", "warmth", -1.1), variant("image", "warmth", 1.1)
    )

    @Test
    fun rejectsNonIntegerVersion() = rejected(
        valid.replace("\"version\":1", "\"version\":1.1"),
        variant(null, "version", 2),
        variant(null, "version", "1"),
        variant(null, "version", true)
    )

    @Test
    fun rejectsBadReason() {
        rejected(variant(null, "reason", "   "), variant(null, "reason", ""), variant(null, "reason", "x".repeat(301)))
        assertEquals(300, AdjustmentPlan.parse(variant(null, "reason", "x".repeat(300))).reason.length)
    }

    @Test
    fun rejectsTrailingGarbageAndMalformedInput() = rejected(
        "$valid garbage",
        "$valid {}",
        valid.replace("-0.5", "NaN"),
        valid.replace("1.1", "1e999"),
        "",
        "[]",
        "null",
        """{"reason": "${"x".repeat(AdjustmentPlan.MAX_RAW_CHARS)}"}"""
    )

    @Test
    fun schemaDescribesStrictShape() {
        val schema = AdjustmentPlan.schema()
        assertFalse(schema.getBoolean("additionalProperties"))
        val required = schema.getJSONArray("required")
        assertEquals(
            listOf("version", "camera", "image", "reason"),
            (0 until required.length()).map { required.getString(it) }
        )
        val properties = schema.getJSONObject("properties")
        assertEquals(1, properties.getJSONObject("version").getJSONArray("enum").getInt(0))

        val camera = properties.getJSONObject("camera")
        assertFalse(camera.getBoolean("additionalProperties"))
        assertEquals(0.1, camera.getJSONObject("properties").getJSONObject("zoomRatio").getDouble("minimum"), 0.0)
        val focus = camera.getJSONObject("properties").getJSONObject("focusDistanceDiopters")
        assertEquals("number", focus.getJSONArray("type").getString(0))
        assertEquals("null", focus.getJSONArray("type").getString(1))
        assertEquals(100.0, focus.getDouble("maximum"), 0.0)

        val image = properties.getJSONObject("image")
        assertFalse(image.getBoolean("additionalProperties"))
        assertEquals(4, image.getJSONArray("required").length())
    }
}
