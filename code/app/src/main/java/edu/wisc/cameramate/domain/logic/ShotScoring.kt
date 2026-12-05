/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.domain.logic

import edu.wisc.cameramate.domain.model.CameraLimits
import edu.wisc.cameramate.domain.model.CameraSuggestion
import edu.wisc.cameramate.domain.model.IssueKind
import edu.wisc.cameramate.domain.model.LightingIssue
import edu.wisc.cameramate.domain.model.MoveHint
import edu.wisc.cameramate.domain.model.NormalizedBox
import edu.wisc.cameramate.domain.model.ScoreDimension
import edu.wisc.cameramate.domain.model.ShotScore
import edu.wisc.cameramate.domain.model.UnsupportedControl
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Turns composition-model outputs and frame luminance into a [ShotScore].
 *
 * Composition: the model's score of the current full frame. Framing: how much better the best nearby
 * candidate view scores than the current frame. Lighting: luminance-histogram rules. Constants that depend
 * on the model's output scale come from [Calibration]; all values are provisional until reviewed on real photos.
 */
object ShotScoring {
    val FULL_FRAME = NormalizedBox(0.0, 0.0, 1.0, 1.0)
    private val SCALES = listOf(0.55, 0.68, 0.80, 0.90)
    private val POSITIONS = listOf(0.0, 0.5, 1.0)

    /**
     * Model-specific constants, in the model's raw output units. Each model spec supplies its own,
     * so retraining or replacing the model does not change this file.
     *
     * @param rawLow raw output shown as composition 0.
     * @param rawHigh raw output shown as composition 10.
     * @param minGain smallest raw improvement of a candidate view that counts as a better frame.
     * @param framingPenaltyPerPoint framing points lost per raw point a better view would gain.
     */
    data class Calibration(
        val modelVersion: String,
        val rawLow: Double,
        val rawHigh: Double,
        val minGain: Double,
        val framingPenaltyPerPoint: Double
    ) {
        init {
            require(rawHigh > rawLow) { "rawHigh must exceed rawLow." }
            require(minGain >= 0 && framingPenaltyPerPoint > 0) { "Invalid framing calibration." }
        }
    }

    private const val FRAMING_FLOOR = 2.0
    private const val CENTER_DEAD_ZONE = 0.04
    private const val ZOOM_WORTH_SUGGESTING = 0.1

    private const val TARGET_LUMA = 0.46
    private const val SRGB_GAMMA = 2.2
    private const val EV_DEAD_ZONE = 0.8
    private const val MAX_EV_CHANGE = 2.0
    private const val HIGHLIGHT_LIMIT = 0.04

    private const val SHARP_LOG_LOW = -8.5
    private const val SHARP_LOG_HIGH = -3.0

    /**
     * Sharpness is a gate, not a fourth average term: below this the photo is too blurry to judge, so the overall
     * is the sharpness score itself (always in the Major issue band) and the advice is to fix the blur first.
     * At or above it, the overall is lighting, composition and framing only.
     */
    private const val SHARPNESS_PASS = 4.0

    /** Current full frame first, then 36 same-aspect candidate views inside it (FrameSense grid, 3x3 positions). */
    fun candidates(): List<NormalizedBox> = buildList {
        add(FULL_FRAME)
        for (scale in SCALES) {
            for (y in POSITIONS) {
                for (x in POSITIONS) {
                    val left = (1 - scale) * x
                    val top = (1 - scale) * y
                    add(NormalizedBox(left, top, left + scale, top + scale))
                }
            }
        }
    }

    data class LightStats(val meanLuma: Double, val highlightFraction: Double, val shadowFraction: Double, val lumaStd: Double)

    data class Lighting(val score: Double, val issue: LightingIssue, val evDelta: Double)

    /** Luminance of one ARGB pixel (gamma-encoded Rec. 709 weights, 0-1). */
    fun luma(pixel: Int): Double = (0.2126 * (pixel shr 16 and 0xFF) + 0.7152 * (pixel shr 8 and 0xFF) + 0.0722 * (pixel and 0xFF)) / 255.0

