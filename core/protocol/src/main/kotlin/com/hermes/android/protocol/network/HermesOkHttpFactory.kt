package com.hermes.android.protocol.network

import com.hermes.android.protocol.model.EndpointDescriptor
import com.hermes.android.protocol.security.LanCleartextInterceptor
import com.hermes.android.protocol.security.SecurityPolicyException
import java.io.ByteArrayInputStream
import java.math.BigInteger
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.Certificate
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.KeyManager
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSession
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import okhttp3.CertificatePinner
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient

/**
 * Per-server transport authentication credentials applied to both REST calls and `/api/ws` upgrades:
 * - Optional Cloudflare Access service token (`CF-Access-Client-Id` + `CF-Access-Client-Secret`).
 * - Optional PKCS#12 (`.p12`/`.pfx`) client certificate + passphrase for mutual TLS (mTLS).
 */
data class TransportAuthConfig(
    val cfAccessClientId: String? = null,
    val cfAccessClientSecret: String? = null,
    val clientCertPkcs12Bytes: ByteArray? = null,
    val clientCertPassphrase: String? = null,
) {
    val hasCloudflareAccess: Boolean
        get() = !cfAccessClientId.isNullOrBlank() && !cfAccessClientSecret.isNullOrBlank()

    val hasClientCert: Boolean
        get() = clientCertPkcs12Bytes != null && clientCertPkcs12Bytes.isNotEmpty()
}

/**
 * Builds hardened [OkHttpClient] instances for Hermes REST & WebSocket connections (`WAVE2_ANDROID_SPEC.md` §3.1):
 * - `followRedirects(false)` and `followSslRedirects(false)` unconditionally (`REDCHECK-P3`, NB6).
 * - Post-DNS [LanCleartextInterceptor] blocking cleartext outside RFC1918 / `100.64.0.0/10`.
 * - SHA-256 SPKI certificate pinning supporting both CA-signed and self-signed TLS certificates when
 *   [EndpointDescriptor.spkiSha256] is configured, verified on a cryptographically linked chain starting
 *   strictly at `chain[0]` during the TLS handshake AND via OkHttp's [CertificatePinner] + [HostnameVerifier].
 */
object HermesOkHttpFactory {

    private val sharedBaseClient: OkHttpClient by lazy { OkHttpClient() }

    @Volatile
    private var transportAuthProvider: ((EndpointDescriptor?) -> TransportAuthConfig?)? = null

    fun setTransportAuthProvider(provider: ((EndpointDescriptor?) -> TransportAuthConfig?)?) {
        transportAuthProvider = provider
    }

    /**
     * Computes a stable non-secret fingerprint of the currently resolved [TransportAuthConfig]
     * for [endpoint] so connection pools automatically bust when mTLS certs or Cloudflare Access
     * headers are added, rotated, or cleared.
     */
    fun transportAuthFingerprint(endpoint: EndpointDescriptor?): String? {
        val resolved = runCatching { transportAuthProvider?.invoke(endpoint) }.getOrNull() ?: return null
        if (!resolved.hasCloudflareAccess && !resolved.hasClientCert) return null
        val md = MessageDigest.getInstance("SHA-256")
        resolved.cfAccessClientId?.let { md.update(it.toByteArray(Charsets.UTF_8)) }
        md.update(0)
        resolved.cfAccessClientSecret?.let { md.update(it.toByteArray(Charsets.UTF_8)) }
        md.update(0)
        resolved.clientCertPkcs12Bytes?.let { md.update(it) }
        md.update(0)
        resolved.clientCertPassphrase?.let { md.update(it.toByteArray(Charsets.UTF_8)) }
        return Base64.getEncoder().encodeToString(md.digest())
    }

    internal val defaultHostnameVerifier: HostnameVerifier
        get() = sharedBaseClient.hostnameVerifier

    fun create(
        endpoint: EndpointDescriptor? = null,
        allowInsecureLan: Boolean = false,
        allowLoopbackCleartext: Boolean = false,
        connectTimeoutMs: Long = 15_000L,
        readTimeoutMs: Long = 120_000L,
        writeTimeoutMs: Long = 30_000L,
        transportAuth: TransportAuthConfig? = null,
    ): OkHttpClient = createWithTrustManager(
        endpoint = endpoint,
        allowInsecureLan = allowInsecureLan,
        allowLoopbackCleartext = allowLoopbackCleartext,
        connectTimeoutMs = connectTimeoutMs,
        readTimeoutMs = readTimeoutMs,
        writeTimeoutMs = writeTimeoutMs,
        systemTrustManager = null,
        transportAuth = transportAuth,
    )

