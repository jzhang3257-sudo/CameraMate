/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.domain.logic

import edu.wisc.cameramate.domain.model.Vec3
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/** True for a picture shaped like a full equirectangular 360° photo: twice as wide as it is tall, within 1 %. */
fun isEquirectangularSize(width: Int, height: Int): Boolean =
    width > 0 && height > 0 && kotlin.math.abs(width - 2.0 * height) <= 0.01 * width

/**
 * A unit sphere seen from inside, textured with an equirectangular photo laid out as the stitcher writes it (T-20):
 * texture u = (longitude + 180°) / 360°, v = (90° − latitude) / 180°, with longitude 0 the start direction and
 * world axes as in [PhoneOrientation] (x right of the start direction, y the start direction, z up).
 * The seam column is duplicated (u = 0 and u = 1), so the texture never has to wrap.
 */
class SphereMesh(val positions: FloatArray, val uvs: FloatArray, val indices: ShortArray) {
    companion object {
        fun build(latSteps: Int = 48, lonSteps: Int = 96): SphereMesh {
            require(latSteps >= 2 && lonSteps >= 3 && (latSteps + 1) * (lonSteps + 1) <= Short.MAX_VALUE) { "Bad sphere size." }
            val positions = FloatArray((latSteps + 1) * (lonSteps + 1) * 3)
            val uvs = FloatArray((latSteps + 1) * (lonSteps + 1) * 2)
            var p = 0
            var t = 0
            for (i in 0..latSteps) {
                val v = i.toDouble() / latSteps
                for (j in 0..lonSteps) {
                    val u = j.toDouble() / lonSteps
                    val d = PhoneOrientation.direction(u * 360.0 - 180.0, 90.0 - v * 180.0)
                    positions[p++] = d.x.toFloat()
                    positions[p++] = d.y.toFloat()
                    positions[p++] = d.z.toFloat()
                    uvs[t++] = u.toFloat()
                    uvs[t++] = v.toFloat()
                }
            }
            val indices = ShortArray(latSteps * lonSteps * 6)
            var k = 0
            for (i in 0 until latSteps) for (j in 0 until lonSteps) {
                val a = i * (lonSteps + 1) + j
                val c = a + lonSteps + 1
                indices[k++] = a.toShort(); indices[k++] = c.toShort(); indices[k++] = (a + 1).toShort()
                indices[k++] = (a + 1).toShort(); indices[k++] = c.toShort(); indices[k++] = (c + 1).toShort()
            }
            return SphereMesh(positions, uvs, indices)
        }
    }
}

/**
 * Where the 360° viewer looks (T-20). In touch mode the view has a yaw and pitch and stays level. In motion mode it
 * follows the phone's rotation sensor like a window into the room, offset in yaw so it continues from the touch view
 * without a jump; dragging then only turns that offset. Not thread-safe: callers synchronise on the instance.
 */
class SphereViewState {
    var yawDeg = 0.0
        private set
    var pitchDeg = 0.0
        private set
    var fovDeg = DEFAULT_FOV
        private set

    /** Device rotation (world = R · device) while in motion mode; null in touch mode. */
    private var device: FloatArray? = null
    private var motionYawOffsetDeg = 0.0

    val motion: Boolean get() = device != null

    /** Turns the view as if the picture follows a finger that moved ([dxPx], [dyPx]) on a view [viewHeightPx] tall. */
    fun drag(dxPx: Float, dyPx: Float, viewHeightPx: Int) {
        val degPerPx = fovDeg / viewHeightPx.coerceAtLeast(1)
        if (device != null) {
            motionYawOffsetDeg -= dxPx * degPerPx
            return
        }
        yawDeg = SpherePlanner.normalizeYaw(yawDeg - dxPx * degPerPx)
        pitchDeg = (pitchDeg + dyPx * degPerPx).coerceIn(-MAX_PITCH, MAX_PITCH)
    }

    /** Pinch: a factor above 1 zooms in. */
    fun zoom(factor: Float) {
        if (factor <= 0f) return
        fovDeg = (fovDeg / factor).coerceIn(MIN_FOV, MAX_FOV)
    }

    /** Sets the touch-mode view directly, as a walk-through does while stepping between spots (T-32). */
    fun look(yawDeg: Double, pitchDeg: Double, fovDeg: Double) {
        this.yawDeg = SpherePlanner.normalizeYaw(yawDeg)
        this.pitchDeg = pitchDeg.coerceIn(-MAX_PITCH, MAX_PITCH)
        this.fovDeg = fovDeg.coerceIn(MIN_FOV, MAX_FOV)
    }

