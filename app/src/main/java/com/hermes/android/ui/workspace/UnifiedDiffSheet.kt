package com.hermes.android.ui.workspace

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.WrapText
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.CloseFullscreen
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hermes.android.ui.theme.LocalHermesColors

enum class DiffLineKind {
    META,
    HUNK_HEADER,
    CONTEXT,
    ADDED,
    REMOVED,
}

data class ParsedDiffLine(
    val kind: DiffLineKind,
    val oldLineNumber: Int?,
    val newLineNumber: Int?,
    val prefix: String,
    val content: String,
)

data class ArtifactItem(
    val id: String,
    val path: String,
    val title: String,
    val unifiedDiff: String?,
    val contentText: String? = null,
)

object UnifiedDiffParser {
    private val HUNK_RE = Regex("""^@@ -(\d+)(?:,\d+)? \+(\d+)(?:,\d+)? @@(.*)$""")

    fun parse(rawDiff: String): List<ParsedDiffLine> {
        if (rawDiff.isBlank()) return emptyList()
        val out = mutableListOf<ParsedDiffLine>()
        var oldNum = 0
        var newNum = 0

        for (line in rawDiff.lines()) {
            when {
                line.startsWith("@@") -> {
                    val m = HUNK_RE.matchEntire(line)
                    if (m != null) {
                        oldNum = m.groupValues[1].toIntOrNull() ?: 1
                        newNum = m.groupValues[2].toIntOrNull() ?: 1
                    }
                    out.add(ParsedDiffLine(DiffLineKind.HUNK_HEADER, null, null, "", line))
                }
                line.startsWith("---") || line.startsWith("+++") || line.startsWith("diff ") || line.startsWith("index ") -> {
                    out.add(ParsedDiffLine(DiffLineKind.META, null, null, "", line))
                }
                line.startsWith("+") -> {
                    out.add(ParsedDiffLine(DiffLineKind.ADDED, null, newNum, "+", line.drop(1)))
                    newNum += 1
                }
                line.startsWith("-") -> {
                    out.add(ParsedDiffLine(DiffLineKind.REMOVED, oldNum, null, "-", line.drop(1)))
                    oldNum += 1
                }
                line.startsWith(" ") -> {
                    out.add(ParsedDiffLine(DiffLineKind.CONTEXT, oldNum, newNum, " ", line.drop(1)))
                    oldNum += 1
                    newNum += 1
                }
                line.isNotEmpty() -> {
                    out.add(ParsedDiffLine(DiffLineKind.CONTEXT, oldNum.takeIf { it > 0 }, newNum.takeIf { it > 0 }, " ", line))
                }
            }
        }
        return out
    }
}

/**
 * Artifacts & Unified Diff Sheet (`docs/DESIGN.md` §8.3):
 * - Half (`50%`) <-> Full (`95%`) height detent toggle.
 * - `52.dp` pinned header with `StartEllipsis` path (filename always visible), `48.dp` Soft Wrap,
 *   `48.dp` Copy, `48.dp` Close.
 * - Dual `tnum` line-number gutter (`32.dp` old | `32.dp` new) at `>= 360.dp` or `softWrap == false`,
 *   collapsing cleanly to a single `32.dp` target line gutter at `< 360.dp` with `softWrap == true`
 *   so code retains `>= 240.dp` width on `320.dp` phones!
 */
fun formatPathStartEllipsis(path: String, maxChars: Int = 34): String {
    if (path.length <= maxChars) return path
    val filename = path.substringAfterLast('/')
    if (filename.length + 2 >= maxChars) return "…${path.takeLast((maxChars - 1).coerceAtLeast(8))}"
    return "…/${path.takeLast((maxChars - 2).coerceAtLeast(filename.length))}"
}

