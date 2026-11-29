package com.monolens.nativepro.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.monolens.nativepro.i18n.AppLang
import com.monolens.nativepro.i18n.AppStrings
import com.monolens.nativepro.math.CurveMath
import com.monolens.nativepro.model.CurvePoint
import com.monolens.nativepro.ui.theme.MonoYellow
import com.monolens.nativepro.ui.theme.MonoZinc800
import com.monolens.nativepro.ui.theme.MonoZinc950
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

@Composable
fun CurvesEditor(
    points: List<CurvePoint>,
    histogramBins: IntArray?,
    lang: AppLang,
    strings: AppStrings,
    onChangePoints: (List<CurvePoint>) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedIdx by remember { mutableIntStateOf(-1) }
    val sorted = remember(points) { points.sortedBy { it.x } }
    val lut256 = remember(sorted) { CurveMath.getCurveLut256(sorted) }
    val (shadowsMetric, contrastMetric) = remember(sorted) { CurveMath.estimateToneMetrics(sorted) }

    Column(modifier = modifier.fillMaxWidth()) {
        // Preset pills + Remove / Reset
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CurveMath.PRESETS.forEach { preset ->
                val label = if (lang == AppLang.EN) preset.labelEn else preset.labelPt
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(MonoZinc800)
                        .clickable {
                            selectedIdx = -1
                            onChangePoints(preset.points)
                        }
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = label,
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
            Spacer(modifier = Modifier.weight(1f))
            if (selectedIdx in 1 until (sorted.size - 1)) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF7F1D1D))
                        .clickable {
                            val updated = sorted.toMutableList().apply { removeAt(selectedIdx) }
                            selectedIdx = -1
                            onChangePoints(updated)
                        }
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                ) {
                    Text(text = strings.removePoint, color = Color.White, fontSize = 10.sp)
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Interactive Curve Graph
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(144.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MonoZinc950)
                .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
        ) {
            if (histogramBins != null) {
                HistogramView(
                    bins = histogramBins,
                    showBackground = false,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(4.dp)
                )
            }

            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(sorted) {
                        detectTapGestures { offset ->
                            val nx = (offset.x / size.width).coerceIn(0f, 1f)
                            val ny = (1f - offset.y / size.height).coerceIn(0f, 1f)
                            val hit = sorted.indexOfFirst {
                                hypot((it.x - nx) * size.width, ((1f - it.y) - (1f - ny)) * size.height) < 42f
                            }
                            if (hit >= 0) {
                                selectedIdx = hit
                            } else if (sorted.size < 8) {
                                val next = (sorted + CurvePoint(nx, ny)).sortedBy { it.x }
                                selectedIdx = next.indexOfFirst { abs(it.x - nx) < 0.002f }
                                onChangePoints(next)
                            }
                        }
                    }
                    .pointerInput(sorted) {
                        detectDragGestures(
                            onDragStart = { offset ->
                                val nx = (offset.x / size.width).coerceIn(0f, 1f)
                                val ny = (1f - offset.y / size.height).coerceIn(0f, 1f)
                                val hit = sorted.indexOfFirst {
                                    hypot((it.x - nx) * size.width, ((1f - it.y) - (1f - ny)) * size.height) < 52f
                                }
                                if (hit >= 0) {
                                    selectedIdx = hit
                                } else if (sorted.size < 8) {
                                    val next = (sorted + CurvePoint(nx, ny)).sortedBy { it.x }
                                    selectedIdx = next.indexOfFirst { abs(it.x - nx) < 0.002f }
                                    onChangePoints(next)
                                }
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                val idx = selectedIdx
                                if (idx !in sorted.indices) return@detectDragGestures
                                val nx = (change.position.x / size.width).coerceIn(0f, 1f)
                                val ny = (1f - change.position.y / size.height).coerceIn(0f, 1f)
                                val updated = sorted.toMutableList()
                                val lockedX = when (idx) {
                                    0 -> 0f
                                    sorted.lastIndex -> 1f
                                    else -> {
                                        val minX = sorted[idx - 1].x + 0.03f
                                        val maxX = sorted[idx + 1].x - 0.03f
                                        nx.coerceIn(minX, maxX)
                                    }
                                }
                                updated[idx] = CurvePoint(lockedX, ny)
                                onChangePoints(updated)
                            }
                        )
                    }
            ) {
                val w = size.width
                val h = size.height

                // Grid 4x4
                for (i in 1..3) {
                    val f = i * 0.25f
                    drawLine(Color.White.copy(alpha = 0.08f), Offset(w * f, 0f), Offset(w * f, h), 1.5f)
                    drawLine(Color.White.copy(alpha = 0.08f), Offset(0f, h * f), Offset(w, h * f), 1.5f)
                }
                // Diagonal identity line
                drawLine(Color.White.copy(alpha = 0.14f), Offset(0f, h), Offset(w, 0f), 1.5f)

                // Spline path
                val path = Path()
                for (i in 0 until 256) {
                    val px = (i / 255f) * w
                    val py = (1f - lut256[i]) * h
                    if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }
                drawPath(path, color = Color.White, style = Stroke(width = 3.5f))

                // Control points
                sorted.forEachIndexed { idx, pt ->
                    val cx = pt.x * w
                    val cy = (1f - pt.y) * h
                    val isSel = idx == selectedIdx
                    drawCircle(
                        color = if (isSel) MonoYellow else Color.White,
                        radius = if (isSel) 9.dp.toPx() else 6.5.dp.toPx(),
                        center = Offset(cx, cy)
                    )
                    drawCircle(
                        color = Color.Black,
                        radius = if (isSel) 4.dp.toPx() else 2.5.dp.toPx(),
                        center = Offset(cx, cy)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Quick Shadow & Contrast curve sliders
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(strings.shadows, color = Color.LightGray, fontSize = 11.sp)
                    Text(
                        "${(shadowsMetric * 100).roundToInt()}",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
                Slider(
                    value = shadowsMetric,
                    onValueChange = { s ->
                        selectedIdx = -1
                        onChangePoints(CurveMath.buildToneCurveFromControls(s, contrastMetric))
                    },
                    valueRange = -1f..1f,
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = Color.White,
                        inactiveTrackColor = MonoZinc800
                    )
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(strings.contrastShort, color = Color.LightGray, fontSize = 11.sp)
                    Text(
                        "${(contrastMetric * 100).roundToInt()}",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
                Slider(
                    value = contrastMetric,
                    onValueChange = { c ->
                        selectedIdx = -1
                        onChangePoints(CurveMath.buildToneCurveFromControls(shadowsMetric, c))
                    },
                    valueRange = -1f..1f,
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = Color.White,
                        inactiveTrackColor = MonoZinc800
                    )
                )
            }
        }
    }
}
