/* Generated with the assistance of DeepSeek */
package edu.wisc.cameramate.image

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.util.Log
import com.pixpark.gpupixel.GPUPixel
import com.pixpark.gpupixel.GPUPixelFilter
import com.pixpark.gpupixel.GPUPixelSinkRawData
import com.pixpark.gpupixel.GPUPixelSourceRawData

/**
 * GPUPixel skin engine. It owns the expensive, commercial-grade smoothing and whitening pass;
 * YuNet landmarks and the small CPU warp/makeup pass remain in [BeautifyPipeline].
 *
 * The AAR ships arm64-v8a and armeabi-v7a native libraries only. On x86_64 (the emulator) or when
 * initialization fails, [render] returns null and the caller keeps the CPU fallback alive.
 */
@SuppressLint("StaticFieldLeak") // application context only; needed by the native GPU engine
object GpupixelBeautifier {
    private const val TAG = "CameraMateGpupixel"
    private val lock = Any()
    private var context: Context? = null
    private var initialized = false
    private var failed = false

    fun isSupportedAbi(): Boolean = Build.SUPPORTED_ABIS.any { it == "arm64-v8a" || it == "armeabi-v7a" }

    fun initialize(context: Context) {
        if (!isSupportedAbi() || failed) return
        synchronized(lock) {
            if (initialized || failed) return
            try {
                GPUPixel.Init(context.applicationContext)
                this.context = context.applicationContext
                initialized = true
                Log.i(TAG, "GPUPixel initialized")
            } catch (e: Throwable) {
                failed = true
                Log.w(TAG, "GPUPixel initialization failed; using the CPU beauty path", e)
            }
        }
    }

    /** Returns a new bitmap, or null so the caller can use the CPU path. */
    fun render(source: Bitmap, strength: Float): Bitmap? {
        if (!isSupportedAbi() || failed) return null
        val appContext = context ?: return null
        val amount = strength.coerceIn(0f, 1f)
        synchronized(lock) {
            if (!initialized) {
                try {
                    GPUPixel.Init(appContext)
                    initialized = true
                } catch (e: Throwable) {
                    failed = true
                    Log.w(TAG, "GPUPixel initialization failed", e)
                    return null
                }
            }
            val width = source.width
            val height = source.height
            if (width <= 0 || height <= 0) return null
            val pixels = IntArray(width * height)
            source.getPixels(pixels, 0, width, 0, 0, width, height)
            val rgba = ByteArray(pixels.size * 4)
            for (index in pixels.indices) {
                val pixel = pixels[index]
                rgba[index * 4] = ((pixel shr 16) and 0xFF).toByte()
                rgba[index * 4 + 1] = ((pixel shr 8) and 0xFF).toByte()
                rgba[index * 4 + 2] = (pixel and 0xFF).toByte()
                rgba[index * 4 + 3] = 0xFF.toByte()
            }
            val rawSource = GPUPixelSourceRawData.Create()
            val beauty = GPUPixelFilter.Create(GPUPixelFilter.BEAUTY_FACE_FILTER)
            val sink = GPUPixelSinkRawData.Create()
            return try {
                // GPUPixel exposes -1..1 for both properties. These curves are intentionally stronger
                // than the old CPU LUT: Balanced is visible, Strong is a clear beauty-camera result.
                // Natural must stay subtle; the GPU output is also masked to face skin below.
                beauty.SetProperty("skin_smoothing", 0.30f + 0.50f * amount)
                beauty.SetProperty("whiteness", 0.05f + 0.40f * amount)
                rawSource.AddSink(beauty)
                beauty.AddSink(sink)
                rawSource.ProcessData(rgba, width, height, width * 4, GPUPixelSourceRawData.FRAME_TYPE_RGBA)
                val processed = sink.GetRgbaBuffer()
                val outWidth = sink.GetWidth()
                val outHeight = sink.GetHeight()
                if (processed.isEmpty() || outWidth <= 0 || outHeight <= 0) {
                    null
                } else {
                    val output = IntArray(outWidth * outHeight)
                    for (index in output.indices) {
                        output[index] = (0xFF shl 24) or
                            ((processed[index * 4].toInt() and 0xFF) shl 16) or
                            ((processed[index * 4 + 1].toInt() and 0xFF) shl 8) or
                            (processed[index * 4 + 2].toInt() and 0xFF)
                    }
                    Bitmap.createBitmap(output, outWidth, outHeight, Bitmap.Config.ARGB_8888)
                }
            } catch (e: Throwable) {
                Log.w(TAG, "GPUPixel render failed; using the CPU beauty path", e)
                null
            } finally {
                rawSource.Destroy()
                beauty.Destroy()
                sink.Destroy()
            }
        }
    }
}
