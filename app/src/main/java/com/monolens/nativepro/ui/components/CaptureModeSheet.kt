package com.monolens.nativepro.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.monolens.nativepro.i18n.AppStrings
import com.monolens.nativepro.model.CaptureMode
import com.monolens.nativepro.model.MfsrScale
import com.monolens.nativepro.ui.theme.MonoYellow
import com.monolens.nativepro.ui.theme.MonoZinc800
import com.monolens.nativepro.ui.theme.MonoZinc900

@Composable
fun CaptureModeSheet(
    currentMode: CaptureMode,
    captureDng: Boolean,
    mfsrScale: MfsrScale,
    mfsrEngineLabel: String,
    strings: AppStrings,
    onSelect: (CaptureMode) -> Unit,
    onSelectMfsrScale: (MfsrScale) -> Unit,
    onToggleDng: () -> Unit,
    onDismiss: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f))
            .clickable { onDismiss() }
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(MonoZinc900)
                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(20.dp))
                .clickable(enabled = false) {}
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = strings.captureModeTitle.uppercase(),
                color = Color.LightGray,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.2.sp
            )

            CaptureModeCard(
                title = strings.fastLabel,
                hint = strings.fastHint,
                desc = strings.fastDesc,
                selected = currentMode == CaptureMode.FAST,
                onClick = { onSelect(CaptureMode.FAST); onDismiss() }
            )
            CaptureModeCard(
                title = strings.stream4kLabel,
                hint = strings.stream4kHint,
                desc = strings.stream4kDesc,
                selected = currentMode == CaptureMode.STREAM_4K,
                onClick = { onSelect(CaptureMode.STREAM_4K); onDismiss() }
            )
            CaptureModeCard(
                title = strings.sensorMaxLabel,
                hint = strings.sensorMaxHint,
                desc = strings.sensorMaxDesc,
                selected = currentMode == CaptureMode.SENSOR_MAX,
                onClick = { onSelect(CaptureMode.SENSOR_MAX); onDismiss() }
            )
            CaptureModeCard(
                title = strings.zslRawLabel,
                hint = mfsrEngineLabel,
                desc = strings.zslRawDesc,
                selected = currentMode == CaptureMode.ZSL_RAW,
                onClick = { onSelect(CaptureMode.ZSL_RAW); onDismiss() }
            )

            if (currentMode == CaptureMode.ZSL_RAW) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf(
                        MfsrScale.SCALE_1X to strings.zslScale1xShort,
                        MfsrScale.SCALE_2X to strings.zslScale2xShort
                    ).forEach { (sc, label) ->
                        val active = mfsrScale == sc
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) MonoYellow.copy(alpha = 0.18f) else MonoZinc800)
                                .border(1.dp, if (active) MonoYellow else Color.White.copy(alpha = 0.10f), RoundedCornerShape(10.dp))
                                .clickable { onSelectMfsrScale(sc) }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                color = if (active) MonoYellow else Color.LightGray,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.1f))

            val effectiveDng = captureDng || currentMode == CaptureMode.ZSL_RAW
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MonoZinc800.copy(alpha = 0.7f))
                    .clickable(enabled = currentMode != CaptureMode.ZSL_RAW) { onToggleDng() }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = strings.bwPlusDng,
                        color = if (effectiveDng) MonoYellow else Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = strings.rawDngHint,
                        color = Color.LightGray,
                        fontSize = 11.sp,
                        lineHeight = 14.sp
                    )
                }
                Switch(
                    checked = effectiveDng,
                    enabled = currentMode != CaptureMode.ZSL_RAW,
                    onCheckedChange = { onToggleDng() },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.Black,
                        checkedTrackColor = MonoYellow
                    )
                )
            }
        }
    }
}

@Composable
private fun CaptureModeCard(
    title: String,
    hint: String,
    desc: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) MonoYellow.copy(alpha = 0.14f) else MonoZinc800)
            .border(
                1.5.dp,
                if (selected) MonoYellow else Color.White.copy(alpha = 0.08f),
                RoundedCornerShape(14.dp)
            )
            .clickable { onClick() }
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = title,
                    color = if (selected) MonoYellow else Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
                if (hint.isNotBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = hint,
                        color = Color.LightGray.copy(alpha = 0.85f),
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1
                    )
                }
            }
            if (selected) {
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(MonoYellow),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        tint = Color.Black,
                        modifier = Modifier.size(12.dp)
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = desc,
            color = Color.LightGray,
            fontSize = 11.sp,
            lineHeight = 15.sp
        )
    }
}
