package com.vistaar.tv

import android.graphics.Bitmap
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES20 as GL
import android.opengl.GLUtils
import android.os.Handler
import android.os.HandlerThread
import android.view.PixelCopy
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Copies only the decoder's Surface. View hierarchy, window overlays and system UI are not inputs. */
internal class VideoSurfaceCapture(
    private val source: Surface, private val encoder: Surface,
    private val width: Int, private val height: Int, private val onFailure: () -> Unit,
) {
    private val thread = HandlerThread("Vistaar video capture").apply { start() }
    private val handler = Handler(thread.looper)
    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var image: Bitmap? = null
    private var program = 0
    private var texture = 0
    private var copying = false
    private var stopped = false
    private var failedFrames = 0
    private var afterStop: (() -> Unit)? = null
    private val vertices = ByteBuffer.allocateDirect(16 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
        put(floatArrayOf(-1f,-1f,0f,1f, 1f,-1f,1f,1f, -1f,1f,0f,0f, 1f,1f,1f,0f)); position(0)
    }

    fun start() { handler.post { runCatching { initialize(); capture() }.onFailure { onFailure() } } }

    fun stop(done: () -> Unit) {
        handler.post {
            stopped = true; afterStop = done
            if (!copying) release()
        }
    }

    private fun initialize() {
        image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        check(eglDisplay != EGL14.EGL_NO_DISPLAY && EGL14.eglInitialize(eglDisplay, null, 0, null, 0))
        val attrs = intArrayOf(EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
            0x3142, 1, EGL14.EGL_NONE) // EGL_RECORDABLE_ANDROID
        val config = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        check(EGL14.eglChooseConfig(eglDisplay, attrs, 0, config, 0, 1, count, 0) && count[0] > 0)
        eglContext = EGL14.eglCreateContext(eglDisplay, config[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, config[0], encoder, intArrayOf(EGL14.EGL_NONE), 0)
        check(eglSurface != EGL14.EGL_NO_SURFACE && EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext))
        val vertex = compile(GL.GL_VERTEX_SHADER, "attribute vec2 pos; attribute vec2 uv; varying vec2 tex; void main(){tex=uv;gl_Position=vec4(pos,0.,1.);}")
        val fragment = compile(GL.GL_FRAGMENT_SHADER, "precision mediump float; uniform sampler2D frame; varying vec2 tex; void main(){gl_FragColor=texture2D(frame,tex);}")
        program = GL.glCreateProgram()
        GL.glAttachShader(program, vertex); GL.glAttachShader(program, fragment); GL.glLinkProgram(program)
        GL.glDeleteShader(vertex); GL.glDeleteShader(fragment)
        val linked = IntArray(1); GL.glGetProgramiv(program, GL.GL_LINK_STATUS, linked, 0); check(linked[0] == GL.GL_TRUE)
        GL.glUseProgram(program)
        val names = IntArray(1); GL.glGenTextures(1, names, 0); texture = names[0]
        GL.glBindTexture(GL.GL_TEXTURE_2D, texture)
        GL.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_MIN_FILTER, GL.GL_LINEAR)
        GL.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_MAG_FILTER, GL.GL_LINEAR)
        GL.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_WRAP_S, GL.GL_CLAMP_TO_EDGE)
        GL.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_WRAP_T, GL.GL_CLAMP_TO_EDGE)
        GL.glUniform1i(GL.glGetUniformLocation(program, "frame"), 0)
        val pos = GL.glGetAttribLocation(program, "pos"); val uv = GL.glGetAttribLocation(program, "uv")
        vertices.position(0); GL.glVertexAttribPointer(pos, 2, GL.GL_FLOAT, false, 16, vertices); GL.glEnableVertexAttribArray(pos)
        vertices.position(2); GL.glVertexAttribPointer(uv, 2, GL.GL_FLOAT, false, 16, vertices); GL.glEnableVertexAttribArray(uv)
        GL.glViewport(0, 0, width, height)
    }

    private fun compile(type: Int, code: String): Int {
        val shader = GL.glCreateShader(type)
        GL.glShaderSource(shader, code); GL.glCompileShader(shader)
        val status = IntArray(1); GL.glGetShaderiv(shader, GL.GL_COMPILE_STATUS, status, 0); check(status[0] == GL.GL_TRUE)
        return shader
    }

    private fun capture() {
        if (stopped) return
        if (!source.isValid) { onFailure(); return }
        val startedAt = android.os.SystemClock.uptimeMillis()
        val frame = checkNotNull(image)
        copying = true
        try {
            PixelCopy.request(source, frame, { result ->
                copying = false
                if (stopped) release()
                else if (result == PixelCopy.SUCCESS) {
                    failedFrames = 0
                    runCatching {
                        GLUtils.texImage2D(GL.GL_TEXTURE_2D, 0, frame, 0)
                        GL.glDrawArrays(GL.GL_TRIANGLE_STRIP, 0, 4)
                        EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurface, System.nanoTime())
                        check(EGL14.eglSwapBuffers(eglDisplay, eglSurface))
                        handler.postAtTime(::capture, startedAt + 42)
                    }.onFailure { onFailure() }
                } else if (result == PixelCopy.ERROR_SOURCE_INVALID || ++failedFrames >= 12) onFailure()
                else handler.postDelayed(::capture, 80)
            }, handler)
        } catch (_: IllegalArgumentException) { copying = false; onFailure() }
    }

    private fun release() {
        handler.removeCallbacksAndMessages(null)
        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            if (program != 0) GL.glDeleteProgram(program)
            if (texture != 0) GL.glDeleteTextures(1, intArrayOf(texture), 0)
            EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(eglDisplay, eglSurface)
            if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(eglDisplay, eglContext)
            EGL14.eglReleaseThread(); EGL14.eglTerminate(eglDisplay)
        }
        image?.recycle(); image = null
        thread.quitSafely(); afterStop?.invoke(); afterStop = null
    }
}
