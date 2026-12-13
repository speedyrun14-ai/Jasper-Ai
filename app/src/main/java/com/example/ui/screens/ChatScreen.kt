package com.example.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.automirrored.outlined.Subject
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AddComment
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.CardGiftcard
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.example.auth.currentAuthProviderLabel
import com.example.data.local.DeviceQwenDownloadPrefs
import com.example.data.local.DownloadedModelEntity
import com.example.data.local.LocalConversationEntity
import com.example.data.local.LocalMessageEntity
import com.example.data.model.AttachmentInfo
import com.example.data.model.Citation
import com.example.data.model.JasperJson
import com.example.data.model.UserSettingsRecord
import com.example.files.DocumentProcessor
import com.example.intelligence.ImageQuotaStatus
import com.example.intelligence.ModelDownloadProgress
import com.example.ui.components.AttachmentChip
import com.example.ui.components.CitationChipsRow
import com.example.ui.components.ErrorRetryBanner
import com.example.ui.components.ImageGenerationLoadingCard
import com.example.ui.components.JasperOrbAvatar
import com.example.ui.components.JasperTypingDots
import com.example.ui.components.LiquidGlassBrandPill
import com.example.ui.components.LiquidGlassSurface
import com.example.ui.components.LiquidGlassTopIconButton
import com.example.ui.components.MarkdownText
import com.example.ui.components.ObsidianTexturedBackground
import com.example.ui.components.Qwen3DownloadBanner
import com.example.ui.components.jasperOutlinedTextFieldColors
import com.example.ui.theme.InstrumentSansFontFamily
import com.example.ui.theme.JasperBackground
import com.example.ui.theme.JasperComposerBorder
import com.example.ui.theme.JasperComposerPlaceholder
import com.example.ui.theme.JasperComposerText
import com.example.ui.theme.JasperError
import com.example.ui.theme.JasperOnError
import com.example.ui.theme.JasperOnPrimary
import com.example.ui.theme.JasperOutline
import com.example.ui.theme.JasperPrimary
import com.example.ui.theme.JasperSurface
import com.example.ui.theme.JasperSurfaceContainer
import com.example.ui.theme.JasperSurfaceContainerHigh
import com.example.ui.theme.JasperSurfaceContainerLow
import com.example.ui.theme.JasperTextMuted
import com.example.ui.theme.JasperTextPrimary
import com.example.ui.theme.JasperTextSecondary
import com.example.ui.theme.JasperUserBubble
import com.example.ui.theme.JasperUserBubbleText
import com.example.ui.theme.PlayfairDisplayFontFamily
import com.example.ui.theme.RedHatMonoFontFamily
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    userDisplayName: String,
    userEmail: String?,
    userPhotoUrl: String?,
    conversations: List<LocalConversationEntity>,
    activeConversationId: String?,
    messages: List<LocalMessageEntity>,
    pendingAttachments: List<AttachmentInfo>,
    editingMessage: LocalMessageEntity?,
    activeModelLabel: String,
    settings: UserSettingsRecord,
    isOnline: Boolean,
    isGenerating: Boolean,
    isUploadingAttachment: Boolean = false,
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
    onOpenAgent: () -> Unit,
    onOpenKnowledge: () -> Unit,
    onOpenSettings: () -> Unit,
    onSignOut: () -> Unit,
    showNotificationPermissionBanner: Boolean = false,
    onAllowNotificationPermission: () -> Unit = {},
    onDismissNotificationPermission: () -> Unit = {},
    sharedQwen3Model: DownloadedModelEntity? = null,
    deviceQwenPrefs: DeviceQwenDownloadPrefs = DeviceQwenDownloadPrefs(),
    qwen3DownloadProgress: ModelDownloadProgress? = null,
    onOpenOfflineAiSettings: () -> Unit = {},
    onPauseQwen3Download: () -> Unit = {},
    onResumeQwen3Download: () -> Unit = {},
    onDismissQwen3Banner: () -> Unit = {},
    onCancelQwen3Download: () -> Unit = {},
    onUseMobileDataDownload: () -> Unit = {},
    onFeedbackMessage: (String, Int) -> Unit = { _, _ -> },
    onToggleBookmark: (String) -> Unit = {},
    isGeneratingImage: Boolean = false,
    imageQuotaStatus: ImageQuotaStatus? = null,
    onSaveImageToGallery: (String) -> Unit = {},
    onSaveGeneratedFile: (AttachmentInfo, Uri) -> Unit = { _, _ -> }
) {
    // Drawer is ALWAYS closed by default on launch
    var isDrawerOpen by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    BackHandler(enabled = isDrawerOpen) {
        isDrawerOpen = false
    }

    val activeConversation = conversations.firstOrNull { it.id == activeConversationId }
    val isConversationActive = activeConversation != null || messages.isNotEmpty() || isGenerating
    var showTopMenu by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<LocalConversationEntity?>(null) }
    var renameText by remember { mutableStateOf("") }
    var showSignOutConfirm by remember { mutableStateOf(false) }
    var previewImageUri by remember { mutableStateOf<String?>(null) }
    var previewDocumentAttachment by remember { mutableStateOf<AttachmentInfo?>(null) }
    var pendingSaveDocumentAttachment by remember { mutableStateOf<AttachmentInfo?>(null) }
    var localHardwareError by remember { mutableStateOf<String?>(null) }
    var pendingCameraUri by rememberSaveable { mutableStateOf<Uri?>(null) }

    var draftSeedText by remember { mutableStateOf("") }
    var draftSeedNonce by remember { mutableIntStateOf(0) }

    val docPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onAttachUri(uri, false)
    }

    val saveGeneratedDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { destUri ->
        val att = pendingSaveDocumentAttachment
        pendingSaveDocumentAttachment = null
        if (destUri != null && att != null) {
            onSaveGeneratedFile(att, destUri)
        }
    }

    val multiPhotoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 5)
    ) { uris ->
        uris.forEach { uri -> onAttachUri(uri, true) }
    }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val capturedUri = pendingCameraUri
        pendingCameraUri = null
        if (success && capturedUri != null) {
            onAttachUri(capturedUri, true)
        }
    }

    fun launchCameraCapture() {
        localHardwareError = null
        val cameraIntent = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
        val hasCameraApp = cameraIntent.resolveActivity(context.packageManager) != null
        if (!hasCameraApp) {
            localHardwareError = "No camera app was found on this device. Choose a photo from gallery instead."
            return
        }
        runCatching {
            val tempFile = DocumentProcessor.createTempCameraFile(context)
            val photoUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                tempFile
            )
            pendingCameraUri = photoUri
            takePictureLauncher.launch(photoUri)
        }.onFailure { err ->
            pendingCameraUri = null
            localHardwareError = err.localizedMessage ?: "Unable to open camera on this device."
        }
    }

    ObsidianTexturedBackground(
        ambientCenterYRatio = if (isConversationActive) 0.18f else 0.42f,
        ambientPeakAlpha = if (isConversationActive) 0.06f else 0.09f
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Transparent)
        ) {
            // 3-item iOS 26 Liquid Glass Header matching jasper_home.html & jasper_chat.html
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                LiquidGlassTopIconButton(
                    icon = Icons.Outlined.Menu,
                    contentDescription = "Open menu",
                    onClick = { isDrawerOpen = true },
                    modifier = Modifier.testTag("chat_history_drawer_button")
                )

                Box(contentAlignment = Alignment.Center) {
                    if (activeConversation != null) {
                        LiquidGlassBrandPill(
                            text = activeConversation.title.ifBlank { "Jasper AI" },
                            trailingIcon = Icons.Outlined.MoreVert,
                            onClick = { showTopMenu = true },
                            modifier = Modifier.testTag("chat_options_button")
                        )
                        DropdownMenu(
                            expanded = showTopMenu,
                            containerColor = JasperSurfaceContainerLow,
                            onDismissRequest = { showTopMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Rename", color = JasperTextPrimary) },
                                leadingIcon = { Icon(Icons.Outlined.DriveFileRenameOutline, null, tint = JasperTextSecondary) },
                                onClick = {
                                    showTopMenu = false
                                    renameTarget = activeConversation
                                    renameText = activeConversation.title
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(if (activeConversation.pinned) "Unpin" else "Pin", color = JasperTextPrimary) },
                                leadingIcon = { Icon(Icons.Outlined.PushPin, null, tint = JasperTextSecondary) },
                                onClick = {
                                    showTopMenu = false
                                    onTogglePin(activeConversation)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(if (activeConversation.archived) "Restore" else "Archive", color = JasperTextPrimary) },
                                leadingIcon = {
                                    Icon(
                                        if (activeConversation.archived) Icons.Outlined.Unarchive else Icons.Outlined.Archive,
                                        null,
                                        tint = JasperTextSecondary
                                    )
                                },
                                onClick = {
                                    showTopMenu = false
                                    onToggleArchive(activeConversation)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Export Markdown", color = JasperTextPrimary) },
                                leadingIcon = { Icon(Icons.Outlined.Share, null, tint = JasperTextSecondary) },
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
                    } else {
                        LiquidGlassBrandPill(
                            text = "Jasper AI",
                            modifier = Modifier.testTag("home_brand_pill")
                        )
                    }
                }

                LiquidGlassTopIconButton(
                    icon = Icons.Outlined.Settings,
                    contentDescription = "Open settings",
                    onClick = onOpenSettings,
                    modifier = Modifier.testTag("top_settings_button")
                )
            }

            Qwen3DownloadBanner(
                deviceQwenPrefs = deviceQwenPrefs,
                downloadProgress = qwen3DownloadProgress,
                onOpenOfflineSettings = onOpenOfflineAiSettings,
                onPause = onPauseQwen3Download,
                onResumeOrRetry = onResumeQwen3Download,
                onDismiss = onDismissQwen3Banner,
                onCancel = onCancelQwen3Download,
                onUseMobileData = onUseMobileDataDownload
            )
            ErrorRetryBanner(
                message = errorBanner ?: localHardwareError,
                onDismiss = {
                    if (errorBanner != null) onDismissError()
                    localHardwareError = null
                }
            )
            if (showNotificationPermissionBanner) {
                NotificationPermissionRationaleCard(
                    onAllow = onAllowNotificationPermission,
                    onDismiss = onDismissNotificationPermission
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                ChatMessageArea(
                    userDisplayName = userDisplayName,
                    messages = messages,
                    settings = settings,
                    isGenerating = isGenerating,
                    isGeneratingImage = isGeneratingImage,
                    streamingContent = streamingContent,
                    onQuickActionClick = { action ->
                        if (action == QuickActionCard.SUMMARIZE && pendingAttachments.isNotEmpty()) {
                            onSendMessage("Summarize the attached document(s).")
                        } else {
                            draftSeedText = action.promptPrefix
                            draftSeedNonce++
                        }
                    },
                    onCopyText = { clipboard.setText(AnnotatedString(it)) },
                    onEditUserMessage = onBeginEditMessage,
                    onRegenerate = onRegenerate,
                    onRetryFailed = onRetryFailed,
                    onFeedbackMessage = onFeedbackMessage,
                    onToggleBookmark = onToggleBookmark,
                    onPreviewImage = { previewImageUri = it },
                    onSaveImageToGallery = onSaveImageToGallery,
                    onShareAttachment = { att -> shareLocalAttachment(context, att) },
                    onPreviewDocument = { att -> previewDocumentAttachment = att },
                    onSaveDocument = { att ->
                        pendingSaveDocumentAttachment = att
                        saveGeneratedDocLauncher.launch(att.name.ifBlank { "jasper_file.txt" })
                    }
                )
            }

            ChatComposerBar(
                isConversationActive = isConversationActive,
                pendingAttachments = pendingAttachments,
                editingMessage = editingMessage,
                isGenerating = isGenerating,
                isUploadingAttachment = isUploadingAttachment,
                imageQuotaStatus = imageQuotaStatus,
                draftSeedText = draftSeedText,
                draftSeedNonce = draftSeedNonce,
                onSend = onSendMessage,
                onStop = onStopGeneration,
                onCancelEdit = onCancelEdit,
                onTakePhoto = { launchCameraCapture() },
                onPickDocument = {
                    docPickerLauncher.launch(DocumentProcessor.SUPPORTED_DOCUMENT_MIME_TYPES)
                },
                onPickImage = {
                    multiPhotoPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                onCreateImage = {
                    draftSeedText = "Create an image of "
                    draftSeedNonce++
                },
                onRemoveAttachment = onRemoveAttachment,
                onPreviewImage = { previewImageUri = it }
            )
        }

        AnimatedVisibility(
            visible = isDrawerOpen,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(JasperBackground.copy(alpha = 0.72f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { isDrawerOpen = false }
                    )
            )
        }

        AnimatedVisibility(
            visible = isDrawerOpen,
            enter = slideInHorizontally(initialOffsetX = { -it }),
            exit = slideOutHorizontally(targetOffsetX = { -it })
        ) {
            val drawerShape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp)
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(0.84f)
                    .widthIn(min = 276.dp, max = 360.dp)
                    .shadow(
                        elevation = 20.dp,
                        shape = drawerShape,
                        ambientColor = Color.Black.copy(alpha = 0.75f),
                        spotColor = Color.Black.copy(alpha = 0.75f),
                        clip = false
                    )
                    .clip(drawerShape)
                    .background(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color(0xE01C1C20),
                                Color(0xF0101013)
                            ),
                            start = Offset.Zero,
                            end = Offset(500f, 1200f)
                        ),
                        shape = drawerShape
                    )
                    .border(
                        width = 1.dp,
                        color = Color.White.copy(alpha = 0.14f),
                        shape = drawerShape
                    )
                    .pointerInput(Unit) {
                        detectTapGestures { }
                    }
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures { _, dragAmount ->
                            if (dragAmount < -18f) {
                                isDrawerOpen = false
                            }
                        }
                    }
                    .testTag("jasper_menu_drawer")
            ) {
                JasperSidebarDrawer(
                    userDisplayName = userDisplayName,
                    userEmail = userEmail,
                    userPhotoUrl = userPhotoUrl,
                    conversations = conversations,
                    activeConversationId = activeConversationId,
                    onSelectConversation = { id ->
                        onSelectConversation(id)
                        isDrawerOpen = false
                    },
                    onNewChat = {
                        onNewChat()
                        isDrawerOpen = false
                    },
                    onRename = { conv ->
                        renameTarget = conv
                        renameText = conv.title
                    },
                    onTogglePin = onTogglePin,
                    onToggleArchive = onToggleArchive,
                    onDeleteConversation = onDeleteConversation,
                    onOpenAgent = {
                        isDrawerOpen = false
                        onOpenAgent()
                    },
                    onOpenKnowledge = {
                        isDrawerOpen = false
                        onOpenKnowledge()
                    },
                    onOpenSettings = {
                        isDrawerOpen = false
                        onOpenSettings()
                    },
                    onRequestSignOut = {
                        isDrawerOpen = false
                        showSignOutConfirm = true
                    }
                )
            }
        }
    }

    if (renameTarget != null) {
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = JasperSurfaceContainerLow,
            title = { Text("Rename conversation", color = JasperTextPrimary) },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    singleLine = true,
                    label = { Text("Title") },
                    colors = jasperOutlinedTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        renameTarget?.let { onRenameConversation(it, renameText) }
                        renameTarget = null
                    }
                ) { Text("Save", color = JasperPrimary) }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Cancel", color = JasperTextSecondary) }
            }
        )
    }

    if (showSignOutConfirm) {
        AlertDialog(
            onDismissRequest = { showSignOutConfirm = false },
            containerColor = JasperSurfaceContainerLow,
            title = { Text("Sign Out", color = JasperTextPrimary) },
            text = { Text("Sign out of your ${currentAuthProviderLabel()} account on Jasper?", color = JasperTextSecondary) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSignOutConfirm = false
                        onSignOut()
                    }
                ) {
                    Text("Sign Out", color = JasperError)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSignOutConfirm = false }) { Text("Cancel", color = JasperTextSecondary) }
            }
        )
    }

    previewImageUri?.let { imageUri ->
        Dialog(
            onDismissRequest = { previewImageUri = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(JasperBackground.copy(alpha = 0.96f))
                    .clickable { previewImageUri = null }
                    .padding(20.dp),
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = imageUri,
                    contentDescription = "Full image preview",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(16.dp))
                )
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .statusBarsPadding(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(
                        onClick = { onSaveImageToGallery(imageUri) },
                        modifier = Modifier.testTag("preview_save_image_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Download,
                            contentDescription = "Save image to gallery",
                            tint = JasperTextPrimary
                        )
                    }
                    IconButton(
                        onClick = {
                            shareLocalAttachment(
                                context,
                                AttachmentInfo(
                                    name = "jasper_image.png",
                                    mimeType = "image/png",
                                    localUri = imageUri,
                                    isImage = true
                                )
                            )
                        },
                        modifier = Modifier.testTag("preview_share_image_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Share,
                            contentDescription = "Share image",
                            tint = JasperTextPrimary
                        )
                    }
                    IconButton(
                        onClick = { previewImageUri = null },
                        modifier = Modifier.testTag("close_image_preview_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Close preview",
                            tint = JasperTextPrimary
                        )
                    }
                }
            }
        }
    }

    previewDocumentAttachment?.let { docAtt ->
        AlertDialog(
            onDismissRequest = { previewDocumentAttachment = null },
            containerColor = JasperSurfaceContainerLow,
            titleContentColor = JasperTextPrimary,
            textContentColor = JasperTextSecondary,
            shape = RoundedCornerShape(22.dp),
            title = {
                Text(
                    text = docAtt.name.ifBlank { "Document Preview" },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val previewBody = docAtt.extractedPreview.ifBlank {
                        "File ready (${DocumentProcessor.formatFileSize(docAtt.sizeBytes)}). Tap Save As or Share to open it."
                    }
                    Text(
                        text = previewBody,
                        style = MaterialTheme.typography.bodySmall,
                        color = JasperTextPrimary
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        previewDocumentAttachment = null
                        pendingSaveDocumentAttachment = docAtt
                        saveGeneratedDocLauncher.launch(docAtt.name.ifBlank { "jasper_file.txt" })
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = JasperPrimary,
                        contentColor = JasperOnPrimary
                    )
                ) {
                    Text("Save As")
                }
            },
            dismissButton = {
                TextButton(onClick = { previewDocumentAttachment = null }) {
                    Text("Close", color = JasperTextSecondary)
                }
            }
        )
    }
}

