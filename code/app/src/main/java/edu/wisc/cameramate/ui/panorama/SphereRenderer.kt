/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.ui.panorama

import android.graphics.Bitmap
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import androidx.core.graphics.scale
import edu.wisc.cameramate.domain.logic.SphereMesh
import edu.wisc.cameramate.domain.logic.SphereViewState
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Draws a 360° photo on the inside of a sphere (T-20) with OpenGL ES 2.0. The photo is kept by the caller so it can
 * be uploaded again when the GL context is recreated; the view comes from [state], read under its lock.
 *
 * A walk-through (T-25) also sets [next], seen through [nextState] and faded in by [nextAlpha] over the photo, and calls
 * [promoteNext] when the step is done, which makes it the photo without uploading it again.
 */
class SphereRenderer(private val state: SphereViewState, private val nextState: SphereViewState = SphereViewState()) : GLSurfaceView.Renderer {
    private val mesh = SphereMesh.build()
    private val positions: FloatBuffer = floats(mesh.positions)
    private val uvs: FloatBuffer = floats(mesh.uvs)
    private val indices: ShortBuffer = ByteBuffer.allocateDirect(mesh.indices.size * 2).order(ByteOrder.nativeOrder()).asShortBuffer()
        .apply { put(mesh.indices); position(0) }

    @Volatile
    var photo: Bitmap? = null
        set(value) {
            field = value
            uploaded = false
        }

    @Volatile
    private var uploaded = false
    private var program = 0
    private var texture = 0
    private var aspect = 1f

    @Volatile
    var next: Bitmap? = null
        set(value) {
            field = value
            nextUploaded = false
        }

    /** Opacity of [next], 0 to 1. */
    @Volatile
    var nextAlpha = 0f

    @Volatile
    private var nextUploaded = false
    private var nextTexture = 0

    @Volatile
    private var promote = false

    /** Makes [next] the photo on the next frame, without uploading it again. */
    fun promoteNext() {
        promote = true
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        program = link(VERTEX_SHADER, FRAGMENT_SHADER)
        val ids = IntArray(2)
        GLES20.glGenTextures(2, ids, 0)
        texture = ids[0]
        nextTexture = ids[1]
        // A new context has no textures, so the photos must be uploaded again.
        uploaded = false
        nextUploaded = false
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        aspect = width.toFloat() / height.coerceAtLeast(1)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        if (promote) {
            if (!nextUploaded) nextUploaded = upload(next, nextTexture)
            val t = texture
            texture = nextTexture
            nextTexture = t
            photo = next
            uploaded = nextUploaded
            next = null
            nextAlpha = 0f
            promote = false
        }
        if (!uploaded) uploaded = upload(photo, texture)
        if (!uploaded) return
        draw(texture, synchronized(state) { state.mvp(aspect) }, 1f)
        val alpha = nextAlpha
        if (next != null && alpha > 0f) {
            if (!nextUploaded) nextUploaded = upload(next, nextTexture)
            if (nextUploaded) {
                GLES20.glEnable(GLES20.GL_BLEND)
                GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
                draw(nextTexture, synchronized(nextState) { nextState.mvp(aspect) }, alpha)
                GLES20.glDisable(GLES20.GL_BLEND)
            }
        }
    }

    private fun draw(textureId: Int, mvp: FloatArray, alpha: Float) {
        GLES20.glUseProgram(program)
        val position = GLES20.glGetAttribLocation(program, "aPosition")
        val uv = GLES20.glGetAttribLocation(program, "aUv")
        GLES20.glEnableVertexAttribArray(position)
        GLES20.glVertexAttribPointer(position, 3, GLES20.GL_FLOAT, false, 0, positions)
        GLES20.glEnableVertexAttribArray(uv)
        GLES20.glVertexAttribPointer(uv, 2, GLES20.GL_FLOAT, false, 0, uvs)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "uMvp"), 1, false, mvp, 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uPhoto"), 0)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uAlpha"), alpha)
        GLES20.glDrawElements(GLES20.GL_TRIANGLES, mesh.indices.size, GLES20.GL_UNSIGNED_SHORT, indices)
        GLES20.glDisableVertexAttribArray(position)
        GLES20.glDisableVertexAttribArray(uv)
    }

    /** Uploads [bitmap] into texture [textureId]; false when there is nothing to upload yet. */
    private fun upload(bitmap: Bitmap?, textureId: Int): Boolean {
        if (bitmap == null || bitmap.isRecycled) return false
        val max = IntArray(1).also { GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, it, 0) }[0].coerceAtLeast(1024)
        // Keep within the GPU's texture limit; the photo's sides are powers of two, so halving keeps mipmaps possible.
        var w = bitmap.width
        var h = bitmap.height
        while (w > max || h > max) {
            w /= 2
            h /= 2
        }
        val source = if (w != bitmap.width) bitmap.scale(w, h) else bitmap
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        val powerOfTwo = (w and (w - 1)) == 0 && (h and (h - 1)) == 0
        GLES20.glTexParameteri(
            GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER,
            if (powerOfTwo) GLES20.GL_LINEAR_MIPMAP_LINEAR else GLES20.GL_LINEAR
        )
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, source, 0)
        if (powerOfTwo) GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D)
        if (source !== bitmap) source.recycle()
        return true
    }

    private fun link(vertex: String, fragment: String): Int {
        val program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, compile(GLES20.GL_VERTEX_SHADER, vertex))
        GLES20.glAttachShader(program, compile(GLES20.GL_FRAGMENT_SHADER, fragment))
        GLES20.glLinkProgram(program)
        val status = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, status, 0)
        check(status[0] == GLES20.GL_TRUE) { "Sphere shader did not link: ${GLES20.glGetProgramInfoLog(program)}" }
        return program
    }

    private fun compile(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        check(status[0] == GLES20.GL_TRUE) { "Sphere shader did not compile: ${GLES20.glGetShaderInfoLog(shader)}" }
        return shader
    }

    private companion object {
        const val VERTEX_SHADER = """
            uniform mat4 uMvp;
            attribute vec3 aPosition;
            attribute vec2 aUv;
            varying vec2 vUv;
            void main() {
                vUv = aUv;
                gl_Position = uMvp * vec4(aPosition, 1.0);
            }
        """
        const val FRAGMENT_SHADER = """
            precision mediump float;
            uniform sampler2D uPhoto;
            uniform float uAlpha;
            varying vec2 vUv;
            void main() {
                gl_FragColor = vec4(texture2D(uPhoto, vUv).rgb, uAlpha);
            }
        """

        fun floats(values: FloatArray): FloatBuffer =
            ByteBuffer.allocateDirect(values.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(values); position(0) }
    }
}
