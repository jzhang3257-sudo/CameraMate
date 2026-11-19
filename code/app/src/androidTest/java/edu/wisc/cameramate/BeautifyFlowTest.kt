/* Generated with the assistance of DeepSeek */
package edu.wisc.cameramate

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import edu.wisc.cameramate.data.local.PhotoStorage
import edu.wisc.cameramate.data.ml.FaceDetectors
import edu.wisc.cameramate.domain.model.BeautifyPlan
import edu.wisc.cameramate.image.GpupixelBeautifier
import edu.wisc.cameramate.ui.viewmodel.SessionViewModel
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BeautifyFlowTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext

    private fun main(block: () -> Unit) = instrumentation.runOnMainSync(block)

    private fun source(): File {
        val directory = File(context.cacheDir, "beautify-test-${System.nanoTime()}").apply { mkdirs() }
        val image = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        canvas.drawColor(Color.rgb(72, 84, 96))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(201, 151, 121) }
        canvas.drawOval(RectF(118f, 56f, 282f, 264f), paint)
        return directory.resolve("original.jpg").also { file ->
            file.outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            image.recycle()
        }
    }

    @Test(timeout = 90_000)
    fun previewAndFullSaveKeepTheOriginal() = runBlocking {
        val source = source()
        val before = source.readBytes()
        val detector = FaceDetectors.get(context)
        GpupixelBeautifier.initialize(context)
        try {
            val directory = PhotoStorage.prepareBeautify(source, 0.55f, detector)
            try {
                assertTrue(File(directory, "original.jpg").isFile)
                assertTrue(File(directory, "beautified.jpg").isFile)
                val plan = BeautifyPlan.parse(File(directory, "beautify.json").readText())
                assertTrue(plan.strength in 0.3..0.8)
                assertTrue(plan.originalPreserved)
                assertArrayEquals(before, source.readBytes())

                val full = PhotoStorage.renderBeautifyFull(source, directory, detector)
                assertTrue(full.length() > 0)
                assertArrayEquals(before, source.readBytes())
                val uri = PhotoStorage.save(context, full, "beautified")
                try {
                    val name = context.contentResolver.query(
                        uri,
                        arrayOf(android.provider.MediaStore.Images.Media.DISPLAY_NAME),
                        null,
                        null,
                        null
                    )!!.use { cursor ->
                        cursor.moveToFirst()
                        cursor.getString(0)
                    }
                    assertTrue(name.endsWith("_beautified.jpg"))
                    assertArrayEquals(full.readBytes(), context.contentResolver.openInputStream(uri)!!.use { it.readBytes() })
                } finally {
                    context.contentResolver.delete(uri, null, null)
                }
            } finally {
                directory.parentFile?.deleteRecursively()
            }
        } finally {
            source.parentFile?.deleteRecursively()
        }
    }

    @Test(timeout = 90_000)
    fun restoredPreviewIsReadyAndClearKeepsTheOriginal() = runBlocking {
        val source = source()
        val detector = FaceDetectors.get(context)
        GpupixelBeautifier.initialize(context)
        try {
            val directory = PhotoStorage.prepareBeautify(source, 0.55f, detector)
            try {
                val state = SavedStateHandle(
                    mapOf(
                        "shotPath" to source.parent,
                        "beautifyPath" to directory.path,
                        "beautifyStarted" to true,
                        "beautifyStrength" to 0.55f
                    )
                )
                main {
                    val model = SessionViewModel(state)
                    model.validateRestoredBeautify()
                    assertTrue(model.hasBeautify)
                    assertEquals(SessionViewModel.BeautifyStatus.READY, model.beautifyState.value)
                    model.clearBeautify()
                    assertFalse(model.hasBeautify)
                    assertFalse(model.beautifyStarted)
                    assertEquals(SessionViewModel.BeautifyStatus.IDLE, model.beautifyState.value)
                    assertTrue(model.original?.isFile == true)
                }
            } finally {
                directory.parentFile?.deleteRecursively()
            }
        } finally {
            source.parentFile?.deleteRecursively()
        }
    }
}
