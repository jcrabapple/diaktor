package com.hermes.android.protocol

import com.hermes.android.protocol.model.EndpointDescriptor
import com.hermes.android.protocol.model.EndpointKind
import com.hermes.android.protocol.model.GatewayEvent
import com.hermes.android.protocol.model.GatewayEventDecoder
import com.hermes.android.protocol.model.RawEventEnvelope
import com.hermes.android.protocol.network.HermesOkHttpFactory
import com.hermes.android.protocol.network.TransportAuthConfig
import com.hermes.android.protocol.security.SecurityPolicyException
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class Tier2ProtocolAndTransportAuthTest {

    @Test
    fun `decodes background complete, session control updated, and message reaction events`() {
        val bgEvent = GatewayEventDecoder.decode(
            RawEventEnvelope(
                type = "background.complete",
                sessionId = "s-1",
                payload = buildJsonObject {
                    put("task_id", "bg-42")
                    put("prompt", "summarize logs")
                    put("text", "All systems nominal")
                },
            )
        )
        assertTrue(bgEvent is GatewayEvent.BackgroundTaskEvent)
        assertEquals("bg-42", (bgEvent as GatewayEvent.BackgroundTaskEvent).payload.effectiveTaskId)
        assertEquals("All systems nominal", bgEvent.payload.effectiveOutput)

        val ctrlEvent = GatewayEventDecoder.decode(
            RawEventEnvelope(
                type = "session.control.updated",
                sessionId = "s-1",
                payload = buildJsonObject {
                    put("active", true)
                    put("kind", "goal")
                    put("status", "paused")
                    put("title", "Ship release 2.4")
                },
            )
        )
        assertTrue(ctrlEvent is GatewayEvent.SessionControlUpdated)
        assertEquals("goal", (ctrlEvent as GatewayEvent.SessionControlUpdated).payload.effectiveKind)
        assertEquals("paused", ctrlEvent.payload.status)

        val reactEvent = GatewayEventDecoder.decode(
            RawEventEnvelope(
                type = "message.reaction",
                sessionId = "s-1",
                payload = buildJsonObject {
                    put("message_id", "user:1")
                    put("emoji", "🔥")
                    put("actor", "agent")
                },
            )
        )
        assertTrue(reactEvent is GatewayEvent.MessageReaction)
        assertEquals("user:1", (reactEvent as GatewayEvent.MessageReaction).payload.effectiveMessageId)
        assertEquals("🔥", reactEvent.payload.emoji)
    }

    @Test
    fun `HermesOkHttpFactory injects Cloudflare Access headers when configured`() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
        server.start()
        try {
            val url = server.url("/health").toString()
            val client = HermesOkHttpFactory.create(
                endpoint = EndpointDescriptor(url = server.url("/").toString().trimEnd('/'), kind = EndpointKind.LAN),
                allowInsecureLan = true,
                allowLoopbackCleartext = true,
                transportAuth = TransportAuthConfig(
                    cfAccessClientId = "cf-client-id-123",
                    cfAccessClientSecret = "cf-secret-xyz",
                ),
            )
            client.newCall(Request.Builder().url(url).get().build()).execute().use { resp ->
                assertEquals(200, resp.code)
            }
            val recorded = server.takeRequest()
            assertEquals("cf-client-id-123", recorded.getHeader("CF-Access-Client-Id"))
            assertEquals("cf-secret-xyz", recorded.getHeader("CF-Access-Client-Secret"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `invalid PKCS12 bytes throw SecurityPolicyException`() {
        try {
            HermesOkHttpFactory.buildPkcs12KeyManagers("not-a-valid-p12".toByteArray(), "secret")
            fail("Expected SecurityPolicyException for invalid PKCS#12 bytes")
        } catch (_: SecurityPolicyException) {
            // Expected
        }
    }
}