@Composable
private fun JasperSidebarDrawer(
    userDisplayName: String,
    userEmail: String?,
    userPhotoUrl: String?,
    conversations: List<LocalConversationEntity>,
    activeConversationId: String?,
    onSelectConversation: (String) -> Unit,
    onNewChat: () -> Unit,
    onRename: (LocalConversationEntity) -> Unit,
    onTogglePin: (LocalConversationEntity) -> Unit,
    onToggleArchive: (LocalConversationEntity) -> Unit,
    onDeleteConversation: (String) -> Unit,
    onOpenAgent: () -> Unit,
    onOpenKnowledge: () -> Unit,
    onOpenSettings: () -> Unit,
    onRequestSignOut: () -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var tabIndex by rememberSaveable { mutableIntStateOf(0) }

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
            .background(Color.Transparent)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Top Row: Orb Avatar + Jasper AI + New chat white pill
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                JasperOrbAvatar(size = 32.dp, animationsEnabled = false)
                Text(
                    text = "Jasper AI",
                    style = MaterialTheme.typography.titleMedium,
                    color = JasperTextPrimary
                )
            }

            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onNewChat)
                    .testTag("drawer_new_chat_button"),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = CircleShape,
                    color = JasperPrimary,
                    shadowElevation = 2.dp
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AddComment,
                            contentDescription = null,
                            tint = JasperOnPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "New chat",
                            style = MaterialTheme.typography.labelLarge,
                            color = JasperOnPrimary
                        )
                    }
                }
            }
        }

        // Search Chats Liquid Glass Pill
        LiquidGlassSurface(
            shape = CircleShape,
            isPill = true,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                    tint = JasperTextSecondary,
                    modifier = Modifier.size(18.dp)
                )
                BasicTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = JasperTextPrimary),
                    cursorBrush = SolidColor(JasperPrimary),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("conversation_search_input"),
                    decorationBox = { innerTextField ->
                        Box(modifier = Modifier.fillMaxWidth()) {
                            if (searchQuery.isEmpty()) {
                                Text(
                                    text = "Search chats",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = JasperTextSecondary
                                )
                            }
                            innerTextField()
                        }
                    }
                )
                if (searchQuery.isNotEmpty()) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Clear search",
                        tint = JasperTextSecondary,
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .clickable { searchQuery = "" }
                            .testTag("drawer_search_clear_button")
                    )
                }
            }
        }

        // Liquid Glass Segmented Filter Tabs (Active / Archived)
        LiquidGlassSurface(
            shape = CircleShape,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                DrawerSegmentedTab(
                    label = "Active",
                    selected = tabIndex == 0,
                    testTag = "drawer_tab_active",
                    onClick = { tabIndex = 0 },
                    modifier = Modifier.weight(1f)
                )
                DrawerSegmentedTab(
                    label = "Archived",
                    selected = tabIndex == 1,
                    testTag = "drawer_tab_archived",
                    onClick = { tabIndex = 1 },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Chat History List
        if (filtered.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (tabIndex == 0) "No conversations yet." else "No archived conversations.",
                    style = MaterialTheme.typography.bodySmall,
                    color = JasperTextSecondary
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filtered, key = { it.id }) { conv ->
                    ConversationRowItem(
                        conv = conv,
                        isSelected = conv.id == activeConversationId,
                        onClick = { onSelectConversation(conv.id) },
                        onRename = { onRename(conv) },
                        onTogglePin = { onTogglePin(conv) },
                        onToggleArchive = { onToggleArchive(conv) },
                        onDelete = { onDeleteConversation(conv.id) }
                    )
                }
            }
        }

        // Workspace Links & User Profile Footer
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            HorizontalDivider(color = JasperOutline)

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                DrawerShortcutRow(
                    icon = Icons.Outlined.AutoAwesome,
                    label = "Agent Workspace",
                    testTag = "drawer_agent_button",
                    onClick = onOpenAgent
                )
                DrawerShortcutRow(
                    icon = Icons.Outlined.Description,
                    label = "Files & Notes",
                    testTag = "drawer_knowledge_button",
                    onClick = onOpenKnowledge
                )
            }

            // User Profile Glass Card
            LiquidGlassSurface(
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("drawer_profile_card")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (!userPhotoUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = userPhotoUrl,
                                contentDescription = "Account photo",
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape),
                                contentScale = ContentScale.Crop
                            )
                        } else {
                            val initial = remember(userDisplayName) {
                                userDisplayName.trim()
                                    .firstOrNull { it.isLetterOrDigit() }
                                    ?.uppercaseChar()
                                    ?.toString()
                                    ?: "J"
                            }
                            Surface(
                                shape = CircleShape,
                                color = JasperPrimary,
                                modifier = Modifier.size(36.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = initial,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = JasperOnPrimary
                                    )
                                }
                            }
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = userDisplayName.ifBlank { "Jasper User" },
                                style = MaterialTheme.typography.labelLarge,
                                color = JasperTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (!userEmail.isNullOrBlank()) {
                                Text(
                                    text = userEmail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = JasperTextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        DrawerFooterGlassIconButton(
                            icon = Icons.Outlined.Settings,
                            contentDescription = "Open settings",
                            testTag = "drawer_settings_button",
                            onClick = onOpenSettings
                        )
                        DrawerFooterGlassIconButton(
                            icon = Icons.AutoMirrored.Outlined.Logout,
                            contentDescription = "Sign out",
                            testTag = "drawer_sign_out_button",
                            onClick = onRequestSignOut
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DrawerSegmentedTab(
    label: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 36.dp)
            .clip(CircleShape)
            .background(if (selected) JasperPrimary else Color.Transparent)
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(vertical = 7.dp, horizontal = 8.dp)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) JasperOnPrimary else JasperTextSecondary,
            maxLines = 1
        )
    }
}

