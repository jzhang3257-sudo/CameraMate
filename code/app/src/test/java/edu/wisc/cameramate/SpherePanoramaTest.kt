/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate

import edu.wisc.cameramate.data.local.PanoramaCameraInfo
import edu.wisc.cameramate.data.local.PanoramaStorage
import edu.wisc.cameramate.domain.logic.AimState
import edu.wisc.cameramate.domain.logic.CaptureGate
import edu.wisc.cameramate.domain.logic.LensGeometry
import edu.wisc.cameramate.domain.logic.PhoneOrientation
import edu.wisc.cameramate.domain.logic.SpherePlanner
import edu.wisc.cameramate.domain.logic.nearestPending
import edu.wisc.cameramate.domain.model.FieldOfView
import edu.wisc.cameramate.domain.model.ShotPose
import edu.wisc.cameramate.domain.model.SphereShot
import edu.wisc.cameramate.domain.model.SphereTarget
import edu.wisc.cameramate.domain.model.Vec3
import kotlin.math.abs
import kotlin.math.tan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpherePanoramaTest {
    /** Rotation matrix of an upright phone whose back camera looks at [yawDeg]/[pitchDeg]. */
    private fun pose(yawDeg: Double, pitchDeg: Double): FloatArray {
        val f = PhoneOrientation.direction(yawDeg, pitchDeg)
        val yaw = Math.toRadians(yawDeg)
        val right = Vec3(kotlin.math.cos(yaw), -kotlin.math.sin(yaw), 0.0)
        val up = right cross f
        // Columns are the device axes in world coordinates: x = right, y = up, z = out of the screen (-forward).
        return floatArrayOf(
            right.x.toFloat(), up.x.toFloat(), (-f.x).toFloat(),
            right.y.toFloat(), up.y.toFloat(), (-f.y).toFloat(),
            right.z.toFloat(), up.z.toFloat(), (-f.z).toFloat()
        )
    }

    /**
     * True when every direction on a 3° grid up to [maxPitch] above and below the horizon falls inside at least one
     * planned frame shrunk to [shrink] of its FOV.
     */
    private fun coversSphere(fov: FieldOfView, shrink: Double, maxPitch: Int = 90): Boolean {
        val frames = SpherePlanner.plan(fov).map { pose(it.yawDeg, it.pitchDeg) }
        val halfH = tan(Math.toRadians(fov.horizontalDeg * shrink / 2))
        val halfV = tan(Math.toRadians(fov.verticalDeg * shrink / 2))
        for (pitch in -maxPitch..maxPitch step 3) {
            for (yaw in 0 until 360 step 3) {
                val d = PhoneOrientation.direction(yaw.toDouble(), pitch.toDouble())
                val seen = frames.any { r ->
                    val local = PhoneOrientation.toDevice(r, d)
                    local.z < 0 && abs(local.x / -local.z) <= halfH && abs(local.y / -local.z) <= halfV
                }
                if (!seen) return false
            }
        }
        return true
    }

    @Test
    fun planCoversAllButThePolesWithOverlapForCommonLenses() {
        listOf(FieldOfView(40.0, 52.0), FieldOfView(50.0, 64.0), FieldOfView(56.0, 72.0), FieldOfView(85.0, 105.0)).forEach {
            // Shrinking each frame to 85 % still covers everything up to 66° up and down, so neighbouring shots overlap;
            // the caps around the poles are filled after stitching.
            assertTrue("coverage for $it", coversSphere(it, 0.85, maxPitch = 66))
        }
        // An ultra-wide lens reaches the poles anyway.
        assertTrue(coversSphere(FieldOfView(85.0, 105.0), 1.0))
    }

    @Test
    fun planHasRingsAndNoShotStraightUpOrDown() {
        val main = SpherePlanner.plan(FieldOfView(50.0, 64.0))
        assertEquals(27, main.size)
        assertEquals(11, main.count { it.pitchDeg == 0.0 })
        // Straight down would show the photographer's legs and feet.
        assertTrue(main.none { it.isPole })
        assertEquals(main.indices.toList(), main.map { it.index })
        assertEquals(17, SpherePlanner.plan(FieldOfView(85.0, 105.0)).size)
        assertTrue(main.all { it.yawDeg >= -180.0 && it.yawDeg < 180.0 })
    }

    @Test
    fun normalizeYawWrapsIntoHalfOpenRange() {
        assertEquals(-170.0, SpherePlanner.normalizeYaw(190.0), 1e-9)
        assertEquals(170.0, SpherePlanner.normalizeYaw(-190.0), 1e-9)
        assertEquals(-180.0, SpherePlanner.normalizeYaw(180.0), 1e-9)
        assertEquals(0.0, SpherePlanner.normalizeYaw(720.0), 1e-9)
    }

    @Test
    fun fieldOfViewUsesShortSideForPortraitWidthAndCropsTo4By3() {
        // 6.4 x 4.8 mm sensor, 4.8 mm lens: horizontal (short side) 2·atan(0.5) ≈ 53.13°, vertical 2·atan(0.667) ≈ 67.38°.
        val fov = LensGeometry.fieldOfView(6.4, 4.8, 4.8, 1.0)
        assertEquals(53.13, fov.horizontalDeg, 0.01)
        assertEquals(67.38, fov.verticalDeg, 0.01)
        // A 16:9 sensor is cropped to 4:3, so the long side shrinks to match.
        val wide = LensGeometry.fieldOfView(8.533, 4.8, 4.8, 1.0)
        assertEquals(fov.verticalDeg, wide.verticalDeg, 0.01)
        // Zooming out to 0.6x widens the view.
        assertTrue(LensGeometry.fieldOfView(6.4, 4.8, 4.8, 0.6).horizontalDeg > 75.0)
        assertEquals(LensGeometry.FALLBACK, LensGeometry.fieldOfView(0.0, 4.8, 4.8, 1.0))
    }

    @Test
    fun poseMathRecoversYawPitchAndUprightRoll() {
        val r = pose(30.0, 20.0)
        val axis = PhoneOrientation.cameraAxis(r)
        assertEquals(30.0, PhoneOrientation.yawDeg(axis), 1e-4)
        assertEquals(20.0, PhoneOrientation.pitchDeg(axis), 1e-4)
        assertEquals(0.0, PhoneOrientation.rollDeg(r), 1e-4)
    }

    @Test
    fun projectionPutsTheAimedDirectionAtTheCentreAndHidesPointsBehind() {
        val r = pose(0.0, 0.0)
        val centre = PhoneOrientation.project(r, PhoneOrientation.direction(0.0, 0.0), 500.0, 200.0, 300.0)
        assertNotNull(centre)
        assertEquals(200.0, centre!!.first, 1e-3)
        assertEquals(300.0, centre.second, 1e-3)
        // A direction to the right (clockwise yaw) appears right of centre; one above appears higher on screen.
        val right = PhoneOrientation.project(r, PhoneOrientation.direction(10.0, 0.0), 500.0, 200.0, 300.0)!!
        assertTrue(right.first > 200.0)
        val above = PhoneOrientation.project(r, PhoneOrientation.direction(0.0, 10.0), 500.0, 200.0, 300.0)!!
        assertTrue(above.second < 300.0)
        assertNull(PhoneOrientation.project(r, PhoneOrientation.direction(180.0, 0.0), 500.0, 200.0, 300.0))
        assertTrue(PhoneOrientation.screenDirection(r, PhoneOrientation.direction(150.0, 0.0)).first > 0)
    }

    @Test
    fun targetsAreRelativeToTheStartYaw() {
        val target = SphereTarget(0, 0.0, 0.0)
        val axis = PhoneOrientation.cameraAxis(pose(75.0, 0.0))
        assertEquals(0.0, axis.angleTo(PhoneOrientation.targetDirection(target, 75.0)), 1e-3)
    }

    @Test
    fun gateWaitsForAlignmentUprightAndSteadyDwell() {
        val target = SphereTarget(0, 0.0, 0.0)
        val direction = PhoneOrientation.targetDirection(target, 0.0)
        val gate = CaptureGate(dwellMillis = 250)
        assertEquals(AimState.MOVE_TO_TARGET, gate.update(PhoneOrientation.direction(10.0, 0.0), 0.0, target, direction, 0))
        gate.reset()
        assertEquals(AimState.KEEP_UPRIGHT, gate.update(direction, 30.0, target, direction, 0))
        gate.reset()
        val aligned = PhoneOrientation.direction(1.0, 0.0)
        assertEquals(AimState.HOLD_STILL, gate.update(aligned, 0.0, target, direction, 0))
        assertEquals(AimState.HOLD_STILL, gate.update(aligned, 0.0, target, direction, 100))
        assertEquals(AimState.CAPTURE, gate.update(aligned, 0.0, target, direction, 300))
    }

    @Test
    fun gateRejectsFastMotionAndIgnoresRollForPoles() {
        val target = SphereTarget(0, 0.0, 0.0)
        val direction = PhoneOrientation.targetDirection(target, 0.0)
        val gate = CaptureGate()
        gate.update(PhoneOrientation.direction(-3.0, 0.0), 0.0, target, direction, 0)
        // Swinging 6° in 20 ms is far above the steady limit.
        assertEquals(AimState.HOLD_STILL, gate.update(PhoneOrientation.direction(3.0, 0.0), 0.0, target, direction, 20))
        val pole = SphereTarget(1, 0.0, 90.0)
        val up = PhoneOrientation.targetDirection(pole, 0.0)
        val poleGate = CaptureGate(dwellMillis = 0)
        assertEquals(AimState.CAPTURE, poleGate.update(up, 80.0, pole, up, 0))
    }

    @Test
    fun nearestPendingSkipsCapturedTargets() {
        val targets = SpherePlanner.plan(FieldOfView(50.0, 64.0))
        val axis = PhoneOrientation.direction(0.0, 0.0)
        assertEquals(0, nearestPending(targets, emptySet(), axis, 0.0)!!.index)
        assertFalse(nearestPending(targets, setOf(0), axis, 0.0)!!.index == 0)
        assertNull(nearestPending(targets, targets.map { it.index }.toSet(), axis, 0.0))
    }

    @Test
    fun turnBetweenPosesCountsAnyAxis() {
        assertEquals(0.0, PhoneOrientation.turnDeg(pose(30.0, 10.0), pose(30.0, 10.0)), 0.05)
        assertEquals(4.0, PhoneOrientation.turnDeg(pose(30.0, 0.0), pose(34.0, 0.0)), 1e-3)
        assertEquals(3.0, PhoneOrientation.turnDeg(pose(30.0, 0.0), pose(30.0, 3.0)), 1e-3)
    }

    @Test
    fun manifestDescribesCameraTargetsAndShots() {
        val targets = SpherePlanner.plan(FieldOfView(50.0, 64.0))
        val info = PanoramaCameraInfo(FieldOfView(50.0, 64.0), true, 0.6, true, false, 12.5)
        val shot = SphereShot(targets[0], PanoramaStorage.shotFileName(targets[0]), ShotPose(0.5, -1.0, 2.0, List(9) { it.toFloat() }), 1000)
        val timed = SphereShot(targets[1], PanoramaStorage.shotFileName(targets[1]), shot.pose, 2000, shutterDelayMillis = 180, turnBeforeShutterDeg = 3.5)
        val json = PanoramaStorage.manifest(info, targets, listOf(shot, timed))
        assertEquals(PanoramaStorage.FORMAT_VERSION, json.getInt("version"))
        assertFalse(json.getBoolean("complete"))
        assertEquals(12.5, json.getDouble("startYawDeg"), 1e-9)
        assertEquals(0.6, json.getJSONObject("camera").getDouble("zoomRatio"), 1e-9)
        assertFalse(json.getJSONObject("camera").getBoolean("whiteBalanceLocked"))
        assertEquals(targets.size, json.getJSONArray("targets").length())
        val saved = json.getJSONArray("shots").getJSONObject(0)
        assertEquals("shot_00.jpg", saved.getString("file"))
        assertEquals(9, saved.getJSONArray("rotationMatrix").length())
        // T-22: shutter timing is recorded only when the camera reported the start of the exposure.
        assertFalse(saved.has("shutterDelayMillis"))
        val savedTimed = json.getJSONArray("shots").getJSONObject(1)
        assertEquals(180, savedTimed.getLong("shutterDelayMillis"))
        assertEquals(3.5, savedTimed.getDouble("turnBeforeShutterDeg"), 1e-9)
        assertTrue(PanoramaStorage.manifest(info, targets.take(1), listOf(shot)).getBoolean("complete"))
    }

    @Test
    fun rotatingTheYawKeepsPitchAndRoll() {
        // A set continued after lining up again: a sensor offset of 40° is taken out of every new shot's pose.
        val raw = pose(70.0, 20.0)
        val turned = PhoneOrientation.rotateYaw(raw, 40.0)
        val axis = PhoneOrientation.cameraAxis(turned)
        assertEquals(30.0, PhoneOrientation.yawDeg(axis), 1e-3)
        assertEquals(20.0, PhoneOrientation.pitchDeg(axis), 1e-3)
        assertEquals(PhoneOrientation.rollDeg(raw), PhoneOrientation.rollDeg(turned), 1e-3)
        assertEquals(0.0, PhoneOrientation.turnDeg(PhoneOrientation.rotateYaw(turned, -40.0), raw), 0.05)
    }

    @Test
    fun aSavedManifestReadsBackAsTheSameSession() {
        val targets = SpherePlanner.plan(FieldOfView(50.0, 64.0))
        val info = PanoramaCameraInfo(FieldOfView(50.0, 64.0), true, 0.6, false, false, -33.0)
        val shot = SphereShot(targets[2], PanoramaStorage.shotFileName(targets[2]), ShotPose(10.0, -2.0, 1.0, List(9) { it.toFloat() }), 1000)
        val timed = SphereShot(targets[3], PanoramaStorage.shotFileName(targets[3]), shot.pose, 2000, shutterDelayMillis = 120, turnBeforeShutterDeg = 1.5)
        val session = PanoramaStorage.parseSession(PanoramaStorage.manifest(info, targets, listOf(shot, timed)))
        assertEquals(info, session.camera)
        assertEquals(targets, session.targets)
        assertEquals(listOf(shot, timed), session.shots)
    }
}
