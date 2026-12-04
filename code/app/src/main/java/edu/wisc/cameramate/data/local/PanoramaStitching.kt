/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.data.local

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.provider.MediaStore
import androidx.core.graphics.createBitmap
import edu.wisc.cameramate.domain.logic.RgbImage
import edu.wisc.cameramate.domain.logic.Rotations
import edu.wisc.cameramate.domain.logic.SphereGapFill
import edu.wisc.cameramate.domain.logic.SphereStitcher
import edu.wisc.cameramate.domain.logic.StitchShot
import edu.wisc.cameramate.domain.model.FieldOfView
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.tan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Thrown when a shot set cannot be stitched because shots are missing. */
class IncompletePanoramaException : IllegalStateException("This shot set is incomplete.")

/**
 * Turns a complete shot set in `files/panoramas/<id>/` into `panorama.jpg` (4096 × 2048 equirectangular with
 * Photo Sphere XMP) on the phone. Nothing is uploaded; the shots and `capture.json` are left unchanged.
 */
object PanoramaStitching {
    const val OUTPUT = "panorama.jpg"
    const val REPORT = "stitch.json"
    private const val STRIP_ROWS = 64
    private const val JPEG_QUALITY = 90
    private const val ORIENTATION_NORMAL = 1

    /** All shots together are kept under this many pixels so they fit in memory on mid-range phones. */
    private const val PIXEL_BUDGET = 14_000_000.0

    class Manifest(val fieldOfView: FieldOfView, val startYawDeg: Double, val complete: Boolean, val shots: List<Pair<String, List<Float>>>)

    fun readManifest(dir: File): Manifest {
        val json = JSONObject(File(dir, PanoramaStorage.MANIFEST).readText())
        require(json.getInt("version") == PanoramaStorage.FORMAT_VERSION) { "Unknown panorama format." }
        val camera = json.getJSONObject("camera")
        val shots = json.getJSONArray("shots")
        return Manifest(
            FieldOfView(camera.getDouble("horizontalFovDeg"), camera.getDouble("verticalFovDeg")),
            json.getDouble("startYawDeg"),
            json.getBoolean("complete"),
            List(shots.length()) { index ->
                val shot = shots.getJSONObject(index)
                val matrix = shot.getJSONArray("rotationMatrix")
                shot.getString("file") to List(matrix.length()) { matrix.getDouble(it).toFloat() }
            }
        )
    }

    /** Stitches [dir] and returns the finished photo; [progress] goes from 0 to 1. Cancellable; leaves nothing partial. */
    suspend fun stitch(dir: File, outWidth: Int = SphereStitcher.DEFAULT_WIDTH, progress: (Float) -> Unit): File = withContext(Dispatchers.Default) {
        val started = System.currentTimeMillis()
        val manifest = readManifest(dir)
        if (!manifest.complete || manifest.shots.size < 2) throw IncompletePanoramaException()
        val output = File(dir, OUTPUT)
        val pending = File(dir, "$OUTPUT.pending")
        try {
            progress(0f)
            val shots = loadShots(dir, manifest, outWidth) { progress(0.2f * it) }
            ensureActive()
            // T-22: features of every shot, so neighbouring shots are lined up from their content.
            var detected = 0
            val features = NativeShotFeatures.detect(shots.map { it.image }) {
                ensureActive()
                progress(0.2f + 0.1f * ++detected / shots.size)
            }
            val stitcher = SphereStitcher(shots, manifest.fieldOfView, outWidth, features)
            try {
                stitcher.align(tick = { ensureActive() }, progress = { progress(0.3f + 0.2f * it.toFloat()) })
            } finally {
                features?.close()
            }
            val bitmap = createBitmap(stitcher.outWidth, stitcher.outHeight)
            val blender: String
            var exposureGain = 1.0
            try {
                if (NativeSphereBlend.available) {
                    // OpenCV: colour gains per shot, graph-cut seams and multi-band blending (T-21).
                    val (tanH, tanV) = stitcher.halfTangents
                    val rotations = shots.indices.map { stitcher.rotation(it) }
                    val gain = NativeSphereBlend.blend(shots, rotations, tanH, tanV, bitmap) { fraction ->
                        progress(0.5f + 0.4f * fraction)
                        isActive
                    }
                    ensureActive()
                    exposureGain = checkNotNull(gain) { "Stitching stopped." }
                    blender = "opencv"
                } else {
                    stitcher.prepareBlend(tick = { ensureActive() })
                    progress(0.6f)
                    renderInto(stitcher, bitmap) { progress(0.6f + 0.3f * it) }
                    blender = "kotlin"
                }
                fillCaps(stitcher, shots.size, bitmap)
                ensureActive()
                val jpeg = ByteArrayOutputStream(8 shl 20).also { bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }.toByteArray()
                ensureActive()
                pending.writeBytes(PanoramaXmp.insert(jpeg, stitcher.outWidth, stitcher.outHeight))
            } finally {
                bitmap.recycle()
            }
            output.delete()
            check(pending.renameTo(output)) { "Could not save the 360° photo." }
            writeReport(dir, stitcher, manifest, blender, exposureGain, features != null, System.currentTimeMillis() - started)
            progress(1f)
            output
        } catch (e: Throwable) {
            pending.delete()
            throw e
        }
    }

