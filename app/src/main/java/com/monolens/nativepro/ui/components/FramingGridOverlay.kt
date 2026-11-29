package com.monolens.nativepro.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import com.monolens.nativepro.model.GridMode

@Composable
fun FramingGridOverlay(
    mode: GridMode,
    modifier: Modifier = Modifier
) {
    if (mode == GridMode.OFF) return

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val lineColor = Color.White.copy(alpha = 0.36f)
        val accentColor = Color.White.copy(alpha = 0.52f)
        val subtleColor = Color.White.copy(alpha = 0.18f)
        val dash = PathEffect.dashPathEffect(floatArrayOf(12f, 12f))

        when (mode) {
            GridMode.GRID_3X3 -> {
                val stops = listOf(1f / 3f, 2f / 3f)
                for (s in stops) {
                    drawLine(lineColor, Offset(w * s, 0f), Offset(w * s, h), strokeWidth = 2f)
                    drawLine(lineColor, Offset(0f, h * s), Offset(w, h * s), strokeWidth = 2f)
                }
            }
            GridMode.GRID_4X4 -> {
                val stops = listOf(0.25f, 0.5f, 0.75f)
                for (s in stops) {
                    val isCenter = s == 0.5f
                    val col = if (isCenter) accentColor else lineColor
                    val eff = if (isCenter) dash else null
                    drawLine(col, Offset(w * s, 0f), Offset(w * s, h), strokeWidth = 2f, pathEffect = eff)
                    drawLine(col, Offset(0f, h * s), Offset(w, h * s), strokeWidth = 2f, pathEffect = eff)
                }
            }
            GridMode.PHI -> {
                val stops = listOf(0.38197f, 0.61803f)
                for (s in stops) {
                    drawLine(lineColor, Offset(w * s, 0f), Offset(w * s, h), strokeWidth = 2f)
                    drawLine(lineColor, Offset(0f, h * s), Offset(w, h * s), strokeWidth = 2f)
                }
            }
            GridMode.DIAG -> {
                drawLine(lineColor, Offset(0f, 0f), Offset(w, h), strokeWidth = 2f)
                drawLine(lineColor, Offset(w, 0f), Offset(0f, h), strokeWidth = 2f)
                drawLine(subtleColor, Offset(w * 0.5f, 0f), Offset(w * 0.5f, h), strokeWidth = 2f, pathEffect = dash)
                drawLine(subtleColor, Offset(0f, h * 0.5f), Offset(w, h * 0.5f), strokeWidth = 2f, pathEffect = dash)
            }
            GridMode.OFF -> Unit
        }
    }
}
