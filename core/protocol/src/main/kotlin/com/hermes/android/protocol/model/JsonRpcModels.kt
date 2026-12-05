package com.hermes.android.protocol.model

import com.hermes.android.protocol.security.SecretRedactor
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

object JsonRpcErrorCodes {
    const val PARSE_ERROR = -32700
    const val INVALID_REQUEST = -32600
    const val METHOD_NOT_FOUND = -32601
    const val INVALID_PARAMS = -32602
    const val INTERNAL_ERROR = -32603

    const val CONTRACT_UNKNOWN_KEY = 4000
    const val AUTHORITY_REFUSAL = 4001
    const val SESSION_NOT_SHOWN = 4404
    const val STORAGE_UNAVAILABLE = 5001

    const val WS_CLOSE_AUTH_REVOKED = 4401
}

@Serializable
data class JsonRpcRequest<P>(
    val jsonrpc: String = "2.0",
    val id: JsonPrimitive,
    val method: String,
    val params: P,
) {
    init {
        val rawId = id.contentOrNull.orEmpty()
        require(!rawId.startsWith("srq-")) {
            "Outbound client JSON-RPC request IDs must never start with reserved 'srq-' prefix"
        }
    }
}

@Serializable
data class JsonRpcServerRequestFrame<P>(
    val jsonrpc: String = "2.0",
    val id: String,
    val method: String,
    val params: P,
)

@Serializable
data class JsonRpcNotification<P>(
    val jsonrpc: String = "2.0",
    val method: String = "event",
    val params: P,
)

@Serializable
data class JsonRpcErrorPayload(
    val code: Int,
    val message: String,
    val data: JsonObject? = null,
) {
    override fun toString(): String =
        "JsonRpcErrorPayload(code=$code, message=${SecretRedactor.redact(message)}, data=${SecretRedactor.redact(data?.toString())})"
}

@Serializable
data class JsonRpcResponse(
    val jsonrpc: String = "2.0",
    val id: JsonPrimitive? = null,
    val result: JsonElement? = null,
    val error: JsonRpcErrorPayload? = null,
)

@Serializable
data class TypedJsonRpcResultFrame<R>(
    val jsonrpc: String = "2.0",
    val id: JsonPrimitive,
    val result: R,
)

@Serializable
data class RawEventEnvelope(
    val type: String,
    @SerialName("session_id") val sessionId: String = "",
    val payload: JsonObject = JsonObject(emptyMap()),
    @SerialName("replay_epoch") val replayEpoch: String? = null,
    val seq: Long? = null,
    @SerialName("authority_epoch") val authorityEpoch: Int? = null,
    @SerialName("execution_generation") val executionGeneration: Int? = null,
    @SerialName("admission_id") val admissionId: String? = null,
)

class JsonRpcGatewayException(
    val code: Int,
    rawMessage: String,
    val reason: String? = null,
    val field: String? = null,
    val detail: String? = null,
    val revision: Int? = null,
    val executionGeneration: Int? = null,
    val admitted: Boolean? = null,
) : Exception(SecretRedactor.redact(rawMessage)) {

    val isNotFound: Boolean
        get() = reason.equals("not_found", ignoreCase = true)

    val isPermissionDenied: Boolean
        get() = reason.equals("permission_denied", ignoreCase = true) ||
            message.orEmpty().contains("permission_denied", ignoreCase = true) ||
            message.orEmpty().contains("permission denied", ignoreCase = true)

    val isSessionBusy: Boolean
        get() = code == JsonRpcErrorCodes.AUTHORITY_REFUSAL && reason == "session_busy"

    val isProfileMismatch: Boolean
        get() = code == JsonRpcErrorCodes.AUTHORITY_REFUSAL && reason == "profile_mismatch"

    companion object {
        fun fromPayload(error: JsonRpcErrorPayload): JsonRpcGatewayException {
            val data = error.data
            return JsonRpcGatewayException(
                code = error.code,
                rawMessage = error.message,
                reason = (data?.get("reason") as? JsonPrimitive)?.contentOrNull,
                field = (data?.get("field") as? JsonPrimitive)?.contentOrNull,
                detail = (data?.get("detail") as? JsonPrimitive)?.contentOrNull?.let(SecretRedactor::redact),
                revision = (data?.get("revision") as? JsonPrimitive)?.intOrNull,
                executionGeneration = (data?.get("execution_generation") as? JsonPrimitive)?.intOrNull,
                admitted = (data?.get("admitted") as? JsonPrimitive)?.booleanOrNull,
            )
        }
    }
}
