/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.data.remote

import android.graphics.Bitmap
import edu.wisc.cameramate.BuildConfig
import edu.wisc.cameramate.data.ml.GemmaExplainer
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * Cloud explanation of a score (T-33) with Gemini through OpenRouter, the same route and key as AI Compose.
 * Used only after the user chose "Cloud" for AI tips; one photo (768 px JPEG) is uploaded per request.
 */
class CloudTipsClient(
    private val client: OkHttpClient = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS).callTimeout(40, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false).build(),
    private val baseUrl: String = BuildConfig.SERVICE_URL,
    private val key: String = BuildConfig.DEMO_API_KEY
) {
    /** True when this build has the OpenRouter route and a key. */
    val available: Boolean get() = baseUrl == DirectAiRequest.BASE_URL && key.isNotBlank()

    suspend fun explain(image: Bitmap, prompt: String): String {
        if (!available) throw IOException("Cloud AI tips are not set up in this build.")
        val jpeg = withContext(Dispatchers.Default) { GemmaExplainer.jpeg(image) }
        return DirectAiRequest.content(execute(DirectAiRequest.createTips(jpeg, prompt, key)))
    }

    /* Generated with the assistance of Anthropic Claude */
    /** Cloud score of [image] (T-38): composition, framing, a better view and tips from one Gemini answer. */
    suspend fun frame(image: Bitmap): edu.wisc.cameramate.domain.logic.ShotScoring.CloudView {
        if (!available) throw IOException("Cloud scoring is not set up in this build.")
        val jpeg = withContext(Dispatchers.Default) { GemmaExplainer.jpeg(image) }
        val content = DirectAiRequest.content(execute(DirectAiRequest.createFraming(jpeg, key)))
        return try {
            DirectAiRequest.parseFraming(content)
        } catch (e: Exception) {
            throw IOException("Cloud scoring returned an unusable answer.", e)
        }
    }

    private suspend fun execute(request: Request): String = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(IOException("Can't reach cloud AI. Check the network.", e))
            }

            override fun onResponse(call: Call, response: Response) {
                response.use {
                    val body = it.body?.string()
                    when {
                        !continuation.isActive -> Unit
                        !it.isSuccessful || body == null -> continuation.resumeWithException(IOException("Cloud AI answered HTTP ${it.code}."))
                        else -> continuation.resume(body)
                    }
                }
            }
        })
    }
}
