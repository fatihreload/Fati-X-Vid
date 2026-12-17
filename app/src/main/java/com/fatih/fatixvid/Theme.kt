package com.fatih.fatixvid

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Colors = darkColorScheme(
    primary = Color(0xFF9E7BFF),
    onPrimary = Color(0xFF1A0A4D),
    secondary = Color(0xFF00E5FF),
    background = Color(0xFF12121A),
    onBackground = Color(0xFFEAEAF2),
    surface = Color(0xFF1C1C28),
    onSurface = Color(0xFFEAEAF2),
    surfaceVariant = Color(0xFF2A2A3A),
    onSurfaceVariant = Color(0xFFC4C4D4),
)

@Composable
fun FatiXVidTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colors, content = content)
}
