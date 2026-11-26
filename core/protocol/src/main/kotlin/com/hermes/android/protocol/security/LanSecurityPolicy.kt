package com.hermes.android.protocol.security

import com.hermes.android.protocol.model.EndpointDescriptor
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response

class SecurityPolicyException(rawMessage: String, cause: Throwable? = null) :
    IOException(SecretRedactor.redact(rawMessage), cause)

/**
 * Enforces Hermes Android network cleartext & private-address rules (`WAVE2_ANDROID_SPEC.md` §3.1):
 * - `https://` and `wss://` are always allowed (subject to TLS trust / SPKI pinning).
 * - `http://` and `ws://` are **blocked globally by default** (`allowInsecureLan = false`).
 * - When `allowInsecureLan = true`, cleartext is restricted strictly to RFC1918 (`10.0.0.0/8`,
 *   `172.16.0.0/12`, `192.168.0.0/16`) and Tailscale CGNAT (`100.64.0.0/10`) targets, verified
 *   both pre-flight and **post-DNS resolution** inside [LanCleartextInterceptor] so DNS rebinding
 *   to a public IP over cleartext is impossible.
 * - Loopback (`127.0.0.0/8`, `::1`, `localhost`) cleartext is rejected unless `allowLoopbackCleartext = true`
 *   is explicitly passed by local JVM / `MockWebServer` test harnesses.
 *
 * Platform note: `:app`'s `res/xml/network_security_config.xml` sets `<base-config cleartextTrafficPermitted="false" />`,
 * which enforces OS-level cleartext denial across Android WebViews and third-party libraries; any future
 * Android runtime opt-in for LAN HTTP must still pass [LanSecurityPolicy] + [LanCleartextInterceptor].
 */
object LanSecurityPolicy {
    private val IPV4_LITERAL_RE = Regex("""^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$""")

    fun validate(
        endpoint: EndpointDescriptor,
        allowInsecureLan: Boolean,
        allowLoopbackCleartext: Boolean = false,
    ) {
        validateUrl(
            rawUrl = endpoint.url,
            allowInsecureLan = allowInsecureLan,
            allowLoopbackCleartext = allowLoopbackCleartext,
        )
    }

    fun validateUrl(
        rawUrl: String,
        allowInsecureLan: Boolean,
        allowLoopbackCleartext: Boolean = false,
    ) {
        val normalizedForHttpUrl = when {
            rawUrl.startsWith("wss://", ignoreCase = true) -> "https://" + rawUrl.substring(6)
            rawUrl.startsWith("ws://", ignoreCase = true) -> "http://" + rawUrl.substring(5)
            else -> rawUrl
        }
        val httpUrl = normalizedForHttpUrl.toHttpUrlOrNull()
            ?: throw SecurityPolicyException("Malformed endpoint URL: $rawUrl")

        if (httpUrl.username.isNotEmpty() || httpUrl.password.isNotEmpty()) {
            throw SecurityPolicyException("URL userinfo credentials are forbidden: ${httpUrl.host}")
        }

        if (httpUrl.isHttps) {
            return
        }

        val host = httpUrl.host.removeSurrounding("[", "]")
        if (allowLoopbackCleartext && isLoopbackLiteralOrLocalhost(host)) {
            return
        }

        if (!allowInsecureLan) {
            throw SecurityPolicyException(
                "Cleartext ${rawUrl.substringBefore("://").lowercase()}:// is blocked for '$host' (allowInsecureLan=false)"
            )
        }

        val ipv4 = parseIpv4Bytes(host)
        if (ipv4 != null) {
            if (!isRfc1918Bytes(ipv4) && !isCgnatTailscaleBytes(ipv4)) {
                throw SecurityPolicyException(
                    "Cleartext HTTP/WS is forbidden for non-private IPv4 target '$host'"
                )
            }
            return
        }

        if (host.contains(':')) {
            // IPv6 literal: neither RFC1918 IPv4 nor 100.64.0.0/10 CGNAT (loopback handled above).
            throw SecurityPolicyException(
                "Cleartext HTTP/WS is forbidden for IPv6 target '$host'; use HTTPS/WSS"
            )
        }

        if (!isLocalOrTailscaleHostnameCandidate(host)) {
            throw SecurityPolicyException(
                "Plain HTTP/WS is blocked for public host '$host'. Use https:// or Tailscale Serve."
            )
        }
    }

