package com.hermes.android.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.hermes.android.database.entity.SessionEntity
import com.hermes.android.database.security.DatabaseSecretGuard
import kotlinx.coroutines.flow.Flow

@Dao
interface SessionDao {

    @Upsert
    suspend fun upsertSessionRaw(session: SessionEntity)

    @Upsert
    suspend fun upsertSessionsRaw(sessions: List<SessionEntity>)

    @Transaction
    suspend fun upsertSession(session: SessionEntity) {
        DatabaseSecretGuard.validateSession(session)
        upsertSessionRaw(session)
    }

    @Transaction
    suspend fun upsertSessions(sessions: List<SessionEntity>) {
        sessions.forEach(DatabaseSecretGuard::validateSession)
        upsertSessionsRaw(sessions)
    }

    @Query(
        """
        SELECT * FROM sessions
        WHERE serverId = :serverId AND profileName = :profileName AND isHidden = 0
        ORDER BY isPinned DESC, lastActiveAt DESC, startedAt DESC, sessionId DESC
        """
    )
    fun observeSessions(serverId: String, profileName: String): Flow<List<SessionEntity>>

    @Query(
        """
        SELECT * FROM sessions
        WHERE serverId = :serverId AND isHidden = 0
        ORDER BY isPinned DESC, lastActiveAt DESC, startedAt DESC, sessionId DESC
        """
    )
    fun observeAllSessionsForServer(serverId: String): Flow<List<SessionEntity>>

    @Query(
        """
        SELECT * FROM sessions
        WHERE serverId = :serverId AND profileName = :profileName
        ORDER BY isPinned DESC, lastActiveAt DESC, startedAt DESC, sessionId DESC
        """
    )
    suspend fun listSessions(serverId: String, profileName: String): List<SessionEntity>

    @Query("SELECT * FROM sessions ORDER BY lastActiveAt DESC")
    suspend fun listAllSessions(): List<SessionEntity>

    @Query(
        """
        SELECT * FROM sessions
        WHERE serverId = :serverId AND profileName = :profileName AND sessionId = :sessionId
        LIMIT 1
        """
    )
    suspend fun getSession(serverId: String, profileName: String, sessionId: String): SessionEntity?

    @Query(
        """
        SELECT profileName FROM sessions
        WHERE serverId = :serverId AND sessionId = :sessionId
        ORDER BY lastActiveAt DESC
        LIMIT 1
        """
    )
    suspend fun findProfileForSession(serverId: String, sessionId: String): String?

    @Query(
        """
        SELECT * FROM sessions
        WHERE serverId = :serverId AND profileName = :profileName AND sessionId = :sessionId
        LIMIT 1
        """
    )
    fun observeSession(
        serverId: String,
        profileName: String,
        sessionId: String,
    ): Flow<SessionEntity?>

    @Query(
        """
        SELECT * FROM sessions
        WHERE serverId = :serverId
          AND profileName = :profileName
          AND isArchived = 0
          AND (isCanonicalBotChat = 1 OR TRIM(title) = 'Bot Chat')
        ORDER BY isCanonicalBotChat DESC, lastActiveAt DESC
        LIMIT 1
        """
    )
    suspend fun findCanonicalBotChat(serverId: String, profileName: String): SessionEntity?

    /**
     * Monotonically advances `(replayEpoch, lastSeq)` within the same epoch, or switches cleanly
     * onto a new non-null server epoch (`WAVE2_ANDROID_SPEC.md` §4.4).
     * Does not mutate `lastActiveAt` so cursor bookkeeping never scrambles conversation order.
     */
    @Query(
        """
        UPDATE sessions
        SET lastSeq = CASE
                WHEN :epoch IS NULL OR replayEpoch IS :epoch THEN MAX(lastSeq, :seq)
                WHEN replayEpoch IS NULL THEN MAX(lastSeq, :seq)
                ELSE :seq
            END,
            replayEpoch = COALESCE(:epoch, replayEpoch)
        WHERE serverId = :serverId AND profileName = :profileName AND sessionId = :sessionId
        """
    )
    suspend fun advanceReplayCursor(
        serverId: String,
        profileName: String,
        sessionId: String,
        epoch: String?,
        seq: Long,
    ): Int

