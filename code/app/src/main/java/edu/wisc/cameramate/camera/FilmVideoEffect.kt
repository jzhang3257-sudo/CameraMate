/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.camera

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import androidx.camera.core.CameraEffect
import androidx.camera.core.SurfaceOutput
import androidx.camera.core.SurfaceProcessor
import androidx.camera.core.SurfaceRequest
import androidx.core.util.Consumer
import edu.wisc.cameramate.image.FilmGrain
import edu.wisc.cameramate.image.FilmLook
import edu.wisc.cameramate.image.FilmLuts
import edu.wisc.cameramate.image.FilmStock
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.Executor
import kotlin.random.Random

/**
 * T-39: draws the chosen film roll into Video mode's frames, so the preview and the recorded video both show it.
 * The colour is the film's 3D LUT, looked up as on the photo preview (bilinear inside two blue slices of the strip,
 * then mixed along blue); the vignette and grain follow [FilmLook] as the saved photo does, with the grain moving
 * every frame. It is one OpenGL pass on its own thread between the camera and both outputs; with no film it copies
 * the frame. Changing [film] needs no rebind, so it can change while recording.
 */
internal class FilmVideoEffect private constructor(private val processor: FilmSurfaceProcessor) :
    CameraEffect(PREVIEW or VIDEO_CAPTURE, processor.executor, processor, Consumer { Log.w(TAG, "Film effect failed", it) }) {

    constructor(context: Context) : this(FilmSurfaceProcessor(context.applicationContext))

    var film: FilmStock?
        get() = processor.film
        set(value) {
            processor.film = value
        }

    /** Ends the OpenGL thread; the effect cannot be bound again. */
    fun release() = processor.release()

    private companion object {
        const val TAG = "CameraMate"
    }
}

private class FilmSurfaceProcessor(private val context: Context) : SurfaceProcessor, SurfaceTexture.OnFrameAvailableListener {
    private val thread = HandlerThread("FilmVideoEffect").apply { start() }
    private val handler = Handler(thread.looper)
    val executor = Executor { handler.post(it) }

    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var config: EGLConfig? = null
    private var idleSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var program = 0
    private var lutTexture = 0
    private var grainTexture = 0

    private class Input(val texture: Int, val surfaceTexture: SurfaceTexture, val surface: Surface)
    private class Target(val surface: EGLSurface)

    private var input: Input? = null
    private val outputs = LinkedHashMap<SurfaceOutput, Target>()
    private val textureMatrix = FloatArray(16)
    private val outputMatrix = FloatArray(16)
    private var released = false

    // What the shader draws, set on the OpenGL thread from [film].
    private var lutSize = 0f
    private var vignette = 0f
    private var grain = 0f
    private var loaded: FilmStock? = null

    @Volatile
    var film: FilmStock? = null
        set(value) {
            field = value
            handler.post { if (program != 0) load(value) }
        }

    override fun onInputSurface(request: SurfaceRequest) {
        if (released || !setUp()) {
            request.willNotProvideSurface()
            return
        }
        val texture = IntArray(1).also { GLES20.glGenTextures(1, it, 0) }[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        val surfaceTexture = SurfaceTexture(texture)
        surfaceTexture.setDefaultBufferSize(request.resolution.width, request.resolution.height)
        val surface = Surface(surfaceTexture)
        val next = Input(texture, surfaceTexture, surface)
        surfaceTexture.setOnFrameAvailableListener(this, handler)
        input = next
        request.provideSurface(surface, executor) {
            surfaceTexture.setOnFrameAvailableListener(null)
            surfaceTexture.release()
            surface.release()
            if (input === next) input = null
            if (makeIdleCurrent()) GLES20.glDeleteTextures(1, intArrayOf(texture), 0)
        }
    }

    override fun onOutputSurface(output: SurfaceOutput) {
        if (released || !setUp()) {
            output.close()
            return
        }
        val surface = output.getSurface(executor) { event ->
            if (event.eventCode == SurfaceOutput.Event.EVENT_REQUEST_CLOSE) closeOutput(output)
        }
        val window = EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0)
        if (window == null || window == EGL14.EGL_NO_SURFACE) {
            Log.w(TAG, "No EGL surface for a film output: 0x${Integer.toHexString(EGL14.eglGetError())}")
            output.close()
            return
        }
        outputs[output] = Target(window)
    }

