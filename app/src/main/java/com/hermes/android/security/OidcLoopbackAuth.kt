package com.hermes.android.security

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Priority 9: RFC 8252 Native App OAuth/OIDC PKCE + loopback IP literal redirect listener
 * (`http://127.0.0.1:<port>/callback`) for SSO/OIDC Hermes gateways and "Continue with Nous",
 * plus Hermes Cloud discovery presets.
 */
object OidcLoopbackAuth {

    data class PkceSession(
        val codeVerifier: String,
        val codeChallenge: String,
        val state: String,
    )

    data class LoopbackCallbackResult(
        val code: String?,
        val state: String?,
        val error: String?,
    )

    data class CloudEndpointPreset(
        val id: String,
        val label: String,
        val url: String,
        val description: String,
    )

    val HERMES_CLOUD_PRESETS: List<CloudEndpointPreset> = listOf(
        CloudEndpointPreset(
            id = "nous-cloud",
            label = "Hermes Cloud (Nous)",
            url = "https://hermes.nousresearch.com",
            description = "Sign in with your Nous account via browser PKCE",
        ),
    )

    fun generatePkceSession(rng: SecureRandom = SecureRandom()): PkceSession {
        val verifierBytes = ByteArray(32).also { rng.nextBytes(it) }
        val stateBytes = ByteArray(16).also { rng.nextBytes(it) }
        val verifier = base64Url(verifierBytes)
        val challenge = base64Url(
            MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(StandardCharsets.US_ASCII))
        )
        return PkceSession(
            codeVerifier = verifier,
            codeChallenge = challenge,
            state = base64Url(stateBytes),
        )
    }

    fun buildAuthorizeUrl(
        hostOrigin: String,
        redirectUri: String,
        pkce: PkceSession,
        clientId: String = "diaktor-android",
        providerHint: String? = null,
    ): String {
        val parsed = hostOrigin.trim().trimEnd('/').toHttpUrlOrNull()
            ?: throw IllegalArgumentException("Invalid host origin URL")
        require(parsed.scheme.equals("https", ignoreCase = true) || parsed.scheme.equals("http", ignoreCase = true)) {
            "Authorize URL must use http or https"
        }
        val base = parsed.toString().trimEnd('/')
        val params = buildList {
            add("response_type" to "code")
            add("client_id" to clientId)
            add("redirect_uri" to redirectUri)
            add("code_challenge" to pkce.codeChallenge)
            add("code_challenge_method" to "S256")
            add("state" to pkce.state)
            if (!providerHint.isNullOrBlank()) add("provider" to providerHint)
        }
        val query = params.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }
        return "$base/auth/native/authorize?$query"
    }

    fun parseCallbackQuery(rawRequestLine: String): LoopbackCallbackResult {
        val path = rawRequestLine.split(' ').getOrNull(1).orEmpty()
        val query = path.substringAfter('?', missingDelimiterValue = "")
        if (query.isEmpty()) return LoopbackCallbackResult(code = null, state = null, error = "missing_query")
        val map = query.split('&').mapNotNull { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) null else {
                val k = runCatching { URLDecoder.decode(pair.substring(0, idx), "UTF-8") }.getOrNull()
                val v = runCatching { URLDecoder.decode(pair.substring(idx + 1), "UTF-8") }.getOrNull()
                if (k != null && v != null) k to v else null
            }
        }.toMap()
        return LoopbackCallbackResult(
            code = map["code"],
            state = map["state"],
            error = map["error"],
        )
    }

    /**
     * Launches the authorize URL in an Android Custom Tab (if a browser supporting Custom Tabs
     * is available via standard `EXTRA_SESSION` intent extras — zero Play Services/BrowserX
     * dependency required) or standard system browser.
     */
    fun launchCustomTab(context: Context, authorizeUrl: String): Boolean = runCatching {
        val parsed = authorizeUrl.toHttpUrlOrNull() ?: return false
        if (!parsed.scheme.equals("https", ignoreCase = true) && !parsed.scheme.equals("http", ignoreCase = true)) {
            return false
        }
        val extras = android.os.Bundle().apply {
            putBinder("android.support.customtabs.extra.SESSION", null)
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(parsed.toString())).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtras(extras)
            putExtra("android.support.customtabs.extra.TITLE_VISIBILITY", 1)
        }
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    /**
     * Binds an ephemeral loopback TCP socket strictly on `127.0.0.1` (RFC 8252 §7.3), launches
     * [onRedirectReady] with `http://127.0.0.1:<port>/callback`, and awaits one HTTP callback.
     */
    suspend fun awaitLoopbackCallback(
        timeoutMs: Long = 120_000L,
        onRedirectReady: (redirectUri: String) -> Unit,
    ): LoopbackCallbackResult = withContext(Dispatchers.IO) {
        val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val totalTimeoutMs = timeoutMs.coerceIn(1_000L, 300_000L)
        val deadlineMs = System.currentTimeMillis() + totalTimeoutMs
        val cancelHandle = coroutineContext.job.invokeOnCompletion {
            runCatching { server.close() }
        }
        try {
            val redirectUri = "http://127.0.0.1:${server.localPort}/callback"
            onRedirectReady(redirectUri)
            while (true) {
                val remaining = (deadlineMs - System.currentTimeMillis()).toInt()
                if (remaining <= 0) {
                    throw java.net.SocketTimeoutException("Timed out waiting for sign-in callback")
                }
                server.soTimeout = remaining
                val socket = server.accept()
                val callbackResult = socket.use { client ->
                    client.soTimeout = 5_000
                    val reader = BufferedReader(InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8))
                    val requestLine = runCatching { reader.readLine() }.getOrNull().orEmpty()
                    if (requestLine.isBlank()) {
                        // Browser speculative preconnect closed without sending an HTTP request.
                        return@use null
                    }
                    // Drain headers so the browser does not receive a TCP RST before reading our HTML response.
                    var headerCount = 0
                    while (headerCount < 64) {
                        val header = runCatching { reader.readLine() }.getOrNull() ?: break
                        if (header.isEmpty()) break
                        headerCount++
                    }
                    val requestPath = requestLine.split(' ').getOrNull(1).orEmpty().substringBefore('?')
                    if (requestPath != "/callback") {
                        val notFound = "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                        runCatching {
                            client.getOutputStream().write(notFound.toByteArray(StandardCharsets.UTF_8))
                            client.getOutputStream().flush()
                        }
                        return@use null
                    }
                    val parsed = parseCallbackQuery(requestLine)
                    val safeError = htmlEscape(parsed.error ?: "No code received")
                    val html = if (parsed.error.isNullOrBlank() && !parsed.code.isNullOrBlank()) {
                        "<!doctype html><html><body style=\"font-family:sans-serif;padding:24px\"><h2>Signed in to Diaktor</h2><p>You may return to the app.</p></body></html>"
                    } else {
                        "<!doctype html><html><body style=\"font-family:sans-serif;padding:24px\"><h2>Sign-in did not complete</h2><p>$safeError</p></body></html>"
                    }
                    val bodyBytes = html.toByteArray(StandardCharsets.UTF_8)
                    val resp = buildString {
                        append("HTTP/1.1 200 OK\r\n")
                        append("Content-Type: text/html; charset=utf-8\r\n")
                        append("Content-Security-Policy: default-src 'none'; style-src 'unsafe-inline'\r\n")
                        append("X-Content-Type-Options: nosniff\r\n")
                        append("Cache-Control: no-store\r\n")
                        append("Connection: close\r\n")
                        append("Content-Length: ").append(bodyBytes.size).append("\r\n\r\n")
                    }
                    client.getOutputStream().write(resp.toByteArray(StandardCharsets.UTF_8))
                    client.getOutputStream().write(bodyBytes)
                    client.getOutputStream().flush()
                    parsed
                }
                if (callbackResult != null) return@withContext callbackResult
            }
            @Suppress("UNREACHABLE_CODE")
            LoopbackCallbackResult(code = null, state = null, error = "cancelled")
        } finally {
            cancelHandle.dispose()
            runCatching { server.close() }
        }
    }

    private fun htmlEscape(raw: String): String = buildString(raw.length) {
        for (ch in raw) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                else -> append(ch)
            }
        }
    }

    private fun base64Url(bytes: ByteArray): String =
        Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
}
