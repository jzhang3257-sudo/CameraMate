/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate.data.local

import android.content.Context
import android.net.Uri
import edu.wisc.cameramate.image.ImagePipeline
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Copies a user-chosen gallery image into private storage and validates it before it is used. */
object PhotoImport {
    const val MAX_BYTES = 40L * 1024 * 1024

    /** Returns the committed `shots/<uuid>/original.jpg`, preserving the source bytes exactly. */
    suspend fun copy(context: Context, uri: Uri, root: File): File = withContext(Dispatchers.IO) {
        val directory = File(root, "shots/${UUID.randomUUID()}")
        val target = directory.resolve("original.jpg")
        try {
            check(directory.mkdirs()) { "Could not create private storage for the imported photo." }
            val input = context.contentResolver.openInputStream(uri)
                ?: throw IllegalArgumentException("The selected file could not be opened.")
            input.use { stream -> target.outputStream().use { output -> copyBounded(stream, output) } }
            check(target.length() > 0) { "The selected file is empty." }
            ImagePipeline.decode(target, 2048).recycle()
            target
        } catch (e: Exception) {
            directory.deleteRecursively()
            throw e
        }
    }

    private suspend fun copyBounded(input: InputStream, output: OutputStream) {
        val buffer = ByteArray(8 * 1024)
        var total = 0L
        var count = input.read(buffer)
        while (count >= 0) {
            coroutineContext.ensureActive()
            total += count
            require(total <= MAX_BYTES) { "The selected photo is larger than the 40 MB import limit." }
            output.write(buffer, 0, count)
            count = input.read(buffer)
        }
    }
}
