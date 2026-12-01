package com.monolens.nativepro.ui.screens

import android.opengl.GLSurfaceView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import coil.compose.AsyncImage
import com.monolens.nativepro.model.AspectFrameMath
import com.monolens.nativepro.model.AspectRatioMode
import com.monolens.nativepro.model.BurstStatus
import com.monolens.nativepro.model.CaptureMode
import com.monolens.nativepro.model.ControlTab
import com.monolens.nativepro.model.ExposureMode
import com.monolens.nativepro.model.LevelMode
import com.monolens.nativepro.model.ScopeMode
import com.monolens.nativepro.ui.components.CaptureModeSheet
import com.monolens.nativepro.ui.components.ControlsDrawer
import com.monolens.nativepro.ui.components.FocusReticleOverlay
import com.monolens.nativepro.ui.components.FramingGridOverlay
import com.monolens.nativepro.ui.components.HorizontalLevelView
import com.monolens.nativepro.ui.components.LogarithmicZoomBar
import com.monolens.nativepro.ui.components.LumaScopeView
import com.monolens.nativepro.ui.components.PeakingPopover
import com.monolens.nativepro.ui.components.QuickSettingsPanel
import com.monolens.nativepro.ui.components.TopHudBar
import com.monolens.nativepro.ui.theme.MonoEmerald
import com.monolens.nativepro.ui.theme.MonoRed
import com.monolens.nativepro.ui.theme.MonoYellow
import com.monolens.nativepro.ui.theme.MonoZinc800
import com.monolens.nativepro.ui.theme.MonoZinc900
import com.monolens.nativepro.viewmodel.MonoCameraViewModel
import java.io.File
import java.util.Locale
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

@Composable
fun CameraScreen(
    vm: MonoCameraViewModel,
    onRequestPermission: () -> Unit,
    onRequestLocationPermission: () -> Unit
) {
    val hasPerm by vm.hasCameraPermission.collectAsState()
    val strings by vm.strings.collectAsState()

    if (!hasPerm) {
        CameraPermissionGate(strings = strings, onRequestPermission = onRequestPermission)
        return
    }

    val lang by vm.lang.collectAsState()
    val captureMode by vm.captureMode.collectAsState()
    val captureDng by vm.captureDng.collectAsState()
    val focusMode by vm.focusMode.collectAsState()
    val aspectRatio by vm.aspectRatio.collectAsState()
    val gridMode by vm.gridMode.collectAsState()
    val levelMode by vm.levelMode.collectAsState()
    val levelThickness by vm.levelThickness.collectAsState()
    val activeLens by vm.activeLens.collectAsState()
    val activeTab by vm.activeTab.collectAsState()
    val timerSeconds by vm.timerSeconds.collectAsState()

    val deviceRotationDeg by remember(vm) {
        vm.levelOrientation.map { it.deviceRotationDeg }.distinctUntilChanged()
    }.collectAsState(initial = vm.levelOrientation.value.deviceRotationDeg)

    var showQuickSettings by remember { mutableStateOf(false) }
    var showCaptureModeSheet by remember { mutableStateOf(false) }
    var showPeakingPopover by remember { mutableStateOf(false) }
    var showManualFocusSlider by remember { mutableStateOf(false) }
    var isAdjustingEffect by remember { mutableStateOf(false) }
    var viewfinderSize by remember { mutableStateOf(IntSize(1080, 1440)) }
    var topHudHeightPx by remember { mutableIntStateOf(0) }
    var bottomDockHeightPx by remember { mutableIntStateOf(0) }

    val effectiveAdjusting = isAdjustingEffect && activeTab != null
    val dockBgAlpha by animateFloatAsState(
        targetValue = if (effectiveAdjusting) 0f else 0.94f,
        animationSpec = tween(90),
        label = "dockBgAlpha"
    )
    val dockChromeAlpha by animateFloatAsState(
        targetValue = if (effectiveAdjusting) 0.10f else 1f,
        animationSpec = tween(90),
        label = "dockChromeAlpha"
    )

    val density = LocalDensity.current
    val isLandscape = levelOrientation.deviceRotationDeg == 90 || levelOrientation.deviceRotationDeg == 270
    val aspectFrame = AspectFrameMath.computeScreenFrame(
        containerW = viewfinderSize.width,
        containerH = viewfinderSize.height,
        topInsetPx = topHudHeightPx,
        bottomInsetPx = bottomDockHeightPx,
        mode = aspectRatio,
        isLandscape = isLandscape
    )
    val uiRot by animateFloatAsState(
        targetValue = when (deviceRotationDeg) {
            90 -> 90f
            180 -> 180f
            270 -> -90f
            else -> 0f
        },
        label = "cameraUiRotation"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        CameraViewfinderLayer(
            vm = vm,
            activeLens = activeLens,
            aspectRatio = aspectRatio,
            aspectFrame = aspectFrame,
            gridMode = gridMode,
            focusMode = focusMode,
            levelMode = levelMode,
            levelThickness = levelThickness,
            topHudHeightPx = topHudHeightPx,
            bottomDockHeightPx = bottomDockHeightPx,
            trackLabel = strings.trackLabel,
            onViewfinderSizeChanged = { size ->
                viewfinderSize = size
                vm.updateViewfinderSize(size.width, size.height)
            }
        )

        CameraTopHudSection(
            vm = vm,
            strings = strings,
            captureMode = captureMode,
            captureDng = captureDng,
            focusMode = focusMode,
            timerSeconds = timerSeconds,
            showQuickSettings = showQuickSettings,
            onToggleQuickSettings = { showQuickSettings = !showQuickSettings },
            onSetQuickSettingsOpen = { showQuickSettings = it },
            onOpenCaptureMode = {
                showQuickSettings = false
                showCaptureModeSheet = true
            },
            onOpenPeaking = {
                showQuickSettings = false
                showPeakingPopover = true
            },
            onTopHudMeasured = { h ->
                topHudHeightPx = h
                vm.updateFramingInsets(topHudHeightPx, bottomDockHeightPx)
            },
            modifier = Modifier.align(Alignment.TopCenter)
        )

        CameraStatusOverlays(
            vm = vm,
            strings = strings,
            captureMode = captureMode,
            aspectFrameTop = aspectFrame.top,
            topHudHeightPx = topHudHeightPx,
            uiRot = uiRot
        )

        CameraBottomDockSection(
            vm = vm,
            lang = lang,
            strings = strings,
            activeTab = activeTab,
            activeLens = activeLens,
            showManualFocusSlider = showManualFocusSlider,
            onToggleManualFocusSlider = { showManualFocusSlider = !showManualFocusSlider },
            uiRot = uiRot,
            onBottomDockMeasured = { h ->
                bottomDockHeightPx = h
                vm.updateFramingInsets(topHudHeightPx, bottomDockHeightPx)
            },
            modifier = Modifier.align(Alignment.BottomCenter)
        )

        CameraModalsLayer(
            vm = vm,
            strings = strings,
            captureMode = captureMode,
            captureDng = captureDng,
            aspectRatio = aspectRatio,
            timerSeconds = timerSeconds,
            gridMode = gridMode,
            levelMode = levelMode,
            levelThickness = levelThickness,
            showQuickSettings = showQuickSettings,
            showCaptureModeSheet = showCaptureModeSheet,
            showPeakingPopover = showPeakingPopover,
            onDismissQuickSettings = { showQuickSettings = false },
            onDismissCaptureMode = { showCaptureModeSheet = false },
            onDismissPeaking = { showPeakingPopover = false },
            onRequestLocationPermission = onRequestLocationPermission
        )
    }
}

