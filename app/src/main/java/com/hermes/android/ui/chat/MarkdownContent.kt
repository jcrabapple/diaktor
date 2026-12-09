package com.hermes.android.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.hermes.android.ui.theme.LocalReadingPreferences
import kotlinx.coroutines.launch
import com.hermes.android.ui.components.DiaktorHaptics
import com.hermes.android.ui.components.LocalDiaktorHapticsEnabled
import com.hermes.android.ui.theme.HermesMono
import java.util.Locale
import kotlinx.coroutines.delay

data class BulletListItem(
    val text: String,
    val indentLevel: Int = 0,
    val checked: Boolean? = null,
)

sealed interface MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock
    data class Paragraph(val text: String) : MarkdownBlock
    data class CodeBlock(val language: String, val code: String) : MarkdownBlock
    data class BulletList(val items: List<BulletListItem>) : MarkdownBlock
    data class NumberedList(val items: List<Pair<String, String>>) : MarkdownBlock
    data class Blockquote(val text: String) : MarkdownBlock
    data class Table(val headers: List<String>, val rows: List<List<String>>) : MarkdownBlock
    data class MathBlock(val tex: String) : MarkdownBlock
    data class RichPreview(val kind: RichPreviewKind, val title: String, val source: String) : MarkdownBlock
    data object Divider : MarkdownBlock
}

private val CLOSED_THINK_RE = Regex(
    """<think[^>]*>(.*?)</think>""",
    setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
)
private val TABLE_SEPARATOR_RE = Regex("""^\|?(\s*:?-{2,}:?\s*\|)+\s*:?-{2,}:?\s*\|?$""")

/**
 * Extracts `<think>...</think>` blocks (including an in-progress unclosed `<think>...` block during
 * live streaming) so internal reasoning renders inside the Reasoning disclosure rather than raw XML.
 */
fun splitInlineThinking(raw: String): Pair<String?, String> {
    val thinkParts = CLOSED_THINK_RE.findAll(raw).map { it.groupValues[1].trim() }.filter { it.isNotEmpty() }.toMutableList()
    var cleaned = CLOSED_THINK_RE.replace(raw, "")

    // Handle an open `<think>` tag that hasn't closed yet while streaming.
    val openIdx = cleaned.indexOf("<think", ignoreCase = true)
    if (openIdx >= 0) {
        val closeAngle = cleaned.indexOf('>', openIdx)
        val openBody = if (closeAngle >= 0) cleaned.substring(closeAngle + 1).trim() else ""
        if (openBody.isNotEmpty()) {
            thinkParts.add(openBody)
        }
        cleaned = cleaned.substring(0, openIdx)
    }

    val combinedThink = thinkParts.joinToString("\n\n").ifBlank { null }
    return combinedThink to cleaned.trim()
}

private val HEADING_RE = Regex("""^(#{1,6})\s+(.+?)\s*#*$""")
private val BULLET_RE = Regex("""^(\s*)[-*+]\s+(.*)$""")
private val TASK_PREFIX_RE = Regex("""^\[([ xX])]\s+(.*)$""")
private val NUMBERED_RE = Regex("""^\s*(\d+[.)])\s+(.+)$""")
private val HR_RE = Regex("""^([-*_])(?:\s*\1){2,}$""")

private val PREVIEW_OPEN_RE = Regex("""^:{2,3}preview(?:\[([^\]]*)]|\s+(.*))?$""", RegexOption.IGNORE_CASE)
private val PREVIEW_CLOSE_RE = Regex("""^:{2,3}$""")

