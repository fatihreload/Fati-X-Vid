package com.fatih.fatixvid

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Colors = darkColorScheme(
    primary = Color(0xFF2DE2F5),
    onPrimary = Color(0xFF00363D),
    secondary = Color(0xFF2DE2F5),
    background = Color(0xFF0E0E10),
    onBackground = Color(0xFFEDEDF0),
    surface = Color(0xFF1C1C1F),
    onSurface = Color(0xFFEDEDF0),
    surfaceVariant = Color(0xFF2A2A2E),
    onSurfaceVariant = Color(0xFFB8B8C0),
)

@Composable
fun FatiXVidTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colors, content = content)
}
