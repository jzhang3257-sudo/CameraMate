/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.data.local

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Where a 360° shot set stands, as its folder shows it. Waiting for or running a stitch is known to [StitchQueue], not the folder. */
enum class SphereSetStatus { INTERRUPTED, READY, FAILED, DONE }

/** Why the last stitch of a set failed; kept in `stitch.failed` so the album can say so after a restart. */
enum class StitchFailure { MEMORY, INCOMPLETE, OTHER }

/**
 * One 360° shot set in `files/panoramas/<id>/`. Everything here is read from the folder, so it is the same after the
 * screen is left, the app is switched away from or the process is restarted.
 */
data class SphereSet(
    val id: String,
    val dir: File,
    val taken: Int,
    val total: Int,
    val status: SphereSetStatus,
    val failure: StitchFailure?,
    val savedToPhotos: Boolean,
    /** False once the shots were deleted to keep only the 360° photo; the set can then no longer be stitched again. */
    val hasShots: Boolean,
    val bytes: Long,
    val createdAtMillis: Long
) {
    val photo: File get() = File(dir, PanoramaStitching.OUTPUT)
}

/** The 360° album (AC-15 to AC-17): every shot set on the phone, its state, and the changes the album can make to it. */
object PanoramaLibrary {
    const val FAILED = "stitch.failed"
    const val SAVED = "saved.txt"
    private const val OPENED = "opened"
    private val SHOT = Regex("shot_[0-9]+\\.jpg")
    private val ID = Regex("[A-Za-z0-9_-]+")

    fun isShot(name: String): Boolean = name.matches(SHOT)

    /** The folder of set [id], or null when [id] is not a set name (so a caller cannot point outside the album). */
    fun dir(context: Context, id: String): File? = File(PanoramaStorage.root(context), id).takeIf { id.matches(ID) && id != OPENED && it.isDirectory }

    /** Every set, newest first. Folders without a readable `capture.json` are skipped. */
    suspend fun list(context: Context): List<SphereSet> = withContext(Dispatchers.IO) {
        PanoramaStorage.root(context).listFiles().orEmpty()
            .filter { it.isDirectory && it.name != OPENED && it.name.matches(ID) }
            .mapNotNull { dir ->
                // Before the album, Share ZIP left a copy of the shots next to them for good.
                File(dir, "${dir.name}.zip").delete()
                read(dir)
            }
            .sortedByDescending { it.createdAtMillis }
    }

    suspend fun load(context: Context, id: String): SphereSet? = withContext(Dispatchers.IO) { dir(context, id)?.let(::read) }

    /** Reads one set folder; pure file and JSON access, so it is unit-tested on the JVM. */
    fun read(dir: File): SphereSet? {
        val json = runCatching { JSONObject(File(dir, PanoramaStorage.MANIFEST).readText()) }.getOrNull() ?: return null
        val total = json.optJSONArray("targets")?.length() ?: return null
        val taken = json.optJSONArray("shots")?.length() ?: 0
        val files = dir.listFiles().orEmpty()
        val photo = files.any { it.name == PanoramaStitching.OUTPUT && it.isFile }
        val failure = files.firstOrNull { it.name == FAILED }?.let { file ->
            runCatching { StitchFailure.valueOf(file.readText().trim()) }.getOrDefault(StitchFailure.OTHER)
        }
        val complete = json.optBoolean("complete", taken == total) && taken == total
        return SphereSet(
            id = dir.name,
            dir = dir,
            taken = taken,
            total = total,
            status = status(complete, photo, failure != null),
            failure = failure,
            savedToPhotos = files.any { it.name == SAVED },
            hasShots = files.any { isShot(it.name) },
            bytes = files.filter { it.isFile }.sumOf { it.length() },
            createdAtMillis = createdAt(dir)
        )
    }

    /** A made photo wins over an old failure; an incomplete set was interrupted, whatever else is in the folder. */
    fun status(complete: Boolean, hasPhoto: Boolean, failed: Boolean): SphereSetStatus = when {
        hasPhoto -> SphereSetStatus.DONE
        !complete -> SphereSetStatus.INTERRUPTED
        failed -> SphereSetStatus.FAILED
        else -> SphereSetStatus.READY
    }

    private fun createdAt(dir: File): Long =
        runCatching { SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).parse(dir.name.take(15))?.time }.getOrNull() ?: dir.lastModified()

    fun markFailed(dir: File, failure: StitchFailure) = File(dir, FAILED).writeText(failure.name)

    fun clearFailed(dir: File) {
        File(dir, FAILED).delete()
    }

    /** Remembers that the photo went to the gallery, so the album can say so. */
    fun markSaved(dir: File, uri: String) = File(dir, SAVED).writeText(uri)

    /** Deletes the shots and keeps the 360° photo, `capture.json` and `stitch.json`. Only for a set whose photo is made. */
    suspend fun deleteShots(set: SphereSet) = withContext(Dispatchers.IO) {
        check(set.photo.isFile) { "The 360° photo is not made yet." }
        set.dir.listFiles().orEmpty().filter { isShot(it.name) }.forEach { it.delete() }
    }

    /** Deletes the whole set and takes it out of any walk-through. */
    suspend fun delete(context: Context, set: SphereSet) {
        StitchQueue.cancel(context, set.id)
        TourStorage.removeFolder(context, set.id)
        withContext(Dispatchers.IO) { set.dir.deleteRecursively() }
    }
}