    /** Fills the caps around the zenith and nadir, where the plan takes no shot, with [SphereGapFill]. */
    private fun fillCaps(stitcher: SphereStitcher, count: Int, bitmap: Bitmap) {
        val (tanH, tanV) = stitcher.halfTangents
        val w = bitmap.width
        val h = bitmap.height
        val gap = SphereGapFill(List(count) { stitcher.rotation(it) }, tanH, tanV, w, h)
        val top = gap.topRows()
        if (top > 0) {
            val band = IntArray((top + 1) * w)
            bitmap.getPixels(band, 0, w, 0, 0, w, top + 1)
            gap.fillTop(band, top)
            bitmap.setPixels(band, 0, w, 0, 0, w, top + 1)
        }
        val bottom = gap.bottomRows()
        if (bottom > 0) {
            val band = IntArray((bottom + 1) * w)
            bitmap.getPixels(band, 0, w, 0, h - bottom - 1, w, bottom + 1)
            gap.fillBottom(band, bottom)
            bitmap.setPixels(band, 0, w, 0, h - bottom - 1, w, bottom + 1)
        }
    }

    /** Renders strips of rows on all cores, a few at a time to bound memory, and copies them into [bitmap]. */
    private suspend fun renderInto(stitcher: SphereStitcher, bitmap: Bitmap, progress: (Float) -> Unit) = coroutineScope {
        val strips = (0 until stitcher.outHeight step STRIP_ROWS).toList()
        val parallel = Runtime.getRuntime().availableProcessors().coerceIn(1, 8)
        var done = 0
        strips.chunked(parallel).forEach { batch ->
            ensureActive()
            val rendered = batch.map { y0 ->
                async(Dispatchers.Default) {
                    val y1 = min(y0 + STRIP_ROWS, stitcher.outHeight)
                    val rows = IntArray((y1 - y0) * stitcher.outWidth)
                    stitcher.renderRows(y0, y1, rows)
                    for (i in rows.indices) rows[i] = rows[i] or 0xFF000000.toInt()
                    Triple(y0, y1, rows)
                }
            }.awaitAll()
            rendered.forEach { (y0, y1, rows) -> bitmap.setPixels(rows, 0, stitcher.outWidth, 0, y0, stitcher.outWidth, y1 - y0) }
            done += batch.size
            progress(done.toFloat() / strips.size)
        }
    }

    /** Decodes each shot upright, scaled to about the output's detail and within [PIXEL_BUDGET] in total. */
    private suspend fun loadShots(dir: File, manifest: Manifest, outWidth: Int, progress: (Float) -> Unit): List<StitchShot> = coroutineScope {
        // Pixels across a frame at the output's angular resolution.
        val wanted = 2 * tan(Math.toRadians(manifest.fieldOfView.horizontalDeg / 2)) * outWidth / (2 * Math.PI)
        val sizes = manifest.shots.map { (name, _) -> uprightSize(File(dir, name)) }
        val natural = sizes.map { (w, h) -> min(1.0, wanted / w) }
        val total = sizes.indices.sumOf { sizes[it].first * sizes[it].second * natural[it] * natural[it] }
        val budget = min(1.0, sqrt(PIXEL_BUDGET / total))
        manifest.shots.mapIndexed { index, (name, matrix) ->
            ensureActive()
            val image = decodeUpright(File(dir, name), natural[index] * budget)
            progress((index + 1f) / manifest.shots.size)
            StitchShot(image, Rotations.yawRelative(matrix, manifest.startYawDeg))
        }
    }

