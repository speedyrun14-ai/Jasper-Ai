package com.example.ui.screens.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.components.LiquidGlassSurface
import com.example.ui.theme.JasperError
import com.example.ui.theme.JasperOnError
import com.example.ui.theme.JasperOnPrimary
import com.example.ui.theme.JasperOutline
import com.example.ui.theme.JasperPrimary
import com.example.ui.theme.JasperSurfaceContainerHigh
import com.example.ui.theme.JasperSurfaceContainerHighest
import com.example.ui.theme.JasperSurfaceContainerLow
import com.example.ui.theme.JasperTextMuted
import com.example.ui.theme.JasperTextPrimary
import com.example.ui.theme.JasperTextSecondary

enum class SettingsSection(
    val title: String,
    val subtitle: String
) {
    HUB("Settings", "General, AI Models, Memory & Privacy"),
    GENERAL("General", "Account, language, style & typography"),
    AI_MODELS("AI Models", "Online status, on-device AI & runtime"),
    MEMORY("Memory", "Personal context, bookmarks & chat history"),
    PRIVACY_FILES("Privacy & Files", "Attachments, permissions, citations & export"),
    NOTIFICATIONS("Notifications", "Reminders & reply alerts"),
    ABOUT("About Jasper", "App info, developer, legal & tips")
}

@Composable
fun LiquidGlassGroupCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(24.dp),
    accentTint: Color? = null,
    contentPadding: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    val _unused = accentTint
    LiquidGlassSurface(
        shape = shape,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = if (contentPadding) {
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            } else {
                Modifier.fillMaxWidth()
            },
            verticalArrangement = if (contentPadding) Arrangement.spacedBy(12.dp) else Arrangement.Top,
            content = content
        )
    }
}

@Composable
fun LiquidGlassSubCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(16.dp),
    accentTint: Color? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val _unused = accentTint
    Surface(
        shape = shape,
        color = JasperSurfaceContainerLow,
        border = BorderStroke(1.dp, JasperOutline),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content
        )
    }
}

@Composable
fun LiquidGlassSectionLabel(
    text: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = JasperTextSecondary,
        modifier = modifier.padding(horizontal = 8.dp, vertical = 2.dp)
    )
}

@Composable
fun LiquidGlassIconBadge(
    icon: ImageVector,
    tint: Color = JasperTextPrimary,
    destructive: Boolean = false,
    modifier: Modifier = Modifier
) {
    val bgColor = if (destructive) JasperError else JasperSurfaceContainerHigh
    val iconColor = if (destructive) JasperOnError else tint

    Box(
        modifier = modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(bgColor),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconColor,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
fun LiquidGlassInsetDivider() {
    HorizontalDivider(
        color = JasperOutline,
        thickness = 1.dp
    )
}

/**
 * Monochrome iOS 26 Pill Switch matching jasper_settings.html:
 * White track (#FFFFFF) & #131315 thumb when checked;
 * #353437 track & #A1A1AA thumb when unchecked.
 */
@Composable
fun LiquidGlassToggleSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    testTag: String? = null
) {
    val trackColor by animateColorAsState(
        targetValue = when {
            !enabled -> JasperSurfaceContainerLow
            checked -> JasperPrimary
            else -> JasperSurfaceContainerHighest
        },
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "liquid_switch_track"
    )
    val thumbColor by animateColorAsState(
        targetValue = when {
            !enabled -> JasperTextMuted
            checked -> JasperOnPrimary
            else -> JasperTextSecondary
        },
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "liquid_switch_thumb_color"
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 24.dp else 4.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "liquid_switch_thumb"
    )

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(48.dp)
                .height(28.dp)
                .clip(CircleShape)
                .background(trackColor),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .offset(x = thumbOffset)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(thumbColor)
            )
        }
    }
}

@Composable
fun SettingsGroupCard(
    modifier: Modifier = Modifier,
    crimsonAccent: Boolean = false,
    tealAccent: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val _unused = crimsonAccent || tealAccent
    LiquidGlassGroupCard(
        modifier = modifier,
        contentPadding = true,
        content = content
    )
}

@Composable
fun SettingsSectionHeader(
    title: String,
    subtitle: String? = null
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = JasperTextPrimary
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = JasperTextSecondary
            )
        }
    }
}

@Composable
fun SettingsHubRow(
    icon: ImageVector,
    title: String,
    subtitle: String = "",
    testTag: String,
    badgeText: String? = null,
    iconTint: Color = JasperTextPrimary,
    destructive: Boolean = false,
    trailingText: String? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LiquidGlassIconBadge(icon = icon, tint = iconTint, destructive = destructive)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = JasperTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = JasperTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (!trailingText.isNullOrBlank()) {
            Text(
                text = trailingText,
                style = MaterialTheme.typography.bodySmall,
                color = JasperTextSecondary,
                modifier = Modifier.padding(end = 6.dp)
            )
        }
        if (!badgeText.isNullOrBlank()) {
            LiquidGlassSurface(
                shape = CircleShape,
                isPill = true
            ) {
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall,
                    color = JasperTextPrimary,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
            Spacer(Modifier.width(6.dp))
        }
        Icon(
            imageVector = Icons.Outlined.ChevronRight,
            contentDescription = null,
            tint = JasperTextSecondary,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
    enabled: Boolean = true
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 50.dp)
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = if (enabled) JasperTextPrimary else JasperTextSecondary
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = JasperTextSecondary
            )
        }
        Spacer(Modifier.width(12.dp))
        LiquidGlassToggleSwitch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            testTag = testTag
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> SettingsChoiceChipGroup(
    label: String,
    options: List<T>,
    selected: T,
    optionLabel: (T) -> String,
    onSelect: (T) -> Unit,
    tagPrefix: String
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = JasperTextSecondary
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            options.forEach { option ->
                val isSelected = option == selected
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelect(option) },
                    label = { Text(optionLabel(option)) },
                    shape = CircleShape,
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = JasperPrimary,
                        selectedLabelColor = JasperOnPrimary,
                        containerColor = JasperSurfaceContainerHigh,
                        labelColor = JasperTextSecondary
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = isSelected,
                        borderColor = JasperOutline,
                        selectedBorderColor = JasperPrimary
                    ),
                    modifier = Modifier.testTag("${tagPrefix}_${optionLabel(option).lowercase().replace(" ", "_")}")
                )
            }
        }
    }
}
