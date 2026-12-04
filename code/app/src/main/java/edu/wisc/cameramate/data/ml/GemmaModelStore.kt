/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.data.ml

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** Where a model download is, reported while it runs. */
sealed interface ModelProgress {
    data class Downloading(val bytes: Long, val total: Long) : ModelProgress
    data class Verifying(val bytes: Long, val total: Long) : ModelProgress
}

/**
 * Keeps the on-device Gemma model (T-30) in app-private storage. The file is only downloaded after the user agrees,
 * from the model's official Hugging Face page, pinned to the same commit Google's AI Edge Gallery app uses, and it is
 * used only after its SHA-256 matches the published one. Nothing about the user is sent: it is a plain file download.
 * An interrupted download continues from where it stopped.
 */
class GemmaModelStore(
    private val dir: File,
    private val spec: Spec = Spec.GEMMA_4_E2B,
    private val client: OkHttpClient = OkHttpClient()
) {
    /** One downloadable model file and the values it must match. */
    data class Spec(val fileName: String, val url: String, val size: Long, val sha256: String) {
        companion object {
            /**
             * Gemma 4 E2B for LiteRT-LM (Apache-2.0): text and image input. URL, size and SHA-256 are from
             * huggingface.co/litert-community/gemma-4-E2B-it-litert-lm at the commit listed in Google's AI Edge
             * Gallery model allowlist (model_allowlists/1_0_23.json).
             */
            val GEMMA_4_E2B = Spec(
                fileName = "gemma-4-E2B-it.litertlm",
                url = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/" +
                    "6e5c4f1e395deb959c494953478fa5cec4b8008f/gemma-4-E2B-it.litertlm",
                size = 2_588_147_712L,
                sha256 = "181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c"
            )
        }
    }

    val modelFile: File get() = File(dir, spec.fileName)
    val size: Long get() = spec.size
    private val partFile get() = File(dir, spec.fileName + ".part")

    /** Written only after the hash matched, so the 2.6 GB file is not re-hashed on every launch. */
    private val verifiedMarker get() = File(dir, spec.fileName + ".verified")

    fun isReady(): Boolean = modelFile.length() == spec.size && verifiedMarker.readTextOrNull() == spec.sha256

    /** Bytes already on disk from an earlier, interrupted download. */
    fun downloadedBytes(): Long = if (isReady()) spec.size else partFile.length()

    /** True when the rest of the download fits with [MARGIN_BYTES] to spare. */
    fun hasSpaceFor(): Boolean {
        dir.mkdirs()
        return dir.usableSpace >= spec.size - partFile.length() + MARGIN_BYTES
    }

    /**
     * Downloads (or continues) the model, then checks its size and SHA-256. A file that does not match is deleted
     * and an [IOException] is thrown, so a damaged or altered file is never loaded. Cancel the coroutine to stop.
     */
    suspend fun download(onProgress: (ModelProgress) -> Unit) = withContext(Dispatchers.IO) {
        if (isReady()) return@withContext
        check(dir.isDirectory || dir.mkdirs()) { "Can't create the model folder." }
        if (partFile.length() > spec.size) partFile.delete()
        if (partFile.length() < spec.size) fetch(onProgress)
        onProgress(ModelProgress.Verifying(0, spec.size))
        val hash = sha256(partFile) { onProgress(ModelProgress.Verifying(it, spec.size)) }
        if (partFile.length() != spec.size || hash != spec.sha256) {
            partFile.delete()
            throw IOException("The downloaded model did not match its published checksum and was deleted.")
        }
        modelFile.delete()
        if (!partFile.renameTo(modelFile)) throw IOException("Can't save the model file.")
        verifiedMarker.writeText(spec.sha256)
    }

    private suspend fun fetch(onProgress: (ModelProgress) -> Unit) {
        val have = partFile.length()
        val request = Request.Builder().url(spec.url).apply { if (have > 0) header("Range", "bytes=$have-") }.build()
        val done = client.newCall(request).execute().use { response ->
            val body = response.body?.takeIf { response.isSuccessful }
                ?: throw IOException("Model download failed (HTTP ${response.code}).")
            // A full (200) answer to a Range request means the server sent the whole file: start over.
            val start = if (response.code == HTTP_PARTIAL) have else 0L
            RandomAccessFile(partFile, "rw").use { out ->
                out.setLength(start)
                out.seek(start)
                body.byteStream().use { input -> copy(input, out, start, onProgress) }
            }
        }
        if (done != spec.size) throw IOException("Model download stopped early; it will continue next time.")
    }

    /** Appends [input] to [out] from [start]; returns the file length reached. */
    private suspend fun copy(input: java.io.InputStream, out: RandomAccessFile, start: Long, onProgress: (ModelProgress) -> Unit): Long {
        val buffer = ByteArray(BUFFER)
        var done = start
        var reported = start
        while (true) {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            val n = input.read(buffer)
            if (n < 0) return done
            out.write(buffer, 0, n)
            done += n
            if (done - reported >= REPORT_EVERY || done == spec.size) {
                reported = done
                onProgress(ModelProgress.Downloading(done, spec.size))
            }
        }
    }

    /** Removes the model and any partial download to free space. */
    fun delete() {
        modelFile.delete()
        partFile.delete()
        verifiedMarker.delete()
    }

    private fun File.readTextOrNull(): String? = if (isFile) readText().trim() else null

    companion object {
        const val MARGIN_BYTES = 300L * 1024 * 1024
        private const val BUFFER = 256 * 1024
        private const val REPORT_EVERY = 8L * 1024 * 1024
        private const val HTTP_PARTIAL = 206

        /** Lower-case hex SHA-256 of [file], reporting bytes read so the UI can show the check's progress. */
        suspend fun sha256(file: File, onBytes: (Long) -> Unit = {}): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(BUFFER)
                var read = 0L
                var reported = 0L
                while (true) {
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    val n = input.read(buffer)
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                    read += n
                    if (read - reported >= REPORT_EVERY) {
                        reported = read
                        onBytes(read)
                    }
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
