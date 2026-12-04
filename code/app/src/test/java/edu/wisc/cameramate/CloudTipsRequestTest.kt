/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate

import edu.wisc.cameramate.data.remote.DirectAiRequest
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** T-30: the cloud tips request sends one JPEG and the prompt to the pinned model over HTTPS. */
class CloudTipsRequestTest {
    @Test
    fun requestCarriesModelPromptAndImage() {
        val request = DirectAiRequest.createTips(byteArrayOf(1, 2, 3), "Give tips", "key")
        assertEquals("https", request.url.scheme)
        assertEquals("Bearer key", request.header("Authorization"))
        val body = JSONObject(Buffer().also { request.body!!.writeTo(it) }.readUtf8())
        assertEquals(DirectAiRequest.TIPS_MODEL, body.getString("model"))
        val parts = body.getJSONArray("messages").getJSONObject(0).getJSONArray("content")
        assertEquals("Give tips", parts.getJSONObject(0).getString("text"))
        assertTrue(parts.getJSONObject(1).getJSONObject("image_url").getString("url").startsWith("data:image/jpeg;base64,"))
    }

    @Test
    fun oversizedImageIsRefused() {
        assertThrows(IllegalArgumentException::class.java) {
            DirectAiRequest.createTips(ByteArray(2 * 1024 * 1024 + 1), "Give tips", "key")
        }
    }
}
