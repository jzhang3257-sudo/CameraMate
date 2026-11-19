/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import edu.wisc.cameramate.data.local.NativeSphereBlend
import edu.wisc.cameramate.data.local.PanoramaStitching
import edu.wisc.cameramate.data.local.PanoramaStorage
import edu.wisc.cameramate.domain.logic.PhoneOrientation
import edu.wisc.cameramate.domain.logic.RgbImage
import edu.wisc.cameramate.domain.logic.SpherePlanner
import edu.wisc.cameramate.domain.logic.SphereStitcher
import edu.wisc.cameramate.domain.logic.StitchShot
import edu.wisc.cameramate.domain.model.FieldOfView
import edu.wisc.cameramate.domain.model.Vec3
import java.io.File
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * T-21 on a device: a synthetic room with a plain white ceiling, shot with uneven exposure as on a phone without the
 * AE lock, is stitched by the app's full pipeline. The OpenCV blend must leave no gaps and no brightness steps on the
 * ceiling, and must do better there than the Kotlin blend.
 */
@RunWith(AndroidJUnit4::class)
class SphereBlendDeviceTest {
    private val fov = FieldOfView(65.0, 81.0)
    private val width = 480
    private val height = 640

    /**
     * Textured walls and floor, and a plain ceiling above 35° with only a faint gradient. With [window], a window
     * three times brighter than white fills 60° of the wall straight ahead (it clips unless the exposure drops).
     */
    private fun sceneColor(x: Double, y: Double, z: Double, window: Boolean = false): IntArray {
        val lat = Math.toDegrees(asin(z.coerceIn(-1.0, 1.0)))
        if (window && lat in -15.0..30.0 && abs(Math.toDegrees(kotlin.math.atan2(x, y))) < 30) return intArrayOf(760, 750, 730)
        if (lat > 35) {
            val v = 185 + 6 * x
            return intArrayOf(v.roundToInt(), (v - 2).roundToInt(), (v - 6).roundToInt())
        }
        val s = sin(23 * x + 3 * z) * sin(19 * y - 5 * z) + 0.5 * sin(41 * z + 7 * x)
        val base = if (lat < -30) 90.0 else 130.0
        return intArrayOf((base + 40 * s).roundToInt(), (base - 10 + 35 * s).roundToInt(), (base - 25 + 30 * s).roundToInt())
    }

    private fun pose(yawDeg: Double, pitchDeg: Double): DoubleArray {
        val f = PhoneOrientation.direction(yawDeg, pitchDeg)
        val yaw = Math.toRadians(yawDeg)
        val right = Vec3(cos(yaw), -sin(yaw), 0.0)
        val up = right cross f
        return doubleArrayOf(right.x, up.x, -f.x, right.y, up.y, -f.y, right.z, up.z, -f.z)
    }

    private fun render(r: DoubleArray, brightness: Double, window: Boolean = false): RgbImage {
        val tanH = tan(Math.toRadians(fov.horizontalDeg / 2))
        val tanV = tan(Math.toRadians(fov.verticalDeg / 2))
        val pixels = IntArray(width * height)
        for (row in 0 until height) for (col in 0 until width) {
            val dx = ((col + 0.5) / width * 2 - 1) * tanH
            val dy = -((row + 0.5) / height * 2 - 1) * tanV
            val wx = r[0] * dx + r[1] * dy - r[2]
            val wy = r[3] * dx + r[4] * dy - r[5]
            val wz = r[6] * dx + r[7] * dy - r[8]
            val n = sqrt(wx * wx + wy * wy + wz * wz)
            val c = sceneColor(wx / n, wy / n, wz / n, window)
            var rgb = 0
            for (k in 0..2) rgb = (rgb shl 8) or (c[k] * brightness).roundToInt().coerceIn(0, 255)
            pixels[row * width + col] = rgb
        }
        return RgbImage(width, height, pixels)
    }

    /** Luminance of a 0xRRGGBB pixel. */
    private fun luma(p: Int): Double = 0.299 * ((p shr 16) and 0xFF) + 0.587 * ((p shr 8) and 0xFF) + 0.114 * (p and 0xFF)

