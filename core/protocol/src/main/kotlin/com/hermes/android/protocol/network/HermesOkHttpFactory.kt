package com.hermes.android.protocol.network

import com.hermes.android.protocol.model.EndpointDescriptor
import com.hermes.android.protocol.security.LanCleartextInterceptor
import com.hermes.android.protocol.security.SecurityPolicyException
import java.math.BigInteger
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import okhttp3.CertificatePinner
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient

/**
 * Builds hardened [OkHttpClient] instances for Hermes REST & WebSocket connections (`WAVE2_ANDROID_SPEC.md` §3.1):
 * - `followRedirects(false)` and `followSslRedirects(false)` unconditionally (`REDCHECK-P3`, NB6).
 * - Post-DNS [LanCleartextInterceptor] blocking cleartext outside RFC1918 / `100.64.0.0/10`.
 * - SHA-256 SPKI certificate pinning supporting both CA-signed and self-signed TLS certificates when
 *   [EndpointDescriptor.spkiSha256] is configured, verified during the TLS handshake AND via OkHttp's
 *   [CertificatePinner] on the established connection.
 */
object HermesOkHttpFactory {

    fun create(
        endpoint: EndpointDescriptor? = null,
        allowInsecureLan: Boolean = false,
        allowLoopbackCleartext: Boolean = false,
        connectTimeoutMs: Long = 15_000L,
        readTimeoutMs: Long = 120_000L,
        writeTimeoutMs: Long = 30_000L,
    ): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(connectTimeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
            .writeTimeout(writeTimeoutMs, TimeUnit.MILLISECONDS)
            .addNetworkInterceptor(
                LanCleartextInterceptor(
                    allowInsecureLan = allowInsecureLan,
                    allowLoopbackCleartext = allowLoopbackCleartext,
                )
            )

        val rawPin = endpoint?.spkiSha256?.trim()?.takeIf { it.isNotEmpty() }
        if (rawPin != null) {
            val normalizedUrl = when {
                endpoint.url.startsWith("wss://", ignoreCase = true) -> "https://" + endpoint.url.substring(6)
                endpoint.url.startsWith("ws://", ignoreCase = true) -> "http://" + endpoint.url.substring(5)
                else -> endpoint.url
            }
            val parsedUrl = normalizedUrl.toHttpUrlOrNull()
                ?: throw SecurityPolicyException("Invalid endpoint URL for SPKI pin: ${endpoint.url}")
            val pinHost = parsedUrl.host
            val expectedDigest = decodeSpkiPinBytes(rawPin)
            val normalizedBase64 = Base64.getEncoder().encodeToString(expectedDigest)

            // Standalone CertificatePinner (without BasicCertificateChainCleaner so self-signed LAN certs
            // without a public CA root still pin cleanly on SubjectPublicKeyInfo SHA-256).
            val pinner = CertificatePinner.Builder()
                .add(pinHost, "sha256/$normalizedBase64")
                .build()
            val trustManager = SpkiPinningTrustManager(
                expectedSpkiSha256 = expectedDigest,
                pinnedHost = pinHost,
                pinner = pinner,
                systemAcceptedIssuers = defaultSystemTrustManager().acceptedIssuers,
            )
            val sslContext = SSLContext.getInstance("TLS").apply {
                init(null, arrayOf(trustManager), SecureRandom())
            }
            builder
                .sslSocketFactory(sslContext.socketFactory, trustManager)
                .hostnameVerifier(PinnedEndpointHostnameVerifier(pinHost, expectedDigest))
        }

        return builder.build()
    }

    fun computeSpkiSha256Base64(certificate: X509Certificate): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(certificate.publicKey.encoded)
        return Base64.getEncoder().encodeToString(digest)
    }

    internal fun decodeSpkiPinBytes(rawPin: String): ByteArray {
        val stripped = rawPin.removePrefix("sha256/").trim()
        val decoded = try {
            Base64.getDecoder().decode(stripped)
        } catch (e: IllegalArgumentException) {
            throw SecurityPolicyException("Malformed SPKI SHA-256 base64 pin", e)
        }
        if (decoded.size != 32) {
            throw SecurityPolicyException("SPKI SHA-256 pin must decode to 32 bytes (got ${decoded.size})")
        }
        return decoded
    }

    internal fun defaultSystemTrustManager(): X509TrustManager {
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        tmf.init(null as KeyStore?)
        return tmf.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()
            ?: error("No X509TrustManager available on platform")
    }
}

internal class SpkiPinningTrustManager(
    private val expectedSpkiSha256: ByteArray,
    private val pinnedHost: String,
    private val pinner: CertificatePinner,
    private val systemAcceptedIssuers: Array<X509Certificate>,
) : X509TrustManager {
    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        throw CertificateException("Client certificate verification not supported")
    }

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        if (chain.isNullOrEmpty()) {
            throw CertificateException("Empty server certificate chain for $pinnedHost")
        }
        chain[0].checkValidity()
        val matchingCert = chain.any { cert ->
            val actual = MessageDigest.getInstance("SHA-256").digest(cert.publicKey.encoded)
            MessageDigest.isEqual(actual, expectedSpkiSha256)
        }
        if (!matchingCert) {
            val fpHex = BigInteger(1, expectedSpkiSha256).toString(16).padStart(64, '0')
            throw CertificateException("SPKI SHA-256 pin mismatch for host '$pinnedHost' (expected $fpHex)")
        }
        try {
            pinner.check(pinnedHost, chain.toList())
        } catch (e: SSLPeerUnverifiedException) {
            throw CertificateException(e.message, e)
        }
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> = systemAcceptedIssuers
}

internal class PinnedEndpointHostnameVerifier(
    private val pinnedHost: String,
    private val expectedSpkiSha256: ByteArray,
) : HostnameVerifier {
    private val normalizedPinnedHost = pinnedHost.removeSurrounding("[", "]").lowercase()

    override fun verify(hostname: String?, session: javax.net.ssl.SSLSession?): Boolean {
        val peerHost = hostname?.removeSurrounding("[", "]")?.lowercase() ?: return false
        if (peerHost != normalizedPinnedHost || session == null) {
            return false
        }
        return try {
            val certs = session.peerCertificates
            certs.filterIsInstance<X509Certificate>().any { cert ->
                val actual = MessageDigest.getInstance("SHA-256").digest(cert.publicKey.encoded)
                MessageDigest.isEqual(actual, expectedSpkiSha256)
            }
        } catch (_: SSLPeerUnverifiedException) {
            false
        }
    }
}
