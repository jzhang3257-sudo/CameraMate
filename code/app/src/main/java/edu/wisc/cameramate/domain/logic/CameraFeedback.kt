/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate.domain.logic

import edu.wisc.cameramate.domain.model.CameraAdjustments
import java.util.Locale
import kotlin.math.abs
import org.json.JSONArray

/** Describes confirmed camera changes separately from the edit to an existing photo. */
object CameraFeedback {
    fun describe(before: CameraAdjustments, after: CameraAdjustments, results: JSONArray): String {
        val confirmed = (0 until results.length()).map { results.getJSONObject(it) }
            .filter { it.optString("status") in setOf("applied", "clamped_or_quantized") }
            .map { it.optString("control") }.toSet()
        val changes = buildList {
            if ("zoomRatio" in confirmed && abs(after.zoomRatio - before.zoomRatio) > 0.001) {
                add("Framing changed from ${format(before.zoomRatio)}x to ${format(after.zoomRatio)}x.")
            }
            if ("exposureEv" in confirmed && abs(after.exposureEv - before.exposureEv) > 0.001) {
                add("Camera exposure changed from ${format(before.exposureEv)} EV to ${format(after.exposureEv)} EV.")
            }
        }
        val limited = (0 until results.length()).any {
            results.getJSONObject(it).optString("status") !in setOf("applied", "clamped_or_quantized")
        }
        return buildList {
            addAll(changes)
            if (changes.isEmpty()) add("No change to camera framing or exposure was confirmed.")
            if (limited) add("Some camera controls could not be confirmed.")
            add("Camera settings affect your next shot; the enhanced photo above uses separate color and light edits.")
        }.joinToString(" ")
    }

    private fun format(value: Double) = String.format(Locale.US, "%.2f", value)
}
