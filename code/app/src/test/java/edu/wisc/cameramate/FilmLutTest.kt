/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate

import edu.wisc.cameramate.image.FilmLook
import edu.wisc.cameramate.image.FilmLut
import edu.wisc.cameramate.image.FilmProcessor
import edu.wisc.cameramate.image.FilmStock
import java.io.File
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FilmLutTest {
    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    private fun red(argb: Int) = (argb shr 16) and 0xFF
    private fun green(argb: Int) = (argb shr 8) and 0xFF
    private fun blue(argb: Int) = argb and 0xFF

    /** Reads an asset strip with the same decoder FilmLuts uses on the phone. */
    private fun asset(film: FilmStock): FilmLut {
        val file = File("src/main/assets", checkNotNull(film.asset))
        assertTrue("Missing ${file.path}", file.isFile)
        return FilmLut.fromPng(file.readBytes())
    }

    /** Every (r, g, b) lattice index of an n³ cube. */
    private fun cube(n: Int) = (0 until n * n * n).map { Triple(it % n, it / n % n, it / (n * n)) }

    private fun randomLut(seed: Int, size: Int = 5): FilmLut {
        val random = Random(seed)
        return FilmLut(size, FloatArray(size * size * size * 3) { random.nextFloat() })
    }

    @Test
    fun everyShippedRollLoadsAs33Cubed() {
        for (film in FilmStock.entries) {
            if (film.asset == null) continue
            val lut = asset(film)
            assertEquals(FilmLut.SIZE, lut.size)
            assertNotNull(lut.mapColor(rgb(128, 64, 32)))
        }
        assertEquals(null, FilmStock.CINEMA_500T.asset)
    }

    @Test
    fun pngDecoderMatchesReferencePixels() {
        // Values read from warm_400.png with Pillow: pixel (b · 33 + r, g).
        val lut = asset(FilmStock.WARM_400)
        val expected = mapOf(
            Triple(0, 0, 0) to Triple(4, 4, 4),
            Triple(32, 32, 32) to Triple(255, 255, 255),
            Triple(16, 8, 24) to Triple(184, 99, 219),
            Triple(5, 30, 2) to Triple(106, 227, 140)
        )
        for ((at, colour) in expected) {
            val (r, g, b) = at
            assertEquals(colour, Triple(byte(lut.at(r, g, b, 0)), byte(lut.at(r, g, b, 1)), byte(lut.at(r, g, b, 2))))
        }
    }

    private fun byte(value: Float) = kotlin.math.round(value * 255f).toInt()

    @Test
    fun identityLeavesColoursUnchanged() {
        val lut = FilmLut.identity()
        for (r in 0..255 step 15) for (g in 0..255 step 17) for (b in 0..255 step 51) {
            assertEquals(rgb(r, g, b), lut.mapColor(rgb(r, g, b)))
        }
        val alpha = (0x40 shl 24) or 0x123456
        assertEquals(alpha, lut.mapColor(alpha))
    }

    @Test
    fun trilinearHitsLatticePointsExactlyAndAveragesBetweenThem() {
        val lut = randomLut(3)
        val out = FloatArray(3)
        for ((r, g, b) in cube(5)) {
            lut.map(r / 4f, g / 4f, b / 4f, out)
            for (c in 0 until 3) assertEquals(lut.at(r, g, b, c), out[c], 1e-5f)
        }
        // Halfway along red between two lattice points is their mean.
        lut.map(1.5f / 4f, 2f / 4f, 3f / 4f, out)
        for (c in 0 until 3) assertEquals((lut.at(1, 2, 3, c) + lut.at(2, 2, 3, c)) / 2f, out[c], 1e-5f)
        // The centre of a cell is the mean of its eight corners.
        lut.map(0.5f / 4f, 0.5f / 4f, 0.5f / 4f, out)
        for (c in 0 until 3) assertEquals(cube(2).sumOf { (r, g, b) -> lut.at(r, g, b, c).toDouble() }.toFloat() / 8f, out[c], 1e-5f)
    }

    @Test
    fun eightBitLookupMatchesTheFloatLookup() {
        val lut = randomLut(9, FilmLut.SIZE)
        val exact = FloatArray(3)
        val fast = FloatArray(3)
        for (v in 0..255 step 7) {
            lut.map(v / 255f, (255 - v) / 255f, (v * 3 % 256) / 255f, exact)
            lut.map8(v, 255 - v, v * 3 % 256, fast)
            for (c in 0 until 3) assertEquals(exact[c], fast[c], 1e-4f)
        }
    }

    @Test
    fun blackAndWhiteRollsGiveNeutralOutput() {
        for (film in listOf(FilmStock.CLASSIC_BW_400, FilmStock.HARD_BW_3200)) {
            val lut = asset(film)
            val random = Random(1)
            repeat(500) {
                val out = lut.mapColor(rgb(random.nextInt(256), random.nextInt(256), random.nextInt(256)))
                assertTrue(kotlin.math.abs(red(out) - green(out)) <= 1 && kotlin.math.abs(green(out) - blue(out)) <= 1)
            }
        }
    }

    @Test
    fun colourRollsActuallyChangeColour() {
        for (film in listOf(FilmStock.WARM_400, FilmStock.VIVID_SLIDE_50, FilmStock.COOL_CHROME_100, FilmStock.FADED_INSTANT)) {
            val lut = asset(film)
            val changed = listOf(rgb(200, 60, 40), rgb(40, 160, 70), rgb(50, 80, 200), rgb(128, 128, 128)).count { lut.mapColor(it) != it }
            assertTrue("${film.id} looks like the identity", changed >= 3)
        }
    }

    @Test
    fun stripRoundTripsThroughTheShaderLayout() {
        val lut = randomLut(5, 4)
        val again = FilmLut.fromStrip(lut.toStrip(), 16, 4)
        for ((r, g, b) in cube(4)) {
            for (c in 0 until 3) assertEquals(lut.at(r, g, b, c), again.at(r, g, b, c), 0.5f / 255f)
        }
    }

    @Test
    fun bakedLookMatchesTheLookOnLatticePoints() {
        val look = FilmStock.CINEMA_500T.look
        val lut = FilmLut.fromLook(look)
        val expected = FloatArray(3)
        val out = FloatArray(3)
        for (v in listOf(0, 8, 16, 32)) {
            look.mapRgb(v / 32f, (32 - v) / 32f, 0.5f, expected)
            lut.map(v / 32f, (32 - v) / 32f, 0.5f, out)
            for (c in 0 until 3) assertEquals(expected[c], out[c], 1e-5f)
        }
    }

    @Test
    fun linearMatrixRecoversAnAffineLut() {
        val identity = FilmLut.identity(9).linearMatrix()
        val expected = floatArrayOf(1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)
        for (i in expected.indices) assertEquals(expected[i], identity[i], 1e-4f)
        // out = 0.5 · in + 0.25, through the same mix on every channel.
        val affine = FilmLut.fromLook(FilmLook(lift = floatArrayOf(0.25f, 0.25f, 0.25f), gain = floatArrayOf(0.75f, 0.75f, 0.75f)), 9).linearMatrix()
        assertEquals(0.5f, affine[0], 1e-4f)
        assertEquals(0.25f * 255f, affine[4], 1e-2f)
        assertEquals(0f, affine[1], 1e-4f)
    }

    @Test
    fun rejectsStripsOfTheWrongShape() {
        val failed = runCatching { FilmLut.fromStrip(IntArray(30 * 5), 30, 5) }.isFailure
        assertTrue(failed)
    }

    /** Desktop timing only: the phone's figure will differ, and the app runs bands in parallel. */
    @Test
    fun twelveMegapixelPhotoTiming() {
        val width = 4000
        val height = 3000
        val pixels = IntArray(width * height) { rgb(it and 0xFF, (it shr 8) and 0xFF, (it shr 16) and 0xFF) }
        val lut = asset(FilmStock.WARM_400)
        val start = System.nanoTime()
        FilmProcessor.processRows(pixels, 0, height, width, height, lut, FilmStock.WARM_400.look, 7)
        println("FilmProcessor 12 MP, one thread: ${(System.nanoTime() - start) / 1_000_000} ms")
    }
}
