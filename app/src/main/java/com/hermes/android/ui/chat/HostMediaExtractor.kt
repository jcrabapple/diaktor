package com.hermes.android.ui.chat

import java.util.Locale

enum class HostMediaKind {
    IMAGE,
    PDF,
    AUDIO,
    VIDEO,
    FILE,
}

data class HostMediaDirective(
    val rawMatch: String,
    val path: String,
    val displayName: String,
    val kind: HostMediaKind,
    val mimeType: String,
)

/**
 * Pure parser for Hermes Agent `MEDIA:<path>` and `[label](MEDIA:<path>)` directives.
 *
 * Accepts absolute (`/path/...`) and home-relative (`~/...`) host paths while rejecting relative
 * path traversal (`..`) segments, strips the directives cleanly from Markdown prose, and classifies
 * attachments for inline preview vs tappable export card rendering.
 */
object HostMediaExtractor {
    private val MEDIA_LINK_RE = Regex(
        """!?\[[^\]]*]\(\s*MEDIA:\s*([^)\s]+)\s*\)""",
        RegexOption.IGNORE_CASE,
    )
    private val MEDIA_TAG_RE = Regex(
        """[`"']?MEDIA:\s*(?:"([^"]+)"|'([^']+)'|`([^`]+)`|((?:~|/|[A-Za-z]:[/\\])[^\s`"')]*))[`"']?""",
        RegexOption.IGNORE_CASE,
    )
    private val MULTI_SPACE_RE = Regex("""[ \t]{2,}""")
    private val EXCESS_NEWLINES_RE = Regex("""\n{3,}""")

    private val IMAGE_EXTS = setOf("png", "jpg", "jpeg", "webp", "gif", "bmp")
    private val AUDIO_EXTS = setOf("mp3", "wav", "ogg", "m4a", "aac", "flac", "opus")
    private val VIDEO_EXTS = setOf("mp4", "webm", "mov", "mkv")

    fun extract(text: String): List<HostMediaDirective> {
        if (!text.contains("MEDIA:", ignoreCase = true)) return emptyList()
        val seen = LinkedHashSet<String>()
        val results = mutableListOf<HostMediaDirective>()

        fun addIfValid(rawMatch: String, rawPath: String) {
            val normalized = normalizeHostPath(rawPath) ?: return
            if (!seen.add(normalized)) return
            val name = normalized.substringAfterLast('/').substringAfterLast('\\').ifBlank { "attachment" }
            val ext = name.substringAfterLast('.', missingDelimiterValue = "").lowercase(Locale.ROOT)
            val kind = classifyKind(ext)
            val mime = inferMimeType(ext)
            results.add(
                HostMediaDirective(
                    rawMatch = rawMatch,
                    path = normalized,
                    displayName = name,
                    kind = kind,
                    mimeType = mime,
                )
            )
        }

        for (m in MEDIA_LINK_RE.findAll(text)) {
            addIfValid(m.value, m.groupValues[1])
        }
        val withoutLinks = MEDIA_LINK_RE.replace(text, "")
        for (m in MEDIA_TAG_RE.findAll(withoutLinks)) {
            val rawPath = m.groupValues.drop(1).firstOrNull { it.isNotBlank() } ?: continue
            addIfValid(m.value, rawPath)
        }
        return results
    }

    fun strip(text: String): String {
        if (!text.contains("MEDIA:", ignoreCase = true)) return text
        val step1 = MEDIA_LINK_RE.replace(text) { m ->
            if (normalizeHostPath(m.groupValues[1]) != null) "" else m.value
        }
        val step2 = MEDIA_TAG_RE.replace(step1) { m ->
            val rawPath = m.groupValues.drop(1).firstOrNull { it.isNotBlank() }
            if (rawPath != null && normalizeHostPath(rawPath) != null) "" else m.value
        }
        return step2
            .replace(MULTI_SPACE_RE, " ")
            .replace(EXCESS_NEWLINES_RE, "\n\n")
            .trim()
    }

    /**
     * Validates and normalizes an agent-emitted host path. Allows `/...`, `~/...`, or Windows drive
     * paths while rejecting relative paths, NUL bytes, or `..` traversal components.
     */
    fun normalizeHostPath(raw: String): String? {
        val trimmed = raw.trim().trimEnd('.', ',', ';', ')', ']')
        if (trimmed.isEmpty() || '\u0000' in trimmed || '\n' in trimmed || '\r' in trimmed) return null
        val isAbsoluteOrHome = trimmed.startsWith("/") ||
            trimmed.startsWith("~/") ||
            (trimmed.length >= 3 && trimmed[0].isLetter() && trimmed[1] == ':' && (trimmed[2] == '/' || trimmed[2] == '\\'))
        if (!isAbsoluteOrHome) return null
        val segments = trimmed.replace('\\', '/').split('/')
        if (segments.any { it == ".." }) return null
        return trimmed
    }

    private fun classifyKind(ext: String): HostMediaKind = when {
        ext in IMAGE_EXTS -> HostMediaKind.IMAGE
        ext == "pdf" -> HostMediaKind.PDF
        ext in AUDIO_EXTS -> HostMediaKind.AUDIO
        ext in VIDEO_EXTS -> HostMediaKind.VIDEO
        else -> HostMediaKind.FILE
    }

    fun inferMimeType(ext: String): String = when (ext.lowercase(Locale.ROOT)) {
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "bmp" -> "image/bmp"
        "pdf" -> "application/pdf"
        "mp3" -> "audio/mpeg"
        "wav" -> "audio/wav"
        "ogg", "opus" -> "audio/ogg"
        "m4a", "aac" -> "audio/mp4"
        "mp4" -> "video/mp4"
        "webm" -> "video/webm"
        "csv" -> "text/csv"
        "json" -> "application/json"
        "txt", "md", "log" -> "text/plain"
        "html", "htm" -> "text/html"
        else -> "application/octet-stream"
    }
}
