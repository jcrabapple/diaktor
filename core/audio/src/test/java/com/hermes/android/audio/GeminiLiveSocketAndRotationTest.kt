package com.hermes.android.audio

import com.hermes.android.audio.socket.GeminiLiveCloseSignal
import com.hermes.android.audio.socket.GeminiLiveSocket
import com.hermes.android.audio.socket.GeminiLiveSocketState
import com.hermes.android.audio.socket.GeminiLiveTokenProvider
import com.hermes.android.audio.socket.GeminiLiveTransportSession
import com.hermes.android.audio.socket.GeminiLiveWebSocketTransport
import com.hermes.android.audio.socket.OkHttpGeminiLiveTransport
import com.hermes.android.audio.wire.GeminiLiveEvent
import com.hermes.android.protocol.model.GeminiLiveTokenResponse
import com.hermes.android.protocol.security.SecurityPolicyException
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.ByteString.Companion.encodeUtf8
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiLiveSocketAndRotationTest {

    @Test
    fun okHttpTransportUsesAuthorizationTokenHeaderNoQueryParamsAndZeroesToken() = runBlocking {
        val server = MockWebServer()
        val receivedSetup = CompletableDeferred<String>()
        val receivedAudio = CompletableDeferred<String>()
        val receivedAuthHeader = CompletableDeferred<String?>()
        val receivedPath = CompletableDeferred<String>()

        server.enqueue(
            MockResponse().withWebSocketUpgrade(
                object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        // Wait for client setup frame before replying with binary UTF-8 setupComplete.
                    }

                    override fun onMessage(webSocket: WebSocket, text: String) {
                        if (text.contains("\"setup\"")) {
                            receivedSetup.complete(text)
                            // Exercise Gemini Live's real-world binary UTF-8 JSON frame path.
                            webSocket.send("{\"setupComplete\":{}}".encodeUtf8())
                        } else if (text.contains("\"realtimeInput\"")) {
                            receivedAudio.complete(text)
                        }
                    }

                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                        webSocket.close(code, null)
                    }
                }
            )
        )
        server.start()

        val wsUrl = server.url("/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContentConstrained")
            .toString()
            .replaceFirst("http://", "ws://")

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val rawSecretToken = "auth_tokens/ephemeral_secret_unit_test_999"
        val socket = GeminiLiveSocket(
            scope = scope,
            tokenProvider = GeminiLiveTokenProvider { _, _ ->
                GeminiLiveTokenResponse(
                    ok = true,
                    token = rawSecretToken,
                    wsUrl = wsUrl,
                    model = "models/gemini-2.5-flash-native-audio-latest",
                    voice = "Aoede",
                    expiresAt = Instant.now().plusSeconds(1800).toString(),
                    newSessionExpiresAt = Instant.now().plusSeconds(120).toString(),
                )
            },
            transport = OkHttpGeminiLiveTransport(allowLoopbackCleartextForTest = true),
        )

        try {
            socket.connect(voice = "Aoede")
            val req = server.takeRequest()
            receivedAuthHeader.complete(req.getHeader("Authorization"))
            receivedPath.complete(req.path ?: "")

            assertEquals("Token $rawSecretToken", receivedAuthHeader.await())
            assertFalse("Query string must not carry credentials", receivedPath.await().contains("?"))

            val setupJson = withTimeout(5_000) { receivedSetup.await() }
            assertTrue(setupJson.contains("models/gemini-2.5-flash-native-audio-latest"))
            assertTrue(setupJson.contains("\"sessionResumption\""))

            val state = socket.state.value
            assertTrue(state is GeminiLiveSocketState.Ready)
            assertFalse("Ephemeral token must never leak in state toString()", state.toString().contains(rawSecretToken))

            assertTrue(socket.sendPcmAudio(byteArrayOf(1, 2, 3, 4)))
            val audioJson = withTimeout(5_000) { receivedAudio.await() }
            assertTrue(audioJson.contains("audio/pcm;rate=16000"))
        } finally {
            socket.disconnect()
            scope.cancel()
            server.shutdown()
        }
    }

    @Test(expected = SecurityPolicyException::class)
    fun okHttpTransportRejectsCleartextWsByDefault() = runBlocking {
        val transport = OkHttpGeminiLiveTransport(allowLoopbackCleartextForTest = false)
        val token = "auth_tokens/secret".toCharArray()
        try {
            transport.open(
                wsUrl = "ws://127.0.0.1:9999/ws",
                ephemeralToken = token,
                connectTimeoutMs = 2_000L,
            )
        } finally {
            assertTrue("Token CharArray must be zeroized on policy failure", token.all { it == '\u0000' })
        }
        Unit
    }

    @Test
    fun goAwayRotatesTokenWithLatestResumptionHandleAndSwapsSocketsCleanly() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val mintCalls = CopyOnWriteArrayList<String?>()
        val sessions = CopyOnWriteArrayList<FakeTransportSession>()
        val tokenSeq = AtomicInteger(0)

        val transport = GeminiLiveWebSocketTransport { _, tokenChars, _ ->
            // Verify token arrived non-empty, then wipe it as production transport does.
            assertTrue(tokenChars.isNotEmpty())
            tokenChars.fill('\u0000')
            FakeTransportSession().also { sess ->
                sessions.add(sess)
                // Auto-ack setup frame.
                sess.onSent = { frame ->
                    if (frame.contains("\"setup\"")) {
                        sess.inboundFrames.trySend("{\"setupComplete\":{}}")
                    }
                }
            }
        }

        val socket = GeminiLiveSocket(
            scope = scope,
            tokenProvider = GeminiLiveTokenProvider { resumptionHandle, voice ->
                mintCalls.add(resumptionHandle)
                val n = tokenSeq.incrementAndGet()
                GeminiLiveTokenResponse(
                    ok = true,
                    token = "auth_tokens/rot_token_$n",
                    wsUrl = "wss://generativelanguage.googleapis.com/ws/BidiGenerateContentConstrained",
                    model = "models/gemini-2.5-flash-native-audio-latest",
                    voice = voice ?: "Aoede",
                    expiresAt = Instant.now().plusSeconds(1800).toString(),
                    newSessionExpiresAt = Instant.now().plusSeconds(120).toString(),
                )
            },
            transport = transport,
        )

        try {
            socket.connect(voice = "Aoede")
            assertEquals(1, sessions.size)
            assertEquals(listOf<String?>(null), mintCalls.toList())

            // Server sends sessionResumptionUpdate followed by goAway.
            sessions[0].inboundFrames.trySend(
                """{"sessionResumptionUpdate":{"newHandle":"handles/resume_abc123","resumable":true}}"""
            )
            sessions[0].inboundFrames.trySend(
                """{"goAway":{"timeLeft":"30s"}}"""
            )

            val rotatedState = withTimeout(5_000) {
                socket.state.first { it is GeminiLiveSocketState.Ready && it.rotationCount == 1 }
            } as GeminiLiveSocketState.Ready

            assertEquals(1, rotatedState.rotationCount)
            assertEquals(2, sessions.size)
            assertEquals(listOf(null, "handles/resume_abc123"), mintCalls.toList())
            assertTrue("Old socket must be closed after seamless swap", sessions[0].closed)
            assertFalse("New socket must remain open", sessions[1].closed)

            val secondSetup = sessions[1].sentFrames.firstOrNull { it.contains("\"setup\"") }
            assertNotNull(secondSetup)
            assertTrue(secondSetup!!.contains("handles/resume_abc123"))
        } finally {
            socket.disconnect()
            scope.cancel()
        }
    }

    @Test
    fun proactivePreExpiryTimerRotatesBeforeTokenExpires() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val mintCount = AtomicInteger(0)
        val sessions = CopyOnWriteArrayList<FakeTransportSession>()
        val nowMs = Instant.parse("2026-11-26T08:00:00Z").toEpochMilli()

        val socket = GeminiLiveSocket(
            scope = scope,
            tokenProvider = GeminiLiveTokenProvider { _, _ ->
                val count = mintCount.incrementAndGet()
                val expiry = if (count == 1) {
                    Instant.ofEpochMilli(nowMs + 250L).toString()
                } else {
                    Instant.ofEpochMilli(nowMs + 1_800_000L).toString()
                }
                GeminiLiveTokenResponse(
                    ok = true,
                    token = "auth_tokens/proactive_$count",
                    wsUrl = "wss://generativelanguage.googleapis.com/ws/BidiGenerateContentConstrained",
                    model = "models/gemini-2.5-flash-native-audio-latest",
                    voice = "Aoede",
                    expiresAt = expiry,
                    newSessionExpiresAt = expiry,
                )
            },
            transport = GeminiLiveWebSocketTransport { _, tokenChars, _ ->
                tokenChars.fill('\u0000')
                FakeTransportSession().also { sess ->
                    sessions.add(sess)
                    sess.onSent = { frame ->
                        if (frame.contains("\"setup\"")) {
                            sess.inboundFrames.trySend("{\"setupComplete\":{}}")
                        }
                    }
                }
            },
            proactiveRotateLeadMs = 100L,
            clockMs = { nowMs },
        )

        try {
            socket.connect()
            val rotated = withTimeout(5_000) {
                socket.state.first { it is GeminiLiveSocketState.Ready && it.rotationCount == 1 }
            } as GeminiLiveSocketState.Ready

            assertEquals(1, rotated.rotationCount)
            assertEquals(2, mintCount.get())
            assertTrue(sessions[0].closed)
        } finally {
            socket.disconnect()
            scope.cancel()
        }
    }

    private class FakeTransportSession : GeminiLiveTransportSession {
        override val inboundFrames: Channel<String> = Channel(capacity = 64)
        override val closeSignal: CompletableDeferred<GeminiLiveCloseSignal> = CompletableDeferred()
        val sentFrames = CopyOnWriteArrayList<String>()
        @Volatile
        var closed = false
        @Volatile
        var onSent: ((String) -> Unit)? = null

        override fun sendText(text: String): Boolean {
            if (closed) return false
            sentFrames.add(text)
            onSent?.invoke(text)
            return true
        }

        override fun close(code: Int, reason: String) {
            if (!closed) {
                closed = true
                inboundFrames.close()
                closeSignal.complete(GeminiLiveCloseSignal.RemoteClosed(code, reason))
            }
        }
    }
}
