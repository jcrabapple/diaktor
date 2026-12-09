package com.hermes.android.ui.chat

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hermes.android.protocol.model.SessionControlSnapshot
import com.hermes.android.ui.components.DiaktorHaptics
import com.hermes.android.ui.components.ExpressiveBottomSheet
import com.hermes.android.ui.components.LocalDiaktorHapticsEnabled
import com.hermes.android.ui.state.AsideCardState
import com.hermes.android.ui.state.BackgroundTaskUiItem
import com.hermes.android.ui.state.PassageComment
import com.hermes.android.ui.state.QuickReactionPreset
import com.hermes.android.ui.theme.LocalHermesColors

/**
 * Numbered passage comment chips mounted directly above the composer so multiple quoted
 * review comments batch cleanly into a single prompt.
 */
@Composable
fun PassageCommentsStrip(
    comments: List<PassageComment>,
    onRemove: (String) -> Unit,
    onClearAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (comments.isEmpty()) return
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .testTag("passage_comments_strip"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (comment in comments) {
            Surface(
                color = cs.tertiaryContainer,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, cs.outlineVariant),
                modifier = Modifier.testTag("passage_comment_chip_${comment.number}"),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(start = 10.dp, end = 2.dp),
                ) {
                    Text(
                        text = "#${comment.number}",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontFamily = com.hermes.android.ui.theme.HermesMono,
                        ),
                        color = cs.primary,
                    )
                    Spacer(Modifier.size(6.dp))
                    Text(
                        text = comment.note.ifBlank { "\"${comment.quote.replace('\n', ' ').take(44)}\"" },
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onTertiaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 190.dp),
                    )
                    IconButton(
                        onClick = { onRemove(comment.id) },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Remove comment #${comment.number}",
                            tint = cs.onTertiaryContainer,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            }
        }
        if (comments.size > 1) {
            TextButton(onClick = onClearAll, modifier = Modifier.heightIn(min = 36.dp)) {
                Text("Clear", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

/**
 * Dismissible inline side-card for `/btw` (`prompt.btw`) answers that never pollute the main transcript.
 */
@Composable
fun AsideOverlayCard(
    aside: AsideCardState,
    onCopy: (String) -> Unit,
    onInsertIntoComposer: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        color = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, cs.primary.copy(alpha = 0.45f)),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .testTag("aside_overlay_card"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Surface(
                        color = cs.primaryContainer,
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(
                            text = "ASIDE /btw",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = cs.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                    Text(
                        text = aside.question,
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(40.dp)
                        .testTag("aside_dismiss_button"),
                ) {
                    Icon(Icons.Outlined.Close, contentDescription = "Dismiss aside", tint = cs.onSurfaceVariant)
                }
            }
            if (aside.isLoading) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                    Text("Asking Hermes on the side…", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
            } else if (!aside.error.isNullOrBlank()) {
                Text(aside.error, style = MaterialTheme.typography.bodySmall, color = cs.error)
            } else if (aside.answer.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 200.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    MarkdownContent(
                        text = aside.answer,
                        onCopyCode = onCopy,
                        selectable = true,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { onCopy(aside.answer) }) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.size(4.dp))
                        Text("Copy")
                    }
                    TextButton(onClick = { onInsertIntoComposer(aside.answer) }) {
                        Text("Use in chat")
                    }
                }
            }
        }
    }
}

/**
 * Dismissible side-task strip for `/bg` (`prompt.background`) tasks filling in on `background.complete`.
 */
