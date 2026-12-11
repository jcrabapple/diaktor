package com.hermes.android.audio.chained

import com.hermes.android.protocol.model.GatewayEvent
import com.hermes.android.protocol.model.JsonRpcGatewayException
import com.hermes.android.protocol.model.PromptSubmitParams
import com.hermes.android.protocol.model.PromptSubmitResult
import com.hermes.android.protocol.model.SessionInterruptResult
import com.hermes.android.protocol.model.SessionSnapshotResult
import com.hermes.android.protocol.ws.ConnectionState
import com.hermes.android.protocol.ws.JsonRpcGatewayClient
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

interface ChainedVoiceGatewayAdapter {
    val state: StateFlow<ConnectionState>
    val events: Flow<GatewayEvent>
    suspend fun resumeSession(
        sessionId: String,
        profile: String? = null,
        omitMessages: Boolean? = true,
    ): SessionSnapshotResult

    suspend fun createSession(
        profile: String? = null,
        title: String? = null,
    ): SessionSnapshotResult

    suspend fun submitPrompt(params: PromptSubmitParams): PromptSubmitResult
    suspend fun interruptSession(sessionId: String, profile: String? = null): SessionInterruptResult
}

class JsonRpcChainedVoiceGatewayAdapter(
    private val client: JsonRpcGatewayClient,
) : ChainedVoiceGatewayAdapter {
    override val state: StateFlow<ConnectionState> get() = client.state
    override val events: Flow<GatewayEvent> get() = client.events

    override suspend fun resumeSession(
        sessionId: String,
        profile: String?,
        omitMessages: Boolean?,
    ): SessionSnapshotResult = client.resumeSession(
        sessionId = sessionId,
        profile = profile,
        omitMessages = omitMessages,
    )

    override suspend fun createSession(
        profile: String?,
        title: String?,
    ): SessionSnapshotResult = client.createSession(profile = profile, title = title)

    override suspend fun submitPrompt(params: PromptSubmitParams): PromptSubmitResult =
        client.submitPrompt(params)

    override suspend fun interruptSession(
        sessionId: String,
        profile: String?,
    ): SessionInterruptResult = client.interruptSession(sessionId = sessionId, profile = profile)
}

/**
 * Coordinates a single chained-voice agent turn over `/api/ws` with:
 * - Full activity tracking across all session-scoped events (thinking, reasoning, tools, subagents,
 *   terminal output, approvals, status updates).
 * - Liveness-probing watchdog: when a turn is quiet for [probeSilenceMs] while connected (e.g.
 *   long thinking or background tool execution), probes `session.resume` instead of killing the
 *   turn — keeping the call alive as long as Hermes reports `running == true`.
 * - Mid-turn WebSocket reconnect recovery: automatically re-subscribes via `session.resume` using
 *   the durable stored session ID and recovers any reply that finished during a brief network blip.
 */
