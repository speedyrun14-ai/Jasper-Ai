package com.example.ui.screens.settings

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.UserSettingsRecord
import com.example.intelligence.ImageQuotaStatus
import com.example.ui.components.jasperOutlinedTextFieldColors
import com.example.ui.theme.JasperError
import com.example.ui.theme.JasperOnPrimary
import com.example.ui.theme.JasperOutline
import com.example.ui.theme.JasperPrimary
import com.example.ui.theme.JasperSurface
import com.example.ui.theme.JasperTextPrimary
import com.example.ui.theme.JasperTextSecondary
import kotlinx.coroutines.launch

@Composable
fun PrivacyAndFilesSettingsSection(
    settings: UserSettingsRecord,
    onUpdateSettings: (UserSettingsRecord) -> Unit,
    onExportAllDataJson: suspend () -> String,
    onClearKnowledgeCache: () -> Unit = {},
    onClearAllMemories: () -> Unit,
    onClearAllChats: () -> Unit,
    imageGatewayUrl: String = "",
    imageQuotaStatus: ImageQuotaStatus? = null,
    onSaveImageGatewayUrl: (String) -> Unit = {},
    onRefreshImageQuota: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showClearMemoriesConfirm by remember { mutableStateOf(false) }
    var showClearChatsConfirm by remember { mutableStateOf(false) }
    var gatewayDraft by remember(imageGatewayUrl) { mutableStateOf(imageGatewayUrl) }

    Column(
        modifier = Modifier.testTag("privacy_files_settings_section"),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        LiquidGlassSectionLabel("Files & Media Permissions")
        LiquidGlassGroupCard(
            modifier = Modifier.testTag("privacy_files_formats_card")
        ) {
            SettingsSectionHeader(
                title = "Attachments & Photo Access",
                subtitle = "Privacy-preserving media and document handling"
            )

            LiquidGlassSubCard {
                Row(verticalAlignment = Alignment.Top) {
                    Icon(
                        imageVector = Icons.Outlined.PhotoLibrary,
                        contentDescription = null,
                        tint = JasperTextPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Private Photo Selection",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = JasperTextPrimary
                        )
                        Text(
                            text = "Only photos you explicitly choose are shared with Jasper. Camera access is requested only when taking a new photo.",
                            style = MaterialTheme.typography.bodySmall,
                            color = JasperTextSecondary
                        )
                    }
                }
            }

            LiquidGlassSubCard {
                Row(verticalAlignment = Alignment.Top) {
                    Icon(
                        imageVector = Icons.Outlined.Description,
                        contentDescription = null,
                        tint = JasperTextPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Supported Document Formats (Up to 25 MB)",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = JasperTextPrimary
                        )
                        Text(
                            text = "PDF (.pdf), Word (.doc, .docx), Excel (.xls, .xlsx), PowerPoint (.ppt, .pptx), and plain text or code files (.txt, .csv, .json, .md).",
                            style = MaterialTheme.typography.bodySmall,
                            color = JasperTextSecondary
                        )
                    }
                }
            }
        }

        LiquidGlassSectionLabel("Image Generation Gateway")
        LiquidGlassGroupCard(
            modifier = Modifier.testTag("image_gateway_card")
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AutoAwesome,
                        contentDescription = null,
                        tint = JasperTextPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Jasper Image Service",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = JasperTextPrimary
                        )
                        val quotaText = if (imageQuotaStatus != null) {
                            "${imageQuotaStatus.remaining} / ${imageQuotaStatus.dailyLimit} images remaining in 24h window"
                        } else {
                            "Daily quota: 7 images per 24h (enforced by your Jasper backend)"
                        }
                        Text(
                            text = quotaText,
                            style = MaterialTheme.typography.bodySmall,
                            color = JasperTextSecondary
                        )
                    }
                }
                IconButton(
                    onClick = onRefreshImageQuota,
                    modifier = Modifier.testTag("refresh_image_quota_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = "Refresh image quota",
                        tint = JasperTextSecondary
                    )
                }
            }

            OutlinedTextField(
                value = gatewayDraft,
                onValueChange = { gatewayDraft = it },
                singleLine = true,
                label = { Text("Jasper Backend URL (HTTPS)") },
                placeholder = { Text("https://your-jasper-server.example.com") },
                colors = jasperOutlinedTextFieldColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("image_gateway_url_input")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { onSaveImageGatewayUrl(gatewayDraft.trim()) },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = JasperPrimary,
                        contentColor = JasperOnPrimary
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("save_image_gateway_button")
                ) {
                    Text("Save Gateway URL")
                }
                if (imageGatewayUrl.isNotBlank() || gatewayDraft.isNotBlank()) {
                    OutlinedButton(
                        onClick = {
                            gatewayDraft = ""
                            onSaveImageGatewayUrl("")
                        },
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, JasperOutline),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("clear_image_gateway_button")
                    ) {
                        Text("Reset", color = JasperTextPrimary)
                    }
                }
            }
        }

        LiquidGlassSectionLabel("Privacy & Research Controls")
        LiquidGlassGroupCard {
            SettingsSectionHeader(
                title = "Knowledge & Citations",
                subtitle = "Control public lookups, source citations, and task approvals"
            )

            SettingsToggleRow(
                title = "Online Knowledge Lookup",
                subtitle = "Look up public factual summaries when connected",
                checked = settings.webKnowledgeEnabled,
                onCheckedChange = { onUpdateSettings(settings.copy(webKnowledgeEnabled = it)) },
                testTag = "switch_web_knowledge"
            )
            LiquidGlassInsetDivider()
            SettingsToggleRow(
                title = "Show Source Citations",
                subtitle = "Attach verifiable source links on research replies",
                checked = settings.citationsEnabled,
                onCheckedChange = { onUpdateSettings(settings.copy(citationsEnabled = it)) },
                testTag = "switch_citations"
            )
            LiquidGlassInsetDivider()
            SettingsToggleRow(
                title = "Ask Before Saving Notes",
                subtitle = "Confirm before saving notes from Workspace tasks",
                checked = settings.confirmActionsEnabled,
                onCheckedChange = { onUpdateSettings(settings.copy(confirmActionsEnabled = it)) },
                testTag = "switch_confirm_actions"
            )

            OutlinedButton(
                onClick = onClearKnowledgeCache,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, JasperOutline),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("clear_knowledge_cache_button")
            ) {
                Icon(Icons.Outlined.CleaningServices, contentDescription = null, tint = JasperTextPrimary)
                Spacer(Modifier.width(8.dp))
                Text("Clear Cached Knowledge Summaries", color = JasperTextPrimary)
            }
        }

        LiquidGlassSectionLabel("Your Account Data")
        LiquidGlassGroupCard {
            SettingsSectionHeader(
                title = "Export & Data Deletion",
                subtitle = "Export an archive or erase stored account history"
            )

            OutlinedButton(
                onClick = {
                    scope.launch {
                        val json = onExportAllDataJson()
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "application/json"
                            putExtra(Intent.EXTRA_SUBJECT, "Jasper Account Export")
                            putExtra(Intent.EXTRA_TEXT, json)
                        }
                        context.startActivity(Intent.createChooser(sendIntent, "Export Jasper Data"))
                    }
                },
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, JasperOutline),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("export_data_button")
            ) {
                Icon(Icons.Outlined.Download, contentDescription = null, tint = JasperTextPrimary)
                Spacer(Modifier.width(8.dp))
                Text("Export My Data", color = JasperTextPrimary)
            }

            OutlinedButton(
                onClick = { showClearMemoriesConfirm = true },
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, JasperError.copy(alpha = 0.55f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("clear_memories_data_button")
            ) {
                Icon(Icons.Outlined.DeleteOutline, contentDescription = null, tint = JasperError)
                Spacer(Modifier.width(8.dp))
                Text("Clear All Memories", color = JasperError)
            }

            OutlinedButton(
                onClick = { showClearChatsConfirm = true },
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, JasperError.copy(alpha = 0.7f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("clear_chats_button")
            ) {
                Icon(Icons.Outlined.DeleteOutline, contentDescription = null, tint = JasperError)
                Spacer(Modifier.width(8.dp))
                Text("Clear All Chat History", color = JasperError)
            }
        }
    }

    if (showClearMemoriesConfirm) {
        AlertDialog(
            onDismissRequest = { showClearMemoriesConfirm = false },
            containerColor = JasperSurface,
            titleContentColor = JasperTextPrimary,
            textContentColor = JasperTextSecondary,
            shape = RoundedCornerShape(22.dp),
            title = { Text("Clear All Memories?") },
            text = { Text("This deletes all saved preferences and personal memories from your account.") },
            confirmButton = {
                Button(
                    onClick = {
                        showClearMemoriesConfirm = false
                        onClearAllMemories()
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = JasperError)
                ) {
                    Text("Clear All")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearMemoriesConfirm = false }) { Text("Cancel") }
            }
        )
    }

    if (showClearChatsConfirm) {
        AlertDialog(
            onDismissRequest = { showClearChatsConfirm = false },
            containerColor = JasperSurface,
            titleContentColor = JasperTextPrimary,
            textContentColor = JasperTextSecondary,
            shape = RoundedCornerShape(22.dp),
            title = { Text("Clear All Chat History?") },
            text = { Text("This permanently removes all conversations and uploaded image attachments for your account.") },
            confirmButton = {
                Button(
                    onClick = {
                        showClearChatsConfirm = false
                        onClearAllChats()
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = JasperError),
                    modifier = Modifier.testTag("confirm_clear_chats_button")
                ) {
                    Text("Clear All")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearChatsConfirm = false }) { Text("Cancel") }
            }
        )
    }
}
