package com.monolens.nativepro.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.monolens.nativepro.model.AspectFrameRect
import com.monolens.nativepro.model.LevelMode
import com.monolens.nativepro.model.LevelOrientation
import com.monolens.nativepro.model.LevelThickness
import com.monolens.nativepro.ui.theme.MonoEmerald
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun HorizontalLevelView(
    levelMode: LevelMode,
    orientation: LevelOrientation,
    levelThickness: LevelThickness = LevelThickness.MEDIUM,
    frameRect: AspectFrameRect? = null,
    bottomInsetPx: Int = 0,
    topInsetPx: Int = 0,
    modifier: Modifier = Modifier
) {
    val scale = levelThickness.scale
    val devRot = orientation.deviceRotationDeg
    when (levelMode) {
        LevelMode.OFF -> Unit
        LevelMode.CLASSIC -> ClassicBarLevel(
            rollDegrees = orientation.rollDegrees,
            deviceRotationDeg = devRot,
            thicknessScale = scale,
            frameRect = frameRect,
            modifier = modifier
        )
        LevelMode.SONY -> SonyAlphaLevel(
            rollDegrees = orientation.rollDegrees,
            pitchDegrees = orientation.pitchDegrees,
            deviceRotationDeg = devRot,
            thicknessScale = scale,
            frameRect = frameRect,
            modifier = modifier
        )
        LevelMode.HASSELBLAD -> HasselbladBubbleLevel(
            rollDegrees = orientation.rollDegrees,
            pitchDegrees = orientation.pitchDegrees,
            deviceRotationDeg = devRot,
            thicknessScale = scale,
            frameRect = frameRect,
            bottomInsetPx = bottomInsetPx,
            topInsetPx = topInsetPx,
            modifier = modifier
        )
    }
}

private fun uiRotationDegrees(deviceRotationDeg: Int): Float = when (deviceRotationDeg) {
    90 -> 90f
    180 -> 180f
    270 -> -90f
    else -> 0f
}

private fun DrawScope.haloPaddingPx(thicknessScale: Float): Float =
    (1.35f * (0.72f + 0.28f * thicknessScale)).dp.toPx()

private fun DrawScope.drawLineWithHalo(
    color: Color,
    start: Offset,
    end: Offset,
    strokePx: Float,
    haloExpandPx: Float,
    haloAlpha: Float = 0.44f
) {
    drawLine(
        color = Color.Black.copy(alpha = haloAlpha),
        start = start,
        end = end,
        strokeWidth = strokePx + haloExpandPx,
        cap = StrokeCap.Round
    )
    drawLine(
        color = color,
        start = start,
        end = end,
        strokeWidth = strokePx,
        cap = StrokeCap.Round
    )
}

private fun Modifier.centerAt(xPx: Int, yPx: Int): Modifier = layout { measurable, constraints ->
    val p = measurable.measure(constraints)
    layout(0, 0) {
        p.placeRelative(xPx - p.width / 2, yPx - p.height / 2)
    }
}

