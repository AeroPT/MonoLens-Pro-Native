package com.monolens.nativepro.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.monolens.nativepro.i18n.AppStrings
import com.monolens.nativepro.model.AspectRatioMode
import com.monolens.nativepro.model.CaptureMode
import com.monolens.nativepro.model.FocusMode
import com.monolens.nativepro.model.GridMode
import com.monolens.nativepro.model.LevelMode
import com.monolens.nativepro.model.LevelThickness
import com.monolens.nativepro.model.MfsrScale
import com.monolens.nativepro.model.PeakingColorId
import com.monolens.nativepro.model.ScopeMode
import com.monolens.nativepro.ui.theme.MonoEmerald
import com.monolens.nativepro.ui.theme.MonoRed
import com.monolens.nativepro.ui.theme.MonoYellow
import com.monolens.nativepro.ui.theme.MonoZinc800
import com.monolens.nativepro.ui.theme.MonoZinc900

@Composable
fun TopHudBar(
    captureMode: CaptureMode,
    captureDng: Boolean,
    focusMode: FocusMode,
    peakingEnabled: Boolean,
    peakingColor: PeakingColorId,
    zebrasEnabled: Boolean,
    timerSeconds: Int,
    quickSettingsOpen: Boolean,
    strings: AppStrings,
    onOpenCaptureMode: () -> Unit,
    onToggleFocusMode: () -> Unit,
    onOpenPeaking: () -> Unit,
    onCycleTimer: () -> Unit,
    onToggleQuickSettings: () -> Unit,
    onSetQuickSettingsOpen: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    var dragAccum by remember { mutableFloatStateOf(0f) }
    val tuneRotation by animateFloatAsState(
        targetValue = if (quickSettingsOpen) 90f else 0f,
        label = "tuneIconRotation"
    )

    val modeShort = when (captureMode) {
        CaptureMode.FAST -> strings.fastPill
        CaptureMode.STREAM_4K -> strings.stream4kPill
        CaptureMode.SENSOR_MAX -> strings.sensorMaxPill
        CaptureMode.ZSL_RAW -> strings.zslRawPill
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .pointerInput(quickSettingsOpen) {
                detectVerticalDragGestures(
                    onDragStart = { dragAccum = 0f },
                    onVerticalDrag = { _, dragAmount ->
                        dragAccum += dragAmount
                        if (!quickSettingsOpen && dragAccum > 28f) {
                            onSetQuickSettingsOpen(true)
                            dragAccum = 0f
                        } else if (quickSettingsOpen && dragAccum < -28f) {
                            onSetQuickSettingsOpen(false)
                            dragAccum = 0f
                        }
                    }
                )
            },
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Left Cluster: Output Mode/Format + optional active Timer (keeps center punch-hole clear)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // 1. Output Status: Mode + RAW/JPG tag
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White.copy(alpha = 0.08f))
                    .clickable { onOpenCaptureMode() }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = modeShort,
                    color = Color.White,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
                val showDng = captureDng || captureMode == CaptureMode.ZSL_RAW
                Text(
                    text = if (showDng) "DNG" else "JPG",
                    color = if (showDng) MonoYellow else Color.White.copy(alpha = 0.55f),
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }

            if (timerSeconds > 0) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(MonoYellow.copy(alpha = 0.16f))
                        .border(1.dp, MonoYellow.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                        .clickable { onCycleTimer() }
                        .padding(horizontal = 6.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Timer,
                        contentDescription = strings.timerLabel,
                        tint = MonoYellow,
                        modifier = Modifier.size(11.dp)
                    )
                    Text(
                        text = "${timerSeconds}s",
                        color = MonoYellow,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }
        }

        // Right Cluster: AF-C/AF-S + PEAK + Quick Settings button (clear of center punch-hole)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            // Focus Mode: AF-C / AF-S
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onToggleFocusMode() }
                    .padding(horizontal = 3.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                val isSingle = focusMode == FocusMode.SINGLE_SHOT
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(if (isSingle) MonoYellow else Color.White.copy(alpha = 0.45f))
                )
                Text(
                    text = if (isSingle) strings.afSingle else strings.afContinuous,
                    color = if (isSingle) MonoYellow else Color.White,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }

            HudDivider()

            // Assist: Peaking + Zebras
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onOpenPeaking() }
                    .padding(horizontal = 3.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                val assistOn = peakingEnabled || zebrasEnabled
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(
                            if (peakingEnabled) Color(peakingColor.colorLong)
                            else Color.Transparent
                        )
                        .border(
                            1.dp,
                            if (peakingEnabled) Color(peakingColor.colorLong) else Color.White.copy(alpha = 0.35f),
                            CircleShape
                        )
                )
                Text(
                    text = strings.peakingPill,
                    color = if (assistOn) Color.White else Color.White.copy(alpha = 0.55f),
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
                if (zebrasEnabled) {
                    Text(
                        text = "Z",
                        color = MonoRed,
                        fontSize = 9.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1
                    )
                }
            }

            // Quick Settings Trigger
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(
                        if (quickSettingsOpen) MonoYellow.copy(alpha = 0.18f)
                        else Color.White.copy(alpha = 0.08f)
                    )
                    .border(
                        1.dp,
                        if (quickSettingsOpen) MonoYellow else Color.White.copy(alpha = 0.16f),
                        CircleShape
                    )
                    .clickable { onToggleQuickSettings() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Tune,
                    contentDescription = strings.quickSettingsTitle,
                    tint = if (quickSettingsOpen) MonoYellow else Color.White,
                    modifier = Modifier
                        .size(16.dp)
                        .rotate(tuneRotation)
                )
            }
        }
    }
}