    internal fun createWithTrustManager(
        endpoint: EndpointDescriptor? = null,
        allowInsecureLan: Boolean = false,
        allowLoopbackCleartext: Boolean = false,
        connectTimeoutMs: Long = 15_000L,
        readTimeoutMs: Long = 120_000L,
        writeTimeoutMs: Long = 30_000L,
        systemTrustManager: X509TrustManager? = null,
        transportAuth: TransportAuthConfig? = null,
    ): OkHttpClient {
        val resolvedAuth = transportAuth ?: runCatching { transportAuthProvider?.invoke(endpoint) }.getOrNull()
        val builder = sharedBaseClient.newBuilder()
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

        if (resolvedAuth != null && resolvedAuth.hasCloudflareAccess) {
            val cfId = resolvedAuth.cfAccessClientId!!.trim()
            val cfSecret = resolvedAuth.cfAccessClientSecret!!.trim()
            builder.addInterceptor { chain ->
                val req = chain.request().newBuilder()
                    .header("CF-Access-Client-Id", cfId)
                    .header("CF-Access-Client-Secret", cfSecret)
                    .build()
                chain.proceed(req)
            }
        }

        val keyManagers: Array<KeyManager>? = if (resolvedAuth != null && resolvedAuth.hasClientCert) {
            buildPkcs12KeyManagers(
                pkcs12Bytes = resolvedAuth.clientCertPkcs12Bytes!!,
                passphrase = resolvedAuth.clientCertPassphrase.orEmpty(),
            )
        } else {
            null
        }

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

            val resolvedSystemTrustManager = systemTrustManager ?: defaultSystemTrustManager()
            val pinner = CertificatePinner.Builder()
                .add(pinHost, "sha256/$normalizedBase64")
                .build()
            val trustManager = SpkiPinningTrustManager(
                expectedSpkiSha256 = expectedDigest,
                pinnedHost = pinHost,
                pinner = pinner,
                systemTrustManager = resolvedSystemTrustManager,
            )
            val sslContext = SSLContext.getInstance("TLS").apply {
                init(keyManagers, arrayOf(trustManager), SecureRandom())
            }
            builder
                .sslSocketFactory(sslContext.socketFactory, trustManager)
                .hostnameVerifier(
                    PinnedEndpointHostnameVerifier(
                        pinnedHost = pinHost,
                        expectedSpkiSha256 = expectedDigest,
                        systemAcceptedIssuers = resolvedSystemTrustManager.acceptedIssuers,
                        defaultHostnameVerifier = defaultHostnameVerifier,
                    )
                )
        } else if (keyManagers != null) {
            val trustManager = systemTrustManager ?: defaultSystemTrustManager()
            val sslContext = SSLContext.getInstance("TLS").apply {
                init(keyManagers, arrayOf(trustManager), SecureRandom())
            }
            builder.sslSocketFactory(sslContext.socketFactory, trustManager)
        }