@Composable
private fun ClassicBarLevel(
    rollDegrees: Float,
    deviceRotationDeg: Int,
    thicknessScale: Float,
    frameRect: AspectFrameRect?,
    modifier: Modifier = Modifier
) {
    val isLevel = abs(rollDegrees) < 1.1f
    val activeColor = if (isLevel) MonoEmerald else Color.White.copy(alpha = 0.92f)
    val refColor = if (isLevel) MonoEmerald.copy(alpha = 0.92f) else Color.White.copy(alpha = 0.56f)
    val uiRot = uiRotationDegrees(deviceRotationDeg)
    val isLandscape = deviceRotationDeg == 90 || deviceRotationDeg == 270

    Box(modifier = modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val fw = (frameRect?.width ?: size.width.roundToInt()).toFloat().coerceAtLeast(100f)
            val fh = (frameRect?.height ?: size.height.roundToInt()).toFloat().coerceAtLeast(100f)
            val cx = if (frameRect != null) frameRect.left + fw * 0.5f else size.width * 0.5f
            val cy = if (frameRect != null) frameRect.top + fh * 0.5f else size.height * 0.5f
            val userWidth = if (isLandscape) fh else fw

            val haloPx = haloPaddingPx(thicknessScale)
            val outerEnd = min(140.dp.toPx(), userWidth * 0.44f)
            val refHalf = (outerEnd - 30.dp.toPx()).coerceAtLeast(36.dp.toPx())
            val gap = (refHalf * 0.19f).coerceIn(10.dp.toPx(), 20.dp.toPx())
            val outerStart = refHalf + 7.dp.toPx()
            val endTickHalf = 5.5.dp.toPx()
            val refStroke = (if (isLevel) 2.5f else 1.9f).dp.toPx() * thicknessScale

            rotate(degrees = uiRot, pivot = Offset(cx, cy)) {
                // Fixed outer horizon reference ticks
                drawLineWithHalo(refColor, Offset(cx - outerEnd, cy), Offset(cx - outerStart, cy), refStroke, haloPx)
                drawLineWithHalo(refColor, Offset(cx - outerStart, cy - endTickHalf), Offset(cx - outerStart, cy + endTickHalf), refStroke, haloPx)

                drawLineWithHalo(refColor, Offset(cx + outerStart, cy), Offset(cx + outerEnd, cy), refStroke, haloPx)
                drawLineWithHalo(refColor, Offset(cx + outerStart, cy - endTickHalf), Offset(cx + outerStart, cy + endTickHalf), refStroke, haloPx)

                // Long rotating artificial horizon bar
                rotate(degrees = -rollDegrees, pivot = Offset(cx, cy)) {
                    val barStroke = (if (isLevel) 3.3f else 2.5f).dp.toPx() * thicknessScale
                    val dotRadius = (3.8f * (0.76f + 0.24f * thicknessScale)).dp.toPx()
                    drawLineWithHalo(activeColor, Offset(cx - refHalf, cy), Offset(cx - gap, cy), barStroke, haloPx)
                    drawLineWithHalo(activeColor, Offset(cx + gap, cy), Offset(cx + refHalf, cy), barStroke, haloPx)
                    drawCircle(
                        color = Color.Black.copy(alpha = 0.45f),
                        radius = dotRadius + haloPx * 0.5f,
                        center = Offset(cx, cy)
                    )
                    drawCircle(
                        color = activeColor,
                        radius = dotRadius,
                        center = Offset(cx, cy)
                    )
                }
            }
        }

        if (!isLevel && abs(rollDegrees) > 1.2f && frameRect != null) {
            val cx = frameRect.left + frameRect.width / 2
            val cy = frameRect.top + frameRect.height / 2
            val rad = Math.toRadians(uiRot.toDouble())
            val dx = (-sin(rad)).toFloat()
            val dy = cos(rad).toFloat()
            Text(
                text = "${rollDegrees.roundToInt()}°",
                color = Color.White.copy(alpha = 0.92f),
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .centerAt(cx, cy)
                    .offset {
                        val d = 30.dp.toPx()
                        IntOffset((dx * d).roundToInt(), (dy * d).roundToInt())
                    }
                    .rotate(uiRot)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            )
        }
    }
}

/**
 * Sony a6300-inspired wide 2-axis digital level:
 * - Wide outer fixed reference targets spanning the active frame
 * - Central ring with rotating lateral wings for Roll (green at 0°)
 * - Floating Pitch bar inside the ring (green when perpendicular)
 */
