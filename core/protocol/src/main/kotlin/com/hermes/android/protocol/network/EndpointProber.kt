package com.hermes.android.protocol.network

import com.hermes.android.protocol.model.EndpointDescriptor
import com.hermes.android.protocol.model.EndpointKind
import com.hermes.android.protocol.security.LanSecurityPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request

data class EndpointProbeResult(
    val endpoint: EndpointDescriptor,
    val rttMs: Long,
)

/**
 * Probes paired server endpoints (`GET <origin>/health`, falling back to `GET <origin>/api/auth/providers`
 * when `/health` returns 404) without sending bearer tokens (`WAVE2_ANDROID_SPEC.md` §3.1.4).
 */
class EndpointProber(
    private val perEndpointTimeoutMs: Long = DEFAULT_PROBE_TIMEOUT_MS,
    private val allowLoopbackCleartext: Boolean = false,
    private val nanoClock: () -> Long = System::nanoTime,
) {
    suspend fun selectReachableEndpoint(
        endpoints: List<EndpointDescriptor>,
        allowInsecureLan: Boolean = false,
        preferLan: Boolean = true,
    ): EndpointProbeResult? = withContext(Dispatchers.IO) {
        val ordered = prioritize(endpoints, preferLan)
        for (candidate in ordered) {
            try {
                LanSecurityPolicy.validate(
                    endpoint = candidate,
                    allowInsecureLan = allowInsecureLan,
                    allowLoopbackCleartext = allowLoopbackCleartext,
                )
            } catch (_: Exception) {
                continue
            }

            val probeResult = probeSingle(candidate, allowInsecureLan)
            if (probeResult != null) {
                return@withContext probeResult
            }
        }
        null
    }

    internal fun prioritize(
        endpoints: List<EndpointDescriptor>,
        preferLan: Boolean,
    ): List<EndpointDescriptor> {
        return endpoints.sortedBy { ep ->
            when (ep.kind) {
                EndpointKind.LAN -> if (preferLan) 0 else 1
                EndpointKind.TAILSCALE -> if (preferLan) 1 else 0
                EndpointKind.PUBLIC -> 2
                else -> 3
            }
        }
    }

    private fun probeSingle(
        endpoint: EndpointDescriptor,
        allowInsecureLan: Boolean,
    ): EndpointProbeResult? {
        val client = HermesOkHttpFactory.create(
            endpoint = endpoint,
            allowInsecureLan = allowInsecureLan,
            allowLoopbackCleartext = allowLoopbackCleartext,
            connectTimeoutMs = perEndpointTimeoutMs,
            readTimeoutMs = perEndpointTimeoutMs,
            writeTimeoutMs = perEndpointTimeoutMs,
        )
        val origin = endpoint.url.trimEnd('/')
        val startNs = nanoClock()
        try {
            for (probePath in PROBE_PATHS) {
                val req = Request.Builder()
                    .url("$origin$probePath")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (resp.code in 200..299) {
                        val elapsedMs = ((nanoClock() - startNs) / 1_000_000L).coerceAtLeast(0L)
                        return EndpointProbeResult(endpoint = endpoint, rttMs = elapsedMs)
                    }
                    if (resp.code != 404) {
                        return null
                    }
                }
            }
        } catch (_: Exception) {
            return null
        } finally {
            client.connectionPool.evictAll()
        }
        return null
    }

    companion object {
        const val DEFAULT_PROBE_TIMEOUT_MS = 2_500L
        private val PROBE_PATHS = listOf("/health", "/api/auth/providers", "/api/health")
    }
}