        return builder.build()
    }

    fun buildPkcs12KeyManagers(pkcs12Bytes: ByteArray, passphrase: String): Array<KeyManager> {
        val passwordChars = passphrase.toCharArray()
        return try {
            val ks = KeyStore.getInstance("PKCS12")
            ByteArrayInputStream(pkcs12Bytes).use { input ->
                ks.load(input, passwordChars)
            }
            val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
            kmf.init(ks, passwordChars)
            kmf.keyManagers
        } catch (e: Exception) {
            throw SecurityPolicyException("Failed to load PKCS#12 client certificate: ${e.message}", e)
        } finally {
            passwordChars.fill('\u0000')
        }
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

internal data class ValidatedPinnedChain(
    val chain: List<X509Certificate>,
    val matchedIndex: Int,
    val anchoredInSystemTrust: Boolean,
)

internal object SpkiChainValidator {
    private const val MAX_CHAIN_SIGNERS = 9
    private const val KEY_USAGE_KEY_CERT_SIGN = 5

    fun spkiMatches(certificate: X509Certificate, expectedSpkiSha256: ByteArray): Boolean {
        val actual = MessageDigest.getInstance("SHA-256").digest(certificate.publicKey.encoded)
        return MessageDigest.isEqual(actual, expectedSpkiSha256)
    }

    /**
     * Validates that [expectedSpkiSha256] matches either `rawChain[0]` (the leaf key proven by the TLS
     * handshake) or a cryptographically linked CA ancestor `0..k` where every link `i -> i + 1` verifies:
     * - `cert.checkValidity()` on `rawChain[0]` and every ancestor up to `k`,
     * - `ancestor.basicConstraints >= intermediateCountBelow` (must be a CA; non-CA leaf certs have `-1`),
     * - `KeyUsage[keyCertSign]` when the `KeyUsage` extension is present,
     * - `child.issuerX500Principal == ancestor.subjectX500Principal`, and
     * - `child.verify(ancestor.publicKey)`.
     *
     * Unlinked certificates appended to the peer chain are never trusted or matched.
     */
    fun validatePinnedChain(
        rawChain: Array<out Certificate>?,
        expectedSpkiSha256: ByteArray,
        pinnedHost: String,
        systemAcceptedIssuers: Array<X509Certificate> = emptyArray(),
    ): ValidatedPinnedChain {
        if (rawChain.isNullOrEmpty()) {
            throw CertificateException("Empty server certificate chain for '$pinnedHost'")
        }
        val leaf = rawChain[0] as? X509Certificate
            ?: throw CertificateException("Peer leaf certificate at index 0 is not an X509Certificate for '$pinnedHost'")
        leaf.checkValidity()

        val remainingPeerCerts = ArrayDeque<X509Certificate>()
        for (idx in 1 until rawChain.size) {
            val cert = rawChain[idx] as? X509Certificate
                ?: throw CertificateException("Non-X509 certificate at chain index $idx for '$pinnedHost'")
            remainingPeerCerts.addLast(cert)
        }

        val validated = mutableListOf(leaf)
        if (spkiMatches(leaf, expectedSpkiSha256)) {
            return ValidatedPinnedChain(
                chain = validated,
                matchedIndex = 0,
                anchoredInSystemTrust = chainsToAnyAnchor(validated, remainingPeerCerts, systemAcceptedIssuers),
            )
        }

        var lastLinkFailure: Exception? = null
        for (depth in 0 until MAX_CHAIN_SIGNERS) {
            val current = validated.last()

            val peerIssuer = findVerifiedCaIssuer(current, remainingPeerCerts, depth) { failure ->
                if (lastLinkFailure == null) lastLinkFailure = failure
            }
            if (peerIssuer != null) {
                remainingPeerCerts.remove(peerIssuer)
                validated.add(peerIssuer)
                if (spkiMatches(peerIssuer, expectedSpkiSha256)) {
                    return ValidatedPinnedChain(
                        chain = validated,
                        matchedIndex = validated.lastIndex,
                        anchoredInSystemTrust = chainsToAnyAnchor(validated, remainingPeerCerts, systemAcceptedIssuers),
                    )
                }
                continue
            }

            val systemIssuer = findVerifiedCaIssuer(current, systemAcceptedIssuers.asIterable(), depth) { failure ->
                if (lastLinkFailure == null) lastLinkFailure = failure
            }
            if (systemIssuer != null) {
                validated.add(systemIssuer)
                if (spkiMatches(systemIssuer, expectedSpkiSha256)) {
                    return ValidatedPinnedChain(
                        chain = validated,
                        matchedIndex = validated.lastIndex,
                        anchoredInSystemTrust = true,
                    )
                }
                if (systemIssuer.issuerX500Principal == systemIssuer.subjectX500Principal) {
                    break
                }
                continue
            }

            break
        }

        val fpHex = BigInteger(1, expectedSpkiSha256).toString(16).padStart(64, '0')
        throw CertificateException(
            "SPKI SHA-256 pin mismatch or broken chain linkage for host '$pinnedHost' (expected $fpHex)",
            lastLinkFailure,
        )
    }

    fun chainsToAnyAnchor(
        validatedPrefix: List<X509Certificate>,
        remainingPeerCerts: Collection<X509Certificate>,
        anchors: Array<X509Certificate>,
    ): Boolean {
        if (anchors.isEmpty() || validatedPrefix.isEmpty()) return false
        var current = validatedPrefix.last()
        val pool = ArrayDeque(remainingPeerCerts)
        var depth = (validatedPrefix.size - 1).coerceAtLeast(0)
        for (step in 0..MAX_CHAIN_SIGNERS) {
            for (anchor in anchors) {
                if (current == anchor) return true
                if (current.issuerX500Principal == anchor.subjectX500Principal &&
                    isValidCaSignerFor(current, anchor, depth)
                ) {
                    return true
                }
            }
            val next = pool.firstOrNull { candidate ->
                candidate != current &&
                    current.issuerX500Principal == candidate.subjectX500Principal &&
                    isValidCaSignerFor(current, candidate, depth)
            } ?: return false
            pool.remove(next)
            current = next
            depth += 1
        }
        return false
    }

    private fun isValidCaSignerFor(
        child: X509Certificate,
        issuer: X509Certificate,
        intermediateCountBelow: Int,
    ): Boolean = try {
        issuer.checkValidity()
        val keyUsage = issuer.keyUsage
        val allowsCertSign = keyUsage == null ||
            (keyUsage.size > KEY_USAGE_KEY_CERT_SIGN && keyUsage[KEY_USAGE_KEY_CERT_SIGN])
        if (issuer.basicConstraints < intermediateCountBelow || !allowsCertSign) {
            false
        } else {
            child.verify(issuer.publicKey)
            true
        }
    } catch (_: GeneralSecurityException) {
        false
    }

    private fun findVerifiedCaIssuer(
        child: X509Certificate,
        candidates: Iterable<X509Certificate>,
        intermediateCountBelow: Int,
        onCandidateRejected: (Exception) -> Unit,
    ): X509Certificate? {
        for (candidate in candidates) {
            if (candidate == child || child.issuerX500Principal != candidate.subjectX500Principal) {
                continue
            }
            try {
                candidate.checkValidity()
                val bc = candidate.basicConstraints
                if (bc < intermediateCountBelow) {
                    throw CertificateException(
                        "Certificate '${candidate.subjectX500Principal}' is not a valid CA for depth $intermediateCountBelow (basicConstraints=$bc)"
                    )
                }
                val keyUsage = candidate.keyUsage
                if (keyUsage != null &&
                    (keyUsage.size <= KEY_USAGE_KEY_CERT_SIGN || !keyUsage[KEY_USAGE_KEY_CERT_SIGN])
                ) {
                    throw CertificateException(
                        "Certificate '${candidate.subjectX500Principal}' KeyUsage forbids keyCertSign"
                    )
                }
                child.verify(candidate.publicKey)
                return candidate
            } catch (e: GeneralSecurityException) {
                onCandidateRejected(e)
            }
        }
        return null
    }
}

internal class SpkiPinningTrustManager(
    private val expectedSpkiSha256: ByteArray,
    private val pinnedHost: String,
    private val pinner: CertificatePinner,
    private val systemTrustManager: X509TrustManager,
) : X509TrustManager {
    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        throw CertificateException("Client certificate verification not supported")
    }

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        if (chain.isNullOrEmpty()) {
            throw CertificateException("Empty server certificate chain for '$pinnedHost'")
        }
        val effectiveAuthType = authType?.takeIf { it.isNotBlank() } ?: "RSA"
        var systemTrustFailure: CertificateException? = null
        val systemTrusted = try {
            systemTrustManager.checkServerTrusted(chain, effectiveAuthType)
            true
        } catch (e: CertificateException) {
            systemTrustFailure = e
            false
        }

        val acceptedIssuers = systemTrustManager.acceptedIssuers
        val validated = SpkiChainValidator.validatePinnedChain(
            rawChain = chain,
            expectedSpkiSha256 = expectedSpkiSha256,
            pinnedHost = pinnedHost,
            systemAcceptedIssuers = if (systemTrusted) acceptedIssuers else emptyArray(),
        )

        if (validated.matchedIndex > 0 && !systemTrusted &&
            SpkiChainValidator.chainsToAnyAnchor(
                validatedPrefix = validated.chain,
                remainingPeerCerts = chain.drop(1),
                anchors = acceptedIssuers,
            )
        ) {
            throw systemTrustFailure
                ?: CertificateException("System PKIX validation failed for CA-anchored chain on '$pinnedHost'")
        }

        try {
            pinner.check(pinnedHost, validated.chain)
        } catch (e: SSLPeerUnverifiedException) {
            throw CertificateException(e.message, e)
        }
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> = systemTrustManager.acceptedIssuers
}

