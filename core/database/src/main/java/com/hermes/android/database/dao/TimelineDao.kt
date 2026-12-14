package com.hermes.android.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.hermes.android.database.entity.TimelineItemEntity
import com.hermes.android.database.security.DatabaseSecretGuard
import kotlinx.coroutines.flow.Flow

@Dao
interface TimelineDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertStrictRaw(item: TimelineItemEntity)

    @Transaction
    suspend fun insertStrict(item: TimelineItemEntity) {
        DatabaseSecretGuard.validateTimelineItem(item)
        insertStrictRaw(item)
    }

    @Upsert
    suspend fun upsertItemRaw(item: TimelineItemEntity)

    @Upsert
    suspend fun upsertItemsRaw(items: List<TimelineItemEntity>)

    /**
     * Upserts [item] while deduplicating secondary unique keys `(clientTurnId)` and `(serverRowId)`
     * within `(serverId, profileName, sessionId)` so optimistic turns upgrade cleanly in place
     * without leaving duplicate or un-updated rows (`WAVE2_ANDROID_SPEC.md` §4.2.5).
     */
    @Transaction
    suspend fun upsertDeduped(item: TimelineItemEntity): TimelineItemEntity {
        DatabaseSecretGuard.validateTimelineItem(item)
        val byClientTurn = item.clientTurnId?.let {
            findByClientTurnId(
                serverId = item.serverId,
                profileName = item.profileName,
                sessionId = item.sessionId,
                clientTurnId = it,
            )
        }
        val byServerRow = item.serverRowId?.let {
            findByServerRowId(
                serverId = item.serverId,
                profileName = item.profileName,
                sessionId = item.sessionId,
                serverRowId = it,
            )
        }
        val byItemId = getItem(
            serverId = item.serverId,
            profileName = item.profileName,
            sessionId = item.sessionId,
            itemId = item.itemId,
        )

        val candidates = listOfNotNull(byClientTurn, byServerRow, byItemId)
            .distinctBy { it.itemId }
        val primary = byClientTurn ?: byServerRow ?: byItemId

        val resolved = if (primary != null) {
            for (duplicate in candidates) {
                if (duplicate.itemId != primary.itemId) {
                    deleteItem(
                        serverId = duplicate.serverId,
                        profileName = duplicate.profileName,
                        sessionId = duplicate.sessionId,
                        itemId = duplicate.itemId,
                    )
                }
            }
            item.copy(
                itemId = primary.itemId,
                serverRowId = item.serverRowId ?: candidates.firstNotNullOfOrNull { it.serverRowId },
                clientTurnId = item.clientTurnId ?: candidates.firstNotNullOfOrNull { it.clientTurnId },
                submissionId = item.submissionId ?: candidates.firstNotNullOfOrNull { it.submissionId },
                turnId = item.turnId ?: candidates.firstNotNullOfOrNull { it.turnId },
                createdAt = candidates.fold(item.createdAt) { acc, row -> minOf(acc, row.createdAt) },
            )
        } else {
            item
        }
        upsertItemRaw(resolved)
        return resolved
    }

    @Query(
        """
        SELECT * FROM timeline_items
        WHERE serverId = :serverId AND profileName = :profileName AND sessionId = :sessionId
        ORDER BY createdAt ASC, COALESCE(serverRowId, 9223372036854775807) ASC, itemId ASC
        """
    )
    fun observeSessionItems(
        serverId: String,
        profileName: String,
        sessionId: String,
    ): Flow<List<TimelineItemEntity>>

    @Query(
        """
        SELECT * FROM timeline_items
        WHERE serverId = :serverId AND profileName = :profileName AND sessionId = :sessionId
        ORDER BY createdAt ASC, COALESCE(serverRowId, 9223372036854775807) ASC, itemId ASC
        """
    )
    suspend fun listSessionItems(
        serverId: String,
        profileName: String,
        sessionId: String,
    ): List<TimelineItemEntity>

    @Query(
        """
        SELECT COUNT(*) FROM timeline_items
        WHERE serverId = :serverId AND profileName = :profileName AND sessionId = :sessionId
        """
    )
    suspend fun countSessionItems(
        serverId: String,
        profileName: String,
        sessionId: String,
    ): Int

    @Query(
        """
        SELECT * FROM timeline_items
        WHERE serverId = :serverId
          AND profileName = :profileName
          AND sessionId = :sessionId
          AND itemId = :itemId
        LIMIT 1
        """
    )
    suspend fun getItem(
        serverId: String,
        profileName: String,
        sessionId: String,
        itemId: String,
    ): TimelineItemEntity?

    @Query(
        """
        SELECT * FROM timeline_items
        WHERE serverId = :serverId
          AND profileName = :profileName
          AND sessionId = :sessionId
          AND clientTurnId = :clientTurnId
        LIMIT 1
        """
    )
    suspend fun findByClientTurnId(
        serverId: String,
        profileName: String,
        sessionId: String,
        clientTurnId: String,
    ): TimelineItemEntity?

    @Query(
        """
        SELECT * FROM timeline_items
        WHERE serverId = :serverId
          AND profileName = :profileName
          AND sessionId = :sessionId
          AND serverRowId = :serverRowId
        LIMIT 1
        """
    )
    suspend fun findByServerRowId(
        serverId: String,
        profileName: String,
        sessionId: String,
        serverRowId: Long,
    ): TimelineItemEntity?

    @Query(
        """
        DELETE FROM timeline_items
        WHERE serverId = :serverId
          AND profileName = :profileName
          AND sessionId = :sessionId
          AND itemId = :itemId
        """
    )
    suspend fun deleteItem(
        serverId: String,
        profileName: String,
        sessionId: String,
        itemId: String,
    )

    @Query(
        """
        DELETE FROM timeline_items
        WHERE serverId = :serverId AND profileName = :profileName AND sessionId = :sessionId
        """
    )
    suspend fun deleteSessionItems(
        serverId: String,
        profileName: String,
        sessionId: String,
    ): Int
}
