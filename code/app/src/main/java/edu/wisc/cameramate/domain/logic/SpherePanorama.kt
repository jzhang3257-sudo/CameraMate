/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.domain.logic

import edu.wisc.cameramate.domain.model.FieldOfView
import edu.wisc.cameramate.domain.model.SphereTarget
import edu.wisc.cameramate.domain.model.Vec3
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.tan

/**
 * Plans the shots of a 360° set: rings of shots around the horizon, above and below it. There is no shot straight up
 * or straight down; the caps around the poles are filled after stitching. Neighbouring frames overlap by at least
 * [OVERLAP] so the stitcher can match features. Coverage is checked in `SpherePanoramaTest` for narrow, main and
 * ultra-wide lenses.
 */
object SpherePlanner {
    const val OVERLAP = 0.30
    private const val WIDE_VERTICAL_FOV_DEG = 60.0
    private const val MIN_SHOTS_PER_RING = 3

    fun plan(fov: FieldOfView): List<SphereTarget> {
        val rings = if (fov.verticalDeg >= WIDE_VERTICAL_FOV_DEG) listOf(0.0, 45.0, -45.0) else listOf(0.0, 30.0, -30.0, 60.0, -60.0)
        val halfTan = tan(Math.toRadians(fov.horizontalDeg / 2))
        val targets = mutableListOf<SphereTarget>()
        rings.forEachIndexed { ring, pitch ->
            // A tilted frame spans more yaw than its field of view; measure that span at the frame centre.
            val halfSpan = Math.toDegrees(atan(halfTan / cos(Math.toRadians(pitch))))
            val count = max(MIN_SHOTS_PER_RING, ceil(360.0 / (2 * halfSpan * (1 - OVERLAP))).toInt())
            // Every other ring is offset by half a step so its seams fall in the middle of the next ring's frames.
            val offset = if (ring % 2 == 1) 180.0 / count else 0.0
            repeat(count) { targets += SphereTarget(targets.size, normalizeYaw(it * 360.0 / count + offset), pitch) }
        }
        // No shots straight up or down: the one down always showed the photographer's legs and feet. The small caps the
        // rings leave open are filled after stitching (SphereGapFill).
        return targets
    }

