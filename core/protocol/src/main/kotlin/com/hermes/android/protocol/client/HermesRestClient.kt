package com.hermes.android.protocol.client

import com.hermes.android.protocol.HermesJson
import com.hermes.android.protocol.auth.AuthException
import com.hermes.android.protocol.auth.DeviceCredentialStore
import com.hermes.android.protocol.model.EndpointDescriptor
import com.hermes.android.protocol.model.GeminiLiveTokenRequest
import com.hermes.android.protocol.model.GeminiLiveTokenResponse
import com.hermes.android.protocol.model.GitFileDiffResponse
import com.hermes.android.protocol.model.GitStatusResponse
import com.hermes.android.protocol.model.MobileDeviceRevokeResponse
import com.hermes.android.protocol.model.MobilePairRequest
import com.hermes.android.protocol.model.MobilePairResponse
import com.hermes.android.protocol.model.MobilePushRegisterRequest
import com.hermes.android.protocol.model.MobilePushRegisterResponse
import com.hermes.android.protocol.model.WorkspaceFileListResponse
import com.hermes.android.protocol.model.WorkspaceFileReadResponse
import com.hermes.android.protocol.model.WsTicketResponse
import com.hermes.android.protocol.network.HermesOkHttpFactory
import com.hermes.android.protocol.security.LanSecurityPolicy
import com.hermes.android.protocol.security.SecretRedactor
import com.hermes.android.protocol.security.SecurityPolicyException
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.request.url
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import java.io.IOException

class RedirectRefusedException(val statusCode: Int, location: String?) :
    IOException("HTTP $statusCode redirect refused by security policy (target=${SecretRedactor.redact(location)})")

class RestApiException(val statusCode: Int, rawMessage: String) :
    IOException("HTTP $statusCode: ${SecretRedactor.redact(rawMessage)}")

sealed interface PairOutcome {
    data class Success(val response: MobilePairResponse) : PairOutcome
    data class InvalidOrExpiredCode(val message: String) : PairOutcome
    data class RateLimited(val retryAfterSeconds: Int, val message: String) : PairOutcome
    data class Failure(val statusCode: Int?, val message: String) : PairOutcome
}

/**
 * Contract-aligned REST client for Wave 1 mobile auth, WS ticket minting, push registration,
 * device revocation, and Gemini Live ephemeral token minting (`WAVE2_ANDROID_SPEC.md` §3.2.1).
 *
 * Security invariants:
 * - Bearer tokens ride strictly in `Authorization: Bearer <token>` headers, never in URLs or query strings.
 * - `3xx` redirects are refused (`followRedirects = false`, `followSslRedirects = false`).
 * - `POST /api/auth/pair` never auto-retries and parses HTTP `429` + `Retry-After` (`NB3`, `REDCHECK-P4`).
 * - HTTP `401` on `/api/auth/ws-ticket` or `/api/audio/gemini-live/token` raises [AuthException.DeviceRevoked] (`NB2`).
 */
