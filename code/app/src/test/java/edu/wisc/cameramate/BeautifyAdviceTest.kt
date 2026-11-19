/* Generated with the assistance of DeepSeek */
package edu.wisc.cameramate

import edu.wisc.cameramate.domain.model.BeautifyAdvice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BeautifyAdviceTest {
    private val valid = """
        {"version":1,
         "facePolygon":[{"x":0.2,"y":0.2},{"x":0.8,"y":0.2},{"x":0.8,"y":0.8},{"x":0.2,"y":0.8}],
         "smoothingRegions":[
           {"name":"forehead","polygon":[{"x":0.3,"y":0.2},{"x":0.7,"y":0.2},{"x":0.7,"y":0.32},{"x":0.3,"y":0.32}],"strength":0.35,"feather":0.15,"texture":0.8},
           {"name":"leftCheek","polygon":[{"x":0.2,"y":0.4},{"x":0.45,"y":0.4},{"x":0.45,"y":0.65},{"x":0.2,"y":0.65}],"strength":0.65,"feather":0.2,"texture":0.55},
           {"name":"rightCheek","polygon":[{"x":0.55,"y":0.4},{"x":0.8,"y":0.4},{"x":0.8,"y":0.65},{"x":0.55,"y":0.65}],"strength":0.65,"feather":0.2,"texture":0.55},
           {"name":"chin","polygon":[{"x":0.35,"y":0.65},{"x":0.65,"y":0.65},{"x":0.6,"y":0.8},{"x":0.4,"y":0.8}],"strength":0.45,"feather":0.2,"texture":0.7}
         ],
         "protectRegions":[
           {"name":"eyes","polygon":[{"x":0.28,"y":0.4},{"x":0.72,"y":0.4},{"x":0.72,"y":0.52},{"x":0.28,"y":0.52}]},
           {"name":"lips","polygon":[{"x":0.4,"y":0.62},{"x":0.6,"y":0.62},{"x":0.6,"y":0.72},{"x":0.4,"y":0.72}]}
         ],
         "blemishes":[{"box":{"x":0.32,"y":0.48,"w":0.04,"h":0.04},"strength":0.6}],
         "global":{"whitening":0.4,"lipColor":0.5,"eyeBrightening":0.4,"blush":0.3,"faceSlim":0.3,"eyeEnlarge":0.3},
         "reason":"Even the skin tone and keep the eyes and background natural."}
    """.trimIndent()

    @Test fun validAdviceRoundTrips() {
        val advice = BeautifyAdvice.parse(valid)
        assertEquals(4, advice.smoothingRegions.size)
        assertEquals(2, advice.protectRegions.size)
        assertEquals(1, advice.blemishes.size)
        assertEquals(0.4, advice.whitening, 0.0001)
        assertEquals(advice, BeautifyAdvice.parse(advice.toJson().toString()))
    }

    @Test fun strictRangesAndFieldsAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { BeautifyAdvice.parse(valid.replace("\"strength\":0.65", "\"strength\":1.4")) }
        assertThrows(IllegalArgumentException::class.java) { BeautifyAdvice.parse(valid.replace("\"version\":1", "\"version\":2")) }
        assertThrows(IllegalArgumentException::class.java) { BeautifyAdvice.parse(valid.replace("\"texture\":0.8", "\"texture\":0.8,\"extra\":1")) }
        assertThrows(IllegalArgumentException::class.java) { BeautifyAdvice.parse(valid.replace("\"strength\":0.35", "\"strength\":0.35,\"strength\":0.2")) }
        assertThrows(IllegalArgumentException::class.java) { BeautifyAdvice.parse(valid.replace("\"smoothingRegions\":[", "\"smoothingRegions\":[\n{\"name\":\"bad\",\"polygon\":[{\"x\":0.1,\"y\":0.1}],\"strength\":0.2,\"feather\":0.1,\"texture\":0.5},")) }
        assertThrows(IllegalArgumentException::class.java) { BeautifyAdvice.parse(valid.replace("\"x\":0.2", "\"x\":1.2")) }
        assertThrows(IllegalArgumentException::class.java) { BeautifyAdvice.parse("x".repeat(BeautifyAdvice.MAX_RAW_CHARS + 1)) }
    }

    @Test fun schemaIsJsonSchema() {
        val schema = BeautifyAdvice.schema()
        assertEquals("object", schema.getString("type"))
        assertTrue(schema.getJSONObject("properties").has("smoothingRegions"))
        assertTrue(schema.getJSONObject("properties").has("protectRegions"))
    }
}