@Composable
private fun CameraPermissionGate(
    strings: com.monolens.nativepro.i18n.AppStrings,
    onRequestPermission: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .padding(28.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(strings.cameraPermissionTitle, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text(strings.cameraPermissionDesc, color = Color.LightGray, fontSize = 13.sp, textAlign = TextAlign.Center)
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(MonoYellow)
                    .clickable { onRequestPermission() }
                    .padding(horizontal = 24.dp, vertical = 12.dp)
            ) {
                Text(strings.grantPermission, color = Color.Black, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun CameraViewfinderLayer(
    vm: MonoCameraViewModel,
    activeLens: com.monolens.nativepro.model.LensOption?,
    aspectRatio: AspectRatioMode,
    aspectFrame: com.monolens.nativepro.model.AspectFrameRect,
    gridMode: com.monolens.nativepro.model.GridMode,
    focusMode: com.monolens.nativepro.model.FocusMode,
    levelMode: LevelMode,
    levelThickness: com.monolens.nativepro.model.LevelThickness,
    topHudHeightPx: Int,
    bottomDockHeightPx: Int,
    trackLabel: String,
    onViewfinderSizeChanged: (IntSize) -> Unit
) {
    val freezeBitmap by vm.freezeBitmap.collectAsState()
    val focusReticle by vm.focusReticle.collectAsState()
    val latestFrame by rememberUpdatedState(aspectFrame)
    val density = LocalDensity.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { onViewfinderSizeChanged(it) }
            .pointerInput(activeLens) {
                detectTransformGestures { _, _, zoomChange, _ ->
                    if (abs(zoomChange - 1f) > 0.004f) {
                        vm.setZoom(vm.zoom.value * zoomChange)
                    }
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { offset ->
                        val f = latestFrame
                        if (f.width > 0 && f.height > 0) {
                            val nx = ((offset.x - f.left) / f.width.toFloat()).coerceIn(0.02f, 0.98f)
                            val ny = ((offset.y - f.top) / f.height.toFloat()).coerceIn(0.02f, 0.98f)
                            vm.onTapToFocus(nx, ny)
                        }
                    },
                    onLongPress = { offset ->
                        val f = latestFrame
                        if (f.width > 0 && f.height > 0) {
                            val nx = ((offset.x - f.left) / f.width.toFloat()).coerceIn(0.02f, 0.98f)
                            val ny = ((offset.y - f.top) / f.height.toFloat()).coerceIn(0.02f, 0.98f)
                            vm.onLongPressLockAeAf(nx, ny)
                        }
                    }
                )
            }
    ) {
        CameraGlSurfaceHost(vm = vm)

        val frameWidthDp = with(density) { aspectFrame.width.toDp() }
        val frameHeightDp = with(density) { aspectFrame.height.toDp() }
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .onSizeChanged {
                    topHudHeightPx = it.height
                    vm.updateFramingInsets(topHudHeightPx, bottomDockHeightPx)
                }
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.82f), Color.Transparent)))
                .statusBarsPadding()
                .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TopHudBar(
                captureMode = captureMode,
                captureDng = captureDng,
                focusMode = focusMode,
                peakingEnabled = peakingEnabled,
                peakingColor = peakingColor,
                zebrasEnabled = zebrasEnabled,
                timerSeconds = timerSeconds,
                quickSettingsOpen = showQuickSettings,
                strings = strings,
                onOpenCaptureMode = {
                    showQuickSettings = false
                    showCaptureModeSheet = true
                },
                onToggleFocusMode = { vm.toggleFocusMode() },
                onOpenPeaking = {
                    showQuickSettings = false
                    showPeakingPopover = true
                },
                onCycleTimer = { vm.cycleTimer() },
                onToggleQuickSettings = { showQuickSettings = !showQuickSettings },
                onSetQuickSettingsOpen = { showQuickSettings = it }
            )

            val hasLiveTelemetry = liveExposure.iso > 0 || liveExposure.exposureNs > 0L
            if (scopeMode != ScopeMode.OFF || hasLiveTelemetry) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (scopeMode != ScopeMode.OFF) {
                        val scopeShort = if (scopeMode == ScopeMode.WAVEFORM) strings.scopeWaveShort else strings.scopeHistShort
                        if (histogramCompact) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.Black.copy(alpha = 0.52f))
                                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
                                    .combinedClickable(
                                        onClick = { histogramCompact = false },
                                        onLongClick = { vm.cycleScopeMode() }
                                    )
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Equalizer,
                                    contentDescription = strings.scopeLabel,
                                    tint = Color.White.copy(alpha = 0.78f),
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = scopeShort,
                                    color = Color.White.copy(alpha = 0.78f),
                                    fontSize = 9.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .width(if (scopeMode == ScopeMode.WAVEFORM) 108.dp else 96.dp)
                                    .height(if (scopeMode == ScopeMode.WAVEFORM) 42.dp else 38.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.Black.copy(alpha = 0.50f))
                                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
                                    .combinedClickable(
                                        onClick = { histogramCompact = true },
                                        onLongClick = { vm.cycleScopeMode() }
                                    )
                                    .padding(horizontal = 4.dp, vertical = 4.dp)
                            ) {
                                LumaScopeView(
                                    scopeMode = scopeMode,
                                    histogramBins = histogramBins,
                                    waveform = waveform,
                                    modifier = Modifier.fillMaxSize()
                                )
                                Text(
                                    text = scopeShort,
                                    color = Color.White.copy(alpha = 0.45f),
                                    fontSize = 7.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.align(Alignment.TopEnd)
                                )
                            }
                        }
                    } else {
                        Modifier
                    }
                )
        ) {
            freezeBitmap?.let { bmp ->
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            FramingGridOverlay(mode = gridMode)
            FocusReticleOverlay(
                reticle = focusReticle,
                focusMode = focusMode,
                trackLabel = trackLabel
            )
        }

        if (levelMode != LevelMode.OFF) {
            CameraLevelOverlay(
                vm = vm,
                levelMode = levelMode,
                levelThickness = levelThickness,
                aspectFrame = aspectFrame,
                bottomDockHeightPx = bottomDockHeightPx,
                topHudHeightPx = topHudHeightPx
            )
        }
    }
}

