/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.domain.logic

import edu.wisc.cameramate.domain.model.FieldOfView
import edu.wisc.cameramate.domain.model.Vec3
import kotlin.math.abs
import kotlin.math.tan

/** One feature seen in an earlier shot and in the live view, as directions in each frame's device coordinates. */
data class RayMatch(val reference: Vec3, val live: Vec3)

/** How well the live view lines up with one earlier shot once the turn between them is accounted for (T-22). */
data class ParallaxEstimate(
    /**
     * Angle, at the 75th percentile of matched features, that no rotation can remove. It can indicate phone movement, but scene motion or poor matches also produce residuals. A higher percentile would follow near
     * objects more closely, but on a still phone about one match in seven is off on repeated patterns (wood grain, a
     * checkerboard), so the 90th percentile jumped between 0.2° and 3.5° there.
     */
    val misalignmentDeg: Double,
    /** Median of the same residuals, for reports. */
    val medianDeg: Double,
    val matches: Int
)

/**
 * Measures parallax between the live view and an earlier shot from matched features. The sensor rotations give the
 * starting point; the best rotation between the two frames is then fitted to the features, since the game rotation
 * vector drifts and the reported field of view can be a few percent off. The remaining disagreement is an advisory signal, not a 3D position estimate.
 *
 * It does not say which way the phone moved: in the narrow overlap of two shots a sideways move looks almost the same as
 * a turn, and on the 2026-11-18 phone set the estimated direction flipped between neighbouring pairs.
 *
 * Matrices are row-major 3x3 with world = R · device, as from `SensorManager.getRotationMatrixFromVector`.
 */
object ParallaxEstimator {
    const val MIN_MATCHES = 15

    /** Residuals above this are mismatched features, not parallax. */
    const val MAX_ERROR_DEG = 8.0
    private const val MIN_INLIER_SHARE = 0.5
    private const val PERCENTILE = 0.75

    private val IDENTITY = doubleArrayOf(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0)

    fun estimate(matches: List<RayMatch>, reference: DoubleArray, live: DoubleArray): ParallaxEstimate? {
        if (matches.size < MIN_MATCHES) return null
        val a = matches.map { mul(reference, it.reference).normalized() }
        val b = matches.map { mul(live, it.live).normalized() }
        // Robust rotation fit: start from the sensors, refit on the features that line up, tighten, repeat.
        var q = IDENTITY
        var limit = MAX_ERROR_DEG
        repeat(4) {
            val inliers = a.indices.filter { RotationFit.angleDeg(mul(q, a[it]), b[it]) < limit }
            if (inliers.size < MIN_MATCHES) return null
            q = RotationFit.fit(inliers.map { a[it] }, inliers.map { b[it] })
            val median = inliers.map { RotationFit.angleDeg(mul(q, a[it]), b[it]) }.sorted()[inliers.size / 2]
            limit = (3 * median).coerceIn(2.0, MAX_ERROR_DEG)
        }
        val residuals = a.indices.map { RotationFit.angleDeg(mul(q, a[it]), b[it]) }.filter { it < MAX_ERROR_DEG }.sorted()
        if (residuals.size < MIN_MATCHES || residuals.size < MIN_INLIER_SHARE * a.size) return null
        return ParallaxEstimate(residuals[((residuals.size - 1) * PERCENTILE).toInt()], residuals[residuals.size / 2], residuals.size)
    }

    /**
     * Device-frame direction of a pixel in an upright (portrait) frame [width] x [height] whose field of view is [fov],
     * with the same camera model as the stitcher: the camera looks along -z, x right, y up.
     */
    fun pixelRay(u: Double, v: Double, width: Int, height: Int, fov: FieldOfView): Vec3 {
        val nx = (2 * (u + 0.5)) / width - 1
        val ny = (2 * (v + 0.5)) / height - 1
        val tanH = tan(Math.toRadians(fov.horizontalDeg / 2))
        val tanV = tan(Math.toRadians(fov.verticalDeg / 2))
        return Vec3(nx * tanH, -ny * tanV, -1.0).normalized()
    }

    /**
     * Where the sensors put each feature of a reference frame ([points] as `[x, y, ...]`, [refWidth] x [refHeight]
     * upright pixels) in a live frame: `[x, y, ...]` in its pixels, NaN when the feature falls behind or outside it.
     */
    fun predict(
        points: FloatArray,
        refWidth: Int,
        refHeight: Int,
        reference: DoubleArray,
        liveWidth: Int,
        liveHeight: Int,
        live: DoubleArray,
        fov: FieldOfView
    ): FloatArray {
        val tanH = tan(Math.toRadians(fov.horizontalDeg / 2))
        val tanV = tan(Math.toRadians(fov.verticalDeg / 2))
        val out = FloatArray(points.size)
        for (i in 0 until points.size / 2) {
            val world = mul(reference, pixelRay(points[2 * i].toDouble(), points[2 * i + 1].toDouble(), refWidth, refHeight, fov))
            val d = toDevice(live, world)
            var x = Float.NaN
            var y = Float.NaN
            if (d.z < -1e-6) {
                val nx = d.x / -d.z / tanH
                val ny = -d.y / -d.z / tanV
                if (abs(nx) < 1.2 && abs(ny) < 1.2) {
                    x = ((nx + 1) / 2 * liveWidth - 0.5).toFloat()
                    y = ((ny + 1) / 2 * liveHeight - 0.5).toFloat()
                }
            }
            out[2 * i] = x
            out[2 * i + 1] = y
        }
        return out
    }

    fun mul(r: DoubleArray, d: Vec3) = Vec3(
        r[0] * d.x + r[1] * d.y + r[2] * d.z,
        r[3] * d.x + r[4] * d.y + r[5] * d.z,
        r[6] * d.x + r[7] * d.y + r[8] * d.z
    )

    private fun toDevice(r: DoubleArray, w: Vec3) = Vec3(
        r[0] * w.x + r[3] * w.y + r[6] * w.z,
        r[1] * w.x + r[4] * w.y + r[7] * w.z,
        r[2] * w.x + r[5] * w.y + r[8] * w.z
    )

}

/** The latest parallax check of a live frame, made on the analysis thread. */
data class ParallaxStatus(
    /** `SystemClock.elapsedRealtimeNanos` when the frame was checked; sensor events use the same clock. */
    val checkedAtNanos: Long,
    /** Camera axis, in world coordinates, of the checked frame. */
    val axis: Vec3,
    /** Worst estimate over the overlapping shots that could be matched; null when none could (a plain overlap). */
    val worst: ParallaxEstimate?
)
