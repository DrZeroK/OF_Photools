package com.zerok.lighthub.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Dark-only: lighting control is used on dim sets, and the glass look depends on a dark backdrop.
private val GlassColors = darkColorScheme(
    primary = Ember,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF4A1A12),
    onPrimaryContainer = Color(0xFFFFDAD3),
    secondary = Color(0xFFFFB37A),
    onSecondary = Color(0xFF3A1A00),
    background = Color(0xFF08090C),
    onBackground = Color(0xFFF5F5F7),
    surface = Color(0xFF141519),
    onSurface = Color(0xFFF5F5F7),
    surfaceVariant = Color(0xFF26272C),
    onSurfaceVariant = Color(0xFFA1A1AA),
    surfaceContainerLowest = Color(0xFF0E0F12),
    surfaceContainerLow = Color(0xFF16171B),
    surfaceContainer = Color(0xFF1C1D22),
    surfaceContainerHigh = Color(0xFF232429),
    surfaceContainerHighest = Color(0xFF34353B),
    outline = Color(0xFF8E8E93),
    outlineVariant = Color(0xFF3A3B40),
    error = Color(0xFFFF6B6B),
    inverseSurface = Color(0xFFEDEDF0),
    inverseOnSurface = Color(0xFF141519),
)

private val base = Typography()
private val GlassTypography = base.copy(
    headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.Bold, fontSize = 30.sp, letterSpacing = 0.sp),
    headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.Bold),
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    titleSmall = base.titleSmall.copy(fontWeight = FontWeight.SemiBold),
    labelLarge = base.labelLarge.copy(fontWeight = FontWeight.Medium),
)

private val GlassShapes = Shapes(
    extraSmall = RoundedCornerShape(12.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun LightHubTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = GlassColors,
        typography = GlassTypography,
        shapes = GlassShapes,
        content = content,
    )
}
