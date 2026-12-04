/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate

import edu.wisc.cameramate.data.local.PanoramaXmp
import edu.wisc.cameramate.domain.logic.PhoneOrientation
import edu.wisc.cameramate.domain.logic.RgbImage
import edu.wisc.cameramate.domain.logic.RotationFit
import edu.wisc.cameramate.domain.logic.Rotations
import edu.wisc.cameramate.domain.logic.ShotFeatures
import edu.wisc.cameramate.domain.logic.SpherePlanner
import edu.wisc.cameramate.domain.logic.SphereStitcher
import edu.wisc.cameramate.domain.logic.StitchShot
import edu.wisc.cameramate.domain.model.FieldOfView
import edu.wisc.cameramate.domain.model.Vec3
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Checks the stitcher on synthetic spheres: shots are rendered from a known scene at known poses, then the stitcher is
 * given wrong poses, a wrong focal length or uneven brightness and must recover them.
 */
class SphereStitcherTest {
    private val fov = FieldOfView(88.0, 104.0)

    /** Smooth coloured pattern on the sphere: a sum of plane waves with wavelengths of about 5° to 30°. */
    private class Scene(seed: Long, private val flat: Boolean = false) {
        private val random = java.util.Random(seed)
        private val waves = List(24) {
            val direction = Vec3(random.nextGaussian(), random.nextGaussian(), random.nextGaussian()).normalized()
            direction * (12.0 + random.nextDouble() * 60.0)
        }
        private val phases = DoubleArray(24) { random.nextDouble() * 2 * Math.PI }
        private val mix = Array(3) { DoubleArray(24) { (random.nextDouble() * 2 - 1) * 8.0 } }

        fun color(x: Double, y: Double, z: Double): IntArray {
            if (flat) return intArrayOf(120, 110, 100)
            val rgb = intArrayOf(0, 0, 0)
            val s = DoubleArray(24) { sin(waves[it].x * x + waves[it].y * y + waves[it].z * z + phases[it]) }
            for (c in 0..2) {
                var v = 100.0
                for (k in 0 until 24) v += mix[c][k] * s[k]
                rgb[c] = v.roundToInt().coerceIn(0, 255)
            }
            return rgb
        }
    }

    /** Upright phone whose back camera looks at [yawDeg]/[pitchDeg]; rows are world = R · device. */
    private fun pose(yawDeg: Double, pitchDeg: Double): DoubleArray {
        val f = PhoneOrientation.direction(yawDeg, pitchDeg)
        val yaw = Math.toRadians(yawDeg)
        val right = Vec3(cos(yaw), -sin(yaw), 0.0)
        val up = right cross f
        return doubleArrayOf(right.x, up.x, -f.x, right.y, up.y, -f.y, right.z, up.z, -f.z)
    }

    /** Renders one shot of [scene] through a pinhole camera whose half-tangents are [tanH]/[tanV]. */
    private fun render(scene: Scene, r: DoubleArray, width: Int, height: Int, tanH: Double, tanV: Double, brightness: Double = 1.0): RgbImage {
        val pixels = IntArray(width * height)
        for (row in 0 until height) for (col in 0 until width) {
            val dx = ((col + 0.5) / width * 2 - 1) * tanH
            val dy = -((row + 0.5) / height * 2 - 1) * tanV
            val dz = -1.0
            val wx = r[0] * dx + r[1] * dy + r[2] * dz
            val wy = r[3] * dx + r[4] * dy + r[5] * dz
            val wz = r[6] * dx + r[7] * dy + r[8] * dz
            val n = kotlin.math.sqrt(wx * wx + wy * wy + wz * wz)
            val c = scene.color(wx / n, wy / n, wz / n)
            var rgb = 0
            for (k in 0..2) rgb = (rgb shl 8) or (c[k] * brightness).roundToInt().coerceIn(0, 255)
            pixels[row * width + col] = rgb
        }
        return RgbImage(width, height, pixels)
    }

    private fun truePoses() = SpherePlanner.plan(fov).map { pose(it.yawDeg, it.pitchDeg) }

