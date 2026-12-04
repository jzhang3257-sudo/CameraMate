/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import edu.wisc.cameramate.R
import edu.wisc.cameramate.data.local.IncompletePanoramaException
import edu.wisc.cameramate.data.local.PanoramaCameraInfo
import edu.wisc.cameramate.data.local.PanoramaStitching
import edu.wisc.cameramate.domain.logic.SpherePlanner
import edu.wisc.cameramate.domain.logic.Tour
import edu.wisc.cameramate.domain.model.SphereShot
import edu.wisc.cameramate.domain.model.SphereTarget
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** Where stitching the finished set into one 360° photo stands (AC-16). */
sealed interface StitchState {
    data object Idle : StitchState
    data class Running(val progress: Float) : StitchState
    data class Done(val photo: File, val saved: Boolean = false) : StitchState
    data class Failed(val message: Int) : StitchState
}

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

    /** T-25: the walk-through being made on this screen, or null. It outlives each spot's capture. */
    var tour: Tour? = null

    /** True while the user aims at the floor where the next spot of [tour] will be. */
    var settingSpot = false

    /** Floor position of the next spot of [tour] (metres, sensor axes), set by Set spot and used when its photo is made. */
    var pendingSpot: Pair<Double, Double>? = null

    fun start(dir: File, camera: PanoramaCameraInfo) {
        sessionDir = dir
        cameraInfo = camera
        startYawDeg = camera.startYawDeg
        targets = SpherePlanner.plan(camera.fieldOfView)
        shotsByTarget.clear()
        finished = false
        made = null
    }

    fun add(shot: SphereShot) {
        shotsByTarget[shot.target.index] = shot
    }

    /** Removes and returns the most recent shot, so its file can be deleted. */
    fun undo(): SphereShot? = shotsByTarget.keys.lastOrNull()?.let { shotsByTarget.remove(it) }

    fun reset() {
        cancelStitch()
        sessionDir = null
        cameraInfo = null
        targets = emptyList()
        shotsByTarget.clear()
        capturing = false
        finished = false
        made = null
    }

    private val stitchState = MutableStateFlow<StitchState>(StitchState.Idle)
    val stitch: StateFlow<StitchState> = stitchState
    private var stitchJob: Job? = null

    @Volatile
    private var stitchGeneration = 0

    /** Stitches the current set on the phone; runs in this ViewModel so it survives a configuration change. */
    fun startStitch() {
        val dir = sessionDir ?: return
        if (stitchJob?.isActive == true) return
        stitchState.value = StitchState.Running(0f)
        val generation = ++stitchGeneration
        // A cancelled run may still report once; it must never overwrite a newer state.
        fun report(state: StitchState) {
            if (generation == stitchGeneration) stitchState.value = state
        }
        stitchJob = viewModelScope.launch {
            try {
                val photo = PanoramaStitching.stitch(dir) { report(StitchState.Running(it)) }
                report(StitchState.Done(photo))
            } catch (e: CancellationException) {
                throw e
            } catch (_: IncompletePanoramaException) {
                report(StitchState.Failed(R.string.sphere_stitch_incomplete))
            } catch (_: OutOfMemoryError) {
                report(StitchState.Failed(R.string.sphere_stitch_memory))
            } catch (_: Exception) {
                report(StitchState.Failed(R.string.sphere_stitch_failed))
            }
        }
    }

    /** Stops stitching; the partial photo is discarded by the stitcher and the shots stay. */
    fun cancelStitch() {
        stitchGeneration++
        stitchJob?.cancel()
        stitchJob = null
        stitchState.value = StitchState.Idle
    }

    fun markSaved() {
        (stitchState.value as? StitchState.Done)?.let { stitchState.value = it.copy(saved = true) }
    }

    /** The photo made from this set while its result page is closed, so Back can return to the Finish dialog. */
    var made: StitchState.Done? = null
        private set

    /** Back on the result page: keep the made photo and go back to the shots. */
    fun closeResult() {
        made = stitchState.value as? StitchState.Done ?: return
        stitchState.value = StitchState.Idle
    }

    /** Shows the result page again without stitching a second time. */
    fun reopenResult() {
        made?.let { stitchState.value = it }
    }
}
