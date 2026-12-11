package com.hermes.android.ui.pairing

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.hermes.android.wear.ConnectedWatchNode
import com.hermes.android.wear.WearCompanionUiState
import java.util.Locale

/**
 * Play-flavor-only user-confirmed Wear OS Data Layer pairing card & confirmation dialog
 * (`WAVE8_WEAR_SPEC.md` §2.2.4 `D6.4`).
 *
 * Rendered ONLY when `wearCompanion.isSupported == true` (never in FOSS builds) and never
 * auto-sends credentials without an explicit tap on `"Confirm & Send"`.
 */
@Composable
fun SendToWatchCardSection(
    serverName: String,
    wearCompanion: WearCompanionUiState,
    onRefreshWatches: () -> Unit,
    onSendWatchHandoff: (nodeId: String, watchName: String, optionalPairCode: String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!wearCompanion.isSupported) return

    val cs = MaterialTheme.colorScheme
    var dialogOpen by remember { mutableStateOf(false) }

    Surface(
        color = cs.surfaceContainer,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .testTag("wear_send_to_watch_card"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Wear OS Companion",
                        style = MaterialTheme.typography.titleSmall,
                        color = cs.onSurface,
                    )
                    Text(
                        text = "Push $serverName to a paired Pixel Watch over encrypted Data Layer",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                    )
                }
                OutlinedButton(
                    onClick = {
                        dialogOpen = true
                        onRefreshWatches()
                    },
                    enabled = !wearCompanion.isSending,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("send_to_watch_button"),
                ) {
                    if (wearCompanion.isSending) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp),
                        )
                    } else {
                        Text("Send to Watch")
                    }
                }
            }

            if (!wearCompanion.statusMessage.isNullOrBlank()) {
                Text(
                    text = wearCompanion.statusMessage,
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.primary,
                    modifier = Modifier.testTag("send_to_watch_status"),
                )
            }
            if (!wearCompanion.errorMessage.isNullOrBlank()) {
                Text(
                    text = wearCompanion.errorMessage,
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.error,
                    modifier = Modifier.testTag("send_to_watch_error"),
                )
            }
        }
    }

    if (dialogOpen) {
        SendToWatchConfirmDialog(
            serverName = serverName,
            wearCompanion = wearCompanion,
            onRefreshWatches = onRefreshWatches,
            onConfirmSend = { node, pairCode ->
                dialogOpen = false
                onSendWatchHandoff(node.nodeId, node.displayName, pairCode)
            },
            onDismiss = { dialogOpen = false },
        )
    }
}

@Composable
private fun SendToWatchConfirmDialog(
    serverName: String,
    wearCompanion: WearCompanionUiState,
    onRefreshWatches: () -> Unit,
    onConfirmSend: (node: ConnectedWatchNode, optionalPairCode: String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var selectedNodeId by remember(wearCompanion.connectedWatches) {
        mutableStateOf(wearCompanion.connectedWatches.firstOrNull()?.nodeId)
    }
    var optionalPairCode by remember { mutableStateOf("") }

    LaunchedEffect(wearCompanion.connectedWatches) {
        if (selectedNodeId == null || wearCompanion.connectedWatches.none { it.nodeId == selectedNodeId }) {
            selectedNodeId = wearCompanion.connectedWatches.firstOrNull()?.nodeId
        }
    }

    val chosenWatch = wearCompanion.connectedWatches.firstOrNull { it.nodeId == selectedNodeId }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Send Host to Watch?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Host: $serverName",
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurface,
                )
                if (wearCompanion.isScanning) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                        Text("Scanning connected Wear OS watches…", style = MaterialTheme.typography.bodySmall)
                    }
                } else if (wearCompanion.connectedWatches.isEmpty()) {
                    Text(
                        text = "No reachable Wear OS watch found. Ensure your Pixel Watch is unlocked and Bluetooth-connected, or pair manually on the watch.",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                    TextButton(
                        onClick = onRefreshWatches,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("Refresh Watches")
                    }
                } else {
                    Text(
                        text = "Target Watch:",
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.onSurfaceVariant,
                    )
                    wearCompanion.connectedWatches.forEach { watch ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(MaterialTheme.shapes.small)
                                .clickable { selectedNodeId = watch.nodeId },
                        ) {
                            RadioButton(
                                selected = watch.nodeId == selectedNodeId,
                                onClick = { selectedNodeId = watch.nodeId },
                            )
                            Text(
                                text = watch.displayName + if (watch.isNearby) " (Nearby)" else "",
                                style = MaterialTheme.typography.bodyMedium,
                                color = cs.onSurface,
                            )
                        }
                    }

                    OutlinedTextField(
                        value = optionalPairCode,
                        onValueChange = { optionalPairCode = it.uppercase(Locale.US) },
                        singleLine = true,
                        label = { Text("Optional pair code (separate watch token)") },
                        placeholder = { Text("Leave blank for 1-tap clone") },
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Characters,
                            keyboardType = KeyboardType.Ascii,
                            autoCorrectEnabled = false,
                            imeAction = ImeAction.Done,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("send_to_watch_pair_code_input"),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val target = chosenWatch ?: return@Button
                    onConfirmSend(target, optionalPairCode.trim().takeIf { it.isNotEmpty() })
                },
                enabled = chosenWatch != null && !wearCompanion.isSending,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("send_to_watch_confirm_button"),
            ) {
                Text("Confirm & Send")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("send_to_watch_cancel_button"),
            ) {
                Text("Cancel")
            }
        },
    )
}
