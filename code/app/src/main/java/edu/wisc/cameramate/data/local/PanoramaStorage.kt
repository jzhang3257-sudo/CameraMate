/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.data.local

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import edu.wisc.cameramate.domain.logic.isEquirectangularSize
import edu.wisc.cameramate.domain.model.FieldOfView
import edu.wisc.cameramate.domain.model.SphereShot
import edu.wisc.cameramate.domain.model.SphereTarget
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** A picked photo that is not shaped like a 360° photo (twice as wide as it is tall). */
class NotPanoramaException : IllegalArgumentException("This photo is not a 360° photo.")

/** Camera facts recorded with a panorama so the stitcher knows how the shots were taken. */
data class PanoramaCameraInfo(
    val fieldOfView: FieldOfView,
    val fieldOfViewMeasured: Boolean,
    val zoomRatio: Double,
    val exposureLocked: Boolean,
    val whiteBalanceLocked: Boolean,
    /** Sensor yaw the user faced at Start; target and shot yaws are relative to it. */
    val startYawDeg: Double
)

/**
 * Keeps each spherical panorama in its own app-private folder, `files/panoramas/<id>/`, with the shots
 * (`shot_00.jpg`, …) and `capture.json`. Nothing is written to the gallery and nothing is uploaded.
 */
object PanoramaStorage {
    const val MANIFEST = "capture.json"
    const val FORMAT_VERSION = 1

    fun root(context: Context): File = File(context.filesDir, "panoramas")

    fun newSession(context: Context): File {
        val id = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        var dir = File(root(context), id)
        var suffix = 1
        while (dir.exists()) dir = File(root(context), "$id-${suffix++}")
        check(dir.mkdirs()) { "Could not create the panorama folder." }
        return dir
    }

    fun shotFileName(target: SphereTarget): String = "shot_%02d.jpg".format(Locale.US, target.index)

    private const val OPENED = "opened"
    private const val MAX_OPEN_BYTES = 64L shl 20

    /**
     * Copies a photo the user picked into `panoramas/opened/`, replacing the previous copy, so the viewer only ever
     * reads app-private files (T-20). Throws [NotPanoramaException] unless the photo is twice as wide as it is tall.
     */
    suspend fun openForViewing(context: Context, uri: Uri): File = withContext(Dispatchers.IO) {
        val dir = File(root(context), OPENED).apply { mkdirs() }
        val target = File(dir, "photo-${System.currentTimeMillis()}")
        try {
            val input = checkNotNull(context.contentResolver.openInputStream(uri)) { "Could not read the photo." }
            input.use { source ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 shl 10)
                    var total = 0L
                    while (true) {
                        val n = source.read(buffer)
                        if (n < 0) break
                        total += n
                        check(total <= MAX_OPEN_BYTES) { "The photo is too large." }
                        output.write(buffer, 0, n)
                    }
                }
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(target.path, bounds)
            if (!isEquirectangularSize(bounds.outWidth, bounds.outHeight)) throw NotPanoramaException()
            dir.listFiles().orEmpty().filter { it != target }.forEach { it.delete() }
            target
        } catch (e: Throwable) {
            target.delete()
            throw e
        }
    }

    /** Rewrites the manifest after every change so an interrupted capture still describes what is on disk. */
    suspend fun writeManifest(dir: File, camera: PanoramaCameraInfo, targets: List<SphereTarget>, shots: List<SphereShot>) =
        withContext(Dispatchers.IO) {
            val pending = File(dir, "$MANIFEST.pending")
            pending.writeText(manifest(camera, targets, shots).toString(2))
            // On Android, rename replaces the old manifest atomically.
            check(pending.renameTo(File(dir, MANIFEST))) { "Could not save the panorama manifest." }
        }

    fun manifest(camera: PanoramaCameraInfo, targets: List<SphereTarget>, shots: List<SphereShot>): JSONObject = JSONObject()
        .put("version", FORMAT_VERSION)
        .put("type", "sphere")
        .put("complete", shots.size == targets.size)
        .put("imageAspect", "4:3")
        .put("orientation", "Pixels may be stored sideways; apply the EXIF orientation tag.")
        .put(
            "camera",
            JSONObject().put("horizontalFovDeg", camera.fieldOfView.horizontalDeg)
                .put("verticalFovDeg", camera.fieldOfView.verticalDeg)
                .put("fovMeasured", camera.fieldOfViewMeasured)
                .put("zoomRatio", camera.zoomRatio)
                .put("exposureLocked", camera.exposureLocked)
                .put("whiteBalanceLocked", camera.whiteBalanceLocked)
        )
        .put("startYawDeg", camera.startYawDeg)
        .put(
            "poseFrame",
            "yawDeg is clockwise from the start direction, pitchDeg is up-positive; rotationMatrix is the Android sensor's " +
                "row-major R (world = R * device, world z up) before subtracting startYawDeg"
        )
        .put("targets", JSONArray(targets.map { JSONObject().put("index", it.index).put("yawDeg", it.yawDeg).put("pitchDeg", it.pitchDeg) }))
        .put(
            "shots",
            JSONArray(
                shots.map {
                    JSONObject().put("file", it.fileName)
                        .put("target", it.target.index)
                        .put("yawDeg", it.pose.yawDeg)
                        .put("pitchDeg", it.pose.pitchDeg)
                        .put("rollDeg", it.pose.rollDeg)
                        .put("rotationMatrix", JSONArray(it.pose.rotationMatrix.map(Float::toDouble)))
                        .put("capturedAtMillis", it.capturedAtMillis)
                        .putOpt("shutterDelayMillis", it.shutterDelayMillis)
                        .putOpt("turnBeforeShutterDeg", it.turnBeforeShutterDeg)
                }
            )
        )

    /** Packs the shots and manifest into `<dir>/<id>.zip` for sharing with the stitching step. */
    suspend fun zip(dir: File): File = withContext(Dispatchers.IO) {
        val output = File(dir, "${dir.name}.zip")
        val pending = File(dir, "${dir.name}.zip.pending")
        ZipOutputStream(pending.outputStream().buffered()).use { zip ->
            // Only the shots and their manifest: a stitched panorama.jpg is shared on its own.
            dir.listFiles().orEmpty().filter { it.isFile && (it.name == MANIFEST || (it.name.startsWith("shot_") && it.name.endsWith(".jpg"))) }
                .sortedBy { it.name }.forEach { file ->
                zip.putNextEntry(ZipEntry("${dir.name}/${file.name}"))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        output.delete()
        check(pending.renameTo(output)) { "Could not finish the ZIP file." }
        output
    }
}
