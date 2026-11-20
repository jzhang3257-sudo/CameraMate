/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.data.local

import android.content.Context
import edu.wisc.cameramate.domain.logic.Tour
import edu.wisc.cameramate.domain.logic.TourSpot
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Keeps each walk-through (T-23, AC-18) in `files/tours/<id>/tour.json`: its spots, each pointing at a panorama folder
 * under `files/panoramas/`. Nothing is uploaded.
 */
object TourStorage {
    const val FILE = "tour.json"
    const val FORMAT_VERSION = 1

    fun root(context: Context): File = File(context.filesDir, "tours")

    fun newId(): String = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())

    suspend fun save(context: Context, tour: Tour) = withContext(Dispatchers.IO) {
        val dir = File(root(context), tour.id).apply { mkdirs() }
        val pending = File(dir, "$FILE.pending")
        pending.writeText(toJson(tour).toString(2))
        check(pending.renameTo(File(dir, FILE))) { "Could not save the walk-through." }
    }

    suspend fun load(context: Context, id: String): Tour = withContext(Dispatchers.IO) {
        require(id.matches(ID)) { "Bad walk-through id." }
        fromJson(JSONObject(File(File(root(context), id), FILE).readText()))
    }

    /** Saved walk-throughs with at least two spots, newest first; unreadable ones are skipped. */
    suspend fun list(context: Context): List<Tour> = withContext(Dispatchers.IO) {
        root(context).listFiles().orEmpty().filter { it.isDirectory && it.name.matches(ID) }.mapNotNull { dir ->
            runCatching { fromJson(JSONObject(File(dir, FILE).readText())) }.getOrNull()
        }.filter { it.spots.size >= 2 }.sortedByDescending { it.createdAtMillis }
    }

    /** The stitched photo of [spot], or null when it is missing or outside the panorama folder. */
    fun photo(context: Context, spot: TourSpot): File? {
        val panoramas = PanoramaStorage.root(context).canonicalFile
        val photo = File(File(panoramas, spot.folder), PanoramaStitching.OUTPUT).canonicalFile
        return photo.takeIf { it.path.startsWith(panoramas.path + File.separator) && it.isFile }
    }

    fun toJson(tour: Tour): JSONObject = JSONObject()
        .put("version", FORMAT_VERSION)
        .put("id", tour.id)
        .put("createdAtMillis", tour.createdAtMillis)
        .put(
            "positions",
            "x and y are metres on the floor in the rotation sensor's horizontal axes (x towards yaw 90°, y towards yaw 0°); " +
                "startYawDeg is the sensor yaw where the spot's photo has longitude 0"
        )
        .put(
            "spots",
            JSONArray(
                tour.spots.map {
                    JSONObject().put("folder", it.folder).put("startYawDeg", it.startYawDeg).put("x", it.x).put("y", it.y)
                }
            )
        )

    fun fromJson(json: JSONObject): Tour {
        require(json.getInt("version") == FORMAT_VERSION) { "Unknown walk-through format." }
        val spots = json.getJSONArray("spots")
        return Tour(
            json.getString("id"),
            json.getLong("createdAtMillis"),
            List(spots.length()) { i ->
                val s = spots.getJSONObject(i)
                val folder = s.getString("folder")
                require(folder.matches(FOLDER)) { "Bad panorama folder." }
                TourSpot(folder, s.getDouble("startYawDeg"), s.getDouble("x"), s.getDouble("y"))
            }
        )
    }

    private val ID = Regex("[0-9]{8}-[0-9]{6}(-[0-9]+)?")
    private val FOLDER = Regex("[A-Za-z0-9_-]+")
}
