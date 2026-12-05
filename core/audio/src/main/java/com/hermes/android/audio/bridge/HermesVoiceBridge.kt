package com.hermes.android.audio.bridge

import com.hermes.android.audio.wire.GeminiLiveFunctionCall
import com.hermes.android.audio.wire.GeminiLiveFunctionResponse
import com.hermes.android.protocol.model.ApprovalPendingResult
import com.hermes.android.protocol.model.GatewayEvent
import com.hermes.android.protocol.model.JsonRpcGatewayException
import com.hermes.android.protocol.model.PromptSubmitParams
import com.hermes.android.protocol.model.PromptSubmitResult
import com.hermes.android.protocol.model.SessionInterruptResult
import com.hermes.android.protocol.model.SessionStatusResult
import com.hermes.android.protocol.model.SubagentListResult
import com.hermes.android.protocol.model.VoiceTranscriptAppendParams
import com.hermes.android.protocol.model.VoiceTranscriptAppendResult
import com.hermes.android.protocol.model.VoiceTranscriptRole
import com.hermes.android.protocol.security.SecretRedactor
import com.hermes.android.protocol.ws.JsonRpcGatewayClient
import com.hermes.android.protocol.ws.VoiceTurnRequestTracker
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Narrow gateway RPC + event adapter allowing [HermesVoiceBridge] to run cleanly against both
 * production [JsonRpcGatewayClient] and deterministic unit-test doubles.
 */
interface HermesVoiceGatewayAdapter {
    val events: Flow<GatewayEvent>
    suspend fun submitPrompt(params: PromptSubmitParams): PromptSubmitResult
    suspend fun appendVoiceTranscript(params: VoiceTranscriptAppendParams): VoiceTranscriptAppendResult
    suspend fun sessionStatus(sessionId: String, profile: String? = null): SessionStatusResult
    suspend fun interruptSession(sessionId: String, profile: String? = null): SessionInterruptResult
    suspend fun listSubagents(sessionId: String, profile: String? = null): SubagentListResult
    suspend fun listPendingApprovals(sessionId: String, profile: String? = null): ApprovalPendingResult
}

class JsonRpcGatewayVoiceAdapter(
    private val client: JsonRpcGatewayClient,
) : HermesVoiceGatewayAdapter {
    override val events: Flow<GatewayEvent> get() = client.events

    override suspend fun submitPrompt(params: PromptSubmitParams): PromptSubmitResult =
        client.submitPrompt(params)

    override suspend fun appendVoiceTranscript(params: VoiceTranscriptAppendParams): VoiceTranscriptAppendResult =
        client.appendVoiceTranscript(params)

    override suspend fun sessionStatus(sessionId: String, profile: String?): SessionStatusResult =
        client.sessionStatus(sessionId = sessionId, profile = profile)

    override suspend fun interruptSession(sessionId: String, profile: String?): SessionInterruptResult =
        client.interruptSession(sessionId = sessionId, profile = profile)

    override suspend fun listSubagents(sessionId: String, profile: String?): SubagentListResult =
        client.listSubagents(sessionId = sessionId, profile = profile)

    override suspend fun listPendingApprovals(sessionId: String, profile: String?): ApprovalPendingResult =
        client.listPendingApprovals(sessionId = sessionId, profile = profile)
}

data class VoiceBridgeSessionTarget(
    val sessionId: String,
    val profile: String? = null,
)

data class CommittedVoiceTurn(
    val role: VoiceTranscriptRole,
    val text: String,
    val clientTurnId: String,
    val rowId: Long,
    val deduplicated: Boolean,
)

/**
 * Bridges Gemini Live's 3 coarse tools (`hermes_delegate`, `hermes_status`, `hermes_control`)
 * to Hermes `/api/ws`, and commits non-delegated spoken turns via `voice.transcript.append`
 * with idempotent `(sessionId, role, text)` `client_turn_id` reuse (`WAVE2_ANDROID_SPEC.md` §0.2 NB4/NB6).
 *
 * Security invariant: voice tools can NEVER self-approve `approval`, `clarify`, `sudo`, `secret`,
 * or `vault.*` prompts.
 */