class ChainedVoiceTurnRunner(
    private val scope: CoroutineScope,
    private val gateway: ChainedVoiceGatewayAdapter,
    private val connectWaitMs: Long = DEFAULT_CONNECT_WAIT_MS,
    private val probeSilenceMs: Long = DEFAULT_PROBE_SILENCE_MS,
    private val disconnectGraceMs: Long = DEFAULT_DISCONNECT_GRACE_MS,
    private val watchdogTickMs: Long = DEFAULT_WATCHDOG_TICK_MS,
    private val maxTurnDurationMs: Long = DEFAULT_MAX_TURN_DURATION_MS,
    private val sessionTitle: String = "Voice Chat",
    private val submissionIdPrefix: String = "voice",
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    data class AttachedVoiceSession(
        val runtimeSessionId: String,
        val storedSessionId: String,
    )

    private val attachedSessions = ConcurrentHashMap<String, AttachedVoiceSession>()
    private val attachMutex = Mutex()

    init {
        // Server-side WS subscriptions reset whenever the socket disconnects or reconnects on a
        // new connection generation (even when StateFlow conflates intermediate Reconnecting states).
        scope.launch {
            var lastConnectedGeneration = -1L
            gateway.state.collect { st ->
                if (st !is ConnectionState.Connected) {
                    lastConnectedGeneration = -1L
                    attachedSessions.clear()
                } else if (st.connectionGeneration != lastConnectedGeneration) {
                    lastConnectedGeneration = st.connectionGeneration
                    attachedSessions.clear()
                }
            }
        }
    }

    /**
     * Clears any cached voice session so the next voice call creates a brand-new session instead
     * of resuming a previous call or text chat.
     */
    fun resetSession(profile: String? = null) {
        if (profile.isNullOrBlank()) {
            attachedSessions.clear()
        } else {
            attachedSessions.remove(profile)
        }
    }

    fun getAttachedSession(profile: String): AttachedVoiceSession? = attachedSessions[profile]

    suspend fun ensureAttachedSession(
        profile: String,
        preferredSessionId: String?,
        forceCreateNew: Boolean = false,
        onSessionResolved: (runtimeSessionId: String, storedSessionId: String) -> Unit = { _, _ -> },
    ): AttachedVoiceSession = attachMutex.withLock {
        if (!forceCreateNew) {
            val current = preferredSessionId?.takeIf {
                it.isNotBlank() && it != "live" && !isOfflinePlaceholderSessionId(it)
            }
            val cached = attachedSessions[profile]
            if (current != null && cached != null &&
                (cached.runtimeSessionId == current || cached.storedSessionId == current)
            ) {
                return@withLock cached
            }
            if (current != null) {
                val resumed = runCatchingCancellable {
                    gateway.resumeSession(current, profile = profile, omitMessages = true)
                }.getOrNull()
                if (resumed != null) {
                    val resolved = AttachedVoiceSession(
                        runtimeSessionId = resumed.sessionId,
                        storedSessionId = resumed.canonicalStoredSessionId,
                    )
                    attachedSessions[profile] = resolved
                    onSessionResolved(resolved.runtimeSessionId, resolved.storedSessionId)
                    return@withLock resolved
                }
            }
            if (cached != null) {
                return@withLock cached
            }
        }
        val created = gateway.createSession(profile = profile, title = sessionTitle)
        val resolved = AttachedVoiceSession(
            runtimeSessionId = created.sessionId,
            storedSessionId = created.canonicalStoredSessionId,
        )
        attachedSessions[profile] = resolved
        onSessionResolved(resolved.runtimeSessionId, resolved.storedSessionId)
        resolved
    }

    suspend fun streamAgentReply(
        profile: String,
        preferredSessionId: String?,
        transcript: String,
        onSessionResolved: (runtimeSessionId: String, storedSessionId: String) -> Unit = { _, _ -> },
        onToolActivity: (List<String>) -> Unit = {},
        onDelta: (delta: String, fullSoFar: String) -> Unit,
    ): String {
        if (gateway.state.value !is ConnectionState.Connected) {
            withTimeoutOrNull(connectWaitMs) {
                gateway.state.first {
                    it is ConnectionState.Connected || it is ConnectionState.AuthRevoked
                }
            }
        }
        if (gateway.state.value is ConnectionState.AuthRevoked) {
            return MSG_AUTH_EXPIRED
        }

        val initialAttached = ensureAttachedSession(
            profile = profile,
            preferredSessionId = preferredSessionId,
            forceCreateNew = false,
            onSessionResolved = onSessionResolved,
        )
        val activeRuntimeSid = AtomicReference(initialAttached.runtimeSessionId)
        val activeStoredSid = AtomicReference(initialAttached.storedSessionId)

        val replyDeferred = CompletableDeferred<String>()
        val partialLock = Any()
        val partialBuilder = StringBuilder()
        val runningTools = LinkedHashMap<String, String>()
        val promptSubmitted = AtomicBoolean(false)
        val turnStartedAtMs = clockMs()
        val lastActivityMs = AtomicLong(turnStartedAtMs)
        val disconnectedSinceMs = AtomicLong(
            if (gateway.state.value is ConnectionState.Connected) 0L else turnStartedAtMs
        )
        val needsReattach = AtomicBoolean(false)

        fun matchesActiveSession(eventSid: String): Boolean {
            if (eventSid.isBlank()) return false
            return eventSid == activeRuntimeSid.get() || eventSid == activeStoredSid.get()
        }

        fun snapshotPartial(): String = synchronized(partialLock) { partialBuilder.toString() }

        fun clearToolsAndNotify() {
            val hadTools = synchronized(partialLock) {
                val nonEmpty = runningTools.isNotEmpty()
                runningTools.clear()
                nonEmpty
            }
            if (hadTools) {
                onToolActivity(emptyList())
            }
        }

        fun emitMissingReplyDelta(finalText: String) {
            if (finalText.isBlank()) return
            val existing = snapshotPartial()
            val suffix = when {
                existing.isEmpty() -> finalText
                finalText.startsWith(existing) -> finalText.substring(existing.length)
                else -> ""
            }
            if (suffix.isNotEmpty()) {
                val updated = synchronized(partialLock) {
                    partialBuilder.append(suffix)
                    partialBuilder.toString()
                }
                onDelta(suffix, updated)
            }
        }

        suspend fun probeAndMaybeRecover(): ProbeOutcome {
            val targetId = activeStoredSid.get().ifBlank { activeRuntimeSid.get() }
            val resumed = try {
                gateway.resumeSession(targetId, profile = profile, omitMessages = true)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                return ProbeOutcome.Failed
            }

            val updatedAttached = AttachedVoiceSession(
                runtimeSessionId = resumed.sessionId,
                storedSessionId = resumed.canonicalStoredSessionId,
            )
            activeRuntimeSid.set(updatedAttached.runtimeSessionId)
            activeStoredSid.set(updatedAttached.storedSessionId)
            attachedSessions[profile] = updatedAttached
            onSessionResolved(updatedAttached.runtimeSessionId, updatedAttached.storedSessionId)

            if (resumed.running) {
                lastActivityMs.set(clockMs())
                return ProbeOutcome.StillRunning
            }

            // Turn is no longer running on the server; fetch messages once to recover any completed reply.
            val fullSnapshot = runCatchingCancellable {
                gateway.resumeSession(updatedAttached.storedSessionId, profile = profile, omitMessages = false)
            }.getOrNull() ?: resumed
            val recovered = extractCompletedAssistantReply(
                snapshot = fullSnapshot,
                submittedTranscript = transcript,
                partialSoFar = snapshotPartial(),
            )
            return if (!recovered.isNullOrBlank()) {
                ProbeOutcome.Completed(recovered)
            } else {
                ProbeOutcome.IdleNoReply
            }
        }

        // Start collector UNDISPATCHED so it subscribes to SharedFlow BEFORE submitPrompt fires.
        val collector = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            gateway.events.collect { ev ->
                if (!promptSubmitted.get() || !matchesActiveSession(ev.meta.sessionId)) {
                    return@collect
                }
                // Any event for this session proves Hermes is actively working on this turn.
                lastActivityMs.set(clockMs())
                when (ev) {
                    is GatewayEvent.MessageDelta -> {
                        val chunk = ev.payload.text ?: ev.payload.rendered.orEmpty()
                        if (chunk.isNotEmpty()) {
                            val fullSoFar = synchronized(partialLock) {
                                partialBuilder.append(chunk)
                                partialBuilder.toString()
                            }
                            onDelta(chunk, fullSoFar)
                        }
                    }
                    is GatewayEvent.ToolStart -> {
                        val label = ev.payload.name.replace('_', ' ').trim().ifBlank { "tool" }
                        val snapshot = synchronized(partialLock) {
                            runningTools[ev.payload.toolId] = label
                            runningTools.values.toList()
                        }
                        onToolActivity(snapshot)
                    }
                    is GatewayEvent.ToolComplete -> {
                        val snapshot = synchronized(partialLock) {
                            runningTools.remove(ev.payload.toolId)
                            runningTools.values.toList()
                        }
                        onToolActivity(snapshot)
                    }
                    is GatewayEvent.MessageComplete -> {
                        clearToolsAndNotify()
                        val payloadText = (ev.payload.text as? JsonPrimitive)?.contentOrNull
                            ?: ev.payload.rendered
                            ?: ev.payload.error
                            ?: ""
                        val finalText = payloadText.ifBlank { snapshotPartial() }
                        if (!replyDeferred.isCompleted) {
                            replyDeferred.complete(finalText)
                        }
                    }
                    is GatewayEvent.ErrorEvent -> {
                        clearToolsAndNotify()
                        if (!replyDeferred.isCompleted) {
                            replyDeferred.complete(ev.payload.message.ifBlank { "Agent returned an error." })
                        }
                    }
                    else -> Unit
                }
            }
        }

        val reconnectWatcher = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            gateway.state.collect { st ->
                if (replyDeferred.isCompleted) return@collect
                when (st) {
                    is ConnectionState.AuthRevoked -> {
                        clearToolsAndNotify()
                        if (!replyDeferred.isCompleted) {
                            replyDeferred.complete(MSG_AUTH_EXPIRED)
                        }
                    }
                    is ConnectionState.Connected -> {
                        disconnectedSinceMs.set(0L)
                        if (needsReattach.compareAndSet(true, false) &&
                            promptSubmitted.get() &&
                            !replyDeferred.isCompleted
                        ) {
                            when (val outcome = probeAndMaybeRecover()) {
                                is ProbeOutcome.StillRunning -> Unit
                                is ProbeOutcome.Completed -> {
                                    if (!replyDeferred.isCompleted) {
                                        clearToolsAndNotify()
                                        emitMissingReplyDelta(outcome.text)
                                        replyDeferred.complete(outcome.text)
                                    }
                                }
                                is ProbeOutcome.IdleNoReply -> {
                                    // Give any in-flight MessageComplete a brief window before watchdog settles.
                                    lastActivityMs.set(clockMs())
                                }
                                ProbeOutcome.Failed -> {
                                    needsReattach.set(true)
                                }
                            }
                        }
                    }
                    else -> {
                        disconnectedSinceMs.compareAndSet(0L, clockMs())
                        needsReattach.set(true)
                    }
                }
            }
        }

        val watchdog = scope.launch {
            var consecutiveProbeFailures = 0
            var consecutiveIdleProbes = 0
            while (!replyDeferred.isCompleted) {
                delay(watchdogTickMs)
                if (replyDeferred.isCompleted) break

                val now = clockMs()
                if (now - turnStartedAtMs >= maxTurnDurationMs) {
                    clearToolsAndNotify()
                    runCatchingCancellable {
                        gateway.interruptSession(activeRuntimeSid.get(), profile = profile)
                    }
                    if (!replyDeferred.isCompleted) {
                        replyDeferred.complete(MSG_TURN_TOO_LONG)
                    }
                    break
                }

                val discSince = disconnectedSinceMs.get()
                if (discSince > 0L) {
                    if (now - discSince >= disconnectGraceMs) {
                        clearToolsAndNotify()
                        if (!replyDeferred.isCompleted) {
                            replyDeferred.complete(MSG_LOST_CONNECTION)
                        }
                        break
                    }
                    continue
                }

                if (now - lastActivityMs.get() >= probeSilenceMs) {
                    when (val outcome = probeAndMaybeRecover()) {
                        is ProbeOutcome.StillRunning -> {
                            consecutiveProbeFailures = 0
                            consecutiveIdleProbes = 0
                        }
                        is ProbeOutcome.Completed -> {
                            if (!replyDeferred.isCompleted) {
                                clearToolsAndNotify()
                                emitMissingReplyDelta(outcome.text)
                                replyDeferred.complete(outcome.text)
                            }
                            break
                        }
                        is ProbeOutcome.IdleNoReply -> {
                            consecutiveProbeFailures = 0
                            consecutiveIdleProbes += 1
                            if (consecutiveIdleProbes >= 2) {
                                clearToolsAndNotify()
                                val fallback = snapshotPartial().ifBlank { MSG_NO_REPLY }
                                if (!replyDeferred.isCompleted) {
                                    replyDeferred.complete(fallback)
                                }
                                break
                            }
                            // Wait one short grace interval in case MessageComplete is already queued.
                            lastActivityMs.set(clockMs() - (probeSilenceMs - watchdogTickMs).coerceAtLeast(0L))
                        }
                        ProbeOutcome.Failed -> {
                            consecutiveProbeFailures += 1
                            if (consecutiveProbeFailures >= 2 && !replyDeferred.isCompleted) {
                                clearToolsAndNotify()
                                replyDeferred.complete(MSG_LOST_CONNECTION)
                                break
                            }
                        }
                    }
                }
            }
        }

        return try {
            suspend fun submitFor(targetSid: String) {
                promptSubmitted.set(true)
                lastActivityMs.set(clockMs())
                gateway.submitPrompt(
                    PromptSubmitParams(
                        sessionId = targetSid,
                        profile = profile,
                        text = transcript,
                        submissionId = "$submissionIdPrefix-${UUID.randomUUID()}",
                        surface = "voice-live",
                        voiceTurn = true,
                    )
                )
            }
            try {
                submitFor(activeRuntimeSid.get())
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                val msg = e.message.orEmpty()
                val isPermissionOrNotFound = (e is JsonRpcGatewayException && (e.isPermissionDenied || e.isNotFound || e.isProfileMismatch)) ||
                    msg.contains("permission_denied", ignoreCase = true) ||
                    msg.contains("permission denied", ignoreCase = true) ||
                    msg.contains("not subscribed", ignoreCase = true) ||
                    msg.contains("not_found", ignoreCase = true)
                if (isPermissionOrNotFound) {
                    attachedSessions.remove(profile)
                    val targetStored = activeStoredSid.get().takeIf {
                        it.isNotBlank() && it != "live" && !isOfflinePlaceholderSessionId(it)
                    }
                    val reattached = if (targetStored != null) {
                        runCatchingCancellable {
                            val resumed = ensureAttachedSession(
                                profile = profile,
                                preferredSessionId = targetStored,
                                forceCreateNew = false,
                                onSessionResolved = onSessionResolved,
                            )
                            activeRuntimeSid.set(resumed.runtimeSessionId)
                            activeStoredSid.set(resumed.storedSessionId)
                            submitFor(resumed.runtimeSessionId)
                        }.isSuccess
                    } else {
                        false
                    }
                    if (!reattached) {
                        attachedSessions.remove(profile)
                        val fresh = ensureAttachedSession(
                            profile = profile,
                            preferredSessionId = null,
                            forceCreateNew = true,
                            onSessionResolved = onSessionResolved,
                        )
                        activeRuntimeSid.set(fresh.runtimeSessionId)
                        activeStoredSid.set(fresh.storedSessionId)
                        submitFor(fresh.runtimeSessionId)
                    }
                } else {
                    throw e
                }
            }
            replyDeferred.await()
        } finally {
            watchdog.cancel()
            reconnectWatcher.cancel()
            collector.cancel()
        }
    }

    private sealed interface ProbeOutcome {
        data object StillRunning : ProbeOutcome
        data class Completed(val text: String) : ProbeOutcome
        data object IdleNoReply : ProbeOutcome
        data object Failed : ProbeOutcome
    }

    private inline fun <T> runCatchingCancellable(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (ce: CancellationException) {
        throw ce
    } catch (t: Throwable) {
        Result.failure(t)
    }

    companion object {
        const val DEFAULT_CONNECT_WAIT_MS = 15_000L
        const val DEFAULT_PROBE_SILENCE_MS = 45_000L
        const val DEFAULT_DISCONNECT_GRACE_MS = 45_000L
        const val DEFAULT_WATCHDOG_TICK_MS = 2_000L
        const val DEFAULT_MAX_TURN_DURATION_MS = 30L * 60L * 1000L

        const val MSG_LOST_CONNECTION =
            "I lost connection to Hermes while waiting for a reply. Please try again."
        const val MSG_AUTH_EXPIRED =
            "Your Hermes session expired. Please reconnect in Diaktor."
        const val MSG_TURN_TOO_LONG =
            "Hermes took too long to respond. Please try again."
        const val MSG_NO_REPLY =
            "I didn't receive a reply from Hermes. Please try again."

        private const val OFFLINE_PREFIX = "offline-"
        private val HERMES_SERVER_LOCAL_ID = Regex("^local-[0-9a-fA-F]{16,}$")

        fun isOfflinePlaceholderSessionId(sessionId: String?): Boolean {
            val id = sessionId?.trim().orEmpty()
            if (id.isEmpty()) return false
            if (id.startsWith(OFFLINE_PREFIX)) return true
            if (!id.startsWith("local-")) return false
            return !HERMES_SERVER_LOCAL_ID.matches(id)
        }

        internal fun extractCompletedAssistantReply(
            snapshot: SessionSnapshotResult,
            submittedTranscript: String,
            partialSoFar: String,
        ): String? {
            val rows = snapshot.displayMessages.ifEmpty { snapshot.messages }
            val normalizedPrompt = normalizeWhitespace(submittedTranscript)
            var matchedUserIdx = -1
            if (normalizedPrompt.isNotEmpty()) {
                for (i in rows.indices.reversed()) {
                    val row = rows[i]
                    val role = (row["role"] as? JsonPrimitive)?.contentOrNull?.lowercase().orEmpty()
                    if (role != "user") continue
                    val text = extractMessageText(row) ?: continue
                    if (normalizeWhitespace(text).equals(normalizedPrompt, ignoreCase = true)) {
                        matchedUserIdx = i
                        break
                    }
                }
            }

            if (matchedUserIdx >= 0) {
                for (i in rows.lastIndex downTo matchedUserIdx + 1) {
                    val row = rows[i]
                    val role = (row["role"] as? JsonPrimitive)?.contentOrNull?.lowercase().orEmpty()
                    val displayKind = (row["display_kind"] as? JsonPrimitive)?.contentOrNull
                    if (role != "assistant" || displayKind.equals("hidden", ignoreCase = true)) continue
                    val text = extractMessageText(row)?.trim()
                    if (!text.isNullOrEmpty()) return text
                }
            }

            return partialSoFar.trim().takeIf { it.isNotEmpty() }
        }

        private fun extractMessageText(row: JsonObject): String? {
            return extractElementText(row["display_content"])
                ?: extractElementText(row["content"])
                ?: (row["text"] as? JsonPrimitive)?.contentOrNull
        }

        private fun extractElementText(element: JsonElement?): String? = when (element) {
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

        private val MULTI_WS_RE = Regex("""\s+""")
        private fun normalizeWhitespace(raw: String): String =
            MULTI_WS_RE.replace(raw.trim(), " ")
    }
}
