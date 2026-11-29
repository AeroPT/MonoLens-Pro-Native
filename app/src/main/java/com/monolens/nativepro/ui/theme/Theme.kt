package com.monolens.nativepro.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val MonoYellow = Color(0xFFFACC15)
val MonoEmerald = Color(0xFF4ADE80)
val MonoRed = Color(0xFFEF4444)
val MonoZinc950 = Color(0xFF09090B)
val MonoZinc900 = Color(0xFF18181B)
val MonoZinc800 = Color(0xFF27272A)

private val MonoDarkColorScheme = darkColorScheme(
    primary = Color.White,
    onPrimary = Color.Black,
    secondary = MonoYellow,
    onSecondary = Color.Black,
    background = Color.Black,
    onBackground = Color.White,
    surface = MonoZinc900,
    onSurface = Color.White,
    error = MonoRed
)

@Composable
fun MonoLensTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = MonoDarkColorScheme,
        content = content
    )
}
