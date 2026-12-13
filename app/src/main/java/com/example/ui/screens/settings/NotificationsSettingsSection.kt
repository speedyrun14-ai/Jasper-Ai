package com.example.ui.screens.settings

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.local.NotificationPreferences
import com.example.notifications.JasperNotificationHelper
import com.example.ui.theme.JasperOnPrimary
import com.example.ui.theme.JasperOutline
import com.example.ui.theme.JasperPrimary
import com.example.ui.theme.JasperSuccess
import com.example.ui.theme.JasperSurface
import com.example.ui.theme.JasperTextPrimary
import com.example.ui.theme.JasperTextSecondary
import com.example.ui.theme.JasperWarning
import com.example.ui.theme.JasperWarningContainer

private tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}

@Composable
fun NotificationsSettingsSection(
    notificationPreferences: NotificationPreferences,
    onUpdateNotificationPreferences: (NotificationPreferences) -> Unit,
    onRefreshNotificationSchedule: () -> Unit,
    onMarkNotificationPermissionAsked: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var systemNotificationsGranted by remember {
        mutableStateOf(JasperNotificationHelper.hasNotificationPermission(context))
    }
    var showPermissionSettingsDialog by remember { mutableStateOf(false) }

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

    Column(
        modifier = Modifier.testTag("notifications_settings_section"),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        LiquidGlassSectionLabel("Alerts & Permissions")
        LiquidGlassGroupCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LiquidGlassIconBadge(
                    icon = if (notificationPreferences.notificationsEnabled && systemNotificationsGranted) {
                        Icons.Outlined.NotificationsActive
                    } else {
                        Icons.Outlined.NotificationsOff
                    },
                    tint = if (notificationPreferences.notificationsEnabled && systemNotificationsGranted) {
                        JasperSuccess
                    } else {
                        JasperWarning
                    }
                )
                Spacer(Modifier.width(12.dp))
                SettingsSectionHeader(
                    title = "Notifications",
                    subtitle = "Daytime reminders, response-ready & offline AI model alerts"
                )
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !systemNotificationsGranted) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = JasperWarningContainer,
                    border = BorderStroke(1.dp, JasperOutline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = "Android notification permission is currently off.",
                            style = MaterialTheme.typography.bodySmall,
                            color = JasperWarning
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = {
                                val host = context.findHostActivity()
                                val canAskDirectly = host?.shouldShowRequestPermissionRationale(
                                    Manifest.permission.POST_NOTIFICATIONS
                                ) == true || !notificationPreferences.permissionAskedOnce
                                if (canAskDirectly) {
                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    showPermissionSettingsDialog = true
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("grant_notifications_button")
                        ) {
                            Text("Allow Notifications")
                        }
                    }
                }
            }

            SettingsToggleRow(
                title = "Enable Notifications",
                subtitle = "Master control for all Jasper alerts",
                checked = notificationPreferences.notificationsEnabled,
                onCheckedChange = { enabled ->
                    onUpdateNotificationPreferences(
                        notificationPreferences.copy(notificationsEnabled = enabled)
                    )
                },
                testTag = "switch_notifications_master"
            )
            LiquidGlassInsetDivider()
            SettingsToggleRow(
                title = "Daytime Reminders",
                subtitle = "Thoughtful check-in prompts during daytime hours",
                checked = notificationPreferences.dailyEngagementEnabled,
                enabled = notificationPreferences.notificationsEnabled,
                onCheckedChange = { enabled ->
                    onUpdateNotificationPreferences(
                        notificationPreferences.copy(dailyEngagementEnabled = enabled)
                    )
                },
                testTag = "switch_daily_notifications"
            )
            LiquidGlassInsetDivider()
            SettingsToggleRow(
                title = "Response-Ready Alerts",
                subtitle = "Notify when a long answer finishes while you switch apps",
                checked = notificationPreferences.responseReadyEnabled,
                enabled = notificationPreferences.notificationsEnabled,
                onCheckedChange = { enabled ->
                    onUpdateNotificationPreferences(
                        notificationPreferences.copy(responseReadyEnabled = enabled)
                    )
                },
                testTag = "switch_response_ready_notifications"
            )
        }
    }

    if (showPermissionSettingsDialog) {
        AlertDialog(
            onDismissRequest = { showPermissionSettingsDialog = false },
            containerColor = JasperSurface,
            titleContentColor = JasperTextPrimary,
            textContentColor = JasperTextSecondary,
            shape = RoundedCornerShape(22.dp),
            title = { Text("Enable Notifications in Settings") },
            text = {
                Text("Android notification permission was previously denied. Open system settings for Jasper to allow notifications.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showPermissionSettingsDialog = false
                        val intent = Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                            putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        runCatching { context.startActivity(intent) }
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = JasperPrimary,
                        contentColor = JasperOnPrimary
                    )
                ) {
                    Text("Open Android Settings")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPermissionSettingsDialog = false }) { Text("Cancel") }
            }
        )
    }
}
