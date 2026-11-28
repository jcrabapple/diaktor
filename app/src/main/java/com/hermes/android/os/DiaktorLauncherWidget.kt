package com.hermes.android.os

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.hermes.android.MainActivity
import com.hermes.android.R

/**
 * Tokyo Night Home-Screen Widget (`DiaktorLauncherWidget`):
 * Displays active profile eyebrow, latest session title ("Continue · ..."),
 * and 1-tap "New chat" and "Voice" buttons.
 *
 * Security invariant: stores only non-sensitive metadata (profile display name, profile id,
 * session id, and truncated session title) — never message content, drafts, or credentials.
 */
class DiaktorLauncherWidget : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val views = buildRemoteViews(context)
        for (widgetId in appWidgetIds) {
            appWidgetManager.updateAppWidget(widgetId, views)
        }
    }

    companion object {
        private const val PREFS_NAME = "diaktor_widget_state"
        private const val KEY_PROFILE_DISPLAY = "profile_display"
        private const val KEY_PROFILE_NAME = "profile_name"
        private const val KEY_SESSION_ID = "session_id"
        private const val KEY_SESSION_TITLE = "session_title"
        private const val MAX_STORED_TITLE_LEN = 80

        fun formatEyebrow(profileDisplayName: String?): String {
            val clean = profileDisplayName?.replace('\n', ' ')?.trim().orEmpty()
            return when {
                clean.isBlank() || clean.equals("default", ignoreCase = true) -> "DIAKTOR"
                else -> "DIAKTOR · ${clean.take(22).uppercase()}"
            }
        }

        fun formatSubtitle(sessionTitle: String?): String {
            val clean = sessionTitle?.replace('\n', ' ')?.trim().orEmpty()
            return if (clean.isBlank()) {
                "Open recent chats"
            } else {
                "Continue · ${clean.take(MAX_STORED_TITLE_LEN)}"
            }
        }

        fun updateRecent(
            context: Context,
            profileDisplayName: String,
            profileName: String,
            sessionId: String?,
            sessionTitle: String?,
        ) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit()
                .putString(KEY_PROFILE_DISPLAY, profileDisplayName.trim().take(32))
                .putString(KEY_PROFILE_NAME, profileName.trim().take(64))
                .putString(KEY_SESSION_ID, sessionId?.takeIf { it.isNotBlank() })
                .putString(
                    KEY_SESSION_TITLE,
                    sessionTitle?.replace('\n', ' ')?.trim()?.take(MAX_STORED_TITLE_LEN)?.takeIf { it.isNotBlank() },
                )
                .apply()

            runCatching {
                val manager = AppWidgetManager.getInstance(context)
                val ids = manager.getAppWidgetIds(ComponentName(context, DiaktorLauncherWidget::class.java))
                if (ids.isNotEmpty()) {
                    val views = buildRemoteViews(context)
                    for (id in ids) {
                        manager.updateAppWidget(id, views)
                    }
                }
            }
        }

        internal fun buildRemoteViews(context: Context): RemoteViews {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val profileDisplay = prefs.getString(KEY_PROFILE_DISPLAY, null)
            val profileName = prefs.getString(KEY_PROFILE_NAME, null) ?: "default"
            val sessionId = prefs.getString(KEY_SESSION_ID, null)
            val sessionTitle = prefs.getString(KEY_SESSION_TITLE, null)

            val headIntent = if (!sessionId.isNullOrBlank()) {
                DiaktorLaunchIntents.openSessionIntent(
                    context = context,
                    sessionId = sessionId,
                    profileName = profileName,
                    sessionTitle = sessionTitle,
                )
            } else {
                Intent(context, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
            }

            fun pending(requestCode: Int, intent: Intent): PendingIntent =
                PendingIntent.getActivity(
                    context,
                    requestCode,
                    intent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )

            return RemoteViews(context.packageName, R.layout.widget_diaktor_launcher).apply {
                setTextViewText(R.id.widget_eyebrow, formatEyebrow(profileDisplay))
                setTextViewText(R.id.widget_title, formatSubtitle(sessionTitle))
                setOnClickPendingIntent(R.id.widget_head, pending(3101, headIntent))
                setOnClickPendingIntent(R.id.widget_new_chat, pending(3102, DiaktorLaunchIntents.newChatIntent(context)))
                setOnClickPendingIntent(R.id.widget_voice, pending(3103, DiaktorLaunchIntents.voiceCallIntent(context)))
            }
        }
    }
}
