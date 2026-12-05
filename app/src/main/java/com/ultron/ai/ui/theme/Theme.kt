package com.ultron.ai.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val UltronBlack = Color(0xFF000000)
val UltronSurface = Color(0xFF0A0908)
val UltronSurfaceElevated = Color(0xFF14110E)
val UltronOrange = Color(0xFFFF6D00)
val UltronGold = Color(0xFFFFB300)
val UltronAmberGlow = Color(0xFFFFD54F)
val UltronCrimson = Color(0xFFFF3D00)
val UltronTextPrimary = Color(0xFFFFF8E7)
val UltronTextMuted = Color(0xFFA89882)
val UltronOutline = Color(0x4DFF6D00)

private val UltronDarkColorScheme = darkColorScheme(
    primary = UltronOrange,
    onPrimary = UltronBlack,
    primaryContainer = Color(0xFF2B1300),
    onPrimaryContainer = UltronGold,
    secondary = UltronGold,
    onSecondary = UltronBlack,
    secondaryContainer = Color(0xFF261C00),
    onSecondaryContainer = UltronAmberGlow,
    tertiary = UltronCrimson,
    onTertiary = UltronBlack,
    background = UltronBlack,
    onBackground = UltronTextPrimary,
    surface = UltronSurface,
    onSurface = UltronTextPrimary,
    surfaceVariant = UltronSurfaceElevated,
    onSurfaceVariant = UltronTextMuted,
    outline = UltronOutline,
    outlineVariant = Color(0x33FFB300),
    error = Color(0xFFFF5252),
    onError = UltronBlack
)

@Composable
fun UltronTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = UltronDarkColorScheme,
        typography = UltronTypography,
        content = content
    )
}
