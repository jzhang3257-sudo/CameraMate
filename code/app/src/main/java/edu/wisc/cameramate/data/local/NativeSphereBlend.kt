/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.data.local

import android.graphics.Bitmap
import android.util.Log
import edu.wisc.cameramate.domain.logic.StitchShot

/**
 * Exposure compensation, seam finding and multi-band blending of an aligned 360° set with OpenCV's stitching module
 * (T-21, AC-16), in `libcameramate_stitch.so`. Poses and the field of view come from the Kotlin `SphereStitcher`.
 */
object NativeSphereBlend {
    private const val TAG = "NativeSphereBlend"

    /** Whether the native library loaded; when it did not, the Kotlin blend is used instead. */
    val available: Boolean = try {
        System.loadLibrary("cameramate_stitch")
        true
    } catch (e: UnsatisfiedLinkError) {
        Log.w(TAG, "Native blending is unavailable", e)
        false
    }

    /** Called with progress from 0 to 1; returning false cancels. */
    fun interface Progress {
        fun onProgress(fraction: Float): Boolean
    }

    /**
     * Blends [shots] at the aligned [rotations] (row-major world = R · device, one per shot) into [output], a 2:1
     * ARGB_8888 bitmap. [tanH] and [tanV] are the tangents of half the corrected field of view. Returns the auto-exposure
     * gain applied to the finished sphere (1 when none), or null when [progress] cancelled; throws when a shot cannot be
     * processed or memory runs out.
     */
    fun blend(shots: List<StitchShot>, rotations: List<DoubleArray>, tanH: Double, tanV: Double, output: Bitmap, progress: Progress): Double? {
        require(shots.size == rotations.size && rotations.all { it.size == 9 }) { "One rotation per shot is needed." }
        val images = Array(shots.size) { shots[it].image.pixels }
        val widths = IntArray(shots.size) { shots[it].image.width }
        val heights = IntArray(shots.size) { shots[it].image.height }
        val matrices = DoubleArray(9 * shots.size).also { flat -> rotations.forEachIndexed { i, r -> r.copyInto(flat, 9 * i) } }
        return nativeBlend(images, widths, heights, matrices, tanH, tanV, output, progress).takeIf { it > 0 }
    }

    @Suppress("LongParameterList")
    private external fun nativeBlend(
        images: Array<IntArray>,
        widths: IntArray,
        heights: IntArray,
        rotations: DoubleArray,
        tanH: Double,
        tanV: Double,
        output: Bitmap,
        progress: Progress
    ): Double
}
