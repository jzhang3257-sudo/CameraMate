/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate.core.json

import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.StringReader
import java.math.BigDecimal
import org.json.JSONArray
import org.json.JSONObject

/** Identical strict parsing on JVM and Android: no comments, duplicates, or excessive nesting. */
object StrictJson {
    fun objectFrom(text: String): JSONObject = try {
        JsonReader(StringReader(text)).use { reader ->
            reader.strictness = Strictness.STRICT
            val value = read(reader, 0)
            require(reader.peek() == JsonToken.END_DOCUMENT) { "Trailing JSON content." }
            require(value is JSONObject) { "Expected a JSON object." }
            value
        }
    } catch (e: Exception) {
        throw IllegalArgumentException("Invalid JSON: ${e.message}", e)
    }

    private fun read(reader: JsonReader, depth: Int): Any {
        require(depth <= 8) { "JSON nesting is too deep." }
        return when (reader.peek()) {
            JsonToken.BEGIN_OBJECT -> {
                reader.beginObject()
                val keys = mutableSetOf<String>()
                val result = JSONObject()
                while (reader.hasNext()) {
                    val key = reader.nextName()
                    require(keys.add(key)) { "Duplicate JSON key: $key" }
                    result.put(key, read(reader, depth + 1))
                }
                reader.endObject()
                result
            }
            JsonToken.BEGIN_ARRAY -> {
                reader.beginArray()
                val result = JSONArray()
                while (reader.hasNext()) result.put(read(reader, depth + 1))
                reader.endArray()
                result
            }
            JsonToken.STRING -> reader.nextString()
            JsonToken.NUMBER -> BigDecimal(reader.nextString())
            JsonToken.BOOLEAN -> reader.nextBoolean()
            JsonToken.NULL -> {
                reader.nextNull()
                JSONObject.NULL
            }
            else -> throw IllegalArgumentException("Invalid JSON token.")
        }
    }
}
