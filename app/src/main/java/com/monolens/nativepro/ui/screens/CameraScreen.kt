package com.monolens.nativepro.ui.screens

import android.opengl.GLSurfaceView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import coil.compose.AsyncImage
import com.monolens.nativepro.model.CaptureMode
import com.monolens.nativepro.model.ControlTab
import com.monolens.nativepro.model.FocusMode
import com.monolens.nativepro.model.GridMode
import com.monolens.nativepro.ui.components.CaptureModeSheet
import com.monolens.nativepro.ui.components.ControlsDrawer
import com.monolens.nativepro.ui.components.FocusReticleOverlay
import com.monolens.nativepro.ui.components.FramingGridOverlay
import com.monolens.nativepro.ui.components.HistogramView
import com.monolens.nativepro.ui.components.HorizontalLevelView
import com.monolens.nativepro.ui.components.LogarithmicZoomBar
import com.monolens.nativepro.ui.components.PeakingPopover
import com.monolens.nativepro.ui.theme.MonoYellow
import com.monolens.nativepro.ui.theme.MonoZinc800
import com.monolens.nativepro.ui.theme.MonoZinc900
import com.monolens.nativepro.viewmodel.MonoCameraViewModel
import java.io.File
import java.util.Locale
import kotlin.math.abs

@Composable
fun CameraScreen(
    vm: MonoCameraViewModel,
    onRequestPermission: () -> Unit
) {
    val hasPerm by vm.hasCameraPermission.collectAsState()
    val lang by vm.lang.collectAsState()
    val strings by vm.strings.collectAsState()
    val photos by vm.photos.collectAsState()
    val lenses by vm.lenses.collectAsState()
    val activeLens by vm.activeLens.collectAsState()
    val zoom by vm.zoom.collectAsState()
    val captureMode by vm.captureMode.collectAsState()
    val captureDng by vm.captureDng.collectAsState()
    val focusMode by vm.focusMode.collectAsState()
    val manualFocusDist by vm.manualFocusDist.collectAsState()
    val focusReticle by vm.focusReticle.collectAsState()
    val exposureMode by vm.exposureMode.collectAsState()
    val manualExposureNs by vm.manualExposureNs.collectAsState()
    val manualIso by vm.manualIso.collectAsState()
    val ev by vm.ev.collectAsState()
    val filterSettings by vm.filterSettings.collectAsState()
    val customRecipes by vm.customRecipes.collectAsState()
    val levelEnabled by vm.levelEnabled.collectAsState()
    val rollDegrees by vm.rollDegrees.collectAsState()
    val gridMode by vm.gridMode.collectAsState()
    val peakingEnabled by vm.peakingEnabled.collectAsState()
    val peakingColor by vm.peakingColor.collectAsState()
    val peakingIntensity by vm.peakingIntensity.collectAsState()
    val zebrasEnabled by vm.zebrasEnabled.collectAsState()
    val timerSeconds by vm.timerSeconds.collectAsState()
    val countdown by vm.countdownRemaining.collectAsState()
    val activeTab by vm.activeTab.collectAsState()
    val isCapturing by vm.isCapturing.collectAsState()
    val freezeBitmap by vm.freezeBitmap.collectAsState()
    val toastMessage by vm.toastMessage.collectAsState()
    val histogramBins by vm.histogramBins.collectAsState()

    var showCaptureModeSheet by remember { mutableStateOf(false) }
    var showPeakingPopover by remember { mutableStateOf(false) }
    var showManualFocusSlider by remember { mutableStateOf(false) }
    var viewfinderSize by remember { mutableStateOf(IntSize(1080, 1440)) }

    if (!hasPerm) {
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
        return
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // 1. Live GPU Viewfinder + Gestures
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged {
                    viewfinderSize = it
                    vm.updateViewfinderSize(it.width, it.height)
                }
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
                            if (viewfinderSize.width > 0 && viewfinderSize.height > 0) {
                                vm.onTapToFocus(
                                    offset.x / viewfinderSize.width.toFloat(),
                                    offset.y / viewfinderSize.height.toFloat()
                                )
                            }
                        }
                    )
                }
        ) {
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
                onDispose {
                    lifecycleOwner.lifecycle.removeObserver(observer)
                }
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

            // Synchronous freeze-frame during high-res still capture (zero white flash)
            freezeBitmap?.let { bmp ->
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }

            FramingGridOverlay(mode = gridMode)
            if (levelEnabled) {
                HorizontalLevelView(rollDegrees = rollDegrees)
            }
            FocusReticleOverlay(
                reticle = focusReticle,
                focusMode = focusMode,
                trackLabel = strings.trackLabel
            )
        }

        // 2. Top HUD Bar
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.85f), Color.Transparent)))
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Capture Mode Pill
                val modePill = when (captureMode) {
                    CaptureMode.FAST -> strings.fastPill
                    CaptureMode.STREAM_4K -> strings.stream4kPill
                    CaptureMode.SENSOR_MAX -> strings.sensorMaxPill
                }
                HudPill(
                    text = modePill,
                    active = true,
                    activeBg = MonoYellow,
                    activeFg = Color.Black,
                    onClick = { showCaptureModeSheet = true }
                )

                // B&W + DNG Pill
                HudPill(
                    text = if (captureDng) strings.bwPlusDng else strings.jpgBw,
                    active = captureDng,
                    activeBg = MonoYellow,
                    activeFg = Color.Black,
                    onClick = { vm.toggleCaptureDng() }
                )

                // AF-C / AF-S Pill
                HudPill(
                    text = if (focusMode == FocusMode.SINGLE_SHOT) strings.afSingle else strings.afContinuous,
                    active = focusMode == FocusMode.SINGLE_SHOT,
                    activeBg = Color.White,
                    activeFg = Color.Black,
                    onClick = { vm.toggleFocusMode() }
                )

                // Peaking / Zebras Pill
                HudPill(
                    text = strings.peakingPill,
                    active = peakingEnabled || zebrasEnabled,
                    activeBg = Color(peakingColor.colorLong),
                    activeFg = Color.Black,
                    onClick = { showPeakingPopover = true }
                )

                // Timer Pill
                HudIconPill(
                    icon = Icons.Default.Timer,
                    text = if (timerSeconds > 0) "${timerSeconds}s" else strings.timerPill,
                    active = timerSeconds > 0,
                    onClick = { vm.cycleTimer() }
                )

                // Grid Pill
                HudIconPill(
                    icon = Icons.Default.GridOn,
                    text = gridMode.id.uppercase(),
                    active = gridMode != GridMode.OFF,
                    onClick = { vm.cycleGrid() }
                )

                // Level Pill
                HudPill(
                    text = if (levelEnabled) strings.levelOn else strings.levelOff,
                    active = levelEnabled,
                    activeBg = Color.White,
                    activeFg = Color.Black,
                    onClick = { vm.toggleLevel() }
                )

                // Language Toggle
                HudIconPill(
                    icon = Icons.Default.Language,
                    text = strings.langPill,
                    active = false,
                    onClick = { vm.toggleLang() }
                )
            }

            // Live Histogram floating below top bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                HistogramView(bins = histogramBins)

                if (isCapturing) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.72f))
                            .border(1.dp, MonoYellow.copy(alpha = 0.5f), RoundedCornerShape(50))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(color = MonoYellow, modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        Text(
                            text = if (captureMode == CaptureMode.SENSOR_MAX) strings.capturingSensor else strings.processingImage,
                            color = Color.White,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }
        }

        // Countdown Overlay
        if (countdown != null) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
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

        // 3. Bottom Camera Dock
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.94f))))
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
                    onClose = { vm.closeDrawer() }
                )
            }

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

            // 4 Control Tabs Row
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
                            .clickable { vm.toggleTab(tab) }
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

            // Shutter Row (Gallery | Shutter | Front/Back + MF)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Gallery Thumbnail
                Box(
                    modifier = Modifier
                        .size(54.dp)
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
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(Icons.Default.PhotoLibrary, contentDescription = null, tint = Color.LightGray, modifier = Modifier.size(22.dp))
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
                            modifier = Modifier.size(20.dp)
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
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }

        // Toast overlay
        if (toastMessage != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(50))
                    .background(MonoZinc900.copy(alpha = 0.94f))
                    .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(50))
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(toastMessage!!, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
        }

        if (showCaptureModeSheet) {
            CaptureModeSheet(
                currentMode = captureMode,
                strings = strings,
                onSelect = { vm.setCaptureMode(it) },
                onDismiss = { showCaptureModeSheet = false }
            )
        }

        if (showPeakingPopover) {
            PeakingPopover(
                peakingEnabled = peakingEnabled,
                peakingColor = peakingColor,
                peakingIntensity = peakingIntensity,
                zebrasEnabled = zebrasEnabled,
                strings = strings,
                onTogglePeaking = { vm.setPeakingEnabled(it) },
                onSelectColor = { vm.setPeakingColor(it) },
                onChangeIntensity = { vm.setPeakingIntensity(it) },
                onToggleZebras = { vm.setZebrasEnabled(it) },
                onDismiss = { showPeakingPopover = false }
            )
        }
    }
}

@Composable
private fun HudPill(
    text: String,
    active: Boolean,
    activeBg: Color,
    activeFg: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (active) activeBg else Color.Black.copy(alpha = 0.55f))
            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(50))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(
            text = text,
            color = if (active) activeFg else Color.White,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun HudIconPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    active: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (active) Color.White else Color.Black.copy(alpha = 0.55f))
            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(50))
            .clickable { onClick() }
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(icon, contentDescription = null, tint = if (active) Color.Black else Color.White, modifier = Modifier.size(12.dp))
        Text(
            text = text,
            color = if (active) Color.Black else Color.White,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold
        )
    }
}
