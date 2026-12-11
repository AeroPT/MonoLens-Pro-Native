package com.monolens.nativepro.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.monolens.nativepro.i18n.AppLang
import com.monolens.nativepro.i18n.AppStrings
import com.monolens.nativepro.model.BwColorFilterId
import com.monolens.nativepro.model.BwFilters
import com.monolens.nativepro.model.ControlTab
import com.monolens.nativepro.model.ExposureMode
import com.monolens.nativepro.model.FilmRecipe
import com.monolens.nativepro.model.FilterSettings
import com.monolens.nativepro.model.LensOption
import com.monolens.nativepro.ui.theme.MonoYellow
import com.monolens.nativepro.ui.theme.MonoZinc800
import com.monolens.nativepro.ui.theme.MonoZinc900
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun ControlsDrawer(
    activeTab: ControlTab,
    filterSettings: FilterSettings,
    histogramBins: IntArray,
    exposureMode: ExposureMode,
    manualExposureNs: Long,
    manualIso: Int,
    ev: Float,
    activeLens: LensOption?,
    customRecipes: List<FilmRecipe>,
    lang: AppLang,
    strings: AppStrings,
    onChangeFilterSettings: (FilterSettings) -> Unit,
    onResetFilters: () -> Unit,
    onChangeExposureMode: (ExposureMode) -> Unit,
    onChangeManualExposure: (Long, Int) -> Unit,
    onChangeEv: (Float) -> Unit,
    onApplyRecipe: (FilmRecipe) -> Unit,
    onSaveCustomRecipe: (String) -> Unit,
    onDeleteCustomRecipe: (String) -> Unit,
    onAdjustingChange: (Boolean) -> Unit = {},
    onClose: () -> Unit
) {
    var curvesInteracting by remember(activeTab) { mutableStateOf(false) }
    var activeSliderId by remember(activeTab) { mutableStateOf<String?>(null) }
    val isAdjusting = curvesInteracting || activeSliderId != null

    val latestOnAdjustingChange by rememberUpdatedState(onAdjustingChange)
    LaunchedEffect(isAdjusting) {
        latestOnAdjustingChange(isAdjusting)
    }
    DisposableEffect(Unit) {
        onDispose { latestOnAdjustingChange(false) }
    }

    val drawerBgAlpha by animateFloatAsState(
        targetValue = if (isAdjusting) 0f else 0.96f,
        animationSpec = tween(90),
        label = "drawerBgAlpha"
    )
    val drawerBorderAlpha by animateFloatAsState(
        targetValue = if (isAdjusting) 0f else 0.12f,
        animationSpec = tween(90),
        label = "drawerBorderAlpha"
    )
    val chromeAlpha by animateFloatAsState(
        targetValue = if (isAdjusting) 0.10f else 1f,
        animationSpec = tween(90),
        label = "drawerChromeAlpha"
    )

    val onSliderInteracting: (String, Boolean) -> Unit = { id, active ->
        activeSliderId = if (active) id else if (activeSliderId == id) null else activeSliderId
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
            .background(MonoZinc900.copy(alpha = drawerBgAlpha))
            .border(1.dp, Color.White.copy(alpha = drawerBorderAlpha), RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { alpha = chromeAlpha },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val title = when (activeTab) {
                ControlTab.CURVES -> strings.tabCurves
                ControlTab.EXPOSURE -> strings.tabExposure
                ControlTab.LEVELS -> strings.tabLevels
                ControlTab.FILM -> strings.tabFilm
            }
            Text(
                text = title.uppercase(),
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.2.sp
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (activeTab == ControlTab.CURVES || activeTab == ControlTab.LEVELS || activeTab == ControlTab.FILM) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(MonoZinc800)
                            .clickable { onResetFilters() }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, tint = Color.White, modifier = Modifier.size(13.dp))
                        Text(strings.resetCurves, color = Color.White, fontSize = 10.sp)
                    }
                }
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(MonoZinc800)
                        .clickable { onClose() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Close, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        when (activeTab) {
            ControlTab.CURVES -> {
                CurvesEditor(
                    points = filterSettings.curvePoints,
                    histogramBins = histogramBins,
                    lang = lang,
                    strings = strings,
                    onChangePoints = { pts ->
                        onChangeFilterSettings(filterSettings.copy(curvePoints = pts))
                    },
                    onInteractingChange = { curvesInteracting = it },
                    transparentMode = isAdjusting
                )
            }

            ControlTab.EXPOSURE -> {
                ExposureTabContent(
                    exposureMode = exposureMode,
                    manualExposureNs = manualExposureNs,
                    manualIso = manualIso,
                    ev = ev,
                    activeLens = activeLens,
                    strings = strings,
                    chromeAlpha = chromeAlpha,
                    activeSliderId = activeSliderId,
                    onSliderInteracting = onSliderInteracting,
                    onChangeExposureMode = onChangeExposureMode,
                    onChangeManualExposure = onChangeManualExposure,
                    onChangeEv = onChangeEv
                )
            }

            ControlTab.LEVELS -> {
                LevelsTabContent(
                    settings = filterSettings,
                    strings = strings,
                    activeSliderId = activeSliderId,
                    onSliderInteracting = onSliderInteracting,
                    onChange = onChangeFilterSettings
                )
            }

            ControlTab.FILM -> {
                FilmTabContent(
                    settings = filterSettings,
                    customRecipes = customRecipes,
                    lang = lang,
                    strings = strings,
                    chromeAlpha = chromeAlpha,
                    activeSliderId = activeSliderId,
                    onSliderInteracting = onSliderInteracting,
                    onChange = onChangeFilterSettings,
                    onApplyRecipe = onApplyRecipe,
                    onSaveCustomRecipe = onSaveCustomRecipe,
                    onDeleteCustomRecipe = onDeleteCustomRecipe
                )
            }
        }
    }
}