    /** Luminance statistics of ARGB pixels (gamma-encoded Rec. 709 weights, 0-1). */
    fun lightStats(pixels: IntArray): LightStats {
        require(pixels.isNotEmpty()) { "No pixels to measure." }
        var sum = 0.0
        var sumSquares = 0.0
        var highlights = 0
        var shadows = 0
        for (pixel in pixels) {
            val luma = luma(pixel)
            sum += luma
            sumSquares += luma * luma
            if (luma > 0.97) highlights++
            if (luma < 0.03) shadows++
        }
        val count = pixels.size.toDouble()
        val mean = sum / count
        return LightStats(mean, highlights / count, shadows / count, sqrt((sumSquares / count - mean * mean).coerceAtLeast(0.0)))
    }

    fun lighting(stats: LightStats): Lighting {
        // Exposure change that would move mean luminance to mid-grey, in linear-light stops.
        val neededEv = (SRGB_GAMMA * log2(TARGET_LUMA / stats.meanLuma.coerceAtLeast(0.02))).coerceIn(-MAX_EV_CHANGE, MAX_EV_CHANGE)
        // Each penalty: (issue it indicates, points removed from 10).
        val penalties = listOf(
            (if (neededEv > 0) LightingIssue.TOO_DARK else LightingIssue.TOO_BRIGHT) to
                ((abs(neededEv) - EV_DEAD_ZONE).coerceAtLeast(0.0) * 2.5).coerceAtMost(5.0),
            LightingIssue.BLOWN_HIGHLIGHTS to ((stats.highlightFraction - 0.01).coerceAtLeast(0.0) * 11).coerceAtMost(3.0),
            LightingIssue.TOO_DARK to ((stats.shadowFraction - 0.05).coerceAtLeast(0.0) * 9).coerceAtMost(2.0),
            LightingIssue.FLAT to ((0.19 - stats.lumaStd).coerceAtLeast(0.0) * 33).coerceAtMost(2.0)
        )
        val worst = penalties.maxBy { it.second }
        // Brightening a frame with clipped highlights would clip more of it; leave EV alone.
        val evDelta = when {
            abs(neededEv) < EV_DEAD_ZONE -> 0.0
            neededEv > 0 && stats.highlightFraction > HIGHLIGHT_LIMIT -> 0.0
            else -> neededEv
        }
        return Lighting(
            score = round1((10 - penalties.sumOf { it.second }).coerceIn(0.0, 10.0)),
            issue = if (worst.second >= 0.5) worst.first else LightingIssue.NONE,
            evDelta = evDelta
        )
    }

    /**
     * Sharpness 0-10 from the variance of the Laplacian of luminance: sharp edges change brightness quickly
     * between neighbouring pixels, blur smooths them out. Measured on the same downscaled frame the model sees.
     * [SHARP_LOG_LOW]/[SHARP_LOG_HIGH] were fitted on SPAQ smartphone photos (see testset/scoring).
     */
    fun sharpness(pixels: IntArray, width: Int, height: Int): Double {
        require(width >= 3 && height >= 3 && pixels.size == width * height) { "Frame too small to measure sharpness." }
        val luma = DoubleArray(pixels.size) {
            val p = pixels[it]
            (0.299 * (p shr 16 and 0xFF) + 0.587 * (p shr 8 and 0xFF) + 0.114 * (p and 0xFF)) / 255.0
        }
        var sum = 0.0
        var sumSquares = 0.0
        for (y in 1 until height - 1) {
            for (x in 1 until width - 1) {
                val i = y * width + x
                val lap = luma[i - width] + luma[i + width] + luma[i - 1] + luma[i + 1] - 4 * luma[i]
                sum += lap
                sumSquares += lap * lap
            }
        }
        val count = ((width - 2) * (height - 2)).toDouble()
        val mean = sum / count
        val variance = (sumSquares / count - mean * mean).coerceAtLeast(1e-12)
        return round1(((ln(variance) - SHARP_LOG_LOW) / (SHARP_LOG_HIGH - SHARP_LOG_LOW) * 10).coerceIn(0.0, 10.0))
    }

