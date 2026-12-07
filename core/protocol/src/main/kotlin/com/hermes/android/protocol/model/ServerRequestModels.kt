package com.hermes.android.protocol.model

import com.hermes.android.protocol.HermesJson
import com.hermes.android.protocol.security.SecretRedactor
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

@Serializable
enum class ApprovalKind {
    @SerialName("command") COMMAND,
    @SerialName("access") ACCESS,
    @SerialName("network") NETWORK,
}

@Serializable
enum class ApprovalAccessLevel {
    @SerialName("read") READ,
    @SerialName("read_write") READ_WRITE,
}

@Serializable
data class ClarifyQuestion(
    val qid: String,
    val question: String,
    val choices: List<String>? = null,
    @SerialName("multi_select") val multiSelect: Boolean = false,
)

/**
 * Inbound server->client interactive prompts (`approval`, `clarify`, `sudo`, `secret`, `vault.*`).
 */
sealed interface ServerRequestPayload {
    val sessionId: String?

    @Serializable(with = ApprovalRequestPayloadSerializer::class)
    data class Approval(
        @SerialName("session_id") override val sessionId: String,
        @SerialName("request_id") val requestId: String,
        val kind: ApprovalKind? = null,
        val command: String = "",
        val description: String = "",
        val choices: List<String> = emptyList(),
        @SerialName("allow_session") val allowSession: Boolean? = null,
        @SerialName("allow_permanent") val allowPermanent: Boolean? = null,
        @SerialName("smart_denied") val smartDenied: Boolean? = null,
        @SerialName("tool_name") val toolName: String? = null,
        @SerialName("gateway_session_id") val gatewaySessionId: String? = null,
        val path: String? = null,
        val access: ApprovalAccessLevel? = null,
        val host: String? = null,
        val label: String? = null,
        val risk: String? = null,
        val extra: JsonObject = JsonObject(emptyMap()),
    ) : ServerRequestPayload

    @Serializable
    data class Clarify(
        @SerialName("session_id") override val sessionId: String,
        val questions: List<ClarifyQuestion>,
        val answers: Map<String, String?>? = null,
        val owner: String? = null,
    ) : ServerRequestPayload

    @Serializable
    data class Sudo(
        @SerialName("session_id") override val sessionId: String,
        val command: String = "",
    ) : ServerRequestPayload

    @Serializable
    data class Secret(
        @SerialName("session_id") override val sessionId: String,
        @SerialName("env_var") val envVar: String,
        val prompt: String,
        val metadata: JsonObject? = null,
    ) : ServerRequestPayload

    @Serializable
    data class VaultUnlockPrompt(
        @SerialName("session_id") override val sessionId: String,
        val backend: String,
        @SerialName("display_name") val displayName: String,
    ) : ServerRequestPayload

    @Serializable
    data class VaultCode(
        @SerialName("session_id") override val sessionId: String,
        val site: String? = null,
        val hint: String? = null,
    ) : ServerRequestPayload

    @Serializable
    data class VaultSaveLogin(
        @SerialName("session_id") override val sessionId: String,
        val origin: String,
        val site: String,
    ) : ServerRequestPayload

    data class Unknown(
        val method: String,
        override val sessionId: String?,
        val rawParams: JsonObject,
    ) : ServerRequestPayload

    val isLaneBSecret: Boolean
        get() = when (this) {
            is Sudo, is Secret, is VaultUnlockPrompt, is VaultCode, is VaultSaveLogin -> true
            is Approval, is Clarify, is Unknown -> false
        }
}

@Serializable
private data class ApprovalWireSurrogate(
    @SerialName("session_id") val sessionId: String,
    @SerialName("request_id") val requestId: String,
    val kind: ApprovalKind? = null,
    val command: String? = null,
    val description: String? = null,
    val choices: List<String>? = null,
    @SerialName("allow_session") val allowSession: Boolean? = null,
    @SerialName("allow_permanent") val allowPermanent: Boolean? = null,
    @SerialName("smart_denied") val smartDenied: Boolean? = null,
    @SerialName("tool_name") val toolName: String? = null,
    @SerialName("gateway_session_id") val gatewaySessionId: String? = null,
    val path: String? = null,
    val access: ApprovalAccessLevel? = null,
    val host: String? = null,
    val label: String? = null,
    val risk: String? = null,
)

