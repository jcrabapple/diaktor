package com.hermes.android.data.api

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.request.url
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import io.ktor.utils.io.readUTF8Line
import kotlinx.coroutines.yield
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Cookie
import okhttp3.CookieJar
import java.util.concurrent.ConcurrentHashMap

/**
 * HTTP client for Hermes Agent dashboard.
 *
 * Uses cookie-based session auth (POST /api/auth/login with password → session cookie),
 * NOT Bearer tokens. The underlying OkHttp client has a CookieJar that persists session
 * cookies across requests for the lifetime of this HermesApi instance.
 *
 * Chat is done via the dashboard's session API:
 *   1. POST /api/sessions → create session, get ID
 *   2. POST /api/sessions/{id}/chat/stream → SSE stream with assistant.delta events
 */
class HermesApi(
    private val baseUrl: String,
    private val password: String,
    private val client: HttpClient = createDefaultClient()
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    /**
     * The dashboard root URL (strips /v1 if present).
     */
    private val dashboardRoot: String
        get() = baseUrl.removeSuffix("/").removeSuffix("/v1")

    /**
     * Authenticate with the dashboard. Must be called once before making API calls.
     * Returns true on success, throws on network errors.
     */
    suspend fun login(): Result<Boolean> = runCatching {
        val response: HttpResponse = client.post {
            url("${dashboardRoot}/api/auth/login")
            contentType(ContentType.Application.Json)
            setBody(LoginRequest(password = password))
        }
        val body = response.bodyAsText()
        if (!response.status.isSuccess()) {
            throw Exception(parseError(body, response.status.value))
        }
        val loginResp = json.decodeFromString<LoginResponse>(body)
        if (!loginResp.ok) {
            throw Exception(loginResp.error ?: "Login failed")
        }
        true
    }

    /**
     * Check current auth status without attempting login.
     */
    suspend fun checkAuthStatus(): Result<AuthStatusResponse> = runCatching {
        val response: HttpResponse = client.get("${dashboardRoot}/api/auth/status")
        val body = response.bodyAsText()
        if (!response.status.isSuccess()) {
            throw Exception(parseError(body, response.status.value))
        }
        json.decodeFromString<AuthStatusResponse>(body)
    }

    suspend fun getModels(): Result<List<String>> = runCatching {
        // The dashboard doesn't expose /v1/models — return a default model list
        listOf("hermes-agent")
    }

    suspend fun healthCheck(): Result<String> = runCatching {
        val response: HttpResponse = client.get("${dashboardRoot}/health")
        val body = response.bodyAsText()
        if (!response.status.isSuccess()) {
            throw Exception(parseError(body, response.status.value))
        }
        body
    }

    /**
     * Create a new chat session on the dashboard.
     */
    private suspend fun createSession(): String {
        val response: HttpResponse = client.post {
            url("${dashboardRoot}/api/sessions")
            contentType(ContentType.Application.Json)
        }
        if (response.status.value == 302 || response.status.value == 401) {
            // Session expired — re-login and retry
            login()
            val retry = client.post {
                url("${dashboardRoot}/api/sessions")
                contentType(ContentType.Application.Json)
            }
            val retryBody = retry.bodyAsText()
            if (!retry.status.isSuccess()) {
                throw Exception(parseError(retryBody, retry.status.value))
            }
            val session = json.decodeFromString<SessionResponse>(retryBody)
            return session.id
        }
        val body = response.bodyAsText()
        if (!response.status.isSuccess()) {
            throw Exception(parseError(body, response.status.value))
        }
        val session = json.decodeFromString<SessionResponse>(body)
        return session.id
    }

    /**
     * Streaming chat via the dashboard's session API.
     * Creates a new session, then streams the chat via SSE.
     * Uses the last message as the user's input.
     * Throws on error. Throws CancellationException if cancelled.
     */
    suspend fun chatCompletionStream(
        messages: List<Message>,
        model: String,
        onChunk: (String) -> Unit,
        onToolProgress: ((ToolProgress) -> Unit)? = null
    ) {
        // Get the latest user message
        val userMessage = messages.lastOrNull { it.role == "user" }?.content
            ?: throw Exception("No user message to send")

        // Create a dashboard session
        val sessionId = createSession()
        android.util.Log.d("HermesApi", "Created session: $sessionId")

        // Send message via session chat stream
        val response: HttpResponse = client.post {
            url("${dashboardRoot}/api/sessions/$sessionId/chat/stream")
            contentType(ContentType.Application.Json)
            setBody(SessionChatRequest(message = userMessage))
        }

        if (response.status.value == 302 || response.status.value == 401) {
            // Re-login and retry
            login()
            val retry = client.post {
                url("${dashboardRoot}/api/sessions/$sessionId/chat/stream")
                contentType(ContentType.Application.Json)
                setBody(SessionChatRequest(message = userMessage))
            }
            if (!retry.status.isSuccess()) {
                val body = retry.bodyAsText()
                throw Exception(parseError(body, retry.status.value))
            }
            processSessionSSEStream(retry, onChunk, onToolProgress)
            return
        }

        if (!response.status.isSuccess()) {
            val body = response.bodyAsText()
            throw Exception(parseError(body, response.status.value))
        }

        processSessionSSEStream(response, onChunk, onToolProgress)
    }

    /**
     * Parse the dashboard's session chat SSE stream.
     * Events: run.started, message.started, assistant.delta, tool.started,
     * tool.completed, assistant.completed, run.completed, done
     */
    private suspend fun processSessionSSEStream(
        response: HttpResponse,
        onChunk: (String) -> Unit,
        onToolProgress: ((ToolProgress) -> Unit)?
    ) {
        val channel = response.bodyAsChannel()
        var currentEvent: String? = null

        while (!channel.isClosedForRead) {
            yield()
            val line = channel.readUTF8Line() ?: break
            when {
                line.startsWith("event: ") -> {
                    currentEvent = line.removePrefix("event: ").trim()
                }
                line.startsWith("data: ") -> {
                    val data = line.removePrefix("data: ")
                    if (data == "[DONE]" || data.isEmpty()) {
                        currentEvent = null
                        break
                    }
                    when (currentEvent) {
                        "assistant.delta" -> {
                            try {
                                val delta = json.decodeFromString<AssistantDelta>(data)
                                if (!delta.delta.isNullOrEmpty()) {
                                    onChunk(delta.delta)
                                }
                            } catch (_: Exception) {
                                // Malformed delta, skip
                            }
                        }
                        "tool.started" -> {
                            try {
                                val tool = json.decodeFromString<SessionToolEvent>(data)
                                val progress = ToolProgress(
                                    tool = tool.toolName ?: "unknown",
                                    emoji = null,
                                    label = tool.preview,
                                    toolCallId = tool.toolName ?: System.currentTimeMillis().toString(),
                                    status = "running"
                                )
                                onToolProgress?.invoke(progress)
                            } catch (_: Exception) {
                                // Malformed, skip
                            }
                        }
                        "tool.completed" -> {
                            try {
                                val tool = json.decodeFromString<SessionToolEvent>(data)
                                val progress = ToolProgress(
                                    tool = tool.toolName ?: "unknown",
                                    emoji = null,
                                    label = tool.preview,
                                    toolCallId = tool.toolName ?: System.currentTimeMillis().toString(),
                                    status = "completed"
                                )
                                onToolProgress?.invoke(progress)
                            } catch (_: Exception) {
                                // Malformed, skip
                            }
                        }
                        "done" -> break
                    }
                    currentEvent = null
                }
                line.isBlank() -> {
                    currentEvent = null
                }
            }
        }
    }

    private fun parseError(body: String, statusCode: Int): String {
        return try {
            val err = json.decodeFromString<ApiErrorResponse>(body)
            "HTTP $statusCode: ${err.error.message}"
        } catch (_: Exception) {
            "HTTP $statusCode: $body"
        }
    }

    fun close() {
        client.close()
    }

    companion object {
        /** Shared cookie jar so session cookies persist across all HermesApi instances. */
        val sharedCookieJar = InMemoryCookieJar()

        fun createDefaultClient(): HttpClient = HttpClient(OkHttp) {
            expectSuccess = false
            install(ContentNegotiation) {
                json(Json {
                    ignoreUnknownKeys = true
                    isLenient = true
                })
            }
            install(HttpTimeout) {
                requestTimeoutMillis = 300_000
                connectTimeoutMillis = 30_000
                socketTimeoutMillis = 300_000
            }
            engine {
                config {
                    cookieJar(sharedCookieJar)
                    followRedirects(false)
                    followSslRedirects(false)
                }
            }
        }
    }
}

