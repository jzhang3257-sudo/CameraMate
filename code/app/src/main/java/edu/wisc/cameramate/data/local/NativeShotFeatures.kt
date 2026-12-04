/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.data.local

import android.util.Log
import edu.wisc.cameramate.domain.logic.RgbImage
import edu.wisc.cameramate.domain.logic.ShotFeatures

/**
 * SIFT features of every shot of a 360° set, found and matched with OpenCV in `libcameramate_stitch.so` (T-22, AC-16),
 * so the Kotlin `SphereStitcher` can line shots up from their content. Holds native memory until [close].
 */
class NativeShotFeatures private constructor(private val handles: LongArray) : ShotFeatures, AutoCloseable {
    override fun points(index: Int): FloatArray = nativePoints(handles[index])

    override fun match(a: Int, b: Int, candidatesA: IntArray, candidatesB: IntArray): IntArray = nativeMatch(handles[a], handles[b], candidatesA, candidatesB)

    override fun close() {
        handles.forEachIndexed { i, handle ->
            if (handle != 0L) nativeRelease(handle)
            handles[i] = 0L
        }
    }

    companion object {
        private const val TAG = "NativeShotFeatures"
        private const val MAX_FEATURES = 3000

        /** Whether the native library loaded; without it shots are lined up by matching their overlaps as a whole. */
        val available: Boolean = try {
            System.loadLibrary("cameramate_stitch")
            true
        } catch (e: UnsatisfiedLinkError) {
            Log.w(TAG, "Native features are unavailable", e)
            false
        }

        /** Finds the features of every image; [tick] runs after each one so the caller can cancel by throwing. Null when unavailable. */
        fun detect(images: List<RgbImage>, tick: () -> Unit = {}): NativeShotFeatures? {
            if (!available) return null
            val handles = LongArray(images.size)
            val features = NativeShotFeatures(handles)
            try {
                images.forEachIndexed { i, image ->
                    handles[i] = nativeDetect(image.pixels, image.width, image.height, MAX_FEATURES)
                    check(handles[i] != 0L) { "Could not find features in shot $i." }
                    tick()
                }
            } catch (e: Throwable) {
                features.close()
                throw e
            }
            return features
        }

        @JvmStatic
        private external fun nativeDetect(pixels: IntArray, width: Int, height: Int, maxFeatures: Int): Long

        @JvmStatic
        private external fun nativePoints(handle: Long): FloatArray

        @JvmStatic
        private external fun nativeMatch(first: Long, second: Long, candidatesA: IntArray, candidatesB: IntArray): IntArray

        @JvmStatic
        private external fun nativeRelease(handle: Long)
    }
}
