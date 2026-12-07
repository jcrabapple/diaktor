package com.hermes.android.protocol.client

import com.hermes.android.protocol.HermesJson
import com.hermes.android.protocol.auth.AuthException
import com.hermes.android.protocol.auth.DeviceCredential
import com.hermes.android.protocol.auth.DeviceCredentialStore
import com.hermes.android.protocol.model.AudioLeaseRequest
import com.hermes.android.protocol.model.AudioLeaseResponse
import com.hermes.android.protocol.model.AudioSpeakRequest
import com.hermes.android.protocol.model.AudioSpeakResponse
import com.hermes.android.protocol.model.AudioTranscribeRequest
import com.hermes.android.protocol.model.AudioTranscribeResponse
import com.hermes.android.protocol.model.AuthProvidersResponse
import com.hermes.android.protocol.model.ConfigUpdateRequest
import com.hermes.android.protocol.model.CreateCronJobRequest
import com.hermes.android.protocol.model.CronActionResponse
import com.hermes.android.protocol.model.CronJobSummary
import com.hermes.android.protocol.model.HostLogsResponse
import com.hermes.android.protocol.model.NextPromptStateResponse
import com.hermes.android.protocol.model.SaveSkillContentRequest
import com.hermes.android.protocol.model.SkillHubActionResponse
import com.hermes.android.protocol.model.SkillHubInstallRequest
import com.hermes.android.protocol.model.SkillHubSearchResponse
import com.hermes.android.protocol.model.UpdateCronJobRequest
import com.hermes.android.protocol.model.DashboardPasswordLoginRequest
import com.hermes.android.protocol.model.DashboardPasswordLoginResponse
import com.hermes.android.protocol.model.EndpointDescriptor
import com.hermes.android.protocol.model.GeminiLiveTokenRequest
import com.hermes.android.protocol.model.GeminiLiveTokenResponse
import com.hermes.android.protocol.model.GitFileDiffResponse
import com.hermes.android.protocol.model.GitStatusResponse
import com.hermes.android.protocol.model.McpEnabledToggleRequest
import com.hermes.android.protocol.model.McpServersResponse
import com.hermes.android.protocol.model.McpTestResponse
import com.hermes.android.protocol.model.MemoryProviderSelectRequest
import com.hermes.android.protocol.model.MemoryResetRequest
import com.hermes.android.protocol.model.MemoryStatusResponse
import com.hermes.android.protocol.model.MessagingPlatformsResponse
import com.hermes.android.protocol.model.MobileDeviceRevokeResponse
import com.hermes.android.protocol.model.MobilePairRequest
import com.hermes.android.protocol.model.MobilePairResponse
import com.hermes.android.protocol.model.MobilePasswordPairRequest
import com.hermes.android.protocol.model.MobilePushRegisterRequest
import com.hermes.android.protocol.model.MobilePushRegisterResponse
import com.hermes.android.protocol.model.ModelInfoResponse
import com.hermes.android.protocol.model.ModelOptionsResponse
import com.hermes.android.protocol.model.NativeTokenExchangeRequest
import com.hermes.android.protocol.model.NativeTokenExchangeResponse
import com.hermes.android.protocol.model.NativeTokenRefreshRequest
import com.hermes.android.protocol.model.PluginHubResponse
import com.hermes.android.protocol.model.ProfileCreateRequest
import com.hermes.android.protocol.model.ProfileCreateResponse
import com.hermes.android.protocol.model.SkillLockRequest
import com.hermes.android.protocol.model.SkillSummary
import com.hermes.android.protocol.model.ToolsetSummary
import com.hermes.android.protocol.model.ToolsetToggleRequest
import com.hermes.android.protocol.model.VoiceConfigResponse
import com.hermes.android.protocol.model.VoiceLiveStatusResponse
import com.hermes.android.protocol.model.KanbanBoardResponse
import com.hermes.android.protocol.model.KanbanBoardsResponse
import com.hermes.android.protocol.model.KanbanCommentRequest
import com.hermes.android.protocol.model.KanbanCreateTaskRequest
import com.hermes.android.protocol.model.KanbanPatchTaskRequest
import com.hermes.android.protocol.model.KanbanTaskDetailResponse
import com.hermes.android.protocol.model.KanbanTaskMutationResponse
import com.hermes.android.protocol.model.SessionDeleteResponse
import com.hermes.android.protocol.model.SessionDetailResponse
import com.hermes.android.protocol.model.SessionListResponse
import com.hermes.android.protocol.model.SessionMessagesResponse
import com.hermes.android.protocol.model.SessionMutationSnapshotResponse
import com.hermes.android.protocol.model.SessionPatchRequest
import com.hermes.android.protocol.model.SkillContentResponse
import com.hermes.android.protocol.model.SkillToggleRequest
import com.hermes.android.protocol.model.StarmapGraphResponse
import com.hermes.android.protocol.model.UsageAnalyticsResponse
import com.hermes.android.protocol.model.WebhookEnabledToggleRequest
import com.hermes.android.protocol.model.WebhooksListResponse
import com.hermes.android.protocol.model.WorkspaceFileListResponse
import com.hermes.android.protocol.model.WorkspaceFileReadResponse
import com.hermes.android.protocol.model.WsTicketResponse
import kotlinx.serialization.builtins.ListSerializer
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
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.prepareGet
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.request.url
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import io.ktor.utils.io.cancel
import io.ktor.utils.io.readAvailable
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class RedirectRefusedException(val statusCode: Int, location: String?) :
    IOException("HTTP $statusCode redirect refused by security policy (target=${SecretRedactor.redact(location)})")

class RestApiException(val statusCode: Int, rawMessage: String) :
    IOException("HTTP $statusCode: ${SecretRedactor.redact(rawMessage)}")

