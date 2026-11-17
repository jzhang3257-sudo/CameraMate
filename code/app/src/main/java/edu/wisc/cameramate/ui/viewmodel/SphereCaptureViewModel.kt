/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.ui.viewmodel

import androidx.lifecycle.ViewModel
import edu.wisc.cameramate.data.local.PanoramaCameraInfo
import edu.wisc.cameramate.domain.logic.SpherePlanner
import edu.wisc.cameramate.domain.model.SphereShot
import edu.wisc.cameramate.domain.model.SphereTarget
import java.io.File

/**
 * Progress of one spherical panorama capture. It survives configuration changes; the shots themselves are
 * already on disk with a manifest, so a process restart leaves a readable (incomplete) folder behind.
 */
class SphereCaptureViewModel : ViewModel() {
    /** Folder of the current panorama; null until the user starts. */
    var sessionDir: File? = null
        private set

    var targets: List<SphereTarget> = emptyList()
        private set

    /** Yaw the user faced when capture started; every target yaw is relative to it. */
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

    /** Set after the user finished, so leaving the screen does not ask again. */
    var finished = false

    fun start(dir: File, camera: PanoramaCameraInfo) {
        sessionDir = dir
        cameraInfo = camera
        startYawDeg = camera.startYawDeg
        targets = SpherePlanner.plan(camera.fieldOfView)
        shotsByTarget.clear()
        finished = false
    }

    fun add(shot: SphereShot) {
        shotsByTarget[shot.target.index] = shot
    }

    /** Removes and returns the most recent shot, so its file can be deleted. */
    fun undo(): SphereShot? = shotsByTarget.keys.lastOrNull()?.let { shotsByTarget.remove(it) }

    fun reset() {
        sessionDir = null
        cameraInfo = null
        targets = emptyList()
        shotsByTarget.clear()
        capturing = false
        finished = false
    }
}
