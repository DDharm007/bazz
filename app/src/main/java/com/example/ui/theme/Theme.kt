package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val BazzOledDarkColorScheme = darkColorScheme(
    primary = PureWhite,
    onPrimary = OledBlack,
    primaryContainer = DarkElevatedSurface,
    onPrimaryContainer = PureWhite,
    secondary = AppleBlue,
    onSecondary = PureWhite,
    secondaryContainer = DarkCardSurface,
    onSecondaryContainer = SecondaryWhite,
    tertiary = AppleGreen,
    onTertiary = OledBlack,
    tertiaryContainer = DarkCardSurface,
    onTertiaryContainer = SecondaryWhite,
    background = OledBlack,
    onBackground = PureWhite,
    surface = DarkCardSurface,
    onSurface = PureWhite,
    surfaceVariant = DarkElevatedSurface,
    onSurfaceVariant = MutedGray,
    surfaceContainerLowest = OledBlack,
    surfaceContainerLow = Color(0xFF121214),
    surfaceContainer = DarkCardSurface,
    surfaceContainerHigh = DarkElevatedSurface,
    surfaceContainerHighest = DarkPillActive,
    outline = DarkHairline,
    outlineVariant = Color(0xFF242426),
    error = AppleRed,
    onError = PureWhite,
    errorContainer = AppleRed.copy(alpha = 0.18f),
    onErrorContainer = PureWhite
)

private val BazzLightColorScheme = lightColorScheme(
    primary = OledBlack,
    onPrimary = PureWhite,
    primaryContainer = LightOceanSurfaceVariant,
    onPrimaryContainer = OledBlack,
    secondary = AppleBlue,
    onSecondary = PureWhite,
    secondaryContainer = LightOceanSurfaceVariant,
    onSecondaryContainer = LightOceanTextPrimary,
    tertiary = AppleGreen,
    onTertiary = PureWhite,
    background = LightOceanBackground,
    onBackground = LightOceanTextPrimary,
    surface = LightOceanSurface,
    onSurface = LightOceanTextPrimary,
    surfaceVariant = LightOceanSurfaceVariant,
    onSurfaceVariant = LightOceanTextSecondary,
    surfaceContainerLowest = PureWhite,
    surfaceContainerLow = LightOceanBackground,
    surfaceContainer = LightOceanSurface,
    surfaceContainerHigh = LightOceanSurfaceVariant,
    surfaceContainerHighest = LightOceanSurfaceVariant,
    outline = Color(0xFFD1D1D6),
    outlineVariant = LightOceanSurfaceVariant,
    error = AppleRed,
    onError = PureWhite
)

val BazzShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun BazzTheme(
    useLightMode: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = if (useLightMode) BazzLightColorScheme else BazzOledDarkColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = BazzTypography,
        shapes = BazzShapes,
        content = content
    )
}
