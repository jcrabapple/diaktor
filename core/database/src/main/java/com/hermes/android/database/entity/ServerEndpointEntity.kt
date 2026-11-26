package com.hermes.android.database.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import com.hermes.android.database.security.DatabaseSecretGuard

/**
 * Reachable endpoint (`tailscale | lan | public`) for a paired [ServerEntity]
 * (`WAVE2_ANDROID_SPEC.md` §4.2.2).
 */
@Entity(
    tableName = "server_endpoints",
    primaryKeys = ["serverId", "url"],
    foreignKeys = [
        ForeignKey(
            entity = ServerEntity::class,
            parentColumns = ["serverId"],
            childColumns = ["serverId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["serverId", "priority"]),
    ],
)
data class ServerEndpointEntity(
    val serverId: String,
    val url: String,
    val kind: String,
    val spkiSha256: String? = null,
    val allowInsecureLan: Boolean = false,
    val priority: Int = 0,
    val lastReachableAt: Long? = null,
    val lastLatencyMs: Long? = null,
) {
    init {
        DatabaseSecretGuard.validateEndpoint(this)
    }
}
