/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate.ui.viewmodel

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import edu.wisc.cameramate.camera.CameraSession
import edu.wisc.cameramate.data.ml.ShotScorer
import edu.wisc.cameramate.domain.logic.CameraFeedback
import edu.wisc.cameramate.domain.logic.ComposeGuide
import edu.wisc.cameramate.domain.model.CameraAdjustments
import edu.wisc.cameramate.domain.model.CameraLimits
import edu.wisc.cameramate.domain.model.CameraSuggestion
import edu.wisc.cameramate.domain.model.ShotScore
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray

sealed interface ScoringState {
    data object Idle : ScoringState
    data object Loading : ScoringState
    data class Result(val score: ShotScore) : ScoringState
    data object RecoverableError : ScoringState
}

/** Owns one scoring request at a time. Cancellation invalidates its result and leaves the source intact. */
class ScoringViewModel : ViewModel() {
    private val mutableState = MutableStateFlow<ScoringState>(ScoringState.Idle)
    val state = mutableState.asStateFlow()
    private var scoring: Job? = null
    val isScoring: Boolean get() = scoring != null

    fun clear() {
        scoring?.cancel()
        scoring = null
        mutableState.value = ScoringState.Idle
    }

    fun score(
        scorer: ShotScorer,
        frame: Bitmap?,
        photo: File?,
        limits: CameraLimits?,
        rollDegrees: Double?,
        isCurrent: () -> Boolean,
        onResult: (ShotScore) -> Unit,
        onError: () -> Unit,
        onChanged: () -> Unit,
    ) {
        if (isScoring) return
        mutableState.value = ScoringState.Loading
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                val result = if (photo != null) scorer.scorePhoto(photo) else scorer.scoreFrame(checkNotNull(frame), checkNotNull(limits), rollDegrees)
                if (isCurrent()) {
                    mutableState.value = ScoringState.Result(result)
                    onResult(result)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (isCurrent()) {
                    mutableState.value = ScoringState.RecoverableError
                    onError()
                }
            } finally {
                if (scoring === kotlin.coroutines.coroutineContext[Job]) {
                    scoring = null
                    if (mutableState.value == ScoringState.Loading) mutableState.value = ScoringState.Idle
                }
                onChanged()
            }
        }
        scoring = job
        onChanged()
        job.start()
    }

    /** Executes the supported camera fix or its undo; the caller handles camera lifecycle and UI messages. */
    suspend fun fixCamera(
        camera: CameraSession,
        session: SessionViewModel,
        onApplied: () -> Unit,
        restore: suspend (CameraAdjustments) -> Unit,
        guide: Boolean = false
    ): Pair<JSONArray, Set<String>>? {
        val before = session.fixBefore
        if (before != null) {
            cancelPending()
            val changed = CameraFeedback.changedControls(camera.effective, before)
            val results = camera.apply(before.copy(focusDistanceDiopters = null), resetFocus = false)
            onApplied()
            session.fixBefore = null
            return results to changed
        }
        val score = session.shotScore ?: return null
        // T-35: the guide zooms to its own box, which is there even when the score suggests no zoom.
        val suggestion = (if (guide) CameraSuggestion(score.guideZoom, score.camera?.exposureEv) else score.camera)
            ?.takeUnless { it.isEmpty } ?: return null
        if (session.scoredCamera != camera.effective) return null
        cancelPending()
        val current = camera.effective
        val target = current.copy(
            zoomRatio = suggestion.zoomRatio ?: current.zoomRatio,
            exposureEv = suggestion.exposureEv ?: current.exposureEv,
        )
        val results = try {
            // T-35: the composition guide zooms in gradually instead of jumping; the last step is the real apply.
            val zoom = suggestion.zoomRatio
            if (guide && zoom != null && zoom != current.zoomRatio) {
                ComposeGuide.zoomSteps(current.zoomRatio, zoom, RAMP_STEPS).dropLast(1).forEach {
                    camera.setZoom(it)
                    delay(RAMP_STEP_MS)
                }
            }
            camera.apply(target, resetFocus = false)
        } catch (e: Exception) {
            restore(current)
            throw e
        }
        onApplied()
        session.fixBefore = current
        return results to CameraFeedback.changedControls(current, target)
    }

    private fun cancelPending() {
        scoring?.cancel()
        scoring = null
    }

    private companion object {
        /** T-35: zoom steps and their spacing when the composition guide zooms in to the box (about 0.25 s). */
        const val RAMP_STEPS = 6
        const val RAMP_STEP_MS = 45L
    }
}
