/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate

import android.graphics.Bitmap
import android.graphics.Color
import android.widget.*
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.lifecycle.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import edu.wisc.cameramate.data.local.PhotoStorage
import edu.wisc.cameramate.data.remote.EnhancementClient
import edu.wisc.cameramate.domain.model.*
import edu.wisc.cameramate.ui.photo.PhotoComparison
import edu.wisc.cameramate.ui.viewmodel.SessionViewModel
import kotlinx.coroutines.runBlocking
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class EnhancementFlowTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private fun main(block: () -> Unit) = instrumentation.runOnMainSync(block)
    private fun source(): File {
        val directory = File(context.cacheDir, "enhancement-test-${System.nanoTime()}").apply { mkdirs() }
        val image = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)
        for (y in 0 until image.height) for (x in 0 until image.width) {
            image.setPixel(x, y, Color.rgb(70 + x / 5, 80 + y / 5, 95 + x / 8))
        }
        return directory.resolve("original.jpg").also { file ->
            file.outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            image.recycle()
        }
    }
    private fun plan() = EnhancementSet(listOf(
        EnhancementVariant("natural", ImageAdjustments(1.1, 1.05, 0.05, 0.05), "Balanced light."),
        EnhancementVariant("vivid", ImageAdjustments(1.3, 1.15, 0.08, 0.15), "Richer colors."),
        EnhancementVariant("cinematic", ImageAdjustments(1.0, 1.3, -0.02, -0.2), "Cool deep tones.")
    ))
    private fun waitUntil(test: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(15)
        while (System.nanoTime() < end) {
            var done = false
            main { done = test() }
            if (done) return
            Thread.sleep(25)
        }
        fail("Timed out waiting for enhancement state")
    }
    @Test fun singleRepairBudgetAndNoRetryOnServiceFailure() {
        for (invalidCount in listOf(1, 2, 99)) {
            val source = source()
            val count = AtomicInteger()
            val client = OkHttpClient.Builder().addInterceptor { chain ->
                val n = count.incrementAndGet()
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(if (invalidCount == 99) 401 else 200).message("test")
                    .body((if (n <= invalidCount) "{}" else plan().toJson().toString()).toResponseBody()).build()
            }.build()
            lateinit var model: SessionViewModel
            try {
                main {
                    model = SessionViewModel(SavedStateHandle()).apply { shotPath = source.parent }
                    model.enhance(EnhancementClient(client, "https://test.invalid/"))
                    model.enhance(EnhancementClient(client, "https://test.invalid/"))
                }
                waitUntil { !model.enhancing }
                assertEquals(if (invalidCount == 99) 1 else 2, count.get())
                assertEquals(invalidCount == 1, model.hasVariants)
                assertTrue(source.exists())
            } finally { client.dispatcher.executorService.shutdown(); source.parentFile?.deleteRecursively() }
        }
    }
    @Test fun cancellationAndPhotoReplacementDiscardLateResponse() {
        for (replace in listOf(false, true)) {
            val source = source()
            val second = source()
            val entered = CountDownLatch(1)
            val release = CountDownLatch(1)
            val count = AtomicInteger()
            val client = OkHttpClient.Builder().addInterceptor { chain ->
                count.incrementAndGet(); entered.countDown(); release.await(10, TimeUnit.SECONDS)
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("test")
                    .body(plan().toJson().toString().toResponseBody()).build()
            }.build()
            lateinit var model: SessionViewModel
            try {
                main { model = SessionViewModel(SavedStateHandle()).apply { shotPath = source.parent }; model.enhance(EnhancementClient(client, "https://test.invalid/")) }
                assertTrue(entered.await(10, TimeUnit.SECONDS))
                main { if (replace) model.shotPath = second.parent else model.cancelEnhancement() }
                release.countDown()
                waitUntil { !model.enhancing }
                assertFalse(model.hasVariants)
                assertEquals(1, count.get())
                assertTrue(source.exists())
            } finally { release.countDown(); client.dispatcher.executorService.shutdown(); source.parentFile?.deleteRecursively(); second.parentFile?.deleteRecursively() }
        }
    }
    @Test fun comparisonShowsAllFourAndRestoresSelectionAfterHoldingOriginal() = runBlocking {
        val source = source()
        val directory = PhotoStorage.prepareVariants(source, plan())
        val state = SavedStateHandle(mapOf("shotPath" to source.parent, "variantsPath" to directory.path, "enhancementStarted" to true))
        lateinit var model: SessionViewModel
        lateinit var host: FrameLayout
        lateinit var comparison: PhotoComparison
        lateinit var registry: LifecycleRegistry
        val owner = object : LifecycleOwner { override val lifecycle: Lifecycle get() = registry }
        fun descendants(view: View): List<View> = listOf(view) + if (view is ViewGroup) (0 until view.childCount).flatMap { descendants(view.getChildAt(it)) } else emptyList()
        try {
            main {
                model = SessionViewModel(state)
                registry = LifecycleRegistry(owner).apply { currentState = Lifecycle.State.STARTED }
                host = FrameLayout(context)
                host.layout(0, 0, 600, 800)
                comparison = PhotoComparison(host, owner.lifecycleScope)
                fun refresh() { comparison.show(model, { refresh() }, { fail("Preview failed") }) }
                refresh()
            }
            waitUntil { host.childCount == 1 }
            main {
                val children = descendants(host)
                val preview = children.filterIsInstance<ImageView>().single { it !is ImageButton }
                val hold = children.filterIsInstance<Button>().single()
                for (style in listOf("original") + EnhancementRules.styles) {
                    val label = if (style == "original") context.getString(R.string.photo_original) else style.replaceFirstChar(Char::uppercase)
                    val tile = children.filterIsInstance<ImageButton>().single { it.contentDescription == label }
                    tile.performClick()
                    assertEquals(style, model.selectedStyle)
                    assertEquals(label, preview.contentDescription)
                    assertTrue(tile.isSelected)
                    assertEquals(1, children.filterIsInstance<ImageButton>().count { it.isSelected })
                }
                val originalLabel = context.getString(R.string.photo_original)
                val selectedLabel = preview.contentDescription
                val selectedBitmap = (preview.drawable as android.graphics.drawable.BitmapDrawable).bitmap
                fun touch(action: Int) {
                    val now = android.os.SystemClock.uptimeMillis()
                    val motion = MotionEvent.obtain(now, now, action, 1f, 1f, 0)
                    try {
                        assertTrue(hold.dispatchTouchEvent(motion))
                    } finally {
                        motion.recycle()
                    }
                }
                for (release in listOf(MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL)) {
                    touch(MotionEvent.ACTION_DOWN)
                    assertEquals(originalLabel, preview.contentDescription)
                    assertNotSame(selectedBitmap, (preview.drawable as android.graphics.drawable.BitmapDrawable).bitmap)
                    assertEquals("cinematic", model.selectedStyle)
                    touch(release)
                    assertEquals(selectedLabel, preview.contentDescription)
                    assertSame(selectedBitmap, (preview.drawable as android.graphics.drawable.BitmapDrawable).bitmap)
                }
                val restored = SessionViewModel(state)
                restored.validateRestoredEnhancement()
                assertTrue(restored.hasVariants)
                assertEquals("cinematic", restored.selectedStyle)
                directory.resolve("natural.jpg").delete()
                restored.validateRestoredEnhancement()
                assertFalse(restored.hasVariants)
                assertEquals(SessionViewModel.EnhancementStatus.ERROR, restored.enhancementState.value)
            }
        } finally {
            main { comparison.clear(); registry.currentState = Lifecycle.State.DESTROYED }
            source.parentFile?.deleteRecursively()
        }
    }
    @Test fun savedStatesAreIndependentAndDuplicateSaveIsIgnored() = runBlocking {
        val source = source()
        val directory = PhotoStorage.prepareVariants(source, plan())
        val state = SavedStateHandle(mapOf("shotPath" to source.parent, "variantsPath" to directory.path, "enhancementStarted" to true))
        lateinit var model: SessionViewModel
        val collection = android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        fun ids(): Set<Long> = context.contentResolver.query(collection, arrayOf("_id"), "${android.provider.MediaStore.Images.Media.DISPLAY_NAME} LIKE ?", arrayOf("CameraMate_%"), null)!!.use { cursor ->
            buildSet { while (cursor.moveToNext()) add(cursor.getLong(0)) }
        }
        val before = ids()
        try {
            main {
                model = SessionViewModel(state)
                model.selectVariant("natural")
                model.saveSelected(context)
                model.saveSelected(context)
            }
            waitUntil { !model.saving }
            assertEquals(SessionViewModel.EnhancementStatus.SAVED, model.enhancementState.value)
            assertEquals(1, (ids() - before).size)
            main {
                assertTrue(model.selectedSaved)
                model.selectVariant("vivid")
                assertFalse(model.selectedSaved)
                model.selectVariant("original")
                assertFalse(model.selectedSaved)
                model.selectVariant("natural")
                assertTrue(SessionViewModel(state).selectedSaved)
            }
            val uri = android.content.ContentUris.withAppendedId(collection, (ids() - before).single())
            assertArrayEquals(directory.resolve("natural-full.jpg").readBytes(), context.contentResolver.openInputStream(uri)!!.use { it.readBytes() })
        } finally {
            (ids() - before).forEach { context.contentResolver.delete(android.content.ContentUris.withAppendedId(collection, it), null, null) }
            source.parentFile?.deleteRecursively()
        }
    }

    @Test fun capturedAndImportedComparisonSurvivesActivityRecreation() {
        val preferences = context.getSharedPreferences("ui.MainActivity", android.content.Context.MODE_PRIVATE)
        val welcome = preferences.getBoolean("welcomeSeen", false)
        preferences.edit().putBoolean("welcomeSeen", true).commit()
        try {
            for (imported in listOf(false, true)) {
                val source = source()
                val calls = AtomicInteger()
                val client = OkHttpClient.Builder().addInterceptor { chain ->
                    calls.incrementAndGet()
                    Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("test")
                        .body(plan().toJson().toString().toResponseBody()).build()
                }.build()
                androidx.test.core.app.ActivityScenario.launch(edu.wisc.cameramate.ui.MainActivity::class.java).use { scenario ->
                    lateinit var model: SessionViewModel
                    scenario.onActivity { activity ->
                        (activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as edu.wisc.cameramate.ui.camera.CameraScreen).closePage()
                        model = ViewModelProvider(activity)[SessionViewModel::class.java]
                        model.shotPath = source.parent
                        model.imported = imported
                        model.liveResult = false
                        model.enhance(EnhancementClient(client, "https://test.invalid/"))
                    }
                    waitUntil { !model.enhancing }
                    assertTrue(model.hasVariants)
                    assertEquals("natural", model.selectedStyle)
                    main { model.selectVariant("vivid") }
                    scenario.recreate()
                    scenario.onActivity { activity ->
                        val restored = ViewModelProvider(activity)[SessionViewModel::class.java]
                        assertTrue(restored.hasVariants)
                        assertEquals("vivid", restored.selectedStyle)
                        assertEquals(1, calls.get())
                    }
                    lateinit var root: View
                    scenario.onActivity { root = it.window.decorView }
                    fun views(view: View): List<View> = listOf(view) + if (view is ViewGroup) (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()
                    try {
                        waitUntil { views(root).filterIsInstance<ImageView>().any { it !is ImageButton && it.contentDescription == "Vivid" && it.drawable != null } }
                    } catch (error: AssertionError) {
                        var description = ""
                        main { description = views(root).joinToString("\n") { "${it.javaClass.simpleName}: ${(it as? TextView)?.text} / ${it.contentDescription} / ${it.visibility}" } }
                        throw AssertionError(description, error)
                    }
                    fun screenshot(suffix: String) {
                        instrumentation.waitForIdleSync()
                        val frames = CountDownLatch(1)
                        main { root.postOnAnimation { root.postOnAnimation { frames.countDown() } } }
                        assertTrue(frames.await(5, TimeUnit.SECONDS))
                        val bitmap = instrumentation.uiAutomation.takeScreenshot()
                        File(context.getExternalFilesDir(null), "enhancement-${if (imported) "imported" else "captured"}-$suffix.png").outputStream().use {
                            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                        }
                        bitmap.recycle()
                    }
                    screenshot("filter-picker")
                    main {
                        views(root).filterIsInstance<Button>().single { it.isShown && it.text == context.getString(android.R.string.cancel) }.performClick()
                        assertEquals(source, model.original)
                        assertFalse(model.enhancementStarted)
                        assertEquals(1, calls.get())
                    }
                }
                client.dispatcher.executorService.shutdown()
                source.parentFile?.deleteRecursively()
            }
        } finally { preferences.edit().putBoolean("welcomeSeen", welcome).commit() }
    }

    @Test fun fullSizeSelectedExportIsDistinctAndOriginalIsUntouched() = runBlocking {
        val source = source()
        val bytes = source.readBytes()
        try {
            val directory = PhotoStorage.prepareVariants(source, plan())
            val outputs = EnhancementRules.styles.map { PhotoStorage.renderSelected(source, directory, it) }
            assertEquals(3, outputs.map { it.readBytes().contentHashCode() }.toSet().size)
            val output = outputs[1]
            val uri = PhotoStorage.save(context, output, true)
            try {
                assertArrayEquals(output.readBytes(), context.contentResolver.openInputStream(uri)!!.use { it.readBytes() })
            } finally { context.contentResolver.delete(uri, null, null) }
            assertArrayEquals(bytes, source.readBytes())
        } finally { source.parentFile?.deleteRecursively() }
    }
}
