package com.hermes.android.database.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.hermes.android.database.security.DatabaseSecretGuard

/**
 * Durable outbound idempotent action queue (`prompt.submit | voice.transcript.append`)
 * retried in FIFO order after reconnect + replay (`WAVE2_ANDROID_SPEC.md` §3.4.5, §4.2.7).
 */
@Entity(
    tableName = "pending_outbound_actions",
    foreignKeys = [
        ForeignKey(
            entity = SessionEntity::class,
            parentColumns = ["serverId", "profileName", "sessionId"],
            childColumns = ["serverId", "profileName", "sessionId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["serverId", "status", "createdAt"]),
        Index(value = ["serverId", "profileName", "sessionId"]),
    ],
)
data class PendingOutboundActionEntity(
    @PrimaryKey
    val idempotencyKey: String,
    val serverId: String,
    val profileName: String,
    val sessionId: String,
    val actionType: String,
    val payloadJson: String,
    val attemptCount: Int = 0,
    val status: String = "queued",
    val createdAt: Long,
    val lastAttemptAt: Long? = null,
) {
    init {
        DatabaseSecretGuard.validateOutboundAction(this)
    }
}
