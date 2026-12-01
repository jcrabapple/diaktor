package com.hermes.android.protocol.security

/**
 * Redacts credentials, tickets, Gemini ephemeral tokens, and user prompt secrets from
 * `toString()`, exception messages, and diagnostic logs (`REDCHECK-P2`).
 */
object SecretRedactor {
    const val REDACTED = "<REDACTED>"

    private val MOBILE_BEARER_REGEX = Regex("""hm_dev_[0-9a-fA-F]{12}_[A-Za-z0-9_-]+""")
    private val GEMINI_EPHEMERAL_TOKEN_REGEX = Regex("""auth_tokens/[A-Za-z0-9._/-]+""")
    private val WS_TICKET_SUBPROTOCOL_REGEX = Regex("""hermes-gateway-ticket\.[A-Za-z0-9._~+/=-]+""")
    private val WS_TICKET_TOKEN_REGEX = Regex("""wstick_[A-Za-z0-9._~+/=-]+""")
    private val BEARER_HEADER_REGEX = Regex("""(?i)\bBearer\s+[A-Za-z0-9._~+/=-]+""")
    private val JSON_SECRET_FIELD_REGEX = Regex(
        """("(?:bearer_token|access_token|refresh_token|pair_code|ticket|token|value|password|secret)"\s*:\s*)"(?:\\.|[^"\\])*""""
    )
    private val QUERY_SECRET_REGEX = Regex(
        """(?i)([?&](?:token|ticket|code|pair_code|bearer_token|key)=)[^&\s"]+"""
    )

    fun redact(input: String?): String {
        if (input.isNullOrEmpty()) return input.orEmpty()
        var out = input
        out = MOBILE_BEARER_REGEX.replace(out, "hm_$REDACTED")
        out = GEMINI_EPHEMERAL_TOKEN_REGEX.replace(out, "auth_tokens/$REDACTED")
        out = WS_TICKET_SUBPROTOCOL_REGEX.replace(out, "hermes-gateway-ticket.$REDACTED")
        out = WS_TICKET_TOKEN_REGEX.replace(out, "wstick_$REDACTED")
        out = BEARER_HEADER_REGEX.replace(out, "Bearer $REDACTED")
        out = JSON_SECRET_FIELD_REGEX.replace(out) { match ->
            "${match.groupValues[1]}\"$REDACTED\""
        }
        out = QUERY_SECRET_REGEX.replace(out) { match ->
            "${match.groupValues[1]}$REDACTED"
        }
        return out
    }
}
