/* Generated with the assistance of DeepSeek */
package edu.wisc.cameramate.domain.model

import edu.wisc.cameramate.core.json.StrictJson
import java.math.BigDecimal
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** One soft polygon where the AI recommends smoothing, with a per-region strength and texture keep. */
data class SmoothingRegion(
    val name: String,
    val points: List<FocusPoint>,
    val strength: Double,
    val feather: Double,
    val texture: Double
)

/** A polygon the local renderer must leave almost untouched (eyes, brows, lips, hair, glasses). */
data class ProtectRegion(val name: String, val points: List<FocusPoint>)

/** A small blemish box; the local renderer can apply extra smoothing there. */
data class BlemishBox(val box: NormalizedBox, val strength: Double)

/**
 * The cloud planner's answer. It contains regions and strengths only, never pixels or model images;
 * [edu.wisc.cameramate.image.BeautifyPipeline] rasterizes these into soft masks and renders locally.
 */
data class BeautifyAdvice(
    val smoothingRegions: List<SmoothingRegion>,
    val protectRegions: List<ProtectRegion>,
    val blemishes: List<BlemishBox>,
    val facePolygon: List<FocusPoint>?,
    val whitening: Double,
    val lipColor: Double,
    val eyeBrightening: Double,
    val blush: Double,
    val faceSlim: Double,
    val eyeEnlarge: Double,
    val reason: String
) {
    fun toJson(): JSONObject {
        val regions = JSONArray()
        for (region in smoothingRegions) {
            regions.put(
                JSONObject()
                    .put("name", region.name)
                    .put("polygon", points(region.points))
                    .put("strength", region.strength)
                    .put("feather", region.feather)
                    .put("texture", region.texture)
            )
        }
        val protect = JSONArray()
        for (region in protectRegions) {
            protect.put(JSONObject().put("name", region.name).put("polygon", points(region.points)))
        }
        val blemishArray = JSONArray()
        for (blemish in blemishes) {
            blemishArray.put(
                JSONObject()
                    .put("box", JSONObject().put("x", blemish.box.left).put("y", blemish.box.top)
                        .put("w", blemish.box.width).put("h", blemish.box.height))
                    .put("strength", blemish.strength)
            )
        }
        return JSONObject()
            .put("version", VERSION)
            .put("smoothingRegions", regions)
            .put("protectRegions", protect)
            .put("blemishes", blemishArray)
            .put("global", JSONObject()
                .put("whitening", whitening)
                .put("lipColor", lipColor)
                .put("eyeBrightening", eyeBrightening)
                .put("blush", blush)
                .put("faceSlim", faceSlim)
                .put("eyeEnlarge", eyeEnlarge))
            .put("reason", reason)
            .apply { if (facePolygon != null) put("facePolygon", points(facePolygon)) }
    }

    companion object {
        const val VERSION = 1
        const val MAX_RAW_CHARS = 32 * 1024
        private val ROOT_KEYS = setOf(
            "version", "smoothingRegions", "protectRegions", "blemishes", "facePolygon", "global", "reason"
        )
        private val GLOBAL_KEYS = setOf("whitening", "lipColor", "eyeBrightening", "blush", "faceSlim", "eyeEnlarge")
        private val REGION_KEYS = setOf("name", "polygon", "strength", "feather", "texture")
        private val PROTECT_KEYS = setOf("name", "polygon")
        private val BLEMISH_KEYS = setOf("box", "strength")
        private val BOX_KEYS = setOf("x", "y", "w", "h")

        fun parse(raw: String): BeautifyAdvice {
            require(raw.isNotBlank() && raw.length <= MAX_RAW_CHARS) { "Invalid beauty advice size." }
            try {
                val root = StrictJson.objectFrom(raw)
                exact(root, ROOT_KEYS, allowMissing = setOf("facePolygon"))
                val version = root.get("version")
                require(version is Number && BigDecimal(version.toString()).compareTo(BigDecimal.ONE) == 0) {
                    "Unsupported beauty advice version."
                }
                val smoothing = array(root, "smoothingRegions", 1, 8).map { item ->
                    val node = item as? JSONObject ?: throw IllegalArgumentException("Smoothing region must be an object.")
                    exact(node, REGION_KEYS)
                    SmoothingRegion(
                        name = name(node),
                        points = polygon(node.getJSONArray("polygon")),
                        strength = number(node, "strength", 0.0, 1.0),
                        feather = number(node, "feather", 0.0, 0.6),
                        texture = number(node, "texture", 0.0, 1.0)
                    )
                }
                val protect = array(root, "protectRegions", 0, 8).map { item ->
                    val node = item as? JSONObject ?: throw IllegalArgumentException("Protect region must be an object.")
                    exact(node, PROTECT_KEYS)
                    ProtectRegion(name(node), polygon(node.getJSONArray("polygon")))
                }
                val blemishes = array(root, "blemishes", 0, 16).map { item ->
                    val node = item as? JSONObject ?: throw IllegalArgumentException("Blemish must be an object.")
                    exact(node, BLEMISH_KEYS)
                    val box = node.getJSONObject("box")
                    exact(box, BOX_KEYS)
                    val x = number(box, "x", 0.0, 1.0)
                    val y = number(box, "y", 0.0, 1.0)
                    val w = number(box, "w", 0.001, 1.0)
                    val h = number(box, "h", 0.001, 1.0)
                    require(x + w <= 1.000001 && y + h <= 1.000001) { "Blemish box outside frame." }
                    BlemishBox(NormalizedBox(x, y, (x + w).coerceAtMost(1.0), (y + h).coerceAtMost(1.0)), number(node, "strength", 0.0, 1.0))
                }
                val facePolygon = if (root.has("facePolygon")) polygon(root.getJSONArray("facePolygon")) else null
                val global = root.getJSONObject("global")
                exact(global, GLOBAL_KEYS)
                val advice = BeautifyAdvice(
                    smoothingRegions = smoothing,
                    protectRegions = protect,
                    blemishes = blemishes,
                    facePolygon = facePolygon,
                    whitening = number(global, "whitening", 0.0, 1.0),
                    lipColor = number(global, "lipColor", 0.0, 1.0),
                    eyeBrightening = number(global, "eyeBrightening", 0.0, 1.0),
                    blush = number(global, "blush", 0.0, 1.0),
                    faceSlim = number(global, "faceSlim", 0.0, 1.0),
                    eyeEnlarge = number(global, "eyeEnlarge", 0.0, 1.0),
                    reason = text(root, "reason", 300)
                )
                return advice
            } catch (e: JSONException) {
                throw IllegalArgumentException("Invalid beauty advice JSON.", e)
            }
        }

        /** JSON Schema for OpenRouter structured output. Coordinates are normalized to 0..1. */
        fun schema(): JSONObject {
            fun point() = JSONObject().put("type", "object").put("additionalProperties", false)
                .put("required", JSONArray(listOf("x", "y")))
                .put("properties", JSONObject().put("x", number()).put("y", number()))
            fun polygon() = JSONObject().put("type", "array").put("items", point())
            fun region() = JSONObject().put("type", "object").put("additionalProperties", false)
                .put("required", JSONArray(listOf("name", "polygon", "strength", "feather", "texture")))
                .put("properties", JSONObject()
                    .put("name", JSONObject().put("type", "string"))
                    .put("polygon", polygon())
                    .put("strength", number()).put("feather", number()).put("texture", number()))
            fun protect() = JSONObject().put("type", "object").put("additionalProperties", false)
                .put("required", JSONArray(listOf("name", "polygon")))
                .put("properties", JSONObject()
                    .put("name", JSONObject().put("type", "string"))
                    .put("polygon", polygon()))
            fun blemish() = JSONObject().put("type", "object").put("additionalProperties", false)
                .put("required", JSONArray(listOf("box", "strength")))
                .put("properties", JSONObject()
                    .put("box", JSONObject().put("type", "object").put("additionalProperties", false)
                        .put("required", JSONArray(listOf("x", "y", "w", "h")))
                        .put("properties", JSONObject().put("x", number()).put("y", number())
                            .put("w", number()).put("h", number())))
                    .put("strength", number()))
            return JSONObject().put("type", "object").put("additionalProperties", false)
                .put("required", JSONArray(listOf("version", "facePolygon", "smoothingRegions", "protectRegions", "blemishes", "global", "reason")))
                .put("properties", JSONObject()
                    .put("version", JSONObject().put("type", "integer").put("enum", JSONArray(listOf(1))))
                    .put("smoothingRegions", JSONObject().put("type", "array").put("items", region()))
                    .put("protectRegions", JSONObject().put("type", "array").put("items", protect()))
                    .put("blemishes", JSONObject().put("type", "array").put("items", blemish()))
                    .put("facePolygon", polygon())
                    .put("global", JSONObject().put("type", "object").put("additionalProperties", false)
                        .put("required", JSONArray(GLOBAL_KEYS.toList()))
                        .put("properties", JSONObject()
                            .put("whitening", number()).put("lipColor", number())
                            .put("eyeBrightening", number()).put("blush", number())
                            .put("faceSlim", number()).put("eyeEnlarge", number())))
                    .put("reason", JSONObject().put("type", "string")))
        }

        private fun number() = JSONObject().put("type", "number")
        private fun points(list: List<FocusPoint>) = JSONArray(list.map { JSONObject().put("x", it.x).put("y", it.y) })
        private fun exact(node: JSONObject, keys: Set<String>, allowMissing: Set<String> = emptySet()) {
            val actual = node.keys().asSequence().toSet()
            require(actual == keys || (actual + allowMissing) == keys || actual == keys - allowMissing) { "Unexpected beauty advice fields." }
        }
        private fun array(root: JSONObject, key: String, min: Int, max: Int): List<Any> {
            val array = root.getJSONArray(key)
            require(array.length() in min..max) { "$key count outside $min..$max." }
            return (0 until array.length()).map { array.get(it) }
        }
        private fun polygon(array: JSONArray): List<FocusPoint> {
            require(array.length() in 3..32) { "Polygon must have 3..32 points." }
            return (0 until array.length()).map { index ->
                val node = array.getJSONObject(index)
                exact(node, setOf("x", "y"))
                FocusPoint(number(node, "x", 0.0, 1.0), number(node, "y", 0.0, 1.0))
            }
        }
        private fun number(node: JSONObject, key: String, min: Double, max: Double): Double {
            val value = node.get(key)
            require(value is Number && value.toDouble().isFinite()) { "$key must be finite." }
            val result = value.toDouble()
            require(result in min..max) { "$key outside $min..$max." }
            return result
        }
        private fun name(node: JSONObject): String = text(node, "name", 40)
        private fun text(node: JSONObject, key: String, max: Int): String {
            val value = node.get(key)
            require(value is String && value.isNotBlank() && value.length <= max) { "$key must be a short string." }
            return value
        }
    }
}