    fun compositionScore(raw: Float, calibration: Calibration): Double =
        round1(((raw - calibration.rawLow) / (calibration.rawHigh - calibration.rawLow) * 10).coerceIn(0.0, 10.0))

    /**
     * @param boxes candidate views from [candidates], the full frame first.
     * @param raw model scores in the same order.
     * @param limits current camera range, or null for an existing photo (guidance is for a future shot).
     * @param calibration constants for the model that produced [raw].
     * @param sharpness 0-10 from [sharpness], or null to leave it out (Live view keeps the original three dimensions).
     * @param scene faces, frame brightness and phone roll (T-27). Candidate views that cut a face are never suggested,
     *   and each scene problem caps its dimension so Start here names it.
     */
    fun assemble(
        boxes: List<NormalizedBox>,
        raw: FloatArray,
        light: Lighting,
        limits: CameraLimits?,
        calibration: Calibration,
        sharpness: Double? = null,
        scene: SceneFacts = SceneFacts()
    ): ShotScore {
        require(boxes.isNotEmpty() && boxes.size == raw.size && boxes[0] == FULL_FRAME) { "Scores do not match candidates." }
        require(raw.all { it.isFinite() }) { "Model returned an invalid score." }
        val issues = SceneCheck.issues(scene, forPhoto = limits == null)
        val faceCut = issues.firstOrNull { it.kind == IssueKind.FACE_CUT }
        // A view that cuts through a face is never "better"; the full frame (index 0) always stays eligible.
        val allowed = raw.indices.filter { it == 0 || !SceneCheck.cutsFace(boxes[it], scene) }
        val best = allowed.maxBy { raw[it] }
        val gain = (raw[best] - raw[0]).toDouble()
        // A cut face needs a wider view, which no candidate inside the frame can give: no box, and the moves are the fix.
        val target = boxes[best].takeIf { gain >= calibration.minGain && best != 0 && faceCut == null }
        // T-35: the guide always leads somewhere, so below minGain it still takes the best candidate view.
        val guide = target ?: allowed.filter { it != 0 }.maxByOrNull { raw[it] }?.let { boxes[it] }?.takeIf { faceCut == null }

        val moves = (faceCut?.moves ?: target?.let(::directions).orEmpty()).toMutableList()
        val unsupported = mutableSetOf<UnsupportedControl>()
        val zoom = target?.takeIf { it.width < 0.95 }?.let { zoomFor(it, limits, moves, unsupported) }
        val exposure = limits?.takeIf { light.evDelta != 0.0 }?.let { exposureFor(light.evDelta, it, unsupported) }
        val camera = limits?.let { CameraSuggestion(zoom, exposure) }
        if (moves.isEmpty() && (camera == null || camera.isEmpty)) moves += MoveHint.HOLD

        val composition = compositionScore(raw[0], calibration)
        var framing = round1((10 - calibration.framingPenaltyPerPoint * gain.coerceAtLeast(0.0)).coerceIn(FRAMING_FLOOR, 10.0))
        var lighting = light.score
        for (issue in issues) {
            when (issue.kind) {
                IssueKind.FACE_CUT -> framing = minOf(framing, SceneCheck.FACE_CUT_CAP)
                IssueKind.FACE_IN_SHADOW -> lighting = minOf(lighting, SceneCheck.FACE_SHADOW_CAP)
                // Tips only: a small figure or a tilted horizon can be intended, so they never lower the score.
                IssueKind.FACE_TOO_SMALL, IssueKind.TILTED -> Unit
            }
        }
        val scores = listOf(ScoreDimension.LIGHTING to lighting, ScoreDimension.COMPOSITION to composition, ScoreDimension.FRAMING to framing)
        val blurry = sharpness != null && sharpness < SHARPNESS_PASS
        return ShotScore(
            overall = if (blurry) sharpness!! else round1(scores.sumOf { it.second } / scores.size),
            lighting = lighting,
            composition = composition,
            framing = framing,
            // On a tie, a dimension with a named scene problem leads, so its concrete advice is not hidden.
            priority = if (blurry) {
                ScoreDimension.SHARPNESS
            } else {
                scores.minWith(compareBy({ it.second }, { dim -> if (issues.any { it.dimension == dim.first && !it.kind.tipOnly }) 0 else 1 })).first
            },
            lightingIssue = light.issue,
            moves = moves,
            camera = camera,
            unsupported = unsupported,
            targetBox = target,
            forPhoto = limits == null,
            modelVersion = calibration.modelVersion,
            sharpness = sharpness,
            guideBox = guide,
            guideZoom = if (guide === target) zoom else guide?.let { zoomFor(it, limits, mutableListOf(), mutableSetOf()) },
            issues = issues
        )
    }

