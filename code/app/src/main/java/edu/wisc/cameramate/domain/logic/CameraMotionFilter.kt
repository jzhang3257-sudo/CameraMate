/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate.domain.logic

/** Reject short bumps and ordinary hand tremor before darkening the camera surround. */
internal class CameraMotionFilter {
    private var gravity: FloatArray? = null
    private val rotation = SustainedMotion()
    private val acceleration = SustainedMotion()

    fun rotating(x: Float, y: Float, z: Float, nanos: Long) =
        rotation.update(x * x + y * y + z * z > 0.55f * 0.55f, nanos)

    fun accelerating(x: Float, y: Float, z: Float, nanos: Long): Boolean {
        val baseline = gravity ?: floatArrayOf(x, y, z).also { gravity = it }
        val dx = x - baseline[0]
        val dy = y - baseline[1]
        val dz = z - baseline[2]
        baseline[0] += 0.08f * dx
        baseline[1] += 0.08f * dy
        baseline[2] += 0.08f * dz
        return acceleration.update(dx * dx + dy * dy + dz * dz > 1.4f * 1.4f, nanos)
    }

    private class SustainedMotion {
        private var start: Long? = null
        fun update(aboveThreshold: Boolean, now: Long): Boolean {
            if (!aboveThreshold) start = null
            if (aboveThreshold && start == null) start = now
            return start?.let { now - it >= 140_000_000L } ?: false
        }
    }
}
