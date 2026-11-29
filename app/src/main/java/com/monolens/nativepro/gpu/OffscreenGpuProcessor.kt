package com.monolens.nativepro.gpu

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.opengl.GLUtils
import android.opengl.Matrix
import androidx.exifinterface.media.ExifInterface
import com.monolens.nativepro.math.CurveMath
import com.monolens.nativepro.model.BwFilters
import com.monolens.nativepro.model.FilterSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Processes full-resolution still images (up to 12.5 MP+) on an offscreen OpenGL ES 3.0 Pbuffer
 * using the exact same fragment shader & 16-bit tone LUT as the live viewfinder.
 */
object OffscreenGpuProcessor {

    suspend fun processFile(
        sourceFile: File,
        settings: FilterSettings
    ): Pair<Bitmap, Bitmap?> = withContext(Dispatchers.Default) {
        val rawBmp = decodeWithExifOrientation(sourceFile)
            ?: throw IllegalStateException("DECODE_FAILED")
        try {
            val processed = processBitmap(rawBmp, settings)
            processed to rawBmp
        } catch (t: Throwable) {
            rawBmp.recycle()
            throw t
        }
    }

    suspend fun processBitmapOnly(
        sourceBitmap: Bitmap,
        settings: FilterSettings
    ): Bitmap = withContext(Dispatchers.Default) {
        processBitmap(sourceBitmap, settings)
    }

    fun decodeWithExifOrientation(file: File): Bitmap? {
        val bmp = BitmapFactory.decodeFile(file.absolutePath) ?: return null
        val exif = runCatching { ExifInterface(file.absolutePath) }.getOrNull() ?: return bmp
        val orient = exif.getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL
        )
        val matrix = android.graphics.Matrix()
        when (orient) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            else -> return bmp
        }
        val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true)
        if (rotated !== bmp) bmp.recycle()
        return rotated
    }

    private fun processBitmap(src: Bitmap, settings: FilterSettings): Bitmap {
        val w = src.width
        val h = src.height

        val display: EGLDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (display == EGL14.EGL_NO_DISPLAY) throw IllegalStateException("EGL_NO_DISPLAY")
        val version = IntArray(2)
        if (!EGL14.eglInitialize(display, version, 0, version, 1)) {
            throw IllegalStateException("EGL_INIT_FAILED")
        }

        var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
        var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
        try {
            val configAttribs = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, 0x0040, // EGL_OPENGL_ES3_BIT_KHR
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            EGL14.eglChooseConfig(display, configAttribs, 0, configs, 0, 1, numConfigs, 0)
            val config = configs[0] ?: throw IllegalStateException("EGL_NO_CONFIG")

            val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
            eglContext = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
            if (eglContext == EGL14.EGL_NO_CONTEXT) throw IllegalStateException("EGL_NO_CONTEXT")

            val surfaceAttribs = intArrayOf(
                EGL14.EGL_WIDTH, w,
                EGL14.EGL_HEIGHT, h,
                EGL14.EGL_NONE
            )
            eglSurface = EGL14.eglCreatePbufferSurface(display, config, surfaceAttribs, 0)
            if (eglSurface == EGL14.EGL_NO_SURFACE) throw IllegalStateException("EGL_NO_SURFACE")

            EGL14.eglMakeCurrent(display, eglSurface, eglSurface, eglContext)

            val prog = MonoShaders.compileProgram(
                MonoShaders.VERTEX_SHADER,
                MonoShaders.STILL_2D_FRAGMENT_SHADER
            )
            val srcTexIds = IntArray(1)
            GLES30.glGenTextures(1, srcTexIds, 0)
            val srcTex = srcTexIds[0]
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, srcTex)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, src, 0)

            val packedLut = CurveMath.packLutRgba8(CurveMath.generateFloatLut1024(settings))
            val lutTex = MonoShaders.createLutTexture(packedLut, CurveMath.GPU_LUT_SIZE)

            GLES30.glViewport(0, 0, w, h)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            GLES30.glUseProgram(prog)

            val identity = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
            val (wr, wg, wb) = BwFilters.getWeights(settings.colorFilter)

            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, srcTex)
            GLES30.glUniform1i(GLES30.glGetUniformLocation(prog, "uCamTex"), 0)

            GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, lutTex)
            GLES30.glUniform1i(GLES30.glGetUniformLocation(prog, "uLutTex"), 1)

            GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(prog, "uCamMatrix"), 1, false, identity, 0)
            GLES30.glUniform3f(GLES30.glGetUniformLocation(prog, "uChannelWeights"), wr, wg, wb)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(prog, "uGrain"), settings.grain)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(prog, "uVignette"), settings.vignette)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(prog, "uViewAspect"), w.toFloat() / h.toFloat())
            GLES30.glUniform1f(GLES30.glGetUniformLocation(prog, "uSeed"), ((System.currentTimeMillis() and 0xFFFFL) or 1L).toFloat())
            GLES30.glUniform1i(GLES30.glGetUniformLocation(prog, "uPeakingEnabled"), 0)
            GLES30.glUniform1i(GLES30.glGetUniformLocation(prog, "uZebrasEnabled"), 0)
            GLES30.glUniform1i(GLES30.glGetUniformLocation(prog, "uPassthrough"), 0)

            MonoShaders.bindQuadAttributes()
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
            GLES30.glFinish()

            val buf = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
            GLES30.glReadPixels(0, 0, w, h, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buf)
            buf.rewind()
            val outBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            outBmp.copyPixelsFromBuffer(buf)

            GLES30.glDeleteTextures(1, intArrayOf(srcTex), 0)
            GLES30.glDeleteTextures(1, intArrayOf(lutTex), 0)
            GLES30.glDeleteProgram(prog)
            return outBmp
        } finally {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, eglSurface)
            if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, eglContext)
            EGL14.eglTerminate(display)
        }
    }
}