    /* Generated with the assistance of Anthropic Claude */
    /**
     * What Gemini returned for one frame (T-38): composition and framing on its own 1-10 scale, the better view it
     * suggests (normalized, any shape), and its tips. One answer gives the score, the box and the advice together.
     */
    data class CloudView(val composition: Double, val framing: Double, val view: NormalizedBox?, val tips: List<String>)

    private const val CLOUD_MIN_VIEW = 0.55
    private const val CLOUD_FULL_VIEW = 0.9
    private const val WEAKEST_LINK = 3.0

    /**
     * Gemini is strict (expert-best CADB photos average 5.6/10, expert-worst 3.2), so its scale is stretched to
     * the app's bands: about 3 for the worst, 5 for ordinary, 7 or more for the best.
     */
    fun cloudScale(raw: Double): Double = round1((1 + (raw - 2) * 1.6).coerceIn(0.0, 10.0))

    /**
     * The Better frame box from Gemini's view: same shape as the frame (it is reached by aiming and zooming),
     * at least [CLOUD_MIN_VIEW] of it, kept inside it, and dropped when it is nearly the full frame.
     */
    fun cloudTarget(view: NormalizedBox?): NormalizedBox? {
        if (view == null) return null
        val size = maxOf(view.width, view.height).coerceIn(CLOUD_MIN_VIEW, 1.0)
        if (size >= CLOUD_FULL_VIEW) return null
        val left = (view.centerX - size / 2).coerceIn(0.0, 1 - size)
        val top = (view.centerY - size / 2).coerceIn(0.0, 1 - size)
        return NormalizedBox(left, top, left + size, top + size)
    }

    /**
     * Score from Gemini's [cloud] answer with on-device lighting, sharpness and scene checks (T-38). The overall
     * weighs composition 50%, framing 30% and lighting 20%, and is never more than [WEAKEST_LINK] above the
     * weakest part, so one bad part cannot hide behind two good ones.
     */
    fun assembleCloud(
        cloud: CloudView,
        light: Lighting,
        limits: CameraLimits?,
        modelVersion: String,
        sharpness: Double? = null,
        scene: SceneFacts = SceneFacts()
    ): ShotScore {
        val issues = SceneCheck.issues(scene, forPhoto = limits == null)
        val faceCut = issues.firstOrNull { it.kind == IssueKind.FACE_CUT }
        val target = cloudTarget(cloud.view)?.takeIf { faceCut == null && !SceneCheck.cutsFace(it, scene) }
        val moves = (faceCut?.moves ?: target?.let(::directions).orEmpty()).toMutableList()
        val unsupported = mutableSetOf<UnsupportedControl>()
        val zoom = target?.takeIf { it.width < 0.95 }?.let { zoomFor(it, limits, moves, unsupported) }
        val exposure = limits?.takeIf { light.evDelta != 0.0 }?.let { exposureFor(light.evDelta, it, unsupported) }
        val camera = limits?.let { CameraSuggestion(zoom, exposure) }
        if (moves.isEmpty() && (camera == null || camera.isEmpty)) moves += MoveHint.HOLD

        val composition = cloudScale(cloud.composition)
        var framing = cloudScale(cloud.framing)
        var lighting = light.score
        for (issue in issues) {
            when (issue.kind) {
                IssueKind.FACE_CUT -> framing = minOf(framing, SceneCheck.FACE_CUT_CAP)
                IssueKind.FACE_IN_SHADOW -> lighting = minOf(lighting, SceneCheck.FACE_SHADOW_CAP)
                IssueKind.FACE_TOO_SMALL, IssueKind.TILTED -> Unit
            }
        }
        val scores = listOf(ScoreDimension.LIGHTING to lighting, ScoreDimension.COMPOSITION to composition, ScoreDimension.FRAMING to framing)
        val weighted = 0.5 * composition + 0.3 * framing + 0.2 * lighting
        val blurry = sharpness != null && sharpness < SHARPNESS_PASS
        return ShotScore(
            overall = if (blurry) sharpness!! else round1(minOf(weighted, scores.minOf { it.second } + WEAKEST_LINK)),
            lighting = lighting,
            composition = composition,
            framing = framing,
            priority = if (blurry) {
                ScoreDimension.SHARPNESS
            } else {
                scores.minWith(compareBy({ it.second }, { dim -> if (issues.any { it.dimension == dim.first && !it.kind.tipOnly }) 0 else 1 })).first
            },
            lightingIssue = light.issue,
            moves = moves,
            camera = camera,
            unsupported = unsupported,
            targetBox = target,
            forPhoto = limits == null,
            modelVersion = modelVersion,
            sharpness = sharpness,
            issues = issues,
            tips = cloud.tips,
            // The live T-35 guide draws guideBox: Gemini's box leads it. No box means Gemini keeps this framing.
            guideBox = target,
            guideZoom = zoom
        )
    }

