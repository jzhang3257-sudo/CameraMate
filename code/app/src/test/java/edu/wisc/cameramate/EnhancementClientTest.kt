/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate

import edu.wisc.cameramate.data.remote.EnhancementClient
import edu.wisc.cameramate.domain.model.ComposePlan
import edu.wisc.cameramate.domain.model.FocusPoint
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** In-memory HTTP boundary tests: no sockets, credentials, or paid model calls. */
class EnhancementClientTest {
    private fun plan(): String = JSONObject(checkNotNull(javaClass.getResource("/openrouter-success.json")).readText())
        .getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")

    private fun response(request: Request, body: String, code: Int = 200): Response = Response.Builder()
        .request(request).protocol(Protocol.HTTP_1_1).code(code).message("Test")
        .body(body.toResponseBody("application/json".toMediaType())).build()

    @Test
    fun sendsOnlyImageModeAndCapabilitiesWithoutProviderSecrets() = runBlocking {
        val captured = AtomicReference<Request>()
        val client = OkHttpClient.Builder().addInterceptor {
            captured.set(it.request())
            response(it.request(), plan())
        }.build()
        try {
            val result = EnhancementClient(client, "https://service.test/").analyze(byteArrayOf(1, 2, 3), JSONObject(), true)
            assertEquals(0.05, result.image.brightness, 0.0)
            val request = captured.get()
            assertEquals("/v1/enhance", request.url.encodedPath)
            assertNull(request.header("Authorization"))
            val buffer = Buffer()
            checkNotNull(request.body).writeTo(buffer)
            val body = JSONObject(buffer.readUtf8())
            assertEquals(setOf("image", "mode", "capabilities"), body.keys().asSequence().toSet())
            assertEquals("photo_only", body.getString("mode"))
            assertEquals("AQID", body.getString("image"))
        } finally {
            client.dispatcher.executorService.shutdownNow()
        }
    }

    @Test
    fun compositionUsesSeparateEndpointAndCameraContract() = runBlocking {
        val captured = AtomicReference<Request>()
        val expected = ComposePlan(1, 2.0, -0.5, FocusPoint(0.6, 0.4), "Frame the subject and protect highlights.")
        val client = OkHttpClient.Builder().addInterceptor {
            captured.set(it.request())
            response(it.request(), expected.toJson().toString())
        }.build()
        try {
            val result = EnhancementClient(client, "https://service.test/").compose(byteArrayOf(1), JSONObject().put("zoomCurrent", 1))
            assertEquals(expected, result)
            assertEquals("/v1/compose", captured.get().url.encodedPath)
            assertNull(captured.get().header("Authorization"))
            val buffer = Buffer()
            checkNotNull(captured.get().body).writeTo(buffer)
            assertEquals("camera", JSONObject(buffer.readUtf8()).getString("mode"))
        } finally {
            client.dispatcher.executorService.shutdownNow()
        }
    }

    @Test
    fun doesNotExposeProviderErrorsToUsers() = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor { response(it.request(), "secret provider key invalid", 503) }.build()
        try {
            val error = runCatching { EnhancementClient(client, "https://service.test/").analyze(byteArrayOf(1), JSONObject(), false) }
                .exceptionOrNull()
            assertTrue(error is java.io.IOException)
            assertFalse(error?.message.orEmpty().contains("secret"))
        } finally {
            client.dispatcher.executorService.shutdownNow()
        }
    }

    @Test
    fun rejectsMalformedPlanBeforeApplyingAnything() = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor { response(it.request(), "{\"version\":1,\"version\":2}") }.build()
        try {
            val error = runCatching { EnhancementClient(client, "https://service.test/").analyze(byteArrayOf(1), JSONObject(), true) }
                .exceptionOrNull()
            assertTrue(error is java.io.IOException)
            assertTrue(error?.message.orEmpty().contains("reliable edit"))
        } finally {
            client.dispatcher.executorService.shutdownNow()
        }
    }

    @Test
    fun cancellationCancelsServiceRequest() = runBlocking {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val call = AtomicReference<okhttp3.Call>()
        val client = OkHttpClient.Builder().addInterceptor {
            call.set(it.call())
            entered.countDown()
            release.await(5, TimeUnit.SECONDS)
            response(it.request(), plan())
        }.build()
        try {
            val operation = async(kotlinx.coroutines.Dispatchers.Default) {
                EnhancementClient(client, "https://service.test/").analyze(byteArrayOf(1), JSONObject(), true)
            }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            operation.cancelAndJoin()
            assertTrue(call.get().isCanceled())
        } finally {
            release.countDown()
            client.dispatcher.executorService.shutdown()
        }
    }
}