fun parseMarkdownBlocks(source: String): List<MarkdownBlock> {
    if (source.isBlank()) return emptyList()
    val lines = source.replace("\r\n", "\n").split('\n')
    val blocks = mutableListOf<MarkdownBlock>()
    var i = 0

    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trim()

        if (trimmed.isEmpty()) {
            i++
            continue
        }

        // 0a. Inline `::preview` / `:::preview` widget blocks
        val previewOpen = PREVIEW_OPEN_RE.matchEntire(trimmed)
        if (previewOpen != null) {
            val title = (previewOpen.groupValues[1].ifBlank { previewOpen.groupValues[2] }).trim()
            val bodyLines = mutableListOf<String>()
            i++
            while (i < lines.size && !PREVIEW_CLOSE_RE.matches(lines[i].trim())) {
                bodyLines.add(lines[i])
                i++
            }
            if (i < lines.size) i++
            blocks.add(
                MarkdownBlock.RichPreview(
                    kind = RichPreviewKind.PREVIEW,
                    title = title.ifBlank { "Preview" },
                    source = bodyLines.joinToString("\n"),
                )
            )
            continue
        }

        // 0b. Display math block (`$$...$$` or `\[...\]`)
        if (trimmed.startsWith("$$") || trimmed.startsWith("\\[")) {
            val isDollar = trimmed.startsWith("$$")
            val openDelim = if (isDollar) "$$" else "\\["
            val closeDelim = if (isDollar) "$$" else "\\]"
            val rest = trimmed.removePrefix(openDelim)
            if (rest.endsWith(closeDelim) && rest.length >= closeDelim.length && rest.removeSuffix(closeDelim).isNotBlank()) {
                blocks.add(MarkdownBlock.MathBlock(rest.removeSuffix(closeDelim).trim()))
                i++
                continue
            }
            val mathLines = mutableListOf<String>()
            if (rest.isNotBlank()) mathLines.add(rest)
            i++
            while (i < lines.size) {
                val curTrim = lines[i].trim()
                if (curTrim == closeDelim) {
                    i++
                    break
                }
                if (curTrim.endsWith(closeDelim)) {
                    mathLines.add(curTrim.removeSuffix(closeDelim))
                    i++
                    break
                }
                mathLines.add(lines[i])
                i++
            }
            val texBody = mathLines.joinToString("\n").trim()
            if (texBody.isNotEmpty()) {
                blocks.add(MarkdownBlock.MathBlock(texBody))
                continue
            }
        }

        // 1. Fenced code block (```lang ... ``` or ~~~lang ... ~~~)
        if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
            val fence = if (trimmed.startsWith("```")) "```" else "~~~"
            val lang = trimmed.removePrefix(fence).trim().substringBefore(' ')
            val codeLines = mutableListOf<String>()
            i++
            while (i < lines.size && !lines[i].trim().startsWith(fence)) {
                codeLines.add(lines[i])
                i++
            }
            if (i < lines.size) i++ // consume closing fence
            val body = codeLines.joinToString("\n")
            val langLower = lang.lowercase()
            val previewKind = when {
                langLower == "mermaid" -> RichPreviewKind.MERMAID
                langLower == "svg" || (langLower == "xml" && body.trimStart().startsWith("<svg", ignoreCase = true)) -> RichPreviewKind.SVG
                langLower == "preview" -> RichPreviewKind.PREVIEW
                langLower == "html" && (body.contains("<html", ignoreCase = true) || body.contains("<body", ignoreCase = true) || body.contains("<div", ignoreCase = true) || body.contains("<table", ignoreCase = true) || body.contains("<svg", ignoreCase = true)) -> RichPreviewKind.HTML
                else -> null
            }
            if (previewKind != null) {
                blocks.add(MarkdownBlock.RichPreview(kind = previewKind, title = previewKind.label, source = body))
            } else {
                blocks.add(MarkdownBlock.CodeBlock(language = lang, code = body))
            }
            continue
        }

        // 2. Horizontal rule
        if (HR_RE.matches(trimmed)) {
            blocks.add(MarkdownBlock.Divider)
            i++
            continue
        }

        // 3. ATX Heading (# .. ######)
        val headingMatch = HEADING_RE.matchEntire(trimmed)
        if (headingMatch != null) {
            blocks.add(MarkdownBlock.Heading(headingMatch.groupValues[1].length, headingMatch.groupValues[2].trim()))
            i++
            continue
        }

        // 4. Table (header | row, separator |---|, body rows)
        if (trimmed.contains('|') && i + 1 < lines.size && isTableSeparator(lines[i + 1])) {
            val headers = splitTableRow(trimmed)
            i += 2
            val rows = mutableListOf<List<String>>()
            while (i < lines.size && lines[i].trim().contains('|') && lines[i].trim().isNotEmpty()) {
                rows.add(splitTableRow(lines[i].trim()))
                i++
            }
            blocks.add(MarkdownBlock.Table(headers = headers, rows = rows))
            continue
        }

        // 5. Blockquote
        if (trimmed.startsWith(">")) {
            val quoteLines = mutableListOf<String>()
            while (i < lines.size && lines[i].trim().startsWith(">")) {
                quoteLines.add(lines[i].trim().removePrefix(">").trimStart())
                i++
            }
            blocks.add(MarkdownBlock.Blockquote(quoteLines.joinToString("\n")))
            continue
        }

        // 6. Unordered bullet / task list (preserving nested indentation)
        if (BULLET_RE.matches(line)) {
            val items = mutableListOf<BulletListItem>()
            while (i < lines.size) {
                val m = BULLET_RE.matchEntire(lines[i]) ?: break
                val spaces = m.groupValues[1].replace("\t", "  ").length
                val level = (spaces / 2).coerceIn(0, 3)
                val rawBody = m.groupValues[2].trim()
                val taskMatch = TASK_PREFIX_RE.matchEntire(rawBody)
                if (taskMatch != null) {
                    val isChecked = taskMatch.groupValues[1].equals("x", ignoreCase = true)
                    items.add(BulletListItem(text = taskMatch.groupValues[2].trim(), indentLevel = level, checked = isChecked))
                } else {
                    items.add(BulletListItem(text = rawBody, indentLevel = level, checked = null))
                }
                i++
            }
            blocks.add(MarkdownBlock.BulletList(items))
            continue
        }

        // 7. Numbered list
        if (NUMBERED_RE.matches(line)) {
            val items = mutableListOf<Pair<String, String>>()
            while (i < lines.size) {
                val m = NUMBERED_RE.matchEntire(lines[i]) ?: break
                items.add(m.groupValues[1] to m.groupValues[2])
                i++
            }
            blocks.add(MarkdownBlock.NumberedList(items))
            continue
        }

        // 8. Paragraph (accumulate until blank line or next block opener)
        val paraLines = mutableListOf<String>()
        while (i < lines.size) {
            val cur = lines[i]
            val t = cur.trim()
            if (t.isEmpty() ||
                t.startsWith("```") ||
                t.startsWith("~~~") ||
                t.startsWith("$$") ||
                t.startsWith("\\[") ||
                PREVIEW_OPEN_RE.matches(t) ||
                t.startsWith(">") ||
                HEADING_RE.matches(t) ||
                BULLET_RE.matches(cur) ||
                NUMBERED_RE.matches(cur) ||
                HR_RE.matches(t) ||
                (t.contains('|') && i + 1 < lines.size && isTableSeparator(lines[i + 1]))
            ) {
                break
            }
            paraLines.add(cur)
            i++
        }
        if (paraLines.isNotEmpty()) {
            blocks.add(MarkdownBlock.Paragraph(paraLines.joinToString("\n")))
        } else {
            blocks.add(MarkdownBlock.Paragraph(line))
            i++
        }
    }
    return blocks
}

private fun isTableSeparator(line: String): Boolean {
    val trimmed = line.trim()
    if (!trimmed.contains('-')) return false
    return TABLE_SEPARATOR_RE.matches(trimmed)
}

private fun splitTableRow(row: String): List<String> =
    row.trim().removePrefix("|").removeSuffix("|").split('|').map { it.trim() }

enum class OutlineEntryKind {
    HEADING,
    CODE,
    TABLE,
}

data class MarkdownOutlineEntry(
    val blockIndex: Int,
    val level: Int,
    val title: String,
    val kind: OutlineEntryKind = OutlineEntryKind.HEADING,
)

