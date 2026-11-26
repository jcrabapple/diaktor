package com.hermes.android.database.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import com.hermes.android.database.security.DatabaseSecretGuard

/**
 * Remote Hermes profile / bot roster metadata and cross-profile activity counters
 * (`WAVE2_ANDROID_SPEC.md` §4.2.3).
 */
@Entity(
    tableName = "profiles",
    primaryKeys = ["serverId", "name"],
    foreignKeys = [
        ForeignKey(
            entity = ServerEntity::class,
            parentColumns = ["serverId"],
            childColumns = ["serverId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["serverId", "isDefault"]),
    ],
)
data class ProfileEntity(
    val serverId: String,
    val name: String,
    val displayName: String,
    val model: String? = null,
    val provider: String? = null,
    val description: String = "",
    val isDefault: Boolean = false,
    val hasAvatar: Boolean = false,
    val canonicalBotSessionId: String? = null,
    val workerSessionId: String? = null,
    val unreadCount: Int = 0,
    val openRequestCount: Int = 0,
    val pendingRequestKindsJson: String = "[]",
    val updatedAt: Long = 0L,
) {
    init {
        DatabaseSecretGuard.validateProfile(this)
    }
}
