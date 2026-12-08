package com.hermes.android.database.security

import com.hermes.android.database.entity.PendingOutboundActionEntity
import com.hermes.android.database.entity.PendingServerRequestEntity
import com.hermes.android.database.entity.ProfileEntity
import com.hermes.android.database.entity.ServerEndpointEntity
import com.hermes.android.database.entity.ServerEntity
import com.hermes.android.database.entity.SessionEntity
import com.hermes.android.database.entity.TimelineItemEntity

/**
 * Enforces the `:core:database` secret-exclusion boundary (`WAVE2_ANDROID_SPEC.md` §4.2.6, §4.5,
 * `REDCHECK-D1`).
 *
 * Bearer tokens, single-use WS tickets, pair codes, Gemini Live ephemeral tokens (`auth_tokens/...`),
 * and Lane B user prompt values (`sudo`, `secret`, `vault.*`) are strictly volatile or Keystore-only
 * and MUST NEVER be persisted in Room.
 */
object DatabaseSecretGuard {
    const val REDACTED = "<REDACTED>"

    val ALLOWED_PENDING_REQUEST_KINDS: Set<String> = setOf(
        "approval",
        "clarify",
        "connection",
    )

    val FORBIDDEN_SERVER_REQUEST_METHODS: Set<String> = setOf(
        "sudo",
        "secret",
        "display.install.sudo",
        "vault.unlock_prompt",
        "vault.code",
        "vault.save_login",
    )

    private val MOBILE_BEARER_REGEX = Regex("""hm_dev_[0-9a-fA-F]{12}_[A-Za-z0-9_-]+""")
    private val MOBILE_BEARER_PREFIX_REGEX = Regex("""hm_dev_(?!<REDACTED>)""")
    private val GEMINI_EPHEMERAL_TOKEN_REGEX = Regex("""auth_tokens/(?!<REDACTED>)[A-Za-z0-9._/-]+""")
    private val GEMINI_TOKEN_PREFIX_REGEX = Regex("""auth_tokens/(?!<REDACTED>)""")
    private val WS_TICKET_SUBPROTOCOL_REGEX = Regex("""hermes-gateway-ticket\.(?!<REDACTED>)[A-Za-z0-9._~+/=-]+""")
    private val WS_TICKET_TOKEN_REGEX = Regex("""wstick_(?!<REDACTED>)[A-Za-z0-9._~+/=-]+""")
    private val BEARER_HEADER_REGEX = Regex("""(?i)\bBearer\s+(?!<REDACTED>)[A-Za-z0-9._~+/=-]+""")
    private val JSON_CREDENTIAL_KEY_REGEX = Regex(
        """(?i)"(?:bearer_token|pair_code|ws_ticket|ephemeral_token)"\s*:\s*(?!"<REDACTED>")"""
    )
    private val JSON_SECRET_FIELD_REGEX = Regex(
        """("(?:bearer_token|pair_code|ws_ticket|ticket|token|value|password|secret)"\s*:\s*)"(?!<REDACTED>")(?:\\.|[^"\\])*""""
    )
    private val JSON_STRICT_SECRET_FIELD_REGEX = Regex(
        """("(?:bearer_token|pair_code|ws_ticket|ticket|token|password|secret)"\s*:\s*)"(?!<REDACTED>")(?:\\.|[^"\\])*""""
    )
    private val QUERY_SECRET_REGEX = Regex(
        """(?i)([?&](?:token|ticket|code|pair_code|bearer_token|ws_ticket)=)(?!<REDACTED>)[^&\s"]+"""
    )

    private fun isInteractiveUiToolArgs(toolName: String?, argsJson: String?): Boolean {
        if (toolName == "phone_show_ui") return true
        if (toolName == "tool_call" && argsJson != null && argsJson.contains("\"phone_show_ui\"")) return true
        return false
    }

    fun isLaneBRequest(kindOrMethod: String): Boolean {
        val normalized = kindOrMethod.trim().lowercase()
        return normalized in FORBIDDEN_SERVER_REQUEST_METHODS || normalized.startsWith("vault.")
    }

