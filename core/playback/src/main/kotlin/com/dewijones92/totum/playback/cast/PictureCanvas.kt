package com.dewijones92.totum.playback.cast

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLExt
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/**
 * Where a decoder paints ([input]) and from where the picture goes to an encoder, in another size and in plain light. A
 * film that lies on its side comes upright, for the decoder tells that along with the picture. For one thread.
 */
internal class PictureCanvas(encoder: Surface, private val width: Int, private val height: Int) : AutoCloseable {
    private val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    private val config = initialised()
    private val context = EGL14.eglCreateContext(
        display,
        config,
        EGL14.EGL_NO_CONTEXT,
        intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE),
        0,
    )
    private val window = EGL14.eglCreateWindowSurface(display, config, encoder, intArrayOf(EGL14.EGL_NONE), 0)

    init {
        check(EGL14.eglMakeCurrent(display, window, window, context)) { "no GL: ${EGL14.eglGetError()}" }
    }

    private val name = IntArray(1).also { GLES20.glGenTextures(1, it, 0) }.first()
    private val texture = SurfaceTexture(name)
    private val came = Semaphore(0)
    private val listens = HandlerThread("cast-picture-frames").apply { start() }
    private val placed = FloatArray(MATRIX)
    private var program: Program? = null
    private var rows = 0

    val input = Surface(texture)

    init {
        texture.setOnFrameAvailableListener({ came.release() }, Handler(listens.looper))
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, name)
        listOf(GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_TEXTURE_MAG_FILTER).forEach {
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, it, GLES20.GL_LINEAR)
        }
        listOf(GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_TEXTURE_WRAP_T).forEach {
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, it, GLES20.GL_CLAMP_TO_EDGE)
        }
    }

    fun lightIs(light: PictureLight) {
        program = Program(light)
    }

    /** From now on every other line of a picture that has so many, beginning with the one at the top. */
    fun oneHalfOf(rows: Int) {
        this.rows = rows
    }

    /** Waits for the picture that the decoder was just told to paint. */
    fun takeIn() {
        check(came.tryAcquire(LONGEST_S, TimeUnit.SECONDS)) { "the decoder painted nothing in ${LONGEST_S}s" }
        texture.updateTexImage()
        texture.getTransformMatrix(placed)
    }

    fun takeIn(photo: Bitmap) {
        texture.setDefaultBufferSize(photo.width, photo.height)
        val paper = input.lockCanvas(null)
        paper.drawBitmap(photo, 0f, 0f, null)
        input.unlockCanvasAndPost(paper)
        takeIn()
    }

    /** Sends out what was taken in last, or black where nothing was. */
    fun sendOut(atUs: Long, black: Boolean) {
        GLES20.glViewport(0, 0, width, height)
        if (black) {
            GLES20.glClearColor(0f, 0f, 0f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        } else {
            (program ?: Program(PictureLight.SDR).also { program = it }).draw(placed, rows)
        }
        EGLExt.eglPresentationTimeANDROID(display, window, atUs * NANOS_PER_MICRO)
        check(EGL14.eglSwapBuffers(display, window)) { "the encoder took no picture: ${EGL14.eglGetError()}" }
    }

    override fun close() {
        input.release()
        texture.release()
        listens.quitSafely()
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(display, window)
        EGL14.eglDestroyContext(display, context)
        EGL14.eglReleaseThread()
    }

    private fun initialised(): EGLConfig {
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1)) { "no GL display: ${EGL14.eglGetError()}" }
        val wanted = intArrayOf(
            EGL14.EGL_RED_SIZE, BITS,
            EGL14.EGL_GREEN_SIZE, BITS,
            EGL14.EGL_BLUE_SIZE, BITS,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL_RECORDABLE_ANDROID, 1,
            EGL14.EGL_NONE,
        )
        val found = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        EGL14.eglChooseConfig(display, wanted, 0, found, 0, 1, count, 0)
        return checkNotNull(found.first()) { "no GL that an encoder can read from" }
    }

    private class Program(light: PictureLight) {
        private val id = GLES20.glCreateProgram().also { made ->
            GLES20.glAttachShader(made, compiled(GLES20.GL_VERTEX_SHADER, CORNERS))
            GLES20.glAttachShader(made, compiled(GLES20.GL_FRAGMENT_SHADER, coloursOf(light)))
            GLES20.glLinkProgram(made)
            val linked = IntArray(1).also { GLES20.glGetProgramiv(made, GLES20.GL_LINK_STATUS, it, 0) }
            check(linked.first() == GLES20.GL_TRUE) { "the shaders do not link: ${GLES20.glGetProgramInfoLog(made)}" }
        }
        private val corner = GLES20.glGetAttribLocation(id, "corner")
        private val placed = GLES20.glGetUniformLocation(id, "placed")
        private val taken = GLES20.glGetUniformLocation(id, "rows")

        fun draw(matrix: FloatArray, rows: Int) {
            GLES20.glUseProgram(id)
            GLES20.glUniformMatrix4fv(placed, 1, false, matrix, 0)
            GLES20.glUniform1f(taken, rows.toFloat())
            GLES20.glEnableVertexAttribArray(corner)
            GLES20.glVertexAttribPointer(corner, 2, GLES20.GL_FLOAT, false, 0, WHOLE)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, POINTS)
        }

        private fun compiled(kind: Int, text: String): Int = GLES20.glCreateShader(kind).also {
            GLES20.glShaderSource(it, text)
            GLES20.glCompileShader(it)
            val done = IntArray(1).also { state -> GLES20.glGetShaderiv(it, GLES20.GL_COMPILE_STATUS, state, 0) }
            check(done.first() == GLES20.GL_TRUE) { "a shader does not compile: ${GLES20.glGetShaderInfoLog(it)}" }
        }
    }

    private companion object {
        const val EGL_RECORDABLE_ANDROID = 0x3142
        const val BITS = 8
        const val MATRIX = 16
        const val POINTS = 4
        const val LONGEST_S = 3L
        const val NANOS_PER_MICRO = 1_000L

        val WHOLE: FloatBuffer = floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f).let { corners ->
            ByteBuffer.allocateDirect(corners.size * Float.SIZE_BYTES).order(ByteOrder.nativeOrder())
                .asFloatBuffer().apply { put(corners).flip() }
        }

        const val CORNERS = """
attribute vec2 corner;
varying vec2 at;
void main() {
    gl_Position = vec4(corner * 2.0 - 1.0, 0.0, 1.0);
    at = corner;
}
"""

        /** Counted from below, the line at the top is an odd one. */
        const val HEAD = """
#extension GL_OES_EGL_image_external : require
precision highp float;
uniform samplerExternalOES picture;
uniform mat4 placed;
uniform float rows;
varying vec2 at;
vec3 seen(float y) { return texture2D(picture, (placed * vec4(at.x, y, 0.0, 1.0)).xy).rgb; }
vec3 shown() {
    if (rows < 1.0) return seen(at.y);
    float line = (at.y * rows - 1.5) / 2.0;
    float below = floor(line);
    return mix(seen((below * 2.0 + 1.5) / rows), seen((below * 2.0 + 3.5) / rows), line - below);
}
"""

        const val AS_IT_IS = "void main() { gl_FragColor = vec4(shown(), 1.0); }"

        /** White of a plain TV is 203 nits. What is brighter is pressed together, and dark and middle tones stay. */
        const val MADE_PLAIN = """
void main() {
    vec3 light = nits(clamp(shown(), 0.0, 1.0)) / 203.0;
    vec3 plain = max(vec3(
        dot(light, vec3(1.6605, -0.5876, -0.0728)),
        dot(light, vec3(-0.1246, 1.1329, -0.0083)),
        dot(light, vec3(-0.0182, -0.1006, 1.1187))), 0.0);
    float most = max(max(plain.r, plain.g), max(plain.b, 0.0001));
    float pressed = most < 0.58 ? most : 0.58 + 0.42 * (1.0 - exp((0.58 - most) / 0.42));
    gl_FragColor = vec4(pow(plain * pressed / most, vec3(1.0 / 2.2)), 1.0);
}
"""

        fun coloursOf(light: PictureLight): String =
            HEAD + if (light == PictureLight.SDR) AS_IT_IS else light.shader + MADE_PLAIN
    }
}
