/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.camera

import android.util.Log
import java.nio.ByteBuffer

/** ORB features of `libcameramate_stitch.so` for the parallax check before each 360° shot (T-22). */
object NativeFeatures {
    private const val TAG = "NativeFeatures"

    /** Whether the native library loaded; without it capture falls back to the direction check alone. */
    val available: Boolean = try {
        System.loadLibrary("cameramate_stitch")
        true
    } catch (e: UnsatisfiedLinkError) {
        Log.w(TAG, "Parallax features are unavailable", e)
        false
    }

    external fun nativeDetect(buffer: ByteBuffer, width: Int, height: Int, rowStride: Int, rotationDegrees: Int): Long
    external fun nativeSize(handle: Long): IntArray
    external fun nativePoints(handle: Long): FloatArray
    external fun nativeMatch(first: Long, second: Long, aInB: FloatArray, bInA: FloatArray, radius: Float): FloatArray
    external fun nativeRelease(handle: Long)
}

/**
 * Features of one frame turned upright, held in native memory. Use one instance from one thread at a time and
 * [close] it when done.
 */
class FrameFeatures private constructor(private var handle: Long, val width: Int, val height: Int, val count: Int) : AutoCloseable {
    /** Feature positions as `[x, y, ...]` in upright pixels. */
    val points: FloatArray by lazy {
        check(handle != 0L) { "Features are closed." }
        NativeFeatures.nativePoints(handle)
    }

    /**
     * Matched positions as `[xa, ya, xb, yb, ...]` in upright pixels of this frame (a) and [other] (b). A feature is only
     * looked for within [radiusPx] of where it is predicted: [aInB] puts this frame's features in [other], [bInA] the
     * other way round (`[x, y, ...]`, NaN when outside). A pair is kept only when both directions agree.
     */
    fun match(other: FrameFeatures, aInB: FloatArray, bInA: FloatArray, radiusPx: Float): FloatArray {
        check(handle != 0L && other.handle != 0L) { "Features are closed." }
        return NativeFeatures.nativeMatch(handle, other.handle, aInB, bInA, radiusPx)
    }

    override fun close() {
        if (handle != 0L) NativeFeatures.nativeRelease(handle)
        handle = 0
    }

    companion object {
        /**
         * Finds features in an 8-bit grey image (the Y plane of a YUV frame) stored [rowStride] bytes per row, after
         * turning it [rotationDegrees] clockwise to upright. Null when the library is missing or the image is unusable.
         */
        fun detect(buffer: ByteBuffer, width: Int, height: Int, rowStride: Int, rotationDegrees: Int): FrameFeatures? {
            if (!NativeFeatures.available || !buffer.isDirect) return null
            val handle = NativeFeatures.nativeDetect(buffer, width, height, rowStride, rotationDegrees)
            if (handle == 0L) return null
            val size = NativeFeatures.nativeSize(handle)
            return FrameFeatures(handle, size[0], size[1], size[2])
        }
    }
}
