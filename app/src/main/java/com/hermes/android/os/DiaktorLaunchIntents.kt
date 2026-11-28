package com.hermes.android.os

import android.content.Context
import android.content.Intent
import com.hermes.android.HermesApplication
import com.hermes.android.MainActivity

/**
 * Canonical launch actions and intent extras shared across Android OS entry points:
 * Share Sheet / Direct Share, Launcher Long-Press Shortcuts, Home-Screen Widget,
 * and Quick Settings Tile.
 */
object DiaktorLaunchIntents {
    const val ACTION_OPEN_SHARED_DRAFT = "com.hermes.android.action.OPEN_SHARED_DRAFT"
    const val ACTION_LAUNCH_NEW_CHAT = "com.hermes.android.action.LAUNCH_NEW_CHAT"
    const val ACTION_OPEN_SESSION = "com.hermes.android.action.OPEN_SESSION"
    const val ACTION_START_VOICE_STAGE = HermesApplication.ACTION_START_VOICE_STAGE

    const val EXTRA_SESSION_ID = "com.hermes.android.extra.SESSION_ID"
    const val EXTRA_PROFILE_NAME = "com.hermes.android.extra.PROFILE_NAME"
    const val EXTRA_SESSION_TITLE = "com.hermes.android.extra.SESSION_TITLE"

    const val SHARE_TARGET_CATEGORY = "com.hermes.android.category.SHARE_CHAT"

    private const val REUSE_TOP_FLAGS =
        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP

    fun newChatIntent(context: Context): Intent =
        Intent(context, MainActivity::class.java).apply {
            action = ACTION_LAUNCH_NEW_CHAT
            addFlags(REUSE_TOP_FLAGS)
        }

    fun voiceCallIntent(context: Context): Intent =
        Intent(context, MainActivity::class.java).apply {
            action = ACTION_START_VOICE_STAGE
            addFlags(REUSE_TOP_FLAGS)
        }

    fun openSessionIntent(
        context: Context,
        sessionId: String,
        profileName: String,
        sessionTitle: String? = null,
    ): Intent =
        Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_SESSION
            putExtra(EXTRA_SESSION_ID, sessionId)
            putExtra(EXTRA_PROFILE_NAME, profileName)
            if (!sessionTitle.isNullOrBlank()) {
                putExtra(EXTRA_SESSION_TITLE, sessionTitle)
            }
            addFlags(REUSE_TOP_FLAGS)
        }

    fun openSharedDraftIntent(context: Context): Intent =
        Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_SHARED_DRAFT
            addFlags(REUSE_TOP_FLAGS)
        }

    /**
     * Returns true only when an initial launch intent in `Activity.onCreate` represents a fresh
     * external launch (not a configuration-change recreation and not a recents-history relaunch).
     */
    fun shouldConsumeInitialLaunchIntent(savedInstanceStatePresent: Boolean, intentFlags: Int): Boolean =
        !savedInstanceStatePresent && (intentFlags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) == 0
}
