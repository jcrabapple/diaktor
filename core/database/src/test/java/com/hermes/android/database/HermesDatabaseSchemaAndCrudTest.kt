package com.hermes.android.database

import android.content.Context
import androidx.sqlite.SQLiteException
import androidx.test.core.app.ApplicationProvider
import com.hermes.android.database.entity.PendingOutboundActionEntity
import com.hermes.android.database.entity.PendingServerRequestEntity
import com.hermes.android.database.entity.ProfileEntity
import com.hermes.android.database.entity.ServerEndpointEntity
import com.hermes.android.database.entity.ServerEntity
import com.hermes.android.database.entity.SessionEntity
import com.hermes.android.database.entity.TimelineItemEntity
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HermesDatabaseSchemaAndCrudTest {

    private lateinit var db: HermesDatabase
    private lateinit var store: HermesDatabaseStore

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = HermesDatabase.buildInMemory(context)
        store = HermesDatabaseStore(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `composite session keys isolate identical sessionId across profiles and resolve canonical Bot Chat`() = runTest {
        val server = ServerEntity(
            serverId = "srv-aurora",
            serverName = "Aurora Home",
            deviceId = "dev-01",
            defaultProfile = "coder",
            isActive = true,
            lastConnectedAt = 1_000L,
        )
        val endpoints = listOf(
            ServerEndpointEntity(
                serverId = "srv-aurora",
                url = "https://aurora.tailnet.ts.net",
                kind = "tailscale",
                priority = 0,
            ),
            ServerEndpointEntity(
                serverId = "srv-aurora",
                url = "https://192.168.1.20:8443",
                kind = "lan",
                spkiSha256 = "sha256_pin_abc123",
                priority = 1,
            ),
        )
        store.upsertServerWithEndpoints(server, endpoints, makeActive = true)
        assertEquals(2, db.serverDao().getEndpoints("srv-aurora").size)

        store.upsertProfile(
            ProfileEntity(
                serverId = "srv-aurora",
                name = "coder",
                displayName = "Software Engineer",
                isDefault = true,
                canonicalBotSessionId = "shared-bot-session",
                updatedAt = 1_000L,
            )
        )
        store.upsertProfile(
            ProfileEntity(
                serverId = "srv-aurora",
                name = "reviewer",
                displayName = "Code Reviewer",
                isDefault = false,
                updatedAt = 1_000L,
            )
        )

        // Identical sessionId ("shared-bot-session") under two distinct profiles on the same server
        val coderKey = SessionKey("srv-aurora", "coder", "shared-bot-session")
        val reviewerKey = SessionKey("srv-aurora", "reviewer", "shared-bot-session")

        store.upsertSession(
            SessionEntity(
                serverId = coderKey.serverId,
                profileName = coderKey.profileName,
                sessionId = coderKey.sessionId,
                title = "Coder Canonical Chat",
                isCanonicalBotChat = true,
                replayEpoch = "ep-coder",
                lastSeq = 10L,
                startedAt = 1_000L,
                lastActiveAt = 1_100L,
            )
        )
        store.upsertSession(
            SessionEntity(
                serverId = reviewerKey.serverId,
                profileName = reviewerKey.profileName,
                sessionId = reviewerKey.sessionId,
                title = "Bot Chat",
                isCanonicalBotChat = false,
                replayEpoch = "ep-reviewer",
                lastSeq = 3L,
                startedAt = 1_000L,
                lastActiveAt = 1_200L,
            )
        )

        store.commitUserMessage(coderKey, itemId = "u1", content = "Implement Room entities", nowMs = 1_300L)
        store.commitUserMessage(reviewerKey, itemId = "u1", content = "Audit wire fixtures", nowMs = 1_400L)

        val coderItems = db.timelineDao().listSessionItems("srv-aurora", "coder", "shared-bot-session")
        val reviewerItems = db.timelineDao().listSessionItems("srv-aurora", "reviewer", "shared-bot-session")
        assertEquals(1, coderItems.size)
        assertEquals("Implement Room entities", coderItems.single().content)
        assertEquals(1, reviewerItems.size)
        assertEquals("Audit wire fixtures", reviewerItems.single().content)

        // Canonical Bot Chat lookup: explicit flag wins on coder, fallback title == 'Bot Chat' matches on reviewer
        val coderBot = store.findCanonicalBotChat("srv-aurora", "coder")
        assertNotNull(coderBot)
        assertEquals("Coder Canonical Chat", coderBot!!.title)

        val reviewerBot = store.findCanonicalBotChat("srv-aurora", "reviewer")
        assertNotNull(reviewerBot)
        assertEquals("Bot Chat", reviewerBot!!.title)
    }

    @Test
    fun `clientTurnId and serverRowId unique indexes deduplicate voice turns while allowing multiple NULLs`() = runTest {
        seedServerProfileSession("srv-1", "default", "sess-1")
        val key = SessionKey("srv-1", "default", "sess-1")

        // Multiple text items with NULL clientTurnId and NULL serverRowId must coexist
        store.commitUserMessage(key, itemId = "u-1", content = "First text message", nowMs = 100L)
        store.commitUserMessage(key, itemId = "u-2", content = "Second text message", nowMs = 200L)
        assertEquals(2, db.timelineDao().countSessionItems("srv-1", "default", "sess-1"))

        // Voice turn inserted then retried with serverRowId ack upgrades in-place without duplicating
        store.commitVoiceTranscriptTurn(
            key = key,
            clientTurnId = "vt-turn-001",
            role = "user",
            text = "Spoken turn",
            serverRowId = null,
            status = "pending",
            nowMs = 300L,
        )
        store.commitVoiceTranscriptTurn(
            key = key,
            clientTurnId = "vt-turn-001",
            role = "user",
            text = "Spoken turn",
            serverRowId = 77L,
            status = "committed",
            nowMs = 350L,
        )
        assertEquals(3, db.timelineDao().countSessionItems("srv-1", "default", "sess-1"))
        val voiceItem = db.timelineDao().findByClientTurnId("srv-1", "default", "sess-1", "vt-turn-001")
        assertNotNull(voiceItem)
        assertEquals(77L, voiceItem!!.serverRowId)
        assertEquals("committed", voiceItem.status)

        // Raw strict insert violating unique (serverId, profileName, sessionId, clientTurnId) is rejected by SQLite
        try {
            db.timelineDao().insertStrict(
                TimelineItemEntity(
                    serverId = "srv-1",
                    profileName = "default",
                    sessionId = "sess-1",
                    itemId = "distinct-item-id-conflict",
                    clientTurnId = "vt-turn-001",
                    role = "user",
                    itemKind = "voice_transcript",
                    content = "Duplicate turn id",
                    createdAt = 400L,
                )
            )
            fail("Expected SQLite unique constraint failure for duplicate clientTurnId")
        } catch (_: SQLiteException) {
            // Expected
        }
    }

    @Test
    fun `unpairAndWipeServer cascades across endpoints profiles sessions timeline requests and outbox`() = runTest {
        seedServerProfileSession("srv-wipe", "default", "sess-wipe")
        seedServerProfileSession("srv-keep", "default", "sess-keep")

        val wipeKey = SessionKey("srv-wipe", "default", "sess-wipe")
        val keepKey = SessionKey("srv-keep", "default", "sess-keep")

        store.commitUserMessage(wipeKey, itemId = "m1", content = "Wipe me", nowMs = 100L)
        store.commitUserMessage(keepKey, itemId = "m1", content = "Keep me", nowMs = 100L)

        store.upsertPendingServerRequest(
            PendingServerRequestEntity(
                serverId = "srv-wipe",
                requestId = "srq-1",
                profileName = "default",
                sessionId = "sess-wipe",
                kind = "approval",
                method = "approval",
                payloadJson = """{"command":"ls -la"}""",
                createdAt = 110L,
            )
        )
        store.enqueueOutboundAction(
            PendingOutboundActionEntity(
                idempotencyKey = "sub-wipe-1",
                serverId = "srv-wipe",
                profileName = "default",
                sessionId = "sess-wipe",
                actionType = "prompt.submit",
                payloadJson = """{"text":"hello"}""",
                createdAt = 120L,
            )
        )
        store.overlay.onMessageDelta(wipeKey, deltaText = "in-flight delta")

        store.unpairAndWipeServer("srv-wipe")

        assertNull(db.serverDao().getServer("srv-wipe"))
        assertTrue(db.serverDao().getEndpoints("srv-wipe").isEmpty())
        assertTrue(db.profileDao().listProfiles("srv-wipe").isEmpty())
        assertTrue(db.sessionDao().listSessions("srv-wipe", "default").isEmpty())
        assertEquals(0, db.timelineDao().countSessionItems("srv-wipe", "default", "sess-wipe"))
        assertTrue(db.pendingRequestDao().listOpenRequestsForServer("srv-wipe").isEmpty())
        assertTrue(db.outboundActionDao().listPendingForServer("srv-wipe").isEmpty())
        assertNull(store.overlay.snapshotSession(wipeKey))

        // Sibling server remains completely intact
        assertNotNull(db.serverDao().getServer("srv-keep"))
        assertEquals(1, db.timelineDao().countSessionItems("srv-keep", "default", "sess-keep"))
    }

    @Test
    fun `NB5 recordProfileActivity coalesces identical snapshots and pruneInactiveSessions preserves protected chats`() = runTest {
        seedServerProfileSession("srv-nb5", "coder", "bot-session", isBotChat = true, lastActiveAt = 100L)

        // First activity snapshot writes to Room
        val wroteFirst = store.recordProfileActivity(
            serverId = "srv-nb5",
            profileName = "coder",
            sessionId = "bot-session",
            unreadCount = 2,
            openRequestCount = 1,
            pendingRequestKinds = listOf("approval"),
            nowMs = 500L,
        )
        assertTrue(wroteFirst)
        assertEquals(500L, db.profileDao().getProfile("srv-nb5", "coder")?.updatedAt)

        // Identical tick 1 second later is coalesced in memory (zero SQLite write)
        val wroteDuplicate = store.recordProfileActivity(
            serverId = "srv-nb5",
            profileName = "coder",
            sessionId = "bot-session",
            unreadCount = 2,
            openRequestCount = 1,
            pendingRequestKinds = listOf("approval"),
            nowMs = 1_500L,
        )
        assertFalse(wroteDuplicate)
        assertEquals(500L, db.profileDao().getProfile("srv-nb5", "coder")?.updatedAt)

        // Retention check: Bot Chat, pinned session, and outbox-pending session survive prune; old regular session trims
        val botKey = SessionKey("srv-nb5", "coder", "bot-session")
        val pinnedKey = SessionKey("srv-nb5", "coder", "pinned-old")
        val outboxKey = SessionKey("srv-nb5", "coder", "outbox-old")
        val staleKey = SessionKey("srv-nb5", "coder", "stale-old")

        store.upsertSession(SessionEntity("srv-nb5", "coder", "pinned-old", isPinned = true, lastActiveAt = 100L))
        store.upsertSession(SessionEntity("srv-nb5", "coder", "outbox-old", lastActiveAt = 100L))
        store.upsertSession(SessionEntity("srv-nb5", "coder", "stale-old", lastActiveAt = 100L))

        store.commitUserMessage(botKey, "m1", "bot msg", nowMs = 100L)
        store.commitUserMessage(pinnedKey, "m1", "pinned msg", nowMs = 100L)
        store.commitUserMessage(outboxKey, "m1", "outbox msg", nowMs = 100L)
        store.commitUserMessage(staleKey, "m1", "stale msg", nowMs = 100L)

        // Force lastActiveAt back to 100L after commitUserMessage bumped it
        db.sessionDao().upsertSession(db.sessionDao().getSession("srv-nb5", "coder", "bot-session")!!.copy(lastActiveAt = 100L))
        db.sessionDao().upsertSession(db.sessionDao().getSession("srv-nb5", "coder", "pinned-old")!!.copy(lastActiveAt = 100L))
        db.sessionDao().upsertSession(db.sessionDao().getSession("srv-nb5", "coder", "outbox-old")!!.copy(lastActiveAt = 100L))
        db.sessionDao().upsertSession(db.sessionDao().getSession("srv-nb5", "coder", "stale-old")!!.copy(lastActiveAt = 100L))

        store.enqueueOutboundAction(
            PendingOutboundActionEntity(
                idempotencyKey = "pending-sub",
                serverId = "srv-nb5",
                profileName = "coder",
                sessionId = "outbox-old",
                actionType = "prompt.submit",
                payloadJson = """{"text":"unsent"}""",
                status = "queued",
                createdAt = 100L,
            )
        )

        val pruned = store.pruneInactiveSessions(maxAgeMs = 1_000L, keepPerProfile = 1, nowMs = 10_000L)
        assertEquals(1, pruned)
        assertEquals(1, db.timelineDao().countSessionItems("srv-nb5", "coder", "bot-session"))
        assertEquals(1, db.timelineDao().countSessionItems("srv-nb5", "coder", "pinned-old"))
        assertEquals(1, db.timelineDao().countSessionItems("srv-nb5", "coder", "outbox-old"))
        assertEquals(0, db.timelineDao().countSessionItems("srv-nb5", "coder", "stale-old"))
    }

    @Test
    fun `commitMessageComplete merges duplicate optimistic user row without UNIQUE serverRowId crash`() = runTest {
        seedServerProfileSession("srv-live", "default", "sess-live-1")
        val key = SessionKey("srv-live", "default", "sess-live-1")

        // 1. Optimistic local user message inserted on send
        store.commitUserMessage(
            key = key,
            itemId = "user:sub-1",
            content = "Run both tasks",
            submissionId = "sub-1",
            serverRowId = null,
            status = "pending",
            nowMs = 1_000L,
        )
        // 2. While switching between two live sessions, history hydration also inserts the server user row
        store.commitUserMessage(
            key = key,
            itemId = "row:42",
            content = "Run both tasks",
            submissionId = null,
            serverRowId = 42L,
            status = "committed",
            nowMs = 1_050L,
        )
        assertEquals(2, db.timelineDao().countSessionItems("srv-live", "default", "sess-live-1"))

        // 3. message.complete arrives with userRowId = 42 and submissionId = "sub-1"
        store.commitMessageComplete(
            key = key,
            text = "All done!",
            submissionId = "sub-1",
            serverRowId = 43L,
            userRowId = 42L,
            nowMs = 2_000L,
        )

        val items = db.timelineDao().listSessionItems("srv-live", "default", "sess-live-1")
        assertEquals(2, items.size) // Deduplicated user row + assistant row
        val userRow = items.single { it.role == "user" }
        assertEquals("row:42", userRow.itemId)
        assertEquals(42L, userRow.serverRowId)
        assertEquals("sub-1", userRow.submissionId)
        assertEquals(1_000L, userRow.createdAt)
    }

    @Test
    fun `commitMessageComplete ignores unrelated unacked user row when userRowId already exists`() = runTest {
        seedServerProfileSession("srv-live2", "default", "sess-live-2")
        val key = SessionKey("srv-live2", "default", "sess-live-2")

        // Earlier user message that never received a serverRowId
        store.commitUserMessage(
            key = key,
            itemId = "user:sub-old",
            content = "Earlier unacked prompt",
            submissionId = "sub-old",
            serverRowId = null,
            status = "committed",
            nowMs = 500L,
        )
        // Canonical server row for the active turn already hydrated by history sync
        store.commitUserMessage(
            key = key,
            itemId = "row:99",
            content = "Current prompt",
            submissionId = null,
            serverRowId = 99L,
            status = "committed",
            nowMs = 1_000L,
        )

        // message.complete arrives for sub-new with userRowId = 99 (sub-new optimistic row already replaced)
        store.commitMessageComplete(
            key = key,
            text = "Completed reply",
            submissionId = "sub-new",
            serverRowId = 100L,
            userRowId = 99L,
            nowMs = 2_000L,
        )

        val items = db.timelineDao().listSessionItems("srv-live2", "default", "sess-live-2")
        assertEquals(3, items.size)
        assertNull(items.single { it.itemId == "user:sub-old" }.serverRowId)
        val hydratedUser = items.single { it.itemId == "row:99" }
        assertEquals(99L, hydratedUser.serverRowId)
        assertEquals("sub-new", hydratedUser.submissionId)
    }

    @Test
    fun `upsertDeduped merges separate clientTurnId and serverRowId rows without UNIQUE violation`() = runTest {
        seedServerProfileSession("srv-merge", "default", "sess-merge")
        val key = SessionKey("srv-merge", "default", "sess-merge")

        store.commitVoiceTranscriptTurn(
            key = key,
            clientTurnId = "ct-10",
            role = "user",
            text = "Voice prompt",
            serverRowId = null,
            status = "pending",
            nowMs = 1_000L,
        )
        store.commitUserMessage(
            key = key,
            itemId = "row:77",
            content = "Voice prompt",
            serverRowId = 77L,
            status = "committed",
            nowMs = 1_050L,
        )
        assertEquals(2, db.timelineDao().countSessionItems("srv-merge", "default", "sess-merge"))

        // Ack arrives linking ct-10 and serverRowId 77
        store.commitVoiceTranscriptTurn(
            key = key,
            clientTurnId = "ct-10",
            role = "user",
            text = "Voice prompt",
            serverRowId = 77L,
            status = "committed",
            nowMs = 1_100L,
        )

        val items = db.timelineDao().listSessionItems("srv-merge", "default", "sess-merge")
        assertEquals(1, items.size)
        assertEquals("ct-10", items.single().clientTurnId)
        assertEquals(77L, items.single().serverRowId)
    }

    private suspend fun seedServerProfileSession(
        serverId: String,
        profileName: String,
        sessionId: String,
        isBotChat: Boolean = false,
        lastActiveAt: Long = 1_000L,
    ) {
        store.upsertServerWithEndpoints(
            server = ServerEntity(
                serverId = serverId,
                serverName = serverId,
                deviceId = "dev-$serverId",
                defaultProfile = profileName,
                isActive = true,
                lastConnectedAt = lastActiveAt,
            ),
            endpoints = listOf(
                ServerEndpointEntity(
                    serverId = serverId,
                    url = "https://$serverId.ts.net",
                    kind = "tailscale",
                )
            ),
        )
        store.upsertProfile(
            ProfileEntity(
                serverId = serverId,
                name = profileName,
                displayName = profileName,
                isDefault = true,
                updatedAt = lastActiveAt,
            )
        )
        store.upsertSession(
            SessionEntity(
                serverId = serverId,
                profileName = profileName,
                sessionId = sessionId,
                title = if (isBotChat) "Bot Chat" else "Session $sessionId",
                isCanonicalBotChat = isBotChat,
                startedAt = lastActiveAt,
                lastActiveAt = lastActiveAt,
            )
        )
    }
}
