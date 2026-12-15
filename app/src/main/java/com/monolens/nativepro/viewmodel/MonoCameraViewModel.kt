package com.monolens.nativepro.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.monolens.nativepro.camera.Camera2Controller
import com.monolens.nativepro.data.GalleryRepository
import com.monolens.nativepro.data.PrefsStore
import com.monolens.nativepro.gpu.MonoGlRenderer
import com.monolens.nativepro.gpu.OffscreenGpuProcessor
import com.monolens.nativepro.i18n.AppLang
import com.monolens.nativepro.i18n.AppStrings
import com.monolens.nativepro.i18n.stringsFor
import com.monolens.nativepro.math.CurveMath
import com.monolens.nativepro.media.MediaExporter
import com.monolens.nativepro.model.AspectFrameMath
import com.monolens.nativepro.model.AspectRatioMode
import com.monolens.nativepro.model.BurstStatus
import com.monolens.nativepro.model.BwFilters
import com.monolens.nativepro.model.CaptureMode
import com.monolens.nativepro.model.CapturedPhoto
import com.monolens.nativepro.model.ControlTab
import com.monolens.nativepro.model.ExposureMode
import com.monolens.nativepro.model.FilmRecipe
import com.monolens.nativepro.model.FilterSettings
import com.monolens.nativepro.model.FocusMode
import com.monolens.nativepro.model.GridMode
import com.monolens.nativepro.model.LensOption
import com.monolens.nativepro.model.LevelMode
import com.monolens.nativepro.model.LevelOrientation
import com.monolens.nativepro.model.LevelThickness
import com.monolens.nativepro.model.LiveExposureInfo
import com.monolens.nativepro.model.MfsrScale
import com.monolens.nativepro.model.PeakingColorId
import com.monolens.nativepro.model.ScopeMode
import com.monolens.nativepro.model.WaveformFrame
import com.monolens.nativepro.raw.BurstSessionCache
import com.monolens.nativepro.raw.BurstStorage
import com.monolens.nativepro.raw.RawBurstMergeEngine
import com.monolens.nativepro.raw.VulkanMfsrMergeEngine
import com.monolens.nativepro.sensors.LevelSensor
import com.monolens.nativepro.sensors.LocationHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.abs

data class FocusReticleState(
    val xNorm: Float,
    val yNorm: Float,
    val working: Boolean,
    val tracking: Boolean,
    val timestampMs: Long
)

class MonoCameraViewModel(app: Application) : AndroidViewModel(app) {

    private val ctx = app.applicationContext
    private val prefs = PrefsStore(ctx)
    private val galleryRepo = GalleryRepository(ctx)
    private val levelSensor = LevelSensor(ctx)
    private val locationHelper = LocationHelper(ctx)

    private val _lang = MutableStateFlow(prefs.loadLang())
    val lang: StateFlow<AppLang> = _lang.asStateFlow()

    private val _strings = MutableStateFlow(stringsFor(_lang.value))
    val strings: StateFlow<AppStrings> = _strings.asStateFlow()

    val photos: StateFlow<List<CapturedPhoto>> = galleryRepo.photos
    val levelOrientation: StateFlow<LevelOrientation> = levelSensor.orientation
    val currentLocation = locationHelper.currentLocation

    private val _hasCameraPermission = MutableStateFlow(false)
    val hasCameraPermission: StateFlow<Boolean> = _hasCameraPermission.asStateFlow()

    private val _hasLocationPermission = MutableStateFlow(locationHelper.hasLocationPermission())
    val hasLocationPermission: StateFlow<Boolean> = _hasLocationPermission.asStateFlow()

    private val _lenses = MutableStateFlow<List<LensOption>>(emptyList())
    val lenses: StateFlow<List<LensOption>> = _lenses.asStateFlow()

    private val _activeLens = MutableStateFlow<LensOption?>(null)
    val activeLens: StateFlow<LensOption?> = _activeLens.asStateFlow()

    private val _zoom = MutableStateFlow(1.0f)
    val zoom: StateFlow<Float> = _zoom.asStateFlow()

    private val _captureMode = MutableStateFlow(prefs.loadCaptureMode())
    val captureMode: StateFlow<CaptureMode> = _captureMode.asStateFlow()

    private val _captureDng = MutableStateFlow(prefs.loadCaptureDng())
    val captureDng: StateFlow<Boolean> = _captureDng.asStateFlow()

    private val _focusMode = MutableStateFlow(prefs.loadFocusMode())
    val focusMode: StateFlow<FocusMode> = _focusMode.asStateFlow()

    private val _manualFocusDist = MutableStateFlow<Float?>(null)
    val manualFocusDist: StateFlow<Float?> = _manualFocusDist.asStateFlow()

    private val _focusReticle = MutableStateFlow<FocusReticleState?>(null)
    val focusReticle: StateFlow<FocusReticleState?> = _focusReticle.asStateFlow()

    private val _exposureMode = MutableStateFlow(prefs.loadExposureMode())
    val exposureMode: StateFlow<ExposureMode> = _exposureMode.asStateFlow()

    private val _manualExposureNs = MutableStateFlow(prefs.loadManualExposureTimeNs())
    val manualExposureNs: StateFlow<Long> = _manualExposureNs.asStateFlow()

    private val _manualIso = MutableStateFlow(prefs.loadManualIso())
    val manualIso: StateFlow<Int> = _manualIso.asStateFlow()

    private val _ev = MutableStateFlow(prefs.loadEv())
    val ev: StateFlow<Float> = _ev.asStateFlow()

    private val _filterSettings = MutableStateFlow(prefs.loadFilterSettings())
    val filterSettings: StateFlow<FilterSettings> = _filterSettings.asStateFlow()

    private val _customRecipes = MutableStateFlow(prefs.loadCustomRecipes())
    val customRecipes: StateFlow<List<FilmRecipe>> = _customRecipes.asStateFlow()

    private val _levelMode = MutableStateFlow(prefs.loadLevelMode())
    val levelMode: StateFlow<LevelMode> = _levelMode.asStateFlow()

    private val _levelThickness = MutableStateFlow(prefs.loadLevelThickness())
    val levelThickness: StateFlow<LevelThickness> = _levelThickness.asStateFlow()

    private val _scopeMode = MutableStateFlow(prefs.loadScopeMode())
    val scopeMode: StateFlow<ScopeMode> = _scopeMode.asStateFlow()

    private val _histogramEnabled = MutableStateFlow(_scopeMode.value != ScopeMode.OFF)
    val histogramEnabled: StateFlow<Boolean> = _histogramEnabled.asStateFlow()

    private val _ettrEnabled = MutableStateFlow(prefs.loadEttrEnabled())
    val ettrEnabled: StateFlow<Boolean> = _ettrEnabled.asStateFlow()

    private val _ettrTrimEv = MutableStateFlow(0f)
    val ettrTrimEv: StateFlow<Float> = _ettrTrimEv.asStateFlow()

    private val _rawClippedRatio = MutableStateFlow(0f)
    val rawClippedRatio: StateFlow<Float> = _rawClippedRatio.asStateFlow()

    private val _mfsrScale = MutableStateFlow(prefs.loadMfsrScale())
    val mfsrScale: StateFlow<MfsrScale> = _mfsrScale.asStateFlow()

    private val _zslAutoProcess = MutableStateFlow(prefs.loadZslAutoProcess())
    val zslAutoProcess: StateFlow<Boolean> = _zslAutoProcess.asStateFlow()

    private val _gpsEnabled = MutableStateFlow(prefs.loadGpsEnabled())
    val gpsEnabled: StateFlow<Boolean> = _gpsEnabled.asStateFlow()

