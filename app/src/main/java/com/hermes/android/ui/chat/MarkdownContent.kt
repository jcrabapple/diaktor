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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

sealed interface MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock
    data class Paragraph(val text: String) : MarkdownBlock
    data class CodeBlock(val language: String, val code: String) : MarkdownBlock
    data class BulletList(val items: List<String>) : MarkdownBlock
    data class NumberedList(val items: List<Pair<String, String>>) : MarkdownBlock
    data class Blockquote(val text: String) : MarkdownBlock
    data class Table(val headers: List<String>, val rows: List<List<String>>) : MarkdownBlock
    data object Divider : MarkdownBlock
}

/**
 * Extracts `<think>...</think>` blocks if present in raw assistant content so they can be shown
 * inside the collapsible Reasoning disclosure rather than raw XML tags in prose.
 */
fun splitInlineThinking(raw: String): Pair<String?, String> {
    val re = Regex("""<think[^>]*>(.*?)</think>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    val matches = re.findAll(raw).map { it.groupValues[1].trim() }.filter { it.isNotEmpty() }.toList()
    if (matches.isEmpty()) return null to raw
    val cleaned = re.replace(raw, "").trim()
    return matches.joinToString("\n\n") to cleaned
}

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

        // 1. Fenced code block (```lang ... ```)
        if (trimmed.startsWith("```")) {
            val lang = trimmed.removePrefix("```").trim().substringBefore(' ')
            val codeLines = mutableListOf<String>()
            i++
            while (i < lines.size && !lines[i].trim().startsWith("```")) {
                codeLines.add(lines[i])
                i++
            }
            if (i < lines.size) i++ // consume closing fence
            blocks.add(MarkdownBlock.CodeBlock(language = lang, code = codeLines.joinToString("\n")))
            continue
        }

        // 2. Horizontal rule
        if (trimmed.matches(Regex("""^([-*_])\1{2,}$"""))) {
            blocks.add(MarkdownBlock.Divider)
            i++
            continue
        }

        // 3. ATX Heading (# .. ######)
        val headingMatch = Regex("""^(#{1,6})\s+(.+)$""").matchEntire(trimmed)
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

        // 6. Unordered bullet list
        if (trimmed.matches(Regex("""^[-*+]\s+.+$"""))) {
            val items = mutableListOf<String>()
            while (i < lines.size && lines[i].trim().matches(Regex("""^[-*+]\s+.+$"""))) {
                items.add(lines[i].trim().replaceFirst(Regex("""^[-*+]\s+"""), ""))
                i++
            }
            blocks.add(MarkdownBlock.BulletList(items))
            continue
        }

        // 7. Numbered list
        val numRe = Regex("""^(\d+[.)])\s+(.+)$""")
        if (numRe.matches(trimmed)) {
            val items = mutableListOf<Pair<String, String>>()
            while (i < lines.size) {
                val m = numRe.matchEntire(lines[i].trim()) ?: break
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
                t.startsWith(">") ||
                t.matches(Regex("""^#{1,6}\s+.+$""")) ||
                t.matches(Regex("""^[-*+]\s+.+$""")) ||
                numRe.matches(t) ||
                t.matches(Regex("""^([-*_])\1{2,}$""")) ||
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
            // Fallback single line so we never loop infinitely
            blocks.add(MarkdownBlock.Paragraph(line))
            i++
        }
    }
    return blocks
}

private fun isTableSeparator(line: String): Boolean {
    val trimmed = line.trim()
    if (!trimmed.contains('-')) return false
    return trimmed.matches(Regex("""^\|?(\s*:?-{2,}:?\s*\|)+\s*:?-{2,}:?\s*\|?$"""))
}

private fun splitTableRow(row: String): List<String> =
    row.trim().removePrefix("|").removeSuffix("|").split('|').map { it.trim() }

@Composable
fun MarkdownContent(
    text: String,
    onCopyCode: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val blocks = remember(text) { parseMarkdownBlocks(text) }
    val cs = MaterialTheme.colorScheme
    val inlineCodeBg = cs.surfaceContainerHighest
    val inlineCodeFg = cs.onSurface
    val linkColor = cs.primary

    SelectionContainer(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (block in blocks) {
                when (block) {
                    is MarkdownBlock.Heading -> {
                        val style = when (block.level) {
                            1 -> MaterialTheme.typography.titleLarge
                            2 -> MaterialTheme.typography.titleMedium
                            else -> MaterialTheme.typography.titleSmall
                        }
                        Text(
                            text = buildInlineMarkdown(block.text, inlineCodeBg, inlineCodeFg, linkColor),
                            style = style,
                            color = cs.onBackground,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    is MarkdownBlock.Paragraph -> {
                        Text(
                            text = buildInlineMarkdown(block.text, inlineCodeBg, inlineCodeFg, linkColor),
                            style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 24.sp),
                            color = cs.onBackground,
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
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .padding(top = 9.dp, start = 4.dp, end = 10.dp)
                                            .size(5.dp)
                                            .clip(CircleShape)
                                            .background(cs.primary),
                                    )
                                    Text(
                                        text = buildInlineMarkdown(item, inlineCodeBg, inlineCodeFg, linkColor),
                                        style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 23.sp),
                                        color = cs.onBackground,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                    is MarkdownBlock.NumberedList -> {
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            for ((num, item) in block.items) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Text(
                                        text = num,
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontWeight = FontWeight.SemiBold,
                                            fontFamily = FontFamily.Monospace,
                                        ),
                                        color = cs.primary,
                                        modifier = Modifier.padding(top = 2.dp, end = 8.dp),
                                    )
                                    Text(
                                        text = buildInlineMarkdown(item, inlineCodeBg, inlineCodeFg, linkColor),
                                        style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 23.sp),
                                        color = cs.onBackground,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                    is MarkdownBlock.Blockquote -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(cs.surfaceContainerLow)
                                .padding(vertical = 8.dp, horizontal = 10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(24.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(cs.primary),
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = buildInlineMarkdown(block.text, inlineCodeBg, inlineCodeFg, linkColor),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontStyle = FontStyle.Italic,
                                    lineHeight = 22.sp,
                                ),
                                color = cs.onSurfaceVariant,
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

@Composable
private fun SyntaxHighlightedCodeCard(
    language: String,
    code: String,
    onCopy: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1_800L)
            copied = false
        }
    }

    val highlighted = remember(code, language, cs.primary, cs.tertiary, cs.secondary, cs.onSurfaceVariant) {
        highlightCodeSnippet(
            code = code,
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
            // Code header bar: language icon + label on left, 1-tap Copy on right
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
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                        color = cs.onSurfaceVariant,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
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
            HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Text(
                    text = highlighted,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 20.sp,
                    ),
                    color = cs.onSurface,
                )
            }
        }
    }
}

@Composable
private fun MarkdownTableCard(
    headers: List<String>,
    rows: List<List<String>>,
    inlineCodeBg: Color,
    inlineCodeFg: Color,
    linkColor: Color,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        color = cs.surfaceContainerLow,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
        ) {
            Row(
                modifier = Modifier
                    .background(cs.surfaceContainer)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                for (h in headers) {
                    Text(
                        text = buildInlineMarkdown(h, inlineCodeBg, inlineCodeFg, linkColor),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = cs.onSurface,
                        modifier = Modifier.width(120.dp),
                    )
                }
            }
            for (row in rows) {
                HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    for (colIdx in headers.indices) {
                        val cell = row.getOrElse(colIdx) { "" }
                        Text(
                            text = buildInlineMarkdown(cell, inlineCodeBg, inlineCodeFg, linkColor),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurface,
                            modifier = Modifier.width(120.dp),
                        )
                    }
                }
            }
        }
    }
}

private val INLINE_TOKEN_RE = Regex(
    """(`[^`]+`)|(\*\*[^*]+\*\*)|(__[^_]+__)|(\*[^*\n]+\*)|(_[^_\n]+_)|(~~[^~]+~~)|(\[[^\]]+]\([^)]+\))"""
)

fun buildInlineMarkdown(
    text: String,
    inlineCodeBg: Color,
    inlineCodeFg: Color,
    linkColor: Color,
): AnnotatedString = buildAnnotatedString {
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
                        fontFamily = FontFamily.Monospace,
                        background = inlineCodeBg,
                        color = inlineCodeFg,
                        fontSize = 13.sp,
                    )
                ) {
                    append(" ${token.substring(1, token.length - 1)} ")
                }
            }
            (token.startsWith("**") && token.endsWith("**")) || (token.startsWith("__") && token.endsWith("__")) -> {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                    append(token.substring(2, token.length - 2))
                }
            }
            (token.startsWith("*") && token.endsWith("*")) || (token.startsWith("_") && token.endsWith("_")) -> {
                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                    append(token.substring(1, token.length - 1))
                }
            }
            token.startsWith("~~") && token.endsWith("~~") -> {
                withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) {
                    append(token.substring(2, token.length - 2))
                }
            }
            token.startsWith("[") -> {
                val closeBracket = token.indexOf("](")
                val label = if (closeBracket > 1) token.substring(1, closeBracket) else token
                withStyle(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)) {
                    append(label)
                }
            }
            else -> append(token)
        }
        cursor = match.range.last + 1
    }
    if (cursor < text.length) {
        append(text.substring(cursor))
    }
}

