package com.hermes.android.os

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.RemoteViews
import com.hermes.android.MainActivity
import com.hermes.android.R
import org.json.JSONArray
import org.json.JSONObject

/**
 * Tokyo Night Home-Screen Widget (`DiaktorLauncherWidget`):
 * Displays active profile eyebrow, a scrollable list of up to 10 recent sessions,
 * and 1-tap "New chat" and "Voice" buttons.
 *
 * Security invariant: stores only non-sensitive metadata (profile display name, profile id,
 * session id, and truncated session title) — never message content, drafts, or credentials.
 */
class DiaktorLauncherWidget : AppWidgetProvider() {

    data class WidgetSessionItem(
        val sessionId: String,
        val profileName: String,
        val title: String,
    )

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        for (widgetId in appWidgetIds) {
            appWidgetManager.updateAppWidget(widgetId, buildRemoteViews(context, widgetId))
        }
        if (appWidgetIds.isNotEmpty() && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            @Suppress("DEPRECATION")
            appWidgetManager.notifyAppWidgetViewDataChanged(appWidgetIds, R.id.widget_session_list)
        }
    }

    companion object {
        const val MAX_RECENT_SESSIONS = 10

        private const val PREFS_NAME = "diaktor_widget_state"
        private const val KEY_PROFILE_DISPLAY = "profile_display"
        private const val KEY_PROFILE_NAME = "profile_name"
        private const val KEY_SESSION_ID = "session_id"
        private const val KEY_SESSION_TITLE = "session_title"
        private const val KEY_RECENT_SESSIONS_JSON = "recent_sessions_json"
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

        fun sanitizeTitle(rawTitle: String?): String {
            val clean = rawTitle?.replace('\n', ' ')?.replace('\r', ' ')?.trim().orEmpty()
            return clean.ifBlank { "Recent chat" }.take(MAX_STORED_TITLE_LEN)
        }

        fun updateRecent(
            context: Context,
            profileDisplayName: String,
            profileName: String,
            sessionId: String?,
            sessionTitle: String?,
        ) {
            val single = if (!sessionId.isNullOrBlank()) {
                listOf(
                    WidgetSessionItem(
                        sessionId = sessionId,
                        profileName = profileName,
                        title = sanitizeTitle(sessionTitle),
                    )
                )
            } else {
                emptyList()
            }
            updateRecentSessions(
                context = context,
                profileDisplayName = profileDisplayName,
                profileName = profileName,
                sessions = single,
            )
        }

        fun updateRecentSessions(
            context: Context,
            profileDisplayName: String,
            profileName: String,
            sessions: List<WidgetSessionItem>,
        ) {
            val cleanProfile = profileName.trim().take(64).ifBlank { "default" }
            val sanitized = sessions
                .asSequence()
                .filter { it.sessionId.isNotBlank() }
                .distinctBy { it.sessionId }
                .take(MAX_RECENT_SESSIONS)
                .map { item ->
                    WidgetSessionItem(
                        sessionId = item.sessionId.trim().take(128),
                        profileName = item.profileName.trim().take(64).ifBlank { cleanProfile },
                        title = sanitizeTitle(item.title),
                    )
                }
                .toList()

            val jsonArray = JSONArray()
            for (item in sanitized) {
                jsonArray.put(
                    JSONObject().apply {
                        put("id", item.sessionId)
                        put("profile", item.profileName)
                        put("title", item.title)
                    }
                )
            }
            val latest = sanitized.firstOrNull()

            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit()
                .putString(KEY_PROFILE_DISPLAY, profileDisplayName.trim().take(32))
                .putString(KEY_PROFILE_NAME, cleanProfile)
                .putString(KEY_SESSION_ID, latest?.sessionId)
                .putString(KEY_SESSION_TITLE, latest?.title)
                .putString(KEY_RECENT_SESSIONS_JSON, jsonArray.toString())
                .apply()

            runCatching {
                val manager = AppWidgetManager.getInstance(context)
                val ids = manager.getAppWidgetIds(ComponentName(context, DiaktorLauncherWidget::class.java))
                if (ids.isNotEmpty()) {
                    for (id in ids) {
                        manager.updateAppWidget(id, buildRemoteViews(context, id))
                    }
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                        @Suppress("DEPRECATION")
                        manager.notifyAppWidgetViewDataChanged(ids, R.id.widget_session_list)
                    }
                }
            }
        }

        fun loadRecentSessions(context: Context): List<WidgetSessionItem> {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val fallbackProfile = prefs.getString(KEY_PROFILE_NAME, null)?.takeIf { it.isNotBlank() } ?: "default"
            val rawJson = prefs.getString(KEY_RECENT_SESSIONS_JSON, null)
            if (!rawJson.isNullOrBlank()) {
                val parsed = runCatching {
                    val arr = JSONArray(rawJson)
                    buildList(arr.length()) {
                        for (i in 0 until arr.length()) {
                            val obj = arr.optJSONObject(i) ?: continue
                            val id = obj.optString("id").trim()
                            if (id.isEmpty()) continue
                            val profile = obj.optString("profile").trim().ifBlank { fallbackProfile }
                            val title = sanitizeTitle(obj.optString("title"))
                            add(WidgetSessionItem(sessionId = id, profileName = profile, title = title))
                        }
                    }
                }.getOrNull()
                if (parsed != null) {
                    return parsed.take(MAX_RECENT_SESSIONS)
                }
            }
            val legacyId = prefs.getString(KEY_SESSION_ID, null)?.takeIf { it.isNotBlank() } ?: return emptyList()
            val legacyTitle = sanitizeTitle(prefs.getString(KEY_SESSION_TITLE, null))
            return listOf(
                WidgetSessionItem(
                    sessionId = legacyId,
                    profileName = fallbackProfile,
                    title = legacyTitle,
                )
            )
        }

        internal fun buildSessionRowRemoteViews(
            context: Context,
            item: WidgetSessionItem,
        ): RemoteViews {
            val fillInIntent = Intent().apply {
                putExtra(DiaktorLaunchIntents.EXTRA_SESSION_ID, item.sessionId)
                putExtra(DiaktorLaunchIntents.EXTRA_PROFILE_NAME, item.profileName)
                putExtra(DiaktorLaunchIntents.EXTRA_SESSION_TITLE, item.title)
            }
            return RemoteViews(context.packageName, R.layout.widget_diaktor_session_item).apply {
                setTextViewText(R.id.widget_session_row_title, item.title)
                setOnClickFillInIntent(R.id.widget_session_row_root, fillInIntent)
            }
        }

        internal fun buildRemoteViews(
            context: Context,
            widgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID,
        ): RemoteViews {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val profileDisplay = prefs.getString(KEY_PROFILE_DISPLAY, null)
            val profileName = prefs.getString(KEY_PROFILE_NAME, null) ?: "default"
            val sessionId = prefs.getString(KEY_SESSION_ID, null)
            val sessionTitle = prefs.getString(KEY_SESSION_TITLE, null)
            val sessions = loadRecentSessions(context)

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

            val openSessionTemplate = Intent(context, MainActivity::class.java).apply {
                action = DiaktorLaunchIntents.ACTION_OPEN_SESSION
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            val templateFlags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val listTemplatePendingIntent = PendingIntent.getActivity(
                context,
                3104,
                openSessionTemplate,
                templateFlags,
            )

            return RemoteViews(context.packageName, R.layout.widget_diaktor_launcher).apply {
                setTextViewText(R.id.widget_eyebrow, formatEyebrow(profileDisplay))
                setTextViewText(R.id.widget_title, formatSubtitle(sessionTitle))
                setOnClickPendingIntent(R.id.widget_head, pending(3101, headIntent))
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val collectionBuilder = RemoteViews.RemoteCollectionItems.Builder()
                        .setHasStableIds(true)
                        .setViewTypeCount(1)
                    for (item in sessions) {
                        collectionBuilder.addItem(
                            item.sessionId.hashCode().toLong(),
                            buildSessionRowRemoteViews(context, item),
                        )
                    }
                    setRemoteAdapter(R.id.widget_session_list, collectionBuilder.build())
                } else {
                    val serviceIntent = Intent(context, DiaktorWidgetSessionsService::class.java).apply {
                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
                        data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
                    }
                    @Suppress("DEPRECATION")
                    setRemoteAdapter(R.id.widget_session_list, serviceIntent)
                }
                setEmptyView(R.id.widget_session_list, R.id.widget_empty_view)
                setPendingIntentTemplate(R.id.widget_session_list, listTemplatePendingIntent)
                setOnClickPendingIntent(R.id.widget_new_chat, pending(3102, DiaktorLaunchIntents.newChatIntent(context)))
                setOnClickPendingIntent(R.id.widget_voice, pending(3103, DiaktorLaunchIntents.voiceCallIntent(context)))
            }
        }
    }
}
