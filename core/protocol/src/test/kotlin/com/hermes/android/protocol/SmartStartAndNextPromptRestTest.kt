package com.hermes.android.protocol

import com.hermes.android.protocol.auth.DeviceCredential
import com.hermes.android.protocol.auth.InMemoryDeviceCredentialStore
import com.hermes.android.protocol.client.HermesRestClient
import com.hermes.android.protocol.model.EndpointDescriptor
import com.hermes.android.protocol.model.EndpointKind
import com.hermes.android.protocol.model.SessionCreateParams
import com.hermes.android.protocol.model.SmartStartSeedBuilder
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartStartAndNextPromptRestTest {

    @Test
    fun sessionCreateParamsSerializesHiddenSmartStartSeedRow() {
        val seeds = SmartStartSeedBuilder.buildSeedMessages(enabled = true, instruction = "Keep answers crisp.")
        val json = HermesJson.encodeToString(
            SessionCreateParams.serializer(),
            SessionCreateParams(profile = "default", title = "Phone chat", messages = seeds),
        )
        assertTrue(json.contains("\"display_kind\":\"hidden\""))
        assertTrue(json.contains("Keep answers crisp."))
        assertTrue(json.contains("Diaktor"))
    }

    @Test
    fun nextPromptRestEndpointsFetchDismissAndRescanPlugins() = runBlocking {
        var dismissedSession = ""
        var rescanned = false
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    request.method == "GET" && path.startsWith("/api/plugins/next-prompt/suggestion") -> MockResponse()
                        .setResponseCode(200)
                        .addHeader("Content-Type", "application/json")
                        .setBody("""{"suggestion":{"text":"Deploy to staging","session_id":"sess-42","timestamp":1234.0}}""")
                    request.method == "POST" && path.startsWith("/api/plugins/next-prompt/dismiss") -> {
                        dismissedSession = request.requestUrl?.queryParameter("session_id").orEmpty()
                        MockResponse().setResponseCode(200).setBody("{}")
                    }
                    request.method == "GET" && path.startsWith("/api/dashboard/plugins/rescan") -> {
                        rescanned = true
                        MockResponse().setResponseCode(200).setBody("{}")
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        try {
            val credStore = InMemoryDeviceCredentialStore().apply {
                saveCredential(DeviceCredential("srv-np", "dev_112233445566", "hm_dev_112233445566_tok"))
            }
            val client = HermesRestClient(credStore, allowLoopbackCleartext = true)
            val endpoint = EndpointDescriptor(server.url("/").toString().trimEnd('/'), EndpointKind.LAN)

            val resp = client.getNextPromptSuggestion("srv-np", endpoint, "sess-42", "default", allowInsecureLan = true)
            assertEquals("Deploy to staging", resp.suggestion?.text)

            client.dismissNextPromptSuggestion("srv-np", endpoint, "sess-42", "default", allowInsecureLan = true)
            assertEquals("sess-42", dismissedSession)

            client.rescanDashboardPlugins("srv-np", endpoint, "default", allowInsecureLan = true)
            assertTrue(rescanned)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun shortAnswersPromptShaperAppendsOnlyWhenEnabledAndNonSlash() {
        val raw = "Explain Kotlin Flow cold vs hot streams."
        assertEquals(raw, com.hermes.android.protocol.model.ShortAnswersPromptShaper.apply(raw, enabled = false))

        val shaped = com.hermes.android.protocol.model.ShortAnswersPromptShaper.apply(raw, enabled = true)
        assertTrue(shaped.startsWith(raw))
        assertTrue(shaped.endsWith(com.hermes.android.protocol.model.ShortAnswersPromptShaper.SUFFIX))
        assertEquals(shaped, com.hermes.android.protocol.model.ShortAnswersPromptShaper.apply(shaped, enabled = true))

        val slash = "/status"
        assertEquals(slash, com.hermes.android.protocol.model.ShortAnswersPromptShaper.apply(slash, enabled = true))
        assertEquals("   ", com.hermes.android.protocol.model.ShortAnswersPromptShaper.apply("   ", enabled = true))
    }
}
