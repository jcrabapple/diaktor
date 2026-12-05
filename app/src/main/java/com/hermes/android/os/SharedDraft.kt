package com.hermes.android.os

import java.io.File
import java.util.Locale

data class SharedAttachment(
    val localPath: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
) {
    val isImage: Boolean
        get() {
            val lower = mimeType.lowercase(Locale.ROOT)
            return lower in IMAGE_MIMES || (lower.startsWith("image/") && lower != "image/svg+xml")
        }

    val chipKind: String
        get() = when {
            isImage -> "image"
            mimeType.equals("application/pdf", ignoreCase = true) ||
                displayName.endsWith(".pdf", ignoreCase = true) -> "pdf"
            else -> "file"
        }

    companion object {
        val IMAGE_MIMES: Set<String> = setOf(
            "image/jpeg",
            "image/jpg",
            "image/png",
            "image/gif",
            "image/webp",
            "image/heic",
            "image/heif",
            "image/avif",
            "image/bmp",
        )
    }
}

data class SharedDraft(
    val text: String,
    val attachments: List<SharedAttachment>,
    val targetSessionId: String? = null,
    val targetProfileName: String? = null,
    val targetSessionTitle: String? = null,
) {
    val isEmpty: Boolean get() = text.isBlank() && attachments.isEmpty()
}

/**
 * Pure extraction, sanitization, and merging helpers for Android Share Sheet payloads.
 */
object SharePayloadExtractor {
    const val MAX_ATTACHMENT_BYTES: Long = 16L * 1024L * 1024L
    const val MAX_SHARED_FILES: Int = 10
    const val STALE_CACHE_TTL_MS: Long = 3L * 24L * 60L * 60L * 1000L

    /**
     * Combines `EXTRA_SUBJECT` and `EXTRA_TEXT` from Android share intents cleanly.
     * Browsers commonly place the page title in `EXTRA_SUBJECT` and the link (or title+link)
     * in `EXTRA_TEXT`; we preserve both unless one already contains the other.
     */
    fun combineSharedText(subject: CharSequence?, text: CharSequence?): String {
        val parts = listOfNotNull(
            subject?.toString()?.trim()?.takeIf { it.isNotEmpty() },
            text?.toString()?.trim()?.takeIf { it.isNotEmpty() },
        ).distinct()
        if (parts.isEmpty()) return ""
        if (parts.size == 2) {
            if (parts[1].contains(parts[0], ignoreCase = false)) return parts[1]
            if (parts[0].contains(parts[1], ignoreCase = false)) return parts[0]
        }
        return parts.joinToString("\n")
    }

    /**
     * Produces a safe leaf filename with no path traversal segments or control characters.
     */
    fun sanitizeFileName(rawName: String?, fallback: String = "shared_file"): String {
        val stripped = rawName
            ?.replace('\\', '/')
            ?.substringAfterLast('/')
            ?.replace('\u0000', '_')
            ?.replace("..", "_")
            ?.trim()
            ?.take(120)
            .orEmpty()
        return stripped.ifBlank { fallback }
    }

    /**
     * Merges incoming shared text with any existing unsent composer draft without clobbering it.
     */
    fun mergeDraftText(existingDraft: String, sharedText: String): String {
        val cleanExisting = existingDraft.trimEnd()
        val cleanShared = sharedText.trim()
        return when {
            cleanShared.isEmpty() -> existingDraft
            cleanExisting.isBlank() -> cleanShared
            cleanExisting.contains(cleanShared) -> existingDraft
            else -> "$cleanExisting\n\n$cleanShared"
        }
    }

    fun pruneStaleCacheFiles(sharedDir: File, nowMs: Long = System.currentTimeMillis()) {
        val files = sharedDir.listFiles() ?: return
        for (file in files) {
            if (file.isFile && (nowMs - file.lastModified()) > STALE_CACHE_TTL_MS) {
                runCatching { file.delete() }
            }
        }
    }

    /**
     * Enforces the exported ShareActivity trust boundary: only `content://` URIs whose authority
     * does not belong to our own package are allowed, preventing third-party apps from coercing
     * Diaktor into reading its own private files, databases, or shared preferences.
     */
    fun isSafeExternalShareUri(scheme: String?, authority: String?, ownPackageName: String): Boolean {
        if (!scheme.equals("content", ignoreCase = true)) return false
        val auth = authority?.trim().orEmpty()
        if (auth.isEmpty()) return false
        val own = ownPackageName.trim()
        if (own.isNotEmpty() && (auth.equals(own, ignoreCase = true) || auth.startsWith("$own.", ignoreCase = true))) {
            return false
        }
        return true
    }
}
