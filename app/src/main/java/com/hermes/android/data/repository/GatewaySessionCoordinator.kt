package com.hermes.android.data.repository

import com.hermes.android.database.HermesDatabaseStore
import com.hermes.android.database.SessionKey
import com.hermes.android.database.entity.PendingServerRequestEntity
import com.hermes.android.database.entity.ProfileEntity
import com.hermes.android.database.entity.ServerEntity
import com.hermes.android.database.entity.SessionEntity
import com.hermes.android.database.entity.TimelineItemEntity
import com.hermes.android.database.security.DatabaseSecretGuard
import com.hermes.android.protocol.HermesJson
import com.hermes.android.protocol.model.CanonicalPendingPrompt
import com.hermes.android.protocol.model.GatewayEvent
import com.hermes.android.protocol.model.ProfileRow
import com.hermes.android.protocol.model.ProfilesListResult
import com.hermes.android.protocol.model.ServerRequestPayload
import com.hermes.android.protocol.model.SessionSnapshotResult
import com.hermes.android.protocol.model.SkinPayload
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/**
 * Resolves a profile's canonical `"Bot Chat"` target dynamically (`docs/DESIGN.md` §5.3):
 * 1. Prefer `canonical_session.resolved_id` (or `id`) returned by `profiles.list`.
 * 2. Fallback to the newest non-archived session whose trimmed title equals `"Bot Chat"`.
 * Never pins stale raw `stored_session_id` values across compression/rotation boundaries.
 */
object CanonicalBotRosterResolver {
    const val CANONICAL_BOT_CHAT_TITLE = "Bot Chat"

    fun resolveFromProfileRow(
        row: ProfileRow,
        profileSessions: List<SessionEntity> = emptyList(),
    ): String? {
        val fromCanonical = row.canonicalSession?.effectiveSessionId?.takeIf { it.isNotBlank() }
        if (fromCanonical != null) return fromCanonical
        return resolveFromEntities(profileName = row.name, canonicalHint = null, sessions = profileSessions)
    }

    fun resolveFromEntities(
        profileName: String,
        canonicalHint: String?,
        sessions: List<SessionEntity>,
    ): String? {
        val scoped = sessions.filter { it.profileName == profileName && !it.isArchived }
        if (!canonicalHint.isNullOrBlank()) {
            val matching = scoped.firstOrNull { it.sessionId == canonicalHint }
            if (matching != null) return matching.sessionId
            // If canonicalHint was returned live by profiles.list, honor it even before local rows load.
            return canonicalHint
        }
        return scoped
            .filter { it.title.trim().equals(CANONICAL_BOT_CHAT_TITLE, ignoreCase = false) }
            .maxByOrNull { it.lastActiveAt }
            ?.sessionId
    }
}

/**
 * Bridges `:core:protocol` [GatewayEvent] notifications and [ServerRequestPayload] prompts into
 * `:core:database` ([HermesDatabaseStore] + `LiveTimelineOverlay`), keeping Lane B secret prompts
 * strictly volatile in memory (`WAVE2_ANDROID_SPEC.md` §1.2.3, §4.3, §4.5).
 */
