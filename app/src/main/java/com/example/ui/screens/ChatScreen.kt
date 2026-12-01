package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.AddComment
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.LocalConversationEntity
import com.example.data.local.LocalMessageEntity
import com.example.data.model.AttachmentInfo
import com.example.data.model.Citation
import com.example.data.model.JasperJson
import com.example.data.model.UserSettingsRecord
import com.example.ui.components.AttachmentChip
import com.example.ui.components.CitationChipsRow
import com.example.ui.components.ErrorRetryBanner
import com.example.ui.components.JasperTypingDots
import com.example.ui.components.MarkdownText
import com.example.ui.components.OfflineStatusBanner
import com.example.ui.theme.JasperAccent
import com.example.ui.theme.JasperBackground
import com.example.ui.theme.JasperError
import com.example.ui.theme.JasperOnError
import com.example.ui.theme.JasperOnPrimary
import com.example.ui.theme.JasperOutline
import com.example.ui.theme.JasperOutlineVariant
import com.example.ui.theme.JasperPrimary
import com.example.ui.theme.JasperPrimaryContainer
import com.example.ui.theme.JasperSecondary
import com.example.ui.theme.JasperSecondaryContainer
import com.example.ui.theme.JasperSurface
import com.example.ui.theme.JasperSurfaceVariant
import com.example.ui.theme.JasperTextMuted
import com.example.ui.theme.JasperTextSecondary
import com.example.ui.theme.JasperUserBubble
import com.example.ui.theme.JasperUserBubbleText
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    isWideScreen: Boolean,
    conversations: List<LocalConversationEntity>,
    activeConversationId: String?,
    messages: List<LocalMessageEntity>,
    pendingAttachments: List<AttachmentInfo>,
    editingMessage: LocalMessageEntity?,
    activeModelLabel: String,
    settings: UserSettingsRecord,
    isOnline: Boolean,
    isGenerating: Boolean,
    generationStatus: String,
    streamingContent: String,
    errorBanner: String?,
    onDismissError: () -> Unit,
    onSelectConversation: (String) -> Unit,
    onNewChat: () -> Unit,
    onSendMessage: (String) -> Unit,
    onStopGeneration: () -> Unit,
    onRegenerate: () -> Unit,
    onRetryFailed: (LocalMessageEntity) -> Unit,
    onBeginEditMessage: (LocalMessageEntity) -> Unit,
    onCancelEdit: () -> Unit,
    onAttachUri: (Uri, Boolean) -> Unit,
    onRemoveAttachment: (String) -> Unit,
    onRenameConversation: (LocalConversationEntity, String) -> Unit,
    onTogglePin: (LocalConversationEntity) -> Unit,
    onToggleArchive: (LocalConversationEntity) -> Unit,
    onDeleteConversation: (String) -> Unit,
    onExportConversation: suspend (String) -> String,
    onOpenModels: () -> Unit
) {
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    val activeConversation = conversations.firstOrNull { it.id == activeConversationId }
    var showTopMenu by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<LocalConversationEntity?>(null) }
    var renameText by remember { mutableStateOf("") }

    val docPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onAttachUri(uri, false)
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onAttachUri(uri, true)
    }

    val historyPane: @Composable () -> Unit = {
        ConversationHistoryPanel(
            conversations = conversations,
            activeConversationId = activeConversationId,
            onSelect = { id ->
                onSelectConversation(id)
                scope.launch { drawerState.close() }
            },
            onNewChat = {
                onNewChat()
                scope.launch { drawerState.close() }
            },
            onRename = { conv ->
                renameTarget = conv
                renameText = conv.title
            },
            onTogglePin = onTogglePin,
            onToggleArchive = onToggleArchive,
            onDelete = onDeleteConversation
        )
    }

    val mainChatContent: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(JasperBackground)
        ) {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = JasperSurface),
                navigationIcon = {
                    if (!isWideScreen) {
                        IconButton(
                            onClick = { scope.launch { drawerState.open() } },
                            modifier = Modifier.testTag("chat_history_drawer_button")
                        ) {
                            Icon(Icons.Outlined.Menu, contentDescription = "Open chat history")
                        }
                    }
                },
                title = {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Image(
                                painter = painterResource(id = R.drawable.ic_jasper_logo),
                                contentDescription = null,
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = activeConversation?.title ?: "Jasper",
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = activeModelLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = JasperSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable { onOpenModels() }
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = onNewChat,
                        modifier = Modifier.testTag("new_chat_button")
                    ) {
                        Icon(Icons.Outlined.AddComment, contentDescription = "New chat")
                    }
                    if (activeConversation != null) {
                        Box {
                            IconButton(
                                onClick = { showTopMenu = true },
                                modifier = Modifier.testTag("chat_options_button")
                            ) {
                                Icon(Icons.Outlined.MoreVert, contentDescription = "Conversation options")
                            }
                            DropdownMenu(
                                expanded = showTopMenu,
                                onDismissRequest = { showTopMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Rename") },
                                    leadingIcon = { Icon(Icons.Outlined.DriveFileRenameOutline, null) },
                                    onClick = {
                                        showTopMenu = false
                                        renameTarget = activeConversation
                                        renameText = activeConversation.title
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(if (activeConversation.pinned) "Unpin" else "Pin") },
                                    leadingIcon = { Icon(Icons.Outlined.PushPin, null) },
                                    onClick = {
                                        showTopMenu = false
                                        onTogglePin(activeConversation)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(if (activeConversation.archived) "Restore" else "Archive") },
                                    leadingIcon = {
                                        Icon(
                                            if (activeConversation.archived) Icons.Outlined.Unarchive else Icons.Outlined.Archive,
                                            null
                                        )
                                    },
                                    onClick = {
                                        showTopMenu = false
                                        onToggleArchive(activeConversation)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Export Markdown") },
                                    leadingIcon = { Icon(Icons.Outlined.Share, null) },
                                    onClick = {
                                        showTopMenu = false
                                        scope.launch {
                                            val md = onExportConversation(activeConversation.id)
                                            val intent = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/markdown"
                                                putExtra(Intent.EXTRA_SUBJECT, activeConversation.title)
                                                putExtra(Intent.EXTRA_TEXT, md)
                                            }
                                            context.startActivity(Intent.createChooser(intent, "Export Chat"))
                                        }
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Delete", color = JasperError) },
                                    leadingIcon = { Icon(Icons.Outlined.DeleteOutline, null, tint = JasperError) },
                                    onClick = {
                                        showTopMenu = false
                                        onDeleteConversation(activeConversation.id)
                                    }
                                )
                            }
                        }
                    }
                }
            )
            HorizontalDivider(color = JasperOutline)
            OfflineStatusBanner(visible = !isOnline)
            ErrorRetryBanner(message = errorBanner, onDismiss = onDismissError)

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                ChatMessageArea(
                    messages = messages,
                    settings = settings,
                    isGenerating = isGenerating,
                    generationStatus = generationStatus,
                    streamingContent = streamingContent,
                    onStarterClick = onSendMessage,
                    onCopyText = { clipboard.setText(AnnotatedString(it)) },
                    onEditUserMessage = onBeginEditMessage,
                    onRegenerate = onRegenerate,
                    onRetryFailed = onRetryFailed
                )
            }

            ChatComposerBar(
                pendingAttachments = pendingAttachments,
                editingMessage = editingMessage,
                isGenerating = isGenerating,
                onSend = onSendMessage,
                onStop = onStopGeneration,
                onCancelEdit = onCancelEdit,
                onPickDocument = {
                    docPickerLauncher.launch(
                        arrayOf("application/pdf", "text/*", "application/json", "application/xml")
                    )
                },
                onPickImage = {
                    photoPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                onRemoveAttachment = onRemoveAttachment
            )
        }
    }

    if (isWideScreen) {
        Row(modifier = Modifier.fillMaxSize()) {
            Surface(
                color = JasperSurface,
                border = BorderStroke(1.dp, JasperOutline),
                modifier = Modifier
                    .width(290.dp)
                    .fillMaxHeight()
            ) {
                historyPane()
            }
            Box(modifier = Modifier.weight(1f)) {
                mainChatContent()
            }
        }
    } else {
        ModalNavigationDrawer(
            drawerState = drawerState,
            drawerContent = {
                ModalDrawerSheet(
                    drawerContainerColor = JasperSurface,
                    modifier = Modifier.width(308.dp)
                ) {
                    historyPane()
                }
            }
        ) {
            mainChatContent()
        }
    }

    if (renameTarget != null) {
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename conversation") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    singleLine = true,
                    label = { Text("Title") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        renameTarget?.let { onRenameConversation(it, renameText) }
                        renameTarget = null
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun ConversationHistoryPanel(
    conversations: List<LocalConversationEntity>,
    activeConversationId: String?,
    onSelect: (String) -> Unit,
    onNewChat: () -> Unit,
    onRename: (LocalConversationEntity) -> Unit,
    onTogglePin: (LocalConversationEntity) -> Unit,
    onToggleArchive: (LocalConversationEntity) -> Unit,
    onDelete: (String) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var tabIndex by rememberSaveable { mutableIntStateOf(0) } // 0 = Active, 1 = Archived

    val filtered = remember(conversations, searchQuery, tabIndex) {
        conversations
            .filter { if (tabIndex == 0) !it.archived else it.archived }
            .filter {
                searchQuery.isBlank() ||
                    it.title.contains(searchQuery, ignoreCase = true) ||
                    it.lastMessagePreview.contains(searchQuery, ignoreCase = true)
            }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Conversations", style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = onNewChat) {
                Icon(Icons.Outlined.AddComment, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("New")
            }
        }

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Search chats...") },
            leadingIcon = { Icon(Icons.Outlined.Search, null, modifier = Modifier.size(18.dp)) },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("conversation_search_input")
        )

        Spacer(Modifier.height(8.dp))

        TabRow(
            selectedTabIndex = tabIndex,
            containerColor = JasperSurface,
            contentColor = JasperAccent
        ) {
            Tab(selected = tabIndex == 0, onClick = { tabIndex = 0 }, text = { Text("Active") })
            Tab(selected = tabIndex == 1, onClick = { tabIndex = 1 }, text = { Text("Archived") })
        }

        Spacer(Modifier.height(8.dp))

        if (filtered.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (tabIndex == 0) "No matching conversations yet." else "No archived conversations.",
                    style = MaterialTheme.typography.bodySmall,
                    color = JasperTextMuted
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(filtered, key = { it.id }) { conv ->
                    ConversationRowItem(
                        conv = conv,
                        isSelected = conv.id == activeConversationId,
                        onClick = { onSelect(conv.id) },
                        onRename = { onRename(conv) },
                        onTogglePin = { onTogglePin(conv) },
                        onToggleArchive = { onToggleArchive(conv) },
                        onDelete = { onDelete(conv.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ConversationRowItem(
    conv: LocalConversationEntity,
    isSelected: Boolean,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onTogglePin: () -> Unit,
    onToggleArchive: () -> Unit,
    onDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    val dateFmt = remember { SimpleDateFormat("MMM d", Locale.getDefault()) }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (isSelected) JasperPrimaryContainer.copy(alpha = 0.6f) else JasperSurfaceVariant.copy(alpha = 0.45f),
        border = if (isSelected) BorderStroke(1.dp, JasperPrimary.copy(alpha = 0.4f)) else null,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (conv.pinned) {
                        Icon(
                            Icons.Outlined.PushPin,
                            contentDescription = "Pinned",
                            tint = JasperAccent,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(
                        text = conv.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "${dateFmt.format(Date(conv.updatedAtMillis))} • ${conv.messageCount} msg",
                    style = MaterialTheme.typography.labelSmall,
                    color = JasperTextMuted
                )
            }
            Box {
                IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Outlined.MoreVert, contentDescription = "Conversation actions", modifier = Modifier.size(18.dp))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(text = { Text("Rename") }, onClick = { menuOpen = false; onRename() })
                    DropdownMenuItem(
                        text = { Text(if (conv.pinned) "Unpin" else "Pin") },
                        onClick = { menuOpen = false; onTogglePin() }
                    )
                    DropdownMenuItem(
                        text = { Text(if (conv.archived) "Restore" else "Archive") },
                        onClick = { menuOpen = false; onToggleArchive() }
                    )
                    DropdownMenuItem(
                        text = { Text("Delete", color = JasperError) },
                        onClick = { menuOpen = false; onDelete() }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChatMessageArea(
    messages: List<LocalMessageEntity>,
    settings: UserSettingsRecord,
    isGenerating: Boolean,
    generationStatus: String,
    streamingContent: String,
    onStarterClick: (String) -> Unit,
    onCopyText: (String) -> Unit,
    onEditUserMessage: (LocalMessageEntity) -> Unit,
    onRegenerate: () -> Unit,
    onRetryFailed: (LocalMessageEntity) -> Unit
) {
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size, streamingContent.length, isGenerating) {
        val targetIdx = if (isGenerating) messages.size else (messages.size - 1)
        if (targetIdx >= 0) {
            runCatching { listState.animateScrollToItem(targetIdx) }
        }
    }

    if (messages.isEmpty() && !isGenerating) {
        val starters = listOf(
            "Explain CRISPR gene editing",
            "Calculate (245 * 18) + sqrt(1024)",
            "Convert 72 F to C",
            "How can you help me?"
        )
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Surface(
                    shape = CircleShape,
                    color = JasperBackground,
                    border = BorderStroke(1.5.dp, JasperOutlineVariant),
                    modifier = Modifier.size(70.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_jasper_logo),
                        contentDescription = "Jasper assistant",
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape),
                        contentScale = ContentScale.Crop
                    )
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    text = "How can I help today?",
                    style = MaterialTheme.typography.headlineSmall
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Ask a question, get help writing, summarize a file, or try a quick calculation.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = JasperTextSecondary
                )
                Spacer(Modifier.height(20.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    starters.forEach { prompt ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = JasperSurface,
                            border = BorderStroke(1.dp, JasperOutlineVariant),
                            modifier = Modifier.clickable { onStarterClick(prompt) }
                        ) {
                            Text(
                                text = prompt,
                                style = MaterialTheme.typography.bodySmall,
                                color = JasperAccent,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                            )
                        }
                    }
                }
            }
        }
        return
    }

    val verticalPadding = if (settings.compactChatLayout) 6.dp else 10.dp

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(verticalPadding),
        modifier = Modifier.fillMaxSize()
    ) {
        items(messages, key = { it.id }) { msg ->
            val isLastAssistant = msg.role == "assistant" && msg.id == messages.lastOrNull()?.id
            AnimatedVisibility(
                visible = true,
                enter = if (settings.animationsEnabled) fadeIn() + slideInVertically { it / 8 } else fadeIn()
            ) {
                MessageBubbleRow(
                    message = msg,
                    isLastAssistant = isLastAssistant,
                    compact = settings.compactChatLayout,
                    onCopy = { onCopyText(msg.content) },
                    onEdit = { onEditUserMessage(msg) },
                    onRegenerate = onRegenerate,
                    onRetry = { onRetryFailed(msg) }
                )
            }
        }

        if (isGenerating) {
            item(key = "streaming_bubble") {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = JasperSurface,
                        border = BorderStroke(1.dp, JasperOutline),
                        modifier = Modifier
                            .widthIn(max = 680.dp)
                            .fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                JasperTypingDots(animationsEnabled = settings.animationsEnabled)
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = generationStatus.ifBlank { "Thinking..." },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = JasperSecondary
                                )
                            }
                            if (streamingContent.isNotBlank()) {
                                Spacer(Modifier.height(10.dp))
                                MarkdownText(markdown = streamingContent)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MessageBubbleRow(
    message: LocalMessageEntity,
    isLastAssistant: Boolean,
    compact: Boolean,
    onCopy: () -> Unit,
    onEdit: () -> Unit,
    onRegenerate: () -> Unit,
    onRetry: () -> Unit
) {
    val isUser = message.role == "user"
    val attachments = remember(message.attachmentsJson) {
        runCatching { JasperJson.codec.decodeFromString<List<AttachmentInfo>>(message.attachmentsJson) }
            .getOrDefault(emptyList())
    }
    val citations = remember(message.citationsJson) {
        runCatching { JasperJson.codec.decodeFromString<List<Citation>>(message.citationsJson) }
            .getOrDefault(emptyList())
    }
    val timeText = remember(message.createdAtMillis) {
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(message.createdAtMillis))
    }

    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = if (isUser) Alignment.CenterEnd else Alignment.Center
    ) {
        if (isUser) {
            Column(
                horizontalAlignment = Alignment.End,
                modifier = Modifier.widthIn(max = 560.dp)
            ) {
                if (attachments.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        attachments.forEach { att -> AttachmentChip(attachment = att) }
                    }
                    Spacer(Modifier.height(4.dp))
                }
                Surface(
                    shape = RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp),
                    color = JasperUserBubble
                ) {
                    Text(
                        text = message.content,
                        style = MaterialTheme.typography.bodyLarge,
                        color = JasperUserBubbleText,
                        modifier = Modifier.padding(
                            horizontal = 14.dp,
                            vertical = if (compact) 8.dp else 11.dp
                        )
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(timeText, style = MaterialTheme.typography.labelSmall, color = JasperTextMuted)
                    IconButton(onClick = onEdit, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Outlined.Edit, contentDescription = "Edit message", tint = JasperTextMuted, modifier = Modifier.size(14.dp))
                    }
                    IconButton(onClick = onCopy, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy message", tint = JasperTextMuted, modifier = Modifier.size(14.dp))
                    }
                }
            }
        } else {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = JasperSurface,
                border = BorderStroke(
                    1.dp,
                    if (message.errorFlag) JasperError.copy(alpha = 0.5f) else JasperOutline
                ),
                modifier = Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(if (compact) 12.dp else 15.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Image(
                                painter = painterResource(id = R.drawable.ic_jasper_logo),
                                contentDescription = null,
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(CircleShape)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Jasper", style = MaterialTheme.typography.labelLarge)
                            val showEnginePill = message.engineMode.isNotBlank() &&
                                message.engineMode != "Standard" &&
                                message.engineMode != "Stopped" &&
                                message.engineMode != "Error" &&
                                message.engineMode != "user_input" &&
                                !message.engineMode.contains("Fallback", ignoreCase = true)
                            if (showEnginePill) {
                                Spacer(Modifier.width(8.dp))
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = JasperSecondaryContainer
                                ) {
                                    Text(
                                        text = message.engineMode,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = JasperSecondary,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                        Text(timeText, style = MaterialTheme.typography.labelSmall, color = JasperTextMuted)
                    }

                    Spacer(Modifier.height(8.dp))
                    MarkdownText(markdown = message.content)

                    if (citations.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        CitationChipsRow(citations = citations)
                    }

                    Spacer(Modifier.height(6.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = onCopy,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Icon(Icons.Outlined.ContentCopy, null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Copy", style = MaterialTheme.typography.labelSmall)
                        }
                        if (message.errorFlag) {
                            TextButton(
                                onClick = onRetry,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Icon(Icons.Outlined.Refresh, null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Retry", style = MaterialTheme.typography.labelSmall)
                            }
                        } else if (isLastAssistant) {
                            TextButton(
                                onClick = onRegenerate,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Icon(Icons.Outlined.Refresh, null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Regenerate", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatComposerBar(
    pendingAttachments: List<AttachmentInfo>,
    editingMessage: LocalMessageEntity?,
    isGenerating: Boolean,
    onSend: (String) -> Unit,
    onStop: () -> Unit,
    onCancelEdit: () -> Unit,
    onPickDocument: () -> Unit,
    onPickImage: () -> Unit,
    onRemoveAttachment: (String) -> Unit
) {
    var text by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(editingMessage?.id) {
        if (editingMessage != null) {
            text = editingMessage.content
        }
    }

    Surface(
        color = JasperSurface,
        border = BorderStroke(1.dp, JasperOutline),
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            if (editingMessage != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(JasperPrimaryContainer.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Editing message", style = MaterialTheme.typography.labelMedium, color = JasperAccent)
                    IconButton(onClick = {
                        text = ""
                        onCancelEdit()
                    }, modifier = Modifier.size(24.dp)) {
                        Icon(Icons.Outlined.Close, contentDescription = "Cancel edit", modifier = Modifier.size(16.dp))
                    }
                }
                Spacer(Modifier.height(6.dp))
            }

            if (pendingAttachments.isNotEmpty()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(bottom = 6.dp)
                ) {
                    pendingAttachments.forEach { att ->
                        AttachmentChip(attachment = att, onRemove = { onRemoveAttachment(att.id) })
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.Bottom,
                modifier = Modifier.fillMaxWidth()
            ) {
                IconButton(
                    onClick = onPickDocument,
                    enabled = !isGenerating,
                    modifier = Modifier.testTag("attach_document_button")
                ) {
                    Icon(Icons.Outlined.AttachFile, contentDescription = "Attach document")
                }
                IconButton(
                    onClick = onPickImage,
                    enabled = !isGenerating,
                    modifier = Modifier.testTag("attach_image_button")
                ) {
                    Icon(Icons.Outlined.Image, contentDescription = "Attach image")
                }

                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    placeholder = { Text("Message Jasper...") },
                    maxLines = 5,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = JasperPrimary,
                        unfocusedBorderColor = JasperOutline,
                        focusedContainerColor = JasperBackground,
                        unfocusedContainerColor = JasperBackground
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("chat_input_field")
                )

                Spacer(Modifier.width(8.dp))

                if (isGenerating) {
                    FilledIconButton(
                        onClick = onStop,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = JasperError,
                            contentColor = JasperOnError
                        ),
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("stop_generation_button")
                    ) {
                        Icon(Icons.Outlined.StopCircle, contentDescription = "Stop generation")
                    }
                } else {
                    FilledIconButton(
                        onClick = {
                            val toSend = text
                            text = ""
                            onSend(toSend)
                        },
                        enabled = text.isNotBlank() || pendingAttachments.isNotEmpty(),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = JasperPrimary,
                            contentColor = JasperOnPrimary
                        ),
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("send_message_button")
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = "Send message")
                    }
                }
            }
        }
    }
}