    private fun closeOutput(output: SurfaceOutput) {
        outputs.remove(output)?.let { EGL14.eglDestroySurface(display, it.surface) }
        output.close()
    }

    override fun onFrameAvailable(surfaceTexture: SurfaceTexture) {
        val current = input
        if (released || current == null || current.surfaceTexture !== surfaceTexture || !makeIdleCurrent()) return
        surfaceTexture.updateTexImage()
        surfaceTexture.getTransformMatrix(textureMatrix)
        val grainOffsetX = Random.nextFloat()
        val grainOffsetY = Random.nextFloat()
        for ((output, target) in outputs) {
            if (!EGL14.eglMakeCurrent(display, target.surface, target.surface, eglContext)) continue
            val size = IntArray(2)
            EGL14.eglQuerySurface(display, target.surface, EGL14.EGL_WIDTH, size, 0)
            EGL14.eglQuerySurface(display, target.surface, EGL14.EGL_HEIGHT, size, 1)
            if (size[0] <= 0 || size[1] <= 0) continue
            output.updateTransformMatrix(outputMatrix, textureMatrix)
            draw(current.texture, size[0], size[1], grainOffsetX, grainOffsetY)
            EGLExt.eglPresentationTimeANDROID(display, target.surface, surfaceTexture.timestamp)
            EGL14.eglSwapBuffers(display, target.surface)
        }
    }

