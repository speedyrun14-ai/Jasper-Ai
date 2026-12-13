package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.JasperBackground
import com.example.ui.theme.JasperGlassBorder
import com.example.ui.theme.JasperGlassGradientBottom
import com.example.ui.theme.JasperGlassGradientTop
import com.example.ui.theme.JasperGlassHighlight
import com.example.ui.theme.JasperGlassPillBorder
import com.example.ui.theme.JasperGlassPillGradientBottom
import com.example.ui.theme.JasperGlassPillGradientTop
import com.example.ui.theme.JasperGlassPillHighlight
import com.example.ui.theme.JasperGlassSurface
import com.example.ui.theme.JasperOutline
import com.example.ui.theme.JasperPrimary
import com.example.ui.theme.JasperSurfaceContainerHigh
import com.example.ui.theme.JasperSurfaceContainerLow
import com.example.ui.theme.JasperTextMuted
import com.example.ui.theme.JasperTextPrimary
import com.example.ui.theme.JasperTextSecondary

/**
 * Obsidian #131315 backdrop with subtle monochrome white radial ambient light
 * matching the supplied HTML designs (Home 0.42f/0.09f, Chat 0.18f/0.06f,
 * Settings 0.15f/0.10f, Login 0.24f/0.10f).
 */
@Composable
fun ObsidianTexturedBackground(
    modifier: Modifier = Modifier,
    ambientCenterYRatio: Float = 0.42f,
    ambientPeakAlpha: Float = 0.09f,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(JasperBackground)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            drawRect(color = JasperBackground)

            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.White.copy(alpha = ambientPeakAlpha),
                        Color.White.copy(alpha = ambientPeakAlpha * 0.33f),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.50f, h * ambientCenterYRatio),
                    radius = size.maxDimension * 0.58f
                )
            )
        }
        content()
    }
}

fun liquidGlassBorderBrush(isPill: Boolean = false): Brush {
    val top = if (isPill) JasperGlassPillHighlight else JasperGlassHighlight
    val mid = if (isPill) JasperGlassPillBorder else JasperGlassBorder
    val bottom = if (isPill) Color.White.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.08f)
    return Brush.verticalGradient(colors = listOf(top, mid, bottom))
}

fun liquidGlassFillBrush(isPill: Boolean = false): Brush {
    return if (isPill) {
        Brush.verticalGradient(
            colors = listOf(
                JasperGlassPillGradientTop,
                JasperGlassPillGradientBottom
            )
        )
    } else {
        Brush.linearGradient(
            colors = listOf(
                JasperGlassGradientTop,
                JasperGlassGradientBottom
            ),
            start = Offset.Zero,
            end = Offset(600f, 600f)
        )
    }
}

/**
 * iOS 26 Liquid Glass container (matches CSS `.liquid-glass`).
 */
@Composable
fun LiquidGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(16.dp),
    isPill: Boolean = false,
    borderWidth: Dp = 1.dp,
    content: @Composable BoxScope.() -> Unit
) {
    val fillBrush = liquidGlassFillBrush(isPill = isPill)
    val borderBrush = liquidGlassBorderBrush(isPill = isPill)
    val topSpecular = if (isPill) JasperGlassPillHighlight else JasperGlassHighlight

    Box(
        modifier = modifier
            .shadow(
                elevation = if (isPill) 8.dp else 10.dp,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = 0.45f),
                spotColor = Color.Black.copy(alpha = 0.45f),
                clip = false
            )
            .clip(shape)
            .background(color = Color(0xFF19191C).copy(alpha = 0.78f), shape = shape)
            .background(brush = fillBrush, shape = shape)
            .border(width = borderWidth, brush = borderBrush, shape = shape)
            .drawBehind {
                drawLine(
                    color = topSpecular,
                    start = Offset(size.width * 0.12f, 1.dp.toPx()),
                    end = Offset(size.width * 0.88f, 1.dp.toPx()),
                    strokeWidth = 0.8.dp.toPx()
                )
            },
        content = content
    )
}

/**
 * Liquid Glass Circular Top Bar Action Button (48.dp minimum accessibility hit target,
 * crisp 40.dp Liquid Glass circle matching HTML header icon buttons).
 */
@Composable
fun LiquidGlassTopIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = JasperTextPrimary
) {
    Box(
        modifier = modifier
            .size(48.dp)
            .minimumInteractiveComponentSize()
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        LiquidGlassSurface(
            shape = CircleShape,
            isPill = true,
            modifier = Modifier.size(40.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier
                    .size(20.dp)
                    .align(Alignment.Center)
            )
        }
    }
}

/**
 * Centered Top Brand / Conversation Title Liquid Glass Pill.
 */
@Composable
fun LiquidGlassBrandPill(
    text: String = "Jasper AI",
    icon: ImageVector = Icons.Filled.AutoAwesome,
    trailingIcon: ImageVector? = null,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val clickableModifier = if (onClick != null) {
        modifier
            .height(48.dp)
            .minimumInteractiveComponentSize()
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
    } else {
        modifier
    }

    Box(
        modifier = clickableModifier,
        contentAlignment = Alignment.Center
    ) {
        LiquidGlassSurface(
            shape = CircleShape,
            isPill = true
        ) {
            Row(
                modifier = Modifier
                    .widthIn(max = 210.dp)
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = JasperTextPrimary,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = text,
                    style = MaterialTheme.typography.labelLarge,
                    color = JasperTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (trailingIcon != null) {
                    Icon(
                        imageVector = trailingIcon,
                        contentDescription = null,
                        tint = JasperTextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun jasperGlassBorderBrush(
    crimsonAccent: Boolean = false,
    tealAccent: Boolean = false
): Brush {
    val _unused = crimsonAccent || tealAccent
    return liquidGlassBorderBrush(isPill = false)
}

@Composable
fun JasperGlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(16.dp),
    containerColor: Color = JasperGlassSurface,
    crimsonAccent: Boolean = false,
    tealAccent: Boolean = false,
    borderWidth: Dp = 1.dp,
    tonalElevation: Dp = 0.dp,
    content: @Composable () -> Unit
) {
    val _unused = crimsonAccent || tealAccent
    Surface(
        shape = shape,
        color = containerColor,
        tonalElevation = tonalElevation,
        border = BorderStroke(
            width = borderWidth,
            brush = liquidGlassBorderBrush(isPill = false)
        ),
        modifier = modifier,
        content = content
    )
}

@Composable
fun jasperOutlinedTextFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = JasperSurfaceContainerLow,
    unfocusedContainerColor = JasperSurfaceContainerLow,
    focusedBorderColor = Color.White.copy(alpha = 0.34f),
    unfocusedBorderColor = JasperOutline,
    focusedTextColor = JasperTextPrimary,
    unfocusedTextColor = JasperTextPrimary,
    cursorColor = JasperPrimary,
    focusedLabelColor = JasperTextPrimary,
    unfocusedLabelColor = JasperTextSecondary,
    focusedPlaceholderColor = JasperTextMuted,
    unfocusedPlaceholderColor = JasperTextMuted,
    focusedLeadingIconColor = JasperTextPrimary,
    unfocusedLeadingIconColor = JasperTextSecondary,
    focusedTrailingIconColor = JasperTextPrimary,
    unfocusedTrailingIconColor = JasperTextSecondary
)
