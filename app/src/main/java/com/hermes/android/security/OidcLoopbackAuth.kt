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
import kotlinx.coroutines.withContext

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
        val base = hostOrigin.trim().trimEnd('/')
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
                val k = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
                val v = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
                k to v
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
        val extras = android.os.Bundle().apply {
            putBinder("android.support.customtabs.extra.SESSION", null)
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(authorizeUrl)).apply {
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
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        server.soTimeout = timeoutMs.toInt().coerceIn(1_000, 300_000)
        try {
            val redirectUri = "http://127.0.0.1:${server.localPort}/callback"
            onRedirectReady(redirectUri)
            val socket = server.accept()
            socket.use { client ->
                val reader = BufferedReader(InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8))
                val requestLine = reader.readLine().orEmpty()
                val parsed = parseCallbackQuery(requestLine)
                val html = if (parsed.error.isNullOrBlank() && !parsed.code.isNullOrBlank()) {
                    "<!doctype html><html><body style=\"font-family:sans-serif;padding:24px\"><h2>Signed in to Diaktor</h2><p>You may return to the app.</p></body></html>"
                } else {
                    "<!doctype html><html><body style=\"font-family:sans-serif;padding:24px\"><h2>Sign-in did not complete</h2><p>${parsed.error ?: "No code received"}</p></body></html>"
                }
                val resp = buildString {
                    append("HTTP/1.1 200 OK\r\n")
                    append("Content-Type: text/html; charset=utf-8\r\n")
                    append("Connection: close\r\n")
                    append("Content-Length: ").append(html.toByteArray(StandardCharsets.UTF_8).size).append("\r\n\r\n")
                    append(html)
                }
                client.getOutputStream().write(resp.toByteArray(StandardCharsets.UTF_8))
                client.getOutputStream().flush()
                parsed
            }
        } finally {
            runCatching { server.close() }
        }
    }

    private fun base64Url(bytes: ByteArray): String =
        Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
}
