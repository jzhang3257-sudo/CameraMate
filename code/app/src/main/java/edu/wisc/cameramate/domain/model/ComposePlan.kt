/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate.domain.model

import edu.wisc.cameramate.core.json.StrictJson
import java.math.BigDecimal
import org.json.JSONException
import org.json.JSONObject

/** Normalized view coordinate in [0,1]; the same coordinate space as the preview and bitmap. */
data class FocusPoint(val x: Double, val y: Double)

/** Pre-capture settings. Subject coordinates drive autofocus; lens distance is not estimated. */
data class ComposePlan(
    val version: Int,
    val zoomRatio: Double,
    val exposureEv: Double,
    val focusPoint: FocusPoint,
    val reason: String
) {
    fun toJson(): JSONObject = JSONObject()
        .put("version", version)
        .put("zoomRatio", zoomRatio)
        .put("exposureEv", exposureEv)
        .put("focusPoint", JSONObject().put("x", focusPoint.x).put("y", focusPoint.y))
        .put("reason", reason)

    companion object {
        const val MAX_RAW_CHARS = 64 * 1024
        private val PLAN_KEYS = setOf("version", "zoomRatio", "exposureEv", "focusPoint", "reason")
        private val POINT_KEYS = setOf("x", "y")

        private const val SCHEMA_JSON = """
{
  "${'$'}schema": "http://json-schema.org/draft-07/schema#", "title": "ComposePlan",
  "type": "object", "additionalProperties": false,
  "required": ["version", "zoomRatio", "exposureEv", "focusPoint", "reason"],
  "properties": {
    "version": {"type": "integer", "enum": [1]},
    "zoomRatio": {"type": "number", "minimum": 0.1, "maximum": 20},
    "exposureEv": {"type": "number", "minimum": -6, "maximum": 6},
    "focusPoint": {"type": "object", "additionalProperties": false,
      "required": ["x", "y"],
      "properties": {
        "x": {"type": "number", "minimum": 0, "maximum": 1},
        "y": {"type": "number", "minimum": 0, "maximum": 1}}},
    "reason": {"type": "string", "minLength": 1, "maxLength": 300}
  }
}
"""

        /** JSON Schema (draft-07) for composition responses. */
        fun schema(): JSONObject = JSONObject(SCHEMA_JSON)

        fun parse(raw: String): ComposePlan {
            require(raw.isNotBlank()) { "plan is empty" }
            require(raw.length <= MAX_RAW_CHARS) { "plan exceeds 64KB" }
            return try {
                readPlan(StrictJson.objectFrom(raw))
            } catch (e: JSONException) {
                throw IllegalArgumentException("malformed plan JSON: ${e.message}", e)
            }
        }

        private fun readPlan(root: JSONObject): ComposePlan {
            requireObject(root, "plan", PLAN_KEYS)
            val version = root.opt("version")
            // Numeric only; 1 and 1.0 are both fine, 1.1 and strings/booleans are not.
            require(version is Number) { "version must be a number" }
            require(BigDecimal(version.toString()).compareTo(BigDecimal.ONE) == 0) { "unsupported version: $version" }
            return ComposePlan(
                version = 1,
                zoomRatio = number(root, "plan", "zoomRatio", 0.1, 20.0),
                exposureEv = number(root, "plan", "exposureEv", -6.0, 6.0),
                focusPoint = readPoint(root.opt("focusPoint")),
                reason = readReason(root.opt("reason"))
            )
        }

        private fun readPoint(raw: Any?): FocusPoint {
            val node = requireObject(raw, "focusPoint", POINT_KEYS)
            return FocusPoint(
                x = number(node, "focusPoint", "x", 0.0, 1.0),
                y = number(node, "focusPoint", "y", 0.0, 1.0)
            )
        }

        private fun readReason(raw: Any?): String {
            require(raw is String) { "reason must be a string" }
            require(raw.trim().isNotEmpty()) { "reason must be non-blank" }
            require(raw.length <= 300) { "reason exceeds 300 characters" }
            return raw
        }

        private fun requireObject(raw: Any?, path: String, keys: Set<String>): JSONObject {
            require(raw is JSONObject) { "$path must be an object" }
            for (key in raw.keys()) require(key in keys) { "unknown key: $path.$key" }
            // opt() is null only when the key is absent; explicit JSON null becomes JSONObject.NULL.
            for (key in keys) require(raw.opt(key) != null) { "missing key: $path.$key" }
            return raw
        }

        private fun number(node: JSONObject, path: String, key: String, min: Double, max: Double): Double {
            val raw = node.opt(key)
            require(raw is Number) { "$path.$key must be a number" }
            val value = raw.toDouble()
            require(value.isFinite()) { "$path.$key must be finite" }
            val decimal = BigDecimal(raw.toString())
            require(decimal >= BigDecimal.valueOf(min) && decimal <= BigDecimal.valueOf(max)) { "$path.$key must be within $min..$max" }
            return value
        }
    }
}