object ApprovalRequestPayloadSerializer : KSerializer<ServerRequestPayload.Approval> {
    private val knownKeys = setOf(
        "session_id", "request_id", "kind", "command", "description", "choices",
        "allow_session", "allow_permanent", "smart_denied", "tool_name",
        "gateway_session_id", "path", "access", "host", "label", "risk",
    )

    override val descriptor: SerialDescriptor = ApprovalWireSurrogate.serializer().descriptor

    override fun deserialize(decoder: Decoder): ServerRequestPayload.Approval {
        val jsonDecoder = decoder as? JsonDecoder
            ?: throw SerializationException("Approval requires JsonDecoder")
        val obj = jsonDecoder.decodeJsonElement() as? JsonObject
            ?: throw SerializationException("Expected JSON object for Approval")
        val base = jsonDecoder.json.decodeFromJsonElement(ApprovalWireSurrogate.serializer(), obj)
        val extraEntries = obj.filterKeys { it !in knownKeys }
        return ServerRequestPayload.Approval(
            sessionId = base.sessionId,
            requestId = base.requestId,
            kind = base.kind,
            command = base.command.orEmpty(),
            description = base.description.orEmpty(),
            choices = base.choices.orEmpty(),
            allowSession = base.allowSession,
            allowPermanent = base.allowPermanent,
            smartDenied = base.smartDenied,
            toolName = base.toolName,
            gatewaySessionId = base.gatewaySessionId,
            path = base.path,
            access = base.access,
            host = base.host,
            label = base.label,
            risk = base.risk,
            extra = JsonObject(extraEntries),
        )
    }

    override fun serialize(encoder: Encoder, value: ServerRequestPayload.Approval) {
        val jsonEncoder = encoder as? JsonEncoder
            ?: throw SerializationException("Approval requires JsonEncoder")
        val surrogate = ApprovalWireSurrogate(
            sessionId = value.sessionId,
            requestId = value.requestId,
            kind = value.kind,
            command = value.command.takeIf { it.isNotEmpty() },
            description = value.description.takeIf { it.isNotEmpty() },
            choices = value.choices.takeIf { it.isNotEmpty() },
            allowSession = value.allowSession,
            allowPermanent = value.allowPermanent,
            smartDenied = value.smartDenied,
            toolName = value.toolName,
            gatewaySessionId = value.gatewaySessionId,
            path = value.path,
            access = value.access,
            host = value.host,
            label = value.label,
            risk = value.risk,
        )
        val baseObj = jsonEncoder.json.encodeToJsonElement(
            ApprovalWireSurrogate.serializer(),
            surrogate,
        ) as JsonObject
        val merged = LinkedHashMap<String, JsonElement>(baseObj.size + value.extra.size)
        merged.putAll(baseObj)
        for ((k, v) in value.extra) {
            if (k !in knownKeys) {
                merged[k] = v
            }
        }
        jsonEncoder.encodeJsonElement(JsonObject(merged))
    }
}

object ServerRequestDecoder {
    fun decode(method: String, params: JsonObject): ServerRequestPayload {
        val fallbackSessionId = (params["session_id"] as? JsonPrimitive)?.contentOrNull
        return try {
            when (method) {
                "approval" -> HermesJson.decodeFromJsonElement(ServerRequestPayload.Approval.serializer(), params)
                "clarify" -> HermesJson.decodeFromJsonElement(ServerRequestPayload.Clarify.serializer(), params)
                "sudo" -> HermesJson.decodeFromJsonElement(ServerRequestPayload.Sudo.serializer(), params)
                "secret" -> HermesJson.decodeFromJsonElement(ServerRequestPayload.Secret.serializer(), params)
                "vault.unlock_prompt" -> HermesJson.decodeFromJsonElement(ServerRequestPayload.VaultUnlockPrompt.serializer(), params)
                "vault.code" -> HermesJson.decodeFromJsonElement(ServerRequestPayload.VaultCode.serializer(), params)
                "vault.save_login" -> HermesJson.decodeFromJsonElement(ServerRequestPayload.VaultSaveLogin.serializer(), params)
                else -> ServerRequestPayload.Unknown(method = method, sessionId = fallbackSessionId, rawParams = params)
            }
        } catch (_: Exception) {
            ServerRequestPayload.Unknown(method = method, sessionId = fallbackSessionId, rawParams = params)
        }
    }

