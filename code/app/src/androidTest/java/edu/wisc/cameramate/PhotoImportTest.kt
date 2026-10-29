/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate

import edu.wisc.cameramate.data.local.PhotoImport
import edu.wisc.cameramate.domain.model.ImageAdjustments
import edu.wisc.cameramate.image.ImagePipeline
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PhotoImportTest {
    @Test
    fun importsPngWithoutChangingSourceAndAppliesColorEdits() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = File.createTempFile("import-", ".png", context.cacheDir)
        val bitmap = Bitmap.createBitmap(40, 30, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.rgb(140, 80, 60))
        source.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        val before = source.readBytes()
        val copied = PhotoImport.copy(context, Uri.fromFile(source), context.cacheDir)
        try {
            assertArrayEquals(before, copied.readBytes())
            val output = File(copied.parentFile, "edited.jpg")
            ImagePipeline.adjust(copied, output, ImageAdjustments(0.0, 1.0, 0.0, 0.0))
            val edited = ImagePipeline.decode(output)
            val pixel = edited.getPixel(10, 10)
            assertTrue(kotlin.math.abs(Color.red(pixel) - Color.blue(pixel)) < 3)
            edited.recycle()
            assertArrayEquals(before, source.readBytes())
        } finally {
            source.delete()
            copied.parentFile?.deleteRecursively()
        }
    }

    @Test
    fun invalidImageIsRejectedWithoutLeavingImportedFiles() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = File.createTempFile("invalid-", ".jpg", context.cacheDir).apply { writeText("not an image") }
        val root = File(context.cacheDir, "invalid-import-test").apply { mkdirs() }
        try {
            val result = runCatching { PhotoImport.copy(context, Uri.fromFile(source), root) }
            assertTrue(result.isFailure)
            assertTrue(root.resolve("shots").listFiles().orEmpty().isEmpty())
            assertEquals("not an image", source.readText())
        } finally {
            source.delete()
            root.deleteRecursively()
        }
    }
}