    private fun shots(
        scene: Scene,
        poses: List<DoubleArray>,
        given: List<DoubleArray> = poses,
        focal: Double = 1.0,
        brightness: (Int) -> Double = { 1.0 }
    ): List<StitchShot> {
        val tanH = tan(Math.toRadians(fov.horizontalDeg / 2)) / focal
        val tanV = tan(Math.toRadians(fov.verticalDeg / 2)) / focal
        return poses.indices.map { StitchShot(render(scene, poses[it], 300, 400, tanH, tanV, brightness(it)), given[it]) }
    }

    /** Random rotation vectors of up to [maxDeg]. */
    private fun perturbations(count: Int, maxDeg: Double, seed: Long): List<Vec3> {
        val random = java.util.Random(seed)
        return List(count) {
            Vec3(random.nextGaussian(), random.nextGaussian(), random.nextGaussian()).normalized() * Math.toRadians(maxDeg * (0.4 + 0.6 * random.nextDouble()))
        }
    }

    /** Largest pose error after removing the common rotation, which no alignment can observe. */
    private fun spreadDeg(estimated: List<DoubleArray>, truth: List<DoubleArray>): Double {
        val errors = estimated.indices.map { Rotations.log(Rotations.multiply(estimated[it], Rotations.transpose(truth[it]))) }
        val mean = errors.reduce { a, b -> a + b } * (1.0 / errors.size)
        return errors.maxOf { Math.toDegrees((it - mean).length) }
    }

    @Test
    fun poseCorrectionRecoversPerturbedSensorPoses() {
        val truth = truePoses()
        val noise = perturbations(truth.size, 2.0, 7)
        val given = truth.indices.map { Rotations.multiply(Rotations.exp(noise[it]), truth[it]) }
        val stitcher = SphereStitcher(shots(Scene(1), truth, given), fov, outWidth = 512)
        assertTrue("perturbation should be visible before alignment", spreadDeg(given, truth) > 1.0)
        stitcher.align()
        val estimated = truth.indices.map { stitcher.rotation(it) }
        assertTrue("most pairs should match, got ${stitcher.pairsMatched} of ${stitcher.pairsTried}", stitcher.pairsMatched >= stitcher.pairsTried * 0.7)
        val spread = spreadDeg(estimated, truth)
        assertTrue("pose error after alignment was $spread°", spread < 0.3)
    }

    @Test
    fun focalScaleIsRecoveredWhenTheRecordedFieldOfViewIsTooWide() {
        val truth = truePoses()
        val stitcher = SphereStitcher(shots(Scene(2), truth, focal = 1.06), fov, outWidth = 512)
        stitcher.align()
        assertEquals(1.06, stitcher.focalScale, 0.015)
    }

    @Test
    fun gainsEvenOutABrighterShot() {
        val truth = truePoses()
        val stitcher = SphereStitcher(shots(Scene(3), truth, brightness = { if (it == 3) 1.25 else 1.0 }), fov, outWidth = 512)
        stitcher.align()
        val others = truth.indices.filter { it != 3 }.map { stitcher.gain(it)[1] }.average()
        assertEquals(0.8, stitcher.gain(3)[1] / others, 0.05)
    }

    @Test
    fun stitchedImageMatchesTheSceneAndLeavesNoGaps() {
        val scene = Scene(4)
        val truth = truePoses()
        val stitcher = SphereStitcher(shots(scene, truth), fov, outWidth = 512)
        stitcher.align()
        val out = IntArray(stitcher.outWidth * stitcher.outHeight)
        // Render in two bands to exercise the strip edges.
        val half = stitcher.outHeight / 2
        val top = IntArray(half * stitcher.outWidth)
        val bottom = IntArray((stitcher.outHeight - half) * stitcher.outWidth)
        stitcher.renderRows(0, half, top)
        stitcher.renderRows(half, stitcher.outHeight, bottom)
        top.copyInto(out)
        bottom.copyInto(out, top.size)
        var error = 0.0
        var grey = 0
        for (row in 0 until stitcher.outHeight) for (col in 0 until stitcher.outWidth) {
            val lon = (col + 0.5) * 360.0 / stitcher.outWidth - 180.0
            val lat = 90.0 - (row + 0.5) * 180.0 / stitcher.outHeight
            val d = PhoneOrientation.direction(lon, lat)
            val expected = scene.color(d.x, d.y, d.z)
            val got = out[row * stitcher.outWidth + col]
            if (got == 0x808080) grey++
            error += abs(((got shr 8) and 0xFF) - expected[1])
        }
        val mean = error / out.size
        assertTrue("mean error $mean", mean < 6.0)
        assertTrue("$grey uncovered pixels", grey < out.size / 1000)
    }

