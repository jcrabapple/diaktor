package com.hermes.android.protocol

import com.hermes.android.protocol.auth.InMemoryDeviceCredentialStore
import com.hermes.android.protocol.client.HermesRestClient
import com.hermes.android.protocol.client.PairOutcome
import com.hermes.android.protocol.model.EndpointDescriptor
import com.hermes.android.protocol.model.EndpointKind
import java.security.MessageDigest
import java.util.Base64
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
        } finally {
            server.shutdown()
        }
    }
}
