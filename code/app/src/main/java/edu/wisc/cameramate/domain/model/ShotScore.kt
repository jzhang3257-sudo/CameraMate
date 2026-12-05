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
enum class MoveHint { AIM_LEFT, AIM_RIGHT, TILT_UP, TILT_DOWN, MOVE_CLOSER, STEP_BACK, HOLD }

/* Generated with the assistance of Anthropic Claude */
/**
 * A concrete problem found in what the frame shows (T-27), beyond what the composition model can see.
 * [tipOnly] problems can be intended (a tilted horizon, a small figure in a landscape): they are shown as an
 * "Also:" tip, never lower a score, never lead Start here and never hold back "take the shot".
 */
enum class IssueKind(val tipOnly: Boolean) {
    FACE_CUT(false),
    FACE_IN_SHADOW(false),
    FACE_TOO_SMALL(true),
    TILTED(true)
}

/**
 * One problem and the numbers its advice needs. [dimension] is the score it lowered; [moves] are the user
 * actions that fix it; [amount] is a size for the advice text (degrees for [IssueKind.TILTED]).
 */
data class ShotIssue(
    val kind: IssueKind,
    val dimension: ScoreDimension,
    val moves: List<MoveHint> = emptyList(),
    val amount: Double = 0.0
)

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
 * [issues] lists problems found in the scene, most important first; the advice for Start here comes from the
 * first issue in the [priority] dimension, so the text, the moves and [targetBox] always come from one result.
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
    val sharpness: Double? = null,
    val issues: List<ShotIssue> = emptyList(),
    /** Scene-specific tips that came with a cloud score (T-34); empty for on-device scores. */
    val tips: List<String> = emptyList(),
    /**
     * The view the composition guide (T-35) leads to: [targetBox] when there is a clearly better frame, otherwise
     * the model's best candidate anyway, so the guide always has a box. Null only when a face is cut.
     */
    val guideBox: NormalizedBox? = null,
    /** Zoom ratio that frames [guideBox] on this camera, or null when it cannot zoom in (T-35). */
    val guideZoom: Double? = null
) {
    fun scoreOf(dimension: ScoreDimension): Double = when (dimension) {
        ScoreDimension.LIGHTING -> lighting
        ScoreDimension.COMPOSITION -> composition
        ScoreDimension.FRAMING -> framing
        ScoreDimension.SHARPNESS -> sharpness ?: 10.0
    }
}
