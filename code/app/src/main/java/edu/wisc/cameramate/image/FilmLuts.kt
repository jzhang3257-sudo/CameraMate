/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.image

import android.content.Context
import android.graphics.Bitmap
import java.util.concurrent.ConcurrentHashMap

/** T-34: loads each roll's LUT once, from its asset strip or from its hand-tuned look. */
object FilmLuts {
    private val cache = ConcurrentHashMap<FilmStock, FilmLut>()

    fun get(context: Context, film: FilmStock): FilmLut = cache.getOrPut(film) {
        val asset = film.asset ?: return@getOrPut FilmLut.fromLook(film.look)
        FilmLut.fromPng(context.assets.open(asset).use { it.readBytes() })
    }

    /** The strip as a bitmap for the preview shader. */
    fun bitmap(lut: FilmLut): Bitmap = Bitmap.createBitmap(lut.toStrip(), lut.size * lut.size, lut.size, Bitmap.Config.ARGB_8888)
}
