package com.monolens.nativepro.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.monolens.nativepro.model.FocusMode
import com.monolens.nativepro.ui.theme.MonoYellow
import com.monolens.nativepro.viewmodel.FocusReticleState
import kotlin.math.roundToInt

@Composable
fun FocusReticleOverlay(
    reticle: FocusReticleState?,
    focusMode: FocusMode,
    trackLabel: String,
    modifier: Modifier = Modifier
) {
    if (reticle == null) return

    val isHighlighted = focusMode == FocusMode.SINGLE_SHOT || reticle.tracking
    val color = if (isHighlighted) MonoYellow else Color.White

    val scale by animateFloatAsState(
        targetValue = if (reticle.working) 1.24f else 1.0f,
        animationSpec = tween(durationMillis = 220),
        label = "reticleScale"
    )

    val pulseTransition = rememberInfiniteTransition(label = "trackPulse")
    val pulseProgress by pulseTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1100, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulseVal"
    )

    val density = LocalDensity.current
    val reticleDp = 64.dp
    val halfPx = with(density) { (reticleDp / 2).toPx() }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val wPx = with(density) { maxWidth.toPx() }
        val hPx = with(density) { maxHeight.toPx() }
        val cx = wPx * reticle.xNorm
        val cy = hPx * reticle.yNorm

        Box(
            modifier = Modifier
                .offset { IntOffset((cx - halfPx).roundToInt(), (cy - halfPx).roundToInt()) }
                .size(reticleDp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val radius = (size.minDimension * 0.44f) * scale
                val center = Offset(size.width / 2f, size.height / 2f)

                if (reticle.tracking && !reticle.working) {
                    val pulseR = radius + 6.dp.toPx() * pulseProgress
                    drawCircle(
                        color = MonoYellow.copy(alpha = (1f - pulseProgress) * 0.45f),
                        radius = pulseR,
                        center = center,
                        style = Stroke(width = 1.5.dp.toPx())
                    )
                }

                drawCircle(
                    color = color.copy(alpha = 0.92f),
                    radius = radius,
                    center = center,
                    style = Stroke(width = 2.dp.toPx())
                )
                drawCircle(
                    color = color,
                    radius = 3.dp.toPx(),
                    center = center
                )

                val tick = 7.dp.toPx()
                val tickColor = MonoYellow.copy(alpha = 0.9f)
                drawLine(tickColor, Offset(center.x - radius, center.y), Offset(center.x - radius + tick, center.y), strokeWidth = 2.dp.toPx())
                drawLine(tickColor, Offset(center.x + radius - tick, center.y), Offset(center.x + radius, center.y), strokeWidth = 2.dp.toPx())
                drawLine(tickColor, Offset(center.x, center.y - radius), Offset(center.x, center.y - radius + tick), strokeWidth = 2.dp.toPx())
                drawLine(tickColor, Offset(center.x, center.y + radius - tick), Offset(center.x, center.y + radius), strokeWidth = 2.dp.toPx())
            }

            if (reticle.tracking && !reticle.working) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .offset(y = 14.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color.Black.copy(alpha = 0.65f))
                        .border(1.dp, MonoYellow.copy(alpha = 0.45f), RoundedCornerShape(50))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(4.dp)
                            .clip(CircleShape)
                            .background(MonoYellow)
                    )
                    Text(
                        text = trackLabel,
                        color = MonoYellow,
                        fontSize = 9.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}