    /**
     * Largest brightness step on the ceiling (latitude 45°–80°): the biggest difference between the mean luminance
     * of two 8-pixel blocks side by side, so JPEG noise averages out and a seam step stands out.
     */
    private fun ceilingStep(pixels: IntArray, w: Int, h: Int): Double {
        val block = 8
        val y0 = (h * (90 - 80) / 180.0).toInt()
        val y1 = (h * (90 - 45) / 180.0).toInt()
        val bw = w / block
        val bh = (y1 - y0) / block
        val means = Array(bh) { by ->
            DoubleArray(bw) { bx ->
                var sum = 0.0
                for (dy in 0 until block) for (dx in 0 until block) sum += luma(pixels[(y0 + by * block + dy) * w + bx * block + dx])
                sum / (block * block)
            }
        }
        var worst = 0.0
        for (by in 0 until bh) for (bx in 0 until bw) {
            worst = maxOf(worst, abs(means[by][bx] - means[by][(bx + 1) % bw]))
            if (by + 1 < bh) worst = maxOf(worst, abs(means[by][bx] - means[by + 1][bx]))
        }
        return worst
    }

    /** Spread of the ceiling's column brightness (latitude 45°–80°) relative to its mean: low when evened out. */
    private fun ceilingSpread(pixels: IntArray, w: Int, h: Int): Double {
        val y0 = (h * (90 - 80) / 180.0).toInt()
        val y1 = (h * (90 - 45) / 180.0).toInt()
        val columns = DoubleArray(w) { x -> (y0 until y1).sumOf { luma(pixels[it * w + x]) } / (y1 - y0) }
        return (columns.max() - columns.min()) / columns.average()
    }

    /** Renders the room at the planned poses with [exposure] per shot and writes it as a shot set named [name]. */
    private fun writeSet(name: String, window: Boolean = false, exposure: (Int, DoubleArray) -> Double): Pair<File, List<StitchShot>> {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(PanoramaStorage.root(context), name)
        dir.deleteRecursively()
        dir.mkdirs()
        val shots = SpherePlanner.plan(fov).mapIndexed { i, target ->
            val r = pose(target.yawDeg, target.pitchDeg)
            StitchShot(render(r, exposure(i, r), window), r)
        }
        val manifestShots = JSONArray()
        shots.forEachIndexed { i, shot ->
            val name = "shot_%02d.jpg".format(i)
            val bitmap = Bitmap.createBitmap(shot.image.pixels.map { it or 0xFF000000.toInt() }.toIntArray(), width, height, Bitmap.Config.ARGB_8888)
            File(dir, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            bitmap.recycle()
            manifestShots.put(JSONObject().put("file", name).put("rotationMatrix", JSONArray(shot.rotation.toList())))
        }
        File(dir, PanoramaStorage.MANIFEST).writeText(
            JSONObject().put("version", PanoramaStorage.FORMAT_VERSION).put("complete", true).put("startYawDeg", 0.0)
                .put("camera", JSONObject().put("horizontalFovDeg", fov.horizontalDeg).put("verticalFovDeg", fov.verticalDeg))
                .put("shots", manifestShots).toString()
        )
        return dir to shots
    }

    private fun decode(photo: File): IntArray {
        val bitmap = BitmapFactory.decodeFile(photo.absolutePath)
        val out = IntArray(bitmap.width * bitmap.height).also { bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height) }
        bitmap.recycle()
        for (i in out.indices) out[i] = out[i] and 0xFFFFFF
        return out
    }

