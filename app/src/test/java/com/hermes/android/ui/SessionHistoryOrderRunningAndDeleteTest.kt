package com.hermes.android.ui

import android.app.Application
import android.os.Looper
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.hermes.android.data.repository.GatewaySessionCoordinator
import com.hermes.android.data.repository.SettingsRepository
import com.hermes.android.database.HermesDatabase
import com.hermes.android.database.HermesDatabaseStore
import com.hermes.android.database.SessionKey
import com.hermes.android.database.entity.ProfileEntity
import com.hermes.android.database.entity.ServerEndpointEntity
import com.hermes.android.database.entity.ServerEntity
import com.hermes.android.database.entity.SessionEntity
import com.hermes.android.protocol.auth.DeviceCredential
import com.hermes.android.protocol.auth.InMemoryDeviceCredentialStore
import com.hermes.android.protocol.client.HermesRestClient
import com.hermes.android.protocol.model.ActiveLiveSessionItem
import com.hermes.android.protocol.model.GatewayEvent
import com.hermes.android.protocol.model.GatewayEventDecoder
import com.hermes.android.protocol.model.RawEventEnvelope
import com.hermes.android.protocol.model.SessionSnapshotResult
import com.hermes.android.protocol.ws.JsonRpcGatewayClient
import com.hermes.android.ui.state.HermesShellViewModel
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SessionHistoryOrderRunningAndDeleteTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun startStubServer(
        handler: (method: String, pathAndQuery: String) -> Pair<Int, String>,
    ): Pair<ServerSocket, String> {
        val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val baseUrl = "http://127.0.0.1:${server.localPort}"
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                thread(isDaemon = true) {
                    socket.use { s ->
                        val reader = s.getInputStream().bufferedReader()
                        val requestLine = reader.readLine() ?: return@use
                        val parts = requestLine.split(" ")
                        val method = parts.getOrNull(0).orEmpty()
                        val pathAndQuery = parts.getOrNull(1).orEmpty()
                        var contentLength = 0
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                            if (line.startsWith("Content-Length:", ignoreCase = true)) {
                                contentLength = line.substringAfter(":").trim().toIntOrNull() ?: 0
                            }
                        }
                        if (contentLength > 0) {
                            val buf = CharArray(contentLength)
                            reader.read(buf, 0, contentLength)
                        }
                        val (code, body) = handler(method, pathAndQuery)
                        val bodyBytes = body.toByteArray(Charsets.UTF_8)
                        val reason = when (code) {
                            200 -> "OK"
                            404 -> "Not Found"
                            409 -> "Conflict"
                            else -> "Error"
                        }
                        val response = buildString {
                            append("HTTP/1.1 $code $reason\r\n")
                            append("Content-Type: application/json\r\n")
                            append("Content-Length: ${bodyBytes.size}\r\n")
                            append("Connection: close\r\n\r\n")
                        }
                        val out = s.getOutputStream()
                        out.write(response.toByteArray(Charsets.UTF_8))
                        out.write(bodyBytes)
                        out.flush()
                    }
                }
            }
        }
        return server to baseUrl
    }

    private fun createVm(
        db: HermesDatabase,
        baseUrl: String,
    ): Pair<HermesShellViewModel, () -> Unit> {
        val store = HermesDatabaseStore(db)
        val credStore = InMemoryDeviceCredentialStore()
        val serverId = "srv-test"
        runBlocking {
            credStore.saveCredential(
                DeviceCredential(
                    serverId = serverId,
                    deviceId = "dev-1",
                    bearerToken = "tok-test-1234",
                )
            )
            db.serverDao().upsertServer(
                ServerEntity(
                    serverId = serverId,
                    serverName = "Test Hermes",
                    deviceId = "dev-1",
                    defaultProfile = "default",
                    isActive = true,
                    lastConnectedAt = 1_000_000L,
                )
            )
            db.serverDao().upsertEndpoints(
                listOf(
                    ServerEndpointEntity(
                        serverId = serverId,
                        url = baseUrl,
                        kind = "lan",
                        priority = 0,
                        allowInsecureLan = true,
                    )
                )
            )
            store.upsertProfile(
                ProfileEntity(
                    serverId = serverId,
                    name = "default",
                    displayName = "Default",
                    isDefault = true,
                    updatedAt = 1_000_000L,
                )
            )
        }
        val restClient = HermesRestClient(credStore, allowLoopbackCleartext = true)
        val clientScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val gatewayClient = JsonRpcGatewayClient(
            scope = clientScope,
            credentialStore = credStore,
            restClient = restClient,
            allowLoopbackCleartext = true,
        )
        val dsFile = File(tempFolder.newFolder("prefs-${System.nanoTime()}"), "settings.preferences_pb")
        val settingsRepo = SettingsRepository(PreferenceDataStoreFactory.create { dsFile })
        val vmStore = ViewModelStore()
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return HermesShellViewModel(
                    store = store,
                    credentialStore = credStore,
                    restClient = restClient,
                    gatewayClient = gatewayClient,
                    settingsRepository = settingsRepo,
                ) as T
            }
        }
        val vm = ViewModelProvider(vmStore, factory)[HermesShellViewModel::class.java]
        val cleanup = {
            vmStore.clear()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            clientScope.cancel()
        }
        return vm to cleanup
    }

    @Test
    fun activeLiveSessionItemOnlyMarksRealTurnStatesAsRunningAndDecodesSessionsChanged() {
        assertFalse(ActiveLiveSessionItem(id = "s1", sessionKey = "s1", status = "idle").isTurnRunning)
        assertFalse(ActiveLiveSessionItem(id = "s2", sessionKey = "s2", status = "starting").isTurnRunning)
        assertFalse(ActiveLiveSessionItem(id = "s3", sessionKey = "s3", status = "").isTurnRunning)
        assertTrue(ActiveLiveSessionItem(id = "s4", sessionKey = "s4", status = "working").isTurnRunning)
        assertTrue(ActiveLiveSessionItem(id = "s5", sessionKey = "s5", status = "waiting").isTurnRunning)
        assertTrue(ActiveLiveSessionItem(id = "s6", sessionKey = "s6", status = "streaming").isTurnRunning)
        assertTrue(ActiveLiveSessionItem(id = "s7", sessionKey = "s7", status = "resuming").isTurnRunning)

        val decoded = GatewayEventDecoder.decode(
            RawEventEnvelope(type = "sessions.changed", payload = JsonObject(emptyMap()))
        )
        assertTrue(decoded is GatewayEvent.SessionsChanged)
    }

    @Test
    fun hydratingOlderSessionAndBookkeepingOpsNeverScrambleConversationOrder() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = HermesDatabase.buildInMemory(app)
        try {
            val store = HermesDatabaseStore(db)
            val coordinator = GatewaySessionCoordinator(store)
            val serverId = "srv-order"
            db.serverDao().upsertServer(
                ServerEntity(serverId = serverId, serverName = "Host", deviceId = "d1", isActive = true),
            )
            store.upsertProfile(ProfileEntity(serverId = serverId, name = "default", displayName = "Default", isDefault = true))
            store.upsertSession(
                SessionEntity(
                    serverId = serverId,
                    profileName = "default",
                    sessionId = "sess-newer",
                    title = "Newer Chat",
                    startedAt = 2_000_000L,
                    lastActiveAt = 2_500_000L,
                )
            )
            store.upsertSession(
                SessionEntity(
                    serverId = serverId,
                    profileName = "default",
                    sessionId = "sess-older",
                    title = "Older Chat",
                    isRunning = true, // Stale running flag from earlier sync
                    startedAt = 1_000_000L,
                    lastActiveAt = 1_500_000L,
                )
            )

            // Opening/hydrating the older session much later MUST NOT jump its lastActiveAt to nowMs,
            // and MUST clear its stale isRunning flag because snapshot.running == false.
            coordinator.ingestSessionSnapshot(
                serverId = serverId,
                profileName = "default",
                snapshot = SessionSnapshotResult(
                    sessionId = "sess-older",
                    messages = listOf(
                        JsonObject(
                            mapOf(
                                "role" to JsonPrimitive("user"),
                                "content" to JsonPrimitive("Old hello"),
                            )
                        )
                    ),
                    running = false,
                    replayEpoch = "ep-2",
                ),
                nowMs = 9_999_999L,
            )

            // Title update, archive toggle, and replay cursor bookkeeping must also preserve lastActiveAt.
            db.sessionDao().updateTitle(serverId, "default", "sess-older", "Renamed Older Chat")
            db.sessionDao().setArchived(serverId, "default", "sess-older", false)
            store.advanceReplayCursor(SessionKey(serverId, "default", "sess-older"), "ep-2", 5L, nowMs = 9_999_999L)

            val ordered = db.sessionDao().listSessions(serverId, "default")
            assertEquals(listOf("sess-newer", "sess-older"), ordered.map { it.sessionId })
            val older = ordered[1]
            assertEquals(1_500_000L, older.lastActiveAt)
            assertFalse("Idle resumed session must clear stale isRunning", older.isRunning)
        } finally {
            db.close()
        }
    }

    @Test
    fun refreshRecentSessionsIgnoresIsActiveAndPrunesServerDeletedSessions() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = HermesDatabase.buildInMemory(app)
        val (server, baseUrl) = startStubServer { method, pathAndQuery ->
            when {
                method == "GET" && pathAndQuery.startsWith("/api/sessions") -> 200 to """
                    {
                      "sessions": [
                        {
                          "id": "sess-other-app",
                          "title": "Started in Kyllene",
                          "preview": "Finished reply",
                          "started_at": 1700001000.0,
                          "last_active": 1700002000.0,
                          "message_count": 4,
                          "is_active": true,
                          "pinned": false,
                          "archived": false
                        },
                        {
                          "id": "sess-earlier",
                          "title": "Earlier chat",
                          "preview": "Earlier reply",
                          "started_at": 1700000100.0,
                          "last_active": 1700000500.0,
                          "message_count": 2,
                          "is_active": false,
                          "pinned": false,
                          "archived": false
                        }
                      ],
                      "total": 2,
                      "limit": 100,
                      "offset": 0
                    }
                """.trimIndent()
                else -> 404 to """{"detail":"Not Found"}"""
            }
        }
        val (vm, cleanup) = createVm(db, baseUrl)
        try {
            // Seed a stale cached session that was deleted in another Hermes app.
            db.sessionDao().upsertSession(
                SessionEntity(
                    serverId = "srv-test",
                    profileName = "default",
                    sessionId = "sess-deleted-elsewhere",
                    title = "Ghost Session",
                    lastActiveAt = 1_800_000_000_000L, // Newer than real sessions to prove stale ghost would have jumped to top
                )
            )
            // Wait for Room observer to load activeServer.
            val startWait = System.currentTimeMillis()
            while (vm.uiState.value.activeServer == null && System.currentTimeMillis() - startWait < 3_000L) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                delay(25L)
            }

            vm.refreshRecentSessionsForActiveProfile()

            val deadline = System.currentTimeMillis() + 5_000L
            while (System.currentTimeMillis() < deadline) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                val rows = db.sessionDao().listSessions("srv-test", "default")
                if (rows.map { it.sessionId } == listOf("sess-other-app", "sess-earlier")) break
                delay(30L)
            }

            val rows = db.sessionDao().listSessions("srv-test", "default")
            assertEquals(listOf("sess-other-app", "sess-earlier"), rows.map { it.sessionId })
            assertFalse(
                "is_active=true in /api/sessions only means loaded/recent, never Running",
                rows.first { it.sessionId == "sess-other-app" }.isRunning,
            )
        } finally {
            cleanup()
            db.close()
            server.close()
        }
    }

    @Test
    fun deleteSessionFallsBackWhenMutationSnapshotMissingAndRemovesLineageSiblings() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = HermesDatabase.buildInMemory(app)
        val requests = CopyOnWriteArrayList<String>()
        val (server, baseUrl) = startStubServer { method, pathAndQuery ->
            requests.add("$method $pathAndQuery")
            when {
                method == "GET" && pathAndQuery.contains("/mutation-snapshot") ->
                    404 to """{"detail":"No such API endpoint: /api/sessions/sess-tip/mutation-snapshot"}"""
                method == "DELETE" && pathAndQuery.startsWith("/api/sessions/sess-tip") ->
                    200 to """{"ok":true,"id":"sess-tip","deleted":true,"deleted_ids":["sess-root","sess-tip"]}"""
                method == "GET" && pathAndQuery.startsWith("/api/sessions") ->
                    // Simulate a stale server response that still includes sess-tip right after delete.
                    200 to """{"sessions":[{"id":"sess-tip","title":"Deleted Chat","last_active":1700002000.0}],"total":1,"limit":100,"offset":0}"""
                else -> 404 to """{"detail":"Not Found"}"""
            }
        }
        val (vm, cleanup) = createVm(db, baseUrl)
        try {
            db.sessionDao().upsertSession(
                SessionEntity(
                    serverId = "srv-test",
                    profileName = "default",
                    sessionId = "sess-root",
                    lineageRootId = "sess-root",
                    title = "Root Link",
                    lastActiveAt = 1_700_001_000_000L,
                )
            )
            db.sessionDao().upsertSession(
                SessionEntity(
                    serverId = "srv-test",
                    profileName = "default",
                    sessionId = "sess-tip",
                    lineageRootId = "sess-root",
                    title = "Deleted Chat",
                    lastActiveAt = 1_700_002_000_000L,
                )
            )
            val startWait = System.currentTimeMillis()
            while (vm.uiState.value.activeServer == null && System.currentTimeMillis() - startWait < 3_000L) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                delay(25L)
            }

            vm.deleteSession("sess-tip", openNewChatIfActive = false)

            val deadline = System.currentTimeMillis() + 5_000L
            while (System.currentTimeMillis() < deadline) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                if (requests.any { it.startsWith("DELETE /api/sessions/sess-tip") } &&
                    vm.uiState.value.chatActionBanner == "Chat deleted"
                ) {
                    break
                }
                delay(30L)
            }

            assertTrue(
                "Must fall back to unfenced DELETE when /mutation-snapshot returns 404",
                requests.any { it.startsWith("DELETE /api/sessions/sess-tip") },
            )
            assertEquals("Chat deleted", vm.uiState.value.chatActionBanner)
            assertTrue(
                "Both tip and lineage sibling must be deleted locally",
                db.sessionDao().listSessions("srv-test", "default").isEmpty(),
            )

            // Even if a stale list response returns sess-tip during the grace window, tombstone prevents resurrection.
            vm.refreshRecentSessionsForActiveProfile()
            delay(250L)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertTrue(
                "Tombstone must prevent stale refresh from resurrecting deleted session",
                db.sessionDao().listSessions("srv-test", "default").isEmpty(),
            )
        } finally {
            cleanup()
            db.close()
            server.close()
        }
    }

    @Test
    fun selectSessionHydratesOlderChatViaRestMessagesAndPreservesRecency() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = HermesDatabase.buildInMemory(app)
        val (server, baseUrl) = startStubServer { method, pathAndQuery ->
            when {
                method == "GET" && pathAndQuery.startsWith("/api/sessions/sess-old-rest/messages") -> 200 to """
                    {
                      "session_id": "sess-old-rest",
                      "profile": "default",
                      "messages": [
                        {"id": 10, "role": "user", "content": "[System: scaffold]", "display_kind": "hidden", "timestamp": 1700000100.0},
                        {"id": 11, "role": "user", "content": "raw prompt", "display_content": "Real older prompt", "timestamp": 1700000110.0},
                        {"id": 12, "role": "assistant", "content": "Real older answer", "timestamp": 1700000120.0}
                      ]
                    }
                """.trimIndent()
                else -> 404 to """{"detail":"Not Found"}"""
            }
        }
        val (vm, cleanup) = createVm(db, baseUrl)
        try {
            db.sessionDao().upsertSession(
                SessionEntity(
                    serverId = "srv-test",
                    profileName = "default",
                    sessionId = "sess-old-rest",
                    title = "Old Archived Chat",
                    startedAt = 1_700_000_100_000L,
                    lastActiveAt = 1_700_000_120_000L,
                )
            )
            val startWait = System.currentTimeMillis()
            while (vm.uiState.value.activeServer == null && System.currentTimeMillis() - startWait < 3_000L) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                delay(25L)
            }

            vm.selectSession("sess-old-rest")

            val deadline = System.currentTimeMillis() + 5_000L
            while (System.currentTimeMillis() < deadline) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                if (vm.uiState.value.timeline.size == 2) break
                delay(30L)
            }

            val timeline = vm.uiState.value.timeline
            assertEquals(listOf("Real older prompt", "Real older answer"), timeline.map { it.content })
            assertEquals(
                1_700_000_120_000L,
                db.sessionDao().getSession("srv-test", "default", "sess-old-rest")!!.lastActiveAt,
            )
        } finally {
            cleanup()
            db.close()
            server.close()
        }
    }

    @Test
    fun ingestSessionSnapshotWithRuntimeIdWritesUnderCanonicalStoredSessionId() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = HermesDatabase.buildInMemory(app)
        try {
            val store = HermesDatabaseStore(db)
            val coordinator = GatewaySessionCoordinator(store)
            val serverId = "srv-alias"
            db.serverDao().upsertServer(
                ServerEntity(serverId = serverId, serverName = "Host", deviceId = "d1", isActive = true)
            )
            store.upsertProfile(ProfileEntity(serverId = serverId, name = "default", displayName = "Default", isDefault = true))
            store.upsertSession(
                SessionEntity(
                    serverId = serverId,
                    profileName = "default",
                    sessionId = "20261125_stored_123",
                    title = "Older Stored Chat",
                    startedAt = 1_000_000L,
                    lastActiveAt = 1_500_000L,
                )
            )

            coordinator.ingestSessionSnapshot(
                serverId = serverId,
                profileName = "default",
                snapshot = SessionSnapshotResult(
                    sessionId = "ws_ephemeral_runtime_999",
                    sessionKey = "20261125_stored_123",
                    resumed = "20261125_stored_123",
                    messages = listOf(
                        JsonObject(mapOf("role" to JsonPrimitive("user"), "content" to JsonPrimitive("Hi from history"))),
                        JsonObject(mapOf("role" to JsonPrimitive("assistant"), "content" to JsonPrimitive("Hello back"))),
                    ),
                    running = false,
                ),
            )

            val sessions = db.sessionDao().listSessions(serverId, "default")
            assertEquals(listOf("20261125_stored_123"), sessions.map { it.sessionId })
            val storedItems = db.timelineDao().listSessionItems(serverId, "default", "20261125_stored_123")
            assertEquals(listOf("Hi from history", "Hello back"), storedItems.map { it.content })
        } finally {
            db.close()
        }
    }

    @Test
    fun hermesUnifiedRuntimeLocalHexSessionIdsHydrateAndDeleteOnServer() = runBlocking {
        val realHermesId = "local-a4943ce9aa070790ad8fa19bc943f1da527fdd8ef2aebda05d314b70a2311c3e"
        assertFalse(com.hermes.android.database.LocalSessionIds.isOfflinePlaceholder(realHermesId))
        assertFalse(com.hermes.android.database.LocalSessionIds.isOfflinePlaceholder("local-a1b2c3d4e5f60718"))
        assertTrue(com.hermes.android.database.LocalSessionIds.isOfflinePlaceholder("offline-12345678-9ab"))
        assertTrue(com.hermes.android.database.LocalSessionIds.isOfflinePlaceholder("local-550e8400-e29"))
        assertTrue(com.hermes.android.database.LocalSessionIds.isOfflinePlaceholder("local-empty-1"))

        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = HermesDatabase.buildInMemory(app)
        val requests = CopyOnWriteArrayList<String>()
        val (server, baseUrl) = startStubServer { method, pathAndQuery ->
            requests.add("$method $pathAndQuery")
            when {
                method == "GET" && pathAndQuery.startsWith("/api/sessions/$realHermesId/messages") -> 200 to """
                    {
                      "session_id": "$realHermesId",
                      "profile": "default",
                      "messages": [
                        {"id": 1, "role": "user", "content": "Recent local-hex prompt", "timestamp": 1700000100.0},
                        {"id": 2, "role": "assistant", "content": "Recent local-hex reply", "timestamp": 1700000110.0}
                      ]
                    }
                """.trimIndent()
                method == "GET" && pathAndQuery.contains("/mutation-snapshot") ->
                    200 to """{"session_id":"$realHermesId","exists":true,"runtime_revision":3,"runtime_generation":1}"""
                method == "DELETE" && pathAndQuery.startsWith("/api/sessions/$realHermesId") ->
                    200 to """{"ok":true,"id":"$realHermesId","deleted":true,"deleted_ids":["$realHermesId"]}"""
                else -> 404 to """{"detail":"Not Found"}"""
            }
        }
        val (vm, cleanup) = createVm(db, baseUrl)
        try {
            db.sessionDao().upsertSession(
                SessionEntity(
                    serverId = "srv-test",
                    profileName = "default",
                    sessionId = realHermesId,
                    title = "Recent Hermes Chat",
                    startedAt = 1_700_000_100_000L,
                    lastActiveAt = 1_700_000_110_000L,
                )
            )
            val startWait = System.currentTimeMillis()
            while (vm.uiState.value.activeServer == null && System.currentTimeMillis() - startWait < 3_000L) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                delay(25L)
            }

            vm.selectSession(realHermesId)
            val loadDeadline = System.currentTimeMillis() + 5_000L
            while (System.currentTimeMillis() < loadDeadline) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                if (vm.uiState.value.timeline.size == 2) break
                delay(30L)
            }
            assertEquals(
                listOf("Recent local-hex prompt", "Recent local-hex reply"),
                vm.uiState.value.timeline.map { it.content },
            )

            vm.deleteSession(realHermesId, openNewChatIfActive = false)
            val deleteDeadline = System.currentTimeMillis() + 5_000L
            while (System.currentTimeMillis() < deleteDeadline) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                if (requests.any { it.startsWith("DELETE /api/sessions/$realHermesId") }) break
                delay(30L)
            }
            assertTrue(
                "Deleting a real Hermes local-<hex> session MUST send DELETE to the server",
                requests.any { it.startsWith("DELETE /api/sessions/$realHermesId") },
            )
            assertTrue(db.sessionDao().listSessions("srv-test", "default").isEmpty())
        } finally {
            cleanup()
            db.close()
            server.close()
        }
    }
}
