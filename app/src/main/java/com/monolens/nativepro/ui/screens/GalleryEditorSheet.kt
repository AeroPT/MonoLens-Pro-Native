package com.monolens.nativepro.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.monolens.nativepro.gpu.OffscreenGpuProcessor
import com.monolens.nativepro.i18n.AppLang
import com.monolens.nativepro.i18n.AppStrings
import com.monolens.nativepro.model.BwColorFilterId
import com.monolens.nativepro.model.BwFilters
import com.monolens.nativepro.model.CapturedPhoto
import com.monolens.nativepro.model.FilterSettings
import com.monolens.nativepro.ui.components.CurvesEditor
import com.monolens.nativepro.ui.components.ScrollableMenuContainer
import com.monolens.nativepro.ui.components.TactileSliderRow
import com.monolens.nativepro.ui.components.WrapChipFlow
import com.monolens.nativepro.ui.theme.MonoYellow
import com.monolens.nativepro.ui.theme.MonoZinc800
import com.monolens.nativepro.ui.theme.MonoZinc900
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun GalleryEditorSheet(
    photo: CapturedPhoto,
    lang: AppLang,
    strings: AppStrings,
    isSavingCopy: Boolean,
    onCancel: () -> Unit,
    onSaveCopy: (FilterSettings) -> Unit
) {
    var editSettings by remember(photo.id) {
        mutableStateOf(
            if (photo.originalPath != null) photo.settings else FilterSettings()
        )
    }
    var editorTab by remember { mutableIntStateOf(0) } // 0 = Curves, 1 = Levels, 2 = Film
    var basePreviewBmp by remember(photo.id) { mutableStateOf<Bitmap?>(null) }
    var renderedPreviewBmp by remember(photo.id) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(photo.id) {
        val loaded = withContext(Dispatchers.IO) {
            val file = File(photo.originalPath ?: photo.bwPath)
            val full = OffscreenGpuProcessor.decodeWithExifOrientation(file) ?: return@withContext null
            val maxSide = max(full.width, full.height)
            if (maxSide <= 1080) {
                full
            } else {
                val scale = min(1f, 1080f / maxSide.toFloat())
                val scaled = Bitmap.createScaledBitmap(
                    full,
                    max(1, (full.width * scale).roundToInt()),
                    max(1, (full.height * scale).roundToInt()),
                    true
                )
                if (scaled !== full) full.recycle()
                scaled
            }
        }
        basePreviewBmp = loaded
    }

    LaunchedEffect(basePreviewBmp, editSettings) {
        val base = basePreviewBmp ?: return@LaunchedEffect
        val next = runCatching { OffscreenGpuProcessor.processBitmapOnly(base, editSettings) }.getOrNull()
        if (next != null) {
            val old = renderedPreviewBmp
            renderedPreviewBmp = next
            old?.recycle()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            renderedPreviewBmp?.recycle()
            basePreviewBmp?.recycle()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Preview Area
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            val bmp = renderedPreviewBmp ?: basePreviewBmp
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                CircularProgressIndicator(color = Color.White, modifier = Modifier.size(28.dp))
            }
        }

        // Controls Panel
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                .background(MonoZinc900)
                .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            if (photo.originalPath == null) {
                Text(
                    text = strings.reeditNote,
                    color = Color.LightGray,
                    fontSize = 10.sp,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
            }

            // Tab switcher
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(strings.tabCurves, strings.tabLevels, strings.tabFilm).forEachIndexed { idx, label ->
                    val active = editorTab == idx
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (active) Color.White else MonoZinc800)
                            .clickable { editorTab = idx }
                            .padding(vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            color = if (active) Color.Black else Color.LightGray,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            when (editorTab) {
                0 -> CurvesEditor(
                    points = editSettings.curvePoints,
                    histogramBins = null,
                    lang = lang,
                    strings = strings,
                    onChangePoints = { pts -> editSettings = editSettings.copy(curvePoints = pts) }
                )

                1 -> Column {
                    TactileSliderRow(
                        label = strings.curveInputBlack,
                        valueText = "${editSettings.blackPoint.roundToInt()}",
                        value = editSettings.blackPoint,
                        range = 0f..180f,
                        onValueChange = { v ->
                            editSettings = editSettings.copy(blackPoint = v.coerceAtMost(editSettings.whitePoint - 10f))
                        },
                        onDoubleTapReset = { editSettings = editSettings.copy(blackPoint = 0f) }
                    )
                    TactileSliderRow(
                        label = strings.curveInputWhite,
                        valueText = "${editSettings.whitePoint.roundToInt()}",
                        value = editSettings.whitePoint,
                        range = 75f..255f,
                        onValueChange = { v ->
                            editSettings = editSettings.copy(whitePoint = v.coerceAtLeast(editSettings.blackPoint + 10f))
                        },
                        onDoubleTapReset = { editSettings = editSettings.copy(whitePoint = 255f) }
                    )
                    TactileSliderRow(
                        label = strings.curveMidtones,
                        valueText = String.format(Locale.US, "%.2f", editSettings.midTone),
                        value = editSettings.midTone,
                        range = 0.4f..2.2f,
                        onValueChange = { v -> editSettings = editSettings.copy(midTone = v) },
                        onDoubleTapReset = { editSettings = editSettings.copy(midTone = 1.0f) }
                    )
                    TactileSliderRow(
                        label = strings.curveContrast,
                        valueText = "${((editSettings.contrast - 1f) * 100f).roundToInt()}%",
                        value = editSettings.contrast,
                        range = 0.5f..1.8f,
                        onValueChange = { v -> editSettings = editSettings.copy(contrast = v) },
                        onDoubleTapReset = { editSettings = editSettings.copy(contrast = 1.0f) }
                    )
                }

                2 -> {
                    val tab2ScrollState = rememberScrollState()
                    ScrollableMenuContainer(
                        scrollState = tab2ScrollState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                    Text(strings.opticalBwFilter, color = Color.LightGray, fontSize = 11.sp)
                    Spacer(modifier = Modifier.height(6.dp))
                    WrapChipFlow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalSpacing = 6.dp,
                        verticalSpacing = 6.dp
                    ) {
                        BwFilters.ALL.forEach { def ->
                            val selected = editSettings.colorFilter == def.id
                            val label = if (lang == AppLang.EN) def.shortEn else def.shortPt
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) Color.White else MonoZinc800)
                                    .clickable { editSettings = editSettings.copy(colorFilter = def.id) }
                                    .padding(horizontal = 9.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(Color(def.swatchColor))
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
                    if (editSettings.colorFilter == BwColorFilterId.HOYA_R72) {
                        Spacer(modifier = Modifier.height(10.dp))
                        TactileSliderRow(
                            label = strings.irWoodBoostLabel,
                            valueText = "${(editSettings.irWoodBoost * 100f).roundToInt()}%",
                            value = editSettings.irWoodBoost,
                            range = 0f..1f,
                            onValueChange = { v -> editSettings = editSettings.copy(irWoodBoost = v) },
                            onDoubleTapReset = { editSettings = editSettings.copy(irWoodBoost = 0.5f) }
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(strings.filmRecipes, color = Color.LightGray, fontSize = 11.sp)
                    Spacer(modifier = Modifier.height(6.dp))
                    WrapChipFlow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalSpacing = 6.dp,
                        verticalSpacing = 6.dp
                    ) {
                        BwFilters.BUILT_IN_RECIPES.forEach { recipe ->
                            val isSelected = recipe.settings == editSettings
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isSelected) MonoYellow else MonoZinc800)
                                    .border(
                                        1.dp,
                                        if (isSelected) MonoYellow else Color.White.copy(alpha = 0.1f),
                                        RoundedCornerShape(10.dp)
                                    )
                                    .clickable { editSettings = recipe.settings }
                                    .padding(horizontal = 9.dp, vertical = 5.dp)
                            ) {
                                Text(
                                    text = recipe.name,
                                    color = if (isSelected) Color.Black else Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    TactileSliderRow(
                        label = strings.grain,
                        valueText = "${(editSettings.grain * 100f).roundToInt()}%",
                        value = editSettings.grain,
                        range = 0f..1f,
                        onValueChange = { v -> editSettings = editSettings.copy(grain = v) },
                        onDoubleTapReset = { editSettings = editSettings.copy(grain = 0f) }
                    )
                    TactileSliderRow(
                        label = strings.vignette,
                        valueText = "${(editSettings.vignette * 100f).roundToInt()}%",
                        value = editSettings.vignette,
                        range = 0f..1f,
                        onValueChange = { v -> editSettings = editSettings.copy(vignette = v) },
                        onDoubleTapReset = { editSettings = editSettings.copy(vignette = 0f) }
                    )
                }
            }
            }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MonoZinc800)
                        .clickable(enabled = !isSavingCopy) { onCancel() }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(strings.cancel, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MonoYellow)
                        .clickable(enabled = !isSavingCopy) { onSaveCopy(editSettings) }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (isSavingCopy) {
                        CircularProgressIndicator(color = Color.Black, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Text(strings.saveCopy, color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