@Composable
private fun DrawerFooterGlassIconButton(
    icon: ImageVector,
    contentDescription: String,
    testTag: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .size(40.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        LiquidGlassSurface(
            shape = CircleShape,
            isPill = true,
            modifier = Modifier.size(34.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = JasperTextPrimary,
                modifier = Modifier
                    .size(16.dp)
                    .align(Alignment.Center)
            )
        }
    }
}

@Composable
private fun DrawerShortcutRow(
    icon: ImageVector,
    label: String,
    testTag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        LiquidGlassSurface(
            shape = CircleShape,
            isPill = true,
            modifier = Modifier.size(32.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = JasperTextPrimary,
                modifier = Modifier
                    .size(17.dp)
                    .align(Alignment.Center)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = JasperTextPrimary
        )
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

    LiquidGlassSurface(
        shape = RoundedCornerShape(16.dp),
        borderWidth = if (isSelected) 1.5.dp else 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(if (isSelected) Color.White.copy(alpha = 0.08f) else Color.Transparent)
                .clickable(onClick = onClick)
                .padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 6.dp)
                .testTag("drawer_conversation_${conv.id}"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (conv.pinned) {
                        Icon(
                            imageVector = Icons.Outlined.PushPin,
                            contentDescription = "Pinned",
                            tint = JasperTextPrimary,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(
                        text = conv.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = JasperTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = "${dateFmt.format(Date(conv.updatedAtMillis))} · ${conv.messageCount} msg",
                    fontFamily = RedHatMonoFontFamily,
                    fontSize = 12.sp,
                    color = JasperTextSecondary
                )
            }
            Box {
                IconButton(
                    onClick = { menuOpen = true },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(36.dp)
                        .testTag("drawer_chat_options_${conv.id}")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.MoreVert,
                        contentDescription = "Chat options",
                        tint = JasperTextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                DropdownMenu(
                    expanded = menuOpen,
                    containerColor = JasperSurfaceContainer,
                    onDismissRequest = { menuOpen = false }
                ) {
                    DropdownMenuItem(text = { Text("Rename", color = JasperTextPrimary) }, onClick = { menuOpen = false; onRename() })
                    DropdownMenuItem(
                        text = { Text(if (conv.pinned) "Unpin" else "Pin", color = JasperTextPrimary) },
                        onClick = { menuOpen = false; onTogglePin() }
                    )
                    DropdownMenuItem(
                        text = { Text(if (conv.archived) "Restore" else "Archive", color = JasperTextPrimary) },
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

private enum class QuickActionCard(
    val title: String,
    val description: String,
    val promptPrefix: String,
    val icon: ImageVector,
    val testTag: String
) {
    SURPRISE(
        title = "Surprise me!",
        description = "Surprise me with a creative idea or story.",
        promptPrefix = "Surprise me with a creative idea or short story about ",
        icon = Icons.Outlined.CardGiftcard,
        testTag = "quick_chip_surprise"
    ),
    WRITING(
        title = "Writing Assistance",
        description = "Polish an email, essay, or creative copy.",
        promptPrefix = "Help me write ",
        icon = Icons.Outlined.EditNote,
        testTag = "quick_chip_writing"
    ),
    SUMMARIZE(
        title = "Summarise",
        description = "Summarise a document or text in seconds.",
        promptPrefix = "Summarize this clearly: ",
        icon = Icons.AutoMirrored.Outlined.Subject,
        testTag = "quick_chip_summarize"
    ),
    IDEAS(
        title = "Generate ideas",
        description = "Brainstorm concepts, names, features.",
        promptPrefix = "Generate 5 creative ideas for ",
        icon = Icons.Outlined.Lightbulb,
        testTag = "quick_chip_ideas"
    )
}

@Composable
private fun ChatMessageArea(
    userDisplayName: String,
    messages: List<LocalMessageEntity>,
    settings: UserSettingsRecord,
    isGenerating: Boolean,
    isGeneratingImage: Boolean,
    streamingContent: String,
    onQuickActionClick: (QuickActionCard) -> Unit,
    onCopyText: (String) -> Unit,
    onEditUserMessage: (LocalMessageEntity) -> Unit,
    onRegenerate: () -> Unit,
    onRetryFailed: (LocalMessageEntity) -> Unit,
    onFeedbackMessage: (String, Int) -> Unit,
    onToggleBookmark: (String) -> Unit,
    onPreviewImage: (String) -> Unit,
    onSaveImageToGallery: (String) -> Unit,
    onShareAttachment: (AttachmentInfo) -> Unit,
    onPreviewDocument: (AttachmentInfo) -> Unit,
    onSaveDocument: (AttachmentInfo) -> Unit
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var followBottom by remember { mutableStateOf(true) }
    var lastObservedMsgCount by remember { mutableIntStateOf(messages.size) }
    var lastObservedUserMsgId by remember { mutableStateOf(messages.lastOrNull { it.role == "user" }?.id) }

    val showScrollToBottom by remember {
        derivedStateOf { listState.canScrollForward && messages.isNotEmpty() }
    }

    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress to listState.canScrollForward }
            .collect { (inProgress, canScrollForward) ->
                if (!canScrollForward) {
                    followBottom = true
                } else if (inProgress) {
                    followBottom = false
                }
            }
    }

    LaunchedEffect(messages.size, messages.lastOrNull()?.id, isGenerating) {
        val newestUserId = messages.lastOrNull { it.role == "user" }?.id
        val userSentNewMessage = (messages.size > lastObservedMsgCount && messages.lastOrNull()?.role == "user") ||
            (newestUserId != null && newestUserId != lastObservedUserMsgId)
        lastObservedMsgCount = messages.size
        lastObservedUserMsgId = newestUserId

        if (userSentNewMessage) {
            followBottom = true
        }
        if (followBottom && messages.isNotEmpty()) {
            val targetIdx = if (isGenerating) messages.size else (messages.size - 1)
            if (targetIdx >= 0) {
                runCatching { listState.animateScrollToItem(targetIdx) }
            }
        }
    }

    LaunchedEffect(streamingContent.length) {
        if (isGenerating && followBottom && messages.isNotEmpty()) {
            runCatching { listState.scrollToItem(messages.size) }
        }
    }

    if (messages.isEmpty() && !isGenerating) {
        val firstName = remember(userDisplayName) {
            userDisplayName.trim()
                .substringBefore(" ")
                .takeIf { it.isNotBlank() && !it.equals("Jasper", ignoreCase = true) }
                ?: "friend"
        }
        val greetingAnnotated = remember(firstName) {
            buildAnnotatedString {
                withStyle(
                    SpanStyle(
                        fontFamily = InstrumentSansFontFamily,
                        fontWeight = FontWeight.Medium,
                        color = JasperTextPrimary
                    )
                ) {
                    append("Hello, ")
                }
                withStyle(
                    SpanStyle(
                        fontFamily = PlayfairDisplayFontFamily,
                        fontStyle = FontStyle.Italic,
                        fontWeight = FontWeight.Medium,
                        color = JasperTextPrimary
                    )
                ) {
                    append(firstName)
                }
            }
        }

        Column(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Bottom
        ) {
            // Hero Mascot + Greeting vertically centered in open space above the 2x2 grid
            Column(
                modifier = Modifier
                    .weight(1f, fill = true)
                    .fillMaxWidth()
                    .padding(vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                JasperOrbAvatar(
                    size = 80.dp,
                    animationsEnabled = settings.animationsEnabled
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    text = greetingAnnotated,
                    style = MaterialTheme.typography.displaySmall,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag("home_greeting_text")
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "How can I help you today?",
                    style = MaterialTheme.typography.bodyMedium,
                    color = JasperTextSecondary,
                    textAlign = TextAlign.Center
                )
            }

            // 2x2 Prompt Suggestion Grid (matching jasper_home.html)
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp)
            ) {
                QuickActionCard.entries.chunked(2).forEach { pair ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        pair.forEach { card ->
                            SuggestionGridCard(
                                card = card,
                                onClick = { onQuickActionClick(card) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
        return
    }

    val verticalPadding = if (settings.compactChatLayout) 12.dp else 16.dp

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(verticalPadding),
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxSize()
        ) {
            items(
                items = messages,
                key = { it.id },
                contentType = { if (it.role == "user") "user_message" else "assistant_message" }
            ) { msg ->
                val isLastAssistant = msg.role == "assistant" && msg.id == messages.lastOrNull()?.id
                AnimatedVisibility(
                    visible = true,
                    enter = if (settings.animationsEnabled) fadeIn() + slideInVertically { it / 8 } else fadeIn()
                ) {
                    MessageBubbleRow(
                        message = msg,
                        isLastAssistant = isLastAssistant,
                        compact = settings.compactChatLayout,
                        animationsEnabled = settings.animationsEnabled,
                        onCopy = { onCopyText(msg.content) },
                        onEdit = { onEditUserMessage(msg) },
                        onRegenerate = onRegenerate,
                        onRetry = { onRetryFailed(msg) },
                        onFeedback = { fb -> onFeedbackMessage(msg.id, fb) },
                        onToggleBookmark = { onToggleBookmark(msg.id) },
                        onPreviewImage = onPreviewImage,
                        onSaveImageToGallery = onSaveImageToGallery,
                        onShareAttachment = onShareAttachment,
                        onPreviewDocument = onPreviewDocument,
                        onSaveDocument = onSaveDocument
                    )
                }
            }

            if (isGenerating) {
                item(key = "streaming_bubble", contentType = "streaming") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .testTag("generating_indicator"),
                        verticalAlignment = Alignment.Top
                    ) {
                        JasperOrbAvatar(
                            size = 32.dp,
                            animationsEnabled = settings.animationsEnabled,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(top = 6.dp, bottom = 4.dp)
                        ) {
                            if (isGeneratingImage) {
                                AnimatedVisibility(
                                    visible = true,
                                    enter = fadeIn(tween(240)),
                                    exit = fadeOut(tween(220))
                                ) {
                                    ImageGenerationLoadingCard(
                                        animationsEnabled = settings.animationsEnabled,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .widthIn(max = 310.dp)
                                    )
                                }
                            } else if (streamingContent.isBlank()) {
                                JasperTypingDots(
                                    animationsEnabled = settings.animationsEnabled,
                                    modifier = Modifier.testTag("generating_typing_dots")
                                )
                            } else {
                                MarkdownText(
                                    markdown = streamingContent,
                                    textColor = JasperTextPrimary,
                                    modifier = Modifier.testTag("streaming_response_text")
                                )
                            }
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = showScrollToBottom,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 10.dp)
        ) {
            LiquidGlassSurface(
                shape = CircleShape,
                isPill = true,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(role = Role.Button) {
                        followBottom = true
                        scope.launch {
                            val target = if (isGenerating) messages.size else (messages.size - 1).coerceAtLeast(0)
                            runCatching { listState.animateScrollToItem(target) }
                        }
                    }
                    .testTag("scroll_to_bottom_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.KeyboardArrowDown,
                        contentDescription = "Scroll to bottom",
                        tint = JasperTextPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "Latest",
                        style = MaterialTheme.typography.labelSmall,
                        color = JasperTextPrimary
                    )
                }
            }
        }
    }
}

@Composable
private fun SuggestionGridCard(
    card: QuickActionCard,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    LiquidGlassSurface(
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .defaultMinSize(minHeight = 116.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .testTag(card.testTag)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 116.dp)
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(JasperSurfaceContainerHigh)
            ) {
                Icon(
                    imageVector = card.icon,
                    contentDescription = null,
                    tint = JasperTextPrimary,
                    modifier = Modifier.size(16.dp)
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = card.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = JasperTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = card.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = JasperTextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun MessageBubbleRow(
    message: LocalMessageEntity,
    isLastAssistant: Boolean,
    compact: Boolean,
    animationsEnabled: Boolean,
    onCopy: () -> Unit,
    onEdit: () -> Unit,
    onRegenerate: () -> Unit,
    onRetry: () -> Unit,
    onFeedback: (Int) -> Unit,
    onToggleBookmark: () -> Unit,
    onPreviewImage: (String) -> Unit,
    onSaveImageToGallery: (String) -> Unit = {},
    onShareAttachment: (AttachmentInfo) -> Unit = {},
    onPreviewDocument: (AttachmentInfo) -> Unit = {},
    onSaveDocument: (AttachmentInfo) -> Unit = {}
) {
    val isUser = message.role == "user"
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1500)
            copied = false
        }
    }
    val attachments = remember(message.attachmentsJson) {
        runCatching { JasperJson.codec.decodeFromString<List<AttachmentInfo>>(message.attachmentsJson) }
            .getOrDefault(emptyList())
    }
    val citations = remember(message.citationsJson) {
        runCatching { JasperJson.codec.decodeFromString<List<Citation>>(message.citationsJson) }
            .getOrDefault(emptyList())
    }

    if (isUser) {
        val imageAtts = attachments.filter { it.isImage && it.localUri.isNotBlank() }
        val docAtts = attachments.filter { !it.isImage }

        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.CenterEnd
        ) {
            Column(
                horizontalAlignment = Alignment.End,
                modifier = Modifier.widthIn(max = 520.dp)
            ) {
                if (imageAtts.isNotEmpty()) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(bottom = 6.dp)
                    ) {
                        imageAtts.forEach { img ->
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = JasperSurface,
                                border = BorderStroke(1.dp, JasperOutline),
                                modifier = Modifier
                                    .size(120.dp)
                                    .clickable { onPreviewImage(img.localUri) }
                            ) {
                                AsyncImage(
                                    model = img.localUri,
                                    contentDescription = img.name.ifBlank { "Uploaded image" },
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    }
                }
                if (docAtts.isNotEmpty()) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(bottom = 6.dp)
                    ) {
                        docAtts.forEach { att -> AttachmentChip(attachment = att) }
                    }
                }
                // Pure #FFFFFF white user bubble with #131315 text matching jasper_chat.html
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = JasperUserBubble,
                    shadowElevation = 4.dp,
                    modifier = Modifier.testTag("user_message_bubble_${message.id}")
                ) {
                    Text(
                        text = message.content,
                        style = MaterialTheme.typography.bodyMedium,
                        color = JasperUserBubbleText,
                        modifier = Modifier.padding(
                            horizontal = 16.dp,
                            vertical = if (compact) 8.dp else 10.dp
                        )
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    IconButton(
                        onClick = onEdit,
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    ) {
                        Icon(
                            Icons.Outlined.Edit,
                            contentDescription = "Edit message",
                            tint = JasperTextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    IconButton(
                        onClick = {
                            onCopy()
                            copied = true
                        },
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    ) {
                        Icon(
                            if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                            contentDescription = "Copy message",
                            tint = if (copied) JasperTextPrimary else JasperTextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    } else {
        val imageAtts = attachments.filter { it.isImage && it.localUri.isNotBlank() }
        val docAtts = attachments.filter { !it.isImage && it.localUri.isNotBlank() }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top
        ) {
            JasperOrbAvatar(
                size = 32.dp,
                animationsEnabled = animationsEnabled,
                modifier = Modifier.padding(top = 4.dp)
            )
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                if (message.errorFlag) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = JasperSurfaceContainerLow,
                        border = BorderStroke(1.dp, JasperError.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("assistant_error_card_${message.id}")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = if (compact) 10.dp else 12.dp)
                        ) {
                            MarkdownText(
                                markdown = message.content,
                                textColor = JasperTextPrimary
                            )
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, bottom = 4.dp)
                            .testTag("assistant_message_content_${message.id}")
                    ) {
                        MarkdownText(
                            markdown = message.content,
                            textColor = JasperTextPrimary
                        )

                        if (citations.isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            CitationChipsRow(citations = citations)
                        }
                    }
                }

                if (imageAtts.size == 1 && message.engineMode == "Image AI") {
                    val img = imageAtts.first()
                    Spacer(Modifier.height(10.dp))
                    LiquidGlassSurface(
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier
                            .widthIn(max = 310.dp)
                            .fillMaxWidth()
                            .testTag("generated_image_card_${message.id}")
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            AsyncImage(
                                model = img.localUri,
                                contentDescription = img.extractedPreview.ifBlank { img.name.ifBlank { "Generated image" } },
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                                    .clickable { onPreviewImage(img.localUri) }
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(
                                    onClick = { onSaveImageToGallery(img.localUri) },
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("save_generated_image_${message.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Download,
                                        contentDescription = null,
                                        tint = JasperTextPrimary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("Save", color = JasperTextPrimary)
                                }
                                TextButton(
                                    onClick = { onShareAttachment(img) },
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("share_generated_image_${message.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Share,
                                        contentDescription = null,
                                        tint = JasperTextSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("Share", color = JasperTextSecondary)
                                }
                            }
                        }
                    }
                } else if (imageAtts.size in 2..3) {
                    Spacer(Modifier.height(12.dp))
                    FannedImagesRow(
                        images = imageAtts,
                        onPreviewImage = onPreviewImage
                    )
                } else if (imageAtts.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        imageAtts.forEach { img ->
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = JasperSurface,
                                border = BorderStroke(1.dp, JasperOutline),
                                modifier = Modifier
                                    .size(110.dp)
                                    .clickable { onPreviewImage(img.localUri) }
                            ) {
                                AsyncImage(
                                    model = img.localUri,
                                    contentDescription = img.name.ifBlank { "Image attachment" },
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    }
                }

                if (docAtts.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        docAtts.forEach { doc ->
                            GeneratedDocumentArtifactCard(
                                attachment = doc,
                                onPreview = { onPreviewDocument(doc) },
                                onSaveAs = { onSaveDocument(doc) },
                                onShare = { onShareAttachment(doc) }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(2.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (message.errorFlag) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(
                                onClick = onRetry,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.Refresh,
                                    contentDescription = null,
                                    tint = JasperError,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("Retry", style = MaterialTheme.typography.labelMedium, color = JasperError)
                            }
                            IconButton(
                                onClick = {
                                    onCopy()
                                    copied = true
                                },
                                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            ) {
                                Icon(
                                    if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                                    contentDescription = "Copy response",
                                    tint = if (copied) JasperTextPrimary else JasperTextSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    } else {
                        if (isLastAssistant) {
                            TextButton(
                                onClick = onRegenerate,
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("msg_regenerate_${message.id}")
                            ) {
                                Icon(
                                    Icons.Outlined.Refresh,
                                    contentDescription = "Regenerate response",
                                    tint = JasperTextSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "Regenerate",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = JasperTextSecondary
                                )
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                AssistantActionIcons(
                                    message = message,
                                    copied = copied,
                                    onCopy = {
                                        onCopy()
                                        copied = true
                                    },
                                    onFeedback = onFeedback,
                                    onToggleBookmark = onToggleBookmark
                                )
                            }
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                AssistantActionIcons(
                                    message = message,
                                    copied = copied,
                                    onCopy = {
                                        onCopy()
                                        copied = true
                                    },
                                    onFeedback = onFeedback,
                                    onToggleBookmark = onToggleBookmark
                                )
                            }
                            Spacer(Modifier.width(1.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AssistantActionIcons(
    message: LocalMessageEntity,
    copied: Boolean,
    onCopy: () -> Unit,
    onFeedback: (Int) -> Unit,
    onToggleBookmark: () -> Unit
) {
    IconButton(
        onClick = onCopy,
        modifier = Modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .testTag("msg_copy_${message.id}")
    ) {
        Icon(
            if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
            contentDescription = "Copy response",
            tint = if (copied) JasperTextPrimary else JasperTextSecondary,
            modifier = Modifier.size(16.dp)
        )
    }
    IconButton(
        onClick = { onFeedback(1) },
        modifier = Modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .testTag("msg_thumbs_up_${message.id}")
    ) {
        Icon(
            imageVector = if (message.feedback == 1) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp,
            contentDescription = "Helpful response",
            tint = if (message.feedback == 1) JasperPrimary else JasperTextSecondary,
            modifier = Modifier.size(16.dp)
        )
    }
    IconButton(
        onClick = { onFeedback(-1) },
        modifier = Modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .testTag("msg_thumbs_down_${message.id}")
    ) {
        Icon(
            imageVector = if (message.feedback == -1) Icons.Filled.ThumbDown else Icons.Outlined.ThumbDown,
            contentDescription = "Unhelpful response",
            tint = if (message.feedback == -1) JasperPrimary else JasperTextSecondary,
            modifier = Modifier.size(16.dp)
        )
    }
    IconButton(
        onClick = onToggleBookmark,
        modifier = Modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .testTag("msg_bookmark_${message.id}")
    ) {
        Icon(
            imageVector = if (message.bookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
            contentDescription = if (message.bookmarked) "Remove bookmark" else "Save bookmark",
            tint = if (message.bookmarked) JasperPrimary else JasperTextSecondary,
            modifier = Modifier.size(16.dp)
        )
    }
}

@Composable
private fun FannedImagesRow(
    images: List<AttachmentInfo>,
    onPreviewImage: (String) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        images.forEachIndexed { idx, img ->
            val rotation = when {
                images.size == 2 && idx == 0 -> -5f
                images.size == 2 && idx == 1 -> 5f
                idx == 0 -> -6f
                idx == 1 -> 0f
                else -> 6f
            }
            val offsetY = if (images.size == 3 && idx == 1) 8.dp else 0.dp
            val offsetX = when {
                idx == 0 -> 10.dp
                idx == images.lastIndex -> (-10).dp
                else -> 0.dp
            }
            val zIdx = if (images.size == 3 && idx == 1) 1f else 0f

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = JasperSurfaceContainerLow,
                border = BorderStroke(1.dp, JasperOutline),
                shadowElevation = if (zIdx > 0f) 10.dp else 6.dp,
                modifier = Modifier
                    .zIndex(zIdx)
                    .offset(x = offsetX, y = offsetY)
                    .rotate(rotation)
                    .size(96.dp)
                    .clickable { onPreviewImage(img.localUri) }
            ) {
                AsyncImage(
                    model = img.localUri,
                    contentDescription = img.name.ifBlank { "Image attachment" },
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

@Composable
private fun NotificationPermissionRationaleCard(
    onAllow: () -> Unit,
    onDismiss: () -> Unit
) {
    LiquidGlassSurface(
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .testTag("notification_permission_card")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = CircleShape,
                color = JasperSurfaceContainerHigh,
                modifier = Modifier.size(36.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.NotificationsNone,
                        contentDescription = null,
                        tint = JasperTextPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Stay updated on replies",
                    style = MaterialTheme.typography.titleSmall,
                    color = JasperTextPrimary,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = "Get notified when longer responses finish while you're in another app.",
                    style = MaterialTheme.typography.bodySmall,
                    color = JasperTextSecondary
                )
            }
            Spacer(Modifier.width(8.dp))
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("notification_permission_dismiss_button")
            ) {
                Text("Not now", color = JasperTextSecondary)
            }
            Button(
                onClick = onAllow,
                colors = ButtonDefaults.buttonColors(
                    containerColor = JasperPrimary,
                    contentColor = JasperOnPrimary
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                shape = CircleShape,
                modifier = Modifier.testTag("notification_permission_allow_button")
            ) {
                Text("Allow")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatComposerBar(
    isConversationActive: Boolean = false,
    pendingAttachments: List<AttachmentInfo>,
    editingMessage: LocalMessageEntity?,
    isGenerating: Boolean,
    isUploadingAttachment: Boolean,
    imageQuotaStatus: ImageQuotaStatus? = null,
    draftSeedText: String,
    draftSeedNonce: Int,
    onSend: (String) -> Unit,
    onStop: () -> Unit,
    onCancelEdit: () -> Unit,
    onTakePhoto: () -> Unit,
    onPickDocument: () -> Unit,
    onPickImage: () -> Unit,
    onCreateImage: () -> Unit = {},
    onRemoveAttachment: (String) -> Unit,
    onPreviewImage: (String) -> Unit
) {
    var inputValue by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(""))
    }
    var isFocused by remember { mutableStateOf(false) }
    var showAttachMenu by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    var lastSendUptimeMs by remember { mutableLongStateOf(0L) }
    var lastSentNormalized by remember { mutableStateOf("") }
    var suppressEchoText by remember { mutableStateOf("") }
    var suppressEchoUntilMs by remember { mutableLongStateOf(0L) }

    val handleInputValueChange: (TextFieldValue) -> Unit = { updated ->
        val nowMs = android.os.SystemClock.uptimeMillis()
        val echoBase = suppressEchoText
        val looksLikeStaleImeFlush = nowMs <= suppressEchoUntilMs &&
            inputValue.text.isEmpty() &&
            echoBase.isNotEmpty() &&
            (updated.text == echoBase ||
                (updated.text.length >= 2 && echoBase.endsWith(updated.text)))
        if (looksLikeStaleImeFlush) {
            inputValue = TextFieldValue(text = "", selection = TextRange.Zero, composition = null)
        } else {
            if (updated.text.isNotEmpty()) {
                suppressEchoUntilMs = 0L
            }
            inputValue = updated
        }
    }

    fun dispatchSend() {
        if (isGenerating || isUploadingAttachment) return
        val toSend = inputValue.text
        if (toSend.isBlank() && pendingAttachments.isEmpty()) return
        val nowMs = android.os.SystemClock.uptimeMillis()
        val trimmed = toSend.trim()
        if (nowMs - lastSendUptimeMs in 0L..400L && trimmed == lastSentNormalized) {
            return
        }
        lastSendUptimeMs = nowMs
        lastSentNormalized = trimmed
        suppressEchoText = toSend
        suppressEchoUntilMs = nowMs + 350L
        inputValue = TextFieldValue(text = "", selection = TextRange.Zero, composition = null)
        onSend(toSend)
    }

    LaunchedEffect(editingMessage?.id) {
        if (editingMessage != null) {
            suppressEchoUntilMs = 0L
            val content = editingMessage.content
            inputValue = TextFieldValue(content, selection = TextRange(content.length))
            runCatching { focusRequester.requestFocus() }
        }
    }

    LaunchedEffect(draftSeedNonce) {
        if (draftSeedNonce > 0 && draftSeedText.isNotEmpty()) {
            suppressEchoUntilMs = 0L
            inputValue = TextFieldValue(draftSeedText, selection = TextRange(draftSeedText.length))
            runCatching { focusRequester.requestFocus() }
        }
    }

    val pendingImages = pendingAttachments.filter { it.isImage }
    val pendingDocs = pendingAttachments.filter { !it.isImage }

    val placeholderText = when {
        pendingImages.isNotEmpty() && pendingDocs.isNotEmpty() -> "Ask about your attached items..."
        pendingImages.isNotEmpty() -> "Ask about the attached image..."
        pendingDocs.isNotEmpty() -> "Ask about the attached file..."
        isConversationActive -> "Ask another question..."
        else -> "Ask me anything ..."
    }
    val canSend = inputValue.text.isNotBlank() || pendingAttachments.isNotEmpty()
    val hasExpandedExtras = editingMessage != null || pendingImages.isNotEmpty() ||
        pendingDocs.isNotEmpty() || isUploadingAttachment

    val containerShape = when {
        isConversationActive && !hasExpandedExtras -> CircleShape
        else -> RoundedCornerShape(24.dp)
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color.Transparent)
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        LiquidGlassSurface(
            shape = containerShape,
            isPill = isConversationActive && !hasExpandedExtras,
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = if (isConversationActive && !hasExpandedExtras) 12.dp else 14.dp,
                        vertical = if (isConversationActive && !hasExpandedExtras) 6.dp else 14.dp
                    )
            ) {
                if (editingMessage != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(JasperSurfaceContainerHigh, RoundedCornerShape(12.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Editing message",
                            style = MaterialTheme.typography.labelMedium,
                            color = JasperComposerText
                        )
                        IconButton(
                            onClick = {
                                inputValue = TextFieldValue("")
                                onCancelEdit()
                            },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                Icons.Outlined.Close,
                                contentDescription = "Cancel edit",
                                tint = JasperComposerText,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }

                if (pendingImages.isNotEmpty()) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(bottom = 8.dp)
                            .testTag("composer_image_preview_strip")
                    ) {
                        pendingImages.forEach { img ->
                            Box(modifier = Modifier.size(72.dp)) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = JasperSurface,
                                    border = BorderStroke(1.dp, JasperComposerBorder),
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clickable { onPreviewImage(img.localUri) }
                                ) {
                                    AsyncImage(
                                        model = img.localUri,
                                        contentDescription = img.name.ifBlank { "Selected image" },
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                Surface(
                                    onClick = { onRemoveAttachment(img.id) },
                                    shape = CircleShape,
                                    color = JasperBackground.copy(alpha = 0.90f),
                                    border = BorderStroke(1.dp, JasperOutline),
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(4.dp)
                                        .size(24.dp)
                                        .testTag("remove_attachment_${img.id}")
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Outlined.Close,
                                            contentDescription = "Remove image",
                                            tint = JasperPrimary,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (pendingDocs.isNotEmpty()) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(bottom = 8.dp)
                    ) {
                        pendingDocs.forEach { att ->
                            AttachmentChip(attachment = att, onRemove = { onRemoveAttachment(att.id) })
                        }
                    }
                }

                if (isUploadingAttachment) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                            .testTag("composer_attachment_progress")
                    ) {
                        LinearProgressIndicator(
                            color = JasperPrimary,
                            trackColor = JasperSurfaceContainerHigh,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Processing attachment...",
                            style = MaterialTheme.typography.labelSmall,
                            color = JasperComposerPlaceholder
                        )
                    }
                }

                if (isConversationActive) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { showAttachMenu = true },
                            enabled = !isGenerating,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("composer_plus_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Add,
                                contentDescription = "Add attachment",
                                tint = JasperTextSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        BasicTextField(
                            value = inputValue,
                            onValueChange = handleInputValueChange,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = JasperComposerText),
                            cursorBrush = SolidColor(JasperPrimary),
                            maxLines = 4,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = { dispatchSend() }),
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 4.dp, vertical = 6.dp)
                                .focusRequester(focusRequester)
                                .onFocusChanged { isFocused = it.isFocused }
                                .testTag("chat_input_field"),
                            decorationBox = { innerTextField ->
                                Box(modifier = Modifier.fillMaxWidth()) {
                                    if (inputValue.text.isEmpty()) {
                                        Text(
                                            text = placeholderText,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = JasperComposerPlaceholder
                                        )
                                    }
                                    innerTextField()
                                }
                            }
                        )

                        ComposerSendOrStopButton(
                            isGenerating = isGenerating,
                            canSend = canSend,
                            onStop = onStop,
                            onSend = { dispatchSend() }
                        )
                    }
                } else {
                    BasicTextField(
                        value = inputValue,
                        onValueChange = handleInputValueChange,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = JasperComposerText),
                        cursorBrush = SolidColor(JasperPrimary),
                        maxLines = 5,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { dispatchSend() }),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 36.dp)
                            .padding(horizontal = 2.dp, vertical = 2.dp)
                            .focusRequester(focusRequester)
                            .onFocusChanged { isFocused = it.isFocused }
                            .testTag("chat_input_field"),
                        decorationBox = { innerTextField ->
                            Box(modifier = Modifier.fillMaxWidth()) {
                                if (inputValue.text.isEmpty()) {
                                    Text(
                                        text = placeholderText,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = JasperComposerPlaceholder
                                    )
                                }
                                innerTextField()
                            }
                        }
                    )

                    Spacer(Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { showAttachMenu = true },
                            enabled = !isGenerating,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("composer_plus_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Add,
                                contentDescription = "Add attachment",
                                tint = JasperTextSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        ComposerSendOrStopButton(
                            isGenerating = isGenerating,
                            canSend = canSend,
                            onStop = onStop,
                            onSend = { dispatchSend() }
                        )
                    }
                }
            }
        }
    }

    if (showAttachMenu) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showAttachMenu = false },
            sheetState = sheetState,
            containerColor = JasperSurfaceContainerLow,
            contentColor = JasperTextPrimary,
            modifier = Modifier.testTag("attach_bottom_sheet")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Add to chat",
                    style = MaterialTheme.typography.titleMedium,
                    color = JasperTextPrimary,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                )

                AttachmentSheetOption(
                    icon = Icons.Outlined.AutoAwesome,
                    title = "Create image",
                    subtitle = if (imageQuotaStatus != null) {
                        "Generate with Jasper AI (${imageQuotaStatus.remaining}/${imageQuotaStatus.dailyLimit} remaining today)"
                    } else {
                        "Generate artwork from a text prompt"
                    },
                    testTag = "attach_create_image_button",
                    onClick = {
                        showAttachMenu = false
                        onCreateImage()
                    }
                )
                AttachmentSheetOption(
                    icon = Icons.Outlined.PhotoCamera,
                    title = "Take a photo",
                    subtitle = "Capture an image with camera",
                    testTag = "attach_camera_button",
                    onClick = {
                        showAttachMenu = false
                        onTakePhoto()
                    }
                )
                AttachmentSheetOption(
                    icon = Icons.Outlined.Image,
                    title = "Choose from gallery",
                    subtitle = "Select JPG, PNG, or WebP photos",
                    testTag = "attach_image_button",
                    onClick = {
                        showAttachMenu = false
                        onPickImage()
                    }
                )
                AttachmentSheetOption(
                    icon = Icons.Outlined.AttachFile,
                    title = "Attach document",
                    subtitle = "PDF, Word, Excel, PowerPoint, Text",
                    testTag = "attach_document_button",
                    onClick = {
                        showAttachMenu = false
                        onPickDocument()
                    }
                )

                Spacer(Modifier.height(10.dp))
            }
        }
    }
}

@Composable
private fun ComposerSendOrStopButton(
    isGenerating: Boolean,
    canSend: Boolean,
    onStop: () -> Unit,
    onSend: () -> Unit
) {
    if (isGenerating) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onStop)
                .testTag("stop_generation_button"),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = CircleShape,
                color = JasperError,
                modifier = Modifier.size(34.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Outlined.Stop,
                        contentDescription = "Stop generation",
                        tint = JasperOnError,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    } else {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .clickable(enabled = canSend, role = Role.Button, onClick = onSend)
                .testTag("send_message_button"),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = CircleShape,
                color = if (canSend) JasperPrimary else JasperSurfaceContainerHigh,
                modifier = Modifier.size(34.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Send message",
                        tint = if (canSend) JasperOnPrimary else JasperTextMuted,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun AttachmentSheetOption(
    icon: ImageVector,
    title: String,
    subtitle: String,
    testTag: String,
    onClick: () -> Unit
) {
    LiquidGlassSurface(
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(JasperSurfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = JasperTextPrimary,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(Modifier.width(14.dp))
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = JasperTextPrimary
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = JasperTextSecondary
                )
            }
        }
    }
}

@Composable
private fun GeneratedDocumentArtifactCard(
    attachment: AttachmentInfo,
    onPreview: () -> Unit,
    onSaveAs: () -> Unit,
    onShare: () -> Unit
) {
    val badge = DocumentProcessor.formatExtensionBadge(
        name = attachment.name,
        mimeType = attachment.mimeType,
        isImage = false
    )
    val sizeText = DocumentProcessor.formatFileSize(attachment.sizeBytes)
    LiquidGlassSurface(
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .widthIn(max = 340.dp)
            .fillMaxWidth()
            .testTag("generated_doc_card_${attachment.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = JasperSurfaceContainerHigh
                ) {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = RedHatMonoFontFamily,
                        color = JasperTextPrimary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = attachment.name.ifBlank { "Document" },
                        style = MaterialTheme.typography.titleSmall,
                        color = JasperTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (sizeText.isNotBlank()) {
                        Text(
                            text = sizeText,
                            style = MaterialTheme.typography.bodySmall,
                            color = JasperTextSecondary
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = onPreview,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Visibility,
                        contentDescription = null,
                        tint = JasperTextPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Preview", color = JasperTextPrimary)
                }
                TextButton(
                    onClick = onSaveAs,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Download,
                        contentDescription = null,
                        tint = JasperTextPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Save As", color = JasperTextPrimary)
                }
                TextButton(
                    onClick = onShare,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Share,
                        contentDescription = null,
                        tint = JasperTextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Share", color = JasperTextSecondary)
                }
            }
        }
    }
}

private fun shareLocalAttachment(context: Context, attachment: AttachmentInfo) {
    runCatching {
        val parsed = Uri.parse(attachment.localUri)
        val shareUri = if (parsed.scheme == "file" && !parsed.path.isNullOrBlank()) {
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                File(parsed.path!!)
            )
        } else {
            parsed
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = attachment.mimeType.ifBlank { if (attachment.isImage) "image/png" else "*/*" }
            putExtra(Intent.EXTRA_STREAM, shareUri)
            putExtra(Intent.EXTRA_SUBJECT, attachment.name.ifBlank { "Shared from Jasper" })
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share ${attachment.name.ifBlank { "file" }}"))
    }
}
