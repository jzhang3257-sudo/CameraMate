/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.image

import kotlin.math.abs

/**
 * T-34: a film's colour as a [size]³ 3D lookup table, read with trilinear interpolation. The same table drives the
 * preview shader, the saved photo and the picker swatches. [table] holds red, green, blue (0..1) for lattice point
 * (r, g, b) at index ((b · size + g) · size + r) · 3.
 *
 * Shipped tables are 1089×33 PNG strips made by tools/film_luts/haldclut_to_lut.py: pixel (b · size + r, g).
 */
class FilmLut(val size: Int, private val table: FloatArray) {
    private val step = size - 1

    // Lattice cell and fraction for each 8-bit input, so the photo path does no division per pixel.
    private val cell = IntArray(256) { minOf(it * step / 255, step - 1) }
    private val fraction = FloatArray(256) { it * step / 255f - cell[it] }

    init {
        require(size >= 2 && table.size == size * size * size * 3) { "A film LUT needs size³ RGB entries." }
    }

    /** Trilinear lookup of a colour with channels in 0..1; writes red, green and blue into [out]. */
    fun map(red: Float, green: Float, blue: Float, out: FloatArray) {
        val r = red.coerceIn(0f, 1f) * step
        val g = green.coerceIn(0f, 1f) * step
        val b = blue.coerceIn(0f, 1f) * step
        val r0 = minOf(r.toInt(), step - 1)
        val g0 = minOf(g.toInt(), step - 1)
        val b0 = minOf(b.toInt(), step - 1)
        interpolate(r0, g0, b0, r - r0, g - g0, b - b0, out)
    }

    /** The same lookup for 8-bit channels, through precomputed cells. */
    fun map8(red: Int, green: Int, blue: Int, out: FloatArray) =
        interpolate(cell[red], cell[green], cell[blue], fraction[red], fraction[green], fraction[blue], out)

    /** Maps one ARGB colour; alpha is kept. */
    fun mapColor(argb: Int): Int {
        val out = FloatArray(3)
        map8((argb shr 16) and 0xFF, (argb shr 8) and 0xFF, argb and 0xFF, out)
        return (argb and ALPHA_MASK) or (FilmLook.toByte(out[0]) shl 16) or (FilmLook.toByte(out[1]) shl 8) or FilmLook.toByte(out[2])
    }

    /** The lattice value at (r, g, b) for [channel]. */
    fun at(r: Int, g: Int, b: Int, channel: Int): Float = table[((b * size + g) * size + r) * 3 + channel]

    /** Opaque ARGB pixels of the strip layout, for the preview shader's bitmap. */
    fun toStrip(): IntArray = IntArray(size * size * size) { index ->
        val x = index % (size * size)
        val g = index / (size * size)
        val b = x / size
        val r = x % size
        ALPHA_MASK or (FilmLook.toByte(at(r, g, b, 0)) shl 16) or (FilmLook.toByte(at(r, g, b, 1)) shl 8) or FilmLook.toByte(at(r, g, b, 2))
    }

    /**
     * A 4×5 Android ColorMatrix (offsets in 0..255): the affine map closest to this LUT by least squares over its
     * lattice. Used on phones whose preview cannot run a shader.
     */
    fun linearMatrix(): FloatArray {
        val normal = Array(4) { DoubleArray(4) }
        val right = Array(3) { DoubleArray(4) }
        for (b in 0 until size) for (g in 0 until size) for (r in 0 until size) accumulate(r, g, b, normal, right)
        val result = FloatArray(20)
        for (c in 0 until 3) {
            val solution = solve(normal, right[c])
            for (i in 0 until 3) result[c * 5 + i] = solution[i].toFloat()
            result[c * 5 + 4] = (solution[3] * 255.0).toFloat()
        }
        result[18] = 1f
        return result
    }