class HermesVoiceBridge(
    private val gateway: HermesVoiceGatewayAdapter,
    private val targetProvider: suspend () -> VoiceBridgeSessionTarget,
    private val turnTracker: VoiceTurnRequestTracker = VoiceTurnRequestTracker(),
    private val clockEpochSeconds: () -> Double = { System.currentTimeMillis() / 1000.0 },
    private val delegationTimeoutMs: Long = DEFAULT_DELEGATION_TIMEOUT_MS,
    private val busyRetryDelayMs: Long = DEFAULT_BUSY_RETRY_DELAY_MS,
    private val maxBusyRetries: Int = DEFAULT_MAX_BUSY_RETRIES,
) {
    private val transcriptMutex = Mutex()
    private val activeToolJobs = ConcurrentHashMap<String, Job>()

    private val userTranscriptBuffer = StringBuilder()
    private val assistantTranscriptBuffer = StringBuilder()
    private val uncommittedVoiceTurns = ArrayDeque<Pair<VoiceTranscriptRole, String>>()

    @Volatile
    private var currentTurnDelegated = false

    private val _activeTools = MutableStateFlow<List<String>>(emptyList())
    val activeTools: StateFlow<List<String>> = _activeTools.asStateFlow()

    suspend fun onInputTranscription(chunk: String) {
        if (chunk.isEmpty()) return
        transcriptMutex.withLock {
            appendTranscriptionSegment(userTranscriptBuffer, chunk)
        }
    }

    suspend fun onOutputTranscription(chunk: String) {
        if (chunk.isEmpty()) return
        transcriptMutex.withLock {
            appendTranscriptionSegment(assistantTranscriptBuffer, chunk)
        }
    }

    /**
     * Dispatches Gemini Live `toolCall.functionCalls` asynchronously and delivers responses via
     * [onToolResponse], tracking active jobs so `toolCallCancellation` aborts in-flight calls cleanly.
     */
    fun handleToolCalls(
        scope: CoroutineScope,
        calls: List<GeminiLiveFunctionCall>,
        onToolResponse: (GeminiLiveFunctionResponse) -> Unit,
        onApprovalPending: ((toolName: String?) -> Unit)? = null,
    ) {
        for (call in calls) {
            val callId = call.id.ifBlank { "call-${UUID.randomUUID()}" }
            if (call.name == TOOL_HERMES_DELEGATE) {
                currentTurnDelegated = true
            }
            val job = scope.launch {
                try {
                    val responseObj = executeSingleToolCall(
                        call = call,
                        onApprovalPending = onApprovalPending,
                    )
                    onToolResponse(
                        GeminiLiveFunctionResponse(
                            id = callId,
                            name = call.name,
                            response = responseObj,
                        )
                    )
                } catch (_: CancellationException) {
                    // Cancelled by toolCallCancellation or session shutdown; do not send stale toolResponse.
                } catch (t: Throwable) {
                    val safeErr = SecretRedactor.redact(t.message ?: "tool_execution_failed")
                    onToolResponse(
                        GeminiLiveFunctionResponse(
                            id = callId,
                            name = call.name,
                            response = buildJsonObject {
                                put("ok", false)
                                put("error", safeErr)
                            },
                        )
                    )
                } finally {
                    activeToolJobs.remove(callId)
                    refreshActiveToolList()
                }
            }
            activeToolJobs[callId] = job
            refreshActiveToolList()
        }
    }

    fun cancelToolCalls(ids: List<String>) {
        for (id in ids) {
            activeToolJobs.remove(id)?.cancel()
        }
        refreshActiveToolList()
    }

    fun cancelAllToolCalls() {
        val snapshot = activeToolJobs.keys.toList()
        for (id in snapshot) {
            activeToolJobs.remove(id)?.cancel()
        }
        _activeTools.value = emptyList()
    }

    /**
     * Commits non-delegated spoken turns on `turnComplete` or `interrupted` via `voice.transcript.append`.
     * Delegated turns are skipped because `prompt.submit` already persisted them on the backend.
     */
    suspend fun onTurnBoundary(interrupted: Boolean): List<CommittedVoiceTurn> {
        val (wasDelegated, userText, assistantText) = transcriptMutex.withLock {
            val delegated = currentTurnDelegated
            val user = userTranscriptBuffer.toString().trim()
            val assistant = assistantTranscriptBuffer.toString().trim()
            userTranscriptBuffer.setLength(0)
            assistantTranscriptBuffer.setLength(0)
            currentTurnDelegated = false
            Triple(delegated, user, assistant)
        }

        if (wasDelegated) {
            return emptyList()
        }

        val target = targetProvider()
        val committed = mutableListOf<CommittedVoiceTurn>()

        if (userText.isNotEmpty()) {
            commitSingleTurn(
                target = target,
                role = VoiceTranscriptRole.USER,
                text = userText,
                interrupted = interrupted,
            )?.let { committed.add(it) }
        }

        if (assistantText.isNotEmpty()) {
            commitSingleTurn(
                target = target,
                role = VoiceTranscriptRole.ASSISTANT,
                text = assistantText,
                interrupted = interrupted,
            )?.let { committed.add(it) }
        }

        return committed
    }

    /**
     * Retries committing a single voice turn using [VoiceTurnRequestTracker], guaranteeing that
     * exact retries reuse the identical `client_turn_id` while any changed text/role mints a new one.
     */
    suspend fun commitSingleTurn(
        target: VoiceBridgeSessionTarget,
        role: VoiceTranscriptRole,
        text: String,
        interrupted: Boolean,
    ): CommittedVoiceTurn? {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return null

        val turnId = turnTracker.turnIdFor(
            sessionId = target.sessionId,
            role = role,
            text = cleaned,
        )
        val params = VoiceTranscriptAppendParams(
            sessionId = target.sessionId,
            profile = target.profile,
            clientTurnId = turnId,
            role = role,
            text = cleaned,
            timestamp = clockEpochSeconds(),
            interrupted = interrupted,
        )

        var attempt = 0
        while (true) {
            try {
                val result = gateway.appendVoiceTranscript(params)
                turnTracker.acknowledge(turnId)
                return CommittedVoiceTurn(
                    role = role,
                    text = cleaned,
                    clientTurnId = result.clientTurnId,
                    rowId = result.rowId,
                    deduplicated = result.deduplicated,
                )
            } catch (e: JsonRpcGatewayException) {
                if (e.reason == "session_busy" && attempt < maxBusyRetries) {
                    attempt += 1
                    delay(busyRetryDelayMs * attempt)
                    continue
                }
                rememberUncommittedTurn(role, cleaned)
                return null
            } catch (_: Exception) {
                rememberUncommittedTurn(role, cleaned)
                return null
            }
        }
    }

    suspend fun clearTurnBuffers() {
        transcriptMutex.withLock {
            userTranscriptBuffer.setLength(0)
            assistantTranscriptBuffer.setLength(0)
            uncommittedVoiceTurns.clear()
            currentTurnDelegated = false
        }
    }

    private suspend fun executeSingleToolCall(
        call: GeminiLiveFunctionCall,
        onApprovalPending: ((toolName: String?) -> Unit)?,
    ): JsonObject = when (call.name) {
        TOOL_HERMES_DELEGATE -> handleDelegate(call.args, onApprovalPending)
        TOOL_HERMES_STATUS -> handleStatus(call.args)
        TOOL_HERMES_CONTROL -> handleControl(call.args)
        else -> buildJsonObject {
            put("ok", false)
            put("error", "unknown_or_disallowed_tool")
            put("cannot_self_approve", true)
        }
    }

    private suspend fun handleDelegate(
        args: JsonObject,
        onApprovalPending: ((toolName: String?) -> Unit)?,
    ): JsonObject {
        val requestText = args["request"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (requestText.isEmpty()) {
            return buildJsonObject {
                put("ok", false)
                put("error", "missing_request_text")
            }
        }
        val urgent = args["urgent"]?.jsonPrimitive?.booleanOrNull == true
        val target = targetProvider()

        if (urgent) {
            runCatching { gateway.interruptSession(target.sessionId, target.profile) }
        }

        val voiceContext = buildUncommittedVoiceContext()

        val toolsObserved = mutableListOf<String>()
        val deltaAccumulator = StringBuilder()
        var pendingApprovalNoticed = false
        val completion = CompletableDeferred<DelegationCompletion>()

        val collectorScope = CoroutineScope(kotlin.coroutines.coroutineContext)
        val eventJob = collectorScope.launch {
            gateway.events.collect { event ->
                if (event.meta.sessionId != target.sessionId) return@collect
                when (event) {
                    is GatewayEvent.ToolStart -> {
                        toolsObserved.add(event.payload.name)
                        addActiveToolChip(event.payload.name)
                    }
                    is GatewayEvent.ToolComplete -> {
                        removeActiveToolChip(event.payload.name)
                    }
                    is GatewayEvent.ApprovalRequest -> {
                        pendingApprovalNoticed = true
                        onApprovalPending?.invoke(event.payload.kind)
                    }
                    is GatewayEvent.MessageDelta -> {
                        event.payload.text?.let { deltaAccumulator.append(it) }
                    }
                    is GatewayEvent.MessageComplete -> {
                        val finalText = (event.payload.text as? JsonPrimitive)?.contentOrNull
                            ?.takeIf { it.isNotBlank() }
                            ?: deltaAccumulator.toString().trim()
                        val errorText = event.payload.error?.takeIf { it.isNotBlank() }
                        completion.complete(
                            DelegationCompletion(
                                ok = errorText == null,
                                text = finalText,
                                error = errorText,
                                interrupted = event.payload.partial == true,
                            )
                        )
                    }
                    is GatewayEvent.ErrorEvent -> {
                        completion.complete(
                            DelegationCompletion(
                                ok = false,
                                text = deltaAccumulator.toString().trim(),
                                error = event.payload.message,
                                interrupted = false,
                            )
                        )
                    }
                    else -> Unit
                }
            }
        }

        try {
            val submitResult = gateway.submitPrompt(
                PromptSubmitParams(
                    sessionId = target.sessionId,
                    profile = target.profile,
                    text = requestText,
                    submissionId = "vsub-${UUID.randomUUID()}",
                    surface = "voice-live",
                    voiceContext = voiceContext,
                    interrupted = urgent,
                    voiceTurn = true,
                )
            )
            // Uncommitted context has now been delivered to Hermes backend.
            transcriptMutex.withLock { uncommittedVoiceTurns.clear() }

            if (submitResult is PromptSubmitResult.VoiceStopped) {
                return buildJsonObject {
                    put("ok", true)
                    put("voice_stopped", true)
                }
            }

            val outcome = withTimeout(delegationTimeoutMs) {
                completion.await()
            }

            return buildJsonObject {
                put("ok", outcome.ok)
                if (outcome.text.isNotEmpty()) {
                    put("response", SecretRedactor.redact(outcome.text))
                }
                outcome.error?.let { put("error", SecretRedactor.redact(it)) }
                if (outcome.interrupted) {
                    put("interrupted", true)
                }
                if (toolsObserved.isNotEmpty()) {
                    put("tools_used", JsonArray(toolsObserved.distinct().map { JsonPrimitive(it) }))
                }
                if (pendingApprovalNoticed) {
                    put("pending_approval", true)
                    put(
                        "approval_note",
                        "An approval prompt appeared; remind the user to confirm on screen. Never self-approve.",
                    )
                }
            }
        } finally {
            eventJob.cancel()
        }
    }

    private suspend fun handleStatus(args: JsonObject): JsonObject {
        val includeSubagents = args["include_subagents"]?.jsonPrimitive?.booleanOrNull == true
        val target = targetProvider()
        val statusResult = runCatching { gateway.sessionStatus(target.sessionId, target.profile) }.getOrNull()
        val approvalsResult = runCatching { gateway.listPendingApprovals(target.sessionId, target.profile) }.getOrNull()
        val subagentsResult = if (includeSubagents) {
            runCatching { gateway.listSubagents(target.sessionId, target.profile) }.getOrNull()
        } else {
            null
        }

        return buildJsonObject {
            put("ok", true)
            put("status", SecretRedactor.redact(statusResult?.output ?: "unavailable"))
            val pendingApprovals = approvalsResult?.approvals.orEmpty()
            put("pending_approval_count", pendingApprovals.size)
            if (pendingApprovals.isNotEmpty()) {
                put("cannot_self_approve", true)
            }
            if (subagentsResult != null) {
                put("active_subagents", buildJsonArray {
                    for (sub in subagentsResult.subagents) {
                        add(
                            buildJsonObject {
                                put("subagent_id", sub.subagentId)
                                sub.status?.let { put("status", it) }
                                sub.goal?.let { put("goal", SecretRedactor.redact(it)) }
                                sub.lastTool?.let { put("last_tool", it) }
                            }
                        )
                    }
                })
            }
        }
    }

    private suspend fun handleControl(args: JsonObject): JsonObject {
        val action = args["action"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val target = targetProvider()

        return when (action) {
            CONTROL_ACTION_INTERRUPT -> {
                val res = gateway.interruptSession(target.sessionId, target.profile)
                buildJsonObject {
                    put("ok", true)
                    put("action", CONTROL_ACTION_INTERRUPT)
                    put("status", res.status)
                    res.interrupted?.let { put("interrupted", it) }
                }
            }
            CONTROL_ACTION_LIST_PENDING -> {
                val res = gateway.listPendingApprovals(target.sessionId, target.profile)
                buildJsonObject {
                    put("ok", true)
                    put("action", CONTROL_ACTION_LIST_PENDING)
                    put("pending_count", res.approvals.size)
                    put("cannot_self_approve", true)
                    put("approvals", buildJsonArray {
                        for (item in res.approvals) {
                            add(
                                buildJsonObject {
                                    put("request_id", item.requestId)
                                    item.kind?.let { put("kind", it) }
                                    item.toolName?.let { put("tool_name", it) }
                                    if (item.description.isNotBlank()) {
                                        put("description", SecretRedactor.redact(item.description))
                                    }
                                }
                            )
                        }
                    })
                }
            }
            else -> buildJsonObject {
                put("ok", false)
                put("error", "disallowed_control_action")
                put("cannot_self_approve", true)
            }
        }
    }

    private suspend fun rememberUncommittedTurn(role: VoiceTranscriptRole, text: String) {
        transcriptMutex.withLock {
            while (uncommittedVoiceTurns.size >= MAX_UNCOMMITTED_CONTEXT_TURNS) {
                uncommittedVoiceTurns.removeFirst()
            }
            uncommittedVoiceTurns.addLast(role to text)
        }
    }

    private suspend fun buildUncommittedVoiceContext(): String? = transcriptMutex.withLock {
        if (uncommittedVoiceTurns.isEmpty()) return@withLock null
        uncommittedVoiceTurns.joinToString("\n") { (role, txt) ->
            val label = if (role == VoiceTranscriptRole.USER) "User" else "Assistant"
            "$label: $txt"
        }
    }

    private fun appendTranscriptionSegment(target: StringBuilder, segment: String) {
        if (target.isEmpty()) {
            target.append(segment)
            return
        }
        val current = target.toString()
        // If Gemini emits a cumulative update that already begins with the prior buffer, replace cleanly.
        if (segment.length >= current.length && segment.startsWith(current)) {
            target.setLength(0)
            target.append(segment)
        } else {
            target.append(segment)
        }
    }

    private fun addActiveToolChip(name: String) {
        val current = _activeTools.value
        if (name !in current) {
            _activeTools.value = current + name
        }
    }

    private fun removeActiveToolChip(name: String) {
        val current = _activeTools.value
        if (name in current) {
            _activeTools.value = current - name
        }
    }

    private fun refreshActiveToolList() {
        val hasDelegate = activeToolJobs.isNotEmpty()
        if (!hasDelegate) {
            _activeTools.value = emptyList()
        }
    }

    private data class DelegationCompletion(
        val ok: Boolean,
        val text: String,
        val error: String?,
        val interrupted: Boolean,
    )

    companion object {
        const val TOOL_HERMES_DELEGATE = "hermes_delegate"
        const val TOOL_HERMES_STATUS = "hermes_status"
        const val TOOL_HERMES_CONTROL = "hermes_control"

        const val CONTROL_ACTION_INTERRUPT = "interrupt"
        const val CONTROL_ACTION_LIST_PENDING = "list_pending"

        const val DEFAULT_DELEGATION_TIMEOUT_MS = 600_000L
        const val DEFAULT_BUSY_RETRY_DELAY_MS = 150L
        const val DEFAULT_MAX_BUSY_RETRIES = 3
        private const val MAX_UNCOMMITTED_CONTEXT_TURNS = 6
    }
}