@Composable
private fun ExposureTabContent(
    exposureMode: ExposureMode,
    manualExposureNs: Long,
    manualIso: Int,
    ev: Float,
    activeLens: LensOption?,
    strings: AppStrings,
    chromeAlpha: Float,
    activeSliderId: String?,
    onSliderInteracting: (String, Boolean) -> Unit,
    onChangeExposureMode: (ExposureMode) -> Unit,
    onChangeManualExposure: (Long, Int) -> Unit,
    onChangeEv: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { alpha = chromeAlpha }
                .clip(RoundedCornerShape(10.dp))
                .background(MonoZinc800)
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            val isAuto = exposureMode == ExposureMode.AUTO
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isAuto) Color.White else Color.Transparent)
                    .clickable { onChangeExposureMode(ExposureMode.AUTO) }
                    .padding(vertical = 7.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    strings.exposureAuto,
                    color = if (isAuto) Color.Black else Color.LightGray,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (!isAuto) MonoYellow else Color.Transparent)
                    .clickable { onChangeExposureMode(ExposureMode.MANUAL) }
                    .padding(vertical = 7.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    strings.exposureManual,
                    color = if (!isAuto) Color.Black else Color.LightGray,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (exposureMode == ExposureMode.AUTO) {
            TactileSliderRow(
                label = strings.exposureEv,
                valueText = String.format(Locale.US, "%+.1f EV", ev),
                value = ev,
                range = -2.0f..2.0f,
                onValueChange = onChangeEv,
                onDoubleTapReset = { onChangeEv(0f) },
                onInteractingChange = { onSliderInteracting("ev", it) },
                dimmed = activeSliderId != null && activeSliderId != "ev",
                transparentActive = activeSliderId == "ev"
            )
        } else {
            val minExpNs = (activeLens?.exposureRangeNs?.first ?: 100_000L).toDouble()
            val maxExpNs = (activeLens?.exposureRangeNs?.last ?: 1_000_000_000L).coerceAtMost(2_000_000_000L).toDouble()
            val logMin = kotlin.math.ln(minExpNs)
            val logMax = kotlin.math.ln(maxExpNs.coerceAtLeast(minExpNs * 2))
            val curExpNorm = ((kotlin.math.ln(manualExposureNs.toDouble().coerceIn(minExpNs, maxExpNs)) - logMin) / (logMax - logMin)).toFloat().coerceIn(0f, 1f)

            TactileSliderRow(
                label = strings.shutterSpeed,
                valueText = formatShutterNs(manualExposureNs),
                value = curExpNorm,
                range = 0f..1f,
                onValueChange = { norm ->
                    val ns = kotlin.math.exp(logMin + norm * (logMax - logMin)).toLong()
                    onChangeManualExposure(ns, manualIso)
                },
                onDoubleTapReset = { onChangeManualExposure(12_500_000L, manualIso) },
                onInteractingChange = { onSliderInteracting("shutter", it) },
                dimmed = activeSliderId != null && activeSliderId != "shutter",
                transparentActive = activeSliderId == "shutter"
            )

            Spacer(modifier = Modifier.height(6.dp))

            val minIso = (activeLens?.isoRange?.first ?: 50).toFloat()
            val maxIso = (activeLens?.isoRange?.last ?: 3200).coerceAtMost(6400).toFloat()
            TactileSliderRow(
                label = strings.manualIso,
                valueText = "ISO $manualIso",
                value = manualIso.toFloat().coerceIn(minIso, maxIso),
                range = minIso..maxIso,
                onValueChange = { v -> onChangeManualExposure(manualExposureNs, v.roundToInt()) },
                onDoubleTapReset = { onChangeManualExposure(manualExposureNs, 200.coerceIn(minIso.toInt(), maxIso.toInt())) },
                onInteractingChange = { onSliderInteracting("iso", it) },
                dimmed = activeSliderId != null && activeSliderId != "iso",
                transparentActive = activeSliderId == "iso"
            )
        }
    }
}

