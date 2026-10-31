/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate

import edu.wisc.cameramate.core.json.StrictJson
import edu.wisc.cameramate.domain.model.ImageAdjustments
import edu.wisc.cameramate.image.ImagePipeline
import android.graphics.Bitmap
import android.graphics.Color
import android.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ImagePipelineTest {
    private fun fixture(): File {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File.createTempFile("fixture-", ".jpg", context.cacheDir)
        val bitmap = Bitmap.createBitmap(80, 40, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.rgb(120, 60, 40))
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 100, it) }
        bitmap.recycle()
        return file
    }

    @Test
    fun saturationChangesPixelsAndPreservesOriginal() {
        val original = fixture()
        val before = original.readBytes()
        val output = File(original.parentFile, "adjusted-test.jpg")
        try {
            ImagePipeline.adjust(original, output, ImageAdjustments(0.0, 1.0, 0.0, 0.0))
            val bitmap = ImagePipeline.decode(output)
            val pixel = bitmap.getPixel(10, 10)
            assertTrue(abs(Color.red(pixel) - Color.green(pixel)) < 3)
            assertTrue(abs(Color.red(pixel) - Color.blue(pixel)) < 3)
            assertArrayEquals(before, original.readBytes())
            bitmap.recycle()
        } finally {
            original.delete()
            output.delete()
        }
    }

    @Test
    fun warmthRemainsIndependentOfSaturationAndBrightnessWorks() {
        val original = fixture()
        val output = File(original.parentFile, "warm-test.jpg")
        try {
            ImagePipeline.adjust(original, output, ImageAdjustments(0.0, 1.0, 0.1, 1.0))
            val bitmap = ImagePipeline.decode(output)
            val pixel = bitmap.getPixel(10, 10)
            assertTrue(Color.red(pixel) - Color.blue(pixel) > 50)
            assertTrue(Color.green(pixel) > 80)
            bitmap.recycle()
        } finally {
            original.delete()
            output.delete()
        }
    }

    @Test
    fun decoderHonorsExifRotationAndEncodedJpegHasNoLocationMetadata() {
        val original = fixture()
        val encoded = File(original.parentFile, "encoded-test.jpg")
        try {
            ExifInterface(original.absolutePath).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
                setAttribute(ExifInterface.TAG_GPS_LATITUDE, "43/1,0/1,0/1")
                setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N")
                saveAttributes()
            }
            val decoded = ImagePipeline.decode(original)
            assertEquals(40, decoded.width)
            assertEquals(80, decoded.height)
            decoded.recycle()
            encoded.writeBytes(ImagePipeline.encodeJpegForAnalysis(original))
            assertNull(ExifInterface(encoded.absolutePath).getAttribute(ExifInterface.TAG_GPS_LATITUDE))
        } finally {
            original.delete()
            encoded.delete()
        }
    }

    @Test
    fun strictParserRunsOnAndroid() {
        assertThrows(IllegalArgumentException::class.java) { StrictJson.objectFrom("{\"x\":1,\"x\":2}") }
        assertThrows(IllegalArgumentException::class.java) { StrictJson.objectFrom("{\"x\":.5}") }
        assertThrows(IllegalArgumentException::class.java) { StrictJson.objectFrom("{} /* comment */") }
    }
}
