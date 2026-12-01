package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.AttachmentInfo
import com.example.data.model.Citation
import com.example.ui.theme.JasperError
import com.example.ui.theme.JasperErrorContainer
import com.example.ui.theme.JasperOutline
import com.example.ui.theme.JasperPrimary
import com.example.ui.theme.JasperPrimaryContainer
import com.example.ui.theme.JasperSurfaceVariant
import com.example.ui.theme.JasperWarning
import com.example.ui.theme.JasperWarningContainer

@Composable
fun JasperTypingDots(
    animationsEnabled: Boolean,
    modifier: Modifier = Modifier
) {
    if (!animationsEnabled) {
        Text("...", style = MaterialTheme.typography.titleMedium, color = JasperPrimary, modifier = modifier)
        return
    }
    val transition = rememberInfiniteTransition(label = "typing")
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        listOf(0, 160, 320).forEach { delayMs ->
            val alpha by transition.animateFloat(
                initialValue = 0.25f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 600, delayMillis = delayMs),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "dot_$delayMs"
            )
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .alpha(alpha)
                    .background(JasperPrimary, CircleShape)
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
                .background(JasperSurfaceVariant, RoundedCornerShape(6.dp))
        )
        Box(
            Modifier
                .fillMaxWidth(0.95f)
                .height(14.dp)
                .background(JasperSurfaceVariant, RoundedCornerShape(6.dp))
        )
        Box(
            Modifier
                .fillMaxWidth(0.6f)
                .height(14.dp)
                .background(JasperSurfaceVariant, RoundedCornerShape(6.dp))
        )
    }
}

@Composable
fun OfflineStatusBanner(visible: Boolean) {
    AnimatedVisibility(visible = visible) {
        Surface(
            color = JasperWarningContainer,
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
                    text = "Offline mode — local models, cached knowledge, and on-device tools remain available.",
                    style = MaterialTheme.typography.bodySmall,
                    color = JasperWarning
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
            color = JasperErrorContainer,
            shape = RoundedCornerShape(12.dp),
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
                        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Retry")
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
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = JasperSurfaceVariant,
                border = BorderStroke(1.dp, JasperOutline),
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
                        color = JasperPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (citation.url.isNotBlank()) {
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                            contentDescription = "Open source link",
                            tint = JasperPrimary,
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
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = JasperPrimaryContainer.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, JasperOutline)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (attachment.isImage) Icons.Outlined.Image else Icons.Outlined.Description,
                contentDescription = null,
                tint = JasperPrimary,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = attachment.name,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (onRemove != null) {
                Spacer(Modifier.width(4.dp))
                IconButton(
                    onClick = onRemove,
                    modifier = Modifier
                        .size(24.dp)
                        .testTag("remove_attachment_${attachment.id}")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Remove attachment",
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}