    /** Adds lattice point (r, g, b) to the least-squares normal equations for all three output channels. */
    private fun accumulate(r: Int, g: Int, b: Int, normal: Array<DoubleArray>, right: Array<DoubleArray>) {
        val x = doubleArrayOf(r / step.toDouble(), g / step.toDouble(), b / step.toDouble(), 1.0)
        for (i in 0 until 4) {
            for (j in 0 until 4) normal[i][j] += x[i] * x[j]
            for (c in 0 until 3) right[c][i] += x[i] * at(r, g, b, c)
        }
    }

    @Suppress("LongParameterList")
    private fun interpolate(r0: Int, g0: Int, b0: Int, fr: Float, fg: Float, fb: Float, out: FloatArray) {
        val dr = 3
        val dg = size * 3
        val db = size * size * 3
        val base = ((b0 * size + g0) * size + r0) * 3
        for (c in 0 until 3) {
            val i = base + c
            val c00 = table[i] + (table[i + dr] - table[i]) * fr
            val c10 = table[i + dg] + (table[i + dg + dr] - table[i + dg]) * fr
            val c01 = table[i + db] + (table[i + db + dr] - table[i + db]) * fr
            val c11 = table[i + db + dg] + (table[i + db + dg + dr] - table[i + db + dg]) * fr
            val c0 = c00 + (c10 - c00) * fg
            val c1 = c01 + (c11 - c01) * fg
            out[c] = c0 + (c1 - c0) * fb
        }
    }

    companion object {
        const val SIZE = 33
        private const val ALPHA_MASK = -0x1000000

        /** Reads a strip of ARGB [pixels] that is size² wide and size tall. */
        fun fromStrip(pixels: IntArray, width: Int, height: Int): FilmLut {
            require(height >= 2 && width == height * height && pixels.size == width * height) { "A film LUT strip must be size² × size pixels." }
            val size = height
            val table = FloatArray(size * size * size * 3)
            for (g in 0 until size) for (x in 0 until width) {
                val pixel = pixels[g * width + x]
                val index = (((x / size) * size + g) * size + x % size) * 3
                table[index] = ((pixel shr 16) and 0xFF) / 255f
                table[index + 1] = ((pixel shr 8) and 0xFF) / 255f
                table[index + 2] = (pixel and 0xFF) / 255f
            }
            return FilmLut(size, table)
        }

        /**
         * Decodes a strip PNG as written by the converter: 8-bit RGB or RGBA, not interlaced. Read here rather than
         * through BitmapFactory so the phone and the unit tests share one loader and no colour management touches it.
         */
        fun fromPng(bytes: ByteArray): FilmLut {
            val png = StripPng.decode(bytes)
            return fromStrip(png.pixels, png.width, png.height)
        }

        fun identity(size: Int = SIZE): FilmLut = build(size) { r, g, b, out ->
            out[0] = r
            out[1] = g
            out[2] = b
        }

        /** Bakes a hand-tuned look's mix and curves into a LUT, so it takes the same path as the shipped tables. */
        fun fromLook(look: FilmLook, size: Int = SIZE): FilmLut = build(size) { r, g, b, out -> look.mapRgb(r, g, b, out) }

        private fun build(size: Int, colour: (Float, Float, Float, FloatArray) -> Unit): FilmLut {
            val table = FloatArray(size * size * size * 3)
            val out = FloatArray(3)
            for (b in 0 until size) for (g in 0 until size) for (r in 0 until size) {
                colour(r / (size - 1f), g / (size - 1f), b / (size - 1f), out)
                out.copyInto(table, ((b * size + g) * size + r) * 3)
            }
            return FilmLut(size, table)
        }

        /** Gaussian elimination with partial pivoting for the 4×4 normal equations. */
        private fun solve(matrix: Array<DoubleArray>, vector: DoubleArray): DoubleArray {
            val n = vector.size
            val a = Array(n) { row -> matrix[row].copyOf() + vector[row] }
            for (column in 0 until n) {
                val pivot = (column until n).maxBy { abs(a[it][column]) }
                val swap = a[column]
                a[column] = a[pivot]
                a[pivot] = swap
                for (row in 0 until n) {
                    if (row == column) continue
                    val factor = a[row][column] / a[column][column]
                    for (k in column..n) a[row][k] -= factor * a[column][k]
                }
            }
            return DoubleArray(n) { a[it][n] / a[it][it] }
        }
    }
}

