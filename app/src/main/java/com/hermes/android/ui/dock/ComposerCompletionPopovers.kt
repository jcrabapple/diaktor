package com.hermes.android.ui.dock

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hermes.android.protocol.model.CompletionItem
import java.util.Locale

data class ComposerAttachmentChip(
    val id: String,
    val label: String,
    val kind: String, // "ref" | "image" | "pdf" | "file"
    val localPath: String? = null,
    val mimeType: String? = null,
    val sizeBytes: Long = 0L,
)

sealed interface ActiveComposerTrigger {
    data class Slash(val query: String) : ActiveComposerTrigger
    data class AtRef(val query: String, val tokenStartIndex: Int) : ActiveComposerTrigger
}

object ComposerTriggerDetector {
    fun detect(draft: String): ActiveComposerTrigger? {
        if (draft.isEmpty()) return null
        // Slash drawer triggers while typing the command token (closes once a space or newline begins arguments)
        if (draft.startsWith("/") && '\n' !in draft && ' ' !in draft) {
            return ActiveComposerTrigger.Slash(draft)
        }
        // '@' path/context popover triggers on trailing @token
        val lastSpace = draft.lastIndexOfAny(charArrayOf(' ', '\n', '\t'))
        val tokenStart = lastSpace + 1
        if (tokenStart < draft.length && draft[tokenStart] == '@') {
            val token = draft.substring(tokenStart)
            return ActiveComposerTrigger.AtRef(query = token, tokenStartIndex = tokenStart)
        }
        return null
    }

    val defaultBuiltinSlashItems: List<CompletionItem> = listOf(
        CompletionItem(text = "/skills", display = "/skills", meta = "Browse available skills", kind = "command"),
        CompletionItem(text = "/status", display = "/status", meta = "Show session & model status", kind = "command"),
        CompletionItem(text = "/model", display = "/model", meta = "Switch active model", kind = "command"),
        CompletionItem(text = "/reasoning", display = "/reasoning", meta = "Adjust reasoning effort", kind = "command"),
        CompletionItem(text = "/compress", display = "/compress", meta = "Compress conversation context", kind = "command"),
        CompletionItem(text = "/clear", display = "/clear", meta = "Start a fresh thread", kind = "command"),
    )
}

/**
 * Floating `/` Slash Command Drawer & `@` Reference Popover (`docs/DESIGN.md` §6.1):
 * - Mounted directly above State 1 Text-Ready Composer (`maxHeight = 240.dp`, `48.dp` rows).
 */
