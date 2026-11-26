package com.hermes.android.data.repository

import com.hermes.android.data.db.ConversationEntity
import com.hermes.android.data.db.MessageEntity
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
import com.hermes.android.protocol.model.ProfilesListResult
import com.hermes.android.protocol.model.ServerRequestPayload
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Compatibility adapter over [HermesDatabaseStore] preserving the legacy v0 UI API while backing
 * all persistence onto `:core:database` (`HermesDatabase` v2, `WAVE2_ANDROID_SPEC.md` §5.1).
 */
class ConversationRepository(
    val store: HermesDatabaseStore,
    private val defaultServerId: String = LOCAL_COMPAT_SERVER_ID,
    private val defaultProfileName: String = DEFAULT_PROFILE_NAME,
) {
    private val idCounter = AtomicLong(System.currentTimeMillis())

    val conversations: Flow<List<ConversationEntity>> =
        store.database.sessionDao()
            .observeSessions(defaultServerId, defaultProfileName)
            .map { sessions ->
                sessions.map { session ->
                    ConversationEntity(
                        id = sessionToCompatId(session.sessionId),
                        title = session.title,
                        createdAt = session.startedAt,
                        updatedAt = session.lastActiveAt,
                    )
                }
            }

    fun getMessages(conversationId: Long): Flow<List<MessageEntity>> {
        val key = resolveCompatKey(conversationId)
        return store.observeTimeline(key).map { items ->
            items.mapIndexed { idx, item -> item.toCompatMessage(conversationId, idx) }
        }
    }

    suspend fun getMessagesList(conversationId: Long): List<MessageEntity> {
        val key = resolveCompatKey(conversationId)
        return store.observeTimeline(key).first().mapIndexed { idx, item ->
            item.toCompatMessage(conversationId, idx)
        }
    }

    suspend fun createConversation(title: String): Long {
        ensureCompatHostAndProfile()
        val now = System.currentTimeMillis()
        val id = idCounter.incrementAndGet()
        val sessionId = compatSessionId(id)
        store.upsertSession(
            SessionEntity(
                serverId = defaultServerId,
                profileName = defaultProfileName,
                sessionId = sessionId,
                storedSessionId = sessionId,
                title = DatabaseSecretGuard.redactSecrets(title),
                startedAt = now,
                lastActiveAt = now,
            )
        )
        return id
    }

    suspend fun addMessage(conversationId: Long, role: String, content: String): Long {
        ensureCompatHostAndProfile()
        val now = System.currentTimeMillis()
        val key = resolveCompatKey(conversationId)
        val existingSession = store.database.sessionDao().getSession(
            key.serverId,
            key.profileName,
            key.sessionId,
        )
        if (existingSession == null) {
            store.upsertSession(
                SessionEntity(
                    serverId = key.serverId,
                    profileName = key.profileName,
                    sessionId = key.sessionId,
                    storedSessionId = key.sessionId,
                    title = "Conversation",
                    startedAt = now,
                    lastActiveAt = now,
                )
            )
        }
        val msgNum = idCounter.incrementAndGet()
        val itemId = "msg:$msgNum"
        if (role == "user") {
            store.commitUserMessage(
                key = key,
                itemId = itemId,
                content = content,
                nowMs = now,
            )
        } else {
            store.commitMessageComplete(
                key = key,
                text = content,
                turnId = itemId,
                nowMs = now,
            )
        }
        return msgNum
    }

    suspend fun renameConversation(id: Long, title: String) {
        val key = resolveCompatKey(id)
        store.database.sessionDao().updateTitle(
            serverId = key.serverId,
            profileName = key.profileName,
            sessionId = key.sessionId,
            title = DatabaseSecretGuard.redactSecrets(title),
            nowMs = System.currentTimeMillis(),
        )
    }

    suspend fun deleteConversation(conversationId: Long) {
        val key = resolveCompatKey(conversationId)
        store.overlay.clearSession(key)
        store.database.sessionDao().deleteSession(
            serverId = key.serverId,
            profileName = key.profileName,
            sessionId = key.sessionId,
        )
    }

    private suspend fun ensureCompatHostAndProfile() {
        val serverDao = store.database.serverDao()
        if (serverDao.getServer(defaultServerId) == null) {
            serverDao.upsertServer(
                ServerEntity(
                    serverId = defaultServerId,
                    serverName = "Local Hermes Host",
                    deviceId = "compat-local",
                    defaultProfile = defaultProfileName,
                    profileScope = "host",
                    isActive = true,
                    lastConnectedAt = System.currentTimeMillis(),
                )
            )
        }
        val profileDao = store.database.profileDao()
        if (profileDao.getProfile(defaultServerId, defaultProfileName) == null) {
            profileDao.upsertProfile(
                ProfileEntity(
                    serverId = defaultServerId,
                    name = defaultProfileName,
                    displayName = defaultProfileName,
                    isDefault = true,
                    updatedAt = System.currentTimeMillis(),
                )
            )
        }
    }

    private fun resolveCompatKey(conversationId: Long): SessionKey = SessionKey(
        serverId = defaultServerId,
        profileName = defaultProfileName,
        sessionId = compatSessionId(conversationId),
    )

    private fun compatSessionId(conversationId: Long): String = "local-$conversationId"

    private fun sessionToCompatId(sessionId: String): Long {
        val parsed = sessionId.removePrefix("local-").toLongOrNull()
        if (parsed != null) return parsed
        val hash = abs(sessionId.hashCode().toLong())
        return if (hash == 0L) 1L else hash
    }

    private fun TimelineItemEntity.toCompatMessage(conversationId: Long, index: Int): MessageEntity {
        val parsedId = itemId.substringAfterLast(':').toLongOrNull()
            ?: serverRowId
            ?: (createdAt + index)
        return MessageEntity(
            id = if (status == "streaming") Long.MAX_VALUE - index else parsedId,
            conversationId = conversationId,
            role = role,
            content = content,
            timestamp = createdAt,
        )
    }

    companion object {
        const val LOCAL_COMPAT_SERVER_ID = "local_compat_server"
        const val DEFAULT_PROFILE_NAME = "default"
    }
}

