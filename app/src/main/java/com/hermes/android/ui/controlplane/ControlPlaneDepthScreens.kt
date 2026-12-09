package com.hermes.android.ui.controlplane

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hermes.android.protocol.model.CronJobSummary
import com.hermes.android.ui.theme.LocalHermesColors
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Create / Edit Cron Job modal bottom sheet with live human-readable schedule preview and presets.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CronJobEditorModalSheet(
    initialJob: CronJobSummary?,
    onSave: (name: String, schedule: String, prompt: String, deliver: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val initialSchedule = initialJob?.rawScheduleExpr?.takeIf { it.isNotBlank() }
        ?: initialJob?.displaySchedule?.takeIf { it.isNotBlank() }
        ?: "0 9 * * *"
    val initialDeliver = (initialJob?.deliver as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: "local"

    var name by remember(initialJob?.id) { mutableStateOf(initialJob?.name.orEmpty()) }
    var schedule by remember(initialJob?.id) { mutableStateOf(initialSchedule) }
    var prompt by remember(initialJob?.id) { mutableStateOf(initialJob?.prompt.orEmpty()) }
    var deliver by remember(initialJob?.id) { mutableStateOf(initialDeliver) }

    val humanPreview = remember(schedule) { CronExpressionFormatter.format(schedule) }
    val canSave = schedule.trim().isNotEmpty() && prompt.trim().isNotEmpty()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = cs.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        modifier = Modifier.testTag("cron_editor_sheet"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = if (initialJob == null) "New Scheduled Job" else "Edit Scheduled Job",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                color = cs.onSurface,
            )

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                label = { Text("Job name") },
                placeholder = { Text("Morning briefing") },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("cron_editor_name_input"),
            )

            OutlinedTextField(
                value = schedule,
                onValueChange = { schedule = it },
                singleLine = true,
                label = { Text("Cron schedule (5-field)") },
                placeholder = { Text("0 9 * * 1-5") },
                supportingText = {
                    Text(
                        text = humanPreview.ifBlank { "Enter a 5-field cron expression" },
                        color = cs.primary,
                        modifier = Modifier.testTag("cron_editor_schedule_preview"),
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("cron_editor_schedule_input"),
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                CronExpressionFormatter.presets.forEach { preset ->
                    FilterChip(
                        selected = schedule.trim() == preset.expression,
                        onClick = { schedule = preset.expression },
                        label = { Text(preset.label) },
                        modifier = Modifier.testTag("cron_preset_${preset.label.lowercase().replace(' ', '_')}"),
                    )
                }
            }

            OutlinedTextField(
                value = prompt,
                onValueChange = { prompt = it },
                minLines = 3,
                maxLines = 6,
                label = { Text("Prompt") },
                placeholder = { Text("Check server status and summarize any alerts.") },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("cron_editor_prompt_input"),
            )

            OutlinedTextField(
                value = deliver,
                onValueChange = { deliver = it },
                singleLine = true,
                label = { Text("Delivery target") },
                placeholder = { Text("local") },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("cron_editor_deliver_input"),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Cancel")
                }
                Button(
                    onClick = {
                        onSave(
                            name.trim().ifBlank { "Scheduled job" },
                            schedule.trim(),
                            prompt.trim(),
                            deliver.trim().ifBlank { "local" },
                        )
                    },
                    enabled = canSave,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("cron_editor_save_button"),
                ) {
                    Text(if (initialJob == null) "Create Job" else "Save Changes")
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

/**
 * Searchable, level-filtered Host Logs viewer (`GET /api/logs`) for Agent and Gateway logs.
 */
@Composable
fun HostLogsScreen(
    lines: List<String>,
    selectedFile: String,
    selectedLevel: String,
    isLoading: Boolean,
    statusBanner: String? = null,
    onSelectFile: (String) -> Unit,
    onSelectLevel: (String) -> Unit,
    onRefresh: () -> Unit,
    onCopyText: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current
    var query by remember { mutableStateOf("") }

    val filtered = remember(lines, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) lines else lines.filter { it.lowercase().contains(q) }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(cs.background)
            .testTag("logs_screen"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .background(cs.surfaceContainerLow)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("logs_back_button"),
            ) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = cs.onSurface)
            }
            Text(
                text = "Host Logs",
                style = MaterialTheme.typography.titleMedium,
                color = cs.onSurface,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = { onCopyText(filtered.joinToString("\n")) },
                enabled = filtered.isNotEmpty(),
                modifier = Modifier
                    .size(48.dp)
                    .testTag("logs_copy_all_button"),
            ) {
                Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy visible logs", tint = cs.onSurfaceVariant)
            }
            IconButton(
                onClick = onRefresh,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("logs_refresh_button"),
            ) {
                Icon(Icons.Outlined.Refresh, contentDescription = "Refresh logs", tint = cs.onSurfaceVariant)
            }
        }
        HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)

        if (!statusBanner.isNullOrBlank()) {
            Surface(
                color = cs.secondaryContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = statusBanner,
                    style = MaterialTheme.typography.labelMedium,
                    color = cs.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
        if (isLoading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // File selector: Agent vs Gateway
            val files = listOf("agent" to "Agent Log", "gateway" to "Gateway Log")
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                files.forEachIndexed { idx, (key, label) ->
                    SegmentedButton(
                        selected = selectedFile.equals(key, ignoreCase = true),
                        onClick = { onSelectFile(key) },
                        shape = SegmentedButtonDefaults.itemShape(idx, files.size),
                        modifier = Modifier
                            .heightIn(min = 44.dp)
                            .testTag("logs_file_$key"),
                    ) {
                        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            // Level filter chips
            val levels = listOf("ALL", "ERROR", "WARN", "INFO")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                levels.forEach { lvl ->
                    FilterChip(
                        selected = selectedLevel.equals(lvl, ignoreCase = true),
                        onClick = { onSelectLevel(lvl) },
                        label = { Text(lvl) },
                        modifier = Modifier.testTag("logs_level_$lvl"),
                    )
                }
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, tint = cs.onSurfaceVariant) },
                placeholder = { Text("Filter log lines…") },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("logs_search_input"),
            )
        }

        com.hermes.android.ui.components.DiaktorPullToRefreshBox(
            isLoading = isLoading,
            onRefresh = onRefresh,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            if (filtered.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (isLoading) "Loading host logs…" else "No matching log lines.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("logs_list"),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    itemsIndexed(filtered, key = { idx, _ -> idx }) { _, line ->
                        val upper = line.uppercase()
                        val lineColor = when {
                            "ERROR" in upper || "EXCEPTION" in upper || "TRACEBACK" in upper -> cs.error
                            "WARN" in upper -> hermesColors.warn
                            else -> cs.onSurface
                        }
                        Surface(
                            color = cs.surfaceContainer,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(0.5.dp, cs.outlineVariant.copy(alpha = 0.6f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = line,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = com.hermes.android.ui.theme.HermesMono),
                                color = lineColor,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
