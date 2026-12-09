package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

val LocalTrackerColors = staticCompositionLocalOf { LightTrackerColors }

val TrackerColors: TrackerColorPalette
    @Composable
    @ReadOnlyComposable
    get() = LocalTrackerColors.current

private val SamygrapherLightColorScheme = lightColorScheme(
    primary = LightTrackerColors.orangePrimary,
    onPrimary = Color.White,
    primaryContainer = LightTrackerColors.orangeSoftBg,
    onPrimaryContainer = LightTrackerColors.orangePrimaryPressed,
    secondary = LightTrackerColors.shootBlue,
    onSecondary = Color.White,
    secondaryContainer = LightTrackerColors.shootBlueSoftBg,
    onSecondaryContainer = LightTrackerColors.stageSentText,
    tertiary = LightTrackerColors.paidGreen,
    onTertiary = Color.White,
    tertiaryContainer = LightTrackerColors.paidGreenSoftBg,
    onTertiaryContainer = LightTrackerColors.paymentPaidText,
    background = LightTrackerColors.pageBackground,
    onBackground = LightTrackerColors.inkPrimary,
    surface = LightTrackerColors.cardSurface,
    onSurface = LightTrackerColors.inkPrimary,
    surfaceVariant = LightTrackerColors.surfaceSoft,
    onSurfaceVariant = LightTrackerColors.inkSecondary,
    surfaceContainerLowest = LightTrackerColors.cardSurface,
    surfaceContainerLow = LightTrackerColors.pageBackground,
    surfaceContainer = LightTrackerColors.cardSurface,
    surfaceContainerHigh = LightTrackerColors.surfaceSoft,
    surfaceContainerHighest = Color(0xFFECE6DC),
    outline = LightTrackerColors.cardBorder,
    outlineVariant = LightTrackerColors.dashedLine,
    error = LightTrackerColors.dangerRed,
    onError = Color.White,
    errorContainer = LightTrackerColors.dangerSoftBg,
    onErrorContainer = LightTrackerColors.dangerRed
)

private val SamygrapherDarkColorScheme = darkColorScheme(
    primary = DarkTrackerColors.orangePrimary,
    onPrimary = Color.White,
    primaryContainer = DarkTrackerColors.orangeSoftBg,
    onPrimaryContainer = Color(0xFFFDBA74),
    secondary = DarkTrackerColors.shootBlue,
    onSecondary = Color.White,
    secondaryContainer = DarkTrackerColors.shootBlueSoftBg,
    onSecondaryContainer = DarkTrackerColors.stageSentText,
    tertiary = DarkTrackerColors.paidGreen,
    onTertiary = Color(0xFF052E16),
    tertiaryContainer = DarkTrackerColors.paidGreenSoftBg,
    onTertiaryContainer = DarkTrackerColors.paymentPaidText,
    background = DarkTrackerColors.pageBackground,
    onBackground = DarkTrackerColors.inkPrimary,
    surface = DarkTrackerColors.cardSurface,
    onSurface = DarkTrackerColors.inkPrimary,
    surfaceVariant = DarkTrackerColors.surfaceSoft,
    onSurfaceVariant = DarkTrackerColors.inkSecondary,
    surfaceContainerLowest = Color(0xFF0E0D0C),
    surfaceContainerLow = DarkTrackerColors.pageBackground,
    surfaceContainer = DarkTrackerColors.cardSurface,
    surfaceContainerHigh = DarkTrackerColors.surfaceSoft,
    surfaceContainerHighest = Color(0xFF302C28),
    outline = DarkTrackerColors.cardBorder,
    outlineVariant = DarkTrackerColors.dashedLine,
    error = DarkTrackerColors.dangerRed,
    onError = Color(0xFF3A0A0A),
    errorContainer = DarkTrackerColors.dangerSoftBg,
    onErrorContainer = DarkTrackerColors.dangerRed
)

val SamygrapherShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun SamygrapherTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val trackerPalette = if (darkTheme) DarkTrackerColors else LightTrackerColors
    val materialScheme = if (darkTheme) SamygrapherDarkColorScheme else SamygrapherLightColorScheme

    CompositionLocalProvider(LocalTrackerColors provides trackerPalette) {
        MaterialTheme(
            colorScheme = materialScheme,
            typography = SamygrapherTypography,
            shapes = SamygrapherShapes,
            content = content
        )
    }
}