/**
 * Bridges `:core:protocol` [GatewayEvent] notifications and [ServerRequestPayload] prompts into
 * `:core:database` ([HermesDatabaseStore] + `LiveTimelineOverlay`), keeping Lane B secret prompts
 * strictly volatile in memory (`WAVE2_ANDROID_SPEC.md` §1.2.3, §4.3, §4.5).
 */
class GatewaySessionCoordinator(
    private val store: HermesDatabaseStore,
) {
    data class VolatileLaneBPrompt(
        val serverId: String,
        val profileName: String,
        val requestId: String,
        val payload: ServerRequestPayload,
    )

    private val _activeLaneBPrompt = MutableStateFlow<VolatileLaneBPrompt?>(null)
    val activeLaneBPrompt: StateFlow<VolatileLaneBPrompt?> = _activeLaneBPrompt.asStateFlow()

    suspend fun ingestProfilesList(
        serverId: String,
        result: ProfilesListResult,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        for (row in result.profiles) {
            val canonicalId = row.canonicalSession?.effectiveSessionId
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
                    workerSessionId = row.workerSession?.id,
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
                            canonical.title.ifBlank { canonical.rootTitle.ifBlank { "Bot Chat" } }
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
                val skinJson = HermesJson.encodeToString(
                    com.hermes.android.protocol.model.SkinPayload.serializer(),
                    event.payload.skin,
                )
                store.database.serverDao().updateCachedSkin(
                    serverId = serverId,
                    skinJson = DatabaseSecretGuard.redactSecrets(skinJson),
                )
            }

            is GatewayEvent.SkinChanged -> {
                val skinJson = HermesJson.encodeToString(
                    com.hermes.android.protocol.model.SkinPayload.serializer(),
                    event.payload,
                )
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
                if (_activeLaneBPrompt.value?.requestId == event.payload.id) {
                    _activeLaneBPrompt.value = null
                }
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
        if (payload.isLaneBSecret) {
            _activeLaneBPrompt.value = VolatileLaneBPrompt(
                serverId = serverId,
                profileName = profileName,
                requestId = requestId,
                payload = payload,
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
                    _activeLaneBPrompt.value = VolatileLaneBPrompt(
                        serverId = serverId,
                        profileName = profileName,
                        requestId = requestId,
                        payload = payload,
                    )
                }
            }

            else -> Unit
        }
    }

    fun clearVolatileLaneBPrompt(requestId: String? = null) {
        if (requestId == null || _activeLaneBPrompt.value?.requestId == requestId) {
            _activeLaneBPrompt.value = null
        }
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
            store.upsertSession(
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
