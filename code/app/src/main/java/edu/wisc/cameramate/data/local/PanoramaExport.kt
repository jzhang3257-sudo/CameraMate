/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.data.local

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import edu.wisc.cameramate.domain.logic.Tour
import java.io.File
import java.io.IOException
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** There is not enough free space on the phone to build an export. */
class NotEnoughSpaceException : IOException("Not enough free space on this phone.")

/**
 * Builds the files that are handed to the share sheet (shot ZIP, walk-through ZIP) in `cache/exports/`, never next to the
 * shots, so an export never doubles the space a set takes for good. The receiving app reads a file some time after the
 * share sheet closes, and the app cannot tell when, so each export is kept for a while and then removed by [clean].
 * The system may also clear the cache when storage runs low; a later export simply builds the file again.
 */
object PanoramaExport {
    private const val DIR = "exports"

    /** Long enough for any receiving app to have read the file. */
    const val MAX_AGE_MILLIS = 6 * 60 * 60 * 1000L

    /** Free space left over after an export, so the phone is never filled up by one. */
    private const val SPACE_MARGIN_BYTES = 64L shl 20

    fun dir(context: Context): File = File(context.cacheDir, DIR)

    /** Removes exports older than [MAX_AGE_MILLIS]; called before every export and when the 360° album opens. */
    suspend fun clean(context: Context, now: Long = System.currentTimeMillis()) = withContext(Dispatchers.IO) {
        dir(context).listFiles().orEmpty().filter { now - it.lastModified() > MAX_AGE_MILLIS }.forEach { it.delete() }
    }

    /**
     * The shots of [setDir] with `capture.json` (and `stitch.json` when the set was stitched) as `cache/exports/<id>-shots.zip`.
     * A ZIP that is already newer than every file in it is reused, so sharing twice does not rebuild 100 MB.
     */
    suspend fun shotsZip(context: Context, setDir: File): File = withContext(Dispatchers.IO) {
        val sources = setDir.listFiles().orEmpty().filter {
            it.isFile && (it.name == PanoramaStorage.MANIFEST || it.name == PanoramaStitching.REPORT || PanoramaLibrary.isShot(it.name))
        }.sortedBy { it.name }
        check(sources.any { PanoramaLibrary.isShot(it.name) }) { "This set has no shots left." }
        zip(context, "${setDir.name}-shots.zip", sources.map { "${setDir.name}/${it.name}" to it }, emptyList())
    }

    /** A walk-through's `tour.json` and each spot's 360° photo as `cache/exports/<id>-walkthrough.zip`. */
    suspend fun tourZip(context: Context, tour: Tour): File = withContext(Dispatchers.IO) {
        val photos = tour.spots.mapNotNull { spot -> TourStorage.photo(context, spot)?.let { "${spot.folder}/${it.name}" to it } }
        check(photos.isNotEmpty()) { "No spot of this walk-through has a 360° photo yet." }
        val json = TourStorage.toJson(tour).toString(2).toByteArray()
        zip(context, "${tour.id}-walkthrough.zip", photos, listOf(TourStorage.FILE to json))
    }

    /** A content URI the share sheet can read; the FileProvider serves `cache/exports/`. */
    fun uri(context: Context, file: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)

    private suspend fun zip(context: Context, name: String, files: List<Pair<String, File>>, extra: List<Pair<String, ByteArray>>): File {
        clean(context)
        val dir = dir(context).apply { mkdirs() }
        val output = File(dir, name)
        val newest = files.maxOfOrNull { it.second.lastModified() } ?: 0L
        if (output.isFile && output.lastModified() >= newest && extra.isEmpty()) {
            // Touch it so clean() keeps it for another full period after this share.
            output.setLastModified(System.currentTimeMillis())
            return output
        }
        val needed = files.sumOf { it.second.length() } + extra.sumOf { it.second.size.toLong() }
        if (dir.usableSpace < needed + SPACE_MARGIN_BYTES) throw NotEnoughSpaceException()
        val pending = File(dir, "$name.pending")
        try {
            ZipOutputStream(pending.outputStream().buffered(1 shl 16)).use { zip ->
                // JPEG does not compress further; storing is several times faster and the ZIP is the same size.
                zip.setLevel(Deflater.NO_COMPRESSION)
                for ((entry, bytes) in extra) {
                    zip.putNextEntry(ZipEntry(entry))
                    zip.write(bytes)
                    zip.closeEntry()
                }
                for ((entry, file) in files) {
                    zip.putNextEntry(ZipEntry(entry))
                    file.inputStream().use { it.copyTo(zip, 1 shl 16) }
                    zip.closeEntry()
                }
            }
            output.delete()
            check(pending.renameTo(output)) { "Could not finish the ZIP file." }
            return output
        } catch (e: Throwable) {
            pending.delete()
            throw e
        }
    }
}
