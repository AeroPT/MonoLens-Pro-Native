package com.monolens.nativepro.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.monolens.nativepro.model.LensOption
import com.monolens.nativepro.ui.theme.MonoYellow
import com.monolens.nativepro.ui.theme.MonoZinc900
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

@Composable
fun LogarithmicZoomBar(
    lens: LensOption,
    allLenses: List<LensOption>,
    zoom: Float,
    onZoomChange: (Float) -> Unit,
    onResetZoom: () -> Unit,
    onSelectLens: (LensOption) -> Unit,
    onHapticTick: () -> Unit,
    onToggleMode: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var showMmOnRuler by remember { mutableStateOf(false) }

    val presetStops = remember(lens.cameraId, lens.minZoom, lens.maxZoom, lens.physicalTeleZoom, lens.isFront) {
        buildPresetStops(lens)
    }
    val rulerStops = remember(lens.cameraId, lens.minZoom, lens.maxZoom, lens.physicalTeleZoom, lens.isFront) {
        buildRulerStops(lens)
    }

    val currentZoom by rememberUpdatedState(zoom)
    val isClean = isCleanOpticalOrCrop(zoom, lens)
    val eqMm = (lens.baseFocalMm35 * zoom).roundToInt()

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Row 1: Smart Focal Presets + Live Optical/Focal Readout
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (onToggleMode != null) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(MonoYellow)
                            .clickable {
                                onHapticTick()
                                onToggleMode()
                            }
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "ZOOM",
                            color = Color.Black,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                presetStops.forEach { stop ->
                    val tol = maxOf(0.06f, stop * 0.10f)
                    val isSelected = abs(zoom - stop) <= tol &&
                        presetStops.minByOrNull { abs(zoom - it) } == stop
                    val label = if (showMmOnRuler) {
                        "${(lens.baseFocalMm35 * stop).roundToInt()}mm"
                    } else {
                        formatZoomLabel(stop)
                    }
                    ZoomPresetChip(
                        label = label,
                        selected = isSelected,
                        onClick = {
                            onHapticTick()
                            onZoomChange(stop)
                        }
                    )
                }

                // Additional distinct back physical lenses if exposed directly
                val backLenses = allLenses.filter { !it.isFront }
                if (backLenses.size > 1) {
                    backLenses.forEach { other ->
                        if (other.cameraId != lens.cameraId && other.isUltraWide && lens.minZoom >= 0.95f) {
                            ZoomPresetChip(
                                label = other.label,
                                selected = false,
                                onClick = {
                                    onHapticTick()
                                    onSelectLens(other)
                                }
                            )
                        }
                    }
                }
            }

            // Live Zoom + 35mm Equivalent Pill (tap to toggle ruler units; double-tap resets to 1x)
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(MonoZinc900.copy(alpha = 0.88f))
                    .border(
                        width = 1.dp,
                        color = if (isClean) MonoYellow.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.2f),
                        shape = RoundedCornerShape(50)
                    )
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = {
                                showMmOnRuler = !showMmOnRuler
                                onHapticTick()
                            },
                            onDoubleTap = { onResetZoom() }
                        )
                    }
                    .padding(horizontal = 9.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = if (showMmOnRuler) {
                        "${eqMm}mm · ${formatZoomExact(zoom)}"
                    } else {
                        "${formatZoomExact(zoom)} · ${eqMm}mm"
                    },
                    color = if (isClean) MonoYellow else Color.White,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold
                )
                if (!isClean) {
                    Text(
                        text = "DIG",
                        color = Color.White.copy(alpha = 0.65f),
                        fontSize = 9.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // Row 2: Logarithmic Sliding Ruler / Dial
        LogarithmicRulerTrack(
            lens = lens,
            zoom = zoom,
            rulerStops = rulerStops,
            showMm = showMmOnRuler,
            getLatestZoom = { currentZoom },
            onZoomChange = onZoomChange,
            onResetZoom = onResetZoom,
            onHapticTick = onHapticTick
        )
    }
}

