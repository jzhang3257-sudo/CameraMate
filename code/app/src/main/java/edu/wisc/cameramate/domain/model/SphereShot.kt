/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.domain.model

import kotlin.math.acos
import kotlin.math.sqrt

/** Direction in the world frame used by Android rotation sensors: x east-ish, y north-ish, z up. */
data class Vec3(val x: Double, val y: Double, val z: Double) {
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Double) = Vec3(x * s, y * s, z * s)
    infix fun dot(o: Vec3) = x * o.x + y * o.y + z * o.z
    infix fun cross(o: Vec3) = Vec3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
    val length: Double get() = sqrt(this dot this)
    fun normalized(): Vec3 = length.let { if (it == 0.0) this else Vec3(x / it, y / it, z / it) }

    /** Angle between two directions in degrees, 0..180. */
    fun angleTo(o: Vec3): Double = Math.toDegrees(acos(((normalized() dot o.normalized())).coerceIn(-1.0, 1.0)))
}

/**
 * Field of view of one captured frame while the phone is held upright (portrait).
 * [horizontalDeg] spans the short side of the 4:3 image and [verticalDeg] the long side.
 */
data class FieldOfView(val horizontalDeg: Double, val verticalDeg: Double)

/**
 * One planned shot of a spherical panorama. [yawDeg] is relative to the direction the user faced when
 * capture started; [pitchDeg] is +90 straight up and -90 straight down.
 */
data class SphereTarget(val index: Int, val yawDeg: Double, val pitchDeg: Double) {
    /** True for the straight-up and straight-down shots, where yaw and roll do not matter. */
    val isPole: Boolean get() = kotlin.math.abs(pitchDeg) >= 89.0
}

/** Phone pose when a shot was taken; stored next to the photo so the stitcher can start from it. */
data class ShotPose(val yawDeg: Double, val pitchDeg: Double, val rollDeg: Double, val rotationMatrix: List<Float>)

/**
 * A captured shot, saved in the app-private panorama folder. [pose] is read when the camera starts the exposure (T-22);
 * [shutterDelayMillis] is how long after the shot was triggered that happened and [turnBeforeShutterDeg] how far the
 * phone turned meanwhile, both null when the camera did not report the start of the exposure.
 */
data class SphereShot(
    val target: SphereTarget,
    val fileName: String,
    val pose: ShotPose,
    val capturedAtMillis: Long,
    val shutterDelayMillis: Long? = null,
    val turnBeforeShutterDeg: Double? = null
)
