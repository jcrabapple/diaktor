package com.hermes.android.security

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import com.hermes.android.protocol.HermesJson
import com.hermes.android.protocol.model.EndpointDescriptor
import com.hermes.android.protocol.network.TransportAuthConfig
import java.net.URI
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable

data class ServerTransportAuthSummary(
    val serverId: String = "",
    val hasCloudflareAccess: Boolean = false,
    val cfClientIdPreview: String = "",
    val hasClientCert: Boolean = false,
    val clientCertLabel: String = "",
)

/**
 * Keystore AES-256-GCM encrypted store for per-server transport authentication:
 * - Cloudflare Access service token (`CF-Access-Client-Id` / `CF-Access-Client-Secret`)
 * - Mutual TLS (mTLS) PKCS#12 (`.p12` / `.pfx`) client certificate + passphrase
 *
 * Maintains an in-memory origin index so [com.hermes.android.protocol.network.HermesOkHttpFactory]
 * resolves credentials synchronously for both REST calls and `/api/ws` WebSocket upgrades.
 */
class ServerTransportAuthStore(
    private val dataStore: DataStore<Preferences>,
    private val keyProvider: SecretKeyProvider = AndroidKeystoreSecretKeyProvider(KEY_ALIAS),
) {
    constructor(
        context: Context,
        scope: CoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
    ) : this(
        dataStore = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { context.applicationContext.preferencesDataStoreFile(DATASTORE_FILE_NAME) },
        ),
        keyProvider = AndroidKeystoreSecretKeyProvider(KEY_ALIAS),
    )

    @Serializable
    private data class StoredTransportPayload(
        val serverId: String,
        val cfAccessClientId: String? = null,
        val cfAccessClientSecret: String? = null,
        val clientCertPkcs12Base64: String? = null,
        val clientCertPassphrase: String? = null,
        val clientCertLabel: String? = null,
    )

    private val byServerId = ConcurrentHashMap<String, TransportAuthConfig>()
    private val labelsByServerId = ConcurrentHashMap<String, String>()
    private val originToServerId = ConcurrentHashMap<String, String>()

    fun registerServerOrigins(serverId: String, endpointUrls: List<String>) {
        for (url in endpointUrls) {
            normalizeOrigin(url)?.let { origin ->
                originToServerId[origin] = serverId
            }
        }
    }

    fun resolveForEndpoint(endpoint: EndpointDescriptor?): TransportAuthConfig? {
        val origin = endpoint?.url?.let(::normalizeOrigin) ?: return null
        val serverId = originToServerId[origin] ?: return null
        return byServerId[serverId]
    }

    fun getConfigForServer(serverId: String): TransportAuthConfig? = byServerId[serverId]

    fun summaryFor(serverId: String): ServerTransportAuthSummary {
        val cfg = byServerId[serverId]
        val cfId = cfg?.cfAccessClientId?.trim().orEmpty()
        return ServerTransportAuthSummary(
            serverId = serverId,
            hasCloudflareAccess = cfg?.hasCloudflareAccess == true,
            cfClientIdPreview = if (cfId.length > 10) "${cfId.take(6)}…${cfId.takeLast(4)}" else cfId,
            hasClientCert = cfg?.hasClientCert == true,
            clientCertLabel = labelsByServerId[serverId].orEmpty(),
        )
    }

    suspend fun hydrateAllFromDisk() {
        val prefs = dataStore.data.first()
        for ((key, value) in prefs.asMap()) {
            val keyName = key.name
            if (!keyName.startsWith(KEY_PREFIX)) continue
            val serverId = keyName.removePrefix(KEY_PREFIX)
            val encoded = value as? String ?: continue
            val decoded = runCatching { decryptPayload(serverId, encoded) }.getOrNull() ?: continue
            cachePayload(decoded)
        }
    }

    suspend fun saveCloudflareAccess(
        serverId: String,
        clientId: String?,
        clientSecret: String?,
    ) {
        val existing = loadPayload(serverId)
        val updated = StoredTransportPayload(
            serverId = serverId,
            cfAccessClientId = clientId?.trim()?.takeIf { it.isNotEmpty() },
            cfAccessClientSecret = clientSecret?.trim()?.takeIf { it.isNotEmpty() },
            clientCertPkcs12Base64 = existing?.clientCertPkcs12Base64,
            clientCertPassphrase = existing?.clientCertPassphrase,
            clientCertLabel = existing?.clientCertLabel,
        )
        persistPayload(updated)
    }

    suspend fun saveClientCertificate(
        serverId: String,
        pkcs12Bytes: ByteArray?,
        passphrase: String?,
        label: String?,
    ) {
        val existing = loadPayload(serverId)
        val updated = StoredTransportPayload(
            serverId = serverId,
            cfAccessClientId = existing?.cfAccessClientId,
            cfAccessClientSecret = existing?.cfAccessClientSecret,
            clientCertPkcs12Base64 = pkcs12Bytes?.takeIf { it.isNotEmpty() }?.let { Base64.getEncoder().encodeToString(it) },
            clientCertPassphrase = passphrase?.takeIf { pkcs12Bytes != null && pkcs12Bytes.isNotEmpty() },
            clientCertLabel = label?.trim()?.takeIf { pkcs12Bytes != null && pkcs12Bytes.isNotEmpty() },
        )
        persistPayload(updated)
    }

    suspend fun clearForServer(serverId: String) {
        byServerId.remove(serverId)
        labelsByServerId.remove(serverId)
        dataStore.edit { prefs -> prefs.remove(keyFor(serverId)) }
    }

    private suspend fun loadPayload(serverId: String): StoredTransportPayload? {
        val prefs = dataStore.data.first()
        val encoded = prefs[keyFor(serverId)] ?: return null
        return runCatching { decryptPayload(serverId, encoded) }.getOrNull()
    }

    private suspend fun persistPayload(payload: StoredTransportPayload) {
        val isEmpty = payload.cfAccessClientId.isNullOrBlank() &&
            payload.cfAccessClientSecret.isNullOrBlank() &&
            payload.clientCertPkcs12Base64.isNullOrBlank()
        if (isEmpty) {
            clearForServer(payload.serverId)
            return
        }
        cachePayload(payload)
        val encrypted = encryptPayload(payload)
        dataStore.edit { prefs -> prefs[keyFor(payload.serverId)] = encrypted }
    }

    private fun cachePayload(payload: StoredTransportPayload) {
        val certBytes = payload.clientCertPkcs12Base64?.let { runCatching { Base64.getDecoder().decode(it) }.getOrNull() }
        val cfg = TransportAuthConfig(
            cfAccessClientId = payload.cfAccessClientId,
            cfAccessClientSecret = payload.cfAccessClientSecret,
            clientCertPkcs12Bytes = certBytes,
            clientCertPassphrase = payload.clientCertPassphrase,
        )
        byServerId[payload.serverId] = cfg
        if (!payload.clientCertLabel.isNullOrBlank()) {
            labelsByServerId[payload.serverId] = payload.clientCertLabel
        } else if (cfg.hasClientCert) {
            labelsByServerId[payload.serverId] = "client.p12"
        } else {
            labelsByServerId.remove(payload.serverId)
        }
    }

    private fun encryptPayload(payload: StoredTransportPayload): String {
        val serialized = HermesJson.encodeToString(StoredTransportPayload.serializer(), payload)
        val plaintext = serialized.toByteArray(StandardCharsets.UTF_8)
        val aad = payload.serverId.toByteArray(StandardCharsets.UTF_8)
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, keyProvider.getOrCreateSecretKey())
            cipher.updateAAD(aad)
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(plaintext)
            val framed = ByteBuffer.allocate(1 + iv.size + ciphertext.size)
                .put(iv.size.toByte())
                .put(iv)
                .put(ciphertext)
                .array()
            Base64.getEncoder().encodeToString(framed)
        } finally {
            plaintext.fill(0)
        }
    }

    private fun decryptPayload(serverId: String, encoded: String): StoredTransportPayload {
        val framed = Base64.getDecoder().decode(encoded)
        val buf = ByteBuffer.wrap(framed)
        val ivLen = buf.get().toInt() and 0xFF
        val iv = ByteArray(ivLen)
        buf.get(iv)
        val ciphertext = ByteArray(buf.remaining())
        buf.get(ciphertext)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, keyProvider.getOrCreateSecretKey(), GCMParameterSpec(128, iv))
        cipher.updateAAD(serverId.toByteArray(StandardCharsets.UTF_8))
        val plaintext = cipher.doFinal(ciphertext)
        return try {
            HermesJson.decodeFromString(StoredTransportPayload.serializer(), String(plaintext, StandardCharsets.UTF_8))
        } finally {
            plaintext.fill(0)
        }
    }

    private fun keyFor(serverId: String) = stringPreferencesKey("$KEY_PREFIX$serverId")

    companion object {
        private const val DATASTORE_FILE_NAME = "hermes_transport_auth_v1.preferences_pb"
        private const val KEY_ALIAS = "hermes_transport_auth_key_v1"
        private const val KEY_PREFIX = "transport_auth_"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"

        fun normalizeOrigin(rawUrl: String): String? {
            return runCatching {
                val normalized = when {
                    rawUrl.startsWith("wss://", ignoreCase = true) -> "https://" + rawUrl.substring(6)
                    rawUrl.startsWith("ws://", ignoreCase = true) -> "http://" + rawUrl.substring(5)
                    else -> rawUrl
                }
                val uri = URI(normalized.trim())
                val scheme = uri.scheme?.lowercase() ?: return null
                val host = uri.host?.lowercase() ?: return null
                val port = if (uri.port > 0) uri.port else if (scheme == "https") 443 else 80
                "$scheme://$host:$port"
            }.getOrNull()
        }
    }
}
