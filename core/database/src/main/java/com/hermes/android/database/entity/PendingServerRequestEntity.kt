package com.hermes.android.database.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import com.hermes.android.database.security.DatabaseSecretGuard

/**
 * Persisted Lane A interactive server request (`approval | clarify | connection`)
 * (`WAVE2_ANDROID_SPEC.md` §4.2.6, `REDCHECK-D1`).
 *
 * Lane B requests (`sudo`, `secret`, `vault.*`) and any credential-bearing payloads are
 * rejected at construction and DAO insert boundaries with [IllegalArgumentException].
 */
@Entity(
    tableName = "pending_server_requests",
    primaryKeys = ["serverId", "requestId"],
    foreignKeys = [
        ForeignKey(
            entity = SessionEntity::class,
            parentColumns = ["serverId", "profileName", "sessionId"],
            childColumns = ["serverId", "profileName", "sessionId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["serverId", "profileName", "sessionId", "status"]),
        Index(value = ["serverId", "status"]),
    ],
)
data class PendingServerRequestEntity(
    val serverId: String,
    val requestId: String,
    val profileName: String,
    val sessionId: String,
    val kind: String,
    val method: String = kind,
    val payloadJson: String,
    val status: String = "pending",
    val executionGeneration: Int? = null,
    val createdAt: Long,
    val updatedAt: Long = createdAt,
) {
    init {
        DatabaseSecretGuard.validatePendingServerRequest(this)
    }
}
