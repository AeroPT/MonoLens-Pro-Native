package com.monolens.nativepro.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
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
    onInteractingChange: (Boolean) -> Unit = {},
    transparentMode: Boolean = false,
    modifier: Modifier = Modifier
) {
    var selectedIdx by remember { mutableIntStateOf(-1) }
    var isDraggingPoint by remember { mutableStateOf(false) }

    val sorted = remember(points) { points.sortedBy { it.x } }
    val lut256 = remember(sorted) { CurveMath.getCurveLut256(sorted) }
    val (shadowsMetric, contrastMetric) = remember(lut256) { CurveMath.estimateToneMetricsFromLut(lut256) }

    val shadowsInteraction = remember { MutableInteractionSource() }
    val contrastInteraction = remember { MutableInteractionSource() }
    val shadowsPressed by shadowsInteraction.collectIsPressedAsState()
    val shadowsDragged by shadowsInteraction.collectIsDraggedAsState()
    val contrastPressed by contrastInteraction.collectIsPressedAsState()
    val contrastDragged by contrastInteraction.collectIsDraggedAsState()
    val shadowsActive = shadowsPressed || shadowsDragged
    val contrastActive = contrastPressed || contrastDragged

    var lockedContrastForShadowsDrag by remember { mutableStateOf<Float?>(null) }
    var lockedShadowsForContrastDrag by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(shadowsActive) {
        lockedContrastForShadowsDrag = if (shadowsActive) contrastMetric else null
    }
    LaunchedEffect(contrastActive) {
        lockedShadowsForContrastDrag = if (contrastActive) shadowsMetric else null
    }

    val isInteracting = isDraggingPoint || shadowsActive || contrastActive
    val latestOnInteractingChange by rememberUpdatedState(onInteractingChange)
    LaunchedEffect(isInteracting) {
        latestOnInteractingChange(isInteracting)
    }
    DisposableEffect(Unit) {
        onDispose { latestOnInteractingChange(false) }
    }

    val latestSorted by rememberUpdatedState(sorted)
    val latestOnChangePoints by rememberUpdatedState(onChangePoints)
    val density = LocalDensity.current
    val splinePath = remember { Path() }

    val isTransparent = transparentMode || isInteracting
    val nonActiveAlpha by animateFloatAsState(
        targetValue = if (isTransparent) 0.12f else 1f,
        animationSpec = tween(90),
        label = "curvesChromeAlpha"
    )
    val graphBgAlpha by animateFloatAsState(
        targetValue = if (isTransparent) 0.08f else 1f,
        animationSpec = tween(90),
        label = "curvesGraphBgAlpha"
    )
    val graphContentAlpha by animateFloatAsState(
        targetValue = if (isTransparent && !isDraggingPoint) 0.14f else 1f,
        animationSpec = tween(90),
        label = "curvesGraphContentAlpha"
    )
    val histAlpha by animateFloatAsState(
        targetValue = if (isTransparent) 0.12f else 1f,
        animationSpec = tween(90),
        label = "curvesHistAlpha"
    )
    val shadowsRowAlpha by animateFloatAsState(
        targetValue = if (isTransparent && !shadowsActive) 0.12f else 1f,
        animationSpec = tween(90),
        label = "curvesShadowsAlpha"
    )
    val contrastRowAlpha by animateFloatAsState(
        targetValue = if (isTransparent && !contrastActive) 0.12f else 1f,
        animationSpec = tween(90),
        label = "curvesContrastAlpha"
    )

    Column(modifier = modifier.fillMaxWidth()) {
        // Preset pills + Remove / Reset
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { alpha = nonActiveAlpha },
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
                .background(MonoZinc950.copy(alpha = graphBgAlpha))
                .border(
                    1.dp,
                    Color.White.copy(alpha = if (isTransparent) 0.18f else 0.12f),
                    RoundedCornerShape(12.dp)
                )
        ) {
            if (histogramBins != null) {
                HistogramView(
                    bins = histogramBins,
                    showBackground = false,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(4.dp)
                        .graphicsLayer { alpha = histAlpha }
                )
            }

            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = graphContentAlpha }
                    .pointerInput(Unit) {
                        val hitRadiusPx = with(density) { 30.dp.toPx() }
                        val touchSlopPx = viewConfiguration.touchSlop
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val h = size.height.toFloat().coerceAtLeast(1f)
                            val startSorted = latestSorted
                            if (startSorted.isEmpty()) return@awaitEachGesture

                            var closestIdx = -1
                            var closestDist = Float.MAX_VALUE
                            for (i in startSorted.indices) {
                                val pt = startSorted[i]
                                val px = pt.x * w
                                val py = (1f - pt.y) * h
                                val d = hypot(px - down.position.x, py - down.position.y)
                                if (d <= hitRadiusPx && d < closestDist) {
                                    closestDist = d
                                    closestIdx = i
                                }
                            }

                            if (closestIdx >= 0) {
                                down.consume()
                                selectedIdx = closestIdx
                                isDraggingPoint = true

                                val working = startSorted.toMutableList()
                                val startPt = working[closestIdx]
                                val minX = if (closestIdx == 0) 0f else (working[closestIdx - 1].x + 0.03f)
                                val maxX = if (closestIdx == working.lastIndex) 1f else (working[closestIdx + 1].x - 0.03f)
                                val startPos = down.position
                                var lastX = startPt.x
                                var lastY = startPt.y

                                try {
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id }
                                            ?: event.changes.firstOrNull()
                                            ?: break
                                        if (!change.pressed) {
                                            change.consume()
                                            break
                                        }
                                        change.consume()
                                        val dx = (change.position.x - startPos.x) / w
                                        val dy = -(change.position.y - startPos.y) / h
                                        val nx = when (closestIdx) {
                                            0 -> 0f
                                            working.lastIndex -> 1f
                                            else -> (startPt.x + dx).coerceIn(minX, maxX)
                                        }
                                        val ny = (startPt.y + dy).coerceIn(0f, 1f)
                                        if (abs(nx - lastX) > 0.0002f || abs(ny - lastY) > 0.0002f) {
                                            lastX = nx
                                            lastY = ny
                                            working[closestIdx] = CurvePoint(nx, ny)
                                            latestOnChangePoints(working.toList())
                                        }
                                    }
                                } finally {
                                    isDraggingPoint = false
                                }
                            } else {
                                val startPos = down.position
                                var movedPastSlop = false
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id }
                                        ?: event.changes.firstOrNull()
                                        ?: break
                                    val dist = hypot(change.position.x - startPos.x, change.position.y - startPos.y)
                                    if (!change.pressed) {
                                        if (!movedPastSlop && startSorted.size < 8) {
                                            val nx = (startPos.x / w).coerceIn(0.03f, 0.97f)
                                            val ny = (1f - startPos.y / h).coerceIn(0f, 1f)
                                            val tooClose = startSorted.any { abs(it.x - nx) < 0.025f }
                                            if (!tooClose) {
                                                val next = (startSorted + CurvePoint(nx, ny)).sortedBy { it.x }
                                                selectedIdx = next.indexOfFirst { abs(it.x - nx) < 0.001f }
                                                latestOnChangePoints(next)
                                            }
                                        }
                                        break
                                    }
                                    if (!movedPastSlop && dist > touchSlopPx) {
                                        movedPastSlop = true
                                    }
                                }
                            }
                        }
                    }
            ) {
                val w = size.width
                val h = size.height

                // Grid 4x4
                val gridAlpha = if (isTransparent) 0.14f else 0.08f
                for (i in 1..3) {
                    val f = i * 0.25f
                    drawLine(Color.White.copy(alpha = gridAlpha), Offset(w * f, 0f), Offset(w * f, h), 1.5f)
                    drawLine(Color.White.copy(alpha = gridAlpha), Offset(0f, h * f), Offset(w, h * f), 1.5f)
                }
                // Diagonal identity line
                drawLine(Color.White.copy(alpha = if (isTransparent) 0.20f else 0.14f), Offset(0f, h), Offset(w, 0f), 1.5f)

                // Spline path (reused Path object, subtle dark halo when preview is visible underneath)
                splinePath.reset()
                for (i in 0 until 256) {
                    val px = (i / 255f) * w
                    val py = (1f - lut256[i]) * h
                    if (i == 0) splinePath.moveTo(px, py) else splinePath.lineTo(px, py)
                }
                if (isTransparent) {
                    drawPath(
                        splinePath,
                        color = Color.Black.copy(alpha = 0.55f),
                        style = Stroke(width = 6f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }
                drawPath(
                    splinePath,
                    color = Color.White,
                    style = Stroke(width = 3.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )

                // Control points
                sorted.forEachIndexed { idx, pt ->
                    val cx = pt.x * w
                    val cy = (1f - pt.y) * h
                    val isSel = idx == selectedIdx
                    if (isSel && isDraggingPoint) {
                        drawLine(MonoYellow.copy(alpha = 0.35f), Offset(cx, 0f), Offset(cx, h), 1.5f)
                        drawLine(MonoYellow.copy(alpha = 0.35f), Offset(0f, cy), Offset(w, cy), 1.5f)
                        drawCircle(
                            color = MonoYellow.copy(alpha = 0.25f),
                            radius = 15.dp.toPx(),
                            center = Offset(cx, cy)
                        )
                    }
                    drawCircle(
                        color = Color.Black.copy(alpha = 0.55f),
                        radius = (if (isSel) 10.dp else 7.5.dp).toPx(),
                        center = Offset(cx, cy)
                    )
                    drawCircle(
                        color = if (isSel) MonoYellow else Color.White,
                        radius = (if (isSel) 8.5.dp else 6.dp).toPx(),
                        center = Offset(cx, cy)
                    )
                    drawCircle(
                        color = Color.Black,
                        radius = (if (isSel) 3.5.dp else 2.2.dp).toPx(),
                        center = Offset(cx, cy)
                    )
                }
            }

            // Live coordinate badge while dragging a point
            if (isDraggingPoint && selectedIdx in sorted.indices) {
                val pt = sorted[selectedIdx]
                val inVal = (pt.x * 255f).roundToInt().coerceIn(0, 255)
                val outVal = (pt.y * 255f).roundToInt().coerceIn(0, 255)
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.65f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "$inVal → $outVal",
                        color = MonoYellow,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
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
            Column(
                modifier = Modifier
                    .weight(1f)
                    .graphicsLayer { alpha = shadowsRowAlpha }
            ) {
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
                        val baseC = lockedContrastForShadowsDrag ?: contrastMetric
                        onChangePoints(CurveMath.buildToneCurveFromControls(s, baseC))
                    },
                    valueRange = -1f..1f,
                    interactionSource = shadowsInteraction,
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = if (isTransparent && shadowsActive) Color.White.copy(alpha = 0.45f) else Color.White,
                        inactiveTrackColor = if (isTransparent && shadowsActive) Color.White.copy(alpha = 0.14f) else MonoZinc800
                    )
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .graphicsLayer { alpha = contrastRowAlpha }
            ) {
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
                        val baseS = lockedShadowsForContrastDrag ?: shadowsMetric
                        onChangePoints(CurveMath.buildToneCurveFromControls(baseS, c))
                    },
                    valueRange = -1f..1f,
                    interactionSource = contrastInteraction,
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = if (isTransparent && contrastActive) Color.White.copy(alpha = 0.45f) else Color.White,
                        inactiveTrackColor = if (isTransparent && contrastActive) Color.White.copy(alpha = 0.14f) else MonoZinc800
                    )
                )
            }
        }
    }
}
