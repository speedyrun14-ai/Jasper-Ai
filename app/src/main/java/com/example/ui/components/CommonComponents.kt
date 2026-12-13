package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.DeviceQwenDownloadPrefs
import com.example.data.model.AttachmentInfo
import com.example.data.model.Citation
import com.example.intelligence.LocalModelManager
import com.example.intelligence.ModelDownloadProgress
import com.example.intelligence.ModelDownloadState
import com.example.ui.theme.JasperBackground
import com.example.ui.theme.JasperError
import com.example.ui.theme.JasperErrorContainer
import com.example.ui.theme.JasperGlassElevated
import com.example.ui.theme.JasperPrimary
import com.example.ui.theme.JasperSurfaceContainerHighest
import com.example.ui.theme.JasperTextPrimary
import com.example.ui.theme.JasperTextSecondary
import com.example.ui.theme.JasperWarning
import com.example.ui.theme.JasperWarningContainer
import java.util.Locale

/**
 * Pure monochrome white Jasper mascot orb with two vertical #131315 pill eyes,
 * faithfully matching the supplied Home / Chat / Settings / Login HTML designs.
 */
@Composable
fun JasperOrbAvatar(
    size: Dp = 80.dp,
    animationsEnabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val floatOffsetDp = if (animationsEnabled && size >= 44.dp) {
        val transition = rememberInfiniteTransition(label = "jasper_orb_float")
        val y by transition.animateFloat(
            initialValue = -1.5f,
            targetValue = 1.5f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2600, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "orb_float_y"
        )
        y
    } else 0f

    val blinkScaleY = if (animationsEnabled) {
        val transition = rememberInfiniteTransition(label = "jasper_orb_blink")
        val b by transition.animateFloat(
            initialValue = 1f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = keyframes {
                    durationMillis = 4400
                    1f at 0
                    1f at 3850
                    0.12f at 3960
                    1f at 4100
                    1f at 4400
                },
                repeatMode = RepeatMode.Restart
            ),
            label = "orb_blink_y"
        )
        b
    } else 1f

    Canvas(
        modifier = modifier
            .size(size)
            .shadow(
                elevation = if (size >= 60.dp) 10.dp else 4.dp,
                shape = CircleShape,
                ambientColor = Color.Black.copy(alpha = 0.45f),
                spotColor = Color.Black.copy(alpha = 0.45f)
            )
            .testTag("jasper_orb_avatar")
    ) {
        val w = this.size.width
        val h = this.size.height
        val radius = minOf(w, h) * 0.50f
        val floatPx = floatOffsetDp.dp.toPx() * (size.value / 80f)
        val center = Offset(w / 2f, (h / 2f) + floatPx)

        // Pure crisp white orb (#FFFFFF) matching HTML mascot circle
        drawCircle(
            color = JasperPrimary,
            radius = radius,
            center = center
        )

        // Two crisp #131315 vertical pill eyes (w-2 h-4 on w-20 h-20 = 10% width, 20% height)
        val eyeWidth = radius * 0.20f
        val eyeHeight = (radius * 0.40f * blinkScaleY).coerceAtLeast(radius * 0.08f)
        val eyeGapFromCenter = radius * 0.225f
        val eyeCorner = CornerRadius(eyeWidth / 2f, eyeWidth / 2f)

        drawRoundRect(
            color = JasperBackground,
            topLeft = Offset(center.x - eyeGapFromCenter - (eyeWidth / 2f), center.y - (eyeHeight / 2f)),
            size = Size(eyeWidth, eyeHeight),
            cornerRadius = eyeCorner
        )
        drawRoundRect(
            color = JasperBackground,
            topLeft = Offset(center.x + eyeGapFromCenter - (eyeWidth / 2f), center.y - (eyeHeight / 2f)),
            size = Size(eyeWidth, eyeHeight),
            cornerRadius = eyeCorner
        )
    }
}

@Composable
fun JasperTypingDots(
    animationsEnabled: Boolean,
    modifier: Modifier = Modifier
) {
    if (!animationsEnabled) {
        Text("...", style = MaterialTheme.typography.titleMedium, color = JasperTextPrimary, modifier = modifier)
        return
    }
    val transition = rememberInfiniteTransition(label = "typing")
    val dotColor = JasperPrimary
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        listOf(0, 150, 300).forEach { delayMs ->
            val alpha by transition.animateFloat(
                initialValue = 0.35f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 560, delayMillis = delayMs),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "dot_alpha_$delayMs"
            )
            val dotScale by transition.animateFloat(
                initialValue = 0.78f,
                targetValue = 1.15f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 560, delayMillis = delayMs),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "dot_scale_$delayMs"
            )
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .scale(dotScale)
                    .alpha(alpha)
                    .background(dotColor, CircleShape)
            )
        }
    }
}

