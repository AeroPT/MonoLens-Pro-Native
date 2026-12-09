package com.monolens.nativepro.camera

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureFailure
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.DngCreator
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.StreamConfigurationMap
import android.location.Location
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Range
import android.util.Rational
import android.util.Size
import android.view.Surface
import android.view.WindowManager
import androidx.exifinterface.media.ExifInterface
import com.monolens.nativepro.model.ExposureMode
import com.monolens.nativepro.model.FocusMode
import com.monolens.nativepro.model.LensOption
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class StillCaptureOutput(
    val jpegFile: File,
    val dngFile: File?,
    val width: Int,
    val height: Int,
    val iso: Int,
    val exposureTimeNs: Long,
    val focalLengthMm: Float = 0f,
    val focalLength35mm: Int = 0,
    val aperture: Float = 0f
)

data class ActiveCaptureMetadata(
    val iso: Int,
    val exposureTimeNs: Long,
    val focalLengthMm: Float,
    val focalLength35mm: Int,
    val aperture: Float
)

data class ZslBurstSnapshot(
    val cameraId: String,
    val characteristics: CameraCharacteristics,
    val frames: List<ZslRawFrame>,
    val jpegOrientation: Int,
    val isFront: Boolean,
    val focalLength35mm: Int,
    val zoomRatio: Float
)

