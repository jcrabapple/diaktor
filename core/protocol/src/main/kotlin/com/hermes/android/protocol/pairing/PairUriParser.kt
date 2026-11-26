package com.hermes.android.protocol.pairing

import com.hermes.android.protocol.HermesJson
import com.hermes.android.protocol.model.EndpointDescriptor
import com.hermes.android.protocol.model.EndpointKind
import com.hermes.android.protocol.security.LanSecurityPolicy
import com.hermes.android.protocol.security.SecretRedactor
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Base64
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer

class PairUriParseException(rawMessage: String) : IllegalArgumentException(SecretRedactor.redact(rawMessage))

data class ParsedPairUri(
    val version: String,
    val primaryUrl: String,
    val pairCode: String,
    val serverId: String,
    val serverName: String,
    val profileScope: String,
    val spkiSha256: String? = null,
    val fallbackUrls: List<String> = emptyList(),
    val endpoints: List<EndpointDescriptor>,
) {
    override fun toString(): String =
        "ParsedPairUri(version=$version, primaryUrl=$primaryUrl, pairCode=${SecretRedactor.REDACTED}, " +
            "serverId=$serverId, serverName=$serverName, profileScope=$profileScope, " +
            "spkiSha256=$spkiSha256, fallbackUrls=$fallbackUrls, endpoints=$endpoints)"
}

/**
 * Parses `hermes://pair?v=1&...` QR URIs emitted by `hermes mobile pair` (`mobile_tokens.py::build_pair_uri`).
 *
 * Security invariant: never expects or accepts a bearer token or embedded URL credentials in a QR URI.
 */
object PairUriParser {
    private val FORBIDDEN_QUERY_KEYS = setOf(
        "token",
        "bearer",
        "bearer_token",
        "access_token",
        "ticket",
        "ws_ticket",
    )

    fun parse(rawUri: String): ParsedPairUri {
        val trimmed = rawUri.trim()
        if (trimmed.isEmpty()) {
            throw PairUriParseException("Empty pairing URI")
        }
        val uri = try {
            URI(trimmed)
        } catch (e: Exception) {
            throw PairUriParseException("Malformed pairing URI: ${e.message}")
        }

        if (!uri.scheme.equals("hermes", ignoreCase = true) || !uri.host.equals("pair", ignoreCase = true)) {
            throw PairUriParseException("Expected hermes://pair URI")
        }
        if (!uri.userInfo.isNullOrEmpty()) {
            throw PairUriParseException("Credentials in pairing URI authority are forbidden")
        }

        val queryParams = parseRawQuery(uri.rawQuery.orEmpty())
        for (forbidden in FORBIDDEN_QUERY_KEYS) {
            if (forbidden in queryParams) {
                throw PairUriParseException("Pairing URI must never carry '$forbidden'")
            }
        }

        val version = queryParams["v"]?.trim().orEmpty()
        if (version != "1") {
            throw PairUriParseException("Unsupported pairing URI version: '$version'")
        }

        val primaryUrl = validateHttpEndpointUrl(
            queryParams["url"]?.trim().orEmpty(),
            fieldName = "url",
        )
        val rawCode = queryParams["code"]?.trim().orEmpty()
        if (rawCode.isEmpty() || rawCode.length > 64) {
            throw PairUriParseException("Missing or invalid pair code in pairing URI")
        }
        if (rawCode.startsWith("hm_dev_", ignoreCase = true)) {
            throw PairUriParseException("Bearer token detected where short pair code is required")
        }

        val serverId = queryParams["server_id"]?.trim().orEmpty()
        if (serverId.isEmpty()) {
            throw PairUriParseException("Missing server_id in pairing URI")
        }

        val serverName = queryParams["name"]?.trim()?.takeIf { it.isNotEmpty() } ?: "Hermes"
        val profileScope = queryParams["scope"]?.trim()?.takeIf { it.isNotEmpty() } ?: "host"
        val spkiSha256 = queryParams["spki"]?.trim()?.takeIf { it.isNotEmpty() }

        val encodedAlts = queryParams["e"]?.trim() ?: queryParams["endpoints"]?.trim()
        val fallbackUrls = if (!encodedAlts.isNullOrEmpty()) {
            decodeFallbackEndpoints(encodedAlts)
        } else {
            emptyList()
        }

        val seenUrls = LinkedHashSet<String>()
        val descriptors = ArrayList<EndpointDescriptor>(1 + fallbackUrls.size)

        seenUrls.add(primaryUrl)
        descriptors.add(
            EndpointDescriptor(
                url = primaryUrl,
                kind = classifyEndpointUrl(primaryUrl),
                spkiSha256 = spkiSha256?.takeIf { primaryUrl.startsWith("https://", ignoreCase = true) },
            )
        )
        for (alt in fallbackUrls) {
            val cleaned = validateHttpEndpointUrl(alt, fieldName = "e")
            if (seenUrls.add(cleaned)) {
                descriptors.add(
                    EndpointDescriptor(
                        url = cleaned,
                        kind = classifyEndpointUrl(cleaned),
                        spkiSha256 = spkiSha256?.takeIf { cleaned.startsWith("https://", ignoreCase = true) },
                    )
                )
            }
        }

        return ParsedPairUri(
            version = version,
            primaryUrl = primaryUrl,
            pairCode = rawCode,
            serverId = serverId,
            serverName = serverName,
            profileScope = profileScope,
            spkiSha256 = spkiSha256,
            fallbackUrls = descriptors.drop(1).map { it.url },
            endpoints = descriptors,
        )
    }