@Composable
private fun SonyAlphaLevel(
    rollDegrees: Float,
    pitchDegrees: Float,
    deviceRotationDeg: Int,
    thicknessScale: Float,
    frameRect: AspectFrameRect?,
    modifier: Modifier = Modifier
) {
    val rollOk = abs(rollDegrees) < 1.2f
    val pitchOk = abs(pitchDegrees) < 1.5f
    val bothOk = rollOk && pitchOk

    val rollColor = if (rollOk) MonoEmerald else Color.White.copy(alpha = 0.92f)
    val pitchColor = if (pitchOk) MonoEmerald else Color.White.copy(alpha = 0.94f)
    val frameColor = if (bothOk) MonoEmerald.copy(alpha = 0.95f) else Color.White.copy(alpha = 0.54f)
    val uiRot = uiRotationDegrees(deviceRotationDeg)
    val isLandscape = deviceRotationDeg == 90 || deviceRotationDeg == 270

    Canvas(modifier = modifier.fillMaxSize()) {
        val fw = (frameRect?.width ?: size.width.roundToInt()).toFloat().coerceAtLeast(100f)
        val fh = (frameRect?.height ?: size.height.roundToInt()).toFloat().coerceAtLeast(100f)
        val cx = if (frameRect != null) frameRect.left + fw * 0.5f else size.width * 0.5f
        val cy = if (frameRect != null) frameRect.top + fh * 0.5f else size.height * 0.5f
        val userW = if (isLandscape) fh else fw
        val userH = if (isLandscape) fw else fh
        val haloPx = haloPaddingPx(thicknessScale)

        val ringRadius = min(46.dp.toPx(), min(userW, userH) * 0.34f).coerceAtLeast(24.dp.toPx())
        val fixedOuter = min(136.dp.toPx(), userW * 0.45f)
        val fixedInner = min(102.dp.toPx(), (fixedOuter - 18.dp.toPx()).coerceAtLeast(ringRadius + 24.dp.toPx()))
        val fixedTickHalf = 6.dp.toPx()
        val wingInner = ringRadius + 2.dp.toPx()
        val wingOuter = (fixedInner - 6.dp.toPx()).coerceAtLeast(wingInner + 12.dp.toPx())
        val refStroke = (if (bothOk) 2.6f else 2.0f).dp.toPx() * thicknessScale

        rotate(degrees = uiRot, pivot = Offset(cx, cy)) {
            // Wide fixed outer horizontal reference brackets
            drawLineWithHalo(frameColor, Offset(cx - fixedOuter, cy), Offset(cx - fixedInner, cy), refStroke, haloPx)
            drawLineWithHalo(frameColor, Offset(cx - fixedInner, cy - fixedTickHalf), Offset(cx - fixedInner, cy + fixedTickHalf), refStroke, haloPx)

            drawLineWithHalo(frameColor, Offset(cx + fixedInner, cy), Offset(cx + fixedOuter, cy), refStroke, haloPx)
            drawLineWithHalo(frameColor, Offset(cx + fixedInner, cy - fixedTickHalf), Offset(cx + fixedInner, cy + fixedTickHalf), refStroke, haloPx)

            // Top & bottom vertical axis ticks on ring perimeter
            val vTickLen = 7.dp.toPx()
            drawLineWithHalo(frameColor, Offset(cx, cy - ringRadius - vTickLen), Offset(cx, cy - ringRadius), refStroke, haloPx)
            drawLineWithHalo(frameColor, Offset(cx, cy + ringRadius), Offset(cx, cy + ringRadius + vTickLen), refStroke, haloPx)

            // Central circular ring with proportional dark halo
            val ringStroke = (if (rollOk) 2.3f else 1.8f).dp.toPx() * thicknessScale
            drawCircle(
                color = Color.Black.copy(alpha = 0.42f),
                radius = ringRadius,
                center = Offset(cx, cy),
                style = Stroke(width = ringStroke + haloPx)
            )
            drawCircle(
                color = if (rollOk) MonoEmerald.copy(alpha = 0.8f) else Color.White.copy(alpha = 0.38f),
                radius = ringRadius,
                center = Offset(cx, cy),
                style = Stroke(width = ringStroke)
            )

            // Fixed center pitch target notches on left & right of inner ring
            val innerTickW = (ringRadius * 0.22f).coerceAtLeast(6.dp.toPx())
            val innerTargetColor = if (pitchOk) MonoEmerald else Color.White.copy(alpha = 0.68f)
            val innerTargetStroke = 2.2.dp.toPx() * thicknessScale
            drawLineWithHalo(innerTargetColor, Offset(cx - ringRadius, cy), Offset(cx - ringRadius + innerTickW, cy), innerTargetStroke, haloPx)
            drawLineWithHalo(innerTargetColor, Offset(cx + ringRadius - innerTickW, cy), Offset(cx + ringRadius, cy), innerTargetStroke, haloPx)

            // Rotating Roll wings + Pitch bar inside
            rotate(degrees = -rollDegrees, pivot = Offset(cx, cy)) {
                val rollStroke = (if (rollOk) 3.5f else 2.7f).dp.toPx() * thicknessScale
                drawLineWithHalo(rollColor, Offset(cx - wingOuter, cy), Offset(cx - wingInner, cy), rollStroke, haloPx)
                drawLineWithHalo(rollColor, Offset(cx + wingInner, cy), Offset(cx + wingOuter, cy), rollStroke, haloPx)

                // Wide moving Pitch bar inside the inner circle
                val maxPitchShift = ringRadius * 0.60f
                val pitchOffsetY = (pitchDegrees / 30f).coerceIn(-1f, 1f) * maxPitchShift
                val pitchHalfW = ringRadius * 0.68f
                val pitchY = cy + pitchOffsetY
                val pitchStroke = (if (pitchOk) 3.5f else 2.7f).dp.toPx() * thicknessScale
                drawLineWithHalo(pitchColor, Offset(cx - pitchHalfW, pitchY), Offset(cx + pitchHalfW, pitchY), pitchStroke, haloPx)

                // Crisp perpendicular end tips on pitch bar
                val tipH = 5.dp.toPx()
                val tipStroke = 2.2.dp.toPx() * thicknessScale
                drawLineWithHalo(pitchColor, Offset(cx - pitchHalfW, pitchY - tipH), Offset(cx - pitchHalfW, pitchY + tipH), tipStroke, haloPx)
                drawLineWithHalo(pitchColor, Offset(cx + pitchHalfW, pitchY - tipH), Offset(cx + pitchHalfW, pitchY + tipH), tipStroke, haloPx)
            }
        }
    }
}