    private val _aspectRatio = MutableStateFlow(prefs.loadAspectRatio())
    val aspectRatio: StateFlow<AspectRatioMode> = _aspectRatio.asStateFlow()

    private val _autoExportEnabled = MutableStateFlow(prefs.loadAutoExport())
    val autoExportEnabled: StateFlow<Boolean> = _autoExportEnabled.asStateFlow()

    private val _enhancedJpegEnabled = MutableStateFlow(prefs.loadEnhancedJpeg())
    val enhancedJpegEnabled: StateFlow<Boolean> = _enhancedJpegEnabled.asStateFlow()

    private val _liveExposure = MutableStateFlow(LiveExposureInfo())
    val liveExposure: StateFlow<LiveExposureInfo> = _liveExposure.asStateFlow()

    private val _aeLocked = MutableStateFlow(false)
    val aeLocked: StateFlow<Boolean> = _aeLocked.asStateFlow()

    private val _gridMode = MutableStateFlow(prefs.loadGridMode())
    val gridMode: StateFlow<GridMode> = _gridMode.asStateFlow()

    private val _peakingEnabled = MutableStateFlow(prefs.loadPeakingEnabled())
    val peakingEnabled: StateFlow<Boolean> = _peakingEnabled.asStateFlow()

    private val _peakingColor = MutableStateFlow(prefs.loadPeakingColor())
    val peakingColor: StateFlow<PeakingColorId> = _peakingColor.asStateFlow()

    private val _peakingIntensity = MutableStateFlow(prefs.loadPeakingIntensity())
    val peakingIntensity: StateFlow<Float> = _peakingIntensity.asStateFlow()

    private val _peakingSensitivity = MutableStateFlow(prefs.loadPeakingSensitivity())
    val peakingSensitivity: StateFlow<Float> = _peakingSensitivity.asStateFlow()

    private val _zebrasEnabled = MutableStateFlow(prefs.loadZebrasEnabled())
    val zebrasEnabled: StateFlow<Boolean> = _zebrasEnabled.asStateFlow()

    private val _timerSeconds = MutableStateFlow(prefs.loadTimerSeconds())
    val timerSeconds: StateFlow<Int> = _timerSeconds.asStateFlow()

    private val _countdownRemaining = MutableStateFlow<Int?>(null)
    val countdownRemaining: StateFlow<Int?> = _countdownRemaining.asStateFlow()

    private val _activeTab = MutableStateFlow<ControlTab?>(null)
    val activeTab: StateFlow<ControlTab?> = _activeTab.asStateFlow()

    private val _showGallery = MutableStateFlow(false)
    val showGallery: StateFlow<Boolean> = _showGallery.asStateFlow()

    private val _isCapturing = MutableStateFlow(false)
    val isCapturing: StateFlow<Boolean> = _isCapturing.asStateFlow()

    private val _freezeBitmap = MutableStateFlow<Bitmap?>(null)
    val freezeBitmap: StateFlow<Bitmap?> = _freezeBitmap.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _histogramBins = MutableStateFlow(IntArray(64))
    val histogramBins: StateFlow<IntArray> = _histogramBins.asStateFlow()

    private val _waveform = MutableStateFlow(WaveformFrame())
    val waveform: StateFlow<WaveformFrame> = _waveform.asStateFlow()

    private val _processingBurstId = MutableStateFlow<String?>(null)
    val processingBurstId: StateFlow<String?> = _processingBurstId.asStateFlow()

    private val _singleBurstProgress = MutableStateFlow(0f)
    val singleBurstProgress: StateFlow<Float> = _singleBurstProgress.asStateFlow()

    private val _burstQueueProgress = MutableStateFlow<Pair<Int, Int>?>(null)
    val burstQueueProgress: StateFlow<Pair<Int, Int>?> = _burstQueueProgress.asStateFlow()

    private val vulkanMfsrEngine = VulkanMfsrMergeEngine()
    private val burstMergeEngine: RawBurstMergeEngine = vulkanMfsrEngine
    private val _mfsrEngineLabel = MutableStateFlow("Vulkan LK-R")
    val mfsrEngineLabel: StateFlow<String> = _mfsrEngineLabel.asStateFlow()
    private val burstMutex = Mutex()
    private var lastEttrEvalMs = 0L

    @Volatile
    private var byteLut256 = CurveMath.generateByteLut256(_filterSettings.value)

    private var rendererRef: MonoGlRenderer? = null
    private var surfaceReady = false
    private var cameraStarted = false
    private var timerJob: Job? = null
    private var toastJob: Job? = null
    private var reticleJob: Job? = null
    private var saveFilterJob: Job? = null

    private var lastVfWidth = 1080
    private var lastVfHeight = 1440
    private var lastTopInsetPx = 0
    private var lastBottomInsetPx = 0

    val cameraController = Camera2Controller(
        context = ctx,
        onGeometryChanged = { bufW, bufH, rotDeg, sensorOrient, displayDeg, isFront ->
            rendererRef?.updateStreamGeometry(bufW, bufH, rotDeg, sensorOrient, displayDeg, isFront)
        },
        onSoftwareZoomChanged = { shaderZoom ->
            rendererRef?.updateSoftwareZoom(shaderZoom)
        },
        onYuvFrameForHistogram = { yBytes, w, h, rowStride, rotDeg, isFront ->
            computeLumaScopesAndEttr(yBytes, w, h, rowStride, rotDeg, isFront)
        },
        onTrackingUpdated = { sx, sy, _ ->
            _focusReticle.update { cur -> cur?.copy(xNorm = sx, yNorm = sy) }
        },
        onAfScanCompleted = { _ ->
            _focusReticle.update { cur ->
                cur?.copy(
                    working = false,
                    tracking = (_focusMode.value == FocusMode.CONTINUOUS)
                )
            }
        },
        onLiveExposureUpdated = { iso, exposureNs, aperture ->
            _liveExposure.value = LiveExposureInfo(
                iso = iso,
                exposureNs = exposureNs,
                aperture = aperture
            )
        },
        onCameraError = { msg ->
            showToast(msg)
        }
    )

    init {
        viewModelScope.launch(Dispatchers.Default) {
            _mfsrEngineLabel.value = vulkanMfsrEngine.name
        }
        viewModelScope.launch {
            galleryRepo.loadAll()
        }
        viewModelScope.launch {
            levelSensor.orientation
                .distinctUntilChangedBy { it.deviceRotationDeg }
                .collect { orient ->
                    cameraController.setDeviceRotationDeg(orient.deviceRotationDeg)
                    syncFramingToRendererAndController()
                }
        }
        rendererRef = MonoGlRenderer(
            onRequestRender = { requestGlRenderCallback?.invoke() },
            onSurfaceTextureReady = { st ->
                viewModelScope.launch(Dispatchers.Main) {
                    surfaceReady = true
                    cameraController.attachSurfaceTexture(st)
                    if (_hasCameraPermission.value && !_showGallery.value) {
                        cameraStarted = false
                        startActiveLens()
                    }
                }
            }
        ).also { r ->
            r.updateFilterSettings(_filterSettings.value)
            r.updateAssist(
                _peakingEnabled.value,
                _peakingColor.value,
                _peakingIntensity.value,
                _peakingSensitivity.value,
                _zebrasEnabled.value
            )
            syncFramingToRendererAndController()
        }
    }

    var requestGlRenderCallback: (() -> Unit)? = null

    fun getRenderer(): MonoGlRenderer = rendererRef!!

    fun onPermissionResult(granted: Boolean) {
        _hasCameraPermission.value = granted
        if (granted) {
            if (_lenses.value.isEmpty()) {
                val found = cameraController.discoverLenses()
                _lenses.value = found
                _activeLens.value = found.firstOrNull()
            }
            if (!_showGallery.value) {
                startActiveLens()
            }
        }
    }

