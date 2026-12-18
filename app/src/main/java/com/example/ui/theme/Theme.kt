package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

enum class AppThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark")
}

enum class AppAccentColor(
    val label: String,
    val darkPrimary: Color,
    val darkContainer: Color,
    val lightPrimary: Color,
    val lightContainer: Color
) {
    TEAL("Mint Teal", PulseTealDark, PulseTealContainerDark, PulseTealLight, PulseTealContainerLight),
    SKY("Ocean Sky", PulseSkyDark, PulseSkyContainerDark, PulseSkyLight, PulseSkyContainerLight),
    INDIGO("Calm Indigo", PulseIndigoDark, PulseIndigoContainerDark, PulseIndigoLight, PulseIndigoContainerLight),
    EMERALD("Sage Emerald", PulseEmeraldDark, PulseEmeraldContainerDark, PulseEmeraldLight, PulseEmeraldContainerLight),
    AMBER("Warm Amber", PulseAmberDark, PulseAmberContainerDark, PulseAmberLight, PulseAmberContainerLight)
}

@Immutable
data class PulseSemanticColors(
    val isDark: Boolean,
    val textTertiary: Color,
    val healthGreen: Color,
    val healthGreenContainer: Color,
    val healthAmber: Color,
    val healthAmberContainer: Color,
    val healthCoral: Color,
    val healthCoralContainer: Color,
    val chartSecondary: Color
)

private val DarkPulseSemanticColors = PulseSemanticColors(
    isDark = true,
    textTertiary = TextTertiaryDark,
    healthGreen = HealthGreenDark,
    healthGreenContainer = HealthGreenContainerDark,
    healthAmber = HealthAmberDark,
    healthAmberContainer = HealthAmberContainerDark,
    healthCoral = HealthCoralDark,
    healthCoralContainer = HealthCoralContainerDark,
    chartSecondary = PulseSkyDark
)

private val LightPulseSemanticColors = PulseSemanticColors(
    isDark = false,
    textTertiary = TextTertiaryLight,
    healthGreen = HealthGreenLight,
    healthGreenContainer = HealthGreenContainerLight,
    healthAmber = HealthAmberLight,
    healthAmberContainer = HealthAmberContainerLight,
    healthCoral = HealthCoralLight,
    healthCoralContainer = HealthCoralContainerLight,
    chartSecondary = PulseSkyLight
)

val LocalPulseColors = staticCompositionLocalOf { DarkPulseSemanticColors }

val PulseShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

object PulseThemeTokens {
    val colors: PulseSemanticColors
        @Composable
        get() = LocalPulseColors.current
}

@Composable
fun isPulseDarkTheme(themeMode: AppThemeMode): Boolean = when (themeMode) {
    AppThemeMode.SYSTEM -> isSystemInDarkTheme()
    AppThemeMode.LIGHT -> false
    AppThemeMode.DARK -> true
}

@Composable
fun PulseTheme(
    themeMode: AppThemeMode = AppThemeMode.DARK,
    accentColor: AppAccentColor = AppAccentColor.TEAL,
    content: @Composable () -> Unit
) {
    val isDark = isPulseDarkTheme(themeMode)

    val colorScheme = if (isDark) {
        val secondary = if (accentColor == AppAccentColor.SKY) PulseTealDark else PulseSkyDark
        val secondaryContainer = if (accentColor == AppAccentColor.SKY) PulseTealContainerDark else PulseSkyContainerDark
        darkColorScheme(
            primary = accentColor.darkPrimary,
            onPrimary = ObsidianBg,
            primaryContainer = accentColor.darkContainer,
            onPrimaryContainer = accentColor.darkPrimary,
            secondary = secondary,
            onSecondary = ObsidianBg,
            secondaryContainer = secondaryContainer,
            onSecondaryContainer = secondary,
            tertiary = PulseIndigoDark,
            onTertiary = ObsidianBg,
            background = ObsidianBg,
            onBackground = TextPrimaryDark,
            surface = SlateSurface,
            onSurface = TextPrimaryDark,
            surfaceVariant = SlateSurfaceHigh,
            onSurfaceVariant = TextSecondaryDark,
            surfaceContainerLow = SlateSurface,
            surfaceContainer = SlateSurfaceHigh,
            surfaceContainerHigh = SlateSurfaceHighest,
            outline = SlateBorder,
            outlineVariant = SlateBorder,
            error = HealthCoralDark,
            onError = ObsidianBg,
            errorContainer = HealthCoralContainerDark,
            onErrorContainer = HealthCoralDark
        )
    } else {
        val secondary = if (accentColor == AppAccentColor.SKY) PulseTealLight else PulseSkyLight
        val secondaryContainer = if (accentColor == AppAccentColor.SKY) PulseTealContainerLight else PulseSkyContainerLight
        lightColorScheme(
            primary = accentColor.lightPrimary,
            onPrimary = Color.White,
            primaryContainer = accentColor.lightContainer,
            onPrimaryContainer = accentColor.lightPrimary,
            secondary = secondary,
            onSecondary = Color.White,
            secondaryContainer = secondaryContainer,
            onSecondaryContainer = secondary,
            tertiary = PulseIndigoLight,
            onTertiary = Color.White,
            background = MistBg,
            onBackground = TextPrimaryLight,
            surface = MistSurface,
            onSurface = TextPrimaryLight,
            surfaceVariant = MistSurfaceHigh,
            onSurfaceVariant = TextSecondaryLight,
            surfaceContainerLow = MistSurface,
            surfaceContainer = MistSurfaceHigh,
            surfaceContainerHigh = MistSurfaceHighest,
            outline = MistBorder,
            outlineVariant = MistBorder,
            error = HealthCoralLight,
            onError = Color.White,
            errorContainer = HealthCoralContainerLight,
            onErrorContainer = HealthCoralLight
        )
    }

    val semanticColors = if (isDark) DarkPulseSemanticColors else LightPulseSemanticColors

    CompositionLocalProvider(LocalPulseColors provides semanticColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = PulseTypography,
            shapes = PulseShapes,
            content = content
        )
    }
}
