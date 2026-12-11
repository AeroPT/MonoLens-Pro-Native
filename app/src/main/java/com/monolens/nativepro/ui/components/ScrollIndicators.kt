package com.monolens.nativepro.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.sharp.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.monolens.nativepro.ui.theme.MonoYellow
import com.monolens.nativepro.ui.theme.MonoZinc900

fun Modifier.drawVerticalScrollbar(
    scrollState: ScrollState,
    width: Dp = 4.dp,
    color: Color = MonoYellow,
    alpha: Float = 0.85f
): Modifier = this.drawWithContent {
    drawContent()

    val totalHeight = scrollState.maxValue + size.height
    if (scrollState.maxValue > 0 && totalHeight > size.height && size.height > 0f) {
        val scrollFraction = scrollState.value.toFloat() / scrollState.maxValue.toFloat()
        val thumbHeight = (size.height * (size.height / totalHeight)).coerceAtLeast(28.dp.toPx())
        val thumbOffsetY = scrollFraction * (size.height - thumbHeight)

        val strokeWidth = width.toPx()
        val x = size.width - strokeWidth / 2f - 2.dp.toPx()

        drawLine(
            color = color.copy(alpha = alpha),
            start = Offset(x, thumbOffsetY),
            end = Offset(x, thumbOffsetY + thumbHeight),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )
    }
}

@Composable
fun ScrollableMenuContainer(
    scrollState: ScrollState,
    modifier: Modifier = Modifier,
    containerColor: Color = MonoZinc900,
    showScrollHintPill: Boolean = true,
    content: @Composable BoxScope.() -> Unit
) {
    Box(modifier = modifier) {
        // Scrollable Content with drawVerticalScrollbar on outer boundary and 14dp inner right padding so text/percentages never touch the scrollbar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .drawVerticalScrollbar(scrollState)
                .padding(end = 14.dp)
                .verticalScroll(scrollState),
            content = content
        )

        // Top Gradient Fade when scrolled down
        AnimatedVisibility(
            visible = scrollState.canScrollBackward,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(150)),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(18.dp)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                containerColor.copy(alpha = 0.95f),
                                Color.Transparent
                            )
                        )
                    )
            )
        }

        // Bottom Gradient Fade & Animated Hint Icon when more content exists below
        AnimatedVisibility(
            visible = scrollState.canScrollForward,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(150)),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                containerColor.copy(alpha = 0.95f)
                            )
                        )
                    ),
                contentAlignment = Alignment.BottomCenter
            ) {
                if (showScrollHintPill) {
                    val infiniteTransition = rememberInfiniteTransition(label = "scrollHintBounce")
                    val bounceY by infiniteTransition.animateFloat(
                        initialValue = -2f,
                        targetValue = 2f,
                        animationSpec = infiniteRepeatable(
                            animation = tween(650, easing = FastOutSlowInEasing),
                            repeatMode = RepeatMode.Reverse
                        ),
                        label = "bounceY"
                    )

                    Box(
                        modifier = Modifier
                            .offset(y = bounceY.dp)
                            .padding(bottom = 2.dp)
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(MonoYellow)
                            .padding(2.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Sharp.KeyboardArrowDown,
                            contentDescription = "Deslize para ver mais opções",
                            tint = Color.Black,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}
