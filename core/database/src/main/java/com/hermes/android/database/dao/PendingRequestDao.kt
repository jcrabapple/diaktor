package com.hermes.android.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.hermes.android.database.entity.PendingServerRequestEntity
import com.hermes.android.database.security.DatabaseSecretGuard
import kotlinx.coroutines.flow.Flow

@Dao
interface PendingRequestDao {

    @Upsert
    suspend fun upsertRaw(request: PendingServerRequestEntity)

    @Transaction
    suspend fun upsertRequest(request: PendingServerRequestEntity) {
        DatabaseSecretGuard.validatePendingServerRequest(request)
        upsertRaw(request)
    }

    @Query(
        """
        SELECT * FROM pending_server_requests
        WHERE serverId = :serverId
          AND profileName = :profileName
          AND sessionId = :sessionId
          AND status IN ('pending', 'locked')
        ORDER BY createdAt ASC
        """
    )
    fun observeOpenRequestsForSession(
        serverId: String,
        profileName: String,
        sessionId: String,
    ): Flow<List<PendingServerRequestEntity>>

    @Query(
        """
        SELECT * FROM pending_server_requests
        WHERE serverId = :serverId AND status IN ('pending', 'locked')
        ORDER BY createdAt ASC
        """
    )
    fun observeOpenRequestsForServer(serverId: String): Flow<List<PendingServerRequestEntity>>

    @Query(
        """
        SELECT * FROM pending_server_requests
        WHERE serverId = :serverId AND status IN ('pending', 'locked')
        ORDER BY createdAt ASC
        """
    )
    suspend fun listOpenRequestsForServer(serverId: String): List<PendingServerRequestEntity>

    @Query(
        """
        SELECT * FROM pending_server_requests
        WHERE serverId = :serverId AND requestId = :requestId
        LIMIT 1
        """
    )
    suspend fun getRequest(serverId: String, requestId: String): PendingServerRequestEntity?

    @Query(
        """
        UPDATE pending_server_requests
        SET status = :status, updatedAt = :updatedAt
        WHERE serverId = :serverId AND requestId = :requestId
        """
    )
    suspend fun updateStatus(
        serverId: String,
        requestId: String,
        status: String,
        updatedAt: Long,
    ): Int

    @Query(
        """
        UPDATE pending_server_requests
        SET status = :status, updatedAt = :updatedAt
        WHERE serverId = :serverId AND requestId IN (:requestIds)
        """
    )
    suspend fun updateStatuses(
        serverId: String,
        requestIds: List<String>,
        status: String,
        updatedAt: Long,
    ): Int

    @Query(
        """
        DELETE FROM pending_server_requests
        WHERE serverId = :serverId
          AND status IN ('submitted', 'cancelled', 'expired')
          AND updatedAt < :olderThanMs
        """
    )
    suspend fun pruneResolved(serverId: String, olderThanMs: Long): Int
}