    fun onLocationPermissionResult(granted: Boolean) {
        val effective = granted || locationHelper.hasLocationPermission()
        _hasLocationPermission.value = effective
        if (effective && _gpsEnabled.value && !_showGallery.value) {
            locationHelper.start()
        } else if (!effective) {
            locationHelper.stop()
        }
    }

    fun onResume() {
        _hasLocationPermission.value = locationHelper.hasLocationPermission()
        if (!_showGallery.value) {
            levelSensor.start(enableAccelerometer = _levelMode.value != LevelMode.OFF)
        }
        if (_gpsEnabled.value && _hasLocationPermission.value && !_showGallery.value) {
            locationHelper.start()
        }
        if (_hasCameraPermission.value && !_showGallery.value) {
            startActiveLens()
        }
    }

    fun onPause() {
        levelSensor.stop()
        locationHelper.stop()
        stopCamera()
    }

    fun onGlViewDetached() {
        surfaceReady = false
        requestGlRenderCallback = null
        stopCamera()
        cameraController.attachSurfaceTexture(null)
    }

    private fun startActiveLens() {
        val lens = _activeLens.value ?: return
        if (!surfaceReady || cameraStarted) return
        cameraStarted = true
        cameraController.configureInitialState(
            zoom = _zoom.value,
            fMode = _focusMode.value,
            manualFocusDist = _manualFocusDist.value,
            expMode = _exposureMode.value,
            expNs = _manualExposureNs.value,
            iso = _manualIso.value,
            ev = _ev.value,
            aeLock = _aeLocked.value
        )
        cameraController.setDeviceRotationDeg(levelSensor.orientation.value.deviceRotationDeg)
        cameraController.setEttrEvOffset(if (_ettrEnabled.value) _ettrTrimEv.value else 0f)
        val isZsl = _captureMode.value == CaptureMode.ZSL_RAW && lens.rawSupported
        cameraController.start(lens, _captureDng.value || isZsl, zslRaw = isZsl)
    }

    private fun stopCamera() {
        if (!cameraStarted) return
        cameraStarted = false
        cameraController.stop()
    }

    fun toggleLang() {
        val next = if (_lang.value == AppLang.PT) AppLang.EN else AppLang.PT
        _lang.value = next
        _strings.value = stringsFor(next)
        prefs.saveLang(next)
        hapticLight()
    }

    fun updateViewfinderSize(width: Int, height: Int) {
        if (width > 0 && height > 0) {
            lastVfWidth = width
            lastVfHeight = height
            syncFramingToRendererAndController()
        }
    }

    fun updateFramingInsets(topInsetPx: Int, bottomInsetPx: Int) {
        val cleanTop = topInsetPx.coerceAtLeast(0)
        val cleanBottom = bottomInsetPx.coerceAtLeast(0)
        if (cleanTop != lastTopInsetPx || cleanBottom != lastBottomInsetPx) {
            lastTopInsetPx = cleanTop
            lastBottomInsetPx = cleanBottom
            syncFramingToRendererAndController()
        }
    }

    private fun syncFramingToRendererAndController() {
        val devRot = levelSensor.orientation.value.deviceRotationDeg
        val isLand = devRot == 90 || devRot == 270
        val mode = _aspectRatio.value
        rendererRef?.updateFraming(mode, isLand, lastTopInsetPx, lastBottomInsetPx)
        val frame = AspectFrameMath.computeScreenFrame(
            containerW = lastVfWidth,
            containerH = lastVfHeight,
            topInsetPx = lastTopInsetPx,
            bottomInsetPx = lastBottomInsetPx,
            mode = mode,
            isLandscape = isLand
        )
        cameraController.updateViewAspect(frame.width, frame.height)
    }

    fun openGallery() {
        cancelCountdown()
        stopTrackingInternal(resetAfToCenter = false)
        _activeTab.value = null
        _showGallery.value = true
        levelSensor.stop()
        locationHelper.stop()
        stopCamera()
    }

    fun closeGallery() {
        _showGallery.value = false
        levelSensor.start(enableAccelerometer = _levelMode.value != LevelMode.OFF)
        if (_gpsEnabled.value && _hasLocationPermission.value) locationHelper.start()
        if (_hasCameraPermission.value) startActiveLens()
    }

    fun selectLens(lens: LensOption) {
        if (_activeLens.value?.cameraId == lens.cameraId) return
        stopTrackingInternal(resetAfToCenter = false)
        _aeLocked.value = false
        cameraController.setAeLock(false)
        _activeLens.value = lens
        val newZoom = 1.0f.coerceIn(lens.minZoom, lens.maxZoom)
        _zoom.value = newZoom
        _manualFocusDist.value = null
        if (cameraStarted) {
            cameraStarted = false
            startActiveLens()
        }
        hapticLight()
    }

    fun setZoom(value: Float) {
        val lens = _activeLens.value ?: return
        val clamped = value.coerceIn(lens.minZoom, lens.maxZoom)
        _zoom.value = clamped
        cameraController.updateZoom(clamped)
    }

    fun resetZoom() {
        setZoom(1.0f)
        hapticLight()
    }

    fun onTapToFocus(xNorm: Float, yNorm: Float) {
        val current = _focusReticle.value
        if (current != null && kotlin.math.hypot((xNorm - current.xNorm).toDouble(), (yNorm - current.yNorm).toDouble()) < 0.07) {
            stopTrackingInternal(resetAfToCenter = true)
            hapticLight()
            return
        }

        if (_manualFocusDist.value != null) {
            _manualFocusDist.value = null
        }

        val tapTs = System.currentTimeMillis()
        _focusReticle.value = FocusReticleState(
            xNorm = xNorm,
            yNorm = yNorm,
            working = true,
            tracking = false,
            timestampMs = tapTs
        )
        cameraController.startTrackingAtScreen(xNorm, yNorm)

        // Safety fallback in case AF_STATE doesn't settle quickly (e.g. fixed-focus front/ultrawide)
        reticleJob?.cancel()
        reticleJob = viewModelScope.launch {
            delay(1900)
            _focusReticle.update { cur ->
                if (cur != null && cur.timestampMs == tapTs && cur.working) {
                    cur.copy(working = false, tracking = (_focusMode.value == FocusMode.CONTINUOUS))
                } else {
                    cur
                }
            }
        }
        hapticLight()
    }

    fun toggleFocusMode() {
        reticleJob?.cancel()
        cameraController.stopTracking(resetToFullAuto = false)
        val next = if (_focusMode.value == FocusMode.CONTINUOUS) FocusMode.SINGLE_SHOT else FocusMode.CONTINUOUS
        _focusMode.value = next
        _manualFocusDist.value = null
        prefs.saveFocusMode(next)
        if (next == FocusMode.SINGLE_SHOT) {
            val prev = _focusReticle.value
            val fx = prev?.xNorm ?: 0.5f
            val fy = prev?.yNorm ?: 0.5f
            _focusReticle.value = FocusReticleState(
                xNorm = fx,
                yNorm = fy,
                working = true,
                tracking = false,
                timestampMs = System.currentTimeMillis()
            )
            cameraController.updateFocus(
                xNorm = fx,
                yNorm = fy,
                mode = next,
                manualDist = null,
                triggerAf = true,
                spotActive = true
            )
        } else {
            _focusReticle.value = null
            cameraController.updateFocus(
                xNorm = 0.5f,
                yNorm = 0.5f,
                mode = next,
                manualDist = null,
                triggerAf = false,
                spotActive = false
            )
        }
        hapticLight()
    }

