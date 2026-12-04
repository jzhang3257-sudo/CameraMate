/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate

import edu.wisc.cameramate.data.ml.GemmaModelStore
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** T-33: the model is used only after a complete download whose SHA-256 matches; downloads resume. */
class GemmaModelStoreTest {
    private val server = MockWebServer()
    private lateinit var dir: File
    private val data = ByteArray(100_000) { (it % 251).toByte() }

    private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun store(sha: String = sha256(data)) = GemmaModelStore(
        dir,
        GemmaModelStore.Spec("model.litertlm", server.url("/model").toString(), data.size.toLong(), sha)
    )

    @Before
    fun setUp() {
        server.start()
        dir = Files.createTempDirectory("models").toFile()
    }

    @After
    fun tearDown() {
        server.shutdown()
        dir.deleteRecursively()
    }

    @Test
    fun completeDownloadWithMatchingHashIsReady() = runTest {
        server.enqueue(MockResponse().setBody(Buffer().write(data)))
        val store = store()
        assertFalse(store.isReady())
        store.download {}
        assertTrue(store.isReady())
        assertArrayEquals(data, store.modelFile.readBytes())
    }

    @Test
    fun interruptedDownloadContinuesWithARangeRequest() = runTest {
        File(dir, "model.litertlm.part").writeBytes(data.copyOfRange(0, 40_000))
        server.enqueue(MockResponse().setResponseCode(206).setBody(Buffer().write(data.copyOfRange(40_000, data.size))))
        val store = store()
        assertEquals(40_000L, store.downloadedBytes())
        store.download {}
        assertEquals("bytes=40000-", server.takeRequest().getHeader("Range"))
        assertTrue(store.isReady())
        assertArrayEquals(data, store.modelFile.readBytes())
    }

    @Test
    fun wrongHashDeletesTheFileAndNeverMarksItReady() = runTest {
        server.enqueue(MockResponse().setBody(Buffer().write(data)))
        val store = store(sha = "0".repeat(64))
        try {
            store.download {}
            fail("A file with the wrong checksum must be rejected.")
        } catch (_: IOException) {
        }
        assertFalse(store.isReady())
        assertFalse(store.modelFile.exists())
        assertEquals(0L, store.downloadedBytes())
    }

    @Test
    fun serverErrorKeepsThePartialDownload() = runTest {
        File(dir, "model.litertlm.part").writeBytes(data.copyOfRange(0, 10_000))
        server.enqueue(MockResponse().setResponseCode(503))
        try {
            store().download {}
            fail("A server error must be reported.")
        } catch (_: IOException) {
        }
        assertEquals(10_000L, store().downloadedBytes())
    }
}
