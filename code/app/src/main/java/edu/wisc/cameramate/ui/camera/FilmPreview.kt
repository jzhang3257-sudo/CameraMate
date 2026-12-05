/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.ui.camera

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.view.TextureView
import android.view.View
import androidx.annotation.RequiresApi
import androidx.camera.view.PreviewView
import edu.wisc.cameramate.image.FilmGrain
import edu.wisc.cameramate.image.FilmLook
import edu.wisc.cameramate.image.FilmLut
import edu.wisc.cameramate.image.FilmLuts
import edu.wisc.cameramate.image.FilmStock
import kotlin.math.abs
import kotlin.random.Random

/**
 * T-34: draws the film colour on the live preview. Android 13+ runs a 3D LUT lookup (trilinear: bilinear inside two
 * blue slices of the strip, then a mix along blue) in a shader on the preview TextureView; older phones get
 * [FilmLut.linearMatrix] as a colour filter. Scoring reads the TextureView bitmap, which never includes this effect.
 */
internal class FilmPreviewEffect(private val preview: PreviewView) {
    private var applied: FilmStock? = null
    private var target: TextureView? = null

    init {
        preview.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> refresh() }
    }

    var film: FilmStock? = null
        set(value) {
            field = value
            refresh()
        }

    private fun refresh() {
        val texture = (0 until preview.childCount).map { preview.getChildAt(it) }.filterIsInstance<TextureView>().firstOrNull()
        if (texture === target && film == applied) return
        target?.takeIf { it !== texture }?.let { clear(it) }
        target = texture
        applied = film
        val view = texture ?: return
        val lut = film?.let { FilmLuts.get(preview.context, it) }
        when {
            lut == null -> clear(view)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> view.setRenderEffect(shaderEffect(lut))
            else -> view.setLayerPaint(Paint().apply { colorFilter = ColorMatrixColorFilter(lut.linearMatrix()) })
        }
    }

    private fun clear(view: TextureView) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) view.setRenderEffect(null)
        view.setLayerPaint(null)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun shaderEffect(lut: FilmLut): RenderEffect {
        val shader = RuntimeShader(SHADER)
        shader.setFloatUniform("size", lut.size.toFloat())
        val strip = BitmapShader(FilmLuts.bitmap(lut), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        strip.filterMode = BitmapShader.FILTER_MODE_LINEAR
        shader.setInputShader("lut", strip)
        return RenderEffect.createRuntimeShaderEffect(shader, "content")
    }

    private companion object {
        // Red and green are filtered by the GPU inside one size×size slice (sampled at texel centres, so slices never
        // bleed); blue picks the two neighbouring slices and is mixed here.
        const val SHADER = """
            uniform shader content;
            uniform shader lut;
            uniform float size;
            half4 main(float2 p) {
                half4 c = content.eval(p);
                float a = max(float(c.a), 0.0001);
                float3 v = clamp(float3(c.rgb) / a, 0.0, 1.0) * (size - 1.0);
                float b0 = min(floor(v.b), size - 2.0);
                float f = v.b - b0;
                float2 rg = float2(v.r + 0.5, v.g + 0.5);
                float3 low = float3(lut.eval(float2(b0 * size + rg.x, rg.y)).rgb);
                float3 high = float3(lut.eval(float2((b0 + 1.0) * size + rg.x, rg.y)).rgb);
                return half4(half3(mix(low, high, f)) * c.a, c.a);
            }
        """
    }
}

/**
 * T-34: the film's vignette and moving grain over the viewfinder window, matching what [FilmLook] bakes
 * into the saved photo. Grain is a tile of the same value noise, shifted every frame.
 */
internal class FilmOverlayView(context: android.content.Context) : View(context) {
    private val vignettePaint = Paint()
    private val grainPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val grainMatrix = Matrix()
    private var grainTile: Bitmap? = null

    var film: FilmStock? = null
        set(value) {
            if (field == value) return
            field = value
            grainTile = value?.look?.takeIf { it.grain > 0f }?.let(::tile)
            // One shader per tile; each frame only moves it, so the moving grain allocates nothing (T-36).
            grainPaint.shader = grainTile?.let { BitmapShader(it, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT) }
            updateVignette()
            invalidate()
        }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateVignette()
    }

    private fun updateVignette() {
        val look = film?.look
        val empty = width == 0 || height == 0
        if (look == null || look.vignette <= 0f || empty) {
            vignettePaint.shader = null
            return
        }
        val stops = FloatArray(VIGNETTE_STOPS) { it / (VIGNETTE_STOPS - 1f) }
        val colors = IntArray(VIGNETTE_STOPS) { Color.argb(FilmLook.toByte(1f - look.vignetteAt(stops[it])), 0, 0, 0) }
        val radius = kotlin.math.hypot(width / 2f, height / 2f)
        vignettePaint.shader = RadialGradient(width / 2f, height / 2f, radius, colors, stops, Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (film == null) return
        if (vignettePaint.shader != null) canvas.drawPaint(vignettePaint)
        val tile = grainTile ?: return
        val cell = minOf(width, height) / FilmGrain.CELLS_ACROSS
        grainMatrix.setScale(cell, cell)
        grainMatrix.postTranslate(Random.nextFloat() * tile.width * cell, Random.nextFloat() * tile.height * cell)
        grainPaint.shader?.setLocalMatrix(grainMatrix)
        canvas.drawPaint(grainPaint)
        postInvalidateDelayed(GRAIN_FRAME_MS)
    }

    /** One grain cell per pixel; white or black with alpha |noise| · strength, tiled seamlessly. */
    private fun tile(look: FilmLook): Bitmap {
        val seed = Random.nextInt()
        val colors = IntArray(TILE * TILE) { index ->
            val x = index % TILE
            val y = index / TILE
            val noise = FilmGrain.lattice(x, y, seed)
            val alpha = FilmLook.toByte(abs(look.grainDelta(noise, 0.5f)))
            if (noise >= 0f) Color.argb(alpha, 255, 255, 255) else Color.argb(alpha, 0, 0, 0)
        }
        return Bitmap.createBitmap(colors, TILE, TILE, Bitmap.Config.ARGB_8888)
    }

    private companion object {
        const val TILE = 128
        const val VIGNETTE_STOPS = 12
        const val GRAIN_FRAME_MS = 42L
    }
}
