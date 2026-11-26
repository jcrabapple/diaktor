package com.hermes.android.ui.shell

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Compress
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hermes.android.ui.state.SessionUsageSnapshot
import com.hermes.android.ui.theme.LocalHermesColors
import java.util.Locale

/**
 * In-chat Model Usage & Cost modal bottom sheet.
 * Displays active model/provider, session USD cost, context window occupancy,
 * token breakdown (input/output/cache/reasoning), speed metrics, and one-tap Compress.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionUsageModalSheet(
    sessionTitle: String,
    usage: SessionUsageSnapshot,
    isCompressing: Boolean,
    onRefresh: () -> Unit,
    onCompress: () -> Unit,
    onSwitchModel: () -> Unit,
    onOpenFullAnalytics: () -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = cs.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        modifier = Modifier.testTag("session_usage_modal"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Model Usage & Cost",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = cs.onSurface,
                    )
                    Text(
                        text = sessionTitle.ifBlank { "Current Chat" },
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (usage.isLoading) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = cs.primary,
                        modifier = Modifier
                            .padding(end = 10.dp)
                            .size(20.dp),
                    )
                } else {
                    IconButton(
                        onClick = onRefresh,
                        modifier = Modifier
                            .size(44.dp)
                            .testTag("usage_modal_refresh_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Refresh usage",
                            tint = cs.onSurfaceVariant,
                        )
                    }
                }
            }

            // Active Model & Provider card
            Surface(
                color = cs.surfaceContainer,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, cs.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(cs.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AutoAwesome,
                            contentDescription = null,
                            tint = cs.onPrimaryContainer,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = usage.model.substringAfterLast('/').ifBlank { "hermes-agent" },
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val sub = listOfNotNull(
                            usage.provider?.takeIf { it.isNotBlank() },
                            usage.model.takeIf { it.contains('/') }?.substringBefore('/'),
                        ).distinct().joinToString(" · ").ifBlank { "Active session model" }
                        Text(
                            text = sub,
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onSwitchModel()
                        },
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.testTag("usage_modal_switch_model_button"),
                    ) {
                        Text("Switch", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            // Session Cost & Throughput Highlight Card
            val hasActualCost = usage.actualCostUsd > 0.0
            val displayCost = if (hasActualCost) usage.actualCostUsd else usage.estimatedCostUsd
            val costLabel = when {
                hasActualCost -> "Actual session cost"
                usage.estimatedCostUsd > 0.0 -> "Estimated session cost"
                else -> "Session cost"
            }
            Surface(
                color = cs.surfaceContainerHigh,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, cs.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("usage_modal_cost_card"),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        Column {
                            Text(
                                text = costLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = cs.onSurfaceVariant,
                            )
                            Text(
                                text = formatUsdCost(displayCost),
                                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                                color = cs.onSurface,
                                modifier = Modifier.testTag("usage_modal_cost_value"),
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "${usage.apiCallCount} API calls · ${usage.toolCallCount} tools",
                                style = MaterialTheme.typography.labelMedium,
                                color = cs.onSurface,
                            )
                            val speedParts = buildList {
                                usage.tokensPerSecond?.let { add(String.format(Locale.US, "%.1f tok/s", it)) }
                                usage.avgLatencySeconds?.let { add(String.format(Locale.US, "%.1fs avg", it)) }
                                if (isEmpty()) add("${usage.messageCount} messages")
                            }
                            Text(
                                text = speedParts.joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // Context Window Occupancy + Quick Compress
            val ctxFraction = if (usage.contextMaxTokens > 0L) {
                (usage.contextUsedTokens.toFloat() / usage.contextMaxTokens.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
            val ctxPercent = (ctxFraction * 100f).toInt()
            val barColor = when {
                ctxPercent >= 85 -> cs.error
                ctxPercent >= 65 -> hermesColors.warn
                else -> cs.primary
            }

            Surface(
                color = cs.surfaceContainer,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, cs.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Context Window",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = cs.onSurface,
                        )
                        val ctxText = if (usage.contextMaxTokens > 0L) {
                            "${formatTokenCount(usage.contextUsedTokens)} / ${formatTokenCount(usage.contextMaxTokens)} ($ctxPercent%)"
                        } else if (usage.contextUsedTokens > 0L) {
                            "${formatTokenCount(usage.contextUsedTokens)} tokens"
                        } else {
                            "Fresh context"
                        }
                        Text(
                            text = ctxText,
                            style = MaterialTheme.typography.labelMedium,
                            color = barColor,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { ctxFraction },
                        color = barColor,
                        trackColor = cs.surfaceContainerHighest,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp)),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (usage.compressionCount > 0) {
                                "Compressed ${usage.compressionCount} time${if (usage.compressionCount == 1) "" else "s"}"
                            } else {
                                "No compressions yet"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                        )
                        FilledTonalButton(
                            onClick = onCompress,
                            enabled = !isCompressing,
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.testTag("usage_modal_compress_button"),
                        ) {
                            if (isCompressing) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(14.dp),
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Outlined.Compress,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            Spacer(Modifier.size(6.dp))
                            Text(
                                text = if (isCompressing) "Compressing…" else "Compress",
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                }
            }

            // Token Breakdown 2x3 Metric Grid
            Text(
                text = "TOKEN BREAKDOWN",
                style = MaterialTheme.typography.labelSmall,
                color = cs.onSurfaceVariant,
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    UsageMetricTile(
                        label = "Input",
                        value = formatTokenCount(usage.inputTokens),
                        modifier = Modifier.weight(1f),
                    )
                    UsageMetricTile(
                        label = "Output",
                        value = formatTokenCount(usage.outputTokens),
                        modifier = Modifier.weight(1f),
                    )
                    UsageMetricTile(
                        label = "Total",
                        value = formatTokenCount(
                            usage.totalTokens.takeIf { it > 0L } ?: (usage.inputTokens + usage.outputTokens)
                        ),
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    UsageMetricTile(
                        label = usage.cacheHitPercent?.let { "Cache ($it%)" } ?: "Cache Read",
                        value = formatTokenCount(usage.cacheReadTokens),
                        modifier = Modifier.weight(1f),
                    )
                    UsageMetricTile(
                        label = "Cache Write",
                        value = formatTokenCount(usage.cacheWriteTokens),
                        modifier = Modifier.weight(1f),
                    )
                    UsageMetricTile(
                        label = "Reasoning",
                        value = formatTokenCount(usage.reasoningTokens),
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // Footer button to full multi-day Usage Insights
            Button(
                onClick = {
                    onDismiss()
                    onOpenFullAnalytics()
                },
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .testTag("usage_modal_open_insights_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.BarChart,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.size(8.dp))
                Text(
                    text = "Open Full Usage Insights",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                )
            }

            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun UsageMetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        color = cs.surfaceContainer,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = cs.onSurface,
                maxLines = 1,
            )
        }
    }
}

internal fun formatTokenCount(tokens: Long): String {
    val safe = tokens.coerceAtLeast(0L)
    return when {
        safe >= 1_000_000L -> String.format(Locale.US, "%.2fM", safe / 1_000_000.0)
        safe >= 1_000L -> String.format(Locale.US, "%.1fk", safe / 1_000.0)
        else -> safe.toString()
    }
}

internal fun formatUsdCost(usd: Double): String {
    val safe = usd.coerceAtLeast(0.0)
    return when {
        safe == 0.0 -> "$0.00"
        safe < 0.01 -> String.format(Locale.US, "$%.4f", safe)
        else -> String.format(Locale.US, "$%.3f", safe)
    }
}
