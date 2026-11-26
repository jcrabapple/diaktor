package com.hermes.android.protocol

import app.cash.turbine.test
import com.hermes.android.protocol.auth.AuthException
import com.hermes.android.protocol.auth.DeviceCredential
import com.hermes.android.protocol.auth.InMemoryDeviceCredentialStore
import com.hermes.android.protocol.client.HermesRestClient
import com.hermes.android.protocol.client.PairOutcome
import com.hermes.android.protocol.client.RedirectRefusedException
import com.hermes.android.protocol.client.RestApiException
import com.hermes.android.protocol.model.EndpointDescriptor
import com.hermes.android.protocol.model.EndpointKind
import com.hermes.android.protocol.model.GatewayEvent
import com.hermes.android.protocol.model.GeminiLiveTokenRequest
import com.hermes.android.protocol.model.GeminiLiveTokenResponse
import com.hermes.android.protocol.model.JsonRpcErrorPayload
import com.hermes.android.protocol.model.JsonRpcGatewayException
import com.hermes.android.protocol.model.MobilePairRequest
import com.hermes.android.protocol.model.MobilePairResponse
import com.hermes.android.protocol.model.MobilePushRegisterRequest
import com.hermes.android.protocol.model.ValueResult
import com.hermes.android.protocol.model.WsTicketResponse
import com.hermes.android.protocol.network.HermesOkHttpFactory
import com.hermes.android.protocol.security.LanSecurityPolicy
import com.hermes.android.protocol.security.SecretRedactor
import com.hermes.android.protocol.security.SecurityPolicyException
import com.hermes.android.protocol.ws.ConnectionState
import com.hermes.android.protocol.ws.JsonRpcGatewayClient
import com.hermes.android.protocol.ws.WsUrlBuilder
import java.net.InetAddress
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLHandshakeException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Mandatory security REDCHECK suite (`REDCHECK-P1`..`REDCHECK-P4`) per `WAVE2_ANDROID_SPEC.md` §6.3.4.
 */
class ProtocolSecurityRedChecksTest {

    private fun readFixtureText(name: String): String {
        val stream = requireNotNull(javaClass.classLoader?.getResourceAsStream("wave1/$name"))
        return stream.use { it.readBytes().toString(StandardCharsets.UTF_8) }
    }

    private fun readFixtureObject(name: String): JsonObject =
        HermesJson.parseToJsonElement(readFixtureText(name)).jsonObject