    fun redactSecrets(input: String?): String {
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

    fun redactNullable(input: String?): String? =
        if (input == null) null else redactSecrets(input)

    /**
     * Tool args for A2UI `phone_show_ui` legitimately use `"value"` for data-model updates and
     * form field defaults, while still forbidding every real credential key/token pattern.
     */
    fun redactToolArgs(toolName: String?, input: String?): String? {
        if (input == null) return null
        if (!isInteractiveUiToolArgs(toolName, input)) return redactSecrets(input)
        var out = input
        out = MOBILE_BEARER_REGEX.replace(out, "hm_$REDACTED")
        out = GEMINI_EPHEMERAL_TOKEN_REGEX.replace(out, "auth_tokens/$REDACTED")
        out = WS_TICKET_SUBPROTOCOL_REGEX.replace(out, "hermes-gateway-ticket.$REDACTED")
        out = WS_TICKET_TOKEN_REGEX.replace(out, "wstick_$REDACTED")
        out = BEARER_HEADER_REGEX.replace(out, "Bearer $REDACTED")
        out = JSON_STRICT_SECRET_FIELD_REGEX.replace(out) { match ->
            "${match.groupValues[1]}\"$REDACTED\""
        }
        out = QUERY_SECRET_REGEX.replace(out) { match ->
            "${match.groupValues[1]}$REDACTED"
        }
        return out
    }

    fun requireNoRawSecrets(fieldName: String, value: String?) {
        requireNoRawSecretsInternal(fieldName, value, allowGenericValueKey = false)
    }

    private fun requireNoRawSecretsInToolArgs(toolName: String?, fieldName: String, value: String?) {
        requireNoRawSecretsInternal(
            fieldName = fieldName,
            value = value,
            allowGenericValueKey = isInteractiveUiToolArgs(toolName, value),
        )
    }

    private fun requireNoRawSecretsInternal(
        fieldName: String,
        value: String?,
        allowGenericValueKey: Boolean,
    ) {
        if (value.isNullOrEmpty()) return
        require(!MOBILE_BEARER_PREFIX_REGEX.containsMatchIn(value)) {
            "Refusing to persist mobile bearer token in $fieldName"
        }
        require(!GEMINI_TOKEN_PREFIX_REGEX.containsMatchIn(value)) {
            "Refusing to persist Gemini Live ephemeral token in $fieldName"
        }
        require(!WS_TICKET_SUBPROTOCOL_REGEX.containsMatchIn(value) && !WS_TICKET_TOKEN_REGEX.containsMatchIn(value)) {
            "Refusing to persist WebSocket ticket in $fieldName"
        }
        require(!BEARER_HEADER_REGEX.containsMatchIn(value)) {
            "Refusing to persist Authorization Bearer token in $fieldName"
        }
        require(!JSON_CREDENTIAL_KEY_REGEX.containsMatchIn(value)) {
            "Refusing to persist credential field in $fieldName"
        }
        val secretFieldRegex = if (allowGenericValueKey) JSON_STRICT_SECRET_FIELD_REGEX else JSON_SECRET_FIELD_REGEX
        require(!secretFieldRegex.containsMatchIn(value)) {
            "Refusing to persist unredacted JSON secret field in $fieldName"
        }
        require(!QUERY_SECRET_REGEX.containsMatchIn(value)) {
            "Refusing to persist URL query secret in $fieldName"
        }
    }

    fun validateServer(entity: ServerEntity) {
        require(entity.serverId.isNotBlank()) { "ServerEntity.serverId must not be blank" }
        requireNoRawSecrets("ServerEntity.serverId", entity.serverId)
        requireNoRawSecrets("ServerEntity.serverName", entity.serverName)
        requireNoRawSecrets("ServerEntity.deviceId", entity.deviceId)
        requireNoRawSecrets("ServerEntity.cachedSkinJson", entity.cachedSkinJson)
    }

    fun validateEndpoint(entity: ServerEndpointEntity) {
        require(entity.serverId.isNotBlank()) { "ServerEndpointEntity.serverId must not be blank" }
        require(entity.url.isNotBlank()) { "ServerEndpointEntity.url must not be blank" }
        requireNoRawSecrets("ServerEndpointEntity.url", entity.url)
        requireNoRawSecrets("ServerEndpointEntity.spkiSha256", entity.spkiSha256)
    }

    fun validateProfile(entity: ProfileEntity) {
        require(entity.serverId.isNotBlank()) { "ProfileEntity.serverId must not be blank" }
        require(entity.name.isNotBlank()) { "ProfileEntity.name must not be blank" }
        requireNoRawSecrets("ProfileEntity.description", entity.description)
        requireNoRawSecrets("ProfileEntity.pendingRequestKindsJson", entity.pendingRequestKindsJson)
    }

    fun validateSession(entity: SessionEntity) {
        require(entity.serverId.isNotBlank()) { "SessionEntity.serverId must not be blank" }
        require(entity.profileName.isNotBlank()) { "SessionEntity.profileName must not be blank" }
        require(entity.sessionId.isNotBlank()) { "SessionEntity.sessionId must not be blank" }
        requireNoRawSecrets("SessionEntity.title", entity.title)
        requireNoRawSecrets("SessionEntity.preview", entity.preview)
    }

    fun validateTimelineItem(entity: TimelineItemEntity) {
        require(entity.serverId.isNotBlank()) { "TimelineItemEntity.serverId must not be blank" }
        require(entity.profileName.isNotBlank()) { "TimelineItemEntity.profileName must not be blank" }
        require(entity.sessionId.isNotBlank()) { "TimelineItemEntity.sessionId must not be blank" }
        require(entity.itemId.isNotBlank()) { "TimelineItemEntity.itemId must not be blank" }
        requireNoRawSecrets("TimelineItemEntity.content", entity.content)
        requireNoRawSecrets("TimelineItemEntity.renderedContent", entity.renderedContent)
        requireNoRawSecretsInToolArgs(entity.toolName, "TimelineItemEntity.toolArgsJson", entity.toolArgsJson)
        requireNoRawSecrets("TimelineItemEntity.toolResultSummary", entity.toolResultSummary)
        requireNoRawSecrets("TimelineItemEntity.inlineDiff", entity.inlineDiff)
        requireNoRawSecrets("TimelineItemEntity.displayMetadataJson", entity.displayMetadataJson)
    }

    fun validatePendingServerRequest(entity: PendingServerRequestEntity) {
        require(entity.serverId.isNotBlank()) { "PendingServerRequestEntity.serverId must not be blank" }
        require(entity.requestId.isNotBlank()) { "PendingServerRequestEntity.requestId must not be blank" }
        require(entity.profileName.isNotBlank()) { "PendingServerRequestEntity.profileName must not be blank" }
        require(entity.sessionId.isNotBlank()) { "PendingServerRequestEntity.sessionId must not be blank" }

        val normalizedKind = entity.kind.trim().lowercase()
        val normalizedMethod = entity.method.trim().lowercase()

        require(!isLaneBRequest(normalizedKind) && !isLaneBRequest(normalizedMethod)) {
            "Lane B secret/sudo/vault server requests must never be persisted in Room: kind=${entity.kind}, method=${entity.method}"
        }
        require(normalizedKind in ALLOWED_PENDING_REQUEST_KINDS) {
            "Unsupported PendingServerRequestEntity.kind '${entity.kind}'; expected one of $ALLOWED_PENDING_REQUEST_KINDS"
        }

        val payload = entity.payloadJson
        require(
            !payload.contains("bearer_token", ignoreCase = true) &&
                !payload.contains("pair_code", ignoreCase = true) &&
                !payload.contains("ws_ticket", ignoreCase = true) &&
                !payload.contains("auth_tokens/", ignoreCase = true) &&
                !payload.contains("hm_dev_", ignoreCase = true) &&
                !payload.contains("wstick_", ignoreCase = true) &&
                !payload.contains("hermes-gateway-ticket.", ignoreCase = true)
        ) {
            "Refusing to persist PendingServerRequestEntity containing secret/token markers"
        }
        requireNoRawSecrets("PendingServerRequestEntity.payloadJson", payload)
    }

    fun validateOutboundAction(entity: PendingOutboundActionEntity) {
        require(entity.idempotencyKey.isNotBlank()) { "PendingOutboundActionEntity.idempotencyKey must not be blank" }
        require(entity.serverId.isNotBlank()) { "PendingOutboundActionEntity.serverId must not be blank" }
        require(entity.profileName.isNotBlank()) { "PendingOutboundActionEntity.profileName must not be blank" }
        require(entity.sessionId.isNotBlank()) { "PendingOutboundActionEntity.sessionId must not be blank" }
        require(!isLaneBRequest(entity.actionType)) {
            "Lane B secret/sudo/vault responses must never be queued in PendingOutboundActionEntity: ${entity.actionType}"
        }
        requireNoRawSecrets("PendingOutboundActionEntity.payloadJson", entity.payloadJson)
    }
}