class HermesRestClient(
    private val credentialStore: DeviceCredentialStore,
    private val allowLoopbackCleartext: Boolean = false,
) {
    suspend fun pair(
        endpoint: EndpointDescriptor,
        request: MobilePairRequest,
        allowInsecureLan: Boolean = false,
    ): PairOutcome {
        LanSecurityPolicy.validate(
            endpoint = endpoint,
            allowInsecureLan = allowInsecureLan,
            allowLoopbackCleartext = allowLoopbackCleartext,
        )
        return withScopedHttpClient(endpoint, allowInsecureLan) { client ->
            try {
                val origin = cleanOrigin(endpoint.url)
                val response = client.post("$origin/api/auth/pair") {
                    contentType(ContentType.Application.Json)
                    setBody(request)
                }
                val code = response.status.value
                if (code in 300..399) {
                    return@withScopedHttpClient PairOutcome.Failure(
                        statusCode = code,
                        message = "Redirect refused ($code)",
                    )
                }
                val body = response.bodyAsText()
                when (code) {
                    in 200..299 -> {
                        val decoded = HermesJson.decodeFromString(MobilePairResponse.serializer(), body)
                        PairOutcome.Success(decoded)
                    }
                    401 -> PairOutcome.InvalidOrExpiredCode(SecretRedactor.redact(body))
                    429 -> {
                        val retryAfter = response.headers[HttpHeaders.RetryAfter]
                            ?.trim()
                            ?.toIntOrNull()
                            ?.coerceAtLeast(1)
                            ?: DEFAULT_PAIR_LOCKOUT_SECONDS
                        PairOutcome.RateLimited(
                            retryAfterSeconds = retryAfter,
                            message = SecretRedactor.redact(body),
                        )
                    }
                    else -> PairOutcome.Failure(statusCode = code, message = SecretRedactor.redact(body))
                }
            } catch (e: SecurityPolicyException) {
                throw e
            } catch (e: Exception) {
                PairOutcome.Failure(statusCode = null, message = SecretRedactor.redact(e.message ?: "Pairing request failed"))
            }
        }
    }

    suspend fun mintWsTicket(
        serverId: String,
        endpoint: EndpointDescriptor,
        allowInsecureLan: Boolean = false,
    ): WsTicketResponse {
        val token = requireBearerToken(serverId)
        LanSecurityPolicy.validate(endpoint, allowInsecureLan, allowLoopbackCleartext)
        return withScopedHttpClient(endpoint, allowInsecureLan) { client ->
            val origin = cleanOrigin(endpoint.url)
            val response = client.post("$origin/api/auth/ws-ticket") {
                header(HttpHeaders.Authorization, "Bearer $token")
            }
            ensureNonRedirectAndAuthorized(serverId, response)
            val body = response.bodyAsText()
            if (!response.status.isSuccess()) {
                throw RestApiException(response.status.value, body)
            }
            HermesJson.decodeFromString(WsTicketResponse.serializer(), body)
        }
    }

    suspend fun mintGeminiLiveToken(
        serverId: String,
        endpoint: EndpointDescriptor,
        request: GeminiLiveTokenRequest = GeminiLiveTokenRequest(),
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): GeminiLiveTokenResponse {
        val token = requireBearerToken(serverId)
        LanSecurityPolicy.validate(endpoint, allowInsecureLan, allowLoopbackCleartext)
        return withScopedHttpClient(endpoint, allowInsecureLan) { client ->
            val origin = cleanOrigin(endpoint.url)
            val response = client.post {
                url("$origin/api/audio/gemini-live/token")
                if (!profile.isNullOrBlank()) {
                    parameter("profile", profile.trim())
                }
                header(HttpHeaders.Authorization, "Bearer $token")
                contentType(ContentType.Application.Json)
                setBody(request)
            }
            ensureNonRedirectAndAuthorized(serverId, response)
            val body = response.bodyAsText()
            if (!response.status.isSuccess()) {
                throw RestApiException(response.status.value, body)
            }
            HermesJson.decodeFromString(GeminiLiveTokenResponse.serializer(), body)
        }
    }

    suspend fun registerPush(
        serverId: String,
        endpoint: EndpointDescriptor,
        deviceId: String,
        request: MobilePushRegisterRequest,
        allowInsecureLan: Boolean = false,
    ): MobilePushRegisterResponse {
        require(SAFE_DEVICE_ID_RE.matches(deviceId)) { "Invalid deviceId format: $deviceId" }
        val token = requireBearerToken(serverId)
        LanSecurityPolicy.validate(endpoint, allowInsecureLan, allowLoopbackCleartext)
        return withScopedHttpClient(endpoint, allowInsecureLan) { client ->
            val origin = cleanOrigin(endpoint.url)
            val response = client.put("$origin/api/auth/devices/$deviceId/push") {
                header(HttpHeaders.Authorization, "Bearer $token")
                contentType(ContentType.Application.Json)
                setBody(request)
            }
            ensureNonRedirectAndAuthorized(serverId, response)
            val body = response.bodyAsText()
            if (!response.status.isSuccess()) {
                throw RestApiException(response.status.value, body)
            }
            HermesJson.decodeFromString(MobilePushRegisterResponse.serializer(), body)
        }
    }

    suspend fun revokeDevice(
        serverId: String,
        endpoint: EndpointDescriptor,
        deviceId: String,
        allowInsecureLan: Boolean = false,
    ): MobileDeviceRevokeResponse {
        require(SAFE_DEVICE_ID_RE.matches(deviceId)) { "Invalid deviceId format: $deviceId" }
        val token = requireBearerToken(serverId)
        LanSecurityPolicy.validate(endpoint, allowInsecureLan, allowLoopbackCleartext)
        return withScopedHttpClient(endpoint, allowInsecureLan) { client ->
            val origin = cleanOrigin(endpoint.url)
            val response = client.delete("$origin/api/auth/devices/$deviceId") {
                header(HttpHeaders.Authorization, "Bearer $token")
            }
            ensureNonRedirectAndAuthorized(serverId, response)
            val body = response.bodyAsText()
            if (!response.status.isSuccess()) {
                throw RestApiException(response.status.value, body)
            }
            HermesJson.decodeFromString(MobileDeviceRevokeResponse.serializer(), body)
        }
    }

    suspend fun probeHealth(
        endpoint: EndpointDescriptor,
        allowInsecureLan: Boolean = false,
    ): Boolean {
        LanSecurityPolicy.validate(endpoint, allowInsecureLan, allowLoopbackCleartext)
        return withScopedHttpClient(endpoint, allowInsecureLan, timeoutMs = 2_500L) { client ->
            val origin = cleanOrigin(endpoint.url)
            val response = client.get("$origin/health")
            response.status.value in 200..299
        }
    }

    suspend fun listWorkspaceFiles(
        serverId: String,
        endpoint: EndpointDescriptor,
        path: String? = null,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): WorkspaceFileListResponse {
        val token = requireBearerToken(serverId)
        LanSecurityPolicy.validate(endpoint, allowInsecureLan, allowLoopbackCleartext)
        return withScopedHttpClient(endpoint, allowInsecureLan) { client ->
            val origin = cleanOrigin(endpoint.url)
            val response = client.get {
                url("$origin/api/fs/list")
                if (!path.isNullOrBlank()) parameter("path", path)
                if (!profile.isNullOrBlank()) parameter("profile", profile)
                header(HttpHeaders.Authorization, "Bearer $token")
            }
            ensureNonRedirectAndAuthorized(serverId, response)
            val body = response.bodyAsText()
            if (!response.status.isSuccess()) throw RestApiException(response.status.value, body)
            HermesJson.decodeFromString(WorkspaceFileListResponse.serializer(), body)
        }
    }

    suspend fun readWorkspaceFile(
        serverId: String,
        endpoint: EndpointDescriptor,
        path: String,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): WorkspaceFileReadResponse {
        val token = requireBearerToken(serverId)
        LanSecurityPolicy.validate(endpoint, allowInsecureLan, allowLoopbackCleartext)
        return withScopedHttpClient(endpoint, allowInsecureLan) { client ->
            val origin = cleanOrigin(endpoint.url)
            val response = client.get {
                url("$origin/api/fs/read-text")
                parameter("path", path)
                if (!profile.isNullOrBlank()) parameter("profile", profile)
                header(HttpHeaders.Authorization, "Bearer $token")
            }
            ensureNonRedirectAndAuthorized(serverId, response)
            val body = response.bodyAsText()
            if (!response.status.isSuccess()) throw RestApiException(response.status.value, body)
            HermesJson.decodeFromString(WorkspaceFileReadResponse.serializer(), body)
        }
    }

    suspend fun getGitStatus(
        serverId: String,
        endpoint: EndpointDescriptor,
        cwd: String? = null,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): GitStatusResponse {
        val token = requireBearerToken(serverId)
        LanSecurityPolicy.validate(endpoint, allowInsecureLan, allowLoopbackCleartext)
        return withScopedHttpClient(endpoint, allowInsecureLan) { client ->
            val origin = cleanOrigin(endpoint.url)
            val response = client.get {
                url("$origin/api/git/status")
                if (!cwd.isNullOrBlank()) parameter("cwd", cwd)
                if (!profile.isNullOrBlank()) parameter("profile", profile)
                header(HttpHeaders.Authorization, "Bearer $token")
            }
            ensureNonRedirectAndAuthorized(serverId, response)
            val body = response.bodyAsText()
            if (!response.status.isSuccess()) throw RestApiException(response.status.value, body)
            HermesJson.decodeFromString(GitStatusResponse.serializer(), body)
        }
    }

    suspend fun getGitFileDiff(
        serverId: String,
        endpoint: EndpointDescriptor,
        path: String,
        cwd: String? = null,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): GitFileDiffResponse {
        val token = requireBearerToken(serverId)
        LanSecurityPolicy.validate(endpoint, allowInsecureLan, allowLoopbackCleartext)
        return withScopedHttpClient(endpoint, allowInsecureLan) { client ->
            val origin = cleanOrigin(endpoint.url)
            val response = client.get {
                url("$origin/api/git/file-diff")
                parameter("path", path)
                if (!cwd.isNullOrBlank()) parameter("cwd", cwd)
                if (!profile.isNullOrBlank()) parameter("profile", profile)
                header(HttpHeaders.Authorization, "Bearer $token")
            }
            ensureNonRedirectAndAuthorized(serverId, response)
            val body = response.bodyAsText()
            if (!response.status.isSuccess()) throw RestApiException(response.status.value, body)
            HermesJson.decodeFromString(GitFileDiffResponse.serializer(), body)
        }
    }

    private suspend fun requireBearerToken(serverId: String): String {
        val cred = credentialStore.getCredential(serverId)
            ?: throw AuthException.MissingCredentials(serverId)
        if (cred.bearerToken.isBlank()) {
            throw AuthException.MissingCredentials(serverId)
        }
        return cred.bearerToken
    }

    private suspend fun ensureNonRedirectAndAuthorized(serverId: String, response: HttpResponse) {
        val status = response.status.value
        if (status in 300..399) {
            throw RedirectRefusedException(status, response.headers[HttpHeaders.Location])
        }
        if (status == 401) {
            val body = SecretRedactor.redact(response.bodyAsText())
            throw AuthException.DeviceRevoked(serverId, "HTTP 401: $body")
        }
    }

    private fun cleanOrigin(rawUrl: String): String {
        val trimmed = rawUrl.trim().trimEnd('/')
        require('?' !in trimmed && '#' !in trimmed) {
            "Endpoint base URL must not contain query parameters or fragments"
        }
        return trimmed
    }

    private suspend fun <T> withScopedHttpClient(
        endpoint: EndpointDescriptor,
        allowInsecureLan: Boolean,
        timeoutMs: Long = 30_000L,
        block: suspend (HttpClient) -> T,
    ): T {
        val okHttp = HermesOkHttpFactory.create(
            endpoint = endpoint,
            allowInsecureLan = allowInsecureLan,
            allowLoopbackCleartext = allowLoopbackCleartext,
            connectTimeoutMs = timeoutMs.coerceAtMost(15_000L),
            readTimeoutMs = timeoutMs,
            writeTimeoutMs = timeoutMs,
        )
        val ktor = HttpClient(OkHttp) {
            expectSuccess = false
            install(ContentNegotiation) {
                json(HermesJson)
            }
            engine {
                preconfigured = okHttp
            }
        }
        return try {
            block(ktor)
        } finally {
            ktor.close()
            okHttp.connectionPool.evictAll()
        }
    }

    companion object {
        const val DEFAULT_PAIR_LOCKOUT_SECONDS = 900
        private val SAFE_DEVICE_ID_RE = Regex("""^dev_[0-9a-f]{12}$""")
    }
}
