package com.hermes.android.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.hermes.android.database.entity.PendingOutboundActionEntity
import com.hermes.android.database.security.DatabaseSecretGuard
import kotlinx.coroutines.flow.Flow

@Dao
interface OutboundActionDao {

    @Upsert
    suspend fun upsertRaw(action: PendingOutboundActionEntity)

    @Transaction
    suspend fun enqueue(action: PendingOutboundActionEntity) {
        DatabaseSecretGuard.validateOutboundAction(action)
        upsertRaw(action)
    }

    @Query(
        """
        SELECT * FROM pending_outbound_actions
        WHERE serverId = :serverId AND status IN ('queued', 'in_flight')
        ORDER BY createdAt ASC
        """
    )
    suspend fun listPendingForServer(serverId: String): List<PendingOutboundActionEntity>

    @Query(
        """
        SELECT * FROM pending_outbound_actions
        WHERE serverId = :serverId
          AND profileName = :profileName
          AND sessionId = :sessionId
          AND status IN ('queued', 'in_flight')
        ORDER BY createdAt ASC
        """
    )
    fun observePendingForSession(
        serverId: String,
        profileName: String,
        sessionId: String,
    ): Flow<List<PendingOutboundActionEntity>>

    @Query(
        """
        SELECT COUNT(*) FROM pending_outbound_actions
        WHERE serverId = :serverId
          AND profileName = :profileName
          AND sessionId = :sessionId
          AND status IN ('queued', 'in_flight')
        """
    )
    suspend fun countPendingForSession(
        serverId: String,
        profileName: String,
        sessionId: String,
    ): Int

    @Query("SELECT * FROM pending_outbound_actions WHERE idempotencyKey = :idempotencyKey LIMIT 1")
    suspend fun getAction(idempotencyKey: String): PendingOutboundActionEntity?

    @Query(
        """
        UPDATE pending_outbound_actions
        SET status = :status,
            attemptCount = attemptCount + :attemptIncrement,
            lastAttemptAt = COALESCE(:attemptAt, lastAttemptAt)
        WHERE idempotencyKey = :idempotencyKey
        """
    )
    suspend fun updateStatus(
        idempotencyKey: String,
        status: String,
        attemptIncrement: Int = 0,
        attemptAt: Long? = null,
    ): Int

    @Query(
        """
        DELETE FROM pending_outbound_actions
        WHERE idempotencyKey = :idempotencyKey
        """
    )
    suspend fun deleteAction(idempotencyKey: String): Int

    @Query(
        """
        DELETE FROM pending_outbound_actions
        WHERE serverId = :serverId AND status = 'acked' AND createdAt < :olderThanMs
        """
    )
    suspend fun pruneAcked(serverId: String, olderThanMs: Long): Int
}
