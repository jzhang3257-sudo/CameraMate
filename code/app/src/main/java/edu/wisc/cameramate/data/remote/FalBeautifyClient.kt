/* Generated with the assistance of DeepSeek */
package edu.wisc.cameramate.data.remote

import edu.wisc.cameramate.BuildConfig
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
 * fal Nano Banana edit: the cloud returns one beautified image, the phone downloads it and keeps
 * the original. The key must be supplied by the debug secret/backend, never hard-coded.
 */
class FalBeautifyClient(
    private val client: OkHttpClient = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS).callTimeout(120, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false).build(),
    private val apiKey: String = BuildConfig.FAL_KEY
) {
    suspend fun beautify(jpeg: ByteArray): ByteArray {
        if (apiKey.isBlank()) throw IOException("AI Beautify needs a configured fal credential.")
        require(jpeg.size <= 3 * 1024 * 1024) { "Photo is too large to analyze." }
        val dataUrl = "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(jpeg)
        val payload = JSONObject()
            .put("prompt", PROMPT)
            .put("image_urls", org.json.JSONArray().put(dataUrl))
            .put("num_images", 1)
            .put("output_format", "jpeg")
            .put("aspect_ratio", "auto")
            .put("safety_tolerance", "4")
        val request = Request.Builder().url("https://fal.run/fal-ai/nano-banana/edit")
            .header("Authorization", "Key $apiKey")
            .post(payload.toString().toRequestBody("application/json".toMediaType())).build()
        val result = execute(request, MAX_JSON)
        val url = try {
            JSONObject(String(result, Charsets.UTF_8)).getJSONArray("images").getJSONObject(0).getString("url")
        } catch (e: Exception) {
            throw IOException("AI Beautify returned an unusable result.", e)
        }
        return download(url)
    }

    private suspend fun download(url: String): ByteArray {
        val request = Request.Builder().url(url).get().build()
        return execute(request, MAX_IMAGE)
    }

    private suspend fun execute(request: Request, limit: Int): ByteArray = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) {
                    continuation.resumeWithException(IOException("Can't reach AI Beautify. Check the network and try again.", e))
                }
            }

            override fun onResponse(call: Call, response: Response) {
                response.use {
                    try {
                        if (!it.isSuccessful) {
                            android.util.Log.w("CameraMateBeautify", "fal HTTP ${it.code}")
                            throw IOException("AI Beautify is temporarily unavailable.")
                        }
                        val body = it.body ?: throw IOException("AI Beautify returned an empty result.")
                        val bytes = body.bytes()
                        if (bytes.size > limit) throw IOException("AI Beautify returned an oversized result.")
                        if (continuation.isActive) continuation.resume(bytes)
                    } catch (e: Exception) {
                        if (continuation.isActive) continuation.resumeWithException(e)
                    }
                }
            }
        })
    }

    companion object {
        private const val MAX_JSON = 64 * 1024
        private const val MAX_IMAGE = 12 * 1024 * 1024
        const val PROMPT = "Professional beauty-camera portrait retouch of exactly the same person: " +
            "even skin tone, gently smooth pores and blemishes, subtle natural whitening, soft rosy lips, " +
            "bright eyes, light natural makeup. Preserve the exact identity, facial structure, hairstyle, " +
            "clothing, background, lighting and camera angle. Photorealistic, natural skin texture, " +
            "no face reshaping, no new person, no text."
    }
}
