package com.hermes.android.protocol.model

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/**
 * How a saved login's account identifier is labeled in the Hermes gateway vault (`identifier_type`).
 */
enum class LoginIdentifier(val wire: String, val label: String) {
    EMAIL("email", "Email"),
    USERNAME("username", "Username"),
    PHONE("phone", "Phone"),
    ;

    companion object {
        fun fromWire(wire: String?): LoginIdentifier? =
            entries.firstOrNull { it.wire.equals(wire, ignoreCase = true) }
    }
}

/**
 * A saved login returned by `vault.list` (`tui_gateway/methods_vault.py`).
 *
 * Security invariant: passwords and TOTP secrets are write-only; `vault.list` never returns them,
 * and this model never stores them.
 */
data class VaultLogin(
    val id: String,
    val label: String,
    val origin: String?,
    val identifier: String? = null,
    val identifierType: LoginIdentifier? = null,
    val hasOtp: Boolean = false,
    val backend: String = VaultOrigin.LOCAL_BACKEND,
) {
    val removable: Boolean
        get() = backend == VaultOrigin.LOCAL_BACKEND
}

/**
 * Origin parsing and wire-response helpers for the gateway credential vault (`vault.*`).
 */
object VaultOrigin {
    const val LOCAL_BACKEND = "local"
    const val VAULT_ERROR_CODE = 5095

    /**
     * Normalizes user-typed site input into the canonical `scheme://host[:port]` origin key used
     * by Hermes's vault. Bare hosts default to `https://`; paths, queries, fragments, default
     * ports, and inline `user:pass@` userinfo are stripped. Returns `null` if invalid.
     */
    fun origin(site: String): String? {
        val text = site.trim()
        if (text.isEmpty() || text.any { it.isWhitespace() }) return null
        val delim = text.indexOfAny(charArrayOf('/', '?', '#')).let { if (it < 0) text.length else it }
        val schemeSep = text.indexOf("://").takeIf { it in 0 until delim }
        val scheme = if (schemeSep != null) text.substring(0, schemeSep).lowercase() else "https"
        if (scheme != "https" && scheme != "http") return null
        val afterScheme = if (schemeSep != null) text.substring(schemeSep + 3) else text
        val authority = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        val hostPort = authority.substringAfterLast('@')
        val (host, port) = if (hostPort.startsWith("[")) {
            val close = hostPort.indexOf(']').takeIf { it > 1 } ?: return null
            val inside = hostPort.substring(1, close)
            if (':' !in inside || inside.any { !(it.isDigit() || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '.') }) {
                return null
            }
            val rest = hostPort.substring(close + 1)
            val portPart = when {
                rest.isEmpty() -> null
                rest.startsWith(':') -> rest.substring(1)
                else -> return null
            }
            hostPort.substring(0, close + 1) to portPart
        } else {
            hostPort.substringBefore(':') to (if (':' in hostPort) hostPort.substringAfter(':') else null)
        }
        if (host.isEmpty() || host.startsWith('.') || host.startsWith('-')) return null
        if (!host.startsWith("[") && host.any { !(it.isLetterOrDigit() || it == '.' || it == '-') }) return null
        val number = port?.let { it.toIntOrNull()?.takeIf { n -> n in 1..65535 } ?: return null }
        val defaultPort = if (scheme == "https") 443 else 80
        return "$scheme://${host.lowercase()}" + (number?.takeIf { it != defaultPort }?.let { ":$it" } ?: "")
    }

    /** Host portion of an origin, used as the default label when none is typed. */
    fun host(origin: String): String =
        origin.substringAfter("://").substringBefore('/').let {
            if (it.startsWith("[")) it.substringBefore(']') + "]" else it.substringBefore(':')
        }

    /** Host plus any non-default port of [origin], displayed beneath a login's label. */
    fun site(origin: String): String =
        origin.substringAfter("://").substringBefore('/')

    /** Flattens CRLF / LF line breaks so labels stay single-line in list rows and dialogs. */
    fun singleLineLabel(raw: String): String =
        raw.replace(Regex("\\s+"), " ").trim()

    /**
     * Parses `vault.list` RPC replies, retaining only `kind == "login"` entries with non-empty ids.
     */
    fun parseLogins(reply: JsonElement?): List<VaultLogin> {
        val items = (reply as? JsonObject)?.get("items") as? JsonArray ?: return emptyList()
        return items.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            if (obj.stringOrNull("kind") != "login") return@mapNotNull null
            val id = obj.stringOrNull("id")?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val origin = obj.stringOrNull("origin")?.takeIf { it.isNotBlank() }
            val labelRaw = obj.stringOrNull("label")?.takeIf { it.isNotBlank() } ?: origin?.let(::host) ?: id
            VaultLogin(
                id = id,
                label = singleLineLabel(labelRaw),
                origin = origin,
                identifier = obj.stringOrNull("identifier")?.takeIf { it.isNotBlank() },
                identifierType = LoginIdentifier.fromWire(obj.stringOrNull("identifier_type")),
                hasOtp = obj.booleanOrNull("has_otp") == true,
                backend = obj.stringOrNull("backend")?.takeIf { it.isNotBlank() } ?: LOCAL_BACKEND,
            )
        }
    }

    private fun JsonObject.stringOrNull(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

    private fun JsonObject.booleanOrNull(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.booleanOrNull
}