@Composable
private fun LevelsTabContent(
    settings: FilterSettings,
    strings: AppStrings,
    activeSliderId: String?,
    onSliderInteracting: (String, Boolean) -> Unit,
    onChange: (FilterSettings) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        TactileSliderRow(
            label = strings.curveInputBlack,
            valueText = "${settings.blackPoint.roundToInt()}",
            value = settings.blackPoint,
            range = 0f..180f,
            onValueChange = { v ->
                val bp = v.coerceAtMost(settings.whitePoint - 10f)
                onChange(settings.copy(blackPoint = bp))
            },
            onDoubleTapReset = { onChange(settings.copy(blackPoint = 0f)) },
            onInteractingChange = { onSliderInteracting("blackPoint", it) },
            dimmed = activeSliderId != null && activeSliderId != "blackPoint",
            transparentActive = activeSliderId == "blackPoint"
        )
        TactileSliderRow(
            label = strings.curveInputWhite,
            valueText = "${settings.whitePoint.roundToInt()}",
            value = settings.whitePoint,
            range = 75f..255f,
            onValueChange = { v ->
                val wp = v.coerceAtLeast(settings.blackPoint + 10f)
                onChange(settings.copy(whitePoint = wp))
            },
            onDoubleTapReset = { onChange(settings.copy(whitePoint = 255f)) },
            onInteractingChange = { onSliderInteracting("whitePoint", it) },
            dimmed = activeSliderId != null && activeSliderId != "whitePoint",
            transparentActive = activeSliderId == "whitePoint"
        )
        TactileSliderRow(
            label = strings.curveMidtones,
            valueText = String.format(Locale.US, "%.2f", settings.midTone),
            value = settings.midTone,
            range = 0.4f..2.2f,
            onValueChange = { v -> onChange(settings.copy(midTone = v)) },
            onDoubleTapReset = { onChange(settings.copy(midTone = 1.0f)) },
            onInteractingChange = { onSliderInteracting("midTone", it) },
            dimmed = activeSliderId != null && activeSliderId != "midTone",
            transparentActive = activeSliderId == "midTone"
        )
        TactileSliderRow(
            label = strings.curveContrast,
            valueText = "${((settings.contrast - 1f) * 100f).roundToInt()}%",
            value = settings.contrast,
            range = 0.5f..1.8f,
            onValueChange = { v -> onChange(settings.copy(contrast = v)) },
            onDoubleTapReset = { onChange(settings.copy(contrast = 1.0f)) },
            onInteractingChange = { onSliderInteracting("contrast", it) },
            dimmed = activeSliderId != null && activeSliderId != "contrast",
            transparentActive = activeSliderId == "contrast"
        )
    }
}

