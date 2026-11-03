/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate.data.remote

import edu.wisc.cameramate.BuildConfig
import edu.wisc.cameramate.domain.model.AdjustmentPlan
import edu.wisc.cameramate.domain.model.EnhancementSet
import edu.wisc.cameramate.domain.model.ComposePlan
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject

/** Student demo can call OpenRouter directly; production builds retain the backend transport. */
class EnhancementClient(
    private val client: OkHttpClient = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(100, TimeUnit.SECONDS).callTimeout(110, TimeUnit.SECONDS).retryOnConnectionFailure(false).build(),
    private val baseUrl: String = BuildConfig.SERVICE_URL,
    private val demoApiKey: String = BuildConfig.DEMO_API_KEY
) {
    /** One attempt only. The state holder owns the shared protocol/render repair budget. */
    suspend fun analyze(jpeg: ByteArray, repair: Boolean = false): EnhancementSet {
        if (baseUrl == DirectAiRequest.BASE_URL) {
            return try { EnhancementSet.parse(direct(jpeg, JSONObject(), false, repair)) }
            catch (e: org.json.JSONException) { throw IllegalArgumentException("Invalid enhancement response", e) }
        }
        if (baseUrl.isBlank()) throw IOException("Photo enhancement is not available in this build.")
        val body = JSONObject().put("image", Base64.getEncoder().encodeToString(jpeg))
            .put("mode", "photo_only").put("capabilities", JSONObject()).put("repair", repair)
        val request = Request.Builder().url("${baseUrl}v1/enhance")
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        return EnhancementSet.parse(execute(request))
    }

    suspend fun compose(jpeg: ByteArray, capabilities: JSONObject): ComposePlan {
        if (baseUrl == DirectAiRequest.BASE_URL) {
            val plan = ComposePlan.parse(direct(jpeg, capabilities, true))
            DirectAiRequest.validateComposition(plan, capabilities)
            return plan
        }
        if (baseUrl.isBlank()) throw IOException("AI composition is unavailable in this build.")
        val body = JSONObject().put("image", Base64.getEncoder().encodeToString(jpeg))
            .put("mode", "camera").put("capabilities", capabilities)
        val request = Request.Builder().url("${baseUrl}v1/compose")
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        return try {
            ComposePlan.parse(execute(request))
        } catch (e: IllegalArgumentException) {
            throw IOException("Couldn't prepare reliable camera settings.", e)
        }
    }

    private suspend fun direct(jpeg: ByteArray, capabilities: JSONObject, composition: Boolean, repair: Boolean = false): String {
        if (demoApiKey.isBlank()) throw IOException("This demo build has no AI credential.")
        val request = DirectAiRequest.create(jpeg, capabilities, composition, demoApiKey, repair)
        return DirectAiRequest.content(execute(request, 256 * 1024))
    }

    private suspend fun execute(request: Request, maxBytes: Int = AdjustmentPlan.MAX_RAW_CHARS): String = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(IOException("Can't reach photo enhancement. Please try again later.", e))
            }
            override fun onResponse(call: Call, response: Response) {
                response.use {
                    try {
                        if (it.code == 502 && it.body?.string()?.contains("invalid_enhancement") == true) throw IllegalArgumentException("Invalid enhancement response")
                        if (!it.isSuccessful) throw IOException(serviceError(it.code))
                        val input = it.body?.byteStream() ?: throw IOException("Photo enhancement returned an empty result.")
                        val output = ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            if (output.size() + count > maxBytes) throw IOException("Photo enhancement returned an invalid result.")
                            output.write(buffer, 0, count)
                        }
                        if (continuation.isActive) continuation.resume(output.toString("UTF-8"))
                    } catch (e: Exception) {
                        if (continuation.isActive) continuation.resumeWithException(e)
                    }
                }
            }
        })
    }

    private fun serviceError(code: Int) = when (code) {
        429 -> "Photo enhancement is busy. Try again in a moment."
        413 -> "This photo is too large to enhance. Choose a smaller image."
        else -> "Photo enhancement is temporarily unavailable. Your photo is safe."
    }
}