class Camera2Controller(
    private val context: Context,
    private val onGeometryChanged: (bufW: Int, bufH: Int, rotDeg: Int, sensorOrient: Int, displayDeg: Int, isFront: Boolean) -> Unit,
    private val onSoftwareZoomChanged: (Float) -> Unit,
    private val onYuvFrameForHistogram: (yBytes: ByteArray, width: Int, height: Int, rowStride: Int, rotDeg: Int, isFront: Boolean) -> Unit,
    private val onTrackingUpdated: (screenX: Float, screenY: Float, confidence: Float) -> Unit,
    private val onAfScanCompleted: (focused: Boolean) -> Unit,
    private val onLiveExposureUpdated: (iso: Int, exposureNs: Long, aperture: Float) -> Unit,
    private val onCameraError: (String) -> Unit
) {
    private val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private var bgThread: HandlerThread? = null
    private var bgHandler: Handler? = null
    private var cbThread: HandlerThread? = null
    private var cbHandler: Handler? = null

    @Volatile
    private var surfaceTexture: SurfaceTexture? = null
    private var previewSurface: Surface? = null
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var jpegReader: ImageReader? = null
    private var rawReader: ImageReader? = null
    private var histReader: ImageReader? = null

    private var currentLens: LensOption? = null
    private var currentChars: CameraCharacteristics? = null
    private var previewSize: Size = Size(1920, 1440)
    private var jpegSize: Size = Size(4032, 3024)
    private var rawSize: Size? = null

    private var zoomRatio = 1.0f
    private var focusMode = FocusMode.CONTINUOUS
    private var focusX = 0.5f
    private var focusY = 0.5f
    private var manualFocusDistance: Float? = null
    private var exposureMode = ExposureMode.AUTO
    private var manualExposureTimeNs = 12_500_000L
    private var manualIso = 200
    private var evComp = 0f

    @Volatile
    private var ettrEvOffset = 0f

    private var includeRawOutput = false

    @Volatile
    private var zslRawMode = false

    @Volatile
    private var zslRepeatingActive = false

    private val zslRingBuffer = ZslRawRingBuffer(ZslRawRingBuffer.DEFAULT_CAPACITY)

    @Volatile
    private var hasSpotFocus = false

    @Volatile
    private var isScanningTapAf = false

    @Volatile
    private var afScanSeq = 0L

    @Volatile
    private var latestAfState = CaptureResult.CONTROL_AF_STATE_INACTIVE

    @Volatile
    private var latestAeState = CaptureResult.CONTROL_AE_STATE_INACTIVE

    @Volatile
    private var latestIso = 0

    @Volatile
    private var latestExposureNs = 0L

    @Volatile
    private var latestFocalMm = 0f

    @Volatile
    private var latestAperture = 0f

    @Volatile
    private var aeLocked = false

    @Volatile
    private var deviceRotationOverrideDeg: Int? = null

    private val isCapturing = AtomicBoolean(false)
    private var lastHistSampleMs = 0L
    private var lastTrackSampleMs = 0L
    private var lastExposureReportMs = 0L
    private var lastReportedIso = -1
    private var lastReportedExpNs = -1L
    private var lastReportedAperture = -1f
    private var lastAfFollowMs = 0L
    private var lastAfBx = 0.5f
    private var lastAfBy = 0.5f
    private var histScratch: ByteArray? = null

    private val objectTracker = VisualObjectTracker()
    private val zoomApplyRunnable = Runnable { applyRepeatingRequest(afAction = AfAction.NONE) }

    private fun reportLiveExposure(result: CaptureResult) {
        result.get(CaptureResult.CONTROL_AF_STATE)?.let { latestAfState = it }
        result.get(CaptureResult.CONTROL_AE_STATE)?.let { latestAeState = it }
        result.get(CaptureResult.SENSOR_SENSITIVITY)?.let { latestIso = it }
        result.get(CaptureResult.SENSOR_EXPOSURE_TIME)?.let { latestExposureNs = it }
        result.get(CaptureResult.LENS_FOCAL_LENGTH)?.let { latestFocalMm = it }
        result.get(CaptureResult.LENS_APERTURE)?.let { latestAperture = it }

        val iso = if (exposureMode == ExposureMode.MANUAL) manualIso else latestIso
        val expNs = if (exposureMode == ExposureMode.MANUAL) manualExposureTimeNs else latestExposureNs
        val aperture = if (latestAperture > 0f) {
            latestAperture
        } else {
            currentChars?.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)?.firstOrNull() ?: 0f
        }
        val now = System.currentTimeMillis()
        val changed = iso != lastReportedIso || expNs != lastReportedExpNs || abs(aperture - lastReportedAperture) > 0.05f
        if ((iso > 0 || expNs > 0L) && (changed && now - lastExposureReportMs >= 120L || lastExposureReportMs == 0L)) {
            lastExposureReportMs = now
            lastReportedIso = iso
            lastReportedExpNs = expNs
            lastReportedAperture = aperture
            onLiveExposureUpdated(iso, expNs, aperture)
        }
    }

    private val baseRepeatingCallback = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(
            session: CameraCaptureSession,
            request: CaptureRequest,
            result: TotalCaptureResult
        ) {
            if (zslRepeatingActive) {
                zslRingBuffer.onCaptureResult(result)
            }
            reportLiveExposure(result)
        }
    }

    fun getActiveCaptureMetadata(): ActiveCaptureMetadata {
        val chars = currentChars
        val lens = currentLens
        val focalMm = if (latestFocalMm > 0f) {
            latestFocalMm
        } else {
            chars?.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: 0f
        }
        val aperture = if (latestAperture > 0f) {
            latestAperture
        } else {
            chars?.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)?.firstOrNull() ?: 0f
        }
        val focal35 = if (lens != null) {
            (lens.baseFocalMm35 * zoomRatio).roundToInt().coerceAtLeast(1)
        } else {
            0
        }
        val iso = if (exposureMode == ExposureMode.MANUAL) {
            manualIso
        } else {
            latestIso.takeIf { it > 0 } ?: manualIso
        }
        val expNs = if (exposureMode == ExposureMode.MANUAL) {
            manualExposureTimeNs
        } else {
            latestExposureNs.takeIf { it > 0L } ?: manualExposureTimeNs
        }
        return ActiveCaptureMetadata(
            iso = iso,
            exposureTimeNs = expNs,
            focalLengthMm = focalMm,
            focalLength35mm = focal35,
            aperture = aperture
        )
    }

    @Volatile
    private var viewAspect = 0.75f

    @Volatile
    private var currentRotDeg = 90

    @Volatile
    private var currentIsFront = false

    @Volatile
    private var currentSoftwareZoom = 1.0f

    fun discoverLenses(): List<LensOption> {
        val ids = runCatching { manager.cameraIdList }.getOrNull() ?: return emptyList()
        val backEntries = mutableListOf<Pair<String, CameraCharacteristics>>()
        var frontEntry: Pair<String, CameraCharacteristics>? = null

        for (id in ids) {
            val chars = runCatching { manager.getCameraCharacteristics(id) }.getOrNull() ?: continue
            val caps = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
            if (!containsInt(caps, CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE)) continue
            val facing = chars.get(CameraCharacteristics.LENS_FACING) ?: continue
            if (facing == CameraCharacteristics.LENS_FACING_BACK) {
                backEntries.add(id to chars)
            } else if (facing == CameraCharacteristics.LENS_FACING_FRONT && frontEntry == null) {
                frontEntry = id to chars
            }
        }

        val result = mutableListOf<LensOption>()
        if (backEntries.isNotEmpty()) {
            // Primary logical/main back camera first
            val mainPair = backEntries.first()
            result.add(buildLensOption(mainPair.first, mainPair.second, isFront = false, roleOverride = "1× MAIN"))

            // Additional distinct back physical/logical cameras (if exposed directly)
            val mainFocal = mainPair.second.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: 0f
            for (idx in 1 until backEntries.size) {
                val (id, chars) = backEntries[idx]
                val focal = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: 0f
                val role = when {
                    mainFocal > 0f && focal > 0f && focal < mainFocal * 0.8f -> "0.7× WIDE"
                    mainFocal > 0f && focal > mainFocal * 1.8f -> "TELE"
                    else -> "LENS ${idx + 1}"
                }
                result.add(buildLensOption(id, chars, isFront = false, roleOverride = role))
            }
        }
        if (frontEntry != null) {
            result.add(buildLensOption(frontEntry.first, frontEntry.second, isFront = true, roleOverride = "FRONT"))
        }
        return result
    }

    private fun buildLensOption(
        cameraId: String,
        chars: CameraCharacteristics,
        isFront: Boolean,
        roleOverride: String
    ): LensOption {
        val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val rawSupported = supportsRaw(chars, map)
        var minZoom = 1.0f
        var maxZoom = 1.0f
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val zr = chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
            if (zr != null) {
                minZoom = zr.lower
                maxZoom = zr.upper
            }
        }
        if (maxZoom <= 1.0f) {
            maxZoom = chars.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM)?.coerceAtLeast(1.0f) ?: 1.0f
        }

        var physicalTeleZoom: Float? = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && !isFront) {
            val baseFocal = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: 0f
            if (baseFocal > 0f) {
                runCatching {
                    for (physId in chars.physicalCameraIds) {
                        val pChars = manager.getCameraCharacteristics(physId)
                        val pFocal = pChars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: 0f
                        if (pFocal > 0f) {
                            val ratio = pFocal / baseFocal
                            if (ratio > 2.2f && ratio <= maxZoom + 0.5f && (physicalTeleZoom == null || ratio > physicalTeleZoom!!)) {
                                physicalTeleZoom = (ratio * 10f).roundToInt() / 10f
                            }
                        }
                    }
                }
            }
        }

        val minFocusObj = chars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE)
        val minFocus = minFocusObj ?: 0f
        val afModes = chars.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)
        val hasAf = (minFocusObj == null || minFocusObj > 0f) &&
            (containsInt(afModes, CameraMetadata.CONTROL_AF_MODE_AUTO) ||
                containsInt(afModes, CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE))

        var baseFocalMm35 = if (isFront) 21 else 24
        val focalLen = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull()
        val physSize = chars.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        if (focalLen != null && focalLen > 0f && physSize != null && physSize.width > 0f && physSize.height > 0f) {
            val diag = hypot(physSize.width.toDouble(), physSize.height.toDouble())
            if (diag > 0.1) {
                val eq35 = (focalLen * (43.2666 / diag)).roundToInt()
                if (eq35 in 10..200) {
                    baseFocalMm35 = eq35
                }
            }
        }

        val isoR = chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
        val expR = chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
        val evR = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
        val evStep = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)?.toFloat() ?: 0.333f

        return LensOption(
            cameraId = cameraId,
            label = roleOverride,
            isFront = isFront,
            isUltraWide = roleOverride.contains("WIDE") || minZoom < 0.95f,
            isTele = roleOverride.contains("TELE") || physicalTeleZoom != null,
            minZoom = minZoom,
            maxZoom = max(maxZoom, 4.0f), // Allow digital zoom up to at least 4x if optical/HAL cap is smaller
            physicalTeleZoom = physicalTeleZoom,
            baseFocalMm35 = baseFocalMm35,
            rawSupported = rawSupported,
            hasAf = hasAf,
            minFocusDistance = minFocus,
            isoRange = if (isoR != null) isoR.lower..isoR.upper else 50..3200,
            exposureRangeNs = if (expR != null) expR.lower..expR.upper else 100_000L..1_000_000_000L,
            evRange = if (evR != null) evR.lower..evR.upper else -6..6,
            evStep = evStep
        )
    }

    fun attachSurfaceTexture(st: SurfaceTexture?) {
        surfaceTexture = st
    }

    fun configureInitialState(
        zoom: Float,
        fMode: FocusMode,
        manualFocusDist: Float?,
        expMode: ExposureMode,
        expNs: Long,
        iso: Int,
        ev: Float,
        aeLock: Boolean = false
    ) {
        zoomRatio = zoom
        focusMode = fMode
        manualFocusDistance = manualFocusDist
        exposureMode = expMode
        manualExposureTimeNs = expNs
        manualIso = iso
        evComp = ev
        aeLocked = aeLock && expMode == ExposureMode.AUTO
    }

    fun start(lens: LensOption, captureDng: Boolean, zslRaw: Boolean = false) {
        zslRawMode = zslRaw && lens.rawSupported
        includeRawOutput = (captureDng || zslRawMode) && lens.rawSupported
        currentLens = lens
        ensureThread()
        bgHandler?.post {
            openInternal(lens)
        }
    }

    fun restartWithRawOption(captureDng: Boolean) {
        restartWithOutputOptions(captureDng = captureDng, zslRaw = zslRawMode)
    }

    fun restartWithOutputOptions(captureDng: Boolean, zslRaw: Boolean) {
        val lens = currentLens ?: return
        val wantZsl = zslRaw && lens.rawSupported
        val wantRaw = (captureDng || wantZsl) && lens.rawSupported
        if (wantRaw == includeRawOutput && wantZsl == zslRawMode) return
        zslRawMode = wantZsl
        includeRawOutput = wantRaw
        bgHandler?.post {
            openInternal(lens)
        }
    }

    fun stop() {
        objectTracker.stop()
        hasSpotFocus = false
        isScanningTapAf = false
        afScanSeq++
        val thread = bgThread
        val h = bgHandler
        val cThread = cbThread
        if (h != null && thread != null && thread.isAlive) {
            val latch = CountDownLatch(1)
            h.post {
                closeCameraSync()
                latch.countDown()
            }
            runCatching { latch.await(1500, TimeUnit.MILLISECONDS) }
            thread.quitSafely()
        } else {
            closeCameraSync()
        }
        cThread?.quitSafely()
        bgThread = null
        bgHandler = null
        cbThread = null
        cbHandler = null
    }

    fun updateViewAspect(width: Int, height: Int) {
        if (width > 0 && height > 0) {
            viewAspect = width.toFloat() / height.toFloat()
        }
    }

    fun updateZoom(newZoom: Float) {
        val lens = currentLens ?: return
        val clamped = newZoom.coerceIn(lens.minZoom, lens.maxZoom)
        if (abs(clamped - zoomRatio) < 0.003f) return
        val prevZoom = zoomRatio
        zoomRatio = clamped
        // If user zooms above native hardware maxZoom, pass residual digital zoom to GL shader
        val hwMax = getHardwareMaxZoom()
        val shaderZoom = if (zoomRatio > hwMax) zoomRatio / hwMax else 1.0f
        currentSoftwareZoom = shaderZoom
        onSoftwareZoomChanged(shaderZoom)
        val crossedUwRawBoundary = (includeRawOutput || zslRawMode) &&
            !lens.isFront && lens.minZoom < 0.95f &&
            ((prevZoom < 0.98f) != (clamped < 0.98f))
        if (crossedUwRawBoundary) {
            bgHandler?.removeCallbacks(zoomApplyRunnable)
            bgHandler?.post {
                val active = currentLens ?: return@post
                openInternal(active)
            }
        } else {
            bgHandler?.removeCallbacks(zoomApplyRunnable)
            bgHandler?.post(zoomApplyRunnable)
        }
    }

    fun updateFocus(
        xNorm: Float? = null,
        yNorm: Float? = null,
        mode: FocusMode? = null,
        manualDist: Float? = manualFocusDistance,
        triggerAf: Boolean = false,
        spotActive: Boolean? = null
    ) {
        if (xNorm != null) focusX = xNorm.coerceIn(0.04f, 0.96f)
        if (yNorm != null) focusY = yNorm.coerceIn(0.04f, 0.96f)
        if (mode != null) focusMode = mode
        if (spotActive != null) hasSpotFocus = spotActive
        manualFocusDistance = manualDist

        val action = when {
            manualDist != null -> {
                isScanningTapAf = false
                AfAction.NONE
            }
            triggerAf -> AfAction.SCAN_LOCK
            mode == FocusMode.CONTINUOUS && !hasSpotFocus -> {
                isScanningTapAf = false
                AfAction.CANCEL_TO_CONTINUOUS
            }
            else -> AfAction.NONE
        }
        bgHandler?.post { applyRepeatingRequest(afAction = action) }
    }

    fun startTrackingAtScreen(xNorm: Float, yNorm: Float) {
        val sx = xNorm.coerceIn(0.04f, 0.96f)
        val sy = yNorm.coerceIn(0.04f, 0.96f)
        val (bx, by) = screenToSensorNorm(sx, sy)
        lastAfBx = bx
        lastAfBy = by
        lastAfFollowMs = System.currentTimeMillis()
        focusX = sx
        focusY = sy
        hasSpotFocus = true
        manualFocusDistance = null
        objectTracker.requestStartAtSensorNorm(bx, by)
        bgHandler?.post { applyRepeatingRequest(afAction = AfAction.SCAN_LOCK) }
    }

    fun stopTracking(resetToFullAuto: Boolean = true) {
        objectTracker.stop()
        focusX = 0.5f
        focusY = 0.5f
        hasSpotFocus = false
        isScanningTapAf = false
        afScanSeq++
        if (resetToFullAuto) {
            bgHandler?.post { applyRepeatingRequest(afAction = AfAction.CANCEL_TO_CONTINUOUS) }
        }
    }

    fun updateExposure(
        mode: ExposureMode,
        exposureNs: Long,
        iso: Int,
        ev: Float
    ) {
        exposureMode = mode
        manualExposureTimeNs = exposureNs
        manualIso = iso
        evComp = ev
        if (mode == ExposureMode.MANUAL) {
            aeLocked = false
        }
        bgHandler?.post { applyRepeatingRequest(afAction = AfAction.NONE) }
    }

    fun setAeLock(locked: Boolean) {
        aeLocked = locked && exposureMode == ExposureMode.AUTO
        bgHandler?.post { applyRepeatingRequest(afAction = AfAction.NONE) }
    }

    fun setEttrEvOffset(offsetEv: Float) {
        val lens = currentLens
        val clamped = offsetEv.coerceIn(-2.33f, 1.33f)
        if (lens != null && lens.evStep > 0f) {
            val prevSteps = ((evComp + ettrEvOffset) / lens.evStep).roundToInt()
                .coerceIn(lens.evRange.first, lens.evRange.last)
            val nextSteps = ((evComp + clamped) / lens.evStep).roundToInt()
                .coerceIn(lens.evRange.first, lens.evRange.last)
            ettrEvOffset = clamped
            if (prevSteps == nextSteps) return
        } else {
            if (abs(clamped - ettrEvOffset) < 0.05f) return
            ettrEvOffset = clamped
        }
        if (exposureMode == ExposureMode.AUTO && !aeLocked) {
            bgHandler?.post { applyRepeatingRequest(afAction = AfAction.NONE) }
        }
    }

    fun setDeviceRotationDeg(deg: Int) {
        deviceRotationOverrideDeg = ((deg % 360) + 360) % 360
    }

    fun grabZslRawBurst(
        onSuccess: (ZslBurstSnapshot) -> Unit,
        onError: (Throwable) -> Unit
    ) {
        val h = bgHandler
        if (h == null) {
            onError(IllegalStateException("CAMERA_NOT_READY"))
            return
        }
        h.post {
            try {
                val chars = currentChars ?: throw IllegalStateException("NO_CHARS")
                val lens = currentLens ?: throw IllegalStateException("NO_LENS")
                if (!lens.rawSupported) throw IllegalStateException("RAW_UNSUPPORTED")

                var frames = zslRingBuffer.snapshotBurst(ZslRawRingBuffer.DEFAULT_CAPACITY)
                if (frames.size < 2 && zslRepeatingActive) {
                    // Brief wait right after lens switch so at least 2-3 ZSL frames accumulate
                    var waited = 0
                    while (frames.size < 3 && waited < 400) {
                        Thread.sleep(65)
                        waited += 65
                        frames = zslRingBuffer.snapshotBurst(ZslRawRingBuffer.DEFAULT_CAPACITY)
                    }
                }
                if (frames.isEmpty()) {
                    throw IllegalStateException("ZSL_BUFFER_EMPTY")
                }

                val previewDeg = getDisplayRotationDegrees()
                val captureDeg = deviceRotationOverrideDeg ?: previewDeg
                val jpegOrientation = computeJpegOrientation(chars, captureDeg)
                val focal35 = (lens.baseFocalMm35 * zoomRatio).roundToInt().coerceAtLeast(1)

                onSuccess(
                    ZslBurstSnapshot(
                        cameraId = lens.cameraId,
                        characteristics = chars,
                        frames = frames,
                        jpegOrientation = jpegOrientation,
                        isFront = lens.isFront,
                        focalLength35mm = focal35,
                        zoomRatio = zoomRatio
                    )
                )
            } catch (t: Throwable) {
                onError(t)
            }
        }
    }

    fun ensureFocusSettled(onReady: () -> Unit) {
        val lens = currentLens
        val h = bgHandler
        val cb = cbHandler ?: h
        if (lens == null || !lens.hasAf || manualFocusDistance != null || h == null || cb == null ||
            (!isScanningTapAf && (latestAfState == CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED ||
                latestAfState == CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED))
        ) {
            onReady()
            return
        }
        h.post {
            val dev = cameraDevice
            val session = captureSession
            val pSurf = previewSurface
            val chars = currentChars
            if (dev == null || session == null || pSurf == null || chars == null) {
                onReady()
                return@post
            }
            try {
                val jpegOrientation = computeJpegOrientation(chars, getDisplayRotationDegrees())
                val afRegions = if (hasSpotFocus) {
                    buildTapRegions(chars, focusX, focusY, jpegOrientation, lens.isFront)
                } else {
                    null
                }
                val keepAuto = focusMode == FocusMode.SINGLE_SHOT || isScanningTapAf
                val latch = CountDownLatch(1)
                val done = AtomicBoolean(false)
                val trigFrame = AtomicLong(Long.MAX_VALUE)
                val startMs = System.currentTimeMillis()
                val cbWait = object : CameraCaptureSession.CaptureCallback() {
                    override fun onCaptureCompleted(
                        s: CameraCaptureSession,
                        req: CaptureRequest,
                        res: TotalCaptureResult
                    ) {
                        val af = res.get(CaptureResult.CONTROL_AF_STATE)?.also { latestAfState = it }
                        res.get(CaptureResult.CONTROL_AE_STATE)?.let { latestAeState = it }
                        if (done.get()) return
                        val elapsed = System.currentTimeMillis() - startMs
                        if (res.frameNumber < trigFrame.get() && elapsed <= 350L) return
                        if (af == null ||
                            af == CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED ||
                            af == CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED
                        ) {
                            if (done.compareAndSet(false, true)) latch.countDown()
                        }
                    }
                }
                val rep = dev.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                    addTarget(pSurf)
                    histReader?.surface?.let { addTarget(it) }
                    applyCommonControls(this, chars, lens, afRegions, forceAutoAfMode = keepAuto, isPreviewRequest = true)
                }
                session.setRepeatingRequest(rep.build(), cbWait, cb)
                val trig = dev.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                    addTarget(pSurf)
                    histReader?.surface?.let { addTarget(it) }
                    applyCommonControls(this, chars, lens, afRegions, forceAutoAfMode = keepAuto, isPreviewRequest = true)
                    set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_START)
                }
                session.capture(
                    trig.build(),
                    object : CameraCaptureSession.CaptureCallback() {
                        override fun onCaptureStarted(s: CameraCaptureSession, r: CaptureRequest, ts: Long, fn: Long) {
                            trigFrame.compareAndSet(Long.MAX_VALUE, fn)
                        }
                    },
                    cb
                )
                latch.await(1100, TimeUnit.MILLISECONDS)
                if (focusMode == FocusMode.CONTINUOUS && manualFocusDistance == null) {
                    isScanningTapAf = false
                    applyRepeatingRequest(afAction = AfAction.CANCEL_TO_CONTINUOUS)
                } else {
                    applyRepeatingRequest(afAction = AfAction.NONE)
                }
            } catch (_: Throwable) {
            }
            onReady()
        }
    }

    fun captureFullSensorStill(
        wantRaw: Boolean,
        location: Location? = null,
        onSuccess: (StillCaptureOutput) -> Unit,
        onError: (Throwable) -> Unit
    ) {
        if (!isCapturing.compareAndSet(false, true)) {
            onError(IllegalStateException("CAPTURE_IN_PROGRESS"))
            return
        }
        val h = bgHandler
        val cb = cbHandler ?: h
        if (h == null || cb == null) {
            isCapturing.set(false)
            onError(IllegalStateException("CAMERA_NOT_READY"))
            return
        }

        h.post {
            try {
                val dev = cameraDevice ?: throw IllegalStateException("CAMERA_CLOSED")
                val session = captureSession ?: throw IllegalStateException("SESSION_CLOSED")
                val chars = currentChars ?: throw IllegalStateException("NO_CHARS")
                val lens = currentLens ?: throw IllegalStateException("NO_LENS")
                val jReader = jpegReader ?: throw IllegalStateException("NO_JPEG_READER")
                val rReader = if (wantRaw && lens.rawSupported) rawReader else null

                val jpegLatch = AtomicReference<Image?>()
                val rawLatch = AtomicReference<Image?>()
                val expectedCount = if (rReader != null) 3 else 2
                val doneLatch = CountDownLatch(expectedCount)
                val stillResultRef = AtomicReference<TotalCaptureResult?>()
                val failRef = AtomicReference<String?>()

                jReader.setOnImageAvailableListener({ reader ->
                    val img = reader.acquireLatestImage()
                    if (img != null && jpegLatch.compareAndSet(null, img)) {
                        doneLatch.countDown()
                    } else {
                        img?.close()
                    }
                }, cb)

                rReader?.setOnImageAvailableListener({ reader ->
                    val img = reader.acquireLatestImage()
                    if (img != null && rawLatch.compareAndSet(null, img)) {
                        doneLatch.countDown()
                    } else {
                        img?.close()
                    }
                }, cb)

                val previewDeg = getDisplayRotationDegrees()
                val previewAfOrient = computeJpegOrientation(chars, previewDeg)
                val captureDeg = deviceRotationOverrideDeg ?: previewDeg
                val jpegOrientation = computeJpegOrientation(chars, captureDeg)
                val afRegions = if (hasSpotFocus) {
                    buildTapRegions(chars, focusX, focusY, previewAfOrient, lens.isFront)
                } else {
                    null
                }

                // Wait for AF + AE convergence before firing full-sensor still capture
                val pSurf = previewSurface
                val needAfConverge = lens.hasAf && manualFocusDistance == null &&
                    (isScanningTapAf || latestAfState != CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED)
                val needAeConverge = !aeLocked && exposureMode == ExposureMode.AUTO &&
                    latestAeState != CaptureResult.CONTROL_AE_STATE_CONVERGED &&
                    latestAeState != CaptureResult.CONTROL_AE_STATE_LOCKED

                val keepAutoAfMode = focusMode == FocusMode.SINGLE_SHOT || isScanningTapAf

                if (pSurf != null && (needAfConverge || needAeConverge)) {
                    val convergeLatch = CountDownLatch(1)
                    val converged = AtomicBoolean(false)
                    val trigFrame = AtomicLong(Long.MAX_VALUE)
                    val convergeStartMs = System.currentTimeMillis()

                    val convergeCb = object : CameraCaptureSession.CaptureCallback() {
                        override fun onCaptureCompleted(
                            s: CameraCaptureSession,
                            request: CaptureRequest,
                            result: TotalCaptureResult
                        ) {
                            reportLiveExposure(result)
                            val afState = result.get(CaptureResult.CONTROL_AF_STATE)
                            val aeState = result.get(CaptureResult.CONTROL_AE_STATE)
                            if (converged.get()) return
                            val elapsed = System.currentTimeMillis() - convergeStartMs
                            val afterTrigger = result.frameNumber >= trigFrame.get() || elapsed > 350L
                            if (!afterTrigger) return

                            val afDone = !lens.hasAf || manualFocusDistance != null ||
                                afState == null ||
                                afState == CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED ||
                                afState == CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED ||
                                (!isScanningTapAf && !needAfConverge && afState == CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED)

                            val aeDone = aeLocked || exposureMode == ExposureMode.MANUAL ||
                                aeState == null ||
                                aeState == CaptureResult.CONTROL_AE_STATE_CONVERGED ||
                                aeState == CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED ||
                                aeState == CaptureResult.CONTROL_AE_STATE_LOCKED

                            if (afDone && aeDone && converged.compareAndSet(false, true)) {
                                convergeLatch.countDown()
                            }
                        }
                    }

                    val preRepeat = dev.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                        addTarget(pSurf)
                        histReader?.surface?.let { addTarget(it) }
                        applyCommonControls(
                            this, chars, lens, afRegions,
                            forceAutoAfMode = keepAutoAfMode,
                            isPreviewRequest = true
                        )
                    }
                    session.setRepeatingRequest(preRepeat.build(), convergeCb, cb)

                    val triggerBuilder = dev.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                        addTarget(pSurf)
                        histReader?.surface?.let { addTarget(it) }
                        applyCommonControls(
                            this, chars, lens, afRegions,
                            forceAutoAfMode = keepAutoAfMode,
                            isPreviewRequest = true
                        )
                        if (needAfConverge) {
                            set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_START)
                        }
                        if (needAeConverge) {
                            set(CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER, CameraMetadata.CONTROL_AE_PRECAPTURE_TRIGGER_START)
                        }
                    }
                    session.capture(
                        triggerBuilder.build(),
                        object : CameraCaptureSession.CaptureCallback() {
                            override fun onCaptureStarted(
                                s: CameraCaptureSession,
                                request: CaptureRequest,
                                timestamp: Long,
                                frameNumber: Long
                            ) {
                                trigFrame.compareAndSet(Long.MAX_VALUE, frameNumber)
                            }
                        },
                        cb
                    )

                    convergeLatch.await(1500, TimeUnit.MILLISECONDS)
                }

                val stillBuilder = dev.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE)
                stillBuilder.addTarget(jReader.surface)
                if (rReader != null) {
                    stillBuilder.addTarget(rReader.surface)
                }
                applyCommonControls(
                    stillBuilder, chars, lens, afRegions,
                    forceAutoAfMode = keepAutoAfMode,
                    isPreviewRequest = false
                )
                stillBuilder.set(CaptureRequest.JPEG_ORIENTATION, jpegOrientation)
                stillBuilder.set(CaptureRequest.JPEG_QUALITY, 98.toByte())
                if (location != null) {
                    stillBuilder.set(CaptureRequest.JPEG_GPS_LOCATION, location)
                }
                setIfSupported(
                    stillBuilder, chars,
                    CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES,
                    CaptureRequest.NOISE_REDUCTION_MODE,
                    CameraMetadata.NOISE_REDUCTION_MODE_HIGH_QUALITY
                )
                setIfSupported(
                    stillBuilder, chars,
                    CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES,
                    CaptureRequest.EDGE_MODE,
                    CameraMetadata.EDGE_MODE_HIGH_QUALITY
                )
                setIfSupported(
                    stillBuilder, chars,
                    CameraCharacteristics.COLOR_CORRECTION_AVAILABLE_ABERRATION_MODES,
                    CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE,
                    CameraMetadata.COLOR_CORRECTION_ABERRATION_MODE_HIGH_QUALITY
                )

                session.capture(stillBuilder.build(), object : CameraCaptureSession.CaptureCallback() {
                    override fun onCaptureCompleted(
                        s: CameraCaptureSession,
                        request: CaptureRequest,
                        result: TotalCaptureResult
                    ) {
                        stillResultRef.set(result)
                        doneLatch.countDown()
                    }

                    override fun onCaptureFailed(
                        s: CameraCaptureSession,
                        request: CaptureRequest,
                        failure: CaptureFailure
                    ) {
                        failRef.set("STILL_FAILED_${failure.reason}")
                        while (doneLatch.count > 0) doneLatch.countDown()
                    }
                }, cb)

                val ok = try {
                    doneLatch.await(8000, TimeUnit.MILLISECONDS)
                } finally {
                    runCatching { jReader.setOnImageAvailableListener(null, null) }
                    runCatching { rReader?.setOnImageAvailableListener(null, null) }
                    // Unlock AF back to continuous AF-C after still capture
                    if (focusMode == FocusMode.CONTINUOUS && manualFocusDistance == null) {
                        isScanningTapAf = false
                        h.post { applyRepeatingRequest(afAction = AfAction.CANCEL_TO_CONTINUOUS) }
                    } else {
                        h.post { applyRepeatingRequest(afAction = AfAction.NONE) }
                    }
                }
                if (!ok || failRef.get() != null) {
                    jpegLatch.get()?.close()
                    rawLatch.get()?.close()
                    throw IllegalStateException(failRef.get() ?: "CAPTURE_TIMEOUT")
                }

                val jImg = jpegLatch.get() ?: throw IllegalStateException("JPEG_NULL")
                val ts = System.currentTimeMillis()
                val cacheDir = context.cacheDir
                val jpegFile = File(cacheDir, "STILL_$ts.jpg")
                try {
                    val buf = jImg.planes[0].buffer
                    val bytes = ByteArray(buf.remaining())
                    buf.get(bytes)
                    FileOutputStream(jpegFile).use { it.write(bytes) }
                } finally {
                    jImg.close()
                }

                val res = stillResultRef.get()
                val actualExp = res?.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: manualExposureTimeNs
                val actualIso = res?.get(CaptureResult.SENSOR_SENSITIVITY) ?: manualIso
                val actualFocalMm = res?.get(CaptureResult.LENS_FOCAL_LENGTH)
                    ?: chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull()
                    ?: 0f
                val actualAperture = res?.get(CaptureResult.LENS_APERTURE)
                    ?: chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)?.firstOrNull()
                    ?: 0f
                val actualFocal35 = (lens.baseFocalMm35 * zoomRatio).roundToInt().coerceAtLeast(1)

                var dngFile: File? = null
                val rImg = rawLatch.get()
                if (rImg != null) {
                    try {
                        if (res != null) {
                            val outDng = File(cacheDir, "RAW_$ts.dng")
                            val dngCreator = DngCreator(chars, res)
                            try {
                                FileOutputStream(outDng).use { out ->
                                    dngCreator.setOrientation(toExifOrientation(jpegOrientation))
                                    if (location != null) {
                                        dngCreator.setLocation(location)
                                    }
                                    dngCreator.writeImage(out, rImg)
                                    out.flush()
                                }
                            } finally {
                                dngCreator.close()
                            }
                            dngFile = outDng.takeIf { it.exists() && it.length() > 0L }
                        }
                    } catch (_: Throwable) {
                        dngFile = null
                    } finally {
                        rImg.close()
                    }
                }

                val swapped = jpegOrientation == 90 || jpegOrientation == 270
                val outW = if (swapped) jpegSize.height else jpegSize.width
                val outH = if (swapped) jpegSize.width else jpegSize.height

                isCapturing.set(false)
                onSuccess(
                    StillCaptureOutput(
                        jpegFile = jpegFile,
                        dngFile = dngFile,
                        width = outW,
                        height = outH,
                        iso = actualIso,
                        exposureTimeNs = actualExp,
                        focalLengthMm = actualFocalMm,
                        focalLength35mm = actualFocal35,
                        aperture = actualAperture
                    )
                )
            } catch (t: Throwable) {
                isCapturing.set(false)
                onError(t)
            }
        }
    }

    private fun ensureThread() {
        if (bgThread == null || bgThread?.isAlive == false) {
            bgThread = HandlerThread("MonoLensCamera2").apply { start() }
            bgHandler = Handler(bgThread!!.looper)
        }
        if (cbThread == null || cbThread?.isAlive == false) {
            cbThread = HandlerThread("MonoLensCamCallbacks").apply { start() }
            cbHandler = Handler(cbThread!!.looper)
        }
    }

    @SuppressLint("MissingPermission")
    private fun openInternal(lens: LensOption) {
        closeCameraSync()
        val st = surfaceTexture ?: return
        val h = cbHandler ?: return

        try {
            val chars = manager.getCameraCharacteristics(lens.cameraId)
            val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                ?: throw IllegalStateException("NO_STREAM_MAP")
            currentChars = chars

            previewSize = selectPreviewSize(map.getOutputSizes(SurfaceTexture::class.java))
            jpegSize = maxByArea(map.getOutputSizes(ImageFormat.JPEG)) ?: Size(4032, 3024)
            val suppressRawForLogicalUw = (includeRawOutput || zslRawMode) &&
                !lens.isFront && lens.minZoom < 0.95f && zoomRatio < 0.98f
            rawSize = if ((includeRawOutput || zslRawMode) && !suppressRawForLogicalUw) {
                maxByArea(map.getOutputSizes(ImageFormat.RAW_SENSOR))
            } else {
                null
            }

            st.setDefaultBufferSize(previewSize.width, previewSize.height)
            previewSurface = Surface(st)

            jpegReader = ImageReader.newInstance(jpegSize.width, jpegSize.height, ImageFormat.JPEG, 2)
            rawReader = rawSize?.let { sz ->
                ImageReader.newInstance(sz.width, sz.height, ImageFormat.RAW_SENSOR, if (zslRawMode) 4 else 2).apply {
                    if (zslRawMode) {
                        val cbH = cbHandler ?: h
                        setOnImageAvailableListener({ reader ->
                            val img = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
                            try {
                                val fallbackFocal = currentChars?.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: 0f
                                val fallbackAperture = currentChars?.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)?.firstOrNull() ?: 0f
                                zslRingBuffer.pushImage(
                                    image = img,
                                    fallbackIso = if (exposureMode == ExposureMode.MANUAL) manualIso else latestIso,
                                    fallbackExpNs = if (exposureMode == ExposureMode.MANUAL) manualExposureTimeNs else latestExposureNs,
                                    fallbackFocalMm = if (latestFocalMm > 0f) latestFocalMm else fallbackFocal,
                                    fallbackAperture = if (latestAperture > 0f) latestAperture else fallbackAperture
                                )
                            } finally {
                                img.close()
                            }
                        }, cbH)
                    }
                }
            }

            val previewAspect = previewSize.width.toDouble() / max(1, previewSize.height)
            val histSize = selectHistSize(map.getOutputSizes(ImageFormat.YUV_420_888), previewAspect)
            histReader = ImageReader.newInstance(histSize.width, histSize.height, ImageFormat.YUV_420_888, 2).apply {
                setOnImageAvailableListener({ reader ->
                    val img = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
                    try {
                        val now = System.currentTimeMillis()
                        val needHist = now - lastHistSampleMs >= 95L
                        val needTrack = objectTracker.isActive() && (now - lastTrackSampleMs >= 30L)
                        if (needHist || needTrack) {
                            val plane = img.planes[0]
                            val buf = plane.buffer
                            buf.rewind()
                            val rem = buf.remaining()
                            val arr = histScratch?.takeIf { it.size >= rem } ?: ByteArray(rem).also { histScratch = it }
                            buf.get(arr, 0, rem)

                            if (needHist) {
                                lastHistSampleMs = now
                                onYuvFrameForHistogram(arr, img.width, img.height, plane.rowStride, currentRotDeg, currentIsFront)
                            }
                            if (needTrack) {
                                lastTrackSampleMs = now
                                val trackRes = objectTracker.processYFrame(arr, img.width, img.height, plane.rowStride)
                                if (trackRes != null) {
                                    val (bx, by, conf) = trackRes
                                    if (conf > 0.30f) {
                                        val (sx, sy) = sensorToScreenNorm(bx, by)
                                        focusX = sx
                                        focusY = sy
                                        onTrackingUpdated(sx, sy, conf)
                                        if (
                                            focusMode == FocusMode.CONTINUOUS &&
                                            !isScanningTapAf &&
                                            manualFocusDistance == null &&
                                            now - lastAfFollowMs >= 220L &&
                                            (abs(bx - lastAfBx) > 0.025f || abs(by - lastAfBy) > 0.025f)
                                        ) {
                                            lastAfBx = bx
                                            lastAfBy = by
                                            lastAfFollowMs = now
                                            bgHandler?.post { applyRepeatingRequest(afAction = AfAction.NONE) }
                                        }
                                    }
                                }
                            }
                        }
                    } finally {
                        img.close()
                    }
                }, h)
            }

            val openLatch = CountDownLatch(1)
            val devRef = AtomicReference<CameraDevice?>()
            val errRef = AtomicReference<Int?>()

            manager.openCamera(lens.cameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    devRef.set(camera)
                    openLatch.countDown()
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    openLatch.countDown()
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    errRef.set(error)
                    openLatch.countDown()
                }
            }, h)

            openLatch.await(3000, TimeUnit.MILLISECONDS)
            val dev = devRef.get() ?: throw IllegalStateException("OPEN_CAMERA_ERROR_${errRef.get()}")
            cameraDevice = dev

            val displayDeg = getDisplayRotationDegrees()
            val sensorOrient = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
            val rotDeg = computeDisplayPreviewRotation(chars, displayDeg, lens.isFront)
            currentRotDeg = rotDeg
            currentIsFront = lens.isFront
            onGeometryChanged(previewSize.width, previewSize.height, rotDeg, sensorOrient, displayDeg, lens.isFront)

            val created = configureBestSession(dev, h)
            if (!created) throw IllegalStateException("SESSION_CONFIGURE_FAILED")
            zslRepeatingActive = zslRawMode && rawReader != null

            zoomRatio = zoomRatio.coerceIn(lens.minZoom, lens.maxZoom)
            val hwMax = getHardwareMaxZoom()
            val shaderZoom = if (zoomRatio > hwMax) zoomRatio / hwMax else 1.0f
            currentSoftwareZoom = shaderZoom
            onSoftwareZoomChanged(shaderZoom)
            val initialAction = if (focusMode == FocusMode.SINGLE_SHOT && manualFocusDistance == null) {
                AfAction.SCAN_LOCK
            } else {
                AfAction.CANCEL_TO_CONTINUOUS
            }
            applyRepeatingRequest(afAction = initialAction)
        } catch (t: Throwable) {
            onCameraError(t.message ?: "Camera error")
        }
    }

    private fun configureBestSession(dev: CameraDevice, h: Handler): Boolean {
        val pSurf = previewSurface ?: return false
        val jSurf = jpegReader?.surface ?: return false
        val rSurf = rawReader?.surface
        val hSurf = histReader?.surface

        val attempts = mutableListOf<List<Surface>>()
        if (rSurf != null && hSurf != null) attempts.add(listOf(pSurf, hSurf, jSurf, rSurf))
        if (rSurf != null) attempts.add(listOf(pSurf, jSurf, rSurf))
        if (hSurf != null) attempts.add(listOf(pSurf, hSurf, jSurf))
        attempts.add(listOf(pSurf, jSurf))

        for (outputs in attempts) {
            val session = createSessionSync(dev, outputs, h)
            if (session != null) {
                if (hSurf != null && hSurf !in outputs) {
                    histReader?.close()
                    histReader = null
                }
                if (rSurf != null && rSurf !in outputs) {
                    rawReader?.close()
                    rawReader = null
                }
                captureSession = session
                return true
            }
        }
        return false
    }

    @Suppress("DEPRECATION")
    private fun createSessionSync(
        dev: CameraDevice,
        outputs: List<Surface>,
        h: Handler
    ): CameraCaptureSession? {
        val latch = CountDownLatch(1)
        val ref = AtomicReference<CameraCaptureSession?>()
        return try {
            dev.createCaptureSession(outputs, object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    ref.set(session)
                    latch.countDown()
                }

                override fun onConfigureFailed(session: CameraCaptureSession) {
                    latch.countDown()
                }
            }, h)
            latch.await(2500, TimeUnit.MILLISECONDS)
            ref.get()
        } catch (_: Throwable) {
            null
        }
    }

    private enum class AfAction {
        NONE,
        SCAN_LOCK,
        CANCEL_TO_CONTINUOUS
    }

    private fun applyRepeatingRequest(afAction: AfAction) {
        val dev = cameraDevice ?: return
        val session = captureSession ?: return
        val pSurf = previewSurface ?: return
        val chars = currentChars ?: return
        val lens = currentLens ?: return
        val h = bgHandler ?: return
        val cb = cbHandler ?: h

        try {
            val jpegOrientation = computeJpegOrientation(chars, getDisplayRotationDegrees())
            val afRegions = if (hasSpotFocus) {
                buildTapRegions(chars, focusX, focusY, jpegOrientation, lens.isFront)
            } else {
                null
            }

            val wantsScan = afAction == AfAction.SCAN_LOCK && lens.hasAf && manualFocusDistance == null
            if (wantsScan) {
                isScanningTapAf = true
            } else if (afAction == AfAction.CANCEL_TO_CONTINUOUS) {
                isScanningTapAf = false
            }

            val useAutoModeForScan = wantsScan || isScanningTapAf

            val builder = dev.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
            builder.addTarget(pSurf)
            histReader?.surface?.let { builder.addTarget(it) }
            if (zslRepeatingActive) {
                rawReader?.surface?.let { builder.addTarget(it) }
            }
            applyCommonControls(
                builder, chars, lens, afRegions,
                forceAutoAfMode = useAutoModeForScan,
                isPreviewRequest = true
            )

            if (wantsScan) {
                val seq = ++afScanSeq
                val scanStartMs = System.currentTimeMillis()
                val triggerFrame = AtomicLong(Long.MAX_VALUE)
                val sawActiveScan = AtomicBoolean(false)
                val settled = AtomicBoolean(false)

                val scanCallback = object : CameraCaptureSession.CaptureCallback() {
                    override fun onCaptureCompleted(
                        s: CameraCaptureSession,
                        request: CaptureRequest,
                        result: TotalCaptureResult
                    ) {
                        if (zslRepeatingActive) {
                            zslRingBuffer.onCaptureResult(result)
                        }
                        reportLiveExposure(result)
                        val afState = result.get(CaptureResult.CONTROL_AF_STATE)
                        if (seq != afScanSeq || settled.get()) return
                        if (afState == CaptureResult.CONTROL_AF_STATE_ACTIVE_SCAN) {
                            sawActiveScan.set(true)
                        }
                        val elapsed = System.currentTimeMillis() - scanStartMs
                        val triggerObserved = result.frameNumber >= triggerFrame.get() ||
                            sawActiveScan.get() || elapsed > 450L
                        val locked = afState == CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED ||
                            afState == CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED
                        val timedOut = elapsed > 1800L
                        if ((triggerObserved && locked) || timedOut) {
                            if (settled.compareAndSet(false, true)) {
                                isScanningTapAf = false
                                if (objectTracker.isActive()) {
                                    objectTracker.refreshTemplateAtCurrentPos()
                                }
                                onAfScanCompleted(afState == CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED)
                                if (focusMode == FocusMode.CONTINUOUS && manualFocusDistance == null) {
                                    bgHandler?.post {
                                        if (seq == afScanSeq) {
                                            applyRepeatingRequest(afAction = AfAction.CANCEL_TO_CONTINUOUS)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                try {
                    session.setRepeatingRequest(builder.build(), scanCallback, cb)
                } catch (_: Throwable) {
                    if (zslRepeatingActive) {
                        zslRepeatingActive = false
                        zslRingBuffer.clear()
                        val fallbackBuilder = dev.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                            addTarget(pSurf)
                            histReader?.surface?.let { addTarget(it) }
                            applyCommonControls(
                                this, chars, lens, afRegions,
                                forceAutoAfMode = useAutoModeForScan,
                                isPreviewRequest = true
                            )
                        }
                        session.setRepeatingRequest(fallbackBuilder.build(), scanCallback, cb)
                    }
                }

                val startReq = dev.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                    addTarget(pSurf)
                    histReader?.surface?.let { addTarget(it) }
                    applyCommonControls(
                        this, chars, lens, afRegions,
                        forceAutoAfMode = true,
                        isPreviewRequest = true
                    )
                    set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_START)
                }
                session.capture(
                    startReq.build(),
                    object : CameraCaptureSession.CaptureCallback() {
                        override fun onCaptureStarted(
                            s: CameraCaptureSession,
                            request: CaptureRequest,
                            timestamp: Long,
                            frameNumber: Long
                        ) {
                            triggerFrame.compareAndSet(Long.MAX_VALUE, frameNumber)
                        }
                    },
                    cb
                )
            } else {
                try {
                    session.setRepeatingRequest(builder.build(), baseRepeatingCallback, cb)
                } catch (_: Throwable) {
                    if (zslRepeatingActive) {
                        // Graceful fallback if device cannot stream RAW_SENSOR in repeating request
                        zslRepeatingActive = false
                        zslRingBuffer.clear()
                        val fallbackBuilder = dev.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                            addTarget(pSurf)
                            histReader?.surface?.let { addTarget(it) }
                            applyCommonControls(
                                this, chars, lens, afRegions,
                                forceAutoAfMode = useAutoModeForScan,
                                isPreviewRequest = true
                            )
                        }
                        session.setRepeatingRequest(fallbackBuilder.build(), baseRepeatingCallback, cb)
                    }
                }
                if (afAction == AfAction.CANCEL_TO_CONTINUOUS && lens.hasAf && manualFocusDistance == null) {
                    val cancelReq = dev.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                        addTarget(pSurf)
                        histReader?.surface?.let { addTarget(it) }
                        applyCommonControls(
                            this, chars, lens, afRegions,
                            forceAutoAfMode = false,
                            isPreviewRequest = true
                        )
                        set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_CANCEL)
                    }
                    session.capture(cancelReq.build(), null, cb)
                }
            }
        } catch (_: Throwable) {
        }
    }

    private fun applyCommonControls(
        builder: CaptureRequest.Builder,
        chars: CameraCharacteristics,
        lens: LensOption,
        afRegions: Array<MeteringRectangle>?,
        forceAutoAfMode: Boolean,
        isPreviewRequest: Boolean
    ) {
        builder.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO)

        val hwMax = getHardwareMaxZoom()
        val hwZoom = zoomRatio.coerceIn(lens.minZoom, hwMax)

        // Pixel Ultra-Wide sensors typically lack OIS; forcing OIS_ON below 1x can keep the HAL locked on the 1x main sensor
        val desiredOisMode = if (hwZoom < 0.98f) {
            CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_OFF
        } else {
            CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON
        }
        setIfSupported(
            builder, chars,
            CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION,
            CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
            desiredOisMode
        )
        setIfSupported(
            builder, chars,
            CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES,
            CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
            CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF
        )

        val manFocus = manualFocusDistance
        if (manFocus != null && lens.minFocusDistance > 0f) {
            builder.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF)
            builder.set(CaptureRequest.LENS_FOCUS_DISTANCE, manFocus.coerceIn(0f, lens.minFocusDistance))
        } else if (lens.hasAf) {
            val afModes = chars.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)
            val desired = if (forceAutoAfMode || focusMode == FocusMode.SINGLE_SHOT) {
                CameraMetadata.CONTROL_AF_MODE_AUTO
            } else {
                CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE
            }
            when {
                containsInt(afModes, desired) -> builder.set(CaptureRequest.CONTROL_AF_MODE, desired)
                containsInt(afModes, CameraMetadata.CONTROL_AF_MODE_AUTO) ->
                    builder.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_AUTO)
            }
            val maxAf = chars.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF) ?: 0
            if (maxAf > 0) {
                builder.set(
                    CaptureRequest.CONTROL_AF_REGIONS,
                    afRegions ?: arrayOf(MeteringRectangle(0, 0, 0, 0, 0))
                )
            }
        }

        if (exposureMode == ExposureMode.MANUAL) {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
            builder.set(
                CaptureRequest.SENSOR_EXPOSURE_TIME,
                manualExposureTimeNs.coerceIn(lens.exposureRangeNs.first, lens.exposureRangeNs.last)
            )
            builder.set(
                CaptureRequest.SENSOR_SENSITIVITY,
                manualIso.coerceIn(lens.isoRange.first, lens.isoRange.last)
            )
        } else {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_ON)
            builder.set(CaptureRequest.CONTROL_AE_LOCK, aeLocked)
            val maxAe = chars.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE) ?: 0
            if (maxAe > 0) {
                builder.set(
                    CaptureRequest.CONTROL_AE_REGIONS,
                    afRegions ?: arrayOf(MeteringRectangle(0, 0, 0, 0, 0))
                )
            }
            val effectiveEv = (evComp + ettrEvOffset).coerceIn(-4f, 4f)
            if (lens.evStep > 0f && abs(effectiveEv) > 0.01f) {
                val steps = (effectiveEv / lens.evStep).roundToInt().coerceIn(lens.evRange.first, lens.evRange.last)
                builder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, steps)
            } else {
                builder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, 0)
            }
            if (isPreviewRequest) {
                selectPreviewFpsRange(chars)?.let {
                    builder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, it)
                }
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val zr = chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
            if (zr != null) {
                builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, hwZoom.coerceIn(zr.lower, zr.upper))
            }
        } else if (hwZoom > 1.01f) {
            val active = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
            if (active != null) {
                val cw = (active.width() / hwZoom).roundToInt()
                val ch = (active.height() / hwZoom).roundToInt()
                val cx = (active.width() - cw) / 2
                val cy = (active.height() - ch) / 2
                builder.set(
                    CaptureRequest.SCALER_CROP_REGION,
                    Rect(active.left + cx, active.top + cy, active.left + cx + cw, active.top + cy + ch)
                )
            }
        }
    }

    private fun getHardwareMaxZoom(): Float {
        val chars = currentChars ?: return 1.0f
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)?.let { return it.upper }
        }
        return chars.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM)?.coerceAtLeast(1.0f) ?: 1.0f
    }

    private fun closeCameraSync() {
        zslRepeatingActive = false
        zslRingBuffer.clear()
        runCatching { captureSession?.close() }
        captureSession = null
        runCatching { cameraDevice?.close() }
        cameraDevice = null
        runCatching { jpegReader?.close() }
        jpegReader = null
        runCatching {
            rawReader?.setOnImageAvailableListener(null, null)
            rawReader?.close()
        }
        rawReader = null
        runCatching {
            histReader?.setOnImageAvailableListener(null, null)
            histReader?.close()
        }
        histReader = null
        runCatching { previewSurface?.release() }
        previewSurface = null
    }

    private fun getDisplayRotationDegrees(): Int {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return 0
        @Suppress("DEPRECATION")
        return when (wm.defaultDisplay.rotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
    }

    private fun computeDisplayPreviewRotation(
        chars: CameraCharacteristics,
        deviceDeg: Int,
        isFront: Boolean
    ): Int {
        val sensorOrient = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
        return if (isFront) {
            (sensorOrient + deviceDeg) % 360
        } else {
            (sensorOrient - deviceDeg + 360) % 360
        }
    }

    private fun computeJpegOrientation(chars: CameraCharacteristics, deviceDeg: Int): Int {
        val sensorOrient = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
        val facing = chars.get(CameraCharacteristics.LENS_FACING)
        return if (facing == CameraCharacteristics.LENS_FACING_FRONT) {
            (sensorOrient + deviceDeg) % 360
        } else {
            (sensorOrient - deviceDeg + 360) % 360
        }
    }

    private fun toExifOrientation(deg: Int): Int = when (deg) {
        90 -> ExifInterface.ORIENTATION_ROTATE_90
        180 -> ExifInterface.ORIENTATION_ROTATE_180
        270 -> ExifInterface.ORIENTATION_ROTATE_270
        else -> ExifInterface.ORIENTATION_NORMAL
    }

    private fun computeCropScales(): Pair<Float, Float> {
        val swapped = currentRotDeg == 90 || currentRotDeg == 270
        val uprightW = (if (swapped) previewSize.height else previewSize.width).toFloat()
        val uprightH = (if (swapped) previewSize.width else previewSize.height).toFloat()
        val imgAspect = uprightW / max(1f, uprightH)
        var sx = 1f
        var sy = 1f
        if (imgAspect > viewAspect) {
            sx = viewAspect / imgAspect
        } else {
            sy = imgAspect / viewAspect
        }
        return (sx / currentSoftwareZoom) to (sy / currentSoftwareZoom)
    }

    private fun screenToSensorNorm(screenX: Float, screenY: Float): Pair<Float, Float> {
        val (cropX, cropY) = computeCropScales()
        val ux = 0.5f + (screenX - 0.5f) * (if (currentIsFront) -cropX else cropX)
        val uy = 0.5f + (screenY - 0.5f) * cropY
        val bx: Float
        val by: Float
        when (currentRotDeg) {
            90 -> { bx = uy; by = 1f - ux }
            180 -> { bx = 1f - ux; by = 1f - uy }
            270 -> { bx = 1f - uy; by = ux }
            else -> { bx = ux; by = uy }
        }
        return bx.coerceIn(0.02f, 0.98f) to by.coerceIn(0.02f, 0.98f)
    }

    private fun sensorToScreenNorm(bx: Float, by: Float): Pair<Float, Float> {
        val ux: Float
        val uy: Float
        when (currentRotDeg) {
            90 -> { ux = 1f - by; uy = bx }
            180 -> { ux = 1f - bx; uy = 1f - by }
            270 -> { ux = by; uy = 1f - bx }
            else -> { ux = bx; uy = by }
        }
        val (cropX, cropY) = computeCropScales()
        val denomX = if (currentIsFront) -cropX else cropX
        val screenX = 0.5f + (ux - 0.5f) / denomX
        val screenY = 0.5f + (uy - 0.5f) / cropY
        return screenX.coerceIn(0.04f, 0.96f) to screenY.coerceIn(0.04f, 0.96f)
    }

    private fun buildTapRegions(
        chars: CameraCharacteristics,
        screenX: Float,
        screenY: Float,
        rotDeg: Int,
        isFront: Boolean
    ): Array<MeteringRectangle>? {
        val active = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: return null
        var (sx, sy) = if (rotDeg == currentRotDeg && isFront == currentIsFront) {
            screenToSensorNorm(screenX, screenY)
        } else {
            val x = if (isFront) 1f - screenX else screenX
            val y = screenY
            when (rotDeg) {
                90 -> y to (1f - x)
                180 -> (1f - x) to (1f - y)
                270 -> (1f - y) to x
                else -> x to y
            }
        }
        // On API 30+, CONTROL_AF_REGIONS stays in pre-zoom active array coordinates when CONTROL_ZOOM_RATIO is set
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val zr = chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
            if (zr != null) {
                val hwZoom = zoomRatio.coerceIn(zr.lower, zr.upper)
                if (hwZoom > 0.1f && abs(hwZoom - 1.0f) > 0.01f) {
                    sx = (0.5f + (sx - 0.5f) / hwZoom).coerceIn(0.02f, 0.98f)
                    sy = (0.5f + (sy - 0.5f) / hwZoom).coerceIn(0.02f, 0.98f)
                }
            }
        }
        val cx = active.left + (sx * active.width()).roundToInt()
        val cy = active.top + (sy * active.height()).roundToInt()
        val hw = max(64, active.width() / 8)
        val hh = max(64, active.height() / 8)
        val left = (cx - hw).coerceIn(active.left, active.right - hw * 2)
        val top = (cy - hh).coerceIn(active.top, active.bottom - hh * 2)
        return arrayOf(
            MeteringRectangle(left, top, hw * 2, hh * 2, MeteringRectangle.METERING_WEIGHT_MAX - 1)
        )
    }

    private fun supportsRaw(chars: CameraCharacteristics, map: StreamConfigurationMap?): Boolean {
        if (map == null) return false
        val caps = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
        if (!containsInt(caps, CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_RAW)) return false
        val rawSizes = map.getOutputSizes(ImageFormat.RAW_SENSOR)
        return !rawSizes.isNullOrEmpty()
    }

    private fun selectPreviewSize(sizes: Array<Size>?): Size {
        if (sizes.isNullOrEmpty()) return Size(1920, 1440)
        // Prefer 4:3 around 1920x1440 or 1440x1080 for sharp 60fps viewfinder
        val targetArea = 1920L * 1440L
        var best: Size? = null
        var bestDiff = Long.MAX_VALUE
        for (s in sizes) {
            if (s.width > 2048 || s.height > 2048) continue
            val aspect = s.width.toDouble() / max(1, s.height)
            if (abs(aspect - 4.0 / 3.0) < 0.08) {
                val diff = abs(s.width.toLong() * s.height - targetArea)
                if (diff < bestDiff) {
                    bestDiff = diff
                    best = s
                }
            }
        }
        return best ?: sizes.firstOrNull { it.width <= 1920 && it.height <= 1440 } ?: sizes.last()
    }

    private fun selectHistSize(sizes: Array<Size>?, targetAspect: Double): Size {
        if (sizes.isNullOrEmpty()) return Size(320, 240)
        return sizes.filter {
            it.width in 160..640 && it.height in 120..480 &&
                abs((it.width.toDouble() / max(1, it.height)) - targetAspect) < 0.08
        }.minByOrNull { abs(it.width * it.height - 320 * 240) }
            ?: sizes.filter { abs((it.width.toDouble() / max(1, it.height)) - targetAspect) < 0.08 }
                .minByOrNull { it.width * it.height }
            ?: sizes.filter { it.width in 160..480 && it.height in 120..360 }
                .minByOrNull { abs(it.width * it.height - 320 * 240) }
            ?: sizes.minByOrNull { it.width * it.height }
            ?: Size(320, 240)
    }

    private fun selectPreviewFpsRange(chars: CameraCharacteristics): Range<Int>? {
        val ranges = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES) ?: return null
        var best: Range<Int>? = null
        var bestScore = Int.MIN_VALUE
        for (r in ranges) {
            val lo = r.lower
            val hi = r.upper
            if (hi > 30) continue
            // Prefer variable ranges ending at 30fps (e.g. [7, 30] / [15, 30]) so all physical sensors switch smoothly
            val varBonus = if (lo < hi) 500 else 0
            val score = hi * 100 + varBonus - lo
            if (score > bestScore) {
                bestScore = score
                best = r
            }
        }
        return best
    }

    private fun maxByArea(sizes: Array<Size>?): Size? =
        sizes?.maxByOrNull { it.width.toLong() * it.height }

    private fun setIfSupported(
        builder: CaptureRequest.Builder,
        chars: CameraCharacteristics,
        availKey: CameraCharacteristics.Key<IntArray>,
        reqKey: CaptureRequest.Key<Int>,
        value: Int
    ) {
        if (containsInt(chars.get(availKey), value)) {
            builder.set(reqKey, value)
        }
    }

    private fun containsInt(arr: IntArray?, target: Int): Boolean {
        if (arr == null) return false
        for (v in arr) if (v == target) return true
        return false
    }
}
