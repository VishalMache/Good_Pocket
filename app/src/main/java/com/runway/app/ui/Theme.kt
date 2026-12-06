package com.runway.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val LightColors = lightColorScheme(
    primary = Color(0xFF0F6B5C), onPrimary = Color.White,
    primaryContainer = Color(0xFFD5EFE7), onPrimaryContainer = Color(0xFF06352D),
    secondary = Color(0xFF0F5547), onSecondary = Color.White,
    secondaryContainer = Color(0xFFDCEEE8), onSecondaryContainer = Color(0xFF0E2A24),
    tertiary = Color(0xFF8A6100), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFEBC2), onTertiaryContainer = Color(0xFF3F2C00),
    background = Color(0xFFF4F7F6), onBackground = Color(0xFF131C1A),
    surface = Color(0xFFF4F7F6), onSurface = Color(0xFF131C1A),
    surfaceVariant = Color(0xFFE6ECEA), onSurfaceVariant = Color(0xFF586662),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White,
    surfaceContainer = Color.White, surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Color(0xFFEAF0EE),
    outline = Color(0xFF86938F), outlineVariant = Color(0xFFDDE5E2),
    error = Color(0xFFB3401F), onError = Color.White,
)

internal val DarkColors = darkColorScheme(
    primary = Color(0xFF6FD3BB), onPrimary = Color(0xFF00382F),
    primaryContainer = Color(0xFF124A40), onPrimaryContainer = Color(0xFFCDEBE2),
    secondary = Color(0xFFA5D9CC), onSecondary = Color(0xFF00382F),
    secondaryContainer = Color(0xFF1F3A34), onSecondaryContainer = Color(0xFFD5EFE7),
    tertiary = Color(0xFFF2C25B), onTertiary = Color(0xFF3F2C00),
    tertiaryContainer = Color(0xFF3B2F10), onTertiaryContainer = Color(0xFFFFE3A6),
    background = Color(0xFF0B0F0E), onBackground = Color(0xFFE6ECEA),
    surface = Color(0xFF0B0F0E), onSurface = Color(0xFFE6ECEA),
    surfaceVariant = Color(0xFF232B29), onSurfaceVariant = Color(0xFF9DAAA6),
    surfaceContainerLowest = Color(0xFF080B0A), surfaceContainerLow = Color(0xFF151B19),
    surfaceContainer = Color(0xFF151B19), surfaceContainerHigh = Color(0xFF1C2321),
    surfaceContainerHighest = Color(0xFF242C2A),
    outline = Color(0xFF71807B), outlineVariant = Color(0xFF29322F),
    error = Color(0xFFFF9E80), onError = Color(0xFF4A1200),
)

private val Base = Typography()
private val Type = Typography(
    displayLarge = Base.displayLarge.copy(fontSize = 52.sp, lineHeight = 58.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp),
    displaySmall = Base.displaySmall.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    headlineMedium = Base.headlineMedium.copy(fontWeight = FontWeight.Bold),
    headlineSmall = Base.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
    titleLarge = Base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
    titleMedium = Base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    titleSmall = Base.titleSmall.copy(fontWeight = FontWeight.SemiBold),
)

private val Corners = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/** The background of the daily number: deep green, or burnt orange once over the limit. */
@Composable
fun heroBrush(over: Boolean): Brush {
    val dark = isSystemInDarkTheme()
    val colors = when {
        over -> if (dark) listOf(Color(0xFF7A3018), Color(0xFF3F170A)) else listOf(Color(0xFFB24A27), Color(0xFF7C2C12))
        else -> if (dark) listOf(Color(0xFF14614F), Color(0xFF0A2E27)) else listOf(Color(0xFF148069), Color(0xFF0A4A3F))
    }
    return Brush.linearGradient(colors)
}

@Composable
fun RunwayTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        typography = Type,
        shapes = Corners,
        content = content,
    )
}
