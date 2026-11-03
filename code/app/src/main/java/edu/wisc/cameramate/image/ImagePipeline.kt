/* Generated with the assistance of OpenAI Codex */
package edu.wisc.cameramate.image

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.ImageDecoder
import android.graphics.Paint
import edu.wisc.cameramate.domain.model.ImageAdjustments
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/** Bounded, EXIF-oriented decoding and local image adjustment. Original files stay untouched. */
object ImagePipeline {
    fun decode(file: File, maxEdge: Int = 2048): Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.setTargetColorSpace(android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB))
        val scale = minOf(1.0, maxEdge.toDouble() / max(info.size.width, info.size.height))
        decoder.setTargetSize(max(1, (info.size.width * scale).roundToInt()), max(1, (info.size.height * scale).roundToInt()))
    }

    fun encodeJpegForAnalysis(file: File): ByteArray {
        val bitmap = decode(file, 1280)
        return try {
            ByteArrayOutputStream().use { output ->
                check(bitmap.compress(Bitmap.CompressFormat.JPEG, 85, output)) { "Could not prepare image." }
                output.toByteArray()
            }
        } finally {
            bitmap.recycle()
        }
    }

    fun matrix(values: ImageAdjustments): ColorMatrix {
        val saturation = ColorMatrix().apply { setSaturation(values.saturation.toFloat()) }
        val contrast = values.contrast.toFloat()
        val offset = 128f * (1f - contrast) + values.brightness.toFloat() * 255f
        val warmth = values.warmth.toFloat() * 30f
        val tones = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, offset + warmth,
                0f, contrast, 0f, 0f, offset,
                0f, 0f, contrast, 0f, offset - warmth,
                0f, 0f, 0f, 1f, 0f
            )
        )
        tones.preConcat(saturation)
        return tones
    }

    fun adjust(source: File, destination: File, values: ImageAdjustments, maxEdge: Int = 2048) {
        val original = decode(source, maxEdge)
        val adjusted = Bitmap.createBitmap(original.width, original.height, Bitmap.Config.ARGB_8888)
        try {
            Canvas(adjusted).drawBitmap(
                original,
                0f,
                0f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    colorFilter = ColorMatrixColorFilter(matrix(values))
                }
            )
            // Preserve source extremes while reserving headroom for newly adjusted channels.
            val sourceRow = IntArray(original.width)
            val editedRow = IntArray(original.width)
            for (y in 0 until original.height) {
                original.getPixels(sourceRow, 0, original.width, 0, y, original.width, 1)
                adjusted.getPixels(editedRow, 0, original.width, 0, y, original.width, 1)
                for (x in editedRow.indices) {
                    var protected = editedRow[x] and -0x1000000
                    for (shift in intArrayOf(16, 8, 0)) {
                        val before = (sourceRow[x] ushr shift) and 255
                        val after = (editedRow[x] ushr shift) and 255
                        val channel = after.coerceIn(minOf(before, 8), maxOf(before, 247))
                        protected = protected or (channel shl shift)
                    }
                    editedRow[x] = protected
                }
                adjusted.setPixels(editedRow, 0, original.width, 0, y, original.width, 1)
            }
            destination.outputStream().use {
                check(adjusted.compress(Bitmap.CompressFormat.JPEG, 93, it)) { "Could not save adjusted image." }
            }
        } finally {
            original.recycle()
            adjusted.recycle()
        }
    }
}