@Composable
private fun CameraGlSurfaceHost(vm: MonoCameraViewModel) {
    var glViewRef by remember { mutableStateOf<GLSurfaceView?>(null) }
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner, glViewRef) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> glViewRef?.onResume()
                Lifecycle.Event.ON_PAUSE -> glViewRef?.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(Unit) {
        onDispose {
            glViewRef?.onPause()
            vm.onGlViewDetached()
        }
    }

    AndroidView(
        factory = { ctx ->
            GLSurfaceView(ctx).apply {
                setEGLContextClientVersion(3)
                setRenderer(vm.getRenderer())
                renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
                vm.requestGlRenderCallback = { requestRender() }
                glViewRef = this
                onResume()
            }
        },
        update = { view ->
            if (vm.requestGlRenderCallback == null) {
                vm.requestGlRenderCallback = { view.requestRender() }
            }
        },
        modifier = Modifier.fillMaxSize()
    )
}

@Composable
private fun CameraLevelOverlay(
    vm: MonoCameraViewModel,
    levelMode: LevelMode,
    levelThickness: com.monolens.nativepro.model.LevelThickness,
    aspectFrame: com.monolens.nativepro.model.AspectFrameRect,
    bottomDockHeightPx: Int,
    topHudHeightPx: Int
) {
    val levelOrientation by vm.levelOrientation.collectAsState()
    HorizontalLevelView(
        levelMode = levelMode,
        orientation = levelOrientation,
        levelThickness = levelThickness,
        frameRect = aspectFrame,
        bottomInsetPx = bottomDockHeightPx,
        topInsetPx = topHudHeightPx
    )
}

