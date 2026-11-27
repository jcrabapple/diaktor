package com.hermes.android.database

import android.content.Context
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import com.hermes.android.database.entity.ProfileEntity
import com.hermes.android.database.entity.ServerEntity
import com.hermes.android.database.entity.SessionEntity
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LiveTimelineOverlayCoalescingTest {

    private val timelineWriteStatements = AtomicInteger(0)
    private lateinit var db: HermesDatabase
    private lateinit var store: HermesDatabaseStore
    private val key = SessionKey("srv-stream", "default", "sess-stream")

    @Before
    fun setUp() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val countingDriver = CountingTimelineWriteDriver(BundledSQLiteDriver(), timelineWriteStatements)
        db = HermesDatabase.buildInMemory(context, driver = countingDriver)
        store = HermesDatabaseStore(db)

        db.serverDao().upsertServer(
            ServerEntity(
                serverId = key.serverId,
                serverName = "Stream Host",
                deviceId = "dev-stream",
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
                startedAt = 1_000L,
                lastActiveAt = 1_000L,
            )
        )
        timelineWriteStatements.set(0)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `50 message deltas coalesce in StateFlow with zero Room writes until message complete or lifecycle pause`() = runTest {
        store.observeTimeline(key).test {
            assertEquals(emptyList<Any>(), awaitItem())

            store.overlay.onMessageStart(
                key = key,
                turnId = "turn-50",
                seq = 10L,
                replayEpoch = "ep-1",
                nowMs = 2_000L,
            )

            // Emit 50 message.delta chunks + duplicate replay chunks + tool progress
            val expectedText = StringBuilder()
            var utf16Offset = 0
            for (i in 1..50) {
                val chunk = "chunk-$i "
                store.overlay.onMessageDelta(
                    key = key,
                    deltaText = chunk,
                    turnId = "turn-50",
                    segment = 0,
                    utf16Offset = utf16Offset,
                    seq = 10L + i,
                    replayEpoch = "ep-1",
                    nowMs = 2_000L + i,
                )
                // Re-deliver identical chunk at same (turnId, segment, utf16Offset) -> must be deduplicated
                store.overlay.onMessageDelta(
                    key = key,
                    deltaText = chunk,
                    turnId = "turn-50",
                    segment = 0,
                    utf16Offset = utf16Offset,
                    seq = 10L + i,
                    replayEpoch = "ep-1",
                    nowMs = 2_000L + i,
                )
                expectedText.append(chunk)
                utf16Offset += chunk.length
            }

            store.overlay.onToolStart(
                key = key,
                toolId = "call-1",
                name = "terminal",
                argsJson = """{"command":"git status"}""",
                nowMs = 2_100L,
            )
            store.overlay.onToolProgress(
                key = key,
                toolId = "call-1",
                name = "terminal",
                progress = 0.5,
                percent = 50,
                message = "Running git status",
                nowMs = 2_110L,
            )

            // Drain intermediate emissions and inspect latest live projection
            var latest = awaitItem()
            while (true) {
                val hasFullText = latest.any {
                    it.itemId == "live:turn:turn-50" && it.content == expectedText.toString()
                }
                val hasLiveTool = latest.any {
                    it.itemId == "live:tool:call-1" && it.content == "Running git status"
                }
                if (hasFullText && hasLiveTool) break
                latest = awaitItem()
            }

            // CRITICAL INVARIANT: 0 rows in Room timeline_items and 0 SQLite INSERT/UPDATEs during all 50 deltas!
            assertEquals(0, db.timelineDao().countSessionItems(key.serverId, key.profileName, key.sessionId))
            assertEquals(0, timelineWriteStatements.get())

            // Boundary 1: tool.complete commits the tool call atomically
            store.commitToolComplete(
                key = key,
                toolId = "call-1",
                toolName = "terminal",
                toolResultSummary = "clean working tree",
                seq = 61L,
                replayEpoch = "ep-1",
                nowMs = 2_200L,
            )
            assertEquals(1, db.timelineDao().countSessionItems(key.serverId, key.profileName, key.sessionId))
            val writesAfterTool = timelineWriteStatements.get()
            assertEquals(1, writesAfterTool)

            // Boundary 2: onLifecyclePause checkpoints partial streaming prose once
            val checkpointed = store.onLifecyclePause(nowMs = 2_300L)
            assertEquals(1, checkpointed)
            assertEquals(2, db.timelineDao().countSessionItems(key.serverId, key.profileName, key.sessionId))
            val draftRow = db.timelineDao().getItem(key.serverId, key.profileName, key.sessionId, "draft:turn-50")
            assertEquals("pending", draftRow?.status)
            assertEquals(expectedText.toString(), draftRow?.content)

            // Boundary 3: message.complete replaces the pending draft with 1 final committed assistant item and clears overlay
            store.commitMessageComplete(
                key = key,
                text = null, // Uses accumulated overlay text
                turnId = "turn-50",
                serverRowId = 501L,
                seq = 65L,
                replayEpoch = "ep-1",
                nowMs = 2_400L,
            )

            assertNull(store.overlay.snapshotSession(key))
            val finalCommitted = db.timelineDao().listSessionItems(key.serverId, key.profileName, key.sessionId)
            assertEquals(2, finalCommitted.size)
            assertTrue(finalCommitted.none { it.status == "pending" || it.status == "streaming" })
            val assistantRow = finalCommitted.first { it.role == "assistant" }
            assertEquals("row:501", assistantRow.itemId)
            assertEquals(expectedText.toString(), assistantRow.content)

            val session = db.sessionDao().getSession(key.serverId, key.profileName, key.sessionId)!!
            assertEquals("ep-1", session.replayEpoch)
            assertEquals(65L, session.lastSeq)

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `split secret across deltas is redacted without drifting utf16 offsets`() = runTest {
        val chunk1 = "Auth: hm_dev_abcdef"
        val chunk2 = "012345_superSecretTokenValue12345 done"
        val overlapReplay = "ef012345_superSecretTokenValue12345 done"

        store.overlay.onMessageStart(
            key = key,
            turnId = "turn-secret",
            seq = 1L,
            replayEpoch = "ep-s",
            nowMs = 3_000L,
        )
        store.overlay.onMessageDelta(
            key = key,
            deltaText = chunk1,
            turnId = "turn-secret",
            segment = 0,
            utf16Offset = 0,
            seq = 2L,
            replayEpoch = "ep-s",
            nowMs = 3_010L,
        )
        store.overlay.onMessageDelta(
            key = key,
            deltaText = chunk2,
            turnId = "turn-secret",
            segment = 0,
            utf16Offset = chunk1.length,
            seq = 3L,
            replayEpoch = "ep-s",
            nowMs = 3_020L,
        )
        // Replayed overlapping chunk using server raw UTF-16 offset must deduplicate cleanly without re-appending!
        store.overlay.onMessageDelta(
            key = key,
            deltaText = overlapReplay,
            turnId = "turn-secret",
            segment = 0,
            utf16Offset = chunk1.length - 2,
            seq = 4L,
            replayEpoch = "ep-s",
            nowMs = 3_030L,
        )

        val live = store.overlay.snapshotSession(key)!!
        assertEquals(chunk1.length + chunk2.length, live.utf16Offset)
        assertEquals("Auth: hm_<REDACTED> done", live.accumulatedText)

        val written = store.onLifecyclePause(nowMs = 3_040L)
        assertEquals(1, written)
        val draft = db.timelineDao().getItem(key.serverId, key.profileName, key.sessionId, "draft:turn-secret")!!
        assertEquals("Auth: hm_<REDACTED> done", draft.content)
    }

    private class CountingTimelineWriteDriver(
        private val delegate: SQLiteDriver,
        private val counter: AtomicInteger,
    ) : SQLiteDriver by delegate {
        override fun open(fileName: String): SQLiteConnection {
            val conn = delegate.open(fileName)
            return object : SQLiteConnection by conn {
                override fun prepare(sql: String): SQLiteStatement {
                    val normalized = sql.trimStart().uppercase()
                    val isTimelineWrite = (
                        normalized.startsWith("INSERT") ||
                            normalized.startsWith("UPDATE") ||
                            normalized.startsWith("REPLACE")
                        ) && sql.contains("timeline_items", ignoreCase = true)
                    val stmt = conn.prepare(sql)
                    if (!isTimelineWrite) return stmt
                    return object : SQLiteStatement by stmt {
                        override fun step(): Boolean {
                            counter.incrementAndGet()
                            return stmt.step()
                        }
                    }
                }
            }
        }
    }
}
