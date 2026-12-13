package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val JasperObsidianColorScheme = darkColorScheme(
    primary = JasperPrimary,
    onPrimary = JasperOnPrimary,
    primaryContainer = JasperPrimaryContainer,
    onPrimaryContainer = JasperOnPrimaryContainer,
    secondary = JasperSecondary,
    onSecondary = JasperOnSecondary,
    secondaryContainer = JasperSecondaryContainer,
    onSecondaryContainer = JasperOnSecondaryContainer,
    tertiary = JasperTertiary,
    onTertiary = JasperOnTertiary,
    tertiaryContainer = JasperTertiaryContainer,
    onTertiaryContainer = JasperOnTertiaryContainer,
    background = JasperBackground,
    onBackground = JasperTextPrimary,
    surface = JasperSurface,
    onSurface = JasperTextPrimary,
    surfaceVariant = JasperSurfaceVariant,
    onSurfaceVariant = JasperTextSecondary,
    surfaceContainerLowest = JasperSurfaceContainerLowest,
    surfaceContainerLow = JasperSurfaceContainerLow,
    surfaceContainer = JasperSurfaceContainer,
    surfaceContainerHigh = JasperSurfaceContainerHigh,
    surfaceContainerHighest = JasperSurfaceContainerHighest,
    outline = JasperOutline,
    outlineVariant = JasperOutlineVariant,
    error = JasperError,
    onError = JasperOnError,
    errorContainer = JasperErrorContainer,
    onErrorContainer = JasperOnErrorContainer
)

private val JasperShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

/**
 * Obsidian & iOS 26 Liquid Glass Monochrome Theme for Jasper AI:
 * Surface (#131315), Container Low (#1B1B1D), Container (#201F21), Container High (#2A2A2C),
 * Pure White Primary (#FFFFFF), Text Primary (#F4F4F5), Secondary (#A1A1AA).
 */
@Composable
fun JasperTheme(
    fontScale: Float = 1.0f,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = JasperObsidianColorScheme,
        typography = jasperTypography(fontScale),
        shapes = JasperShapes,
        content = content
    )
}