    /** Wraps a yaw into -180..180. */
    fun normalizeYaw(deg: Double): Double = ((deg + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
}

/** Field of view from the sensor's physical size and focal length for a 4:3 capture at [zoomRatio]. */
object LensGeometry {
    private const val IMAGE_ASPECT = 4.0 / 3.0

    /** Used when the camera does not report its sensor size or focal length (typical phone main camera). */
    val FALLBACK = FieldOfView(horizontalDeg = 50.0, verticalDeg = 64.0)

    fun fieldOfView(sensorWidthMm: Double, sensorHeightMm: Double, focalLengthMm: Double, zoomRatio: Double): FieldOfView {
        if (sensorWidthMm <= 0 || sensorHeightMm <= 0 || focalLengthMm <= 0 || zoomRatio <= 0) return FALLBACK
        var long = max(sensorWidthMm, sensorHeightMm)
        var short = minOf(sensorWidthMm, sensorHeightMm)
        // The 4:3 image is cropped from the sensor when the sensor has a different shape.
        if (long / short > IMAGE_ASPECT) long = short * IMAGE_ASPECT else short = long / IMAGE_ASPECT
        fun angle(size: Double) = Math.toDegrees(2 * atan(size / (2 * focalLengthMm) / zoomRatio))
        return FieldOfView(horizontalDeg = angle(short), verticalDeg = angle(long))
    }
}

/**
 * Pose maths for an Android rotation matrix `R` (row-major 3x3, world = R · device) from
 * `SensorManager.getRotationMatrixFromVector`. Device axes: x right, y up the screen, z out of the screen.
 */
object PhoneOrientation {
    /** Direction the back camera looks in, in world coordinates. */
    fun cameraAxis(r: FloatArray): Vec3 = Vec3(-r[2].toDouble(), -r[5].toDouble(), -r[8].toDouble())

    /**
     * The pose [r] seen in a world frame turned [deg] clockwise about the vertical: its yaw is [deg] smaller, its pitch and
     * roll are unchanged. Used to bring shots taken after the rotation sensor restarted back into the frame of the first
     * shots, once the user has lined the camera up again (Rz(deg) · R, with Rz turning world x towards y).
     */
    fun rotateYaw(r: FloatArray, deg: Double): FloatArray {
        val c = kotlin.math.cos(Math.toRadians(deg)).toFloat()
        val s = kotlin.math.sin(Math.toRadians(deg)).toFloat()
        return FloatArray(9) { k ->
            val col = k % 3
            when (k / 3) {
                0 -> c * r[col] - s * r[3 + col]
                1 -> s * r[col] + c * r[3 + col]
                else -> r[6 + col]
            }
        }
    }

    /** Angle of the rotation that takes pose [a] to pose [b], in degrees (turning about any axis counts). */
    fun turnDeg(a: FloatArray, b: FloatArray): Double {
        var trace = 0.0
        for (k in 0 until 9) trace += a[k].toDouble() * b[k]
        return Math.toDegrees(kotlin.math.acos(((trace - 1) / 2).coerceIn(-1.0, 1.0)))
    }

    /** Yaw of a world direction: clockwise from the reference "north" seen from above, -180..180. */
    fun yawDeg(direction: Vec3): Double = Math.toDegrees(atan2(direction.x, direction.y))

    fun pitchDeg(direction: Vec3): Double = Math.toDegrees(asin(direction.normalized().z.coerceIn(-1.0, 1.0)))

    /** Sideways tilt of the screen; 0 when the phone is upright. Meaningless when pointing straight up or down. */
    fun rollDeg(r: FloatArray): Double = Math.toDegrees(asin(r[6].toDouble().coerceIn(-1.0, 1.0)))

    /** World direction for [yawDeg]/[pitchDeg]. */
    fun direction(yawDeg: Double, pitchDeg: Double): Vec3 {
        val yaw = Math.toRadians(yawDeg)
        val pitch = Math.toRadians(pitchDeg)
        return Vec3(sin(yaw) * cos(pitch), cos(yaw) * cos(pitch), sin(pitch))
    }

    /** World direction of [target] when capture started facing [startYawDeg]. */
    fun targetDirection(target: SphereTarget, startYawDeg: Double): Vec3 = direction(target.yawDeg + startYawDeg, target.pitchDeg)

    /** A world direction expressed in device coordinates (Rᵀ · w). */
    fun toDevice(r: FloatArray, w: Vec3): Vec3 = Vec3(
        r[0] * w.x + r[3] * w.y + r[6] * w.z,
        r[1] * w.x + r[4] * w.y + r[7] * w.z,
        r[2] * w.x + r[5] * w.y + r[8] * w.z
    )

    /**
     * Screen position of a world direction for a portrait preview whose focal length is [focalPx] pixels
     * and whose centre is ([cx], [cy]); null when the direction is behind the camera.
     */
    fun project(r: FloatArray, w: Vec3, focalPx: Double, cx: Double, cy: Double): Pair<Double, Double>? {
        val d = toDevice(r, w)
        if (d.z >= -1e-6) return null
        return Pair(cx + focalPx * d.x / -d.z, cy - focalPx * d.y / -d.z)
    }

    /** Screen-space direction (x right, y down) from the centre towards [w]; works for points behind the camera too. */
    fun screenDirection(r: FloatArray, w: Vec3): Pair<Double, Double> {
        val d = toDevice(r, w)
        val dx = d.x
        val dy = -d.y
        return if (abs(dx) < 1e-6 && abs(dy) < 1e-6) Pair(1.0, 0.0) else Pair(dx, dy)
    }
}

/** What the capture screen asks the user to do next. */
enum class AimState { MOVE_TO_TARGET, KEEP_UPRIGHT, HOLD_STILL, CAPTURE }

/**
 * Decides when to take the next shot automatically: the camera must point at a pending target, the phone must
 * be upright (except for the straight-up/down shots), and it must have been steady for [dwellMillis].
 */
class CaptureGate(
    private val alignDeg: Double = 3.5,
    private val maxRollDeg: Double = 12.0,
    private val maxSpeedDegPerSec: Double = 8.0,
    private val dwellMillis: Long = 250
) {
    private var lastAxis: Vec3? = null
    private var lastMillis = 0L
    private var steadySince: Long? = null

    /** Smoothed angular speed of the camera axis, degrees per second. */
    var speedDegPerSec = 0.0
        private set

    fun reset() {
        lastAxis = null
        steadySince = null
        speedDegPerSec = 0.0
    }

    /** Feed one sensor sample; returns what the user should do for the [target] closest to the camera axis. */
    fun update(axis: Vec3, rollDeg: Double, target: SphereTarget, targetDirection: Vec3, nowMillis: Long): AimState {
        lastAxis?.let { previous ->
            val dt = (nowMillis - lastMillis).coerceAtLeast(1) / 1000.0
            speedDegPerSec = speedDegPerSec * 0.8 + previous.angleTo(axis) / dt * 0.2
        }
        lastAxis = axis
        lastMillis = nowMillis
        val state = when {
            axis.angleTo(targetDirection) > alignDeg -> AimState.MOVE_TO_TARGET
            !target.isPole && abs(rollDeg) > maxRollDeg -> AimState.KEEP_UPRIGHT
            speedDegPerSec > maxSpeedDegPerSec -> AimState.HOLD_STILL
            else -> AimState.CAPTURE
        }
        if (state != AimState.CAPTURE) {
            steadySince = null
            return state
        }
        val since = steadySince ?: nowMillis.also { steadySince = it }
        return if (nowMillis - since >= dwellMillis) AimState.CAPTURE else AimState.HOLD_STILL
    }
}

/** Nearest pending target to [axis], or null when every target is captured. */
fun nearestPending(targets: List<SphereTarget>, captured: Set<Int>, axis: Vec3, startYawDeg: Double): SphereTarget? =
    targets.filter { it.index !in captured }.minByOrNull { axis.angleTo(PhoneOrientation.targetDirection(it, startYawDeg)) }