// ── Session API models ──

@Serializable
data class SessionResponse(
    val id: String,
    val title: String? = null
)

@Serializable
data class SessionChatRequest(
    val message: String
)

@Serializable
data class AssistantDelta(
    @SerialName("message_id") val messageId: String? = null,
    val delta: String? = null
)

@Serializable
data class SessionToolEvent(
    @SerialName("message_id") val messageId: String? = null,
    @SerialName("tool_name") val toolName: String? = null,
    val preview: String? = null,
    val args: Map<String, kotlinx.serialization.json.JsonElement>? = null
)

/**
 * In-memory CookieJar for OkHttp that preserves session cookies.
 */
class InMemoryCookieJar : CookieJar {
    private val cookies = ConcurrentHashMap<String, MutableList<Cookie>>()

    override fun saveFromResponse(url: okhttp3.HttpUrl, cookies: List<Cookie>) {
        val host = url.host
        val list = this.cookies.getOrPut(host) { mutableListOf() }
        synchronized(list) {
            cookies.forEach { newCookie ->
                list.removeAll { it.name == newCookie.name && it.path == newCookie.path }
                list.add(newCookie)
            }
        }
    }

    override fun loadForRequest(url: okhttp3.HttpUrl): List<Cookie> {
        val host = url.host
        val list = cookies[host] ?: return emptyList()
        synchronized(list) {
            val now = System.currentTimeMillis()
            return list.filter { it.expiresAt > now }
        }
    }
}
