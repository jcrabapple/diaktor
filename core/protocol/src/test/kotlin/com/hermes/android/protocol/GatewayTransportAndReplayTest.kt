package com.hermes.android.protocol

import app.cash.turbine.test
import com.hermes.android.protocol.auth.DeviceCredential
import com.hermes.android.protocol.auth.InMemoryDeviceCredentialStore
import com.hermes.android.protocol.client.HermesRestClient
import com.hermes.android.protocol.model.EndpointDescriptor
import com.hermes.android.protocol.model.EndpointKind
import com.hermes.android.protocol.model.GatewayEvent
import com.hermes.android.protocol.model.JsonRpcErrorCodes
import com.hermes.android.protocol.model.ProfilesListParams
import com.hermes.android.protocol.model.ProfilesListResult
import com.hermes.android.protocol.model.ServerRequestPayload
import com.hermes.android.protocol.network.EndpointProber
import com.hermes.android.protocol.ws.BackpressureException
import com.hermes.android.protocol.ws.ConnectionState
import com.hermes.android.protocol.ws.GatewayHeartbeatTimeoutException
import com.hermes.android.protocol.ws.GatewayWebSocketSession
import com.hermes.android.protocol.ws.GatewayWebSocketTransport
import com.hermes.android.protocol.ws.IncomingServerRequest
import com.hermes.android.protocol.ws.JsonRpcGatewayClient
import com.hermes.android.protocol.ws.JsonRpcRequestChannel
import com.hermes.android.protocol.ws.ReplayCursorTracker
import com.hermes.android.protocol.ws.TransportCloseSignal
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Transport, multiplexing, unknown-payload resilience, `gateway.ping` heartbeat, `replayHold`
 * deduplication, `open_requests` hydration, `snapshot_required` gap, and `EndpointProber` tests
 * (`WAVE2_ANDROID_SPEC.md` §§3.3, 3.4, 6.3.2, 6.3.3).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class GatewayTransportAndReplayTest {

    private fun readFixtureText(name: String): String {
        val stream = requireNotNull(javaClass.classLoader?.getResourceAsStream("wave1/$name"))
        return stream.use { it.readBytes().toString(StandardCharsets.UTF_8) }
    }

    private fun readFixtureObject(name: String): JsonObject =
        HermesJson.parseToJsonElement(readFixtureText(name)).jsonObject

    @Test
    fun `unknown future event preserves seq and raw payload while unknown server request auto-replies -32601`() = runTest {
        val receivedEvents = CopyOnWriteArrayList<com.hermes.android.protocol.model.RawEventEnvelope>()
        val channel = JsonRpcRequestChannel(
            parentScope = backgroundScope,
            clockMs = { currentTime },
            onRawEvent = { receivedEvents.add(it) },
        )

        // 1. Unknown future event with seq = 42 and extra fields
        channel.handleFrame(
            """{"jsonrpc":"2.0","method":"event","params":{"type":"future.widget.v9","session_id":"local-s1","seq":42,"replay_epoch":"ep_1","payload":{"widget_id":"w9","nested":{"a":1}}}}"""
        )
        assertEquals(1, receivedEvents.size)
        val decoded = com.hermes.android.protocol.model.GatewayEventDecoder.decode(receivedEvents[0])
        assertTrue(decoded is GatewayEvent.Unknown)
        val unknown = decoded as GatewayEvent.Unknown
        assertEquals(42L, unknown.meta.seq)
        assertEquals("future.widget.v9", unknown.rawType)
        assertEquals("w9", unknown.rawPayload["widget_id"]?.jsonPrimitive?.content)

        // 2. Unknown server request -> auto-replies -32601
        channel.handleFrame(
            """{"jsonrpc":"2.0","id":"srq-fut1","method":"future.prompt","params":{"session_id":"local-s1","foo":"bar"}}"""
        )
        val replyJson = HermesJson.parseToJsonElement(channel.outboundFrames.receive()).jsonObject
        assertEquals("srq-fut1", replyJson["id"]?.jsonPrimitive?.content)
        val errorObj = replyJson["error"]!!.jsonObject
        assertEquals(JsonRpcErrorCodes.METHOD_NOT_FOUND, errorObj["code"]?.jsonPrimitive?.content?.toInt())

        // 3. Crashing handler -> auto-replies -32603 and settles only once
        channel.addServerRequestHandler {
            throw IllegalStateException("simulated UI handler crash")
        }
        channel.handleFrame(
            """{"jsonrpc":"2.0","id":"srq-crash1","method":"approval","params":{"session_id":"s1","request_id":"r1"}}"""
        )
        val crashReply = HermesJson.parseToJsonElement(channel.outboundFrames.receive()).jsonObject
        assertEquals("srq-crash1", crashReply["id"]?.jsonPrimitive?.content)
        assertEquals(
            JsonRpcErrorCodes.INTERNAL_ERROR,
            crashReply["error"]!!.jsonObject["code"]?.jsonPrimitive?.content?.toInt(),
        )
        channel.close()
    }

    @Test
    fun `multiplexed correlation, bounded outbound backpressure, and gateway ping Doze grace vs timeout`() = runTest {
        var timeoutErr: GatewayHeartbeatTimeoutException? = null
        val channel = JsonRpcRequestChannel(
            parentScope = backgroundScope,
            outboundCapacity = 4,
            heartbeatIntervalMs = 20_000L,
            heartbeatDeadlineMs = 45_000L,
            clockMs = { currentTime },
            onHeartbeatTimeout = { timeoutErr = it },
        )

        // 1. Out-of-order multiplexed RPC correlation
        val call1 = async {
            channel.request(
                "profiles.list",
                ProfilesListParams.serializer(),
                ProfilesListParams(includeSessions = true),
                ProfilesListResult.serializer(),
            )
        }
        val call2 = async {
            channel.request(
                "profiles.list",
                ProfilesListParams.serializer(),
                ProfilesListParams(profile = "work", includeSessions = false),
                ProfilesListResult.serializer(),
            )
        }
        runCurrent()

        val frame1 = HermesJson.parseToJsonElement(channel.outboundFrames.receive()).jsonObject
        val frame2 = HermesJson.parseToJsonElement(channel.outboundFrames.receive()).jsonObject
        val id1 = frame1["id"]!!.jsonPrimitive.content
        val id2 = frame2["id"]!!.jsonPrimitive.content

        // Answer call2 BEFORE call1
        channel.handleFrame("""{"jsonrpc":"2.0","id":"$id2","result":{"profiles":[{"name":"work"}],"bot_mode_protocol":true,"install_id":"inst-2"}}""")
        channel.handleFrame("""{"jsonrpc":"2.0","id":"$id1","result":{"profiles":[{"name":"default","canonical_session":{"id":"root-1","resolved_id":"tip-9","title":"Bot Chat"}}],"bot_mode_protocol":true,"install_id":"inst-1"}}""")

        assertEquals("inst-2", call2.await().installId)
        val res1 = call1.await()
        assertEquals("tip-9", res1.profiles[0].canonicalSession?.effectiveSessionId)

        // 2. Bounded outbound queue backpressure (capacity = 4)
        repeat(4) { i ->
            channel.enqueueRawFrame("""{"jsonrpc":"2.0","id":"fill-$i","method":"ping","params":{}}""")
        }
        try {
            channel.enqueueRawFrame("""{"jsonrpc":"2.0","id":"overflow","method":"ping","params":{}}""")
            fail("Expected BackpressureException when outbound queue is full")
        } catch (_: BackpressureException) {
            // Expected
        }
        repeat(4) { channel.outboundFrames.receive() }

        // 3. gateway.ready triggers client.capabilities x2 + gateway.ping every 20s
        channel.handleFrame(readFixtureText("gateway.ready.json"))
        runCurrent()
        val cap1 = HermesJson.parseToJsonElement(channel.outboundFrames.receive()).jsonObject
        assertEquals("client.capabilities", cap1["method"]?.jsonPrimitive?.content)
        assertEquals("true", cap1["params"]?.jsonObject?.get("server_requests")?.jsonPrimitive?.content)
        val cap1Id = cap1["id"]!!.jsonPrimitive.content
        channel.handleFrame("""{"jsonrpc":"2.0","id":"$cap1Id","result":{"server_requests":["approval","clarify"],"declines_not_shown":true,"canonical_clarify_batch":true,"client_activity":false}}""")
        runCurrent()
        assertTrue(channel.backendCountsDeclines)
        assertTrue(channel.backendClarifyBatch)

        val cap2 = HermesJson.parseToJsonElement(channel.outboundFrames.receive()).jsonObject
        assertEquals("client.capabilities", cap2["method"]?.jsonPrimitive?.content)
        val cap2Id = cap2["id"]!!.jsonPrimitive.content
        channel.handleFrame("""{"jsonrpc":"2.0","id":"$cap2Id","result":{"server_requests":[]}}""")
        runCurrent()

        // Advance 20s -> first gateway.ping sent
        advanceTimeBy(20_000L)
        runCurrent()
        val ping1 = HermesJson.parseToJsonElement(channel.outboundFrames.receive()).jsonObject
        assertEquals("gateway.ping", ping1["method"]?.jsonPrimitive?.content)
        val ping1Id = ping1["id"]!!.jsonPrimitive.content

        // Answer ping1 at t=25s
        advanceTimeBy(5_000L)
        channel.handleFrame("""{"jsonrpc":"2.0","id":"$ping1Id","result":{"pong":true}}""")
        assertNull(timeoutErr)

        // Advance without answering subsequent pings past 45s deadline -> heartbeat timeout fires
        advanceTimeBy(15_000L) // t=40s -> ping2 sent
        runCurrent()
        val ping2 = HermesJson.parseToJsonElement(channel.outboundFrames.receive()).jsonObject
        assertEquals("gateway.ping", ping2["method"]?.jsonPrimitive?.content)

        advanceTimeBy(20_000L) // t=60s -> ping3 sent (35s since t=25s liveness)
        runCurrent()
        channel.outboundFrames.receive()

        advanceTimeBy(20_000L) // t=80s -> 55s >= 45s since t=25s liveness, on-time ticks -> timeout!
        runCurrent()
        assertNotNull("Expected heartbeat timeout after >45s unanswered silence", timeoutErr)
        channel.close()
    }

    @Test
    fun `replayHold parks live seq 16 during session events since, hydrates open_requests, and deduplicates seq 15`() = runTest {
        val authRoot = readFixtureObject("auth_pair.json")
        val ticketJson = authRoot.getValue("ws_ticket_response").toString()
        val readyText = readFixtureText("gateway.ready.json")
        val replayFixture = readFixtureObject("session.events.since.json")
        val catchUpResultObj = replayFixture.getValue("catch_up_response").jsonObject.getValue("result")
        val snapshotResultObj = replayFixture.getValue("snapshot_required_response").jsonObject.getValue("result")

        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).addHeader("Content-Type", "application/json").setBody(ticketJson))
        server.enqueue(MockResponse().setResponseCode(200).addHeader("Content-Type", "application/json").setBody(ticketJson))
        server.start()

        try {
            val store = InMemoryDeviceCredentialStore()
            store.saveCredential(
                DeviceCredential(
                    serverId = "srv-replay",
                    deviceId = "dev_a1b2c3d4e5f6",
                    bearerToken = "hm_dev_a1b2c3d4e5f6_replay_token_fixture_0001",
                )
            )
            val restClient = HermesRestClient(store, allowLoopbackCleartext = true)

            val connectionCount = AtomicInteger(0)
            val replayedServerRequests = CopyOnWriteArrayList<IncomingServerRequest>()

            // Scripted in-memory WS transport paired with real MockWebServer ticket minting so we can
            // deterministically inject live seq=16 + duplicate seq=15 mid-flight BEFORE session.events.since resolves!
            val scriptedTransport = GatewayWebSocketTransport { _, _, _, _, _, _ ->
                val connIndex = connectionCount.incrementAndGet()
                val inbound = Channel<String>(capacity = 64)
                val closeDeferred = CompletableDeferred<TransportCloseSignal>()

                backgroundScope.launch {
                    inbound.send(readyText)
                }

                object : GatewayWebSocketSession {
                    override val inboundFrames: Channel<String> = inbound
                    override val closeSignal: CompletableDeferred<TransportCloseSignal> = closeDeferred

                    override fun sendText(text: String): Boolean {
                        val obj = HermesJson.parseToJsonElement(text).jsonObject
                        val id = obj["id"]?.jsonPrimitive?.content ?: return true
                        val method = obj["method"]?.jsonPrimitive?.content ?: return true
                        when (method) {
                            "client.capabilities" -> {
                                inbound.trySend("""{"jsonrpc":"2.0","id":"$id","result":{"server_requests":["sudo","approval"]}}""")
                            }
                            "session.events.since" -> {
                                if (connIndex == 1) {
                                    // Inject duplicate seq=15 AND live seq=16 WHILE session.events.since(last_sequence=14) is in flight!
                                    inbound.trySend(
                                        """{"jsonrpc":"2.0","method":"event","params":{"type":"message.delta","session_id":"local-a1b2c3d4e5f60718","replay_epoch":"ep_9f8e7d6c5b4a","seq":15,"payload":{"text":"DUP-SHOULD-DROP","turn_id":"turn_1","segment":0,"offset":0}}}"""
                                    )
                                    inbound.trySend(
                                        """{"jsonrpc":"2.0","method":"event","params":{"type":"message.delta","session_id":"local-a1b2c3d4e5f60718","replay_epoch":"ep_9f8e7d6c5b4a","seq":16,"payload":{"text":" And both CI gates are green.","turn_id":"turn_1","segment":0,"offset":22}}}"""
                                    )
                                    // Now deliver catch_up_response (events=[seq=15], open_requests=[srq-1a2b3c4d5e6f sudo])
                                    inbound.trySend("""{"jsonrpc":"2.0","id":"$id","result":$catchUpResultObj}""")
                                } else {
                                    // Connection 2: return snapshot_required = true
                                    inbound.trySend("""{"jsonrpc":"2.0","id":"$id","result":$snapshotResultObj}""")
                                }
                            }
                        }
                        return true
                    }

                    override fun close(code: Int, reason: String) {
                        inbound.close()
                        closeDeferred.complete(TransportCloseSignal.RemoteClosed(code, reason))
                    }
                }
            }

            val client = JsonRpcGatewayClient(
                scope = backgroundScope,
                credentialStore = store,
                restClient = restClient,
                transport = scriptedTransport,
                allowLoopbackCleartext = true,
                clockMs = { currentTime },
                jitterFactorProvider = { 1.0 },
            )
            client.registerServerRequestHandler { req ->
                replayedServerRequests.add(req)
                true
            }
            client.seedReplayCursor(
                sessionId = "local-a1b2c3d4e5f60718",
                replayEpoch = "ep_9f8e7d6c5b4a",
                lastSeq = 14L,
            )

            val endpoint = EndpointDescriptor(server.url("/").toString().trimEnd('/'), EndpointKind.LAN)

            client.events.test {
                client.connect("srv-replay", listOf(endpoint), allowInsecureLan = true)

                val e0 = awaitItem()
                assertTrue(e0 is GatewayEvent.GatewayReady)

                val e1 = awaitItem() as GatewayEvent.MessageDelta
                assertEquals("seq=15 from session.events.since must arrive first", 15L, e1.meta.seq)
                assertEquals("You have two open PRs.", e1.payload.text)

                val e2 = awaitItem() as GatewayEvent.MessageDelta
                assertEquals("Parked live seq=16 must flush second without duplicate seq=15", 16L, e2.meta.seq)
                assertEquals(" And both CI gates are green.", e2.payload.text)

                // Verify open_requests was hydrated with replayed = true
                assertEquals(1, replayedServerRequests.size)
                assertEquals("srq-1a2b3c4d5e6f", replayedServerRequests[0].id)
                assertTrue(replayedServerRequests[0].replayed)
                assertTrue(replayedServerRequests[0].payload is ServerRequestPayload.Sudo)
                assertEquals(16L, client.activeWatermarks()["local-a1b2c3d4e5f60718"]?.lastSeq)

                // Now reconnect to verify snapshot_required = true resets cursor and emits SessionReplayGap
                client.disconnect()
                client.connect("srv-replay", listOf(endpoint), allowInsecureLan = true)

                assertTrue(awaitItem() is GatewayEvent.GatewayReady)
                val gap = awaitItem() as GatewayEvent.SessionReplayGap
                assertEquals("local-a1b2c3d4e5f60718", gap.meta.sessionId)
                assertEquals("snapshot_required", gap.reason)
                assertEquals(98L, gap.latestSeq)
                assertEquals(0L, client.activeWatermarks()["local-a1b2c3d4e5f60718"]?.lastSeq)

                client.disconnect()
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `ReplayCursorTracker evicts LRU entry beyond 256 and EndpointProber selects healthy endpoint without auth leak`() = runBlocking {
        val tracker = ReplayCursorTracker(maxEntries = 256)
        for (i in 1..256) {
            assertNull(tracker.seedCursor("sess-$i", "ep_1", i.toLong()))
        }
        // Touch sess-1 so sess-2 becomes LRU eldest
        assertEquals(1L, tracker.get("sess-1")?.lastSeq)
        val evicted = tracker.seedCursor("sess-257", "ep_1", 257L)
        assertNotNull(evicted)
        assertEquals("sess-2", evicted!!.sessionId)
        assertEquals(256, tracker.snapshot().size)

        // EndpointProber: dead LAN falls back to healthy Tailscale (with 404 /health -> 200 /api/auth/providers)
        val deadLan = MockWebServer().apply {
            enqueue(MockResponse().setResponseCode(503))
            start()
        }
        val healthyTailscale = MockWebServer().apply {
            enqueue(MockResponse().setResponseCode(404)) // /health unavailable
            enqueue(MockResponse().setResponseCode(200).setBody("""{"providers":[]}""")) // /api/auth/providers OK
            start()
        }
        try {
            val prober = EndpointProber(perEndpointTimeoutMs = 1_500L, allowLoopbackCleartext = true)
            val chosen = prober.selectReachableEndpoint(
                endpoints = listOf(
                    EndpointDescriptor(healthyTailscale.url("/").toString().trimEnd('/'), EndpointKind.TAILSCALE),
                    EndpointDescriptor(deadLan.url("/").toString().trimEnd('/'), EndpointKind.LAN),
                ),
                allowInsecureLan = true,
                preferLan = true,
            )
            assertNotNull(chosen)
            assertEquals(EndpointKind.TAILSCALE, chosen!!.endpoint.kind)

            val healthReq = healthyTailscale.takeRequest()
            val providersReq = healthyTailscale.takeRequest()
            assertEquals("/health", healthReq.requestUrl?.encodedPath)
            assertEquals("/api/auth/providers", providersReq.requestUrl?.encodedPath)
            assertNull("EndpointProber must never send Authorization header", healthReq.getHeader("Authorization"))
            assertNull("EndpointProber must never send Authorization header", providersReq.getHeader("Authorization"))
        } finally {
            deadLan.shutdown()
            healthyTailscale.shutdown()
        }
    }

    @Test
    fun `reconnect backoff follows 1s to 30s exponential schedule and 4001 not_found removes dead session cursor`() = runTest {
        val store = InMemoryDeviceCredentialStore()
        val client = JsonRpcGatewayClient(
            scope = backgroundScope,
            credentialStore = store,
            jitterFactorProvider = { 1.0 },
        )
        assertEquals(1_000L, client.computeBackoffMs(1))
        assertEquals(2_000L, client.computeBackoffMs(2))
        assertEquals(4_000L, client.computeBackoffMs(3))
        assertEquals(8_000L, client.computeBackoffMs(4))
        assertEquals(16_000L, client.computeBackoffMs(5))
        assertEquals(30_000L, client.computeBackoffMs(6))
        assertEquals(30_000L, client.computeBackoffMs(10))

        // Verify 4001 not_found cleans up dead cursor
        val authRoot = readFixtureObject("auth_pair.json")
        val ticketJson = authRoot.getValue("ws_ticket_response").toString()
        val readyText = readFixtureText("gateway.ready.json")
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).addHeader("Content-Type", "application/json").setBody(ticketJson))
        server.start()
        try {
            store.saveCredential(DeviceCredential("srv-nf", "dev_a1b2c3d4e5f6", "hm_dev_a1b2c3d4e5f6_token_00001"))
            val notFoundTransport = GatewayWebSocketTransport { _, _, _, _, _, _ ->
                val inbound = Channel<String>(capacity = 32)
                val closeDeferred = CompletableDeferred<TransportCloseSignal>()
                backgroundScope.launch { inbound.send(readyText) }
                object : GatewayWebSocketSession {
                    override val inboundFrames = inbound
                    override val closeSignal = closeDeferred
                    override fun sendText(text: String): Boolean {
                        val obj = HermesJson.parseToJsonElement(text).jsonObject
                        val id = obj["id"]?.jsonPrimitive?.content ?: return true
                        val method = obj["method"]?.jsonPrimitive?.content ?: return true
                        if (method == "session.events.since") {
                            inbound.trySend(
                                """{"jsonrpc":"2.0","id":"$id","error":{"code":4001,"message":"not_found","data":{"reason":"not_found"}}}"""
                            )
                        } else if (method == "client.capabilities") {
                            inbound.trySend("""{"jsonrpc":"2.0","id":"$id","result":{"server_requests":[]}}""")
                        }
                        return true
                    }
                    override fun close(code: Int, reason: String) {
                        inbound.close()
                        closeDeferred.complete(TransportCloseSignal.RemoteClosed(code, reason))
                    }
                }
            }
            val nfClient = JsonRpcGatewayClient(
                scope = backgroundScope,
                credentialStore = store,
                restClient = HermesRestClient(store, allowLoopbackCleartext = true),
                transport = notFoundTransport,
                allowLoopbackCleartext = true,
            )
            nfClient.seedReplayCursor("deleted-session", "ep_9f8e7d6c5b4a", 7L)
            nfClient.connect(
                "srv-nf",
                listOf(EndpointDescriptor(server.url("/").toString().trimEnd('/'), EndpointKind.LAN)),
                allowInsecureLan = true,
            )
            nfClient.state.first { it is ConnectionState.Connected }
            runCurrent()
            // Wait briefly for async runReconnectReplay coroutine
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                val deadline = System.currentTimeMillis() + 2_000L
                while (nfClient.activeWatermarks().containsKey("deleted-session") && System.currentTimeMillis() < deadline) {
                    kotlinx.coroutines.delay(20L)
                }
            }
            assertFalse(
                "4001 not_found session cursor must be removed cleanly",
                nfClient.activeWatermarks().containsKey("deleted-session"),
            )
            nfClient.disconnect()
        } finally {
            server.shutdown()
        }
    }
}
