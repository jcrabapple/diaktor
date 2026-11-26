package com.hermes.android.database.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.hermes.android.database.security.DatabaseSecretGuard

/**
 * Paired Hermes server metadata (`WAVE2_ANDROID_SPEC.md` §4.2.1).
 *
 * Note: Device bearer tokens live exclusively in Keystore-encrypted DataStore (`:app`), never here.
 */
@Entity(
    tableName = "servers",
    indices = [
        Index(value = ["isActive"]),
    ],
)
data class ServerEntity(
    @PrimaryKey
    val serverId: String,
    val serverName: String,
    val deviceId: String,
    val defaultProfile: String = "default",
    val profileScope: String = "host",
    val cachedSkinJson: String? = null,
    val isActive: Boolean = false,
    val lastConnectedAt: Long = 0L,
) {
    init {
        DatabaseSecretGuard.validateServer(this)
    }
}
