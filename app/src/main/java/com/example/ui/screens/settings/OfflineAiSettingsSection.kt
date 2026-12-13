package com.example.ui.screens.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.DeviceCapabilityChecker
import com.example.core.DeviceCapabilityReport
import com.example.data.local.DeviceQwenDownloadPrefs
import com.example.data.local.DownloadedModelEntity
import com.example.intelligence.AiDiagnosticSnapshot
import com.example.intelligence.CatalogModelSpec
import com.example.intelligence.LocalModelManager
import com.example.intelligence.ModelDownloadProgress
import com.example.intelligence.ModelDownloadState
import com.example.ui.theme.JasperAccent
import com.example.ui.theme.JasperCrimson
import com.example.ui.theme.JasperCrimsonContainer
import com.example.ui.theme.JasperError
import com.example.ui.theme.JasperErrorContainer
import com.example.ui.theme.JasperGlassChip
import com.example.ui.theme.JasperOnCrimson
import com.example.ui.theme.JasperOutline
import com.example.ui.theme.JasperPrimary
import com.example.ui.theme.JasperSuccess
import com.example.ui.theme.JasperSuccessContainer
import com.example.ui.theme.JasperSurfaceContainerHighest
import com.example.ui.theme.JasperTextPrimary
import com.example.ui.theme.JasperTextSecondary
import com.example.ui.theme.JasperWarning
import com.example.ui.theme.JasperWarningContainer
import java.util.Locale

