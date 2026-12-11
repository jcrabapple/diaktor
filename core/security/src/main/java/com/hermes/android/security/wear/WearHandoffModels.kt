package com.hermes.android.security.wear

import com.hermes.android.protocol.HermesJson
import com.hermes.android.protocol.model.EndpointDescriptor
import com.hermes.android.protocol.security.LanSecurityPolicy
import com.hermes.android.protocol.security.SecretRedactor
import java.nio.charset.StandardCharsets
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

object WearHandoffConstants {
    const val CAPABILITY_WEAR_COMPANION = "diaktor_wear_companion"
    const val PATH_HOST_HINT = "/diaktor/wear/host_hint"
    const val PATH_PAIR_HANDOFF = "/diaktor/wear/pair_handoff"
    const val PATH_PAIR_ACK = "/diaktor/wear/pair_ack"

    const val DATA_KEY_HOST_HINT_JSON = "host_hint_json"
    const val SCHEMA_VERSION = 1
    const val MAX_HANDOFF_SKEW_MS = 120_000L
    const val OVERWRITE_STAGE_TTL_MS = 60_000L
    const val ACK_TIMEOUT_MS = 8_000L
    const val CONSUMED_HANDOFF_LRU_MAX = 32

    const val PRESET_HOST_URL = "https://hermesapi.snakepit.us"
}

/**
 * Non-secret host metadata safe for Wear OS `DataClient` (`PATH_HOST_HINT`).
 *
 * Security invariant (`WAVE8_WEAR_SPEC.md` §2.2.2 `D6`, `REDCHECK-W4`):
 * `DataClient` persists `DataItem`s in GMS SQLite storage and syncs across nodes, so this payload
 * MUST NEVER carry bearer tokens, refresh tokens, pair codes, Cloudflare Access secrets, mTLS
 * PKCS#12 material, or URL userinfo/query secrets.
 */
@Serializable
data class WearHostHintPayload(
    val schemaVersion: Int = WearHandoffConstants.SCHEMA_VERSION,
    val serverId: String,
    val serverName: String,
    val primaryUrl: String,
    val spkiSha256: String? = null,
    val allowInsecureLan: Boolean = false,
    val updatedAtEpochMs: Long,
) {
    init {
        validateNoSecrets()
    }

    fun validateNoSecrets() {
        require(serverId.isNotBlank()) { "WearHostHintPayload.serverId must not be blank" }
        require(primaryUrl.isNotBlank()) { "WearHostHintPayload.primaryUrl must not be blank" }
        assertFieldFreeOfSecrets("serverId", serverId)
        assertFieldFreeOfSecrets("serverName", serverName)
        assertFieldFreeOfSecrets("primaryUrl", primaryUrl)
        if (!spkiSha256.isNullOrBlank()) {
            assertFieldFreeOfSecrets("spkiSha256", spkiSha256)
        }
        val parsed = primaryUrl.trim().toHttpUrlOrNull()
            ?: throw IllegalArgumentException("Malformed primaryUrl in WearHostHintPayload")
        require(parsed.username.isEmpty() && parsed.password.isEmpty()) {
            "WearHostHintPayload.primaryUrl must never contain userinfo credentials"
        }
        require(parsed.query == null) {
            "WearHostHintPayload.primaryUrl must never contain query parameters"
        }
    }

    fun encodeValidatedUtf8(): ByteArray {
        validateNoSecrets()
        val json = HermesJson.encodeToString(serializer(), this)
        require(SecretRedactor.redact(json) == json && !containsForbiddenSecretMarker(json)) {
            "Refusing to encode WearHostHintPayload containing secret markers"
        }
        return json.toByteArray(StandardCharsets.UTF_8)
    }

    companion object {
        private val FORBIDDEN_MARKERS = listOf(
            "hm_dev_",
            "auth_tokens/",
            "wstick_",
            "hermes-gateway-ticket.",
            "bearer ",
            "bearer_token",
            "refresh_token",
            "pair_code",
            "cf_access",
            "pkcs12",
            "-----begin",
        )

        private fun containsForbiddenSecretMarker(value: String): Boolean {
            val lower = value.lowercase()
            return FORBIDDEN_MARKERS.any { marker -> lower.contains(marker) }
        }

        private fun assertFieldFreeOfSecrets(fieldName: String, value: String) {
            require(SecretRedactor.redact(value) == value && !containsForbiddenSecretMarker(value)) {
                "WearHostHintPayload.$fieldName rejected by secret-exclusion guard"
            }
        }

        fun decodeValidatedUtf8(
            bytes: ByteArray,
            allowLoopbackCleartext: Boolean = false,
        ): WearHostHintPayload {
            val json = String(bytes, StandardCharsets.UTF_8)
            require(SecretRedactor.redact(json) == json && !containsForbiddenSecretMarker(json)) {
                "Rejected inbound WearHostHintPayload containing secret markers"
            }
            val decoded = HermesJson.decodeFromString(serializer(), json)
            require(decoded.schemaVersion == WearHandoffConstants.SCHEMA_VERSION) {
                "Unsupported WearHostHintPayload schemaVersion=${decoded.schemaVersion}"
            }
            decoded.validateNoSecrets()
            LanSecurityPolicy.validateUrl(
                rawUrl = decoded.primaryUrl,
                allowInsecureLan = decoded.allowInsecureLan,
                allowLoopbackCleartext = allowLoopbackCleartext,
            )
            return decoded
        }
    }
}