    /** Which way to point the phone so the better view moves to the centre. */
    private fun directions(target: NormalizedBox): List<MoveHint> = buildList {
        val dx = target.centerX - 0.5
        val dy = target.centerY - 0.5
        if (dx < -CENTER_DEAD_ZONE) add(MoveHint.AIM_LEFT)
        if (dx > CENTER_DEAD_ZONE) add(MoveHint.AIM_RIGHT)
        if (dy < -CENTER_DEAD_ZONE) add(MoveHint.TILT_UP)
        if (dy > CENTER_DEAD_ZONE) add(MoveHint.TILT_DOWN)
    }

    /** Zoom that makes the smaller target fill the frame; the user moves closer when zoom cannot. */
    private fun zoomFor(target: NormalizedBox, limits: CameraLimits?, moves: MutableList<MoveHint>, unsupported: MutableSet<UnsupportedControl>): Double? {
        if (limits == null || !limits.zoomSupported) {
            if (limits != null) unsupported += UnsupportedControl.ZOOM
            moves += MoveHint.MOVE_CLOSER
            return null
        }
        val wanted = limits.zoomRatio / target.width
        if (wanted > limits.zoomMax + 0.05) moves += MoveHint.MOVE_CLOSER
        val reachable = round1(wanted).coerceIn(limits.zoomMin, limits.zoomMax)
        return reachable.takeIf { it - limits.zoomRatio >= ZOOM_WORTH_SUGGESTING }
    }

    /** Absolute EV on the device step and range, or null when it would not visibly change. */
    private fun exposureFor(evDelta: Double, limits: CameraLimits, unsupported: MutableSet<UnsupportedControl>): Double? {
        if (!limits.exposureSupported) {
            unsupported += UnsupportedControl.EXPOSURE
            return null
        }
        val stepped = ((limits.exposureEv + evDelta) / limits.exposureStep).roundToInt() * limits.exposureStep
        val clamped = stepped.coerceIn(limits.exposureMin, limits.exposureMax)
        return clamped.takeIf { abs(it - limits.exposureEv) >= limits.exposureStep / 2 }
    }

    /** Score band labels required by AC-05. */
    enum class Band { MAJOR_ISSUE, NEEDS_IMPROVEMENT, GOOD, STRONG }

    fun band(overall: Double): Band = when {
        overall < 4.0 -> Band.MAJOR_ISSUE
        overall < 7.0 -> Band.NEEDS_IMPROVEMENT
        overall < 9.0 -> Band.GOOD
        else -> Band.STRONG
    }

    private fun round1(value: Double) = (value * 10).roundToInt() / 10.0
}
