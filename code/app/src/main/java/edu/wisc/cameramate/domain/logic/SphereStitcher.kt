/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.domain.logic

import edu.wisc.cameramate.domain.model.FieldOfView
import edu.wisc.cameramate.domain.model.Vec3
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** Packed 0xRRGGBB pixels, row-major, already turned upright (EXIF orientation applied). */
class RgbImage(val width: Int, val height: Int, val pixels: IntArray) {
    init {
        require(width > 1 && height > 1 && pixels.size == width * height) { "Image size does not match its pixels." }
    }
}

/**
 * One shot to stitch. [rotation] is the row-major 3×3 matrix with world = rotation · device (Android sensor axes:
 * device x right, y up the screen, z out of the screen), already turned so yaw 0 is the direction the user faced at Start.
 */
class StitchShot(val image: RgbImage, val rotation: DoubleArray) {
    init {
        require(rotation.size == 9) { "A rotation needs nine values." }
    }
}

/** Small rotation helpers shared by the stitcher and its tests. */
object Rotations {
    fun multiply(a: DoubleArray, b: DoubleArray): DoubleArray = DoubleArray(9) { k ->
        val row = k / 3
        val col = k % 3
        a[row * 3] * b[col] + a[row * 3 + 1] * b[3 + col] + a[row * 3 + 2] * b[6 + col]
    }

    fun transpose(a: DoubleArray): DoubleArray = doubleArrayOf(a[0], a[3], a[6], a[1], a[4], a[7], a[2], a[5], a[8])

    /** Rotation by the rotation vector [v] (axis × angle in radians), using Rodrigues' formula. */
    fun exp(v: Vec3): DoubleArray {
        val angle = v.length
        if (angle < 1e-12) return doubleArrayOf(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0)
        val x = v.x / angle
        val y = v.y / angle
        val z = v.z / angle
        val s = sin(angle)
        val c = 1 - cos(angle)
        return doubleArrayOf(
            1 - c * (y * y + z * z), -s * z + c * x * y, s * y + c * x * z,
            s * z + c * x * y, 1 - c * (x * x + z * z), -s * x + c * y * z,
            -s * y + c * x * z, s * x + c * y * z, 1 - c * (x * x + y * y)
        )
    }

    /** Rotation vector of [r]; accurate for the small angles the stitcher deals with. */
    fun log(r: DoubleArray): Vec3 {
        val cosAngle = ((r[0] + r[4] + r[8] - 1) / 2).coerceIn(-1.0, 1.0)
        val angle = kotlin.math.acos(cosAngle)
        val axis = Vec3(r[7] - r[5], r[2] - r[6], r[3] - r[1])
        if (angle < 1e-9) return axis * 0.5
        return axis * (angle / (2 * sin(angle)))
    }

    /**
     * Turns a sensor matrix so that yaw is measured from [startYawDeg]: the result maps a direction with yaw ψ to
     * one with yaw ψ − start, matching [PhoneOrientation.direction].
     */
    fun yawRelative(matrix: List<Float>, startYawDeg: Double): DoubleArray {
        require(matrix.size == 9) { "A rotation needs nine values." }
        val s = Math.toRadians(startYawDeg)
        val turn = doubleArrayOf(cos(s), -sin(s), 0.0, sin(s), cos(s), 0.0, 0.0, 0.0, 1.0)
        return multiply(turn, DoubleArray(9) { matrix[it].toDouble() })
    }
}

/**
 * Stitches a complete sphere shot set into one equirectangular image (T-18, AC-16), entirely on the phone.
 *
 * 1. Each shot starts at its recorded sensor pose with a pinhole camera of the recorded field of view.
 * 2. [align] lines up every neighbouring pair: from matched [features] when there are enough (T-22; the rotation that
 *    brings most matches together, found robustly so stray matches do not count), otherwise by matching the overlap as a
 *    whole on a shared tangent plane (normalised cross-correlation over shift and in-plane rotation). It then solves one
 *    rotation correction per shot with a weak pull towards the sensor pose, estimates a common focal-length correction,
 *    and per-shot colour gains. Overlaps with too little detail are skipped, so plain walls and sky keep the sensor pose.
 * 3. [renderRows] draws any band of output rows: low frequencies are feather-blended across overlaps, detail comes
 *    from the single best shot, so seams are soft without ghosting. Rows can be rendered on several threads.
 */