@Serializable
enum class WearHandoffMode {
    @SerialName("credential_clone")
    CREDENTIAL_CLONE,

    @SerialName("pair_code_redeem")
    PAIR_CODE_REDEEM,
}

@Serializable
data class WearHandedOffCredential(
    val deviceId: String,
    val bearerToken: String,
    val profileScope: String = "host",
    val defaultProfile: String = "default",
    val refreshToken: String? = null,
    val accessTokenExpiresAtMs: Long? = null,
    val authProvider: String? = null,
) {
    override fun toString(): String =
        "WearHandedOffCredential(deviceId=$deviceId, bearerToken=${SecretRedactor.REDACTED}, " +
            "refreshToken=${if (refreshToken.isNullOrBlank()) "none" else SecretRedactor.REDACTED}, " +
            "profileScope=$profileScope, defaultProfile=$defaultProfile)"
}

@Serializable
data class WearHandedOffTransportAuth(
    val cfAccessClientId: String? = null,
    val cfAccessClientSecret: String? = null,
    val clientCertPkcs12Base64: String? = null,
    val clientCertPassphrase: String? = null,
    val clientCertLabel: String? = null,
) {
    val isEmpty: Boolean
        get() = cfAccessClientId.isNullOrBlank() &&
            cfAccessClientSecret.isNullOrBlank() &&
            clientCertPkcs12Base64.isNullOrBlank()

    override fun toString(): String =
        "WearHandedOffTransportAuth(hasCf=${!cfAccessClientId.isNullOrBlank()}, " +
            "hasCert=${!clientCertPkcs12Base64.isNullOrBlank()}, label=$clientCertLabel)"
}

@Serializable
data class WearPairHandoffPayload(
    val schemaVersion: Int = WearHandoffConstants.SCHEMA_VERSION,
    val handoffId: String,
    val issuedAtEpochMs: Long,
    val mode: WearHandoffMode,
    val serverId: String = "",
    val serverName: String,
    val endpoints: List<EndpointDescriptor>,
    val allowInsecureLan: Boolean = false,
    val credential: WearHandedOffCredential? = null,
    val pairCode: String? = null,
    val transportAuth: WearHandedOffTransportAuth? = null,
) {
    override fun toString(): String =
        "WearPairHandoffPayload(v=$schemaVersion, handoffId=$handoffId, mode=$mode, " +
            "serverId=$serverId, serverName=$serverName, endpoints=${endpoints.size}, " +
            "credential=${credential?.toString()}, pairCode=${if (pairCode == null) "null" else SecretRedactor.REDACTED}, " +
            "transportAuth=${transportAuth?.toString()})"
}

@Serializable
data class WearPairAckPayload(
    val schemaVersion: Int = WearHandoffConstants.SCHEMA_VERSION,
    val handoffId: String,
    val accepted: Boolean,
    val watchDeviceName: String,
    val distinctDeviceId: String? = null,
    val errorReason: String? = null,
)