@Composable
fun UnifiedDiffSheet(
    filePath: String,
    rawDiff: String,
    softWrap: Boolean,
    expandedFullHeight: Boolean,
    onToggleSoftWrap: () -> Unit,
    onToggleHeightDetent: () -> Unit,
    onCopy: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current
    val parsedLines = remember(rawDiff) { UnifiedDiffParser.parse(rawDiff) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .testTag("unified_diff_sheet"),
    ) {
        val compactGutter = maxWidth < 360.dp && softWrap

        Surface(
            color = cs.surfaceContainerLow,
            shape = MaterialTheme.shapes.large,
            border = BorderStroke(1.dp, cs.outlineVariant),
            shadowElevation = 4.dp,
            modifier = Modifier.fillMaxSize(),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Pinned 52dp header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .background(cs.surfaceContainer)
                        .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = formatPathStartEllipsis(filePath),
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 6.dp)
                            .testTag("diff_sheet_path"),
                    )

                    IconButton(
                        onClick = onToggleSoftWrap,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("diff_soft_wrap_toggle"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.WrapText,
                            contentDescription = if (softWrap) "Disable soft wrap" else "Enable soft wrap",
                            tint = if (softWrap) cs.primary else cs.onSurfaceVariant,
                        )
                    }

                    IconButton(
                        onClick = onToggleHeightDetent,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("diff_detent_toggle"),
                    ) {
                        Icon(
                            imageVector = if (expandedFullHeight) Icons.Outlined.CloseFullscreen else Icons.Outlined.OpenInFull,
                            contentDescription = if (expandedFullHeight) "Half height" else "Full height",
                            tint = cs.onSurfaceVariant,
                        )
                    }

                    IconButton(
                        onClick = { onCopy(rawDiff) },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("diff_copy_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContentCopy,
                            contentDescription = "Copy diff",
                            tint = cs.onSurfaceVariant,
                        )
                    }

                    IconButton(
                        onClick = onClose,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("diff_close_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Close diff",
                            tint = cs.onSurfaceVariant,
                        )
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)

                val bodyModifier = if (softWrap) {
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                } else {
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                }

                if (parsedLines.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "No diff hunks available.",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = bodyModifier
                            .background(cs.surfaceContainerLowest)
                            .testTag(if (compactGutter) "diff_single_gutter_list" else "diff_dual_gutter_list"),
                    ) {
                        itemsIndexed(parsedLines) { _, line ->
                            val rowBg = when (line.kind) {
                                DiffLineKind.ADDED -> hermesColors.diffAddedBg
                                DiffLineKind.REMOVED -> hermesColors.diffRemovedBg
                                DiffLineKind.HUNK_HEADER -> cs.surfaceContainer
                                else -> Color.Transparent
                            }
                            val textColor = when (line.kind) {
                                DiffLineKind.ADDED -> hermesColors.diffAddedFg
                                DiffLineKind.REMOVED -> hermesColors.diffRemovedFg
                                DiffLineKind.HUNK_HEADER -> cs.primary
                                DiffLineKind.META -> cs.onSurfaceVariant
                                DiffLineKind.CONTEXT -> cs.onSurface
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(rowBg)
                                    .padding(vertical = 2.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                if (compactGutter) {
                                    val singleNum = line.newLineNumber ?: line.oldLineNumber
                                    Text(
                                        text = singleNum?.toString() ?: "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cs.onSurfaceVariant,
                                        modifier = Modifier.width(32.dp),
                                    )
                                } else {
                                    Text(
                                        text = line.oldLineNumber?.toString() ?: "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cs.onSurfaceVariant,
                                        modifier = Modifier.width(32.dp),
                                    )
                                    Text(
                                        text = line.newLineNumber?.toString() ?: "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cs.onSurfaceVariant,
                                        modifier = Modifier.width(32.dp),
                                    )
                                }

                                Text(
                                    text = "${line.prefix}${line.content}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = textColor,
                                    softWrap = softWrap,
                                    maxLines = if (softWrap) Int.MAX_VALUE else 1,
                                    modifier = Modifier.padding(start = 4.dp, end = 6.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
