/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.image

import android.graphics.Bitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** T-34: bakes a film (LUT colour, then grain and vignette) into a mutable bitmap, in row bands on the default dispatcher. */
object FilmProcessor {
    private const val BAND_ROWS = 64

    /**
     * [bitmap] itself when it can be changed in place, otherwise a mutable copy (and [bitmap] is recycled).
     * BitmapRegionDecoder ignores inMutable, so a captured frame needs this before [apply].
     */
    fun editable(bitmap: Bitmap): Bitmap =
        if (bitmap.isMutable) bitmap else bitmap.copy(Bitmap.Config.ARGB_8888, true).also { bitmap.recycle() }

    suspend fun apply(bitmap: Bitmap, lut: FilmLut, look: FilmLook, seed: Int) = coroutineScope {
        require(bitmap.isMutable) { "The film look needs a mutable bitmap." }
        val width = bitmap.width
        val height = bitmap.height
        (0 until height step BAND_ROWS).map { top ->
            async(Dispatchers.Default) {
                val rows = minOf(BAND_ROWS, height - top)
                val pixels = IntArray(width * rows)
                bitmap.getPixels(pixels, 0, width, 0, top, width, rows)
                processRows(pixels, top, rows, width, height, lut, look, seed)
                bitmap.setPixels(pixels, 0, width, 0, top, width, rows)
            }
        }.awaitAll()
        Unit
    }

    /** Applies the film to [rows] rows of ARGB [pixels] that start at row [top] of a [width]×[height] image. */
    @Suppress("LongParameterList")
    fun processRows(pixels: IntArray, top: Int, rows: Int, width: Int, height: Int, lut: FilmLut, look: FilmLook, seed: Int) {
        val cell = minOf(width, height) / FilmGrain.CELLS_ACROSS
        val rgb = FloatArray(3)
        for (row in 0 until rows) {
            for (x in 0 until width) {
                val index = row * width + x
                pixels[index] = filmPixel(lut, look, pixels[index], x, top + row, width, height, cell, seed, rgb)
            }
        }
    }

    @Suppress("LongParameterList")
    private fun filmPixel(lut: FilmLut, look: FilmLook, argb: Int, x: Int, y: Int, width: Int, height: Int, cell: Float, seed: Int, rgb: FloatArray): Int {
        lut.map8((argb shr 16) and 0xFF, (argb shr 8) and 0xFF, argb and 0xFF, rgb)
        val shade = if (look.vignette > 0f) look.vignetteAt(FilmLook.centreDistance(x + 0.5f, y + 0.5f, width.toFloat(), height.toFloat())) else 1f
        val grain = if (look.grain > 0f) {
            look.grainDelta(FilmGrain.sample(x / cell, y / cell, seed), FilmLook.luma(rgb[0], rgb[1], rgb[2]))
        } else {
            0f
        }
        return (argb and -0x1000000) or
            (FilmLook.toByte(rgb[0] * shade + grain) shl 16) or
            (FilmLook.toByte(rgb[1] * shade + grain) shl 8) or
            FilmLook.toByte(rgb[2] * shade + grain)
    }
}