@Composable
private fun HudDivider() {
    Box(
        modifier = Modifier
            .width(1.dp)
            .height(13.dp)
            .background(Color.White.copy(alpha = 0.18f))
    )
}

@Composable
fun QuickSettingsPanel(
    visible: Boolean,
    captureMode: CaptureMode,
    captureDng: Boolean,
    aspectRatio: AspectRatioMode,
    timerSeconds: Int,
    gridMode: GridMode,
    levelMode: LevelMode,
    levelThickness: LevelThickness,
    scopeMode: ScopeMode,
    ettrEnabled: Boolean,
    mfsrScale: MfsrScale,
    mfsrEngineLabel: String,
    zslAutoProcess: Boolean,
    gpsActive: Boolean,
    autoExportEnabled: Boolean,
    enhancedJpegEnabled: Boolean,
    strings: AppStrings,
    onSelectCaptureMode: (CaptureMode) -> Unit,
    onSetCaptureDng: (Boolean) -> Unit,
    onSelectAspectRatio: (AspectRatioMode) -> Unit,
    onSelectTimer: (Int) -> Unit,
    onSelectGrid: (GridMode) -> Unit,
    onSelectLevel: (LevelMode) -> Unit,
    onSelectLevelThickness: (LevelThickness) -> Unit,
    onSelectScopeMode: (ScopeMode) -> Unit,
    onToggleEttr: () -> Unit,
    onSelectMfsrScale: (MfsrScale) -> Unit,
    onToggleZslAutoProcess: () -> Unit,
    onToggleGps: () -> Unit,
    onToggleAutoExport: () -> Unit,
    onToggleEnhancedJpeg: () -> Unit,
    onToggleLang: () -> Unit,
    onDismiss: () -> Unit
) {
    var dragAccum by remember { mutableFloatStateOf(0f) }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut()
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
        )
    }

    val panelScrollState = rememberScrollState()

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(top = 58.dp, start = 12.dp, end = 12.dp)
    ) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn() + slideInVertically(initialOffsetY = { -it / 3 }),
            exit = fadeOut() + slideOutVertically(targetOffsetY = { -it / 3 })
        ) {
            ScrollableMenuContainer(
                scrollState = panelScrollState,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(MonoZinc900.copy(alpha = 0.96f))
                    .border(1.dp, Color.White.copy(alpha = 0.15f), RoundedCornerShape(18.dp))
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragStart = { dragAccum = 0f },
                            onVerticalDrag = { _, dragAmount ->
                                dragAccum += dragAmount
                                if (dragAccum < -36f) {
                                    onDismiss()
                                    dragAccum = 0f
                                }
                            }
                        )
                    }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = strings.quickSettingsTitle.uppercase(),
                        color = Color.LightGray,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.2.sp
                    )
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(MonoZinc800)
                            .clickable { onDismiss() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowUp,
                            contentDescription = null,
                            tint = Color.LightGray,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                // 1. Capture Engine (FAST | 4K | PRO | ZSL RAW)
                SectionBlock(title = strings.captureShortLabel.uppercase()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            val modes = listOf(
                                CaptureMode.FAST to strings.fastPill,
                                CaptureMode.STREAM_4K to strings.stream4kPill,
                                CaptureMode.SENSOR_MAX to strings.sensorMaxPill,
                                CaptureMode.ZSL_RAW to strings.zslRawPill
                            )
                            modes.forEach { (mode, label) ->
                                SegmentOption(
                                    label = label,
                                    selected = captureMode == mode,
                                    highlightColor = MonoYellow,
                                    onClick = { onSelectCaptureMode(mode) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        AnimatedVisibility(visible = captureMode == CaptureMode.ZSL_RAW) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = strings.zslScaleLabel.uppercase(),
                                        color = Color.Gray,
                                        fontSize = 9.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(end = 3.dp)
                                    )
                                    listOf(
                                        MfsrScale.SCALE_1X to strings.zslScale1xShort,
                                        MfsrScale.SCALE_2X to strings.zslScale2xShort
                                    ).forEach { (sc, label) ->
                                        SegmentOption(
                                            label = label,
                                            selected = mfsrScale == sc,
                                            highlightColor = MonoYellow,
                                            onClick = { onSelectMfsrScale(sc) },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(MonoZinc800.copy(alpha = 0.56f))
                                        .border(1.dp, MonoYellow.copy(alpha = 0.25f), RoundedCornerShape(9.dp))
                                        .clickable { onToggleZslAutoProcess() }
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${strings.zslAutoProcessLabel} · $mfsrEngineLabel",
                                        color = Color.LightGray,
                                        fontSize = 9.5.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                                    )
                                    Text(
                                        text = if (zslAutoProcess) strings.onLabel else strings.offLabel,
                                        color = if (zslAutoProcess) MonoYellow else Color.Gray,
                                        fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }

                // 2. Output Format (JPG B&W | B&W + DNG)
                SectionBlock(title = strings.formatLabel.uppercase()) {
                    val effectiveDng = captureDng || captureMode == CaptureMode.ZSL_RAW
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SegmentOption(
                            label = strings.jpgBw,
                            selected = !effectiveDng,
                            highlightColor = Color.White,
                            onClick = { if (captureMode != CaptureMode.ZSL_RAW) onSetCaptureDng(false) },
                            modifier = Modifier.weight(1f)
                        )
                        SegmentOption(
                            label = strings.bwPlusDng,
                            selected = effectiveDng,
                            highlightColor = MonoYellow,
                            onClick = { onSetCaptureDng(true) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // 3. Aspect Ratio (4:3 | 3:2 | 1:1 | 16:9 | XPAN)
                SectionBlock(title = strings.aspectRatioLabel.uppercase()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        AspectRatioMode.entries.forEach { ratioMode ->
                            SegmentOption(
                                label = ratioMode.label,
                                selected = aspectRatio == ratioMode,
                                highlightColor = if (ratioMode != AspectRatioMode.RATIO_4_3) MonoYellow else Color.White,
                                onClick = { onSelectAspectRatio(ratioMode) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                // 4. Timer (OFF | 3s | 10s)
                SectionBlock(title = strings.timerLabel.uppercase()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(0 to strings.offLabel, 3 to "3s", 10 to "10s").forEach { (sec, label) ->
                            SegmentOption(
                                label = label,
                                selected = timerSeconds == sec,
                                highlightColor = if (sec > 0) MonoYellow else Color.White,
                                onClick = { onSelectTimer(sec) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                // 4. Framing Grid (OFF | 3x3 | 4x4 | PHI | DIAG)
                SectionBlock(title = strings.gridTitle.uppercase()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        val gridItems = listOf(
                            GridMode.OFF to strings.offLabel,
                            GridMode.GRID_3X3 to "3×3",
                            GridMode.GRID_4X4 to "4×4",
                            GridMode.PHI to "PHI",
                            GridMode.DIAG to "DIAG"
                        )
                        gridItems.forEach { (gMode, label) ->
                            SegmentOption(
                                label = label,
                                selected = gridMode == gMode,
                                highlightColor = if (gMode != GridMode.OFF) MonoYellow else Color.White,
                                onClick = { onSelectGrid(gMode) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                // 5. Digital Horizon Level (OFF | BARRA | SONY | HASSEL) + Stroke Weight
                SectionBlock(title = strings.levelLabel.uppercase()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            val levelItems = listOf(
                                LevelMode.OFF to strings.offLabel,
                                LevelMode.CLASSIC to strings.levelClassicShort,
                                LevelMode.SONY to strings.levelSonyShort,
                                LevelMode.HASSELBLAD to strings.levelHasselShort
                            )
                            levelItems.forEach { (lMode, label) ->
                                SegmentOption(
                                    label = label,
                                    selected = levelMode == lMode,
                                    highlightColor = if (lMode != LevelMode.OFF) MonoYellow else Color.White,
                                    onClick = { onSelectLevel(lMode) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        AnimatedVisibility(visible = levelMode != LevelMode.OFF) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = strings.levelThicknessLabel.uppercase(),
                                    color = Color.Gray,
                                    fontSize = 9.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 0.6.sp,
                                    modifier = Modifier.padding(end = 2.dp)
                                )
                                val weightItems = listOf(
                                    Triple(LevelThickness.THIN, strings.levelThin, 1.1f),
                                    Triple(LevelThickness.MEDIUM, strings.levelMedium, 2.2f),
                                    Triple(LevelThickness.BOLD, strings.levelBold, 3.6f)
                                )
                                weightItems.forEach { (thickness, label, barDp) ->
                                    val selected = levelThickness == thickness
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(
                                                if (selected) MonoYellow.copy(alpha = 0.14f)
                                                else MonoZinc800.copy(alpha = 0.56f)
                                            )
                                            .border(
                                                1.dp,
                                                if (selected) MonoYellow.copy(alpha = 0.72f)
                                                else Color.White.copy(alpha = 0.07f),
                                                RoundedCornerShape(8.dp)
                                            )
                                            .clickable { onSelectLevelThickness(thickness) }
                                            .padding(vertical = 6.dp, horizontal = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .width(12.dp)
                                                .height(barDp.dp)
                                                .clip(RoundedCornerShape(50))
                                                .background(if (selected) MonoYellow else Color.LightGray.copy(alpha = 0.85f))
                                        )
                                        Spacer(modifier = Modifier.width(5.dp))
                                        Text(
                                            text = label,
                                            color = if (selected) MonoYellow else Color.LightGray,
                                            fontSize = 10.sp,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 6. Scope Selector (OFF | HIST | WAVE)
                SectionBlock(title = strings.scopeLabel.uppercase()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val scopeItems = listOf(
                            ScopeMode.OFF to strings.offLabel,
                            ScopeMode.HISTOGRAM to strings.scopeHistShort,
                            ScopeMode.WAVEFORM to strings.scopeWaveShort
                        )
                        scopeItems.forEach { (sMode, label) ->
                            SegmentOption(
                                label = label,
                                selected = scopeMode == sMode,
                                highlightColor = if (sMode != ScopeMode.OFF) MonoYellow else Color.White,
                                onClick = { onSelectScopeMode(sMode) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

                // 7. Viewfinder Tool Tiles (2x2 Grid: ETTR | GPS / Auto-Export | Language)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ToolTile(
                            icon = Icons.Default.BrightnessHigh,
                            label = strings.ettrLabel,
                            valueText = if (ettrEnabled) strings.onLabel else strings.offLabel,
                            active = ettrEnabled,
                            activeColor = MonoEmerald,
                            onClick = onToggleEttr,
                            modifier = Modifier.weight(1f)
                        )
                        ToolTile(
                            icon = Icons.Default.LocationOn,
                            label = strings.gpsLabel,
                            valueText = if (gpsActive) strings.onLabel else strings.offLabel,
                            active = gpsActive,
                            onClick = onToggleGps,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ToolTile(
                            icon = Icons.Default.SaveAlt,
                            label = strings.autoExportLabel,
                            valueText = if (autoExportEnabled) strings.onLabel else strings.offLabel,
                            active = autoExportEnabled,
                            onClick = onToggleAutoExport,
                            modifier = Modifier.weight(1f)
                        )
                        ToolTile(
                            icon = Icons.Default.AutoFixHigh,
                            label = strings.enhancedJpegLabel,
                            valueText = if (enhancedJpegEnabled) strings.onLabel else strings.offLabel,
                            active = enhancedJpegEnabled,
                            activeColor = MonoYellow,
                            onClick = onToggleEnhancedJpeg,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ToolTile(
                            icon = Icons.Default.Language,
                            label = strings.languageLabel,
                            valueText = strings.langPill,
                            active = false,
                            onClick = onToggleLang,
                            modifier = Modifier.weight(1f)
                        )
                        Box(modifier = Modifier.weight(1f))
                    }
                }

                // Subtle swipe-up handle
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .width(36.dp)
                            .height(3.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color.White.copy(alpha = 0.22f))
                    )
                }
            }
            }
        }
    }
}

@Composable
private fun SectionBlock(
    title: String,
    content: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(
            text = title,
            color = Color.Gray,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp
        )
        content()
    }
}

@Composable
private fun SegmentOption(
    label: String,
    selected: Boolean,
    highlightColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .background(
                if (selected) highlightColor.copy(alpha = 0.16f)
                else MonoZinc800.copy(alpha = 0.72f)
            )
            .border(
                1.dp,
                if (selected) highlightColor.copy(alpha = 0.8f) else Color.White.copy(alpha = 0.08f),
                RoundedCornerShape(9.dp)
            )
            .clickable { onClick() }
            .padding(vertical = 7.dp, horizontal = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) highlightColor else Color.LightGray,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ToolTile(
    icon: ImageVector,
    label: String,
    valueText: String,
    active: Boolean,
    activeColor: Color = MonoYellow,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(11.dp))
            .background(if (active) activeColor.copy(alpha = 0.14f) else MonoZinc800.copy(alpha = 0.72f))
            .border(
                1.dp,
                if (active) activeColor.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.08f),
                RoundedCornerShape(11.dp)
            )
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (active) activeColor else Color.LightGray,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = label,
            color = Color.LightGray,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = valueText,
            color = if (active) activeColor else Color.White,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}
