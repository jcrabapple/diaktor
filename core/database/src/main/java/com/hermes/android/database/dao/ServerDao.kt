package com.hermes.android.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.hermes.android.database.entity.ServerEndpointEntity
import com.hermes.android.database.entity.ServerEntity
import com.hermes.android.database.security.DatabaseSecretGuard
import kotlinx.coroutines.flow.Flow

@Dao
interface ServerDao {

    @Upsert
    suspend fun upsertServerRaw(server: ServerEntity)

    @Transaction
    suspend fun upsertServer(server: ServerEntity) {
        DatabaseSecretGuard.validateServer(server)
        upsertServerRaw(server)
    }

    @Upsert
    suspend fun upsertEndpointRaw(endpoint: ServerEndpointEntity)

    @Upsert
    suspend fun upsertEndpointsRaw(endpoints: List<ServerEndpointEntity>)

    @Transaction
    suspend fun upsertEndpoint(endpoint: ServerEndpointEntity) {
        DatabaseSecretGuard.validateEndpoint(endpoint)
        upsertEndpointRaw(endpoint)
    }

    @Transaction
    suspend fun upsertEndpoints(endpoints: List<ServerEndpointEntity>) {
        endpoints.forEach(DatabaseSecretGuard::validateEndpoint)
        upsertEndpointsRaw(endpoints)
    }

    @Query("SELECT * FROM servers ORDER BY isActive DESC, lastConnectedAt DESC")
    fun observeServers(): Flow<List<ServerEntity>>

    @Query("SELECT * FROM servers ORDER BY isActive DESC, lastConnectedAt DESC")
    suspend fun listServers(): List<ServerEntity>

    @Query("SELECT * FROM servers WHERE serverId = :serverId LIMIT 1")
    suspend fun getServer(serverId: String): ServerEntity?

    @Query("SELECT * FROM servers WHERE isActive = 1 ORDER BY lastConnectedAt DESC LIMIT 1")
    fun observeActiveServer(): Flow<ServerEntity?>

    @Query("SELECT * FROM servers WHERE isActive = 1 ORDER BY lastConnectedAt DESC LIMIT 1")
    suspend fun getActiveServer(): ServerEntity?

    @Query("UPDATE servers SET isActive = CASE WHEN serverId = :serverId THEN 1 ELSE 0 END")
    suspend fun setActiveServerOnly(serverId: String)

    @Query("UPDATE servers SET cachedSkinJson = :skinJson WHERE serverId = :serverId")
    suspend fun updateCachedSkin(serverId: String, skinJson: String?)

    @Query("SELECT * FROM server_endpoints WHERE serverId = :serverId ORDER BY priority ASC, url ASC")
    suspend fun getEndpoints(serverId: String): List<ServerEndpointEntity>

    @Query("SELECT * FROM server_endpoints WHERE serverId = :serverId ORDER BY priority ASC, url ASC")
    fun observeEndpoints(serverId: String): Flow<List<ServerEndpointEntity>>

    @Query(
        """
        UPDATE server_endpoints
        SET lastReachableAt = :reachableAt, lastLatencyMs = :latencyMs
        WHERE serverId = :serverId AND url = :url
        """
    )
    suspend fun updateEndpointHealth(
        serverId: String,
        url: String,
        reachableAt: Long,
        latencyMs: Long,
    )

    @Query("DELETE FROM server_endpoints WHERE serverId = :serverId")
    suspend fun deleteAllEndpointsForServer(serverId: String)

    @Query("DELETE FROM servers WHERE serverId = :serverId")
    suspend fun deleteServer(serverId: String)
}