@Composable
private fun CameraTopHudSection(
    vm: MonoCameraViewModel,
    strings: com.monolens.nativepro.i18n.AppStrings,
    captureMode: CaptureMode,
    captureDng: Boolean,
    focusMode: com.monolens.nativepro.model.FocusMode,
    timerSeconds: Int,
    showQuickSettings: Boolean,
    onToggleQuickSettings: () -> Unit,
    onSetQuickSettingsOpen: (Boolean) -> Unit,
    onOpenCaptureMode: () -> Unit,
    onOpenPeaking: () -> Unit,
    onTopHudMeasured: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val peakingEnabled by vm.peakingEnabled.collectAsState()
    val peakingColor by vm.peakingColor.collectAsState()
    val zebrasEnabled by vm.zebrasEnabled.collectAsState()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .onSizeChanged { onTopHudMeasured(it.height) }
            .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.82f), Color.Transparent)))
            .statusBarsPadding()
            .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        TopHudBar(
            captureMode = captureMode,
            captureDng = captureDng,
            focusMode = focusMode,
            peakingEnabled = peakingEnabled,
            peakingColor = peakingColor,
            zebrasEnabled = zebrasEnabled,
            timerSeconds = timerSeconds,
            quickSettingsOpen = showQuickSettings,
            strings = strings,
            onOpenCaptureMode = onOpenCaptureMode,
            onToggleFocusMode = { vm.toggleFocusMode() },
            onOpenPeaking = onOpenPeaking,
            onCycleTimer = { vm.cycleTimer() },
            onToggleQuickSettings = onToggleQuickSettings,
            onSetQuickSettingsOpen = onSetQuickSettingsOpen
        )

        CameraTelemetryRow(vm = vm, strings = strings)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CameraTelemetryRow(
    vm: MonoCameraViewModel,
    strings: com.monolens.nativepro.i18n.AppStrings
) {
    val scopeMode by vm.scopeMode.collectAsState()
    val liveExposure by vm.liveExposure.collectAsState()
    val exposureMode by vm.exposureMode.collectAsState()
    val ettrEnabled by vm.ettrEnabled.collectAsState()
    val ettrTrimEv by vm.ettrTrimEv.collectAsState()
    val rawClippedRatio by vm.rawClippedRatio.collectAsState()
    val aeLocked by vm.aeLocked.collectAsState()
    var histogramCompact by remember { mutableStateOf(false) }

    val hasLiveTelemetry = liveExposure.iso > 0 || liveExposure.exposureNs > 0L
    if (scopeMode == ScopeMode.OFF && !hasLiveTelemetry) return

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (scopeMode != ScopeMode.OFF) {
            CameraScopeBox(
                vm = vm,
                scopeMode = scopeMode,
                histogramCompact = histogramCompact,
                strings = strings,
                onToggleCompact = { histogramCompact = !histogramCompact }
            )
        } else {
            Box(modifier = Modifier.size(1.dp))
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (exposureMode == ExposureMode.AUTO) {
                EttrBadgePill(
                    ettrEnabled = ettrEnabled,
                    ettrTrimEv = ettrTrimEv,
                    clippingWarn = rawClippedRatio > 0.008f,
                    ettrShort = strings.ettrShort,
                    onClick = { vm.toggleEttr() }
                )
            }
        }

        // Capturing / Processing Status Overlay (floats over preview, zero HUD/preview resize)
        if (isCapturing) {
            val captureOverlayTopPx = max(topHudHeightPx, aspectFrame.top) + with(density) { 8.dp.roundToPx() }
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset { IntOffset(0, captureOverlayTopPx) }
                    .padding(horizontal = 12.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.72f))
                    .border(1.dp, MonoYellow.copy(alpha = 0.55f), RoundedCornerShape(50))
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator(color = MonoYellow, modifier = Modifier.size(13.dp), strokeWidth = 2.dp)
                Text(
                    text = if (captureMode == CaptureMode.SENSOR_MAX) strings.capturingSensor else strings.processingImage,
                    color = Color.White,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }

        if (countdown != null) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.graphicsLayer { rotationZ = uiRot }
                ) {
                    Text(
                        text = "${countdown}",
                        color = Color.White,
                        fontSize = 84.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                    Text(
                        text = strings.timerCancelHint,
                        color = Color.LightGray,
                        fontSize = 12.sp
                    )
                }
            }
        }

        toastMessage?.let { msg ->
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .graphicsLayer { rotationZ = uiRot }
                    .clip(RoundedCornerShape(50))
                    .background(MonoZinc900.copy(alpha = 0.94f))
                    .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(50))
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(msg, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun CameraBottomDockSection(
    vm: MonoCameraViewModel,
    lang: com.monolens.nativepro.i18n.AppLang,
    strings: com.monolens.nativepro.i18n.AppStrings,
    activeTab: ControlTab?,
    activeLens: com.monolens.nativepro.model.LensOption?,
    showManualFocusSlider: Boolean,
    onToggleManualFocusSlider: () -> Unit,
    uiRot: Float,
    onBottomDockMeasured: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val filterSettings by vm.filterSettings.collectAsState()
    val exposureMode by vm.exposureMode.collectAsState()
    val manualExposureNs by vm.manualExposureNs.collectAsState()
    val manualIso by vm.manualIso.collectAsState()
    val ev by vm.ev.collectAsState()
    val customRecipes by vm.customRecipes.collectAsState()
    val manualFocusDist by vm.manualFocusDist.collectAsState()
    val lenses by vm.lenses.collectAsState()
    val zoom by vm.zoom.collectAsState()

    var isAdjustingEffect by remember { mutableStateOf(false) }
    val effectiveAdjusting = isAdjustingEffect && activeTab != null
    val dockBgAlpha by animateFloatAsState(
        targetValue = if (effectiveAdjusting) 0f else 0.94f,
        animationSpec = tween(90),
        label = "dockBgAlpha"
    )
    val dockChromeAlpha by animateFloatAsState(
        targetValue = if (effectiveAdjusting) 0.10f else 1f,
        animationSpec = tween(90),
        label = "dockChromeAlpha"
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .onSizeChanged { onBottomDockMeasured(it.height) }
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = dockBgAlpha))))
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        activeTab?.let { tab ->
            val histogramBins by vm.histogramBins.collectAsState()
            ControlsDrawer(
                activeTab = tab,
                filterSettings = filterSettings,
                histogramBins = histogramBins,
                exposureMode = exposureMode,
                manualExposureNs = manualExposureNs,
                manualIso = manualIso,
                ev = ev,
                activeLens = activeLens,
                customRecipes = customRecipes,
                lang = lang,
                strings = strings,
                onChangeFilterSettings = { vm.updateFilterSettings(it) },
                onResetFilters = { vm.resetFilterSettings() },
                onChangeExposureMode = { vm.setExposureMode(it) },
                onChangeManualExposure = { ns, iso -> vm.setManualShutterAndIso(ns, iso) },
                onChangeEv = { vm.setEv(it) },
                onApplyRecipe = { vm.applyRecipe(it) },
                onSaveCustomRecipe = { vm.saveCustomRecipe(it) },
                onDeleteCustomRecipe = { vm.deleteCustomRecipe(it) },
                onAdjustingChange = { isAdjustingEffect = it },
                onClose = {
                    isAdjustingEffect = false
                    vm.closeDrawer()
                }
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .onSizeChanged {
                    bottomDockHeightPx = it.height
                    vm.updateFramingInsets(topHudHeightPx, bottomDockHeightPx)
                }
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = dockBgAlpha))))
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Controls Drawer (if open)
            activeTab?.let { tab ->
                ControlsDrawer(
                    activeTab = tab,
                    filterSettings = filterSettings,
                    histogramBins = histogramBins,
                    exposureMode = exposureMode,
                    manualExposureNs = manualExposureNs,
                    manualIso = manualIso,
                    ev = ev,
                    activeLens = activeLens,
                    customRecipes = customRecipes,
                    lang = lang,
                    strings = strings,
                    onChangeFilterSettings = { vm.updateFilterSettings(it) },
                    onResetFilters = { vm.resetFilterSettings() },
                    onChangeExposureMode = { vm.setExposureMode(it) },
                    onChangeManualExposure = { ns, iso -> vm.setManualShutterAndIso(ns, iso) },
                    onChangeEv = { vm.setEv(it) },
                    onApplyRecipe = { vm.applyRecipe(it) },
                    onSaveCustomRecipe = { vm.saveCustomRecipe(it) },
                    onDeleteCustomRecipe = { vm.deleteCustomRecipe(it) },
                    onAdjustingChange = { isAdjustingEffect = it },
                    onClose = {
                        isAdjustingEffect = false
                        vm.closeDrawer()
                    }
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { alpha = dockChromeAlpha },
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {

            // Optional Manual Focus Slider
            if (showManualFocusSlider && activeLens != null && activeLens!!.minFocusDistance > 0f) {
                val maxDist = activeLens!!.minFocusDistance
                val curDist = manualFocusDist ?: 0f
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MonoZinc900.copy(alpha = 0.85f))
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (manualFocusDist == null) strings.autoFocusLabel else String.format(Locale.US, "%.1f D", curDist),
                        color = if (manualFocusDist == null) Color.LightGray else MonoYellow,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.clickable { vm.setManualFocusDistance(null) }
                    )
                    Slider(
                        value = curDist.coerceIn(0f, maxDist),
                        onValueChange = { vm.setManualFocusDistance(it) },
                        valueRange = 0f..maxDist,
                        colors = SliderDefaults.colors(thumbColor = MonoYellow, activeTrackColor = MonoYellow, inactiveTrackColor = MonoZinc800),
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Logarithmic Lens & Zoom Ruler Bar
            activeLens?.let { lens ->
                LogarithmicZoomBar(
                    lens = lens,
                    allLenses = lenses,
                    zoom = zoom.coerceIn(lens.minZoom, lens.maxZoom),
                    onZoomChange = { vm.setZoom(it) },
                    onResetZoom = { vm.resetZoom() },
                    onSelectLens = { vm.selectLens(it) },
                    onHapticTick = { vm.hapticZoomTick() }
                )
            }

            ControlTabsRow(
                activeTab = activeTab,
                strings = strings,
                onSelectTab = { vm.toggleTab(it) }
            )

            // Shutter Row (Gallery | Shutter | Front/Back + MF)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Gallery Thumbnail + optional ZSL Queue Badge
                val pendingQueueCount = photos.count {
                    it.burstStatus == BurstStatus.PENDING || it.burstStatus == BurstStatus.PROCESSING
                }
                Box(
                    modifier = Modifier.size(54.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(14.dp))
                            .background(MonoZinc900)
                            .border(1.5.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
                            .clickable { vm.openGallery() },
                        contentAlignment = Alignment.Center
                    ) {
                        val latest = photos.firstOrNull()
                        if (latest != null) {
                            AsyncImage(
                                model = File(latest.thumbnailPath),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer { rotationZ = uiRot }
                            )
                        } else {
                            Icon(
                                Icons.Default.PhotoLibrary,
                                contentDescription = null,
                                tint = Color.LightGray,
                                modifier = Modifier
                                    .size(22.dp)
                                    .graphicsLayer { rotationZ = uiRot }
                            )
                        }
                    }
                    if (pendingQueueCount > 0) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .offset(x = 4.dp, y = (-4).dp)
                                .clip(CircleShape)
                                .background(MonoYellow)
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "$pendingQueueCount",
                                color = Color.Black,
                                fontSize = 9.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }

                // Tactile Monochrome Shutter Button
                Box(
                    modifier = Modifier
                        .size(74.dp)
                        .clip(CircleShape)
                        .border(3.5.dp, Color.White, CircleShape)
                        .padding(6.dp)
                        .clip(CircleShape)
                        .background(if (countdown != null) MonoYellow else Color.White)
                        .clickable(enabled = !isCapturing) { vm.onShutterPressed() }
                )

                // Right Quick Actions: MF toggle & Front/Back camera switch
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(if (showManualFocusSlider || manualFocusDist != null) MonoYellow else MonoZinc900)
                            .border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                            .clickable { showManualFocusSlider = !showManualFocusSlider },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.CenterFocusStrong,
                            contentDescription = strings.manualFocus,
                            tint = if (showManualFocusSlider || manualFocusDist != null) Color.Black else Color.White,
                            modifier = Modifier
                                .size(20.dp)
                                .graphicsLayer { rotationZ = uiRot }
                        )
                    }

                    val canSwitch = lenses.size > 1
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(MonoZinc900)
                            .border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                            .clickable(enabled = canSwitch) {
                                val cur = activeLens ?: return@clickable
                                val target = if (cur.isFront) {
                                    lenses.firstOrNull { !it.isFront }
                                } else {
                                    lenses.firstOrNull { it.isFront } ?: lenses.firstOrNull { it.cameraId != cur.cameraId }
                                }
                                if (target != null) vm.selectLens(target)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.Cameraswitch,
                            contentDescription = null,
                            tint = if (canSwitch) Color.White else Color.Gray,
                            modifier = Modifier
                                .size(20.dp)
                                .graphicsLayer { rotationZ = uiRot }
                        )
                    }
                }
            }
            }
        }
    }
}

