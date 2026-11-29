package com.hermes.android.protocol

import com.hermes.android.protocol.auth.DeviceCredential
import com.hermes.android.protocol.auth.InMemoryDeviceCredentialStore
import com.hermes.android.protocol.client.HermesRestClient
import com.hermes.android.protocol.model.ApprovalClientResponse
import com.hermes.android.protocol.model.EndpointDescriptor
import com.hermes.android.protocol.model.EndpointKind
import com.hermes.android.protocol.ws.ConnectionState
import com.hermes.android.protocol.ws.GatewayDisconnectedException
import com.hermes.android.protocol.ws.GatewayHeartbeatTimeoutException
import com.hermes.android.protocol.ws.GatewayWebSocketSession
import com.hermes.android.protocol.ws.GatewayWebSocketTransport
import com.hermes.android.protocol.ws.IncomingServerRequest
import com.hermes.android.protocol.ws.JsonRpcGatewayClient
import com.hermes.android.protocol.ws.JsonRpcRequestChannel
import com.hermes.android.protocol.ws.TransportCloseSignal
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class Wave1BlockerRegressionTest {

    @Test
    fun `ARCH-B2 respondTyped throws GatewayDisconnectedException after channel close instead of swallowing`() = runTest {
        val captured = AtomicReference<IncomingServerRequest?>(null)
        val channel = JsonRpcRequestChannel(
            parentScope = backgroundScope,
            clockMs = { currentTime },
        )
        channel.addServerRequestHandler { req ->
            captured.set(req)
            true
        }

        channel.handleFrame(
            """{"jsonrpc":"2.0","id":"srq-ap1","method":"approval","params":{"session_id":"s1","request_id":"srq-ap1","command":"rm -rf /tmp/x"}}"""
        )
        val req = captured.get()
        assertNotNull(req)

        // Simulate WebSocket disconnect closing the channel before user taps Allow Once.
        channel.close(GatewayDisconnectedException("socket_closed"))

        try {
            req!!.respondTyped(
                ApprovalClientResponse.serializer(),
                ApprovalClientResponse(choice = "once"),
            )
            fail("Expected GatewayDisconnectedException when responding on a closed JsonRpcRequestChannel")
        } catch (_: GatewayDisconnectedException) {
            // Expected: caller can now fall back to `approval.respond` RPC.
        }
    }

    @Test
    fun `ARCH-B3 heartbeat timeout calls wsSession cancel and unblocks reconnect loop on blackholed socket`() = runTest {
        val readyText = requireNotNull(javaClass.classLoader?.getResourceAsStream("wave1/gateway.ready.json"))
            .use { it.readBytes().toString(Charsets.UTF_8) }
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                if (path.contains("health")) {
                    return MockResponse()
                        .setResponseCode(200)
                        .addHeader("Content-Type", "application/json")
                        .setBody("""{"status":"ok"}""")
                }
                if (path.contains("ticket")) {
                    return MockResponse()
                        .setResponseCode(200)
                        .addHeader("Content-Type", "application/json")
                        .setBody("""{"ticket":"wstick_hb_test_123","ttl_seconds":30}""")
                }
                return MockResponse().setResponseCode(404)
            }
        }
        server.start()
        try {
            val baseUrl = server.url("/").toString().trimEnd('/')
            val store = InMemoryDeviceCredentialStore()
            store.saveCredential(
                DeviceCredential(
                    serverId = "srv-hb",
                    deviceId = "dev_001122334455",
                    bearerToken = "hm_dev_001122334455_secret",
                )
            )
            val restClient = HermesRestClient(store, allowLoopbackCleartext = true)

            val cancelCount = AtomicInteger(0)
            val openCount = AtomicInteger(0)
            val fakeTransport = GatewayWebSocketTransport { _, _, _, _, _, _ ->
                openCount.incrementAndGet()
                val inbound = Channel<String>(capacity = 32)
                val closeDeferred = CompletableDeferred<TransportCloseSignal>()
                inbound.trySend(readyText)
                object : GatewayWebSocketSession {
                    override val inboundFrames: Channel<String> = inbound
                    override val closeSignal: CompletableDeferred<TransportCloseSignal> = closeDeferred

                    override fun sendText(text: String): Boolean {
                        val obj = HermesJson.parseToJsonElement(text) as? kotlinx.serialization.json.JsonObject
                        val id = (obj?.get("id") as? kotlinx.serialization.json.JsonPrimitive)?.content
                        val method = (obj?.get("method") as? kotlinx.serialization.json.JsonPrimitive)?.content
                        if (id != null && method == "client.capabilities") {
                            inbound.trySend("""{"jsonrpc":"2.0","id":"$id","result":{"server_requests":["approval"]}}""")
                        }
                        // Deliberately ignore `gateway.ping` to simulate a blackholed TCP link!
                        return true
                    }

                    // Simulates blackholed TCP where close() NEVER completes closeDeferred.
                    override fun close(code: Int, reason: String) {
                        inbound.close()
                    }

                    override fun cancel(cause: Throwable) {
                        cancelCount.incrementAndGet()
                        inbound.close()
                        closeDeferred.complete(TransportCloseSignal.Failure(cause))
                    }
                }
            }

            val client = JsonRpcGatewayClient(
                scope = backgroundScope,
                credentialStore = store,
                restClient = restClient,
                transport = fakeTransport,
                clockMs = { currentTime },
                allowLoopbackCleartext = true,
                jitterFactorProvider = { 1.0 },
            )

            client.connect(
                serverId = "srv-hb",
                endpoints = listOf(EndpointDescriptor(baseUrl, EndpointKind.LAN)),
                allowInsecureLan = true,
            )

            // Wait for Connected state on first attempt.
            client.state.first { it is ConnectionState.Connected }
            assertEquals(1, openCount.get())

            // Advance past heartbeat deadline (45s) in on-time ticks without replying to gateway.ping.
            repeat(4) {
                advanceTimeBy(20_000L)
                runCurrent()
            }

            assertTrue(
                "Expected wsSession.cancel() to be called on heartbeat timeout (got ${cancelCount.get()})",
                cancelCount.get() >= 1,
            )
            // After cancel unblocks closeSignal.await(), client must leave stuck Connected state or reconnect.
            assertTrue(
                "Expected client to leave stuck Connected state or reconnect, got ${client.state.value}",
                client.state.value !is ConnectionState.Connected || openCount.get() >= 2,
            )
            client.disconnect()
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `PERF-B1 downloadHostFile enforces maxBytes on chunked responses without Content-Length`() = runBlocking {
        val smallPayload = ByteArray(12 * 1024) { (it % 251).toByte() }
        val oversizedPayload = ByteArray(128 * 1024) { 0x41.toByte() }

        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl?.queryParameter("path").orEmpty()
                return when {
                    request.path?.startsWith("/api/fs/download") == true && path == "/tmp/oversized.bin" ->
                        MockResponse()
                            .setResponseCode(200)
                            .addHeader("Content-Type", "application/octet-stream")
                            .setChunkedBody(Buffer().write(oversizedPayload), 4096)
                    request.path?.startsWith("/api/fs/download") == true && path == "/tmp/fallback.bin" ->
                        MockResponse().setResponseCode(404).setBody("not found")
                    request.path?.startsWith("/api/files/download") == true && path == "/tmp/fallback.bin" ->
                        MockResponse()
                            .setResponseCode(200)
                            .addHeader("Content-Type", "image/png")
                            .setChunkedBody(Buffer().write(smallPayload), 4096)
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        try {
            val store = InMemoryDeviceCredentialStore()
            store.saveCredential(
                DeviceCredential(
                    serverId = "srv-dl",
                    deviceId = "dev_aabbccddeeff",
                    bearerToken = "hm_dev_aabbccddeeff_secret",
                )
            )
            val client = HermesRestClient(store, allowLoopbackCleartext = true)
            val endpoint = EndpointDescriptor(server.url("/").toString().trimEnd('/'), EndpointKind.LAN)

            // 1. Chunked response over limit throws IOException during streaming.
            try {
                client.downloadHostFile(
                    serverId = "srv-dl",
                    endpoint = endpoint,
                    path = "/tmp/oversized.bin",
                    allowInsecureLan = true,
                    maxBytes = 32L * 1024L,
                )
                fail("Expected IOException when chunked response exceeds maxBytes")
            } catch (e: IOException) {
                assertTrue(e.message.orEmpty().contains("exceeds", ignoreCase = true))
            }

            // 2. Chunked response within limit succeeds cleanly via /api/files/download fallback.
            val ok = client.downloadHostFile(
                serverId = "srv-dl",
                endpoint = endpoint,
                path = "/tmp/fallback.bin",
                allowInsecureLan = true,
                maxBytes = 32L * 1024L,
            )
            assertArrayEquals(smallPayload, ok.bytes)
            assertEquals("image/png", ok.contentType)
            assertEquals("fallback.bin", ok.fileName)
        } finally {
            server.shutdown()
        }
    }
}
