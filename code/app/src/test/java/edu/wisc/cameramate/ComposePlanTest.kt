/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate

import edu.wisc.cameramate.domain.model.ComposePlan
import edu.wisc.cameramate.domain.model.FocusPoint
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ComposePlanTest {

    private val valid = """
        {"version":1,"zoomRatio":1.8,"exposureEv":-0.4,
         "focusPoint":{"x":0.42,"y":0.58},
         "reason":"Subject centred, brighter exposure."}
    """.trimIndent()

    private fun JSONObject.node(section: String?) = if (section == null) this else getJSONObject(section)

    /** Overwrites one field of [valid]; a null [section] targets the root object. */
    private fun variant(section: String?, key: String, value: Any?) = JSONObject(valid).also { it.node(section).put(key, value) }.toString()

    private fun without(section: String?, key: String) = JSONObject(valid).also { it.node(section).remove(key) }.toString()

    private fun rejected(vararg raws: String) = raws.forEach { raw ->
        try {
            ComposePlan.parse(raw)
            fail("expected rejection of: $raw")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message?.isNotBlank() == true)
        }
    }

    @Test
    fun parsesValidPlan() {
        val plan = ComposePlan.parse(valid)
        assertEquals(1, plan.version)
        assertEquals(1.8, plan.zoomRatio, 0.0)
        assertEquals(-0.4, plan.exposureEv, 0.0)
        assertEquals(0.42, plan.focusPoint.x, 0.0)
        assertEquals(0.58, plan.focusPoint.y, 0.0)
        assertEquals("Subject centred, brighter exposure.", plan.reason)
    }

    @Test
    fun acceptsBoundariesAndRoundTrips() {
        val edge = JSONObject(valid).also { root ->
            root.put("zoomRatio", 20.0).put("exposureEv", 6.0).put("reason", "x".repeat(300))
            root.getJSONObject("focusPoint").put("x", 0.0).put("y", 1.0)
        }.toString()
        val plan = ComposePlan.parse(edge)
        assertEquals(20.0, plan.zoomRatio, 0.0)
        assertEquals(6.0, plan.exposureEv, 0.0)
        assertEquals(0.0, plan.focusPoint.x, 0.0)
        assertEquals(1.0, plan.focusPoint.y, 0.0)
        assertEquals(300, plan.reason.length)
        assertEquals(plan, ComposePlan.parse(plan.toJson().toString()))
        assertEquals(0.1, ComposePlan.parse(variant(null, "zoomRatio", 0.1)).zoomRatio, 0.0)
        assertEquals(-6.0, ComposePlan.parse(variant(null, "exposureEv", -6)).exposureEv, 0.0)
        // 1.0 in the raw JSON text is mathematically integral, so it is accepted.
        assertEquals(1, ComposePlan.parse(valid.replace("\"version\":1", "\"version\":1.0")).version)
    }

    @Test
    fun rejectsMissingFields() = rejected(
        without(null, "version"),
        without(null, "zoomRatio"),
        without(null, "exposureEv"),
        without(null, "focusPoint"),
        without(null, "reason"),
        without("focusPoint", "x"),
        without("focusPoint", "y")
    )

    @Test
    fun rejectsUnknownKeys() = rejected(
        variant(null, "extra", 1),
        variant(null, "image", JSONObject()),
        variant(null, "focusDistanceDiopters", 1.0),
        variant("focusPoint", "z", 0.5)
    )

    @Test
    fun rejectsWrongTypes() = rejected(
        variant(null, "zoomRatio", "1.8"),
        variant(null, "exposureEv", "0"),
        variant(null, "exposureEv", true),
        variant(null, "zoomRatio", JSONObject.NULL),
        variant(null, "focusPoint", JSONObject.NULL),
        variant(null, "focusPoint", 0.5),
        variant("focusPoint", "x", "0.42"),
        variant("focusPoint", "y", JSONObject.NULL),
        variant(null, "reason", 42)
    )

    @Test
    fun rejectsOutOfRangeValues() = rejected(
        variant(null, "zoomRatio", 0.05),
        variant(null, "zoomRatio", 20.5),
        variant(null, "exposureEv", -6.5),
        variant(null, "exposureEv", 6.5),
        variant("focusPoint", "x", -0.1),
        variant("focusPoint", "x", 1.1),
        variant("focusPoint", "y", -0.0001),
        variant("focusPoint", "y", 1.0001)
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
        assertEquals(300, ComposePlan.parse(variant(null, "reason", "x".repeat(300))).reason.length)
    }

    @Test
    fun rejectsDuplicateKeys() = rejected(
        valid.replace("\"zoomRatio\":1.8", "\"zoomRatio\":1.8,\"zoomRatio\":1.9"),
        valid.replace("\"x\":0.42", "\"x\":0.42,\"x\":0.5"),
        valid.replace("\"reason\"", "\"reason\":\"dup\",\"reason\"")
    )

    @Test
    fun rejectsTrailingGarbageAndMalformedInput() = rejected(
        "$valid garbage",
        "$valid {}",
        valid.replace("-0.4", "NaN"),
        valid.replace("1.8", "1e999"),
        valid.replace("0.42", "1e999"),
        "",
        "[]",
        "null",
        """{"reason": "${"x".repeat(ComposePlan.MAX_RAW_CHARS)}"}"""
    )

    @Test
    fun focusPointIsValueSemantics() {
        assertEquals(FocusPoint(0.25, 0.75), FocusPoint(0.25, 0.75))
        val plan = ComposePlan.parse(valid)
        val json = plan.toJson()
        assertEquals(1, json.getInt("version"))
        assertEquals(1.8, json.getDouble("zoomRatio"), 0.0)
        assertEquals(0.42, json.getJSONObject("focusPoint").getDouble("x"), 0.0)
        assertEquals(0.58, json.getJSONObject("focusPoint").getDouble("y"), 0.0)
    }

    @Test
    fun schemaDescribesStrictShape() {
        val schema = ComposePlan.schema()
        assertFalse(schema.getBoolean("additionalProperties"))
        val required = schema.getJSONArray("required")
        assertEquals(
            listOf("version", "zoomRatio", "exposureEv", "focusPoint", "reason"),
            (0 until required.length()).map { required.getString(it) }
        )
        val properties = schema.getJSONObject("properties")
        assertEquals(1, properties.getJSONObject("version").getJSONArray("enum").getInt(0))
        assertEquals(0.1, properties.getJSONObject("zoomRatio").getDouble("minimum"), 0.0)
        assertEquals(20.0, properties.getJSONObject("zoomRatio").getDouble("maximum"), 0.0)
        assertEquals(-6.0, properties.getJSONObject("exposureEv").getDouble("minimum"), 0.0)
        assertEquals(6.0, properties.getJSONObject("exposureEv").getDouble("maximum"), 0.0)
        assertEquals(300, properties.getJSONObject("reason").getInt("maxLength"))

        val point = properties.getJSONObject("focusPoint")
        assertFalse(point.getBoolean("additionalProperties"))
        assertEquals(2, point.getJSONArray("required").length())
        assertEquals(1.0, point.getJSONObject("properties").getJSONObject("y").getDouble("maximum"), 0.0)
    }
}
