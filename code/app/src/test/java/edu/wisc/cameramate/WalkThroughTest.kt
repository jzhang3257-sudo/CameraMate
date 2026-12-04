/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate

import edu.wisc.cameramate.data.local.TourStorage
import edu.wisc.cameramate.domain.logic.Tour
import edu.wisc.cameramate.domain.logic.TourSpot
import edu.wisc.cameramate.domain.logic.WalkThrough
import kotlin.math.atan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Walk-through geometry and storage (T-32, AC-19). */
class WalkThroughTest {
    @Test
    fun aimingAtTheFloorGivesTheDistanceToThatSpot() {
        assertEquals(WalkThrough.CAMERA_HEIGHT_M, WalkThrough.floorDistance(-45.0)!!, 1e-9)
        assertEquals(WalkThrough.CAMERA_HEIGHT_M * kotlin.math.sqrt(3.0), WalkThrough.floorDistance(-30.0)!!, 1e-9)
        // Level, straight down or far away: no spot.
        assertNull(WalkThrough.floorDistance(0.0))
        assertNull(WalkThrough.floorDistance(-85.0))
        assertNull(WalkThrough.floorDistance(-5.0))
    }

    @Test
    fun stepAndBearingAgree() {
        val (x, y) = WalkThrough.step(1.0, 2.0, 30.0, 2.0)
        val a = TourSpot("a", 0.0, 1.0, 2.0)
        val b = TourSpot("b", 0.0, x, y)
        assertEquals(30.0, WalkThrough.bearingDeg(a, b), 1e-9)
        assertEquals(-150.0, WalkThrough.bearingDeg(b, a), 1e-9)
    }

    @Test
    fun markersSitOnTheFloorTowardsTheOtherSpotInEachPhoto() {
        // Spot a started facing sensor yaw 100°, spot b facing −20°; b is 2.8 m from a towards sensor yaw 130°.
        val (x, y) = WalkThrough.step(0.0, 0.0, 130.0, 2.8)
        val tour = Tour("t", 0, listOf(TourSpot("a", 100.0, 0.0, 0.0), TourSpot("b", -20.0, x, y), TourSpot("far", 0.0, 50.0, 0.0)))
        val fromA = WalkThrough.markers(tour, 0)
        assertEquals(listOf(1), fromA.map { it.to })
        assertEquals(30.0, fromA[0].yawDeg, 1e-9)
        assertEquals(2.8, fromA[0].distance, 1e-9)
        assertEquals(-Math.toDegrees(atan(WalkThrough.CAMERA_HEIGHT_M / 2.8)), fromA[0].pitchDeg, 1e-9)
        // From b, a lies at sensor yaw −50°, which is −30° in b's photo.
        val fromB = WalkThrough.markers(tour, 1)
        assertEquals(0, fromB[0].to)
        assertEquals(-30.0, fromB[0].yawDeg, 1e-9)
    }

    @Test
    fun steppingKeepsFacingTheSameWayInTheRoom() {
        val a = TourSpot("a", 100.0, 0.0, 0.0)
        val b = TourSpot("b", -20.0, 1.0, 1.0)
        // Looking at 30° in a's photo is sensor yaw 130°, which is 150° in b's photo.
        assertEquals(150.0, WalkThrough.continueHeading(a, b, 30.0), 1e-9)
    }

    @Test
    fun aWalkThroughSurvivesSavingAndLoading() {
        val tour = Tour("20261119-120000", 1234, listOf(TourSpot("20261119-120001", 12.5, 0.0, 0.0), TourSpot("20261119-120502", -3.0, 1.2, -0.4)))
        assertEquals(tour, TourStorage.fromJson(TourStorage.toJson(tour)))
    }

    @Test
    fun aSpotOutsideThePanoramaFolderIsRefused() {
        val json = TourStorage.toJson(Tour("20261119-120000", 1, listOf(TourSpot("ok", 0.0, 0.0, 0.0))))
        json.getJSONArray("spots").getJSONObject(0).put("folder", "../../shared_prefs")
        val refused = runCatching { TourStorage.fromJson(json) }
        assertTrue(refused.isFailure)
    }

    @Test
    fun lookingBackCorrectsHeadingAndAveragesTheDistance() {
        val previous = TourSpot("a", 0.0, 1.0, 1.0)
        // Set spot pointed at 30° and 2.0 m; from the new spot the old one is seen at −145° (not −150°) and 2.4 m.
        val back = WalkThrough.lookBack(previous, setYawDeg = 30.0, setDistance = 2.0, backYawDeg = -145.0, backDistance = 2.4)
        assertEquals(5.0, back.headingCorrectionDeg, 1e-9)
        assertEquals(2.2, back.distance, 1e-9)
        val (x, y) = WalkThrough.step(1.0, 1.0, 30.0, 2.2)
        assertEquals(x, back.x, 1e-9)
        assertEquals(y, back.y, 1e-9)
        // Across ±180° the correction stays small.
        assertEquals(-4.0, WalkThrough.lookBack(previous, 170.0, 2.0, -14.0, 2.0).headingCorrectionDeg, 1e-9)
    }
}
