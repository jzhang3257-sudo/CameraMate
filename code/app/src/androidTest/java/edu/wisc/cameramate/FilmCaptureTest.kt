/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate

import android.graphics.Bitmap
import android.graphics.BitmapRegionDecoder
import android.graphics.Color
import android.graphics.Rect
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import edu.wisc.cameramate.image.FilmLuts
import edu.wisc.cameramate.image.FilmProcessor
import edu.wisc.cameramate.image.FilmStock
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** T-34: a shot is cropped with BitmapRegionDecoder, whose bitmap cannot be changed, and must still take the film. */
@RunWith(AndroidJUnit4::class)
class FilmCaptureTest {
    @Test
    fun aDecodedShotTakesTheFilmLook() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(120, 110, 100)) }
        val jpeg = ByteArrayOutputStream().also { source.compress(Bitmap.CompressFormat.JPEG, 100, it) }.toByteArray()
        source.recycle()
        val decoder = BitmapRegionDecoder.newInstance(jpeg, 0, jpeg.size, false)!!
        val decoded = try { decoder.decodeRegion(Rect(10, 10, 110, 70), null) } finally { decoder.recycle() }
        assertFalse(decoded.isMutable)
        val before = decoded.getPixel(50, 30)

        val bitmap = FilmProcessor.editable(decoded)
        assertTrue(bitmap.isMutable)
        val film = FilmStock.WARM_400
        FilmProcessor.apply(bitmap, FilmLuts.get(context, film), film.look, seed = 1)
        assertNotEquals(before, bitmap.getPixel(50, 30))
        bitmap.recycle()
    }
}