class GatewaySessionCoordinator(
    private val store: HermesDatabaseStore,
    private val onSessionReclaimedCallback: ((sessionId: String, reason: String) -> Unit)? = null,
    private val onSkinUpdatedCallback: ((SkinPayload) -> Unit)? = null,
) {
    data class VolatileLaneBPrompt(
        val serverId: String,
        val profileName: String,
        val requestId: String,
        val payload: ServerRequestPayload,
    )

    private val laneBLock = Any()
    private val laneBQueue = ArrayDeque<VolatileLaneBPrompt>()
    private val wipedServerIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    private val _activeLaneBPrompt = MutableStateFlow<VolatileLaneBPrompt?>(null)
    val activeLaneBPrompt: StateFlow<VolatileLaneBPrompt?> = _activeLaneBPrompt.asStateFlow()

    fun markServerWiped(serverId: String) {
        wipedServerIds.add(serverId)
    }

    fun markServerPaired(serverId: String) {
        wipedServerIds.remove(serverId)
    }

    private fun enqueueLaneBPrompt(prompt: VolatileLaneBPrompt) {
        synchronized(laneBLock) {
            if (laneBQueue.none { it.requestId == prompt.requestId }) {
                laneBQueue.addLast(prompt)
            }
            _activeLaneBPrompt.value = laneBQueue.firstOrNull()
        }
    }

    suspend fun ingestProfilesList(
        serverId: String,
        result: ProfilesListResult,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        for (row in result.profiles) {
            val existingSessions = store.database.sessionDao().listSessions(serverId, row.name)
            val canonicalId = CanonicalBotRosterResolver.resolveFromProfileRow(row, existingSessions)
            val activeWorkerId = row.workerSession
                ?.takeIf { ws ->
                    if (ws.id.isBlank() || ws.lastActive <= 0.0) return@takeIf false
                    val ageMs = nowMs - (ws.lastActive * 1000.0).toLong()
                    ageMs in -60_000L..120_000L
                }
                ?.id
            store.upsertProfile(
                ProfileEntity(
                    serverId = serverId,
                    name = row.name,
                    displayName = row.displayName.ifBlank { row.name },
                    model = row.model,
                    provider = row.provider,
                    description = DatabaseSecretGuard.redactSecrets(row.description),
                    isDefault = row.isDefault,
                    hasAvatar = row.hasAvatar,
                    canonicalBotSessionId = canonicalId,
                    workerSessionId = activeWorkerId,
                    updatedAt = nowMs,
                )
            )
            val canonical = row.canonicalSession
            if (canonical != null) {
                val existing = store.database.sessionDao().getSession(
                    serverId = serverId,
                    profileName = row.name,
                    sessionId = canonical.effectiveSessionId,
                )
                store.upsertSession(
                    SessionEntity(
                        serverId = serverId,
                        profileName = row.name,
                        sessionId = canonical.effectiveSessionId,
                        storedSessionId = canonical.id,
                        title = DatabaseSecretGuard.redactSecrets(
                            canonical.title.ifBlank {
                                canonical.rootTitle.ifBlank { CanonicalBotRosterResolver.CANONICAL_BOT_CHAT_TITLE }
                            }
                        ),
                        preview = DatabaseSecretGuard.redactSecrets(canonical.preview),
                        model = row.model,
                        isCanonicalBotChat = true,
                        messageCount = canonical.liveMessageCount ?: canonical.messageCount,
                        replayEpoch = existing?.replayEpoch,
                        lastSeq = existing?.lastSeq ?: 0L,
                        startedAt = (canonical.startedAt * 1000.0).toLong().takeIf { it > 0L } ?: nowMs,
                        lastActiveAt = (canonical.lastActive * 1000.0).toLong().takeIf { it > 0L } ?: nowMs,
                    )
                )
            }
        }
    }

    suspend fun onGatewayEvent(
        serverId: String,
        defaultProfileName: String,
        event: GatewayEvent,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        when (event) {
            is GatewayEvent.GatewayReady -> {
                onSkinUpdatedCallback?.invoke(event.payload.skin)
                val skinJson = HermesJson.encodeToString(SkinPayload.serializer(), event.payload.skin)
                store.database.serverDao().updateCachedSkin(
                    serverId = serverId,
                    skinJson = DatabaseSecretGuard.redactSecrets(skinJson),
                )
            }

            is GatewayEvent.SkinChanged -> {
                onSkinUpdatedCallback?.invoke(event.payload)
                val skinJson = HermesJson.encodeToString(SkinPayload.serializer(), event.payload)
                store.database.serverDao().updateCachedSkin(
                    serverId = serverId,
                    skinJson = DatabaseSecretGuard.redactSecrets(skinJson),
                )
            }

            is GatewayEvent.ProfilesActivity -> {
                store.recordProfileActivity(
                    serverId = serverId,
                    profileName = event.payload.profile,
                    sessionId = event.payload.sessionId,
                    unreadCount = event.payload.unreadCount,
                    openRequestCount = event.payload.openRequestCount,
                    pendingRequestKinds = event.payload.pendingRequestKinds,
                    nowMs = nowMs,
                )
            }

            is GatewayEvent.MessageStart -> {
                val key = sessionKeyOrNull(serverId, defaultProfileName, event) ?: return
                store.overlay.onMessageStart(
                    key = key,
                    turnId = event.payload.turnId,
                    initialText = event.payload.text,
                    displayKind = event.payload.displayKind,
                    seq = event.meta.seq,
                    replayEpoch = event.meta.replayEpoch,
                    nowMs = nowMs,
                )
            }

            is GatewayEvent.MessageDelta -> {
                val key = sessionKeyOrNull(serverId, defaultProfileName, event) ?: return
                store.overlay.onMessageDelta(
                    key = key,
                    deltaText = event.payload.text.orEmpty(),
                    turnId = event.payload.turnId,
                    segment = event.payload.segment,
                    utf16Offset = event.payload.offset,
                    rendered = event.payload.rendered,
                    seq = event.meta.seq,
                    replayEpoch = event.meta.replayEpoch,
                    nowMs = nowMs,
                )
            }

            is GatewayEvent.ReasoningDelta -> {
                val key = sessionKeyOrNull(serverId, defaultProfileName, event) ?: return
                store.overlay.onReasoningDelta(
                    key = key,
                    deltaText = event.payload.text,
                    seq = event.meta.seq,
                    replayEpoch = event.meta.replayEpoch,
                    nowMs = nowMs,
                )
            }

            is GatewayEvent.ThinkingDelta -> {
                val key = sessionKeyOrNull(serverId, defaultProfileName, event) ?: return
                store.overlay.onThinkingDelta(
                    key = key,
                    deltaText = event.payload.text,
                    seq = event.meta.seq,
                    replayEpoch = event.meta.replayEpoch,
                    nowMs = nowMs,
                )
            }

            is GatewayEvent.MessageInterim -> {
                val key = sessionKeyOrNull(serverId, defaultProfileName, event) ?: return
                ensureSessionExists(key, nowMs)
                store.commitMessageInterim(
                    key = key,
                    text = event.payload.text,
                    turnId = event.payload.turnId,
                    segment = event.payload.segment,
                    seq = event.meta.seq,
                    replayEpoch = event.meta.replayEpoch,
                    nowMs = nowMs,
                )
            }

            is GatewayEvent.MessageComplete -> {
                val key = sessionKeyOrNull(serverId, defaultProfileName, event) ?: return
                ensureSessionExists(key, nowMs)
                val finalText = (event.payload.text as? JsonPrimitive)?.contentOrNull
                store.commitMessageComplete(
                    key = key,
                    text = finalText,
                    renderedContent = event.payload.rendered,
                    reasoning = event.payload.reasoning,
                    submissionId = event.payload.persistedTurn?.submissionId,
                    serverRowId = event.payload.persistedTurn?.finalAssistantRowId,
                    interrupted = event.payload.partial == true,
                    seq = event.meta.seq,
                    replayEpoch = event.meta.replayEpoch,
                    nowMs = nowMs,
                )
            }

            is GatewayEvent.ToolStart -> {
                val key = sessionKeyOrNull(serverId, defaultProfileName, event) ?: return
                store.overlay.onToolStart(
                    key = key,
                    toolId = event.payload.toolId,
                    name = event.payload.name,
                    argsJson = event.payload.args?.toString(),
                    preview = event.payload.preview ?: event.payload.context,
                    seq = event.meta.seq,
                    replayEpoch = event.meta.replayEpoch,
                    nowMs = nowMs,
                )
            }

            is GatewayEvent.ToolProgress -> {
                val key = sessionKeyOrNull(serverId, defaultProfileName, event) ?: return
                store.overlay.onToolProgress(
                    key = key,
                    toolId = event.payload.toolId,
                    name = event.payload.name,
                    progress = event.payload.progress,
                    total = event.payload.total,
                    percent = event.payload.percent,
                    message = event.payload.message,
                    seq = event.meta.seq,
                    replayEpoch = event.meta.replayEpoch,
                    nowMs = nowMs,
                )
            }

            is GatewayEvent.ToolComplete -> {
                val key = sessionKeyOrNull(serverId, defaultProfileName, event) ?: return
                ensureSessionExists(key, nowMs)
                store.commitToolComplete(
                    key = key,
                    toolId = event.payload.toolId,
                    toolName = event.payload.name,
                    toolArgsJson = event.payload.args?.toString(),
                    toolResultSummary = event.payload.summary ?: event.payload.resultText,
                    inlineDiff = event.payload.inlineDiff,
                    seq = event.meta.seq,
                    replayEpoch = event.meta.replayEpoch,
                    nowMs = nowMs,
                )
            }

            is GatewayEvent.SessionTitle -> {
                val sid = event.payload.sessionId.ifBlank { event.meta.sessionId }
                if (sid.isNotBlank()) {
                    val key = SessionKey(serverId, defaultProfileName, sid)
                    ensureSessionExists(key, nowMs)
                    store.database.sessionDao().updateTitle(
                        serverId = serverId,
                        profileName = defaultProfileName,
                        sessionId = sid,
                        title = DatabaseSecretGuard.redactSecrets(event.payload.title),
                        nowMs = nowMs,
                    )
                    if (event.meta.seq != null) {
                        store.advanceReplayCursor(key, event.meta.replayEpoch, event.meta.seq!!, nowMs)
                    }
                }
            }

            is GatewayEvent.SessionReclaimed -> {
                val sid = event.payload.sessionId.ifBlank { event.meta.sessionId }
                onSessionReclaimedCallback?.invoke(sid, event.payload.reason)
            }

            is GatewayEvent.SessionReplayGap -> {
                val key = sessionKeyOrNull(serverId, defaultProfileName, event) ?: return
                store.handleReplayGap(
                    key = key,
                    newEpoch = event.epoch,
                    replacementItems = null,
                    nowMs = nowMs,
                )
            }

            is GatewayEvent.ApprovalRequest -> {
                val key = sessionKeyOrNull(serverId, defaultProfileName, event) ?: return
                ensureSessionExists(key, nowMs)
                val prompt = event.payload
                val kind = if (prompt.kind == "clarify") "clarify" else "approval"
                val payloadJson = DatabaseSecretGuard.redactSecrets(
                    HermesJson.encodeToString(CanonicalPendingPrompt.serializer(), prompt)
                )
                store.upsertPendingServerRequest(
                    PendingServerRequestEntity(
                        serverId = serverId,
                        requestId = prompt.promptId,
                        profileName = defaultProfileName,
                        sessionId = key.sessionId,
                        kind = kind,
                        method = "approval.request",
                        payloadJson = payloadJson,
                        status = "pending",
                        executionGeneration = prompt.executionGeneration,
                        createdAt = nowMs,
                        updatedAt = nowMs,
                    )
                )
                if (event.meta.seq != null) {
                    store.advanceReplayCursor(key, event.meta.replayEpoch, event.meta.seq!!, nowMs)
                }
            }

            is GatewayEvent.ApprovalCancelled -> {
                store.cancelPendingServerRequests(
                    serverId = serverId,
                    requestIds = event.payload.requestIds,
                    status = "cancelled",
                    nowMs = nowMs,
                )
            }

            is GatewayEvent.RequestCancel -> {
                clearVolatileLaneBPrompt(event.payload.id)
                store.resolvePendingServerRequest(
                    serverId = serverId,
                    requestId = event.payload.id,
                    status = "cancelled",
                    nowMs = nowMs,
                )
            }

            else -> {
                val key = sessionKeyOrNull(serverId, defaultProfileName, event)
                if (key != null && event.meta.seq != null) {
                    store.advanceReplayCursor(key, event.meta.replayEpoch, event.meta.seq!!, nowMs)
                }
            }
        }
    }

    /**
     * Routes inbound server->client requests: Lane A (`approval`, `clarify`) persists to Room for
     * `CardStack` recovery across reconnects; Lane B (`sudo`, `secret`, `vault.*`) stays strictly
     * volatile in [activeLaneBPrompt] and never touches SQLite (`REDCHECK-D1`).
     */
    suspend fun onServerRequest(
        serverId: String,
        profileName: String,
        requestId: String,
        payload: ServerRequestPayload,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        if (serverId in wipedServerIds) return
        if (payload.isLaneBSecret) {
            enqueueLaneBPrompt(
                VolatileLaneBPrompt(
                    serverId = serverId,
                    profileName = profileName,
                    requestId = requestId,
                    payload = payload,
                )
            )
            return
        }

        when (payload) {
            is ServerRequestPayload.Approval -> {
                val key = SessionKey(serverId, profileName, payload.sessionId)
                ensureSessionExists(key, nowMs)
                val payloadJson = DatabaseSecretGuard.redactSecrets(
                    HermesJson.encodeToString(ServerRequestPayload.Approval.serializer(), payload)
                )
                store.upsertPendingServerRequest(
                    PendingServerRequestEntity(
                        serverId = serverId,
                        requestId = requestId,
                        profileName = profileName,
                        sessionId = payload.sessionId,
                        kind = "approval",
                        method = "approval",
                        payloadJson = payloadJson,
                        status = "pending",
                        createdAt = nowMs,
                        updatedAt = nowMs,
                    )
                )
            }

            is ServerRequestPayload.Clarify -> {
                val key = SessionKey(serverId, profileName, payload.sessionId)
                ensureSessionExists(key, nowMs)
                val payloadJson = DatabaseSecretGuard.redactSecrets(
                    HermesJson.encodeToString(ServerRequestPayload.Clarify.serializer(), payload)
                )
                store.upsertPendingServerRequest(
                    PendingServerRequestEntity(
                        serverId = serverId,
                        requestId = requestId,
                        profileName = profileName,
                        sessionId = payload.sessionId,
                        kind = "clarify",
                        method = "clarify",
                        payloadJson = payloadJson,
                        status = "pending",
                        createdAt = nowMs,
                        updatedAt = nowMs,
                    )
                )
            }

            is ServerRequestPayload.Unknown -> {
                if (DatabaseSecretGuard.isLaneBRequest(payload.method)) {
                    enqueueLaneBPrompt(
                        VolatileLaneBPrompt(
                            serverId = serverId,
                            profileName = profileName,
                            requestId = requestId,
                            payload = payload,
                        )
                    )
                }
            }

            else -> Unit
        }
    }

    fun clearVolatileLaneBPrompt(requestId: String? = null) {
        synchronized(laneBLock) {
            if (requestId == null) {
                laneBQueue.clear()
            } else {
                laneBQueue.removeAll { it.requestId == requestId }
            }
            _activeLaneBPrompt.value = laneBQueue.firstOrNull()
        }
    }

    /**
     * Hydrates a resumed session's historical messages from `session.resume(omit_messages = false)`
     * into Room so opening an existing conversation shows its real server transcript immediately.
     */
    suspend fun ingestSessionSnapshot(
        serverId: String,
        profileName: String,
        snapshot: SessionSnapshotResult,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        val rawRows = snapshot.displayMessages.ifEmpty { snapshot.messages }
        if (rawRows.isEmpty()) return
        val key = SessionKey(serverId, profileName, snapshot.sessionId)
        ensureSessionExists(key, nowMs)

        val baseTime = (nowMs - rawRows.size * 1000L).coerceAtLeast(1L)
        val items = mutableListOf<TimelineItemEntity>()
        rawRows.forEachIndexed { idx, row ->
            val role = (row["role"] as? JsonPrimitive)?.contentOrNull?.lowercase().orEmpty()
            if (role !in setOf("user", "assistant", "tool")) return@forEachIndexed
            val displayKind = (row["display_kind"] as? JsonPrimitive)?.contentOrNull
            val rowTextPreview = extractMessageText(row["content"])
                ?: (row["text"] as? JsonPrimitive)?.contentOrNull
            if (com.hermes.android.protocol.model.SmartStartSeedBuilder.isHiddenSeedContent(
                    displayKind = displayKind,
                    content = rowTextPreview,
                    role = role,
                    isFirstMessage = idx == 0,
                )
            ) {
                return@forEachIndexed
            }
            val rowId = (row["row_id"] as? JsonPrimitive)?.longOrNull
                ?: (row["_row_id"] as? JsonPrimitive)?.longOrNull
            val createdAt = baseTime + idx * 1000L

            val reasoning = (row["reasoning"] as? JsonPrimitive)?.contentOrNull?.trim()
                ?: (row["reasoning_content"] as? JsonPrimitive)?.contentOrNull?.trim()
            if (role == "assistant" && !reasoning.isNullOrBlank()) {
                items.add(
                    TimelineItemEntity(
                        serverId = serverId,
                        profileName = profileName,
                        sessionId = snapshot.sessionId,
                        itemId = "hist-reason:${rowId ?: idx}",
                        role = "assistant",
                        itemKind = "reasoning",
                        content = DatabaseSecretGuard.redactSecrets(reasoning),
                        status = "committed",
                        createdAt = createdAt - 1L,
                        updatedAt = createdAt,
                    )
                )
            }

            val textContent = extractMessageText(row["content"])
                ?: (row["text"] as? JsonPrimitive)?.contentOrNull
                ?: ""

            if (role == "tool") {
                val tName = (row["name"] as? JsonPrimitive)?.contentOrNull
                    ?: (row["tool_name"] as? JsonPrimitive)?.contentOrNull
                    ?: "tool"
                val tCallId = (row["tool_call_id"] as? JsonPrimitive)?.contentOrNull
                items.add(
                    TimelineItemEntity(
                        serverId = serverId,
                        profileName = profileName,
                        sessionId = snapshot.sessionId,
                        itemId = "hist-tool:${rowId ?: tCallId ?: idx}",
                        serverRowId = rowId,
                        role = "tool",
                        itemKind = "tool_call",
                        content = DatabaseSecretGuard.redactSecrets(textContent.take(2_000)),
                        toolName = tName,
                        toolCallId = tCallId,
                        toolResultSummary = DatabaseSecretGuard.redactSecrets(textContent.take(2_000)),
                        status = "committed",
                        createdAt = createdAt,
                        updatedAt = createdAt,
                    )
                )
            } else if (textContent.isNotBlank()) {
                items.add(
                    TimelineItemEntity(
                        serverId = serverId,
                        profileName = profileName,
                        sessionId = snapshot.sessionId,
                        itemId = if (rowId != null) "row:$rowId" else "hist-$role:$idx",
                        serverRowId = rowId,
                        role = role,
                        itemKind = "text",
                        content = DatabaseSecretGuard.redactSecrets(textContent),
                        status = "committed",
                        createdAt = createdAt,
                        updatedAt = createdAt,
                    )
                )
            }
        }

        if (items.isNotEmpty()) {
            store.reconcileSessionSnapshot(
                key = key,
                newEpoch = snapshot.replayEpoch,
                replacementItems = items,
                nowMs = nowMs,
            )
        }
    }

    private fun extractMessageText(element: kotlinx.serialization.json.JsonElement?): String? = when (element) {
        is JsonPrimitive -> element.contentOrNull
        is JsonArray -> element.mapNotNull { part ->
            when (part) {
                is JsonPrimitive -> part.contentOrNull
                is JsonObject -> (part["text"] as? JsonPrimitive)?.contentOrNull
                else -> null
            }
        }.joinToString("\n").takeIf { it.isNotBlank() }
        else -> null
    }

    private fun sessionKeyOrNull(
        serverId: String,
        profileName: String,
        event: GatewayEvent,
    ): SessionKey? {
        val sid = event.meta.sessionId
        return if (sid.isNotBlank()) SessionKey(serverId, profileName, sid) else null
    }

    private suspend fun ensureSessionExists(key: SessionKey, nowMs: Long) {
        if (key.serverId in wipedServerIds) return
        store.runInTransaction {
            if (store.database.serverDao().getServer(key.serverId) == null) {
                store.database.serverDao().upsertServer(
                    ServerEntity(
                        serverId = key.serverId,
                        serverName = key.serverId,
                        deviceId = "paired-device",
                        defaultProfile = key.profileName,
                        isActive = true,
                        lastConnectedAt = nowMs,
                    )
                )
            }
            if (store.database.profileDao().getProfile(key.serverId, key.profileName) == null) {
                store.database.profileDao().upsertProfile(
                    ProfileEntity(
                        serverId = key.serverId,
                        name = key.profileName,
                        displayName = key.profileName,
                        updatedAt = nowMs,
                    )
                )
            }
            if (store.database.sessionDao().getSession(key.serverId, key.profileName, key.sessionId) == null) {
                store.database.sessionDao().upsertSession(
                    SessionEntity(
                        serverId = key.serverId,
                        profileName = key.profileName,
                        sessionId = key.sessionId,
                        storedSessionId = key.sessionId,
                        startedAt = nowMs,
                        lastActiveAt = nowMs,
                    )
                )
            }
        }
    }
}