    fun validateResolvedAddress(
        address: InetAddress,
        allowInsecureLan: Boolean,
        allowLoopbackCleartext: Boolean = false,
    ) {
        if (allowLoopbackCleartext && address.isLoopbackAddress) {
            return
        }
        if (!allowInsecureLan) {
            throw SecurityPolicyException(
                "Cleartext connection blocked post-DNS to ${address.hostAddress} (allowInsecureLan=false)"
            )
        }
        val allowed = when (address) {
            is Inet4Address -> {
                val raw = address.address
                isRfc1918Bytes(raw) || isCgnatTailscaleBytes(raw)
            }
            is Inet6Address -> false
            else -> false
        }
        if (!allowed) {
            throw SecurityPolicyException(
                "Cleartext connection refused post-DNS: resolved IP ${address.hostAddress} is outside RFC1918 and 100.64.0.0/10"
            )
        }
    }

    fun isRfc1918Literal(host: String): Boolean {
        val bytes = parseIpv4Bytes(host.removeSurrounding("[", "]")) ?: return false
        return isRfc1918Bytes(bytes)
    }

    fun isCgnatTailscaleLiteral(host: String): Boolean {
        val bytes = parseIpv4Bytes(host.removeSurrounding("[", "]")) ?: return false
        return isCgnatTailscaleBytes(bytes)
    }

    fun isLoopbackLiteralOrLocalhost(host: String): Boolean {
        val cleaned = host.removeSurrounding("[", "]").lowercase()
        if (cleaned == "localhost" || cleaned == "::1" || cleaned == "0:0:0:0:0:0:0:1") {
            return true
        }
        val bytes = parseIpv4Bytes(cleaned) ?: return false
        return (bytes[0].toInt() and 0xFF) == 127
    }

    internal fun parseIpv4Bytes(host: String): ByteArray? {
        val match = IPV4_LITERAL_RE.matchEntire(host.trim()) ?: return null
        val out = ByteArray(4)
        for (i in 0..3) {
            val octet = match.groupValues[i + 1].toIntOrNull() ?: return null
            if (octet !in 0..255) return null
            out[i] = octet.toByte()
        }
        return out
    }

    private fun isRfc1918Bytes(b: ByteArray): Boolean {
        val b0 = b[0].toInt() and 0xFF
        val b1 = b[1].toInt() and 0xFF
        return b0 == 10 ||
            (b0 == 172 && (b1 and 0xF0) == 16) ||
            (b0 == 192 && b1 == 168)
    }

    private fun isCgnatTailscaleBytes(b: ByteArray): Boolean {
        val b0 = b[0].toInt() and 0xFF
        val b1 = b[1].toInt() and 0xFF
        // 100.64.0.0/10 -> 100.64.0.0 .. 100.127.255.255
        return b0 == 100 && (b1 and 0xC0) == 64
    }

    private fun isLocalOrTailscaleHostnameCandidate(host: String): Boolean {
        val lower = host.lowercase().trimEnd('.')
        if (lower.isEmpty() || lower == "localhost") return false
        return lower.endsWith(".local") ||
            lower.endsWith(".lan") ||
            lower.endsWith(".home.arpa") ||
            lower.endsWith(".ts.net") ||
            !lower.contains('.')
    }
}

/**
 * OkHttp **network** interceptor (`addNetworkInterceptor`) that verifies the actual TCP peer IP
 * post-DNS before any HTTP request line or `Authorization: Bearer` header is written to the socket.
 */
class LanCleartextInterceptor(
    private val allowInsecureLan: Boolean,
    private val allowLoopbackCleartext: Boolean = false,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!request.isHttps) {
            LanSecurityPolicy.validateUrl(
                rawUrl = request.url.toString(),
                allowInsecureLan = allowInsecureLan,
                allowLoopbackCleartext = allowLoopbackCleartext,
            )
            val peerAddress = chain.connection()?.route()?.socketAddress?.address
                ?: throw SecurityPolicyException("Missing resolved socket peer address on cleartext connection")
            LanSecurityPolicy.validateResolvedAddress(
                address = peerAddress,
                allowInsecureLan = allowInsecureLan,
                allowLoopbackCleartext = allowLoopbackCleartext,
            )
        }
        return chain.proceed(request)
    }
}
