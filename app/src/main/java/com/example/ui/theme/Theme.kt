package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val EytatyeColorScheme = darkColorScheme(
    primary = EmeraldPrimary,
    onPrimary = EmeraldOnPrimary,
    primaryContainer = EmeraldDim,
    onPrimaryContainer = EmeraldBright,
    secondary = EmeraldBright,
    onSecondary = EmeraldOnPrimary,
    secondaryContainer = SlateSurfaceElevated,
    onSecondaryContainer = TextPrimary,
    tertiary = AmberFocus,
    onTertiary = SlateBg,
    tertiaryContainer = AmberDim,
    onTertiaryContainer = AmberFocus,
    background = SlateBg,
    onBackground = TextPrimary,
    surface = SlateSurface,
    onSurface = TextPrimary,
    surfaceVariant = SlateSurfaceElevated,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = SlateBg,
    surfaceContainerLow = SlateSurface,
    surfaceContainer = SlateSurfaceElevated,
    surfaceContainerHigh = SlateSurfaceHigh,
    outline = SlateOutline,
    outlineVariant = SlateOutline,
    error = AlertRed,
    onError = TextPrimary,
    errorContainer = AlertRedDim,
    onErrorContainer = AlertRed
)

@Composable
fun EytatyeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = EytatyeColorScheme,
        typography = EytatyeTypography,
        content = content
    )
}
