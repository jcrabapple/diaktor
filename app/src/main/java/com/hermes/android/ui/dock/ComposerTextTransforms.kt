package com.hermes.android.ui.dock

/**
 * Pure composer text transforms for phone-friendly editing:
 * - Long-paste detection (`>= 3,000` characters pasted in a single edit) -> collapses to `paste.txt` attachment.
 * - Auto-continuing Markdown lists (`- `, `* `, `- [ ] `, `1. `) on Enter, terminating cleanly on empty list items
 *   and skipping inside fenced code blocks.
 */
object ComposerTextTransforms {
    const val LONG_PASTE_CHAR_THRESHOLD = 3_000

    private val TASK_LIST_REGEX = Regex("""^(\s*)([-*])\s+\[([ xX])]\s*(.*)$""")
    private val BULLET_LIST_REGEX = Regex("""^(\s*)([-*])\s+(.*)$""")
    private val ORDERED_LIST_REGEX = Regex("""^(\s*)(\d+)\.\s+(.*)$""")
    private val CODE_FENCE_REGEX = Regex("""^\s*```""")

    data class LongPasteExtraction(
        val remainingDraft: String,
        val pastedText: String,
    )

    fun detectLongPaste(previous: String, incoming: String): LongPasteExtraction? {
        if (incoming.length - previous.length < LONG_PASTE_CHAR_THRESHOLD) return null

        var prefixLen = 0
        val minLen = minOf(previous.length, incoming.length)
        while (prefixLen < minLen && previous[prefixLen] == incoming[prefixLen]) {
            prefixLen++
        }

        var suffixLen = 0
        val maxSuffix = minLen - prefixLen
        while (
            suffixLen < maxSuffix &&
            previous[previous.length - 1 - suffixLen] == incoming[incoming.length - 1 - suffixLen]
        ) {
            suffixLen++
        }

        val insertedStart = prefixLen
        val insertedEnd = incoming.length - suffixLen
        if (insertedEnd - insertedStart < LONG_PASTE_CHAR_THRESHOLD) return null

        val pasted = incoming.substring(insertedStart, insertedEnd)
        val remaining = incoming.substring(0, insertedStart) + incoming.substring(insertedEnd)
        return LongPasteExtraction(remainingDraft = remaining, pastedText = pasted)
    }

    /**
     * Applies Markdown list auto-continuation when the user presses Enter at the end of the draft.
     * Returns [incoming] unchanged if the edit is not a trailing newline, is inside a fenced code
     * block, or the preceding line is not a list item.
     */
    fun applyMarkdownListAutoContinue(previous: String, incoming: String): String {
        if (incoming.length != previous.length + 1) return incoming
        if (!incoming.endsWith('\n') || !incoming.startsWith(previous)) return incoming
        if (isInsideCodeFence(previous)) return incoming

        val lastNewline = previous.lastIndexOf('\n')
        val lineStart = if (lastNewline < 0) 0 else lastNewline + 1
        val prevLine = previous.substring(lineStart)
        val beforePrevLine = previous.substring(0, lineStart)

        TASK_LIST_REGEX.matchEntire(prevLine)?.let { m ->
            val indent = m.groupValues[1]
            val marker = m.groupValues[2]
            val body = m.groupValues[4]
            return if (body.isBlank()) {
                beforePrevLine
            } else {
                "$incoming$indent$marker [ ] "
            }
        }

        BULLET_LIST_REGEX.matchEntire(prevLine)?.let { m ->
            val indent = m.groupValues[1]
            val marker = m.groupValues[2]
            val body = m.groupValues[3]
            return if (body.isBlank()) {
                beforePrevLine
            } else {
                "$incoming$indent$marker "
            }
        }

        ORDERED_LIST_REGEX.matchEntire(prevLine)?.let { m ->
            val indent = m.groupValues[1]
            val num = m.groupValues[2].toIntOrNull() ?: return incoming
            val body = m.groupValues[3]
            return if (body.isBlank()) {
                beforePrevLine
            } else {
                "$incoming$indent${num + 1}. "
            }
        }

        return incoming
    }

    internal fun isInsideCodeFence(text: String): Boolean {
        var open = false
        for (line in text.lineSequence()) {
            if (CODE_FENCE_REGEX.containsMatchIn(line)) {
                open = !open
            }
        }
        return open
    }
}
