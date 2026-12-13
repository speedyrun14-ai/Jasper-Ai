package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.BuildConfig
import com.example.auth.currentAuthProviderLabel
import com.example.core.DeviceCapabilityReport
import com.example.data.local.DeviceQwenDownloadPrefs
import com.example.data.local.DownloadedModelEntity
import com.example.data.local.LocalConversationEntity
import com.example.data.local.LocalMemoryEntity
import com.example.data.local.LocalMessageEntity
import com.example.data.local.NotificationPreferences
import com.example.data.local.ServerEndpointConfig
import com.example.data.model.MemoryType
import com.example.data.model.UserSettingsRecord
import com.example.intelligence.AiDiagnosticSnapshot
import com.example.intelligence.CatalogModelSpec
import com.example.intelligence.ImageQuotaStatus
import com.example.intelligence.LocalModelManager
import com.example.intelligence.ModelDownloadProgress
import com.example.intelligence.ModelDownloadState
import com.example.intelligence.ServerHealthResult
import com.example.ui.components.JasperOrbAvatar
import com.example.ui.components.LiquidGlassBrandPill
import com.example.ui.components.LiquidGlassSurface
import com.example.ui.components.LiquidGlassTopIconButton
import com.example.ui.components.ObsidianTexturedBackground
import com.example.ui.screens.settings.AboutSettingsSection
import com.example.ui.screens.settings.GeneralSettingsSection
import com.example.ui.screens.settings.LiquidGlassGroupCard
import com.example.ui.screens.settings.LiquidGlassInsetDivider
import com.example.ui.screens.settings.LiquidGlassSectionLabel
import com.example.ui.screens.settings.MemorySettingsSection
import com.example.ui.screens.settings.NotificationsSettingsSection
import com.example.ui.screens.settings.OfflineAiSettingsSection
import com.example.ui.screens.settings.PrivacyAndFilesSettingsSection
import com.example.ui.screens.settings.SettingsHubRow
import com.example.ui.screens.settings.SettingsSection
import com.example.ui.theme.JasperError
import com.example.ui.theme.JasperOnError
import com.example.ui.theme.JasperOnPrimary
import com.example.ui.theme.JasperPrimary
import com.example.ui.theme.JasperSurfaceContainerLow
import com.example.ui.theme.JasperTextPrimary
import com.example.ui.theme.JasperTextSecondary
import com.example.ui.theme.RedHatMonoFontFamily

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    userId: String,
    userDisplayName: String,
    userEmail: String?,
    userPhotoUrl: String?,
    settings: UserSettingsRecord,
    notificationPreferences: NotificationPreferences = NotificationPreferences(),
    memories: List<LocalMemoryEntity>,
    conversations: List<LocalConversationEntity> = emptyList(),
    bookmarkedMessages: List<LocalMessageEntity> = emptyList(),
    onNavigateBack: () -> Unit = {},
    onUpdateSettings: (UserSettingsRecord) -> Unit,
    onUpdateNotificationPreferences: (NotificationPreferences) -> Unit = {},
    onRefreshNotificationSchedule: () -> Unit = {},
    onMarkNotificationPermissionAsked: () -> Unit = {},
    onAddMemory: (MemoryType, String) -> Unit,
    onUpdateMemory: (LocalMemoryEntity, String, MemoryType) -> Unit,
    onDeleteMemory: (String) -> Unit,
    onClearAllMemories: () -> Unit,
    onRemoveBookmark: (String) -> Unit = {},
    onToggleArchiveConversation: (LocalConversationEntity) -> Unit = {},
    onDeleteConversation: (String) -> Unit = {},
    onClearAllChats: () -> Unit,
    onClearKnowledgeCache: () -> Unit = {},
    onExportAllDataJson: suspend () -> String,
    onSignOut: () -> Unit,
    initialSection: SettingsSection = SettingsSection.HUB,
    deviceCapabilities: DeviceCapabilityReport? = null,
    sharedQwen3Model: DownloadedModelEntity? = null,
    deviceQwenPrefs: DeviceQwenDownloadPrefs = DeviceQwenDownloadPrefs(),
    qwen3DownloadProgress: ModelDownloadProgress? = null,
    onPauseQwen3Download: () -> Unit = {},
    onResumeOrRetryDownload: () -> Unit = {},
    onResumeOrRetryQwen3Download: () -> Unit = onResumeOrRetryDownload,
    onVerifyQwen3Model: () -> Unit = {},
    catalogModels: List<CatalogModelSpec> = LocalModelManager.defaultCuratedCatalog(),
    installedOfflineModels: List<DownloadedModelEntity> = listOfNotNull(sharedQwen3Model),
    onCancelQwen3Download: () -> Unit = {},
    onDeleteOfflineModel: (DownloadedModelEntity) -> Unit = {},
    onToggleWifiOnlyDownload: (Boolean) -> Unit = {},
    onUseMobileDataDownload: () -> Unit = {},
    onDownloadCatalogModel: (CatalogModelSpec) -> Unit = {},
    onActivateOfflineModel: (String) -> Unit = {},
    isOnline: Boolean = true,
    aiDiagnostics: AiDiagnosticSnapshot = AiDiagnosticSnapshot(),
    loadedOfflineModelId: String? = null,
    serverConfig: ServerEndpointConfig = ServerEndpointConfig(),
    isTestingServerConnection: Boolean = false,
    serverHealthResult: ServerHealthResult? = null,
    onSaveServerConfig: (Boolean, String, String, String) -> Unit = { _, _, _, _ -> },
    onTestServerConnection: (String, String, String) -> Unit = { _, _, _ -> },
    onResetServerConfig: () -> Unit = {},
    onClearServerHealthResult: () -> Unit = {},
    imageGatewayUrl: String = "",
    imageQuotaStatus: ImageQuotaStatus? = null,
    onSaveImageGatewayUrl: (String) -> Unit = {},
    onRefreshImageQuota: () -> Unit = {}
) {
    var currentSection by remember(initialSection) { mutableStateOf(initialSection) }
    var showSignOutConfirm by remember { mutableStateOf(false) }
    var showClearChatsConfirm by remember { mutableStateOf(false) }
    var showResetDefaultsConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(initialSection) {
        if (initialSection != SettingsSection.HUB) {
            currentSection = initialSection
        }
    }

    if (currentSection != SettingsSection.HUB) {
        BackHandler {
            currentSection = SettingsSection.HUB
        }
    }

    ObsidianTexturedBackground(
        ambientCenterYRatio = 0.15f,
        ambientPeakAlpha = 0.10f
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Transparent)
        ) {
            // 3-item iOS 26 Liquid Glass Header matching jasper_settings.html
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                LiquidGlassTopIconButton(
                    icon = Icons.Outlined.ChevronLeft,
                    contentDescription = if (currentSection == SettingsSection.HUB) {
                        "Back to Jasper"
                    } else {
                        "Back to Settings"
                    },
                    onClick = {
                        if (currentSection == SettingsSection.HUB) {
                            onNavigateBack()
                        } else {
                            currentSection = SettingsSection.HUB
                        }
                    },
                    modifier = Modifier.testTag("navigate_back_button")
                )

                LiquidGlassBrandPill(
                    text = currentSection.title,
                    icon = Icons.Outlined.Settings,
                    modifier = Modifier.testTag("settings_header_pill")
                )

                LiquidGlassTopIconButton(
                    icon = Icons.Outlined.Tune,
                    contentDescription = "Reset preferences to defaults",
                    onClick = { showResetDefaultsConfirm = true },
                    modifier = Modifier.testTag("settings_quick_reset_button")
                )
            }

            AnimatedContent(
                targetState = currentSection,
                transitionSpec = {
                    if (targetState == SettingsSection.HUB) {
                        (slideInHorizontally(tween(220)) { -it / 4 } + fadeIn(tween(180))) togetherWith
                            (slideOutHorizontally(tween(180)) { it / 4 } + fadeOut(tween(140)))
                    } else {
                        (slideInHorizontally(tween(220)) { it / 4 } + fadeIn(tween(180))) togetherWith
                            (slideOutHorizontally(tween(180)) { -it / 4 } + fadeOut(tween(140)))
                    }
                },
                label = "liquid_glass_settings_nav",
                modifier = Modifier.weight(1f)
            ) { section ->
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    LazyColumn(
                        modifier = Modifier
                            .widthIn(max = 680.dp)
                            .fillMaxSize()
                            .navigationBarsPadding()
                            .testTag("settings_list"),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        when (section) {
                            SettingsSection.HUB -> {
                                // Jasper Identity Glass Card matching jasper_settings.html
                                item {
                                    LiquidGlassGroupCard(contentPadding = false) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { currentSection = SettingsSection.GENERAL }
                                                .padding(16.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            if (!userPhotoUrl.isNullOrBlank()) {
                                                AsyncImage(
                                                    model = userPhotoUrl,
                                                    contentDescription = "Profile photo",
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier
                                                        .size(48.dp)
                                                        .clip(CircleShape)
                                                )
                                            } else {
                                                JasperOrbAvatar(
                                                    size = 48.dp,
                                                    animationsEnabled = false
                                                )
                                            }
                                            Spacer(Modifier.width(12.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = userDisplayName.ifBlank { "Jasper AI" },
                                                    style = MaterialTheme.typography.titleMedium,
                                                    color = JasperTextPrimary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = userEmail?.takeIf { it.isNotBlank() }
                                                        ?: "Personal Creative Assistant",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = JasperTextSecondary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            LiquidGlassSurface(
                                                shape = CircleShape,
                                                isPill = true
                                            ) {
                                                Text(
                                                    text = "Active",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = JasperTextPrimary,
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                                )
                                            }
                                            Spacer(Modifier.width(4.dp))
                                            Icon(
                                                imageVector = Icons.Outlined.ChevronRight,
                                                contentDescription = null,
                                                tint = JasperTextSecondary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }

                                // Group 1: Preferences & Assistant
                                item {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        LiquidGlassSectionLabel("Preferences & Intelligence")
                                        LiquidGlassGroupCard(contentPadding = false) {
                                            SettingsHubRow(
                                                icon = Icons.Outlined.Tune,
                                                title = "General",
                                                subtitle = "Account, ${settings.language}, tone & typography",
                                                testTag = "settings_hub_general",
                                                onClick = { currentSection = SettingsSection.GENERAL }
                                            )
                                            LiquidGlassInsetDivider()

                                            val modelState = qwen3DownloadProgress?.state
                                                ?: if (sharedQwen3Model != null) ModelDownloadState.READY
                                                else ModelDownloadState.fromWire(deviceQwenPrefs.status)
                                            val selectedModelId = qwen3DownloadProgress?.modelId?.ifBlank { deviceQwenPrefs.selectedModelId }
                                                ?: sharedQwen3Model?.modelId
                                                ?: deviceQwenPrefs.selectedModelId
                                            val specTotal = catalogModels.firstOrNull { it.modelId == selectedModelId }?.expectedSizeBytes
                                                ?: LocalModelManager.QWEN3_SIZE_BYTES
                                            val modelTotal = (qwen3DownloadProgress?.totalBytes ?: deviceQwenPrefs.totalBytes)
                                                .takeIf { it > 0L } ?: specTotal
                                            val modelDownloaded = maxOf(
                                                qwen3DownloadProgress?.bytesDownloaded ?: 0L,
                                                deviceQwenPrefs.downloadedBytes
                                            )
                                            val modelPct = ((modelDownloaded.toFloat() / modelTotal.toFloat()) * 100f)
                                                .toInt().coerceIn(0, 100)
                                            val modelSubtitle = when (modelState) {
                                                ModelDownloadState.READY -> "Online ready • On-device assistant installed"
                                                ModelDownloadState.DOWNLOADING -> "Downloading on-device assistant ($modelPct%)"
                                                ModelDownloadState.WAITING_FOR_WIFI -> "Waiting for Wi-Fi ($modelPct%)"
                                                ModelDownloadState.VERIFYING, ModelDownloadState.VALIDATING -> "Checking offline files…"
                                                ModelDownloadState.PAUSED -> "Download paused at $modelPct%"
                                                ModelDownloadState.ERROR -> "Download paused • Tap to retry"
                                                ModelDownloadState.INCOMPATIBLE -> "Online assistant active"
                                                ModelDownloadState.IDLE -> "Online status, offline catalog & runtime"
                                            }
                                            val modelBadge = when (modelState) {
                                                ModelDownloadState.READY -> "Ready"
                                                ModelDownloadState.DOWNLOADING -> "$modelPct%"
                                                ModelDownloadState.WAITING_FOR_WIFI -> "Wi-Fi"
                                                ModelDownloadState.PAUSED -> "Paused"
                                                ModelDownloadState.ERROR -> "Retry"
                                                else -> null
                                            }
                                            SettingsHubRow(
                                                icon = Icons.Outlined.Memory,
                                                title = "AI Models",
                                                subtitle = modelSubtitle,
                                                badgeText = modelBadge,
                                                testTag = "settings_hub_ai_models",
                                                onClick = { currentSection = SettingsSection.AI_MODELS }
                                            )
                                        }
                                    }
                                }

                                // Group 2: Data & Alerts
                                item {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        LiquidGlassSectionLabel("Data & Alerts")
                                        LiquidGlassGroupCard(contentPadding = false) {
                                            SettingsHubRow(
                                                icon = Icons.Outlined.Psychology,
                                                title = "Memory",
                                                subtitle = "${memories.size} memories • ${bookmarkedMessages.size} saved • ${conversations.size} chats",
                                                badgeText = "${memories.size}",
                                                testTag = "settings_hub_memory",
                                                onClick = { currentSection = SettingsSection.MEMORY }
                                            )
                                            LiquidGlassInsetDivider()
                                            SettingsHubRow(
                                                icon = Icons.Outlined.Security,
                                                title = "Privacy & Files",
                                                subtitle = "Photos, documents, citations & data export",
                                                testTag = "settings_hub_privacy_files",
                                                onClick = { currentSection = SettingsSection.PRIVACY_FILES }
                                            )
                                            LiquidGlassInsetDivider()
                                            SettingsHubRow(
                                                icon = Icons.Outlined.NotificationsActive,
                                                title = "Notifications",
                                                subtitle = if (notificationPreferences.notificationsEnabled) {
                                                    "Reminders & reply alerts enabled"
                                                } else {
                                                    "Notifications paused"
                                                },
                                                testTag = "settings_hub_notifications",
                                                onClick = { currentSection = SettingsSection.NOTIFICATIONS }
                                            )
                                        }
                                    }
                                }

                                // Group 3: Information & Account Actions
                                item {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        LiquidGlassSectionLabel("Information & Account")
                                        LiquidGlassGroupCard(contentPadding = false) {
                                            SettingsHubRow(
                                                icon = Icons.Outlined.Info,
                                                title = "About Jasper",
                                                subtitle = "Version ${BuildConfig.VERSION_NAME}",
                                                testTag = "settings_hub_about",
                                                onClick = { currentSection = SettingsSection.ABOUT }
                                            )
                                            LiquidGlassInsetDivider()
                                            SettingsHubRow(
                                                icon = Icons.Outlined.DeleteOutline,
                                                title = "Clear Conversations",
                                                subtitle = if (conversations.isEmpty()) "No saved chats" else "${conversations.size} conversations",
                                                destructive = true,
                                                testTag = "settings_hub_clear_chats",
                                                onClick = { showClearChatsConfirm = true }
                                            )
                                            LiquidGlassInsetDivider()
                                            SettingsHubRow(
                                                icon = Icons.AutoMirrored.Outlined.Logout,
                                                title = "Sign Out",
                                                subtitle = userEmail?.takeIf { it.isNotBlank() }
                                                    ?: "Disconnect ${currentAuthProviderLabel()} account",
                                                destructive = true,
                                                testTag = "sign_out_button",
                                                onClick = { showSignOutConfirm = true }
                                            )
                                        }
                                    }
                                }

                                // Bottom Floating Liquid Glass Pill Footer matching jasper_settings.html
                                item {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 6.dp, bottom = 12.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        LiquidGlassSurface(
                                            shape = CircleShape,
                                            isPill = true
                                        ) {
                                            Text(
                                                text = "Jasper AI",
                                                fontFamily = RedHatMonoFontFamily,
                                                fontSize = 12.sp,
                                                lineHeight = 16.sp,
                                                color = JasperTextSecondary,
                                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            SettingsSection.GENERAL -> item {
                                GeneralSettingsSection(
                                    userDisplayName = userDisplayName,
                                    userEmail = userEmail,
                                    userPhotoUrl = userPhotoUrl,
                                    settings = settings,
                                    onUpdateSettings = onUpdateSettings,
                                    onSignOut = onSignOut
                                )
                            }

                            SettingsSection.AI_MODELS -> item {
                                OfflineAiSettingsSection(
                                    deviceCapabilities = deviceCapabilities,
                                    sharedQwen3Model = sharedQwen3Model,
                                    deviceQwenPrefs = deviceQwenPrefs,
                                    downloadProgress = qwen3DownloadProgress,
                                    onPauseDownload = onPauseQwen3Download,
                                    onResumeOrRetryDownload = onResumeOrRetryQwen3Download,
                                    onVerifyModel = onVerifyQwen3Model,
                                    catalogModels = catalogModels,
                                    installedModels = installedOfflineModels,
                                    onCancelDownload = onCancelQwen3Download,
                                    onDeleteModel = onDeleteOfflineModel,
                                    onToggleWifiOnly = onToggleWifiOnlyDownload,
                                    onUseMobileData = onUseMobileDataDownload,
                                    onDownloadCatalogModel = onDownloadCatalogModel,
                                    onActivateModel = onActivateOfflineModel,
                                    isOnline = isOnline,
                                    aiDiagnostics = aiDiagnostics,
                                    loadedOfflineModelId = loadedOfflineModelId
                                )
                            }

                            SettingsSection.MEMORY -> item {
                                MemorySettingsSection(
                                    settings = settings,
                                    memories = memories,
                                    onUpdateSettings = onUpdateSettings,
                                    onAddMemory = onAddMemory,
                                    onUpdateMemory = onUpdateMemory,
                                    onDeleteMemory = onDeleteMemory,
                                    onClearAllMemories = onClearAllMemories,
                                    bookmarkedMessages = bookmarkedMessages,
                                    onRemoveBookmark = onRemoveBookmark,
                                    conversations = conversations,
                                    onToggleArchive = onToggleArchiveConversation,
                                    onDeleteConversation = onDeleteConversation,
                                    onClearAllChats = onClearAllChats
                                )
                            }

                            SettingsSection.PRIVACY_FILES -> item {
                                PrivacyAndFilesSettingsSection(
                                    settings = settings,
                                    onUpdateSettings = onUpdateSettings,
                                    onExportAllDataJson = onExportAllDataJson,
                                    onClearKnowledgeCache = onClearKnowledgeCache,
                                    onClearAllMemories = onClearAllMemories,
                                    onClearAllChats = onClearAllChats,
                                    imageGatewayUrl = imageGatewayUrl,
                                    imageQuotaStatus = imageQuotaStatus,
                                    onSaveImageGatewayUrl = onSaveImageGatewayUrl,
                                    onRefreshImageQuota = onRefreshImageQuota
                                )
                            }

                            SettingsSection.NOTIFICATIONS -> item {
                                NotificationsSettingsSection(
                                    notificationPreferences = notificationPreferences,
                                    onUpdateNotificationPreferences = onUpdateNotificationPreferences,
                                    onRefreshNotificationSchedule = onRefreshNotificationSchedule,
                                    onMarkNotificationPermissionAsked = onMarkNotificationPermissionAsked
                                )
                            }

                            SettingsSection.ABOUT -> item {
                                AboutSettingsSection()
                            }
                        }
                    }
                }
            }
        }
    }

    if (showResetDefaultsConfirm) {
        AlertDialog(
            onDismissRequest = { showResetDefaultsConfirm = false },
            containerColor = JasperSurfaceContainerLow,
            titleContentColor = JasperTextPrimary,
            textContentColor = JasperTextSecondary,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Reset Preferences?") },
            text = { Text("Restore default language, tone, font scale, and layout settings for Jasper?") },
            confirmButton = {
                Button(
                    onClick = {
                        showResetDefaultsConfirm = false
                        onUpdateSettings(UserSettingsRecord(userId = userId))
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = JasperPrimary,
                        contentColor = JasperOnPrimary
                    ),
                    modifier = Modifier.testTag("confirm_reset_defaults_button")
                ) {
                    Text("Reset")
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDefaultsConfirm = false }) {
                    Text("Cancel", color = JasperTextSecondary)
                }
            }
        )
    }

    if (showClearChatsConfirm) {
        AlertDialog(
            onDismissRequest = { showClearChatsConfirm = false },
            containerColor = JasperSurfaceContainerLow,
            titleContentColor = JasperTextPrimary,
            textContentColor = JasperTextSecondary,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Clear Conversations?") },
            text = { Text("This permanently deletes all conversations and attached files saved under your account.") },
            confirmButton = {
                Button(
                    onClick = {
                        showClearChatsConfirm = false
                        onClearAllChats()
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = JasperError,
                        contentColor = JasperOnError
                    ),
                    modifier = Modifier.testTag("confirm_hub_clear_chats_button")
                ) {
                    Text("Clear All")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearChatsConfirm = false }) {
                    Text("Cancel", color = JasperTextSecondary)
                }
            }
        )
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
                    )
                ) {
                    Text("Sign Out")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSignOutConfirm = false }) {
                    Text("Cancel", color = JasperTextSecondary)
                }
            }
        )
    }
}