fun extractMarkdownOutline(blocks: List<MarkdownBlock>): List<MarkdownOutlineEntry> {
    val entries = mutableListOf<MarkdownOutlineEntry>()
    var codeCount = 0
    var tableCount = 0
    blocks.forEachIndexed { index, block ->
        when (block) {
            is MarkdownBlock.Heading -> {
                val clean = block.text.trim()
                if (clean.isNotEmpty()) {
                    entries += MarkdownOutlineEntry(
                        blockIndex = index,
                        level = block.level.coerceIn(1, 6),
                        title = clean,
                        kind = OutlineEntryKind.HEADING,
                    )
                }
            }
            is MarkdownBlock.CodeBlock -> {
                codeCount++
                val lang = block.language.trim().ifBlank { "code" }
                entries += MarkdownOutlineEntry(
                    blockIndex = index,
                    level = 4,
                    title = "Code: $lang (#$codeCount)",
                    kind = OutlineEntryKind.CODE,
                )
            }
            is MarkdownBlock.Table -> {
                tableCount++
                val firstHeader = block.headers.firstOrNull()?.trim().orEmpty()
                val label = if (firstHeader.isNotEmpty()) "Table: $firstHeader" else "Table #$tableCount"
                entries += MarkdownOutlineEntry(
                    blockIndex = index,
                    level = 4,
                    title = label,
                    kind = OutlineEntryKind.TABLE,
                )
            }
            else -> Unit
        }
    }
    return entries
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MarkdownContent(
    text: String,
    onCopyCode: (String) -> Unit,
    modifier: Modifier = Modifier,
    textColor: Color = MaterialTheme.colorScheme.onBackground,
    secondaryTextColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    // Translucent wash keeps Compose's text selection highlight visible underneath inline code!
    inlineCodeBg: Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.09f),
    inlineCodeFg: Color = MaterialTheme.colorScheme.onSurface,
    linkColor: Color = MaterialTheme.colorScheme.primary,
    selectable: Boolean = true,
    searchHighlightQuery: String = "",
    isActiveSearchMatch: Boolean = false,
) {
    val blocks = remember(text) { parseMarkdownBlocks(text) }
    val outline = remember(blocks) { extractMarkdownOutline(blocks) }
    val headingCount = remember(outline) { outline.count { it.kind == OutlineEntryKind.HEADING } }
    val bringIntoViewRequesters = remember(blocks.size) { List(blocks.size) { BringIntoViewRequester() } }
    val coroutineScope = rememberCoroutineScope()
    var outlineExpanded by remember { mutableStateOf(false) }
    val jumpHistory = remember { mutableStateListOf<Int>() }
    var activeOutlineBlock by remember { mutableStateOf<Int?>(null) }
    var focusedBlockIndex by remember { mutableStateOf<Int?>(null) }
    val cs = MaterialTheme.colorScheme
    val reading = LocalReadingPreferences.current.normalized()
    val effectiveFocusedIndex = if (reading.paragraphFocus) {
        focusedBlockIndex?.takeIf { it in blocks.indices }
    } else {
        null
    }
    val bodyFontFamily = reading.bodyFont.toFontFamily()
    val baseBodySizeSp = 15f * reading.textScale
    val bodyLineHeightSp = baseBodySizeSp * reading.lineHeightMultiplier
    val bodyLetterSpacing = if (reading.wideTextSpacing) 0.12.em else 0.15.sp
    val proseWidthModifier = reading.readingWidth.baseMaxDp?.let { baseMax ->
        Modifier.widthIn(max = (baseMax * reading.textScale).dp)
    } ?: Modifier.fillMaxWidth()
    val matchBg = if (isActiveSearchMatch) cs.primary else cs.primary.copy(alpha = 0.28f)
    val matchFg = if (isActiveSearchMatch) cs.onPrimary else textColor

    // Key by styling parameters (not full `text`) so unchanged earlier paragraphs stay cached while streaming.
    val inlineCache = remember(inlineCodeBg, inlineCodeFg, linkColor, searchHighlightQuery, isActiveSearchMatch) {
        android.util.LruCache<String, AnnotatedString>(256)
    }

    fun styledInline(raw: String): AnnotatedString {
        inlineCache.get(raw)?.let { return it }
        val base = buildInlineMarkdown(raw, inlineCodeBg, inlineCodeFg, linkColor)
        val built = if (searchHighlightQuery.isBlank()) {
            base
        } else {
            ChatSearchEngine.applyHighlight(base, searchHighlightQuery, matchBg, matchFg)
        }
        inlineCache.put(raw, built)
        return built
    }

    val body: @Composable () -> Unit = {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(reading.paragraphGapDp.dp),
        ) {
            if (reading.headingNavigation && headingCount >= 2) {
                DisableSelection {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("markdown_outline_bar"),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Surface(
                                color = cs.surfaceContainer,
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, cs.outlineVariant),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable { outlineExpanded = !outlineExpanded }
                                    .testTag("markdown_outline_toggle"),
                            ) {
                                Text(
                                    text = if (outlineExpanded) {
                                        "Hide outline (${outline.size})"
                                    } else {
                                        "Jump to section (${outline.size})"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cs.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                )
                            }
                            if (jumpHistory.isNotEmpty()) {
                                Surface(
                                    color = cs.surfaceContainerHigh,
                                    shape = RoundedCornerShape(999.dp),
                                    border = BorderStroke(1.dp, cs.outlineVariant),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .clickable {
                                            val prev = jumpHistory.removeAt(jumpHistory.lastIndex)
                                            activeOutlineBlock = prev
                                            if (prev in bringIntoViewRequesters.indices) {
                                                coroutineScope.launch {
                                                    bringIntoViewRequesters[prev].bringIntoView()
                                                }
                                            }
                                        }
                                        .testTag("markdown_outline_back"),
                                ) {
                                    Text(
                                        text = "Back",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = linkColor,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    )
                                }
                            }
                        }
                        if (outlineExpanded) {
                            Surface(
                                color = cs.surfaceContainerLow,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, cs.outlineVariant),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("markdown_outline_list"),
                            ) {
                                Column(
                                    modifier = Modifier.padding(vertical = 6.dp, horizontal = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    for (entry in outline) {
                                        val indentDp = ((entry.level - 1).coerceIn(0, 3) * 10).dp
                                        val isCurrent = activeOutlineBlock == entry.blockIndex
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(if (isCurrent) cs.primaryContainer.copy(alpha = 0.4f) else Color.Transparent)
                                                .clickable {
                                                    val previous = activeOutlineBlock ?: 0
                                                    if (previous != entry.blockIndex) {
                                                        jumpHistory.add(previous)
                                                    }
                                                    activeOutlineBlock = entry.blockIndex
                                                    outlineExpanded = false
                                                    if (entry.blockIndex in bringIntoViewRequesters.indices) {
                                                        coroutineScope.launch {
                                                            bringIntoViewRequesters[entry.blockIndex].bringIntoView()
                                                        }
                                                    }
                                                }
                                                .padding(start = 6.dp + indentDp, end = 8.dp, top = 5.dp, bottom = 5.dp)
                                                .testTag("markdown_outline_item_${entry.blockIndex}"),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = entry.title,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = if (isCurrent) cs.primary else cs.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (reading.paragraphFocus && blocks.size >= 2) {
                DisableSelection {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("markdown_paragraph_focus_bar"),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val currentIdx = effectiveFocusedIndex
                        if (currentIdx == null) {
                            Text(
                                text = "Paragraph focus: tap any block to focus",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant,
                            )
                        } else {
                            Surface(
                                color = cs.surfaceContainer,
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, cs.outlineVariant),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable(enabled = currentIdx > 0) {
                                        val prev = (currentIdx - 1).coerceAtLeast(0)
                                        focusedBlockIndex = prev
                                        coroutineScope.launch { bringIntoViewRequesters[prev].bringIntoView() }
                                    }
                                    .testTag("markdown_focus_prev"),
                            ) {
                                Text(
                                    text = "Prev",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (currentIdx > 0) cs.onSurface else cs.onSurfaceVariant.copy(alpha = 0.45f),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                            Text(
                                text = "${currentIdx + 1}/${blocks.size}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = HermesMono),
                                color = cs.primary,
                            )
                            Surface(
                                color = cs.surfaceContainer,
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, cs.outlineVariant),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable(enabled = currentIdx < blocks.lastIndex) {
                                        val next = (currentIdx + 1).coerceAtMost(blocks.lastIndex)
                                        focusedBlockIndex = next
                                        coroutineScope.launch { bringIntoViewRequesters[next].bringIntoView() }
                                    }
                                    .testTag("markdown_focus_next"),
                            ) {
                                Text(
                                    text = "Next",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (currentIdx < blocks.lastIndex) cs.onSurface else cs.onSurfaceVariant.copy(alpha = 0.45f),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                            Surface(
                                color = cs.surfaceContainerHigh,
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable { focusedBlockIndex = null }
                                    .testTag("markdown_focus_clear"),
                            ) {
                                Text(
                                    text = "Clear",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cs.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
            }
            for ((blockIndex, block) in blocks.withIndex()) {
                val isFocused = effectiveFocusedIndex == blockIndex
                val isDimmed = effectiveFocusedIndex != null && !isFocused
                val blockMod = Modifier
                    .fillMaxWidth()
                    .bringIntoViewRequester(bringIntoViewRequesters[blockIndex])
                    .let { base ->
                        if (reading.paragraphFocus && blocks.size >= 2) {
                            base
                                .clip(RoundedCornerShape(8.dp))
                                .then(
                                    if (isFocused) {
                                        Modifier
                                            .background(cs.surfaceContainerLow.copy(alpha = 0.85f))
                                            .padding(horizontal = 8.dp, vertical = 6.dp)
                                            .testTag("markdown_focused_block")
                                    } else {
                                        Modifier
                                    }
                                )
                                .alpha(if (isDimmed) 0.38f else 1f)
                                .clickable {
                                    focusedBlockIndex = if (focusedBlockIndex == blockIndex) null else blockIndex
                                }
                        } else {
                            base
                        }
                    }
                Box(modifier = blockMod) {
                when (block) {
                    is MarkdownBlock.Heading -> {
                        val headingScale = when (block.level) {
                            1 -> 1.35f
                            2 -> 1.18f
                            else -> 1.05f
                        }
                        val style = when (block.level) {
                            1 -> MaterialTheme.typography.titleLarge.copy(
                                fontFamily = bodyFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = (baseBodySizeSp * headingScale).sp,
                                lineHeight = (baseBodySizeSp * headingScale * 1.3f).sp,
                            )
                            2 -> MaterialTheme.typography.titleMedium.copy(
                                fontFamily = bodyFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = (baseBodySizeSp * headingScale).sp,
                                lineHeight = (baseBodySizeSp * headingScale * 1.3f).sp,
                            )
                            else -> MaterialTheme.typography.titleSmall.copy(
                                fontFamily = bodyFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = (baseBodySizeSp * headingScale).sp,
                                lineHeight = (baseBodySizeSp * headingScale * 1.3f).sp,
                            )
                        }
                        val topPad = when (block.level) {
                            1 -> 12.dp
                            2 -> 8.dp
                            else -> 4.dp
                        }
                        Text(
                            text = styledInline(block.text),
                            style = style,
                            color = textColor,
                            modifier = proseWidthModifier.padding(top = topPad),
                        )
                    }
                    is MarkdownBlock.Paragraph -> {
                        Text(
                            text = styledInline(block.text),
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontFamily = bodyFontFamily,
                                fontSize = baseBodySizeSp.sp,
                                lineHeight = bodyLineHeightSp.sp,
                                letterSpacing = bodyLetterSpacing,
                            ),
                            color = textColor,
                            modifier = proseWidthModifier,
                        )
                    }
                    is MarkdownBlock.CodeBlock -> {
                        SyntaxHighlightedCodeCard(
                            language = block.language,
                            code = block.code,
                            onCopy = { onCopyCode(block.code) },
                        )
                    }
                    is MarkdownBlock.BulletList -> {
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            for (item in block.items) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = (item.indentLevel * 14).dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    DisableSelection {
                                        if (item.checked != null) {
                                            Icon(
                                                imageVector = if (item.checked) {
                                                    Icons.Outlined.CheckBox
                                                } else {
                                                    Icons.Outlined.CheckBoxOutlineBlank
                                                },
                                                contentDescription = null,
                                                tint = if (item.checked) linkColor else secondaryTextColor,
                                                modifier = Modifier
                                                    .padding(top = 3.dp, end = 8.dp)
                                                    .size(16.dp),
                                            )
                                        } else {
                                            Box(
                                                modifier = Modifier
                                                    .padding(top = 9.dp, start = 4.dp, end = 10.dp)
                                                    .size(5.dp)
                                                    .clip(CircleShape)
                                                    .background(linkColor),
                                            )
                                        }
                                    }
                                    Text(
                                        text = styledInline(item.text),
                                        style = MaterialTheme.typography.bodyLarge.copy(
                                            fontFamily = bodyFontFamily,
                                            fontSize = baseBodySizeSp.sp,
                                            lineHeight = bodyLineHeightSp.sp,
                                            letterSpacing = bodyLetterSpacing,
                                        ),
                                        color = textColor,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                    is MarkdownBlock.NumberedList -> {
                        Column(
                            modifier = proseWidthModifier,
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            for ((num, item) in block.items) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Text(
                                        text = num,
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontWeight = FontWeight.SemiBold,
                                            fontFamily = HermesMono,
                                            fontSize = (14f * reading.textScale).sp,
                                        ),
                                        color = linkColor,
                                        modifier = Modifier.padding(top = 2.dp, end = 8.dp),
                                    )
                                    Text(
                                        text = styledInline(item),
                                        style = MaterialTheme.typography.bodyLarge.copy(
                                            fontFamily = bodyFontFamily,
                                            fontSize = baseBodySizeSp.sp,
                                            lineHeight = bodyLineHeightSp.sp,
                                            letterSpacing = bodyLetterSpacing,
                                        ),
                                        color = textColor,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                    is MarkdownBlock.Blockquote -> {
                        Row(
                            modifier = proseWidthModifier
                                .height(IntrinsicSize.Min)
                                .clip(RoundedCornerShape(8.dp))
                                .background(cs.surfaceContainerLow.copy(alpha = 0.7f))
                                .padding(vertical = 8.dp, horizontal = 10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(linkColor),
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = styledInline(block.text),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontFamily = bodyFontFamily,
                                    fontStyle = FontStyle.Italic,
                                    fontSize = (14f * reading.textScale).sp,
                                    lineHeight = (14f * reading.textScale * reading.lineHeightMultiplier).sp,
                                    letterSpacing = bodyLetterSpacing,
                                ),
                                color = secondaryTextColor,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    is MarkdownBlock.Table -> {
                        MarkdownTableCard(
                            headers = block.headers,
                            rows = block.rows,
                            inlineCodeBg = inlineCodeBg,
                            inlineCodeFg = inlineCodeFg,
                            linkColor = linkColor,
                            onCopyTable = onCopyCode,
                        )
                    }
                    is MarkdownBlock.MathBlock -> {
                        DisplayMathCard(
                            tex = block.tex,
                            onCopyTex = onCopyCode,
                        )
                    }
                    is MarkdownBlock.RichPreview -> {
                        RichPreviewCard(
                            kind = block.kind,
                            title = block.title,
                            source = block.source,
                            onCopy = onCopyCode,
                        )
                    }
                    MarkdownBlock.Divider -> {
                        HorizontalDivider(
                            thickness = 1.dp,
                            color = cs.outlineVariant,
                            modifier = Modifier.padding(vertical = 4.dp),
                        )
                    }
                }
                }
            }
        }
    }

    if (selectable) {
        SelectionContainer(modifier = modifier.fillMaxWidth()) {
            body()
        }
    } else {
        Box(modifier = modifier.fillMaxWidth()) {
            body()
        }
    }
}

@Composable
private fun SyntaxHighlightedCodeCard(
    language: String,
    code: String,
    onCopy: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val view = LocalView.current
    val hapticsEnabled = LocalDiaktorHapticsEnabled.current
    var copied by remember { mutableStateOf(false) }
    var readerOpen by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1_800L)
            copied = false
        }
    }

    val highlighted = remember(code, language, cs.primary, cs.tertiary, cs.secondary, cs.onSurfaceVariant) {
        highlightCodeSnippet(
            code = code,
            language = language,
            keywordColor = cs.primary,
            stringColor = cs.tertiary,
            numberColor = cs.secondary,
            commentColor = cs.onSurfaceVariant,
        )
    }

    Surface(
        color = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("markdown_code_block"),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Code header bar wrapped in DisableSelection so it never interferes with partial code selection!
            DisableSelection {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(cs.surfaceContainer)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Code,
                            contentDescription = null,
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = language.ifBlank { "code" },
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = HermesMono),
                            color = cs.onSurfaceVariant,
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "Reader",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    DiaktorHaptics.tick(view, hapticsEnabled)
                                    readerOpen = true
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                .testTag("code_block_reader_button"),
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    DiaktorHaptics.tick(view, hapticsEnabled)
                                    onCopy()
                                    copied = true
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                .testTag("code_block_copy_button"),
                        ) {
                            Icon(
                                imageVector = if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                                contentDescription = "Copy code",
                                tint = if (copied) cs.primary else cs.onSurfaceVariant,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = if (copied) "Copied" else "Copy",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (copied) cs.primary else cs.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
            val reading = LocalReadingPreferences.current.normalized()
            val codeFontSizeSp = 12f * reading.textScale * reading.codeTextScale
            val codeLineHeightSp = codeFontSizeSp * 1.6f
            val codeFeatures = if (reading.codeLigatures) "tnum" else "tnum, liga 0, calt 0"
            val codeScrollState = rememberScrollState()
            val scrollMod = if (reading.wrapCodeLines) {
                Modifier.fillMaxWidth()
            } else {
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(codeScrollState)
            }
            Box(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                Box(
                    modifier = scrollMod.padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = highlighted,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = HermesMono,
                            fontSize = codeFontSizeSp.sp,
                            lineHeight = codeLineHeightSp.sp,
                            fontFeatureSettings = codeFeatures,
                        ),
                        softWrap = reading.wrapCodeLines,
                        color = cs.onSurface,
                    )
                }
                if (!reading.wrapCodeLines && codeScrollState.canScrollForward) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .fillMaxHeight()
                            .width(24.dp)
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(Color.Transparent, cs.surfaceContainerHigh),
                                )
                            ),
                    )
                }
            }
        }
    }

    if (readerOpen) {
        Dialog(
            onDismissRequest = { readerOpen = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(
                color = cs.background,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, cs.outlineVariant),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
                    .testTag("code_reader_dialog"),
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(cs.surfaceContainer)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Code Reader · ${language.ifBlank { "code" }}",
                            style = MaterialTheme.typography.titleSmall.copy(fontFamily = HermesMono),
                            color = cs.onSurface,
                        )
                        Text(
                            text = "Close",
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { readerOpen = false }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                .testTag("code_reader_close"),
                        )
                    }
                    HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
                    val modalReading = LocalReadingPreferences.current.normalized()
                    val vScroll = rememberScrollState()
                    val hScroll = rememberScrollState()
                    SelectionContainer(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(vScroll)
                            .horizontalScroll(hScroll)
                            .padding(16.dp),
                    ) {
                        Text(
                            text = highlighted,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontFamily = HermesMono,
                                fontSize = (13f * modalReading.textScale * modalReading.codeTextScale).sp,
                                lineHeight = (20f * modalReading.textScale * modalReading.codeTextScale).sp,
                                fontFeatureSettings = if (modalReading.codeLigatures) "tnum" else "tnum, liga 0, calt 0",
                            ),
                            color = cs.onSurface,
                        )
                    }
                }
            }
        }
    }
}

fun formatMarkdownTable(headers: List<String>, rows: List<List<String>>): String = buildString {
    if (headers.isEmpty()) return@buildString
    append("| ").append(headers.joinToString(" | ")).append(" |\n")
    append("| ").append(headers.joinToString(" | ") { "---" }).append(" |\n")
    for (row in rows) {
        val padded = List(headers.size) { idx -> row.getOrElse(idx) { "" } }
        append("| ").append(padded.joinToString(" | ")).append(" |\n")
    }
}.trimEnd()

@Composable
private fun MarkdownTableCard(
    headers: List<String>,
    rows: List<List<String>>,
    inlineCodeBg: Color,
    inlineCodeFg: Color,
    linkColor: Color,
    onCopyTable: (String) -> Unit = {},
) {
    val cs = MaterialTheme.colorScheme
    val view = LocalView.current
    val hapticsEnabled = LocalDiaktorHapticsEnabled.current
    val reading = LocalReadingPreferences.current.normalized()
    var copied by remember { mutableStateOf(false) }
    var readerOpen by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1_800L)
            copied = false
        }
    }

    val colWidths = remember(headers, rows, reading.textScale) {
        headers.indices.map { colIdx ->
            val maxChars = maxOf(
                headers.getOrElse(colIdx) { "" }.length,
                rows.maxOfOrNull { it.getOrElse(colIdx) { "" }.length } ?: 0,
            )
            ((maxChars * 7.5f + 24f) * reading.textScale.coerceAtLeast(1f)).coerceIn(72f, 240f).dp
        }
    }
    val styledHeaders = remember(headers, inlineCodeBg, inlineCodeFg, linkColor) {
        headers.map { buildInlineMarkdown(it, inlineCodeBg, inlineCodeFg, linkColor) }
    }
    val styledRows = remember(rows, headers.size, inlineCodeBg, inlineCodeFg, linkColor) {
        rows.map { row ->
            List(headers.size) { colIdx ->
                buildInlineMarkdown(row.getOrElse(colIdx) { "" }, inlineCodeBg, inlineCodeFg, linkColor)
            }
        }
    }
    val tableScrollState = rememberScrollState()
    val pinFirst = reading.tablePinnedFirstColumn && headers.size >= 2
    val bodyFontFamily = reading.bodyFont.toFontFamily()

    @Composable
    fun TableGrid(scrollState: androidx.compose.foundation.ScrollState) {
        if (pinFirst) {
            Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                // Pinned first column
                Column(modifier = Modifier.width(colWidths[0])) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(cs.surfaceContainer)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = styledHeaders[0],
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFamily = bodyFontFamily,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = cs.onSurface,
                        )
                    }
                    styledRows.forEachIndexed { rowIdx, row ->
                        if (reading.tableRowLines) {
                            HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (reading.tableStripedRows && rowIdx % 2 == 1) cs.surfaceContainerLowest.copy(alpha = 0.45f)
                                    else Color.Transparent
                                )
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                        ) {
                            Text(
                                text = row[0],
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = bodyFontFamily,
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = cs.onSurface,
                            )
                        }
                    }
                }
                VerticalDivider(thickness = 1.dp, color = cs.outlineVariant)
                // Horizontally scrollable remaining columns
                Box(modifier = Modifier.weight(1f).height(IntrinsicSize.Min)) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(scrollState),
                    ) {
                        Row(
                            modifier = Modifier
                                .background(cs.surfaceContainer)
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            for (colIdx in 1 until headers.size) {
                                Text(
                                    text = styledHeaders[colIdx],
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFamily = bodyFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = cs.onSurface,
                                    modifier = Modifier.width(colWidths[colIdx]),
                                )
                            }
                        }
                        styledRows.forEachIndexed { rowIdx, row ->
                            if (reading.tableRowLines) {
                                HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
                            }
                            Row(
                                modifier = Modifier
                                    .background(
                                        if (reading.tableStripedRows && rowIdx % 2 == 1) cs.surfaceContainerLowest.copy(alpha = 0.45f)
                                        else Color.Transparent
                                    )
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                for (colIdx in 1 until headers.size) {
                                    Text(
                                        text = row[colIdx],
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = bodyFontFamily),
                                        color = cs.onSurface,
                                        modifier = Modifier.width(colWidths[colIdx]),
                                    )
                                }
                            }
                        }
                    }
                    if (scrollState.canScrollForward) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .fillMaxHeight()
                                .width(22.dp)
                                .background(
                                    Brush.horizontalGradient(
                                        colors = listOf(Color.Transparent, cs.surfaceContainerLow),
                                    )
                                ),
                        )
                    }
                }
            }
        } else {
            Box(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(scrollState),
                ) {
                    Row(
                        modifier = Modifier
                            .background(cs.surfaceContainer)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        styledHeaders.forEachIndexed { colIdx, h ->
                            Text(
                                text = h,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontFamily = bodyFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = cs.onSurface,
                                modifier = Modifier.width(colWidths[colIdx]),
                            )
                        }
                    }
                    styledRows.forEachIndexed { rowIdx, row ->
                        if (reading.tableRowLines) {
                            HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
                        }
                        Row(
                            modifier = Modifier
                                .background(
                                    if (reading.tableStripedRows && rowIdx % 2 == 1) cs.surfaceContainerLowest.copy(alpha = 0.45f)
                                    else Color.Transparent
                                )
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            for (colIdx in headers.indices) {
                                Text(
                                    text = row[colIdx],
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = bodyFontFamily),
                                    color = cs.onSurface,
                                    modifier = Modifier.width(colWidths[colIdx]),
                                )
                            }
                        }
                    }
                }
                if (scrollState.canScrollForward) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .fillMaxHeight()
                            .width(22.dp)
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(Color.Transparent, cs.surfaceContainerLow),
                                )
                            ),
                    )
                }
            }
        }
    }

    Surface(
        color = cs.surfaceContainerLow,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("markdown_table_card"),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            DisableSelection {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(cs.surfaceContainer)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${rows.size} rows · ${headers.size} cols",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = HermesMono),
                        color = cs.onSurfaceVariant,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Reader",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    DiaktorHaptics.tick(view, hapticsEnabled)
                                    readerOpen = true
                                }
                                .padding(horizontal = 6.dp, vertical = 3.dp)
                                .testTag("table_reader_button"),
                        )
                        Text(
                            text = if (copied) "Copied" else "Copy",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (copied) cs.primary else cs.onSurfaceVariant,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    DiaktorHaptics.tick(view, hapticsEnabled)
                                    onCopyTable(formatMarkdownTable(headers, rows))
                                    copied = true
                                }
                                .padding(horizontal = 6.dp, vertical = 3.dp)
                                .testTag("table_copy_button"),
                        )
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
            }
            TableGrid(tableScrollState)
        }
    }

    if (readerOpen) {
        Dialog(
            onDismissRequest = { readerOpen = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(
                color = cs.background,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, cs.outlineVariant),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
                    .testTag("table_reader_dialog"),
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(cs.surfaceContainer)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Table Reader · ${rows.size} × ${headers.size}",
                            style = MaterialTheme.typography.titleSmall.copy(fontFamily = HermesMono),
                            color = cs.onSurface,
                        )
                        Text(
                            text = "Close",
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { readerOpen = false }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                .testTag("table_reader_close"),
                        )
                    }
                    HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
                    val vScroll = rememberScrollState()
                    val modalHScroll = rememberScrollState()
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(vScroll)
                            .padding(12.dp),
                    ) {
                        TableGrid(modalHScroll)
                    }
                }
            }
        }
    }
}

