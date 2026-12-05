package com.hermes.android.os

import android.content.Context
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.hermes.android.R

data class ShortcutSessionCandidate(
    val sessionId: String,
    val title: String,
    val profileName: String,
    val isArchived: Boolean,
    val isHidden: Boolean,
    val lastActiveAt: Long,
)

/**
 * Publishes up to 3 recent non-archived sessions as Android dynamic shortcuts (which power both
 * Direct Share in the system share sheet and long-press shortcuts on the launcher icon) and
 * refreshes the home-screen widget with the latest conversation.
 */
object DiaktorShortcuts {
    const val MAX_DYNAMIC_CHAT_SHORTCUTS = 3

    fun selectRecentShortcutSessions(
        sessions: List<ShortcutSessionCandidate>,
        maxCount: Int = MAX_DYNAMIC_CHAT_SHORTCUTS,
    ): List<ShortcutSessionCandidate> =
        sessions
            .asSequence()
            .filter { !it.isArchived && !it.isHidden }
            .filter {
                it.sessionId.isNotBlank() &&
                    !com.hermes.android.database.LocalSessionIds.isOfflinePlaceholder(it.sessionId)
            }
            .sortedByDescending { it.lastActiveAt }
            .distinctBy { it.sessionId }
            .take(maxCount)
            .toList()

    fun sanitizeShortcutLabel(rawTitle: String, maxLen: Int, fallback: String = "Recent chat"): String {
        val cleaned = rawTitle.replace('\n', ' ').replace('\r', ' ').trim()
        return (cleaned.ifBlank { fallback }).take(maxLen)
    }

    fun publishRecentChats(
        context: Context,
        profileDisplayName: String,
        profileName: String,
        sessions: List<ShortcutSessionCandidate>,
    ) {
        val widgetSessions = selectRecentShortcutSessions(
            sessions = sessions,
            maxCount = DiaktorLauncherWidget.MAX_RECENT_SESSIONS,
        )
        DiaktorLauncherWidget.updateRecentSessions(
            context = context,
            profileDisplayName = profileDisplayName,
            profileName = profileName,
            sessions = widgetSessions.map { session ->
                DiaktorLauncherWidget.WidgetSessionItem(
                    sessionId = session.sessionId,
                    profileName = session.profileName,
                    title = session.title,
                )
            },
        )

        val recent = widgetSessions.take(MAX_DYNAMIC_CHAT_SHORTCUTS)
        runCatching {
            val icon = IconCompat.createWithResource(context, R.mipmap.ic_launcher)
            val shortcuts = recent.mapIndexed { index, session ->
                val shortLabel = sanitizeShortcutLabel(session.title, maxLen = 25)
                val longLabel = sanitizeShortcutLabel(session.title, maxLen = 60)
                ShortcutInfoCompat.Builder(context, "chat:${session.sessionId}")
                    .setShortLabel(shortLabel)
                    .setLongLabel(longLabel)
                    .setIcon(icon)
                    .setRank(index)
                    .setCategories(setOf(DiaktorLaunchIntents.SHARE_TARGET_CATEGORY))
                    .setLongLived(true)
                    .setIntent(
                        DiaktorLaunchIntents.openSessionIntent(
                            context = context,
                            sessionId = session.sessionId,
                            profileName = session.profileName,
                            sessionTitle = longLabel,
                        )
                    )
                    .build()
            }
            ShortcutManagerCompat.setDynamicShortcuts(context, shortcuts)
        }
    }
}
