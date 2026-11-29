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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.dp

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