private val CODE_TOKEN_RE = Regex(
    """(#[^\n]*|//[^\n]*)|("(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])*')|(--?[a-zA-Z0-9_-]+)|(\b(?:fun|val|var|class|object|interface|return|if|else|when|for|while|try|catch|finally|import|package|def|async|await|from|as|with|in|not|and|or|const|let|function|export|true|false|null|None|True|False|sudo|cd|ls|rm|cp|mv|git|docker|curl|grep|xargs|head|tail)\b)|(\b\d+(?:\.\d+)?\b)"""
)

private fun highlightCodeSnippet(
    code: String,
    keywordColor: Color,
    stringColor: Color,
    numberColor: Color,
    commentColor: Color,
): AnnotatedString = buildAnnotatedString {
    var cursor = 0
    for (match in CODE_TOKEN_RE.findAll(code)) {
        if (match.range.first > cursor) {
            append(code.substring(cursor, match.range.first))
        }
        val style = when {
            match.groups[1] != null -> SpanStyle(color = commentColor, fontStyle = FontStyle.Italic)
            match.groups[2] != null -> SpanStyle(color = stringColor)
            match.groups[3] != null -> SpanStyle(color = numberColor)
            match.groups[4] != null -> SpanStyle(color = keywordColor, fontWeight = FontWeight.SemiBold)
            match.groups[5] != null -> SpanStyle(color = numberColor)
            else -> SpanStyle()
        }
        withStyle(style) { append(match.value) }
        cursor = match.range.last + 1
    }
    if (cursor < code.length) {
        append(code.substring(cursor))
    }
}