    /** EXIF orientation of a shot. The framework reader is reliable from API 24, and minSdk is 29, so no extra library is needed. */
    @SuppressLint("ExifInterface")
    private fun orientation(file: File): Int =
        android.media.ExifInterface(file.absolutePath).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, ORIENTATION_NORMAL)

    private fun uprightSize(file: File): Pair<Int, Int> {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        check(bounds.outWidth > 0 && bounds.outHeight > 0) { "Could not read ${file.name}." }
        val sideways = orientation(file) in setOf(5, 6, 7, 8)
        return if (sideways) bounds.outHeight to bounds.outWidth else bounds.outWidth to bounds.outHeight
    }

    private fun decodeUpright(file: File, scale: Double): RgbImage {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= max(bounds.outWidth, bounds.outHeight) * scale) sample *= 2
        val decoded = BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: error("Could not read ${file.name}.")
        val factor = (max(bounds.outWidth, bounds.outHeight) * scale / max(decoded.width, decoded.height)).toFloat()
        val matrix = Matrix().apply {
            // EXIF orientation values 2–8 (1 is upright).
            when (orientation(file)) {
                2 -> setScale(-1f, 1f)
                3 -> setRotate(180f)
                4 -> { setRotate(180f); postScale(-1f, 1f) }
                5 -> { setRotate(90f); postScale(-1f, 1f) }
                6 -> setRotate(90f)
                7 -> { setRotate(-90f); postScale(-1f, 1f) }
                8 -> setRotate(-90f)
            }
            postScale(factor, factor)
        }
        val upright = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (upright !== decoded) decoded.recycle()
        val pixels = IntArray(upright.width * upright.height)
        upright.getPixels(pixels, 0, upright.width, 0, 0, upright.width, upright.height)
        val image = RgbImage(upright.width, upright.height, pixels.also { for (i in it.indices) it[i] = it[i] and 0xFFFFFF })
        upright.recycle()
        return image
    }

    /** Records how the stitch went next to the photo, for testing and support. */
    @Suppress("LongParameterList")
    private fun writeReport(dir: File, stitcher: SphereStitcher, manifest: Manifest, blender: String, exposureGain: Double, features: Boolean, millis: Long) {
        val shots = manifest.shots.size
        val corrections = (0 until shots).map { Math.toDegrees(stitcher.correction(it).length) }
        // T-22: how every neighbouring pair was lined up and how far its matched features still are apart.
        val name = { index: Int -> manifest.shots[index].first }
        val pairs = org.json.JSONArray(
            stitcher.pairReports.map { p ->
                JSONObject().put("a", name(p.first)).put("b", name(p.second)).put("method", p.method)
                    .put("matches", p.matches).put("inliers", p.inliers)
                    .putOpt("medianDeg", p.medianDeg.takeUnless { it.isNaN() })
                    .putOpt("upperQuartileDeg", p.upperQuartileDeg.takeUnless { it.isNaN() })
            }
        )
        val quartiles = stitcher.pairReports.filter { it.method == "features" }.map { it.upperQuartileDeg }.filterNot { it.isNaN() }.sorted()
        val report = JSONObject()
            .put("version", 1)
            .put("width", stitcher.outWidth)
            .put("height", stitcher.outHeight)
            .put("millis", millis)
            .put("blender", blender)
            .put("exposureGain", exposureGain)
            .put("focalScale", stitcher.focalScale)
            .put("pairsMatched", stitcher.pairsMatched)
            .put("pairsTried", stitcher.pairsTried)
            .put("features", if (features) "sift" else "none")
            .put("pairsMatchedByFeatures", stitcher.pairsMatchedByFeatures)
            .putOpt("medianPairUpperQuartileDeg", quartiles.getOrNull(quartiles.size / 2))
            .putOpt("worstPairUpperQuartileDeg", quartiles.lastOrNull())
            .put("pairs", pairs)
            .put("rotations", org.json.JSONArray((0 until shots).map { org.json.JSONArray(stitcher.rotation(it).toList()) }))
            .put("maxCorrectionDeg", corrections.maxOrNull() ?: 0.0)
            .put("correctionsDeg", org.json.JSONArray(corrections))
            .put("gains", org.json.JSONArray((0 until shots).map { org.json.JSONArray(stitcher.gain(it).toList()) }))
        File(dir, REPORT).writeText(report.toString(2))
    }

    /** Publishes the photo to the gallery, keeping its XMP; an explicit user action. */
    suspend fun saveToPhotos(context: Context, photo: File): Uri = withContext(Dispatchers.IO) {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "CameraMate_360_${photo.parentFile?.name ?: System.currentTimeMillis()}.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/CameraMate")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = checkNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)) { "Could not save this photo." }
        try {
            checkNotNull(resolver.openOutputStream(uri)).use { output -> photo.inputStream().use { it.copyTo(output) } }
            ensureActive()
            resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            uri
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }

    /** A smaller copy of the finished photo for the on-screen preview. */
    suspend fun preview(photo: File): Bitmap = withContext(Dispatchers.IO) {
        BitmapFactory.decodeFile(photo.absolutePath, BitmapFactory.Options().apply { inSampleSize = 2 })
            ?: error("Could not read the 360° photo.")
    }
}
