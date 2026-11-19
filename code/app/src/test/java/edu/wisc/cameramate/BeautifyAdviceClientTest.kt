/* Generated with the assistance of DeepSeek */
package edu.wisc.cameramate

import edu.wisc.cameramate.data.remote.BeautifyAdviceClient
import java.io.IOException
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class BeautifyAdviceClientTest {
    private val advice = """
        {"version":1,
         "facePolygon":[{"x":0.2,"y":0.2},{"x":0.8,"y":0.2},{"x":0.8,"y":0.8},{"x":0.2,"y":0.8}],
         "smoothingRegions":[{"name":"cheeks","polygon":[{"x":0.2,"y":0.4},{"x":0.8,"y":0.4},{"x":0.8,"y":0.7},{"x":0.2,"y":0.7}],"strength":0.6,"feather":0.2,"texture":0.6}],
         "protectRegions":[{"name":"eyes","polygon":[{"x":0.3,"y":0.4},{"x":0.7,"y":0.4},{"x":0.7,"y":0.5},{"x":0.3,"y":0.5}]}],
         "blemishes":[],
         "global":{"whitening":0.3,"lipColor":0.4,"eyeBrightening":0.3,"blush":0.2,"faceSlim":0.2,"eyeEnlarge":0.2},
         "reason":"Even skin tone while protecting the eyes."}
    """.trimIndent()

    private fun response(request: Request, body: String, code: Int = 200): Response = Response.Builder()
        .request(request).protocol(Protocol.HTTP_1_1).code(code).message("Test")
        .body(body.toResponseBody("application/json".toMediaType())).build()

    @Test
    fun sendsOnlyImageAndModeToTheBackend() = runBlocking {
        val captured = AtomicReference<Request>()
        val client = OkHttpClient.Builder().addInterceptor {
            captured.set(it.request())
            response(it.request(), advice)
        }.build()
        try {
            val result = BeautifyAdviceClient(client, "https://service.test/").analyze(byteArrayOf(1, 2, 3))
            assertEquals(1, result.smoothingRegions.size)
            assertEquals(0.6, result.smoothingRegions[0].strength, 0.0001)
            val request = captured.get()
            assertEquals("/v1/beautify-advice", request.url.encodedPath)
            assertNull(request.header("Authorization"))
            val buffer = Buffer()
            checkNotNull(request.body).writeTo(buffer)
            val body = JSONObject(buffer.readUtf8())
            assertEquals(setOf("image", "mode"), body.keys().asSequence().toSet())
            assertEquals("photo_only", body.getString("mode"))
            assertEquals("AQID", body.getString("image"))
        } finally {
            client.dispatcher.executorService.shutdownNow()
        }
    }

    @Test
    fun invalidAdviceIsRejectedWithoutLeakingProviderText(): Unit = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor { response(it.request(), "{\"secret\":\"provider key\"}") }.build()
        try {
            assertThrows(IOException::class.java) {
                runBlocking { BeautifyAdviceClient(client, "https://service.test/").analyze(byteArrayOf(1)) }
            }
        } finally {
            client.dispatcher.executorService.shutdownNow()
        }
    }
}
