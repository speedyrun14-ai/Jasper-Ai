package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.DeviceCapabilityChecker
import com.example.core.DeviceCapabilityReport
import com.example.data.local.DownloadedModelEntity
import com.example.intelligence.CatalogModelSpec
import com.example.intelligence.ModelDownloadProgress
import com.example.ui.components.OfflineStatusBanner
import com.example.ui.theme.JasperAccent
import com.example.ui.theme.JasperBackground
import com.example.ui.theme.JasperError
import com.example.ui.theme.JasperOnPrimary
import com.example.ui.theme.JasperOutline
import com.example.ui.theme.JasperPrimary
import com.example.ui.theme.JasperPrimaryContainer
import com.example.ui.theme.JasperSecondary
import com.example.ui.theme.JasperSecondaryContainer
import com.example.ui.theme.JasperSuccess
import com.example.ui.theme.JasperSuccessContainer
import com.example.ui.theme.JasperSurface
import com.example.ui.theme.JasperTextMuted
import com.example.ui.theme.JasperTextSecondary
import com.example.ui.theme.JasperWarning
import com.example.ui.theme.JasperWarningContainer

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelsScreen(
    capabilities: DeviceCapabilityReport,
    downloadedModels: List<DownloadedModelEntity>,
    catalogModels: List<CatalogModelSpec>,
    activeModelId: String,
    downloadProgress: ModelDownloadProgress?,
    discoveryStatus: String?,
    isOnline: Boolean,
    onRefreshCapabilities: () -> Unit,
    onRefreshDiscovery: () -> Unit,
    onDownloadModel: (CatalogModelSpec) -> Unit,
    onCancelDownload: () -> Unit,
    onImportLocalModel: (Uri) -> Unit,
    onActivateModel: (String) -> Unit,
    onDeleteModel: (DownloadedModelEntity) -> Unit
) {
    var deleteCandidate by remember { mutableStateOf<DownloadedModelEntity?>(null) }

    val modelPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportLocalModel(uri)
        }
    }

    val activeDownloaded = downloadedModels.firstOrNull { it.modelId == activeModelId }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(JasperBackground)
    ) {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(containerColor = JasperSurface),
            title = {
                Column {
                    Text("Local Models", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "On-device MediaPipe LLM & hardware compatibility",
                        style = MaterialTheme.typography.labelSmall,
                        color = JasperTextSecondary
                    )
                }
            },
            actions = {
                IconButton(onClick = onRefreshCapabilities) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "Refresh device capabilities")
                }
            }
        )
        OfflineStatusBanner(visible = !isOnline)

        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Active Intelligence Mode Card
                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = JasperSurface,
                        border = BorderStroke(1.dp, JasperOutline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text("Active Intelligence Engine", style = MaterialTheme.typography.labelMedium, color = JasperTextSecondary)
                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = activeDownloaded?.displayName ?: "Intelligent Fallback Engine",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Text(
                                        text = if (activeDownloaded != null) {
                                            "Real on-device MediaPipe GenAI inference (${activeDownloaded.quantization}). Zero API keys."
                                        } else {
                                            "Deterministic NLP, math, tools, document extraction, and public knowledge synthesis."
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = JasperTextSecondary
                                    )
                                }
                                if (activeDownloaded != null) {
                                    OutlinedButton(onClick = { onActivateModel("") }) {
                                        Text("Use Fallback")
                                    }
                                }
                            }
                        }
                    }
                }

                // Hardware Capability Card
                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = if (capabilities.supportsMediaPipeLocalLlm) JasperSuccessContainer.copy(alpha = 0.45f) else JasperWarningContainer.copy(alpha = 0.65f),
                        border = BorderStroke(1.dp, JasperOutline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = if (capabilities.supportsMediaPipeLocalLlm) Icons.Outlined.CheckCircle else Icons.Outlined.WarningAmber,
                                    contentDescription = null,
                                    tint = if (capabilities.supportsMediaPipeLocalLlm) JasperSuccess else JasperWarning
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = if (capabilities.supportsMediaPipeLocalLlm) {
                                        "Device Compatible with On-Device Models"
                                    } else {
                                        "Hardware Compatibility Notice"
                                    },
                                    style = MaterialTheme.typography.titleSmall
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = capabilities.limitationSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                HardwareMetricChip("RAM", "${capabilities.availableRamMb}/${capabilities.totalRamMb} MB")
                                HardwareMetricChip("Storage", "${capabilities.freeStorageMb} MB free")
                                HardwareMetricChip("ABI", capabilities.supportedAbis.firstOrNull() ?: "unknown")
                            }
                        }
                    }
                }

                // Active Download Card
                if (downloadProgress != null) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = JasperPrimaryContainer.copy(alpha = 0.45f),
                            border = BorderStroke(1.dp, JasperPrimary.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Downloading Model...", style = MaterialTheme.typography.titleSmall)
                                    TextButton(onClick = onCancelDownload) {
                                        Text("Cancel", color = JasperError)
                                    }
                                }
                                LinearProgressIndicator(
                                    progress = { downloadProgress.fraction },
                                    color = JasperPrimary,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = downloadProgress.statusText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = JasperTextSecondary
                                )
                            }
                        }
                    }
                }

                // Discovery & SAF Local Import Bar
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = onRefreshDiscovery,
                                enabled = isOnline,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("refresh_hf_discovery_button")
                            ) {
                                Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Discover HF")
                            }
                            OutlinedButton(
                                onClick = { modelPickerLauncher.launch(arrayOf("*/*")) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("import_local_model_button")
                            ) {
                                Icon(Icons.Outlined.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Import .task")
                            }
                        }
                        if (!discoveryStatus.isNullOrBlank()) {
                            Text(
                                text = discoveryStatus,
                                style = MaterialTheme.typography.labelSmall,
                                color = JasperTextSecondary
                            )
                        }
                    }
                }

                // Installed Models
                item {
                    Text(
                        "Installed Models (${downloadedModels.size})",
                        style = MaterialTheme.typography.titleSmall
                    )
                }

                if (downloadedModels.isEmpty()) {
                    item {
                        Text(
                            "No local model files downloaded yet. You can download a MediaPipe .task model below or import a .task/.bin bundle from device storage.",
                            style = MaterialTheme.typography.bodySmall,
                            color = JasperTextMuted
                        )
                    }
                } else {
                    items(downloadedModels, key = { it.modelId }) { model ->
                        val isActive = model.modelId == activeModelId
                        val sizeMb = (model.actualSizeBytes / (1024L * 1024L)).coerceAtLeast(1L)
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = JasperSurface,
                            border = BorderStroke(
                                width = if (isActive) 1.5.dp else 1.dp,
                                color = if (isActive) JasperPrimary else JasperOutline
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Outlined.Memory, contentDescription = null, tint = JasperAccent, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(model.displayName, style = MaterialTheme.typography.titleSmall)
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = "${sizeMb} MB • ${model.parameterLabel} • ${model.quantization}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = JasperTextSecondary
                                        )
                                    }
                                    if (model.verified) {
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = JasperSecondaryContainer
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(Icons.Outlined.Verified, contentDescription = null, tint = JasperSecondary, modifier = Modifier.size(14.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Verified", style = MaterialTheme.typography.labelSmall, color = JasperSecondary)
                                            }
                                        }
                                    }
                                }
                                if (model.sha256Hex.isNotBlank()) {
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = "SHA-256: ${model.sha256Hex.take(24)}...",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = JasperTextMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(Modifier.height(12.dp))
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (isActive) {
                                        OutlinedButton(onClick = { onActivateModel("") }) {
                                            Text("Unload Model")
                                        }
                                    } else {
                                        Button(
                                            onClick = { onActivateModel(model.modelId) },
                                            enabled = capabilities.supportsMediaPipeLocalLlm,
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = JasperPrimary,
                                                contentColor = JasperOnPrimary
                                            )
                                        ) {
                                            Text("Activate")
                                        }
                                    }
                                    IconButton(onClick = { deleteCandidate = model }) {
                                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete model", tint = JasperError)
                                    }
                                }
                            }
                        }
                    }
                }

                // Catalog Models
                item {
                    Spacer(Modifier.height(4.dp))
                    Text("Available Open-Source Models", style = MaterialTheme.typography.titleSmall)
                }

                items(catalogModels, key = { it.modelId }) { spec ->
                    val alreadyDownloaded = downloadedModels.any { it.modelId == spec.modelId }
                    val fit = remember(capabilities, spec) {
                        DeviceCapabilityChecker.checkModelFit(capabilities, spec.sizeMb, spec.minRamMb)
                    }
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = JasperSurface,
                        border = BorderStroke(1.dp, JasperOutline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(spec.displayName, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = "${spec.sizeMb} MB • Min ${spec.minRamMb} MB RAM • ${spec.parameterLabel} ${spec.quantization}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = JasperTextSecondary
                                    )
                                }
                                if (spec.isLiveDiscovered) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = JasperPrimaryContainer
                                    ) {
                                        Text(
                                            "HF Live",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = JasperAccent,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = spec.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = JasperTextSecondary
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = fit.reason,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (fit.compatible) JasperSuccess else JasperWarning
                            )
                            Spacer(Modifier.height(12.dp))
                            Button(
                                onClick = { onDownloadModel(spec) },
                                enabled = !alreadyDownloaded && downloadProgress == null && fit.canDownload && isOnline,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = JasperPrimary,
                                    contentColor = JasperOnPrimary
                                ),
                                modifier = Modifier.testTag("download_model_${spec.modelId}")
                            ) {
                                Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (alreadyDownloaded) "Downloaded" else "Download & Verify")
                            }
                        }
                    }
                }
            }
        }
    }

    deleteCandidate?.let { model ->
        AlertDialog(
            onDismissRequest = { deleteCandidate = null },
            title = { Text("Remove Model") },
            text = { Text("Delete '${model.displayName}' from local storage? You can re-download it later.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteModel(model)
                        deleteCandidate = null
                    }
                ) {
                    Text("Remove", color = JasperError)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteCandidate = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun HardwareMetricChip(label: String, value: String) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = JasperSurface.copy(alpha = 0.85f),
        border = BorderStroke(1.dp, JasperOutline)
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = JasperTextMuted)
            Text(value, style = MaterialTheme.typography.labelMedium)
        }
    }
}
