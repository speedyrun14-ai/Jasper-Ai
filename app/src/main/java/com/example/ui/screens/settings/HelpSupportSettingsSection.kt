package com.example.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.theme.JasperTextPrimary
import com.example.ui.theme.JasperTextSecondary

@Composable
fun HelpSupportSettingsSection() {
    Column(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.testTag("help_support_section")
    ) {
        SettingsGroupCard {
            SettingsSectionHeader(
                title = "Using Jasper Effectively",
                subtitle = "Practical guides for chat, memory, images, and files"
            )

            HelpGuideCard(
                icon = Icons.Outlined.Psychology,
                title = "Long-Term Memory & Context",
                body = "Say \"Remember that I prefer concise Kotlin examples\" or manage saved memories under Settings -> Memory. You can also ask \"Continue what we discussed earlier\" to pick up prior topics."
            )

            HelpGuideCard(
                icon = Icons.Outlined.Image,
                title = "Photos, Screenshots & Documents",
                body = "Tap + in the chat bar to take a photo with your camera, pick images from your gallery, or attach PDF, Word (.doc, .docx), Excel (.xls, .xlsx), PowerPoint (.ppt, .pptx), and text files. Scanned PDFs are rendered visually for inspection, and you can ask follow-up questions across turns."
            )

            HelpGuideCard(
                icon = Icons.Outlined.Language,
                title = "Language, Font Scale & Tone",
                body = "Choose Auto, English, Hinglish, Hindi, Urdu, or Kashmiri, tune response depth and tone, or adjust the Font Scale slider under General."
            )

            HelpGuideCard(
                icon = Icons.Outlined.Wifi,
                title = "Connection & Retry Troubleshooting",
                body = "If a reply fails due to a weak connection or temporary delay, tap Retry directly on the error message—Jasper reuses your original message without creating duplicate prompts."
            )

            HelpGuideCard(
                icon = Icons.Outlined.AutoAwesome,
                title = "Multi-Step Agent & Notes",
                body = "Open Agent Workspace from the top-left sidebar menu for multi-step research plans, or manage extracted document passages and notes in Files & Notes."
            )
        }
    }
}

@Composable
private fun HelpGuideCard(
    icon: ImageVector,
    title: String,
    body: String
) {
    LiquidGlassSubCard {
        Row(verticalAlignment = Alignment.Top) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = JasperTextPrimary,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    color = JasperTextPrimary
                )
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodySmall,
                    color = JasperTextSecondary
                )
            }
        }
    }
}