@Composable
private fun LogarithmicRulerTrack(
    lens: LensOption,
    zoom: Float,
    rulerStops: List<Float>,
    showMm: Boolean,
    getLatestZoom: () -> Float,
    onZoomChange: (Float) -> Unit,
    onResetZoom: () -> Unit,
    onHapticTick: () -> Unit
) {
    val density = LocalDensity.current
    val pxPerOctave = with(density) { 96.dp.toPx() }
    val textMeasurer = rememberTextMeasurer()

    val majorLabels = remember(rulerStops, showMm, lens.baseFocalMm35) {
        val style = TextStyle(
            fontSize = 9.5.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold
        )
        rulerStops.associateWith { stop ->
            val txt = if (showMm) {
                "${(lens.baseFocalMm35 * stop).roundToInt()}"
            } else {
                formatZoomLabel(stop)
            }
            textMeasurer.measure(text = txt, style = style)
        }
    }

    var rawDragZoom by remember(lens.cameraId) { mutableFloatStateOf(zoom) }
    var lastSnappedStop by remember(lens.cameraId) { mutableStateOf<Float?>(null) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(38.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MonoZinc900.copy(alpha = 0.72f))
            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
            .clipToBounds()
            .pointerInput(lens.cameraId, rulerStops) {
                detectTapGestures(
                    onDoubleTap = {
                        onHapticTick()
                        onResetZoom()
                    }
                )
            }
            .pointerInput(lens.cameraId, rulerStops) {
                detectHorizontalDragGestures(
                    onDragStart = {
                        rawDragZoom = getLatestZoom()
                        lastSnappedStop = rulerStops.firstOrNull { stop ->
                            abs(ln((rawDragZoom / stop).toDouble())) < 0.03
                        }
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        val deltaOctaves = -dragAmount / pxPerOctave
                        rawDragZoom = (rawDragZoom * 2f.pow(deltaOctaves))
                            .coerceIn(lens.minZoom, lens.maxZoom)

                        val snapTarget = rulerStops.firstOrNull { stop ->
                            abs(ln((rawDragZoom / stop).toDouble())) < 0.032
                        }
                        val nextZoom = (snapTarget ?: rawDragZoom).coerceIn(lens.minZoom, lens.maxZoom)
                        if (snapTarget != null && snapTarget != lastSnappedStop) {
                            lastSnappedStop = snapTarget
                            onHapticTick()
                        } else if (snapTarget == null) {
                            lastSnappedStop = null
                        }
                        onZoomChange(nextZoom)
                    }
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cx = w * 0.5f
            val log2Current = ln(zoom.toDouble()) / LN2
            val minLog2 = ln(lens.minZoom.toDouble()) / LN2
            val maxLog2 = ln(lens.maxZoom.toDouble()) / LN2

            // Minor subdivision ticks every 0.25 octaves (~19% zoom step)
            val minorStepOct = 0.20
            var oct = kotlin.math.floor(minLog2 / minorStepOct) * minorStepOct
            while (oct <= maxLog2 + 0.001) {
                if (oct >= minLog2 - 0.001) {
                    val x = cx + ((oct - log2Current) * pxPerOctave).toFloat()
                    if (x in -8f..(w + 8f)) {
                        val zAtTick = 2.0.pow(oct).toFloat()
                        val cleanTick = isCleanOpticalOrCrop(zAtTick, lens)
                        val distAlpha = (1f - (abs(x - cx) / (w * 0.56f))).coerceIn(0.12f, 1f)
                        val tickAlpha = distAlpha * (if (cleanTick) 0.36f else 0.16f)
                        drawLine(
                            color = Color.White.copy(alpha = tickAlpha),
                            start = Offset(x, h - 11.dp.toPx()),
                            end = Offset(x, h - 4.dp.toPx()),
                            strokeWidth = 1.2.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }
                }
                oct += minorStepOct
            }

            // Major milestone ticks + labels
            for (stop in rulerStops) {
                val stopLog2 = ln(stop.toDouble()) / LN2
                val x = cx + ((stopLog2 - log2Current) * pxPerOctave).toFloat()
                if (x !in -36f..(w + 36f)) continue

                val cleanStop = isCleanOpticalOrCrop(stop, lens)
                val distAlpha = (1f - (abs(x - cx) / (w * 0.58f))).coerceIn(0.15f, 1f)
                val isAtCenter = abs(x - cx) < 6.dp.toPx()

                val tickColor = when {
                    isAtCenter -> MonoYellow
                    cleanStop -> Color.White.copy(alpha = 0.85f * distAlpha)
                    else -> Color.White.copy(alpha = 0.42f * distAlpha)
                }

                drawLine(
                    color = tickColor,
                    start = Offset(x, h - 15.dp.toPx()),
                    end = Offset(x, h - 3.dp.toPx()),
                    strokeWidth = if (isAtCenter) 2.dp.toPx() else 1.5.dp.toPx(),
                    cap = StrokeCap.Round
                )

                val layout = majorLabels[stop]
                if (layout != null) {
                    val labelX = (x - layout.size.width * 0.5f)
                    val labelY = 4.dp.toPx()
                    drawText(
                        textLayoutResult = layout,
                        color = tickColor,
                        topLeft = Offset(labelX, labelY)
                    )
                }
            }

            // Fixed Center Needle & Pointer Triangle
            drawLine(
                color = MonoYellow,
                start = Offset(cx, 3.dp.toPx()),
                end = Offset(cx, h - 2.dp.toPx()),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )
            val triHalf = 4.dp.toPx()
            val triPath = Path().apply {
                moveTo(cx - triHalf, 0f)
                lineTo(cx + triHalf, 0f)
                lineTo(cx, 5.dp.toPx())
                close()
            }
            drawPath(path = triPath, color = MonoYellow)
        }

        // Subtle left & right edge fade
        Spacer(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxWidth(0.12f)
                .height(38.dp)
                .background(
                    Brush.horizontalGradient(
                        listOf(MonoZinc900.copy(alpha = 0.92f), Color.Transparent)
                    )
                )
        )
        Spacer(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxWidth(0.12f)
                .height(38.dp)
                .background(
                    Brush.horizontalGradient(
                        listOf(Color.Transparent, MonoZinc900.copy(alpha = 0.92f))
                    )
                )
        )
    }
}

@Composable
internal fun ZoomPresetChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) MonoYellow else MonoZinc900.copy(alpha = 0.85f))
            .border(
                width = 1.dp,
                color = if (selected) MonoYellow else Color.White.copy(alpha = 0.18f),
                shape = RoundedCornerShape(50)
            )
            .clickable { onClick() }
            .padding(horizontal = 9.dp, vertical = 4.dp)
    ) {
        Text(
            text = label,
            color = if (selected) Color.Black else Color.White,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold
        )
    }
}