    fun setManualFocusDistance(dist: Float?) {
        if (dist != null) {
            stopTrackingInternal(resetAfToCenter = false)
        }
        _manualFocusDist.value = dist
        cameraController.updateFocus(manualDist = dist, triggerAf = false)
    }

    private fun stopTrackingInternal(resetAfToCenter: Boolean) {
        reticleJob?.cancel()
        cameraController.stopTracking(resetToFullAuto = resetAfToCenter)
        _focusReticle.value = null
    }

    fun onLongPressLockAeAf(xNorm: Float, yNorm: Float) {
        if (_manualFocusDist.value != null) {
            _manualFocusDist.value = null
        }
        val tapTs = System.currentTimeMillis()
        _focusReticle.value = FocusReticleState(
            xNorm = xNorm,
            yNorm = yNorm,
            working = true,
            tracking = false,
            timestampMs = tapTs
        )
        cameraController.startTrackingAtScreen(xNorm, yNorm)
        if (_exposureMode.value == ExposureMode.AUTO) {
            _aeLocked.value = true
            cameraController.setAeLock(true)
            showToast(_strings.value.aeAfLockedToast)
        }
        reticleJob?.cancel()
        reticleJob = viewModelScope.launch {
            delay(1900)
            _focusReticle.update { cur ->
                if (cur != null && cur.timestampMs == tapTs && cur.working) {
                    cur.copy(working = false, tracking = (_focusMode.value == FocusMode.CONTINUOUS))
                } else {
                    cur
                }
            }
        }
        hapticMedium()
    }

    fun toggleAeLock() {
        if (_exposureMode.value == ExposureMode.MANUAL) return
        val next = !_aeLocked.value
        _aeLocked.value = next
        cameraController.setAeLock(next)
        showToast(if (next) _strings.value.aeLockedToast else _strings.value.aeUnlockedToast)
        hapticLight()
    }

    fun setExposureMode(mode: ExposureMode) {
        _exposureMode.value = mode
        if (mode == ExposureMode.MANUAL) {
            _aeLocked.value = false
            _ettrTrimEv.value = 0f
            cameraController.setEttrEvOffset(0f)
        }
        prefs.saveExposure(mode, _manualExposureNs.value, _manualIso.value, _ev.value)
        cameraController.updateExposure(mode, _manualExposureNs.value, _manualIso.value, _ev.value)
        hapticLight()
    }

    fun setManualShutterAndIso(exposureNs: Long, iso: Int) {
        _exposureMode.value = ExposureMode.MANUAL
        _aeLocked.value = false
        _ettrTrimEv.value = 0f
        cameraController.setEttrEvOffset(0f)
        _manualExposureNs.value = exposureNs
        _manualIso.value = iso
        prefs.saveExposure(ExposureMode.MANUAL, exposureNs, iso, _ev.value)
        cameraController.updateExposure(ExposureMode.MANUAL, exposureNs, iso, _ev.value)
    }

    fun setEv(evVal: Float) {
        val clamped = evVal.coerceIn(-2.0f, 2.0f)
        _exposureMode.value = ExposureMode.AUTO
        _ev.value = clamped
        prefs.saveExposure(ExposureMode.AUTO, _manualExposureNs.value, _manualIso.value, clamped)
        cameraController.updateExposure(ExposureMode.AUTO, _manualExposureNs.value, _manualIso.value, clamped)
    }

    fun setCaptureMode(mode: CaptureMode) {
        if (mode == CaptureMode.ZSL_RAW && _activeLens.value?.rawSupported == false) {
            showToast(_strings.value.zslNoRawSupported)
            return
        }
        _captureMode.value = mode
        prefs.saveCaptureMode(mode)
        val isZsl = mode == CaptureMode.ZSL_RAW
        cameraController.restartWithOutputOptions(
            captureDng = _captureDng.value || isZsl,
            zslRaw = isZsl
        )
        hapticLight()
    }

    fun toggleCaptureDng() = setCaptureDng(!_captureDng.value)

    fun setCaptureDng(enabled: Boolean) {
        if (_captureDng.value == enabled) return
        _captureDng.value = enabled
        prefs.saveCaptureDng(enabled)
        val isZsl = _captureMode.value == CaptureMode.ZSL_RAW
        cameraController.restartWithOutputOptions(
            captureDng = enabled || isZsl,
            zslRaw = isZsl
        )
        hapticLight()
    }

    fun cycleLevel() = setLevelMode(_levelMode.value.next())

    fun setLevelMode(mode: LevelMode) {
        if (_levelMode.value == mode) return
        _levelMode.value = mode
        prefs.saveLevelMode(mode)
        if (!_showGallery.value) {
            levelSensor.start(enableAccelerometer = mode != LevelMode.OFF)
        }
        showToast(_strings.value.levelModeLabel(mode))
        hapticLight()
    }

    fun setLevelThickness(thickness: LevelThickness) {
        if (_levelThickness.value == thickness) return
        _levelThickness.value = thickness
        prefs.saveLevelThickness(thickness)
        hapticLight()
    }

    fun setAspectRatio(mode: AspectRatioMode) {
        if (_aspectRatio.value == mode) return
        _aspectRatio.value = mode
        prefs.saveAspectRatio(mode)
        syncFramingToRendererAndController()
        showToast("${_strings.value.aspectRatioLabel}: ${mode.label}")
        hapticLight()
    }

    fun toggleAutoExport() {
        val next = !_autoExportEnabled.value
        _autoExportEnabled.value = next
        prefs.saveAutoExport(next)
        hapticLight()
    }

    fun toggleEnhancedJpeg() {
        val next = !_enhancedJpegEnabled.value
        _enhancedJpegEnabled.value = next
        prefs.saveEnhancedJpeg(next)
        hapticLight()
    }

    fun toggleHistogram() {
        val next = if (_scopeMode.value == ScopeMode.OFF) ScopeMode.HISTOGRAM else ScopeMode.OFF
        setScopeMode(next)
    }

    fun cycleScopeMode() {
        val next = when (_scopeMode.value) {
            ScopeMode.HISTOGRAM -> ScopeMode.WAVEFORM
            ScopeMode.WAVEFORM -> ScopeMode.HISTOGRAM
            ScopeMode.OFF -> ScopeMode.HISTOGRAM
        }
        setScopeMode(next)
    }

    fun setScopeMode(mode: ScopeMode) {
        _scopeMode.value = mode
        _histogramEnabled.value = mode != ScopeMode.OFF
        prefs.saveScopeMode(mode)
        hapticLight()
    }

    fun toggleEttr() {
        val next = !_ettrEnabled.value
        _ettrEnabled.value = next
        prefs.saveEttrEnabled(next)
        if (!next) {
            _ettrTrimEv.value = 0f
            cameraController.setEttrEvOffset(0f)
        }
        showToast(if (next) _strings.value.ettrEnabledToast else _strings.value.ettrDisabledToast)
        hapticLight()
    }

    fun setMfsrScale(scale: MfsrScale) {
        if (_mfsrScale.value == scale) return
        _mfsrScale.value = scale
        prefs.saveMfsrScale(scale)
        hapticLight()
    }

    fun toggleZslAutoProcess() {
        val next = !_zslAutoProcess.value
        _zslAutoProcess.value = next
        prefs.saveZslAutoProcess(next)
        hapticLight()
    }

