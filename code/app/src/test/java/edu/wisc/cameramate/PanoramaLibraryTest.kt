/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate

import edu.wisc.cameramate.data.local.PanoramaCameraInfo
import edu.wisc.cameramate.data.local.PanoramaLibrary
import edu.wisc.cameramate.data.local.PanoramaStitching
import edu.wisc.cameramate.data.local.PanoramaStorage
import edu.wisc.cameramate.data.local.SphereSetStatus
import edu.wisc.cameramate.data.local.StitchFailure
import edu.wisc.cameramate.domain.logic.SpherePlanner
import edu.wisc.cameramate.domain.model.FieldOfView
import edu.wisc.cameramate.domain.model.ShotPose
import edu.wisc.cameramate.domain.model.SphereShot
import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The 360° album reads where each set stands from its folder alone (AC-15, AC-16). */
class PanoramaLibraryTest {
    private val root: File = Files.createTempDirectory("album").toFile()
    private val fov = FieldOfView(50.0, 64.0)
    private val targets = SpherePlanner.plan(fov)

    @After
    fun cleanUp() {
        root.deleteRecursively()
    }

    private fun set(name: String, taken: Int): File {
        val dir = File(root, name).apply { mkdirs() }
        val shots = targets.take(taken).map { target ->
            File(dir, PanoramaStorage.shotFileName(target)).writeBytes(ByteArray(10))
            SphereShot(target, PanoramaStorage.shotFileName(target), ShotPose(0.0, 0.0, 0.0, List(9) { 0f }), 0)
        }
        val info = PanoramaCameraInfo(fov, true, 1.0, false, false, 0.0)
        File(dir, PanoramaStorage.MANIFEST).writeText(PanoramaStorage.manifest(info, targets, shots).toString())
        return dir
    }

    @Test
    fun aPhotoWinsThenAnInterruptedSetThenAFailure() {
        assertEquals(SphereSetStatus.DONE, PanoramaLibrary.status(complete = true, hasPhoto = true, failed = true))
        assertEquals(SphereSetStatus.INTERRUPTED, PanoramaLibrary.status(complete = false, hasPhoto = false, failed = true))
        assertEquals(SphereSetStatus.FAILED, PanoramaLibrary.status(complete = true, hasPhoto = false, failed = true))
        assertEquals(SphereSetStatus.READY, PanoramaLibrary.status(complete = true, hasPhoto = false, failed = false))
    }

    @Test
    fun anInterruptedSetKeepsItsShotCount() {
        val set = PanoramaLibrary.read(set("20261204-101500", 5))!!
        assertEquals(SphereSetStatus.INTERRUPTED, set.status)
        assertEquals(5, set.taken)
        assertEquals(targets.size, set.total)
        assertTrue(set.hasShots)
    }

    @Test
    fun aCompleteSetIsReadyThenFailedThenDone() {
        val dir = set("20261204-101600", targets.size)
        assertEquals(SphereSetStatus.READY, PanoramaLibrary.read(dir)!!.status)
        PanoramaLibrary.markFailed(dir, StitchFailure.MEMORY)
        val failed = PanoramaLibrary.read(dir)!!
        assertEquals(SphereSetStatus.FAILED, failed.status)
        assertEquals(StitchFailure.MEMORY, failed.failure)
        PanoramaLibrary.clearFailed(dir)
        File(dir, PanoramaStitching.OUTPUT).writeBytes(ByteArray(10))
        PanoramaLibrary.markSaved(dir, "content://photo")
        val done = PanoramaLibrary.read(dir)!!
        assertEquals(SphereSetStatus.DONE, done.status)
        assertTrue(done.savedToPhotos)
        assertNull(done.failure)
    }

    @Test
    fun aFolderWithoutAManifestIsNotASet() {
        val dir = File(root, "20261204-101700").apply { mkdirs() }
        File(dir, "shot_00.jpg").writeBytes(ByteArray(10))
        assertNull(PanoramaLibrary.read(dir))
        assertFalse(PanoramaLibrary.isShot("panorama.jpg"))
        assertTrue(PanoramaLibrary.isShot("shot_12.jpg"))
    }
}