private const val LN2 = 0.6931471805599453

private fun buildPresetStops(lens: LensOption): List<Float> {
    val stops = mutableListOf<Float>()
    if (!lens.isFront && lens.minZoom < 0.95f) {
        stops.add(lens.minZoom)
    }
    stops.add(1.0f.coerceIn(lens.minZoom, lens.maxZoom))
    if (!lens.isFront) {
        if (lens.maxZoom >= 1.98f) {
            stops.add(2.0f)
        }
        val tele = lens.physicalTeleZoom
        if (tele != null && tele <= lens.maxZoom + 0.05f) {
            stops.add(tele.coerceAtMost(lens.maxZoom))
            val teleCrop = tele * 2f
            if (teleCrop <= lens.maxZoom + 0.05f) {
                stops.add(teleCrop.coerceAtMost(lens.maxZoom))
            }
        } else if (lens.maxZoom >= 4.95f) {
            stops.add(5.0f)
        } else if (lens.maxZoom >= 3.95f) {
            stops.add(4.0f)
        }
    }
    return stops.distinctBy { (it * 10f).roundToInt() }.sorted()
}

private fun buildRulerStops(lens: LensOption): List<Float> {
    val priority = mutableListOf<Float>()
    if (lens.minZoom < 0.95f) priority.add(lens.minZoom)
    priority.add(1.0f.coerceIn(lens.minZoom, lens.maxZoom))
    if (!lens.isFront && lens.maxZoom >= 1.98f) priority.add(2.0f)
    lens.physicalTeleZoom?.let { tele ->
        if (tele <= lens.maxZoom + 0.05f) priority.add(tele.coerceAtMost(lens.maxZoom))
        val tele2x = tele * 2f
        if (tele2x <= lens.maxZoom + 0.05f) priority.add(tele2x.coerceAtMost(lens.maxZoom))
    }
    priority.add(lens.maxZoom)

    val secondary = listOf(1.5f, 3.0f, 4.0f, 5.0f, 8.0f, 10.0f, 15.0f, 20.0f, 30.0f)
        .filter { it in (lens.minZoom + 0.05f)..(lens.maxZoom - 0.05f) }

    val chosen = mutableListOf<Float>()
    for (p in priority) {
        if (chosen.none { abs(ln((p / it).toDouble())) < 0.14 }) {
            chosen.add(p)
        }
    }
    for (s in secondary) {
        if (chosen.none { abs(ln((s / it).toDouble())) < 0.18 }) {
            chosen.add(s)
        }
    }
    return chosen.sorted()
}

private fun isCleanOpticalOrCrop(zoom: Float, lens: LensOption): Boolean {
    if (lens.isFront) return zoom <= 1.05f
    if (zoom <= 2.08f) return true
    val tele = lens.physicalTeleZoom
    if (tele != null && zoom >= tele * 0.95f && zoom <= tele * 2.08f) {
        return true
    }
    return false
}

private fun formatZoomLabel(z: Float): String {
    val roundedInt = z.roundToInt()
    return if (abs(z - roundedInt) < 0.06f && z >= 0.95f) {
        "${roundedInt}×"
    } else {
        String.format(Locale.US, "%.1f×", z)
    }
}

private fun formatZoomExact(z: Float): String =
    String.format(Locale.US, "%.1f×", z)
