package com.hermes.android.ui.shell

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hermes.android.database.entity.TimelineItemEntity
import com.hermes.android.protocol.ws.ConnectionState
import com.hermes.android.ui.state.GoneSessionRescue
import com.hermes.android.ui.theme.LocalHermesBranding
import com.hermes.android.ui.theme.LocalHermesColors

@Composable
fun ConnectionStatusStrip(
    connectionState: ConnectionState,
    serverName: String,
    hasPairedHost: Boolean = true,
    onRetry: () -> Unit,
    onOpenPairing: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val hermesColors = LocalHermesColors.current
    val cs = MaterialTheme.colorScheme

    if (!hasPairedHost && connectionState is ConnectionState.Disconnected && onOpenPairing != null) {
        Surface(
            color = cs.primaryContainer,
            modifier = modifier
                .fillMaxWidth()
                .testTag("connection_unpaired_banner"),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "No Hermes host paired yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onPrimaryContainer,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = onOpenPairing,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("banner_pair_host_button"),
                ) {
                    Text("Pair Host", color = cs.onPrimaryContainer)
                }
            }
        }
        return
    }

    when (connectionState) {
        is ConnectionState.Connected -> Unit
        is ConnectionState.Reconnecting -> {
            Surface(
                color = hermesColors.warnContainer,
                modifier = modifier
                    .fillMaxWidth()
                    .testTag("connection_reconnecting_banner"),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Reconnecting to ${serverName.ifBlank { "Hermes" }}… (attempt ${connectionState.attempt})",
                        style = MaterialTheme.typography.bodySmall,
                        color = hermesColors.onWarnContainer,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = onRetry,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("Retry", color = hermesColors.onWarnContainer)
                    }
                }
            }
        }
        is ConnectionState.Disconnected,
        is ConnectionState.AuthRevoked -> {
            Surface(
                color = cs.errorContainer,
                modifier = modifier
                    .fillMaxWidth()
                    .testTag("connection_offline_banner"),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = if (connectionState is ConnectionState.AuthRevoked) {
                            "Device revoked. Re-pair host to resume."
                        } else {
                            "Offline: showing cached history. Sends wait for connection."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onErrorContainer,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = if (connectionState is ConnectionState.AuthRevoked && onOpenPairing != null) {
                            onOpenPairing
                        } else {
                            onRetry
                        },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            text = if (connectionState is ConnectionState.AuthRevoked) "Re-Pair" else "Retry",
                            color = cs.onErrorContainer,
                        )
                    }
                }
            }
        }
        else -> Unit
    }
}