@Composable
fun BackgroundTasksStrip(
    tasks: List<BackgroundTaskUiItem>,
    onCopy: (String) -> Unit,
    onInsertIntoComposer: (String) -> Unit,
    onDismissTask: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (tasks.isEmpty()) return
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current
    val view = androidx.compose.ui.platform.LocalView.current
    val hapticsEnabled = com.hermes.android.ui.components.LocalDiaktorHapticsEnabled.current
    var showAllTasks by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val hiddenCount = (tasks.size - 3).coerceAtLeast(0)
    val visibleTasks = if (showAllTasks || hiddenCount == 0) tasks else tasks.takeLast(3)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .testTag("background_tasks_strip"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (hiddenCount > 0) {
            Surface(
                color = cs.surfaceContainerHigh,
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, cs.outlineVariant),
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .clickable {
                        com.hermes.android.ui.components.DiaktorHaptics.tick(view, hapticsEnabled)
                        showAllTasks = !showAllTasks
                    }
                    .testTag("background_tasks_overflow_toggle"),
            ) {
                Text(
                    text = if (showAllTasks) "Show latest 3" else "+$hiddenCount earlier background task${if (hiddenCount == 1) "" else "s"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.primary,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
        }
        for (task in visibleTasks) {
            var expandedOutput by androidx.compose.runtime.remember(task.taskId) { androidx.compose.runtime.mutableStateOf(false) }
            val isRunning = task.status == "running"
            val isFailed = task.status == "failed"
            Surface(
                color = cs.surfaceContainer,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(
                    1.dp,
                    when {
                        isFailed -> cs.error.copy(alpha = 0.5f)
                        isRunning -> cs.primary.copy(alpha = 0.45f)
                        else -> hermesColors.ok.copy(alpha = 0.45f)
                    },
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("background_task_card_${task.taskId}"),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (isRunning) {
                            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (isFailed) cs.error else hermesColors.ok),
                            )
                        }
                        Text(
                            text = "/bg · ${task.prompt}",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = { onDismissTask(task.taskId) },
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(Icons.Outlined.Close, contentDescription = "Dismiss background task", modifier = Modifier.size(16.dp))
                        }
                    }
                    when {
                        !task.error.isNullOrBlank() -> {
                            Text(task.error, style = MaterialTheme.typography.bodySmall, color = cs.error, maxLines = 3)
                        }
                        task.output.isNotBlank() -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = if (expandedOutput) 240.dp else 88.dp)
                                    .then(if (expandedOutput) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                                    .clickable {
                                        com.hermes.android.ui.components.DiaktorHaptics.tick(view, hapticsEnabled)
                                        expandedOutput = !expandedOutput
                                    },
                            ) {
                                MarkdownContent(
                                    text = task.output,
                                    onCopyCode = onCopy,
                                    selectable = expandedOutput,
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TextButton(
                                    onClick = {
                                        com.hermes.android.ui.components.DiaktorHaptics.tick(view, hapticsEnabled)
                                        expandedOutput = !expandedOutput
                                    },
                                ) {
                                    Text(if (expandedOutput) "Collapse" else "Expand")
                                }
                                Row {
                                    TextButton(onClick = { onCopy(task.output) }) { Text("Copy") }
                                    TextButton(onClick = { onInsertIntoComposer(task.output) }) { Text("Insert") }
                                }
                            }
                        }
                        isRunning -> {
                            Text(
                                text = "Running in background without blocking chat…",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Compact Goal / Loop / Heartbeat control strip above the composer (`session.control.read/update`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionControlStrip(
    control: SessionControlSnapshot,
    onAction: (action: String, subgoals: List<String>?) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!control.isVisible) return
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current
    var sheetOpen by remember { mutableStateOf(false) }

    val isPaused = control.status.equals("paused", ignoreCase = true)
    val isWaiting = control.status.equals("waiting", ignoreCase = true)
    val accent = when {
        isPaused -> hermesColors.warn
        isWaiting -> cs.tertiary
        else -> cs.primary
    }

    Surface(
        color = cs.surfaceContainer,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable { sheetOpen = true }
            .testTag("session_control_strip"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                color = accent.copy(alpha = 0.16f),
                shape = RoundedCornerShape(999.dp),
            ) {
                Text(
                    text = control.effectiveKind.uppercase(),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = accent,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = control.effectiveSummary.ifBlank { "Active ${control.effectiveKind}" },
                    style = MaterialTheme.typography.labelMedium,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = buildString {
                    append(control.status.replaceFirstChar { it.uppercase() })
                    if (control.iteration != null) {
                        append(" · #${control.iteration}")
                        if (control.maxIterations != null) append("/${control.maxIterations}")
                    }
                    if (control.subgoals.isNotEmpty()) {
                        val done = control.subgoals.count { it.isCompleted }
                        append(" · $done/${control.subgoals.size} sub-goals")
                    }
                }
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (isWaiting) {
                IconButton(
                    onClick = { onAction("unwait", null) },
                    modifier = Modifier
                        .size(40.dp)
                        .testTag("session_control_unwait"),
                ) {
                    Icon(Icons.Outlined.Schedule, contentDescription = "Unwait now", tint = cs.tertiary)
                }
            }
            IconButton(
                onClick = { onAction(if (isPaused) "resume" else "pause", null) },
                modifier = Modifier
                    .size(40.dp)
                    .testTag("session_control_pause_resume"),
            ) {
                Icon(
                    imageVector = if (isPaused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                    contentDescription = if (isPaused) "Resume" else "Pause",
                    tint = cs.onSurface,
                )
            }
            IconButton(
                onClick = { onAction("stop", null) },
                modifier = Modifier
                    .size(40.dp)
                    .testTag("session_control_stop"),
            ) {
                Icon(Icons.Outlined.Stop, contentDescription = "Stop", tint = cs.error)
            }
            IconButton(
                onClick = { sheetOpen = true },
                modifier = Modifier.size(40.dp),
            ) {
                Icon(Icons.Outlined.Tune, contentDescription = "Edit goal controls", tint = cs.onSurfaceVariant)
            }
        }
    }

    if (sheetOpen) {
        var subgoalsDraft by remember(control.subgoals) {
            mutableStateOf(control.subgoals.joinToString("\n") { it.title })
        }
        ExpressiveBottomSheet(
            onDismissRequest = { sheetOpen = false },
            containerColor = cs.surfaceContainerLow,
            modifier = Modifier.testTag("session_control_sheet"),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "${control.effectiveKind.replaceFirstChar { it.uppercase() }} Control",
                    style = MaterialTheme.typography.titleMedium,
                    color = cs.onSurface,
                )
                if (control.effectiveSummary.isNotBlank()) {
                    Text(
                        text = control.effectiveSummary,
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant,
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = {
                            onAction(if (isPaused) "resume" else "pause", null)
                            sheetOpen = false
                        },
                        modifier = Modifier.heightIn(min = 44.dp),
                    ) {
                        Text(if (isPaused) "Resume" else "Pause")
                    }
                    if (isWaiting) {
                        OutlinedButton(
                            onClick = {
                                onAction("unwait", null)
                                sheetOpen = false
                            },
                            modifier = Modifier.heightIn(min = 44.dp),
                        ) {
                            Text("Unwait")
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            onAction("stop", null)
                            sheetOpen = false
                        },
                        modifier = Modifier.heightIn(min = 44.dp),
                    ) {
                        Text("Stop", color = cs.error)
                    }
                    OutlinedButton(
                        onClick = {
                            onAction("clear", null)
                            sheetOpen = false
                        },
                        modifier = Modifier.heightIn(min = 44.dp),
                    ) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = null, tint = cs.error, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(4.dp))
                        Text("Clear", color = cs.error)
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
                OutlinedTextField(
                    value = subgoalsDraft,
                    onValueChange = { subgoalsDraft = it },
                    label = { Text("Sub-goals (one per line)") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("session_control_subgoals_input"),
                )
                Button(
                    onClick = {
                        val parsed = subgoalsDraft.lines().map { it.trim() }.filter { it.isNotEmpty() }
                        onAction("set_subgoals", parsed)
                        sheetOpen = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = cs.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("session_control_save_subgoals"),
                ) {
                    Text("Save Sub-Goals")
                }
            }
        }
    }
}

/**
 * Compact quick-reaction pills on finished assistant replies (`message.react`).
 */
@Composable
fun MessageQuickReactionBar(
    selectedEmojis: Set<String>,
    onReact: (QuickReactionPreset) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val view = LocalView.current
    val hapticsEnabled = LocalDiaktorHapticsEnabled.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(top = 4.dp)
            .testTag("message_quick_reactions"),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (preset in QuickReactionPreset.entries) {
            val active = preset.emoji in selectedEmojis
            Surface(
                color = if (active) cs.primaryContainer else cs.surfaceContainer,
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, if (active) cs.primary else cs.outlineVariant),
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .clickable {
                        DiaktorHaptics.tick(view, hapticsEnabled)
                        onReact(preset)
                    }
                    .testTag("quick_reaction_${preset.id}"),
            ) {
                Text(
                    text = "${preset.emoji} ${preset.label}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (active) cs.onPrimaryContainer else cs.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                )
            }
        }
    }
}

/**
 * Agent-sent emoji reaction badges displayed beneath user message bubbles.
 */
@Composable
fun AgentReactionBadgesRow(
    emojis: List<String>,
    modifier: Modifier = Modifier,
) {
    if (emojis.isEmpty()) return
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .padding(top = 4.dp)
            .testTag("agent_reaction_badges"),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (emoji in emojis.distinct()) {
            Surface(
                color = cs.surfaceContainerHigh,
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, cs.outlineVariant),
            ) {
                Text(
                    text = emoji,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                )
            }
        }
    }
}