    @Test
    fun seamsKeepAnObjectWholeInsteadOfCuttingIt() {
        val scene = Scene(6)
        val truth = truePoses()
        val shots = shots(scene, truth).toMutableList()
        // Shot 0 (yaw 0) alone sees a red "object" spanning yaw ≈ 21°–38°, across the midline (30°) to shot 1 at yaw 60°,
        // like nearby furniture that parallax places differently in each shot.
        val image = shots[0].image
        val painted = image.pixels.copyOf()
        fun inObject(nx: Double, ny: Double) = nx in 0.4..0.8 && ny in -0.2..0.2
        for (row in 0 until image.height) for (col in 0 until image.width) {
            val nx = (col + 0.5) / image.width * 2 - 1
            val ny = (row + 0.5) / image.height * 2 - 1
            if (inObject(nx, ny)) painted[row * image.width + col] = 0xE01010
        }
        shots[0] = StitchShot(RgbImage(image.width, image.height, painted), truth[0])
        val stitcher = SphereStitcher(shots, fov, outWidth = 512)
        stitcher.align()
        val out = IntArray(stitcher.outWidth * stitcher.outHeight)
        stitcher.renderRows(0, stitcher.outHeight, out)
        val tanH = tan(Math.toRadians(fov.horizontalDeg / 2))
        val tanV = tan(Math.toRadians(fov.verticalDeg / 2))
        var inside = 0
        var red = 0
        for (row in 0 until stitcher.outHeight) for (col in 0 until stitcher.outWidth) {
            val d = PhoneOrientation.direction((col + 0.5) * 360.0 / stitcher.outWidth - 180.0, 90.0 - (row + 0.5) * 180.0 / stitcher.outHeight)
            val local = PhoneOrientation.toDevice(truth[0].map { it.toFloat() }.toFloatArray(), d)
            if (local.z >= 0) continue
            val nx = local.x / -local.z / tanH
            val ny = -local.y / -local.z / tanV
            // Stay clear of the object's border, where pixels are mixed anyway.
            if (!(nx in 0.45..0.75 && ny in -0.15..0.15)) continue
            inside++
            val p = out[row * stitcher.outWidth + col]
            if (((p shr 16) and 0xFF) > 180 && ((p shr 8) and 0xFF) < 90) red++
        }
        val fraction = red.toDouble() / inside
        assertTrue("object area should be all object or all background, got $fraction red of $inside", fraction < 0.1 || fraction > 0.9)
    }

    @Test
    fun featurelessOverlapsKeepTheSensorPoses() {
        val truth = truePoses()
        val noise = perturbations(truth.size, 1.5, 11)
        val given = truth.indices.map { Rotations.multiply(Rotations.exp(noise[it]), truth[it]) }
        val stitcher = SphereStitcher(shots(Scene(5, flat = true), truth, given), fov, outWidth = 512)
        stitcher.align()
        assertEquals(0, stitcher.pairsMatched)
        assertEquals(1.0, stitcher.focalScale, 1e-9)
        truth.indices.forEach { assertEquals(0.0, stitcher.correction(it).length, 1e-9) }
    }