    /** Back to the start direction and default zoom; in motion mode the phone's current heading becomes the start. */
    fun reset() {
        yawDeg = 0.0
        pitchDeg = 0.0
        fovDeg = DEFAULT_FOV
        device?.let { motionYawOffsetDeg = -sensorYawDeg(it) }
    }

    /** Starts following [r], keeping the current heading so the view does not jump. */
    fun startMotion(r: FloatArray) {
        motionYawOffsetDeg = yawDeg - sensorYawDeg(r)
        device = r.copyOf()
    }

    fun updateMotion(r: FloatArray) {
        if (device != null) device = r.copyOf()
    }

    /** Back to touch mode, keeping the current heading and pitch. */
    fun stopMotion() {
        val r = device ?: return
        val forward = forward(r)
        yawDeg = SpherePlanner.normalizeYaw(PhoneOrientation.yawDeg(forward))
        pitchDeg = PhoneOrientation.pitchDeg(forward).coerceIn(-MAX_PITCH, MAX_PITCH)
        device = null
    }

    /** Direction the view looks at, in panorama world coordinates. */
    fun lookDirection(): Vec3 = device?.let { forward(it) } ?: PhoneOrientation.direction(yawDeg, pitchDeg)

    /** Column-major 4 × 4 view matrix for OpenGL. */
    fun viewMatrix(): FloatArray {
        val r = device
        val f: Vec3
        val up: Vec3
        if (r == null) {
            f = PhoneOrientation.direction(yawDeg, pitchDeg)
            up = Vec3(0.0, 0.0, 1.0)
        } else {
            f = forward(r)
            up = turn(Vec3(r[1].toDouble(), r[4].toDouble(), r[7].toDouble()), motionYawOffsetDeg)
        }
        val right = (f cross up).normalized()
        val u = right cross f
        return floatArrayOf(
            right.x.toFloat(), u.x.toFloat(), (-f.x).toFloat(), 0f,
            right.y.toFloat(), u.y.toFloat(), (-f.y).toFloat(), 0f,
            right.z.toFloat(), u.z.toFloat(), (-f.z).toFloat(), 0f,
            0f, 0f, 0f, 1f
        )
    }

    /** Column-major perspective matrix for a vertical field of view of [fovDeg]. */
    fun projectionMatrix(aspect: Float, near: Float = 0.1f, far: Float = 10f): FloatArray {
        val f = (1.0 / tan(Math.toRadians(fovDeg / 2))).toFloat()
        return floatArrayOf(
            f / aspect, 0f, 0f, 0f,
            0f, f, 0f, 0f,
            0f, 0f, (far + near) / (near - far), -1f,
            0f, 0f, 2 * far * near / (near - far), 0f
        )
    }

    fun mvp(aspect: Float): FloatArray = multiply(projectionMatrix(aspect), viewMatrix())

    /** The phone's back-camera direction in panorama coordinates. */
    private fun forward(r: FloatArray): Vec3 = turn(Vec3(-r[2].toDouble(), -r[5].toDouble(), -r[8].toDouble()), motionYawOffsetDeg)

    private fun sensorYawDeg(r: FloatArray): Double = Math.toDegrees(atan2(-r[2].toDouble(), -r[5].toDouble()))

    /** Adds [deg] to a direction's yaw (clockwise seen from above). */
    private fun turn(v: Vec3, deg: Double): Vec3 {
        val o = Math.toRadians(deg)
        return Vec3(v.x * cos(o) + v.y * sin(o), -v.x * sin(o) + v.y * cos(o), v.z)
    }

    companion object {
        const val DEFAULT_FOV = 80.0
        const val MIN_FOV = 30.0
        const val MAX_FOV = 100.0
        const val MAX_PITCH = 89.0

        /** Column-major 4 × 4 product a · b. */
        fun multiply(a: FloatArray, b: FloatArray): FloatArray = FloatArray(16) { k ->
            val col = k / 4
            val row = k % 4
            var sum = 0f
            for (i in 0..3) sum += a[i * 4 + row] * b[col * 4 + i]
            sum
        }

        /** Normalised device coordinates of world direction [d] under [mvp]; null when behind the viewer. */
        fun project(mvp: FloatArray, d: Vec3): Pair<Double, Double>? {
            val x = mvp[0] * d.x + mvp[4] * d.y + mvp[8] * d.z + mvp[12]
            val y = mvp[1] * d.x + mvp[5] * d.y + mvp[9] * d.z + mvp[13]
            val w = mvp[3] * d.x + mvp[7] * d.y + mvp[11] * d.z + mvp[15]
            if (w <= 1e-9) return null
            return Pair(x / w, y / w)
        }
    }
}