@Composable
fun OfflineAiSettingsSection(
    deviceCapabilities: DeviceCapabilityReport?,
    sharedQwen3Model: DownloadedModelEntity?,
    deviceQwenPrefs: DeviceQwenDownloadPrefs,
    downloadProgress: ModelDownloadProgress?,
    onPauseDownload: () -> Unit,
    onResumeOrRetryDownload: () -> Unit,
    onVerifyModel: () -> Unit,
    catalogModels: List<CatalogModelSpec> = LocalModelManager.defaultCuratedCatalog(),
    installedModels: List<DownloadedModelEntity> = listOfNotNull(sharedQwen3Model),
    onCancelDownload: () -> Unit = {},
    onDeleteModel: (DownloadedModelEntity) -> Unit = {},
    onToggleWifiOnly: (Boolean) -> Unit = {},
    onUseMobileData: () -> Unit = {},
    onDownloadCatalogModel: (CatalogModelSpec) -> Unit = { _ -> onResumeOrRetryDownload() },
    onActivateModel: (String) -> Unit = {},
    isOnline: Boolean = true,
    aiDiagnostics: AiDiagnosticSnapshot = AiDiagnosticSnapshot(),
    loadedOfflineModelId: String? = null
) {
    val activeModelId = downloadProgress?.modelId?.ifBlank { deviceQwenPrefs.selectedModelId }
        ?: sharedQwen3Model?.modelId
        ?: deviceQwenPrefs.selectedModelId
    val recommendedSpec = deviceCapabilities?.let { caps ->
        DeviceCapabilityChecker.selectBestCompatibleSpec(
            report = caps,
            specs = catalogModels,
            sizeMbOf = { it.sizeMb },
            minRamMbOf = { it.minRamMb },
            tierOrderOf = { it.tier.ordinal },
            displayNameOf = { it.displayName }
        )
    }
    val selectedSpec = catalogModels.firstOrNull { it.modelId == activeModelId }
        ?: recommendedSpec
        ?: catalogModels.firstOrNull()

    val activeInstalled = installedModels.firstOrNull { it.modelId == activeModelId } ?: sharedQwen3Model
    val activeTitle = activeInstalled?.displayName
        ?: selectedSpec?.displayName
        ?: stringResource(R.string.qwen3_model_display_name)
    val specSizeMb = selectedSpec?.sizeMb ?: (LocalModelManager.QWEN3_SIZE_BYTES / (1024L * 1024L))

    val effectiveState = when {
        downloadProgress != null -> downloadProgress.state
        activeInstalled != null -> ModelDownloadState.READY
        else -> ModelDownloadState.fromWire(deviceQwenPrefs.status)
    }

    val totalBytes = (downloadProgress?.totalBytes
        ?: activeInstalled?.expectedSizeBytes
        ?: deviceQwenPrefs.totalBytes)
        .takeIf { it > 0L }
        ?: selectedSpec?.expectedSizeBytes
        ?: LocalModelManager.QWEN3_SIZE_BYTES
    val downloadedBytes = when (effectiveState) {
        ModelDownloadState.READY -> activeInstalled?.actualSizeBytes ?: totalBytes
        else -> maxOf(downloadProgress?.bytesDownloaded ?: 0L, deviceQwenPrefs.downloadedBytes)
    }
    val fraction = (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
    val percent = (fraction * 100f).toInt().coerceIn(0, 100)
    val downloadedMb = downloadedBytes / (1024L * 1024L)
    val totalMb = totalBytes / (1024L * 1024L)
    val remainingMb = ((totalBytes - downloadedBytes).coerceAtLeast(0L)) / (1024L * 1024L)
    val speedMbPerSec = downloadProgress?.speedMbPerSec ?: 0f

    val activeFit = deviceCapabilities?.let { caps ->
        DeviceCapabilityChecker.assessModelCompatibility(
            report = caps,
            modelSizeMb = specSizeMb,
            minRamMb = selectedSpec?.minRamMb ?: 1800L,
            modelDisplayName = activeTitle
        )
    }

    Column(
        modifier = Modifier.testTag("offline_ai_settings_section"),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        LiquidGlassSectionLabel("Assistant Status")
        LiquidGlassGroupCard(
            accentTint = if (isOnline) JasperSuccess else JasperWarning,
            modifier = Modifier.testTag("online_ai_status_card")
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Online Assistant",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = JasperTextPrimary
                    )
                    Text(
                        text = if (isOnline) {
                            "Connected and ready for everyday questions, documents, and images"
                        } else {
                            "No connection — offline assistant stands ready"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = JasperTextSecondary
                    )
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (isOnline) JasperSuccessContainer else JasperWarningContainer
                ) {
                    Text(
                        text = if (isOnline) "Connected" else "Offline",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isOnline) JasperSuccess else JasperWarning,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            if (deviceCapabilities != null) {
                LiquidGlassSubCard {
                    Text(
                        text = "Device Storage",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = JasperTextPrimary
                    )
                    Text(
                        text = if (deviceCapabilities.isArm64) {
                            "${deviceCapabilities.freeStorageMb} MB free storage available for offline downloads"
                        } else {
                            "Offline assistant downloads are not supported on this device"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = JasperTextSecondary
                    )
                }
            }
        }

        LiquidGlassSectionLabel("On-Device Offline AI")
        LiquidGlassGroupCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Memory,
                        contentDescription = null,
                        tint = JasperCrimson,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            text = activeTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = JasperTextPrimary
                        )
                        Text(
                            text = "Automatic offline fallback (~$totalMb MB)",
                            style = MaterialTheme.typography.bodySmall,
                            color = JasperTextSecondary
                        )
                    }
                }

                val (badgeBg, badgeFg, badgeLabel) = when (effectiveState) {
                    ModelDownloadState.READY -> Triple(JasperSuccessContainer, JasperSuccess, "Ready")
                    ModelDownloadState.DOWNLOADING -> Triple(JasperCrimsonContainer, JasperCrimson, "$percent%")
                    ModelDownloadState.WAITING_FOR_WIFI -> Triple(JasperWarningContainer, JasperWarning, "Wi-Fi")
                    ModelDownloadState.VERIFYING, ModelDownloadState.VALIDATING ->
                        Triple(JasperGlassChip, JasperPrimary, "Checking")
                    ModelDownloadState.PAUSED -> Triple(JasperWarningContainer, JasperWarning, "Paused")
                    ModelDownloadState.ERROR -> Triple(JasperErrorContainer, JasperError, "Failed")
                    ModelDownloadState.INCOMPATIBLE -> Triple(JasperWarningContainer, JasperWarning, "Online")
                    ModelDownloadState.IDLE -> Triple(JasperGlassChip, JasperTextSecondary, "Not Ready")
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = badgeBg
                ) {
                    Text(
                        text = badgeLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = badgeFg,
                        modifier = Modifier
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                            .testTag("qwen3_status_badge")
                    )
                }
            }

            if (effectiveState == ModelDownloadState.DOWNLOADING ||
                effectiveState == ModelDownloadState.WAITING_FOR_WIFI ||
                effectiveState == ModelDownloadState.PAUSED ||
                effectiveState == ModelDownloadState.VERIFYING ||
                effectiveState == ModelDownloadState.VALIDATING ||
                (effectiveState == ModelDownloadState.ERROR && downloadedBytes > 0L)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .testTag("qwen3_settings_progress_bar"),
                        color = when (effectiveState) {
                            ModelDownloadState.ERROR -> JasperError
                            ModelDownloadState.WAITING_FOR_WIFI, ModelDownloadState.PAUSED -> JasperWarning
                            else -> JasperCrimson
                        },
                        trackColor = JasperSurfaceContainerHighest
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "$downloadedMb / $totalMb MB ($remainingMb MB left)",
                            style = MaterialTheme.typography.labelSmall,
                            color = JasperTextSecondary
                        )
                        Text(
                            text = when {
                                effectiveState == ModelDownloadState.DOWNLOADING && speedMbPerSec >= 0.05f ->
                                    String.format(Locale.US, "%.1f MB/s", speedMbPerSec)
                                effectiveState == ModelDownloadState.WAITING_FOR_WIFI -> "Waiting for Wi-Fi"
                                effectiveState == ModelDownloadState.PAUSED -> "Paused ($percent%)"
                                effectiveState == ModelDownloadState.VERIFYING -> "Verifying files"
                                effectiveState == ModelDownloadState.VALIDATING -> "Preparing offline AI"
                                else -> "$percent%"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = JasperAccent
                        )
                    }
                }
            }

            if (effectiveState == ModelDownloadState.READY && activeInstalled != null) {
                LiquidGlassSubCard(accentTint = JasperSuccess) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Outlined.CheckCircle,
                            contentDescription = null,
                            tint = JasperSuccess,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "Installed & Ready Offline",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = JasperTextPrimary
                            )
                            val sizeMb = activeInstalled.actualSizeBytes / (1024L * 1024L)
                            Text(
                                text = "$sizeMb MB • Saved on this device",
                                style = MaterialTheme.typography.labelSmall,
                                color = JasperTextSecondary
                            )
                        }
                    }
                }
            }

            val errText = downloadProgress?.errorMessage?.takeIf { it.isNotBlank() }
                ?: deviceQwenPrefs.lastError.takeIf { it.isNotBlank() }
            if (errText != null && effectiveState != ModelDownloadState.READY) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = when (effectiveState) {
                        ModelDownloadState.INCOMPATIBLE, ModelDownloadState.WAITING_FOR_WIFI -> JasperWarningContainer
                        else -> JasperErrorContainer
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = errText,
                        style = MaterialTheme.typography.bodySmall,
                        color = when (effectiveState) {
                            ModelDownloadState.INCOMPATIBLE, ModelDownloadState.WAITING_FOR_WIFI -> JasperWarning
                            else -> JasperError
                        },
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Wifi,
                        contentDescription = null,
                        tint = JasperAccent,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "Download on Wi-Fi only",
                            style = MaterialTheme.typography.bodyMedium,
                            color = JasperTextPrimary
                        )
                        Text(
                            text = "Save mobile data by waiting for a Wi-Fi connection",
                            style = MaterialTheme.typography.labelSmall,
                            color = JasperTextSecondary
                        )
                    }
                }
                LiquidGlassToggleSwitch(
                    checked = deviceQwenPrefs.wifiOnlyDownload,
                    onCheckedChange = onToggleWifiOnly,
                    testTag = "offline_wifi_only_switch"
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when (effectiveState) {
                    ModelDownloadState.WAITING_FOR_WIFI -> {
                        Button(
                            onClick = onUseMobileData,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = JasperCrimson,
                                contentColor = JasperOnCrimson
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("offline_use_mobile_data_button")
                        ) {
                            Icon(Icons.Outlined.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Download on Mobile Data")
                        }
                        OutlinedButton(
                            onClick = onCancelDownload,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, JasperOutline),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("qwen3_cancel_button")
                        ) {
                            Icon(Icons.Outlined.Close, contentDescription = null, tint = JasperTextPrimary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Cancel", color = JasperTextPrimary)
                        }
                    }

                    ModelDownloadState.DOWNLOADING,
                    ModelDownloadState.VERIFYING,
                    ModelDownloadState.VALIDATING -> {
                        OutlinedButton(
                            onClick = onPauseDownload,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, JasperOutline),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("qwen3_pause_button")
                        ) {
                            Icon(Icons.Outlined.Pause, contentDescription = null, tint = JasperTextPrimary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.qwen3_action_pause), color = JasperTextPrimary)
                        }
                        OutlinedButton(
                            onClick = onCancelDownload,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, JasperOutline),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("qwen3_cancel_button")
                        ) {
                            Icon(Icons.Outlined.Close, contentDescription = null, tint = JasperTextPrimary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Cancel", color = JasperTextPrimary)
                        }
                    }

                    ModelDownloadState.PAUSED,
                    ModelDownloadState.ERROR,
                    ModelDownloadState.IDLE -> {
                        val compatible = activeFit?.compatible ?: true
                        Button(
                            onClick = {
                                if (effectiveState == ModelDownloadState.IDLE && selectedSpec != null) {
                                    onDownloadCatalogModel(selectedSpec)
                                } else {
                                    onResumeOrRetryDownload()
                                }
                            },
                            enabled = compatible,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = JasperCrimson,
                                contentColor = JasperOnCrimson
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("qwen3_resume_retry_button")
                        ) {
                            Icon(
                                imageVector = when (effectiveState) {
                                    ModelDownloadState.ERROR -> Icons.Outlined.Refresh
                                    ModelDownloadState.PAUSED -> Icons.Outlined.PlayArrow
                                    else -> Icons.Outlined.CloudDownload
                                },
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                when (effectiveState) {
                                    ModelDownloadState.ERROR -> stringResource(R.string.qwen3_action_retry)
                                    ModelDownloadState.PAUSED -> stringResource(R.string.qwen3_action_resume)
                                    else -> "Download Offline AI"
                                }
                            )
                        }
                        if (effectiveState == ModelDownloadState.PAUSED || effectiveState == ModelDownloadState.ERROR) {
                            OutlinedButton(
                                onClick = onCancelDownload,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, JasperOutline),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("qwen3_cancel_button")
                            ) {
                                Icon(Icons.Outlined.Close, contentDescription = null, tint = JasperTextPrimary, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Cancel", color = JasperTextPrimary)
                            }
                        }
                    }

                    ModelDownloadState.READY -> {
                        OutlinedButton(
                            onClick = onVerifyModel,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, JasperOutline),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("qwen3_verify_button")
                        ) {
                            Icon(Icons.Outlined.VerifiedUser, contentDescription = null, tint = JasperTextPrimary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.qwen3_action_verify), color = JasperTextPrimary)
                        }
                        if (activeInstalled != null) {
                            OutlinedButton(
                                onClick = { onDeleteModel(activeInstalled) },
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, JasperOutline),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("offline_delete_button")
                            ) {
                                Icon(
                                    Icons.Outlined.DeleteOutline,
                                    contentDescription = "Remove offline data",
                                    tint = JasperError,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("Remove", color = JasperError)
                            }
                        }
                    }

                    ModelDownloadState.INCOMPATIBLE -> Unit
                }
            }
        }

        LiquidGlassGroupCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Outlined.AutoAwesome,
                    contentDescription = null,
                    tint = JasperPrimary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                SettingsSectionHeader(
                    title = "Works Automatically",
                    subtitle = "No manual toggles or setup required"
                )
            }

            LiquidGlassSubCard {
                OfflineHowItWorksRow(
                    "Online Assistant",
                    "When connected to the internet, Jasper uses fast online answers for chat, web lookups, images, and documents."
                )
                LiquidGlassInsetDivider()
                OfflineHowItWorksRow(
                    "Seamless Offline Fallback",
                    "When internet is unavailable, Jasper automatically switches to your downloaded on-device assistant so conversations keep flowing."
                )
                LiquidGlassInsetDivider()
                OfflineHowItWorksRow(
                    "Automatic Device Matching",
                    "Jasper selects the right offline package for your phone's memory and storage in the background."
                )
            }
        }

        if (catalogModels.isNotEmpty()) {
            LiquidGlassSectionLabel("Offline Model Catalog")
            LiquidGlassGroupCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Outlined.CloudDownload,
                        contentDescription = null,
                        tint = JasperCrimson,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    SettingsSectionHeader(
                        title = "Available Offline Models",
                        subtitle = "Optional on-device assistants you can download or switch anytime"
                    )
                }

                catalogModels.forEachIndexed { index, spec ->
                    if (index > 0) {
                        LiquidGlassInsetDivider()
                    }
                    val installedEntity = installedModels.firstOrNull { it.modelId == spec.modelId }
                    val isActiveSelected = activeModelId == spec.modelId
                    val isRecommended = recommendedSpec?.modelId == spec.modelId
                    val isThisDownloading = downloadProgress?.isDownloading == true &&
                        downloadProgress.modelId == spec.modelId
                    val fit = deviceCapabilities?.let { caps ->
                        DeviceCapabilityChecker.assessModelCompatibility(
                            report = caps,
                            modelSizeMb = spec.sizeMb,
                            minRamMb = spec.minRamMb,
                            modelDisplayName = spec.displayName
                        )
                    }
                    val canDownload = fit?.compatible ?: true

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .testTag("catalog_model_row_${spec.modelId}"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = spec.displayName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = JasperTextPrimary
                                )
                                if (isRecommended) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = JasperCrimsonContainer
                                    ) {
                                        Text(
                                            text = "Recommended",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = JasperCrimson,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                            Text(
                                text = "${spec.sizeMb} MB",
                                style = MaterialTheme.typography.labelSmall,
                                color = JasperTextSecondary
                            )
                            val friendlyReason = when {
                                deviceCapabilities?.isArm64 == false ->
                                    "Offline downloads are not supported on this device."
                                fit?.reason?.contains("Insufficient storage", ignoreCase = true) == true ->
                                    "Free up storage space to download (~${spec.sizeMb} MB needed)."
                                fit?.reason?.contains("RAM", ignoreCase = true) == true ||
                                    fit?.reason?.contains("memory", ignoreCase = true) == true ->
                                    "Requires more device memory for smooth performance."
                                else -> fit?.reason ?: spec.description
                            }
                            Text(
                                text = if (canDownload || installedEntity != null) spec.description else friendlyReason,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (canDownload || installedEntity != null) JasperTextSecondary else JasperWarning
                            )
                        }

                        when {
                            isThisDownloading -> {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = JasperCrimsonContainer
                                ) {
                                    Text(
                                        text = "${downloadProgress.percent}%",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = JasperCrimson,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                            installedEntity != null && isActiveSelected -> {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = JasperSuccessContainer
                                ) {
                                    Text(
                                        text = "Active",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = JasperSuccess,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                            installedEntity != null -> {
                                OutlinedButton(
                                    onClick = { onActivateModel(spec.modelId) },
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, JasperOutline),
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 44.dp)
                                        .testTag("catalog_activate_${spec.modelId}")
                                ) {
                                    Text("Use", color = JasperTextPrimary)
                                }
                            }
                            else -> {
                                OutlinedButton(
                                    onClick = { onDownloadCatalogModel(spec) },
                                    enabled = canDownload && downloadProgress?.isDownloading != true,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, JasperOutline),
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 44.dp)
                                        .testTag("catalog_download_${spec.modelId}")
                                ) {
                                    Text(if (canDownload) "Download" else "Too Large", color = if (canDownload) JasperTextPrimary else JasperTextSecondary)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OfflineHowItWorksRow(title: String, description: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = JasperTextPrimary
        )
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = JasperTextSecondary
        )
    }
}


