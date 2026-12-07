package com.splats.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

class VideoDatasetTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun shortVideosKeepFiveFramesASecond() {
        assertEquals(200_000L, VideoDataset.frameStepUs(10_000_000L))
        assertEquals(200_000L, VideoDataset.frameStepUs(60_000_000L))
        // An unknown length keeps the usual rate.
        assertEquals(200_000L, VideoDataset.frameStepUs(0L))
    }

    @Test
    fun longVideosAreSampledDownToTheFrameLimit() {
        val durationUs = 142_000_000L
        val step = VideoDataset.frameStepUs(durationUs)
        assertTrue(step > 200_000L)
        assertTrue(durationUs / step <= VideoDataset.MAX_FRAMES)
        assertTrue(durationUs / step >= VideoDataset.MAX_FRAMES - 1)
    }

    @Test
    fun aThirtyFrameASecondVideoKeepsEverySixthFrame() {
        val sampler = VideoDataset.FrameSampler(VideoDataset.frameStepUs(60_000_000L))
        val kept = (0 until 60).filter { sampler.keep(it * 1_000_000L / 30) }
        assertEquals(listOf(0, 6, 12, 18, 24, 30, 36, 42, 48, 54), kept)
    }

    @Test
    fun aFrameALittleEarlyStillCountsAsTheNext() {
        val sampler = VideoDataset.FrameSampler(200_000L)
        assertTrue(sampler.keep(0L))
        // Variable frame rate: the next frame lands 10% early and is kept; one in between is not.
        assertFalse(sampler.keep(100_000L))
        assertTrue(sampler.keep(180_000L))
        assertFalse(sampler.keep(359_000L))
        assertTrue(sampler.keep(360_000L))
    }

    @Test
    fun framesAreConvertedToAtMostNineSixtyPixelsWithEvenSides() {
        assertEquals(listOf(960, 540), VideoDataset.savedSize(3840, 2160).toList())
        assertEquals(listOf(960, 540), VideoDataset.savedSize(1920, 1080).toList())
        // Portrait as recorded, and a size that rounds to odd numbers.
        assertEquals(listOf(540, 960), VideoDataset.savedSize(1080, 1920).toList())
        assertEquals(listOf(960, 538), VideoDataset.savedSize(1281, 719).toList())
        // Smaller videos keep their size, made even.
        assertEquals(listOf(640, 480), VideoDataset.savedSize(640, 480).toList())
        assertEquals(listOf(638, 478), VideoDataset.savedSize(639, 479).toList())
    }

    @Test
    fun theDecoderPropertyPicksTheDecoderAndDefaultsToFfmpeg() {
        assertEquals(VideoDataset.Decoder.MEDIACODEC, VideoDataset.Decoder.parse("mediacodec"))
        assertEquals(VideoDataset.Decoder.MEDIACODEC, VideoDataset.Decoder.parse(" MediaCodec\n"))
        assertEquals(VideoDataset.Decoder.SOFTWARE, VideoDataset.Decoder.parse("software"))
        assertEquals(VideoDataset.Decoder.FFMPEG, VideoDataset.Decoder.parse("ffmpeg"))
        assertEquals(VideoDataset.Decoder.FFMPEG, VideoDataset.Decoder.parse(""))
        assertEquals(VideoDataset.Decoder.FFMPEG, VideoDataset.Decoder.parse(null))
        assertEquals(VideoDataset.Decoder.FFMPEG, VideoDataset.Decoder.parse("hardware"))
    }

    @Test
    fun frameNamesSortInVideoOrder() {
        val names = listOf(0, 9, 10, 99, 100, 1234).map(VideoDataset::frameName)
        assertEquals(names, names.sorted())
        assertEquals("frame_00009.jpg", VideoDataset.frameName(9))
    }

    @Test
    fun datasetHoldsTheUndistortedFramesAndTheColmapTextFiles() {
        val workspace = temp.newFolder("colmap")
        val images = File(workspace, "images").apply { mkdirs() }
        File(images, "frame_00002.jpg").writeText("b")
        File(images, "frame_00001.jpg").writeText("a")
        val sparse = File(workspace, "sparse/0").apply { mkdirs() }
        for (name in listOf("cameras.txt", "images.txt", "points3D.txt", "rigs.txt", "frames.txt")) {
            File(sparse, name).writeText(name)
        }
        val zip = File(temp.root, "dataset.zip")

        VideoDataset.writeDataset(workspace, zip)

        ZipFile(zip).use { archive ->
            val names = archive.entries().toList().map { it.name }
            assertEquals(
                listOf(
                    "images/frame_00001.jpg",
                    "images/frame_00002.jpg",
                    "sparse/0/cameras.txt",
                    "sparse/0/images.txt",
                    "sparse/0/points3D.txt",
                ),
                names,
            )
            val cameras = archive.getInputStream(archive.getEntry("sparse/0/cameras.txt")).reader().readText()
            assertEquals("cameras.txt", cameras)
        }
        assertFalse(File(zip.path + ".part").exists())
    }

    @Test(expected = IOException::class)
    fun aWorkspaceWithoutPointsIsRefused() {
        val workspace = temp.newFolder("colmap")
        File(workspace, "images").mkdirs()
        File(workspace, "images/frame_00000.jpg").writeText("a")
        File(workspace, "sparse/0").mkdirs()
        File(workspace, "sparse/0/cameras.txt").writeText("")
        File(workspace, "sparse/0/images.txt").writeText("")
        VideoDataset.writeDataset(workspace, File(temp.root, "dataset.zip"))
    }

    @Test
    fun theVocabularyTreeIsCopiedWhole() {
        val target = File(temp.root, "nested/walkin/tree.bin")
        val bytes = ByteArray(200_000) { (it % 251).toByte() }

        VideoDataset.copyAtomically(bytes.inputStream(), target)

        assertTrue(target.readBytes().contentEquals(bytes))
        assertFalse(File(target.path + ".part").exists())
    }

    @Test(expected = IOException::class)
    fun aWorkspaceWithoutFramesIsRefused() {
        val workspace = temp.newFolder("colmap")
        VideoDataset.writeDataset(workspace, File(temp.root, "dataset.zip"))
    }
}