    /**
     * Features as a phone would find them: fixed points on the sphere seen through each shot's true pose, with every
     * [strayEvery]-th match paired with a wrong point. Shots are 300 × 400 pixels, as in [shots].
     */
    private class SceneFeatures(
        private val truth: List<DoubleArray>,
        tanH: Double,
        tanV: Double,
        strayEvery: Int,
        /** A pair whose matches all agree with a wrong turn of 10°, like a repeated floor pattern. */
        private val wrongPair: Pair<Int, Int>? = null
    ) : ShotFeatures {
        private val points: List<FloatArray>
        private val ids: List<IntArray>
        private val stray = strayEvery

        init {
            val random = java.util.Random(21)
            val world = List(6000) { Vec3(random.nextGaussian(), random.nextGaussian(), random.nextGaussian()).normalized() }
            val turn = Rotations.exp(Vec3(0.0, 0.0, Math.toRadians(10.0)))
            fun project(r: DoubleArray, w: Vec3): Pair<Float, Float>? {
                val dx = r[0] * w.x + r[3] * w.y + r[6] * w.z
                val dy = r[1] * w.x + r[4] * w.y + r[7] * w.z
                val dz = r[2] * w.x + r[5] * w.y + r[8] * w.z
                if (dz >= 0) return null
                val nx = dx / -dz / tanH
                val ny = -dy / -dz / tanV
                return if (abs(nx) >= 1 || abs(ny) >= 1) null else ((nx + 1) * 150 - 0.5).toFloat() to ((ny + 1) * 200 - 0.5).toFloat()
            }
            val seen = truth.mapIndexed { s, r ->
                val real = world.indices.mapNotNull { id -> project(r, world[id])?.let { Triple(id, it.first, it.second) } }
                // The second shot of the wrong pair also "sees" every world point turned by 10°, under id −1 − id.
                val fake = if (s == wrongPair?.second) {
                    world.indices.mapNotNull { id -> project(r, RotationFit.apply(turn, world[id]))?.let { Triple(-1 - id, it.first, it.second) } }
                } else {
                    emptyList()
                }
                real + fake
            }
            points = seen.map { list -> FloatArray(list.size * 2) { if (it % 2 == 0) list[it / 2].second else list[it / 2].third } }
            ids = seen.map { list -> IntArray(list.size) { list[it].first } }
        }

        override fun points(index: Int) = points[index]

        override fun match(a: Int, b: Int, candidatesA: IntArray, candidatesB: IntArray): IntArray {
            val wrong = (a to b) == wrongPair
            val inB = candidatesB.filter { (ids[b][it] < 0) == wrong }.associateBy { if (wrong) -1 - ids[b][it] else ids[b][it] }
            val out = ArrayList<Int>()
            candidatesA.forEachIndexed { n, k ->
                val l = inB[ids[a][k]] ?: return@forEachIndexed
                out += k
                // A stray match: right feature in a, some other feature of b.
                out += if (n % stray == 0) candidatesB[(n * 7919) % candidatesB.size] else l
            }
            return out.toIntArray()
        }
    }

    @Test
    fun rotationFitTurnsDirectionsOntoTheirMatchesAndIgnoresStrayOnes() {
        val r = Rotations.exp(Vec3(0.1, -0.05, 0.2))
        val random = java.util.Random(3)
        val from = List(40) { Vec3(random.nextGaussian(), random.nextGaussian(), random.nextGaussian()).normalized() }
        val to = from.mapIndexed { k, v ->
            if (k % 4 == 0) Vec3(random.nextGaussian(), random.nextGaussian(), random.nextGaussian()).normalized() else RotationFit.apply(r, v)
        }
        val (fitted, agree) = checkNotNull(RotationFit.robust(from, to, 0.5, 200, 1))
        assertEquals(30, agree.count { it })
        assertTrue(Math.toDegrees(Rotations.log(Rotations.multiply(fitted, Rotations.transpose(r))).length) < 1e-6)
    }