data class DownloadedHostFile(
    val bytes: ByteArray,
    val contentType: String,
    val fileName: String,
)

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
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    private val refreshMutexes = java.util.concurrent.ConcurrentHashMap<String, Mutex>()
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

    /**
     * Authenticates using the Hermes dashboard username & password.
     *
     * 1. Attempts `POST /api/auth/pair/password` first (mints a long-lived revocable mobile device token
     *    `hm_dev_...` on mobile-enabled Hermes hosts).
     * 2. If the host returns HTTP 404/405 (stock Hermes dashboard/webapp without `/api/auth/pair/password`),
     *    automatically runs the standard RFC 8252 native password login flow:
     *    `GET /api/auth/providers` -> `GET /auth/native/authorize` -> `POST /auth/password-login` -> `POST /auth/native/token`.
     */
    suspend fun loginWithPassword(
        endpoint: EndpointDescriptor,
        username: String,
        password: String,
        deviceName: String,
        appVersion: String = "2.2",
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
                val pairReq = MobilePasswordPairRequest(
                    username = username.trim(),
                    password = password,
                    deviceName = deviceName.trim().ifBlank { "Android Device" },
                    appVersion = appVersion,
                )
                val directResp = client.post("$origin/api/auth/pair/password") {
                    contentType(ContentType.Application.Json)
                    setBody(pairReq)
                }
                val directCode = directResp.status.value
                if (directCode in 300..399) {
                    return@withScopedHttpClient PairOutcome.Failure(directCode, "Redirect refused ($directCode)")
                }
                val directBody = directResp.bodyAsText()
                when (directCode) {
                    in 200..299 -> {
                        val decoded = HermesJson.decodeFromString(MobilePairResponse.serializer(), directBody)
                        return@withScopedHttpClient PairOutcome.Success(decoded)
                    }
                    401 -> {
                        // On stock Hermes servers (without /api/auth/pair/password in PUBLIC_API_PATHS),
                        // gated_auth_middleware intercepts unknown /api/* paths with HTTP 401
                        // {"error":"unauthenticated","detail":"Unauthorized","reason":"no_cookie","login_url":...}
                        // before FastAPI routing runs. Fall through to the stock RFC 8252 native flow!
                        val isAuthGateBounce = directBody.contains("login_url", ignoreCase = true) ||
                            directBody.contains("no_cookie", ignoreCase = true) ||
                            directBody.contains("\"detail\":\"Unauthorized\"", ignoreCase = true) ||
                            directBody.contains("\"detail\": \"Unauthorized\"", ignoreCase = true)
                        if (!isAuthGateBounce) {
                            return@withScopedHttpClient PairOutcome.InvalidOrExpiredCode("Invalid username or password.")
                        }
                    }
                    429 -> {
                        val retryAfter = directResp.headers[HttpHeaders.RetryAfter]
                            ?.trim()?.toIntOrNull()?.coerceAtLeast(1) ?: 60
                        return@withScopedHttpClient PairOutcome.RateLimited(
                            retryAfterSeconds = retryAfter,
                            message = "Too many login attempts. Retry in ${retryAfter}s.",
                        )
                    }
                    404, 405 -> {
                        // Fall through to stock Hermes RFC 8252 native password flow.
                    }
                    else -> {
                        return@withScopedHttpClient PairOutcome.Failure(directCode, SecretRedactor.redact(directBody))
                    }
                }

                loginViaStockNativePasswordFlow(
                    client = client,
                    origin = origin,
                    endpoint = endpoint,
                    username = username.trim(),
                    password = password,
                )
            } catch (e: SecurityPolicyException) {
                throw e
            } catch (e: Exception) {
                PairOutcome.Failure(statusCode = null, message = SecretRedactor.redact(e.message ?: "Login request failed"))
            }
        }
    }

    private suspend fun loginViaStockNativePasswordFlow(
        client: HttpClient,
        origin: String,
        endpoint: EndpointDescriptor,
        username: String,
        password: String,
    ): PairOutcome {
        // Step 1: Discover password-capable provider (default "basic")
        val providerName = runCatching {
            val provResp = client.get("$origin/api/auth/providers")
            if (provResp.status.isSuccess()) {
                val decoded = HermesJson.decodeFromString(AuthProvidersResponse.serializer(), provResp.bodyAsText())
                decoded.providers.firstOrNull { it.supportsPassword }?.name
            } else {
                null
            }
        }.getOrNull() ?: "basic"

        // Step 2: Generate PKCE S256 verifier/challenge + state
        val rng = java.security.SecureRandom()
        val verifierBytes = ByteArray(32).also { rng.nextBytes(it) }
        val stateBytes = ByteArray(16).also { rng.nextBytes(it) }
        val b64 = java.util.Base64.getUrlEncoder().withoutPadding()
        val codeVerifier = b64.encodeToString(verifierBytes)
        val challengeDigest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(codeVerifier.toByteArray(Charsets.US_ASCII))
        val codeChallenge = b64.encodeToString(challengeDigest)
        val state = b64.encodeToString(stateBytes)
        val loopbackRedirectUri = "http://127.0.0.1:1/hermes-android-cb"

        // Step 3: Start native authorize flow -> receive PKCE broker cookie (302 -> /login).
        // Hosts configured with a public_base_url (e.g. Cloudflare/public domain) redirect non-public
        // origins (such as Tailscale Serve or LAN) to `<public_base_url>/auth/native/authorize?...&public_host_hop=1`
        // without issuing a cookie on the first request. Retry once on the SAME user-chosen origin with
        // `public_host_hop=1` so the host issues the PKCE cookie directly without leaking credentials off-origin.
        suspend fun requestNativeAuthorize(includePublicHostHop: Boolean): HttpResponse =
            client.get("$origin/auth/native/authorize") {
                parameter("provider", providerName)
                parameter("code_challenge", codeChallenge)
                parameter("code_challenge_method", "S256")
                parameter("redirect_uri", loopbackRedirectUri)
                parameter("state", state)
                if (includePublicHostHop) {
                    parameter("public_host_hop", "1")
                }
            }

        fun extractSetCookies(resp: HttpResponse): String =
            resp.headers.getAll(HttpHeaders.SetCookie)
                .orEmpty()
                .mapNotNull { raw -> raw.substringBefore(';').trim().takeIf { '=' in it } }
                .joinToString("; ")

        var authResp = requestNativeAuthorize(includePublicHostHop = false)
        var authStatus = authResp.status.value
        if (authStatus == 404) {
            return PairOutcome.Failure(404, "Dashboard username/password login is not enabled on this host.")
        }
        if (authStatus !in 200..399) {
            return PairOutcome.Failure(authStatus, SecretRedactor.redact(authResp.bodyAsText()))
        }
        var cookieHeader = extractSetCookies(authResp)
        if (cookieHeader.isBlank() &&
            authStatus in 300..399 &&
            authResp.headers[HttpHeaders.Location]?.contains("public_host_hop=1", ignoreCase = true) == true
        ) {
            authResp = requestNativeAuthorize(includePublicHostHop = true)
            authStatus = authResp.status.value
            if (authStatus !in 200..399) {
                return PairOutcome.Failure(authStatus, SecretRedactor.redact(authResp.bodyAsText()))
            }
            cookieHeader = extractSetCookies(authResp)
        }
        if (cookieHeader.isBlank()) {
            return PairOutcome.Failure(authStatus, "Host did not issue a native login state cookie.")
        }

        // Step 4: Submit username + password with the PKCE broker cookie
        val loginResp = client.post("$origin/auth/password-login") {
            contentType(ContentType.Application.Json)
            header(HttpHeaders.Cookie, cookieHeader)
            setBody(
                DashboardPasswordLoginRequest(
                    provider = providerName,
                    username = username,
                    password = password,
                )
            )
        }
        val loginCode = loginResp.status.value
        val loginBody = loginResp.bodyAsText()
        when (loginCode) {
            401 -> return PairOutcome.InvalidOrExpiredCode("Invalid username or password.")
            429 -> {
                val retryAfter = loginResp.headers[HttpHeaders.RetryAfter]
                    ?.trim()?.toIntOrNull()?.coerceAtLeast(1) ?: 60
                return PairOutcome.RateLimited(retryAfter, "Too many login attempts. Retry in ${retryAfter}s.")
            }
            !in 200..299 -> return PairOutcome.Failure(loginCode, SecretRedactor.redact(loginBody))
        }

        val parsedLogin = HermesJson.decodeFromString(DashboardPasswordLoginResponse.serializer(), loginBody)
        val nextUri = runCatching { java.net.URI(parsedLogin.next) }.getOrNull()
        val queryParams = nextUri?.rawQuery.orEmpty().split('&').mapNotNull { part ->
            val idx = part.indexOf('=')
            if (idx <= 0) null else {
                java.net.URLDecoder.decode(part.substring(0, idx), "UTF-8") to
                    java.net.URLDecoder.decode(part.substring(idx + 1), "UTF-8")
            }
        }.toMap()
        val gwCode = queryParams["code"].orEmpty()
        val returnedState = queryParams["state"].orEmpty()
        if (gwCode.isBlank() || returnedState != state) {
            return PairOutcome.Failure(null, "Native login state verification failed.")
        }

        // Step 5: Exchange authorization code + PKCE verifier for bearer token
        val tokenResp = client.post("$origin/auth/native/token") {
            contentType(ContentType.Application.Json)
            setBody(NativeTokenExchangeRequest(code = gwCode, codeVerifier = codeVerifier))
        }
        val tokenStatus = tokenResp.status.value
        val tokenBody = tokenResp.bodyAsText()
        if (!tokenResp.status.isSuccess()) {
            return PairOutcome.Failure(tokenStatus, SecretRedactor.redact(tokenBody))
        }
        val tokenPayload = HermesJson.decodeFromString(NativeTokenExchangeResponse.serializer(), tokenBody)
        if (tokenPayload.accessToken.isBlank()) {
            return PairOutcome.Failure(null, "Host returned an empty access token.")
        }

        val hostUri = runCatching { java.net.URI(origin) }.getOrNull()
        val hostLabel = hostUri?.host?.takeIf { it.isNotBlank() } ?: "Hermes Host"
        val originDigest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(origin.lowercase().toByteArray(Charsets.UTF_8))
            .take(16)
            .joinToString("") { "%02x".format(it) }
        val expiresAtMs = resolveAccessTokenExpiresAtMs(
            expiresAt = tokenPayload.expiresAt,
            expiresIn = tokenPayload.expiresIn,
            nowMs = clockMs(),
        )
        val resolvedProvider = tokenPayload.provider.trim().takeIf { it.isNotBlank() }
            ?: providerName.trim().takeIf { it.isNotBlank() }

        val randomDeviceHex = ByteArray(6).also { java.security.SecureRandom().nextBytes(it) }
            .joinToString("") { "%02x".format(it) }
        return PairOutcome.Success(
            MobilePairResponse(
                serverId = originDigest,
                serverName = hostLabel,
                deviceId = "native_$randomDeviceHex",
                bearerToken = tokenPayload.accessToken,
                defaultProfile = "default",
                profileScope = "host",
                endpoints = listOf(endpoint),
                refreshToken = tokenPayload.refreshToken.takeIf { it.isNotBlank() },
                accessTokenExpiresAtMs = expiresAtMs,
                authProvider = resolvedProvider,
            )
        )
    }

    /**
     * Exchanges an RFC 8252 PKCE authorization code received via Android Custom Tabs loopback
     * redirect (`http://127.0.0.1:<port>/callback`) at `POST /auth/native/token`.
     */
    suspend fun exchangeNativeOidcCode(
        endpoint: EndpointDescriptor,
        code: String,
        codeVerifier: String,
        providerHint: String? = null,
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
                val tokenResp = client.post("$origin/auth/native/token") {
                    contentType(ContentType.Application.Json)
                    setBody(NativeTokenExchangeRequest(code = code, codeVerifier = codeVerifier))
                }
                val tokenStatus = tokenResp.status.value
                val tokenBody = tokenResp.bodyAsText()
                if (!tokenResp.status.isSuccess()) {
                    return@withScopedHttpClient PairOutcome.Failure(tokenStatus, SecretRedactor.redact(tokenBody))
                }
                val tokenPayload = HermesJson.decodeFromString(NativeTokenExchangeResponse.serializer(), tokenBody)
                if (tokenPayload.accessToken.isBlank()) {
                    return@withScopedHttpClient PairOutcome.Failure(null, "Host returned an empty access token.")
                }
                val hostUri = runCatching { java.net.URI(origin) }.getOrNull()
                val hostLabel = hostUri?.host?.takeIf { it.isNotBlank() } ?: "Hermes Host"
                val originDigest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(origin.lowercase().toByteArray(Charsets.UTF_8))
                    .take(16)
                    .joinToString("") { "%02x".format(it) }
                val expiresAtMs = resolveAccessTokenExpiresAtMs(
                    expiresAt = tokenPayload.expiresAt,
                    expiresIn = tokenPayload.expiresIn,
                    nowMs = clockMs(),
                )
                val resolvedProvider = tokenPayload.provider.trim().takeIf { it.isNotBlank() }
                    ?: providerHint?.trim()?.takeIf { it.isNotBlank() }
                val randomDeviceHex = ByteArray(6).also { java.security.SecureRandom().nextBytes(it) }
                    .joinToString("") { "%02x".format(it) }
                PairOutcome.Success(
                    MobilePairResponse(
                        serverId = originDigest,
                        serverName = hostLabel,
                        deviceId = "native_$randomDeviceHex",
                        bearerToken = tokenPayload.accessToken,
                        defaultProfile = "default",
                        profileScope = "host",
                        endpoints = listOf(endpoint),
                        refreshToken = tokenPayload.refreshToken.takeIf { it.isNotBlank() },
                        accessTokenExpiresAtMs = expiresAtMs,
                        authProvider = resolvedProvider,
                    )
                )
            } catch (err: kotlinx.coroutines.CancellationException) {
                throw err
            } catch (err: SecurityPolicyException) {
                throw err
            } catch (err: Throwable) {
                PairOutcome.Failure(null, SecretRedactor.redact(err.message ?: "OIDC token exchange failed"))
            }
        }
    }

    suspend fun probeServerHealth(
        endpoint: EndpointDescriptor,
        allowInsecureLan: Boolean = false,
    ): Int {
        LanSecurityPolicy.validate(endpoint, allowInsecureLan, allowLoopbackCleartext)
        return withScopedHttpClient(endpoint, allowInsecureLan, timeoutMs = 8_000L) { client ->
            val origin = cleanOrigin(endpoint.url)
            val response = client.get("$origin/api/status")
            response.status.value
        }
    }

    suspend fun mintWsTicket(
        serverId: String,
        endpoint: EndpointDescriptor,
        allowInsecureLan: Boolean = false,
    ): WsTicketResponse = withAuthenticatedHttpRequest(serverId, endpoint, allowInsecureLan) { client, origin, token ->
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

    suspend fun mintGeminiLiveToken(
        serverId: String,
        endpoint: EndpointDescriptor,
        request: GeminiLiveTokenRequest = GeminiLiveTokenRequest(),
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): GeminiLiveTokenResponse = withAuthenticatedHttpRequest(serverId, endpoint, allowInsecureLan) { client, origin, token ->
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

    suspend fun transcribeAudio(
        serverId: String,
        endpoint: EndpointDescriptor,
        wavBytes: ByteArray,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): AudioTranscribeResponse {
        val b64 = java.util.Base64.getEncoder().encodeToString(wavBytes)
        val payload = HermesJson.encodeToString(
            AudioTranscribeRequest.serializer(),
            AudioTranscribeRequest(dataUrl = "data:audio/wav;base64,$b64", mimeType = "audio/wav"),
        )
        return authenticatedPost(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/audio/transcribe",
            query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
            jsonBody = payload,
            allowInsecureLan = allowInsecureLan,
        ) { HermesJson.decodeFromString(AudioTranscribeResponse.serializer(), it) }
    }

    suspend fun speakText(
        serverId: String,
        endpoint: EndpointDescriptor,
        text: String,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): AudioSpeakResponse {
        val payload = HermesJson.encodeToString(
            AudioSpeakRequest.serializer(),
            AudioSpeakRequest(text = text),
        )
        return authenticatedPost(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/audio/speak",
            query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
            jsonBody = payload,
            allowInsecureLan = allowInsecureLan,
        ) { HermesJson.decodeFromString(AudioSpeakResponse.serializer(), it) }
    }

    suspend fun mintSocketTicket(
        serverId: String,
        endpoint: EndpointDescriptor,
        socket: String,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): WsTicketResponse = authenticatedPost(
        serverId = serverId,
        endpoint = endpoint,
        path = "/api/webapp/socket-ticket",
        query = buildList {
            add("socket" to socket)
            profile?.takeIf { it.isNotBlank() }?.let { add("profile" to it) }
        },
        jsonBody = null,
        allowInsecureLan = allowInsecureLan,
    ) { HermesJson.decodeFromString(WsTicketResponse.serializer(), it) }

    /**
     * Prepares a pinned [okhttp3.OkHttpClient] and [okhttp3.Request] for Hermes streaming audio
     * WebSockets (`/api/audio/speak-stream` or `/api/audio/transcribe-stream`) authenticating via
     * a one-use ticket in `Sec-WebSocket-Protocol` (never exposing credentials in URLs).
     */
    suspend fun prepareAudioStreamSocket(
        serverId: String,
        endpoint: EndpointDescriptor,
        path: String,
        socketName: String,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): Pair<okhttp3.OkHttpClient, okhttp3.Request> {
        LanSecurityPolicy.validate(endpoint, allowInsecureLan, allowLoopbackCleartext)
        val ticketResp = mintSocketTicket(
            serverId = serverId,
            endpoint = endpoint,
            socket = socketName,
            profile = profile,
            allowInsecureLan = allowInsecureLan,
        )
        val wsOrigin = cleanOrigin(endpoint.url)
            .replaceFirst("https://", "wss://", ignoreCase = true)
            .replaceFirst("http://", "ws://", ignoreCase = true)
        val querySuffix = profile?.takeIf { it.isNotBlank() }?.let {
            "?profile=${java.net.URLEncoder.encode(it, "UTF-8")}"
        }.orEmpty()
        val request = okhttp3.Request.Builder()
            .url("$wsOrigin$path$querySuffix")
            .header("Sec-WebSocket-Protocol", "hermes-gateway-v1, hermes-gateway-ticket.${ticketResp.ticket}")
            .build()
        val client = getOrCreatePooledOkHttp(
            endpoint = endpoint,
            allowInsecureLan = allowInsecureLan,
        ).newBuilder()
            .connectTimeout(10_000L, java.util.concurrent.TimeUnit.MILLISECONDS)
            .readTimeout(0L, java.util.concurrent.TimeUnit.MILLISECONDS)
            .writeTimeout(15_000L, java.util.concurrent.TimeUnit.MILLISECONDS)
            .pingInterval(20_000L, java.util.concurrent.TimeUnit.MILLISECONDS)
            .build()
        return client to request
    }

    suspend fun getVoiceConfig(
        serverId: String,
        endpoint: EndpointDescriptor,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): VoiceConfigResponse = authenticatedGet(
        serverId = serverId,
        endpoint = endpoint,
        path = "/api/audio/voice-config",
        query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
        allowInsecureLan = allowInsecureLan,
    ) { HermesJson.decodeFromString(VoiceConfigResponse.serializer(), it) }

    suspend fun getVoiceLiveStatus(
        serverId: String,
        endpoint: EndpointDescriptor,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): VoiceLiveStatusResponse = authenticatedGet(
        serverId = serverId,
        endpoint = endpoint,
        path = "/api/audio/voice-live/status",
        query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
        allowInsecureLan = allowInsecureLan,
    ) { HermesJson.decodeFromString(VoiceLiveStatusResponse.serializer(), it) }

    suspend fun getProfileConfig(
        serverId: String,
        endpoint: EndpointDescriptor,
        profile: String? = null,
        includeDefaults: Boolean = true,
        allowInsecureLan: Boolean = false,
    ): kotlinx.serialization.json.JsonObject = authenticatedGet(
        serverId = serverId,
        endpoint = endpoint,
        path = "/api/config",
        query = buildList {
            profile?.takeIf { it.isNotBlank() }?.let { add("profile" to it) }
            add("include_defaults" to includeDefaults.toString())
        },
        allowInsecureLan = allowInsecureLan,
    ) { HermesJson.parseToJsonElement(it) as kotlinx.serialization.json.JsonObject }

    suspend fun getEnvVars(
        serverId: String,
        endpoint: EndpointDescriptor,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): kotlinx.serialization.json.JsonObject = authenticatedGet(
        serverId = serverId,
        endpoint = endpoint,
        path = "/api/env",
        query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
        allowInsecureLan = allowInsecureLan,
    ) { HermesJson.parseToJsonElement(it) as kotlinx.serialization.json.JsonObject }

    suspend fun setTtsLease(
        serverId: String,
        endpoint: EndpointDescriptor,
        lease: String,
        active: Boolean,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): AudioLeaseResponse {
        val payload = HermesJson.encodeToString(
            AudioLeaseRequest.serializer(),
            AudioLeaseRequest(lease = lease, active = active),
        )
        return authenticatedPost(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/audio/tts-lease",
            query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
            jsonBody = payload,
            allowInsecureLan = allowInsecureLan,
        ) { HermesJson.decodeFromString(AudioLeaseResponse.serializer(), it) }
    }

    suspend fun setSttLease(
        serverId: String,
        endpoint: EndpointDescriptor,
        lease: String,
        active: Boolean,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): AudioLeaseResponse {
        val payload = HermesJson.encodeToString(
            AudioLeaseRequest.serializer(),
            AudioLeaseRequest(lease = lease, active = active),
        )
        return authenticatedPost(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/audio/stt-lease",
            query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
            jsonBody = payload,
            allowInsecureLan = allowInsecureLan,
        ) { HermesJson.decodeFromString(AudioLeaseResponse.serializer(), it) }
    }

    suspend fun getToolsets(
        serverId: String,
        endpoint: EndpointDescriptor,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): List<ToolsetSummary> = authenticatedGet(
        serverId = serverId,
        endpoint = endpoint,
        path = "/api/tools/toolsets",
        query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
        allowInsecureLan = allowInsecureLan,
    ) { HermesJson.decodeFromString(ListSerializer(ToolsetSummary.serializer()), it) }

    suspend fun toggleToolset(
        serverId: String,
        endpoint: EndpointDescriptor,
        toolsetName: String,
        enabled: Boolean,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ) {
        val encoded = encodePathSegment(toolsetName, "toolsetName")
        val payload = HermesJson.encodeToString(
            ToolsetToggleRequest.serializer(),
            ToolsetToggleRequest(enabled = enabled, profile = profile),
        )
        authenticatedPut(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/tools/toolsets/$encoded",
            query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
            jsonBody = payload,
            allowInsecureLan = allowInsecureLan,
        ) { Unit }
    }

    suspend fun updateProfileConfig(
        serverId: String,
        endpoint: EndpointDescriptor,
        configPatch: kotlinx.serialization.json.JsonObject,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ) {
        val payload = HermesJson.encodeToString(
            ConfigUpdateRequest.serializer(),
            ConfigUpdateRequest(config = configPatch, profile = profile),
        )
        authenticatedPut(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/config",
            query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
            jsonBody = payload,
            allowInsecureLan = allowInsecureLan,
        ) { Unit }
    }

    suspend fun createProfile(
        serverId: String,
        endpoint: EndpointDescriptor,
        request: ProfileCreateRequest,
        allowInsecureLan: Boolean = false,
    ): ProfileCreateResponse {
        val payload = HermesJson.encodeToString(ProfileCreateRequest.serializer(), request)
        return authenticatedPost(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/profiles",
            jsonBody = payload,
            allowInsecureLan = allowInsecureLan,
        ) { HermesJson.decodeFromString(ProfileCreateResponse.serializer(), it) }
    }

    suspend fun registerPush(
        serverId: String,
        endpoint: EndpointDescriptor,
        deviceId: String,
        request: MobilePushRegisterRequest,
        allowInsecureLan: Boolean = false,
    ): MobilePushRegisterResponse {
        require(SAFE_DEVICE_ID_RE.matches(deviceId)) { "Invalid deviceId format: $deviceId" }
        return withAuthenticatedHttpRequest(serverId, endpoint, allowInsecureLan) { client, origin, token ->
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
        return withAuthenticatedHttpRequest(serverId, endpoint, allowInsecureLan) { client, origin, token ->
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
    ): WorkspaceFileListResponse = withAuthenticatedHttpRequest(serverId, endpoint, allowInsecureLan) { client, origin, token ->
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

    suspend fun readWorkspaceFile(
        serverId: String,
        endpoint: EndpointDescriptor,
        path: String,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): WorkspaceFileReadResponse = withAuthenticatedHttpRequest(serverId, endpoint, allowInsecureLan) { client, origin, token ->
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

    /**
     * Downloads raw binary bytes for a host/workspace file referenced by `MEDIA:<path>`.
     *
     * Prefers `/api/fs/download` (profile-scoped, supports SSH workspaces) and falls back to
     * `/api/files/download` on HTTP 404. Always authenticates via the `Authorization: Bearer` header
     * (never query-string `?token=`) and enforces a strict [maxBytes] cap.
     */
    suspend fun downloadHostFile(
        serverId: String,
        endpoint: EndpointDescriptor,
        path: String,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
        maxBytes: Long = 16L * 1024L * 1024L,
    ): DownloadedHostFile = withAuthenticatedHttpRequest(serverId, endpoint, allowInsecureLan) { client, origin, token ->
        val limitMb = (maxBytes / (1024L * 1024L)).coerceAtLeast(1L)

        suspend fun attemptDownload(downloadPath: String, allow404Null: Boolean): DownloadedHostFile? {
            return client.prepareGet {
                url("$origin$downloadPath")
                parameter("path", path)
                if (!profile.isNullOrBlank()) parameter("profile", profile)
                header(HttpHeaders.Authorization, "Bearer $token")
            }.execute { response ->
                ensureNonRedirectAndAuthorized(serverId, response)
                if (allow404Null && response.status.value == 404) {
                    return@execute null
                }
                if (!response.status.isSuccess()) {
                    throw RestApiException(response.status.value, response.bodyAsText())
                }
                val declaredLen = response.headers[HttpHeaders.ContentLength]?.toLongOrNull()
                if (declaredLen != null && declaredLen > maxBytes) {
                    throw IOException("File exceeds $limitMb MB download limit")
                }
                val channel = response.bodyAsChannel()
                val initialCap = declaredLen?.coerceIn(0L, 256L * 1024L)?.toInt() ?: (16 * 1024)
                val out = ByteArrayOutputStream(initialCap)
                val buf = ByteArray(64 * 1024)
                var total = 0L
                try {
                    while (true) {
                        val n = channel.readAvailable(buf, 0, buf.size)
                        if (n < 0) break
                        if (n == 0) continue
                        total += n
                        if (total > maxBytes) {
                            val err = IOException("File exceeds $limitMb MB download limit")
                            channel.cancel(err)
                            throw err
                        }
                        out.write(buf, 0, n)
                    }
                } finally {
                    if (!channel.isClosedForRead) {
                        channel.cancel()
                    }
                }
                val mime = response.headers[HttpHeaders.ContentType]
                    ?.substringBefore(';')
                    ?.trim()
                    ?.takeIf { it.isNotBlank() }
                    ?: "application/octet-stream"
                val name = path.substringAfterLast('/').substringAfterLast('\\').ifBlank { "attachment" }
                DownloadedHostFile(bytes = out.toByteArray(), contentType = mime, fileName = name)
            }
        }

        attemptDownload("/api/fs/download", allow404Null = true)
            ?: attemptDownload("/api/files/download", allow404Null = false)!!
    }

    suspend fun getGitStatus(
        serverId: String,
        endpoint: EndpointDescriptor,
        cwd: String? = null,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): GitStatusResponse = withAuthenticatedHttpRequest(serverId, endpoint, allowInsecureLan) { client, origin, token ->
        val effectivePath = cwd?.trim()?.takeIf { it.isNotBlank() } ?: "."
        val response = client.get {
            url("$origin/api/git/status")
            parameter("path", effectivePath)
            if (!profile.isNullOrBlank()) parameter("profile", profile)
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        ensureNonRedirectAndAuthorized(serverId, response)
        val body = response.bodyAsText()
        if (!response.status.isSuccess()) throw RestApiException(response.status.value, body)
        HermesJson.decodeFromString(GitStatusResponse.serializer(), body)
    }

    suspend fun getGitFileDiff(
        serverId: String,
        endpoint: EndpointDescriptor,
        path: String,
        cwd: String? = null,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): GitFileDiffResponse = withAuthenticatedHttpRequest(serverId, endpoint, allowInsecureLan) { client, origin, token ->
        val effectiveRepo = cwd?.trim()?.takeIf { it.isNotBlank() } ?: "."
        val response = client.get {
            url("$origin/api/git/file-diff")
            parameter("path", effectiveRepo)
            parameter("file", path)
            if (!profile.isNullOrBlank()) parameter("profile", profile)
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        ensureNonRedirectAndAuthorized(serverId, response)
        val body = response.bodyAsText()
        if (!response.status.isSuccess()) throw RestApiException(response.status.value, body)
        HermesJson.decodeFromString(GitFileDiffResponse.serializer(), body)
    }

    // ── Wave 5B Control Plane REST endpoints ────────────────────────────────

    suspend fun getStarmapGraph(
        serverId: String,
        endpoint: EndpointDescriptor,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): StarmapGraphResponse = authenticatedGet(
        serverId = serverId,
        endpoint = endpoint,
        path = "/api/learning/graph",
        query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
        allowInsecureLan = allowInsecureLan,
    ) { HermesJson.decodeFromString(StarmapGraphResponse.serializer(), it) }

    suspend fun getCronJobs(
        serverId: String,
        endpoint: EndpointDescriptor,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): List<CronJobSummary> = authenticatedGet(
        serverId = serverId,
        endpoint = endpoint,
        path = "/api/cron/jobs",
        query = listOf("profile" to (profile?.takeIf { it.isNotBlank() } ?: "all")),
        allowInsecureLan = allowInsecureLan,
    ) { raw ->
        val trimmed = raw.trim()
        if (trimmed.startsWith("[")) {
            HermesJson.decodeFromString(ListSerializer(CronJobSummary.serializer()), trimmed)
        } else {
            val root = HermesJson.parseToJsonElement(trimmed) as? kotlinx.serialization.json.JsonObject
            val arr = root?.get("jobs") ?: root?.get("data")
            if (arr != null) {
                HermesJson.decodeFromJsonElement(ListSerializer(CronJobSummary.serializer()), arr)
            } else {
                emptyList()
            }
        }
    }

    suspend fun triggerCronJobAction(
        serverId: String,
        endpoint: EndpointDescriptor,
        jobId: String,
        action: String, // "pause" | "resume" | "trigger" | "cancel"
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): CronActionResponse {
        require(action in setOf("pause", "resume", "trigger", "cancel")) { "Unsupported cron action: $action" }
        val encodedId = encodePathSegment(jobId, "jobId")
        return authenticatedPost(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/cron/jobs/$encodedId/$action",
            query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
            jsonBody = null,
            allowInsecureLan = allowInsecureLan,
        ) { HermesJson.decodeFromString(CronActionResponse.serializer(), it) }
    }

    suspend fun createCronJob(
        serverId: String,
        endpoint: EndpointDescriptor,
        request: CreateCronJobRequest,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): CronJobSummary {
        val payload = HermesJson.encodeToString(CreateCronJobRequest.serializer(), request)
        return authenticatedPost(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/cron/jobs",
            query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
            jsonBody = payload,
            allowInsecureLan = allowInsecureLan,
        ) { HermesJson.decodeFromString(CronJobSummary.serializer(), it) }
    }

    suspend fun updateCronJob(
        serverId: String,
        endpoint: EndpointDescriptor,
        jobId: String,
        updates: Map<String, kotlinx.serialization.json.JsonElement>,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): CronJobSummary {
        val encodedId = encodePathSegment(jobId, "jobId")
        val payload = HermesJson.encodeToString(
            UpdateCronJobRequest.serializer(),
            UpdateCronJobRequest(updates = updates),
        )
        return authenticatedPut(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/cron/jobs/$encodedId",
            query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
            jsonBody = payload,
            allowInsecureLan = allowInsecureLan,
        ) { HermesJson.decodeFromString(CronJobSummary.serializer(), it) }
    }

    suspend fun deleteCronJob(
        serverId: String,
        endpoint: EndpointDescriptor,
        jobId: String,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ) {
        val encodedId = encodePathSegment(jobId, "jobId")
        authenticatedDelete(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/cron/jobs/$encodedId",
            query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
            allowInsecureLan = allowInsecureLan,
        ) {}
    }

    suspend fun getSkills(
        serverId: String,
        endpoint: EndpointDescriptor,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): List<SkillSummary> = authenticatedGet(
        serverId = serverId,
        endpoint = endpoint,
        path = "/api/skills",
        query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
        allowInsecureLan = allowInsecureLan,
    ) { raw ->
        val trimmed = raw.trim()
        if (trimmed.startsWith("[")) {
            HermesJson.decodeFromString(ListSerializer(SkillSummary.serializer()), trimmed)
        } else {
            val root = HermesJson.parseToJsonElement(trimmed) as? kotlinx.serialization.json.JsonObject
            val arr = root?.get("skills") ?: root?.get("data")
            if (arr != null) {
                HermesJson.decodeFromJsonElement(ListSerializer(SkillSummary.serializer()), arr)
            } else {
                emptyList()
            }
        }
    }

    suspend fun getSkillContent(
        serverId: String,
        endpoint: EndpointDescriptor,
        name: String,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): SkillContentResponse = authenticatedGet(
        serverId = serverId,
        endpoint = endpoint,
        path = "/api/skills/content",
        query = buildList {
            add("name" to name)
            if (!profile.isNullOrBlank()) add("profile" to profile)
        },
        allowInsecureLan = allowInsecureLan,
    ) { HermesJson.decodeFromString(SkillContentResponse.serializer(), it) }

    suspend fun saveSkillContent(
        serverId: String,
        endpoint: EndpointDescriptor,
        name: String,
        content: String,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ) {
        val payload = HermesJson.encodeToString(
            SaveSkillContentRequest.serializer(),
            SaveSkillContentRequest(name = name, content = content),
        )
        authenticatedPut(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/skills/content",
            query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
            jsonBody = payload,
            allowInsecureLan = allowInsecureLan,
        ) {}
    }

    suspend fun searchSkillsHub(
        serverId: String,
        endpoint: EndpointDescriptor,
        query: String,
        limit: Int = 30,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): SkillHubSearchResponse = authenticatedGet(
        serverId = serverId,
        endpoint = endpoint,
        path = "/api/skills/hub/search",
        query = buildList {
            add("q" to query)
            add("limit" to limit.coerceIn(1, 100).toString())
            if (!profile.isNullOrBlank()) add("profile" to profile)
        },
        allowInsecureLan = allowInsecureLan,
    ) { HermesJson.decodeFromString(SkillHubSearchResponse.serializer(), it) }

    suspend fun installHubSkill(
        serverId: String,
        endpoint: EndpointDescriptor,
        identifier: String,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): SkillHubActionResponse {
        val payload = HermesJson.encodeToString(
            SkillHubInstallRequest.serializer(),
            SkillHubInstallRequest(identifier = identifier, profile = profile),
        )
        return authenticatedPost(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/skills/hub/install",
            query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
            jsonBody = payload,
            allowInsecureLan = allowInsecureLan,
        ) { raw ->
            runCatching { HermesJson.decodeFromString(SkillHubActionResponse.serializer(), raw) }
                .getOrDefault(SkillHubActionResponse(ok = true))
        }
    }

    suspend fun getHostLogs(
        serverId: String,
        endpoint: EndpointDescriptor,
        file: String = "agent",
        lines: Int = 200,
        level: String = "ALL",
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): HostLogsResponse = authenticatedGet(
        serverId = serverId,
        endpoint = endpoint,
        path = "/api/logs",
        query = buildList {
            add("file" to file)
            add("lines" to lines.coerceIn(10, 1000).toString())
            add("level" to level)
            add("component" to "all")
            if (!profile.isNullOrBlank()) add("profile" to profile)
        },
        allowInsecureLan = allowInsecureLan,
    ) { raw ->
        runCatching { HermesJson.decodeFromString(HostLogsResponse.serializer(), raw) }
            .getOrElse { HostLogsResponse(lines = raw.lines().filter { l -> l.isNotBlank() }) }
    }

    suspend fun getNextPromptSuggestion(
        serverId: String,
        endpoint: EndpointDescriptor,
        sessionId: String,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): NextPromptStateResponse = authenticatedGet(
        serverId = serverId,
        endpoint = endpoint,
        path = "/api/plugins/$NEXT_PROMPT_PLUGIN_NAME/suggestion",
        query = buildList {
            add("session_id" to sessionId)
            if (!profile.isNullOrBlank()) add("profile" to profile)
        },
        allowInsecureLan = allowInsecureLan,
    ) { HermesJson.decodeFromString(NextPromptStateResponse.serializer(), it) }

    suspend fun dismissNextPromptSuggestion(
        serverId: String,
        endpoint: EndpointDescriptor,
        sessionId: String,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ) {
        authenticatedPost(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/plugins/$NEXT_PROMPT_PLUGIN_NAME/dismiss",
            query = buildList {
                add("session_id" to sessionId)
                if (!profile.isNullOrBlank()) add("profile" to profile)
            },
            jsonBody = null,
            allowInsecureLan = allowInsecureLan,
        ) {}
    }

    suspend fun rescanDashboardPlugins(
        serverId: String,
        endpoint: EndpointDescriptor,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ) {
        authenticatedGet(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/dashboard/plugins/rescan",
            query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
            allowInsecureLan = allowInsecureLan,
        ) {}
    }

    suspend fun toggleSkill(
        serverId: String,
        endpoint: EndpointDescriptor,
        name: String,
        enabled: Boolean,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ) {
        val payload = HermesJson.encodeToString(
            SkillToggleRequest.serializer(),
            SkillToggleRequest(name = name, enabled = enabled, profile = profile),
        )
        authenticatedPut(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/skills/toggle",
            query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
            jsonBody = payload,
            allowInsecureLan = allowInsecureLan,
        ) {}
    }

    suspend fun lockSkill(
        serverId: String,
        endpoint: EndpointDescriptor,
        name: String,
        locked: Boolean,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ) {
        val payload = HermesJson.encodeToString(
            SkillLockRequest.serializer(),
            SkillLockRequest(name = name, locked = locked, profile = profile),
        )
        authenticatedPut(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/skills/lock",
            query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
            jsonBody = payload,
            allowInsecureLan = allowInsecureLan,
        ) {}
    }

    suspend fun getMcpServers(
        serverId: String,
        endpoint: EndpointDescriptor,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): McpServersResponse = authenticatedGet(
        serverId = serverId,
        endpoint = endpoint,
        path = "/api/mcp/servers",
        query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
        allowInsecureLan = allowInsecureLan,
    ) { HermesJson.decodeFromString(McpServersResponse.serializer(), it) }

    suspend fun toggleMcpServer(
        serverId: String,
        endpoint: EndpointDescriptor,
        name: String,
        enabled: Boolean,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ) {
        val encoded = encodePathSegment(name, "name")
        val payload = HermesJson.encodeToString(
            McpEnabledToggleRequest.serializer(),
            McpEnabledToggleRequest(enabled = enabled, profile = profile),
        )
        authenticatedPut(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/mcp/servers/$encoded/enabled",
            query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
            jsonBody = payload,
            allowInsecureLan = allowInsecureLan,
        ) {}
    }

    suspend fun testMcpServer(
        serverId: String,
        endpoint: EndpointDescriptor,
        name: String,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): McpTestResponse {
        val encoded = encodePathSegment(name, "name")
        return authenticatedPost(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/mcp/servers/$encoded/test",
            query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
            jsonBody = null,
            allowInsecureLan = allowInsecureLan,
        ) { HermesJson.decodeFromString(McpTestResponse.serializer(), it) }
    }

    suspend fun getPluginsHub(
        serverId: String,
        endpoint: EndpointDescriptor,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): PluginHubResponse = try {
        authenticatedGet(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/dashboard/plugins/hub",
            query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
            allowInsecureLan = allowInsecureLan,
        ) { HermesJson.decodeFromString(PluginHubResponse.serializer(), it) }
    } catch (hubErr: Exception) {
        // Fallback to `/api/dashboard/plugins` (plain list) if hub is unavailable on this host.
        val list = authenticatedGet(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/dashboard/plugins",
            query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
            allowInsecureLan = allowInsecureLan,
        ) { raw ->
            val trimmed = raw.trim()
            if (trimmed.startsWith("[")) {
                HermesJson.decodeFromString(ListSerializer(com.hermes.android.protocol.model.PluginSummary.serializer()), trimmed)
            } else {
                HermesJson.decodeFromString(PluginHubResponse.serializer(), trimmed).plugins
            }
        }
        PluginHubResponse(plugins = list)
    }

    suspend fun setPluginEnabled(
        serverId: String,
        endpoint: EndpointDescriptor,
        name: String,
        enabled: Boolean,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ) {
        val action = if (enabled) "enable" else "disable"
        val encoded = encodeSlashSeparatedPath(name, "pluginName")
        authenticatedPost(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/dashboard/agent-plugins/$encoded/$action",
            query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
            jsonBody = null,
            allowInsecureLan = allowInsecureLan,
        ) {}
    }

    suspend fun getMemoryStatus(
        serverId: String,
        endpoint: EndpointDescriptor,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): MemoryStatusResponse = authenticatedGet(
        serverId = serverId,
        endpoint = endpoint,
        path = "/api/memory",
        query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
        allowInsecureLan = allowInsecureLan,
    ) { HermesJson.decodeFromString(MemoryStatusResponse.serializer(), it) }

    suspend fun setMemoryProvider(
        serverId: String,
        endpoint: EndpointDescriptor,
        provider: String,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ) {
        val payload = HermesJson.encodeToString(
            MemoryProviderSelectRequest.serializer(),
            MemoryProviderSelectRequest(provider = provider),
        )
        authenticatedPut(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/memory/provider",
            query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
            jsonBody = payload,
            allowInsecureLan = allowInsecureLan,
        ) {}
    }

    suspend fun resetMemory(
        serverId: String,
        endpoint: EndpointDescriptor,
        target: String = "all",
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ) {
        val payload = HermesJson.encodeToString(
            MemoryResetRequest.serializer(),
            MemoryResetRequest(target = target),
        )
        authenticatedPost(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/memory/reset",
            query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
            jsonBody = payload,
            allowInsecureLan = allowInsecureLan,
        ) {}
    }

    suspend fun getMessagingPlatforms(
        serverId: String,
        endpoint: EndpointDescriptor,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): MessagingPlatformsResponse = authenticatedGet(
        serverId = serverId,
        endpoint = endpoint,
        path = "/api/messaging/platforms",
        query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
        allowInsecureLan = allowInsecureLan,
    ) { HermesJson.decodeFromString(MessagingPlatformsResponse.serializer(), it) }

    suspend fun getWebhooks(
        serverId: String,
        endpoint: EndpointDescriptor,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): WebhooksListResponse = authenticatedGet(
        serverId = serverId,
        endpoint = endpoint,
        path = "/api/webhooks",
        query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
        allowInsecureLan = allowInsecureLan,
    ) { HermesJson.decodeFromString(WebhooksListResponse.serializer(), it) }

    suspend fun toggleWebhook(
        serverId: String,
        endpoint: EndpointDescriptor,
        name: String,
        enabled: Boolean,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ) {
        val encoded = encodePathSegment(name, "name")
        val payload = HermesJson.encodeToString(
            WebhookEnabledToggleRequest.serializer(),
            WebhookEnabledToggleRequest(enabled = enabled),
        )
        authenticatedPut(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/webhooks/$encoded/enabled",
            query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
            jsonBody = payload,
            allowInsecureLan = allowInsecureLan,
        ) {}
    }

    suspend fun getUsageAnalytics(
        serverId: String,
        endpoint: EndpointDescriptor,
        days: Int = 30,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): UsageAnalyticsResponse = authenticatedGet(
        serverId = serverId,
        endpoint = endpoint,
        path = "/api/analytics/usage",
        query = buildList {
            add("days" to days.coerceIn(1, 365).toString())
            if (!profile.isNullOrBlank()) add("profile" to profile)
        },
        allowInsecureLan = allowInsecureLan,
    ) { HermesJson.decodeFromString(UsageAnalyticsResponse.serializer(), it) }

    suspend fun getModelInfo(
        serverId: String,
        endpoint: EndpointDescriptor,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): ModelInfoResponse = authenticatedGet(
        serverId = serverId,
        endpoint = endpoint,
        path = "/api/model/info",
        query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
        allowInsecureLan = allowInsecureLan,
    ) { HermesJson.decodeFromString(ModelInfoResponse.serializer(), it) }

    suspend fun getModelOptions(
        serverId: String,
        endpoint: EndpointDescriptor,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): ModelOptionsResponse = authenticatedGet(
        serverId = serverId,
        endpoint = endpoint,
        path = "/api/model/options",
        query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
        allowInsecureLan = allowInsecureLan,
    ) { HermesJson.decodeFromString(ModelOptionsResponse.serializer(), it) }

    suspend fun listSessions(
        serverId: String,
        endpoint: EndpointDescriptor,
        limit: Int = 25,
        profile: String? = null,
        archived: String = "include",
        excludeSources: String? = "cron",
        allowInsecureLan: Boolean = false,
    ): SessionListResponse = authenticatedGet(
        serverId = serverId,
        endpoint = endpoint,
        path = "/api/sessions",
        query = buildList {
            add("limit" to limit.coerceIn(1, 100).toString())
            add("order" to "recent")
            add("archived" to archived)
            if (!excludeSources.isNullOrBlank()) add("exclude_sources" to excludeSources)
            if (!profile.isNullOrBlank()) add("profile" to profile)
        },
        allowInsecureLan = allowInsecureLan,
    ) { HermesJson.decodeFromString(SessionListResponse.serializer(), it) }

    suspend fun listCronRunSessions(
        serverId: String,
        endpoint: EndpointDescriptor,
        limit: Int = 60,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): SessionListResponse {
        val all = listSessions(
            serverId = serverId,
            endpoint = endpoint,
            limit = limit,
            profile = profile,
            archived = "include",
            excludeSources = null,
            allowInsecureLan = allowInsecureLan,
        )
        val cronOnly = all.sessions.filter { row ->
            row.source.equals("cron", ignoreCase = true) ||
                row.source?.startsWith("cron:", ignoreCase = true) == true
        }
        return all.copy(sessions = cronOnly, total = cronOnly.size)
    }

    suspend fun getSessionDetail(
        serverId: String,
        endpoint: EndpointDescriptor,
        sessionId: String,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): SessionDetailResponse {
        val encoded = encodePathSegment(sessionId, "sessionId")
        return authenticatedGet(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/sessions/$encoded",
            query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
            allowInsecureLan = allowInsecureLan,
        ) { HermesJson.decodeFromString(SessionDetailResponse.serializer(), it) }
    }

    suspend fun getSessionMessages(
        serverId: String,
        endpoint: EndpointDescriptor,
        sessionId: String,
        limit: Int = 200,
        offset: Int = 0,
        profile: String? = null,
        order: String = "latest",
        includeCompacted: Boolean = true,
        inlineImages: Boolean = true,
        allowInsecureLan: Boolean = false,
    ): SessionMessagesResponse {
        val encoded = encodePathSegment(sessionId, "sessionId")
        return authenticatedGet(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/sessions/$encoded/messages",
            query = buildList {
                profile?.takeIf { it.isNotBlank() }?.let { add("profile" to it) }
                add("limit" to limit.coerceIn(1, 500).toString())
                if (offset > 0) add("offset" to offset.toString())
                add("order" to order)
                if (includeCompacted) add("include_compacted" to "true")
                if (!inlineImages) add("inline_images" to "false")
            },
            allowInsecureLan = allowInsecureLan,
        ) { HermesJson.decodeFromString(SessionMessagesResponse.serializer(), it) }
    }

    suspend fun getSessionMutationSnapshot(
        serverId: String,
        endpoint: EndpointDescriptor,
        sessionId: String,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): SessionMutationSnapshotResponse {
        val encoded = encodePathSegment(sessionId, "sessionId")
        return authenticatedGet(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/sessions/$encoded/mutation-snapshot",
            query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
            allowInsecureLan = allowInsecureLan,
        ) { HermesJson.decodeFromString(SessionMutationSnapshotResponse.serializer(), it) }
    }

    suspend fun patchSession(
        serverId: String,
        endpoint: EndpointDescriptor,
        sessionId: String,
        patch: SessionPatchRequest,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): SessionDetailResponse {
        val encoded = encodePathSegment(sessionId, "sessionId")
        val payload = HermesJson.encodeToString(SessionPatchRequest.serializer(), patch)
        return authenticatedPatch(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/sessions/$encoded",
            query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
            jsonBody = payload,
            allowInsecureLan = allowInsecureLan,
        ) { HermesJson.decodeFromString(SessionDetailResponse.serializer(), it) }
    }

    suspend fun deleteSession(
        serverId: String,
        endpoint: EndpointDescriptor,
        sessionId: String,
        profile: String? = null,
        requestId: String? = null,
        expectedRevision: Int? = null,
        expectedGeneration: Int? = null,
        allowInsecureLan: Boolean = false,
    ): SessionDeleteResponse {
        val encoded = encodePathSegment(sessionId, "sessionId")
        return authenticatedDelete(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/sessions/$encoded",
            query = buildList {
                profile?.takeIf { it.isNotBlank() }?.let { add("profile" to it) }
                requestId?.takeIf { it.isNotBlank() }?.let { add("request_id" to it) }
                expectedRevision?.let { add("expected_revision" to it.toString()) }
                expectedGeneration?.let { add("expected_generation" to it.toString()) }
            },
            allowInsecureLan = allowInsecureLan,
        ) { HermesJson.decodeFromString(SessionDeleteResponse.serializer(), it) }
    }

    // ── Hermes Kanban Plugin (/api/plugins/kanban/*) ────────────────────────

    suspend fun getKanbanBoards(
        serverId: String,
        endpoint: EndpointDescriptor,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): KanbanBoardsResponse = authenticatedGet(
        serverId = serverId,
        endpoint = endpoint,
        path = "/api/plugins/kanban/boards",
        query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
        allowInsecureLan = allowInsecureLan,
    ) { HermesJson.decodeFromString(KanbanBoardsResponse.serializer(), it) }

    suspend fun getKanbanBoard(
        serverId: String,
        endpoint: EndpointDescriptor,
        boardSlug: String? = null,
        includeArchived: Boolean = false,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): KanbanBoardResponse = authenticatedGet(
        serverId = serverId,
        endpoint = endpoint,
        path = "/api/plugins/kanban/board",
        query = buildList {
            if (!boardSlug.isNullOrBlank()) add("board" to boardSlug)
            if (includeArchived) add("include_archived" to "true")
            if (!profile.isNullOrBlank()) add("profile" to profile)
        },
        allowInsecureLan = allowInsecureLan,
    ) { HermesJson.decodeFromString(KanbanBoardResponse.serializer(), it) }

    suspend fun getKanbanTaskDetail(
        serverId: String,
        endpoint: EndpointDescriptor,
        taskId: String,
        boardSlug: String? = null,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): KanbanTaskDetailResponse {
        val encoded = encodePathSegment(taskId, "taskId")
        return authenticatedGet(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/plugins/kanban/tasks/$encoded",
            query = buildList {
                if (!boardSlug.isNullOrBlank()) add("board" to boardSlug)
                if (!profile.isNullOrBlank()) add("profile" to profile)
            },
            allowInsecureLan = allowInsecureLan,
        ) { HermesJson.decodeFromString(KanbanTaskDetailResponse.serializer(), it) }
    }

    suspend fun createKanbanTask(
        serverId: String,
        endpoint: EndpointDescriptor,
        request: KanbanCreateTaskRequest,
        boardSlug: String? = null,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): KanbanTaskMutationResponse {
        val payload = HermesJson.encodeToString(KanbanCreateTaskRequest.serializer(), request)
        return authenticatedPost(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/plugins/kanban/tasks",
            query = buildList {
                if (!boardSlug.isNullOrBlank()) add("board" to boardSlug)
                if (!profile.isNullOrBlank()) add("profile" to profile)
            },
            jsonBody = payload,
            allowInsecureLan = allowInsecureLan,
        ) { HermesJson.decodeFromString(KanbanTaskMutationResponse.serializer(), it) }
    }

    suspend fun patchKanbanTask(
        serverId: String,
        endpoint: EndpointDescriptor,
        taskId: String,
        patch: KanbanPatchTaskRequest,
        boardSlug: String? = null,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): KanbanTaskMutationResponse {
        val encoded = encodePathSegment(taskId, "taskId")
        val payload = HermesJson.encodeToString(KanbanPatchTaskRequest.serializer(), patch)
        return authenticatedPatch(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/plugins/kanban/tasks/$encoded",
            query = buildList {
                if (!boardSlug.isNullOrBlank()) add("board" to boardSlug)
                if (!profile.isNullOrBlank()) add("profile" to profile)
            },
            jsonBody = payload,
            allowInsecureLan = allowInsecureLan,
        ) { HermesJson.decodeFromString(KanbanTaskMutationResponse.serializer(), it) }
    }

    suspend fun deleteKanbanTask(
        serverId: String,
        endpoint: EndpointDescriptor,
        taskId: String,
        boardSlug: String? = null,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ) {
        val encoded = encodePathSegment(taskId, "taskId")
        authenticatedDelete(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/plugins/kanban/tasks/$encoded",
            query = buildList {
                if (!boardSlug.isNullOrBlank()) add("board" to boardSlug)
                if (!profile.isNullOrBlank()) add("profile" to profile)
            },
            allowInsecureLan = allowInsecureLan,
        ) {}
    }

    suspend fun addKanbanComment(
        serverId: String,
        endpoint: EndpointDescriptor,
        taskId: String,
        body: String,
        boardSlug: String? = null,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ) {
        val encoded = encodePathSegment(taskId, "taskId")
        val payload = HermesJson.encodeToString(KanbanCommentRequest.serializer(), KanbanCommentRequest(body = body))
        authenticatedPost(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/plugins/kanban/tasks/$encoded/comments",
            query = buildList {
                if (!boardSlug.isNullOrBlank()) add("board" to boardSlug)
                if (!profile.isNullOrBlank()) add("profile" to profile)
            },
            jsonBody = payload,
            allowInsecureLan = allowInsecureLan,
        ) {}
    }

    suspend fun reclaimKanbanTask(
        serverId: String,
        endpoint: EndpointDescriptor,
        taskId: String,
        boardSlug: String? = null,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ) {
        val encoded = encodePathSegment(taskId, "taskId")
        authenticatedPost(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/plugins/kanban/tasks/$encoded/reclaim",
            query = buildList {
                if (!boardSlug.isNullOrBlank()) add("board" to boardSlug)
                if (!profile.isNullOrBlank()) add("profile" to profile)
            },
            jsonBody = null,
            allowInsecureLan = allowInsecureLan,
        ) {}
    }

    // ── Priority 3: Profile REST CRUD & SOUL.md ──────────────────────────────────────────────

    suspend fun deleteProfile(
        serverId: String,
        endpoint: EndpointDescriptor,
        name: String,
        allowInsecureLan: Boolean = false,
    ): com.hermes.android.protocol.model.ProfileDeleteResponse {
        val encoded = encodePathSegment(name, "name")
        return authenticatedDelete(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/profiles/$encoded",
            allowInsecureLan = allowInsecureLan,
        ) { HermesJson.decodeFromString(com.hermes.android.protocol.model.ProfileDeleteResponse.serializer(), it) }
    }

    suspend fun getProfileSoul(
        serverId: String,
        endpoint: EndpointDescriptor,
        name: String,
        allowInsecureLan: Boolean = false,
    ): com.hermes.android.protocol.model.ProfileSoulResponse {
        val encoded = encodePathSegment(name, "name")
        return authenticatedGet(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/profiles/$encoded/soul",
            allowInsecureLan = allowInsecureLan,
        ) { HermesJson.decodeFromString(com.hermes.android.protocol.model.ProfileSoulResponse.serializer(), it) }
    }

    suspend fun updateProfileSoul(
        serverId: String,
        endpoint: EndpointDescriptor,
        name: String,
        content: String,
        allowInsecureLan: Boolean = false,
    ) {
        val encoded = encodePathSegment(name, "name")
        val payload = HermesJson.encodeToString(
            com.hermes.android.protocol.model.ProfileSoulUpdateBody.serializer(),
            com.hermes.android.protocol.model.ProfileSoulUpdateBody(content = content),
        )
        authenticatedPut(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/profiles/$encoded/soul",
            jsonBody = payload,
            allowInsecureLan = allowInsecureLan,
        ) {}
    }

    // ── Priority 6: Git Write Ops & Workspace File Mutations ─────────────────────────────────

    suspend fun gitListBranches(
        serverId: String,
        endpoint: EndpointDescriptor,
        path: String? = null,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): com.hermes.android.protocol.model.GitBranchesResponse = authenticatedGet(
        serverId = serverId,
        endpoint = endpoint,
        path = "/api/git/branches",
        query = buildList {
            add("path" to (path?.trim()?.takeIf { it.isNotBlank() } ?: "."))
            if (!profile.isNullOrBlank()) add("profile" to profile)
        },
        allowInsecureLan = allowInsecureLan,
    ) { raw ->
        runCatching {
            HermesJson.decodeFromString(com.hermes.android.protocol.model.GitBranchesResponse.serializer(), raw)
        }.getOrElse {
            val obj = HermesJson.parseToJsonElement(raw) as? kotlinx.serialization.json.JsonObject
            val current = (obj?.get("current") as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
            val list = (obj?.get("branches") as? kotlinx.serialization.json.JsonArray)
                ?.mapNotNull { el ->
                    (el as? kotlinx.serialization.json.JsonPrimitive)?.content
                        ?: ((el as? kotlinx.serialization.json.JsonObject)?.get("name") as? kotlinx.serialization.json.JsonPrimitive)?.content
                }.orEmpty()
            com.hermes.android.protocol.model.GitBranchesResponse(current = current, branches = list)
        }
    }

    suspend fun gitStageFile(
        serverId: String,
        endpoint: EndpointDescriptor,
        file: String,
        repoPath: String? = null,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): com.hermes.android.protocol.model.GitActionResult {
        val effectiveRepo = repoPath?.trim()?.takeIf { it.isNotBlank() } ?: "."
        val payload = HermesJson.encodeToString(
            com.hermes.android.protocol.model.GitFileBody.serializer(),
            com.hermes.android.protocol.model.GitFileBody(path = effectiveRepo, file = file),
        )
        return authenticatedPost(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/git/review/stage",
            query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
            jsonBody = payload,
            allowInsecureLan = allowInsecureLan,
        ) { decodeGitActionResult(it) }
    }

    suspend fun gitUnstageFile(
        serverId: String,
        endpoint: EndpointDescriptor,
        file: String,
        repoPath: String? = null,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): com.hermes.android.protocol.model.GitActionResult {
        val effectiveRepo = repoPath?.trim()?.takeIf { it.isNotBlank() } ?: "."
        val payload = HermesJson.encodeToString(
            com.hermes.android.protocol.model.GitFileBody.serializer(),
            com.hermes.android.protocol.model.GitFileBody(path = effectiveRepo, file = file),
        )
        return authenticatedPost(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/git/review/unstage",
            query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
            jsonBody = payload,
            allowInsecureLan = allowInsecureLan,
        ) { decodeGitActionResult(it) }
    }

    suspend fun gitRevertFile(
        serverId: String,
        endpoint: EndpointDescriptor,
        file: String,
        repoPath: String? = null,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): com.hermes.android.protocol.model.GitActionResult {
        val effectiveRepo = repoPath?.trim()?.takeIf { it.isNotBlank() } ?: "."
        val payload = HermesJson.encodeToString(
            com.hermes.android.protocol.model.GitFileBody.serializer(),
            com.hermes.android.protocol.model.GitFileBody(path = effectiveRepo, file = file),
        )
        return authenticatedPost(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/git/review/revert",
            query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
            jsonBody = payload,
            allowInsecureLan = allowInsecureLan,
        ) { decodeGitActionResult(it) }
    }

    suspend fun gitCommit(
        serverId: String,
        endpoint: EndpointDescriptor,
        message: String,
        push: Boolean = false,
        repoPath: String? = null,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): com.hermes.android.protocol.model.GitActionResult {
        val effectiveRepo = repoPath?.trim()?.takeIf { it.isNotBlank() } ?: "."
        val payload = HermesJson.encodeToString(
            com.hermes.android.protocol.model.GitCommitBody.serializer(),
            com.hermes.android.protocol.model.GitCommitBody(path = effectiveRepo, message = message, push = push),
        )
        return authenticatedPost(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/git/review/commit",
            query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
            jsonBody = payload,
            allowInsecureLan = allowInsecureLan,
        ) { decodeGitActionResult(it) }
    }

    suspend fun gitPush(
        serverId: String,
        endpoint: EndpointDescriptor,
        repoPath: String? = null,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): com.hermes.android.protocol.model.GitActionResult {
        val effectiveRepo = repoPath?.trim()?.takeIf { it.isNotBlank() } ?: "."
        val payload = HermesJson.encodeToString(
            com.hermes.android.protocol.model.GitPathBody.serializer(),
            com.hermes.android.protocol.model.GitPathBody(path = effectiveRepo),
        )
        return authenticatedPost(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/git/review/push",
            query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
            jsonBody = payload,
            allowInsecureLan = allowInsecureLan,
        ) { decodeGitActionResult(it) }
    }

    suspend fun gitCreatePr(
        serverId: String,
        endpoint: EndpointDescriptor,
        repoPath: String? = null,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): com.hermes.android.protocol.model.GitActionResult {
        val effectiveRepo = repoPath?.trim()?.takeIf { it.isNotBlank() } ?: "."
        val payload = HermesJson.encodeToString(
            com.hermes.android.protocol.model.GitPathBody.serializer(),
            com.hermes.android.protocol.model.GitPathBody(path = effectiveRepo),
        )
        return authenticatedPost(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/git/review/create-pr",
            query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
            jsonBody = payload,
            allowInsecureLan = allowInsecureLan,
        ) { decodeGitActionResult(it) }
    }

    suspend fun gitSwitchBranch(
        serverId: String,
        endpoint: EndpointDescriptor,
        branch: String,
        repoPath: String? = null,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): com.hermes.android.protocol.model.GitActionResult {
        val effectiveRepo = repoPath?.trim()?.takeIf { it.isNotBlank() } ?: "."
        val payload = HermesJson.encodeToString(
            com.hermes.android.protocol.model.GitBranchSwitchBody.serializer(),
            com.hermes.android.protocol.model.GitBranchSwitchBody(path = effectiveRepo, branch = branch),
        )
        return authenticatedPost(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/git/branch/switch",
            query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
            jsonBody = payload,
            allowInsecureLan = allowInsecureLan,
        ) { decodeGitActionResult(it) }
    }

    suspend fun writeWorkspaceTextFile(
        serverId: String,
        endpoint: EndpointDescriptor,
        path: String,
        content: String,
        sessionId: String? = null,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): com.hermes.android.protocol.model.FileMutationResult {
        val payload = HermesJson.encodeToString(
            com.hermes.android.protocol.model.FsWriteTextBody.serializer(),
            com.hermes.android.protocol.model.FsWriteTextBody(
                path = path,
                content = content,
                sessionId = sessionId,
            ),
        )
        return authenticatedPost(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/fs/write-text",
            query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
            jsonBody = payload,
            allowInsecureLan = allowInsecureLan,
        ) {
            runCatching {
                HermesJson.decodeFromString(com.hermes.android.protocol.model.FileMutationResult.serializer(), it)
            }.getOrDefault(com.hermes.android.protocol.model.FileMutationResult(ok = true, path = path))
        }
    }

    suspend fun createManagedDirectory(
        serverId: String,
        endpoint: EndpointDescriptor,
        path: String,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): com.hermes.android.protocol.model.FileMutationResult {
        val payload = HermesJson.encodeToString(
            com.hermes.android.protocol.model.ManagedDirectoryCreateBody.serializer(),
            com.hermes.android.protocol.model.ManagedDirectoryCreateBody(path = path),
        )
        return authenticatedPost(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/files/mkdir",
            query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
            jsonBody = payload,
            allowInsecureLan = allowInsecureLan,
        ) {
            runCatching {
                HermesJson.decodeFromString(com.hermes.android.protocol.model.FileMutationResult.serializer(), it)
            }.getOrDefault(com.hermes.android.protocol.model.FileMutationResult(ok = true, path = path))
        }
    }

    suspend fun deleteManagedFile(
        serverId: String,
        endpoint: EndpointDescriptor,
        path: String,
        recursive: Boolean = false,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): com.hermes.android.protocol.model.FileMutationResult {
        val payload = HermesJson.encodeToString(
            com.hermes.android.protocol.model.ManagedFileDeleteBody.serializer(),
            com.hermes.android.protocol.model.ManagedFileDeleteBody(path = path, recursive = recursive),
        )
        return authenticatedDelete(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/files",
            query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
            jsonBody = payload,
            allowInsecureLan = allowInsecureLan,
        ) {
            runCatching {
                HermesJson.decodeFromString(com.hermes.android.protocol.model.FileMutationResult.serializer(), it)
            }.getOrDefault(com.hermes.android.protocol.model.FileMutationResult(ok = true, path = path))
        }
    }

    suspend fun uploadManagedFileStream(
        serverId: String,
        endpoint: EndpointDescriptor,
        targetPath: String,
        fileName: String,
        bytes: ByteArray,
        mimeType: String = "application/octet-stream",
        overwrite: Boolean = true,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): com.hermes.android.protocol.model.FileMutationResult =
        withAuthenticatedHttpRequest(serverId, endpoint, allowInsecureLan, timeoutMs = 120_000L) { client, origin, token ->
            val response = client.post {
                url("$origin/api/files/upload-stream")
                if (!profile.isNullOrBlank()) parameter("profile", profile)
                header(HttpHeaders.Authorization, "Bearer $token")
                setBody(
                    io.ktor.client.request.forms.MultiPartFormDataContent(
                        io.ktor.client.request.forms.formData {
                            append("path", targetPath)
                            append("overwrite", overwrite.toString())
                            append(
                                key = "file",
                                value = bytes,
                                headers = io.ktor.http.Headers.build {
                                    val safeMime = mimeType.replace(Regex("[\\r\\n]"), "").ifBlank { "application/octet-stream" }
                                    val safeName = fileName.replace(Regex("[\\r\\n\"\\\\]"), "_").ifBlank { "upload.bin" }
                                    append(HttpHeaders.ContentType, safeMime)
                                    append(HttpHeaders.ContentDisposition, "filename=\"$safeName\"")
                                },
                            )
                        }
                    )
                )
            }
            ensureNonRedirectAndAuthorized(serverId, response)
            val body = response.bodyAsText()
            if (!response.status.isSuccess()) throw RestApiException(response.status.value, body)
            runCatching {
                HermesJson.decodeFromString(com.hermes.android.protocol.model.FileMutationResult.serializer(), body)
            }.getOrDefault(com.hermes.android.protocol.model.FileMutationResult(ok = true, path = targetPath, size = bytes.size.toLong()))
        }

    // ── Priority 7: Host Config Schema, Raw YAML & Env Editor ────────────────────────────────

    suspend fun getConfigSchema(
        serverId: String,
        endpoint: EndpointDescriptor,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): com.hermes.android.protocol.model.ConfigSchemaResponse = authenticatedGet(
        serverId = serverId,
        endpoint = endpoint,
        path = "/api/config/schema",
        query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
        allowInsecureLan = allowInsecureLan,
    ) { raw ->
        val root = HermesJson.parseToJsonElement(raw) as? kotlinx.serialization.json.JsonObject
            ?: return@authenticatedGet com.hermes.android.protocol.model.ConfigSchemaResponse()
        val categoryOrder = (root["category_order"] as? kotlinx.serialization.json.JsonArray)
            ?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
            .orEmpty()
        val fieldsEl = root["fields"]
        val parsedFields: List<com.hermes.android.protocol.model.ConfigSchemaField> = when (fieldsEl) {
            is kotlinx.serialization.json.JsonArray -> fieldsEl.mapNotNull { item ->
                runCatching {
                    HermesJson.decodeFromJsonElement(com.hermes.android.protocol.model.ConfigSchemaField.serializer(), item)
                }.getOrNull()
            }
            is kotlinx.serialization.json.JsonObject -> fieldsEl.entries.mapNotNull { (fieldKey, item) ->
                val obj = item as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
                runCatching {
                    val decoded = HermesJson.decodeFromJsonElement(
                        com.hermes.android.protocol.model.ConfigSchemaField.serializer(),
                        obj,
                    )
                    if (decoded.key.isBlank() && decoded.path.isBlank()) {
                        decoded.copy(key = fieldKey, path = fieldKey)
                    } else if (decoded.key.isBlank()) {
                        decoded.copy(key = fieldKey)
                    } else {
                        decoded
                    }
                }.getOrNull()
            }
            else -> emptyList()
        }
        com.hermes.android.protocol.model.ConfigSchemaResponse(
            fields = parsedFields,
            categoryOrder = categoryOrder,
        )
    }

    suspend fun getConfig(
        serverId: String,
        endpoint: EndpointDescriptor,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): kotlinx.serialization.json.JsonObject = authenticatedGet(
        serverId = serverId,
        endpoint = endpoint,
        path = "/api/config",
        query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
        allowInsecureLan = allowInsecureLan,
    ) { raw ->
        (HermesJson.parseToJsonElement(raw) as? kotlinx.serialization.json.JsonObject)
            ?: kotlinx.serialization.json.JsonObject(emptyMap())
    }

    suspend fun updateConfig(
        serverId: String,
        endpoint: EndpointDescriptor,
        configPatch: kotlinx.serialization.json.JsonObject,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ) {
        val payload = HermesJson.encodeToString(
            com.hermes.android.protocol.model.ConfigUpdateBody.serializer(),
            com.hermes.android.protocol.model.ConfigUpdateBody(config = configPatch, profile = profile),
        )
        authenticatedPut(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/config",
            query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
            jsonBody = payload,
            allowInsecureLan = allowInsecureLan,
        ) {}
    }

    suspend fun getConfigRaw(
        serverId: String,
        endpoint: EndpointDescriptor,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): com.hermes.android.protocol.model.ConfigRawResponse = authenticatedGet(
        serverId = serverId,
        endpoint = endpoint,
        path = "/api/config/raw",
        query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
        allowInsecureLan = allowInsecureLan,
    ) { HermesJson.decodeFromString(com.hermes.android.protocol.model.ConfigRawResponse.serializer(), it) }

    suspend fun updateConfigRaw(
        serverId: String,
        endpoint: EndpointDescriptor,
        yamlContent: String,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ) {
        val payload = HermesJson.encodeToString(
            com.hermes.android.protocol.model.ConfigRawUpdateBody.serializer(),
            com.hermes.android.protocol.model.ConfigRawUpdateBody(
                yamlText = yamlContent,
                raw = yamlContent,
                content = yamlContent,
                profile = profile,
            ),
        )
        authenticatedPut(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/config/raw",
            query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
            jsonBody = payload,
            allowInsecureLan = allowInsecureLan,
        ) {}
    }

    suspend fun listEnvVars(
        serverId: String,
        endpoint: EndpointDescriptor,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ): List<com.hermes.android.protocol.model.EnvVarRow> = authenticatedGet(
        serverId = serverId,
        endpoint = endpoint,
        path = "/api/env",
        query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
        allowInsecureLan = allowInsecureLan,
    ) { raw ->
        val obj = HermesJson.parseToJsonElement(raw) as? kotlinx.serialization.json.JsonObject
            ?: return@authenticatedGet emptyList()
        obj.entries.mapNotNull { (k, v) ->
            val rowObj = v as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
            runCatching {
                val parsed = HermesJson.decodeFromJsonElement(com.hermes.android.protocol.model.EnvVarRow.serializer(), rowObj)
                if (parsed.key.isBlank()) parsed.copy(key = k) else parsed
            }.getOrNull()
        }
    }

    suspend fun setEnvVar(
        serverId: String,
        endpoint: EndpointDescriptor,
        key: String,
        value: String,
        profile: String? = null,
        providerSetup: Boolean = false,
        allowInsecureLan: Boolean = false,
    ) {
        val payload = HermesJson.encodeToString(
            com.hermes.android.protocol.model.EnvVarUpdateBody.serializer(),
            com.hermes.android.protocol.model.EnvVarUpdateBody(
                key = key,
                value = value,
                profile = profile,
                providerSetup = providerSetup,
            ),
        )
        authenticatedPut(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/env",
            query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
            jsonBody = payload,
            allowInsecureLan = allowInsecureLan,
        ) {}
    }

    suspend fun deleteEnvVar(
        serverId: String,
        endpoint: EndpointDescriptor,
        key: String,
        profile: String? = null,
        allowInsecureLan: Boolean = false,
    ) {
        val payload = HermesJson.encodeToString(
            com.hermes.android.protocol.model.EnvVarDeleteBody.serializer(),
            com.hermes.android.protocol.model.EnvVarDeleteBody(key = key, profile = profile),
        )
        authenticatedDelete(
            serverId = serverId,
            endpoint = endpoint,
            path = "/api/env",
            query = listOfNotNull(profile?.takeIf { it.isNotBlank() }?.let { "profile" to it }),
            jsonBody = payload,
            allowInsecureLan = allowInsecureLan,
        ) {}
    }

    private fun decodeGitActionResult(raw: String): com.hermes.android.protocol.model.GitActionResult =
        runCatching {
            HermesJson.decodeFromString(com.hermes.android.protocol.model.GitActionResult.serializer(), raw)
        }.getOrDefault(com.hermes.android.protocol.model.GitActionResult(ok = true, message = raw.take(200)))

    private suspend fun <T> authenticatedGet(
        serverId: String,
        endpoint: EndpointDescriptor,
        path: String,
        query: List<Pair<String, String>> = emptyList(),
        allowInsecureLan: Boolean = false,
        decode: (String) -> T,
    ): T = withAuthenticatedHttpRequest(serverId, endpoint, allowInsecureLan) { client, origin, token ->
        val response = client.get {
            url("$origin$path")
            for ((k, v) in query) parameter(k, v)
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        ensureNonRedirectAndAuthorized(serverId, response)
        val body = response.bodyAsText()
        if (!response.status.isSuccess()) throw RestApiException(response.status.value, body)
        decode(body)
    }

    private suspend fun <T> authenticatedPost(
        serverId: String,
        endpoint: EndpointDescriptor,
        path: String,
        query: List<Pair<String, String>> = emptyList(),
        jsonBody: String? = null,
        allowInsecureLan: Boolean = false,
        decode: (String) -> T,
    ): T = withAuthenticatedHttpRequest(serverId, endpoint, allowInsecureLan) { client, origin, token ->
        val response = client.post {
            url("$origin$path")
            for ((k, v) in query) parameter(k, v)
            header(HttpHeaders.Authorization, "Bearer $token")
            if (jsonBody != null) {
                contentType(ContentType.Application.Json)
                setBody(jsonBody)
            }
        }
        ensureNonRedirectAndAuthorized(serverId, response)
        val body = response.bodyAsText()
        if (!response.status.isSuccess()) throw RestApiException(response.status.value, body)
        decode(body)
    }

    private suspend fun <T> authenticatedPut(
        serverId: String,
        endpoint: EndpointDescriptor,
        path: String,
        query: List<Pair<String, String>> = emptyList(),
        jsonBody: String,
        allowInsecureLan: Boolean = false,
        decode: (String) -> T,
    ): T = withAuthenticatedHttpRequest(serverId, endpoint, allowInsecureLan) { client, origin, token ->
        val response = client.put {
            url("$origin$path")
            for ((k, v) in query) parameter(k, v)
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody(jsonBody)
        }
        ensureNonRedirectAndAuthorized(serverId, response)
        val body = response.bodyAsText()
        if (!response.status.isSuccess()) throw RestApiException(response.status.value, body)
        decode(body)
    }

    private suspend fun <T> authenticatedPatch(
        serverId: String,
        endpoint: EndpointDescriptor,
        path: String,
        query: List<Pair<String, String>> = emptyList(),
        jsonBody: String,
        allowInsecureLan: Boolean = false,
        decode: (String) -> T,
    ): T = withAuthenticatedHttpRequest(serverId, endpoint, allowInsecureLan) { client, origin, token ->
        val response = client.patch {
            url("$origin$path")
            for ((k, v) in query) parameter(k, v)
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody(jsonBody)
        }
        ensureNonRedirectAndAuthorized(serverId, response)
        val body = response.bodyAsText()
        if (!response.status.isSuccess()) throw RestApiException(response.status.value, body)
        decode(body)
    }

    private suspend fun <T> authenticatedDelete(
        serverId: String,
        endpoint: EndpointDescriptor,
        path: String,
        query: List<Pair<String, String>> = emptyList(),
        jsonBody: String? = null,
        allowInsecureLan: Boolean = false,
        decode: (String) -> T,
    ): T = withAuthenticatedHttpRequest(serverId, endpoint, allowInsecureLan) { client, origin, token ->
        val response = client.delete {
            url("$origin$path")
            for ((k, v) in query) parameter(k, v)
            header(HttpHeaders.Authorization, "Bearer $token")
            if (jsonBody != null) {
                contentType(ContentType.Application.Json)
                setBody(jsonBody)
            }
        }
        ensureNonRedirectAndAuthorized(serverId, response)
        val body = response.bodyAsText()
        if (!response.status.isSuccess()) throw RestApiException(response.status.value, body)
        decode(body)
    }

    private suspend fun <T> withAuthenticatedHttpRequest(
        serverId: String,
        endpoint: EndpointDescriptor,
        allowInsecureLan: Boolean,
        timeoutMs: Long = 30_000L,
        execute: suspend (client: HttpClient, origin: String, bearerToken: String) -> T,
    ): T {
        requireCredential(serverId)
        LanSecurityPolicy.validate(endpoint, allowInsecureLan, allowLoopbackCleartext)
        return withScopedHttpClient(endpoint, allowInsecureLan, timeoutMs = timeoutMs) { client ->
            val origin = cleanOrigin(endpoint.url)
            val (initialToken, refreshedProactively) = resolveUsableBearerToken(
                serverId = serverId,
                client = client,
                origin = origin,
            )
            try {
                execute(client, origin, initialToken)
            } catch (authErr: AuthException.DeviceRevoked) {
                if (refreshedProactively) {
                    throw authErr
                }
                val refreshedToken = tryRefreshAfterUnauthorized(
                    serverId = serverId,
                    client = client,
                    origin = origin,
                    rejectedToken = initialToken,
                    originalError = authErr,
                )
                execute(client, origin, refreshedToken)
            }
        }
    }

    private suspend fun requireCredential(serverId: String): DeviceCredential {
        val cred = credentialStore.getCredential(serverId)
            ?: throw AuthException.MissingCredentials(serverId)
        if (cred.bearerToken.isBlank()) {
            throw AuthException.MissingCredentials(serverId)
        }
        return cred
    }

    private fun needsProactiveRefresh(cred: DeviceCredential): Boolean {
        if (cred.refreshToken.isNullOrBlank()) return false
        val expiresAtMs = cred.accessTokenExpiresAtMs ?: return false
        return clockMs() >= expiresAtMs - REFRESH_SKEW_MS
    }

    private suspend fun resolveUsableBearerToken(
        serverId: String,
        client: HttpClient,
        origin: String,
    ): Pair<String, Boolean> {
        val cred = requireCredential(serverId)
        if (!needsProactiveRefresh(cred)) {
            return cred.bearerToken to false
        }
        val mutex = refreshMutexes.computeIfAbsent(serverId) { Mutex() }
        return mutex.withLock {
            val current = requireCredential(serverId)
            if (!needsProactiveRefresh(current)) {
                return@withLock current.bearerToken to (current.bearerToken != cred.bearerToken)
            }
            val expiresAtMs = current.accessTokenExpiresAtMs
            try {
                performNativeTokenRefreshLocked(
                    serverId = serverId,
                    current = current,
                    client = client,
                    origin = origin,
                ) to true
            } catch (e: AuthException) {
                throw e
            } catch (e: RedirectRefusedException) {
                throw e
            } catch (e: SecurityPolicyException) {
                throw e
            } catch (e: Exception) {
                // If the access token is still before its expiry (only within the skew window),
                // tolerate a transient refresh failure and use the still-valid access token.
                if (expiresAtMs != null && clockMs() < expiresAtMs) {
                    current.bearerToken to false
                } else {
                    throw e
                }
            }
        }
    }

    private suspend fun tryRefreshAfterUnauthorized(
        serverId: String,
        client: HttpClient,
        origin: String,
        rejectedToken: String,
        originalError: AuthException.DeviceRevoked,
    ): String {
        val initial = credentialStore.getCredential(serverId) ?: throw originalError
        if (initial.refreshToken.isNullOrBlank() && initial.bearerToken == rejectedToken) {
            throw originalError
        }
        val mutex = refreshMutexes.computeIfAbsent(serverId) { Mutex() }
        return mutex.withLock {
            val current = credentialStore.getCredential(serverId) ?: throw originalError
            if (current.bearerToken.isNotBlank() && current.bearerToken != rejectedToken) {
                // Another concurrent request already rotated the token; retry once with it.
                return@withLock current.bearerToken
            }
            if (current.refreshToken.isNullOrBlank()) {
                throw originalError
            }
            performNativeTokenRefreshLocked(
                serverId = serverId,
                current = current,
                client = client,
                origin = origin,
            )
        }
    }

    private suspend fun performNativeTokenRefreshLocked(
        serverId: String,
        current: DeviceCredential,
        client: HttpClient,
        origin: String,
    ): String {
        val refreshToken = current.refreshToken?.takeIf { it.isNotBlank() }
            ?: throw AuthException.DeviceRevoked(serverId, "No refresh token available")
        val response = client.post("$origin/auth/native/refresh") {
            contentType(ContentType.Application.Json)
            setBody(
                NativeTokenRefreshRequest(
                    refreshToken = refreshToken,
                    provider = current.authProvider.orEmpty(),
                )
            )
        }
        val status = response.status.value
        if (status in 300..399) {
            throw RedirectRefusedException(status, response.headers[HttpHeaders.Location])
        }
        val body = response.bodyAsText()
        if (status == 401 || status == 400 || status == 404) {
            throw AuthException.DeviceRevoked(
                serverId,
                "HTTP $status during token refresh: ${SecretRedactor.redact(body)}",
            )
        }
        if (!response.status.isSuccess()) {
            // 5xx (e.g., 503 auth provider unreachable) is transient; preserve credentials for retry.
            throw RestApiException(status, body)
        }
        val payload = HermesJson.decodeFromString(NativeTokenExchangeResponse.serializer(), body)
        if (payload.accessToken.isBlank()) {
            throw IOException("Host returned an empty access token during refresh")
        }
        val nextRefreshToken = payload.refreshToken.takeIf { it.isNotBlank() } ?: refreshToken
        val nextExpiresAtMs = resolveAccessTokenExpiresAtMs(
            expiresAt = payload.expiresAt,
            expiresIn = payload.expiresIn,
            nowMs = clockMs(),
        )
        val nextProvider = payload.provider.trim().takeIf { it.isNotBlank() } ?: current.authProvider

        // Persist rotated tokens non-cancellably so a cancelled caller never drops a rotated RT.
        return withContext(NonCancellable) {
            val latest = credentialStore.getCredential(serverId)
                ?: throw AuthException.MissingCredentials(serverId)
            if (latest.bearerToken != current.bearerToken) {
                // A concurrent sign-in replaced the credentials while refresh was in flight; let it win.
                return@withContext latest.bearerToken
            }
            val updated = latest.copy(
                bearerToken = payload.accessToken,
                refreshToken = nextRefreshToken,
                accessTokenExpiresAtMs = nextExpiresAtMs,
                authProvider = nextProvider,
            )
            credentialStore.saveCredential(updated)
            updated.bearerToken
        }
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

    private data class PooledEndpointKey(
        val origin: String,
        val spkiSha256: String?,
        val allowInsecureLan: Boolean,
        val allowLoopbackCleartext: Boolean,
        val transportAuthFingerprint: String?,
    )

    private data class PooledKtorKey(
        val endpointKey: PooledEndpointKey,
        val timeoutMs: Long,
    )

    private val okHttpPool = java.util.concurrent.ConcurrentHashMap<PooledEndpointKey, okhttp3.OkHttpClient>()
    private val ktorPool = java.util.concurrent.ConcurrentHashMap<PooledKtorKey, HttpClient>()

    /**
     * Evicts all pooled HTTP clients so newly added, rotated, or cleared mTLS / Cloudflare Access
     * credentials take effect immediately on the next request.
     */
    fun evictPools() {
        ktorPool.values.forEach { runCatching { it.close() } }
        ktorPool.clear()
        okHttpPool.clear()
    }

    private fun getOrCreatePooledOkHttp(
        endpoint: EndpointDescriptor,
        allowInsecureLan: Boolean,
    ): okhttp3.OkHttpClient {
        val key = PooledEndpointKey(
            origin = cleanOrigin(endpoint.url),
            spkiSha256 = endpoint.spkiSha256,
            allowInsecureLan = allowInsecureLan,
            allowLoopbackCleartext = allowLoopbackCleartext,
            transportAuthFingerprint = HermesOkHttpFactory.transportAuthFingerprint(endpoint),
        )
        return okHttpPool.computeIfAbsent(key) {
            HermesOkHttpFactory.create(
                endpoint = endpoint,
                allowInsecureLan = allowInsecureLan,
                allowLoopbackCleartext = allowLoopbackCleartext,
                connectTimeoutMs = 15_000L,
                readTimeoutMs = 30_000L,
                writeTimeoutMs = 30_000L,
            )
        }
    }

    private fun getOrCreatePooledKtor(
        endpoint: EndpointDescriptor,
        allowInsecureLan: Boolean,
        timeoutMs: Long,
    ): HttpClient {
        val epKey = PooledEndpointKey(
            origin = cleanOrigin(endpoint.url),
            spkiSha256 = endpoint.spkiSha256,
            allowInsecureLan = allowInsecureLan,
            allowLoopbackCleartext = allowLoopbackCleartext,
            transportAuthFingerprint = HermesOkHttpFactory.transportAuthFingerprint(endpoint),
        )
        val ktorKey = PooledKtorKey(epKey, timeoutMs)
        return ktorPool.computeIfAbsent(ktorKey) {
            val baseOkHttp = getOrCreatePooledOkHttp(endpoint, allowInsecureLan)
            val scopedOkHttp = if (timeoutMs == 30_000L) {
                baseOkHttp
            } else {
                baseOkHttp.newBuilder()
                    .connectTimeout(timeoutMs.coerceAtMost(15_000L), java.util.concurrent.TimeUnit.MILLISECONDS)
                    .readTimeout(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                    .writeTimeout(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                    .build()
            }
            HttpClient(OkHttp) {
                expectSuccess = false
                followRedirects = false
                install(ContentNegotiation) {
                    json(HermesJson)
                }
                engine {
                    preconfigured = scopedOkHttp
                }
            }
        }
    }

    fun close() {
        // Do NOT shut down client.dispatcher.executorService: HermesOkHttpFactory shares a single
        // process-wide base dispatcher across REST and WebSocket clients.
        ktorPool.values.forEach { runCatching { it.close() } }
        ktorPool.clear()
        okHttpPool.clear()
    }

    private suspend fun <T> withScopedHttpClient(
        endpoint: EndpointDescriptor,
        allowInsecureLan: Boolean,
        timeoutMs: Long = 30_000L,
        block: suspend (HttpClient) -> T,
    ): T = withContext(Dispatchers.IO) {
        val ktor = getOrCreatePooledKtor(endpoint, allowInsecureLan, timeoutMs)
        block(ktor)
    }

    companion object {
        const val DEFAULT_PAIR_LOCKOUT_SECONDS = 900
        const val REFRESH_SKEW_MS = 5L * 60L * 1000L
        const val NEXT_PROMPT_PLUGIN_NAME = "next-prompt"
        const val NEXT_PROMPT_PLUGIN_REPO = "https://github.com/soymarketing/hermes-plugin-next-prompt"
        const val NEXT_PROMPT_PLUGIN_REF = "c200200d6678dc6b093bab03c2e00a4f5a5043ed"
        private val SAFE_DEVICE_ID_RE = Regex("""^(?:dev|native)_[0-9a-f]{12}$""")

        internal fun resolveAccessTokenExpiresAtMs(
            expiresAt: Double?,
            expiresIn: Int,
            nowMs: Long = System.currentTimeMillis(),
        ): Long? {
            if (expiresAt != null && expiresAt.isFinite() && expiresAt > 0.0) {
                return if (expiresAt > 1e12) expiresAt.toLong() else (expiresAt * 1000.0).toLong()
            }
            if (expiresIn > 0) {
                return nowMs + expiresIn.toLong() * 1000L
            }
            return null
        }

        /**
         * Strict RFC 3986 path-segment encoder (`SEC-H3`). Rejects blank values, dot-segments
         * (`.` / `..`), slashes, backslashes, and NUL bytes, and encodes spaces as `%20`.
         */
        internal fun encodePathSegment(raw: String, fieldName: String = "segment"): String {
            val value = raw.trim()
            if (value.isEmpty() || value == "." || value == ".." ||
                value.contains('/') || value.contains('\\') || value.contains('\u0000')
            ) {
                throw IllegalArgumentException("Invalid path $fieldName")
            }
            return java.net.URLEncoder.encode(value, "UTF-8")
                .replace("+", "%20")
                .replace("%7E", "~")
        }

        /**
         * Encodes a slash-delimited plugin/resource identifier segment-by-segment, rejecting any
         * empty, `.`, `..`, backslash, or NUL segment (`SEC-H3`).
         */
        internal fun encodeSlashSeparatedPath(raw: String, fieldName: String = "path"): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed.startsWith('/') || trimmed.endsWith('/') ||
                trimmed.contains('\\') || trimmed.contains('\u0000')
            ) {
                throw IllegalArgumentException("Invalid path $fieldName")
            }
            return trimmed.split('/').joinToString("/") { seg ->
                encodePathSegment(seg, fieldName)
            }
        }
    }
}