    @Test
    fun openCvBlendEvensOutAPlainCeilingShotWithUnevenExposure() = runBlocking {
        assertTrue("the native library should load", NativeSphereBlend.available)
        val random = java.util.Random(21)
        val (dir, shots) = writeSet("t21-test") { _, _ -> 0.75 + 0.5 * random.nextDouble() }

        val photo = PanoramaStitching.stitch(dir) {}
        val report = JSONObject(File(dir, PanoramaStitching.REPORT).readText())
        assertEquals("opencv", report.getString("blender"))
        assertEquals("a normally exposed set keeps its brightness", 1.0, report.getDouble("exposureGain"), 1e-9)
        val w = SphereStitcher.DEFAULT_WIDTH
        val h = w / 2
        val out = decode(photo)
        assertEquals(w * h, out.size)
        val grey = out.count { abs(((it shr 16) and 0xFF) - 128) <= 1 && abs(((it shr 8) and 0xFF) - 128) <= 1 && abs((it and 0xFF) - 128) <= 1 }
        val openCvStep = ceilingStep(out, w, h)
        val openCvSpread = ceilingSpread(out, w, h)

        // The Kotlin blend of the same shots, for comparison.
        val kotlin = SphereStitcher(shots, fov)
        kotlin.align()
        kotlin.prepareBlend()
        val baseline = IntArray(w * h)
        val strip = IntArray(64 * w)
        for (y0 in 0 until h step 64) {
            kotlin.renderRows(y0, y0 + 64, strip)
            strip.copyInto(baseline, y0 * w)
        }
        val kotlinStep = ceilingStep(baseline, w, h)
        val kotlinSpread = ceilingSpread(baseline, w, h)
        Log.i(
            "SphereBlendDeviceTest",
            "ceiling step: opencv=$openCvStep kotlin=$kotlinStep spread: opencv=$openCvSpread kotlin=$kotlinSpread " +
                "grey=$grey millis=${report.getLong("millis")}"
        )

        assertTrue("no gaps expected, found $grey grey pixels", grey < w * h / 1000)
        assertTrue("ceiling should have no brightness step, worst $openCvStep", openCvStep < 4.0)
        // The scene's own ceiling gradient spreads about 3 %; exposure varies by ±25 % between shots.
        assertTrue("ceiling should be even, spread $openCvSpread", openCvSpread < 0.06)
        assertTrue("OpenCV ($openCvStep) should beat the Kotlin blend ($kotlinStep) on the ceiling", openCvStep < kotlinStep)
    }

    @Test
    fun autoExposureBrightensASetLockedTooDark() = runBlocking {
        // Every shot at a fifth of the light (pixel values are gamma-encoded, so ×0.2^(1/2.2)), as in a set shot with
        // the exposure locked facing a bright window before T-21.
        val (dir, _) = writeSet("t21-dark") { _, _ -> Math.pow(0.2, 1 / 2.2) }
        val photo = PanoramaStitching.stitch(dir) {}
        val gain = JSONObject(File(dir, PanoramaStitching.REPORT).readText()).getDouble("exposureGain")
        val out = decode(photo)
        val w = SphereStitcher.DEFAULT_WIDTH
        val h = w / 2
        // Median luminance of the eye-level band.
        val band = (h * 3 / 8 until h * 5 / 8).flatMap { y -> (0 until w step 4).map { x -> luma(out[y * w + x]) } }.sorted()
        val median = band[band.size / 2]
        Log.i("SphereBlendDeviceTest", "dark set: gain=$gain eye-level median=$median")
        assertTrue("a dark set should be brightened, gain $gain", gain > 3.0)
        assertTrue("eye level should reach mid-tones, median $median", median > 90)
        assertTrue("a fifth of the light needs about ×5 in linear light, gain $gain", gain in 3.0..7.0)
    }

    /** Mean luminance a shot would have at exposure 1, clipped as a sensor would be. */
    private fun meanAtUnitExposure(r: DoubleArray): Double = render(r, 1.0, window = true).pixels.map(::luma).average()

    @Test
    fun automaticExposurePerShotStitchesEvenlyBesideABrightWindow() = runBlocking {
        // Each shot exposed like the normal camera's auto exposure: its own mean is brought to mid-grey, so shots of
        // the window come out darker and shots of the room brighter (exposure 0.4–1.6×).
        val exposures = mutableListOf<Double>()
        val (dir, _) = writeSet("t21-auto", window = true) { _, r ->
            (118.0 / meanAtUnitExposure(r)).coerceIn(0.25, 4.0).also { exposures += it }
        }
        val photo = PanoramaStitching.stitch(dir) {}
        val report = JSONObject(File(dir, PanoramaStitching.REPORT).readText())
        val out = decode(photo)
        val w = SphereStitcher.DEFAULT_WIDTH
        val h = w / 2
        val step = ceilingStep(out, w, h)
        val spread = ceilingSpread(out, w, h)
        val band = (h * 3 / 8 until h * 5 / 8).flatMap { y -> (0 until w step 4).map { x -> luma(out[y * w + x]) } }.sorted()
        val median = band[band.size / 2]
        Log.i(
            "SphereBlendDeviceTest",
            "auto exposure: shots ${exposures.min()}–${exposures.max()} step=$step spread=$spread median=$median " +
                "gain=${report.getDouble("exposureGain")}"
        )
        assertTrue("ceiling should have no brightness step, worst $step", step < 4.0)
        assertTrue("ceiling should be even, spread $spread", spread < 0.06)
        assertTrue("eye level should be normally bright, median $median", median in 90.0..170.0)
    }
}
