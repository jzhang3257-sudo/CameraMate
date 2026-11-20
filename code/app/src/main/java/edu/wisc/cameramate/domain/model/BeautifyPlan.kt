/* Generated with the assistance of DeepSeek */
package edu.wisc.cameramate.domain.model

import edu.wisc.cameramate.core.json.StrictJson
import java.math.BigDecimal
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * A committed, on-device beauty edit. It records only the normalized face boxes and the strength,
 * never a photo hash or raw pixels, so it can be restored without exposing the image.
 */
data class BeautifyPlan(
    val strength: Double,
    val faces: List<NormalizedBox>,
    val detector: String,
    val algorithm: String = ALGORITHM,
    val originalPreserved: Boolean = true
) {
    fun toJson(): JSONObject {
        val faceArray = JSONArray()
        for (face in faces) {
            faceArray.put(
                JSONObject()
                    .put("x", face.left)
                    .put("y", face.top)
                    .put("w", face.width)
                    .put("h", face.height)
            )
        }
        return JSONObject()
            .put("version", VERSION)
            .put("strength", strength)
            .put("faceCount", faces.size)
            .put("faces", faceArray)
            .put("detector", detector)
            .put("algorithm", algorithm)
            .put("originalPreserved", originalPreserved)
    }

    companion object {
        const val VERSION = 1
        const val MAX_RAW_CHARS = 16 * 1024
        const val ALGORITHM = "beautify-hybrid-v1"
        const val REGION_ALGORITHM = "beautify-region-ai-v1"
        const val FAL_ALGORITHM = "beautify-fal-nano-v1"
        private val ROOT_KEYS = setOf("version", "strength", "faceCount", "faces", "detector", "algorithm", "originalPreserved")
        private val FACE_KEYS = setOf("x", "y", "w", "h")

        fun parse(raw: String): BeautifyPlan {
            require(raw.isNotBlank() && raw.length <= MAX_RAW_CHARS) { "Invalid beauty plan size." }
            try {
                val root = StrictJson.objectFrom(raw)
                exact(root, ROOT_KEYS)
                val version = root.get("version")
                require(version is Number && BigDecimal(version.toString()).compareTo(BigDecimal.ONE) == 0) {
                    "Unsupported beauty plan version."
                }
                val strength = root.get("strength")
                require(strength is Number && strength.toDouble().isFinite()) { "Beauty strength must be finite." }
                val strengthValue = strength.toDouble()
                require(strengthValue in 0.0..1.0) { "Beauty strength must be within 0..1." }
                val faceCount = root.get("faceCount")
                require(faceCount is Number && faceCount.toDouble().isFinite()) { "faceCount must be a number." }
                val count = faceCount.toDouble()
                require(count >= 0.0 && count <= 8.0 && count % 1.0 == 0.0) { "faceCount must be a whole number in 0..8." }
                val array = root.getJSONArray("faces")
                require(array.length() == count.toInt()) { "faceCount does not match faces." }
                val faces = (0 until array.length()).map { index ->
                    val item = array.getJSONObject(index)
                    exact(item, FACE_KEYS)
                    val x = number(item, "x")
                    val y = number(item, "y")
                    val width = number(item, "w")
                    val height = number(item, "h")
                    require(width > 0.0 && height > 0.0) { "Face boxes must have a positive size." }
                    require(x + width <= 1.000001 && y + height <= 1.000001) { "Face boxes must stay inside the frame." }
                    NormalizedBox(x, y, (x + width).coerceAtMost(1.0), (y + height).coerceAtMost(1.0))
                }
                val detector = text(root, "detector")
                val algorithm = text(root, "algorithm")
                val preserved = root.get("originalPreserved")
                require(preserved is Boolean && preserved) { "The beauty plan must preserve the original." }
                return BeautifyPlan(strengthValue, faces, detector, algorithm, true)
            } catch (e: JSONException) {
                throw IllegalArgumentException("Invalid beauty JSON.", e)
            }
        }

        private fun exact(node: JSONObject, keys: Set<String>) {
            require(node.keys().asSequence().toSet() == keys) { "Unexpected beauty fields." }
        }

        private fun number(node: JSONObject, key: String): Double {
            val value = node.get(key)
            require(value is Number && value.toDouble().isFinite()) { "$key must be finite." }
            val result = value.toDouble()
            require(result in 0.0..1.0) { "$key must be within 0..1." }
            return result
        }

        private fun text(node: JSONObject, key: String): String {
            val value = node.get(key)
            require(value is String && value.isNotBlank() && value.length <= 80) { "$key must be a short non-blank string." }
            return value
        }
    }
}
