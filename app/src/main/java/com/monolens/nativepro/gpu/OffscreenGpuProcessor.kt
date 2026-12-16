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
import com.monolens.nativepro.model.AspectFrameMath
import com.monolens.nativepro.model.AspectRatioMode
import com.monolens.nativepro.model.BwFilters
import com.monolens.nativepro.model.FilterSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Processes full-resolution still images (up to 12.5 MP+) on an offscreen OpenGL ES 3.0 Pbuffer
 * using the exact same fragment shader & 16-bit tone LUT as the live viewfinder.
 */
object OffscreenGpuProcessor {

    suspend fun processFile(
        sourceFile: File,
        settings: FilterSettings,
        aspectMode: AspectRatioMode? = null,
        enhancedJpeg: Boolean = true
    ): Pair<Bitmap, Bitmap?> = withContext(Dispatchers.Default) {
        val rawBmp = decodeWithExifOrientation(sourceFile)
            ?: throw IllegalStateException("DECODE_FAILED")
        val croppedRaw = if (aspectMode != null) {
            cropBitmapToAspect(rawBmp, aspectMode).also { cropped ->
                if (cropped !== rawBmp) rawBmp.recycle()
            }
        } else {
            rawBmp
        }
        try {
            val processed = processBitmap(croppedRaw, settings, enhancedJpeg)
            processed to croppedRaw
        } catch (t: Throwable) {
            croppedRaw.recycle()
            throw t
        }
    }

    suspend fun processBitmapOnly(
        sourceBitmap: Bitmap,
        settings: FilterSettings,
        aspectMode: AspectRatioMode? = null,
        enhancedJpeg: Boolean = true
    ): Bitmap = withContext(Dispatchers.Default) {
        val targetSrc = if (aspectMode != null) cropBitmapToAspect(sourceBitmap, aspectMode) else sourceBitmap
        try {
            processBitmap(targetSrc, settings, enhancedJpeg)
        } finally {
            if (targetSrc !== sourceBitmap) {
                targetSrc.recycle()
            }
        }
    }

    private fun cropBitmapToAspect(src: Bitmap, mode: AspectRatioMode): Bitmap {
        val sw = src.width
        val sh = src.height
        if (sw <= 1 || sh <= 1) return src
        val targetAspect = AspectFrameMath.outputAspectFor(mode, sw, sh)
        val srcAspect = sw.toFloat() / sh.toFloat()
        if (abs(srcAspect - targetAspect) < 0.01f) return src

        val cropW: Int
        val cropH: Int
        if (srcAspect > targetAspect) {
            cropH = sh
            cropW = (sh * targetAspect).roundToInt().coerceIn(2, sw)
        } else {
            cropW = sw
            cropH = (sw / targetAspect).roundToInt().coerceIn(2, sh)
        }
        val left = ((sw - cropW) / 2).coerceIn(0, sw - cropW)
        val top = ((sh - cropH) / 2).coerceIn(0, sh - cropH)
        return Bitmap.createBitmap(src, left, top, cropW, cropH)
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

    private fun processBitmap(src: Bitmap, settings: FilterSettings, enhancedJpeg: Boolean = true): Bitmap {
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
                EGL14.EGL_WIDTH, 1,
                EGL14.EGL_HEIGHT, 1,
                EGL14.EGL_NONE
            )
            eglSurface = EGL14.eglCreatePbufferSurface(display, config, surfaceAttribs, 0)
            if (eglSurface == EGL14.EGL_NO_SURFACE) throw IllegalStateException("EGL_NO_SURFACE")

            EGL14.eglMakeCurrent(display, eglSurface, eglSurface, eglContext)

            val maxTexArr = IntArray(1)
            GLES30.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, maxTexArr, 0)
            val maxTex = maxTexArr[0].coerceAtLeast(4096)
            if (w > maxTex || h > maxTex) {
                throw IllegalStateException("BITMAP_EXCEEDS_MAX_TEX_${maxTex}")
            }

            val fboIds = IntArray(1)
            val fboTexIds = IntArray(1)
            GLES30.glGenFramebuffers(1, fboIds, 0)
            GLES30.glGenTextures(1, fboTexIds, 0)
            val fbo = fboIds[0]
            val fboTex = fboTexIds[0]
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, fboTex)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D,
                0,
                GLES30.GL_RGBA8,
                w,
                h,
                0,
                GLES30.GL_RGBA,
                GLES30.GL_UNSIGNED_BYTE,
                null
            )
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
            GLES30.glFramebufferTexture2D(
                GLES30.GL_FRAMEBUFFER,
                GLES30.GL_COLOR_ATTACHMENT0,
                GLES30.GL_TEXTURE_2D,
                fboTex,
                0
            )
            if (GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) != GLES30.GL_FRAMEBUFFER_COMPLETE) {
                throw IllegalStateException("FBO_INCOMPLETE")
            }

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

            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
            GLES30.glViewport(0, 0, w, h)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            GLES30.glUseProgram(prog)

            val identity = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
            val (wr, wg, wb) = BwFilters.getWeights(settings.colorFilter)
            val filterMode = BwFilters.getShaderMode(settings.colorFilter)

            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, srcTex)
            GLES30.glUniform1i(GLES30.glGetUniformLocation(prog, "uCamTex"), 0)

            GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, lutTex)
            GLES30.glUniform1i(GLES30.glGetUniformLocation(prog, "uLutTex"), 1)

            GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(prog, "uCamMatrix"), 1, false, identity, 0)
            GLES30.glUniform3f(GLES30.glGetUniformLocation(prog, "uChannelWeights"), wr, wg, wb)
            GLES30.glUniform1i(GLES30.glGetUniformLocation(prog, "uFilterMode"), filterMode)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(prog, "uGrain"), settings.grain)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(prog, "uVignette"), settings.vignette)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(prog, "uIrWoodBoost"), settings.irWoodBoost)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(prog, "uViewAspect"), w.toFloat() / h.toFloat())
            GLES30.glUniform1f(GLES30.glGetUniformLocation(prog, "uSeed"), ((System.currentTimeMillis() and 0xFFFFL) or 1L).toFloat())
            GLES30.glUniform1i(GLES30.glGetUniformLocation(prog, "uPeakingEnabled"), 0)
            GLES30.glUniform1i(GLES30.glGetUniformLocation(prog, "uZebrasEnabled"), 0)
            GLES30.glUniform1i(GLES30.glGetUniformLocation(prog, "uPassthrough"), 0)
            GLES30.glUniform1i(GLES30.glGetUniformLocation(prog, "uEnhancedJpeg"), if (enhancedJpeg) 1 else 0)
            GLES30.glUniform2f(GLES30.glGetUniformLocation(prog, "uTexelStep"), 1.0f / w.toFloat(), 1.0f / h.toFloat())

            MonoShaders.bindQuadAttributes()
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
            GLES30.glFinish()

            val buf = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
            GLES30.glReadPixels(0, 0, w, h, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buf)
            buf.rewind()
            val outBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            outBmp.copyPixelsFromBuffer(buf)

            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glDeleteTextures(1, intArrayOf(srcTex), 0)
            GLES30.glDeleteTextures(1, intArrayOf(lutTex), 0)
            GLES30.glDeleteTextures(1, intArrayOf(fboTex), 0)
            GLES30.glDeleteFramebuffers(1, intArrayOf(fbo), 0)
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
