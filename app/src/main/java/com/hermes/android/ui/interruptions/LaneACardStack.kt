package com.hermes.android.ui.interruptions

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hermes.android.database.entity.PendingServerRequestEntity
import com.hermes.android.protocol.HermesJson
import com.hermes.android.protocol.model.ApprovalKind
import com.hermes.android.protocol.model.CanonicalPendingPrompt
import com.hermes.android.protocol.model.ServerRequestPayload
import com.hermes.android.ui.theme.LocalHermesColors
import kotlinx.coroutines.delay

internal const val APPROVAL_ARM_DELAY_MS = 700L
private val ALWAYS_CHOICES = setOf("always", "allow_always", "allow_permanent", "permanent")

/**
 * Lane A pinned `CardStack` host (`docs/DESIGN.md` §7.1):
 * Renders foreground-session `approval` and `clarify` cards directly above the Live Dock
 * (respecting `imePadding()`), with minimize-to-pill so the user can inspect the transcript
 * behind the card, a 700ms arming delay to prevent accidental thumb taps, wrapped commands,
 * and `FlowRow` wrapping so 4-choice cards fit `320.dp` widths with every button `>= 48.dp`.
 */
@Composable
fun LaneACardStack(
    requests: List<PendingServerRequestEntity>,
    onRespondApproval: (requestId: String, choice: String, reason: String?) -> Unit,
    onRespondClarify: (requestId: String, answerText: String) -> Unit,
    onCancelClarify: (requestId: String) -> Unit,
    onCopyText: (String) -> Unit = {},
    armDelayMs: Long = APPROVAL_ARM_DELAY_MS,
    modifier: Modifier = Modifier,
) {
    if (requests.isEmpty()) return

    val active = requests.first()
    val totalCount = requests.size
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current

    // Persist minimized request ID across rotation; automatically opens when a different request arrives.
    var minimizedRequestId by rememberSaveable { mutableStateOf<String?>(null) }
    val isMinimized = minimizedRequestId == active.requestId

    LaunchedEffect(active.requestId) {
        if (minimizedRequestId != null && minimizedRequestId != active.requestId) {
            minimizedRequestId = null
        }
    }

    if (isMinimized) {
        val label = buildString {
            append(if (active.kind == "clarify") "Question waiting" else "Approval waiting")
            if (totalCount > 1) append(" · +${totalCount - 1} more")
        }
        Box(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                color = hermesColors.warnContainer,
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, hermesColors.warn.copy(alpha = 0.75f)),
                shadowElevation = 3.dp,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .clickable { minimizedRequestId = null }
                    .testTag("lane_a_minimized_pill"),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Shield,
                        contentDescription = null,
                        tint = hermesColors.warn,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = hermesColors.onWarnContainer,
                    )
                    Icon(
                        imageVector = Icons.Outlined.KeyboardArrowUp,
                        contentDescription = "Expand request",
                        tint = hermesColors.onWarnContainer,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        return
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag("lane_a_card_stack"),
    ) {
        // Subtle stacked card edge preview when >1 Lane A requests await attention
        if (totalCount > 1) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .height(4.dp)
                    .background(cs.outlineVariant, MaterialTheme.shapes.extraSmall),
            )
            Spacer(Modifier.height(2.dp))
        }

        if (active.kind == "clarify") {
            ClarifyCard(
                entity = active,
                stackCount = totalCount,
                armDelayMs = armDelayMs,
                onMinimize = { minimizedRequestId = active.requestId },
                onSubmit = { ans -> onRespondClarify(active.requestId, ans) },
                onCancel = { onCancelClarify(active.requestId) },
            )
        } else {
            ApprovalCard(
                entity = active,
                stackCount = totalCount,
                armDelayMs = armDelayMs,
                onMinimize = { minimizedRequestId = active.requestId },
                onCopyText = onCopyText,
                onRespond = { choice, reason -> onRespondApproval(active.requestId, choice, reason) },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ApprovalCard(
    entity: PendingServerRequestEntity,
    stackCount: Int,
    armDelayMs: Long,
    onMinimize: () -> Unit,
    onCopyText: (String) -> Unit,
    onRespond: (choice: String, reason: String?) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current

    val parsed = remember(entity.payloadJson) { parseApprovalCardModel(entity) }
    var showReasonInput by remember(entity.requestId) { mutableStateOf(false) }
    var denialReason by remember(entity.requestId) { mutableStateOf("") }
    var commandExpanded by remember(entity.requestId) { mutableStateOf(false) }
    var commandHasOverflow by remember(entity.requestId) { mutableStateOf(false) }
    var pendingAlwaysChoice by remember(entity.requestId) { mutableStateOf<String?>(null) }

    // 700ms arming delay so a late thumb tap in the composer zone never accidentally approves a command.
    var armed by remember(entity.requestId) { mutableStateOf(armDelayMs <= 0L) }
    LaunchedEffect(entity.requestId, armDelayMs) {
        if (armDelayMs > 0L) {
            armed = false
            delay(armDelayMs)
            armed = true
        } else {
            armed = true
        }
    }

    pendingAlwaysChoice?.let { alwaysChoice ->
        AlertDialog(
            onDismissRequest = { pendingAlwaysChoice = null },
            title = { Text("Always allow this command?") },
            text = {
                Text(
                    "Hermes will run similar commands in future sessions without asking again."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingAlwaysChoice = null
                        onRespond(alwaysChoice, null)
                    },
                    modifier = Modifier.testTag("approval_confirm_always_button"),
                ) {
                    Text("Always allow")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingAlwaysChoice = null }) {
                    Text("Cancel")
                }
            },
        )
    }

    Surface(
        color = cs.surfaceContainerHigh,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, cs.outlineVariant),
        shadowElevation = 4.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("lane_a_approval_card"),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // 3dp top warn accent bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(hermesColors.warn),
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Shield,
                        contentDescription = null,
                        tint = hermesColors.warn,
                    )
                    Text(
                        text = "Approval Required",
                        style = MaterialTheme.typography.titleSmall,
                        color = cs.onSurface,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!parsed.toolName.isNullOrBlank()) {
                        Surface(
                            color = cs.surfaceContainer,
                            shape = MaterialTheme.shapes.extraSmall,
                        ) {
                            Text(
                                text = parsed.toolName,
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.primary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    if (stackCount > 1) {
                        Text(
                            text = "1 of $stackCount",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        onClick = onMinimize,
                        modifier = Modifier
                            .size(48.dp)
                            .semantics { contentDescription = "Minimize approval to read chat" }
                            .testTag("lane_a_minimize_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.KeyboardArrowDown,
                            contentDescription = null,
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (parsed.description.isNotBlank()) {
                        Text(
                            text = parsed.description,
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurface,
                        )
                    }

                    if (parsed.detailBoxText.isNotBlank()) {
                        // Wrap command text instead of horizontal scrolling so dangerous flags (--force, rm -rf)
                        // are never hidden off-screen!
                        Surface(
                            color = cs.surfaceContainerLowest,
                            shape = MaterialTheme.shapes.small,
                            border = BorderStroke(1.dp, cs.outlineVariant),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = "$ ${parsed.detailBoxText}",
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                        color = cs.onSurface,
                                        maxLines = if (commandExpanded) Int.MAX_VALUE else 4,
                                        overflow = TextOverflow.Ellipsis,
                                        onTextLayout = { layout ->
                                            if (!commandExpanded) {
                                                commandHasOverflow = layout.hasVisualOverflow
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                    IconButton(
                                        onClick = { onCopyText(parsed.detailBoxText) },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("approval_copy_command_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.ContentCopy,
                                            contentDescription = "Copy command",
                                            tint = cs.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                                if (commandHasOverflow || commandExpanded) {
                                    TextButton(
                                        onClick = { commandExpanded = !commandExpanded },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                    ) {
                                        Text(if (commandExpanded) "Collapse" else "Show full command")
                                    }
                                }
                            }
                        }
                    }

                    if (parsed.kind == ApprovalKind.ACCESS || parsed.kind == ApprovalKind.NETWORK) {
                        if (!showReasonInput) {
                            TextButton(
                                onClick = { showReasonInput = true },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text("Add reason (optional)")
                            }
                        } else {
                            OutlinedTextField(
                                value = denialReason,
                                onValueChange = { denialReason = it },
                                singleLine = true,
                                placeholder = { Text("Reason for denial") },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }

                // 320dp-safe centered FlowRow action bar: every button >= 48dp height, never squished!
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    maxItemsInEachRow = 2,
                ) {
                    for (choice in parsed.choices) {
                        val label = formatChoiceLabel(choice)
                        val normalized = choice.lowercase()
                        val tag = "approval_choice_$normalized"
                        when {
                            normalized in setOf("deny", "no", "reject") -> {
                                OutlinedButton(
                                    onClick = {
                                        if (!armed) return@OutlinedButton
                                        onRespond(choice, denialReason.takeIf { it.isNotBlank() })
                                    },
                                    enabled = armed,
                                    border = BorderStroke(1.dp, if (armed) cs.error else cs.outlineVariant),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag(tag),
                                ) {
                                    Text(label, color = if (armed) cs.error else cs.onSurfaceVariant)
                                }
                            }
                            normalized in setOf("once", "allow_once", "approve") -> {
                                Button(
                                    onClick = {
                                        if (!armed) return@Button
                                        onRespond(choice, null)
                                    },
                                    enabled = armed,
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag(tag),
                                ) {
                                    Text(label)
                                }
                            }
                            normalized in setOf("session", "allow_session") -> {
                                FilledTonalButton(
                                    onClick = {
                                        if (!armed) return@FilledTonalButton
                                        onRespond(choice, null)
                                    },
                                    enabled = armed,
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag(tag),
                                ) {
                                    Text(label)
                                }
                            }
                            normalized in ALWAYS_CHOICES -> {
                                OutlinedButton(
                                    onClick = {
                                        if (!armed) return@OutlinedButton
                                        pendingAlwaysChoice = choice
                                    },
                                    enabled = armed,
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag(tag),
                                ) {
                                    Text(label, color = cs.onSurfaceVariant)
                                }
                            }
                            else -> {
                                OutlinedButton(
                                    onClick = {
                                        if (!armed) return@OutlinedButton
                                        onRespond(choice, null)
                                    },
                                    enabled = armed,
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag(tag),
                                ) {
                                    Text(label, color = cs.onSurfaceVariant)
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
private fun ClarifyCard(
    entity: PendingServerRequestEntity,
    stackCount: Int,
    armDelayMs: Long,
    onMinimize: () -> Unit,
    onSubmit: (String) -> Unit,
    onCancel: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val clarify = remember(entity.payloadJson) {
        runCatching {
            HermesJson.decodeFromString(ServerRequestPayload.Clarify.serializer(), entity.payloadJson)
        }.getOrNull()
    }
    val question = clarify?.questions?.firstOrNull()
    val choices = question?.choices.orEmpty()
    val multiSelect = question?.multiSelect == true

    var selectedSingle by rememberSaveable(entity.requestId) { mutableStateOf("") }
    val selectedMulti = remember(entity.requestId) { mutableStateListOf<String>() }
    var customAnswer by rememberSaveable(entity.requestId) { mutableStateOf("") }
    var armed by remember(entity.requestId) { mutableStateOf(armDelayMs <= 0L) }
    LaunchedEffect(entity.requestId, armDelayMs) {
        if (armDelayMs > 0L) {
            armed = false
            delay(armDelayMs)
            armed = true
        } else {
            armed = true
        }
    }

    Surface(
        color = cs.surfaceContainerHigh,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, cs.outlineVariant),
        shadowElevation = 4.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("lane_a_clarify_card"),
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
                Text(
                    text = "Clarification · Q 1/${(clarify?.questions?.size ?: 1).coerceAtLeast(1)}",
                    style = MaterialTheme.typography.titleSmall,
                    color = cs.onSurface,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = onMinimize,
                    modifier = Modifier
                        .size(48.dp)
                        .semantics { contentDescription = "Minimize question to read chat" }
                        .testTag("lane_a_minimize_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.KeyboardArrowDown,
                        contentDescription = null,
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
                TextButton(
                    onClick = { if (armed) onCancel() },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Cancel")
                }
            }

            Text(
                text = question?.question ?: "Please clarify how to proceed.",
                style = MaterialTheme.typography.bodyLarge,
                color = cs.onSurface,
            )

            for (opt in choices) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable {
                            if (!armed) return@clickable
                            if (multiSelect) {
                                if (opt in selectedMulti) selectedMulti.remove(opt) else selectedMulti.add(opt)
                            } else {
                                selectedSingle = opt
                                onSubmit(opt)
                            }
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (multiSelect) {
                        Checkbox(
                            checked = opt in selectedMulti,
                            onCheckedChange = { checked ->
                                if (!armed) return@Checkbox
                                if (checked) selectedMulti.add(opt) else selectedMulti.remove(opt)
                            },
                        )
                    } else {
                        RadioButton(
                            selected = selectedSingle == opt,
                            onClick = {
                                if (!armed) return@RadioButton
                                selectedSingle = opt
                                onSubmit(opt)
                            },
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(opt, style = MaterialTheme.typography.bodyMedium, color = cs.onSurface)
                }
            }

            OutlinedTextField(
                value = customAnswer,
                onValueChange = { customAnswer = it },
                singleLine = true,
                placeholder = { Text("Type custom answer…") },
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                if (stackCount > 1) {
                    Text(
                        text = "1 of $stackCount",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier
                            .align(Alignment.CenterVertically)
                            .padding(end = 12.dp),
                    )
                }
                Button(
                    onClick = {
                        if (!armed) return@Button
                        val answer = when {
                            customAnswer.isNotBlank() -> customAnswer.trim()
                            multiSelect && selectedMulti.isNotEmpty() -> selectedMulti.joinToString(", ")
                            selectedSingle.isNotBlank() -> selectedSingle
                            else -> ""
                        }
                        if (answer.isNotEmpty()) onSubmit(answer)
                    },
                    enabled = armed,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Lock Answer")
                }
            }
        }
    }
}

private data class ApprovalCardUiModel(
    val kind: ApprovalKind,
    val toolName: String?,
    val description: String,
    val detailBoxText: String,
    val choices: List<String>,
)

private fun parseApprovalCardModel(entity: PendingServerRequestEntity): ApprovalCardUiModel {
    val asServerReq = runCatching {
        HermesJson.decodeFromString(ServerRequestPayload.Approval.serializer(), entity.payloadJson)
    }.getOrNull()
    if (asServerReq != null) {
        val detail = when (asServerReq.kind) {
            ApprovalKind.ACCESS -> listOfNotNull(asServerReq.path, asServerReq.access?.name, asServerReq.risk).joinToString(" · ")
            ApprovalKind.NETWORK -> listOfNotNull(asServerReq.host, asServerReq.label, asServerReq.risk).joinToString(" · ")
            else -> asServerReq.command
        }
        return ApprovalCardUiModel(
            kind = asServerReq.kind ?: ApprovalKind.COMMAND,
            toolName = asServerReq.toolName,
            description = asServerReq.description,
            detailBoxText = detail,
            choices = asServerReq.choices.ifEmpty { listOf("deny", "once", "session", "always") },
        )
    }

    val asCanonical = runCatching {
        HermesJson.decodeFromString(CanonicalPendingPrompt.serializer(), entity.payloadJson)
    }.getOrNull()
    return ApprovalCardUiModel(
        kind = ApprovalKind.COMMAND,
        toolName = asCanonical?.kind,
        description = asCanonical?.description ?: "Confirm action to continue.",
        detailBoxText = asCanonical?.command.orEmpty(),
        choices = asCanonical?.choices?.ifEmpty { listOf("deny", "once", "session", "always") }
            ?: listOf("deny", "once", "session", "always"),
    )
}

private fun formatChoiceLabel(raw: String): String = when (val normalized = raw.lowercase()) {
    "deny", "no", "reject" -> "Deny"
    "once", "allow_once", "approve" -> "Allow Once"
    "session", "allow_session" -> "Session"
    in ALWAYS_CHOICES -> "Always"
    else -> raw.replace('_', ' ').replaceFirstChar { it.uppercaseChar() }
}
