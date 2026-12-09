package com.hermes.android.ui.workspace

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hermes.android.protocol.model.ProcessEntry
import com.hermes.android.protocol.model.SubagentSnapshot
import com.hermes.android.ui.theme.LocalHermesColors
import java.util.Locale
import kotlinx.coroutines.delay

data class CommandCenterUiState(
    val subagents: List<SubagentSnapshot> = emptyList(),
    val processes: List<ProcessEntry> = emptyList(),
    val selectedSubagentId: String? = null,
    val tailTextBySubagent: Map<String, String> = emptyMap(),
    val isLoading: Boolean = false,
)

/**
 * Command Center & Subagent Rail (`docs/DESIGN.md` §8.1):
 * - Displays live subagent cards (`tabular-nums` MM:SS timers, tool/model chips, state dots)
 *   drilling into `subagent.tail` + inline `Steer` + `Interrupt`, plus background processes (`process.kill`).
 */
@Composable
fun CommandCenterScreen(
    state: CommandCenterUiState,
    showHeader: Boolean = true,
    onRefresh: () -> Unit,
    onSelectSubagent: (String?) -> Unit,
    onSteerSubagent: (subagentId: String, text: String) -> Unit,
    onInterruptSubagent: (subagentId: String) -> Unit,
    onKillProcess: (processId: String) -> Unit,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    var nowEpochSec by remember { mutableLongStateOf(System.currentTimeMillis() / 1000L) }

    LaunchedEffect(state.subagents) {
        val hasRunning = state.subagents.any { it.status == "running" || it.status == "queued" }
        if (!hasRunning) return@LaunchedEffect
        while (true) {
            nowEpochSec = System.currentTimeMillis() / 1000L
            delay(1_000L)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(cs.background)
            .testTag("command_center_screen"),
    ) {
        if (showHeader) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .background(cs.surfaceContainerLow)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (onBack != null) {
                        IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = "Back",
                                tint = cs.onSurface,
                            )
                        }
                    }
                    Text(
                        text = "Command Center",
                        style = MaterialTheme.typography.titleMedium,
                        color = cs.onSurface,
                        modifier = Modifier.padding(start = if (onBack == null) 12.dp else 0.dp),
                    )
                }
                IconButton(
                    onClick = onRefresh,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("command_center_refresh"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = "Refresh subagents",
                        tint = cs.onSurfaceVariant,
                    )
                }
            }
            HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
        }

        if (state.isLoading && state.subagents.isEmpty() && state.processes.isEmpty()) {
            androidx.compose.material3.LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        com.hermes.android.ui.components.DiaktorPullToRefreshBox(
            isLoading = state.isLoading,
            onRefresh = onRefresh,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            if (state.subagents.isEmpty() && state.processes.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (state.isLoading) {
                            "Loading subagents and background processes…"
                        } else {
                            "No active subagents or background processes in this session."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.testTag("command_center_empty"),
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .imePadding()
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("command_center_list"),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (state.subagents.isNotEmpty()) {
                        item(key = "header_subagents") {
                            Text(
                                text = "SUBAGENTS (${state.subagents.size})",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant,
                            )
                        }
                        items(state.subagents, key = { it.subagentId }) { sub ->
                            val expanded = state.selectedSubagentId == sub.subagentId
                            SubagentCard(
                                subagent = sub,
                                nowEpochSec = nowEpochSec,
                                expanded = expanded,
                                tailText = state.tailTextBySubagent[sub.subagentId].orEmpty(),
                                onToggleExpand = {
                                    onSelectSubagent(if (expanded) null else sub.subagentId)
                                },
                                onSteer = { text -> onSteerSubagent(sub.subagentId, text) },
                                onInterrupt = { onInterruptSubagent(sub.subagentId) },
                            )
                        }
                    }

                    if (state.processes.isNotEmpty()) {
                        item(key = "header_processes") {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "BACKGROUND PROCESSES (${state.processes.size})",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant,
                            )
                        }
                        items(state.processes, key = { it.sessionId }) { proc ->
                            BackgroundProcessCard(
                                process = proc,
                                onKill = { onKillProcess(proc.sessionId) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SubagentCard(
    subagent: SubagentSnapshot,
    nowEpochSec: Long,
    expanded: Boolean,
    tailText: String,
    onToggleExpand: () -> Unit,
    onSteer: (String) -> Unit,
    onInterrupt: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current

    val status = subagent.status?.lowercase() ?: "running"
    val dotColor = when (status) {
        "running" -> hermesColors.toolAccent
        "completed" -> hermesColors.ok
        "failed", "error", "timeout" -> cs.error
        else -> cs.onSurfaceVariant
    }
    val elapsedSec = subagent.startedAt?.let { start ->
        (nowEpochSec - start.toLong()).coerceAtLeast(0L)
    } ?: 0L
    val elapsedText = String.format(Locale.US, "%02d:%02d", elapsedSec / 60, elapsedSec % 60)

    var followTail by remember(subagent.subagentId) { mutableStateOf(true) }
    var steerText by remember(subagent.subagentId) { mutableStateOf("") }

    Surface(
        color = cs.surfaceContainer,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, if (expanded) cs.primary else cs.outlineVariant),
        shadowElevation = 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("subagent_card_${subagent.subagentId}"),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpand)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Row 1: State dot + goal + MM:SS tabular timer
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(dotColor),
                    )
                    Text(
                        text = subagent.goal?.takeIf { it.isNotBlank() } ?: subagent.subagentId,
                        style = MaterialTheme.typography.titleSmall,
                        color = cs.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = elapsedText,
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.testTag("subagent_timer_${subagent.subagentId}"),
                    )
                }

                // Row 2: Telemetry chips
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    TelemetryChip("${subagent.toolCount ?: 0} tools")
                    subagent.model?.takeIf { it.isNotBlank() }?.let { TelemetryChip(it) }
                    subagent.lastTool?.takeIf { it.isNotBlank() }?.let { TelemetryChip("last: $it") }
                    TelemetryChip(status.uppercase())
                }
            }

            if (expanded) {
                HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp)
                        .testTag("subagent_tail_inspector_${subagent.subagentId}"),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "LIVE TAIL",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                        )
                        FilterChip(
                            selected = followTail,
                            onClick = { followTail = !followTail },
                            label = { Text("Follow tail") },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }

                    val scrollState = rememberScrollState()
                    LaunchedEffect(tailText, followTail) {
                        if (followTail) {
                            scrollState.scrollTo(scrollState.maxValue)
                        }
                    }

                    Surface(
                        color = cs.surfaceContainerLowest,
                        shape = MaterialTheme.shapes.small,
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 72.dp, max = 200.dp),
                    ) {
                        Text(
                            text = tailText.ifBlank { "Waiting for subagent output…" },
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurface,
                            modifier = Modifier
                                .verticalScroll(scrollState)
                                .padding(10.dp)
                                .testTag("subagent_tail_text_${subagent.subagentId}"),
                        )
                    }

                    if (subagent.acceptingSteer == true) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedTextField(
                                value = steerText,
                                onValueChange = { steerText = it },
                                singleLine = true,
                                placeholder = { Text("Steer subagent…") },
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                keyboardActions = KeyboardActions(
                                    onSend = {
                                        val msg = steerText.trim()
                                        if (msg.isNotEmpty()) {
                                            onSteer(msg)
                                            steerText = ""
                                        }
                                    },
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("subagent_steer_input_${subagent.subagentId}"),
                            )
                            Button(
                                onClick = {
                                    val msg = steerText.trim()
                                    if (msg.isNotEmpty()) {
                                        onSteer(msg)
                                        steerText = ""
                                    }
                                },
                                enabled = steerText.isNotBlank(),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("subagent_steer_send_${subagent.subagentId}"),
                            ) {
                                Text("Steer")
                            }
                        }
                    }

                    if (status == "running" || status == "queued") {
                        var confirmInterrupt by remember { mutableStateOf(false) }
                        Button(
                            onClick = { confirmInterrupt = true },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = cs.errorContainer,
                                contentColor = cs.onErrorContainer,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("subagent_interrupt_${subagent.subagentId}"),
                        ) {
                            Icon(Icons.Outlined.Stop, contentDescription = null)
                            Spacer(Modifier.size(6.dp))
                            Text("Interrupt Subagent")
                        }
                        if (confirmInterrupt) {
                            AlertDialog(
                                onDismissRequest = { confirmInterrupt = false },
                                title = { Text("Interrupt subagent?") },
                                text = {
                                    Text(
                                        "Stop \"${subagent.goal?.ifBlank { null } ?: subagent.subagentId}\" now? Any in-progress work by this subagent will be halted."
                                    )
                                },
                                confirmButton = {
                                    TextButton(
                                        onClick = {
                                            confirmInterrupt = false
                                            onInterrupt()
                                        },
                                        modifier = Modifier.testTag("confirm_interrupt_subagent_button"),
                                    ) {
                                        Text("Interrupt", color = cs.error)
                                    }
                                },
                                dismissButton = {
                                    TextButton(onClick = { confirmInterrupt = false }) {
                                        Text("Cancel")
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BackgroundProcessCard(
    process: ProcessEntry,
    onKill: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        color = cs.surfaceContainer,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("process_card_${process.sessionId}"),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = process.command.ifBlank { process.sessionId },
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (process.status == "running") {
                    var confirmKill by remember { mutableStateOf(false) }
                    Button(
                        onClick = { confirmKill = true },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = cs.errorContainer,
                            contentColor = cs.onErrorContainer,
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("process_kill_${process.sessionId}"),
                    ) {
                        Text("Kill")
                    }
                    if (confirmKill) {
                        AlertDialog(
                            onDismissRequest = { confirmKill = false },
                            title = { Text("Kill background process?") },
                            text = {
                                Text(
                                    "Terminate \"${process.command.ifBlank { process.sessionId }}\"? Unsaved output may be lost."
                                )
                            },
                            confirmButton = {
                                TextButton(
                                    onClick = {
                                        confirmKill = false
                                        onKill()
                                    },
                                    modifier = Modifier.testTag("confirm_kill_process_button"),
                                ) {
                                    Text("Kill", color = cs.error)
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { confirmKill = false }) {
                                    Text("Cancel")
                                }
                            },
                        )
                    }
                }
            }
            if (process.outputPreview.isNotBlank()) {
                Text(
                    text = process.outputPreview,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun TelemetryChip(text: String) {
    val cs = MaterialTheme.colorScheme
    Surface(
        color = cs.surfaceContainerHigh,
        shape = MaterialTheme.shapes.extraSmall,
        border = BorderStroke(1.dp, cs.outlineVariant),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = cs.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}
