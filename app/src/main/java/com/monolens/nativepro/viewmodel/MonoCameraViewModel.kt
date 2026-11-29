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
import com.monolens.nativepro.model.PeakingColorId
import com.monolens.nativepro.sensors.LevelSensor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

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

    private val _lang = MutableStateFlow(prefs.loadLang())
    val lang: StateFlow<AppLang> = _lang.asStateFlow()

    private val _strings = MutableStateFlow(stringsFor(_lang.value))
    val strings: StateFlow<AppStrings> = _strings.asStateFlow()

    val photos: StateFlow<List<CapturedPhoto>> = galleryRepo.photos
    val rollDegrees: StateFlow<Float> = levelSensor.rollDegrees

    private val _hasCameraPermission = MutableStateFlow(false)
    val hasCameraPermission: StateFlow<Boolean> = _hasCameraPermission.asStateFlow()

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

    private val _levelEnabled = MutableStateFlow(prefs.loadLevelEnabled())
    val levelEnabled: StateFlow<Boolean> = _levelEnabled.asStateFlow()

    private val _histogramEnabled = MutableStateFlow(prefs.loadHistogramEnabled())
    val histogramEnabled: StateFlow<Boolean> = _histogramEnabled.asStateFlow()

    private val _gridMode = MutableStateFlow(prefs.loadGridMode())
    val gridMode: StateFlow<GridMode> = _gridMode.asStateFlow()

    private val _peakingEnabled = MutableStateFlow(prefs.loadPeakingEnabled())
    val peakingEnabled: StateFlow<Boolean> = _peakingEnabled.asStateFlow()

    private val _peakingColor = MutableStateFlow(prefs.loadPeakingColor())
    val peakingColor: StateFlow<PeakingColorId> = _peakingColor.asStateFlow()

    private val _peakingIntensity = MutableStateFlow(prefs.loadPeakingIntensity())
    val peakingIntensity: StateFlow<Float> = _peakingIntensity.asStateFlow()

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

    @Volatile
    private var byteLut256 = CurveMath.generateByteLut256(_filterSettings.value)

    private var rendererRef: MonoGlRenderer? = null
    private var surfaceReady = false
    private var cameraStarted = false
    private var timerJob: Job? = null
    private var toastJob: Job? = null
    private var reticleJob: Job? = null

    val cameraController = Camera2Controller(
        context = ctx,
        onGeometryChanged = { bufW, bufH, rotDeg, sensorOrient, displayDeg, isFront ->
            rendererRef?.updateStreamGeometry(bufW, bufH, rotDeg, sensorOrient, displayDeg, isFront)
        },
        onSoftwareZoomChanged = { shaderZoom ->
            rendererRef?.updateSoftwareZoom(shaderZoom)
        },
        onYuvFrameForHistogram = { yBytes, w, h, rowStride ->
            computeHistogramBins(yBytes, w, h, rowStride)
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
        onCameraError = { msg ->
            showToast(msg)
        }
    )

    init {
        viewModelScope.launch {
            galleryRepo.loadAll()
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
                _zebrasEnabled.value
            )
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

    fun onResume() {
        if (_levelEnabled.value && !_showGallery.value) {
            levelSensor.start()
        }
        if (_hasCameraPermission.value && !_showGallery.value) {
            startActiveLens()
        }
    }

    fun onPause() {
        levelSensor.stop()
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
            ev = _ev.value
        )
        cameraController.start(lens, _captureDng.value)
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
        cameraController.updateViewAspect(width, height)
    }

    fun openGallery() {
        cancelCountdown()
        stopTrackingInternal(resetAfToCenter = false)
        _activeTab.value = null
        _showGallery.value = true
        levelSensor.stop()
        stopCamera()
    }

    fun closeGallery() {
        _showGallery.value = false
        if (_levelEnabled.value) levelSensor.start()
        if (_hasCameraPermission.value) startActiveLens()
    }

    fun selectLens(lens: LensOption) {
        if (_activeLens.value?.cameraId == lens.cameraId) return
        stopTrackingInternal(resetAfToCenter = false)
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

    fun setExposureMode(mode: ExposureMode) {
        _exposureMode.value = mode
        prefs.saveExposure(mode, _manualExposureNs.value, _manualIso.value, _ev.value)
        cameraController.updateExposure(mode, _manualExposureNs.value, _manualIso.value, _ev.value)
        hapticLight()
    }

    fun setManualShutterAndIso(exposureNs: Long, iso: Int) {
        _exposureMode.value = ExposureMode.MANUAL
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
        _captureMode.value = mode
        prefs.saveCaptureMode(mode)
        hapticLight()
    }

    fun toggleCaptureDng() = setCaptureDng(!_captureDng.value)

    fun setCaptureDng(enabled: Boolean) {
        if (_captureDng.value == enabled) return
        _captureDng.value = enabled
        prefs.saveCaptureDng(enabled)
        cameraController.restartWithRawOption(enabled)
        hapticLight()
    }

    fun toggleLevel() {
        val next = !_levelEnabled.value
        _levelEnabled.value = next
        prefs.saveLevelEnabled(next)
        if (next && !_showGallery.value) levelSensor.start() else levelSensor.stop()
        hapticLight()
    }

    fun toggleHistogram() {
        val next = !_histogramEnabled.value
        _histogramEnabled.value = next
        prefs.saveHistogramEnabled(next)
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

    fun updateFilterSettings(newSettings: FilterSettings) {
        _filterSettings.value = newSettings
        prefs.saveFilterSettings(newSettings)
        byteLut256 = CurveMath.generateByteLut256(newSettings)
        rendererRef?.updateFilterSettings(newSettings)
    }

    fun resetFilterSettings() {
        updateFilterSettings(FilterSettings())
        hapticLight()
    }

    fun applyRecipe(recipe: FilmRecipe) {
        updateFilterSettings(recipe.settings)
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
        val wantDng = _captureDng.value
        val currentZoom = _zoom.value
        val renderer = rendererRef

        if (mode == CaptureMode.FAST || renderer == null) {
            cameraController.ensureFocusSettled {
                // Instant GPU FBO snapshot once focus is settled
                renderer?.requestSnapshot(includeOriginalColor = wantDng, highResScale = 1.0f) { bwBmp, origBmp ->
                    viewModelScope.launch {
                        try {
                            val ts = System.currentTimeMillis()
                            galleryRepo.saveNewPhoto(
                                id = ts.toString(),
                                bwBitmap = bwBmp,
                                originalFileOrBitmap = origBmp,
                                dngTempFile = null,
                                captureMode = mode,
                                settings = settingsSnap,
                                timestamp = ts,
                                zoomRatio = currentZoom
                            )
                            showToast(_strings.value.fastSaved(wantDng))
                        } catch (t: Throwable) {
                            showToast(_strings.value.captureError)
                        } finally {
                            bwBmp.recycle()
                            origBmp?.recycle()
                            _isCapturing.value = false
                        }
                    }
                } ?: run { _isCapturing.value = false }
            }
            return
        }

        // First grab instant freeze-frame from live GPU so there is NEVER a white flash during capture/processing
        renderer.requestSnapshot(includeOriginalColor = false, highResScale = 1.0f) { freezeBmp, _ ->
            _freezeBitmap.value = freezeBmp

            cameraController.captureFullSensorStill(
                wantRaw = wantDng && mode == CaptureMode.SENSOR_MAX,
                onSuccess = { output ->
                    viewModelScope.launch {
                        try {
                            val (bwBmp, origBmp) = OffscreenGpuProcessor.processFile(output.jpegFile, settingsSnap)
                            val ts = System.currentTimeMillis()
                            galleryRepo.saveNewPhoto(
                                id = ts.toString(),
                                bwBitmap = bwBmp,
                                originalFileOrBitmap = if (wantDng) output.jpegFile else null,
                                dngTempFile = output.dngFile,
                                captureMode = mode,
                                settings = settingsSnap,
                                timestamp = ts,
                                iso = output.iso,
                                exposureTimeNs = output.exposureTimeNs,
                                zoomRatio = currentZoom
                            )
                            output.jpegFile.delete()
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

    suspend fun saveEditedCopy(sourcePhoto: CapturedPhoto, editSettings: FilterSettings): Boolean {
        return withContext(Dispatchers.IO) {
            try {
                val srcFile = File(sourcePhoto.originalPath ?: sourcePhoto.bwPath)
                val (bwBmp, origBmp) = OffscreenGpuProcessor.processFile(srcFile, editSettings)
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
                    zoomRatio = sourcePhoto.zoomRatio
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

    suspend fun exportSingle(photo: CapturedPhoto, saveDng: Boolean) {
        try {
            if (saveDng) {
                val dng = photo.dngPath?.let { File(it) }?.takeIf { it.exists() }
                if (dng != null) {
                    MediaExporter.saveFileToAndroidGallery(ctx, dng, "RAW_${photo.timestamp}.dng", "image/x-adobe-dng")
                    showToast(_strings.value.savedDngSuccess)
                    return
                }
                val orig = photo.originalPath?.let { File(it) }?.takeIf { it.exists() }
                if (orig != null) {
                    MediaExporter.saveFileToAndroidGallery(ctx, orig, "ORIG_${photo.timestamp}.jpg", "image/jpeg")
                    showToast(_strings.value.savedBwSuccess)
                    return
                }
            }
            val bw = File(photo.bwPath)
            MediaExporter.saveFileToAndroidGallery(ctx, bw, "MONO_${photo.timestamp}.jpg", "image/jpeg")
            showToast(_strings.value.savedBwSuccess)
        } catch (_: Throwable) {
            showToast(_strings.value.saveError)
        }
    }

    suspend fun exportBatch(
        selectedPhotos: List<CapturedPhoto>,
        mode: String, // "bw" | "dng" | "both"
        onProgress: (done: Int, total: Int) -> Unit
    ): Boolean {
        val tasks = mutableListOf<Triple<File, String, String>>()
        for (p in selectedPhotos) {
            if (mode == "bw" || mode == "both") {
                val bw = File(p.bwPath)
                if (bw.exists()) tasks.add(Triple(bw, "MONO_${p.timestamp}.jpg", "image/jpeg"))
            }
            if (mode == "dng" || mode == "both") {
                val dng = p.dngPath?.let { File(it) }?.takeIf { it.exists() }
                if (dng != null) {
                    tasks.add(Triple(dng, "RAW_${p.timestamp}.dng", "image/x-adobe-dng"))
                } else {
                    val orig = p.originalPath?.let { File(it) }?.takeIf { it.exists() }
                    if (orig != null) {
                        tasks.add(Triple(orig, "ORIG_${p.timestamp}.jpg", "image/jpeg"))
                    }
                }
            }
        }
        if (tasks.isEmpty()) return false

        var ok = 0
        var fail = 0
        onProgress(0, tasks.size)
        for ((idx, task) in tasks.withIndex()) {
            try {
                MediaExporter.saveFileToAndroidGallery(ctx, task.first, task.second, task.third)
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

    private fun computeHistogramBins(yBytes: ByteArray, w: Int, h: Int, rowStride: Int) {
        val bins = IntArray(64)
        val lut = byteLut256
        val stepY = 3
        val stepX = 3
        var y = 0
        while (y < h) {
            val rowOff = y * rowStride
            var x = 0
            while (x < w) {
                val idx = rowOff + x
                if (idx < yBytes.size) {
                    val rawY = yBytes[idx].toInt() and 0xFF
                    val mapped = lut[rawY]
                    val bin = (mapped ushr 2).coerceIn(0, 63)
                    bins[bin]++
                }
                x += stepX
            }
            y += stepY
        }
        _histogramBins.value = bins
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