@Composable
private fun ManualFocusSliderRow(
    maxDist: Float,
    manualFocusDist: Float?,
    autoFocusLabel: String,
    onReset: () -> Unit,
    onChange: (Float) -> Unit
) {
    val curDist = manualFocusDist ?: 0f
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MonoZinc900.copy(alpha = 0.85f))
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = if (manualFocusDist == null) autoFocusLabel else String.format(Locale.US, "%.1f D", curDist),
            color = if (manualFocusDist == null) Color.LightGray else MonoYellow,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.clickable(onClick = onReset)
        )
        Slider(
            value = curDist.coerceIn(0f, maxDist),
            onValueChange = onChange,
            valueRange = 0f..maxDist,
            colors = SliderDefaults.colors(thumbColor = MonoYellow, activeTrackColor = MonoYellow, inactiveTrackColor = MonoZinc800),
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun ControlTabsRow(
    activeTab: ControlTab?,
    strings: com.monolens.nativepro.i18n.AppStrings,
    onSelectTab: (ControlTab) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        val tabs = listOf(
            ControlTab.CURVES to strings.tabCurves,
            ControlTab.EXPOSURE to strings.tabExposure,
            ControlTab.LEVELS to strings.tabLevels,
            ControlTab.FILM to strings.tabFilm
        )
        tabs.forEach { (tab, label) ->
            val active = activeTab == tab
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (active) Color.White else MonoZinc900.copy(alpha = 0.85f))
                    .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(10.dp))
                    .clickable { onSelectTab(tab) }
                    .padding(vertical = 7.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    color = if (active) Color.Black else Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun CameraShutterRow(
    vm: MonoCameraViewModel,
    strings: com.monolens.nativepro.i18n.AppStrings,
    lenses: List<com.monolens.nativepro.model.LensOption>,
    activeLens: com.monolens.nativepro.model.LensOption?,
    showManualFocusSlider: Boolean,
    manualFocusDist: Float?,
    uiRot: Float,
    onToggleManualFocusSlider: () -> Unit
) {
    val photos by vm.photos.collectAsState()
    val isCapturing by vm.isCapturing.collectAsState()
    val countdown by vm.countdownRemaining.collectAsState()

    val pendingQueueCount = photos.count {
        it.burstStatus == BurstStatus.PENDING || it.burstStatus == BurstStatus.PROCESSING
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.size(54.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MonoZinc900)
                    .border(1.5.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
                    .clickable { vm.openGallery() },
                contentAlignment = Alignment.Center
            ) {
                val latest = photos.firstOrNull()
                if (latest != null) {
                    AsyncImage(
                        model = File(latest.thumbnailPath),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { rotationZ = uiRot }
                    )
                } else {
                    Icon(
                        Icons.Default.PhotoLibrary,
                        contentDescription = null,
                        tint = Color.LightGray,
                        modifier = Modifier
                            .size(22.dp)
                            .graphicsLayer { rotationZ = uiRot }
                    )
                }
            }
            if (pendingQueueCount > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 4.dp, y = (-4).dp)
                        .clip(CircleShape)
                        .background(MonoYellow)
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "$pendingQueueCount",
                        color = Color.Black,
                        fontSize = 9.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .size(74.dp)
                .clip(CircleShape)
                .border(3.5.dp, Color.White, CircleShape)
                .padding(6.dp)
                .clip(CircleShape)
                .background(if (countdown != null) MonoYellow else Color.White)
                .clickable(enabled = !isCapturing) { vm.onShutterPressed() }
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(if (showManualFocusSlider || manualFocusDist != null) MonoYellow else MonoZinc900)
                    .border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                    .clickable(onClick = onToggleManualFocusSlider),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.CenterFocusStrong,
                    contentDescription = strings.manualFocus,
                    tint = if (showManualFocusSlider || manualFocusDist != null) Color.Black else Color.White,
                    modifier = Modifier
                        .size(20.dp)
                        .graphicsLayer { rotationZ = uiRot }
                )
            }

            val canSwitch = lenses.size > 1
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MonoZinc900)
                    .border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                    .clickable(enabled = canSwitch) {
                        val cur = activeLens ?: return@clickable
                        val target = if (cur.isFront) {
                            lenses.firstOrNull { !it.isFront }
                        } else {
                            lenses.firstOrNull { it.isFront } ?: lenses.firstOrNull { it.cameraId != cur.cameraId }
                        }
                        if (target != null) vm.selectLens(target)
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.Cameraswitch,
                    contentDescription = null,
                    tint = if (canSwitch) Color.White else Color.Gray,
                    modifier = Modifier
                        .size(20.dp)
                        .graphicsLayer { rotationZ = uiRot }
                )
            }
        }
    }
}

