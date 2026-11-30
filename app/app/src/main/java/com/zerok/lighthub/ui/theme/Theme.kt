package com.zerok.lighthub.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Color(0xFF3F6C51),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC2F1D2),
    onPrimaryContainer = Color(0xFF00210F),
    secondary = Color(0xFF4E6355),
    surface = Color(0xFFF6FBF3),
    onSurface = Color(0xFF171D19),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFA6D4B7),
    onPrimary = Color(0xFF0A3820),
    primaryContainer = Color(0xFF274F37),
    onPrimaryContainer = Color(0xFFC2F1D2),
    secondary = Color(0xFFB5CCBB),
    surface = Color(0xFF0F1511),
    onSurface = Color(0xFFDFE4DE),
)

@Composable
fun LightHubTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        content = content,
    )
}