@Composable
fun ComposerCompletionPopover(
    trigger: ActiveComposerTrigger,
    items: List<CompletionItem>,
    onSelect: (CompletionItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    val cs = MaterialTheme.colorScheme
    val isSlash = trigger is ActiveComposerTrigger.Slash
    val tag = if (isSlash) "slash_command_drawer" else "at_ref_popover"

    Surface(
        color = cs.surfaceContainerHigh,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, cs.outlineVariant),
        shadowElevation = 4.dp,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .heightIn(max = 240.dp)
            .testTag(tag),
    ) {
        LazyColumn(modifier = Modifier.fillMaxWidth()) {
            items(items, key = { "${it.kind}:${it.text}" }) { item ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable { onSelect(item) }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("completion_row_${item.text}"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.display.ifBlank { item.text },
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (item.meta.isNotBlank()) {
                            Text(
                                text = item.meta,
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (!item.kind.isNullOrBlank()) {
                        Surface(
                            color = cs.surfaceContainer,
                            shape = MaterialTheme.shapes.extraSmall,
                            border = BorderStroke(1.dp, cs.outlineVariant),
                        ) {
                            Text(
                                text = item.kind!!,
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
            }
        }
    }
}

/**
 * Top context strip inside State 1 Text-Ready Composer (`docs/DESIGN.md` §6.1):
 * Shows active model + reasoning pill (with wire-clamped indicator), queued prompts pill,
 * and queued `@ref`/attachment chips with `48.dp` remove hit targets.
 */
@Composable
fun ContextWindowProgressBar(
    usedTokens: Long,
    maxTokens: Long,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    if (maxTokens <= 0L) return
    val cs = MaterialTheme.colorScheme
    val ratio = (usedTokens.toFloat() / maxTokens.toFloat()).coerceIn(0f, 1f)
    val pct = (ratio * 100f).toInt()
    val barColor = when {
        ratio >= 0.85f -> cs.error
        ratio >= 0.65f -> cs.tertiary
        else -> cs.primary
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) {
                    Modifier.clickable(onClick = onClick)
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .testTag("context_window_bar"),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${formatCompactTokenCount(usedTokens)} / ${formatCompactTokenCount(maxTokens)} context",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = com.hermes.android.ui.theme.HermesMono),
                color = cs.onSurfaceVariant,
            )
            Text(
                text = "$pct%",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = com.hermes.android.ui.theme.HermesMono),
                color = barColor,
            )
        }
        LinearProgressIndicator(
            progress = { ratio },
            color = barColor,
            trackColor = cs.surfaceContainerHighest,
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .clip(RoundedCornerShape(999.dp)),
        )
    }
}

private fun formatCompactTokenCount(tokens: Long): String = when {
    tokens >= 1_000_000L -> String.format(Locale.US, "%.1fM", tokens / 1_000_000.0)
    tokens >= 1_000L -> String.format(Locale.US, "%.1fk", tokens / 1_000.0)
    else -> tokens.toString()
}

@Composable
fun ComposerTopContextStrip(
    activeModelLabel: String,
    reasoningEffort: String?,
    reasoningEffortWire: String?,
    queuedPromptCount: Int,
    attachments: List<ComposerAttachmentChip>,
    onRemoveAttachment: (String) -> Unit,
    onOpenModelPicker: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val modelDisplay = buildString {
        append(activeModelLabel)
        if (!reasoningEffort.isNullOrBlank()) {
            append(" · ")
            append(reasoningEffort)
            val isCanonicalAlias = reasoningEffortWire.equals(reasoningEffort, ignoreCase = true) ||
                (reasoningEffort.equals("Off", ignoreCase = true) && reasoningEffortWire.equals("none", ignoreCase = true)) ||
                (reasoningEffort.equals("Max", ignoreCase = true) && reasoningEffortWire.equals("xhigh", ignoreCase = true))
            if (!reasoningEffortWire.isNullOrBlank() && !isCanonicalAlias) {
                append(" (clamped: $reasoningEffortWire)")
            }
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(start = 12.dp, end = 12.dp, top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (modelDisplay.isNotBlank()) {
            Surface(
                color = cs.surfaceContainer,
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, cs.outlineVariant),
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .then(
                        if (onOpenModelPicker != null) {
                            Modifier.clickable(onClick = onOpenModelPicker)
                        } else {
                            Modifier
                        }
                    )
                    .testTag("composer_model_pill"),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    Text(
                        text = modelDisplay,
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (onOpenModelPicker != null) {
                        Icon(
                            imageVector = Icons.Outlined.KeyboardArrowDown,
                            contentDescription = "Choose model and thinking level",
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }
        }

        if (queuedPromptCount > 0) {
            Surface(
                color = cs.secondaryContainer,
                shape = MaterialTheme.shapes.extraSmall,
                modifier = Modifier.testTag("composer_queued_pill"),
            ) {
                Text(
                    text = "$queuedPromptCount queued",
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }

        for (chip in attachments) {
            Surface(
                color = if (chip.kind == "ref") cs.tertiaryContainer else cs.surfaceContainer,
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(1.dp, cs.outlineVariant),
                modifier = Modifier.testTag("attachment_chip_${chip.id}"),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(start = 8.dp),
                ) {
                    Text(
                        text = chip.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (chip.kind == "ref") cs.onTertiaryContainer else cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    IconButton(
                        onClick = { onRemoveAttachment(chip.id) },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Remove ${chip.label}",
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    }
}
