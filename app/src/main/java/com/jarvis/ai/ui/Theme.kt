package com.jarvis.ai.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val JarvisBlue = Color(0xFF29B6F6)
val CardColor = Color(0xFF0B1620)

private val Colors = darkColorScheme(
    primary = JarvisBlue,
    onPrimary = Color.Black,
    background = Color.Black,
    onBackground = Color.White,
    surface = Color.Black,
    onSurface = Color.White,
    surfaceVariant = CardColor,
    onSurfaceVariant = Color(0xFFB0BEC5),
    secondaryContainer = Color(0xFF103A52),
    onSecondaryContainer = Color.White,
    surfaceContainer = Color(0xFF050A0F)
)

@Composable
fun JarvisTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colors, content = content)
}
