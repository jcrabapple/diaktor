package com.hermes.android.applock

import android.content.Context
import android.content.SharedPreferences
import java.io.File

data class AppLockSettings(
    val enabled: Boolean = false,
    val timeoutMs: Long = AppLockPolicy.DEFAULT_TIMEOUT_MS,
)

/**
 * Security policy store (never credentials). Separate from UI preferences so read errors fail
 * closed and a synchronous [SharedPreferences.Editor.commit] precedes any UI acknowledgement.
 */
class AppLockStore(
    private val prefs: SharedPreferences,
    private val previouslyStored: Boolean = false,
) {
    constructor(context: Context) : this(
        prefs = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE),
        previouslyStored =
            File(context.applicationInfo.dataDir, "shared_prefs/$FILE_NAME.xml").exists() ||
                File(context.applicationInfo.dataDir, "shared_prefs/$FILE_NAME.xml.bak").exists(),
    )

    fun read(): AppLockSettings =
        try {
            AppLockSettings(
                // Android can turn malformed preference XML into an empty map without throwing.
                // Fail closed if the preference file previously existed but lost KEY_ENABLED.
                enabled = if (previouslyStored && !prefs.contains(KEY_ENABLED)) {
                    true
                } else {
                    prefs.getBoolean(KEY_ENABLED, false)
                },
                timeoutMs = prefs.getLong(KEY_TIMEOUT, AppLockPolicy.DEFAULT_TIMEOUT_MS)
                    .takeIf { it in AppLockPolicy.TIMEOUTS }
                    ?: AppLockPolicy.DEFAULT_TIMEOUT_MS,
            )
        } catch (_: Exception) {
            AppLockSettings(enabled = true)
        }

    fun save(settings: AppLockSettings): Boolean {
        val previous = read()
        val committed = runCatching { commit(settings) }.getOrDefault(false)
        if (!committed) {
            // commit() returning false may still mutate the in-memory SharedPreferences map.
            // Roll back so stale notification receivers cannot observe a failed write.
            runCatching { commit(previous) }
        }
        return committed
    }

    private fun commit(settings: AppLockSettings): Boolean =
        prefs
            .edit()
            .putBoolean(KEY_ENABLED, settings.enabled)
            .putLong(KEY_TIMEOUT, settings.timeoutMs)
            .commit()

    companion object {
        const val FILE_NAME = "diaktor_app_lock_policy"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_TIMEOUT = "background_timeout_ms"

        /**
         * Stale notification PendingIntents must never bypass an enabled App Lock, even after
         * process death or failed reads (fails closed on exception).
         */
        fun blocksNotificationReplies(context: Context): Boolean =
            try {
                AppLockStore(context).read().enabled
            } catch (_: Exception) {
                true
            }
    }
}
