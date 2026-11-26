package com.hermes.android.database

/**
 * Composite identifier for a Hermes session scoped to `(serverId, profileName, sessionId)`.
 *
 * Backend session IDs can repeat across profiles (`WAVE2_ANDROID_SPEC.md` §4.2), so every
 * session-owned entity and in-memory overlay entry is keyed by all three coordinates.
 */
data class SessionKey(
    val serverId: String,
    val profileName: String,
    val sessionId: String,
) {
    init {
        require(serverId.isNotBlank()) { "serverId must not be blank" }
        require(profileName.isNotBlank()) { "profileName must not be blank" }
        require(sessionId.isNotBlank()) { "sessionId must not be blank" }
    }
}
