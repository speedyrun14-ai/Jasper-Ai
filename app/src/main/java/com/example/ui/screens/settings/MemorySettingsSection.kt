package com.example.ui.screens.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BookmarkRemove
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.LocalConversationEntity
import com.example.data.local.LocalMemoryEntity
import com.example.data.local.LocalMessageEntity
import com.example.data.model.MemoryType
import com.example.data.model.UserSettingsRecord
import com.example.ui.components.jasperOutlinedTextFieldColors
import com.example.ui.theme.JasperAccent
import com.example.ui.theme.JasperCrimson
import com.example.ui.theme.JasperError
import com.example.ui.theme.JasperOnCrimson
import com.example.ui.theme.JasperOnPrimary
import com.example.ui.theme.JasperPrimary
import com.example.ui.theme.JasperSurface
import com.example.ui.theme.JasperTeal
import com.example.ui.theme.JasperTealContainer
import com.example.ui.theme.JasperTextPrimary
import com.example.ui.theme.JasperTextSecondary
import java.text.DateFormat
import java.util.Date

@Composable
fun MemorySettingsSection(
    settings: UserSettingsRecord,
    memories: List<LocalMemoryEntity>,
    onUpdateSettings: (UserSettingsRecord) -> Unit,
    onAddMemory: (MemoryType, String) -> Unit,
    onUpdateMemory: (LocalMemoryEntity, String, MemoryType) -> Unit,
    onDeleteMemory: (String) -> Unit,
    onClearAllMemories: () -> Unit,
    bookmarkedMessages: List<LocalMessageEntity> = emptyList(),
    onRemoveBookmark: (String) -> Unit = {},
    conversations: List<LocalConversationEntity> = emptyList(),
    onToggleArchive: (LocalConversationEntity) -> Unit = {},
    onDeleteConversation: (String) -> Unit = {},
    onClearAllChats: () -> Unit = {}
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var selectedTypeFilter by remember { mutableStateOf<MemoryType?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var editingMemory by remember { mutableStateOf<LocalMemoryEntity?>(null) }
    var showClearAllConfirm by remember { mutableStateOf(false) }

    val filteredMemories = remember(memories, searchQuery, selectedTypeFilter) {
        memories.filter { mem ->
            val matchesType = selectedTypeFilter == null || mem.type.equals(selectedTypeFilter?.wireValue, ignoreCase = true)
            val q = searchQuery.trim()
            val matchesQuery = q.isBlank() ||
                mem.content.contains(q, ignoreCase = true) ||
                mem.keywords.contains(q, ignoreCase = true)
            matchesType && matchesQuery
        }
    }

    Column(
        modifier = Modifier.testTag("memory_settings_section"),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        LiquidGlassSectionLabel("Personal Memory")
        SettingsGroupCard {
            SettingsSectionHeader(
                title = "Personal Memory",
                subtitle = "Jasper remembers helpful preferences and context across your conversations"
            )

            SettingsToggleRow(
                title = "Use Personal Memory",
                subtitle = if (settings.memoryEnabled) {
                    "${memories.size} saved items active for future replies"
                } else {
                    "Paused — Jasper won't save or use memories"
                },
                checked = settings.memoryEnabled,
                onCheckedChange = { onUpdateSettings(settings.copy(memoryEnabled = it)) },
                testTag = "switch_memory_master"
            )

            LiquidGlassSubCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Outlined.Lock,
                        contentDescription = null,
                        tint = JasperAccent,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Private to your account. Passwords, keys, and card numbers are never stored.",
                        style = MaterialTheme.typography.bodySmall,
                        color = JasperTextSecondary
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = { showAddDialog = true },
                    enabled = settings.memoryEnabled,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = JasperCrimson,
                        contentColor = JasperOnCrimson
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("add_memory_button")
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Add Memory")
                }

                if (memories.isNotEmpty()) {
                    OutlinedButton(
                        onClick = { showClearAllConfirm = true },
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, JasperError.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("clear_all_memories_button")
                    ) {
                        Text("Clear All", color = JasperError)
                    }
                }
            }
        }

        SettingsGroupCard {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search saved memories...") },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = jasperOutlinedTextFieldColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("memory_search_input")
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedTypeFilter == null,
                    onClick = { selectedTypeFilter = null },
                    label = { Text("All (${memories.size})") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = JasperPrimary,
                        selectedLabelColor = JasperOnPrimary
                    )
                )
                MemoryType.entries.forEach { type ->
                    val count = memories.count { it.type.equals(type.wireValue, ignoreCase = true) }
                    FilterChip(
                        selected = selectedTypeFilter == type,
                        onClick = { selectedTypeFilter = type },
                        label = { Text("${type.label} ($count)") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = JasperPrimary,
                            selectedLabelColor = JasperOnPrimary
                        )
                    )
                }
            }

            if (filteredMemories.isEmpty()) {
                Text(
                    text = if (memories.isEmpty()) {
                        "No memories saved yet. Tell Jasper \"Remember that I prefer concise Kotlin examples\" or tap Add Memory."
                    } else {
                        "No memories match your current filter."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = JasperTextSecondary,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    filteredMemories.forEach { mem ->
                        LiquidGlassSubCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = MemoryType.fromWire(mem.type).label,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = JasperAccent
                                        )
                                        Text(
                                            text = DateFormat.getDateInstance(DateFormat.MEDIUM)
                                                .format(Date(mem.updatedAtMillis)),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = JasperTextSecondary
                                        )
                                    }
                                    Text(
                                        text = mem.content,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = JasperTextPrimary,
                                        modifier = Modifier.padding(top = 4.dp)
                                    )
                                }
                                IconButton(
                                    onClick = { editingMemory = mem },
                                    modifier = Modifier.testTag("edit_memory_${mem.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Edit,
                                        contentDescription = "Edit memory",
                                        tint = JasperTextSecondary
                                    )
                                }
                                IconButton(
                                    onClick = { onDeleteMemory(mem.id) },
                                    modifier = Modifier.testTag("delete_memory_${mem.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteOutline,
                                        contentDescription = "Delete memory",
                                        tint = JasperError
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        LiquidGlassSectionLabel("Bookmarked Responses")
        LiquidGlassGroupCard(
            modifier = Modifier.testTag("bookmarked_responses_section")
        ) {
            SettingsSectionHeader(
                title = "Saved Replies (${bookmarkedMessages.size})",
                subtitle = "Important answers you bookmarked in conversations"
            )

            if (bookmarkedMessages.isEmpty()) {
                Text(
                    text = "No bookmarked responses yet. Tap the bookmark icon below any Jasper reply to save it here.",
                    style = MaterialTheme.typography.bodySmall,
                    color = JasperTextSecondary
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    bookmarkedMessages.forEach { msg ->
                        LiquidGlassSubCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                                            .format(Date(msg.updatedAtMillis)),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = JasperAccent
                                    )
                                    Text(
                                        text = msg.content,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = JasperTextPrimary,
                                        maxLines = 4,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(top = 4.dp)
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        clipboard?.setPrimaryClip(ClipData.newPlainText("Jasper reply", msg.content))
                                    },
                                    modifier = Modifier.testTag("copy_bookmark_${msg.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.ContentCopy,
                                        contentDescription = "Copy bookmarked response",
                                        tint = JasperTextSecondary
                                    )
                                }
                                IconButton(
                                    onClick = { onRemoveBookmark(msg.id) },
                                    modifier = Modifier.testTag("unbookmark_msg_${msg.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.BookmarkRemove,
                                        contentDescription = "Remove bookmark",
                                        tint = JasperError
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        LiquidGlassSectionLabel("Conversation History")
        ChatHistorySettingsSection(
            conversations = conversations,
            onToggleArchive = onToggleArchive,
            onDeleteConversation = onDeleteConversation,
            onClearAllChats = onClearAllChats
        )
    }

    if (showAddDialog) {
        MemoryEditDialog(
            title = "Add Memory",
            initialContent = "",
            initialType = MemoryType.PREFERENCE,
            onDismiss = { showAddDialog = false },
            onConfirm = { type, content ->
                onAddMemory(type, content)
                showAddDialog = false
            }
        )
    }

    editingMemory?.let { target ->
        MemoryEditDialog(
            title = "Edit Memory",
            initialContent = target.content,
            initialType = MemoryType.fromWire(target.type),
            onDismiss = { editingMemory = null },
            onConfirm = { type, content ->
                onUpdateMemory(target, content, type)
                editingMemory = null
            }
        )
    }

    if (showClearAllConfirm) {
        AlertDialog(
            onDismissRequest = { showClearAllConfirm = false },
            containerColor = JasperSurface,
            titleContentColor = JasperTextPrimary,
            textContentColor = JasperTextSecondary,
            shape = RoundedCornerShape(22.dp),
            title = { Text("Clear All Memories?") },
            text = { Text("This deletes every saved preference and personal context item from your account. This action cannot be undone.") },
            confirmButton = {
                Button(
                    onClick = {
                        showClearAllConfirm = false
                        onClearAllMemories()
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = JasperError),
                    modifier = Modifier.testTag("confirm_clear_memories_button")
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
private fun MemoryEditDialog(
    title: String,
    initialContent: String,
    initialType: MemoryType,
    onDismiss: () -> Unit,
    onConfirm: (MemoryType, String) -> Unit
) {
    var content by remember(initialContent) { mutableStateOf(initialContent) }
    var selectedType by remember(initialType) { mutableStateOf(initialType) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = JasperSurface,
        titleContentColor = JasperTextPrimary,
        textContentColor = JasperTextSecondary,
        shape = RoundedCornerShape(22.dp),
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = content,
                    onValueChange = { if (it.length <= 500) content = it },
                    label = { Text("Memory note") },
                    placeholder = { Text("e.g., Prefer concise Kotlin code examples") },
                    minLines = 2,
                    maxLines = 4,
                    shape = RoundedCornerShape(12.dp),
                    colors = jasperOutlinedTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("memory_dialog_input")
                )
                SettingsChoiceChipGroup(
                    label = "Category",
                    options = MemoryType.entries.toList(),
                    selected = selectedType,
                    optionLabel = { it.label },
                    onSelect = { selectedType = it },
                    tagPrefix = "mem_type"
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(selectedType, content.trim()) },
                enabled = content.isNotBlank(),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = JasperPrimary,
                    contentColor = JasperOnPrimary
                ),
                modifier = Modifier.testTag("memory_dialog_save_button")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
