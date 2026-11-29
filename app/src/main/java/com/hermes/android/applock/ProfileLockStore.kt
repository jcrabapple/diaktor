package com.hermes.android.applock

import android.content.Context
import android.content.SharedPreferences

/**
 * Persists an optional text-chat profile lock (`lockedProfileName`).
 * When locked, Diaktor keeps text chats and notification targets pinned to [lockedProfileName]
 * (while still allowing independent Home voice profile calls).
 */
class ProfileLockStore(
    private val prefs: SharedPreferences,
) {
    constructor(context: Context) : this(
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE),
    )

    fun readLockedProfile(): String? =
        prefs.getString(KEY_LOCKED_PROFILE, null)?.trim()?.takeIf { it.isNotBlank() }

    fun setLockedProfile(profileName: String?): Boolean {
        val clean = profileName?.trim()?.takeIf { it.isNotBlank() }
        return prefs.edit().apply {
            if (clean == null) remove(KEY_LOCKED_PROFILE) else putString(KEY_LOCKED_PROFILE, clean)
        }.commit()
    }

    companion object {
        const val FILE_NAME = "diaktor_profile_lock_policy"
        private const val KEY_LOCKED_PROFILE = "locked_profile_name"

        fun isProfileAllowed(context: Context, profileName: String?): Boolean {
            val locked = runCatching { ProfileLockStore(context).readLockedProfile() }
                .getOrElse { return false }
                ?: return true
            if (profileName.isNullOrBlank()) return false
            return locked.equals(profileName.trim(), ignoreCase = true)
        }
    }
}