internal class PinnedEndpointHostnameVerifier(
    private val pinnedHost: String,
    private val expectedSpkiSha256: ByteArray,
    private val systemAcceptedIssuers: Array<X509Certificate> = emptyArray(),
    private val defaultHostnameVerifier: HostnameVerifier = HermesOkHttpFactory.defaultHostnameVerifier,
) : HostnameVerifier {
    private val normalizedPinnedHost = pinnedHost.removeSurrounding("[", "]").lowercase()

    override fun verify(hostname: String?, session: SSLSession?): Boolean {
        val peerHost = hostname?.removeSurrounding("[", "]")?.lowercase() ?: return false
        if (peerHost != normalizedPinnedHost || session == null) {
            return false
        }
        return try {
            val certs = session.peerCertificates
            val validated = SpkiChainValidator.validatePinnedChain(
                rawChain = certs,
                expectedSpkiSha256 = expectedSpkiSha256,
                pinnedHost = pinnedHost,
                systemAcceptedIssuers = systemAcceptedIssuers,
            )
            if (validated.matchedIndex > 0 && validated.anchoredInSystemTrust) {
                defaultHostnameVerifier.verify(hostname, session)
            } else {
                true
            }
        } catch (_: SSLPeerUnverifiedException) {
            false
        } catch (_: CertificateException) {
            false
        }
    }
}
