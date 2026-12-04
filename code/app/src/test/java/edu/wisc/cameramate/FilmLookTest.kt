/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate

import edu.wisc.cameramate.image.FilmGrain
import edu.wisc.cameramate.image.FilmLook
import edu.wisc.cameramate.image.FilmStock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FilmLookTest {
    private fun red(argb: Int) = (argb shr 16) and 0xFF
    private fun green(argb: Int) = (argb shr 8) and 0xFF
    private fun blue(argb: Int) = argb and 0xFF
    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    @Test
    fun neutralLookIsTheIdentity() {
        val look = FilmLook()
        for (color in listOf(rgb(0, 0, 0), rgb(255, 255, 255), rgb(12, 130, 250), rgb(200, 90, 40))) {
            assertEquals(color, look.mapColor(color))
        }
    }

    @Test
    fun alphaIsKept() {
        val color = (0x80 shl 24) or 0x336699
        assertEquals(0x80, FilmStock.WARM_400.look.mapColor(color) ushr 24)
    }

    @Test
    fun everyCurveIsMonotonicAndStaysInRange() {
        val curves = FilmStock.entries.flatMap { film -> film.look.curves.mapIndexed { channel, curve -> "${film.id} channel $channel" to curve } }
        for ((name, curve) in curves) {
            assertEquals(FilmLook.LUT_SIZE, curve.size)
            assertTrue("$name out of range", curve.all { it in 0f..1f })
            assertTrue("$name falls", (1 until curve.size).all { curve[it] >= curve[it - 1] })
        }
    }

    @Test
    fun curvesStartAtLiftAndEndAtGain() {
        val look = FilmLook(lift = floatArrayOf(0.1f, 0.2f, 0.3f), gain = floatArrayOf(0.9f, 0.8f, 0.7f), contrast = 0.4f)
        assertEquals(0.1f, look.curve(0, 0f), 1e-6f)
        assertEquals(0.2f, look.curve(1, 0f), 1e-6f)
        assertEquals(0.7f, look.curve(2, 1f), 1e-6f)
        assertEquals(look.curve(0, 1f), look.curve(0, 2f), 1e-6f)
    }

    @Test
    fun contrastKeepsMidGreyAndSpreadsQuarterTones() {
        val look = FilmLook(contrast = 0.5f)
        assertEquals(0.5f, look.curve(1, 0.5f), 1e-6f)
        assertTrue(look.curve(1, 0.25f) < 0.25f)
        assertTrue(look.curve(1, 0.75f) > 0.75f)
        val flat = FilmLook(contrast = -0.3f)
        assertTrue(flat.curve(1, 0.25f) > 0.25f)
    }

    @Test
    fun cinemaLookHasTealShadowsAndWarmHighlights() {
        val look = FilmStock.CINEMA_500T.look
        val shadow = look.mapColor(rgb(30, 30, 30))
        assertTrue(blue(shadow) > red(shadow))
        val highlight = look.mapColor(rgb(220, 220, 220))
        assertTrue(red(highlight) > blue(highlight))
    }

    @Test
    fun monoAndSaturationMixesFollowLuma() {
        val mono = FilmLook(saturation = 0f, mix = floatArrayOf(1.2f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0.7f))
        val out = mono.mapColor(rgb(200, 40, 40))
        assertEquals(red(out), green(out))
        assertEquals(green(out), blue(out))
        assertTrue(red(out) > red(mono.mapColor(rgb(40, 40, 200))))
        val vivid = FilmLook(saturation = 1.35f).mapColor(rgb(180, 120, 90))
        assertTrue(red(vivid) - blue(vivid) > 180 - 90)
    }

    @Test
    fun lookupInterpolatesBetweenEntries() {
        val curve = FloatArray(FilmLook.LUT_SIZE) { if (it < 128) 0f else 1f }
        assertEquals(0.5f, FilmLook.lookup(curve, 127.5f / 255f), 1e-4f)
        assertEquals(0f, FilmLook.lookup(curve, -1f), 0f)
        assertEquals(1f, FilmLook.lookup(curve, 2f), 0f)
    }

    @Test
    fun vignetteDarkensOnlyTowardsTheCorners() {
        val look = FilmLook(vignette = 0.4f)
        assertEquals(1f, look.vignetteAt(0f), 0f)
        assertEquals(1f, look.vignetteAt(0.4f), 0f)
        assertEquals(0.6f, look.vignetteAt(1f), 1e-6f)
        assertTrue(look.vignetteAt(0.7f) in 0.6f..1f)
        assertEquals(0f, FilmLook.centreDistance(50f, 25f, 100f, 50f), 1e-6f)
        assertEquals(1f, FilmLook.centreDistance(0f, 0f, 100f, 50f), 1e-6f)
        // Rotating the frame keeps the vignette symmetric, so EXIF rotation does not move it.
        assertEquals(FilmLook.centreDistance(10f, 5f, 100f, 50f), FilmLook.centreDistance(5f, 90f, 50f, 100f), 1e-6f)
    }

    @Test
    fun grainIsStrongestInTheMidtonesAndOffWithoutGrain() {
        val look = FilmLook(grain = 0.5f)
        assertTrue(look.grainDelta(1f, 0.5f) > look.grainDelta(1f, 0.05f))
        assertEquals(0f, FilmLook().grainDelta(1f, 0.5f), 0f)
        assertEquals(-look.grainDelta(1f, 0.3f), look.grainDelta(-1f, 0.3f), 1e-6f)
    }

    @Test
    fun grainNoiseIsDeterministicBoundedAndContinuous() {
        var sum = 0.0
        for (y in 0 until 64) for (x in 0 until 64) {
            val value = FilmGrain.lattice(x, y, 7)
            assertTrue(value in -1f..1f)
            assertEquals(value, FilmGrain.lattice(x, y, 7), 0f)
            sum += value
        }
        assertTrue("Grain should average near zero", kotlin.math.abs(sum / 4096) < 0.1)
        assertEquals(FilmGrain.lattice(3, 4, 7), FilmGrain.sample(3f, 4f, 7), 1e-6f)
        val near = FilmGrain.sample(3.001f, 4f, 7)
        assertTrue(kotlin.math.abs(near - FilmGrain.sample(3f, 4f, 7)) < 0.01f)
    }

    @Test
    fun filmsAreFoundById() {
        for (film in FilmStock.entries) assertEquals(film, FilmStock.fromId(film.id))
        assertNull(FilmStock.fromId(null))
        assertNull(FilmStock.fromId("unknown"))
        assertEquals(FilmStock.entries.size, FilmStock.entries.map { it.id }.toSet().size)
    }
}
