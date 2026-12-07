package com.runway.app.ui

import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Light, dark, or whatever the phone is set to. */
enum class ThemeMode(val label: String) { SYSTEM("Auto"), LIGHT("Light"), DARK("Dark") }

object Appearance {
    var mode by mutableStateOf(ThemeMode.SYSTEM)
        private set

    private fun prefs(context: Context) = context.getSharedPreferences("appearance", Context.MODE_PRIVATE)

    fun load(context: Context) {
        mode = ThemeMode.entries.firstOrNull { it.name == prefs(context).getString("mode", null) } ?: ThemeMode.SYSTEM
    }

    fun set(context: Context, value: ThemeMode) {
        mode = value
        prefs(context).edit().putString("mode", value.name).apply()
    }
}

/** Colours Material has no slot for. */
data class Pocket(
    val dark: Boolean,
    val brand: Color,
    val onBrand: Color,
    /** The faint fill behind a selected choice. */
    val selected: Color,
    val positive: Color,
    val negative: Color,
    val warning: Color,
)

private val LightPocket = Pocket(
    dark = false,
    brand = Color(0xFF17573B), onBrand = Color.White,
    selected = Color(0xFFEAF1EC),
    positive = Color(0xFF1B7344), negative = Color(0xFFB3382C), warning = Color(0xFFB7791F),
)

private val DarkPocket = Pocket(
    dark = true,
    brand = Color(0xFF74C69A), onBrand = Color(0xFF08251A),
    selected = Color(0xFF1A2620),
    positive = Color(0xFF74C69A), negative = Color(0xFFF08C7E), warning = Color(0xFFD9A757),
)

val LocalPocket = staticCompositionLocalOf { LightPocket }

val pocket: Pocket
    @Composable get() = LocalPocket.current

internal val LightColors = lightColorScheme(
    primary = Color(0xFF17573B), onPrimary = Color.White,
    primaryContainer = Color(0xFFEAF1EC), onPrimaryContainer = Color(0xFF0C2E1F),
    secondary = Color(0xFF17573B), onSecondary = Color.White,
    secondaryContainer = Color(0xFFEAF1EC), onSecondaryContainer = Color(0xFF0C2E1F),
    tertiary = Color(0xFFB7791F), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF7EEDD), onTertiaryContainer = Color(0xFF442D08),
    background = Color(0xFFF2F3F0), onBackground = Color(0xFF171A18),
    surface = Color(0xFFF2F3F0), onSurface = Color(0xFF171A18),
    surfaceVariant = Color(0xFFEDEEEA), onSurfaceVariant = Color(0xFF666C66),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White,
    surfaceContainer = Color.White, surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Color(0xFFF1F2EE),
    outline = Color(0xFFA9AEA8), outlineVariant = Color(0xFFE3E5E0),
    error = Color(0xFFB3382C), onError = Color.White,
)

internal val DarkColors = darkColorScheme(
    primary = Color(0xFF74C69A), onPrimary = Color(0xFF08251A),
    primaryContainer = Color(0xFF1A2620), onPrimaryContainer = Color(0xFFD3EBDD),
    secondary = Color(0xFF74C69A), onSecondary = Color(0xFF08251A),
    secondaryContainer = Color(0xFF1A2620), onSecondaryContainer = Color(0xFFD3EBDD),
    tertiary = Color(0xFFD9A757), onTertiary = Color(0xFF2E1F05),
    tertiaryContainer = Color(0xFF2B2314), onTertiaryContainer = Color(0xFFF2DCB2),
    background = Color(0xFF0D0F0E), onBackground = Color(0xFFECEEEB),
    surface = Color(0xFF0D0F0E), onSurface = Color(0xFFECEEEB),
    surfaceVariant = Color(0xFF232725), onSurfaceVariant = Color(0xFF979E98),
    surfaceContainerLowest = Color(0xFF0B0D0C), surfaceContainerLow = Color(0xFF181B19),
    surfaceContainer = Color(0xFF181B19), surfaceContainerHigh = Color(0xFF1C1F1D),
    surfaceContainerHighest = Color(0xFF232725),
    outline = Color(0xFF565D58), outlineVariant = Color(0xFF272B29),
    error = Color(0xFFF08C7E), onError = Color(0xFF3F0E08),
)

// One scale for the whole app: 12, 13, 14, 15, 16, 18, 22, 28, 36, 48. Figures are all the same width.
private val Base = Typography()

private fun TextStyle.set(size: Int, line: Int, weight: FontWeight = FontWeight.Normal, spacing: Double = 0.0) = copy(
    fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = spacing.sp, fontFeatureSettings = "tnum",
)

private val Type = Typography(
    displayLarge = Base.displayLarge.set(48, 54, FontWeight.SemiBold, -1.2),
    displayMedium = Base.displayMedium.set(36, 42, FontWeight.SemiBold, -0.8),
    displaySmall = Base.displaySmall.set(28, 34, FontWeight.SemiBold, -0.4),
    headlineLarge = Base.headlineLarge.set(28, 34, FontWeight.SemiBold, -0.4),
    headlineMedium = Base.headlineMedium.set(22, 28, FontWeight.SemiBold, -0.2),
    headlineSmall = Base.headlineSmall.set(22, 28, FontWeight.SemiBold, -0.2),
    titleLarge = Base.titleLarge.set(18, 24, FontWeight.SemiBold),
    titleMedium = Base.titleMedium.set(16, 22, FontWeight.Medium),
    titleSmall = Base.titleSmall.set(15, 20, FontWeight.Medium),
    bodyLarge = Base.bodyLarge.set(15, 22),
    bodyMedium = Base.bodyMedium.set(14, 20),
    bodySmall = Base.bodySmall.set(13, 18),
    labelLarge = Base.labelLarge.set(14, 20, FontWeight.Medium),
    labelMedium = Base.labelMedium.set(12, 16, FontWeight.Medium),
    labelSmall = Base.labelSmall.set(11, 16, FontWeight.Medium),
)

private val Corners = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(8.dp),
    large = RoundedCornerShape(8.dp),
    extraLarge = RoundedCornerShape(12.dp),
)

@Composable
fun isDarkTheme(): Boolean = when (Appearance.mode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

@Composable
fun RunwayTheme(content: @Composable () -> Unit) {
    val dark = isDarkTheme()
    CompositionLocalProvider(LocalPocket provides if (dark) DarkPocket else LightPocket) {
        MaterialTheme(
            colorScheme = if (dark) DarkColors else LightColors,
            typography = Type,
            shapes = Corners,
            content = content,
        )
    }
}
