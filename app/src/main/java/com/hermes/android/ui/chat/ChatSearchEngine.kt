package com.hermes.android.ui.chat

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import com.hermes.android.data.repository.ThinkingVerbosity
import com.hermes.android.data.repository.ToolCallVerbosity
import com.hermes.android.database.entity.TimelineItemEntity

enum class ChatSearchTarget {
    CONTENT,
    REASONING,
    TOOL,
}

data class ChatSearchMatch(
    val itemId: String,
    val target: ChatSearchTarget,
    val offset: Int,
)

data class ChatSearchResult(
    val matches: List<ChatSearchMatch>,
    val totalMatches: Int,
    val capped: Boolean,
)

/**
 * Pure in-chat literal search engine (inspired by Hermes Mobile's `ChatSearchController`).
 *
 * Scans visible user/assistant prose, visible reasoning blocks, and collapsed tool headers/summaries
 * without matching hidden raw tool JSON payloads or filtered-out verbosity categories.
 */
object ChatSearchEngine {
    const val MAX_MATCHES = 500

    fun findMatches(
        items: List<TimelineItemEntity>,
        query: String,
        thinkingVerbosity: ThinkingVerbosity = ThinkingVerbosity.SUMMARY,
        toolCallVerbosity: ToolCallVerbosity = ToolCallVerbosity.COMPACT,
    ): ChatSearchResult {
        val needle = query.trim()
        if (needle.isEmpty()) return ChatSearchResult(emptyList(), 0, capped = false)

        val matches = mutableListOf<ChatSearchMatch>()
        var total = 0

        fun scan(itemId: String, text: String, target: ChatSearchTarget) {
            if (text.isEmpty()) return
            var from = 0
            while (true) {
                val hit = text.indexOf(needle, startIndex = from, ignoreCase = true)
                if (hit < 0) break
                total++
                if (matches.size < MAX_MATCHES) {
                    matches.add(ChatSearchMatch(itemId = itemId, target = target, offset = hit))
                }
                from = hit + needle.length
            }
        }

        for (item in items) {
            val isTool = item.itemKind == "tool_call" || item.role == "tool"
            val isReasoning = item.itemKind == "reasoning"
            when {
                isTool -> {
                    if (toolCallVerbosity != ToolCallVerbosity.OFF) {
                        val headerAndSummary = listOfNotNull(
                            item.toolName?.takeIf { it.isNotBlank() },
                            item.toolResultSummary?.takeIf { it.isNotBlank() },
                            if (toolCallVerbosity == ToolCallVerbosity.DETAILED) item.content.takeIf { it.isNotBlank() } else null,
                        ).joinToString("\n")
                        scan(item.itemId, headerAndSummary, ChatSearchTarget.TOOL)
                    }
                }
                isReasoning -> {
                    if (thinkingVerbosity != ThinkingVerbosity.OFF) {
                        scan(item.itemId, item.content, ChatSearchTarget.REASONING)
                    }
                }
                item.role == "user" -> {
                    scan(item.itemId, item.content, ChatSearchTarget.CONTENT)
                }
                else -> {
                    val (inlineThink, cleanBody) = splitInlineThinking(item.content)
                    if (!inlineThink.isNullOrBlank() && thinkingVerbosity != ThinkingVerbosity.OFF) {
                        scan(item.itemId, inlineThink, ChatSearchTarget.REASONING)
                    }
                    val proseOnly = HostMediaExtractor.strip(cleanBody)
                    if (proseOnly.isNotBlank()) {
                        scan(item.itemId, proseOnly, ChatSearchTarget.CONTENT)
                    }
                }
            }
        }

        return ChatSearchResult(
            matches = matches,
            totalMatches = total,
            capped = total > MAX_MATCHES,
        )
    }

    /**
     * Wraps cleanly forward or backward through match indices.
     */
    fun navigate(currentIndex: Int, matchCount: Int, forward: Boolean): Int {
        if (matchCount <= 0) return -1
        if (currentIndex !in 0 until matchCount) return if (forward) 0 else matchCount - 1
        return if (forward) {
            (currentIndex + 1) % matchCount
        } else {
            (currentIndex - 1 + matchCount) % matchCount
        }
    }

    /**
     * Overlays search match background highlights onto an existing Markdown [AnnotatedString]
     * without stripping existing bold/italic/code/link spans.
     */
    fun applyHighlight(
        annotated: AnnotatedString,
        query: String,
        highlightBg: Color,
        highlightFg: Color,
    ): AnnotatedString {
        val needle = query.trim()
        if (needle.isEmpty() || annotated.text.isEmpty()) return annotated
        val text = annotated.text
        var firstHit = text.indexOf(needle, startIndex = 0, ignoreCase = true)
        if (firstHit < 0) return annotated

        return buildAnnotatedString {
            append(annotated)
            var idx = firstHit
            while (idx >= 0) {
                addStyle(
                    style = SpanStyle(background = highlightBg, color = highlightFg),
                    start = idx,
                    end = idx + needle.length,
                )
                idx = text.indexOf(needle, startIndex = idx + needle.length, ignoreCase = true)
            }
        }
    }
}
