/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate

import edu.wisc.cameramate.domain.logic.CaptureMode
import edu.wisc.cameramate.domain.logic.RecordingFormat
import edu.wisc.cameramate.domain.logic.TurnRateCheck
import edu.wisc.cameramate.domain.logic.VideoFocal
import edu.wisc.cameramate.domain.logic.VideoSize
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoRecordingTest {
    // ---- Mode and format choice

    @Test fun photoModeRecordsNothing() {
        assertNull(RecordingFormat.forMode(CaptureMode.PHOTO))
    }

    @Test fun videoModeKeepsTheUsersCameraAndSavesWithSoundToTheGallery() {
        val format = checkNotNull(RecordingFormat.forMode(CaptureMode.VIDEO))
        assertTrue(format.toGallery)
        assertTrue(format.audio)
        assertTrue(format.keepPhotoCapture)
        assertFalse(format.backMainOnly)
        assertNull(format.fixedZoom)
        assertNull(format.maxDurationMillis)
        assertEquals(VideoSize.FHD, format.size)
        // The film roll chosen on the camera is recorded, as it is baked into photos.
        assertTrue(format.filmAllowed)
    }

    @Test fun scanModeFixesTheFormatForWalkIn() {
        val format = checkNotNull(RecordingFormat.forMode(CaptureMode.SCAN))
        assertEquals(VideoSize.FHD, format.size)
        assertEquals(30, format.frameRate)
        assertFalse(format.audio)
        assertFalse(format.keepPhotoCapture)
        assertEquals(false, format.stabilization)
        assertTrue(format.backMainOnly)
        assertEquals(1.0, format.fixedZoom!!, 0.0)
        assertFalse(format.filmAllowed)
        assertFalse(format.toGallery)
        assertEquals(120_000L, format.maxDurationMillis)
    }

    @Test fun scanModeAlwaysOpensTheBackCamera() {
        val back = 1
        val front = 0
        assertEquals(back, RecordingFormat.lensFacing(CaptureMode.SCAN, front, back))
        assertEquals(front, RecordingFormat.lensFacing(CaptureMode.VIDEO, front, back))
        assertEquals(front, RecordingFormat.lensFacing(CaptureMode.PHOTO, front, back))
    }

    @Test fun galleryNameFollowsTheLocalTime() {
        val utc = TimeZone.getTimeZone("UTC")
        // 2026-12-07 15:30:12 UTC
        assertEquals("CameraMate_20261207_153012.mp4", RecordingFormat.galleryName(1_796_657_412_000L, utc))
        assertEquals("CameraMate_20261207_093012.mp4", RecordingFormat.galleryName(1_796_657_412_000L, TimeZone.getTimeZone("GMT-06:00")))
    }

    @Test fun timerShowsMinutesAndSeconds() {
        assertEquals("0:00", RecordingFormat.clock(0))
        assertEquals("0:07", RecordingFormat.clock(7_900))
        assertEquals("1:59", RecordingFormat.clock(119_999))
        assertEquals("2:00", RecordingFormat.clock(RecordingFormat.SCAN_MAX_MILLIS))
        assertEquals("12:03", RecordingFormat.clock(723_000))
        assertEquals("0:00", RecordingFormat.clock(-5))
    }

    // ---- Turn rate

    private fun radians(degreesPerSecond: Double) = Math.toRadians(degreesPerSecond).toFloat()

    /** Feeds [seconds] of a steady turn at 50 readings a second, from [start]; returns the last answer. */
    private fun TurnRateCheck.turn(degreesPerSecond: Double, seconds: Double, start: Long = 0L): Pair<Boolean, Long> {
        var warned = false
        var time = start
        repeat((seconds * 50).toInt()) {
            time += 20_000_000L
            warned = update(radians(degreesPerSecond), 0f, time)
        }
        return warned to time
    }

    @Test fun walkingTurnsDoNotWarn() {
        val check = TurnRateCheck()
        assertFalse(check.turn(30.0, 3.0).first)
        assertEquals(30.0, check.degreesPerSecond, 0.5)
    }

    @Test fun turningOnTheSpotWarnsWithinAFractionOfASecond() {
        val check = TurnRateCheck()
        var time = 0L
        var firstWarning: Long? = null
        repeat(50) {
            time += 20_000_000L
            if (check.update(radians(120.0), 0f, time) && firstWarning == null) firstWarning = time
        }
        assertNotNull(firstWarning)
        assertTrue("warned after ${firstWarning!! / 1e6} ms", firstWarning!! <= 300_000_000L)
    }

    @Test fun aJoltOfTheHandDoesNotWarn() {
        val check = TurnRateCheck()
        val (_, time) = check.turn(10.0, 1.0)
        // One reading at 200 degrees a second among slow ones.
        assertFalse(check.update(radians(200.0), 0f, time + 20_000_000L))
        assertFalse(check.turn(10.0, 1.0, time + 20_000_000L).first)
    }

    @Test fun tiltingCountsLikeTurning() {
        val check = TurnRateCheck()
        // 45 degrees a second about each of x and y is 64 degrees a second across.
        var time = 0L
        var warned = false
        repeat(50) {
            time += 20_000_000L
            warned = check.update(radians(45.0), radians(45.0), time)
        }
        assertTrue(warned)
    }

    @Test fun warningStaysForASecondThenClears() {
        val check = TurnRateCheck()
        val (warned, time) = check.turn(120.0, 0.5)
        assertTrue(warned)
        // The phone stops: the smoothed rate falls under the limit within a few readings, and the warning holds.
        var now = time
        var cleared: Long? = null
        repeat(100) {
            now += 20_000_000L
            if (!check.update(0f, 0f, now) && cleared == null) cleared = now
        }
        val after = (cleared!! - time) / 1e9
        assertTrue("cleared after $after s", after in 1.0..1.4)
    }

    @Test fun aPauseStartsTheSmoothingAgain() {
        val check = TurnRateCheck()
        check.turn(120.0, 0.5)
        check.reset()
        assertFalse(check.warning(600_000_000L))
        assertFalse(check.update(0f, 0f, 2_000_000_000L))
        assertEquals(0.0, check.degreesPerSecond, 1e-9)
    }

    // ---- Focal length

    // A 4:3 sensor of 4096 x 3072 pixels, 2.4 um each (9.8304 mm across), behind a 6 mm lens: 2500 px.
    private val active = VideoFocal.Area(4096, 3072)

    @Test fun sixteenByNineVideoUsesTheFullSensorWidth() {
        val focal = VideoFocal.fromLens(6.0, 9.8304, 4096, active, 1920, 1080)!!
        assertEquals(2500.0 * 1920 / 4096, focal, 1e-6)
        assertEquals(585.9375, VideoFocal.atLongSide(focal, 1920, 1080), 1e-6)
    }

    @Test fun portraitSizesGiveTheSameFocalLength() {
        assertEquals(
            VideoFocal.fromLens(6.0, 9.8304, 4096, active, 1920, 1080)!!,
            VideoFocal.fromLens(6.0, 9.8304, 4096, active, 1080, 1920)!!,
            1e-9
        )
    }

    @Test fun aNarrowerVideoIsCutFromTheSensorHeight() {
        // A square video is cut 3072 x 3072 from the middle of the sensor.
        assertEquals(2500.0 * 1080 / 3072, VideoFocal.fromLens(6.0, 9.8304, 4096, active, 1080, 1080)!!, 1e-6)
    }

    @Test fun activeArraySmallerThanThePixelArrayKeepsThePixelPitch() {
        // The active area leaves a border of the 4096-pixel array unused; a pixel stays 2.4 um.
        val inner = VideoFocal.Area(4000, 3000)
        assertEquals(2500.0 * 1920 / 4000, VideoFocal.fromLens(6.0, 9.8304, 4096, inner, 1920, 1080)!!, 1e-6)
    }

    @Test fun aBinnedActiveArrayCountsBinnedPixels() {
        // The P60's main camera: 6.35 mm lens, 9.75 mm sensor, 8000-pixel array, 4000-pixel active array.
        val focal = VideoFocal.fromLens(6.35, 9.74848, 8000, VideoFocal.Area(4000, 3000), 1920, 1080)!!
        assertEquals(6.35 * 4000 / 9.74848 * 1920 / 4000, focal, 1e-6)
        // It agrees with the camera's own calibration, fx = 2605.5 in active pixels.
        assertEquals(VideoFocal.fromCalibration(2605.5344, VideoFocal.Area(4000, 3000), 1920, 1080)!!, focal, 1.0)
    }

    @Test fun calibrationGivesTheFocalLengthInVideoPixels() {
        assertEquals(1171.875, VideoFocal.fromCalibration(2500.0, active, 1920, 1080)!!, 1e-6)
    }

    @Test fun missingFactsGiveNoFocalLength() {
        assertNull(VideoFocal.fromLens(0.0, 9.8, 4096, active, 1920, 1080))
        assertNull(VideoFocal.fromLens(6.0, 0.0, 4096, active, 1920, 1080))
        assertNull(VideoFocal.fromLens(6.0, 9.8, 4096, VideoFocal.Area(0, 0), 1920, 1080))
        assertNull(VideoFocal.fromCalibration(2500.0, active, 0, 1080))
        assertNull(VideoFocal.fromCalibration(-1.0, active, 1920, 1080))
    }

    @Test fun walkInsFocalLengthGivesThePortraitFieldOfViewInTheThreshold() {
        // 806 px at 960 x 540, as COLMAP finds for the P60's main camera: 37 degrees across a portrait frame.
        assertEquals(37.0, VideoFocal.fieldOfView(806.0, 540), 0.1)
    }
}
