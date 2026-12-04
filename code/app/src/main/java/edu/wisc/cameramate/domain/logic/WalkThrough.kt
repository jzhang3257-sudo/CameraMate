/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.domain.logic

import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.tan

/**
 * One 360° spot of a walk-through (T-25, AC-19). [folder] is the spot's panorama folder (`files/panoramas/<folder>/`,
 * holding `panorama.jpg`). [startYawDeg] is the rotation sensor's yaw when that spot's capture started, so the photo's
 * longitude 0 points that way. [x] and [y] place the spot on the floor in metres, in the sensor's horizontal axes
 * (x towards yaw 90°, y towards yaw 0°), with the first spot at the origin.
 */
data class TourSpot(val folder: String, val startYawDeg: Double, val x: Double, val y: Double)

/** A walk-through: its spots in the order they were taken. [finished] is false while more spots may be added. */
data class Tour(val id: String, val createdAtMillis: Long, val spots: List<TourSpot>, val finished: Boolean = false)

/** Where another spot appears from [from]: [yawDeg] and [pitchDeg] in [from]'s photo, on the floor [distance] metres away. */
data class TourMarker(val from: Int, val to: Int, val yawDeg: Double, val pitchDeg: Double, val distance: Double)

/**
 * Result of [WalkThrough.lookBack]: [headingCorrectionDeg] is how far the sensor's heading moved since Set spot (add it to
 * the walk-through's heading offset), [distance] the mean distance and ([x], [y]) where the new spot is on the floor.
 */
data class LookBack(val headingCorrectionDeg: Double, val distance: Double, val x: Double, val y: Double)

/** Geometry of a walk-through; pure, unit-tested. */
object WalkThrough {
    /** Height of the phone above the floor while shooting, in metres; distances on the floor are derived from it. */
    const val CAMERA_HEIGHT_M = 1.4

    /** Steeper than this down and the floor spot is too close to stand on separately. */
    const val MIN_DISTANCE_M = 0.5

    /** Flatter than this and the floor spot is too far to estimate. */
    const val MAX_DISTANCE_M = 6.0

    /** Spots further apart than this get no marker, so far rooms do not clutter the view. */
    const val MAX_REACH_M = 10.0

    /**
     * Distance along the floor to where a camera at [CAMERA_HEIGHT_M] looking [pitchDeg] down (negative) points, or null
     * when that is nearer than [MIN_DISTANCE_M] or further than [MAX_DISTANCE_M].
     */
    fun floorDistance(pitchDeg: Double): Double? {
        if (pitchDeg >= 0) return null
        val distance = CAMERA_HEIGHT_M / tan(Math.toRadians(-pitchDeg))
        return distance.takeIf { it in MIN_DISTANCE_M..MAX_DISTANCE_M }
    }

    /** The spot [distance] metres from ([x], [y]) towards sensor yaw [yawDeg]. */
    fun step(x: Double, y: Double, yawDeg: Double, distance: Double): Pair<Double, Double> {
        val yaw = Math.toRadians(yawDeg)
        return (x + distance * sin(yaw)) to (y + distance * cos(yaw))
    }

    /** Sensor yaw from spot [a] towards spot [b]. */
    fun bearingDeg(a: TourSpot, b: TourSpot): Double = Math.toDegrees(atan2(b.x - a.x, b.y - a.y))

    /** A sensor yaw as a longitude in [spot]'s photo. */
    fun yawInSpot(spot: TourSpot, sensorYawDeg: Double): Double = SpherePlanner.normalizeYaw(sensorYawDeg - spot.startYawDeg)

    /** Markers on the floor of spot [index] towards every other spot within [MAX_REACH_M], nearest first. */
    fun markers(tour: Tour, index: Int): List<TourMarker> {
        val from = tour.spots.getOrNull(index) ?: return emptyList()
        return tour.spots.indices.filter { it != index }.mapNotNull { other ->
            val to = tour.spots[other]
            val distance = hypot(to.x - from.x, to.y - from.y)
            if (distance > MAX_REACH_M) return@mapNotNull null
            // Spots nearer than the minimum (taken at the same place) still get a marker, drawn just in front.
            val pitch = -Math.toDegrees(atan(CAMERA_HEIGHT_M / distance.coerceAtLeast(MIN_DISTANCE_M)))
            TourMarker(index, other, yawInSpot(from, bearingDeg(from, to)), pitch, distance)
        }.sortedBy { it.distance }
    }

    /** A look back from a new spot is not trusted when it disagrees with Set spot by more than this; the user aims again. */
    const val MAX_LOOK_BACK_CORRECTION_DEG = 30.0

    /**
     * Corrects the heading and the distance with a look back. At the previous spot the user aimed at the new spot's floor
     * with sensor yaw [setYawDeg] and distance [setDistance]; standing there, they aimed back at the previous spot's floor
     * with yaw [backYawDeg] and distance [backDistance], all yaws in the walk-through's frame. Without drift the look back
     * points exactly the opposite way, so the difference is how far the rotation sensor's heading moved while walking
     * (or after it restarted). The new spot is placed along the Set spot direction at the mean of both distances.
     */
    fun lookBack(previous: TourSpot, setYawDeg: Double, setDistance: Double, backYawDeg: Double, backDistance: Double): LookBack {
        val correction = SpherePlanner.normalizeYaw(backYawDeg - (setYawDeg + 180.0))
        val distance = (setDistance + backDistance) / 2
        val (x, y) = step(previous.x, previous.y, setYawDeg, distance)
        return LookBack(correction, distance, x, y)
    }

    /**
     * The look direction (yaw in [to]'s photo) that continues the heading [yawInFromDeg] of [from]'s photo, so stepping
     * from one spot to the next keeps facing the same way in the room.
     */
    fun continueHeading(from: TourSpot, to: TourSpot, yawInFromDeg: Double): Double = yawInSpot(to, from.startYawDeg + yawInFromDeg)
}
