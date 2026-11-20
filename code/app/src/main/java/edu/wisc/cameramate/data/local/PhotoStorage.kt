/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate.data.local

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.content.Context
import android.provider.MediaStore
import edu.wisc.cameramate.data.ml.FaceDetector
import edu.wisc.cameramate.domain.model.AdjustmentPlan
import edu.wisc.cameramate.domain.model.BeautifyAdvice
import edu.wisc.cameramate.domain.model.BeautifyPlan
import edu.wisc.cameramate.image.BeautifyPipeline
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
                } finally {
                    sourceBitmap.recycle()
                }
                plan.variants.forEach {
                    ensureActive()
                    ImagePipeline.adjust(source, destination.resolve("${it.style}.jpg"), it.image, 720)
                }
                fun pixels(file: File): IntArray {
                    val bitmap = ImagePipeline.decode(file, 256)
                    return try {
                        IntArray(bitmap.width * bitmap.height).also { bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height) }
                    } finally {
                        bitmap.recycle()
                    }
                }
                edu.wisc.cameramate.image.EnhancementQuality.validate(
                    pixels(destination.resolve("original.jpg")),
                    plan.variants.map {
                        pixels(destination.resolve("${it.style}.jpg"))
                    }
                )
                ensureActive()
                destination.resolve("variants.json").writeText(plan.toJson().toString())
                destination
            }
        } catch (e: Exception) {
            destination.deleteRecursively()
            throw e
        }
    }

    /** Commits a 720 preview and the face/strength contract only after the whole pass succeeds. */
    suspend fun prepareBeautify(
        source: File,
        strength: Float,
        detector: FaceDetector,
        advice: BeautifyAdvice? = null
    ): File {
        val destination = File(source.parentFile, "edits/${UUID.randomUUID()}/beautify")
        return try {
            withContext(Dispatchers.Default) {
                check(destination.mkdirs())
                val render = BeautifyPipeline.prepare(source, strength, detector, advice)
                try {
                    destination.resolve("original.jpg").outputStream().use {
                        check(render.original.compress(android.graphics.Bitmap.CompressFormat.JPEG, 93, it)) {
                            "Could not save the beauty preview."
                        }
                    }
                    destination.resolve("beautified.jpg").outputStream().use {
                        check(render.result.compress(android.graphics.Bitmap.CompressFormat.JPEG, 93, it)) {
                            "Could not save the beautified photo."
                        }
                    }
                    destination.resolve("beautify.json").writeText(render.plan.toJson().toString())
                    if (advice != null) {
                        destination.resolve("advice.json").writeText(advice.toJson().toString())
                    }
                } finally {
                    render.original.recycle()
                    render.result.recycle()
                }
                destination
            }
        } catch (e: Exception) {
            destination.parentFile?.deleteRecursively()
            throw e
        }
    }

    /**
     * Stores one fal Nano Banana result and blends it with the untouched preview. The cloud image
     * is kept as `cloud.jpg`, so changing Natural/Balanced/Strong never calls the paid API again.
     */
    suspend fun prepareFalBeautify(
        source: File,
        cloud: ByteArray,
        strength: Float,
        detector: FaceDetector
    ): File {
        val destination = File(source.parentFile, "edits/${UUID.randomUUID()}/beautify")
        return try {
            withContext(Dispatchers.Default) {
                check(destination.mkdirs())
                destination.resolve("cloud.jpg").writeBytes(cloud)
                val cloudBitmap = BitmapFactory.decodeByteArray(cloud, 0, cloud.size)
                    ?: throw IllegalStateException("AI Beautify returned an unreadable image.")
                val original = ImagePipeline.decode(source, 720)
                val scaled = if (cloudBitmap.width == original.width && cloudBitmap.height == original.height) {
                    cloudBitmap
                } else {
                    Bitmap.createScaledBitmap(cloudBitmap, original.width, original.height, true).also {
                        cloudBitmap.recycle()
                    }
                }
                val blended = blend(original, scaled, strength)
                scaled.recycle()
                try {
                    destination.resolve("original.jpg").outputStream().use {
                        check(original.compress(Bitmap.CompressFormat.JPEG, 93, it))
                    }
                    destination.resolve("beautified.jpg").outputStream().use {
                        check(blended.compress(Bitmap.CompressFormat.JPEG, 93, it))
                    }
                    val detection = detector.detect(original)
                    val plan = BeautifyPlan(
                        strength = strength.toDouble(),
                        faces = detection.faces.map { it.box },
                        detector = detection.detector,
                        algorithm = BeautifyPlan.FAL_ALGORITHM,
                        originalPreserved = true
                    )
                    destination.resolve("beautify.json").writeText(plan.toJson().toString())
                } finally {
                    original.recycle()
                    blended.recycle()
                }
                destination
            }
        } catch (e: Exception) {
            destination.parentFile?.deleteRecursively()
            throw e
        }
    }

    private fun blend(original: Bitmap, cloud: Bitmap, strength: Float): Bitmap {
        val width = original.width
        val height = original.height
        val before = IntArray(width * height)
        val after = IntArray(width * height)
        original.getPixels(before, 0, width, 0, 0, width, height)
        cloud.getPixels(after, 0, width, 0, 0, width, height)
        val amount = strength.coerceIn(0f, 1f)
        val output = IntArray(before.size) { index ->
            val a = before[index]
            val b = after[index]
            fun mix(shift: Int): Int {
                val x = (a shr shift) and 0xFF
                val y = (b shr shift) and 0xFF
                return (x + (y - x) * amount).toInt().coerceIn(0, 255)
            }
            (0xFF shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
        }
        return Bitmap.createBitmap(output, width, height, Bitmap.Config.ARGB_8888)
    }

    /** Renders the current strength at 2048 and commits it atomically for an explicit save. */
    suspend fun renderBeautifyFull(source: File, directory: File, detector: FaceDetector): File = withContext(Dispatchers.Default) {
        val plan = BeautifyPlan.parse(directory.resolve("beautify.json").readText())
        val cloudFile = directory.resolve("cloud.jpg")
        if (cloudFile.isFile) return@withContext renderFalFull(source, plan, cloudFile, directory)
        val adviceFile = directory.resolve("advice.json")
        val advice = if (adviceFile.isFile) BeautifyAdvice.parse(adviceFile.readText()) else null
        val output = directory.resolve("beautified-full.jpg")
        val pending = directory.resolve("beautified-full-pending.jpg")
        try {
            val bitmap = BeautifyPipeline.renderFull(source, plan, detector, advice)
            try {
                pending.outputStream().use {
                    check(bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 93, it)) {
                        "Could not save the full beauty result."
                    }
                }
            } finally {
                bitmap.recycle()
            }
            ensureActive()
            if (output.exists()) check(output.delete()) { "Could not replace the previous beauty result." }
            check(pending.renameTo(output)) { "Could not commit the full beauty result." }
            output
        } finally {
            pending.delete()
        }
    }

    private fun renderFalFull(source: File, plan: BeautifyPlan, cloudFile: File, directory: File): File {
        val output = directory.resolve("beautified-full.jpg")
        val pending = directory.resolve("beautified-full-pending.jpg")
        try {
            val original = ImagePipeline.decode(source, 2048)
            val cloudBitmap = BitmapFactory.decodeFile(cloudFile.absolutePath)
                ?: throw IllegalStateException("The saved AI Beauty result is unreadable.")
            val scaled = Bitmap.createScaledBitmap(cloudBitmap, original.width, original.height, true)
            cloudBitmap.recycle()
            val blended = blend(original, scaled, plan.strength.toFloat())
            scaled.recycle()
            original.recycle()
            try {
                pending.outputStream().use {
                    check(blended.compress(Bitmap.CompressFormat.JPEG, 93, it)) {
                        "Could not save the full beauty result."
                    }
                }
            } finally {
                blended.recycle()
            }
            if (output.exists()) check(output.delete()) { "Could not replace the previous beauty result." }
            check(pending.renameTo(output)) { "Could not commit the full beauty result." }
            return output
        } finally {
            pending.delete()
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
        } finally {
            pending.delete()
        }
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
    suspend fun save(context: Context, source: File, enhanced: Boolean): android.net.Uri = save(context, source, if (enhanced) "enhanced" else "original")

    suspend fun save(context: Context, source: File, variant: String): android.net.Uri = withContext(Dispatchers.IO) {
        require(variant in VARIANTS) { "Unknown photo variant." }
        val type = imageType(source)
        val values = ContentValues().apply {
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

    private val VARIANTS = setOf("original", "enhanced", "beautified")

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