private val INLINE_TOKEN_RE = Regex(
    """(`[^`]+`)|(\\\([^\n]+?\\\))|(\$(?!\s)[^$\n]+?(?<!\s)\$)|(\*\*\*[^*\n]+\*\*\*)|(\*\*[^*\n]+\*\*)|(__[^_\n]+__)|(\*[^*\n]+\*)|(\b_[^_\n]+_\b)|(~~[^~\n]+~~)|(\[[^\]]+]\((https?://[^)\s]+|[^)\s]+)\))|(https?://[^\s<>()]+)"""
)

fun buildInlineMarkdown(
    text: String,
    inlineCodeBg: Color,
    inlineCodeFg: Color,
    linkColor: Color,
): AnnotatedString = buildAnnotatedString {
    val linkStyles = TextLinkStyles(
        style = SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline),
    )
    var cursor = 0
    for (match in INLINE_TOKEN_RE.findAll(text)) {
        if (match.range.first > cursor) {
            append(text.substring(cursor, match.range.first))
        }
        val token = match.value
        when {
            token.startsWith("`") && token.endsWith("`") && token.length >= 2 -> {
                withStyle(
                    SpanStyle(
                        fontFamily = HermesMono,
                        background = inlineCodeBg,
                        color = inlineCodeFg,
                        fontSize = 13.sp,
                    )
                ) {
                    append(" ${token.substring(1, token.length - 1)} ")
                }
            }
            token.startsWith("\\(") && token.endsWith("\\)") && token.length > 4 -> {
                val tex = token.substring(2, token.length - 2)
                withStyle(
                    SpanStyle(
                        fontFamily = FontFamily.Serif,
                        fontStyle = FontStyle.Italic,
                        background = inlineCodeBg,
                        color = inlineCodeFg,
                    )
                ) {
                    append(" ${TexMathRenderer.renderUnicode(tex)} ")
                }
            }
            token.startsWith("$") && token.endsWith("$") && token.length > 2 -> {
                val inner = token.substring(1, token.length - 1)
                if (TexMathRenderer.isLikelyInlineDollarMath(inner)) {
                    withStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Serif,
                            fontStyle = FontStyle.Italic,
                            background = inlineCodeBg,
                            color = inlineCodeFg,
                        )
                    ) {
                        append(" ${TexMathRenderer.renderUnicode(inner)} ")
                    }
                } else {
                    append(token)
                }
            }
            token.startsWith("***") && token.endsWith("***") && token.length > 6 -> {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic)) {
                    append(token.substring(3, token.length - 3))
                }
            }
            (token.startsWith("**") && token.endsWith("**") && token.length > 4) ||
                (token.startsWith("__") && token.endsWith("__") && token.length > 4) -> {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                    append(token.substring(2, token.length - 2))
                }
            }
            (token.startsWith("*") && token.endsWith("*") && token.length > 2) ||
                (token.startsWith("_") && token.endsWith("_") && token.length > 2) -> {
                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                    append(token.substring(1, token.length - 1))
                }
            }
            token.startsWith("~~") && token.endsWith("~~") && token.length > 4 -> {
                withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) {
                    append(token.substring(2, token.length - 2))
                }
            }
            token.startsWith("[") -> {
                val closeBracket = token.indexOf("](")
                val label = if (closeBracket > 1) token.substring(1, closeBracket) else token
                val url = if (closeBracket > 1 && token.endsWith(")")) {
                    token.substring(closeBracket + 2, token.length - 1)
                } else {
                    ""
                }
                // Only allow safe web/mailto schemes (never intent:, file:, javascript:)
                val safeLink = url.startsWith("http://", ignoreCase = true) ||
                    url.startsWith("https://", ignoreCase = true) ||
                    url.startsWith("mailto:", ignoreCase = true)
                if (safeLink) {
                    withLink(LinkAnnotation.Url(url = url, styles = linkStyles)) {
                        append(label)
                    }
                } else {
                    withStyle(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)) {
                        append(label)
                    }
                }
            }
            token.startsWith("http://", ignoreCase = true) || token.startsWith("https://", ignoreCase = true) -> {
                val cleanUrl = token.trimEnd('.', ',', ';', ')', ']', '!')
                val trailing = token.removePrefix(cleanUrl)
                withLink(LinkAnnotation.Url(url = cleanUrl, styles = linkStyles)) {
                    append(cleanUrl)
                }
                if (trailing.isNotEmpty()) append(trailing)
            }
            else -> append(token)
        }
        cursor = match.range.last + 1
    }
    if (cursor < text.length) {
        append(text.substring(cursor))
    }
}

