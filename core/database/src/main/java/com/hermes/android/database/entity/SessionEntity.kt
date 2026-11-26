package com.hermes.android.database.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import com.hermes.android.database.SessionKey
import com.hermes.android.database.security.DatabaseSecretGuard

/**
 * Conversation session scoped to `(serverId, profileName, sessionId)` with monotonic
 * `(replayEpoch, lastSeq)` resume cursor (`WAVE2_ANDROID_SPEC.md` §4.2.4, §4.4).
 */
@Entity(
    tableName = "sessions",
    primaryKeys = ["serverId", "profileName", "sessionId"],
    foreignKeys = [
        ForeignKey(
            entity = ProfileEntity::class,
            parentColumns = ["serverId", "name"],
            childColumns = ["serverId", "profileName"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["serverId", "profileName", "lastActiveAt"]),
        Index(value = ["serverId", "profileName", "isCanonicalBotChat"]),
        Index(value = ["serverId", "profileName", "title"]),
    ],
)
data class SessionEntity(
    val serverId: String,
    val profileName: String,
    val sessionId: String,
    val storedSessionId: String = sessionId,
    val lineageRootId: String? = null,
    val title: String = "",
    val preview: String = "",
    val model: String? = null,
    val source: String? = null,
    val isCanonicalBotChat: Boolean = false,
    val isRunning: Boolean = false,
    val isArchived: Boolean = false,
    val isHidden: Boolean = false,
    val isPinned: Boolean = false,
    val unread: Boolean = false,
    val messageCount: Int = 0,
    val revision: Int = 0,
    val executionGeneration: Int = 0,
    val authorityEpoch: Int = 0,
    val replayEpoch: String? = null,
    val lastSeq: Long = 0L,
    val startedAt: Long = 0L,
    val lastActiveAt: Long = 0L,
) {
    init {
        DatabaseSecretGuard.validateSession(this)
    }

    fun key(): SessionKey = SessionKey(
        serverId = serverId,
        profileName = profileName,
        sessionId = sessionId,
    )
}
