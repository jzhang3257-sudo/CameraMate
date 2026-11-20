/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate

import edu.wisc.cameramate.data.remote.DirectAiRequest
import edu.wisc.cameramate.data.remote.EnhancementClient
import edu.wisc.cameramate.domain.model.AdjustmentPlan
import edu.wisc.cameramate.domain.model.CameraAdjustments
import edu.wisc.cameramate.domain.model.ComposePlan
import edu.wisc.cameramate.domain.model.FocusPoint
import edu.wisc.cameramate.domain.model.ImageAdjustments
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DirectAiRequestTest {
    private val caps = JSONObject().put("zoomMin", 0.6).put("zoomMax", 10).put("exposureMinEv", -3).put("exposureMaxEv", 3)
    private val plan = ComposePlan(1, 1.5, 0.5, FocusPoint(0.6, 0.5), "Frame the subject.")
    private fun envelope(finish: String = "stop") = JSONObject().put(
        "choices",
        JSONArray().put(
            JSONObject().put("finish_reason", finish).put("message", JSONObject().put("content", plan.toJson().toString()))
        )
    ).toString()

    @Test
    fun directCompositionUsesHttpsAndValidatesProviderEnvelope() = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor {
            val request = it.request()
            assertEquals("https://openrouter.ai/api/v1/chat/completions", request.url.toString())
            assertEquals("Bearer test-demo-key", request.header("Authorization"))
            val buffer = Buffer()
            checkNotNull(request.body).writeTo(buffer)
            val body = JSONObject(buffer.readUtf8())
            assertTrue(body.getString("model").startsWith("google/gemini-2.5-flash"))
            assertTrue(body.getJSONObject("response_format").getJSONObject("json_schema").getBoolean("strict"))
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(envelope().toResponseBody()).build()
        }.build()
        try {
            assertEquals(plan, EnhancementClient(client, DirectAiRequest.BASE_URL, "test-demo-key").compose(byteArrayOf(1), caps))
        } finally {
            client.dispatcher.executorService.shutdownNow()
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun truncatedAnswersAreRejected() {
        DirectAiRequest.content(envelope("length"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun outOfDeviceBoundsAreRejected() {
        DirectAiRequest.validateComposition(plan.copy(zoomRatio = 11.0), caps)
    }

    @Test
    fun photoPromptAndSchemaUseSharedStyleRules() {
        val request = DirectAiRequest.create(byteArrayOf(1), caps, false, "test")
        val buffer = Buffer()
        checkNotNull(request.body).writeTo(buffer)
        val body = JSONObject(buffer.readUtf8())
        val prompt = body.getJSONArray("messages").getJSONObject(0).getJSONArray("content").getJSONObject(0).getString("text")
        assertTrue(prompt.contains("cinematic"))
        assertFalse(prompt.contains(">=0.25"))
        val schema = body.getJSONObject("response_format").getJSONObject("json_schema").getJSONObject("schema")
        assertEquals(setOf("version", "variants"), schema.getJSONObject("properties").keys().asSequence().toSet())
        DirectAiRequest.validatePhoto(edu.wisc.cameramate.domain.model.EnhancementSet.parse(checkNotNull(javaClass.getResource("/enhancement-success.json")).readText()))
    }
}
