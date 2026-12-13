package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Sleek OLED Companion Palette (matching Apple-inspired pitch-black dark surfaces)
val OledBlack = Color(0xFF000000)
val DarkCardSurface = Color(0xFF1C1C1E)
val DarkElevatedSurface = Color(0xFF2C2C2E)
val DarkPillActive = Color(0xFF48484A)
val DarkHairline = Color(0xFF2C2C2E)

val PureWhite = Color(0xFFFFFFFF)
val SecondaryWhite = Color(0xFFE5E5EA)
val MutedGray = Color(0xFF8E8E93)

val AppleGreen = Color(0xFF34C759)
val AppleBlue = Color(0xFF0A84FF)
val AppleRed = Color(0xFFFF453A)
val AppleOrange = Color(0xFFFF9F0A)

// Preserved semantic aliases so existing components seamlessly inherit the sleek dark OLED theme
val OceanBlue = OledBlack
val DeepOcean = Color(0xFF111113)
val MidnightOcean = OledBlack
val SecondaryBlue = DarkElevatedSurface
val ElevatedBlue = DarkCardSurface
val SurfaceBlue = DarkCardSurface
val LightBlue = AppleBlue
val IceBlue = Color(0xFF64D2FF)
val MutedBlue = MutedGray
val SubtleBorderBlue = DarkHairline

val SuccessGreen = AppleGreen
val WarningOrange = AppleOrange
val ErrorRed = AppleRed

// Light mode alternative (selectable in Settings)
val LightOceanBackground = Color(0xFFF2F2F7)
val LightOceanSurface = Color(0xFFFFFFFF)
val LightOceanSurfaceVariant = Color(0xFFE5E5EA)
val LightOceanTextPrimary = Color(0xFF000000)
val LightOceanTextSecondary = Color(0xFF6C6C70)