    fun toggleGps(onNeedPermission: () -> Unit) {
        val wantEnable = !_gpsEnabled.value
        if (wantEnable && !locationHelper.hasLocationPermission()) {
            _gpsEnabled.value = true
            prefs.saveGpsEnabled(true)
            onNeedPermission()
            hapticLight()
            return
        }
        _gpsEnabled.value = wantEnable
        prefs.saveGpsEnabled(wantEnable)
        if (wantEnable && _hasLocationPermission.value && !_showGallery.value) {
            locationHelper.start()
        } else {
            locationHelper.stop()
        }
        hapticLight()
    }

    fun cycleGrid() = setGridMode(_gridMode.value.next())

    fun setGridMode(mode: GridMode) {
        if (_gridMode.value == mode) return
        _gridMode.value = mode
        prefs.saveGridMode(mode)
        showToast(_strings.value.gridLabel(mode))
        hapticLight()
    }

    fun cycleTimer() {
        val next = when (_timerSeconds.value) {
            0 -> 3
            3 -> 10
            else -> 0
        }
        setTimerSeconds(next)
    }

    fun setTimerSeconds(seconds: Int) {
        val clean = if (seconds == 3 || seconds == 10) seconds else 0
        if (_timerSeconds.value == clean) return
        _timerSeconds.value = clean
        prefs.saveTimerSeconds(clean)
        hapticLight()
    }

    fun setPeakingEnabled(enabled: Boolean) {
        _peakingEnabled.value = enabled
        prefs.savePeakingEnabled(enabled)
        syncAssistToGpu()
        hapticLight()
    }

    fun setPeakingColor(color: PeakingColorId) {
        _peakingColor.value = color
        prefs.savePeakingColor(color)
        syncAssistToGpu()
        hapticLight()
    }

    fun setPeakingIntensity(intensity: Float) {
        _peakingIntensity.value = intensity.coerceIn(10f, 100f)
        prefs.savePeakingIntensity(_peakingIntensity.value)
        syncAssistToGpu()
    }

    fun setPeakingSensitivity(sensitivity: Float) {
        _peakingSensitivity.value = sensitivity.coerceIn(10f, 100f)
        prefs.savePeakingSensitivity(_peakingSensitivity.value)
        syncAssistToGpu()
    }

    fun setZebrasEnabled(enabled: Boolean) {
        _zebrasEnabled.value = enabled
        prefs.saveZebrasEnabled(enabled)
        syncAssistToGpu()
        hapticLight()
    }

    private fun syncAssistToGpu() {
        rendererRef?.updateAssist(
            _peakingEnabled.value,
            _peakingColor.value,
            _peakingIntensity.value,
            _peakingSensitivity.value,
            _zebrasEnabled.value
        )
    }

    fun toggleTab(tab: ControlTab) {
        _activeTab.value = if (_activeTab.value == tab) null else tab
        hapticLight()
    }

    fun closeDrawer() {
        _activeTab.value = null
    }

    fun updateFilterSettings(newSettings: FilterSettings, immediateSave: Boolean = false) {
        _filterSettings.value = newSettings
        val floatLut = CurveMath.generateFloatLut1024(newSettings)
        byteLut256 = CurveMath.generateByteLut256FromFloat1024(floatLut)
        rendererRef?.updateFilterSettings(newSettings, floatLut)
        saveFilterJob?.cancel()
        if (immediateSave) {
            prefs.saveFilterSettings(newSettings)
        } else {
            saveFilterJob = viewModelScope.launch(Dispatchers.IO) {
                delay(250)
                prefs.saveFilterSettings(newSettings)
            }
        }
    }

    fun resetFilterSettings() {
        updateFilterSettings(FilterSettings(), immediateSave = true)
        hapticLight()
    }

    fun applyRecipe(recipe: FilmRecipe) {
        updateFilterSettings(recipe.settings, immediateSave = true)
        hapticLight()
    }

    fun saveCustomRecipe(name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        val newRecipe = FilmRecipe(
            id = "custom-${System.currentTimeMillis()}",
            name = clean,
            isBuiltIn = false,
            settings = _filterSettings.value
        )
        val updated = listOf(newRecipe) + _customRecipes.value
        _customRecipes.value = updated
        prefs.saveCustomRecipes(updated)
        hapticLight()
    }

    fun deleteCustomRecipe(id: String) {
        val updated = _customRecipes.value.filterNot { it.id == id }
        _customRecipes.value = updated
        prefs.saveCustomRecipes(updated)
    }

    fun onShutterPressed() {
        if (_isCapturing.value) return
        if (_countdownRemaining.value != null) {
            cancelCountdown()
            return
        }
        val sec = _timerSeconds.value
        if (sec > 0) {
            timerJob = viewModelScope.launch {
                for (s in sec downTo 1) {
                    _countdownRemaining.value = s
                    hapticLight()
                    delay(1000)
                }
                _countdownRemaining.value = null
                executeCapture()
            }
        } else {
            executeCapture()
        }
    }

    fun cancelCountdown() {
        timerJob?.cancel()
        timerJob = null
        _countdownRemaining.value = null
    }