@Composable
private fun FilmTabContent(
    settings: FilterSettings,
    customRecipes: List<FilmRecipe>,
    lang: AppLang,
    strings: AppStrings,
    chromeAlpha: Float,
    activeSliderId: String?,
    onSliderInteracting: (String, Boolean) -> Unit,
    onChange: (FilterSettings) -> Unit,
    onApplyRecipe: (FilmRecipe) -> Unit,
    onSaveCustomRecipe: (String) -> Unit,
    onDeleteCustomRecipe: (String) -> Unit
) {
    var recipeName by remember { mutableStateOf("") }
    val scrollState = rememberScrollState()

    ScrollableMenuContainer(
        scrollState = scrollState,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 360.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth().graphicsLayer { alpha = chromeAlpha }) {
            Text(strings.opticalBwFilter, color = Color.LightGray, fontSize = 11.sp)
            Spacer(modifier = Modifier.height(6.dp))
            WrapChipFlow(
                modifier = Modifier.fillMaxWidth(),
                horizontalSpacing = 6.dp,
                verticalSpacing = 6.dp
            ) {
                BwFilters.ALL.forEach { def ->
                    val selected = settings.colorFilter == def.id
                    val label = if (lang == AppLang.EN) def.shortEn else def.shortPt
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) Color.White else MonoZinc800)
                            .clickable { onChange(settings.copy(colorFilter = def.id)) }
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(Color(def.swatchColor))
                                .border(1.dp, Color.Black.copy(alpha = 0.4f), CircleShape)
                        )
                        Text(
                            text = label,
                            color = if (selected) Color.Black else Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            if (settings.colorFilter == BwColorFilterId.HOYA_R72) {
                Spacer(modifier = Modifier.height(10.dp))
                TactileSliderRow(
                    label = strings.irWoodBoostLabel,
                    valueText = "${(settings.irWoodBoost * 100f).roundToInt()}%",
                    value = settings.irWoodBoost,
                    range = 0f..1f,
                    onValueChange = { v -> onChange(settings.copy(irWoodBoost = v)) },
                    onInteractingChange = { onSliderInteracting("irWoodBoost", it) },
                    onDoubleTapReset = { onChange(settings.copy(irWoodBoost = 0.5f)) }
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
            Text(strings.filmRecipes, color = Color.LightGray, fontSize = 11.sp)
            Spacer(modifier = Modifier.height(6.dp))
            WrapChipFlow(
                modifier = Modifier.fillMaxWidth(),
                horizontalSpacing = 6.dp,
                verticalSpacing = 6.dp
            ) {
                (BwFilters.BUILT_IN_RECIPES + customRecipes).forEach { recipe ->
                    val isSelected = recipe.settings == settings
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isSelected) MonoYellow else MonoZinc800)
                            .border(
                                1.dp,
                                if (isSelected) MonoYellow else Color.White.copy(alpha = 0.1f),
                                RoundedCornerShape(10.dp)
                            )
                            .clickable { onApplyRecipe(recipe) }
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = recipe.name,
                            color = if (isSelected) Color.Black else Color.White,
                            fontSize = 11.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                        )
                        if (!recipe.isBuiltIn) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = null,
                                tint = if (isSelected) Color.Black.copy(alpha = 0.7f) else Color.Gray,
                                modifier = Modifier
                                    .size(13.dp)
                                    .clickable { onDeleteCustomRecipe(recipe.id) }
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = recipeName,
                    onValueChange = { recipeName = it },
                    placeholder = { Text(strings.recipePlaceholder, fontSize = 11.sp, color = Color.Gray) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = MonoYellow,
                        unfocusedBorderColor = MonoZinc800
                    ),
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(MonoYellow)
                        .clickable {
                            if (recipeName.isNotBlank()) {
                                onSaveCustomRecipe(recipeName)
                                recipeName = ""
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 14.dp)
                ) {
                    Text(strings.saveRecipe, color = Color.Black, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            TactileSliderRow(
                label = strings.grain,
                valueText = "${(settings.grain * 100f).roundToInt()}%",
                value = settings.grain,
                range = 0f..1f,
                onValueChange = { v -> onChange(settings.copy(grain = v)) },
                onDoubleTapReset = { onChange(settings.copy(grain = 0f)) },
                onInteractingChange = { onSliderInteracting("grain", it) },
                dimmed = activeSliderId != null && activeSliderId != "grain",
                transparentActive = activeSliderId == "grain"
            )
            TactileSliderRow(
                label = strings.vignette,
                valueText = "${(settings.vignette * 100f).roundToInt()}%",
                value = settings.vignette,
                range = 0f..1f,
                onValueChange = { v -> onChange(settings.copy(vignette = v)) },
                onDoubleTapReset = { onChange(settings.copy(vignette = 0f)) },
                onInteractingChange = { onSliderInteracting("vignette", it) },
                dimmed = activeSliderId != null && activeSliderId != "vignette",
                transparentActive = activeSliderId == "vignette"
            )
        }
    }
}

@Composable
fun TactileSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onDoubleTapReset: () -> Unit,
    onInteractingChange: (Boolean) -> Unit = {},
    dimmed: Boolean = false,
    transparentActive: Boolean = false
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val isDragged by interactionSource.collectIsDraggedAsState()
    val isInteracting = isPressed || isDragged

    val latestOnInteracting by rememberUpdatedState(onInteractingChange)
    LaunchedEffect(isInteracting) {
        latestOnInteracting(isInteracting)
    }
    DisposableEffect(Unit) {
        onDispose { latestOnInteracting(false) }
    }

    val rowAlpha by animateFloatAsState(
        targetValue = if (dimmed) 0.10f else 1f,
        animationSpec = tween(90),
        label = "sliderRowAlpha"
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = rowAlpha }
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { onDoubleTapReset() })
            }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                color = if (transparentActive) Color.White else Color.LightGray,
                fontSize = 11.sp,
                modifier = if (transparentActive) {
                    Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(alpha = 0.45f))
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                } else {
                    Modifier
                }
            )
            Text(
                text = valueText,
                color = if (transparentActive) MonoYellow else Color.White,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = if (transparentActive) FontWeight.Bold else FontWeight.Normal,
                modifier = if (transparentActive) {
                    Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(alpha = 0.45f))
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                } else {
                    Modifier
                }
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            interactionSource = interactionSource,
            colors = SliderDefaults.colors(
                thumbColor = if (transparentActive) MonoYellow else Color.White,
                activeTrackColor = if (transparentActive) Color.White.copy(alpha = 0.45f) else Color.White,
                inactiveTrackColor = if (transparentActive) Color.White.copy(alpha = 0.14f) else MonoZinc800
            )
        )
    }
}

