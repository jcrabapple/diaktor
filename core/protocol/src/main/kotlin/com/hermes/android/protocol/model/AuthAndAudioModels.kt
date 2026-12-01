package com.hermes.android.protocol.model

import com.hermes.android.protocol.security.SecretRedactor
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

@Serializable
data class MobilePairRequest(
    @SerialName("pair_code") val pairCode: String,
    @SerialName("device_name") val deviceName: String,
    val platform: String = "android",
    @SerialName("app_version") val appVersion: String,
) {
    override fun toString(): String =
        "MobilePairRequest(pairCode=${SecretRedactor.REDACTED}, deviceName=$deviceName, platform=$platform, appVersion=$appVersion)"
}

@Serializable
data class MobilePasswordPairRequest(
    val username: String,
    val password: String,
    @SerialName("device_name") val deviceName: String,
    val platform: String = "android",
    @SerialName("app_version") val appVersion: String,
    val provider: String = "",
) {
    override fun toString(): String =
        "MobilePasswordPairRequest(username=$username, password=${SecretRedactor.REDACTED}, deviceName=$deviceName, platform=$platform)"
}

@Serializable
data class AuthProviderSummary(
    val name: String,
    @SerialName("display_name") val displayName: String = "",
    @SerialName("supports_password") val supportsPassword: Boolean = false,
)

@Serializable
data class AuthProvidersResponse(
    val providers: List<AuthProviderSummary> = emptyList(),
)

@Serializable
data class DashboardPasswordLoginRequest(
    val provider: String,
    val username: String,
    val password: String,
    val next: String = "",
) {
    override fun toString(): String =
        "DashboardPasswordLoginRequest(provider=$provider, username=$username, password=${SecretRedactor.REDACTED})"
}

@Serializable
data class DashboardPasswordLoginResponse(
    val ok: Boolean = false,
    val next: String = "",
)

@Serializable
data class NativeTokenExchangeRequest(
    val code: String,
    @SerialName("code_verifier") val codeVerifier: String,
) {
    override fun toString(): String =
        "NativeTokenExchangeRequest(code=${SecretRedactor.REDACTED}, codeVerifier=${SecretRedactor.REDACTED})"
}

@Serializable
data class NativeTokenExchangeResponse(
    @SerialName("access_token") val accessToken: String = "",
    @SerialName("refresh_token") val refreshToken: String = "",
    @SerialName("token_type") val tokenType: String = "Bearer",
    @SerialName("expires_in") val expiresIn: Int = 0,
    @SerialName("expires_at") val expiresAt: Double? = null,
    val provider: String = "",
    @SerialName("user_id") val userId: String = "",
) {
    override fun toString(): String =
        "NativeTokenExchangeResponse(accessToken=${SecretRedactor.REDACTED}, refreshToken=${SecretRedactor.REDACTED}, expiresIn=$expiresIn, expiresAt=$expiresAt, provider=$provider)"
}

@Serializable
data class NativeTokenRefreshRequest(
    @SerialName("refresh_token") val refreshToken: String,
    val provider: String = "",
) {
    override fun toString(): String =
        "NativeTokenRefreshRequest(refreshToken=${SecretRedactor.REDACTED}, provider=$provider)"
}

/**
 * Forward-compatible endpoint classification (`"tailscale" | "lan" | "public"` or future kinds).
 */
@Serializable(with = EndpointKindSerializer::class)
data class EndpointKind(val raw: String) {
    companion object {
        val TAILSCALE = EndpointKind("tailscale")
        val LAN = EndpointKind("lan")
        val PUBLIC = EndpointKind("public")
    }
}

object EndpointKindSerializer : KSerializer<EndpointKind> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("EndpointKind", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): EndpointKind = EndpointKind(decoder.decodeString())
    override fun serialize(encoder: Encoder, value: EndpointKind) = encoder.encodeString(value.raw)
}

@Serializable
data class EndpointDescriptor(
    val url: String,
    val kind: EndpointKind,
    @SerialName("spki_sha256") val spkiSha256: String? = null,
)