    private fun executeCapture() {
        if (_isCapturing.value) return
        _isCapturing.value = true
        hapticMedium()

        val mode = _captureMode.value
        val settingsSnap = _filterSettings.value
        val aspectSnap = _aspectRatio.value
        val devRotSnap = levelSensor.orientation.value.deviceRotationDeg
        val wantDng = _captureDng.value
        val wantAutoExport = _autoExportEnabled.value
        val currentZoom = _zoom.value
        val activeLoc = if (_gpsEnabled.value && _hasLocationPermission.value) locationHelper.currentLocation.value else null
        val renderer = rendererRef

        if (mode == CaptureMode.FAST || renderer == null) {
            val activeMeta = cameraController.getActiveCaptureMetadata()
            cameraController.ensureFocusSettled {
                // Instant GPU FBO snapshot once focus is settled
                renderer?.requestSnapshot(includeOriginalColor = wantDng, highResScale = 1.0f) { bwBmp, origBmp ->
                    viewModelScope.launch {
                        var finalBw: Bitmap? = null
                        var finalOrig: Bitmap? = null
                        try {
                            finalBw = rotateBitmapUpright(bwBmp, devRotSnap)
                            if (finalBw !== bwBmp) bwBmp.recycle()
                            finalOrig = origBmp?.let { o ->
                                rotateBitmapUpright(o, devRotSnap).also { rot ->
                                    if (rot !== o) o.recycle()
                                }
                            }
                            val ts = System.currentTimeMillis()
                            val saved = galleryRepo.saveNewPhoto(
                                id = ts.toString(),
                                bwBitmap = finalBw,
                                originalFileOrBitmap = finalOrig,
                                dngTempFile = null,
                                captureMode = mode,
                                settings = settingsSnap,
                                timestamp = ts,
                                iso = activeMeta.iso,
                                exposureTimeNs = activeMeta.exposureTimeNs,
                                zoomRatio = currentZoom,
                                focalLengthMm = activeMeta.focalLengthMm,
                                focalLength35mm = activeMeta.focalLength35mm,
                                aperture = activeMeta.aperture,
                                exifSourceFile = null,
                                location = activeLoc
                            )
                            if (wantAutoExport) {
                                autoExportSavedPhoto(saved, includeDng = false)
                            }
                            showToast(_strings.value.fastSaved(wantDng))
                        } catch (t: Throwable) {
                            showToast(_strings.value.captureError)
                        } finally {
                            if (finalBw != null) finalBw.recycle() else bwBmp.recycle()
                            if (finalOrig != null) finalOrig.recycle() else origBmp?.recycle()
                            _isCapturing.value = false
                        }
                    }
                } ?: run { _isCapturing.value = false }
            }
            return
        }

        if (mode == CaptureMode.ZSL_RAW && _activeLens.value?.rawSupported == true) {
            val mfsrScaleSnap = _mfsrScale.value
            renderer.requestSnapshot(includeOriginalColor = false, highResScale = 1.0f) { previewBwBmp, _ ->
                cameraController.grabZslRawBurst(
                    onSuccess = { snapshot ->
                        viewModelScope.launch {
                            var uprightPreview: Bitmap? = null
                            try {
                                uprightPreview = rotateBitmapUpright(previewBwBmp, devRotSnap)
                                if (uprightPreview !== previewBwBmp) previewBwBmp.recycle()

                                val ts = System.currentTimeMillis()
                                val photoId = ts.toString()
                                val burstDir = galleryRepo.createBurstDir(photoId)
                                val manifest = BurstStorage.saveBurstBundle(
                                    bundleDir = burstDir,
                                    photoId = photoId,
                                    timestampMs = ts,
                                    cameraId = snapshot.cameraId,
                                    chars = snapshot.characteristics,
                                    frames = snapshot.frames,
                                    jpegOrientation = snapshot.jpegOrientation,
                                    isFront = snapshot.isFront,
                                    zoomRatio = snapshot.zoomRatio,
                                    focalLength35mm = snapshot.focalLength35mm,
                                    aspectRatio = aspectSnap,
                                    settings = settingsSnap,
                                    mfsrScale = mfsrScaleSnap,
                                    location = activeLoc
                                )

                                val anchorDngFile = File(burstDir, "anchor.dng").takeIf { it.exists() && it.length() > 0L }
                                val saved = galleryRepo.saveNewPhoto(
                                    id = photoId,
                                    bwBitmap = uprightPreview,
                                    originalFileOrBitmap = null,
                                    dngTempFile = anchorDngFile,
                                    captureMode = CaptureMode.ZSL_RAW,
                                    settings = settingsSnap,
                                    timestamp = ts,
                                    iso = manifest.iso,
                                    exposureTimeNs = manifest.exposureTimeNs,
                                    zoomRatio = manifest.zoomRatio,
                                    focalLengthMm = manifest.focalLengthMm,
                                    focalLength35mm = manifest.focalLength35mm,
                                    aperture = manifest.aperture,
                                    exifSourceFile = null,
                                    location = activeLoc,
                                    burstStatus = BurstStatus.PENDING,
                                    burstDirPath = burstDir.absolutePath,
                                    burstFrameCount = manifest.frameCount,
                                    mfsrScale = mfsrScaleSnap
                                )
                                uprightPreview.recycle()
                                uprightPreview = null
                                _isCapturing.value = false

                                if (_zslAutoProcess.value) {
                                    viewModelScope.launch {
                                        processSingleBurst(saved.id, showToastOnDone = true)
                                    }
                                } else {
                                    showToast(_strings.value.zslBurstSaved(manifest.frameCount))
                                }
                            } catch (t: Throwable) {
                                uprightPreview?.recycle() ?: previewBwBmp.recycle()
                                _isCapturing.value = false
                                showToast(_strings.value.captureError)
                            }
                        }
                    },
                    onError = { _ ->
                        // Seamless fallback to single full-sensor RAW + JPEG if ZSL buffer wasn't ready yet
                        previewBwBmp.recycle()
                        runFullSensorCaptureFlow(
                            mode = CaptureMode.SENSOR_MAX,
                            settingsSnap = settingsSnap,
                            aspectSnap = aspectSnap,
                            wantDng = true,
                            wantAutoExport = wantAutoExport,
                            currentZoom = currentZoom,
                            activeLoc = activeLoc,
                            renderer = renderer
                        )
                    }
                )
            }
            return
        }

        runFullSensorCaptureFlow(
            mode = mode,
            settingsSnap = settingsSnap,
            aspectSnap = aspectSnap,
            wantDng = wantDng,
            wantAutoExport = wantAutoExport,
            currentZoom = currentZoom,
            activeLoc = activeLoc,
            renderer = renderer
        )
    }

    private fun runFullSensorCaptureFlow(
        mode: CaptureMode,
        settingsSnap: FilterSettings,
        aspectSnap: AspectRatioMode,
        wantDng: Boolean,
        wantAutoExport: Boolean,
        currentZoom: Float,
        activeLoc: android.location.Location?,
        renderer: MonoGlRenderer?
    ) {
        if (renderer == null) {
            _isCapturing.value = false
            return
        }
        // First grab instant freeze-frame from live GPU so there is NEVER a white flash during capture/processing
        renderer.requestSnapshot(includeOriginalColor = false, highResScale = 1.0f) { freezeBmp, _ ->
            _freezeBitmap.value = freezeBmp

            cameraController.captureFullSensorStill(
                wantRaw = wantDng && (mode == CaptureMode.SENSOR_MAX || mode == CaptureMode.STREAM_4K),
                location = activeLoc,
                onSuccess = { output ->
                    viewModelScope.launch {
                        try {
                            val (bwBmp, origBmp) = OffscreenGpuProcessor.processFile(
                                sourceFile = output.jpegFile,
                                settings = settingsSnap,
                                aspectMode = aspectSnap,
                                enhancedJpeg = _enhancedJpegEnabled.value
                            )
                            val ts = System.currentTimeMillis()
                            val origSource: Any? = if (wantDng) {
                                if (aspectSnap == AspectRatioMode.RATIO_4_3) output.jpegFile else origBmp
                            } else {
                                null
                            }
                            val saved = galleryRepo.saveNewPhoto(
                                id = ts.toString(),
                                bwBitmap = bwBmp,
                                originalFileOrBitmap = origSource,
                                dngTempFile = output.dngFile,
                                captureMode = mode,
                                settings = settingsSnap,
                                timestamp = ts,
                                iso = output.iso,
                                exposureTimeNs = output.exposureTimeNs,
                                zoomRatio = currentZoom,
                                focalLengthMm = output.focalLengthMm,
                                focalLength35mm = output.focalLength35mm,
                                aperture = output.aperture,
                                exifSourceFile = output.jpegFile,
                                location = activeLoc
                            )
                            output.jpegFile.delete()
                            if (wantAutoExport) {
                                autoExportSavedPhoto(saved, includeDng = wantDng)
                            }
                            val mp = String.format(Locale.US, "%.1f", (bwBmp.width * bwBmp.height) / 1_000_000f)
                            showToast(_strings.value.sensorMaxSaved(mp, output.dngFile != null))
                            bwBmp.recycle()
                            origBmp?.recycle()
                        } catch (t: Throwable) {
                            showToast(_strings.value.captureError)
                        } finally {
                            val oldFreeze = _freezeBitmap.value
                            _freezeBitmap.value = null
                            oldFreeze?.recycle()
                            _isCapturing.value = false
                        }
                    }
                },
                onError = { _ ->
                    viewModelScope.launch {
                        val oldFreeze = _freezeBitmap.value
                        _freezeBitmap.value = null
                        oldFreeze?.recycle()
                        _isCapturing.value = false
                        showToast(_strings.value.captureError)
                    }
                }
            )
        }
    }

    private fun rotateBitmapUpright(src: Bitmap, deviceRotationDeg: Int): Bitmap {
        val clockwiseDeg = (360 - ((deviceRotationDeg % 360) + 360) % 360) % 360
        if (clockwiseDeg == 0) return src
        val matrix = android.graphics.Matrix().apply {
            postRotate(clockwiseDeg.toFloat())
        }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
    }

