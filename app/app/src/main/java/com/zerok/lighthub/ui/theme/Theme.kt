package com.zerok.lighthub.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.zerok.lighthub.R
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// The two palettes share the flame icon's red; neutrals follow Glisse's fg / muted / line tokens.
private val DarkColors = darkColorScheme(
    primary = Color(0xFFFF6E66),
    onPrimary = Color(0xFF210605),
    primaryContainer = Color(0xFF54201C),
    onPrimaryContainer = Color(0xFFFFDAD6),
    secondary = Color(0xFFFF9D93),
    onSecondary = Color(0xFF34110C),
    background = Color(0xFF0A0A0A),
    onBackground = Color(0xFFF8F7F8),
    surface = Color(0xFF1F1F21),
    onSurface = Color(0xFFF8F7F8),
    surfaceVariant = Color(0xFF2C2C2E),
    onSurfaceVariant = Color(0xFFA1A1A6),
    surfaceContainerLowest = Color(0xFF0A0A0A),
    surfaceContainerLow = Color(0xFF1F1F21),
    surfaceContainer = Color(0xFF2C2C2E),
    surfaceContainerHigh = Color(0xFF343438),
    surfaceContainerHighest = Color(0xFF404045),
    outline = Color(0xFF918C94),
    outlineVariant = Color(0xFF454249),
    error = Color(0xFFFFB4AC),
    onError = Color(0xFF690005),
    inverseSurface = Color(0xFFF0EDF0),
    inverseOnSurface = Color(0xFF242226),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFFB92124),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDAD7),
    onPrimaryContainer = Color(0xFF410005),
    secondary = Color(0xFF8D3E38),
    onSecondary = Color.White,
    background = Color(0xFFFAFAFC),
    onBackground = Color(0xFF0A0A0A),
    surface = Color.White,
    onSurface = Color(0xFF0A0A0A),
    surfaceVariant = Color(0xFFEDECF0),
    onSurfaceVariant = Color(0xFF6B6B70),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF7F6F9),
    surfaceContainer = Color(0xFFEDECF0),
    surfaceContainerHigh = Color(0xFFE7E5EA),
    surfaceContainerHighest = Color(0xFFDAD8DF),
    outline = Color(0xFF76727B),
    outlineVariant = Color(0xFFE7E7EA),
    error = Color(0xFFBA1A1A),
    onError = Color.White,
    inverseSurface = Color(0xFF302E33),
    inverseOnSurface = Color(0xFFF5F2F6),
)

val LocalDarkAppearance = staticCompositionLocalOf { false }

// iOS text styles: Large Title 34, Title3 20, Headline 17, Body 17, Subhead 15, Footnote 13, Caption 12/11.
// Bundled OF Photools Sans (a Source Han Sans subset; rarer glyphs use the system font),
// so the UI looks the same regardless of the phone's theme font.
private val SourceHanSans = FontFamily(
    Font(R.font.source_han_sans_regular, FontWeight.Normal),
    Font(R.font.source_han_sans_medium, FontWeight.Medium),
    Font(R.font.source_han_sans_bold, FontWeight.Bold),
)

private val base = Typography().run {
    fun TextStyle.f() = copy(fontFamily = SourceHanSans)
    Typography(
        displayLarge.f(), displayMedium.f(), displaySmall.f(), headlineLarge.f(), headlineMedium.f(), headlineSmall.f(),
        titleLarge.f(), titleMedium.f(), titleSmall.f(), bodyLarge.f(), bodyMedium.f(), bodySmall.f(),
        labelLarge.f(), labelMedium.f(), labelSmall.f(),
    )
}
private val IosTypography = base.copy(
    displaySmall = base.displaySmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
    headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.Bold, fontSize = 34.sp, lineHeight = 41.sp, letterSpacing = (-0.6).sp),
    headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.Bold, fontSize = 28.sp, letterSpacing = (-0.4).sp),
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 22.sp),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 22.sp, letterSpacing = 0.sp),
    titleSmall = base.titleSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 15.sp, letterSpacing = 0.sp),
    bodyLarge = base.bodyLarge.copy(fontSize = 17.sp, lineHeight = 22.sp, letterSpacing = 0.sp),
    bodyMedium = base.bodyMedium.copy(fontSize = 15.sp, lineHeight = 20.sp, letterSpacing = 0.sp),
    bodySmall = base.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = 0.sp),
    labelLarge = base.labelLarge.copy(fontWeight = FontWeight.Medium, fontSize = 15.sp, letterSpacing = 0.sp),
    labelMedium = base.labelMedium.copy(fontWeight = FontWeight.Normal, fontSize = 13.sp, letterSpacing = 0.sp),
    labelSmall = base.labelSmall.copy(fontWeight = FontWeight.Medium, fontSize = 11.sp, letterSpacing = 0.sp),
)

private val IosShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

// Global type scale. The control screens are dense, so every sp value is shrunk by this
// factor through fontScale: text and line height scale together while dp layout stays put.
private const val TextScale = 0.88f

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LightHubTheme(dark: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) DarkColors else LightColors, typography = IosTypography, shapes = IosShapes) {
        // Compose applies the user's system font scale here, so ours multiplies on top of it.
        val current = LocalDensity.current
        val scaled = remember(current) { Density(current.density, current.fontScale * TextScale) }
        CompositionLocalProvider(
            LocalDensity provides scaled,
            LocalDarkAppearance provides dark,
            // No ripples anywhere: iOS gives press feedback by dimming.
            LocalRippleConfiguration provides null,
            // iOS rubber band, moved in layout so glass in lists stays lined up with the wallpaper.
            LocalOverscrollFactory provides IosOverscrollFactory,
            content = content,
        )
    }
}
