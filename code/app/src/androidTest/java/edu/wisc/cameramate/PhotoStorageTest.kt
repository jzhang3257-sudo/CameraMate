/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate

import edu.wisc.cameramate.data.local.PhotoStorage
import edu.wisc.cameramate.domain.model.CameraAdjustments
import edu.wisc.cameramate.ui.viewmodel.SessionViewModel
import android.graphics.Bitmap
import android.graphics.Color
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PhotoStorageTest {
    @Test
    fun originalExportKeepsExactBytesAndFormat() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = File.createTempFile("export-test-", ".jpg", context.cacheDir)
        val bitmap = Bitmap.createBitmap(30, 20, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.rgb(90, 130, 160))
        source.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        val expected = source.readBytes()
        val uri = PhotoStorage.save(context, source, false)
        try {
            val actual = checkNotNull(context.contentResolver.openInputStream(uri)).use { it.readBytes() }
            assertArrayEquals(expected, actual)
            assertEquals("image/png", context.contentResolver.getType(uri))
        } finally {
            context.contentResolver.delete(uri, null, null)
            source.delete()
        }
    }

    @Test
    fun recentPhotoRestoresSelectionWithoutRevertingLiveCameraSettings() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "recent-photo-test").apply { mkdirs() }
        val original = directory.resolve("original.jpg").apply { writeBytes(byteArrayOf(1)) }
        try {
            val state = SavedStateHandle()
            val model = SessionViewModel(state)
            model.shotPath = directory.absolutePath
            model.imported = true
            model.suggestion = "Keep the warmer colors."
            model.savedOriginal = true
            model.rememberPhoto()
            model.shotPath = null
            model.desiredCamera = CameraAdjustments(2.0, -1.0, null)
            val restored = SessionViewModel(state)
            assertTrue(restored.hasRecentPhoto)
            restored.restorePhoto()
            assertEquals(original, restored.original)
            assertTrue(restored.imported)
            assertTrue(restored.savedOriginal)
            assertEquals("Keep the warmer colors.", restored.suggestion)
            assertEquals(2.0, restored.desiredCamera.zoomRatio, 0.0)
        } finally {
            original.delete()
            directory.delete()
        }
    }

    @Test
    fun cameraAndSaveChoicesSurviveStateRecreation() {
        val state = SavedStateHandle()
        val first = SessionViewModel(state)
        first.desiredCamera = CameraAdjustments(1.5, -1.0, null)
        first.savedOriginal = true
        first.savedEnhanced = true
        first.showAdjusted = false
        val restored = SessionViewModel(state)
        assertEquals(CameraAdjustments(1.5, -1.0, null), restored.desiredCamera)
        assertTrue(restored.savedOriginal)
        assertTrue(restored.savedEnhanced)
        assertFalse(restored.showAdjusted)
    }
}
