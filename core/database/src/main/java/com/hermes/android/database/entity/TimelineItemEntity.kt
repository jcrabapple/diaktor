package com.hermes.android.database.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import com.hermes.android.database.security.DatabaseSecretGuard

/**
 * Committed (or lifecycle-checkpointed) unified text + voice + tool timeline entry
 * (`WAVE2_ANDROID_SPEC.md` §4.2.5, §4.3).
 *
 * Live `message.delta` / `reasoning.delta` / `tool.progress` chunks reside in
 * `LiveTimelineOverlay` (`StateFlow`) and are only persisted on `message.interim`,
 * `message.complete`, `tool.complete`, `voice.transcript.append` ack, or `onLifecyclePause`.
 */
@Entity(
    tableName = "timeline_items",
    primaryKeys = ["serverId", "profileName", "sessionId", "itemId"],
    foreignKeys = [
        ForeignKey(
            entity = SessionEntity::class,
            parentColumns = ["serverId", "profileName", "sessionId"],
            childColumns = ["serverId", "profileName", "sessionId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["serverId", "profileName", "sessionId", "createdAt"]),
        Index(value = ["serverId", "profileName", "sessionId", "serverRowId"], unique = true),
        Index(value = ["serverId", "profileName", "sessionId", "clientTurnId"], unique = true),
    ],
)
data class TimelineItemEntity(
    val serverId: String,
    val profileName: String,
    val sessionId: String,
    val itemId: String,
    val serverRowId: Long? = null,
    val clientTurnId: String? = null,
    val submissionId: String? = null,
    val turnId: String? = null,
    val role: String,
    val itemKind: String = "text",
    val content: String,
    val renderedContent: String? = null,
    val toolName: String? = null,
    val toolCallId: String? = null,
    val toolArgsJson: String? = null,
    val toolResultSummary: String? = null,
    val inlineDiff: String? = null,
    val displayKind: String? = null,
    val displayMetadataJson: String? = null,
    val interrupted: Boolean = false,
    val status: String = "committed",
    val seq: Long? = null,
    val createdAt: Long,
    val updatedAt: Long = createdAt,
) {
    init {
        DatabaseSecretGuard.validateTimelineItem(this)
    }
}
