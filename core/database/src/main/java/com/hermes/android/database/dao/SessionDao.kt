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
        ORDER BY isPinned DESC, lastActiveAt DESC
        """
    )
    fun observeSessions(serverId: String, profileName: String): Flow<List<SessionEntity>>

    @Query(
        """
        SELECT * FROM sessions
        WHERE serverId = :serverId AND isHidden = 0
        ORDER BY isPinned DESC, lastActiveAt DESC
        """
    )
    fun observeAllSessionsForServer(serverId: String): Flow<List<SessionEntity>>

    @Query(
        """
        SELECT * FROM sessions
        WHERE serverId = :serverId AND profileName = :profileName
        ORDER BY isPinned DESC, lastActiveAt DESC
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
     */
    @Query(
        """
        UPDATE sessions
        SET lastSeq = CASE
                WHEN :epoch IS NULL OR replayEpoch IS :epoch THEN MAX(lastSeq, :seq)
                WHEN replayEpoch IS NULL THEN MAX(lastSeq, :seq)
                ELSE :seq
            END,
            replayEpoch = COALESCE(:epoch, replayEpoch),
            lastActiveAt = MAX(lastActiveAt, :nowMs)
        WHERE serverId = :serverId AND profileName = :profileName AND sessionId = :sessionId
        """
    )
    suspend fun advanceReplayCursor(
        serverId: String,
        profileName: String,
        sessionId: String,
        epoch: String?,
        seq: Long,
        nowMs: Long,
    ): Int

    @Query(
        """
        UPDATE sessions
        SET lastSeq = 0,
            replayEpoch = :newEpoch,
            lastActiveAt = MAX(lastActiveAt, :nowMs)
        WHERE serverId = :serverId AND profileName = :profileName AND sessionId = :sessionId
        """
    )
    suspend fun resetReplayCursor(
        serverId: String,
        profileName: String,
        sessionId: String,
        newEpoch: String?,
        nowMs: Long,
    ): Int

    @Query(
        """
        UPDATE sessions
        SET title = :title,
            lastActiveAt = MAX(lastActiveAt, :nowMs)
        WHERE serverId = :serverId AND profileName = :profileName AND sessionId = :sessionId
        """
    )
    suspend fun updateTitle(
        serverId: String,
        profileName: String,
        sessionId: String,
        title: String,
        nowMs: Long,
    ): Int

    @Query(
        """
        UPDATE sessions
        SET preview = :preview,
            isRunning = COALESCE(:isRunning, isRunning),
            messageCount = :messageCount,
            lastActiveAt = MAX(lastActiveAt, :nowMs)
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
        nowMs: Long,
    ): Int

    @Query(
        """
        UPDATE sessions
        SET isArchived = :archived,
            lastActiveAt = MAX(lastActiveAt, :nowMs)
        WHERE serverId = :serverId AND profileName = :profileName AND sessionId = :sessionId
        """
    )
    suspend fun setArchived(
        serverId: String,
        profileName: String,
        sessionId: String,
        archived: Boolean,
        nowMs: Long,
    ): Int

    @Query(
        """
        DELETE FROM sessions
        WHERE serverId = :serverId
          AND profileName = :profileName
          AND sessionId LIKE 'local-%'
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