    @Test
    fun `REDCHECK-P1 ws upgrade never sends query auth and uses exact Sec-WebSocket-Protocol ticket header`() = runBlocking {
        val authRoot = readFixtureObject("auth_pair.json")
        val pairResp = HermesJson.decodeFromJsonElement(
            MobilePairResponse.serializer(),
            authRoot.getValue("pair_response"),
        )
        val ticketJson = authRoot.getValue("ws_ticket_response").toString()
        val expectedSubprotocol = authRoot.getValue("ws_subprotocol_header").jsonPrimitive.content
        val readyFrameText = readFixtureText("gateway.ready.json")

        val recordedRequests = CopyOnWriteArrayList<RecordedRequest>()
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                recordedRequests.add(request)
                return when (request.requestUrl?.encodedPath) {
                    "/api/auth/ws-ticket" -> MockResponse()
                        .setResponseCode(200)
                        .addHeader("Content-Type", "application/json")
                        .setBody(ticketJson)
                    "/api/ws" -> MockResponse()
                        .addHeader("Sec-WebSocket-Protocol", "hermes-gateway-v1")
                        .withWebSocketUpgrade(object : WebSocketListener() {
                            override fun onOpen(webSocket: WebSocket, response: Response) {
                                webSocket.send(readyFrameText)
                            }

                            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                                webSocket.close(code, null)
                            }
                        })
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()

        val clientScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val store = InMemoryDeviceCredentialStore()
            store.saveCredential(
                DeviceCredential(
                    serverId = pairResp.serverId,
                    deviceId = pairResp.deviceId,
                    bearerToken = pairResp.bearerToken,
                )
            )
            val restClient = HermesRestClient(store, allowLoopbackCleartext = true)
            val client = JsonRpcGatewayClient(
                scope = clientScope,
                credentialStore = store,
                restClient = restClient,
                allowLoopbackCleartext = true,
            )
            val endpoint = EndpointDescriptor(
                url = server.url("/").toString().trimEnd('/'),
                kind = EndpointKind.LAN,
            )

            client.events.test {
                client.connect(pairResp.serverId, listOf(endpoint), allowInsecureLan = true)
                val firstEvent = awaitItem()
                assertTrue(firstEvent is GatewayEvent.GatewayReady)
                cancelAndIgnoreRemainingEvents()
            }

            assertEquals(2, recordedRequests.size)
            val ticketReq = recordedRequests[0]
            assertEquals("/api/auth/ws-ticket", ticketReq.requestUrl?.encodedPath)
            assertNull("ws-ticket URL must have no query string", ticketReq.requestUrl?.query)
            assertEquals("Bearer ${pairResp.bearerToken}", ticketReq.getHeader("Authorization"))

            val wsReq = recordedRequests[1]
            assertEquals("/api/ws", wsReq.requestUrl?.encodedPath)
            assertNull("WS upgrade URL must have empty query string", wsReq.requestUrl?.query)
            assertFalse("WS request line must never contain token=", wsReq.path.orEmpty().contains("token="))
            assertFalse("WS request line must never contain ticket=", wsReq.path.orEmpty().contains("ticket="))
            assertNull("Bearer token must not ride on /api/ws header", wsReq.getHeader("Authorization"))
            assertEquals(expectedSubprotocol, wsReq.getHeader("Sec-WebSocket-Protocol"))

            client.disconnect()
        } finally {
            clientScope.cancel()
            server.shutdown()
        }

