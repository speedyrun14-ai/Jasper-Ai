package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.ErrorRecordEntity
import com.example.data.local.LocalMemoryEntity
import com.example.data.local.NotificationPreferences
import com.example.data.model.Conciseness
import com.example.data.model.MemoryType
import com.example.data.model.ResponseStyle
import com.example.data.model.UserSettingsRecord
import com.example.intelligence.ToolDescriptor
import com.example.notifications.JasperNotificationHelper
import com.example.ui.theme.JasperAccent
import com.example.ui.theme.JasperBackground
import com.example.ui.theme.JasperError
import com.example.ui.theme.JasperOnPrimary
import com.example.ui.theme.JasperOutline
import com.example.ui.theme.JasperPrimary
import com.example.ui.theme.JasperSecondary
import com.example.ui.theme.JasperSecondaryContainer
import com.example.ui.theme.JasperSurface
import com.example.ui.theme.JasperSurfaceVariant
import com.example.ui.theme.JasperTextMuted
import com.example.ui.theme.JasperTextSecondary
import com.example.ui.theme.JasperWarning
import com.example.ui.theme.JasperWarningContainer
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    userId: String,
    userDisplayName: String,
    userEmail: String?,
    userPhotoUrl: String?,
    activeModelLabel: String,
    settings: UserSettingsRecord,
    notificationPreferences: NotificationPreferences = NotificationPreferences(),
    memories: List<LocalMemoryEntity>,
    availableTools: List<ToolDescriptor>,
    errorRecords: List<ErrorRecordEntity>,
    onUpdateSettings: (UserSettingsRecord) -> Unit,
    onUpdateNotificationPreferences: (NotificationPreferences) -> Unit = {},
    onRefreshNotificationSchedule: () -> Unit = {},
    onMarkNotificationPermissionAsked: () -> Unit = {},
    onAddMemory: (MemoryType, String) -> Unit,
    onUpdateMemory: (LocalMemoryEntity, String, MemoryType) -> Unit,
    onDeleteMemory: (String) -> Unit,
    onClearAllMemories: () -> Unit,
    onClearAllChats: () -> Unit,
    onExportAllDataJson: suspend () -> String,
    onReopenOnboarding: () -> Unit,
    onOpenModels: () -> Unit,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var systemNotificationsGranted by remember {
        mutableStateOf(JasperNotificationHelper.hasNotificationPermission(context))
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        onMarkNotificationPermissionAsked()
        systemNotificationsGranted = JasperNotificationHelper.hasNotificationPermission(context)
        if (granted) {
            onRefreshNotificationSchedule()
        }
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val nowGranted = JasperNotificationHelper.hasNotificationPermission(context)
                if (nowGranted != systemNotificationsGranted) {
                    systemNotificationsGranted = nowGranted
                    if (nowGranted) {
                        onRefreshNotificationSchedule()
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var showCustomInstructions by remember { mutableStateOf(false) }
    var showMemoryManager by remember { mutableStateOf(false) }
    var showClearChatsConfirm by remember { mutableStateOf(false) }
    var showSignOutConfirm by remember { mutableStateOf(false) }
    var showPermissionSettingsDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(JasperBackground)
    ) {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(containerColor = JasperSurface),
            title = {
                Column {
                    Text("Settings", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Personalization, Memory & Preferences",
                        style = MaterialTheme.typography.labelSmall,
                        color = JasperTextSecondary
                    )
                }
            }
        )

        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxSize()
                    .testTag("settings_list"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Account Profile Card
                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = JasperSurface,
                        border = BorderStroke(1.dp, JasperOutline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (!userPhotoUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = userPhotoUrl,
                                    contentDescription = "Profile photo",
                                    modifier = Modifier
                                        .size(52.dp)
                                        .clip(CircleShape),
                                    contentScale = ContentScale.Crop
                                )
                            } else {
                                Image(
                                    painter = painterResource(id = R.drawable.ic_jasper_logo),
                                    contentDescription = "User avatar",
                                    modifier = Modifier
                                        .size(52.dp)
                                        .clip(CircleShape),
                                    contentScale = ContentScale.Crop
                                )
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(userDisplayName.ifBlank { "Jasper User" }, style = MaterialTheme.typography.titleMedium)
                                if (!userEmail.isNullOrBlank()) {
                                    Text(userEmail, style = MaterialTheme.typography.bodySmall, color = JasperTextSecondary)
                                }
                            }
                            OutlinedButton(
                                onClick = { showSignOutConfirm = true },
                                modifier = Modifier.testTag("sign_out_button")
                            ) {
                                Icon(Icons.AutoMirrored.Outlined.Logout, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Sign Out")
                            }
                        }
                    }
                }

                // Personalization Section
                item {
                    SettingsSectionCard(title = "Personalization") {
                        Text("Response Style", style = MaterialTheme.typography.labelLarge)
                        Spacer(Modifier.height(6.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            ResponseStyle.entries.take(2).forEach { style ->
                                FilterChip(
                                    selected = settings.responseStyle == style.wireValue,
                                    onClick = { onUpdateSettings(settings.copy(responseStyle = style.wireValue)) },
                                    label = { Text(style.label) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            ResponseStyle.entries.drop(2).forEach { style ->
                                FilterChip(
                                    selected = settings.responseStyle == style.wireValue,
                                    onClick = { onUpdateSettings(settings.copy(responseStyle = style.wireValue)) },
                                    label = { Text(style.label) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        Spacer(Modifier.height(10.dp))
                        Text("Detail Level", style = MaterialTheme.typography.labelLarge)
                        Spacer(Modifier.height(6.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Conciseness.entries.forEach { level ->
                                FilterChip(
                                    selected = settings.conciseness == level.wireValue,
                                    onClick = { onUpdateSettings(settings.copy(conciseness = level.wireValue)) },
                                    label = { Text(level.label) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = JasperOutline)
                        SettingsNavigationRow(
                            icon = Icons.Outlined.Tune,
                            title = "Custom Instructions",
                            subtitle = if (settings.customInstructions.isBlank()) "None set" else settings.customInstructions.take(60),
                            onClick = { showCustomInstructions = true }
                        )
                        HorizontalDivider(color = JasperOutline)
                        SettingsNavigationRow(
                            icon = Icons.Outlined.Psychology,
                            title = "Memory Manager",
                            subtitle = "${memories.size} saved item(s) • ${if (settings.memoryEnabled) "Active" else "Paused"}",
                            onClick = { showMemoryManager = true },
                            testTag = "open_memory_manager"
                        )
                    }
                }

                // Assistant & Knowledge Section
                item {
                    SettingsSectionCard(title = "Assistant & Knowledge") {
                        SettingsNavigationRow(
                            icon = Icons.Outlined.Memory,
                            title = "Offline Models",
                            subtitle = if (activeModelLabel == "Standard") "Standard Assistant" else "Active: $activeModelLabel",
                            onClick = onOpenModels,
                            testTag = "settings_open_models"
                        )
                        HorizontalDivider(color = JasperOutline)
                        SettingsSwitchRow(
                            title = "Online Knowledge Lookup",
                            subtitle = "Look up up-to-date public information when online",
                            checked = settings.webKnowledgeEnabled,
                            onCheckedChange = { onUpdateSettings(settings.copy(webKnowledgeEnabled = it)) },
                            testTag = "switch_web_knowledge"
                        )
                        HorizontalDivider(color = JasperOutline)
                        SettingsSwitchRow(
                            title = "Show Source Citations",
                            subtitle = "Attach clickable reference links beneath retrieved answers",
                            checked = settings.citationsEnabled,
                            onCheckedChange = { onUpdateSettings(settings.copy(citationsEnabled = it)) }
                        )
                    }
                }

                // Notifications Section
                item {
                    SettingsSectionCard(title = "Notifications") {
                        SettingsSwitchRow(
                            title = "Enable Notifications",
                            subtitle = "Allow Jasper to send helpful daytime reminders and response alerts",
                            checked = notificationPreferences.notificationsEnabled,
                            onCheckedChange = { enabled ->
                                onUpdateNotificationPreferences(
                                    notificationPreferences.copy(notificationsEnabled = enabled)
                                )
                                if (enabled && !systemNotificationsGranted) {
                                    val hostActivity = context.findHostActivity()
                                    val canPromptInApp = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                        (!notificationPreferences.permissionAskedOnce ||
                                            (hostActivity != null && JasperNotificationHelper.shouldShowPermissionRationale(hostActivity)))
                                    if (canPromptInApp) {
                                        onMarkNotificationPermissionAsked()
                                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else {
                                        showPermissionSettingsDialog = true
                                    }
                                }
                            },
                            testTag = "switch_notifications_master"
                        )

                        if (notificationPreferences.notificationsEnabled && !systemNotificationsGranted) {
                            Spacer(Modifier.height(6.dp))
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = JasperWarningContainer.copy(alpha = 0.7f),
                                border = BorderStroke(1.dp, JasperWarning.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("notification_permission_banner")
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = Icons.Outlined.NotificationsOff,
                                            contentDescription = null,
                                            tint = JasperWarning,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = "Android notification permission is off",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = JasperWarning
                                        )
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = "Jasper respects Android system permissions. Enable notifications in Android Settings whenever you'd like to receive alerts.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    OutlinedButton(
                                        onClick = {
                                            val hostActivity = context.findHostActivity()
                                            val canPrompt = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                                (!notificationPreferences.permissionAskedOnce ||
                                                    (hostActivity != null && JasperNotificationHelper.shouldShowPermissionRationale(hostActivity)))
                                            if (canPrompt) {
                                                onMarkNotificationPermissionAsked()
                                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                            } else {
                                                JasperNotificationHelper.openAppNotificationSettings(context)
                                            }
                                        },
                                        modifier = Modifier.testTag("notification_permission_action_button")
                                    ) {
                                        Text(
                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                                !notificationPreferences.permissionAskedOnce
                                            ) {
                                                "Allow Notifications"
                                            } else {
                                                "Open Android Settings"
                                            }
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                        }

                        HorizontalDivider(color = JasperOutline)
                        SettingsSwitchRow(
                            title = "Daily Helpful Suggestions",
                            subtitle = "3–4 friendly daytime reminders spaced naturally (none at night)",
                            checked = notificationPreferences.dailyEngagementEnabled && notificationPreferences.notificationsEnabled,
                            enabled = notificationPreferences.notificationsEnabled,
                            onCheckedChange = { enabled ->
                                onUpdateNotificationPreferences(
                                    notificationPreferences.copy(dailyEngagementEnabled = enabled)
                                )
                            },
                            testTag = "switch_notifications_daily"
                        )
                        HorizontalDivider(color = JasperOutline)
                        SettingsSwitchRow(
                            title = "Response-Ready Alerts",
                            subtitle = "Notify when a longer reply or task finishes while you're away",
                            checked = notificationPreferences.responseReadyEnabled && notificationPreferences.notificationsEnabled,
                            enabled = notificationPreferences.notificationsEnabled,
                            onCheckedChange = { enabled ->
                                onUpdateNotificationPreferences(
                                    notificationPreferences.copy(responseReadyEnabled = enabled)
                                )
                            },
                            testTag = "switch_notifications_response_ready"
                        )

                        if (notificationPreferences.notificationsEnabled && systemNotificationsGranted) {
                            Spacer(Modifier.height(6.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(top = 2.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.NotificationsActive,
                                    contentDescription = null,
                                    tint = JasperAccent,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "Active • Delivery timing respects Android battery and background rules.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = JasperTextSecondary
                                )
                            }
                        }
                    }
                }

                // Agent & Tasks Section
                item {
                    SettingsSectionCard(title = "Agent & Tasks") {
                        SettingsSwitchRow(
                            title = "Ask Before Saving Notes",
                            subtitle = "Confirm before tasks save changes to your notes",
                            checked = settings.confirmActionsEnabled,
                            onCheckedChange = { onUpdateSettings(settings.copy(confirmActionsEnabled = it)) }
                        )
                    }
                }

                // Appearance Section (Obsidian & Crimson Signature Theme)
                item {
                    SettingsSectionCard(title = "Appearance & Accessibility") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.Palette, contentDescription = null, tint = JasperAccent)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Theme Palette", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Obsidian & Crimson Signature Theme",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = JasperTextSecondary
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = JasperSecondaryContainer
                            ) {
                                Text(
                                    "Obsidian",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = JasperSecondary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                        HorizontalDivider(color = JasperOutline)
                        SettingsSwitchRow(
                            title = "Motion & Typing Animations",
                            subtitle = "Enable animated transitions and typing indicators",
                            checked = settings.animationsEnabled,
                            onCheckedChange = { onUpdateSettings(settings.copy(animationsEnabled = it)) }
                        )
                        HorizontalDivider(color = JasperOutline)
                        SettingsSwitchRow(
                            title = "Compact Chat Layout",
                            subtitle = "Tighter vertical spacing between conversation messages",
                            checked = settings.compactChatLayout,
                            onCheckedChange = { onUpdateSettings(settings.copy(compactChatLayout = it)) }
                        )
                        HorizontalDivider(color = JasperOutline)
                        Column(modifier = Modifier.padding(top = 8.dp)) {
                            var sliderScale by remember(settings.fontScale) {
                                mutableFloatStateOf(settings.fontScale.toFloat().coerceIn(0.85f, 1.35f))
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Typography Scale", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "${(sliderScale * 100).roundToInt()}%",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = JasperAccent
                                )
                            }
                            Slider(
                                value = sliderScale,
                                onValueChange = { sliderScale = it },
                                onValueChangeFinished = {
                                    onUpdateSettings(settings.copy(fontScale = sliderScale.toDouble()))
                                },
                                valueRange = 0.85f..1.35f,
                                steps = 4
                            )
                        }
                    }
                }

                // Data & Privacy Section
                item {
                    SettingsSectionCard(title = "Data & Privacy") {
                        SettingsNavigationRow(
                            icon = Icons.Outlined.Download,
                            title = "Export My Data (JSON)",
                            subtitle = "Export conversations, memories, and notes",
                            onClick = {
                                scope.launch {
                                    val json = onExportAllDataJson()
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "application/json"
                                        putExtra(Intent.EXTRA_SUBJECT, "Jasper Account Data Export")
                                        putExtra(Intent.EXTRA_TEXT, json)
                                    }
                                    context.startActivity(Intent.createChooser(intent, "Export Jasper Data"))
                                }
                            }
                        )
                        HorizontalDivider(color = JasperOutline)
                        SettingsNavigationRow(
                            icon = Icons.Outlined.Replay,
                            title = "Welcome Guide",
                            subtitle = "Review Jasper's welcome guide and tips",
                            onClick = onReopenOnboarding
                        )
                        HorizontalDivider(color = JasperOutline)
                        SettingsNavigationRow(
                            icon = Icons.Outlined.DeleteOutline,
                            title = "Clear All Chat History",
                            subtitle = "Permanently remove all conversations for your account",
                            onClick = { showClearChatsConfirm = true },
                            isDestructive = true
                        )
                    }
                }
            }
        }
    }

    if (showCustomInstructions) {
        var instructionsText by remember { mutableStateOf(settings.customInstructions) }
        var languageText by remember { mutableStateOf(settings.language) }
        AlertDialog(
            onDismissRequest = { showCustomInstructions = false },
            title = { Text("Custom Instructions") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = languageText,
                        onValueChange = { languageText = it },
                        label = { Text("Preferred Language") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = instructionsText,
                        onValueChange = { instructionsText = it },
                        label = { Text("How should Jasper respond to you?") },
                        placeholder = { Text("e.g., Prefer Kotlin examples, explain step by step...") },
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onUpdateSettings(
                            settings.copy(
                                language = languageText.ifBlank { "English" },
                                customInstructions = instructionsText.trim()
                            )
                        )
                        showCustomInstructions = false
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = JasperPrimary,
                        contentColor = JasperOnPrimary
                    )
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCustomInstructions = false }) { Text("Cancel") }
            }
        )
    }

    if (showMemoryManager) {
        MemoryManagerDialog(
            memoryEnabled = settings.memoryEnabled,
            memories = memories,
            onToggleMemoryEnabled = { onUpdateSettings(settings.copy(memoryEnabled = it)) },
            onAddMemory = onAddMemory,
            onUpdateMemory = onUpdateMemory,
            onDeleteMemory = onDeleteMemory,
            onClearAll = onClearAllMemories,
            onDismiss = { showMemoryManager = false }
        )
    }

    if (showClearChatsConfirm) {
        AlertDialog(
            onDismissRequest = { showClearChatsConfirm = false },
            title = { Text("Clear All Conversations?") },
            text = { Text("This permanently removes all saved conversations and messages from your account.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onClearAllChats()
                        showClearChatsConfirm = false
                    }
                ) {
                    Text("Clear All", color = JasperError)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearChatsConfirm = false }) { Text("Cancel") }
            }
        )
    }

    if (showSignOutConfirm) {
        AlertDialog(
            onDismissRequest = { showSignOutConfirm = false },
            title = { Text("Sign Out") },
            text = { Text("Sign out of your Google account on Jasper?") },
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
                TextButton(onClick = { showSignOutConfirm = false }) { Text("Cancel") }
            }
        )
    }

    if (showPermissionSettingsDialog) {
        AlertDialog(
            onDismissRequest = { showPermissionSettingsDialog = false },
            title = { Text("Enable Notifications in Android Settings") },
            text = {
                Text(
                    "Notification permission is currently disabled for Jasper on this device. To receive helpful daytime suggestions or response-ready alerts, open Android Notification Settings and turn on notifications for Jasper."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showPermissionSettingsDialog = false
                        JasperNotificationHelper.openAppNotificationSettings(context)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = JasperPrimary,
                        contentColor = JasperOnPrimary
                    )
                ) {
                    Text("Open Settings")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPermissionSettingsDialog = false }) { Text("Not Now") }
            }
        )
    }
}

@Composable
private fun MemoryManagerDialog(
    memoryEnabled: Boolean,
    memories: List<LocalMemoryEntity>,
    onToggleMemoryEnabled: (Boolean) -> Unit,
    onAddMemory: (MemoryType, String) -> Unit,
    onUpdateMemory: (LocalMemoryEntity, String, MemoryType) -> Unit,
    onDeleteMemory: (String) -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit
) {
    var newMemoryText by remember { mutableStateOf("") }
    var selectedType by remember { mutableStateOf(MemoryType.FACT) }
    var editTarget by remember { mutableStateOf<LocalMemoryEntity?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Memory Manager") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(400.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Enable Memory", style = MaterialTheme.typography.titleSmall)
                    Switch(checked = memoryEnabled, onCheckedChange = onToggleMemoryEnabled)
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = newMemoryText,
                        onValueChange = { newMemoryText = it },
                        label = { Text(if (editTarget == null) "Add approved fact" else "Update fact") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            val target = editTarget
                            if (target != null) {
                                onUpdateMemory(target, newMemoryText, selectedType)
                                editTarget = null
                            } else {
                                onAddMemory(selectedType, newMemoryText)
                            }
                            newMemoryText = ""
                        },
                        enabled = newMemoryText.isNotBlank() && memoryEnabled,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = JasperPrimary,
                            contentColor = JasperOnPrimary
                        )
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = "Save memory")
                    }
                }
                HorizontalDivider(color = JasperOutline)
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (memories.isEmpty()) {
                        item {
                            Text(
                                "No saved memories yet. Say 'Remember that I prefer concise Python code' in chat or add one above.",
                                style = MaterialTheme.typography.bodySmall,
                                color = JasperTextMuted
                            )
                        }
                    } else {
                        items(memories, key = { it.id }) { mem ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = JasperSurfaceVariant,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            MemoryType.fromWire(mem.type).label,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = JasperAccent
                                        )
                                        Text(mem.content, style = MaterialTheme.typography.bodySmall)
                                    }
                                    IconButton(onClick = {
                                        editTarget = mem
                                        newMemoryText = mem.content
                                        selectedType = MemoryType.fromWire(mem.type)
                                    }) {
                                        Icon(Icons.Outlined.Edit, contentDescription = "Edit memory", modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(onClick = { onDeleteMemory(mem.id) }) {
                                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete memory", tint = JasperError, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        },
        dismissButton = {
            if (memories.isNotEmpty()) {
                TextButton(onClick = onClearAll) {
                    Text("Clear All", color = JasperError)
                }
            }
        }
    )
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = JasperSurface,
        border = BorderStroke(1.dp, JasperOutline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = JasperAccent
            )
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun SettingsNavigationRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    isDestructive: Boolean = false,
    testTag: String? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .let { if (testTag != null) it.testTag(testTag) else it }
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (isDestructive) JasperError else JasperAccent
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = if (isDestructive) JasperError else MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = JasperTextSecondary
            )
        }
        Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = JasperTextMuted)
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    testTag: String? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else JasperTextMuted
            )
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = JasperTextSecondary)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            modifier = if (testTag != null) Modifier.testTag(testTag) else Modifier
        )
    }
}
