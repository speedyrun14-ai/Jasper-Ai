package com.example.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.ui.components.JasperOrbAvatar
import com.example.ui.theme.JasperPrimary
import com.example.ui.theme.JasperSurfaceContainerLow
import com.example.ui.theme.JasperTextPrimary
import com.example.ui.theme.JasperTextSecondary

@Composable
fun AboutSettingsSection() {
    var activeLegalDialog by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier.testTag("about_settings_section"),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        LiquidGlassSectionLabel("Application")
        LiquidGlassGroupCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                JasperOrbAvatar(size = 48.dp, animationsEnabled = false)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        text = "Jasper",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = JasperTextPrimary
                    )
                    Text(
                        text = "Version ${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.bodySmall,
                        color = JasperTextSecondary
                    )
                }
            }

            LiquidGlassSubCard {
                Text(
                    text = "Your thoughtful personal assistant for writing, image understanding, document Q&A, research, notes, and everyday tasks—both online and on-device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = JasperTextSecondary
                )
            }
        }

        LiquidGlassSectionLabel("Policies & Quick Help")
        LiquidGlassGroupCard(contentPadding = false) {
            SettingsHubRow(
                icon = Icons.Outlined.PrivacyTip,
                title = "Privacy Policy",
                subtitle = "Account isolation, memory controls & data export",
                testTag = "about_privacy_policy_row",
                onClick = { activeLegalDialog = "privacy" }
            )
            LiquidGlassInsetDivider()
            SettingsHubRow(
                icon = Icons.Outlined.Description,
                title = "Terms of Use",
                subtitle = "Responsible assistant usage guidelines",
                testTag = "about_terms_row",
                onClick = { activeLegalDialog = "terms" }
            )
            LiquidGlassInsetDivider()
            SettingsHubRow(
                icon = Icons.AutoMirrored.Outlined.HelpOutline,
                title = "Help & Tips",
                subtitle = "Photos, documents, languages & memory shortcuts",
                testTag = "about_help_row",
                onClick = { activeLegalDialog = "help" }
            )
        }

        HelpSupportSettingsSection()
    }

    when (activeLegalDialog) {
        "privacy" -> AlertDialog(
            onDismissRequest = { activeLegalDialog = null },
            containerColor = JasperSurfaceContainerLow,
            titleContentColor = JasperTextPrimary,
            textContentColor = JasperTextSecondary,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Privacy Summary") },
            text = {
                Text(
                    "Your conversations, uploaded document extracts, notes, bookmarks, and personal memories are scoped strictly to your signed-in account. " +
                        "Sensitive secrets such as passwords or keys are automatically skipped from Memory, and you can export or erase your data anytime under Privacy & Files."
                )
            },
            confirmButton = {
                TextButton(onClick = { activeLegalDialog = null }) { Text("Close") }
            }
        )

        "terms" -> AlertDialog(
            onDismissRequest = { activeLegalDialog = null },
            containerColor = JasperSurfaceContainerLow,
            titleContentColor = JasperTextPrimary,
            textContentColor = JasperTextSecondary,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Terms of Use") },
            text = {
                Text(
                    "Jasper helps you write, brainstorm, analyze documents and images, and organize information. " +
                        "Please verify critical medical, legal, or financial details independently."
                )
            },
            confirmButton = {
                TextButton(onClick = { activeLegalDialog = null }) { Text("Close") }
            }
        )

        "help" -> AlertDialog(
            onDismissRequest = { activeLegalDialog = null },
            containerColor = JasperSurfaceContainerLow,
            titleContentColor = JasperTextPrimary,
            textContentColor = JasperTextSecondary,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Quick Tips") },
            text = {
                Text(
                    "• Tap + in the message bar to take a photo, pick images, or attach PDF, Word, Excel, PowerPoint, and text files.\n" +
                        "• Say \"Remember that I prefer concise steps\" to save a personal preference.\n" +
                        "• Switch preferred language to Auto, English, Hinglish, Hindi, Urdu, or Kashmiri under General.\n" +
                        "• Tap Bookmark under any reply to save it under Settings -> Memory."
                )
            },
            confirmButton = {
                TextButton(onClick = { activeLegalDialog = null }) { Text("Got it") }
            }
        )
    }
}
