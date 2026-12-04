/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.camera

import android.os.SystemClock
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import edu.wisc.cameramate.domain.logic.ParallaxEstimate
import edu.wisc.cameramate.domain.logic.ParallaxEstimator
import edu.wisc.cameramate.domain.logic.ParallaxStatus
import edu.wisc.cameramate.domain.logic.PhoneOrientation
import edu.wisc.cameramate.domain.logic.RayMatch
import edu.wisc.cameramate.domain.model.FieldOfView
import edu.wisc.cameramate.domain.model.Vec3
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.abs

/**
 * Checks live analysis frames against the overlapping shots already taken, to tell whether the phone is still where
 * those shots were taken (T-22, AC-15). Each shot keeps the features of the frame checked just before it, with the
 * sensor rotation of that frame. Everything native runs on [executor], which is also the analysis executor; the capture
 * screen uses [status] for an advisory hint and posts [keep], [remove] and [clear].
 */
class ParallaxTracker : ImageAnalysis.Analyzer, AutoCloseable {
    val executor: ExecutorService = Executors.newSingleThreadExecutor { Thread(it, "parallax-check") }

    /** Frames are checked only while a capture session is active. */
    @Volatile
    var enabled = false

    /** Field of view of the analysis frames held upright; frames are skipped until it is set. */
    @Volatile
    var fieldOfView: FieldOfView? = null

    /** Latest check of a live frame; null before the first one. */
    @Volatile
    var status: ParallaxStatus? = null
        private set

    private class Frame(val features: FrameFeatures, val rotation: DoubleArray, val axis: Vec3)

    // Only touched on [executor].
    private val references = HashMap<Int, Frame>()
    private var last: Frame? = null
    private var lastCheckNanos = 0L

    private val poses = ArrayDeque<Pair<Long, FloatArray>>()

    /** Records a rotation sample (world = R · device) with its sensor timestamp, so each frame gets the pose it was taken at. */
    fun onPose(timestampNanos: Long, rotation: FloatArray) {
        synchronized(poses) {
            poses.addLast(timestampNanos to rotation.copyOf())
            while (poses.size > MAX_POSES) poses.removeFirst()
        }
    }

    override fun analyze(image: ImageProxy) {
        image.use { checkFrame(it) }
    }

    private fun checkFrame(image: ImageProxy) {
        if (!enabled) return
        val fov = fieldOfView ?: return
        val now = SystemClock.elapsedRealtimeNanos()
        if (now - lastCheckNanos < MIN_INTERVAL_NANOS) return
        val r = poseAt(image.imageInfo.timestamp) ?: return
        val plane = image.planes[0]
        val features = FrameFeatures.detect(plane.buffer, image.width, image.height, plane.rowStride, image.imageInfo.rotationDegrees) ?: return
        lastCheckNanos = now
        val frame = Frame(features, DoubleArray(9) { r[it].toDouble() }, PhoneOrientation.cameraAxis(r))
        last?.let { previous -> if (references.values.none { it === previous }) previous.features.close() }
        last = frame
        var worst: ParallaxEstimate? = null
        for (reference in references.values) {
            if (reference.axis.angleTo(frame.axis) >= maxOf(fov.horizontalDeg, fov.verticalDeg)) continue
            val matches = rayMatches(reference.features, reference.rotation, frame.features, frame.rotation, fov)
            val estimate = ParallaxEstimator.estimate(matches, reference.rotation, frame.rotation) ?: continue
            if (worst == null || estimate.misalignmentDeg > worst.misalignmentDeg) worst = estimate
        }
        status = ParallaxStatus(now, frame.axis, worst)
    }

    /**
     * Pose nearest the frame's sensor timestamp. Cameras whose timestamps use another clock leave every sample far away;
     * the newest sample is used then, which is close enough while the phone is held steady for a shot.
     */
    private fun poseAt(timestampNanos: Long): FloatArray? = synchronized(poses) {
        val nearest = poses.minByOrNull { abs(it.first - timestampNanos) } ?: return null
        if (abs(nearest.first - timestampNanos) <= MAX_POSE_GAP_NANOS) nearest.second else poses.last().second
    }

    /** Keeps the latest checked frame as the reference for the shot of [targetIndex], which is being taken now. */
    fun keep(targetIndex: Int) = post {
        val frame = last ?: return@post
        references.put(targetIndex, frame)?.let { old -> if (old !== frame && references.values.none { it === old }) old.features.close() }
    }

    /** Forgets the reference of an undone or failed shot. */
    fun remove(targetIndex: Int) = post {
        references.remove(targetIndex)?.let { old -> if (old !== last && references.values.none { it === old }) old.features.close() }
    }

    fun clear() = post { releaseAll() }

    override fun close() {
        post { releaseAll() }
        executor.shutdown()
    }

    private fun releaseAll() {
        val frames = (references.values + listOfNotNull(last)).distinct()
        references.clear()
        last = null
        status = null
        frames.forEach { it.features.close() }
    }

    private fun post(block: () -> Unit) {
        if (!executor.isShutdown) executor.execute(block)
    }

    companion object {
        /** How far from the sensors' prediction a feature is looked for: drift plus a field of view a few percent off. */
        private const val SEARCH_RADIUS_DEG = 12.0

        /**
         * Features of [reference] matched in [live], as device-frame rays. Each feature is looked for near where the
         * sensor rotations (world = R · device) put it in the live frame.
         */
        fun rayMatches(
            reference: FrameFeatures,
            referenceRotation: DoubleArray,
            live: FrameFeatures,
            liveRotation: DoubleArray,
            fov: FieldOfView
        ): List<RayMatch> {
            // Where the sensors put each feature of one frame in the other, both ways for the mutual check.
            fun predict(from: FrameFeatures, fromRotation: DoubleArray, to: FrameFeatures, toRotation: DoubleArray) =
                ParallaxEstimator.predict(from.points, from.width, from.height, fromRotation, to.width, to.height, toRotation, fov)
            val aInB = predict(reference, referenceRotation, live, liveRotation)
            val bInA = predict(live, liveRotation, reference, referenceRotation)
            val radius = (SEARCH_RADIUS_DEG / fov.horizontalDeg * live.width).toFloat()
            val m = reference.match(live, aInB, bInA, radius)
            return List(m.size / 4) { i ->
                RayMatch(
                    ParallaxEstimator.pixelRay(m[4 * i].toDouble(), m[4 * i + 1].toDouble(), reference.width, reference.height, fov),
                    ParallaxEstimator.pixelRay(m[4 * i + 2].toDouble(), m[4 * i + 3].toDouble(), live.width, live.height, fov)
                )
            }
        }

        private const val MIN_INTERVAL_NANOS = 120_000_000L
        private const val MAX_POSE_GAP_NANOS = 100_000_000L
        private const val MAX_POSES = 64
    }
}