    private fun draw(texture: Int, width: Int, height: Int, grainOffsetX: Float, grainOffsetY: Float) {
        GLES20.glViewport(0, 0, width, height)
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture)
        GLES20.glUniform1i(uniform("uCamera"), 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lutTexture)
        GLES20.glUniform1i(uniform("uLut"), 1)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE2)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, grainTexture)
        GLES20.glUniform1i(uniform("uGrain"), 2)
        GLES20.glUniformMatrix4fv(uniform("uTexMatrix"), 1, false, outputMatrix, 0)
        GLES20.glUniform1f(uniform("uLutSize"), lutSize)
        GLES20.glUniform1f(uniform("uVignette"), vignette)
        GLES20.glUniform1f(uniform("uGrainStrength"), grain)
        GLES20.glUniform2f(uniform("uSize"), width.toFloat(), height.toFloat())
        GLES20.glUniform1f(uniform("uCell"), minOf(width, height) / FilmGrain.CELLS_ACROSS)
        GLES20.glUniform2f(uniform("uGrainOffset"), grainOffsetX, grainOffsetY)
        val position = GLES20.glGetAttribLocation(program, "aPosition")
        val coordinate = GLES20.glGetAttribLocation(program, "aTexCoord")
        GLES20.glEnableVertexAttribArray(position)
        GLES20.glVertexAttribPointer(position, 2, GLES20.GL_FLOAT, false, 0, QUAD.position(0))
        GLES20.glEnableVertexAttribArray(coordinate)
        GLES20.glVertexAttribPointer(coordinate, 2, GLES20.GL_FLOAT, false, 0, TEXTURE.position(0))
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(position)
        GLES20.glDisableVertexAttribArray(coordinate)
    }

    private val uniforms = HashMap<String, Int>()
    private fun uniform(name: String): Int = uniforms.getOrPut(name) { GLES20.glGetUniformLocation(program, name) }

    /** Loads [stock]'s LUT strip and look on the OpenGL thread; null draws the camera's own colours. */
    private fun load(stock: FilmStock?) {
        if (stock == loaded && lutTexture != 0) return
        loaded = stock
        val look = stock?.look
        vignette = look?.vignette ?: 0f
        grain = look?.grain ?: 0f
        if (stock == null || !makeIdleCurrent()) {
            lutSize = 0f
            return
        }
        val lut = runCatching { FilmLuts.get(context, stock) }.getOrElse {
            Log.w(TAG, "Film LUT for ${stock.id} could not be read", it)
            lutSize = 0f
            return
        }
        val strip = FilmLuts.bitmap(lut)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lutTexture)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, strip, 0)
        strip.recycle()
        lutSize = lut.size.toFloat()
    }

    /** Makes the EGL context, the shader and the LUT and grain textures once; false if this phone cannot. */
    private fun setUp(): Boolean {
        if (program != 0) return makeIdleCurrent()
        return try {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            val version = IntArray(2)
            check(EGL14.eglInitialize(display, version, 0, version, 1)) { "eglInitialize failed" }
            val attributes = intArrayOf(
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
                EGL_RECORDABLE_ANDROID, 1,
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val count = IntArray(1)
            check(EGL14.eglChooseConfig(display, attributes, 0, configs, 0, 1, count, 0) && count[0] > 0) { "No EGL config" }
            config = configs[0]
            eglContext = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
            check(eglContext != EGL14.EGL_NO_CONTEXT) { "No EGL context" }
            idleSurface = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
            check(makeIdleCurrent()) { "eglMakeCurrent failed" }
            program = link(VERTEX, FRAGMENT)
            lutTexture = texture2d(GLES20.GL_CLAMP_TO_EDGE)
            grainTexture = texture2d(GLES20.GL_REPEAT)
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_LUMINANCE, GRAIN_TILE, GRAIN_TILE, 0, GLES20.GL_LUMINANCE, GLES20.GL_UNSIGNED_BYTE, grainTile())
            loaded = null
            load(film)
            true
        } catch (failure: RuntimeException) {
            Log.w(TAG, "Film effect cannot start", failure)
            false
        }
    }

    private fun makeIdleCurrent(): Boolean =
        idleSurface != EGL14.EGL_NO_SURFACE && EGL14.eglMakeCurrent(display, idleSurface, idleSurface, eglContext)

    private fun texture2d(wrap: Int): Int {
        val id = IntArray(1).also { GLES20.glGenTextures(1, it, 0) }[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, wrap)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, wrap)
        return id
    }

    /** The photo's grain lattice (noise −1..1 stored as 0..255), one value per cell; linear filtering interpolates it. */
    private fun grainTile(): ByteBuffer {
        val seed = Random.nextInt()
        val bytes = ByteBuffer.allocateDirect(GRAIN_TILE * GRAIN_TILE)
        for (y in 0 until GRAIN_TILE) {
            for (x in 0 until GRAIN_TILE) bytes.put(FilmLook.toByte((FilmGrain.lattice(x, y, seed) + 1f) / 2f).toByte())
        }
        return bytes.also { it.position(0) }
    }

    private fun link(vertex: String, fragment: String): Int {
        val id = GLES20.glCreateProgram()
        GLES20.glAttachShader(id, compile(GLES20.GL_VERTEX_SHADER, vertex))
        GLES20.glAttachShader(id, compile(GLES20.GL_FRAGMENT_SHADER, fragment))
        GLES20.glLinkProgram(id)
        val status = IntArray(1)
        GLES20.glGetProgramiv(id, GLES20.GL_LINK_STATUS, status, 0)
        check(status[0] == GLES20.GL_TRUE) { "Film shader did not link: ${GLES20.glGetProgramInfoLog(id)}" }
        return id
    }

    private fun compile(type: Int, source: String): Int {
        val id = GLES20.glCreateShader(type)
        GLES20.glShaderSource(id, source)
        GLES20.glCompileShader(id)
        val status = IntArray(1)
        GLES20.glGetShaderiv(id, GLES20.GL_COMPILE_STATUS, status, 0)
        check(status[0] == GLES20.GL_TRUE) { "Film shader did not compile: ${GLES20.glGetShaderInfoLog(id)}" }
        return id
    }

    fun release() {
        handler.post {
            released = true
            outputs.keys.toList().forEach(::closeOutput)
            input?.let {
                it.surfaceTexture.setOnFrameAvailableListener(null)
                it.surfaceTexture.release()
                it.surface.release()
            }
            input = null
            if (display != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                if (idleSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, idleSurface)
                if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, eglContext)
                EGL14.eglReleaseThread()
                EGL14.eglTerminate(display)
            }
            idleSurface = EGL14.EGL_NO_SURFACE
            eglContext = EGL14.EGL_NO_CONTEXT
            display = EGL14.EGL_NO_DISPLAY
            program = 0
            thread.quitSafely()
        }
    }

    private companion object {
        const val TAG = "CameraMate"
        const val EGL_RECORDABLE_ANDROID = 0x3142
        const val GRAIN_TILE = 128

        val QUAD: FloatBuffer = floats(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
        val TEXTURE: FloatBuffer = floats(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)

        fun floats(vararg values: Float): FloatBuffer =
            ByteBuffer.allocateDirect(values.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(values).also { it.position(0) }

        const val VERTEX = """
            attribute vec4 aPosition;
            attribute vec4 aTexCoord;
            uniform mat4 uTexMatrix;
            varying vec2 vTexCoord;
            varying vec2 vPos;
            void main() {
                gl_Position = aPosition;
                vTexCoord = (uTexMatrix * aTexCoord).xy;
                vPos = aPosition.xy;
            }
        """

        // The same order as FilmProcessor: LUT colour, then each channel times the vignette plus the grain, whose
        // strength depends on the graded pixel's luma.
        const val FRAGMENT = """
            #extension GL_OES_EGL_image_external : require
            precision highp float;
            uniform samplerExternalOES uCamera;
            uniform sampler2D uLut;
            uniform sampler2D uGrain;
            uniform float uLutSize;
            uniform float uVignette;
            uniform float uGrainStrength;
            uniform vec2 uSize;
            uniform float uCell;
            uniform vec2 uGrainOffset;
            varying vec2 vTexCoord;
            varying vec2 vPos;
            void main() {
                vec3 c = clamp(texture2D(uCamera, vTexCoord).rgb, 0.0, 1.0);
                if (uLutSize > 1.5) {
                    float n = uLutSize;
                    vec3 v = c * (n - 1.0);
                    float b0 = min(floor(v.b), n - 2.0);
                    float f = v.b - b0;
                    vec2 rg = vec2(v.r + 0.5, v.g + 0.5);
                    vec3 low = texture2D(uLut, vec2((b0 * n + rg.x) / (n * n), rg.y / n)).rgb;
                    vec3 high = texture2D(uLut, vec2(((b0 + 1.0) * n + rg.x) / (n * n), rg.y / n)).rgb;
                    c = mix(low, high, f);
                }
                float shade = 1.0;
                if (uVignette > 0.0) {
                    float d = length(vPos * uSize) / length(uSize);
                    float edge = clamp((d - 0.4) / 0.6, 0.0, 1.0);
                    shade = 1.0 - uVignette * edge * edge * (3.0 - 2.0 * edge);
                }
                float grain = 0.0;
                if (uGrainStrength > 0.0) {
                    float noise = texture2D(uGrain, gl_FragCoord.xy / (uCell * 128.0) + uGrainOffset).r * 2.0 - 1.0;
                    float luma = clamp(dot(c, vec3(0.2126, 0.7152, 0.0722)), 0.0, 1.0);
                    grain = noise * uGrainStrength * 0.11 * (1.0 - 0.6 * abs(2.0 * luma - 1.0));
                }
                gl_FragColor = vec4(clamp(c * shade + grain, 0.0, 1.0), 1.0);
            }
        """
    }
}
