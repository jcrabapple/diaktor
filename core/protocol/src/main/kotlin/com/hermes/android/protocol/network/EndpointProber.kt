package com.hermes.android.protocol.network

import com.hermes.android.protocol.model.EndpointDescriptor
import com.hermes.android.protocol.model.EndpointKind
import com.hermes.android.protocol.security.LanSecurityPolicy
import java.io.IOException
import javax.net.ssl.SSLException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request

data class EndpointProbeResult(
    val endpoint: EndpointDescriptor,
    val rttMs: Long,
)

/**
 * Outcome of probing a server's candidate routes (LAN / Tailscale / Public).
 * Failover is allowed ONLY on transport unreachability / timeouts; TLS pin/cert errors and
 * HTTP 401/403/5xx responses return [HardFailure] immediately so security/auth issues surface loudly.
 */
sealed interface EndpointProbeOutcome {
    data class Reachable(val result: EndpointProbeResult) : EndpointProbeOutcome
    data class HardFailure(
        val endpoint: EndpointDescriptor,
        val statusCode: Int? = null,
        val reason: String,
        val isTlsError: Boolean = false,
    ) : EndpointProbeOutcome
    data object AllUnreachable : EndpointProbeOutcome
}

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
    ): EndpointProbeResult? = when (val outcome = probeReachableEndpoint(endpoints, allowInsecureLan, preferLan)) {
        is EndpointProbeOutcome.Reachable -> outcome.result
        is EndpointProbeOutcome.HardFailure -> null
        EndpointProbeOutcome.AllUnreachable -> null
    }

    suspend fun probeReachableEndpoint(
        endpoints: List<EndpointDescriptor>,
        allowInsecureLan: Boolean = false,
        preferLan: Boolean = true,
    ): EndpointProbeOutcome = withContext(Dispatchers.IO) {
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

            when (val single = probeSingle(candidate, allowInsecureLan)) {
                is EndpointProbeOutcome.Reachable -> return@withContext single
                is EndpointProbeOutcome.HardFailure -> return@withContext single
                EndpointProbeOutcome.AllUnreachable -> continue
            }
        }
        EndpointProbeOutcome.AllUnreachable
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
    ): EndpointProbeOutcome {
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
                        return EndpointProbeOutcome.Reachable(
                            EndpointProbeResult(endpoint = endpoint, rttMs = elapsedMs)
                        )
                    }
                    if (resp.code == 404) {
                        // Continue to next fallback probe path on the same endpoint
                        return@use
                    }
                    if (resp.code == 401 || resp.code == 403 || (resp.code in 500..599 && resp.code !in setOf(502, 503, 504))) {
                        return EndpointProbeOutcome.HardFailure(
                            endpoint = endpoint,
                            statusCode = resp.code,
                            reason = "HTTP ${resp.code} from $origin$probePath",
                            isTlsError = false,
                        )
                    }
                    return EndpointProbeOutcome.AllUnreachable
                }
            }
        } catch (ssl: SSLException) {
            return EndpointProbeOutcome.HardFailure(
                endpoint = endpoint,
                statusCode = null,
                reason = ssl.message ?: "TLS certificate verification failed",
                isTlsError = true,
            )
        } catch (_: IOException) {
            // Transport unreachability / timeout / DNS failure -> eligible for failover
            return EndpointProbeOutcome.AllUnreachable
        } catch (_: Exception) {
            return EndpointProbeOutcome.AllUnreachable
        } finally {
            client.connectionPool.evictAll()
        }
        return EndpointProbeOutcome.AllUnreachable
    }

    companion object {
        const val DEFAULT_PROBE_TIMEOUT_MS = 2_500L
        private val PROBE_PATHS = listOf("/health", "/api/auth/providers", "/api/health")
    }
}