class SphereStitcher(
    shots: List<StitchShot>,
    private val fov: FieldOfView,
    val outWidth: Int = DEFAULT_WIDTH,
    private val features: ShotFeatures? = null
) {
    val outHeight = outWidth / 2

    private val count = shots.size
    private val images = shots.map { it.image }
    private val rotations = Array(count) { shots[it].rotation.copyOf() }
    private val corrections = Array(count) { Vec3(0.0, 0.0, 0.0) }
    private val gray = images.map { Gray.from(it) }
    private val gains = Array(count) { doubleArrayOf(1.0, 1.0, 1.0) }

    /** Common correction to the focal length implied by the recorded field of view (1 = as recorded). */
    var focalScale = 1.0
        private set(value) {
            field = value
            halfTanH = tan(Math.toRadians(fov.horizontalDeg / 2)) / value
            halfTanV = tan(Math.toRadians(fov.verticalDeg / 2)) / value
        }

    // Cached per focal scale: they are read for every output pixel.
    private var halfTanH = tan(Math.toRadians(fov.horizontalDeg / 2))
    private var halfTanV = tan(Math.toRadians(fov.verticalDeg / 2))

    /** Neighbouring pairs whose overlap had enough detail to be matched in the last alignment pass. */
    var pairsMatched = 0
        private set

    /** Neighbouring pairs considered in the last alignment pass. */
    var pairsTried = 0
        private set

    /** Neighbouring pairs lined up from matched features in the last alignment pass (T-22). */
    var pairsMatchedByFeatures = 0
        private set

    /** How each neighbouring pair was lined up and how well it agrees after [align]. */
    var pairReports: List<PairReport> = emptyList()
        private set

    init {
        require(count >= 2) { "At least two shots are needed." }
        require(outWidth >= 64 && outWidth % 2 == 0) { "The output width must be even." }
        require(fov.horizontalDeg in 10.0..170.0 && fov.verticalDeg in 10.0..170.0) { "The field of view is out of range." }
    }

    fun rotation(index: Int): DoubleArray = rotations[index].copyOf()

    /** Total correction applied to a shot's sensor pose, as a rotation vector in radians. */
    fun correction(index: Int): Vec3 = corrections[index]

    fun gain(index: Int): DoubleArray = gains[index].copyOf()

    /** Tangents of half the horizontal and vertical field of view after the focal-length correction. */
    val halfTangents: Pair<Double, Double> get() = halfTanH to halfTanV

    /** Runs pose, focal-length and colour alignment. [tick] is called often so the caller can cancel by throwing. */
    fun align(tick: () -> Unit = {}, progress: (Double) -> Unit = {}) {
        blend = null
        progress(0.0)
        // Some cameras (the emulator's, for one) report a field of view far from what they deliver, so look widely first.
        searchFocalScaleWidely(tick)
        progress(0.25)
        refinePoses(tick)
        progress(0.45)
        estimateFocalScale(tick)
        progress(0.65)
        refinePoses(tick)
        progress(0.9)
        estimateGains(tick)
        pairReports = measurePairs()
        progress(1.0)
    }

    // ---------------------------------------------------------------- camera model

    /** Half-angle of the frame diagonal, used to skip shots that cannot cover a direction. */
    private fun halfDiagonalRad(): Double = kotlin.math.atan(sqrt(halfTanH * halfTanH + halfTanV * halfTanV))

    private fun axis(index: Int): Vec3 {
        val r = rotations[index]
        return Vec3(-r[2], -r[5], -r[8])
    }

    // ---------------------------------------------------------------- pose refinement

    private class Match(val i: Int, val j: Int, val delta: Vec3, val weight: Double)

    /** Field of view the current focal scale implies, in degrees (horizontal, vertical). */
    private fun effectiveFovDeg(): Pair<Double, Double> =
        Math.toDegrees(2 * kotlin.math.atan(halfTanH)) to Math.toDegrees(2 * kotlin.math.atan(halfTanV))

    private fun candidatePairs(widest: Boolean = false): List<Pair<Int, Int>> {
        val (h, v) = effectiveFovDeg()
        val span = if (widest) max(max(fov.horizontalDeg, fov.verticalDeg), max(h, v)) else max(h, v)
        val limit = cos(Math.toRadians(0.92 * span))
        val pairs = mutableListOf<Pair<Int, Int>>()
        for (i in 0 until count) for (j in i + 1 until count) if ((axis(i) dot axis(j)) > limit) pairs += i to j
        return pairs
    }

    /** Pairs matched in the last pose pass; only these are trusted for colour gains. */
    private var matchedPairs: List<Pair<Int, Int>> = emptyList()

    private fun refinePoses(tick: () -> Unit) {
        val pairs = candidatePairs()
        pairsTried = pairs.size
        // Pairs with matched features are lined up from them; the rest by matching the overlap as a whole, once.
        val featured = pairs.filter { (i, j) ->
            tick()
            featureMatch(i, j) != null
        }
        val featuredSet = featured.toSet()
        var byPattern = pairs.filter { it !in featuredSet }.mapNotNull { (i, j) ->
            tick()
            matchPair(i, j)
        }
        pairsMatchedByFeatures = featured.size
        pairsMatched = featured.size + byPattern.size
        matchedPairs = featured + byPattern.map { it.i to it.j }
        patternPairs = byPattern.map { it.i to it.j }.toSet()
        if (pairsMatched == 0) return
        if (featured.isEmpty()) {
            applyStep(solve(byPattern + links(pairs, matchedPairs.toSet())))
            return
        }
        // T-22: every matched feature is a direction that two shots must agree on. All shots are adjusted together so
        // that they do, for all pairs at once (bundle adjustment of the rotations). Each round relinearises; a match far
        // from what the rest agree on (a moving leg, a repeated floor pattern, a near object) counts less and less, with a
        // scale that starts wide so shots far off at first are brought in instead of being written off. A pair whose
        // matches as a whole still disagree afterwards was matched wrongly; it is dropped and the rest solved again.
        var active = featured
        rejectedPairs = emptySet()
        for (pass in 0 until REJECT_PASSES) {
            matchedPairs = active + byPattern.map { it.i to it.j }
            for (round in 0 until BUNDLE_ROUNDS) {
                tick()
                val scale = Math.toRadians(max(ROBUST_SCALE_DEG, ROBUST_START_DEG / (1 shl round)))
                val step = bundleStep(active, byPattern, links(pairs, matchedPairs.toSet()), scale)
                applyStep(step)
                // The overlap matches are not redone; what this step already applied is taken off them.
                byPattern = byPattern.map { Match(it.i, it.j, it.delta - (step[it.j] - step[it.i]), it.weight) }
            }
            val wrong = active.filter { (i, j) -> pairResidualsDeg(i, j).let { it.isNotEmpty() && it[it.size / 2] > REJECT_DEG } }
            if (wrong.isEmpty()) break
            rejectedPairs = rejectedPairs + wrong
            active = active - wrong.toSet()
        }
        pairsMatchedByFeatures = active.size
        pairsMatched = active.size + byPattern.size
        matchedPairs = active + byPattern.map { it.i to it.j }
    }

    /** Pairs whose features were matched but disagreed with the rest after alignment; reported, not used. */
    private var rejectedPairs: Set<Pair<Int, Int>> = emptySet()

    /** Sorted angles between the agreeing matched features of a pair at the current poses. */
    private fun pairResidualsDeg(i: Int, j: Int): List<Double> {
        val pair = featurePairs[i to j] ?: return emptyList()
        val agree = pair.agree ?: return emptyList()
        val px = pair.pixels
        return (0 until px.size / 4).filter { agree[it] }.map {
            RotationFit.angleDeg(
                worldRay(i, px[4 * it].toDouble(), px[4 * it + 1].toDouble()),
                worldRay(j, px[4 * it + 2].toDouble(), px[4 * it + 3].toDouble())
            )
        }.sorted()
    }

    /**
     * T-19: an overlap too plain to match (a white ceiling, say) still links its two shots weakly, so a shot with no
     * usable overlap follows its matched neighbours (sensor drift is shared) instead of keeping its raw pose.
     */
    private fun links(pairs: List<Pair<Int, Int>>, matched: Set<Pair<Int, Int>>): List<Match> =
        pairs.filter { it !in matched }.map { (i, j) -> Match(i, j, corrections[i] - corrections[j], NEIGHBOUR_LINK) }

    private fun applyStep(step: Array<Vec3>) {
        for (i in 0 until count) {
            rotations[i] = Rotations.multiply(Rotations.exp(step[i]), rotations[i])
            corrections[i] = corrections[i] + step[i]
        }
    }

    /**
     * One Gauss–Newton step over all shots' rotation corrections. A feature match's residual is the difference of its
     * two world directions, d = Ri·a − Rj·b; turning shot i by a small ω changes Ri·a by ω × Ri·a. Overlap matches,
     * links and the pull towards the sensor pose enter as in [solve], scaled to count like [PATTERN_EQUIVALENT] matches.
     */
    private fun bundleStep(featured: List<Pair<Int, Int>>, byPattern: List<Match>, links: List<Match>, scale: Double): Array<Vec3> {
        val n = 3 * count
        val h = Array(n) { DoubleArray(n) }
        val g = DoubleArray(n)
        fun addBlock(r: Int, c: Int, m: DoubleArray) {
            for (p in 0..2) for (q in 0..2) h[3 * r + p][3 * c + q] += m[p * 3 + q]
        }
        for ((i, j) in featured) {
            val pair = featurePairs[i to j] ?: continue
            val agree = pair.agree ?: continue
            val px = pair.pixels
            for (k in agree.indices) {
                if (!agree[k]) continue
                val a = worldRay(i, px[4 * k].toDouble(), px[4 * k + 1].toDouble())
                val b = worldRay(j, px[4 * k + 2].toDouble(), px[4 * k + 3].toDouble())
                val d = a - b
                // Soft-L1: full weight for small residuals, falling off as 1/|d| for large ones.
                val w = 1 / sqrt(1 + (d dot d) / (scale * scale))
                // d(ω) ≈ d − [a]× ωi + [b]× ωj
                val ja = skew(a, -1.0)
                val jb = skew(b, 1.0)
                addBlock(i, i, normal(ja, ja, w))
                addBlock(j, j, normal(jb, jb, w))
                addBlock(i, j, normal(ja, jb, w))
                addBlock(j, i, normal(jb, ja, w))
                val dv = doubleArrayOf(d.x, d.y, d.z)
                for (p in 0..2) {
                    var si = 0.0
                    var sj = 0.0
                    for (q in 0..2) {
                        si += ja[q * 3 + p] * dv[q]
                        sj += jb[q * 3 + p] * dv[q]
                    }
                    g[3 * i + p] -= w * si
                    g[3 * j + p] -= w * sj
                }
            }
        }
        // Pattern matches and links: weight·|ωj − ωi − Δ|²; prior: weight·|correction + ω|². Pattern matches that
        // disagree with the rest also lose weight.
        val pattern = byPattern.map {
            val misfit = it.delta.length / scale
            Match(it.i, it.j, it.delta, it.weight / sqrt(1 + misfit * misfit))
        }
        for (m in pattern + links) {
            val w = m.weight * PATTERN_EQUIVALENT
            for (p in 0..2) {
                h[3 * m.i + p][3 * m.i + p] += w
                h[3 * m.j + p][3 * m.j + p] += w
                h[3 * m.i + p][3 * m.j + p] -= w
                h[3 * m.j + p][3 * m.i + p] -= w
            }
            val dv = doubleArrayOf(m.delta.x, m.delta.y, m.delta.z)
            for (p in 0..2) {
                g[3 * m.j + p] += w * dv[p]
                g[3 * m.i + p] -= w * dv[p]
            }
        }
        for (i in 0 until count) {
            val c = doubleArrayOf(corrections[i].x, corrections[i].y, corrections[i].z)
            for (p in 0..2) {
                val prior = POSE_PRIOR * PATTERN_EQUIVALENT
                h[3 * i + p][3 * i + p] += prior
                g[3 * i + p] -= prior * c[p]
            }
        }
        val x = LinearSolver.solve(h, arrayOf(g))[0]
        return Array(count) { Vec3(x[3 * it], x[3 * it + 1], x[3 * it + 2]) }
    }

    /** [sign]·[v]×, row-major: the matrix with ([v]×)·ω = v × ω. */
    private fun skew(v: Vec3, sign: Double): DoubleArray =
        doubleArrayOf(0.0, -v.z, v.y, v.z, 0.0, -v.x, -v.y, v.x, 0.0).also { m -> for (k in m.indices) m[k] *= sign }

    /** w·Aᵀ·B for 3 × 3 row-major A and B. */
    private fun normal(a: DoubleArray, b: DoubleArray, w: Double): DoubleArray = DoubleArray(9) { k ->
        val r = k / 3
        val c = k % 3
        w * (a[r] * b[c] + a[3 + r] * b[3 + c] + a[6 + r] * b[6 + c])
    }

    // ---------------------------------------------------------------- feature matching (T-22)

    /** Matched feature positions of a pair (xa, ya, xb, yb per match) and which matches agreed with the last fit. */
    private class FeaturePair(val pixels: FloatArray) {
        var agree: BooleanArray? = null
    }

    private val featurePoints = HashMap<Int, FloatArray>()
    private val featurePairs = HashMap<Pair<Int, Int>, FeaturePair?>()
    private var patternPairs: Set<Pair<Int, Int>> = emptySet()

    /** Direction in device axes of pixel ([x], [y]) of shot [s], with the current focal-length correction. */
    private fun deviceRay(s: Int, x: Double, y: Double): Vec3 {
        val image = images[s]
        val nx = 2 * (x + 0.5) / image.width - 1
        val ny = 2 * (y + 0.5) / image.height - 1
        return Vec3(nx * halfTanH, -ny * halfTanV, -1.0).normalized()
    }

    private fun worldRay(s: Int, x: Double, y: Double): Vec3 = RotationFit.apply(rotations[s], deviceRay(s, x, y))

    /** Features of shot [from] that the current poses put inside shot [to], with a wide margin for sensor error. */
    private fun overlapCandidates(from: Int, to: Int, points: FloatArray): IntArray {
        val r = rotations[to]
        val out = ArrayList<Int>()
        for (k in 0 until points.size / 2) {
            val w = worldRay(from, points[2 * k].toDouble(), points[2 * k + 1].toDouble())
            val dz = r[2] * w.x + r[5] * w.y + r[8] * w.z
            if (dz >= -1e-6) continue
            val nx = (r[0] * w.x + r[3] * w.y + r[6] * w.z) / -dz / halfTanH
            val ny = (r[1] * w.x + r[4] * w.y + r[7] * w.z) / -dz / halfTanV
            if (abs(nx) < OVERLAP_MARGIN && abs(ny) < OVERLAP_MARGIN) out += k
        }
        return out.toIntArray()
    }

    /** Matched features of pair ([i], [j]), found once and kept; null when there are too few. */
    private fun featurePair(i: Int, j: Int): FeaturePair? {
        val source = features ?: return null
        val key = i to j
        if (key in featurePairs) return featurePairs[key]
        val a = featurePoints.getOrPut(i) { source.points(i) }
        val b = featurePoints.getOrPut(j) { source.points(j) }
        val m = source.match(i, j, overlapCandidates(i, j, a), overlapCandidates(j, i, b))
        val pair = if (m.size / 2 < MIN_FEATURE_INLIERS) {
            null
        } else {
            FeaturePair(
                FloatArray(m.size * 2) { k ->
                    val n = k / 4
                    when (k % 4) {
                        0 -> a[2 * m[2 * n]]
                        1 -> a[2 * m[2 * n] + 1]
                        2 -> b[2 * m[2 * n + 1]]
                        else -> b[2 * m[2 * n + 1] + 1]
                    }
                }
            )
        }
        featurePairs[key] = pair
        return pair
    }

    /** Rotation Δ that, applied to shot j, brings its matched features onto shot i's; null when too few agree. */
    private fun featureMatch(i: Int, j: Int): Match? {
        val pair = featurePair(i, j) ?: return null
        val px = pair.pixels
        val n = px.size / 4
        val a = List(n) { worldRay(i, px[4 * it].toDouble(), px[4 * it + 1].toDouble()) }
        val b = List(n) { worldRay(j, px[4 * it + 2].toDouble(), px[4 * it + 3].toDouble()) }
        val (q, agree) = RotationFit.robust(b, a, FEATURE_TOLERANCE_DEG, RANSAC_ROUNDS, i * 1000L + j) ?: return null
        val inliers = agree.count { it }
        if (inliers < MIN_FEATURE_INLIERS || inliers < n * MIN_INLIER_SHARE) {
            pair.agree = null
            return null
        }
        val delta = Rotations.log(q)
        if (Math.toDegrees(delta.length) > MAX_FEATURE_CORRECTION_DEG) return null
        pair.agree = agree
        return Match(i, j, delta, FEATURE_WEIGHT * min(1.0, inliers / FULL_WEIGHT_INLIERS))
    }

    /** Reports every neighbouring pair: how it was lined up and, with features, how far apart they still are. */
    private fun measurePairs(): List<PairReport> = candidatePairs().map { (i, j) ->
        val pair = featurePairs[i to j]
        val agree = pair?.agree
        when {
            pair != null && agree != null -> {
                val angles = pairResidualsDeg(i, j)
                val method = if ((i to j) in rejectedPairs) "rejected" else "features"
                PairReport(i, j, method, pair.pixels.size / 4, angles.size, percentile(angles, 0.5), percentile(angles, 0.75))
            }
            (i to j) in patternPairs -> PairReport(i, j, "pattern", pair?.pixels?.size?.div(4) ?: 0)
            else -> PairReport(i, j, "none", pair?.pixels?.size?.div(4) ?: 0)
        }
    }

    private fun percentile(sorted: List<Double>, p: Double): Double = if (sorted.isEmpty()) Double.NaN else sorted[((sorted.size - 1) * p).roundToInt()]

    /** Least-squares rotation step per shot: δj − δi = Δij for each match, plus a weak pull towards the sensor pose. */
    private fun solve(matches: List<Match>): Array<Vec3> {
        val a = Array(count) { DoubleArray(count) }
        val b = Array(3) { DoubleArray(count) }
        for (m in matches) {
            a[m.i][m.i] += m.weight
            a[m.j][m.j] += m.weight
            a[m.i][m.j] -= m.weight
            a[m.j][m.i] -= m.weight
            val d = doubleArrayOf(m.delta.x, m.delta.y, m.delta.z)
            for (c in 0..2) {
                b[c][m.j] += m.weight * d[c]
                b[c][m.i] -= m.weight * d[c]
            }
        }
        for (i in 0 until count) {
            a[i][i] += POSE_PRIOR
            val c = corrections[i]
            b[0][i] -= POSE_PRIOR * c.x
            b[1][i] -= POSE_PRIOR * c.y
            b[2][i] -= POSE_PRIOR * c.z
        }
        val x = LinearSolver.solve(a, b)
        return Array(count) { Vec3(x[0][it], x[1][it], x[2][it]) }
    }

    /** Tangent-plane frame centred between two shots' axes: e1 × e2 = m. */
    private class Plane(val m: Vec3, val e1: Vec3, val e2: Vec3, val halfTan: Double)

    private fun plane(i: Int, j: Int): Plane? {
        val sum = axis(i) + axis(j)
        if (sum.length < 1e-6) return null
        val m = sum.normalized()
        val up = if (abs(m.z) > 0.9) Vec3(0.0, 1.0, 0.0) else Vec3(0.0, 0.0, 1.0)
        val e1 = (up cross m).normalized()
        val e2 = m cross e1
        val (h, v) = effectiveFovDeg()
        val halfAngle = Math.toRadians(PATCH_FRACTION * minOf(h, v))
        return Plane(m, e1, e2, tan(halfAngle))
    }

    /**
     * Finds the rotation Δ that, applied to shot j, lines its overlap up with shot i. Content moved by (tx, ty) on the
     * tangent plane and turned by φ about its centre corresponds to Δ = −ty·e1 + tx·e2 + φ·m.
     */
    private fun matchPair(i: Int, j: Int): Match? {
        val p = plane(i, j) ?: return null
        val n = PATCH_SIZE
        val a = renderGrayPatch(i, p, n)
        val b = renderGrayPatch(j, p, n)
        var both = 0
        var sum = 0.0
        var sumSq = 0.0
        for (k in a.indices) if (!a[k].isNaN() && !b[k].isNaN()) {
            both++
            sum += a[k]
            sumSq += a[k] * a[k]
        }
        val coverage = both.toDouble() / (n * n)
        if (coverage < MIN_COVERAGE) return null
        val variance = sumSq / both - (sum / both) * (sum / both)
        if (variance < MIN_TEXTURE * MIN_TEXTURE) return null

        // Coarse search on a 4× smaller patch, then refine at full size.
        val f = 4
        val ca = downsample(a, n, f)
        val cb = downsample(b, n, f)
        val nc = n / f
        val degPerCoarsePx = Math.toDegrees(2 * p.halfTan / nc)
        val range = ceil(MAX_SHIFT_DEG / degPerCoarsePx).toInt().coerceIn(2, nc / 3)
        val minCoarse = (nc * nc * MIN_OVERLAP).toInt()
        var best = Triple(0.0, 0.0, 0.0)
        var bestScore = -2.0
        for (phiDeg in -2..2) {
            val phi = Math.toRadians(phiDeg.toDouble())
            for (ty in -range..range) for (tx in -range..range) {
                val s = ncc(ca, cb, nc, tx.toDouble(), ty.toDouble(), phi, minCoarse)
                if (s > bestScore) {
                    bestScore = s
                    best = Triple(tx.toDouble(), ty.toDouble(), phi)
                }
            }
        }
        if (bestScore < -1.0) return null
        val minFine = (n * n * MIN_OVERLAP).toInt()
        var tx = best.first * f
        var ty = best.second * f
        var phi = best.third
        var score = -2.0
        for (dy in -f - 1..f + 1) for (dx in -f - 1..f + 1) {
            val s = ncc(a, b, n, best.first * f + dx, best.second * f + dy, phi, minFine)
            if (s > score) {
                score = s
                tx = best.first * f + dx
                ty = best.second * f + dy
            }
        }
        val phi0 = phi
        for (k in -3..3) {
            val candidate = phi0 + Math.toRadians(0.25 * k)
            val s = ncc(a, b, n, tx, ty, candidate, minFine)
            if (s > score) {
                score = s
                phi = candidate
            }
        }
        val tx0 = tx
        val ty0 = ty
        for (dy in -1..1) for (dx in -1..1) {
            val s = ncc(a, b, n, tx0 + dx, ty0 + dy, phi, minFine)
            if (s > score) {
                score = s
                tx = tx0 + dx
                ty = ty0 + dy
            }
        }
        if (score < MIN_NCC) return null
        // Sub-pixel peak from a parabola through the neighbouring scores.
        tx += parabolaPeak(ncc(a, b, n, tx - 1, ty, phi, minFine), score, ncc(a, b, n, tx + 1, ty, phi, minFine))
        ty += parabolaPeak(ncc(a, b, n, tx, ty - 1, phi, minFine), score, ncc(a, b, n, tx, ty + 1, phi, minFine))
        val unitsPerPx = 2 * p.halfTan / n
        val sx = tx * unitsPerPx
        val sy = ty * unitsPerPx
        val delta = p.e1 * (-sy) + p.e2 * sx + p.m * phi
        if (Math.toDegrees(delta.length) > MAX_CORRECTION_DEG) return null
        return Match(i, j, delta, score * score * coverage)
    }

    private fun parabolaPeak(left: Double, centre: Double, right: Double): Double {
        if (left < -1.0 || right < -1.0) return 0.0
        val denominator = left - 2 * centre + right
        if (denominator >= -1e-9) return 0.0
        return (0.5 * (left - right) / denominator).coerceIn(-0.5, 0.5)
    }

    /** Grey values of shot [s] seen through tangent [plane], NaN where the shot does not cover it. */
    private fun renderGrayPatch(s: Int, plane: Plane, n: Int): FloatArray {
        val out = FloatArray(n * n)
        val r = rotations[s]
        val g = gray[s]
        val unit = 2 * plane.halfTan / n
        val tanH = halfTanH
        val tanV = halfTanV
        for (row in 0 until n) {
            val y = (row + 0.5 - n / 2.0) * unit
            for (col in 0 until n) {
                val x = (col + 0.5 - n / 2.0) * unit
                val wx = plane.m.x + x * plane.e1.x + y * plane.e2.x
                val wy = plane.m.y + x * plane.e1.y + y * plane.e2.y
                val wz = plane.m.z + x * plane.e1.z + y * plane.e2.z
                val dz = r[2] * wx + r[5] * wy + r[8] * wz
                if (dz >= -1e-9) {
                    out[row * n + col] = Float.NaN
                    continue
                }
                val inv = -1.0 / dz
                val nx = (r[0] * wx + r[3] * wy + r[6] * wz) * inv / tanH
                val ny = -(r[1] * wx + r[4] * wy + r[7] * wz) * inv / tanV
                out[row * n + col] = if (abs(nx) > EDGE || abs(ny) > EDGE) Float.NaN else g.sample(nx, ny)
            }
        }
        return out
    }

    private fun downsample(src: FloatArray, n: Int, f: Int): FloatArray {
        val m = n / f
        return FloatArray(m * m) { k ->
            val row = k / m
            val col = k % m
            var sum = 0f
            var nan = false
            for (dy in 0 until f) for (dx in 0 until f) {
                val v = src[(row * f + dy) * n + col * f + dx]
                if (v.isNaN()) nan = true else sum += v
            }
            if (nan) Float.NaN else sum / (f * f)
        }
    }

    /** Normalised cross-correlation of [a] with [b] moved by (tx, ty) pixels and turned by [phi]; −2 if too little overlap. */
    private fun ncc(a: FloatArray, b: FloatArray, n: Int, tx: Double, ty: Double, phi: Double, minCount: Int): Double {
        val c = cos(phi)
        val s = sin(phi)
        val half = n / 2.0
        var cnt = 0
        var sa = 0.0
        var sb = 0.0
        var saa = 0.0
        var sbb = 0.0
        var sab = 0.0
        for (row in 0 until n) {
            val yc = row + 0.5 - half - ty
            for (col in 0 until n) {
                val va = a[row * n + col]
                if (va.isNaN()) continue
                val xc = col + 0.5 - half - tx
                val u = c * xc + s * yc + half - 0.5
                val v = -s * xc + c * yc + half - 0.5
                val vb = bilinear(b, n, u, v)
                if (vb.isNaN()) continue
                cnt++
                sa += va
                sb += vb
                saa += va * va
                sbb += vb * vb
                sab += va * vb
            }
        }
        if (cnt < minCount || cnt < 8) return -2.0
        val varA = saa - sa * sa / cnt
        val varB = sbb - sb * sb / cnt
        if (varA <= 1e-6 || varB <= 1e-6) return -2.0
        return (sab - sa * sb / cnt) / sqrt(varA * varB)
    }

    private fun bilinear(p: FloatArray, n: Int, u: Double, v: Double): Float {
        if (u < 0 || v < 0 || u > n - 1 || v > n - 1) return Float.NaN
        val x0 = min(floor(u).toInt(), n - 2)
        val y0 = min(floor(v).toInt(), n - 2)
        val fx = (u - x0).toFloat()
        val fy = (v - y0).toFloat()
        val i = y0 * n + x0
        val p00 = p[i]
        val p10 = p[i + 1]
        val p01 = p[i + n]
        val p11 = p[i + n + 1]
        val top = p00 + (p10 - p00) * fx
        val bottom = p01 + (p11 - p01) * fx
        return top + (bottom - top) * fy
    }

    // ---------------------------------------------------------------- focal length

    /**
     * Coarse search over focal scales from 0.5× to 2× with the sensor poses, allowing for pose errors by a shift
     * search. Keeps 1 unless another scale matches the overlaps clearly better.
     */
    private fun searchFocalScaleWidely(tick: () -> Unit) {
        val pairs = candidatePairs(widest = true)
        if (pairs.isEmpty()) return
        val n = PATCH_SIZE / 2
        val f = 2
        fun score(scale: Double): Double {
            focalScale = scale
            var total = 0.0
            for ((i, j) in pairs) {
                tick()
                val p = plane(i, j) ?: continue
                val a = renderGrayPatch(i, p, n)
                val b = renderGrayPatch(j, p, n)
                if (!hasTexture(a, b)) continue
                val ca = downsample(a, n, f)
                val cb = downsample(b, n, f)
                val nc = n / f
                val range = ceil(MAX_SHIFT_DEG / Math.toDegrees(2 * p.halfTan / nc)).toInt().coerceIn(2, nc / 3)
                var best = 0.0
                for (ty in -range..range) for (tx in -range..range) {
                    best = max(best, ncc(ca, cb, nc, tx.toDouble(), ty.toDouble(), 0.0, (nc * nc * MIN_OVERLAP).toInt()))
                }
                total += best
            }
            return total / pairs.size
        }
        val baseline = score(1.0)
        var bestScale = 1.0
        var bestScore = baseline
        var scale = 0.5
        while (scale <= 2.0) {
            if (abs(scale - 1.0) > 0.03) {
                val s = score(scale)
                if (s > bestScore) {
                    bestScore = s
                    bestScale = scale
                }
            }
            scale *= 1.06
        }
        focalScale = if (bestScore - baseline > MIN_WIDE_FOCAL_GAIN) bestScale else 1.0
    }

    private fun hasTexture(a: FloatArray, b: FloatArray): Boolean {
        var both = 0
        var sum = 0.0
        var sumSq = 0.0
        for (k in a.indices) if (!a[k].isNaN() && !b[k].isNaN()) {
            both++
            sum += a[k]
            sumSq += a[k] * a[k]
        }
        if (both < a.size * MIN_COVERAGE) return false
        return sumSq / both - (sum / both) * (sum / both) >= MIN_TEXTURE * MIN_TEXTURE
    }

    /** Tries focal-length corrections close to the current one; keeps it unless another clearly matches the overlaps better. */
    private fun estimateFocalScale(tick: () -> Unit) {
        val start = focalScale
        val n = PATCH_SIZE
        // Poses were just refined, so only a pixel of shift is left to search for.
        fun pairScore(i: Int, j: Int): Double {
            tick()
            val p = plane(i, j) ?: return 0.0
            val a = renderGrayPatch(i, p, n)
            val b = renderGrayPatch(j, p, n)
            var best = -2.0
            for (dy in -1..1) for (dx in -1..1) best = max(best, ncc(a, b, n, dx.toDouble(), dy.toDouble(), 0.0, (n * n * MIN_OVERLAP).toInt()))
            return best
        }
        // Score the fixed set of pairs that matched; a pair that stops overlapping counts as 0, so it cannot raise the mean.
        val pairs = matchedPairs
        if (pairs.isEmpty()) return
        fun score(scale: Double): Double {
            focalScale = scale
            return pairs.sumOf { (i, j) -> max(0.0, pairScore(i, j)) } / pairs.size
        }
        val steps = -7..7
        val scores = steps.associateWith { score(start * (1 + 0.02 * it)) }
        val bestStep = scores.maxBy { it.value }.key
        var bestScale = start * (1 + 0.02 * bestStep)
        var bestScore = scores.getValue(bestStep)
        // A parabola through the best grid point and its neighbours places the peak between grid steps.
        if (bestStep - 1 in steps && bestStep + 1 in steps) {
            val offset = parabolaPeak(scores.getValue(bestStep - 1), bestScore, scores.getValue(bestStep + 1))
            if (offset != 0.0) {
                val candidate = start * (1 + 0.02 * (bestStep + offset))
                val s = score(candidate)
                if (s >= bestScore) {
                    bestScore = s
                    bestScale = candidate
                }
            }
        }
        focalScale = if (bestScore - scores.getValue(0) > MIN_FOCAL_GAIN) bestScale else start
    }

    // ---------------------------------------------------------------- colour gains

    /** One gain per shot and colour channel so overlapping shots agree in brightness (least squares with a prior of 1). */
    private fun estimateGains(tick: () -> Unit) {
        // Only overlaps that lined up: comparing misaligned content would invent brightness differences.
        val pairs = matchedPairs
        val a = Array(3) { Array(count) { DoubleArray(count) } }
        val b = Array(3) { DoubleArray(count) }
        val rgbI = DoubleArray(3)
        val rgbJ = DoubleArray(3)
        for ((i, j) in pairs) {
            tick()
            val p = plane(i, j) ?: continue
            val n = PATCH_SIZE / 2
            val unit = 2 * p.halfTan / n
            val sumI = DoubleArray(3)
            val sumJ = DoubleArray(3)
            var samples = 0
            for (row in 0 until n) for (col in 0 until n) {
                val x = (col + 0.5 - n / 2.0) * unit
                val y = (row + 0.5 - n / 2.0) * unit
                val w = p.m + p.e1 * x + p.e2 * y
                if (!sampleColor(i, w.x, w.y, w.z, rgbI, applyGain = false)) continue
                if (!sampleColor(j, w.x, w.y, w.z, rgbJ, applyGain = false)) continue
                for (c in 0..2) {
                    sumI[c] += rgbI[c]
                    sumJ[c] += rgbJ[c]
                }
                samples++
            }
            if (samples < n * n * MIN_OVERLAP) continue
            val weight = samples.toDouble() / (n * n)
            for (c in 0..2) {
                val ii = sumI[c] / samples
                val jj = sumJ[c] / samples
                a[c][i][i] += weight * (2 * ii * ii / (GAIN_NOISE * GAIN_NOISE) + 2 / (GAIN_PRIOR * GAIN_PRIOR))
                a[c][j][j] += weight * (2 * jj * jj / (GAIN_NOISE * GAIN_NOISE) + 2 / (GAIN_PRIOR * GAIN_PRIOR))
                a[c][i][j] -= weight * 2 * ii * jj / (GAIN_NOISE * GAIN_NOISE)
                a[c][j][i] -= weight * 2 * ii * jj / (GAIN_NOISE * GAIN_NOISE)
                b[c][i] += weight * 2 / (GAIN_PRIOR * GAIN_PRIOR)
                b[c][j] += weight * 2 / (GAIN_PRIOR * GAIN_PRIOR)
            }
        }
        for (c in 0..2) {
            for (i in 0 until count) {
                a[c][i][i] += 1e-3
                b[c][i] += 1e-3
            }
            val g = LinearSolver.solve(a[c], arrayOf(b[c]))[0]
            for (i in 0 until count) gains[i][c] = g[i].coerceIn(MIN_GAIN, MAX_GAIN)
        }
    }

    // ---------------------------------------------------------------- rendering

    /** Colour of shot [s] in world direction (wx, wy, wz) with weight in out[3]; false when the shot does not cover it. */
    private fun sampleColor(s: Int, wx: Double, wy: Double, wz: Double, out: DoubleArray, applyGain: Boolean): Boolean {
        val r = rotations[s]
        val dz = r[2] * wx + r[5] * wy + r[8] * wz
        if (dz >= -1e-9) return false
        val inv = -1.0 / dz
        val nx = (r[0] * wx + r[3] * wy + r[6] * wz) * inv / halfTanH
        val ny = -(r[1] * wx + r[4] * wy + r[7] * wz) * inv / halfTanV
        if (abs(nx) >= 1.0 || abs(ny) >= 1.0) return false
        val img = images[s]
        val u = ((nx + 1) * 0.5 * img.width - 0.5).coerceIn(0.0, img.width - 1.0)
        val v = ((ny + 1) * 0.5 * img.height - 0.5).coerceIn(0.0, img.height - 1.0)
        val x0 = min(u.toInt(), img.width - 2)
        val y0 = min(v.toInt(), img.height - 2)
        val fx = u - x0
        val fy = v - y0
        val i = y0 * img.width + x0
        val p = img.pixels
        val c00 = p[i]
        val c10 = p[i + 1]
        val c01 = p[i + img.width]
        val c11 = p[i + img.width + 1]
        for (c in 0..2) {
            val shift = 16 - 8 * c
            val v00 = (c00 shr shift) and 0xFF
            val v10 = (c10 shr shift) and 0xFF
            val v01 = (c01 shr shift) and 0xFF
            val v11 = (c11 shr shift) and 0xFF
            val top = v00 + (v10 - v00) * fx
            val bottom = v01 + (v11 - v01) * fx
            val value = top + (bottom - top) * fy
            out[c] = if (applyGain) value * gains[s][c] else value
        }
        if (out.size > 3) out[3] = (1 - abs(nx)) * (1 - abs(ny))
        return true
    }

    /** Seam labels and low-frequency correction on a coarse grid, built once by [prepareBlend]. */
    private class Blend(val cell: Int, val gw: Int, val gh: Int, val labels: IntArray, val grid: SeamGrid, val correction: FloatArray)

    @Volatile
    private var blend: Blend? = null

    /**
     * Chooses the seams and the brightness blend (T-19); call after [align] and before [renderRows].
     *
     * 1. On a grid of [BLEND_CELL]-pixel cells, every covering shot's colour is sampled.
     * 2. [SeamLabeler] picks one shot per cell so that seams run where shots agree and objects stay whole.
     * 3. Low frequencies come from a window-weighted mix of the labelled shots, so brightness changes smoothly over about
     *    a tenth of a frame on each side of a seam; detail comes only from the labelled shot, so nothing is ghosted.
     */
    fun prepareBlend(tick: () -> Unit = {}) {
        val cell = max(1, min(BLEND_CELL, outWidth / 64))
        val gw = outWidth / cell
        val gh = outHeight / cell
        val grid = SeamGrid(gw, gh, SEAM_SLOTS)
        val axes = Array(count) { axis(it) }
        val halfDiag = halfDiagonalRad() + 0.02
        val cosHalfDiag = cos(halfDiag)
        val sample = DoubleArray(4)
        val sum = DoubleArray(3)
        for (gy in 0 until gh) {
            tick()
            for (gx in 0 until gw) {
                val centre = direction((gx + 0.5) * cell, (gy + 0.5) * cell)
                for (s in 0 until count) {
                    if ((axes[s] dot centre) < cosHalfDiag) continue
                    if (!sampleColor(s, centre.x, centre.y, centre.z, sample, applyGain = true)) continue
                    val weight = sample[3]
                    // Average a 2 x 2 pattern inside the cell so the colour stands for the whole cell.
                    sum.fill(0.0)
                    var n = 0
                    for (oy in doubleArrayOf(0.25, 0.75)) for (ox in doubleArrayOf(0.25, 0.75)) {
                        val d = direction((gx + ox) * cell, (gy + oy) * cell)
                        if (sampleColor(s, d.x, d.y, d.z, sample, applyGain = true)) {
                            for (c in 0..2) sum[c] += sample[c]
                            n++
                        }
                    }
                    if (n == 0) continue
                    var rgb = 0
                    for (c in 0..2) rgb = (rgb shl 8) or (sum[c] / n).roundToInt().coerceIn(0, 255)
                    grid.offer(gy * gw + gx, s, rgb, weight.toFloat())
                }
            }
        }
        val labels = SeamLabeler(grid).label(tick = tick)
        // Low band: each cell mixes the shots labelled within a window around it, using its own colour for each.
        val radius = MASK_RADIUS
        val low = FloatArray(grid.cells * 3)
        val sharp = FloatArray(grid.cells * 3)
        val counts = IntArray(SEAM_SLOTS)
        for (gy in 0 until gh) {
            tick()
            for (gx in 0 until gw) {
                val p = gy * gw + gx
                val base = p * SEAM_SLOTS
                val own = if (labels[p] < 0) -1 else grid.slotOf(p, labels[p])
                if (own < 0) {
                    for (c in 0..2) {
                        low[p * 3 + c] = GAP_GREY
                        sharp[p * 3 + c] = GAP_GREY
                    }
                    continue
                }
                counts.fill(0)
                var total = 0
                for (dy in -radius..radius) {
                    val y = gy + dy
                    if (y !in 0 until gh) continue
                    for (dx in -radius..radius) {
                        val q = y * gw + Math.floorMod(gx + dx, gw)
                        if (labels[q] < 0) continue
                        val slot = grid.slotOf(p, labels[q])
                        if (slot >= 0) {
                            counts[slot]++
                            total++
                        }
                    }
                }
                for (c in 0..2) {
                    val shift = 16 - 8 * c
                    sharp[p * 3 + c] = ((grid.color[base + own] shr shift) and 0xFF).toFloat()
                    var mix = 0f
                    for (k in 0 until SEAM_SLOTS) if (counts[k] > 0) mix += counts[k] * ((grid.color[base + k] shr shift) and 0xFF)
                    low[p * 3 + c] = mix / total
                }
            }
        }
        val blurredLow = boxBlur(boxBlur(low, gw, gh, LOW_RADIUS), gw, gh, LOW_RADIUS)
        val blurredSharp = boxBlur(boxBlur(sharp, gw, gh, LOW_RADIUS), gw, gh, LOW_RADIUS)
        val correction = FloatArray(grid.cells * 3) { blurredLow[it] - blurredSharp[it] }
        blend = Blend(cell, gw, gh, labels, grid, correction)
    }

    /** World direction of output pixel coordinates (x, y), 0..outWidth by 0..outHeight. */
    private fun direction(x: Double, y: Double): Vec3 {
        val lon = Math.toRadians(x * 360.0 / outWidth - 180.0)
        val lat = Math.toRadians(90.0 - y * 180.0 / outHeight)
        return Vec3(sin(lon) * cos(lat), cos(lon) * cos(lat), sin(lat))
    }

    /** Renders output rows [y0, y1) into [out] as 0xRRGGBB, row-major; safe to call from several threads at once. */
    fun renderRows(y0: Int, y1: Int, out: IntArray) {
        require(y0 in 0 until y1 && y1 <= outHeight && out.size >= (y1 - y0) * outWidth) { "Bad output rows." }
        val b = blend ?: synchronized(this) { blend ?: run { prepareBlend(); blend!! } }
        val w = outWidth
        val sinLon = DoubleArray(w) { sin(Math.toRadians((it + 0.5) * 360.0 / w - 180.0)) }
        val cosLon = DoubleArray(w) { cos(Math.toRadians((it + 0.5) * 360.0 / w - 180.0)) }
        val sample = DoubleArray(4)
        val fallback = DoubleArray(4)
        val accumulated = DoubleArray(3)
        val neighbours = IntArray(4)
        val weights = DoubleArray(4)
        for (y in y0 until y1) {
            val lat = Math.toRadians(90.0 - (y + 0.5) * 180.0 / outHeight)
            val sinLat = sin(lat)
            val cosLat = cos(lat)
            val gy = min(y / b.cell, b.gh - 1)
            // Correction rows for bilinear interpolation between cell centres.
            val fy = ((y + 0.5) / b.cell - 0.5).coerceIn(0.0, b.gh - 1.0)
            val cy0 = min(fy.toInt(), b.gh - 1)
            val cy1 = min(cy0 + 1, b.gh - 1)
            val ty = fy - cy0
            for (x in 0 until w) {
                val wx = sinLon[x] * cosLat
                val wy = cosLon[x] * cosLat
                val gx = min(x / b.cell, b.gw - 1)
                val p = gy * b.gw + gx
                val fx = (x + 0.5) / b.cell - 0.5
                val cx0 = Math.floorMod(kotlin.math.floor(fx).toInt(), b.gw)
                val cx1 = (cx0 + 1) % b.gw
                val tx = fx - kotlin.math.floor(fx)
                // Detail: the labelled shots of the four nearest cell centres, bilinearly weighted, so a seam fades
                // over one cell instead of stepping along cell edges.
                var ok = false
                var total = 0.0
                accumulated.fill(0.0)
                neighbours[0] = cy0 * b.gw + cx0; weights[0] = (1 - tx) * (1 - ty)
                neighbours[1] = cy0 * b.gw + cx1; weights[1] = tx * (1 - ty)
                neighbours[2] = cy1 * b.gw + cx0; weights[2] = (1 - tx) * ty
                neighbours[3] = cy1 * b.gw + cx1; weights[3] = tx * ty
                for (k in 0..3) {
                    val s = b.labels[neighbours[k]]
                    if (s < 0 || weights[k] <= 0.0) continue
                    // Sample each distinct shot once and give it the weight of all corners that chose it.
                    var weight = 0.0
                    var seenBefore = false
                    for (j in 0 until k) if (b.labels[neighbours[j]] == s) seenBefore = true
                    if (seenBefore) continue
                    for (j in k..3) if (b.labels[neighbours[j]] == s) weight += weights[j]
                    if (!sampleColor(s, wx, wy, sinLat, sample, applyGain = true)) continue
                    for (c in 0..2) accumulated[c] += weight * sample[c]
                    total += weight
                }
                if (total > 0) {
                    for (c in 0..2) sample[c] = accumulated[c] / total
                    ok = true
                }
                if (!ok) {
                    // At a frame edge the cell's shot may just miss this pixel; use the cell's best other shot.
                    var bestWeight = 0.0
                    for (k in 0 until SEAM_SLOTS) {
                        val s = b.grid.shot[p * SEAM_SLOTS + k]
                        if (s < 0 || !sampleColor(s, wx, wy, sinLat, fallback, applyGain = true)) continue
                        if (fallback[3] > bestWeight) {
                            bestWeight = fallback[3]
                            fallback.copyInto(sample)
                            ok = true
                        }
                    }
                }
                if (!ok) {
                    out[(y - y0) * w + x] = 0x808080
                    continue
                }
                var rgb = 0
                for (c in 0..2) {
                    val k00 = b.correction[(cy0 * b.gw + cx0) * 3 + c]
                    val k10 = b.correction[(cy0 * b.gw + cx1) * 3 + c]
                    val k01 = b.correction[(cy1 * b.gw + cx0) * 3 + c]
                    val k11 = b.correction[(cy1 * b.gw + cx1) * 3 + c]
                    val k = (k00 + (k10 - k00) * tx) * (1 - ty) + (k01 + (k11 - k01) * tx) * ty
                    rgb = (rgb shl 8) or (sample[c] + k).roundToInt().coerceIn(0, 255)
                }
                out[(y - y0) * w + x] = rgb
            }
        }
    }

    /** Separable box blur of an RGB float image; wraps horizontally (360°), clamps vertically. */
    private fun boxBlur(src: FloatArray, w: Int, h: Int, radius: Int): FloatArray {
        val tmp = FloatArray(src.size)
        val out = FloatArray(src.size)
        val size = 2 * radius + 1
        for (y in 0 until h) {
            for (c in 0..2) {
                var sum = 0f
                for (dx in -radius..radius) sum += src[(y * w + Math.floorMod(dx, w)) * 3 + c]
                for (x in 0 until w) {
                    tmp[(y * w + x) * 3 + c] = sum / size
                    sum += src[(y * w + Math.floorMod(x + radius + 1, w)) * 3 + c] - src[(y * w + Math.floorMod(x - radius, w)) * 3 + c]
                }
            }
        }
        for (x in 0 until w) {
            for (c in 0..2) {
                var sum = 0f
                for (dy in -radius..radius) sum += tmp[(dy.coerceIn(0, h - 1) * w + x) * 3 + c]
                for (y in 0 until h) {
                    out[(y * w + x) * 3 + c] = sum / size
                    sum += tmp[((y + radius + 1).coerceIn(0, h - 1) * w + x) * 3 + c] - tmp[((y - radius).coerceIn(0, h - 1) * w + x) * 3 + c]
                }
            }
        }
        return out
    }

    /** Half-resolution luminance used for matching overlaps. */
    private class Gray(val width: Int, val height: Int, val data: FloatArray) {
        fun sample(nx: Double, ny: Double): Float {
            val u = ((nx + 1) * 0.5 * width - 0.5).coerceIn(0.0, width - 1.0)
            val v = ((ny + 1) * 0.5 * height - 0.5).coerceIn(0.0, height - 1.0)
            val x0 = min(u.toInt(), width - 2)
            val y0 = min(v.toInt(), height - 2)
            val fx = (u - x0).toFloat()
            val fy = (v - y0).toFloat()
            val i = y0 * width + x0
            val top = data[i] + (data[i + 1] - data[i]) * fx
            val bottom = data[i + width] + (data[i + width + 1] - data[i + width]) * fx
            return top + (bottom - top) * fy
        }

        companion object {
            fun from(image: RgbImage): Gray {
                val w = max(2, image.width / 2)
                val h = max(2, image.height / 2)
                val data = FloatArray(w * h)
                for (y in 0 until h) for (x in 0 until w) {
                    var sum = 0f
                    var n = 0
                    for (dy in 0..1) for (dx in 0..1) {
                        val sx = min(image.width - 1, 2 * x + dx)
                        val sy = min(image.height - 1, 2 * y + dy)
                        val p = image.pixels[sy * image.width + sx]
                        sum += 0.299f * ((p shr 16) and 0xFF) + 0.587f * ((p shr 8) and 0xFF) + 0.114f * (p and 0xFF)
                        n++
                    }
                    data[y * w + x] = sum / n
                }
                return Gray(w, h, data)
            }
        }
    }

    companion object {
        const val DEFAULT_WIDTH = 4096
        private const val PATCH_SIZE = 96
        private const val PATCH_FRACTION = 0.25
        private const val EDGE = 0.97
        private const val MIN_COVERAGE = 0.15
        private const val MIN_OVERLAP = 0.1
        private const val MIN_TEXTURE = 2.0
        private const val MIN_NCC = 0.5
        private const val MAX_SHIFT_DEG = 8.0
        private const val MAX_CORRECTION_DEG = 10.0
        private const val POSE_PRIOR = 0.02
        private const val NEIGHBOUR_LINK = 0.05
        private const val MIN_FOCAL_GAIN = 0.004
        private const val MIN_WIDE_FOCAL_GAIN = 0.03
        private const val GAIN_NOISE = 10.0
        private const val GAIN_PRIOR = 0.5
        private const val MIN_GAIN = 0.6
        private const val MAX_GAIN = 1.6
        private const val GAP_GREY = 128f
        private const val BLEND_CELL = 16
        private const val SEAM_SLOTS = 6
        private const val MASK_RADIUS = 3
        private const val LOW_RADIUS = 2

        // Feature alignment (T-22). Candidates reach 1.5× past the frame edge, about 10° beyond it, for sensor error.
        private const val OVERLAP_MARGIN = 1.5
        private const val FEATURE_TOLERANCE_DEG = 1.5
        private const val RANSAC_ROUNDS = 200
        private const val MIN_FEATURE_INLIERS = 12
        private const val MIN_INLIER_SHARE = 0.3
        private const val MAX_FEATURE_CORRECTION_DEG = 20.0
        private const val FEATURE_WEIGHT = 2.0
        private const val FULL_WEIGHT_INLIERS = 40.0
        private const val BUNDLE_ROUNDS = 10
        private const val ROBUST_START_DEG = 8.0
        private const val ROBUST_SCALE_DEG = 0.5
        private const val REJECT_DEG = 2.0
        private const val REJECT_PASSES = 3

        // An overlap matched as a whole, a link or the pose prior counts like this many feature matches.
        private const val PATTERN_EQUIVALENT = 10.0
    }
}

