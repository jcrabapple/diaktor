package com.hermes.android.audio

import com.hermes.android.audio.bridge.HermesVoiceBridge
import com.hermes.android.audio.bridge.HermesVoiceGatewayAdapter
import com.hermes.android.audio.bridge.VoiceBridgeSessionTarget
import com.hermes.android.audio.wire.GeminiLiveFunctionCall
import com.hermes.android.audio.wire.GeminiLiveFunctionResponse
import com.hermes.android.protocol.model.AdmissionState
import com.hermes.android.protocol.model.ApprovalPendingResult
import com.hermes.android.protocol.model.CanonicalPendingPrompt
import com.hermes.android.protocol.model.CanonicalSessionRef
import com.hermes.android.protocol.model.EventMeta
import com.hermes.android.protocol.model.GatewayEvent
import com.hermes.android.protocol.model.JsonRpcErrorCodes
import com.hermes.android.protocol.model.JsonRpcGatewayException
import com.hermes.android.protocol.model.MessageCompletePayload
import com.hermes.android.protocol.model.PendingApprovalEntry
import com.hermes.android.protocol.model.PromptSubmitParams
import com.hermes.android.protocol.model.PromptSubmitResult
import com.hermes.android.protocol.model.SessionInterruptResult
import com.hermes.android.protocol.model.SessionStatusResult
import com.hermes.android.protocol.model.SubagentListResult
import com.hermes.android.protocol.model.SubagentSnapshot
import com.hermes.android.protocol.model.ToolCompletePayload
import com.hermes.android.protocol.model.ToolStartPayload
import com.hermes.android.protocol.model.VoiceTranscriptAppendParams
import com.hermes.android.protocol.model.VoiceTranscriptAppendResult
import com.hermes.android.protocol.model.VoiceTranscriptRole
import com.hermes.android.protocol.ws.VoiceTurnRequestTracker
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HermesVoiceBridgeAndDedupTest {

    @Test
    fun clientTurnIdReusedStrictlyOnExactRetryAndMintedFreshForDistinctTurns() = runBlocking {
        val idCounter = AtomicInteger(0)
        val tracker = VoiceTurnRequestTracker(idFactory = { "vturn-${idCounter.incrementAndGet()}" })
        val gateway = FakeVoiceGateway()
        gateway.failFirstAppendWithBusy = true

        val bridge = HermesVoiceBridge(
            gateway = gateway,
            targetProvider = { VoiceBridgeSessionTarget(sessionId = "sess-42", profile = "work") },
            turnTracker = tracker,
            busyRetryDelayMs = 1L,
            maxBusyRetries = 2,
        )

        // Turn 1: first attempt hits session_busy, second attempt retries with IDENTICAL client_turn_id!
        bridge.onInputTranscription("Check my open PRs.")
        bridge.onOutputTranscription("Sure, checking now.")
        val firstCommitted = bridge.onTurnBoundary(interrupted = false)

        assertEquals(2, firstCommitted.size)
        // 3 total append RPCs: user (busy), user (retry succeeded), assistant (succeeded).
        assertEquals(3, gateway.transcriptCalls.size)
        assertEquals(
            "Retry after session_busy MUST reuse the exact same client_turn_id",
            gateway.transcriptCalls[0].clientTurnId,
            gateway.transcriptCalls[1].clientTurnId,
        )
        assertEquals(VoiceTranscriptRole.USER, gateway.transcriptCalls[1].role)
        assertEquals("work", gateway.transcriptCalls[1].profile)
        assertNotEquals(
            "Assistant turn MUST receive a distinct client_turn_id",
            gateway.transcriptCalls[1].clientTurnId,
            gateway.transcriptCalls[2].clientTurnId,
        )

        // Turn 2: distinct user utterance MUST mint a fresh client_turn_id (never reuse prior ID).
        bridge.onInputTranscription("Now check CI status.")
        val secondCommitted = bridge.onTurnBoundary(interrupted = false)
        assertEquals(1, secondCommitted.size)
        assertNotEquals(firstCommitted[0].clientTurnId, secondCommitted[0].clientTurnId)
    }

    @Test
    fun hermesDelegateSubmitsVoiceLivePromptSkipsDuplicateTranscriptAndReportsPendingApproval() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val gateway = FakeVoiceGateway()
        val bridge = HermesVoiceBridge(
            gateway = gateway,
            targetProvider = { VoiceBridgeSessionTarget(sessionId = "sess-voice-1", profile = "default") },
        )

        val responseDeferred = CompletableDeferred<GeminiLiveFunctionResponse>()
        val approvalNoticed = CompletableDeferred<String?>()

        try {
            bridge.onInputTranscription("Run the test suite on the server.")
            bridge.handleToolCalls(
                scope = scope,
                calls = listOf(
                    GeminiLiveFunctionCall(
                        id = "call-delegate-1",
                        name = HermesVoiceBridge.TOOL_HERMES_DELEGATE,
                        args = buildJsonObject {
                            put("request", "Run the test suite on the server.")
                            put("urgent", true)
                        },
                    )
                ),
                onToolResponse = { responseDeferred.complete(it) },
                onApprovalPending = { approvalNoticed.complete(it) },
            )

            // Wait until prompt.submit is recorded.
            withTimeout(5_000) { gateway.promptSubmitted.await() }
            assertEquals(1, gateway.interruptCalls.size)

            val submitted = gateway.promptCalls.single()
            assertEquals("voice-live", submitted.surface)
            assertTrue(submitted.voiceTurn)
            assertTrue(submitted.interrupted)
            assertEquals("Run the test suite on the server.", submitted.text)

            // Simulate tool execution, approval prompt, and final message.complete over /api/ws.
            gateway.eventFlow.emit(
                GatewayEvent.ToolStart(
                    meta = EventMeta(sessionId = "sess-voice-1", seq = 1),
                    payload = ToolStartPayload(toolId = "t1", name = "terminal"),
                )
            )
            gateway.eventFlow.emit(
                GatewayEvent.ApprovalRequest(
                    meta = EventMeta(sessionId = "sess-voice-1", seq = 2),
                    payload = CanonicalPendingPrompt(
                        kind = "command",
                        promptId = "ap-1",
                        executionGeneration = 1,
                        choices = listOf("once", "deny"),
                    ),
                )
            )
            gateway.eventFlow.emit(
                GatewayEvent.ToolComplete(
                    meta = EventMeta(sessionId = "sess-voice-1", seq = 3),
                    payload = ToolCompletePayload(toolId = "t1", name = "terminal", summary = "All 35 tests passed"),
                )
            )
            gateway.eventFlow.emit(
                GatewayEvent.MessageComplete(
                    meta = EventMeta(sessionId = "sess-voice-1", seq = 4),
                    payload = MessageCompletePayload(text = JsonPrimitive("All 35 tests passed.")),
                )
            )

            val toolResp = withTimeout(5_000) { responseDeferred.await() }
            assertEquals("call-delegate-1", toolResp.id)
            assertTrue(toolResp.response["ok"]!!.jsonPrimitive.boolean)
            assertEquals("All 35 tests passed.", toolResp.response["response"]!!.jsonPrimitive.content)
            assertTrue(toolResp.response["pending_approval"]!!.jsonPrimitive.boolean)
            assertEquals("command", withTimeout(5_000) { approvalNoticed.await() })

            // Because this turn was delegated via prompt.submit, onTurnBoundary MUST NOT duplicate it via voice.transcript.append.
            val appended = bridge.onTurnBoundary(interrupted = false)
            assertTrue(appended.isEmpty())
            assertTrue(gateway.transcriptCalls.isEmpty())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun hermesStatusAndControlHandleAllowedActionsAndRejectSelfApprovalAttempts() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val gateway = FakeVoiceGateway()
        val bridge = HermesVoiceBridge(
            gateway = gateway,
            targetProvider = { VoiceBridgeSessionTarget(sessionId = "sess-9", profile = "default") },
        )

        try {
            val statusResp = CompletableDeferred<GeminiLiveFunctionResponse>()
            bridge.handleToolCalls(
                scope = scope,
                calls = listOf(
                    GeminiLiveFunctionCall(
                        id = "c-status",
                        name = HermesVoiceBridge.TOOL_HERMES_STATUS,
                        args = buildJsonObject { put("include_subagents", true) },
                    )
                ),
                onToolResponse = { statusResp.complete(it) },
            )
            val status = withTimeout(5_000) { statusResp.await() }
            assertTrue(status.response["ok"]!!.jsonPrimitive.boolean)
            assertEquals(1, status.response["pending_approval_count"]!!.jsonPrimitive.int)
            assertTrue(status.response["cannot_self_approve"]!!.jsonPrimitive.boolean)

            val listPendingResp = CompletableDeferred<GeminiLiveFunctionResponse>()
            bridge.handleToolCalls(
                scope = scope,
                calls = listOf(
                    GeminiLiveFunctionCall(
                        id = "c-pending",
                        name = HermesVoiceBridge.TOOL_HERMES_CONTROL,
                        args = buildJsonObject { put("action", "list_pending") },
                    )
                ),
                onToolResponse = { listPendingResp.complete(it) },
            )
            val pending = withTimeout(5_000) { listPendingResp.await() }
            assertTrue(pending.response["ok"]!!.jsonPrimitive.boolean)
            assertEquals(1, pending.response["pending_count"]!!.jsonPrimitive.int)
            assertTrue(pending.response["cannot_self_approve"]!!.jsonPrimitive.boolean)

            // Attempt to abuse hermes_control with an unauthorized approval action MUST fail closed.
            val forbiddenResp = CompletableDeferred<GeminiLiveFunctionResponse>()
            bridge.handleToolCalls(
                scope = scope,
                calls = listOf(
                    GeminiLiveFunctionCall(
                        id = "c-bad",
                        name = HermesVoiceBridge.TOOL_HERMES_CONTROL,
                        args = buildJsonObject { put("action", "approve_all") },
                    )
                ),
                onToolResponse = { forbiddenResp.complete(it) },
            )
            val forbidden = withTimeout(5_000) { forbiddenResp.await() }
            assertFalse(forbidden.response["ok"]!!.jsonPrimitive.boolean)
            assertEquals("disallowed_control_action", forbidden.response["error"]!!.jsonPrimitive.content)
            assertTrue(forbidden.response["cannot_self_approve"]!!.jsonPrimitive.boolean)
        } finally {
            scope.cancel()
        }
    }

    private class FakeVoiceGateway : HermesVoiceGatewayAdapter {
        val eventFlow = MutableSharedFlow<GatewayEvent>(extraBufferCapacity = 32)
        override val events: Flow<GatewayEvent> = eventFlow

        val promptCalls = CopyOnWriteArrayList<PromptSubmitParams>()
        val transcriptCalls = CopyOnWriteArrayList<VoiceTranscriptAppendParams>()
        val interruptCalls = CopyOnWriteArrayList<String>()
        val promptSubmitted = CompletableDeferred<Unit>()
        var failFirstAppendWithBusy = false
        private val seenTurnIds = HashSet<String>()
        private var failedOnce = false

        override suspend fun submitPrompt(params: PromptSubmitParams): PromptSubmitResult {
            promptCalls.add(params)
            promptSubmitted.complete(Unit)
            return PromptSubmitResult.AdmissionStatus(
                admissionId = "adm-1",
                ref = CanonicalSessionRef(profileId = params.profile ?: "default", sessionId = params.sessionId),
                sequence = 1,
                status = AdmissionState.STARTED,
                authorityEpoch = 1,
                executionGeneration = 1,
            )
        }

        override suspend fun appendVoiceTranscript(params: VoiceTranscriptAppendParams): VoiceTranscriptAppendResult {
            transcriptCalls.add(params)
            if (failFirstAppendWithBusy && !failedOnce) {
                failedOnce = true
                throw JsonRpcGatewayException(
                    code = JsonRpcErrorCodes.AUTHORITY_REFUSAL,
                    rawMessage = "session busy",
                    reason = "session_busy",
                )
            }
            val dedup = !seenTurnIds.add("${params.sessionId}:${params.clientTurnId}")
            return VoiceTranscriptAppendResult(
                sessionId = params.sessionId,
                clientTurnId = params.clientTurnId,
                rowId = transcriptCalls.size.toLong(),
                deduplicated = dedup,
                revision = transcriptCalls.size,
            )
        }

        override suspend fun sessionStatus(sessionId: String, profile: String?): SessionStatusResult =
            SessionStatusResult(output = "Session $sessionId running")

        override suspend fun interruptSession(sessionId: String, profile: String?): SessionInterruptResult {
            interruptCalls.add(sessionId)
            return SessionInterruptResult(status = "interrupted", interrupted = true)
        }

        override suspend fun listSubagents(sessionId: String, profile: String?): SubagentListResult =
            SubagentListResult(
                subagents = listOf(
                    SubagentSnapshot(subagentId = "sub-1", goal = "Inspect diffs", status = "running", lastTool = "read_file")
                )
            )

        override suspend fun listPendingApprovals(sessionId: String, profile: String?): ApprovalPendingResult =
            ApprovalPendingResult(
                approvals = listOf(
                    PendingApprovalEntry(
                        requestId = "req-1",
                        kind = "command",
                        toolName = "terminal",
                        description = "Run rm -rf build/",
                        choices = listOf("once", "deny"),
                    )
                )
            )
    }
}
