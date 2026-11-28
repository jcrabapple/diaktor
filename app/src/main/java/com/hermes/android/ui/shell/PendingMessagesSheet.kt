package com.hermes.android.ui.shell

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hermes.android.ui.state.PendingMessageEntry
import com.hermes.android.ui.theme.LocalHermesColors

/**
 * Compact top strip shown above the chat timeline when the active conversation has pending,
 * failed, or `SESSION_NOT_OWNED` messages waiting on this device.
 */
@Composable
fun PendingMessagesTopStrip(
    entries: List<PendingMessageEntry>,
    onOpenSheet: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (entries.isEmpty()) return
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current
    val hasConflictOrFailure = entries.any { it.isSessionNotOwned || it.status == "failed" }
    val count = entries.size
    val label = when {
        entries.any { it.isSessionNotOwned } ->
            if (count == 1) "1 pending message · open in another window" else "$count pending messages · ownership conflict"
        else ->
            if (count == 1) "1 pending message" else "$count pending messages"
    }

    Surface(
        color = if (hasConflictOrFailure) hermesColors.warnContainer else cs.surfaceContainerHigh,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(
            1.dp,
            if (hasConflictOrFailure) hermesColors.warn.copy(alpha = 0.55f) else cs.outlineVariant,
        ),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onOpenSheet)
            .testTag("pending_messages_strip"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = if (hasConflictOrFailure) Icons.Outlined.WarningAmber else Icons.Outlined.Schedule,
                contentDescription = null,
                tint = if (hasConflictOrFailure) hermesColors.onWarnContainer else cs.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (hasConflictOrFailure) hermesColors.onWarnContainer else cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = "Inspect pending messages",
                tint = if (hasConflictOrFailure) hermesColors.onWarnContainer else cs.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/**
 * Bottom sheet for inspecting, retrying, discarding, or moving `SESSION_NOT_OWNED` pending
 * messages into a fresh conversation (inspired by Hermes Mobile's Pending Messages sheet).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PendingMessagesModalSheet(
    entries: List<PendingMessageEntry>,
    onRetry: (String) -> Unit,
    onDiscard: (String) -> Unit,
    onStartNewConversation: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = cs.surfaceContainerLow,
        modifier = Modifier.testTag("pending_messages_sheet"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Pending messages",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                color = cs.onSurface,
            )
            Text(
                text = "Waiting on this device. Send one now or dismiss it.",
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
            )
            Spacer(Modifier.height(2.dp))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(entries, key = { it.idempotencyKey }) { entry ->
                    Surface(
                        color = cs.surfaceContainer,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(
                            1.dp,
                            if (entry.isSessionNotOwned) hermesColors.warn.copy(alpha = 0.55f) else cs.outlineVariant,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("pending_message_card_${entry.idempotencyKey}"),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = entry.text.ifBlank { "(empty message)" },
                                style = MaterialTheme.typography.bodyLarge,
                                color = cs.onSurface,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis,
                            )

                            val warningText = when {
                                entry.isSessionNotOwned ->
                                    "This chat is open in another window. Start a new conversation with this message?"
                                !entry.errorDetail.isNullOrBlank() ->
                                    entry.errorDetail
                                entry.status == "failed" ->
                                    "Delivery failed. You can retry or move this message to a new chat."
                                else ->
                                    "Queued locally — will deliver automatically when connected."
                            }
                            Row(
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = if (entry.isSessionNotOwned || entry.status == "failed") {
                                        Icons.Outlined.WarningAmber
                                    } else {
                                        Icons.Outlined.Schedule
                                    },
                                    contentDescription = null,
                                    tint = if (entry.isSessionNotOwned || entry.status == "failed") {
                                        cs.error
                                    } else {
                                        cs.onSurfaceVariant
                                    },
                                    modifier = Modifier
                                        .padding(top = 2.dp)
                                        .size(16.dp),
                                )
                                Text(
                                    text = warningText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (entry.isSessionNotOwned || entry.status == "failed") {
                                        cs.error
                                    } else {
                                        cs.onSurfaceVariant
                                    },
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TextButton(
                                    onClick = { onDiscard(entry.idempotencyKey) },
                                    modifier = Modifier
                                        .heightIn(min = 44.dp)
                                        .testTag("pending_discard_${entry.idempotencyKey}"),
                                ) {
                                    Text("Discard", color = cs.error)
                                }
                                if (entry.isSessionNotOwned) {
                                    Button(
                                        onClick = { onStartNewConversation(entry.idempotencyKey) },
                                        shape = RoundedCornerShape(999.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = cs.primary,
                                            contentColor = cs.onPrimary,
                                        ),
                                        modifier = Modifier
                                            .heightIn(min = 44.dp)
                                            .testTag("pending_new_chat_${entry.idempotencyKey}"),
                                    ) {
                                        Text("New conversation")
                                    }
                                } else {
                                    Button(
                                        onClick = { onRetry(entry.idempotencyKey) },
                                        shape = RoundedCornerShape(999.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = cs.primary,
                                            contentColor = cs.onPrimary,
                                        ),
                                        modifier = Modifier
                                            .heightIn(min = 44.dp)
                                            .testTag("pending_retry_${entry.idempotencyKey}"),
                                    ) {
                                        Text("Send now")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
