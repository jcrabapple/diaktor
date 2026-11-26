package com.hermes.android.data.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ChatRequest(
    val model: String,
    val messages: List<Message>,
    val stream: Boolean = true
)

@Serializable
data class Message(
    val role: String,
    val content: String
)

@Serializable
data class ChatCompletionChunk(
    val id: String,
    @SerialName("object") val objectType: String,
    val choices: List<Choice> = emptyList()
)

@Serializable
data class Choice(
    val delta: ChatDelta = ChatDelta(),
    @SerialName("finish_reason") val finishReason: String? = null
)

@Serializable
data class ChatDelta(
    val content: String? = null,
    val role: String? = null
)

@Serializable
data class ModelsResponse(
    val data: List<ModelItem> = emptyList()
)

@Serializable
data class ModelItem(
    val id: String
)

@Serializable
data class ApiErrorResponse(
    val error: ApiErrorDetail = ApiErrorDetail("")
)

@Serializable
data class ApiErrorDetail(
    val message: String,
    val type: String? = null,
    val code: String? = null
)

// Dashboard auth models

@Serializable
data class LoginRequest(
    val password: String
)

@Serializable
data class LoginResponse(
    val ok: Boolean = false,
    val error: String? = null
)

@Serializable
data class AuthStatusResponse(
    @SerialName("auth_enabled") val authEnabled: Boolean = true,
    @SerialName("logged_in") val loggedIn: Boolean = false,
    @SerialName("password_auth_enabled") val passwordAuthEnabled: Boolean = false,
    @SerialName("passwordless_enabled") val passwordlessEnabled: Boolean = false,
    @SerialName("passkeys_enabled") val passkeysEnabled: Boolean = false,
    @SerialName("passkeys_count") val passkeysCount: Int = 0,
    @SerialName("passkey_feature_flag") val passkeyFeatureFlag: Boolean = false,
    @SerialName("auth_disabled_acknowledged") val authDisabledAcknowledged: Boolean = false
)

@Serializable
data class ToolProgress(
    val tool: String,
    val emoji: String? = null,
    val label: String? = null,
    @SerialName("toolCallId") val toolCallId: String,
    val status: String
)
