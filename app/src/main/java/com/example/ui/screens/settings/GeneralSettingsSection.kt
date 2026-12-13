package com.example.ui.screens.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.auth.currentAuthProviderLabel
import com.example.data.model.Conciseness
import com.example.data.model.ResponseStyle
import com.example.data.model.UserSettingsRecord
import com.example.ui.components.JasperOrbAvatar
import com.example.ui.components.jasperOutlinedTextFieldColors
import com.example.ui.theme.JasperError
import com.example.ui.theme.JasperOnPrimary
import com.example.ui.theme.JasperOutline
import com.example.ui.theme.JasperPrimary
import com.example.ui.theme.JasperSuccess
import com.example.ui.theme.JasperSurfaceContainerHighest
import com.example.ui.theme.JasperSurfaceContainerLow
import com.example.ui.theme.JasperTextPrimary
import com.example.ui.theme.JasperTextSecondary
import kotlin.math.roundToInt

@Composable
fun GeneralSettingsSection(
    userDisplayName: String,
    userEmail: String?,
    userPhotoUrl: String?,
    settings: UserSettingsRecord,
    onUpdateSettings: (UserSettingsRecord) -> Unit,
    onSignOut: () -> Unit
) {
    val selectedStyle = ResponseStyle.fromWire(settings.responseStyle)
    val selectedConciseness = Conciseness.fromWire(settings.conciseness)
    val languageOptions = listOf("Auto", "English", "Hinglish", "Hindi", "Urdu", "Kashmiri")
    val currentLanguage = languageOptions.firstOrNull {
        it.equals(settings.language, ignoreCase = true)
    } ?: settings.language.ifBlank { "English" }

    var draftInstructions by remember(settings.customInstructions) {
        mutableStateOf(settings.customInstructions)
    }
    var savedBanner by remember { mutableStateOf(false) }
    var showSignOutConfirm by remember { mutableStateOf(false) }
    var sliderScale by remember(settings.fontScale) {
        mutableFloatStateOf(settings.fontScale.toFloat().coerceIn(0.85f, 1.35f))
    }

    Column(
        modifier = Modifier.testTag("general_settings_section"),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        LiquidGlassSectionLabel("Account")
        LiquidGlassGroupCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!userPhotoUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = userPhotoUrl,
                        contentDescription = "Profile photo",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                    )
                } else {
                    JasperOrbAvatar(size = 54.dp, animationsEnabled = false)
                }
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = userDisplayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = JasperTextPrimary
                    )
                    val providerLabel = remember { currentAuthProviderLabel() }
                    Text(
                        text = userEmail?.takeIf { it.isNotBlank() } ?: "$providerLabel Account",
                        style = MaterialTheme.typography.bodySmall,
                        color = JasperTextSecondary
                    )
                    Spacer(Modifier.size(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Outlined.VerifiedUser,
                            contentDescription = null,
                            tint = JasperSuccess,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = if (providerLabel == "Jasper") "Signed in" else "Signed in with $providerLabel",
                            style = MaterialTheme.typography.labelSmall,
                            color = JasperTextPrimary
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onSignOut,
                    border = BorderStroke(1.dp, JasperOutline),
                    shape = CircleShape,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("switch_google_account_button")
                ) {
                    Icon(Icons.Outlined.SwapHoriz, contentDescription = null, tint = JasperTextPrimary, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Switch Account", color = JasperTextPrimary)
                }

                OutlinedButton(
                    onClick = { showSignOutConfirm = true },
                    border = BorderStroke(1.dp, JasperError.copy(alpha = 0.55f)),
                    shape = CircleShape,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("section_sign_out_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.Logout,
                        contentDescription = null,
                        tint = JasperError,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Sign Out", color = JasperError)
                }
            }
        }

        LiquidGlassSectionLabel("Language & Style")
        LiquidGlassGroupCard {
            SettingsSectionHeader(
                title = "Conversation Style",
                subtitle = "Choose response language, tone, and level of detail"
            )

            SettingsChoiceChipGroup(
                label = "Preferred Language",
                options = languageOptions,
                selected = currentLanguage,
                optionLabel = { it },
                onSelect = { lang -> onUpdateSettings(settings.copy(language = lang)) },
                tagPrefix = "language"
            )

            SettingsChoiceChipGroup(
                label = "Tone",
                options = ResponseStyle.entries.toList(),
                selected = selectedStyle,
                optionLabel = { it.label },
                onSelect = { onUpdateSettings(settings.copy(responseStyle = it.wireValue)) },
                tagPrefix = "style"
            )

            SettingsChoiceChipGroup(
                label = "Detail Level",
                options = Conciseness.entries.toList(),
                selected = selectedConciseness,
                optionLabel = { it.label },
                onSelect = { onUpdateSettings(settings.copy(conciseness = it.wireValue)) },
                tagPrefix = "detail"
            )
        }

        LiquidGlassGroupCard {
            SettingsSectionHeader(
                title = "Custom Instructions",
                subtitle = "Guide Jasper on your preferred format, role, or coding conventions"
            )

            OutlinedTextField(
                value = draftInstructions,
                onValueChange = {
                    if (it.length <= 500) {
                        draftInstructions = it
                        savedBanner = false
                    }
                },
                label = { Text("Custom instructions") },
                placeholder = { Text("e.g., Reply concisely with Kotlin examples, match my language automatically") },
                minLines = 3,
                maxLines = 6,
                shape = RoundedCornerShape(16.dp),
                colors = jasperOutlinedTextFieldColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("custom_instructions_input")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "${draftInstructions.length}/500 characters",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (savedBanner) JasperSuccess else JasperTextSecondary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (draftInstructions.isNotBlank()) {
                        OutlinedButton(
                            onClick = {
                                draftInstructions = ""
                                savedBanner = true
                                onUpdateSettings(settings.copy(customInstructions = ""))
                            },
                            shape = CircleShape,
                            border = BorderStroke(1.dp, JasperOutline),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("clear_custom_instructions_button")
                        ) {
                            Icon(Icons.Outlined.Clear, contentDescription = null, tint = JasperTextPrimary)
                            Spacer(Modifier.width(4.dp))
                            Text("Clear", color = JasperTextPrimary)
                        }
                    }
                    Button(
                        onClick = {
                            val trimmed = draftInstructions.trim()
                            draftInstructions = trimmed
                            savedBanner = true
                            onUpdateSettings(settings.copy(customInstructions = trimmed))
                        },
                        enabled = draftInstructions.trim() != settings.customInstructions.trim(),
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = JasperPrimary,
                            contentColor = JasperOnPrimary
                        ),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("save_custom_instructions_button")
                    ) {
                        Icon(Icons.Outlined.Check, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text(if (savedBanner) "Saved" else "Save")
                    }
                }
            }
        }

        LiquidGlassSectionLabel("Display & Typography")
        LiquidGlassGroupCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Font Scale",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = JasperTextPrimary
                    )
                    Text(
                        text = "Adjust text readability across Jasper (${(sliderScale * 100f).roundToInt()}%)",
                        style = MaterialTheme.typography.bodySmall,
                        color = JasperTextSecondary
                    )
                }
                if (kotlin.math.abs(sliderScale - 1.0f) > 0.02f) {
                    TextButton(
                        onClick = {
                            sliderScale = 1.0f
                            onUpdateSettings(settings.copy(fontScale = 1.0))
                        },
                        modifier = Modifier.testTag("reset_font_scale_button")
                    ) {
                        Text("Reset", color = JasperPrimary)
                    }
                }
            }

            Slider(
                value = sliderScale,
                onValueChange = { sliderScale = ((it * 20f).roundToInt() / 20f).coerceIn(0.85f, 1.35f) },
                onValueChangeFinished = {
                    val quantized = ((sliderScale * 20f).roundToInt() / 20f).coerceIn(0.85f, 1.35f).toDouble()
                    onUpdateSettings(settings.copy(fontScale = quantized))
                },
                valueRange = 0.85f..1.35f,
                steps = 9,
                colors = SliderDefaults.colors(
                    thumbColor = JasperPrimary,
                    activeTrackColor = JasperPrimary,
                    inactiveTrackColor = JasperSurfaceContainerHighest
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("font_scale_slider")
            )

            LiquidGlassInsetDivider()

            SettingsToggleRow(
                title = "Smooth Animations",
                subtitle = "Subtle orb floating, blinking, and panel transitions",
                checked = settings.animationsEnabled,
                onCheckedChange = { onUpdateSettings(settings.copy(animationsEnabled = it)) },
                testTag = "switch_animations"
            )

            LiquidGlassInsetDivider()

            SettingsToggleRow(
                title = "Compact Chat Layout",
                subtitle = "Tighter vertical spacing between conversation turns",
                checked = settings.compactChatLayout,
                onCheckedChange = { onUpdateSettings(settings.copy(compactChatLayout = it)) },
                testTag = "switch_compact_layout"
            )
        }
    }

    if (showSignOutConfirm) {
        AlertDialog(
            onDismissRequest = { showSignOutConfirm = false },
            containerColor = JasperSurfaceContainerLow,
            titleContentColor = JasperTextPrimary,
            textContentColor = JasperTextSecondary,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Sign Out") },
            text = { Text("Sign out of Jasper on this device? Your chats and memories remain saved in your account.") },
            confirmButton = {
                Button(
                    onClick = {
                        showSignOutConfirm = false
                        onSignOut()
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = JasperPrimary,
                        contentColor = JasperOnPrimary
                    ),
                    modifier = Modifier.testTag("confirm_sign_out_button")
                ) {
                    Text("Sign Out")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSignOutConfirm = false }) { Text("Cancel", color = JasperTextSecondary) }
            }
        )
    }
}
