/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate

import edu.wisc.cameramate.domain.model.EnhancementRules
import edu.wisc.cameramate.domain.model.EnhancementSet
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class EnhancementSetTest {
    private fun json() = JSONObject(checkNotNull(javaClass.getResource("/enhancement-success.json")).readText())
    private fun reject(json: String) { assertThrows(IllegalArgumentException::class.java) { EnhancementSet.parse(json) } }
    @Test fun roundTripAndCanonicalOrder() {
        val result = EnhancementSet.parse(json().toString())
        assertEquals(EnhancementRules.styles, result.variants.map { it.style })
        assertEquals(result, EnhancementSet.parse(result.toJson().toString()))
    }
    @Test fun allInclusiveBoundariesAndOutsideValues() {
        EnhancementRules.styles.forEachIndexed { i, style ->
            EnhancementRules.parameters.forEach { key ->
                val (low, high) = EnhancementRules.bounds(style, key)
                listOf(low, high).forEach { value ->
                    val data = json(); data.getJSONArray("variants").getJSONObject(i).getJSONObject("image").put(key, value)
                    EnhancementSet.parse(data.toString())
                }
                listOf(low - 0.000001, high + 0.000001).forEach { value ->
                    val data = json(); data.getJSONArray("variants").getJSONObject(i).getJSONObject("image").put(key, value)
                    reject(data.toString())
                }
            }
        }
    }
    @Test fun rejectsWrongTypesVersionCameraDuplicateAndMissingStyles() {
        reject(json().put("version", "1").toString())
        reject(json().put("version", 2).toString())
        reject(json().put("camera", JSONObject()).toString())
        val duplicate = json(); duplicate.getJSONArray("variants").getJSONObject(1).put("style", "natural"); reject(duplicate.toString())
        val missing = json(); missing.getJSONArray("variants").remove(0); reject(missing.toString())
        val blank = json(); blank.getJSONArray("variants").getJSONObject(0).put("reason", " "); reject(blank.toString())
        val long = json(); long.getJSONArray("variants").getJSONObject(0).put("reason", "a".repeat(301)); reject(long.toString())
        val string = json(); string.getJSONArray("variants").getJSONObject(0).getJSONObject("image").put("saturation", "1.1"); reject(string.toString())
        reject(json().toString().replace("\"version\":1", "\"version\":1,\"version\":1"))
    }
    @Test fun schemaAndPromptUseEveryStyleRange() {
        val choices = EnhancementRules.schema().getJSONObject("properties").getJSONObject("variants").getJSONObject("items").getJSONArray("anyOf")
        EnhancementRules.styles.forEachIndexed { index, style ->
            EnhancementRules.parameters.forEach { key ->
                val (low, high) = EnhancementRules.bounds(style, key)
                val property = choices.getJSONObject(index).getJSONObject("properties").getJSONObject("image").getJSONObject("properties").getJSONObject(key)
                assertEquals(low, property.getDouble("minimum"), 0.0)
                assertEquals(high, property.getDouble("maximum"), 0.0)
                assertTrue(EnhancementRules.prompt().contains("$key=$low..$high"))
            }
        }
    }
}
