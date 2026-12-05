package com.hermes.android.data.repository

import com.hermes.android.protocol.model.AdmissionState
import com.hermes.android.protocol.model.CanonicalSessionRef
import com.hermes.android.protocol.model.EndpointDescriptor
import com.hermes.android.protocol.model.EndpointKind
import com.hermes.android.protocol.model.EventMeta
import com.hermes.android.protocol.model.GatewayEvent
import com.hermes.android.protocol.model.MessageCompletePayload
import com.hermes.android.protocol.model.MessageDeltaPayload
import com.hermes.android.protocol.model.PromptSubmitParams
import com.hermes.android.protocol.model.PromptSubmitResult
import com.hermes.android.protocol.model.SessionInterruptResult
import com.hermes.android.protocol.model.SessionSnapshotResult
import com.hermes.android.protocol.model.ToolStartPayload
import com.hermes.android.protocol.ws.ConnectionState
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChainedVoiceTurnRunnerTest {

    private class FakeVoiceGateway(
        initialState: ConnectionState = ConnectionState.Connected(
            endpoint = EndpointDescriptor("https://hermes.local", EndpointKind.LAN),
            serverId = "srv-1",
        ),
    ) : ChainedVoiceGatewayAdapter {
        override val state = MutableStateFlow(initialState)
        private val _events = MutableSharedFlow<GatewayEvent>(extraBufferCapacity = 64)
        override val events: Flow<GatewayEvent> = _events

        var onResume: suspend (sessionId: String, profile: String?, omitMessages: Boolean?) -> SessionSnapshotResult = { sid, _, _ ->
            SessionSnapshotResult(sessionId = sid, storedSessionId = "stored-1", running = true)
        }
        var onCreate: suspend (profile: String?, title: String?) -> SessionSnapshotResult = { _, _ ->
            SessionSnapshotResult(sessionId = "rt-1", storedSessionId = "stored-1", running = false)
        }
        var onSubmit: suspend (PromptSubmitParams) -> PromptSubmitResult = {
            PromptSubmitResult.AdmissionStatus(
                admissionId = "adm-1",
                ref = CanonicalSessionRef(sessionId = it.sessionId, profileId = it.profile ?: "voice"),
                sequence = 1,
                authorityEpoch = 1,
            )
        }
        val interruptCount = AtomicInteger(0)
        val resumeCalls = AtomicInteger(0)

        override suspend fun resumeSession(
            sessionId: String,
            profile: String?,
            omitMessages: Boolean?,
        ): SessionSnapshotResult {
            resumeCalls.incrementAndGet()
            return onResume(sessionId, profile, omitMessages)
        }

        override suspend fun createSession(profile: String?, title: String?): SessionSnapshotResult =
            onCreate(profile, title)

        override suspend fun submitPrompt(params: PromptSubmitParams): PromptSubmitResult =
            onSubmit(params)

        override suspend fun interruptSession(sessionId: String, profile: String?): SessionInterruptResult {
            interruptCount.incrementAndGet()
            return SessionInterruptResult(status = "interrupted", interrupted = true)
        }

        suspend fun emit(event: GatewayEvent) {
            _events.emit(event)
        }
    }

    @Test
    fun longBackgroundThinkingAndToolsStayConnectedWhenServerReportsRunning() = runBlocking {
        val nowMs = AtomicLong(1_000_000L)
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        try {
            val gw = FakeVoiceGateway()
            gw.onResume = { _, _, _ ->
                SessionSnapshotResult(sessionId = "rt-1", storedSessionId = "stored-1", running = true)
            }
            val runner = ChainedVoiceTurnRunner(
                scope = scope,
                gateway = gw,
                probeSilenceMs = 50L,
                disconnectGraceMs = 200L,
                watchdogTickMs = 15L,
                clockMs = { nowMs.get() },
            )

            val toolUpdates = mutableListOf<List<String>>()
            val turnDeferred = async {
                runner.streamAgentReply(
                    profile = "voice",
                    preferredSessionId = null,
                    transcript = "Analyze the whole repo",
                    onToolActivity = { toolUpdates.add(it) },
                    onDelta = { _, _ -> },
                )
            }

            delay(25L)
            gw.emit(
                GatewayEvent.ToolStart(
                    meta = EventMeta(sessionId = "rt-1", seq = 1L),
                    payload = ToolStartPayload(toolId = "t-1", name = "delegate_task"),
                )
            )
            // Simulate > 60s of silent background work (multiple probe cycles while running == true).
            repeat(3) {
                nowMs.addAndGet(100L)
                delay(30L)
            }
            assertEquals("Must not interrupt healthy running turn", 0, gw.interruptCount.get())
            assertTrue("Should have probed liveness via session.resume", gw.resumeCalls.get() >= 1)

            // Agent finishes and replies after long thinking/work.
            gw.emit(
                GatewayEvent.MessageComplete(
                    meta = EventMeta(sessionId = "rt-1", seq = 2L),
                    payload = MessageCompletePayload(text = JsonPrimitive("All done analyzing the repo.")),
                )
            )

            val reply = turnDeferred.await()
            assertEquals("All done analyzing the repo.", reply)
            assertEquals(0, gw.interruptCount.get())
            assertTrue(toolUpdates.any { it == listOf("delegate task") })
            assertEquals(emptyList<String>(), toolUpdates.last())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun midTurnReconnectResubscribesAndReceivesReplyOnNewRuntimeSessionId() = runBlocking {
        val nowMs = AtomicLong(2_000_000L)
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        try {
            val gw = FakeVoiceGateway()
            val resumedIds = mutableListOf<String>()
            gw.onResume = { sid, _, _ ->
                resumedIds.add(sid)
                SessionSnapshotResult(sessionId = "rt-2", storedSessionId = "stored-1", running = true)
            }
            val runner = ChainedVoiceTurnRunner(
                scope = scope,
                gateway = gw,
                probeSilenceMs = 5_000L,
                disconnectGraceMs = 5_000L,
                watchdogTickMs = 20L,
                clockMs = { nowMs.get() },
            )

            val deltas = mutableListOf<String>()
            val turnDeferred = async {
                runner.streamAgentReply(
                    profile = "voice",
                    preferredSessionId = null,
                    transcript = "Run tests",
                    onDelta = { delta, _ -> deltas.add(delta) },
                )
            }

            delay(25L)
            // Simulate brief WS drop and reconnect during background work.
            gw.state.value = ConnectionState.Reconnecting(attempt = 1, nextRetryMs = 500L)
            delay(25L)
            gw.state.value = ConnectionState.Connected(
                endpoint = EndpointDescriptor("https://hermes.local", EndpointKind.LAN),
                serverId = "srv-1",
            )
            delay(35L)

            assertTrue("Should re-attach using durable stored session ID", resumedIds.contains("stored-1"))

            // Subsequent events arrive under the new runtime ID `rt-2`.
            gw.emit(
                GatewayEvent.MessageDelta(
                    meta = EventMeta(sessionId = "rt-2", seq = 5L),
                    payload = MessageDeltaPayload(text = "Tests passed!"),
                )
            )
            gw.emit(
                GatewayEvent.MessageComplete(
                    meta = EventMeta(sessionId = "rt-2", seq = 6L),
                    payload = MessageCompletePayload(text = JsonPrimitive("Tests passed!")),
                )
            )

            assertEquals("Tests passed!", turnDeferred.await())
            assertEquals(listOf("Tests passed!"), deltas)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun midTurnReconnectRecoversCompletedReplyThatFinishedWhileDisconnected() = runBlocking {
        val nowMs = AtomicLong(3_000_000L)
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        try {
            val gw = FakeVoiceGateway()
            gw.onResume = { _, _, omitMessages ->
                SessionSnapshotResult(
                    sessionId = "rt-3",
                    storedSessionId = "stored-1",
                    running = false,
                    displayMessages = if (omitMessages == false) {
                        listOf(
                            buildJsonObject {
                                put("role", "user")
                                put("content", "Check server uptime")
                            },
                            buildJsonObject {
                                put("role", "assistant")
                                put("content", "Server has been up for 14 days.")
                            },
                        )
                    } else {
                        emptyList()
                    },
                )
            }
            val runner = ChainedVoiceTurnRunner(
                scope = scope,
                gateway = gw,
                probeSilenceMs = 5_000L,
                disconnectGraceMs = 5_000L,
                watchdogTickMs = 20L,
                clockMs = { nowMs.get() },
            )

            val streamed = StringBuilder()
            val turnDeferred = async {
                runner.streamAgentReply(
                    profile = "voice",
                    preferredSessionId = null,
                    transcript = "Check server uptime",
                    onDelta = { delta, _ -> streamed.append(delta) },
                )
            }

            delay(25L)
            gw.state.value = ConnectionState.Reconnecting(attempt = 1, nextRetryMs = 500L)
            delay(20L)
            gw.state.value = ConnectionState.Connected(
                endpoint = EndpointDescriptor("https://hermes.local", EndpointKind.LAN),
                serverId = "srv-1",
            )

            assertEquals("Server has been up for 14 days.", turnDeferred.await())
            assertEquals("Server has been up for 14 days.", streamed.toString())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun prolongedDisconnectPastGraceReturnsLostConnectionWithoutInterrupting() = runBlocking {
        val nowMs = AtomicLong(4_000_000L)
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        try {
            val gw = FakeVoiceGateway()
            val runner = ChainedVoiceTurnRunner(
                scope = scope,
                gateway = gw,
                probeSilenceMs = 5_000L,
                disconnectGraceMs = 60L,
                watchdogTickMs = 15L,
                clockMs = { nowMs.get() },
            )

            val turnDeferred = async {
                runner.streamAgentReply(
                    profile = "voice",
                    preferredSessionId = null,
                    transcript = "Hello",
                    onDelta = { _, _ -> },
                )
            }

            delay(25L)
            gw.state.value = ConnectionState.Reconnecting(attempt = 1, nextRetryMs = 1_000L)
            delay(20L)
            nowMs.addAndGet(100L)

            assertEquals(ChainedVoiceTurnRunner.MSG_LOST_CONNECTION, turnDeferred.await())
            assertEquals(0, gw.interruptCount.get())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun resetSessionForcesBrandNewSessionForNextVoiceCallWhileSameCallStaysAttached() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        try {
            val gw = FakeVoiceGateway()
            val createCount = AtomicInteger(0)
            gw.onCreate = { _, _ ->
                val idx = createCount.incrementAndGet()
                SessionSnapshotResult(
                    sessionId = "rt-voice-$idx",
                    storedSessionId = "stored-voice-$idx",
                    running = false,
                )
            }
            val runner = ChainedVoiceTurnRunner(
                scope = scope,
                gateway = gw,
            )

            // Call 1, Turn 1: fresh voice call ("live") creates session #1.
            val call1Turn1 = runner.ensureAttachedSession(
                profile = "voice",
                preferredSessionId = "live",
            )
            assertEquals("rt-voice-1", call1Turn1.runtimeSessionId)
            assertEquals("stored-voice-1", call1Turn1.storedSessionId)
            assertEquals(1, createCount.get())
            assertEquals(0, gw.resumeCalls.get())

            // Call 1, Turn 2: stays attached to session #1 without creating or resuming.
            val call1Turn2 = runner.ensureAttachedSession(
                profile = "voice",
                preferredSessionId = call1Turn1.storedSessionId,
            )
            assertEquals("rt-voice-1", call1Turn2.runtimeSessionId)
            assertEquals("stored-voice-1", call1Turn2.storedSessionId)
            assertEquals(1, createCount.get())
            assertEquals(0, gw.resumeCalls.get())

            // Call 2 starts: resetSession clears the previous call's attachment so Turn 1 creates session #2.
            runner.resetSession("voice")
            val call2Turn1 = runner.ensureAttachedSession(
                profile = "voice",
                preferredSessionId = "live",
            )
            assertEquals("rt-voice-2", call2Turn1.runtimeSessionId)
            assertEquals("stored-voice-2", call2Turn1.storedSessionId)
            assertEquals(2, createCount.get())
            assertEquals(0, gw.resumeCalls.get())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun concurrentEnsureAttachedSessionOnlyCreatesOneSession() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        try {
            val gw = FakeVoiceGateway()
            val createCount = AtomicInteger(0)
            gw.onCreate = { _, _ ->
                delay(25L)
                val idx = createCount.incrementAndGet()
                SessionSnapshotResult(
                    sessionId = "rt-voice-$idx",
                    storedSessionId = "stored-voice-$idx",
                    running = false,
                )
            }
            val runner = ChainedVoiceTurnRunner(
                scope = scope,
                gateway = gw,
            )

            val first = async {
                runner.ensureAttachedSession(profile = "voice", preferredSessionId = "live")
            }
            val second = async {
                runner.ensureAttachedSession(profile = "voice", preferredSessionId = "live")
            }

            val a = first.await()
            val b = second.await()
            assertEquals(1, createCount.get())
            assertEquals(a, b)
            assertEquals("stored-voice-1", a.storedSessionId)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun permissionDeniedWithSpacedMessageReattachesExistingSessionAndRetries() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        try {
            val gw = FakeVoiceGateway()
            val submitCount = AtomicInteger(0)
            val createCount = AtomicInteger(0)
            gw.onCreate = { _, _ ->
                createCount.incrementAndGet()
                SessionSnapshotResult(sessionId = "rt-1", storedSessionId = "stored-1", running = false)
            }
            gw.onResume = { _, _, _ ->
                SessionSnapshotResult(sessionId = "rt-reattached", storedSessionId = "stored-1", running = false)
            }
            gw.onSubmit = { params ->
                if (submitCount.incrementAndGet() == 1) {
                    throw com.hermes.android.protocol.model.JsonRpcGatewayException(
                        code = -32001,
                        rawMessage = "Permission denied",
                        reason = "permission_denied",
                    )
                }
                PromptSubmitResult.AdmissionStatus(
                    admissionId = "adm-2",
                    ref = CanonicalSessionRef(sessionId = params.sessionId, profileId = params.profile ?: "voice"),
                    sequence = 1,
                    authorityEpoch = 1,
                )
            }
            val runner = ChainedVoiceTurnRunner(scope = scope, gateway = gw)

            val turnDeferred = async {
                runner.streamAgentReply(
                    profile = "voice",
                    preferredSessionId = "live",
                    transcript = "Check status",
                    onDelta = { _, _ -> },
                )
            }

            delay(40L)
            gw.emit(
                GatewayEvent.MessageComplete(
                    meta = EventMeta(sessionId = "rt-reattached", seq = 2L),
                    payload = MessageCompletePayload(text = JsonPrimitive("All good.")),
                )
            )

            assertEquals("All good.", turnDeferred.await())
            assertEquals(1, createCount.get())
            assertEquals(1, gw.resumeCalls.get())
            assertEquals(2, submitCount.get())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun connectionGenerationBumpClearsStaleAttachedSessionEvenWhenStatesConflate() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        try {
            val ep = EndpointDescriptor("https://hermes.local", EndpointKind.LAN)
            val gw = FakeVoiceGateway(
                initialState = ConnectionState.Connected(ep, "srv-1", connectionGeneration = 1L),
            )
            gw.onCreate = { _, _ ->
                SessionSnapshotResult(sessionId = "rt-gen1", storedSessionId = "stored-1", running = false)
            }
            gw.onResume = { _, _, _ ->
                SessionSnapshotResult(sessionId = "rt-gen2", storedSessionId = "stored-1", running = false)
            }
            val runner = ChainedVoiceTurnRunner(scope = scope, gateway = gw)

            val attached1 = runner.ensureAttachedSession(profile = "voice", preferredSessionId = "live")
            assertEquals("rt-gen1", attached1.runtimeSessionId)

            // Simulate a fast reconnect where StateFlow jumps directly from Connected(gen=1) to Connected(gen=2).
            gw.state.value = ConnectionState.Connected(ep, "srv-1", connectionGeneration = 2L)
            delay(30L)

            val attached2 = runner.ensureAttachedSession(profile = "voice", preferredSessionId = "stored-1")
            assertEquals("rt-gen2", attached2.runtimeSessionId)
            assertEquals(1, gw.resumeCalls.get())
        } finally {
            scope.cancel()
        }
    }
}