private val HASH_COMMENT_LANGS = setOf(
    "py", "python", "sh", "bash", "zsh", "fish", "shell", "console",
    "yaml", "yml", "toml", "rb", "ruby", "r", "pl", "perl", "ps1", "powershell",
    "dockerfile", "makefile", "make", "conf", "ini", "env", "dotenv",
    "tf", "hcl", "nix", "elixir", "ex", "exs", "graphql", "gql",
)

private val DASH_COMMENT_LANGS = setOf(
    "sql", "pgsql", "postgres", "postgresql", "sqlite", "mysql",
    "lua", "hs", "haskell", "ada", "vhdl",
)

private val SHELL_FLAG_LANGS = setOf(
    "sh", "bash", "zsh", "fish", "shell", "console", "dockerfile", "makefile",
)

private val CODE_TOKEN_RE = Regex(
    """(#[^\n]*|//[^\n]*|--[^\n]*)|("(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])*')|(--?[a-zA-Z][a-zA-Z0-9_-]*)|(\b(?:fun|val|var|class|object|interface|return|if|else|when|for|while|try|catch|finally|import|package|def|async|await|from|as|with|in|not|and|or|const|let|function|export|true|false|null|None|True|False|sudo|cd|ls|rm|cp|mv|git|docker|curl|grep|xargs|head|tail)\b)|(\b\d+(?:\.\d+)?\b)"""
)

