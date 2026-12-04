/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.image

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * T-34: one film look's grain and vignette, plus an optional hand-tuned colour (a 3×3 mix with saturation, then
 * per-channel tone curves) that [FilmLut.fromLook] bakes into a LUT. Pure maths, shared by preview and photo.
 *
 * Curves map a mixed channel value t in 0..1 to `lift + (gain − lift) · s(t^gamma)`, where s is a
 * symmetric S-curve whose strength is [contrast] (0 is linear, below 0 flattens).
 */
@Suppress("LongParameterList")
class FilmLook(
    val saturation: Float = 1f,
    mix: FloatArray = IDENTITY,
    val contrast: Float = 0f,
    lift: FloatArray = floatArrayOf(0f, 0f, 0f),
    gain: FloatArray = floatArrayOf(1f, 1f, 1f),
    gamma: FloatArray = floatArrayOf(1f, 1f, 1f),
    val grain: Float = 0f,
    val vignette: Float = 0f
) {
    private val lift = lift.copyOf()
    private val gain = gain.copyOf()
    private val gamma = gamma.copyOf()

    /** Row-major 3×3 matrix: the look's channel mix followed by its saturation. */
    val matrix: FloatArray = multiply(saturationMatrix(saturation), mix)

    /** 256 curve outputs per channel (red, green, blue) in 0..1, sampled at i / 255. */
    val curves: Array<FloatArray> = Array(3) { channel -> FloatArray(LUT_SIZE) { curve(channel, it / 255f) } }

    init {
        require(mix.size == 9 && lift.size == 3 && gain.size == 3 && gamma.size == 3) { "A film look needs a 3×3 mix and three values per channel." }
        require(contrast > -1f) { "Contrast must stay above −1." }
        require(this.gamma.all { it > 0f }) { "Gamma must be positive." }
        require(grain in 0f..1f && vignette in 0f..1f) { "Grain and vignette run from 0 to 1." }
    }

    /** The tone curve of [channel] (0 red, 1 green, 2 blue) at [value]; out-of-range inputs are clamped. */
    fun curve(channel: Int, value: Float): Float {
        val t = value.coerceIn(0f, 1f).pow(gamma[channel])
        return lift[channel] + (gain[channel] - lift[channel]) * sCurve(t, 1f + contrast)
    }

    /** Maps one opaque ARGB colour through the mix and the curves; alpha is kept. */
    fun mapColor(argb: Int): Int {
        val out = FloatArray(3)
        mapRgb(((argb shr 16) and 0xFF) / 255f, ((argb shr 8) and 0xFF) / 255f, (argb and 0xFF) / 255f, out)
        return (argb and ALPHA_MASK) or (toByte(out[0]) shl 16) or (toByte(out[1]) shl 8) or toByte(out[2])
    }

    /** Writes the looked-up red, green and blue (0..1) of an input colour into [out]. */
    fun mapRgb(red: Float, green: Float, blue: Float, out: FloatArray) {
        for (row in 0 until 3) {
            val mixed = matrix[row * 3] * red + matrix[row * 3 + 1] * green + matrix[row * 3 + 2] * blue
            out[row] = lookup(curves[row], mixed)
        }
    }

    /** Brightness multiplier at a point whose distance from the centre is [distance] half-diagonals (corners are 1). */
    fun vignetteAt(distance: Float): Float {
        val edge = ((distance - VIGNETTE_START) / (1f - VIGNETTE_START)).coerceIn(0f, 1f)
        return 1f - vignette * edge * edge * (3f - 2f * edge)
    }

    /** How far grain noise in −1..1 moves a pixel of [luma]; strongest in the midtones, as on film. */
    fun grainDelta(noise: Float, luma: Float): Float = noise * grain * GRAIN_AMPLITUDE * (1f - MIDTONE_BIAS * abs(2f * luma.coerceIn(0f, 1f) - 1f))

    companion object {
        const val LUT_SIZE = 256
        private const val ALPHA_MASK = -0x1000000
        private const val VIGNETTE_START = 0.4f
        private const val GRAIN_AMPLITUDE = 0.11f
        private const val MIDTONE_BIAS = 0.6f
        private val LUMA = floatArrayOf(0.2126f, 0.7152f, 0.0722f)
        val IDENTITY = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)

        /** Distance of pixel ([x], [y]) from the centre of a [width]×[height] image, in half-diagonals. */
        fun centreDistance(x: Float, y: Float, width: Float, height: Float): Float {
            val dx = x - width / 2f
            val dy = y - height / 2f
            return sqrt((dx * dx + dy * dy) / (width * width / 4f + height * height / 4f))
        }

        fun luma(red: Float, green: Float, blue: Float) = LUMA[0] * red + LUMA[1] * green + LUMA[2] * blue

        /** Linear interpolation into a 256-entry curve, so preview (GPU-filtered) and photo agree between steps. */
        fun lookup(curve: FloatArray, value: Float): Float {
            val position = value.coerceIn(0f, 1f) * (curve.size - 1)
            val low = position.toInt().coerceAtMost(curve.size - 2)
            val fraction = position - low
            return curve[low] + (curve[low + 1] - curve[low]) * fraction
        }

        fun toByte(value: Float): Int = (value.coerceIn(0f, 1f) * 255f).roundToInt()

        private fun sCurve(t: Float, power: Float): Float = if (t < 0.5f) 0.5f * (2f * t).pow(power) else 1f - 0.5f * (2f - 2f * t).pow(power)

        private fun saturationMatrix(saturation: Float) = FloatArray(9) { index ->
            val row = index / 3
            val column = index % 3
            (1f - saturation) * LUMA[column] + if (row == column) saturation else 0f
        }

        private fun multiply(a: FloatArray, b: FloatArray) = FloatArray(9) { index ->
            val row = index / 3
            val column = index % 3
            (0 until 3).sumOf { (a[row * 3 + it] * b[it * 3 + column]).toDouble() }.toFloat()
        }
    }
}

