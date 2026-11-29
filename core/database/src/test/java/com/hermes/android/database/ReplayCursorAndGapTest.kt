package com.hermes.android.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.hermes.android.database.entity.ProfileEntity
import com.hermes.android.database.entity.ServerEntity
import com.hermes.android.database.entity.SessionEntity
import com.hermes.android.database.entity.TimelineItemEntity
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReplayCursorAndGapTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `replay cursor advances monotonically, ignores out-of-order seq, switches on new epoch, and persists across reopen`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = File(tempFolder.newFolder("cursor_db"), HermesDatabase.DATABASE_NAME)
        val key = SessionKey("srv-cursor", "default", "sess-cursor")

        val db1 = HermesDatabase.buildFileDatabase(context, dbFile)
        try {
            val store1 = HermesDatabaseStore(db1)
            db1.serverDao().upsertServer(
                ServerEntity(
                    serverId = key.serverId,
                    serverName = "Cursor Host",
                    deviceId = "dev-cursor",
                    isActive = true,
                )
            )
            db1.profileDao().upsertProfile(
                ProfileEntity(
                    serverId = key.serverId,
                    name = key.profileName,
                    displayName = "Default",
                )
            )
            db1.sessionDao().upsertSession(
                SessionEntity(
                    serverId = key.serverId,
                    profileName = key.profileName,
                    sessionId = key.sessionId,
                    replayEpoch = null,
                    lastSeq = 0L,
                    startedAt = 100L,
                    lastActiveAt = 100L,
                )
            )

            // Initial advance 0 -> 14 -> 15
            store1.advanceReplayCursor(key, replayEpoch = "epoch-alpha", seq = 14L, nowMs = 200L)
            store1.advanceReplayCursor(key, replayEpoch = "epoch-alpha", seq = 15L, nowMs = 300L)
            val after15 = db1.sessionDao().getSession(key.serverId, key.profileName, key.sessionId)!!
            assertEquals("epoch-alpha", after15.replayEpoch)
            assertEquals(15L, after15.lastSeq)

            // Out-of-order seq 12 in same epoch is ignored and must not scramble lastActiveAt
            store1.advanceReplayCursor(key, replayEpoch = "epoch-alpha", seq = 12L, nowMs = 400L)
            val afterOutOfOrder = db1.sessionDao().getSession(key.serverId, key.profileName, key.sessionId)!!
            assertEquals("epoch-alpha", afterOutOfOrder.replayEpoch)
            assertEquals(15L, afterOutOfOrder.lastSeq)
            assertEquals(100L, afterOutOfOrder.lastActiveAt)

            // Null-epoch frame with older seq 11 keeps epoch-alpha and stays at 15
            store1.advanceReplayCursor(key, replayEpoch = null, seq = 11L, nowMs = 450L)
            val afterNullEpochOld = db1.sessionDao().getSession(key.serverId, key.profileName, key.sessionId)!!
            assertEquals("epoch-alpha", afterNullEpochOld.replayEpoch)
            assertEquals(15L, afterNullEpochOld.lastSeq)

            // Server restart changes replayEpoch -> resets onto new epoch sequence 4
            store1.advanceReplayCursor(key, replayEpoch = "epoch-beta", seq = 4L, nowMs = 500L)
            val afterEpochSwitch = db1.sessionDao().getSession(key.serverId, key.profileName, key.sessionId)!!
            assertEquals("epoch-beta", afterEpochSwitch.replayEpoch)
            assertEquals(4L, afterEpochSwitch.lastSeq)

            // Advance to 29 before closing database
            store1.advanceReplayCursor(key, replayEpoch = "epoch-beta", seq = 29L, nowMs = 600L)
        } finally {
            db1.close()
        }

        // Reopen physical SQLite database on disk and verify cursor persisted and stays monotonic
        val db2 = HermesDatabase.buildFileDatabase(context, dbFile)
        try {
            val store2 = HermesDatabaseStore(db2)
            val reopened = db2.sessionDao().getSession(key.serverId, key.profileName, key.sessionId)
            assertNotNull(reopened)
            assertEquals("epoch-beta", reopened!!.replayEpoch)
            assertEquals(29L, reopened.lastSeq)

            // Stale seq 20 after reopen is ignored
            store2.advanceReplayCursor(key, replayEpoch = "epoch-beta", seq = 20L, nowMs = 700L)
            assertEquals(29L, db2.sessionDao().getSession(key.serverId, key.profileName, key.sessionId)!!.lastSeq)

            // Next seq 30 advances cleanly
            store2.advanceReplayCursor(key, replayEpoch = "epoch-beta", seq = 30L, nowMs = 800L)
            assertEquals(30L, db2.sessionDao().getSession(key.serverId, key.profileName, key.sessionId)!!.lastSeq)

            // Gap reset (snapshot_required = true) clears lastSeq = 0, clears live overlay, and replaces snapshot
            store2.overlay.onMessageDelta(key, deltaText = "stale partial delta")
            val snapshotItems = listOf(
                TimelineItemEntity(
                    serverId = key.serverId,
                    profileName = key.profileName,
                    sessionId = key.sessionId,
                    itemId = "row:1",
                    serverRowId = 1L,
                    role = "user",
                    content = "Snapshot user message",
                    createdAt = 810L,
                ),
                TimelineItemEntity(
                    serverId = key.serverId,
                    profileName = key.profileName,
                    sessionId = key.sessionId,
                    itemId = "row:2",
                    serverRowId = 2L,
                    role = "assistant",
                    content = "Snapshot assistant reply",
                    createdAt = 820L,
                ),
            )
            store2.handleReplayGap(
                key = key,
                newEpoch = "epoch-gamma",
                replacementItems = snapshotItems,
                nowMs = 900L,
            )

            val afterGap = db2.sessionDao().getSession(key.serverId, key.profileName, key.sessionId)!!
            assertEquals("epoch-gamma", afterGap.replayEpoch)
            assertEquals(0L, afterGap.lastSeq)
            assertNull(store2.overlay.snapshotSession(key))
            assertEquals(2, db2.timelineDao().countSessionItems(key.serverId, key.profileName, key.sessionId))
        } finally {
            db2.close()
        }
    }

    @Test
    fun `reconcileSessionSnapshot preserves active live overlay and unacked local user messages`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = HermesDatabase.buildInMemory(context)
        val key = SessionKey("srv-rec", "default", "sess-rec")
        try {
            val store = HermesDatabaseStore(db)
            db.serverDao().upsertServer(
                ServerEntity(
                    serverId = key.serverId,
                    serverName = "Reconcile Host",
                    deviceId = "dev-rec",
                    isActive = true,
                )
            )
            db.profileDao().upsertProfile(
                ProfileEntity(
                    serverId = key.serverId,
                    name = key.profileName,
                    displayName = "Default",
                )
            )
            db.sessionDao().upsertSession(
                SessionEntity(
                    serverId = key.serverId,
                    profileName = key.profileName,
                    sessionId = key.sessionId,
                    replayEpoch = "ep-1",
                    lastSeq = 10L,
                    startedAt = 100L,
                    lastActiveAt = 100L,
                )
            )

            // Local unacknowledged user prompt + active streaming assistant draft
            store.commitUserMessage(
                key = key,
                itemId = "user:sub-local-99",
                content = "Offline follow-up question",
                submissionId = "sub-local-99",
                nowMs = 500L,
            )
            store.overlay.onMessageDelta(
                key = key,
                deltaText = "Streaming reply in progress...",
                turnId = "turn-live",
                nowMs = 550L,
            )

            // Reconnect hydration arrives with older server history in the same epoch
            val snapshotItems = listOf(
                TimelineItemEntity(
                    serverId = key.serverId,
                    profileName = key.profileName,
                    sessionId = key.sessionId,
                    itemId = "row:1",
                    serverRowId = 1L,
                    role = "user",
                    content = "Earlier server message",
                    createdAt = 200L,
                ),
                TimelineItemEntity(
                    serverId = key.serverId,
                    profileName = key.profileName,
                    sessionId = key.sessionId,
                    itemId = "row:2",
                    serverRowId = 2L,
                    role = "assistant",
                    content = "Earlier server reply",
                    createdAt = 250L,
                ),
            )
            store.reconcileSessionSnapshot(
                key = key,
                newEpoch = "ep-1",
                replacementItems = snapshotItems,
                nowMs = 600L,
            )

            // Active stream must survive reconnect hydration!
            val live = store.overlay.snapshotSession(key)
            assertNotNull("Active overlay stream must not be wiped during reconnect hydration", live)
            assertEquals("Streaming reply in progress...", live!!.accumulatedText)

            // Replay cursor must NOT be reset when epoch is unchanged
            val session = db.sessionDao().getSession(key.serverId, key.profileName, key.sessionId)!!
            assertEquals("ep-1", session.replayEpoch)
            assertEquals(10L, session.lastSeq)

            // Both snapshot rows AND unacked local user row must exist in Room
            val rows = db.timelineDao().listSessionItems(key.serverId, key.profileName, key.sessionId)
            assertEquals(3, rows.size)
            assertEquals(1, rows.count { it.itemId == "user:sub-local-99" })
        } finally {
            db.close()
        }
    }
}
