/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.ui.viewmodel

import androidx.lifecycle.ViewModel
import edu.wisc.cameramate.data.local.PanoramaCameraInfo
import edu.wisc.cameramate.domain.logic.LookBack
import edu.wisc.cameramate.domain.logic.SpherePlanner
import edu.wisc.cameramate.domain.logic.Tour
import edu.wisc.cameramate.domain.model.FieldOfView
import edu.wisc.cameramate.domain.model.SphereShot
import edu.wisc.cameramate.domain.model.SphereTarget
import java.io.File

/** What the 360° screen is doing. Stitching is not a step: it runs in the background queue. */
enum class SphereStep {
    /** Before Start. */
    READY,

    /** Taking the shots of a set. */
    CAPTURING,

    /** A set was finished and queued; the user decides what next (view it, a next spot, another set, leave). */
    FINISHED,

    /** Lining the camera up with an earlier shot after the rotation sensor restarted (see [AlignTarget]). */
    ALIGN,

    /** Walk-through: aiming at the floor where the next spot will be. */
    AIM,

    /** Walk-through: walking there. */
    WALK,

    /** Walk-through: at the new spot, aiming back at the previous spot's floor to correct heading and distance. */
    LOOK_BACK,

    /** Walk-through: the look back is measured; Start takes the new spot. */
    CALIBRATED
}

/** Why the camera is being lined up again. */
enum class AlignPurpose { RESUME, TOUR }

/**
 * An earlier view to line the camera up with: [ghost] is a shot (or, when the shots were deleted, the start view cut from
 * the 360° photo, [fromPhoto]) shown over the preview; [referenceYawDeg] is the yaw it faced in the frame being restored.
 */
data class AlignTarget(val purpose: AlignPurpose, val ghost: File, val fromPhoto: Boolean, val referenceYawDeg: Double, val fieldOfView: FieldOfView)

/**
 * State of the 360° screen. It survives configuration changes; the shots are on disk with their manifest and the
 * walk-through is saved after every spot, so nothing that matters lives only here.
 *
 * Headings: the game rotation vector has an arbitrary heading that may change whenever the sensor is restarted. Every
 * restart increments [sensorEpoch]; a heading is only compared with another from the same epoch, and otherwise the
 * screen asks the user to line up with an earlier shot ([SphereStep.ALIGN]) to learn the offset again.
 */
class SphereCaptureViewModel : ViewModel() {
    var step = SphereStep.READY

    /** True once the intent's request (continue a set or a walk-through) was handled, so it is not repeated. */
    var intentHandled = false

    /** Folder of the set being shot; null before Start. */
    var sessionDir: File? = null
        private set

    var targets: List<SphereTarget> = emptyList()
        private set

    /** Sensor yaw the user faced at Start, in the set's own frame; every target yaw is relative to it. */
    var startYawDeg = 0.0
        private set

    var cameraInfo: PanoramaCameraInfo? = null
        private set

    private val shotsByTarget = LinkedHashMap<Int, SphereShot>()

    val shots: List<SphereShot> get() = shotsByTarget.values.toList()
    val capturedTargets: Set<Int> get() = shotsByTarget.keys
    val started: Boolean get() = sessionDir != null
    val complete: Boolean get() = started && shotsByTarget.size == targets.size

    /** True while a shot is being written; the gate does not trigger another one meanwhile. */
    var capturing = false

    var sensorEpoch = 0

    /** Current sensor yaw minus the set's own frame; not zero after lining up again to continue a set. */
    var captureOffsetDeg = 0.0

    /** Epoch [captureOffsetDeg] holds in. */
    var captureEpoch = -1

    /** Epoch the set's own frame was taken in at Start, or -1 for a continued set. */
    var setFrameEpoch = -1
        private set

    /** Start yaw corrected to the current sensor heading: where the targets are right now. */
    val liveStartYawDeg: Double get() = startYawDeg + captureOffsetDeg

    /** The set finished last on this screen, its start yaw and the epoch of its frame. */
    var lastSet: File? = null
    var lastSetStartYawDeg = 0.0
    var lastSetEpoch = -1

    /** The walk-through being made, or null. A draft has only the set just made and is not saved yet. */
    var tour: Tour? = null
    var tourDraft = false

    /** Current sensor yaw minus the walk-through's frame, valid in [tourEpoch]. */
    var tourOffsetDeg = 0.0
    var tourEpoch = -1

    /** Set spot: yaw (walk-through frame) and distance to the next spot's floor. */
    var setYawDeg = 0.0
    var setDistance = 0.0

    /** Epoch of Set spot. A look back in another epoch also absorbs a sensor restart, so its size is not limited. */
    var setSpotEpoch = -1

    var lookBack: LookBack? = null

    /** True when [lookBack] was measured in the same epoch as Set spot, so a large correction means a bad measurement. */
    var lookBackLimited = true

    /** True once Start added [lookBack]'s correction to [tourOffsetDeg]; undone if the spot is left without a shot. */
    var lookBackApplied = false

    /** Where the spot being taken goes on the floor, once Start was tapped after a look back. */
    var pendingPosition: Pair<Double, Double>? = null

    var align: AlignTarget? = null

    fun start(dir: File, camera: PanoramaCameraInfo) {
        sessionDir = dir
        cameraInfo = camera
        startYawDeg = camera.startYawDeg
        targets = SpherePlanner.plan(camera.fieldOfView)
        shotsByTarget.clear()
        captureOffsetDeg = 0.0
        captureEpoch = sensorEpoch
        setFrameEpoch = sensorEpoch
    }

    /** Continues an interrupted set: its own plan and shots, in its own frame, until the user lines up again. */
    fun resume(dir: File, camera: PanoramaCameraInfo, plan: List<SphereTarget>, taken: List<SphereShot>) {
        sessionDir = dir
        cameraInfo = camera
        startYawDeg = camera.startYawDeg
        targets = plan
        shotsByTarget.clear()
        taken.forEach { shotsByTarget[it.target.index] = it }
        captureOffsetDeg = 0.0
        captureEpoch = -1
        setFrameEpoch = -1
    }

    fun add(shot: SphereShot) {
        shotsByTarget[shot.target.index] = shot
    }

    /** Removes and returns the most recent shot, so its file can be deleted. */
    fun undo(): SphereShot? = shotsByTarget.keys.lastOrNull()?.let { shotsByTarget.remove(it) }

    /** Forgets the set being shot; its folder stays on disk. */
    fun resetCapture() {
        sessionDir = null
        cameraInfo = null
        targets = emptyList()
        shotsByTarget.clear()
        capturing = false
        captureOffsetDeg = 0.0
        captureEpoch = -1
        setFrameEpoch = -1
    }

    fun endTour() {
        tour = null
        tourDraft = false
        lookBack = null
        lookBackApplied = false
        pendingPosition = null
        setSpotEpoch = -1
        tourEpoch = -1
        tourOffsetDeg = 0.0
    }
}