/** T-34: the small subset of PNG that the film LUT strips use. */
internal object StripPng {
    class Image(val width: Int, val height: Int, val pixels: IntArray)

    private val SIGNATURE = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10)

    fun decode(bytes: ByteArray): Image {
        require(bytes.size > SIGNATURE.size && bytes.copyOf(SIGNATURE.size).contentEquals(SIGNATURE)) { "Not a PNG." }
        var width = 0
        var height = 0
        var channels = 0
        val data = java.io.ByteArrayOutputStream()
        var offset = SIGNATURE.size
        while (offset + 8 <= bytes.size) {
            val length = int(bytes, offset)
            val type = String(bytes, offset + 4, 4, Charsets.US_ASCII)
            val body = offset + 8
            require(length >= 0 && body + length + 4 <= bytes.size) { "Truncated PNG." }
            when (type) {
                "IHDR" -> {
                    width = int(bytes, body)
                    height = int(bytes, body + 4)
                    channels = when (bytes[body + 9].toInt()) {
                        2 -> 3
                        6 -> 4
                        else -> 0
                    }
                    require(bytes[body + 8].toInt() == 8 && channels > 0 && bytes[body + 12].toInt() == 0) { "Unsupported PNG layout." }
                }
                "IDAT" -> data.write(bytes, body, length)
                "IEND" -> break
            }
            offset = body + length + 4
        }
        require(width > 0 && height > 0) { "PNG has no header." }
        val raw = inflate(data.toByteArray(), height * (1 + width * channels))
        return Image(width, height, unfilter(raw, width, height, channels))
    }

    private fun int(bytes: ByteArray, at: Int) = (0 until 4).fold(0) { value, i -> (value shl 8) or (bytes[at + i].toInt() and 0xFF) }

    private fun inflate(data: ByteArray, expected: Int): ByteArray {
        val inflater = java.util.zip.Inflater()
        try {
            inflater.setInput(data)
            val out = ByteArray(expected)
            var filled = 0
            while (filled < expected) {
                val read = inflater.inflate(out, filled, expected - filled)
                if (read == 0) break
                filled += read
            }
            require(filled == expected) { "PNG data is the wrong size." }
            return out
        } finally {
            inflater.end()
        }
    }

    /** Undoes the five PNG row filters and packs opaque ARGB pixels. */
    private fun unfilter(raw: ByteArray, width: Int, height: Int, channels: Int): IntArray {
        val stride = width * channels
        val previous = IntArray(stride)
        val current = IntArray(stride)
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            val start = y * (stride + 1)
            val filter = raw[start].toInt()
            for (i in 0 until stride) {
                val left = if (i >= channels) current[i - channels] else 0
                val up = previous[i]
                val upLeft = if (i >= channels) previous[i - channels] else 0
                val predictor = when (filter) {
                    0 -> 0
                    1 -> left
                    2 -> up
                    3 -> (left + up) / 2
                    4 -> paeth(left, up, upLeft)
                    else -> throw IllegalArgumentException("Bad PNG filter $filter.")
                }
                current[i] = ((raw[start + 1 + i].toInt() and 0xFF) + predictor) and 0xFF
            }
            for (x in 0 until width) {
                val i = x * channels
                pixels[y * width + x] = -0x1000000 or (current[i] shl 16) or (current[i + 1] shl 8) or current[i + 2]
            }
            current.copyInto(previous)
        }
        return pixels
    }

    private fun paeth(a: Int, b: Int, c: Int): Int {
        val p = a + b - c
        val pa = abs(p - a)
        val pb = abs(p - b)
        val pc = abs(p - c)
        return if (pa <= pb && pa <= pc) a else if (pb <= pc) b else c
    }
}
