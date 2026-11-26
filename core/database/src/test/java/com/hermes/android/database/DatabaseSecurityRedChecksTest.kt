package com.hermes.android.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.hermes.android.database.entity.PendingOutboundActionEntity
import com.hermes.android.database.entity.PendingServerRequestEntity
import com.hermes.android.database.entity.ProfileEntity
import com.hermes.android.database.entity.ServerEndpointEntity
import com.hermes.android.database.entity.ServerEntity
import com.hermes.android.database.entity.SessionEntity
import com.hermes.android.database.entity.TimelineItemEntity
import java.io.File
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Verifies `REDCHECK-D1` (`WAVE2_ANDROID_SPEC.md` §4.2.6, §4.5, §6.3):
 * Room entities, DAOs, and [HermesDatabaseStore] refuse Lane B prompts (`sudo`, `secret`,
 * `vault.*`), bearer tokens, WS tickets, pair codes, and Gemini ephemeral tokens, and redact
 * inline tokens before writing transcript rows to disk.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DatabaseSecurityRedChecksTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `REDCHECK-D1 PendingServerRequestEntity and HermesDatabaseStore reject Lane B kinds and credential payloads`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = HermesDatabase.buildInMemory(context)
        try {
            val store = HermesDatabaseStore(db)
            db.serverDao().upsertServer(ServerEntity("srv-sec", "Sec Host", "dev-sec", isActive = true))
            db.profileDao().upsertProfile(ProfileEntity("srv-sec", "default", "Default"))
            db.sessionDao().upsertSession(SessionEntity("srv-sec", "default", "sess-sec"))

            val forbiddenKindsAndMethods = listOf(
                "sudo" to "sudo",
                "secret" to "secret",
                "display.install.sudo" to "display.install.sudo",
                "vault.unlock_prompt" to "vault.unlock_prompt",
                "vault.code" to "vault.code",
                "vault.save_login" to "vault.save_login",
                "approval" to "secret",
                "approval" to "vault.code",
            )
            for ((kind, method) in forbiddenKindsAndMethods) {
                assertThrowsIllegalArgument("kind=$kind method=$method") {
                    PendingServerRequestEntity(
                        serverId = "srv-sec",
                        requestId = "srq-forbidden",
                        profileName = "default",
                        sessionId = "sess-sec",
                        kind = kind,
                        method = method,
                        payloadJson = """{"prompt":"Enter secret"}""",
                        createdAt = 100L,
                    )
                }
            }

            val forbiddenPayloads = listOf(
                """{"bearer_token":"hm_dev_0123456789ab_secret_value"}""",
                """{"token":"auth_tokens/ephemeral_gemini_live_secret_123"}""",
                """{"pair_code":"ABCD-1234"}""",
                """{"ws_ticket":"wstick_single_use_999"}""",
                """{"raw":"hm_dev_abcdef012345_leak"}""",
                """{"subprotocol":"hermes-gateway-ticket.secret123"}""",
            )
            for (payload in forbiddenPayloads) {
                assertThrowsIllegalArgument("payload=$payload") {
                    val req = PendingServerRequestEntity(
                        serverId = "srv-sec",
                        requestId = "srq-token",
                        profileName = "default",
                        sessionId = "sess-sec",
                        kind = "approval",
                        method = "approval",
                        payloadJson = payload,
                        createdAt = 100L,
                    )
                    store.upsertPendingServerRequest(req)
                }
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun `REDCHECK-D1 all Room entity constructors reject raw bearer tokens Gemini tokens WS tickets and query secrets`() {
        val rawBearer = "hm_dev_0123456789ab_super_secret_device_bearer"
        val rawGemini = "auth_tokens/gemini_ephemeral_token_xyz987"
        val rawTicket = "wstick_ephemeral_ws_ticket_456"

        assertThrowsIllegalArgument("ServerEntity cachedSkinJson bearer") {
            ServerEntity(
                serverId = "srv-1",
                serverName = "Host",
                deviceId = "dev-1",
                cachedSkinJson = """{"bearer_token":"$rawBearer"}""",
            )
        }
        assertThrowsIllegalArgument("ServerEndpointEntity query token") {
            ServerEndpointEntity(
                serverId = "srv-1",
                url = "https://host.ts.net/api/ws?token=$rawBearer",
                kind = "tailscale",
            )
        }
        assertThrowsIllegalArgument("ProfileEntity description gemini token") {
            ProfileEntity(
                serverId = "srv-1",
                name = "default",
                displayName = "Default",
                description = "Token $rawGemini",
            )
        }
        assertThrowsIllegalArgument("SessionEntity preview ws ticket") {
            SessionEntity(
                serverId = "srv-1",
                profileName = "default",
                sessionId = "sess-1",
                preview = "Ticket $rawTicket",
            )
        }
        assertThrowsIllegalArgument("TimelineItemEntity raw bearer") {
            TimelineItemEntity(
                serverId = "srv-1",
                profileName = "default",
                sessionId = "sess-1",
                itemId = "i-1",
                role = "assistant",
                content = "Leaked $rawBearer",
                createdAt = 100L,
            )
        }
        assertThrowsIllegalArgument("PendingOutboundActionEntity pair_code") {
            PendingOutboundActionEntity(
                idempotencyKey = "idem-1",
                serverId = "srv-1",
                profileName = "default",
                sessionId = "sess-1",
                actionType = "prompt.submit",
                payloadJson = """{"pair_code":"948271"}""",
                createdAt = 100L,
            )
        }
        assertThrowsIllegalArgument("PendingOutboundActionEntity vault action") {
            PendingOutboundActionEntity(
                idempotencyKey = "idem-2",
                serverId = "srv-1",
                profileName = "default",
                sessionId = "sess-1",
                actionType = "vault.save_login",
                payloadJson = """{"site":"example.com"}""",
                createdAt = 100L,
            )
        }
    }

    @Test
    fun `REDCHECK-D1 HermesDatabaseStore masks inline secrets before writing SQLite bytes to disk`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbDir = tempFolder.newFolder("redacted_sqlite")
        val dbFile = File(dbDir, HermesDatabase.DATABASE_NAME)
        val db = HermesDatabase.buildFileDatabase(context, dbFile)
        val rawBearer = "hm_dev_deadbeefcafe_ultra_secret_bearer_token"
        val rawGemini = "auth_tokens/live_ephemeral_secret_abc999"
        val rawTicket = "wstick_live_ticket_secret_777"

        try {
            val store = HermesDatabaseStore(db)
            val key = SessionKey("srv-disk", "default", "sess-disk")
            db.serverDao().upsertServer(ServerEntity(key.serverId, "Disk Host", "dev-disk", isActive = true))
            db.profileDao().upsertProfile(ProfileEntity(key.serverId, key.profileName, "Default"))
            db.sessionDao().upsertSession(SessionEntity(key.serverId, key.profileName, key.sessionId))

            store.commitUserMessage(
                key = key,
                itemId = "u-secret",
                content = "Check bearer $rawBearer and gemini $rawGemini",
                nowMs = 100L,
            )
            store.overlay.onMessageDelta(
                key = key,
                deltaText = "Ticket was $rawTicket and {\"pair_code\":\"ZXCV12\"}",
                turnId = "t-secret",
                nowMs = 110L,
            )
            store.commitMessageComplete(
                key = key,
                turnId = "t-secret",
                nowMs = 120L,
            )
        } finally {
            db.close()
        }

        // Scan raw SQLite file + WAL/SHM siblings on disk: zero secret substrings may exist anywhere
        val allBytes = dbDir.listFiles().orEmpty()
            .filter { it.isFile }
            .joinToString("\n") { it.readBytes().toString(StandardCharsets.ISO_8859_1) }

        assertFalse("Raw bearer token leaked into SQLite file", allBytes.contains("ultra_secret_bearer_token"))
        assertFalse("Raw Gemini ephemeral token leaked into SQLite file", allBytes.contains("live_ephemeral_secret_abc999"))
        assertFalse("Raw WS ticket leaked into SQLite file", allBytes.contains("live_ticket_secret_777"))
        assertFalse("Raw pair_code leaked into SQLite file", allBytes.contains("ZXCV12"))
        assertTrue("Expected <REDACTED> marker in persisted row", allBytes.contains("<REDACTED>"))
    }

    private inline fun assertThrowsIllegalArgument(label: String, block: () -> Unit) {
        try {
            block()
            fail("Expected IllegalArgumentException for $label")
        } catch (_: IllegalArgumentException) {
            // Expected
        }
    }
}