    @Query(
        """
        UPDATE sessions
        SET lastSeq = 0,
            replayEpoch = :newEpoch
        WHERE serverId = :serverId AND profileName = :profileName AND sessionId = :sessionId
        """
    )
    suspend fun resetReplayCursor(
        serverId: String,
        profileName: String,
        sessionId: String,
        newEpoch: String?,
    ): Int

    @Query(
        """
        UPDATE sessions
        SET title = :title
        WHERE serverId = :serverId AND profileName = :profileName AND sessionId = :sessionId
        """
    )
    suspend fun updateTitle(
        serverId: String,
        profileName: String,
        sessionId: String,
        title: String,
    ): Int

    @Query(
        """
        UPDATE sessions
        SET preview = :preview,
            isRunning = COALESCE(:isRunning, isRunning),
            messageCount = :messageCount,
            lastActiveAt = CASE
                WHEN :nowMs IS NULL THEN lastActiveAt
                ELSE MAX(lastActiveAt, :nowMs)
            END
        WHERE serverId = :serverId AND profileName = :profileName AND sessionId = :sessionId
        """
    )
    suspend fun updateSessionSummary(
        serverId: String,
        profileName: String,
        sessionId: String,
        preview: String,
        isRunning: Boolean?,
        messageCount: Int,
        nowMs: Long?,
    ): Int

    @Query(
        """
        UPDATE sessions
        SET isRunning = :isRunning
        WHERE serverId = :serverId AND profileName = :profileName AND sessionId = :sessionId
        """
    )
    suspend fun updateRunning(
        serverId: String,
        profileName: String,
        sessionId: String,
        isRunning: Boolean,
    ): Int

    @Query(
        """
        UPDATE sessions
        SET isRunning = 0
        WHERE serverId = :serverId AND isRunning = 1
        """
    )
    suspend fun clearRunningForServer(serverId: String): Int

    @Query(
        """
        UPDATE sessions
        SET isArchived = :archived
        WHERE serverId = :serverId AND profileName = :profileName AND sessionId = :sessionId
        """
    )
    suspend fun setArchived(
        serverId: String,
        profileName: String,
        sessionId: String,
        archived: Boolean,
    ): Int

    @Query(
        """
        UPDATE sessions
        SET isPinned = :pinned
        WHERE serverId = :serverId AND profileName = :profileName AND sessionId = :sessionId
        """
    )
    suspend fun setPinned(
        serverId: String,
        profileName: String,
        sessionId: String,
        pinned: Boolean,
    ): Int

    @Query(
        """
        UPDATE sessions
        SET unread = :unread
        WHERE serverId = :serverId AND profileName = :profileName AND sessionId = :sessionId
        """
    )
    suspend fun setUnread(
        serverId: String,
        profileName: String,
        sessionId: String,
        unread: Boolean,
    ): Int

    @Query(
        """
        DELETE FROM sessions
        WHERE serverId = :serverId
          AND profileName = :profileName
          AND lineageRootId = :lineageRootId
        """
    )
    suspend fun deleteSessionsByLineageRoot(
        serverId: String,
        profileName: String,
        lineageRootId: String,
    ): Int

    @Query(
        """
        DELETE FROM sessions
        WHERE serverId = :serverId
          AND profileName = :profileName
          AND (sessionId LIKE 'offline-%' OR (sessionId LIKE 'local-%' AND LENGTH(sessionId) < 22))
          AND messageCount = 0
          AND TRIM(preview) = ''
        """
    )
    suspend fun deleteEmptyLocalSessions(serverId: String, profileName: String): Int

    @Query(
        """
        DELETE FROM sessions
        WHERE serverId = :serverId AND profileName = :profileName AND sessionId = :sessionId
        """
    )
    suspend fun deleteSession(serverId: String, profileName: String, sessionId: String)
}
