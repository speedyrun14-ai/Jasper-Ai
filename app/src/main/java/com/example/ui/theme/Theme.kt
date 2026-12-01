package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val JasperObsidianColorScheme = darkColorScheme(
    primary = JasperAccent,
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
    surfaceContainerLowest = JasperBackground,
    surfaceContainerLow = JasperSurface,
    surfaceContainer = JasperSurfaceVariant,
    surfaceContainerHigh = JasperSurfaceContainer,
    outline = JasperOutline,
    outlineVariant = JasperOutlineVariant,
    error = JasperError,
    onError = JasperOnError,
    errorContainer = JasperErrorContainer,
    onErrorContainer = JasperOnErrorContainer
)

private val JasperShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

/**
 * Jasper enforces its signature Obsidian, Crimson, and Metallic Silver dark theme
 * derived directly from the Jasper geometric emblem.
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