@Composable
fun JasperSkeletonCard(
    animationsEnabled: Boolean,
    modifier: Modifier = Modifier
) {
    val alpha = if (animationsEnabled) {
        val transition = rememberInfiniteTransition(label = "skeleton")
        val a by transition.animateFloat(
            initialValue = 0.4f,
            targetValue = 0.85f,
            animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse),
            label = "skel_alpha"
        )
        a
    } else 0.6f

    Column(
        modifier = modifier
            .fillMaxWidth()
            .alpha(alpha),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            Modifier
                .fillMaxWidth(0.82f)
                .height(14.dp)
                .background(JasperGlassElevated, RoundedCornerShape(6.dp))
        )
        Box(
            Modifier
                .fillMaxWidth(0.95f)
                .height(14.dp)
                .background(JasperGlassElevated, RoundedCornerShape(6.dp))
        )
        Box(
            Modifier
                .fillMaxWidth(0.6f)
                .height(14.dp)
                .background(JasperGlassElevated, RoundedCornerShape(6.dp))
        )
    }
}

@Composable
fun OfflineStatusBanner(visible: Boolean) {
    AnimatedVisibility(visible = visible) {
        Surface(
            color = JasperWarningContainer.copy(alpha = 0.92f),
            border = BorderStroke(0.8.dp, JasperWarning.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Outlined.CloudOff,
                    contentDescription = "Offline status",
                    tint = JasperWarning,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.offline_banner),
                    style = MaterialTheme.typography.bodySmall,
                    color = JasperWarning
                )
            }
        }
    }
}

