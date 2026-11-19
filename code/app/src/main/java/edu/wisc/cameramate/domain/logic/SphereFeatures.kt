/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.domain.logic

import edu.wisc.cameramate.domain.model.Vec3
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.sqrt

/**
 * Features found in each shot of a 360° set, used to line the shots up from their content (T-22, AC-16). On the phone
 * they come from OpenCV in `libcameramate_stitch.so`; tests supply their own. Positions are in each shot's image pixels.
 */
interface ShotFeatures {
    /** Feature positions of shot [index] as x0, y0, x1, y1, … in its image pixels. */
    fun points(index: Int): FloatArray

    /**
     * Features of shot [a] and shot [b] that look alike, chosen only among [candidatesA] and [candidatesB] (indices into
     * [points]), as a flat array k0, l0, k1, l1, … with k in [a] and l in [b].
     */
    fun match(a: Int, b: Int, candidatesA: IntArray, candidatesB: IntArray): IntArray
}

/** How a neighbouring pair of shots was lined up, and how well its matched features agree afterwards. */
class PairReport(
    val first: Int,
    val second: Int,
    /**
     * "features", "rejected" (features were matched but disagreed with all the other pairs, so they were not used),
     * "pattern" (the overlap was matched as a whole) or "none" (the recorded directions were kept).
     */
    val method: String,
    val matches: Int = 0,
    val inliers: Int = 0,
    /** Median and 75th percentile of the angle between matched features after alignment; NaN without features. */
    val medianDeg: Double = Double.NaN,
    val upperQuartileDeg: Double = Double.NaN
)

/** Rotations between two sets of matched directions. */
object RotationFit {
    /** Rotation R (row-major) that best turns [from] onto [to] (least squares, Horn's quaternion method). */
    fun fit(from: List<Vec3>, to: List<Vec3>): DoubleArray {
        val s = DoubleArray(9)
        for (i in from.indices) {
            val p = doubleArrayOf(from[i].x, from[i].y, from[i].z)
            val q = doubleArrayOf(to[i].x, to[i].y, to[i].z)
            for (r in 0 until 3) for (c in 0 until 3) s[r * 3 + c] += p[r] * q[c]
        }
        val n = doubleArrayOf(
            s[0] + s[4] + s[8], s[5] - s[7], s[6] - s[2], s[1] - s[3],
            s[5] - s[7], s[0] - s[4] - s[8], s[1] + s[3], s[6] + s[2],
            s[6] - s[2], s[1] + s[3], -s[0] + s[4] - s[8], s[5] + s[7],
            s[1] - s[3], s[6] + s[2], s[5] + s[7], -s[0] - s[4] + s[8]
        )
        val (values, vectors) = symmetricEigen(n, 4)
        val largest = (0 until 4).maxBy { values[it] }
        var w = vectors[largest]
        var x = vectors[4 + largest]
        var y = vectors[8 + largest]
        var z = vectors[12 + largest]
        val norm = sqrt(w * w + x * x + y * y + z * z)
        w /= norm
        x /= norm
        y /= norm
        z /= norm
        return doubleArrayOf(
            1 - 2 * (y * y + z * z), 2 * (x * y - w * z), 2 * (x * z + w * y),
            2 * (x * y + w * z), 1 - 2 * (x * x + z * z), 2 * (y * z - w * x),
            2 * (x * z - w * y), 2 * (y * z + w * x), 1 - 2 * (x * x + y * y)
        )
    }

    fun apply(r: DoubleArray, v: Vec3): Vec3 =
        Vec3(r[0] * v.x + r[1] * v.y + r[2] * v.z, r[3] * v.x + r[4] * v.y + r[5] * v.z, r[6] * v.x + r[7] * v.y + r[8] * v.z)

    fun angleDeg(a: Vec3, b: Vec3): Double = Math.toDegrees(acos(((a dot b) / (a.length * b.length)).coerceIn(-1.0, 1.0)))

    /**
     * Robust fit: rotations from random pairs of matches are scored by how many matches they bring within [thresholdDeg],
     * and the best is refitted on those. Returns the rotation (turning [from] onto [to]) and which matches agree with it,
     * or null with fewer than two matches. [seed] keeps the result repeatable.
     */
    fun robust(from: List<Vec3>, to: List<Vec3>, thresholdDeg: Double, iterations: Int, seed: Long): Pair<DoubleArray, BooleanArray>? {
        if (from.size < 2) return null
        val random = java.util.Random(seed)
        var best: BooleanArray? = null
        var bestCount = -1
        repeat(iterations) {
            val i = random.nextInt(from.size)
            var j = random.nextInt(from.size - 1)
            if (j >= i) j++
            // Two nearly parallel directions leave the rotation about them undetermined.
            if (angleDeg(from[i], from[j]) < 1.0) return@repeat
            val r = fit(listOf(from[i], from[j]), listOf(to[i], to[j]))
            val agree = BooleanArray(from.size) { angleDeg(apply(r, from[it]), to[it]) < thresholdDeg }
            val count = agree.count { it }
            if (count > bestCount) {
                bestCount = count
                best = agree
            }
        }
        var agree = best ?: return null
        var rotation = fit(from.filterIndexed { k, _ -> agree[k] }, to.filterIndexed { k, _ -> agree[k] })
        repeat(2) {
            agree = BooleanArray(from.size) { angleDeg(apply(rotation, from[it]), to[it]) < thresholdDeg }
            if (agree.count { it } < 2) return null
            rotation = fit(from.filterIndexed { k, _ -> agree[k] }, to.filterIndexed { k, _ -> agree[k] })
        }
        return rotation to agree
    }

    /** Eigenvalues and eigenvectors (columns of the row-major result) of a small symmetric matrix, by Jacobi sweeps. */
    private fun symmetricEigen(input: DoubleArray, size: Int): Pair<DoubleArray, DoubleArray> {
        val a = input.copyOf()
        val v = DoubleArray(size * size) { if (it / size == it % size) 1.0 else 0.0 }
        for (sweep in 0 until 50) {
            var off = 0.0
            for (p in 0 until size) for (q in p + 1 until size) off += a[p * size + q] * a[p * size + q]
            if (off < 1e-24) break
            for (p in 0 until size) for (q in p + 1 until size) {
                val apq = a[p * size + q]
                if (abs(apq) < 1e-300) continue
                val theta = (a[q * size + q] - a[p * size + p]) / (2 * apq)
                val t = (if (theta >= 0) 1.0 else -1.0) / (abs(theta) + sqrt(theta * theta + 1))
                val c = 1 / sqrt(t * t + 1)
                val s = t * c
                for (k in 0 until size) {
                    val akp = a[k * size + p]
                    val akq = a[k * size + q]
                    a[k * size + p] = c * akp - s * akq
                    a[k * size + q] = s * akp + c * akq
                }
                for (k in 0 until size) {
                    val apk = a[p * size + k]
                    val aqk = a[q * size + k]
                    a[p * size + k] = c * apk - s * aqk
                    a[q * size + k] = s * apk + c * aqk
                }
                for (k in 0 until size) {
                    val vkp = v[k * size + p]
                    val vkq = v[k * size + q]
                    v[k * size + p] = c * vkp - s * vkq
                    v[k * size + q] = s * vkp + c * vkq
                }
            }
        }
        return DoubleArray(size) { a[it * size + it] } to v
    }
}
