/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate

import edu.wisc.cameramate.domain.logic.PhoneOrientation
import edu.wisc.cameramate.domain.logic.SphereGapFill
import edu.wisc.cameramate.domain.logic.SpherePlanner
import edu.wisc.cameramate.domain.model.FieldOfView
import edu.wisc.cameramate.domain.model.Vec3
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The caps around the zenith and nadir, which the plan leaves without a shot, are filled after stitching. */
class SphereGapFillTest {
    private val fov = FieldOfView(50.0, 64.0)
    private val width = 360
    private val height = 180

    /** Upright phone whose back camera looks at [yawDeg]/[pitchDeg]; rows are world = R · device. */
    private fun pose(yawDeg: Double, pitchDeg: Double): DoubleArray {
        val f = PhoneOrientation.direction(yawDeg, pitchDeg)
        val yaw = Math.toRadians(yawDeg)
        val right = Vec3(cos(yaw), -sin(yaw), 0.0)
        val up = right cross f
        return doubleArrayOf(right.x, up.x, -f.x, right.y, up.y, -f.y, right.z, up.z, -f.z)
    }

    private fun gap(poses: List<DoubleArray>) =
        SphereGapFill(poses, tan(Math.toRadians(fov.horizontalDeg / 2)), tan(Math.toRadians(fov.verticalDeg / 2)), width, height)

    private val planned = SpherePlanner.plan(fov).map { pose(it.yawDeg, it.pitchDeg) }

    @Test
    fun onlySmallCapsAroundThePolesAreUncovered() {
        val gap = gap(planned)
        val top = gap.topRows()
        val bottom = gap.bottomRows()
        // One row is one degree here: the main lens leaves about 10 to 20 degrees around each pole.
        assertTrue("top $top", top in 5..25)
        assertTrue("bottom $bottom", bottom in 5..25)
        assertEquals(0.0, gap.weight(0, 0), 0.0)
        assertEquals(0.0, gap.weight(100, height - 1), 0.0)
        assertEquals(1.0, gap.weight(0, height / 2), 0.0)
    }

    @Test
    fun nothingIsFilledWhenShotsCoverThePoles() {
        val gap = gap(planned + listOf(pose(0.0, 90.0), pose(0.0, -90.0)))
        assertEquals(0, gap.topRows())
        assertEquals(0, gap.bottomRows())
    }

    @Test
    fun theNadirFadesIntoOneColourAndKeepsThePhoto() {
        val gap = gap(planned)
        val rows = gap.bottomRows()
        val band = IntArray((rows + 1) * width) { i ->
            // Red floor on one half, blue on the other; the cap starts out black.
            val x = i % width
            when {
                i >= width && gap.weight(x, height - rows - 1 + i / width) <= 0.0 -> 0xFF000000.toInt()
                x < width / 2 -> 0xFFC80000.toInt()
                else -> 0xFF0000C8.toInt()
            }
        }
        val seed = band.copyOfRange(0, width)
        gap.fillBottom(band, rows)
        // The row it starts from is untouched, and every pixel stays opaque.
        assertTrue(seed.contentEquals(band.copyOfRange(0, width)))
        assertTrue(band.all { it ushr 24 == 0xFF })
        // At the pole the whole row is one even mix of the two halves, not black.
        val pole = band.copyOfRange(rows * width, (rows + 1) * width)
        val reds = pole.map { (it shr 16) and 0xFF }
        val blues = pole.map { it and 0xFF }
        assertTrue("reds ${reds.min()}..${reds.max()}", reds.max() - reds.min() <= 6)
        assertTrue("blues ${blues.min()}..${blues.max()}", blues.max() - blues.min() <= 6)
        assertEquals(100.0, reds.average(), 12.0)
        assertEquals(100.0, blues.average(), 12.0)
        // Next to the photo the fill continues each half's own colour.
        val first = band.copyOfRange(width, 2 * width)
        assertTrue(abs(((first[width / 4] shr 16) and 0xFF) - 0xC8) < 20)
        assertTrue(abs((first[3 * width / 4] and 0xFF) - 0xC8) < 20)
    }
}
