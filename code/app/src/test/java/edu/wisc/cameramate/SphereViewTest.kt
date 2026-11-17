/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate

import edu.wisc.cameramate.domain.logic.PhoneOrientation
import edu.wisc.cameramate.domain.logic.SphereMesh
import edu.wisc.cameramate.domain.logic.SphereViewState
import edu.wisc.cameramate.domain.logic.isEquirectangularSize
import edu.wisc.cameramate.domain.model.Vec3
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SphereViewTest {
    /** Rotation matrix (world = R · device) of an upright phone whose back camera looks at [yawDeg]/[pitchDeg]. */
    private fun pose(yawDeg: Double, pitchDeg: Double): FloatArray {
        val f = PhoneOrientation.direction(yawDeg, pitchDeg)
        val yaw = Math.toRadians(yawDeg)
        val right = Vec3(cos(yaw), -sin(yaw), 0.0)
        val up = right cross f
        return floatArrayOf(
            right.x.toFloat(), up.x.toFloat(), (-f.x).toFloat(),
            right.y.toFloat(), up.y.toFloat(), (-f.y).toFloat(),
            right.z.toFloat(), up.z.toFloat(), (-f.z).toFloat()
        )
    }

    @Test
    fun meshUsesTheStitcherLayoutWithTheStartDirectionInTheMiddle() {
        val lonSteps = 8
        val latSteps = 4
        val mesh = SphereMesh.build(latSteps, lonSteps)
        assertEquals((latSteps + 1) * (lonSteps + 1) * 3, mesh.positions.size)
        assertEquals(latSteps * lonSteps * 6, mesh.indices.size)
        for (k in 0 until mesh.uvs.size / 2) {
            val expected = PhoneOrientation.direction(mesh.uvs[2 * k] * 360.0 - 180.0, 90.0 - mesh.uvs[2 * k + 1] * 180.0)
            val got = Vec3(mesh.positions[3 * k].toDouble(), mesh.positions[3 * k + 1].toDouble(), mesh.positions[3 * k + 2].toDouble())
            assertEquals(0.0, (got - expected).length, 1e-5)
        }
        // The vertex at u = 0.5, v = 0.5 is straight ahead; v = 0 is straight up.
        val centre = (latSteps / 2) * (lonSteps + 1) + lonSteps / 2
        assertEquals(1.0, mesh.positions[3 * centre + 1].toDouble(), 1e-6)
        assertEquals(1.0, mesh.positions[2].toDouble(), 1e-6)
    }

    @Test
    fun onlyTwoToOnePhotosCountAsThreeSixty() {
        assertTrue(isEquirectangularSize(4096, 2048))
        assertTrue(isEquirectangularSize(2000, 1000))
        assertTrue(isEquirectangularSize(5376, 2690))
        assertTrue(!isEquirectangularSize(4032, 3024))
        assertTrue(!isEquirectangularSize(1000, 1000))
        assertTrue(!isEquirectangularSize(0, 0))
    }

    @Test
    fun startViewCentresTheStartDirectionWithRightAndUpOnScreen() {
        val view = SphereViewState()
        val mvp = view.mvp(0.5f)
        val centre = SphereViewState.project(mvp, PhoneOrientation.direction(0.0, 0.0))!!
        assertEquals(0.0, centre.first, 1e-6)
        assertEquals(0.0, centre.second, 1e-6)
        assertTrue(SphereViewState.project(mvp, PhoneOrientation.direction(10.0, 0.0))!!.first > 0)
        assertTrue(SphereViewState.project(mvp, PhoneOrientation.direction(0.0, 10.0))!!.second > 0)
        assertNull(SphereViewState.project(mvp, PhoneOrientation.direction(180.0, 0.0)))
    }

    @Test
    fun dragMovesThePictureWithTheFingerAndNeverFlipsOver() {
        val view = SphereViewState()
        val ahead = PhoneOrientation.direction(0.0, 0.0)
        view.drag(100f, 0f, 1000)
        // The thing that was ahead moved right on screen, following the finger.
        assertTrue(SphereViewState.project(view.mvp(0.5f), ahead)!!.first > 0)
        view.drag(0f, 100f, 1000)
        // Dragging down looks up, so what was ahead moves down on screen.
        assertTrue(SphereViewState.project(view.mvp(0.5f), ahead)!!.second < 0)
        view.drag(0f, 100_000f, 1000)
        assertEquals(SphereViewState.MAX_PITCH, view.pitchDeg, 1e-9)
        view.zoom(10f)
        assertEquals(SphereViewState.MIN_FOV, view.fovDeg, 1e-9)
        view.reset()
        assertEquals(0.0, view.yawDeg, 1e-9)
        assertEquals(0.0, view.pitchDeg, 1e-9)
        assertEquals(SphereViewState.DEFAULT_FOV, view.fovDeg, 1e-9)
    }

    @Test
    fun motionModeContinuesFromTheTouchViewAndFollowsThePhone() {
        val view = SphereViewState()
        view.drag(-200f, 0f, 1000) // look to the right of the start
        val before = view.lookDirection()
        // The sensor's own yaw reference is unrelated to the photo's.
        view.startMotion(pose(70.0, 0.0))
        assertNotNull(view.lookDirection())
        assertEquals(0.0, view.lookDirection().angleTo(before), 1e-4)
        view.updateMotion(pose(100.0, 20.0))
        assertEquals(PhoneOrientation.yawDeg(before) + 30.0, PhoneOrientation.yawDeg(view.lookDirection()), 1e-4)
        assertEquals(20.0, PhoneOrientation.pitchDeg(view.lookDirection()), 1e-4)
        // Leaving motion mode keeps where the phone was looking.
        val last = view.lookDirection()
        view.stopMotion()
        assertEquals(0.0, view.lookDirection().angleTo(last), 1e-4)
        assertTrue(!view.motion)
    }
}
