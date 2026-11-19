/* Generated with the assistance of DeepSeek */
package edu.wisc.cameramate.data.remote

import edu.wisc.cameramate.BuildConfig
import edu.wisc.cameramate.domain.model.BeautifyAdvice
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

/**
 * Cloud planner for AI Beautify. It sends one bounded preview and receives only a [BeautifyAdvice]
 * JSON (regions + strengths); no image is returned, and the phone renders the result locally.
 */
class BeautifyAdviceClient(
    private val client: OkHttpClient = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS).callTimeout(40, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false).build(),
    private val baseUrl: String = BuildConfig.SERVICE_URL,
    private val demoApiKey: String = BuildConfig.DEMO_API_KEY
) {
    suspend fun analyze(jpeg: ByteArray): BeautifyAdvice {
        if (baseUrl == DirectAiRequest.BASE_URL) {
            if (demoApiKey.isBlank()) throw IOException("AI Beautify needs a configured AI credential.")
            val request = DirectAiRequest.createBeautifyAdvice(jpeg, demoApiKey)
            return parse(DirectAiRequest.content(execute(request)))
        }
        if (baseUrl.isBlank()) throw IOException("AI Beautify analysis is unavailable in this build.")
        val body = JSONObject().put("image", Base64.getEncoder().encodeToString(jpeg)).put("mode", "photo_only")
        val request = Request.Builder().url("${baseUrl}v1/beautify-advice")
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        return parse(execute(request))
    }

    private fun parse(raw: String): BeautifyAdvice = try {
        BeautifyAdvice.parse(raw)
    } catch (e: IllegalArgumentException) {
        throw IOException("AI Beautify returned unusable face regions. Try again.", e)
    }

    private suspend fun execute(request: Request): String = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) {
                    continuation.resumeWithException(IOException("Can't reach AI Beautify analysis. Check the network and try again.", e))
                }
            }

            override fun onResponse(call: Call, response: Response) {
                response.use {
                    try {
                        if (!it.isSuccessful) {
                            android.util.Log.w("CameraMateBeautify", "Advice HTTP ${it.code}")
                            throw IOException(serviceError(it.code))
                        }
                        val input = it.body?.byteStream() ?: throw IOException("AI Beautify returned an empty answer.")
                        val output = ByteArrayOutputStream()
                        val buffer = ByteArray(4096)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            if (output.size() + count > BeautifyAdvice.MAX_RAW_CHARS) throw IOException("AI Beautify returned an invalid answer.")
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
        429 -> "AI Beautify is busy. Try again in a moment."
        413 -> "This photo is too large to analyze. Choose a smaller image."
        else -> "AI Beautify is temporarily unavailable. Your photo is safe."
    }
}