/**
 * Bubble-less Instrument Deck timeline (`docs/DESIGN.md` §2):
 * - Assistant prose renders directly on `background` (zero shadow, zero bubble chrome) with a 2.dp
 *   vertical left accent rule while streaming.
 * - User prompts sit in compact right-aligned tonal pills (`surfaceContainerHigh`, `1.dp` hairline).
 * - Tool rows render as compact inline monospace telemetry strips prefixed by `skin.toolPrefix`.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InstrumentDeckTimeline(
    items: List<TimelineItemEntity>,
    activeModel: String,
    activeProfile: String,
    horizontalPadding: Dp,
    onStarterPrompt: (String) -> Unit,
    onStartVoice: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val branding = LocalHermesBranding.current
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current

    if (items.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(horizontal = horizontalPadding),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.widthIn(max = 520.dp),
            ) {
                Text(
                    text = branding.agentName,
                    style = MaterialTheme.typography.headlineSmall,
                    color = cs.onBackground,
                )
                Surface(
                    color = cs.surfaceContainer,
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(1.dp, cs.outlineVariant),
                ) {
                    Text(
                        text = "$activeModel · $activeProfile",
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
                Spacer(Modifier.height(4.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StarterChip("/skills") { onStarterPrompt("/skills") }
                    StarterChip("Status check") { onStarterPrompt("Give me a quick status check.") }
                    StarterChip("Start Voice") { onStartVoice() }
                }
            }
        }
        return
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("timeline_list"),
        contentPadding = PaddingValues(
            start = horizontalPadding,
            end = horizontalPadding,
            top = 12.dp,
            bottom = 16.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(items, key = { it.itemId }) { item ->
            when {
                item.itemKind == "tool_call" || item.role == "tool" -> {
                    ToolTelemetryRow(
                        toolPrefix = branding.toolPrefix,
                        toolName = item.toolName ?: "tool",
                        summary = item.toolResultSummary ?: item.content,
                        isRunning = item.status == "streaming",
                        accentColor = hermesColors.toolAccent,
                    )
                }
                item.role == "user" -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        Surface(
                            color = cs.surfaceContainerHigh,
                            shape = MaterialTheme.shapes.medium,
                            border = BorderStroke(1.dp, cs.outlineVariant),
                            shadowElevation = 0.dp,
                            modifier = Modifier.widthIn(max = 560.dp),
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                if (item.itemKind == "voice_transcript") {
                                    Text(
                                        text = "VOICE",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = cs.primary,
                                    )
                                }
                                Text(
                                    text = item.content,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = cs.onSurface,
                                )
                            }
                        }
                    }
                }
                else -> {
                    val isStreaming = item.status == "streaming"
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (isStreaming) {
                                    Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                                } else {
                                    Modifier
                                }
                            ),
                    ) {
                        if (isStreaming) {
                            Box(
                                modifier = Modifier
                                    .width(2.dp)
                                    .heightIn(min = 24.dp)
                                    .background(cs.primary),
                            )
                            Spacer(Modifier.width(10.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = branding.responseLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = cs.primary,
                                )
                                if (item.itemKind == "voice_transcript") {
                                    Text(
                                        text = "SPOKEN",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = cs.onSurfaceVariant,
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = item.content,
                                style = MaterialTheme.typography.bodyLarge,
                                color = cs.onBackground,
                            )
                            Spacer(Modifier.height(8.dp))
                            HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StarterChip(label: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        color = cs.surfaceContainer,
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = onClick),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = cs.onSurface,
            )
        }
    }
}

@Composable
private fun ToolTelemetryRow(
    toolPrefix: String,
    toolName: String,
    summary: String,
    isRunning: Boolean,
    accentColor: androidx.compose.ui.graphics.Color,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(cs.surfaceContainer, MaterialTheme.shapes.small)
            .border(1.dp, cs.outlineVariant, MaterialTheme.shapes.small)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = toolPrefix,
            style = MaterialTheme.typography.labelMedium,
            color = accentColor,
        )
        Text(
            text = toolName,
            style = MaterialTheme.typography.labelMedium,
            color = cs.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (summary.isNotBlank()) {
            Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        if (isRunning) {
            Text(
                text = "RUN",
                style = MaterialTheme.typography.labelSmall,
                color = accentColor,
            )
        }
    }
}

/**
 * Gone-Session Draft Rescue card (`docs/DESIGN.md` §10):
 * Preserves the user's draft inside the composer while letting them move straight into a new session.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GoneSessionDraftRescueCard(
    rescue: GoneSessionRescue,
    onContinueInNewSession: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val hermesColors = LocalHermesColors.current
    val cs = MaterialTheme.colorScheme

    Surface(
        color = hermesColors.warnContainer,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag("gone_session_rescue_card"),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Session ended on server (${rescue.reason})",
                style = MaterialTheme.typography.titleSmall,
                color = hermesColors.onWarnContainer,
            )
            Text(
                text = "Your draft is preserved below.",
                style = MaterialTheme.typography.bodySmall,
                color = hermesColors.onWarnContainer,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onContinueInNewSession,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Continue in New Session")
                }
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Dismiss", color = hermesColors.onWarnContainer)
                }
            }
        }
    }
}