private fun highlightCodeSnippet(
    code: String,
    language: String = "",
    keywordColor: Color,
    stringColor: Color,
    numberColor: Color,
    commentColor: Color,
): AnnotatedString = buildAnnotatedString {
    val normLang = language.trim().lowercase(Locale.US)
    val allowHashComments = normLang in HASH_COMMENT_LANGS || (normLang.isEmpty() && code.trimStart().startsWith("#!"))
    val allowDashComments = normLang in DASH_COMMENT_LANGS
    val allowSlashComments = normLang !in setOf("json", "yaml", "yml", "toml", "ini", "html", "xml", "md", "markdown")
    val allowShellFlags = normLang in SHELL_FLAG_LANGS || normLang.isEmpty()

    var cursor = 0
    for (match in CODE_TOKEN_RE.findAll(code)) {
        if (match.range.first > cursor) {
            append(code.substring(cursor, match.range.first))
        }
        val token = match.value
        val style = when {
            match.groups[1] != null -> {
                val isValidComment = when {
                    token.startsWith("#") -> allowHashComments
                    token.startsWith("--") -> allowDashComments
                    token.startsWith("//") -> allowSlashComments
                    else -> false
                }
                if (isValidComment) SpanStyle(color = commentColor, fontStyle = FontStyle.Italic) else SpanStyle()
            }
            match.groups[2] != null -> SpanStyle(color = stringColor)
            match.groups[3] != null -> if (allowShellFlags) SpanStyle(color = numberColor) else SpanStyle()
            match.groups[4] != null -> SpanStyle(color = keywordColor, fontWeight = FontWeight.SemiBold)
            match.groups[5] != null -> SpanStyle(color = numberColor)
            else -> SpanStyle()
        }
        withStyle(style) { append(token) }
        cursor = match.range.last + 1
    }
    if (cursor < code.length) {
        append(code.substring(cursor))
    }
}
