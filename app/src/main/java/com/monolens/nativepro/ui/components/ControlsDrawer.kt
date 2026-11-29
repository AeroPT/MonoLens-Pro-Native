package com.monolens.nativepro.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.monolens.nativepro.i18n.AppLang
import com.monolens.nativepro.i18n.AppStrings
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
import kotlin.math.pow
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
    onClose: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
            .background(MonoZinc900.copy(alpha = 0.96f))
            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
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
                    }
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
                    onChangeExposureMode = onChangeExposureMode,
                    onChangeManualExposure = onChangeManualExposure,
                    onChangeEv = onChangeEv
                )
            }

            ControlTab.LEVELS -> {
                LevelsTabContent(
                    settings = filterSettings,
                    strings = strings,
                    onChange = onChangeFilterSettings
                )
            }

            ControlTab.FILM -> {
                FilmTabContent(
                    settings = filterSettings,
                    customRecipes = customRecipes,
                    lang = lang,
                    strings = strings,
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
    onChangeExposureMode: (ExposureMode) -> Unit,
    onChangeManualExposure: (Long, Int) -> Unit,
    onChangeEv: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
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
                onDoubleTapReset = { onChangeEv(0f) }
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
                onDoubleTapReset = { onChangeManualExposure(12_500_000L, manualIso) }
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
                onDoubleTapReset = { onChangeManualExposure(manualExposureNs, 200.coerceIn(minIso.toInt(), maxIso.toInt())) }
            )
        }
    }
}

@Composable
private fun LevelsTabContent(
    settings: FilterSettings,
    strings: AppStrings,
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
            onDoubleTapReset = { onChange(settings.copy(blackPoint = 0f)) }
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
            onDoubleTapReset = { onChange(settings.copy(whitePoint = 255f)) }
        )
        TactileSliderRow(
            label = strings.curveMidtones,
            valueText = String.format(Locale.US, "%.2f", settings.midTone),
            value = settings.midTone,
            range = 0.4f..2.2f,
            onValueChange = { v -> onChange(settings.copy(midTone = v)) },
            onDoubleTapReset = { onChange(settings.copy(midTone = 1.0f)) }
        )
        TactileSliderRow(
            label = strings.curveContrast,
            valueText = "${((settings.contrast - 1f) * 100f).roundToInt()}%",
            value = settings.contrast,
            range = 0.5f..1.8f,
            onValueChange = { v -> onChange(settings.copy(contrast = v)) },
            onDoubleTapReset = { onChange(settings.copy(contrast = 1.0f)) }
        )
    }
}

@Composable
private fun FilmTabContent(
    settings: FilterSettings,
    customRecipes: List<FilmRecipe>,
    lang: AppLang,
    strings: AppStrings,
    onChange: (FilterSettings) -> Unit,
    onApplyRecipe: (FilmRecipe) -> Unit,
    onSaveCustomRecipe: (String) -> Unit,
    onDeleteCustomRecipe: (String) -> Unit
) {
    var recipeName by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxWidth()) {
        Text(strings.opticalBwFilter, color = Color.LightGray, fontSize = 11.sp)
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            BwFilters.ALL.forEach { def ->
                val selected = settings.colorFilter == def.id
                val label = if (lang == AppLang.EN) def.shortEn else def.shortPt
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (selected) Color.White else MonoZinc800)
                        .clickable { onChange(settings.copy(colorFilter = def.id)) }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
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

        Spacer(modifier = Modifier.height(10.dp))
        Text(strings.filmRecipes, color = Color.LightGray, fontSize = 11.sp)
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            (BwFilters.BUILT_IN_RECIPES + customRecipes).forEach { recipe ->
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(MonoZinc800)
                        .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(10.dp))
                        .clickable { onApplyRecipe(recipe) }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(recipe.name, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    if (!recipe.isBuiltIn) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = null,
                            tint = Color.Gray,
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
            onDoubleTapReset = { onChange(settings.copy(grain = 0f)) }
        )
        TactileSliderRow(
            label = strings.vignette,
            valueText = "${(settings.vignette * 100f).roundToInt()}%",
            value = settings.vignette,
            range = 0f..1f,
            onValueChange = { v -> onChange(settings.copy(vignette = v)) },
            onDoubleTapReset = { onChange(settings.copy(vignette = 0f)) }
        )
    }
}

@Composable
fun TactileSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onDoubleTapReset: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { onDoubleTapReset() })
            }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, color = Color.LightGray, fontSize = 11.sp)
            Text(valueText, color = Color.White, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = Color.White,
                inactiveTrackColor = MonoZinc800
            )
        )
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
