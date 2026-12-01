package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.local.LocalAgentRunEntity
import com.example.data.model.AgentStatus
import com.example.data.model.AgentStep
import com.example.ui.components.CitationChipsRow
import com.example.ui.components.MarkdownText
import com.example.ui.components.OfflineStatusBanner
import com.example.ui.theme.JasperAccent
import com.example.ui.theme.JasperBackground
import com.example.ui.theme.JasperError
import com.example.ui.theme.JasperOnPrimary
import com.example.ui.theme.JasperOutline
import com.example.ui.theme.JasperOutlineVariant
import com.example.ui.theme.JasperPrimary
import com.example.ui.theme.JasperSecondary
import com.example.ui.theme.JasperSecondaryContainer
import com.example.ui.theme.JasperSuccess
import com.example.ui.theme.JasperSurface
import com.example.ui.theme.JasperSurfaceVariant
import com.example.ui.theme.JasperTextMuted
import com.example.ui.theme.JasperTextSecondary
import com.example.ui.theme.JasperWarning
import com.example.viewmodel.ActiveAgentUiState
import com.example.viewmodel.PendingPermissionPrompt
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AgentWorkspaceScreen(
    activeRun: ActiveAgentUiState?,
    pastRuns: List<LocalAgentRunEntity>,
    pendingPermission: PendingPermissionPrompt?,
    isOnline: Boolean,
    onStartTask: (String, Boolean) -> Unit,
    onStopTask: () -> Unit,
    onRespondPermission: (Boolean) -> Unit
) {
    var goalInput by rememberSaveable { mutableStateOf("") }
    var saveToNote by rememberSaveable { mutableStateOf(false) }

    val templates = listOf(
        "Research renewable energy and prepare a structured report",
        "Compare Kotlin Coroutines and Java Threads using docs",
        "Calculate (1450 * 0.18) + 275 and summarize",
        "Analyze my uploaded documents"
    )

    val isRunning = activeRun?.status == AgentStatus.RUNNING ||
        activeRun?.status == AgentStatus.PLANNING ||
        activeRun?.status == AgentStatus.AWAITING_PERMISSION

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(JasperBackground)
    ) {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(containerColor = JasperSurface),
            title = {
                Column {
                    Text("Agent Workspace", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Auditable step-by-step planning & real tool execution",
                        style = MaterialTheme.typography.labelSmall,
                        color = JasperTextMuted
                    )
                }
            }
        )
        HorizontalDivider(color = JasperOutline)
        OfflineStatusBanner(visible = !isOnline)

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .weight(1f)
                .widthIn(max = 760.dp)
                .align(Alignment.CenterHorizontally)
        ) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = JasperSurface,
                    border = BorderStroke(1.dp, JasperOutline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("Define a Task", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = goalInput,
                            onValueChange = { goalInput = it },
                            placeholder = { Text("e.g., Research solar battery storage and save a summary...") },
                            minLines = 2,
                            maxLines = 4,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("agent_goal_input")
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clickable { saveToNote = !saveToNote }
                        ) {
                            Checkbox(
                                checked = saveToNote,
                                onCheckedChange = { saveToNote = it }
                            )
                            Text(
                                "Save final report to Notes (asks confirmation)",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            templates.forEach { tpl ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = JasperSurfaceVariant,
                                    border = BorderStroke(1.dp, JasperOutlineVariant),
                                    modifier = Modifier.clickable { goalInput = tpl }
                                ) {
                                    Text(
                                        text = tpl,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = JasperAccent,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = { onStartTask(goalInput, saveToNote) },
                                enabled = !isRunning && goalInput.isNotBlank(),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = JasperPrimary,
                                    contentColor = JasperOnPrimary
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("agent_run_button")
                            ) {
                                Icon(Icons.Outlined.PlayArrow, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Run Agent Plan")
                            }
                            if (isRunning) {
                                OutlinedButton(
                                    onClick = onStopTask,
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("agent_stop_button")
                                ) {
                                    Icon(Icons.Outlined.StopCircle, null, tint = JasperError, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Stop", color = JasperError)
                                }
                            }
                        }
                    }
                }
            }

            if (activeRun != null) {
                item {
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
                                Text("Execution Timeline", style = MaterialTheme.typography.titleMedium)
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = JasperSecondaryContainer
                                ) {
                                    Text(
                                        text = activeRun.status.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = JasperSecondary,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            activeRun.steps.forEachIndexed { idx, step ->
                                AgentTimelineStepRow(
                                    step = step,
                                    isLast = idx == activeRun.steps.lastIndex
                                )
                            }
                        }
                    }
                }

                if (activeRun.finalReport.isNotBlank()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = JasperSurface,
                            border = BorderStroke(1.dp, JasperOutline),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                MarkdownText(markdown = activeRun.finalReport)
                                if (activeRun.citations.isNotEmpty()) {
                                    Spacer(Modifier.height(10.dp))
                                    CitationChipsRow(citations = activeRun.citations)
                                }
                            }
                        }
                    }
                }
            }

            if (pastRuns.isNotEmpty()) {
                item {
                    Text(
                        "Recent Agent Runs",
                        style = MaterialTheme.typography.titleSmall,
                        color = JasperTextSecondary
                    )
                }
                items(pastRuns.take(10), key = { it.id }) { run ->
                    val dateStr = remember(run.createdAtMillis) {
                        SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(run.createdAtMillis))
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = JasperSurface,
                        border = BorderStroke(1.dp, JasperOutline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = run.goal,
                                    style = MaterialTheme.typography.titleSmall,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = run.status.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = JasperAccent
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(dateStr, style = MaterialTheme.typography.labelSmall, color = JasperTextMuted)
                            if (run.finalSummary.isNotBlank()) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = run.finalSummary.take(220),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = JasperTextSecondary
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (pendingPermission != null) {
        AlertDialog(
            onDismissRequest = { onRespondPermission(false) },
            icon = { Icon(Icons.Outlined.Lock, contentDescription = null, tint = JasperAccent) },
            title = { Text("Permission Required: ${pendingPermission.title}") },
            text = {
                Text(
                    "${pendingPermission.description}\n\nTool: ${pendingPermission.toolName}\n\nDo you allow Jasper to execute this action?"
                )
            },
            confirmButton = {
                Button(
                    onClick = { onRespondPermission(true) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = JasperPrimary,
                        contentColor = JasperOnPrimary
                    )
                ) {
                    Text("Allow Action")
                }
            },
            dismissButton = {
                TextButton(onClick = { onRespondPermission(false) }) {
                    Text("Deny")
                }
            }
        )
    }
}

@Composable
private fun AgentTimelineStepRow(step: AgentStep, isLast: Boolean) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .background(JasperSurfaceVariant, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                when (step.status) {
                    "running" -> CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = JasperAccent)
                    "completed" -> Icon(Icons.Outlined.CheckCircle, null, tint = JasperSuccess, modifier = Modifier.size(18.dp))
                    "failed" -> Icon(Icons.Outlined.ErrorOutline, null, tint = JasperError, modifier = Modifier.size(18.dp))
                    "cancelled" -> Icon(Icons.Outlined.Cancel, null, tint = JasperTextMuted, modifier = Modifier.size(18.dp))
                    "awaiting_permission" -> Icon(Icons.Outlined.Lock, null, tint = JasperWarning, modifier = Modifier.size(16.dp))
                    else -> Icon(Icons.Outlined.HourglassTop, null, tint = JasperTextMuted, modifier = Modifier.size(15.dp))
                }
            }
            if (!isLast) {
                Box(
                    modifier = Modifier
                        .width(2.dp)
                        .height(34.dp)
                        .background(JasperOutline)
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.padding(bottom = if (isLast) 0.dp else 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(step.title, style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.width(8.dp))
                Surface(shape = RoundedCornerShape(6.dp), color = JasperSurfaceVariant) {
                    Text(
                        step.toolName,
                        style = MaterialTheme.typography.labelSmall,
                        color = JasperTextMuted,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            Text(step.description, style = MaterialTheme.typography.bodySmall, color = JasperTextSecondary)
            if (step.outputSummary.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = step.outputSummary.take(260),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            if (step.errorMessage.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = step.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = JasperError
                )
            }
        }
    }
}