    private suspend fun autoExportSavedPhoto(photo: CapturedPhoto, includeDng: Boolean) {
        withContext(Dispatchers.IO) {
            runCatching {
                val bwFile = File(photo.bwPath)
                if (bwFile.exists()) {
                    MediaExporter.saveFileToAndroidGallery(
                        ctx,
                        bwFile,
                        "MONO_${photo.timestamp}.jpg",
                        "image/jpeg",
                        photo.timestamp
                    )
                }
                if (includeDng) {
                    val dngFile = photo.dngPath?.let { File(it) }?.takeIf { it.exists() }
                    if (dngFile != null) {
                        MediaExporter.saveFileToAndroidGallery(
                            ctx,
                            dngFile,
                            "RAW_${photo.timestamp}.dng",
                            "image/x-adobe-dng",
                            photo.timestamp
                        )
                    }
                }
            }
        }
    }

    suspend fun saveEditedCopy(sourcePhoto: CapturedPhoto, editSettings: FilterSettings): Boolean {
        return withContext(Dispatchers.IO) {
            try {
                val srcFile = File(sourcePhoto.originalPath ?: sourcePhoto.bwPath)
                val (bwBmp, origBmp) = OffscreenGpuProcessor.processFile(srcFile, editSettings, enhancedJpeg = _enhancedJpegEnabled.value)
                val ts = System.currentTimeMillis()
                galleryRepo.saveNewPhoto(
                    id = ts.toString(),
                    bwBitmap = bwBmp,
                    originalFileOrBitmap = sourcePhoto.originalPath?.let { File(it) },
                    dngTempFile = null,
                    captureMode = sourcePhoto.captureMode,
                    settings = editSettings,
                    timestamp = ts,
                    iso = sourcePhoto.iso,
                    exposureTimeNs = sourcePhoto.exposureTimeNs,
                    zoomRatio = sourcePhoto.zoomRatio,
                    focalLengthMm = sourcePhoto.focalLengthMm,
                    focalLength35mm = sourcePhoto.focalLength35mm,
                    aperture = sourcePhoto.aperture,
                    exifSourceFile = srcFile,
                    location = null,
                    latitude = sourcePhoto.latitude,
                    longitude = sourcePhoto.longitude,
                    altitude = sourcePhoto.altitude
                )
                bwBmp.recycle()
                origBmp?.recycle()
                showToast(_strings.value.saveCopySuccess)
                true
            } catch (_: Throwable) {
                showToast(_strings.value.saveError)
                false
            }
        }
    }

    suspend fun deletePhotos(ids: Set<String>) {
        galleryRepo.deletePhotos(ids)
        val n = ids.size
        showToast(if (n == 1) _strings.value.photoDeleted else _strings.value.photosDeleted(n))
    }

