package com.monolens.nativepro.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.dp
import com.monolens.nativepro.model.ScopeMode
import com.monolens.nativepro.model.WaveformFrame
import com.monolens.nativepro.ui.theme.MonoRed
import kotlin.math.sqrt

@Composable
fun HistogramView(
    bins: IntArray,
    modifier: Modifier = Modifier,
    showBackground: Boolean = true
) {
    val boxMod = if (showBackground) {
        modifier
            .width(108.dp)
            .height(46.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color.Black.copy(alpha = 0.55f))
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
            .padding(horizontal = 4.dp, vertical = 4.dp)
    } else {
        modifier
    }

    Box(modifier = boxMod) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (bins.isEmpty()) return@Canvas
            val maxVal = bins.maxOrNull()?.coerceAtLeast(1) ?: 1
            val w = size.width
            val h = size.height
            val step = w / (bins.size - 1).coerceAtLeast(1)

            val path = Path().apply {
                moveTo(0f, h)
                for (i in bins.indices) {
                    val norm = (bins[i].toFloat() / maxVal.toFloat()).coerceIn(0f, 1f)
                    val x = i * step
                    val y = h - (norm * h * 0.92f)
                    lineTo(x, y)
                }
                lineTo(w, h)
                close()
            }

            drawPath(
                path = path,
                color = Color.White.copy(alpha = 0.72f)
            )
        }
    }
}

@Composable
fun LumaScopeView(
    scopeMode: ScopeMode,
    histogramBins: IntArray,
    waveform: WaveformFrame,
    modifier: Modifier = Modifier
) {
    if (scopeMode == ScopeMode.HISTOGRAM) {
        HistogramView(
            bins = histogramBins,
            modifier = modifier,
            showBackground = false
        )
        return
    }

    Box(modifier = modifier) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cols = waveform.columns.coerceAtLeast(1)
            val rows = waveform.rows.coerceAtLeast(1)

            // Subtle 25 / 50 / 75% IRE guide lines
            val guideColor = Color.White.copy(alpha = 0.12f)
            for (pct in listOf(0.25f, 0.50f, 0.75f)) {
                val gy = h * (1f - pct)
                drawLine(
                    color = guideColor,
                    start = Offset(0f, gy),
                    end = Offset(w, gy),
                    strokeWidth = 1f
                )
            }

            val bins = waveform.bins
            if (bins.size < cols * rows) return@Canvas
            val maxCount = bins.maxOrNull()?.coerceAtLeast(1) ?: 1
            val cellW = w / cols.toFloat()
            val cellH = h / rows.toFloat()

            for (c in 0 until cols) {
                val x = c * cellW
                for (r in 0 until rows) {
                    val count = bins[c * rows + r]
                    if (count <= 0) continue
                    val norm = sqrt(count.toFloat() / maxCount.toFloat()).coerceIn(0.18f, 1f)
                    val y = h - ((r + 1) * cellH)
                    drawRect(
                        color = Color.White.copy(alpha = (norm * 0.92f).coerceIn(0.14f, 0.95f)),
                        topLeft = Offset(x, y),
                        size = Size(cellW * 0.92f, cellH * 0.92f)
                    )
                }
                if (c < waveform.clipColumns.size && waveform.clipColumns[c]) {
                    drawRect(
                        color = MonoRed.copy(alpha = 0.95f),
                        topLeft = Offset(x, 0f),
                        size = Size(cellW * 0.92f, (cellH * 1.1f).coerceAtLeast(2f))
                    )
                }
            }
        }
    }
}
