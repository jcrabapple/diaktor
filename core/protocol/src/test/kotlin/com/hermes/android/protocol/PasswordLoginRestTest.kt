package com.hermes.android.protocol

import com.hermes.android.protocol.auth.AuthException
import com.hermes.android.protocol.auth.DeviceCredential
import com.hermes.android.protocol.auth.InMemoryDeviceCredentialStore
import com.hermes.android.protocol.client.HermesRestClient
import com.hermes.android.protocol.client.PairOutcome
import com.hermes.android.protocol.client.RestApiException
import com.hermes.android.protocol.model.EndpointDescriptor
import com.hermes.android.protocol.model.EndpointKind
import com.hermes.android.protocol.model.NativeTokenRefreshRequest
import com.hermes.android.protocol.security.SecretRedactor
import com.hermes.android.protocol.ws.ConnectionState
import com.hermes.android.protocol.ws.JsonRpcGatewayClient
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class PasswordLoginRestTest {

    @Test
    fun loginWithPasswordUsesDirectMobilePasswordPairEndpointWhenAvailable() = runBlocking {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.path == "/api/auth/pair/password" && request.method == "POST") {
                    return MockResponse()
                        .setResponseCode(200)
                        .addHeader("Content-Type", "application/json")
                        .setBody(
                            """
                            {
                              "server_id": "0123456789abcdef0123456789abcdef",
                              "server_name": "aurora",
                              "device_id": "dev_aabbccddeeff",
                              "bearer_token": "hm_dev_aabbccddeeff_secret123",
                              "default_profile": "default",
                              "profile_scope": "host",
                              "endpoints": [{"url": "${server.url("/").toString().trimEnd('/')}", "kind": "lan"}]
                            }
                            """.trimIndent()
                        )
                }
                return MockResponse().setResponseCode(404)
            }
        }
        server.start()
        try {
            val client = HermesRestClient(InMemoryDeviceCredentialStore(), allowLoopbackCleartext = true)
            val endpoint = EndpointDescriptor(server.url("/").toString().trimEnd('/'), EndpointKind.LAN)
            val outcome = client.loginWithPassword(
                endpoint = endpoint,
                username = "jason",
                password = "secret",
                deviceName = "S26 Ultra",
                allowInsecureLan = true,
            )
            assertTrue(outcome is PairOutcome.Success)
            val resp = (outcome as PairOutcome.Success).response
            assertEquals("dev_aabbccddeeff", resp.deviceId)
            assertEquals("hm_dev_aabbccddeeff_secret123", resp.bearerToken)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun loginWithPasswordFallsBackToStockHermesRfc8252NativeFlowOn404() = runBlocking {
        var capturedChallenge = ""
        var capturedState = ""
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path == "/api/auth/pair/password" -> MockResponse()
                        .setResponseCode(401)
                        .addHeader("Content-Type", "application/json")
                        .setBody("""{"error":"unauthenticated","detail":"Unauthorized","reason":"no_cookie","login_url":"/login"}""")
                    path == "/api/auth/providers" -> MockResponse()
                        .setResponseCode(200)
                        .addHeader("Content-Type", "application/json")
                        .setBody("""{"providers":[{"name":"basic","display_name":"Username & Password","supports_password":true}]}""")
                    path.startsWith("/auth/native/authorize") -> {
                        val url = request.requestUrl!!
                        capturedChallenge = url.queryParameter("code_challenge").orEmpty()
                        capturedState = url.queryParameter("state").orEmpty()
                        MockResponse()
                            .setResponseCode(302)
                            .addHeader("Location", "/login")
                            .addHeader("Set-Cookie", "hermes_session_pkce=broker_cookie_val; Path=/; HttpOnly")
                    }
                    path == "/auth/password-login" -> {
                        val cookie = request.getHeader("Cookie").orEmpty()
                        assertTrue("Expected PKCE cookie", cookie.contains("hermes_session_pkce=broker_cookie_val"))
                        MockResponse()
                            .setResponseCode(200)
                            .addHeader("Content-Type", "application/json")
                            .setBody("""{"ok":true,"next":"http://127.0.0.1:1/hermes-android-cb?code=gw_code_777&state=$capturedState"}""")
                    }
                    path == "/auth/native/token" -> {
                        val body = request.body.readUtf8()
                        assertTrue(body.contains("gw_code_777"))
                        val verifier = Regex(""""code_verifier"\s*:\s*"([^"]+)"""").find(body)?.groupValues?.get(1).orEmpty()
                        val computed = Base64.getUrlEncoder().withoutPadding().encodeToString(
                            MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
                        )
                        assertEquals(capturedChallenge, computed)
                        MockResponse()
                            .setResponseCode(200)
                            .addHeader("Content-Type", "application/json")
                            .setBody("""{"access_token":"basic_session_tok_xyz","refresh_token":"rt_1","token_type":"Bearer","expires_in":43200}""")
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        try {
            val client = HermesRestClient(InMemoryDeviceCredentialStore(), allowLoopbackCleartext = true)
            val endpoint = EndpointDescriptor(server.url("/").toString().trimEnd('/'), EndpointKind.LAN)
            val outcome = client.loginWithPassword(
                endpoint = endpoint,
                username = "jason",
                password = "secret",
                deviceName = "S26 Ultra",
                allowInsecureLan = true,
            )
            assertTrue("Expected Success, got $outcome", outcome is PairOutcome.Success)
            val resp = (outcome as PairOutcome.Success).response
            assertEquals("basic_session_tok_xyz", resp.bearerToken)
            assertEquals("rt_1", resp.refreshToken)
            assertEquals("basic", resp.authProvider)
            assertNotNull("Expected accessTokenExpiresAtMs to be computed from expires_in", resp.accessTokenExpiresAtMs)
            assertTrue(resp.deviceId.startsWith("native_"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun loginWithPasswordHandlesPublicHostHopRedirectOnSameOrigin() = runBlocking {
        var capturedChallenge = ""
        var capturedState = ""
        var authorizeCalls = 0
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path == "/api/auth/pair/password" -> MockResponse()
                        .setResponseCode(401)
                        .addHeader("Content-Type", "application/json")
                        .setBody("""{"error":"unauthenticated","detail":"Unauthorized","reason":"no_cookie","login_url":"/login"}""")
                    path == "/api/auth/providers" -> MockResponse()
                        .setResponseCode(200)
                        .addHeader("Content-Type", "application/json")
                        .setBody("""{"providers":[{"name":"basic","display_name":"Username & Password","supports_password":true}]}""")
                    path.startsWith("/auth/native/authorize") -> {
                        authorizeCalls++
                        val url = request.requestUrl!!
                        capturedChallenge = url.queryParameter("code_challenge").orEmpty()
                        capturedState = url.queryParameter("state").orEmpty()
                        if (url.queryParameter("public_host_hop") != "1") {
                            MockResponse()
                                .setResponseCode(302)
                                .addHeader(
                                    "Location",
                                    "https://public.example.com/auth/native/authorize?provider=basic&code_challenge=$capturedChallenge&state=$capturedState&public_host_hop=1"
                                )
                        } else {
                            MockResponse()
                                .setResponseCode(302)
                                .addHeader("Location", "/login")
                                .addHeader("Set-Cookie", "hermes_session_pkce_4a24=broker_hop_val; HttpOnly; Max-Age=600; Path=/; SameSite=lax")
                        }
                    }
                    path == "/auth/password-login" -> {
                        val cookie = request.getHeader("Cookie").orEmpty()
                        assertTrue("Expected PKCE cookie after public_host_hop retry", cookie.contains("hermes_session_pkce_4a24=broker_hop_val"))
                        MockResponse()
                            .setResponseCode(200)
                            .addHeader("Content-Type", "application/json")
                            .setBody("""{"ok":true,"next":"http://127.0.0.1:1/hermes-android-cb?code=gw_hop_999&state=$capturedState"}""")
                    }
                    path == "/auth/native/token" -> {
                        val body = request.body.readUtf8()
                        assertTrue(body.contains("gw_hop_999"))
                        MockResponse()
                            .setResponseCode(200)
                            .addHeader("Content-Type", "application/json")
                            .setBody("""{"access_token":"basic_hop_tok_xyz","refresh_token":"rt_2","token_type":"Bearer","expires_in":43200}""")
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        try {
            val client = HermesRestClient(InMemoryDeviceCredentialStore(), allowLoopbackCleartext = true)
            val endpoint = EndpointDescriptor(server.url("/").toString().trimEnd('/'), EndpointKind.LAN)
            val outcome = client.loginWithPassword(
                endpoint = endpoint,
                username = "jason",
                password = "secret",
                deviceName = "SM-S948U1",
                allowInsecureLan = true,
            )
            assertTrue("Expected Success after public_host_hop retry, got $outcome", outcome is PairOutcome.Success)
            assertEquals(2, authorizeCalls)
            assertEquals("basic_hop_tok_xyz", (outcome as PairOutcome.Success).response.bearerToken)
            assertEquals("rt_2", outcome.response.refreshToken)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun proactiveRefreshRotatesExpiredAccessTokenBeforeCallingApi() = runBlocking {
        val nowMs = 1_800_000_000_000L
        val nextExpSec = (nowMs / 1000L) + 43_200L
        val refreshCalls = AtomicInteger(0)
        val ticketTokensSeen = java.util.Collections.synchronizedList(mutableListOf<String>())
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.path) {
                    "/auth/native/refresh" -> {
                        refreshCalls.incrementAndGet()
                        val body = request.body.readUtf8()
                        assertTrue("Expected stored refresh_token in body", body.contains("rt_initial_30d"))
                        assertTrue("Expected provider hint in body", body.contains("\"provider\":\"basic\""))
                        MockResponse()
                            .setResponseCode(200)
                            .addHeader("Content-Type", "application/json")
                            .setBody(
                                """{"access_token":"at_fresh_12h","refresh_token":"rt_rotated_30d","token_type":"Bearer","expires_at":$nextExpSec,"provider":"basic","user_id":"jason"}"""
                            )
                    }
                    "/api/auth/ws-ticket" -> {
                        val auth = request.getHeader("Authorization").orEmpty()
                        ticketTokensSeen.add(auth)
                        if (auth == "Bearer at_fresh_12h") {
                            MockResponse()
                                .setResponseCode(200)
                                .addHeader("Content-Type", "application/json")
                                .setBody("""{"ticket":"wstick_after_proactive_refresh","ttl_seconds":30}""")
                        } else {
                            MockResponse().setResponseCode(401).setBody("""{"error":"session_expired"}""")
                        }
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        try {
            val store = InMemoryDeviceCredentialStore()
            store.saveCredential(
                DeviceCredential(
                    serverId = "srv-proactive",
                    deviceId = "native_abc123",
                    bearerToken = "at_expired_12h",
                    refreshToken = "rt_initial_30d",
                    accessTokenExpiresAtMs = nowMs - 60_000L, // expired 1 minute ago
                    authProvider = "basic",
                )
            )
            val client = HermesRestClient(store, allowLoopbackCleartext = true, clockMs = { nowMs })
            val ep = EndpointDescriptor(server.url("/").toString().trimEnd('/'), EndpointKind.LAN)

            val ticket = client.mintWsTicket("srv-proactive", ep, allowInsecureLan = true)
            assertEquals("wstick_after_proactive_refresh", ticket.ticket)
            assertEquals(1, refreshCalls.get())
            assertEquals(listOf("Bearer at_fresh_12h"), ticketTokensSeen)

            val persisted = store.getCredential("srv-proactive")!!
            assertEquals("at_fresh_12h", persisted.bearerToken)
            assertEquals("rt_rotated_30d", persisted.refreshToken)
            assertEquals(nextExpSec * 1000L, persisted.accessTokenExpiresAtMs)
            assertEquals("basic", persisted.authProvider)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun reactiveRefreshOn401DeduplicatesConcurrentRequestsAndRotatesTokens() = runBlocking {
        val nowMs = 1_800_000_000_000L
        val nextExpSec = (nowMs / 1000L) + 43_200L
        val refreshCalls = AtomicInteger(0)
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.path) {
                    "/auth/native/refresh" -> {
                        val n = refreshCalls.incrementAndGet()
                        // Slight delay to force concurrent callers to coalesce behind the per-server mutex.
                        Thread.sleep(60L)
                        MockResponse()
                            .setResponseCode(200)
                            .addHeader("Content-Type", "application/json")
                            .setBody(
                                """{"access_token":"at_rotated_$n","refresh_token":"rt_rotated_$n","token_type":"Bearer","expires_at":$nextExpSec,"provider":"basic"}"""
                            )
                    }
                    "/api/auth/ws-ticket" -> {
                        val auth = request.getHeader("Authorization").orEmpty()
                        if (auth == "Bearer at_rotated_1") {
                            MockResponse()
                                .setResponseCode(200)
                                .addHeader("Content-Type", "application/json")
                                .setBody("""{"ticket":"wstick_singleflight_ok","ttl_seconds":30}""")
                        } else {
                            MockResponse()
                                .setResponseCode(401)
                                .addHeader("Content-Type", "application/json")
                                .setBody("""{"error":"session_expired","reason":"invalid_or_expired_session"}""")
                        }
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        try {
            val store = InMemoryDeviceCredentialStore()
            store.saveCredential(
                DeviceCredential(
                    serverId = "srv-reactive",
                    deviceId = "native_def456",
                    bearerToken = "at_stale_unknown_exp",
                    refreshToken = "rt_valid_30d",
                    accessTokenExpiresAtMs = null, // unknown expiry -> forces reactive 401 refresh path
                    authProvider = "basic",
                )
            )
            val client = HermesRestClient(store, allowLoopbackCleartext = true, clockMs = { nowMs })
            val ep = EndpointDescriptor(server.url("/").toString().trimEnd('/'), EndpointKind.LAN)

            val tickets = (1..5).map {
                async(Dispatchers.IO) {
                    client.mintWsTicket("srv-reactive", ep, allowInsecureLan = true)
                }
            }.awaitAll()

            assertEquals(5, tickets.size)
            assertTrue(tickets.all { it.ticket == "wstick_singleflight_ok" })
            assertEquals("Concurrent 401s must coalesce into a single /auth/native/refresh call", 1, refreshCalls.get())

            val persisted = store.getCredential("srv-reactive")!!
            assertEquals("at_rotated_1", persisted.bearerToken)
            assertEquals("rt_rotated_1", persisted.refreshToken)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun transient503DuringRefreshPreservesCredentialsWhile401Revokes() = runBlocking {
        val nowMs = 1_800_000_000_000L
        var refreshStatus = 503
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.path) {
                    "/auth/native/refresh" -> MockResponse()
                        .setResponseCode(refreshStatus)
                        .addHeader("Content-Type", "application/json")
                        .setBody("""{"error":"session_expired","detail":"refresh status $refreshStatus"}""")
                    else -> MockResponse().setResponseCode(401).setBody("""{"error":"session_expired"}""")
                }
            }
        }
        server.start()
        try {
            val store = InMemoryDeviceCredentialStore()
            store.saveCredential(
                DeviceCredential(
                    serverId = "srv-err",
                    deviceId = "native_err",
                    bearerToken = "at_expired",
                    refreshToken = "rt_still_good",
                    accessTokenExpiresAtMs = nowMs - 1_000L,
                    authProvider = "basic",
                )
            )
            val client = HermesRestClient(store, allowLoopbackCleartext = true, clockMs = { nowMs })
            val ep = EndpointDescriptor(server.url("/").toString().trimEnd('/'), EndpointKind.LAN)

            // 503 must throw transient RestApiException, NOT AuthException.DeviceRevoked.
            try {
                client.mintWsTicket("srv-err", ep, allowInsecureLan = true)
                fail("Expected RestApiException on HTTP 503 refresh outage")
            } catch (e: RestApiException) {
                assertEquals(503, e.statusCode)
            }
            assertEquals("rt_still_good", store.getCredential("srv-err")?.refreshToken)

            // 401 from /auth/native/refresh IS terminal and must throw AuthException.DeviceRevoked.
            refreshStatus = 401
            try {
                client.mintWsTicket("srv-err", ep, allowInsecureLan = true)
                fail("Expected AuthException.DeviceRevoked on HTTP 401 refresh rejection")
            } catch (e: AuthException.DeviceRevoked) {
                assertEquals("srv-err", e.serverId)
            }
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun gatewayClientReconnectsAfterAccessTokenExpiryWithoutEnteringAuthRevoked() = runBlocking {
        val nowMs = 1_800_000_000_000L
        val nextExpSec = (nowMs / 1000L) + 43_200L
        val readyFrame = javaClass.classLoader!!
            .getResourceAsStream("wave1/gateway.ready.json")!!
            .use { it.readBytes().toString(Charsets.UTF_8) }

        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.requestUrl?.encodedPath) {
                    "/auth/native/refresh" -> MockResponse()
                        .setResponseCode(200)
                        .addHeader("Content-Type", "application/json")
                        .setBody(
                            """{"access_token":"at_gateway_renewed","refresh_token":"rt_gateway_renewed","token_type":"Bearer","expires_at":$nextExpSec,"provider":"basic"}"""
                        )
                    "/api/auth/ws-ticket" -> {
                        if (request.getHeader("Authorization") == "Bearer at_gateway_renewed") {
                            MockResponse()
                                .setResponseCode(200)
                                .addHeader("Content-Type", "application/json")
                                .setBody("""{"ticket":"wstick_gateway_renewed","ttl_seconds":30}""")
                        } else {
                            MockResponse().setResponseCode(401).setBody("""{"error":"session_expired"}""")
                        }
                    }
                    "/api/ws" -> MockResponse()
                        .addHeader("Sec-WebSocket-Protocol", "hermes-gateway-v1")
                        .withWebSocketUpgrade(object : WebSocketListener() {
                            override fun onOpen(webSocket: WebSocket, response: Response) {
                                webSocket.send(readyFrame)
                            }
                        })
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val store = InMemoryDeviceCredentialStore()
            store.saveCredential(
                DeviceCredential(
                    serverId = "srv-gw-refresh",
                    deviceId = "native_gw",
                    bearerToken = "at_expired_overnight",
                    refreshToken = "rt_valid_30d",
                    accessTokenExpiresAtMs = nowMs - 10_000L,
                    authProvider = "basic",
                )
            )
            val rest = HermesRestClient(store, allowLoopbackCleartext = true, clockMs = { nowMs })
            val gw = JsonRpcGatewayClient(
                scope = scope,
                credentialStore = store,
                restClient = rest,
                allowLoopbackCleartext = true,
            )
            val ep = EndpointDescriptor(server.url("/").toString().trimEnd('/'), EndpointKind.LAN)
            gw.connect("srv-gw-refresh", listOf(ep), allowInsecureLan = true)

            val connected = withTimeout(5_000L) {
                gw.state.first { it is ConnectionState.Connected || it is ConnectionState.AuthRevoked }
            }
            assertTrue("Expected Connected after automatic token refresh, got $connected", connected is ConnectionState.Connected)
            assertEquals("at_gateway_renewed", store.getCredential("srv-gw-refresh")?.bearerToken)
            assertEquals("rt_gateway_renewed", store.getCredential("srv-gw-refresh")?.refreshToken)
            gw.disconnect()
        } finally {
            scope.cancel()
            server.shutdown()
        }
    }

    @Test
    fun refreshTokensAreRedactedFromToStringAndSecretRedactor() {
        val rawRt = "super_secret_refresh_token_value_999"
        val rawAt = "super_secret_access_token_value_888"
        val cred = DeviceCredential(
            serverId = "srv1",
            deviceId = "native_1",
            bearerToken = rawAt,
            refreshToken = rawRt,
            accessTokenExpiresAtMs = 1_800_000_000_000L,
            authProvider = "basic",
        )
        assertFalse(cred.toString().contains(rawRt))
        assertFalse(cred.toString().contains(rawAt))

        val req = NativeTokenRefreshRequest(refreshToken = rawRt, provider = "basic")
        assertFalse(req.toString().contains(rawRt))

        val redactedJson = SecretRedactor.redact("""{"access_token":"$rawAt","refresh_token":"$rawRt"}""")
        assertFalse(redactedJson.contains(rawAt))
        assertFalse(redactedJson.contains(rawRt))
    }
}
