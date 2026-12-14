package com.hermes.android.database

import com.hermes.android.database.entity.PendingOutboundActionEntity
import com.hermes.android.database.entity.PendingServerRequestEntity
import com.hermes.android.database.entity.ProfileEntity
import com.hermes.android.database.entity.ServerEndpointEntity
import com.hermes.android.database.entity.ServerEntity
import com.hermes.android.database.entity.SessionEntity
import com.hermes.android.database.entity.TimelineItemEntity
import com.hermes.android.database.overlay.LiveStreamOverlay
import com.hermes.android.database.overlay.LiveTimelineOverlay
import com.hermes.android.database.security.DatabaseSecretGuard
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * Transactional repository facade over [HermesDatabase] and [LiveTimelineOverlay]
 * (`WAVE2_ANDROID_SPEC.md` §4.3, §4.4, §6.1).
 */
class HermesDatabaseStore(
    val database: HermesDatabase,
    val overlay: LiveTimelineOverlay = LiveTimelineOverlay(),
) {
    private data class ProfileActivitySnapshot(
        val sessionId: String?,
        val unreadCount: Int,
        val openRequestCount: Int,
        val pendingRequestKinds: List<String>,
    )

    private val serverDao = database.serverDao()
    private val profileDao = database.profileDao()
    private val sessionDao = database.sessionDao()
    private val timelineDao = database.timelineDao()
    private val pendingRequestDao = database.pendingRequestDao()
    private val outboundActionDao = database.outboundActionDao()
    private val transactionDao = database.transactionDao()

    private val activitySnapshots = ConcurrentHashMap<Pair<String, String>, ProfileActivitySnapshot>()
    private val json = Json { encodeDefaults = true }

    /**
     * Executes [block] inside a single Room database transaction so multi-DAO updates
     * (such as server/profile/session upsert guards) remain atomic.
     */
    suspend fun runInTransaction(block: suspend () -> Unit) {
        transactionDao.runInTransaction(block)
    }

    /**
     * Unified timeline stream combining committed Room rows with in-memory [LiveTimelineOverlay]
     * state so Compose renders streaming prose, reasoning, and tool progress without per-token
     * SQLite writes (`WAVE2_ANDROID_SPEC.md` §4.3).
     */
    fun observeTimeline(key: SessionKey): Flow<List<TimelineItemEntity>> {
        return combine(
            timelineDao.observeSessionItems(key.serverId, key.profileName, key.sessionId),
            overlay.observeSession(key),
        ) { committedItems, liveOverlay ->
            if (liveOverlay == null || !liveOverlay.hasDraftContent) {
                committedItems
            } else {
                mergeCommittedWithLiveOverlay(key, committedItems, liveOverlay)
            }
        }
    }

    suspend fun upsertServerWithEndpoints(
        server: ServerEntity,
        endpoints: List<ServerEndpointEntity>,
        makeActive: Boolean = server.isActive,
    ) {
        DatabaseSecretGuard.validateServer(server)
        endpoints.forEach(DatabaseSecretGuard::validateEndpoint)
        transactionDao.runInTransaction {
            serverDao.upsertServer(server.copy(isActive = makeActive))
            if (makeActive) {
                serverDao.setActiveServerOnly(server.serverId)
            }
            serverDao.deleteAllEndpointsForServer(server.serverId)
            if (endpoints.isNotEmpty()) {
                serverDao.upsertEndpoints(endpoints)
            }
        }
    }

    suspend fun upsertProfile(profile: ProfileEntity) {
        DatabaseSecretGuard.validateProfile(profile)
        profileDao.upsertProfile(profile)
        val kinds = runCatching {
            json.decodeFromString(ListSerializer(String.serializer()), profile.pendingRequestKindsJson)
        }.getOrDefault(emptyList())
        activitySnapshots[profile.serverId to profile.name] = ProfileActivitySnapshot(
            sessionId = null,
            unreadCount = profile.unreadCount,
            openRequestCount = profile.openRequestCount,
            pendingRequestKinds = kinds,
        )
    }

    /**
     * Coalesces identical `profiles.activity` ticks in memory before touching SQLite
     * (`WAVE2_ANDROID_SPEC.md` §0.2 NB5).
     *
     * @return `true` if the snapshot changed and wrote to Room, `false` if deduplicated in memory.
     */
    suspend fun recordProfileActivity(
        serverId: String,
        profileName: String,
        sessionId: String?,
        unreadCount: Int,
        openRequestCount: Int,
        pendingRequestKinds: List<String>,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        val snapshot = ProfileActivitySnapshot(
            sessionId = sessionId,
            unreadCount = unreadCount,
            openRequestCount = openRequestCount,
            pendingRequestKinds = pendingRequestKinds.toList(),
        )
        val cacheKey = serverId to profileName
        if (activitySnapshots[cacheKey] == snapshot) {
            return false
        }
        val kindsJson = json.encodeToString(ListSerializer(String.serializer()), snapshot.pendingRequestKinds)
        DatabaseSecretGuard.requireNoRawSecrets("pendingRequestKindsJson", kindsJson)

        val updatedRows = profileDao.updateActivityCounters(
            serverId = serverId,
            name = profileName,
            unreadCount = unreadCount,
            openRequestCount = openRequestCount,
            pendingRequestKindsJson = kindsJson,
            updatedAt = nowMs,
        )
        if (updatedRows == 0) {
            profileDao.upsertProfile(
                ProfileEntity(
                    serverId = serverId,
                    name = profileName,
                    displayName = profileName,
                    unreadCount = unreadCount,
                    openRequestCount = openRequestCount,
                    pendingRequestKindsJson = kindsJson,
                    updatedAt = nowMs,
                )
            )
        }
        activitySnapshots[cacheKey] = snapshot
        return true
    }

    suspend fun upsertSession(session: SessionEntity) {
        sessionDao.upsertSession(session)
    }

    suspend fun findCanonicalBotChat(serverId: String, profileName: String): SessionEntity? =
        sessionDao.findCanonicalBotChat(serverId, profileName)

    /**
     * Advances `(replayEpoch, lastSeq)` monotonically inside a Room transaction
     * (`WAVE2_ANDROID_SPEC.md` §4.4).
     */
    suspend fun advanceReplayCursor(
        key: SessionKey,
        replayEpoch: String?,
        seq: Long,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        require(seq >= 0L) { "seq must be non-negative: $seq" }
        transactionDao.runInTransaction {
            sessionDao.advanceReplayCursor(
                serverId = key.serverId,
                profileName = key.profileName,
                sessionId = key.sessionId,
                epoch = replayEpoch,
                seq = seq,
            )
        }
    }

    /**
     * Resets `(replayEpoch, lastSeq = 0)` on `SessionReplayGap` / `snapshot_required` and
     * atomically replaces the session's cached timeline snapshot (`WAVE2_ANDROID_SPEC.md` §4.4).
     */
    suspend fun handleReplayGap(
        key: SessionKey,
        newEpoch: String?,
        replacementItems: List<TimelineItemEntity>? = null,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        replacementItems?.forEach(DatabaseSecretGuard::validateTimelineItem)
        overlay.clearSession(key)
        transactionDao.runInTransaction {
            sessionDao.resetReplayCursor(
                serverId = key.serverId,
                profileName = key.profileName,
                sessionId = key.sessionId,
                newEpoch = newEpoch,
            )
            if (replacementItems != null) {
                timelineDao.deleteSessionItems(key.serverId, key.profileName, key.sessionId)
                replacementItems.forEach { item ->
                    timelineDao.upsertDeduped(item)
                }
            }
        }
    }

    /**
     * Non-destructive reconnect hydration (P1-4): reconciles a server transcript snapshot into Room
     * without clearing an active [LiveTimelineOverlay] stream or dropping unacknowledged local
     * `user:sub-*` messages not yet reflected in [replacementItems].
     *
     * By default [touchLastActive] is `false` so opening/hydrating an older conversation never
     * scrambles sidebar recency ordering.
     */
    suspend fun reconcileSessionSnapshot(
        key: SessionKey,
        newEpoch: String?,
        replacementItems: List<TimelineItemEntity>,
        nowMs: Long = System.currentTimeMillis(),
        isRunning: Boolean? = null,
        touchLastActive: Boolean = false,
    ) {
        replacementItems.forEach(DatabaseSecretGuard::validateTimelineItem)
        val hasActiveOverlay = overlay.snapshotSession(key)?.hasDraftContent == true
        if (!hasActiveOverlay) {
            overlay.clearSession(key)
        }
        transactionDao.runInTransaction {
            val existing = timelineDao.listSessionItems(key.serverId, key.profileName, key.sessionId)
            val snapshotUserContents = replacementItems
                .asSequence()
                .filter { it.role == "user" }
                .map { it.content.trim() }
                .toSet()
            val snapshotSubmissionIds = replacementItems
                .mapNotNull { it.submissionId }
                .toSet()
            val unackedLocalUsers = existing.filter { item ->
                item.role == "user" &&
                    item.itemId.startsWith("user:sub-") &&
                    (item.submissionId == null || item.submissionId !in snapshotSubmissionIds) &&
                    item.content.trim() !in snapshotUserContents
            }

            if (newEpoch != null) {
                val currentSession = sessionDao.getSession(key.serverId, key.profileName, key.sessionId)
                if (currentSession?.replayEpoch != newEpoch) {
                    sessionDao.resetReplayCursor(
                        serverId = key.serverId,
                        profileName = key.profileName,
                        sessionId = key.sessionId,
                        newEpoch = newEpoch,
                    )
                }
            }

            timelineDao.deleteSessionItems(key.serverId, key.profileName, key.sessionId)
            replacementItems.forEach { item ->
                timelineDao.upsertDeduped(item)
            }
            unackedLocalUsers.forEach { localUser ->
                timelineDao.upsertDeduped(localUser)
            }
            refreshSessionSummaryLocked(
                key = key,
                isRunning = isRunning,
                nowMs = if (touchLastActive) nowMs else null,
            )
        }
    }

    suspend fun setSessionRunning(key: SessionKey, isRunning: Boolean) {
        sessionDao.updateRunning(
            serverId = key.serverId,
            profileName = key.profileName,
            sessionId = key.sessionId,
            isRunning = isRunning,
        )
    }

    suspend fun clearRunningSessions(serverId: String) {
        sessionDao.clearRunningForServer(serverId)
    }

    suspend fun commitUserMessage(
        key: SessionKey,
        itemId: String,
        content: String,
        submissionId: String? = null,
        serverRowId: Long? = null,
        status: String = "committed",
        seq: Long? = null,
        replayEpoch: String? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): TimelineItemEntity {
        val sanitizedContent = DatabaseSecretGuard.redactSecrets(content)
        val item = TimelineItemEntity(
            serverId = key.serverId,
            profileName = key.profileName,
            sessionId = key.sessionId,
            itemId = itemId,
            serverRowId = serverRowId,
            submissionId = submissionId,
            role = "user",
            itemKind = "text",
            content = sanitizedContent,
            status = status,
            seq = seq,
            createdAt = nowMs,
            updatedAt = nowMs,
        )
        var persisted = item
        transactionDao.runInTransaction {
            persisted = timelineDao.upsertDeduped(item)
            if (seq != null) {
                sessionDao.advanceReplayCursor(
                    serverId = key.serverId,
                    profileName = key.profileName,
                    sessionId = key.sessionId,
                    epoch = replayEpoch,
                    seq = seq,
                )
            }
            refreshSessionSummaryLocked(key, isRunning = null, nowMs = nowMs)
        }
        return persisted
    }

    suspend fun commitMessageInterim(
        key: SessionKey,
        text: String,
        turnId: String? = null,
        segment: Int? = null,
        seq: Long? = null,
        replayEpoch: String? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): TimelineItemEntity {
        val priorOverlay = overlay.clearSegmentText(key)
        val sanitizedText = DatabaseSecretGuard.redactSecrets(text)
        val resolvedTurnId = turnId ?: priorOverlay?.turnId ?: "active"
        val segSuffix = segment ?: priorOverlay?.segment ?: 0
        val item = TimelineItemEntity(
            serverId = key.serverId,
            profileName = key.profileName,
            sessionId = key.sessionId,
            itemId = "interim:$resolvedTurnId:$segSuffix",
            turnId = turnId ?: priorOverlay?.turnId,
            role = "assistant",
            itemKind = "text",
            content = sanitizedText,
            status = "committed",
            seq = seq,
            createdAt = priorOverlay?.startedAtMs?.takeIf { it > 0L } ?: nowMs,
            updatedAt = nowMs,
        )
        var persisted = item
        transactionDao.runInTransaction {
            persisted = timelineDao.upsertDeduped(item)
            if (seq != null) {
                sessionDao.advanceReplayCursor(
                    serverId = key.serverId,
                    profileName = key.profileName,
                    sessionId = key.sessionId,
                    epoch = replayEpoch ?: priorOverlay?.replayEpoch,
                    seq = seq,
                )
            }
            refreshSessionSummaryLocked(key, isRunning = true, nowMs = nowMs)
        }
        return persisted
    }

    /**
     * Atomically commits the completed assistant message (and any accumulated reasoning) to Room,
     * clears the active turn in [LiveTimelineOverlay], and advances `(replayEpoch, lastSeq)`
     * (`WAVE2_ANDROID_SPEC.md` §4.3).
     */
    suspend fun commitMessageComplete(
        key: SessionKey,
        text: String? = null,
        renderedContent: String? = null,
        reasoning: String? = null,
        turnId: String? = null,
        submissionId: String? = null,
        serverRowId: Long? = null,
        userRowId: Long? = null,
        interrupted: Boolean = false,
        status: String = "committed",
        seq: Long? = null,
        replayEpoch: String? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): TimelineItemEntity? {
        val clearedOverlay = overlay.clearTurn(key, turnId)
        val rawBody = text ?: clearedOverlay?.accumulatedText
        val sanitizedBody = DatabaseSecretGuard.redactNullable(rawBody)
        val rawReasoning = reasoning ?: clearedOverlay?.reasoningText?.takeIf { it.isNotBlank() }
        val sanitizedReasoning = DatabaseSecretGuard.redactNullable(rawReasoning)
        val resolvedTurnId = turnId ?: clearedOverlay?.turnId
        val resolvedEpoch = replayEpoch ?: clearedOverlay?.replayEpoch
        val resolvedSeq = seq ?: clearedOverlay?.lastSeq
        val createdAt = clearedOverlay?.startedAtMs?.takeIf { it > 0L } ?: nowMs

        var persistedMain: TimelineItemEntity? = null
        transactionDao.runInTransaction {
            // Remove any partial lifecycle-pause checkpoint draft for this turn before writing final row
            val draftIds = buildList {
                add(draftItemId(resolvedTurnId))
                if (resolvedTurnId != null) add(draftItemId(null))
            }
            draftIds.forEach { draftId ->
                val existingDraft = timelineDao.getItem(key.serverId, key.profileName, key.sessionId, draftId)
                if (existingDraft != null && existingDraft.status == "pending") {
                    timelineDao.deleteItem(key.serverId, key.profileName, key.sessionId, draftId)
                }
            }

            if (!sanitizedReasoning.isNullOrBlank()) {
                val reasoningId = "reasoning:${resolvedTurnId ?: serverRowId ?: nowMs}"
                timelineDao.upsertDeduped(
                    TimelineItemEntity(
                        serverId = key.serverId,
                        profileName = key.profileName,
                        sessionId = key.sessionId,
                        itemId = reasoningId,
                        turnId = resolvedTurnId,
                        submissionId = submissionId,
                        role = "assistant",
                        itemKind = "reasoning",
                        content = sanitizedReasoning,
                        status = status,
                        seq = resolvedSeq,
                        createdAt = maxOf(0L, createdAt - 1L),
                        updatedAt = nowMs,
                    )
                )
            }

            if (!sanitizedBody.isNullOrEmpty()) {
                val itemId = when {
                    serverRowId != null -> "row:$serverRowId"
                    resolvedTurnId != null -> "turn:$resolvedTurnId"
                    submissionId != null -> "assistant:$submissionId"
                    else -> "assistant:$nowMs"
                }
                val item = TimelineItemEntity(
                    serverId = key.serverId,
                    profileName = key.profileName,
                    sessionId = key.sessionId,
                    itemId = itemId,
                    serverRowId = serverRowId,
                    submissionId = submissionId,
                    turnId = resolvedTurnId,
                    role = "assistant",
                    itemKind = "text",
                    content = sanitizedBody,
                    renderedContent = DatabaseSecretGuard.redactNullable(
                        renderedContent ?: clearedOverlay?.renderedText
                    ),
                    displayKind = clearedOverlay?.displayKind,
                    interrupted = interrupted,
                    status = status,
                    seq = resolvedSeq,
                    createdAt = createdAt,
                    updatedAt = nowMs,
                )
                persistedMain = timelineDao.upsertDeduped(item)
            }

            if (userRowId != null) {
                val existingByServerRow = timelineDao.findByServerRowId(
                    serverId = key.serverId,
                    profileName = key.profileName,
                    sessionId = key.sessionId,
                    serverRowId = userRowId,
                )
                val matchedBySubmission = submissionId?.let { sid ->
                    timelineDao.getItem(key.serverId, key.profileName, key.sessionId, "user:$sid")
                        ?: timelineDao.listSessionItems(key.serverId, key.profileName, key.sessionId)
                            .lastOrNull { it.role == "user" && it.submissionId == sid }
                }
                if (existingByServerRow != null) {
                    if (matchedBySubmission != null && matchedBySubmission.itemId != existingByServerRow.itemId) {
                        timelineDao.deleteItem(
                            serverId = key.serverId,
                            profileName = key.profileName,
                            sessionId = key.sessionId,
                            itemId = matchedBySubmission.itemId,
                        )
                    }
                    val mergedSubmissionId = existingByServerRow.submissionId
                        ?: matchedBySubmission?.submissionId
                        ?: submissionId
                    val mergedCreatedAt = matchedBySubmission?.let {
                        minOf(existingByServerRow.createdAt, it.createdAt)
                    } ?: existingByServerRow.createdAt
                    if (
                        mergedSubmissionId != existingByServerRow.submissionId ||
                        existingByServerRow.status != "committed" ||
                        mergedCreatedAt != existingByServerRow.createdAt
                    ) {
                        timelineDao.upsertItemRaw(
                            existingByServerRow.copy(
                                submissionId = mergedSubmissionId,
                                status = "committed",
                                createdAt = mergedCreatedAt,
                                updatedAt = nowMs,
                            )
                        )
                    }
                } else {
                    val matchedUser = matchedBySubmission
                        ?: timelineDao.listSessionItems(key.serverId, key.profileName, key.sessionId)
                            .lastOrNull { it.role == "user" && it.serverRowId == null }
                    if (matchedUser != null && matchedUser.serverRowId == null) {
                        timelineDao.upsertDeduped(
                            matchedUser.copy(
                                serverRowId = userRowId,
                                submissionId = matchedUser.submissionId ?: submissionId,
                                status = "committed",
                                updatedAt = nowMs,
                            )
                        )
                    }
                }
            }

            if (resolvedSeq != null) {
                sessionDao.advanceReplayCursor(
                    serverId = key.serverId,
                    profileName = key.profileName,
                    sessionId = key.sessionId,
                    epoch = resolvedEpoch,
                    seq = resolvedSeq,
                )
            }
            refreshSessionSummaryLocked(key, isRunning = false, nowMs = nowMs)
        }
        return persistedMain
    }

    /**
     * Atomically commits `tool.complete` / `tool.completed` to Room and clears the in-flight tool
     * from [LiveTimelineOverlay] (`WAVE2_ANDROID_SPEC.md` §4.3).
     */
    suspend fun commitToolComplete(
        key: SessionKey,
        toolId: String,
        toolName: String,
        toolArgsJson: String? = null,
        toolResultSummary: String? = null,
        inlineDiff: String? = null,
        seq: Long? = null,
        replayEpoch: String? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): TimelineItemEntity {
        val inFlight = overlay.consumeTool(key, toolId)
        val sanitizedArgs = DatabaseSecretGuard.redactToolArgs(toolName, toolArgsJson ?: inFlight?.argsJson)
        val sanitizedSummary = DatabaseSecretGuard.redactNullable(toolResultSummary ?: inFlight?.message)
        val sanitizedDiff = DatabaseSecretGuard.redactNullable(inlineDiff)
        val item = TimelineItemEntity(
            serverId = key.serverId,
            profileName = key.profileName,
            sessionId = key.sessionId,
            itemId = "tool:$toolId",
            role = "tool",
            itemKind = "tool_call",
            content = sanitizedSummary ?: toolName,
            toolName = toolName,
            toolCallId = toolId,
            toolArgsJson = sanitizedArgs,
            toolResultSummary = sanitizedSummary,
            inlineDiff = sanitizedDiff,
            status = "committed",
            seq = seq,
            createdAt = inFlight?.startedAtMs ?: nowMs,
            updatedAt = nowMs,
        )
        var persisted = item
        transactionDao.runInTransaction {
            persisted = timelineDao.upsertDeduped(item)
            if (seq != null) {
                sessionDao.advanceReplayCursor(
                    serverId = key.serverId,
                    profileName = key.profileName,
                    sessionId = key.sessionId,
                    epoch = replayEpoch,
                    seq = seq,
                )
            }
            refreshSessionSummaryLocked(key, isRunning = true, nowMs = nowMs)
        }
        return persisted
    }

    suspend fun commitVoiceTranscriptTurn(
        key: SessionKey,
        clientTurnId: String,
        role: String,
        text: String,
        serverRowId: Long? = null,
        interrupted: Boolean = false,
        status: String = "committed",
        seq: Long? = null,
        replayEpoch: String? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): TimelineItemEntity {
        require(role == "user" || role == "assistant") {
            "Voice transcript role must be 'user' or 'assistant', got '$role'"
        }
        val sanitizedText = DatabaseSecretGuard.redactSecrets(text)
        val item = TimelineItemEntity(
            serverId = key.serverId,
            profileName = key.profileName,
            sessionId = key.sessionId,
            itemId = "voice:$clientTurnId",
            serverRowId = serverRowId,
            clientTurnId = clientTurnId,
            role = role,
            itemKind = "voice_transcript",
            content = sanitizedText,
            interrupted = interrupted,
            status = status,
            seq = seq,
            createdAt = nowMs,
            updatedAt = nowMs,
        )
        var persisted = item
        transactionDao.runInTransaction {
            persisted = timelineDao.upsertDeduped(item)
            if (seq != null) {
                sessionDao.advanceReplayCursor(
                    serverId = key.serverId,
                    profileName = key.profileName,
                    sessionId = key.sessionId,
                    epoch = replayEpoch,
                    seq = seq,
                )
            }
            refreshSessionSummaryLocked(key, isRunning = false, nowMs = nowMs)
        }
        return persisted
    }

    /**
     * Checkpoints any non-empty streaming draft from [LiveTimelineOverlay] to Room on Android
     * lifecycle pause so partial assistant responses survive process eviction without per-token
     * writes during active streaming (`WAVE2_ANDROID_SPEC.md` §4.3).
     *
     * @return number of session drafts checkpointed to SQLite.
     */
    suspend fun onLifecyclePause(nowMs: Long = System.currentTimeMillis()): Int {
        val snapshots = overlay.snapshotAll().filterValues { it.accumulatedText.isNotBlank() }
        if (snapshots.isEmpty()) return 0

        var written = 0
        transactionDao.runInTransaction {
            for ((key, live) in snapshots) {
                sessionDao.getSession(key.serverId, key.profileName, key.sessionId) ?: continue
                val checkpoint = TimelineItemEntity(
                    serverId = key.serverId,
                    profileName = key.profileName,
                    sessionId = key.sessionId,
                    itemId = draftItemId(live.turnId),
                    turnId = live.turnId,
                    role = "assistant",
                    itemKind = "text",
                    content = DatabaseSecretGuard.redactSecrets(live.accumulatedText),
                    renderedContent = DatabaseSecretGuard.redactNullable(live.renderedText),
                    displayKind = live.displayKind,
                    status = "pending",
                    seq = live.lastSeq,
                    createdAt = live.startedAtMs.takeIf { it > 0L } ?: nowMs,
                    updatedAt = nowMs,
                )
                timelineDao.upsertDeduped(checkpoint)
                if (live.lastSeq != null) {
                    sessionDao.advanceReplayCursor(
                        serverId = key.serverId,
                        profileName = key.profileName,
                        sessionId = key.sessionId,
                        epoch = live.replayEpoch,
                        seq = live.lastSeq,
                    )
                }
                written += 1
            }
        }
        return written
    }

    suspend fun upsertPendingServerRequest(request: PendingServerRequestEntity) {
        DatabaseSecretGuard.validatePendingServerRequest(request)
        pendingRequestDao.upsertRequest(request)
    }

    suspend fun resolvePendingServerRequest(
        serverId: String,
        requestId: String,
        status: String = "submitted",
        nowMs: Long = System.currentTimeMillis(),
    ) {
        pendingRequestDao.updateStatus(serverId, requestId, status, nowMs)
    }

    suspend fun cancelPendingServerRequests(
        serverId: String,
        requestIds: List<String>,
        status: String = "cancelled",
        nowMs: Long = System.currentTimeMillis(),
    ) {
        if (requestIds.isEmpty()) return
        pendingRequestDao.updateStatuses(serverId, requestIds, status, nowMs)
    }

    suspend fun enqueueOutboundAction(action: PendingOutboundActionEntity) {
        DatabaseSecretGuard.validateOutboundAction(action)
        outboundActionDao.enqueue(action)
    }

    suspend fun markOutboundActionInFlight(
        idempotencyKey: String,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        outboundActionDao.updateStatus(
            idempotencyKey = idempotencyKey,
            status = "in_flight",
            attemptIncrement = 1,
            attemptAt = nowMs,
        )
    }

    suspend fun ackOutboundAction(
        idempotencyKey: String,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        outboundActionDao.updateStatus(
            idempotencyKey = idempotencyKey,
            status = "acked",
            attemptIncrement = 0,
            attemptAt = nowMs,
        )
    }

    suspend fun markOutboundActionFailed(
        idempotencyKey: String,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        outboundActionDao.updateStatus(
            idempotencyKey = idempotencyKey,
            status = "failed",
            attemptIncrement = 0,
            attemptAt = nowMs,
        )
    }

    /**
     * Wipes all Room rows (`CASCADE` across endpoints, profiles, sessions, timeline items,
     * pending server requests, and outbound actions) plus volatile overlay/activity caches for
     * [serverId] (`WAVE2_ANDROID_SPEC.md` §4.4).
     */
    suspend fun unpairAndWipeServer(serverId: String) {
        overlay.clearServer(serverId)
        activitySnapshots.keys.removeIf { it.first == serverId }
        serverDao.deleteServer(serverId)
    }

    /**
     * Trims cached `timeline_items` for inactive sessions older than `nowMs - maxAgeMs` (or beyond
     * [keepPerProfile] most-recent sessions per profile), preserving pinned sessions, canonical
     * `Bot Chat` sessions, and any session with unacked outbound actions
     * (`WAVE2_ANDROID_SPEC.md` §4.4).
     *
     * @return total number of `timeline_items` rows pruned.
     */
    suspend fun pruneInactiveSessions(
        maxAgeMs: Long,
        keepPerProfile: Int = 100,
        nowMs: Long = System.currentTimeMillis(),
    ): Int {
        require(maxAgeMs >= 0L) { "maxAgeMs must be non-negative" }
        require(keepPerProfile >= 0) { "keepPerProfile must be non-negative" }
        val cutoffMs = nowMs - maxAgeMs
        var prunedItems = 0

        transactionDao.runInTransaction {
            val allServers = serverDao.listServers()
            for (server in allServers) {
                val profiles = profileDao.listProfiles(server.serverId)
                for (profile in profiles) {
                    val sessions = sessionDao.listSessions(server.serverId, profile.name)
                        .sortedByDescending { it.lastActiveAt }
                    sessions.forEachIndexed { index, session ->
                        val isBotChat = session.isCanonicalBotChat || session.title.trim() == "Bot Chat"
                        if (session.isPinned || isBotChat || session.isRunning) {
                            return@forEachIndexed
                        }
                        val beyondKeepLimit = index >= keepPerProfile
                        val expiredByAge = session.lastActiveAt < cutoffMs
                        if (!beyondKeepLimit && !expiredByAge) {
                            return@forEachIndexed
                        }
                        val pendingOutbox = outboundActionDao.countPendingForSession(
                            serverId = session.serverId,
                            profileName = session.profileName,
                            sessionId = session.sessionId,
                        )
                        if (pendingOutbox > 0) {
                            return@forEachIndexed
                        }
                        prunedItems += timelineDao.deleteSessionItems(
                            serverId = session.serverId,
                            profileName = session.profileName,
                            sessionId = session.sessionId,
                        )
                    }
                }
            }
        }
        return prunedItems
    }

    private suspend fun refreshSessionSummaryLocked(
        key: SessionKey,
        isRunning: Boolean?,
        nowMs: Long?,
    ) {
        val items = timelineDao.listSessionItems(key.serverId, key.profileName, key.sessionId)
        val preview = items.lastOrNull { it.role == "assistant" || it.role == "user" }
            ?.content
            ?.lineSequence()
            ?.firstOrNull { it.isNotBlank() }
            ?.take(160)
            .orEmpty()
        sessionDao.updateSessionSummary(
            serverId = key.serverId,
            profileName = key.profileName,
            sessionId = key.sessionId,
            preview = preview,
            isRunning = isRunning,
            messageCount = items.size,
            nowMs = nowMs,
        )
    }

    private fun mergeCommittedWithLiveOverlay(
        key: SessionKey,
        committed: List<TimelineItemEntity>,
        live: LiveStreamOverlay,
    ): List<TimelineItemEntity> {
        val activeDraftId = draftItemId(live.turnId)
        val filteredCommitted = committed.filterNot { it.itemId == activeDraftId && it.status == "pending" }
        val baseTime = maxOf(
            filteredCommitted.maxOfOrNull { it.createdAt } ?: 0L,
            live.startedAtMs,
        )

        val result = ArrayList<TimelineItemEntity>(filteredCommitted.size + live.inFlightTools.size + 2)
        result.addAll(filteredCommitted)

        if (live.reasoningText.isNotEmpty() || live.thinkingText.isNotEmpty()) {
            val combinedReasoning = buildString {
                if (live.reasoningText.isNotEmpty()) append(live.reasoningText)
                if (live.thinkingText.isNotEmpty()) {
                    if (isNotEmpty()) append('\n')
                    append(live.thinkingText)
                }
            }
            result.add(
                TimelineItemEntity(
                    serverId = key.serverId,
                    profileName = key.profileName,
                    sessionId = key.sessionId,
                    itemId = "live:reasoning:${live.turnId ?: "active"}",
                    turnId = live.turnId,
                    role = "assistant",
                    itemKind = "reasoning",
                    content = combinedReasoning,
                    status = "streaming",
                    seq = live.lastSeq,
                    createdAt = baseTime,
                    updatedAt = live.updatedAtMs,
                )
            )
        }

        live.inFlightTools.values.sortedBy { it.startedAtMs }.forEachIndexed { idx, tool ->
            result.add(
                TimelineItemEntity(
                    serverId = key.serverId,
                    profileName = key.profileName,
                    sessionId = key.sessionId,
                    itemId = "live:tool:${tool.toolId}",
                    role = "tool",
                    itemKind = "tool_call",
                    content = tool.message ?: tool.preview ?: tool.name,
                    toolName = tool.name,
                    toolCallId = tool.toolId,
                    toolArgsJson = tool.argsJson,
                    toolResultSummary = tool.message,
                    status = "streaming",
                    seq = live.lastSeq,
                    createdAt = baseTime + idx + 1L,
                    updatedAt = tool.updatedAtMs,
                )
            )
        }

        if (live.accumulatedText.isNotEmpty()) {
            result.add(
                TimelineItemEntity(
                    serverId = key.serverId,
                    profileName = key.profileName,
                    sessionId = key.sessionId,
                    itemId = "live:turn:${live.turnId ?: "active"}",
                    turnId = live.turnId,
                    role = "assistant",
                    itemKind = "text",
                    content = live.accumulatedText,
                    renderedContent = live.renderedText,
                    displayKind = live.displayKind,
                    status = "streaming",
                    seq = live.lastSeq,
                    createdAt = baseTime + live.inFlightTools.size + 2L,
                    updatedAt = live.updatedAtMs,
                )
            )
        }

        return result
    }

    private fun draftItemId(turnId: String?): String =
        "draft:${turnId ?: "active"}"
}