@Composable
private fun CameraModalsLayer(
    vm: MonoCameraViewModel,
    strings: com.monolens.nativepro.i18n.AppStrings,
    captureMode: CaptureMode,
    captureDng: Boolean,
    aspectRatio: AspectRatioMode,
    timerSeconds: Int,
    gridMode: com.monolens.nativepro.model.GridMode,
    levelMode: LevelMode,
    levelThickness: com.monolens.nativepro.model.LevelThickness,
    showQuickSettings: Boolean,
    showCaptureModeSheet: Boolean,
    showPeakingPopover: Boolean,
    onDismissQuickSettings: () -> Unit,
    onDismissCaptureMode: () -> Unit,
    onDismissPeaking: () -> Unit,
    onRequestLocationPermission: () -> Unit
) {
    val scopeMode by vm.scopeMode.collectAsState()
    val ettrEnabled by vm.ettrEnabled.collectAsState()
    val mfsrScale by vm.mfsrScale.collectAsState()
    val mfsrEngineLabel by vm.mfsrEngineLabel.collectAsState()
    val zslAutoProcess by vm.zslAutoProcess.collectAsState()
    val gpsEnabled by vm.gpsEnabled.collectAsState()
    val hasLocationPermission by vm.hasLocationPermission.collectAsState()
    val autoExportEnabled by vm.autoExportEnabled.collectAsState()
    val peakingEnabled by vm.peakingEnabled.collectAsState()
    val peakingColor by vm.peakingColor.collectAsState()
    val peakingSensitivity by vm.peakingSensitivity.collectAsState()
    val peakingIntensity by vm.peakingIntensity.collectAsState()
    val zebrasEnabled by vm.zebrasEnabled.collectAsState()

    QuickSettingsPanel(
        visible = showQuickSettings,
        captureMode = captureMode,
        captureDng = captureDng,
        aspectRatio = aspectRatio,
        timerSeconds = timerSeconds,
        gridMode = gridMode,
        levelMode = levelMode,
        levelThickness = levelThickness,
        scopeMode = scopeMode,
        ettrEnabled = ettrEnabled,
        mfsrScale = mfsrScale,
        mfsrEngineLabel = mfsrEngineLabel,
        zslAutoProcess = zslAutoProcess,
        gpsActive = gpsEnabled && hasLocationPermission,
        autoExportEnabled = autoExportEnabled,
        strings = strings,
        onSelectCaptureMode = { vm.setCaptureMode(it) },
        onSetCaptureDng = { vm.setCaptureDng(it) },
        onSelectAspectRatio = { vm.setAspectRatio(it) },
        onSelectTimer = { vm.setTimerSeconds(it) },
        onSelectGrid = { vm.setGridMode(it) },
        onSelectLevel = { vm.setLevelMode(it) },
        onSelectLevelThickness = { vm.setLevelThickness(it) },
        onSelectScopeMode = { vm.setScopeMode(it) },
        onToggleEttr = { vm.toggleEttr() },
        onSelectMfsrScale = { vm.setMfsrScale(it) },
        onToggleZslAutoProcess = { vm.toggleZslAutoProcess() },
        onToggleGps = { vm.toggleGps(onRequestLocationPermission) },
        onToggleAutoExport = { vm.toggleAutoExport() },
        onToggleLang = { vm.toggleLang() },
        onDismiss = onDismissQuickSettings
    )

    if (showCaptureModeSheet) {
        CaptureModeSheet(
            currentMode = captureMode,
            captureDng = captureDng,
            mfsrScale = mfsrScale,
            mfsrEngineLabel = mfsrEngineLabel,
            strings = strings,
            onSelect = { vm.setCaptureMode(it) },
            onSelectMfsrScale = { vm.setMfsrScale(it) },
            onToggleDng = { vm.toggleCaptureDng() },
            onDismiss = onDismissCaptureMode
        )
    }

    if (showPeakingPopover) {
        PeakingPopover(
            peakingEnabled = peakingEnabled,
            peakingColor = peakingColor,
            peakingSensitivity = peakingSensitivity,
            peakingIntensity = peakingIntensity,
            zebrasEnabled = zebrasEnabled,
            strings = strings,
            onTogglePeaking = { vm.setPeakingEnabled(it) },
            onSelectColor = { vm.setPeakingColor(it) },
            onChangeSensitivity = { vm.setPeakingSensitivity(it) },
            onChangeIntensity = { vm.setPeakingIntensity(it) },
            onToggleZebras = { vm.setZebrasEnabled(it) },
            onDismiss = onDismissPeaking
        )
    }
}

private fun formatLiveShutter(exposureNs: Long): String {
    if (exposureNs <= 0L) return "--"
    val sec = exposureNs / 1_000_000_000.0
    return if (sec >= 0.4) {
        String.format(Locale.US, "%.1f\"", sec)
    } else {
        val denom = (1.0 / sec).roundToInt().coerceAtLeast(1)
        "1/$denom"
    }
}