/** Dense Gaussian elimination with partial pivoting for the small systems the stitcher builds. */
internal object LinearSolver {
    /** Solves a · x = b for each right-hand side in [b]; returns one solution per right-hand side. */
    fun solve(a: Array<DoubleArray>, b: Array<DoubleArray>): Array<DoubleArray> {
        val n = a.size
        val m = Array(n) { a[it].copyOf() }
        val rhs = Array(b.size) { b[it].copyOf() }
        for (col in 0 until n) {
            var pivot = col
            for (row in col + 1 until n) if (abs(m[row][col]) > abs(m[pivot][col])) pivot = row
            require(abs(m[pivot][col]) > 1e-12) { "The alignment system is singular." }
            if (pivot != col) {
                val t = m[pivot]; m[pivot] = m[col]; m[col] = t
                for (r in rhs) { val v = r[pivot]; r[pivot] = r[col]; r[col] = v }
            }
            for (row in col + 1 until n) {
                val factor = m[row][col] / m[col][col]
                if (factor == 0.0) continue
                for (k in col until n) m[row][k] -= factor * m[col][k]
                for (r in rhs) r[row] -= factor * r[col]
            }
        }
        return Array(rhs.size) { index ->
            val r = rhs[index]
            val x = DoubleArray(n)
            for (row in n - 1 downTo 0) {
                var sum = r[row]
                for (k in row + 1 until n) sum -= m[row][k] * x[k]
                x[row] = sum / m[row][row]
            }
            x
        }
    }
}
