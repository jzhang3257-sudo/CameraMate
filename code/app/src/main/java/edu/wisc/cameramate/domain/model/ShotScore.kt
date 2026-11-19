/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.domain.model

/** Rectangle in normalized view/bitmap coordinates; origin top-left, all edges in [0,1]. */
data class NormalizedBox(val left: Double, val top: Double, val right: Double, val bottom: Double) {
    val width: Double get() = right - left
    val height: Double get() = bottom - top
    val centerX: Double get() = (left + right) / 2
    val centerY: Double get() = (top + bottom) / 2
}

/** The scored dimensions, in the order used to break ties for Start here. SHARPNESS is scored for saved photos only. */
enum class ScoreDimension { LIGHTING, COMPOSITION, FRAMING, SHARPNESS }

/** Physical actions only the user can perform ("You move"). */
enum class MoveHint { AIM_LEFT, AIM_RIGHT, TILT_UP, TILT_DOWN, MOVE_CLOSER, HOLD }

/** Dominant lighting problem used to choose plain-language advice. */
enum class LightingIssue { NONE, TOO_DARK, TOO_BRIGHT, BLOWN_HIGHLIGHTS, FLAT }

/** Controls the score asked for but the current camera cannot change; named instead of silently skipped. */
enum class UnsupportedControl { ZOOM, EXPOSURE }

/**
 * "Camera can adjust" targets. Values are absolute and already inside the device range and EV step;
 * null means that control does not need to change.
 */
data class CameraSuggestion(val zoomRatio: Double?, val exposureEv: Double?) {
    val isEmpty: Boolean get() = zoomRatio == null && exposureEv == null
}

/** Supported camera range at the moment a frame is scored. */
data class CameraLimits(
    val zoomRatio: Double,
    val zoomMin: Double,
    val zoomMax: Double,
    val exposureEv: Double,
    val exposureMin: Double,
    val exposureMax: Double,
    val exposureStep: Double
) {
    val zoomSupported: Boolean get() = zoomMax - zoomMin > 0.001
    val exposureSupported: Boolean get() = exposureStep > 0 && exposureMax - exposureMin > 0.001
}

/**
 * Shared scoring result consumed by the UI and the score history (T-10).
 * Scores are 0-10 with one decimal. [camera] is null for an existing photo, which is never edited.
 * [sharpness] is null when it was not measured (Live view); the overall is then the mean of the other three.
 */
data class ShotScore(
    val overall: Double,
    val lighting: Double,
    val composition: Double,
    val framing: Double,
    val priority: ScoreDimension,
    val lightingIssue: LightingIssue,
    val moves: List<MoveHint>,
    val camera: CameraSuggestion?,
    val unsupported: Set<UnsupportedControl>,
    val targetBox: NormalizedBox?,
    val forPhoto: Boolean,
    val modelVersion: String,
    val sharpness: Double? = null
) {
    fun scoreOf(dimension: ScoreDimension): Double = when (dimension) {
        ScoreDimension.LIGHTING -> lighting
        ScoreDimension.COMPOSITION -> composition
        ScoreDimension.FRAMING -> framing
        ScoreDimension.SHARPNESS -> sharpness ?: 10.0
    }
}
