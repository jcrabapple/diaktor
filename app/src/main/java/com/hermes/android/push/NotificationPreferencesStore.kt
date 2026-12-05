package com.hermes.android.push

import android.content.Context
import com.hermes.android.data.repository.CronNotificationMode

/**
 * Lightweight SharedPreferences mirror for non-secret notification routing flags so background
 * push receivers (`UnifiedPush` / `FCM`) and `HermesPushProcessor` can filter chat vs. cron alerts
 * synchronously without blocking on DataStore.
 */
object NotificationPreferencesStore {
    private const val PREFS_NAME = "diaktor_notification_routing_v1"
    private const val KEY_CHAT_TURN_END = "notify_chat_turn_end"
    private const val KEY_CRON_MODE = "cron_notification_mode"

    fun isChatTurnEndEnabled(context: Context): Boolean = runCatching {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_CHAT_TURN_END, true)
    }.getOrDefault(true)

    fun setChatTurnEndEnabled(context: Context, enabled: Boolean) {
        runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_CHAT_TURN_END, enabled)
                .apply()
        }
    }

    fun getCronNotificationMode(context: Context): CronNotificationMode = runCatching {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_CRON_MODE, CronNotificationMode.OFF.name)
        raw?.let { CronNotificationMode.valueOf(it) } ?: CronNotificationMode.OFF
    }.getOrDefault(CronNotificationMode.OFF)

    fun setCronNotificationMode(context: Context, mode: CronNotificationMode) {
        runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_CRON_MODE, mode.name)
                .apply()
        }
    }
}