    suspend fun exportSingle(photo: CapturedPhoto, target: String) {
        try {
            when (target) {
                "dng" -> {
                    val dng = photo.dngPath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }
                    if (dng != null) {
                        MediaExporter.saveFileToAndroidGallery(ctx, dng, "RAW_${photo.timestamp}.dng", "image/x-adobe-dng", photo.timestamp)
                        showToast(_strings.value.savedDngSuccess)
                    } else {
                        showToast(_strings.value.noDngAvailable)
                    }
                }
                "color" -> {
                    val orig = photo.originalPath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }
                    if (orig != null) {
                        MediaExporter.saveFileToAndroidGallery(ctx, orig, "ORIG_${photo.timestamp}.jpg", "image/jpeg", photo.timestamp)
                        showToast(_strings.value.savedColorSuccess)
                    } else {
                        showToast(_strings.value.saveError)
                    }
                }
                else -> { // "bw"
                    val bw = File(photo.bwPath)
                    if (bw.exists() && bw.length() > 0L) {
                        MediaExporter.saveFileToAndroidGallery(ctx, bw, "MONO_${photo.timestamp}.jpg", "image/jpeg", photo.timestamp)
                        showToast(_strings.value.savedBwSuccess)
                    } else {
                        showToast(_strings.value.saveError)
                    }
                }
            }
        } catch (_: Throwable) {
            showToast(_strings.value.saveError)
        }
    }

    suspend fun exportBatch(
        selectedPhotos: List<CapturedPhoto>,
        mode: String, // "bw" | "dng" | "both"
        onProgress: (done: Int, total: Int) -> Unit
    ): Boolean {
        data class ExportTask(val file: File, val name: String, val mime: String, val timestamp: Long)
        val tasks = mutableListOf<ExportTask>()
        for (p in selectedPhotos) {
            if (mode == "bw" || mode == "both") {
                val bw = File(p.bwPath)
                if (bw.exists() && bw.length() > 0L) tasks.add(ExportTask(bw, "MONO_${p.timestamp}.jpg", "image/jpeg", p.timestamp))
            }
            if (mode == "dng" || mode == "both") {
                val dng = p.dngPath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }
                if (dng != null) {
                    tasks.add(ExportTask(dng, "RAW_${p.timestamp}.dng", "image/x-adobe-dng", p.timestamp))
                }
            }
        }
        if (tasks.isEmpty()) {
            if (mode == "dng") {
                showToast(_strings.value.noDngSelected)
            } else {
                showToast(_strings.value.saveError)
            }
            return false
        }

        var ok = 0
        var fail = 0
        onProgress(0, tasks.size)
        for ((idx, task) in tasks.withIndex()) {
            try {
                MediaExporter.saveFileToAndroidGallery(ctx, task.file, task.name, task.mime, task.timestamp)
                ok++
            } catch (_: Throwable) {
                fail++
            }
            onProgress(idx + 1, tasks.size)
        }
        if (ok > 0) hapticLight()
        if (fail == 0) {
            showToast(_strings.value.batchExportSuccess(ok))
            return true
        } else if (ok > 0) {
            showToast(_strings.value.batchExportPartial(ok, fail))
            return true
        } else {
            showToast(_strings.value.saveError)
            return false
        }
    }

    suspend fun openInSnapseed(photo: CapturedPhoto, format: String) {
        try {
            if (format == "dng") {
                val dng = photo.dngPath?.let { File(it) }?.takeIf { it.exists() }
                if (dng != null) {
                    MediaExporter.openInSnapseed(ctx, dng, "RAW_${photo.timestamp}.dng", "image/x-adobe-dng")
                    return
                }
            }
            val bw = File(photo.bwPath)
            MediaExporter.openInSnapseed(ctx, bw, "MONO_${photo.timestamp}.jpg", "image/jpeg")
        } catch (t: Throwable) {
            val msg = t.message ?: ""
            if (msg.contains("SNAPSEED_NOT_INSTALLED")) {
                showToast(_strings.value.snapseedNotInstalled)
            } else {
                showToast(_strings.value.snapseedError)
            }
        }
    }

    suspend fun processSingleBurst(
        photoId: String,
        overrideScale: MfsrScale? = null,
        showToastOnDone: Boolean = true
    ): Boolean {
        return withContext(Dispatchers.IO) {
            burstMutex.withLock {
                val photo = photos.value.firstOrNull { it.id == photoId } ?: return@withLock false
                val dirPath = photo.burstDirPath ?: return@withLock false
                val bundleDir = File(dirPath)
                val manifest = BurstStorage.loadManifest(bundleDir)
                if (manifest == null) {
                    galleryRepo.markBurstStatus(photoId, BurstStatus.FAILED, "MANIFEST_MISSING")
                    if (showToastOnDone) showToast(_strings.value.zslProcessedError)
                    return@withLock false
                }

                val effectiveScale = overrideScale ?: photo.mfsrScale
                _processingBurstId.value = photoId
                _singleBurstProgress.value = 0f
                galleryRepo.markBurstStatus(photoId, BurstStatus.PROCESSING, null)

                try {
                    val merged = burstMergeEngine.mergeBurst(
                        bundleDir = bundleDir,
                        manifest = manifest,
                        targetScale = effectiveScale,
                        onProgress = { p -> _singleBurstProgress.value = p * 0.85f }
                    )

                    val bwBmp = OffscreenGpuProcessor.processBitmapOnly(
                        sourceBitmap = merged.colorBitmap,
                        settings = manifest.settings,
                        aspectMode = null // already cropped in merge output
                    )
                    _singleBurstProgress.value = 0.94f

                    val tmpDng = File(ctx.cacheDir, "MERGED_${photoId}.dng")
                    val hasDng = BurstStorage.writeMergedDngIfPossible(
                        photoId = photoId,
                        bundleDir = bundleDir,
                        manifest = manifest,
                        mergedRawBytes = merged.mergedRawBytes,
                        outDngFile = tmpDng
                    )

                    val updated = galleryRepo.applyMergedBurstResult(
                        id = photoId,
                        bwBitmap = bwBmp,
                        colorBitmap = merged.colorBitmap,
                        mergedDngTempFile = if (hasDng) tmpDng else null,
                        usedFrames = merged.usedFrames,
                        mfsrScale = effectiveScale
                    )
                    BurstSessionCache.remove(photoId)

                    val mp = String.format(Locale.US, "%.1f", (bwBmp.width * bwBmp.height) / 1_000_000f)
                    bwBmp.recycle()
                    merged.colorBitmap.recycle()

                    if (updated != null && _autoExportEnabled.value) {
                        autoExportSavedPhoto(updated, includeDng = updated.dngPath != null)
                    }
                    _singleBurstProgress.value = 1f
                    if (showToastOnDone) {
                        showToast(_strings.value.zslProcessedSuccess(merged.usedFrames, mp))
                        hapticLight()
                    }
                    true
                } catch (t: Throwable) {
                    galleryRepo.markBurstStatus(photoId, BurstStatus.FAILED, t.message ?: "MERGE_ERROR")
                    if (showToastOnDone) showToast(_strings.value.zslProcessedError)
                    false
                } finally {
                    _processingBurstId.value = null
                    _singleBurstProgress.value = 0f
                }
            }
        }
    }

    suspend fun processAllPendingBursts() {
        val pending = photos.value.filter {
            (it.burstStatus == BurstStatus.PENDING || it.burstStatus == BurstStatus.FAILED) &&
                it.burstDirPath != null
        }.reversed() // oldest first
        if (pending.isEmpty()) return

        var okCount = 0
        _burstQueueProgress.value = 0 to pending.size
        try {
            pending.forEachIndexed { idx, photo ->
                val ok = processSingleBurst(photo.id, showToastOnDone = false)
                if (ok) okCount++
                _burstQueueProgress.value = (idx + 1) to pending.size
            }
            if (okCount > 0) {
                showToast(_strings.value.zslProcessedBatchSuccess(okCount))
                hapticLight()
            } else {
                showToast(_strings.value.zslProcessedError)
            }
        } finally {
            _burstQueueProgress.value = null
        }
    }

    private fun computeLumaScopesAndEttr(
        yBytes: ByteArray,
        w: Int,
        h: Int,
        rowStride: Int,
        rotDeg: Int,
        isFront: Boolean
    ) {
        val bins = IntArray(64)
        val rawHist = IntArray(256)
        val waveCols = 48
        val waveRows = 24
        val waveBins = IntArray(waveCols * waveRows)
        val clipCols = BooleanArray(waveCols)
        val lut = byteLut256
        val stepY = 3
        val stepX = 3
        val wf = maxOf(1, w)
        val hf = maxOf(1, h)

        var totalSamples = 0
        var clippedCount = 0

        var y = 0
        while (y < h) {
            val rowOff = y * rowStride
            val ny = y.toFloat() / hf.toFloat()
            var x = 0
            while (x < w) {
                val idx = rowOff + x
                if (idx < yBytes.size) {
                    val rawY = yBytes[idx].toInt() and 0xFF
                    rawHist[rawY]++
                    totalSamples++
                    if (rawY >= 246) clippedCount++

                    val mapped = lut[rawY]
                    val bin = (mapped ushr 2).coerceIn(0, 63)
                    bins[bin]++

                    val nx = x.toFloat() / wf.toFloat()
                    var screenX = when (rotDeg) {
                        90 -> 1f - ny
                        180 -> 1f - nx
                        270 -> ny
                        else -> nx
                    }
                    if (isFront) screenX = 1f - screenX
                    val col = (screenX * waveCols).toInt().coerceIn(0, waveCols - 1)
                    val row = ((mapped * waveRows) ushr 8).coerceIn(0, waveRows - 1)
                    waveBins[col * waveRows + row]++
                    if (rawY >= 246) {
                        clipCols[col] = true
                    }
                }
                x += stepX
            }
            y += stepY
        }

        var p99 = 0
        if (totalSamples > 0) {
            val target99 = (totalSamples * 0.99f).toInt()
            var acc = 0
            for (v in 0..255) {
                acc += rawHist[v]
                if (acc >= target99) {
                    p99 = v
                    break
                }
            }
        }
        val clippedRatio = if (totalSamples > 0) clippedCount.toFloat() / totalSamples.toFloat() else 0f

        _histogramBins.value = bins
        _waveform.value = WaveformFrame(
            columns = waveCols,
            rows = waveRows,
            bins = waveBins,
            clipColumns = clipCols,
            clippedRatio = clippedRatio,
            p99Raw = p99
        )
        _rawClippedRatio.value = clippedRatio

        val now = System.currentTimeMillis()
        if (_ettrEnabled.value &&
            _exposureMode.value == ExposureMode.AUTO &&
            !_aeLocked.value &&
            !_showGallery.value &&
            totalSamples > 0 &&
            now - lastEttrEvalMs >= 260L
        ) {
            lastEttrEvalMs = now
            val curTrim = _ettrTrimEv.value
            val nextTrim = when {
                clippedRatio > 0.012f || p99 >= 245 -> (curTrim - 0.33f).coerceIn(-2.0f, 1.0f)
                clippedRatio > 0.004f || p99 >= 237 -> (curTrim - 0.17f).coerceIn(-2.0f, 1.0f)
                p99 < 204 && clippedRatio < 0.001f -> (curTrim + 0.17f).coerceIn(-2.0f, 1.0f)
                else -> curTrim
            }
            if (abs(nextTrim - curTrim) > 0.05f) {
                _ettrTrimEv.value = nextTrim
                cameraController.setEttrEvOffset(nextTrim)
            }
        }
    }

    fun showToast(msg: String) {
        _toastMessage.value = msg
        toastJob?.cancel()
        toastJob = viewModelScope.launch {
            delay(2500)
            _toastMessage.value = null
        }
    }

    private var lastZoomTickMs = 0L

    fun hapticZoomTick() {
        val now = System.currentTimeMillis()
        if (now - lastZoomTickMs < 40L) return
        lastZoomTickMs = now
        runCatching {
            val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (ctx.getSystemService(android.content.Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                ctx.getSystemService(android.content.Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                vib?.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
            } else {
                vib?.vibrate(VibrationEffect.createOneShot(10L, 45))
            }
        }
    }

    private fun hapticLight() = triggerHaptic(18L, 60)
    private fun hapticMedium() = triggerHaptic(32L, 140)

    private fun triggerHaptic(durationMs: Long, amp: Int) {
        runCatching {
            val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (ctx.getSystemService(android.content.Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                ctx.getSystemService(android.content.Context.VIBRATOR_SERVICE) as? Vibrator
            }
            vib?.vibrate(VibrationEffect.createOneShot(durationMs, amp))
        }
    }

    override fun onCleared() {
        super.onCleared()
        levelSensor.stop()
        cameraController.stop()
    }
}
