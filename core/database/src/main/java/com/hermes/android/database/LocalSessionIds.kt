package com.hermes.android.database

import java.util.UUID

/**
 * Distinguishes Diaktor's unsynced offline placeholder session IDs from real Hermes server
 * session IDs.
 *
 * Hermes Agent's unified runtime mints durable server session IDs with the `local-<hex>` prefix
 * (16 to 64 lowercase/uppercase hex characters, e.g. `local-a4943ce9aa07...`), so a bare
 * `startsWith("local-")` check falsely treats real server chats as offline-only placeholders.
 */
object LocalSessionIds {
    const val OFFLINE_PREFIX = "offline-"
    private val HERMES_SERVER_LOCAL_ID = Regex("^local-[0-9a-fA-F]{16,}$")

    fun newOfflineSessionId(): String = "$OFFLINE_PREFIX${UUID.randomUUID().toString().take(12)}"

    fun isOfflinePlaceholder(sessionId: String?): Boolean {
        val id = sessionId?.trim().orEmpty()
        if (id.isEmpty()) return false
        if (id.startsWith(OFFLINE_PREFIX)) return true
        if (!id.startsWith("local-")) return false
        return !HERMES_SERVER_LOCAL_ID.matches(id)
    }
}
