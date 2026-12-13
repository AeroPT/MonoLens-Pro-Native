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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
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
import com.monolens.nativepro.ui.theme.MonoYellow
import com.monolens.nativepro.ui.theme.MonoZinc900
import java.util.Locale
import kotlin.math.abs

enum class BottomBarMode {
    ZOOM, EV
}

@Composable
fun EvSliderBar(
    ev: Float,
    onEvChange: (Float) -> Unit,
    onResetEv: () -> Unit,
    onToggleMode: () -> Unit,
    onHapticTick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val presetStops = listOf(-2.0f, -1.0f, 0.0f, 1.0f, 2.0f)
    val currentEv by rememberUpdatedState(ev)
    val isZero = abs(ev) < 0.01f

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Row 1: Mode Toggle Chip [ EV ] + EV Presets + Live EV Readout Pill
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
                // Mode Toggle Chip [ EV ] -> switches back to ZOOM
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
                        text = "EV",
                        color = Color.Black,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                }

                presetStops.forEach { stop ->
                    val isSelected = abs(ev - stop) <= 0.08f
                    val sign = if (stop > 0f) "+" else ""
                    val label = String.format(Locale.US, "%s%.1f", sign, stop)
                    ZoomPresetChip(
                        label = label,
                        selected = isSelected,
                        onClick = {
                            onHapticTick()
                            onEvChange(stop)
                        }
                    )
                }
            }

            // Live EV Pill (tap or double-tap resets to 0)
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(MonoZinc900.copy(alpha = 0.88f))
                    .border(
                        width = 1.dp,
                        color = if (!isZero) MonoYellow.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.2f),
                        shape = RoundedCornerShape(50)
                    )
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = {
                                onHapticTick()
                                onResetEv()
                            },
                            onDoubleTap = { onResetEv() }
                        )
                    }
                    .padding(horizontal = 9.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                val sign = if (ev > 0f) "+" else ""
                Text(
                    text = String.format(Locale.US, "%s%.1f EV", sign, ev),
                    color = if (!isZero) MonoYellow else Color.White,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Row 2: Sliding Ruler Track for EV (-2.0 to +2.0)
        EvRulerTrack(
            ev = ev,
            getLatestEv = { currentEv },
            onEvChange = onEvChange,
            onResetEv = onResetEv,
            onHapticTick = onHapticTick
        )
    }
}

@Composable
private fun EvRulerTrack(
    ev: Float,
    getLatestEv: () -> Float,
    onEvChange: (Float) -> Unit,
    onResetEv: () -> Unit,
    onHapticTick: () -> Unit
) {
    val density = LocalDensity.current
    val pxPerUnit = with(density) { 70.dp.toPx() }
    val textMeasurer = rememberTextMeasurer()

    var dragOffset by remember { mutableFloatStateOf(0f) }

    val majorLabels = remember {
        val style = TextStyle(
            fontSize = 9.5.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            color = Color.LightGray
        )
        listOf(-2.0f, -1.0f, 0.0f, 1.0f, 2.0f).associateWith { stop ->
            val sign = if (stop > 0f) "+" else ""
            textMeasurer.measure(String.format(Locale.US, "%s%.1f", sign, stop), style)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(38.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MonoZinc900.copy(alpha = 0.88f))
            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(10.dp))
            .clipToBounds()
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { dragOffset = 0f },
                    onDragEnd = { dragOffset = 0f },
                    onHorizontalDrag = { _, delta ->
                        dragOffset += delta
                        val unitDelta = -delta / pxPerUnit * 0.75f
                        val cur = getLatestEv()
                        val next = (cur + unitDelta).coerceIn(-2.0f, 2.0f)
                        if (abs(next - cur) >= 0.02f) {
                            onHapticTick()
                            onEvChange(next)
                        }
                    }
                )
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { pos ->
                        val centerX = size.width / 2f
                        val offsetX = pos.x - centerX
                        val unitDelta = offsetX / pxPerUnit * 0.8f
                        val cur = getLatestEv()
                        val next = (cur + unitDelta).coerceIn(-2.0f, 2.0f)
                        onHapticTick()
                        onEvChange(next)
                    },
                    onDoubleTap = { onResetEv() }
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val centerX = w / 2f

            val currentEv = getLatestEv()

            var v = -2.0f
            while (v <= 2.001f) {
                val offsetUnits = v - currentEv
                val x = centerX + offsetUnits * pxPerUnit

                if (x >= -20f && x <= w + 20f) {
                    val isMajor = abs(v % 1.0f) < 0.01f
                    val isZeroTick = abs(v) < 0.01f
                    val tickHeight = if (isMajor) 14.dp.toPx() else 8.dp.toPx()
                    val strokeW = if (isZeroTick) 2.5.dp.toPx() else if (isMajor) 1.5.dp.toPx() else 1.dp.toPx()
                    val color = if (isZeroTick) MonoYellow else Color.White.copy(alpha = if (isMajor) 0.65f else 0.3f)

                    drawLine(
                        color = color,
                        start = Offset(x, h - tickHeight),
                        end = Offset(x, h - 3.dp.toPx()),
                        strokeWidth = strokeW,
                        cap = StrokeCap.Round
                    )

                    if (isMajor) {
                        val layoutResult = majorLabels[v]
                        if (layoutResult != null) {
                            val textX = x - layoutResult.size.width / 2f
                            val textY = 4.dp.toPx()
                            drawText(layoutResult, topLeft = Offset(textX, textY))
                        }
                    }
                }
                v += 0.25f
            }

            // Center needle indicator
            drawLine(
                color = MonoYellow,
                start = Offset(centerX, 0f),
                end = Offset(centerX, h),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
    }
}