    @Test
    fun featuresLineUpShotsWhoseOverlapsAreTooPlainForPatternMatching() {
        val truth = truePoses()
        // Several degrees off, as the 2026-11-18 and 2026-11-19 phone sets were, and beyond what the overlap search covers.
        val noise = perturbations(truth.size, 8.0, 13)
        val given = truth.indices.map { Rotations.multiply(Rotations.exp(noise[it]), truth[it]) }
        val tanH = tan(Math.toRadians(fov.horizontalDeg / 2))
        val tanV = tan(Math.toRadians(fov.verticalDeg / 2))
        val features = SceneFeatures(truth, tanH, tanV, strayEvery = 5)
        val stitcher = SphereStitcher(shots(Scene(5, flat = true), truth, given), fov, outWidth = 512, features = features)
        assertTrue("perturbation should be visible before alignment", spreadDeg(given, truth) > 4.0)
        stitcher.align()
        assertTrue("most pairs should be lined up by features", stitcher.pairsMatchedByFeatures >= stitcher.pairsTried * 0.7)
        val spread = spreadDeg(truth.indices.map { stitcher.rotation(it) }, truth)
        assertTrue("pose error after alignment was $spread°", spread < 0.1)
        val reports = stitcher.pairReports.filter { it.method == "features" }
        assertTrue(reports.isNotEmpty())
        reports.forEach { assertTrue("pair ${it.first}-${it.second} still ${it.upperQuartileDeg}° apart", it.upperQuartileDeg < 0.1) }
    }

    @Test
    fun aPairMatchedConsistentlyButWronglyIsDroppedAndTheRestStillLineUp() {
        val truth = truePoses()
        val noise = perturbations(truth.size, 3.0, 17)
        val given = truth.indices.map { Rotations.multiply(Rotations.exp(noise[it]), truth[it]) }
        val tanH = tan(Math.toRadians(fov.horizontalDeg / 2))
        val tanV = tan(Math.toRadians(fov.verticalDeg / 2))
        val probe = SphereStitcher(shots(Scene(5, flat = true), truth, given), fov, outWidth = 512, features = SceneFeatures(truth, tanH, tanV, 5))
        probe.align()
        val wrong = probe.pairReports.first { it.method == "features" }.let { it.first to it.second }
        val features = SceneFeatures(truth, tanH, tanV, strayEvery = 5, wrongPair = wrong)
        val stitcher = SphereStitcher(shots(Scene(5, flat = true), truth, given), fov, outWidth = 512, features = features)
        stitcher.align()
        assertEquals("rejected", stitcher.pairReports.first { (it.first to it.second) == wrong }.method)
        val spread = spreadDeg(truth.indices.map { stitcher.rotation(it) }, truth)
        assertTrue("pose error after alignment was $spread°", spread < 0.1)
    }

    @Test
    fun yawRelativeRotationMeasuresYawFromTheStart() {
        val r = pose(100.0, 20.0)
        val relative = Rotations.yawRelative(r.map { it.toFloat() }, 70.0)
        val axis = Vec3(-relative[2], -relative[5], -relative[8])
        assertEquals(30.0, PhoneOrientation.yawDeg(axis), 1e-4)
        assertEquals(20.0, PhoneOrientation.pitchDeg(axis), 1e-4)
        val v = Vec3(0.01, -0.02, 0.015)
        val back = Rotations.log(Rotations.exp(v))
        assertEquals(0.0, (back - v).length, 1e-9)
    }

    @Test
    fun xmpMarksTheJpegAsAnEquirectangularPhotoSphere() {
        // SOI, a JFIF APP0 segment, then start of scan and end of image.
        val jfif = byteArrayOf(0xFF.toByte(), 0xE0.toByte(), 0, 7, 'J'.code.toByte(), 'F'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 0)
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte()) + jfif + byteArrayOf(0xFF.toByte(), 0xDA.toByte(), 0, 2, 0xFF.toByte(), 0xD9.toByte())
        val tagged = PanoramaXmp.insert(jpeg, 4096, 2048)
        assertEquals(0xE0.toByte(), tagged[3])
        assertEquals(0xE1.toByte(), tagged[2 + jfif.size + 1])
        val xmp = PanoramaXmp.read(tagged)
        assertNotNull(xmp)
        assertTrue(xmp!!.contains("GPano:ProjectionType=\"equirectangular\""))
        assertTrue(xmp.contains("GPano:FullPanoWidthPixels=\"4096\""))
        assertTrue(xmp.contains("GPano:FullPanoHeightPixels=\"2048\""))
        assertEquals(null, PanoramaXmp.read(jpeg))
    }
}