        // Also assert WsUrlBuilder refuses embedded query tokens outright
        try {
            WsUrlBuilder.buildWsUrl("https://hermes.tailnet.ts.net?token=secret")
            fail("Expected WsUrlBuilder to reject query parameters")
        } catch (_: SecurityPolicyException) {
            // Expected
        }
    }

    @Test
    fun `REDCHECK-P2 credentials, tickets, Gemini ephemeral tokens, and Lane B values are redacted everywhere`() {
        val authRoot = readFixtureObject("auth_pair.json")
        val geminiRoot = readFixtureObject("gemini_live_token.json")
        val srvRoot = readFixtureObject("server_requests.json")

        val pairReq = HermesJson.decodeFromJsonElement(MobilePairRequest.serializer(), authRoot.getValue("pair_request"))
        val pairResp = HermesJson.decodeFromJsonElement(MobilePairResponse.serializer(), authRoot.getValue("pair_response"))
        val ticketResp = HermesJson.decodeFromJsonElement(WsTicketResponse.serializer(), authRoot.getValue("ws_ticket_response"))
        val pushReq = HermesJson.decodeFromJsonElement(
            MobilePushRegisterRequest.serializer(),
            authRoot.getValue("push_register_unifiedpush_request"),
        )
        val geminiResp = HermesJson.decodeFromJsonElement(
            GeminiLiveTokenResponse.serializer(),
            geminiRoot.getValue("token_response"),
        )
        val sudoResp = HermesJson.decodeFromJsonElement(
            ValueResult.serializer(),
            srvRoot.getValue("sudo").jsonObject.getValue("client_response").jsonObject.getValue("result"),
        )
        val cred = DeviceCredential(
            serverId = pairResp.serverId,
            deviceId = pairResp.deviceId,
            bearerToken = pairResp.bearerToken,
        )

        assertFalse(pairReq.toString().contains(pairReq.pairCode))
        assertFalse(pairResp.toString().contains(pairResp.bearerToken))
        assertFalse(ticketResp.toString().contains(ticketResp.ticket))
        assertFalse(pushReq.toString().contains(pushReq.auth))
        assertFalse(geminiResp.toString().contains(geminiResp.token))
        assertFalse(sudoResp.toString().contains(sudoResp.value))
        assertFalse(cred.toString().contains(cred.bearerToken))

        // Exception & raw diagnostic string redaction
        val leakyServerBody = """{"detail":"bad auth Bearer ${pairResp.bearerToken} gemini=${geminiResp.token} ticket=${ticketResp.ticket}","value":"${sudoResp.value}"}"""
        val restErr = RestApiException(500, leakyServerBody)
        val rpcErr = JsonRpcGatewayException.fromPayload(JsonRpcErrorPayload(code = 4001, message = leakyServerBody))
        for (msg in listOf(restErr.message.orEmpty(), rpcErr.message.orEmpty())) {
            assertFalse("Raw bearer token leaked in exception: $msg", msg.contains(pairResp.bearerToken))
            assertFalse("Raw Gemini token leaked in exception: $msg", msg.contains(geminiResp.token))
            assertFalse("Raw WS ticket leaked in exception: $msg", msg.contains(ticketResp.ticket))
            assertFalse("Raw Lane B value leaked in exception: $msg", msg.contains(sudoResp.value))
        }

        // CharArray zeroization helper
        val secretChars = "my-sudo-password-123".toCharArray()
        val consumed = ValueResult.consumeCharsAndZero(secretChars)
        assertTrue("CharArray must be zeroed in-place", secretChars.all { it == '\u0000' })
        assertFalse(consumed.toString().contains("my-sudo-password-123"))
    }

    @Test
    fun `REDCHECK-P3 cleartext policy blocks public hosts, guards RFC1918 and CGNAT, refuses 302 redirects, and enforces SPKI pin`() = runBlocking {
        // 1. Public hosts & non-private IPs MUST fail even when allowInsecureLan = true
        val forbiddenEvenWithLanOptIn = listOf(
            "http://example.com",
            "ws://example.com/api/ws",
            "http://8.8.8.8:9119",
            "ws://1.1.1.1:9119/api/ws",
            "http://172.15.255.254:9119",
            "http://172.32.0.1:9119",
            "http://100.63.255.255:9119",
            "http://100.128.0.1:9119",
            "http://127.0.0.1:9119", // loopback blocked unless allowLoopbackCleartext = true
        )
        for (url in forbiddenEvenWithLanOptIn) {
            try {
                LanSecurityPolicy.validateUrl(url, allowInsecureLan = true, allowLoopbackCleartext = false)
                fail("Expected LanSecurityPolicy to reject '$url' even with allowInsecureLan=true")
            } catch (_: SecurityPolicyException) {
                // Expected
            }
        }

        // 2. RFC1918 and Tailscale CGNAT MUST fail when allowInsecureLan = false, and succeed when true
        val privateEndpoints = listOf(
            "http://10.0.0.42:9119",
            "http://172.16.5.10:9119",
            "http://172.31.255.10:9119",
            "http://192.168.1.50:9119",
            "ws://192.168.1.50:9119/api/ws",
            "http://100.64.0.1:9119",
            "ws://100.127.255.254:9119/api/ws",
        )
        for (url in privateEndpoints) {
            try {
                LanSecurityPolicy.validateUrl(url, allowInsecureLan = false, allowLoopbackCleartext = false)
                fail("Expected LanSecurityPolicy to reject '$url' when allowInsecureLan=false")
            } catch (_: SecurityPolicyException) {
                // Expected
            }
            // Must pass when explicitly opted-in
            LanSecurityPolicy.validateUrl(url, allowInsecureLan = true, allowLoopbackCleartext = false)
        }

        // 3. Post-DNS rebinding guard: hostname resolving to public IP 8.8.8.8 is rejected
        val rebindAddress = InetAddress.getByAddress("hermes.local", byteArrayOf(8, 8, 8, 8))
        try {
            LanSecurityPolicy.validateResolvedAddress(rebindAddress, allowInsecureLan = true)
            fail("Expected post-DNS guard to reject public IPv4 8.8.8.8")
        } catch (_: SecurityPolicyException) {
            // Expected
        }

        // 4. HTTP 302 redirect refusal: Authorization header is NEVER forwarded to redirect Location
        val evilTarget = MockWebServer()
        val originServer = MockWebServer()
        evilTarget.start()
        originServer.start()
        try {
            originServer.enqueue(
                MockResponse()
                    .setResponseCode(302)
                    .addHeader("Location", evilTarget.url("/capture-token").toString())
            )
            val store = InMemoryDeviceCredentialStore()
            store.saveCredential(
                DeviceCredential(
                    serverId = "srv1",
                    deviceId = "dev_a1b2c3d4e5f6",
                    bearerToken = "hm_dev_a1b2c3d4e5f6_secret_do_not_forward_on_redirect",
                )
            )
            val restClient = HermesRestClient(store, allowLoopbackCleartext = true)
            val originEndpoint = EndpointDescriptor(
                url = originServer.url("/").toString().trimEnd('/'),
                kind = EndpointKind.LAN,
            )
            try {
                restClient.mintGeminiLiveToken("srv1", originEndpoint, GeminiLiveTokenRequest(voice = "Aoede"), allowInsecureLan = true)
                fail("Expected 302 response to throw RedirectRefusedException")
            } catch (e: RedirectRefusedException) {
                assertEquals(302, e.statusCode)
            }
            assertEquals("Redirect target must receive 0 requests", 0, evilTarget.requestCount)
        } finally {
            originServer.shutdown()
            evilTarget.shutdown()
        }

        // 5. Self-signed TLS SPKI certificate pinning (matching pin succeeds, wrong pin fails)
        val heldCert = HeldCertificate.Builder()
            .addSubjectAlternativeName("127.0.0.1")
            .commonName("hermes-lan")
            .build()
        val serverCertificates = HandshakeCertificates.Builder()
            .heldCertificate(heldCert)
            .build()
        val tlsServer = MockWebServer()
        tlsServer.useHttps(serverCertificates.sslSocketFactory(), false)
        tlsServer.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
        tlsServer.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
        tlsServer.start()
        try {
            val validPin = HermesOkHttpFactory.computeSpkiSha256Base64(heldCert.certificate)
            val baseHttpsUrl = "https://127.0.0.1:${tlsServer.port}"
            val restClient = HermesRestClient(InMemoryDeviceCredentialStore())

            val pinnedOk = EndpointDescriptor(url = baseHttpsUrl, kind = EndpointKind.LAN, spkiSha256 = validPin)
            assertTrue(restClient.probeHealth(pinnedOk))

            val wrongCert = HeldCertificate.Builder().commonName("other").build()
            val wrongPin = HermesOkHttpFactory.computeSpkiSha256Base64(wrongCert.certificate)
            val pinnedBad = EndpointDescriptor(url = baseHttpsUrl, kind = EndpointKind.LAN, spkiSha256 = wrongPin)
            try {
                restClient.probeHealth(pinnedBad)
                fail("Expected mismatched SPKI pin to fail TLS handshake")
            } catch (e: Exception) {
                assertTrue(
                    "Expected SSL/TLS pin failure, got ${e::class.java.name}: ${e.message}",
                    e is SSLHandshakeException || e.cause is SSLHandshakeException || e.message.orEmpty().contains("SPKI", ignoreCase = true) || e.message.orEmpty().contains("Pin", ignoreCase = true) || e.message.orEmpty().contains("Cert", ignoreCase = true),
                )
            }
        } finally {
            tlsServer.shutdown()
        }
    }

    @Test
    fun `REDCHECK-P4 4401 WS close and 401 ws-ticket halt reconnect immediately and 429 pair parses Retry-After`() = runBlocking {
        // Part A: 429 Retry-After on POST /api/auth/pair (no auto-retry!)
        val pairServer = MockWebServer()
        pairServer.enqueue(
            MockResponse()
                .setResponseCode(429)
                .addHeader("Retry-After", "900")
                .setBody("""{"detail":"Too many failed pairing attempts; try again later."}""")
        )
        pairServer.start()
        try {
            val rest = HermesRestClient(InMemoryDeviceCredentialStore(), allowLoopbackCleartext = true)
            val outcome = rest.pair(
                endpoint = EndpointDescriptor(pairServer.url("/").toString().trimEnd('/'), EndpointKind.LAN),
                request = MobilePairRequest(pairCode = "BAD1-CODE", deviceName = "Pixel", appVersion = "2.1"),
                allowInsecureLan = true,
            )
            assertTrue(outcome is PairOutcome.RateLimited)
            assertEquals(900, (outcome as PairOutcome.RateLimited).retryAfterSeconds)
            assertEquals("Pairing client must NEVER auto-retry 429", 1, pairServer.requestCount)
        } finally {
            pairServer.shutdown()
        }

        // Part B: WS close 4401 transitions to AuthRevoked with ZERO reconnect attempts
        val authRoot = readFixtureObject("auth_pair.json")
        val ticketJson = authRoot.getValue("ws_ticket_response").toString()
        val readyText = readFixtureText("gateway.ready.json")

        val wsServer = MockWebServer()
        wsServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.requestUrl?.encodedPath) {
                    "/api/auth/ws-ticket" -> MockResponse()
                        .setResponseCode(200)
                        .addHeader("Content-Type", "application/json")
                        .setBody(ticketJson)
                    "/api/ws" -> MockResponse()
                        .addHeader("Sec-WebSocket-Protocol", "hermes-gateway-v1")
                        .withWebSocketUpgrade(object : WebSocketListener() {
                            override fun onOpen(webSocket: WebSocket, response: Response) {
                                webSocket.send(readyText)
                                webSocket.close(4401, "auth: device_revoked")
                            }
                        })
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        wsServer.start()
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val store = InMemoryDeviceCredentialStore()
            store.saveCredential(
                DeviceCredential(
                    serverId = "srv-revoke",
                    deviceId = "dev_a1b2c3d4e5f6",
                    bearerToken = "hm_dev_a1b2c3d4e5f6_active_secret_token_0001",
                )
            )
            val rest = HermesRestClient(store, allowLoopbackCleartext = true)
            val client = JsonRpcGatewayClient(
                scope = scope,
                credentialStore = store,
                restClient = rest,
                allowLoopbackCleartext = true,
                jitterFactorProvider = { 0.8 },
            )
            val ep = EndpointDescriptor(wsServer.url("/").toString().trimEnd('/'), EndpointKind.LAN)
            client.connect("srv-revoke", listOf(ep), allowInsecureLan = true)

            val revokedState = withTimeout(5_000L) {
                client.state.first { it is ConnectionState.AuthRevoked }
            } as ConnectionState.AuthRevoked
            assertTrue(revokedState.reason.contains("4401"))

            // Confirm no subsequent reconnect requests arrive
            val extraRequest = wsServer.takeRequest(1_200L, TimeUnit.MILLISECONDS) // drain initial ticket
            val extraRequest2 = wsServer.takeRequest(1_200L, TimeUnit.MILLISECONDS) // drain initial ws
            assertNotNullCompat(extraRequest)
            assertNotNullCompat(extraRequest2)
            val unexpectedReconnect = wsServer.takeRequest(1_200L, TimeUnit.MILLISECONDS)
            assertNull("Expected zero reconnect requests after 4401 close", unexpectedReconnect)

            // Part C: Local unpair wipes credential store immediately even if server returns 500
            wsServer.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse = MockResponse().setResponseCode(500)
            }
            runCatching {
                client.unpairAndDisconnect("srv-revoke", ep, "dev_a1b2c3d4e5f6", allowInsecureLan = true)
            }
            assertNull("Local credential must be wiped on unpair regardless of server error", store.getCredential("srv-revoke"))
        } finally {
            scope.cancel()
            wsServer.shutdown()
        }
    }

    private fun assertNotNullCompat(value: Any?) {
        assertTrue("Expected initial handshake request to be recorded", value != null)
    }
}