/**
 * T-34: the film rolls in the picker, in display order. Names are generic. Colour comes from a 33³ LUT resampled
 * from the RawTherapee Film Simulation Collection (CC BY-SA 4.0, see assets/film_luts/LICENSE.md) when [fromAsset];
 * Cinema 500T has no source there and bakes its hand-tuned [look] into a LUT instead. [look] always supplies grain
 * and vignette.
 */
enum class FilmStock(val id: String, private val fromAsset: Boolean, val look: FilmLook) {
    WARM_400("warm_400", true, FilmLook(grain = 0.25f, vignette = 0.12f)),
    VIVID_SLIDE_50("vivid_slide_50", true, FilmLook(grain = 0.1f, vignette = 0.25f)),
    COOL_CHROME_100("cool_chrome_100", true, FilmLook(grain = 0.15f, vignette = 0.1f)),
    FADED_INSTANT("faded_instant", true, FilmLook(grain = 0.3f, vignette = 0.45f)),
    CINEMA_500T(
        "cinema_500t",
        false,
        FilmLook(
            saturation = 1.05f,
            contrast = 0.2f,
            lift = floatArrayOf(0f, 0.05f, 0.08f),
            gain = floatArrayOf(1f, 0.95f, 0.84f),
            gamma = floatArrayOf(0.95f, 1f, 1.08f),
            grain = 0.3f,
            vignette = 0.2f
        )
    ),
    CLASSIC_BW_400("classic_bw_400", true, FilmLook(grain = 0.35f, vignette = 0.2f)),
    HARD_BW_3200("hard_bw_3200", true, FilmLook(grain = 0.7f, vignette = 0.3f));

    /** The LUT strip in app assets, or null when the colour is built from [look]. */
    val asset: String? get() = if (fromAsset) "film_luts/$id.png" else null

    companion object {
        fun fromId(id: String?): FilmStock? = entries.firstOrNull { it.id == id }
    }
}

/** T-34: film grain as smooth value noise: a hashed lattice, bilinearly interpolated. Values run from −1 to 1. */
object FilmGrain {
    /** Lattice cells across the short side of the frame, for both the preview tile and the saved photo. */
    const val CELLS_ACROSS = 360f

    fun lattice(x: Int, y: Int, seed: Int): Float {
        var h = x * 374_761_393 + y * 668_265_263 + seed * 1_442_695_041
        h = (h xor (h ushr 13)) * 1_274_126_177
        h = h xor (h ushr 16)
        return (h and 0xFFFF) / 32_767.5f - 1f
    }

    fun sample(x: Float, y: Float, seed: Int): Float {
        val x0 = kotlin.math.floor(x).toInt()
        val y0 = kotlin.math.floor(y).toInt()
        val fx = x - x0
        val fy = y - y0
        val top = lattice(x0, y0, seed) + (lattice(x0 + 1, y0, seed) - lattice(x0, y0, seed)) * fx
        val bottom = lattice(x0, y0 + 1, seed) + (lattice(x0 + 1, y0 + 1, seed) - lattice(x0, y0 + 1, seed)) * fx
        return top + (bottom - top) * fy
    }
}