/**
 * Hasselblad X2D-inspired dual spirit-level bubble bars:
 * - Wide horizontal bubble track for Roll anchored cleanly at the bottom of the active viewfinder frame
 * - Vertical bubble track for Pitch along the right margin, adapting automatically in Portrait and Landscape
 */
@Composable
private fun HasselbladBubbleLevel(
    rollDegrees: Float,
    pitchDegrees: Float,
    deviceRotationDeg: Int,
    thicknessScale: Float,
    frameRect: AspectFrameRect?,
    bottomInsetPx: Int,
    topInsetPx: Int,
    modifier: Modifier = Modifier
) {
    val rollOk = abs(rollDegrees) < 1.2f
    val pitchOk = abs(pitchDegrees) < 1.5f

    val rollAccent = if (rollOk) MonoEmerald else Color.White.copy(alpha = 0.96f)
    val pitchAccent = if (pitchOk) MonoEmerald else Color.White.copy(alpha = 0.96f)
    val uiRot = uiRotationDegrees(deviceRotationDeg)
    val isLandscape = deviceRotationDeg == 90 || deviceRotationDeg == 270

    Box(modifier = modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            // Compute the visible safe area of the active frame (excluding HUD/dock insets)
            val rawLeft = (frameRect?.left ?: 0).toFloat()
            val rawTop = (frameRect?.top ?: 0).toFloat()
            val rawRight = if (frameRect != null) (frameRect.left + frameRect.width).toFloat() else size.width
            val rawBottom = if (frameRect != null) (frameRect.top + frameRect.height).toFloat() else size.height

            val safeTopBound = maxOf(rawTop, topInsetPx.toFloat())
            val effectiveBottom = if (bottomInsetPx > 0) size.height - bottomInsetPx.toFloat() else size.height - 210.dp.toPx()
            val safeBottomBound = minOf(rawBottom, effectiveBottom).coerceAtLeast(safeTopBound + 120.dp.toPx())

            val cx = (rawLeft + rawRight) * 0.5f
            val cy = (safeTopBound + safeBottomBound) * 0.5f
            val visW = (rawRight - rawLeft).coerceAtLeast(120f)
            val visH = (safeBottomBound - safeTopBound).coerceAtLeast(120f)

            val userW = if (isLandscape) visH else visW
            val userH = if (isLandscape) visW else visH
            val userHalfW = userW * 0.5f
            val userHalfH = userH * 0.5f

            val haloPx = haloPaddingPx(thicknessScale)
            val trackStroke = 2.4.dp.toPx() * thicknessScale
            val capStroke = 1.8.dp.toPx() * thicknessScale
            val bracketStroke = 2.6.dp.toPx() * thicknessScale
            val bubbleScale = 0.82f + 0.18f * thicknessScale
            val haloPad = haloPx * 1.15f
            val bracketLen = 7.5.dp.toPx()
            val endCapLen = 4.dp.toPx()

            rotate(degrees = uiRot, pivot = Offset(cx, cy)) {
                // --- 1. Wide Horizontal Roll Bubble Bar (bottom of visible frame) ---
                val hBarY = cy + userHalfH - 18.dp.toPx()
                val hTrackHalf = min(138.dp.toPx(), (userHalfW - 22.dp.toPx()).coerceAtLeast(48.dp.toPx()))
                val hZoneHalf = 15.dp.toPx().coerceAtMost(hTrackHalf * 0.22f)

                drawLineWithHalo(Color.White.copy(alpha = 0.46f), Offset(cx - hTrackHalf, hBarY), Offset(cx + hTrackHalf, hBarY), trackStroke, haloPx)
                drawLineWithHalo(Color.White.copy(alpha = 0.46f), Offset(cx - hTrackHalf, hBarY - endCapLen), Offset(cx - hTrackHalf, hBarY + endCapLen), capStroke, haloPx)
                drawLineWithHalo(Color.White.copy(alpha = 0.46f), Offset(cx + hTrackHalf, hBarY - endCapLen), Offset(cx + hTrackHalf, hBarY + endCapLen), capStroke, haloPx)

                val hBracketColor = if (rollOk) MonoEmerald else Color.White.copy(alpha = 0.85f)
                drawLineWithHalo(hBracketColor, Offset(cx - hZoneHalf, hBarY - bracketLen), Offset(cx - hZoneHalf, hBarY + bracketLen), bracketStroke, haloPx)
                drawLineWithHalo(hBracketColor, Offset(cx + hZoneHalf, hBarY - bracketLen), Offset(cx + hZoneHalf, hBarY + bracketLen), bracketStroke, haloPx)

                val rollTravel = (hTrackHalf - 14.dp.toPx()).coerceAtLeast(18.dp.toPx())
                val bubbleX = cx + (rollDegrees / 25f).coerceIn(-1f, 1f) * rollTravel
                val hBubbleW = 24.dp.toPx()
                val hBubbleH = (9.6f * bubbleScale).dp.toPx()
                drawRoundRect(
                    color = Color.Black.copy(alpha = 0.65f),
                    topLeft = Offset(bubbleX - hBubbleW * 0.5f - haloPad, hBarY - hBubbleH * 0.5f - haloPad),
                    size = Size(hBubbleW + haloPad * 2f, hBubbleH + haloPad * 2f),
                    cornerRadius = CornerRadius(hBubbleH, hBubbleH)
                )
                drawRoundRect(
                    color = rollAccent,
                    topLeft = Offset(bubbleX - hBubbleW * 0.5f, hBarY - hBubbleH * 0.5f),
                    size = Size(hBubbleW, hBubbleH),
                    cornerRadius = CornerRadius(hBubbleH, hBubbleH)
                )
                drawLine(
                    color = Color.Black.copy(alpha = 0.45f),
                    start = Offset(bubbleX, hBarY - hBubbleH * 0.35f),
                    end = Offset(bubbleX, hBarY + hBubbleH * 0.35f),
                    strokeWidth = (1.5f * bubbleScale).dp.toPx(),
                    cap = StrokeCap.Round
                )

                // --- 2. Vertical Pitch Bubble Bar (right margin of visible frame) ---
                val vBarX = cx + userHalfW - 22.dp.toPx()
                val vTrackHalf = min(114.dp.toPx(), (userHalfH - 40.dp.toPx()).coerceAtLeast(36.dp.toPx()))
                val vZoneHalf = 15.dp.toPx().coerceAtMost(vTrackHalf * 0.25f)

                drawLineWithHalo(Color.White.copy(alpha = 0.46f), Offset(vBarX, cy - vTrackHalf), Offset(vBarX, cy + vTrackHalf), trackStroke, haloPx)
                drawLineWithHalo(Color.White.copy(alpha = 0.46f), Offset(vBarX - endCapLen, cy - vTrackHalf), Offset(vBarX + endCapLen, cy - vTrackHalf), capStroke, haloPx)
                drawLineWithHalo(Color.White.copy(alpha = 0.46f), Offset(vBarX - endCapLen, cy + vTrackHalf), Offset(vBarX + endCapLen, cy + vTrackHalf), capStroke, haloPx)

                val vBracketColor = if (pitchOk) MonoEmerald else Color.White.copy(alpha = 0.85f)
                drawLineWithHalo(vBracketColor, Offset(vBarX - bracketLen, cy - vZoneHalf), Offset(vBarX + bracketLen, cy - vZoneHalf), bracketStroke, haloPx)
                drawLineWithHalo(vBracketColor, Offset(vBarX - bracketLen, cy + vZoneHalf), Offset(vBarX + bracketLen, cy + vZoneHalf), bracketStroke, haloPx)

                val pitchTravel = (vTrackHalf - 14.dp.toPx()).coerceAtLeast(16.dp.toPx())
                val bubbleY = cy + (pitchDegrees / 30f).coerceIn(-1f, 1f) * pitchTravel
                val vBubbleW = (9.6f * bubbleScale).dp.toPx()
                val vBubbleH = 24.dp.toPx()
                drawRoundRect(
                    color = Color.Black.copy(alpha = 0.65f),
                    topLeft = Offset(vBarX - vBubbleW * 0.5f - haloPad, bubbleY - vBubbleH * 0.5f - haloPad),
                    size = Size(vBubbleW + haloPad * 2f, vBubbleH + haloPad * 2f),
                    cornerRadius = CornerRadius(vBubbleW, vBubbleW)
                )
                drawRoundRect(
                    color = pitchAccent,
                    topLeft = Offset(vBarX - vBubbleW * 0.5f, bubbleY - vBubbleH * 0.5f),
                    size = Size(vBubbleW, vBubbleH),
                    cornerRadius = CornerRadius(vBubbleW, vBubbleW)
                )
                drawLine(
                    color = Color.Black.copy(alpha = 0.45f),
                    start = Offset(vBarX - vBubbleW * 0.35f, bubbleY),
                    end = Offset(vBarX + vBubbleW * 0.35f, bubbleY),
                    strokeWidth = (1.5f * bubbleScale).dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }
    }
}
