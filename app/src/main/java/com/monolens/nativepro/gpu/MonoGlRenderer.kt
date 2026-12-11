package com.monolens.nativepro.gpu

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import com.monolens.nativepro.math.CurveMath
import com.monolens.nativepro.model.AspectFrameMath
import com.monolens.nativepro.model.AspectRatioMode
import com.monolens.nativepro.model.BwFilters
import com.monolens.nativepro.model.FilterSettings
import com.monolens.nativepro.model.PeakingColorId
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentLinkedQueue
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.max
import kotlin.math.roundToInt

class MonoGlRenderer(
    private val onRequestRender: () -> Unit,
    private val onSurfaceTextureReady: (SurfaceTexture) -> Unit
) : GLSurfaceView.Renderer {

    private data class SnapshotRequest(
        val includeOriginalColor: Boolean,
        val highResScale: Float,
        val onResult: (bw: Bitmap, original: Bitmap?) -> Unit
    )

    private var programId = 0
    private var oesTexId = 0
    private var lutTexId = 0
    private var surfaceTexture: SurfaceTexture? = null

    private var uCamMatrixLoc = -1
    private var uCamTexLoc = -1
    private var uLutTexLoc = -1
    private var uChannelWeightsLoc = -1
    private var uFilterModeLoc = -1
    private var uGrainLoc = -1
    private var uVignetteLoc = -1
    private var uIrWoodBoostLoc = -1
    private var uViewAspectLoc = -1
    private var uSeedLoc = -1
    private var uPeakingEnabledLoc = -1
    private var uPeakThresholdLoc = -1
    private var uPeakColorLoc = -1
    private var uPeakAlphaLoc = -1
    private var uZebrasEnabledLoc = -1
    private var uPassthroughLoc = -1
    private var uTexelStepLoc = -1

    private val stMatrix = FloatArray(16)
    private val camMatrix = FloatArray(16)
    private val workMatrix = FloatArray(16)

    @Volatile
    private var filterSettings = FilterSettings()

    @Volatile
    private var lutDirty = true

    @Volatile
    private var packedLutBytes = CurveMath.packLutRgba8(CurveMath.generateFloatLut1024(filterSettings))

    @Volatile
    private var peakingEnabled = true

    @Volatile
    private var peakingColor = PeakingColorId.YELLOW

    @Volatile
    private var peakingIntensity = 55f

    @Volatile
    private var peakingSensitivity = 55f

    @Volatile
    private var zebrasEnabled = false

    @Volatile
    private var viewWidth = 1080

    @Volatile
    private var viewHeight = 1440

    @Volatile
    private var streamWidth = 1920

    @Volatile
    private var streamHeight = 1440

    @Volatile
    private var cameraRotationDeg = 90

    @Volatile
    private var sensorOrientationDeg = 90

    @Volatile
    private var displayRotationDeg = 0

    @Volatile
    private var isFrontCamera = false

    @Volatile
    private var softwareZoom = 1.0f

    @Volatile
    private var frameAvailable = false

    @Volatile
    private var aspectRatioMode = AspectRatioMode.RATIO_4_3

    @Volatile
    private var isDeviceLandscape = false

    @Volatile
    private var topInsetPx = 0

    @Volatile
    private var bottomInsetPx = 0

    private val pendingSnapshots = ConcurrentLinkedQueue<SnapshotRequest>()

    fun updateFilterSettings(settings: FilterSettings, precomputedFloatLut1024: FloatArray? = null) {
        filterSettings = settings
        val floatLut = precomputedFloatLut1024 ?: CurveMath.generateFloatLut1024(settings)
        packedLutBytes = CurveMath.packLutRgba8(floatLut)
        lutDirty = true
        onRequestRender()
    }

    fun updateFraming(
        mode: AspectRatioMode,
        isLandscape: Boolean,
        topInset: Int,
        bottomInset: Int
    ) {
        aspectRatioMode = mode
        isDeviceLandscape = isLandscape
        topInsetPx = topInset.coerceAtLeast(0)
        bottomInsetPx = bottomInset.coerceAtLeast(0)
        onRequestRender()
    }

    fun updateAssist(
        peaking: Boolean,
        color: PeakingColorId,
        intensity: Float,
        sensitivity: Float,
        zebras: Boolean
    ) {
        peakingEnabled = peaking
        peakingColor = color
        peakingIntensity = intensity
        peakingSensitivity = sensitivity
        zebrasEnabled = zebras
        onRequestRender()
    }

    fun updateStreamGeometry(
        bufferW: Int,
        bufferH: Int,
        rotationDegrees: Int,
        sensorOrientDegrees: Int,
        displayDegrees: Int,
        isFront: Boolean
    ) {
        streamWidth = bufferW.coerceAtLeast(1)
        streamHeight = bufferH.coerceAtLeast(1)
        cameraRotationDeg = ((rotationDegrees % 360) + 360) % 360
        sensorOrientationDeg = ((sensorOrientDegrees % 360) + 360) % 360
        displayRotationDeg = ((displayDegrees % 360) + 360) % 360
        isFrontCamera = isFront
        onRequestRender()
    }

    fun updateSoftwareZoom(zoom: Float) {
        softwareZoom = zoom.coerceIn(1.0f, 10.0f)
        onRequestRender()
    }

    fun requestSnapshot(
        includeOriginalColor: Boolean,
        highResScale: Float = 1.0f,
        onResult: (bw: Bitmap, original: Bitmap?) -> Unit
    ) {
        pendingSnapshots.add(SnapshotRequest(includeOriginalColor, highResScale, onResult))
        onRequestRender()
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        surfaceTexture?.release()
        surfaceTexture = null
        GLES30.glClearColor(0f, 0f, 0f, 1f)
        programId = MonoShaders.compileProgram(
            MonoShaders.VERTEX_SHADER,
            MonoShaders.LIVE_OES_FRAGMENT_SHADER
        )

        uCamMatrixLoc = GLES30.glGetUniformLocation(programId, "uCamMatrix")
        uCamTexLoc = GLES30.glGetUniformLocation(programId, "uCamTex")
        uLutTexLoc = GLES30.glGetUniformLocation(programId, "uLutTex")
        uChannelWeightsLoc = GLES30.glGetUniformLocation(programId, "uChannelWeights")
        uFilterModeLoc = GLES30.glGetUniformLocation(programId, "uFilterMode")
        uGrainLoc = GLES30.glGetUniformLocation(programId, "uGrain")
        uVignetteLoc = GLES30.glGetUniformLocation(programId, "uVignette")
        uIrWoodBoostLoc = GLES30.glGetUniformLocation(programId, "uIrWoodBoost")
        uViewAspectLoc = GLES30.glGetUniformLocation(programId, "uViewAspect")
        uSeedLoc = GLES30.glGetUniformLocation(programId, "uSeed")
        uPeakingEnabledLoc = GLES30.glGetUniformLocation(programId, "uPeakingEnabled")
        uPeakThresholdLoc = GLES30.glGetUniformLocation(programId, "uPeakThreshold")
        uPeakColorLoc = GLES30.glGetUniformLocation(programId, "uPeakColor")
        uPeakAlphaLoc = GLES30.glGetUniformLocation(programId, "uPeakAlpha")
        uZebrasEnabledLoc = GLES30.glGetUniformLocation(programId, "uZebrasEnabled")
        uPassthroughLoc = GLES30.glGetUniformLocation(programId, "uPassthrough")
        uTexelStepLoc = GLES30.glGetUniformLocation(programId, "uTexelStep")

        val texIds = IntArray(1)
        GLES30.glGenTextures(1, texIds, 0)
        oesTexId = texIds[0]
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexId)
        GLES30.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES30.GL_TEXTURE_MIN_FILTER,
            GLES30.GL_LINEAR
        )
        GLES30.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES30.GL_TEXTURE_MAG_FILTER,
            GLES30.GL_LINEAR
        )
        GLES30.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES30.GL_TEXTURE_WRAP_S,
            GLES30.GL_CLAMP_TO_EDGE
        )
        GLES30.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES30.GL_TEXTURE_WRAP_T,
            GLES30.GL_CLAMP_TO_EDGE
        )
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 0)

        lutTexId = MonoShaders.createLutTexture(packedLutBytes, CurveMath.GPU_LUT_SIZE)
        lutDirty = false

        val st = SurfaceTexture(oesTexId)
        st.setOnFrameAvailableListener {
            frameAvailable = true
            onRequestRender()
        }
        surfaceTexture = st
        onSurfaceTextureReady(st)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewWidth = width.coerceAtLeast(1)
        viewHeight = height.coerceAtLeast(1)
        GLES30.glViewport(0, 0, viewWidth, viewHeight)
    }

    override fun onDrawFrame(gl: GL10?) {
        val st = surfaceTexture ?: return
        if (frameAvailable) {
            frameAvailable = false
            st.updateTexImage()
        }
        st.getTransformMatrix(stMatrix)

        if (lutDirty) {
            MonoShaders.updateLutTexture(lutTexId, packedLutBytes, CurveMath.GPU_LUT_SIZE)
            lutDirty = false
        }

        // Handle any queued GPU snapshot requests using an offscreen FBO before drawing to screen
        while (pendingSnapshots.isNotEmpty()) {
            val req = pendingSnapshots.poll() ?: break
            val snapPair = renderSnapshotFbo(req.includeOriginalColor, req.highResScale)
            req.onResult(snapPair.first, snapPair.second)
        }

        val frame = AspectFrameMath.computeScreenFrame(
            containerW = viewWidth,
            containerH = viewHeight,
            topInsetPx = topInsetPx,
            bottomInsetPx = bottomInsetPx,
            mode = aspectRatioMode,
            isLandscape = isDeviceLandscape
        )
        val glY = (viewHeight - (frame.top + frame.height)).coerceAtLeast(0)

        // Clear full screen surface to pure black so matte surround outside active aspect frame is crisp
        GLES30.glViewport(0, 0, viewWidth, viewHeight)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)

        drawScene(
            vpX = frame.left,
            vpY = glY,
            targetW = frame.width,
            targetH = frame.height,
            clearTarget = false,
            passthrough = false,
            disableOverlays = false
        )
    }

    private fun drawScene(
        vpX: Int,
        vpY: Int,
        targetW: Int,
        targetH: Int,
        clearTarget: Boolean,
        passthrough: Boolean,
        disableOverlays: Boolean
    ) {
        GLES30.glViewport(vpX, vpY, targetW, targetH)
        if (clearTarget) {
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        }
        GLES30.glUseProgram(programId)

        buildCamUvMatrix(targetW, targetH, camMatrix)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexId)
        GLES30.glUniform1i(uCamTexLoc, 0)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, lutTexId)
        GLES30.glUniform1i(uLutTexLoc, 1)

        val settings = filterSettings
        val (wr, wg, wb) = BwFilters.getWeights(settings.colorFilter)
        val filterMode = BwFilters.getShaderMode(settings.colorFilter)

        GLES30.glUniformMatrix4fv(uCamMatrixLoc, 1, false, camMatrix, 0)
        GLES30.glUniform3f(uChannelWeightsLoc, wr, wg, wb)
        GLES30.glUniform1i(uFilterModeLoc, filterMode)
        GLES30.glUniform1f(uGrainLoc, settings.grain)
        GLES30.glUniform1f(uVignetteLoc, settings.vignette)
        GLES30.glUniform1f(uIrWoodBoostLoc, settings.irWoodBoost)
        GLES30.glUniform1f(uViewAspectLoc, targetW.toFloat() / targetH.toFloat())
        GLES30.glUniform1f(uSeedLoc, ((System.currentTimeMillis() and 0xFFFFL) or 1L).toFloat())

        val showPeak = !disableOverlays && peakingEnabled
        val showZebras = !disableOverlays && zebrasEnabled
        GLES30.glUniform1i(uPeakingEnabledLoc, if (showPeak) 1 else 0)
        GLES30.glUniform1f(uPeakThresholdLoc, MonoShaders.computePeakThresholdSq(peakingSensitivity))
        GLES30.glUniform3f(uPeakColorLoc, peakingColor.r, peakingColor.g, peakingColor.b)
        GLES30.glUniform1f(uPeakAlphaLoc, MonoShaders.computePeakAlpha(peakingIntensity))
        GLES30.glUniform1i(uZebrasEnabledLoc, if (showZebras) 1 else 0)
        GLES30.glUniform1i(uPassthroughLoc, if (passthrough) 1 else 0)
        GLES30.glUniform2f(uTexelStepLoc, 1.5f / streamWidth.toFloat(), 1.5f / streamHeight.toFloat())

        MonoShaders.bindQuadAttributes()
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)

        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
    }

    private fun buildCamUvMatrix(targetW: Int, targetH: Int, out: FloatArray) {
        val swapped = cameraRotationDeg == 90 || cameraRotationDeg == 270
        val uprightW = (if (swapped) streamHeight else streamWidth).toFloat()
        val uprightH = (if (swapped) streamWidth else streamHeight).toFloat()
        val imgAspect = uprightW / uprightH
        val viewAspect = targetW.toFloat() / targetH.toFloat()

        var cropScaleX = 1f
        var cropScaleY = 1f
        if (imgAspect > viewAspect) {
            cropScaleX = viewAspect / imgAspect
        } else {
            cropScaleY = imgAspect / viewAspect
        }
        cropScaleX /= softwareZoom
        cropScaleY /= softwareZoom

        // Camera2 SurfaceTexture on Android normally embeds SENSOR_ORIENTATION in stMatrix
        // via BufferQueue transform (leaving off-diagonal terms non-zero for 90/270 sensors).
        // Inspect the 2x2 linear part of stMatrix so we neither double-rotate nor double-mirror.
        val stHas90or270 = kotlin.math.abs(stMatrix[1]) > 0.5f && kotlin.math.abs(stMatrix[4]) > 0.5f
        val stHas180 = kotlin.math.abs(stMatrix[0]) > 0.5f && stMatrix[0] < 0f && stMatrix[5] > 0f
        val stHandledSensor = when (sensorOrientationDeg) {
            90, 270 -> stHas90or270
            180 -> stHas180
            else -> true
        }
        val extraRotDeg = if (stHandledSensor) -displayRotationDeg.toFloat() else cameraRotationDeg.toFloat()

        // Determinant of upper-left 2x2: standard Y-flip (+ any pure rotation) has det < 0;
        // if BufferQueue already mirrored horizontally for front camera, det > 0.
        val det = stMatrix[0] * stMatrix[5] - stMatrix[1] * stMatrix[4]
        val needMirrorX = isFrontCamera && det < 0f

        Matrix.setIdentityM(workMatrix, 0)
        Matrix.translateM(workMatrix, 0, 0.5f, 0.5f, 0f)
        if (extraRotDeg != 0f) {
            Matrix.rotateM(workMatrix, 0, extraRotDeg, 0f, 0f, 1f)
        }
        Matrix.scaleM(
            workMatrix,
            0,
            if (needMirrorX) -cropScaleX else cropScaleX,
            cropScaleY,
            1f
        )
        Matrix.translateM(workMatrix, 0, -0.5f, -0.5f, 0f)

        Matrix.multiplyMM(out, 0, stMatrix, 0, workMatrix, 0)
    }

    private fun renderSnapshotFbo(includeOriginalColor: Boolean, scale: Float): Pair<Bitmap, Bitmap?> {
        val frame = AspectFrameMath.computeScreenFrame(
            containerW = viewWidth,
            containerH = viewHeight,
            topInsetPx = topInsetPx,
            bottomInsetPx = bottomInsetPx,
            mode = aspectRatioMode,
            isLandscape = isDeviceLandscape
        )
        var outW = (frame.width * scale).roundToInt().coerceAtLeast(2)
        var outH = (frame.height * scale).roundToInt().coerceAtLeast(2)
        val maxSide = max(outW, outH)
        if (maxSide < 320) {
            val up = 320f / maxSide.toFloat()
            outW = (outW * up).roundToInt().coerceAtLeast(2)
            outH = (outH * up).roundToInt().coerceAtLeast(2)
        }

        val fboIds = IntArray(1)
        val texIds = IntArray(1)
        GLES30.glGenFramebuffers(1, fboIds, 0)
        GLES30.glGenTextures(1, texIds, 0)
        val fbo = fboIds[0]
        val tex = texIds[0]

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D,
            0,
            GLES30.GL_RGBA,
            outW,
            outH,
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
            tex,
            0
        )

        drawScene(0, 0, outW, outH, clearTarget = true, passthrough = false, disableOverlays = true)
        val bwBmp = readFboBitmap(outW, outH)

        var origBmp: Bitmap? = null
        if (includeOriginalColor) {
            drawScene(0, 0, outW, outH, clearTarget = true, passthrough = true, disableOverlays = true)
            origBmp = readFboBitmap(outW, outH)
        }

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, viewWidth, viewHeight)
        GLES30.glDeleteTextures(1, texIds, 0)
        GLES30.glDeleteFramebuffers(1, fboIds, 0)

        return bwBmp to origBmp
    }

    private fun readFboBitmap(w: Int, h: Int): Bitmap {
        val buf = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
        GLES30.glReadPixels(0, 0, w, h, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buf)
        buf.rewind()
        val flipped = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        flipped.copyPixelsFromBuffer(buf)
        val m = android.graphics.Matrix().apply { postScale(1f, -1f, w / 2f, h / 2f) }
        val upright = Bitmap.createBitmap(flipped, 0, 0, w, h, m, false)
        if (upright !== flipped) flipped.recycle()
        return upright
    }

    fun release() {
        surfaceTexture?.release()
        surfaceTexture = null
        if (oesTexId != 0) {
            GLES30.glDeleteTextures(1, intArrayOf(oesTexId), 0)
            oesTexId = 0
        }
        if (lutTexId != 0) {
            GLES30.glDeleteTextures(1, intArrayOf(lutTexId), 0)
            lutTexId = 0
        }
        if (programId != 0) {
            GLES30.glDeleteProgram(programId)
            programId = 0
        }
    }
}