@Composable
fun WrapChipFlow(
    modifier: Modifier = Modifier,
    horizontalSpacing: Dp = 6.dp,
    verticalSpacing: Dp = 6.dp,
    content: @Composable () -> Unit
) {
    Layout(
        content = content,
        modifier = modifier
    ) { measurables, constraints ->
        val hSpacePx = horizontalSpacing.roundToPx()
        val vSpacePx = verticalSpacing.roundToPx()
        val maxWidth = if (constraints.hasBoundedWidth) constraints.maxWidth else Int.MAX_VALUE
        val childConstraints = constraints.copy(minWidth = 0, minHeight = 0)

        val rows = mutableListOf<List<Placeable>>()
        val rowHeights = mutableListOf<Int>()
        var currentRow = mutableListOf<Placeable>()
        var currentRowWidth = 0
        var currentRowHeight = 0

        for (measurable in measurables) {
            val placeable = measurable.measure(childConstraints)
            val neededWidth = if (currentRow.isEmpty()) placeable.width else placeable.width + hSpacePx
            if (currentRow.isNotEmpty() && currentRowWidth + neededWidth > maxWidth) {
                rows.add(currentRow)
                rowHeights.add(currentRowHeight)
                currentRow = mutableListOf(placeable)
                currentRowWidth = placeable.width
                currentRowHeight = placeable.height
            } else {
                currentRow.add(placeable)
                currentRowWidth += neededWidth
                if (placeable.height > currentRowHeight) {
                    currentRowHeight = placeable.height
                }
            }
        }
        if (currentRow.isNotEmpty()) {
            rows.add(currentRow)
            rowHeights.add(currentRowHeight)
        }

        val totalWidth = if (constraints.hasBoundedWidth) {
            constraints.maxWidth
        } else {
            val maxRowW = rows.maxOfOrNull { row ->
                row.sumOf { it.width } + (row.size - 1).coerceAtLeast(0) * hSpacePx
            } ?: 0
            maxRowW.coerceIn(constraints.minWidth, constraints.maxWidth)
        }

        val contentHeight = if (rowHeights.isEmpty()) {
            0
        } else {
            rowHeights.sum() + (rowHeights.size - 1) * vSpacePx
        }
        val totalHeight = contentHeight.coerceIn(constraints.minHeight, constraints.maxHeight)

        layout(totalWidth, totalHeight) {
            var y = 0
            rows.forEachIndexed { rowIdx, row ->
                var x = 0
                val rowH = rowHeights[rowIdx]
                for (placeable in row) {
                    val yOffset = (rowH - placeable.height) / 2
                    placeable.placeRelative(x, y + yOffset)
                    x += placeable.width + hSpacePx
                }
                y += rowH + vSpacePx
            }
        }
    }
}

fun formatShutterNs(ns: Long): String {
    if (ns <= 0L) return "AUTO"
    val sec = ns / 1_000_000_000.0
    return if (sec >= 0.5) {
        String.format(Locale.US, "%.1fs", sec)
    } else {
        val denom = (1.0 / sec).roundToInt().coerceAtLeast(1)
        "1/${denom}s"
    }
}
