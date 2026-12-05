/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.data.ml

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import androidx.core.graphics.scale
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import com.google.ai.edge.litertlm.SamplerConfig
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * Runs Gemma 4 E2B on the phone with LiteRT-LM (T-33) to explain a score in words. The image never leaves the
 * device. The engine is loaded on first use (several seconds) and kept until [close]; GPU is tried first, then CPU.
 */
class GemmaExplainer(private val store: GemmaModelStore, private val cacheDir: String) {
    private val mutex = Mutex()
    private var engine: Engine? = null

    /** Sends [image] and [prompt] to the model and returns its whole answer; cancelling stops the model. */
    suspend fun explain(image: Bitmap, prompt: String): String = withContext(Dispatchers.Default) {
        mutex.withLock {
            check(store.isReady()) { "The on-device AI model is not downloaded." }
            val jpeg = jpeg(image)
            val model = engine ?: open().also { engine = it }
            withTimeout(TIMEOUT_MS) { ask(model, jpeg, prompt) }
        }
    }

    private suspend fun ask(model: Engine, jpeg: ByteArray, prompt: String): String {
        val config = ConversationConfig(samplerConfig = SamplerConfig(topK = 40, topP = 0.95, temperature = 0.4))
        val conversation = model.createConversation(config)
        return try {
            suspendCancellableCoroutine { continuation ->
                val answer = StringBuilder()
                continuation.invokeOnCancellation { runCatching { conversation.cancelProcess() } }
                conversation.sendMessageAsync(
                    Message.of(Content.ImageBytes(jpeg), Content.Text(prompt)),
                    object : MessageCallback {
                        override fun onMessage(message: Message) {
                            answer.append(message.toString())
                        }

                        override fun onDone() {
                            if (continuation.isActive) continuation.resume(answer.toString())
                        }

                        override fun onError(throwable: Throwable) {
                            if (continuation.isActive) continuation.resumeWithException(throwable)
                        }
                    }
                )
            }
        } finally {
            conversation.close()
        }
    }

    private fun open(): Engine {
        val path = store.modelFile.absolutePath
        for (backend in listOf("GPU", "CPU")) {
            val config = EngineConfig(
                modelPath = path,
                backend = if (backend == "GPU") Backend.GPU() else Backend.CPU(),
                visionBackend = if (backend == "GPU") Backend.GPU() else Backend.CPU(),
                maxNumImages = 1,
                cacheDir = cacheDir
            )
            val created = Engine(config)
            try {
                created.initialize()
                Log.i(TAG, "Gemma loaded on $backend")
                return created
            } catch (e: Exception) {
                Log.w(TAG, "Gemma could not load on $backend: ${e.message}")
                runCatching { created.close() }
            }
        }
        error("On-device AI could not start on this phone.")
    }

    /** Frees the model's memory; the next [explain] loads it again. */
    suspend fun close() = mutex.withLock {
        engine?.let { runCatching { it.close() } }
        engine = null
    }

    companion object {
        private const val TAG = "CameraMateGemma"
        private const val TIMEOUT_MS = 90_000L
        private const val IMAGE_EDGE = 768
        private const val JPEG_QUALITY = 88

        /** The image sent to a model: longest edge [IMAGE_EDGE] px, JPEG. Shared by the cloud client. */
        fun jpeg(image: Bitmap): ByteArray {
            val factor = IMAGE_EDGE.toDouble() / max(image.width, image.height)
            val small = if (factor < 1) image.scale((image.width * factor).roundToInt(), (image.height * factor).roundToInt()) else image
            return try {
                ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }.toByteArray()
            } finally {
                if (small !== image) small.recycle()
            }
        }

        /** Phones under this much RAM (as Android reports it) are not offered the model; Google lists 8 GB phones. */
        private const val MIN_RAM_BYTES = 5_500_000_000L

        fun deviceCanRun(context: Context): Boolean {
            val memory = ActivityManager.MemoryInfo()
            (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(memory)
            return memory.totalMem >= MIN_RAM_BYTES
        }
    }
}

/** One explainer and model store per process. */
object GemmaExplainers {
    @Volatile private var store: GemmaModelStore? = null

    @Volatile private var explainer: GemmaExplainer? = null

    fun store(context: Context): GemmaModelStore = store ?: synchronized(this) {
        store ?: GemmaModelStore(java.io.File(context.applicationContext.filesDir, "models")).also { store = it }
    }

    fun get(context: Context): GemmaExplainer = explainer ?: synchronized(this) {
        explainer ?: GemmaExplainer(store(context), context.applicationContext.cacheDir.path).also { explainer = it }
    }

    /* Generated with the assistance of Anthropic Claude */
    /** Frees a loaded model, which holds a few GB, without creating an explainer that was never used (T-36). */
    suspend fun release() {
        explainer?.close()
    }
}
