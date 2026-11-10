/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate.data.local

import android.content.ContentValues
import android.content.Context
import android.provider.MediaStore
import edu.wisc.cameramate.domain.model.AdjustmentPlan
import edu.wisc.cameramate.image.ImagePipeline
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray

/** Writes each edit separately so a failed retry cannot destroy a previous result. */
object PhotoStorage {
    /** Preview files are committed as one set only after all render checks pass. */
    suspend fun prepareVariants(source: File, plan: edu.wisc.cameramate.domain.model.EnhancementSet): File {
        val destination = File(source.parentFile, "edits/${UUID.randomUUID()}")
        return try {
            withContext(Dispatchers.Default) {
                check(destination.mkdirs())
                edu.wisc.cameramate.domain.model.EnhancementSet.parse(plan.toJson().toString())
                val sourceBitmap = ImagePipeline.decode(source, 720)
                try {
                    destination.resolve("original.jpg").outputStream().use {
                        check(sourceBitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 93, it))
                    }
                } finally { sourceBitmap.recycle() }
                plan.variants.forEach {
                    ensureActive()
                    ImagePipeline.adjust(source, destination.resolve("${it.style}.jpg"), it.image, 720)
                }
                fun pixels(file: File): IntArray {
                    val bitmap = ImagePipeline.decode(file, 256)
                    return try {
                        IntArray(bitmap.width * bitmap.height).also { bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height) }
                    } finally { bitmap.recycle() }
                }
                edu.wisc.cameramate.image.EnhancementQuality.validate(pixels(destination.resolve("original.jpg")), plan.variants.map { pixels(destination.resolve("${it.style}.jpg")) })
                ensureActive()
                destination.resolve("variants.json").writeText(plan.toJson().toString())
                destination
            }
        } catch (e: Exception) {
            destination.deleteRecursively()
            throw e
        }
    }

    suspend fun renderSelected(source: File, directory: File, style: String): File = withContext(Dispatchers.Default) {
        val plan = edu.wisc.cameramate.domain.model.EnhancementSet.parse(directory.resolve("variants.json").readText())
        val variant = plan.variants.single { it.style == style }
        val output = directory.resolve("$style-full.jpg")
        if (output.exists()) return@withContext output
        val pending = directory.resolve("$style-pending.jpg")
        try {
            ImagePipeline.adjust(source, pending, variant.image)
            ensureActive()
            check(pending.renameTo(output))
            output
        } finally { pending.delete() }
    }

    suspend fun prepare(source: File, plan: AdjustmentPlan): File = withContext(Dispatchers.Default) {
        val destination = File(source.parentFile, "edits/${UUID.randomUUID()}").apply { check(mkdirs()) }
        try {
            ImagePipeline.adjust(source, destination.resolve("adjusted.jpg"), plan.image)
            ensureActive()
            destination.resolve("plan.json").writeText(plan.toJson().toString(2))
            destination
        } catch (e: Exception) {
            destination.deleteRecursively()
            throw e
        }
    }

    suspend fun finish(directory: File, plan: AdjustmentPlan, camera: JSONArray) = withContext(Dispatchers.IO) {
        ensureActive()
        directory.resolve("applied.json").writeText(
            plan.toJson().put("cameraResults", camera).put("originalPreserved", true).toString(2)
        )
    }

    /** Publishes the selected version to Photos without storage permission, using a pending MediaStore entry. */
    suspend fun save(context: Context, source: File, enhanced: Boolean): android.net.Uri = withContext(Dispatchers.IO) {
        val type = imageType(source)
        val values = ContentValues().apply {
            val variant = if (enhanced) "enhanced" else "original"
            put(MediaStore.Images.Media.DISPLAY_NAME, "CameraMate_${System.currentTimeMillis()}_$variant.${type.second}")
            put(MediaStore.Images.Media.MIME_TYPE, type.first)
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/CameraMate")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = checkNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)) { "Could not save this photo." }
        try {
            checkNotNull(resolver.openOutputStream(uri)).use { output ->
                source.inputStream().use { input -> input.copyTo(output) }
            }
            ensureActive()
            resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            uri
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }

    private fun imageType(source: File): Pair<String, String> {
        val bytes = ByteArray(16)
        source.inputStream().use { it.read(bytes) }
        val signature = bytes.toString(Charsets.ISO_8859_1)
        return when {
            bytes[0] == 0xff.toByte() && bytes[1] == 0xd8.toByte() -> "image/jpeg" to "jpg"
            signature.startsWith("\u0089PNG") -> "image/png" to "png"
            signature.startsWith("RIFF") && signature.substring(8, 12) == "WEBP" -> "image/webp" to "webp"
            signature.startsWith("GIF8") -> "image/gif" to "gif"
            signature.substring(4, 8) == "ftyp" -> if (signature.substring(8, 12) == "avif") "image/avif" to "avif" else "image/heif" to "heif"
            else -> throw java.io.IOException("This image format cannot be saved to Photos.")
        }
    }
}
