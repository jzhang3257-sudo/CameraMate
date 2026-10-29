/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate.domain.model

import edu.wisc.cameramate.core.json.StrictJson
import java.math.BigDecimal
import org.json.JSONException
import org.json.JSONObject

/** Camera controls: zoom factor, exposure compensation in EV, optional diopter focus. */
data class CameraAdjustments(val zoomRatio: Double, val exposureEv: Double, val focusDistanceDiopters: Double?)

/** Post-capture colour adjustments. */
data class ImageAdjustments(val saturation: Double, val contrast: Double, val brightness: Double, val warmth: Double)

/**
 * Strictly parsed adjustment plan (schema version 1); see [parse] for the accepted contract.
 * All validation failures surface as [IllegalArgumentException].
 */
data class AdjustmentPlan(
    val version: Int,
    val camera: CameraAdjustments,
    val image: ImageAdjustments,
    val reason: String
) {
    fun toJson(): JSONObject = JSONObject()
        .put("version", version)
        .put(
            "camera",
            JSONObject().put("zoomRatio", camera.zoomRatio).put("exposureEv", camera.exposureEv)
                .put("focusDistanceDiopters", camera.focusDistanceDiopters ?: JSONObject.NULL)
        )
        .put(
            "image",
            JSONObject().put("saturation", image.saturation).put("contrast", image.contrast)
                .put("brightness", image.brightness).put("warmth", image.warmth)
        )
        .put("reason", reason)

    companion object {
        const val MAX_RAW_CHARS = 64 * 1024
        private val PLAN_KEYS = setOf("version", "camera", "image", "reason")
        private val CAMERA_KEYS = setOf("zoomRatio", "exposureEv", "focusDistanceDiopters")
        private val IMAGE_KEYS = setOf("saturation", "contrast", "brightness", "warmth")

        private const val SCHEMA_JSON = """
{
  "${'$'}schema": "http://json-schema.org/draft-07/schema#", "title": "AdjustmentPlan",
  "type": "object", "additionalProperties": false,
  "required": ["version", "camera", "image", "reason"],
  "properties": {
    "version": {"type": "integer", "enum": [1]},
    "camera": {"type": "object", "additionalProperties": false,
      "required": ["zoomRatio", "exposureEv", "focusDistanceDiopters"],
      "properties": {
        "zoomRatio": {"type": "number", "minimum": 0.1, "maximum": 20},
        "exposureEv": {"type": "number", "minimum": -6, "maximum": 6},
        "focusDistanceDiopters": {"type": ["number", "null"], "minimum": 0, "maximum": 100}}},
    "image": {"type": "object", "additionalProperties": false,
      "required": ["saturation", "contrast", "brightness", "warmth"],
      "properties": {
        "saturation": {"type": "number", "minimum": 0, "maximum": 2},
        "contrast": {"type": "number", "minimum": 0.5, "maximum": 1.5},
        "brightness": {"type": "number", "minimum": -0.25, "maximum": 0.25},
        "warmth": {"type": "number", "minimum": -1, "maximum": 1}}},
    "reason": {"type": "string", "minLength": 1, "maxLength": 300}
  }
}
"""

        /** JSON Schema (draft-07) for photo adjustment responses. */
        fun schema(): JSONObject = JSONObject(SCHEMA_JSON)

        fun parse(raw: String): AdjustmentPlan {
            require(raw.isNotBlank()) { "plan is empty" }
            require(raw.length <= MAX_RAW_CHARS) { "plan exceeds 64KB" }
            return try {
                val root = StrictJson.objectFrom(raw)
                readPlan(root)
            } catch (e: JSONException) {
                throw IllegalArgumentException("malformed plan JSON: ${e.message}", e)
            }
        }

        private fun readPlan(root: JSONObject): AdjustmentPlan {
            requireObject(root, "plan", PLAN_KEYS)
            val version = root.opt("version")
            // Numeric only; 1 and 1.0 are both fine, 1.1 and strings/booleans are not.
            require(version is Number) { "version must be a number" }
            require(BigDecimal(version.toString()).compareTo(BigDecimal.ONE) == 0) { "unsupported version: $version" }
            return AdjustmentPlan(
                version = 1,
                camera = readCamera(root.opt("camera")),
                image = readImage(root.opt("image")),
                reason = readReason(root.opt("reason"))
            )
        }

        private fun readCamera(raw: Any?): CameraAdjustments {
            val node = requireObject(raw, "camera", CAMERA_KEYS)
            val focusRaw = node.opt("focusDistanceDiopters")
            val focus = if (focusRaw == JSONObject.NULL) null else number(node, "camera", "focusDistanceDiopters", 0.0, 100.0)
            return CameraAdjustments(
                zoomRatio = number(node, "camera", "zoomRatio", 0.1, 20.0),
                exposureEv = number(node, "camera", "exposureEv", -6.0, 6.0),
                focusDistanceDiopters = focus
            )
        }

        private fun readImage(raw: Any?): ImageAdjustments {
            val node = requireObject(raw, "image", IMAGE_KEYS)
            return ImageAdjustments(
                saturation = number(node, "image", "saturation", 0.0, 2.0),
                contrast = number(node, "image", "contrast", 0.5, 1.5),
                brightness = number(node, "image", "brightness", -0.25, 0.25),
                warmth = number(node, "image", "warmth", -1.0, 1.0)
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