    fun classifyEndpointUrl(url: String): EndpointKind {
        val host = try {
            URI(url).host.orEmpty().removeSurrounding("[", "]").lowercase()
        } catch (_: Exception) {
            ""
        }
        return when {
            host.endsWith(".ts.net") || LanSecurityPolicy.isCgnatTailscaleLiteral(host) -> EndpointKind.TAILSCALE
            LanSecurityPolicy.isRfc1918Literal(host) ||
                LanSecurityPolicy.isLoopbackLiteralOrLocalhost(host) ||
                host.endsWith(".local") ||
                host.endsWith(".lan") ||
                (!host.contains(".") && host.isNotEmpty()) -> EndpointKind.LAN
            else -> EndpointKind.PUBLIC
        }
    }

    private fun parseRawQuery(rawQuery: String): Map<String, String> {
        if (rawQuery.isBlank()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (part in rawQuery.split('&')) {
            if (part.isEmpty()) continue
            val eqIdx = part.indexOf('=')
            val rawKey = if (eqIdx >= 0) part.substring(0, eqIdx) else part
            val rawVal = if (eqIdx >= 0) part.substring(eqIdx + 1) else ""
            // Note: URLDecoder treats '+' as space, matching standard form/query encoding;
            // Python build_pair_uri uses urllib.parse.quote (%20), which also decodes cleanly.
            val key = URLDecoder.decode(rawKey, StandardCharsets.UTF_8).lowercase()
            val value = URLDecoder.decode(rawVal.replace("+", "%2B"), StandardCharsets.UTF_8)
            out[key] = value
        }
        return out
    }

    private fun decodeFallbackEndpoints(encoded: String): List<String> {
        return try {
            val padded = encoded + "=".repeat((4 - encoded.length % 4) % 4)
            val jsonBytes = Base64.getUrlDecoder().decode(padded)
            val jsonText = String(jsonBytes, StandardCharsets.UTF_8)
            HermesJson.decodeFromString(ListSerializer(String.serializer()), jsonText)
        } catch (e: Exception) {
            throw PairUriParseException("Invalid base64url fallback endpoints parameter: ${e.message}")
        }
    }

    private fun validateHttpEndpointUrl(rawUrl: String, fieldName: String): String {
        if (rawUrl.isEmpty()) {
            throw PairUriParseException("Missing $fieldName in pairing URI")
        }
        val parsed = try {
            URI(rawUrl)
        } catch (e: Exception) {
            throw PairUriParseException("Invalid $fieldName URL: ${e.message}")
        }
        val scheme = parsed.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") {
            throw PairUriParseException("$fieldName must use http:// or https://")
        }
        if (parsed.host.isNullOrBlank()) {
            throw PairUriParseException("$fieldName is missing hostname")
        }
        if (!parsed.userInfo.isNullOrEmpty() || !parsed.rawQuery.isNullOrEmpty() || !parsed.rawFragment.isNullOrEmpty()) {
            throw PairUriParseException("$fieldName must not contain credentials, query parameters, or fragments")
        }
        return rawUrl.trimEnd('/')
    }
}
