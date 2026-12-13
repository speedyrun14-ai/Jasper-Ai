package com.example.ui.screens.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.LocalConversationEntity
import com.example.ui.theme.JasperAccent
import com.example.ui.theme.JasperError
import com.example.ui.theme.JasperPrimary
import com.example.ui.theme.JasperSurface
import com.example.ui.theme.JasperTextMuted
import com.example.ui.theme.JasperTextPrimary
import com.example.ui.theme.JasperTextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ChatHistorySettingsSection(
    conversations: List<LocalConversationEntity>,
    onToggleArchive: (LocalConversationEntity) -> Unit,
    onDeleteConversation: (String) -> Unit,
    onClearAllChats: () -> Unit
) {
    val activeConversations = remember(conversations) { conversations.filter { !it.archived } }
    val archivedConversations = remember(conversations) { conversations.filter { it.archived } }
    var showClearAllConfirm by remember { mutableStateOf(false) }
    val dateFormatter = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        LiquidGlassGroupCard {
            SettingsSectionHeader(
                title = "Conversation Summary",
                subtitle = "Manage active and archived chats stored under your account"
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LiquidGlassSubCard(
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "${activeConversations.size}",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = JasperTextPrimary
                    )
                    Text(
                        text = "Active chats",
                        style = MaterialTheme.typography.labelSmall,
                        color = JasperTextSecondary
                    )
                }
                LiquidGlassSubCard(
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "${archivedConversations.size}",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = JasperPrimary
                    )
                    Text(
                        text = "Archived",
                        style = MaterialTheme.typography.labelSmall,
                        color = JasperTextSecondary
                    )
                }
            }

            if (conversations.isNotEmpty()) {
                OutlinedButton(
                    onClick = { showClearAllConfirm = true },
                    border = BorderStroke(1.dp, JasperError.copy(alpha = 0.65f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("history_clear_all_chats_button")
                ) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = null, tint = JasperError)
                    Spacer(Modifier.width(8.dp))
                    Text("Clear All Chat History", color = JasperError)
                }
            }
        }

        LiquidGlassGroupCard {
            SettingsSectionHeader(
                title = "Archived Conversations (${archivedConversations.size})",
                subtitle = "Restore archived threads back into your main sidebar"
            )

            if (archivedConversations.isEmpty()) {
                Text(
                    text = "No archived conversations right now.",
                    style = MaterialTheme.typography.bodySmall,
                    color = JasperTextMuted
                )
            } else {
                archivedConversations.forEachIndexed { idx, conv ->
                    ChatHistoryRow(
                        conversation = conv,
                        dateText = dateFormatter.format(Date(conv.updatedAtMillis)),
                        isArchived = true,
                        onToggleArchive = { onToggleArchive(conv) },
                        onDelete = { onDeleteConversation(conv.id) }
                    )
                    if (idx < archivedConversations.lastIndex) {
                        LiquidGlassInsetDivider()
                    }
                }
            }
        }

        if (activeConversations.isNotEmpty()) {
            LiquidGlassGroupCard {
                SettingsSectionHeader(
                    title = "Recent Active Conversations (${activeConversations.size})",
                    subtitle = "Archive or remove older chats"
                )
                activeConversations.take(15).forEachIndexed { idx, conv ->
                    ChatHistoryRow(
                        conversation = conv,
                        dateText = dateFormatter.format(Date(conv.updatedAtMillis)),
                        isArchived = false,
                        onToggleArchive = { onToggleArchive(conv) },
                        onDelete = { onDeleteConversation(conv.id) }
                    )
                    if (idx < minOf(activeConversations.size, 15) - 1) {
                        LiquidGlassInsetDivider()
                    }
                }
            }
        }
    }

    if (showClearAllConfirm) {
        AlertDialog(
            onDismissRequest = { showClearAllConfirm = false },
            containerColor = JasperSurface,
            titleContentColor = JasperTextPrimary,
            textContentColor = JasperTextSecondary,
            shape = RoundedCornerShape(22.dp),
            title = { Text("Clear All Chat History?") },
            text = { Text("This permanently deletes all active and archived conversations and attached files for your account.") },
            confirmButton = {
                Button(
                    onClick = {
                        showClearAllConfirm = false
                        onClearAllChats()
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = JasperError),
                    modifier = Modifier.testTag("history_confirm_clear_all_button")
                ) {
                    Text("Clear All")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearAllConfirm = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun ChatHistoryRow(
    conversation: LocalConversationEntity,
    dateText: String,
    isArchived: Boolean,
    onToggleArchive: () -> Unit,
    onDelete: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = conversation.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = JasperTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "$dateText • ${conversation.messageCount} msg",
                style = MaterialTheme.typography.labelSmall,
                color = JasperTextMuted
            )
        }
        IconButton(
            onClick = onToggleArchive,
            modifier = Modifier
                .size(40.dp)
                .testTag(if (isArchived) "restore_chat_${conversation.id}" else "archive_chat_${conversation.id}")
        ) {
            Icon(
                imageVector = if (isArchived) Icons.Outlined.Unarchive else Icons.Outlined.Archive,
                contentDescription = if (isArchived) "Restore conversation" else "Archive conversation",
                tint = JasperAccent,
                modifier = Modifier.size(19.dp)
            )
        }
        IconButton(
            onClick = onDelete,
            modifier = Modifier
                .size(40.dp)
                .testTag("delete_chat_${conversation.id}")
        ) {
            Icon(
                imageVector = Icons.Outlined.DeleteOutline,
                contentDescription = "Delete conversation",
                tint = JasperError,
                modifier = Modifier.size(19.dp)
            )
        }
    }
}
