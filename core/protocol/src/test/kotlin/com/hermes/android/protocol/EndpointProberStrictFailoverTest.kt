package com.hermes.android.protocol

import com.hermes.android.protocol.model.EndpointDescriptor
import com.hermes.android.protocol.model.EndpointKind
import com.hermes.android.protocol.network.EndpointProbeOutcome
import com.hermes.android.protocol.network.EndpointProber
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EndpointProberStrictFailoverTest {

    @Test
    fun `does not fail over past HTTP 401 403 or 500 hard failures`() = runBlocking {
        for (status in listOf(401, 403, 500)) {
            val primary = MockWebServer()
            val backup = MockWebServer()
            try {
                primary.enqueue(MockResponse().setResponseCode(status))
                backup.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true}"""))
                primary.start()
                backup.start()

                val prober = EndpointProber(perEndpointTimeoutMs = 1_500L, allowLoopbackCleartext = true)
                val outcome = prober.probeReachableEndpoint(
                    endpoints = listOf(
                        EndpointDescriptor(url = primary.url("/").toString().trimEnd('/'), kind = EndpointKind.LAN),
                        EndpointDescriptor(url = backup.url("/").toString().trimEnd('/'), kind = EndpointKind.TAILSCALE),
                    ),
                    allowInsecureLan = true,
                    preferLan = true,
                )

                assertTrue("Expected HardFailure for HTTP $status, got $outcome", outcome is EndpointProbeOutcome.HardFailure)
                assertEquals(status, (outcome as EndpointProbeOutcome.HardFailure).statusCode)
                assertEquals("Backup endpoint must never be probed after HTTP $status", 0, backup.requestCount)
            } finally {
                primary.shutdown()
                backup.shutdown()
            }
        }
    }

    @Test
    fun `fails over cleanly on transport unreachability`() = runBlocking {
        val backup = MockWebServer()
        try {
            backup.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true}"""))
            backup.start()

            val prober = EndpointProber(perEndpointTimeoutMs = 1_000L, allowLoopbackCleartext = true)
            val outcome = prober.probeReachableEndpoint(
                endpoints = listOf(
                    EndpointDescriptor(url = "http://127.0.0.1:1", kind = EndpointKind.LAN),
                    EndpointDescriptor(url = backup.url("/").toString().trimEnd('/'), kind = EndpointKind.TAILSCALE),
                ),
                allowInsecureLan = true,
                preferLan = true,
            )

            assertTrue("Expected Reachable fallback, got $outcome", outcome is EndpointProbeOutcome.Reachable)
            assertEquals(EndpointKind.TAILSCALE, (outcome as EndpointProbeOutcome.Reachable).result.endpoint.kind)
        } finally {
            backup.shutdown()
        }
    }
}
