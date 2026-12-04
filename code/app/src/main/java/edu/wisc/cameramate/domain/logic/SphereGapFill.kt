/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.domain.logic

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Fills the caps around the zenith and the nadir of a stitched 360° photo, which no shot covers: the plan takes no shot
 * straight up or down, so the photographer's legs and feet are never in the photo.
 *
 * Each cap is filled row by row towards its pole, starting from the first row every pixel of which some shot covers. A row continues the row before it, blurred across a width that grows
 * as the rows close in on the pole, so the cap fades from the photo's edge into one even colour at the pole. Where a
 * frame reaches into the cap, the photo is kept and faded into the fill over its last few percent, so no hard frame edge
 * shows.
 *
 * Output pixels map to directions as in the stitcher: longitude −180° at the left edge, latitude +90° at the top, world
 * direction (sin lon · cos lat, cos lon · cos lat, sin lat). [rotations] are row-major world = R · device, one per shot;
 * [tanH] and [tanV] are the tangents of half the corrected field of view.
 */
class SphereGapFill(
    rotations: List<DoubleArray>,
    private val tanH: Double,
    private val tanV: Double,
    private val width: Int,
    private val height: Int
) {
    private val r = rotations.map { it.copyOf() }
    private val sinLon = DoubleArray(width) { sin(Math.toRadians((it + 0.5) * 360.0 / width - 180.0)) }
    private val cosLon = DoubleArray(width) { cos(Math.toRadians((it + 0.5) * 360.0 / width - 180.0)) }

    init {
        require(width > 0 && height > 0 && rotations.all { it.size == 9 }) { "Bad output size or rotation." }
    }

    /** How much of the photo to keep at pixel ([x], [y]): 1 well inside a frame, falling to 0 at the frame edge and outside. */
    fun weight(x: Int, y: Int): Double {
        val lat = latitude(y)
        val wx = sinLon[x] * cos(lat)
        val wy = cosLon[x] * cos(lat)
        val wz = sin(lat)
        var best = 0.0
        for (m in r) {
            val dz = m[2] * wx + m[5] * wy + m[8] * wz
            if (dz >= -1e-3) continue
            val nx = abs((m[0] * wx + m[3] * wy + m[6] * wz) / -dz / tanH)
            val ny = abs((m[1] * wx + m[4] * wy + m[7] * wz) / -dz / tanV)
            best = max(best, ((1 - max(nx, ny)) / FEATHER).coerceIn(0.0, 1.0))
            if (best >= 1.0) return 1.0
        }
        return best
    }

    /** Rows from the top with a pixel no shot covers, counted until the first row without one; 0 when the zenith is covered. */
    fun topRows(): Int = capRows(0 until height / 2)

    /** Rows from the bottom with a pixel no shot covers; 0 when the nadir is covered. */
    fun bottomRows(): Int = capRows((height - 1) downTo height / 2)

    private fun capRows(rows: IntProgression): Int {
        var count = 0
        for (y in rows) {
            if (latitudeDeg(y).let { it < MAX_CAP_DEG && it > -MAX_CAP_DEG }) break
            if ((0 until width).none { weight(it, y) <= 0.0 }) break
            count++
        }
        return count
    }

    /** Fills the top cap; [band] holds output rows 0..[rows] (the last one, fully covered, is where the fill starts). */
    fun fillTop(band: IntArray, rows: Int) = fill(band, firstRow = 0, seed = rows, towardsPole = -1)

    /** Fills the bottom cap; [band] holds rows height − [rows] − 1 until height, the first one wholly photo. */
    fun fillBottom(band: IntArray, rows: Int) = fill(band, firstRow = height - rows - 1, seed = 0, towardsPole = 1)

    private fun fill(band: IntArray, firstRow: Int, seed: Int, towardsPole: Int) {
        val rows = band.size / width
        require(band.size == rows * width && seed in 0 until rows) { "Bad band." }
        val sums = Array(3) { DoubleArray(width + 1) }
        var i = seed + towardsPole
        while (i in 0 until rows) {
            val previous = (i - towardsPole) * width
            for (c in 0..2) {
                val shift = 16 - 8 * c
                val sum = sums[c]
                for (x in 0 until width) sum[x + 1] = sum[x] + ((band[previous + x] shr shift) and 0xFF)
            }
            val y = firstRow + i
            // About BLUR_DEG of arc on the sphere whatever the latitude, so the blur widens towards the pole.
            val radius = min(width / 2, max(1, (width * BLUR_DEG / 360.0 / max(cos(latitude(y)), 1e-6)).roundToInt()))
            for (x in 0 until width) {
                val keep = weight(x, y)
                if (keep >= 1.0) continue
                val photo = band[i * width + x]
                var rgb = 0
                for (c in 0..2) {
                    val fill = windowMean(sums[c], x, radius)
                    val own = ((photo shr (16 - 8 * c)) and 0xFF).toDouble()
                    rgb = (rgb shl 8) or (fill + (own - fill) * keep).roundToInt().coerceIn(0, 255)
                }
                band[i * width + x] = rgb or OPAQUE
            }
            i += towardsPole
        }
    }

    /** Mean of the row whose prefix sums are [sum] over columns x − radius..x + radius, wrapping around 360°. */
    private fun windowMean(sum: DoubleArray, x: Int, radius: Int): Double {
        val n = width
        val span = min(2 * radius + 1, n)
        val start = Math.floorMod(x - radius, n)
        val end = start + span
        val total = if (end <= n) sum[end] - sum[start] else sum[n] - sum[start] + sum[end - n]
        return total / span
    }

    private fun latitude(y: Int) = Math.toRadians(latitudeDeg(y))

    private fun latitudeDeg(y: Int) = 90.0 - (y + 0.5) * 180.0 / height

    companion object {
        /** Part of the half frame, from its edge inwards, over which the photo fades into the fill. */
        const val FEATHER = 0.08

        /** Blur width at the edge of a cap, in degrees of arc. */
        const val BLUR_DEG = 3.0

        /** A cap never reaches further from its pole than this latitude, whatever the shots cover. */
        const val MAX_CAP_DEG = 45.0

        private const val OPAQUE = 0xFF shl 24
    }
}