@Serializable
data class MobilePairResponse(
    @SerialName("server_id") val serverId: String,
    @SerialName("server_name") val serverName: String,
    @SerialName("device_id") val deviceId: String,
    @SerialName("bearer_token") val bearerToken: String,
    @SerialName("default_profile") val defaultProfile: String,
    @SerialName("profile_scope") val profileScope: String,
    val endpoints: List<EndpointDescriptor>,
    @SerialName("refresh_token") val refreshToken: String? = null,
    @SerialName("access_token_expires_at_ms") val accessTokenExpiresAtMs: Long? = null,
    @SerialName("auth_provider") val authProvider: String? = null,
) {
    override fun toString(): String =
        "MobilePairResponse(serverId=$serverId, serverName=$serverName, deviceId=$deviceId, " +
            "bearerToken=${SecretRedactor.REDACTED}, " +
            "refreshToken=${if (refreshToken.isNullOrBlank()) "none" else SecretRedactor.REDACTED}, " +
            "accessTokenExpiresAtMs=$accessTokenExpiresAtMs, authProvider=$authProvider, " +
            "defaultProfile=$defaultProfile, profileScope=$profileScope, endpoints=$endpoints)"
}

@Serializable
data class WsTicketResponse(
    val ticket: String,
    @SerialName("ttl_seconds") val ttlSeconds: Int,
) {
    override fun toString(): String =
        "WsTicketResponse(ticket=${SecretRedactor.REDACTED}, ttlSeconds=$ttlSeconds)"
}

object WsSubprotocol {
    const val PROTOCOL_V1 = "hermes-gateway-v1"
    const val TICKET_PREFIX = "hermes-gateway-ticket."

    private val SAFE_TICKET_RE = Regex("""^[A-Za-z0-9._~-]+$""")

    fun formatHeader(ticket: String): String {
        val cleaned = ticket.trim()
        require(cleaned.isNotEmpty() && SAFE_TICKET_RE.matches(cleaned)) {
            "Invalid WebSocket ticket format"
        }
        return "$PROTOCOL_V1, $TICKET_PREFIX$cleaned"
    }

    fun formatProtocols(ticket: String): List<String> {
        val cleaned = ticket.trim()
        require(cleaned.isNotEmpty() && SAFE_TICKET_RE.matches(cleaned)) {
            "Invalid WebSocket ticket format"
        }
        return listOf(PROTOCOL_V1, "$TICKET_PREFIX$cleaned")
    }
}

@Serializable
enum class PushTransport {
    @SerialName("unifiedpush") UNIFIED_PUSH,
    @SerialName("fcm") FCM,
}

@Serializable
data class MobilePushRegisterRequest(
    val transport: PushTransport,
    val endpoint: String,
    val p256dh: String,
    val auth: String,
) {
    override fun toString(): String =
        "MobilePushRegisterRequest(transport=$transport, endpoint=$endpoint, p256dh=$p256dh, auth=${SecretRedactor.REDACTED})"
}

@Serializable
data class MobilePushRegisterResponse(
    val ok: Boolean,
    @SerialName("device_id") val deviceId: String,
    val transport: PushTransport,
)

@Serializable
data class MobileDeviceRevokeResponse(
    val ok: Boolean,
    @SerialName("device_id") val deviceId: String,
    val revoked: Boolean,
)

@Serializable
data class GeminiLiveTokenRequest(
    @SerialName("resumption_handle") val resumptionHandle: String? = null,
    val voice: String? = null,
)

@Serializable
data class GeminiLiveTokenResponse(
    val ok: Boolean,
    val token: String,
    @SerialName("ws_url") val wsUrl: String,
    val model: String,
    val voice: String,
    @SerialName("expires_at") val expiresAt: String,
    @SerialName("new_session_expires_at") val newSessionExpiresAt: String,
) {
    override fun toString(): String =
        "GeminiLiveTokenResponse(ok=$ok, token=${SecretRedactor.REDACTED}, wsUrl=$wsUrl, " +
            "model=$model, voice=$voice, expiresAt=$expiresAt, newSessionExpiresAt=$newSessionExpiresAt)"
}

@Serializable
data class AudioTranscribeRequest(
    @SerialName("data_url") val dataUrl: String,
    @SerialName("mime_type") val mimeType: String = "audio/wav",
) {
    override fun toString(): String = "AudioTranscribeRequest(mimeType=$mimeType, bytes=${dataUrl.length})"
}

@Serializable
data class AudioTranscribeResponse(
    val ok: Boolean = false,
    val transcript: String = "",
    val provider: String? = null,
)

@Serializable
data class AudioSpeakRequest(
    val text: String,
)

@Serializable
data class AudioSpeakResponse(
    val ok: Boolean = false,
    @SerialName("data_url") val dataUrl: String = "",
    @SerialName("mime_type") val mimeType: String = "audio/mpeg",
    val provider: String? = null,
) {
    override fun toString(): String =
        "AudioSpeakResponse(ok=$ok, mimeType=$mimeType, provider=$provider, dataUrlLen=${dataUrl.length})"
}