    fun encodeToJsonObject(payload: ServerRequestPayload): JsonObject = when (payload) {
        is ServerRequestPayload.Approval ->
            HermesJson.encodeToJsonElement(ServerRequestPayload.Approval.serializer(), payload) as JsonObject
        is ServerRequestPayload.Clarify ->
            HermesJson.encodeToJsonElement(ServerRequestPayload.Clarify.serializer(), payload) as JsonObject
        is ServerRequestPayload.Sudo ->
            HermesJson.encodeToJsonElement(ServerRequestPayload.Sudo.serializer(), payload) as JsonObject
        is ServerRequestPayload.Secret ->
            HermesJson.encodeToJsonElement(ServerRequestPayload.Secret.serializer(), payload) as JsonObject
        is ServerRequestPayload.VaultUnlockPrompt ->
            HermesJson.encodeToJsonElement(ServerRequestPayload.VaultUnlockPrompt.serializer(), payload) as JsonObject
        is ServerRequestPayload.VaultCode ->
            HermesJson.encodeToJsonElement(ServerRequestPayload.VaultCode.serializer(), payload) as JsonObject
        is ServerRequestPayload.VaultSaveLogin ->
            HermesJson.encodeToJsonElement(ServerRequestPayload.VaultSaveLogin.serializer(), payload) as JsonObject
        is ServerRequestPayload.Unknown -> payload.rawParams
    }
}

@Serializable
data class ApprovalClientResponse(
    val choice: String,
    val all: Boolean? = null,
    val reason: String? = null,
)

@Serializable
data class ClarifyClientResponse(
    val answers: Map<String, String?>? = null,
    val outcome: String? = null,
)

@Serializable
data class ValueResult(
    val value: String,
) {
    override fun toString(): String = "ValueResult(value=${SecretRedactor.REDACTED})"

    companion object {
        /**
         * Builds a [ValueResult] from a mutable [CharArray] and zeroes the buffer in-place.
         */
        fun consumeCharsAndZero(chars: CharArray): ValueResult {
            return try {
                ValueResult(String(chars))
            } finally {
                chars.fill('\u0000')
            }
        }
    }
}

@Serializable
data class CanonicalPendingPrompt(
    val kind: String,
    @SerialName("prompt_id") val promptId: String,
    @SerialName("execution_generation") val executionGeneration: Int,
    val choices: List<String> = emptyList(),
    val command: String? = null,
    val description: String? = null,
    val edit: JsonElement? = null,
    val question: String? = null,
    @SerialName("multi_select") val multiSelect: Boolean? = null,
    @SerialName("timeout_s") val timeoutSeconds: Int? = null,
    val questions: List<ClarifyQuestion>? = null,
    val answers: Map<String, String?>? = null,
)

@Serializable
data class ApprovalRespondParams(
    @SerialName("session_id") val sessionId: String,
    @SerialName("execution_generation") val executionGeneration: Int,
    @SerialName("prompt_id") val promptId: String,
    val choice: String,
    val profile: String? = null,
)

@Serializable
data class ClarifyLockParams(
    @SerialName("request_id") val requestId: String,
    @SerialName("question_id") val questionId: String,
    val answer: JsonElement,
    val profile: String? = null,
)

@Serializable
data class ClarifyLockResult(
    val status: String,
    val remaining: Int = 0,
)

@Serializable
data class ClarifyRespondParams(
    @SerialName("session_id") val sessionId: String,
    @SerialName("execution_generation") val executionGeneration: Int,
    @SerialName("prompt_id") val promptId: String,
    val answer: JsonElement,
    val profile: String? = null,
)

@Serializable
data class PromptSettledPayload(
    @SerialName("prompt_id") val promptId: String,
    @SerialName("execution_generation") val executionGeneration: Int? = null,
)

@Serializable
data class PromptResponseResult(
    val status: String,
    @SerialName("prompt_id") val promptId: String,
)

@Serializable
data class RequestCancelPayload(
    val id: String,
    val method: String,
    val reason: String,
)

@Serializable
data class ApprovalCancelledPayload(
    @SerialName("session_id") val sessionId: String,
    @SerialName("stored_session_id") val storedSessionId: String,
    val reason: String,
    @SerialName("cancelled_count") val cancelledCount: Int,
    @SerialName("request_ids") val requestIds: List<String> = emptyList(),
)

@Serializable
data class SessionReclaimedPayload(
    @SerialName("session_id") val sessionId: String,
    @SerialName("stored_session_id") val storedSessionId: String,
    val reason: String,
)

@Serializable
data class ErrorEventPayload(
    val message: String,
)

@Serializable
data class NoticeEventPayload(
    val message: String,
)
