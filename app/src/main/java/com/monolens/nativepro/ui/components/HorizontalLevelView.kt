package com.monolens.nativepro.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.monolens.nativepro.ui.theme.MonoEmerald
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun HorizontalLevelView(
    rollDegrees: Float,
    modifier: Modifier = Modifier
) {
    val isLevel = abs(rollDegrees) < 1.1f
    val activeColor = if (isLevel) MonoEmerald else Color.White.copy(alpha = 0.78f)
    val refColor = if (isLevel) MonoEmerald.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.42f)

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width * 0.5f
            val cy = size.height * 0.5f
            val refHalf = 102.dp.toPx()
            val gap = 18.dp.toPx()
            val outerStart = refHalf + 6.dp.toPx()
            val outerEnd = refHalf + 26.dp.toPx()
            val endTickHalf = 4.dp.toPx()
            val refStroke = if (isLevel) 3f else 2.2f

            // Fixed outer horizon reference ticks
            drawLine(
                color = refColor,
                start = Offset(cx - outerEnd, cy),
                end = Offset(cx - outerStart, cy),
                strokeWidth = refStroke,
                cap = StrokeCap.Round
            )
            drawLine(
                color = refColor,
                start = Offset(cx - outerStart, cy - endTickHalf),
                end = Offset(cx - outerStart, cy + endTickHalf),
                strokeWidth = refStroke,
                cap = StrokeCap.Round
            )

            drawLine(
                color = refColor,
                start = Offset(cx + outerStart, cy),
                end = Offset(cx + outerEnd, cy),
                strokeWidth = refStroke,
                cap = StrokeCap.Round
            )
            drawLine(
                color = refColor,
                start = Offset(cx + outerStart, cy - endTickHalf),
                end = Offset(cx + outerStart, cy + endTickHalf),
                strokeWidth = refStroke,
                cap = StrokeCap.Round
            )

            // Long rotating artificial horizon bar
            rotate(degrees = -rollDegrees, pivot = Offset(cx, cy)) {
                val barStroke = if (isLevel) 4f else 2.8f
                drawLine(
                    color = activeColor,
                    start = Offset(cx - refHalf, cy),
                    end = Offset(cx - gap, cy),
                    strokeWidth = barStroke,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = activeColor,
                    start = Offset(cx + gap, cy),
                    end = Offset(cx + refHalf, cy),
                    strokeWidth = barStroke,
                    cap = StrokeCap.Round
                )
                drawCircle(
                    color = activeColor,
                    radius = 3.5.dp.toPx(),
                    center = Offset(cx, cy)
                )
            }
        }

        if (!isLevel && abs(rollDegrees) > 1.2f) {
            Text(
                text = "${rollDegrees.roundToInt()}°",
                color = Color.White.copy(alpha = 0.85f),
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .padding(top = 34.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.45f))
                    .padding(horizontal = 7.dp, vertical = 2.dp)
            )
        }
    }
}
