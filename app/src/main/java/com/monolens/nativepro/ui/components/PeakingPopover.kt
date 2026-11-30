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
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.monolens.nativepro.i18n.AppStrings
import com.monolens.nativepro.model.PeakingColorId
import com.monolens.nativepro.ui.theme.MonoYellow
import com.monolens.nativepro.ui.theme.MonoZinc800
import com.monolens.nativepro.ui.theme.MonoZinc900
import kotlin.math.roundToInt

@Composable
fun PeakingPopover(
    peakingEnabled: Boolean,
    peakingColor: PeakingColorId,
    peakingSensitivity: Float,
    peakingIntensity: Float,
    zebrasEnabled: Boolean,
    strings: AppStrings,
    onTogglePeaking: (Boolean) -> Unit,
    onSelectColor: (PeakingColorId) -> Unit,
    onChangeSensitivity: (Float) -> Unit,
    onChangeIntensity: (Float) -> Unit,
    onToggleZebras: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .clickable { onDismiss() }
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(MonoZinc900)
                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(18.dp))
                .clickable(enabled = false) {}
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(strings.peakingPill, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Switch(
                    checked = peakingEnabled,
                    onCheckedChange = onTogglePeaking,
                    colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = MonoYellow)
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(if (peakingEnabled) 1f else 0.48f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(strings.peakingSensitivity, color = Color.LightGray, fontSize = 12.sp)
                        Text("${peakingSensitivity.roundToInt()}%", color = Color.White, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                    }
                    Slider(
                        value = peakingSensitivity,
                        onValueChange = onChangeSensitivity,
                        valueRange = 10f..100f,
                        colors = SliderDefaults.colors(
                            thumbColor = MonoYellow,
                            activeTrackColor = MonoYellow,
                            inactiveTrackColor = MonoZinc800
                        )
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(strings.peakingSensitivityLow, color = Color.Gray, fontSize = 10.sp)
                        Text(strings.peakingSensitivityHigh, color = Color.Gray, fontSize = 10.sp)
                    }
                }

                Column {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(strings.peakingIntensity, color = Color.LightGray, fontSize = 12.sp)
                        Text("${peakingIntensity.roundToInt()}%", color = Color.White, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                    }
                    Slider(
                        value = peakingIntensity,
                        onValueChange = onChangeIntensity,
                        valueRange = 10f..100f,
                        colors = SliderDefaults.colors(
                            thumbColor = MonoYellow,
                            activeTrackColor = MonoYellow,
                            inactiveTrackColor = MonoZinc800
                        )
                    )
                }

                Text(strings.peakingColor, color = Color.LightGray, fontSize = 12.sp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    PeakingColorId.entries.forEach { c ->
                        val selected = c == peakingColor
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(Color(c.colorLong))
                                .border(
                                    if (selected) 3.dp else 1.dp,
                                    if (selected) Color.White else Color.Black.copy(alpha = 0.4f),
                                    CircleShape
                                )
                                .clickable { onSelectColor(c) }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(2.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(strings.zebrasToggle, color = Color.White, fontSize = 12.sp)
                Switch(
                    checked = zebrasEnabled,
                    onCheckedChange = onToggleZebras,
                    colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = Color.Red)
                )
            }
        }
    }
}