@Composable
fun Qwen3DownloadBanner(
    deviceQwenPrefs: DeviceQwenDownloadPrefs,
    downloadProgress: ModelDownloadProgress?,
    onOpenOfflineSettings: () -> Unit,
    onPause: () -> Unit,
    onResumeOrRetry: () -> Unit,
    onDismiss: () -> Unit,
    modelDisplayName: String = "",
    onCancel: (() -> Unit)? = null,
    onUseMobileData: (() -> Unit)? = null
) {
    val state = downloadProgress?.state ?: ModelDownloadState.fromWire(deviceQwenPrefs.status)
    val visible = !deviceQwenPrefs.bannerDismissed && (
        state == ModelDownloadState.DOWNLOADING ||
            state == ModelDownloadState.WAITING_FOR_WIFI ||
            state == ModelDownloadState.VERIFYING ||
            state == ModelDownloadState.VALIDATING ||
            state == ModelDownloadState.PAUSED ||
            state == ModelDownloadState.ERROR
        )

    AnimatedVisibility(visible = visible) {
        val activeModelId = downloadProgress?.modelId?.ifBlank { deviceQwenPrefs.selectedModelId }
            ?: deviceQwenPrefs.selectedModelId
        val specTotal = LocalModelManager.defaultCuratedCatalog()
            .firstOrNull { it.modelId == activeModelId }?.expectedSizeBytes
            ?: LocalModelManager.QWEN3_SIZE_BYTES
        val totalBytes = (downloadProgress?.totalBytes ?: deviceQwenPrefs.totalBytes)
            .takeIf { it > 0L } ?: specTotal
        val downloadedBytes = maxOf(downloadProgress?.bytesDownloaded ?: 0L, deviceQwenPrefs.downloadedBytes)
        val fraction = (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
        val percent = (fraction * 100f).toInt().coerceIn(0, 100)
        val downloadedMb = downloadedBytes / (1024L * 1024L)
        val totalMb = totalBytes / (1024L * 1024L)
        val speedMbPerSec = downloadProgress?.speedMbPerSec ?: 0f

        val headline = when (state) {
            ModelDownloadState.WAITING_FOR_WIFI -> "Waiting for Wi-Fi"
            ModelDownloadState.VERIFYING -> "Verifying offline files..."
            ModelDownloadState.VALIDATING -> "Finishing offline setup..."
            ModelDownloadState.PAUSED -> "Offline download paused"
            ModelDownloadState.ERROR -> "Offline download paused"
            else -> "Preparing offline assistant"
        }

        val detailLine = when (state) {
            ModelDownloadState.WAITING_FOR_WIFI ->
                if (downloadedBytes > 0L) "$percent% ($downloadedMb / $totalMb MB) • Connect to Wi-Fi or use data"
                else "~$totalMb MB • Connect to Wi-Fi or use mobile data"
            ModelDownloadState.ERROR -> deviceQwenPrefs.lastError.ifBlank { "Tap Retry to resume from $downloadedMb MB" }
            ModelDownloadState.VERIFYING, ModelDownloadState.VALIDATING -> "Almost ready • Online replies remain active"
            ModelDownloadState.PAUSED -> "$percent% ($downloadedMb / $totalMb MB) • Tap Resume anytime"
            else -> buildString {
                append("$percent% • $downloadedMb / $totalMb MB")
                if (speedMbPerSec >= 0.05f) {
                    append(String.format(Locale.US, " • %.1f MB/s", speedMbPerSec))
                }
            }
        }

        LiquidGlassSurface(
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .testTag("qwen3_download_banner")
        ) {
            Column(
                modifier = Modifier
                    .clickable(onClick = onOpenOfflineSettings)
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .testTag("qwen3_banner_card"),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = headline,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = if (state == ModelDownloadState.ERROR) JasperError else JasperTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = detailLine,
                            style = MaterialTheme.typography.bodySmall,
                            color = JasperTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    when (state) {
                        ModelDownloadState.WAITING_FOR_WIFI -> {
                            if (onUseMobileData != null) {
                                TextButton(
                                    onClick = onUseMobileData,
                                    modifier = Modifier.testTag("qwen3_banner_mobile_data_button")
                                ) {
                                    Text(
                                        text = "Use Data",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = JasperPrimary
                                    )
                                }
                            }
                        }
                        ModelDownloadState.DOWNLOADING -> {
                            IconButton(
                                onClick = onPause,
                                modifier = Modifier
                                    .size(36.dp)
                                    .testTag("qwen3_banner_pause_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Pause,
                                    contentDescription = stringResource(R.string.qwen3_action_pause),
                                    tint = JasperTextPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        ModelDownloadState.PAUSED, ModelDownloadState.ERROR -> {
                            IconButton(
                                onClick = onResumeOrRetry,
                                modifier = Modifier
                                    .size(36.dp)
                                    .testTag("qwen3_banner_resume_button")
                            ) {
                                Icon(
                                    imageVector = if (state == ModelDownloadState.ERROR) {
                                        Icons.Outlined.Refresh
                                    } else {
                                        Icons.Outlined.PlayArrow
                                    },
                                    contentDescription = if (state == ModelDownloadState.ERROR) {
                                        stringResource(R.string.qwen3_action_retry)
                                    } else {
                                        stringResource(R.string.qwen3_action_resume)
                                    },
                                    tint = JasperPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        else -> Unit
                    }
                    if (onCancel != null && (state == ModelDownloadState.DOWNLOADING || state == ModelDownloadState.WAITING_FOR_WIFI || state == ModelDownloadState.PAUSED || state == ModelDownloadState.ERROR)) {
                        TextButton(
                            onClick = onCancel,
                            modifier = Modifier.testTag("qwen3_banner_cancel_button")
                        ) {
                            Text(
                                text = "Cancel",
                                style = MaterialTheme.typography.labelSmall,
                                color = JasperTextSecondary
                            )
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(32.dp)
                            .testTag("qwen3_banner_dismiss_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Dismiss download banner",
                            tint = JasperTextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp),
                    color = when (state) {
                        ModelDownloadState.ERROR -> JasperError
                        ModelDownloadState.WAITING_FOR_WIFI -> JasperWarning
                        else -> JasperPrimary
                    },
                    trackColor = JasperSurfaceContainerHighest
                )
            }
        }
    }
}

@Composable
fun ErrorRetryBanner(
    message: String?,
    onDismiss: () -> Unit,
    onRetry: (() -> Unit)? = null
) {
    AnimatedVisibility(visible = !message.isNullOrBlank()) {
        Surface(
            color = JasperErrorContainer.copy(alpha = 0.92f),
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, JasperError.copy(alpha = 0.45f)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Outlined.ErrorOutline,
                    contentDescription = "Error",
                    tint = JasperError,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = message.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = JasperError,
                    modifier = Modifier.weight(1f)
                )
                if (onRetry != null) {
                    TextButton(onClick = onRetry) {
                        Icon(
                            Icons.Outlined.Refresh,
                            contentDescription = null,
                            tint = JasperTextPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Retry", color = JasperTextPrimary)
                    }
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Dismiss error",
                        tint = JasperError,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun CitationChipsRow(citations: List<Citation>) {
    if (citations.isEmpty()) return
    val uriHandler = LocalUriHandler.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        citations.forEachIndexed { idx, citation ->
            LiquidGlassSurface(
                shape = CircleShape,
                isPill = true,
                modifier = Modifier.clickable(enabled = citation.url.isNotBlank()) {
                    runCatching { uriHandler.openUri(citation.url) }
                }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "[${idx + 1}] ${citation.source}: ${citation.title}",
                        style = MaterialTheme.typography.labelSmall,
                        color = JasperTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (citation.url.isNotBlank()) {
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                            contentDescription = "Open source link",
                            tint = JasperTextSecondary,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun AttachmentChip(
    attachment: AttachmentInfo,
    onRemove: (() -> Unit)? = null
) {
    val badge = com.example.files.DocumentProcessor.formatExtensionBadge(
        name = attachment.name,
        mimeType = attachment.mimeType,
        isImage = attachment.isImage
    )
    val sizeLabel = com.example.files.DocumentProcessor.formatFileSize(attachment.sizeBytes)

    LiquidGlassSurface(
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (attachment.isImage) Icons.Outlined.Image else Icons.Outlined.Description,
                contentDescription = null,
                tint = JasperTextPrimary,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(6.dp))
            Column {
                Text(
                    text = attachment.name,
                    style = MaterialTheme.typography.labelMedium,
                    color = JasperTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val meta = if (sizeLabel.isNotBlank()) "$badge • $sizeLabel" else badge
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = JasperTextSecondary,
                    maxLines = 1
                )
            }
            if (onRemove != null) {
                Spacer(Modifier.width(6.dp))
                IconButton(
                    onClick = onRemove,
                    modifier = Modifier
                        .size(28.dp)
                        .testTag("remove_attachment_${attachment.id}")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Remove attachment",
                        tint = JasperTextSecondary,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}
