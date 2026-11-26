package com.hermes.android.audio

import com.hermes.android.audio.bridge.HermesVoiceBridge
import com.hermes.android.audio.bridge.HermesVoiceGatewayAdapter
import com.hermes.android.audio.bridge.VoiceBridgeSessionTarget
import com.hermes.android.audio.pcm.AudioCaptureSource
import com.hermes.android.audio.pcm.AudioPlaybackSink
import com.hermes.android.audio.pcm.BargeInFlushMetrics
import com.hermes.android.audio.pcm.PcmPreRollRingBuffer
import com.hermes.android.audio.routing.AudioRouteController
import com.hermes.android.audio.routing.AudioRouteOption
import com.hermes.android.audio.routing.AudioRouteType
import com.hermes.android.audio.socket.GeminiLiveCloseSignal
import com.hermes.android.audio.socket.GeminiLiveSocket
import com.hermes.android.audio.socket.GeminiLiveTokenProvider
import com.hermes.android.audio.socket.GeminiLiveTransportSession
import com.hermes.android.audio.socket.GeminiLiveWebSocketTransport
import com.hermes.android.protocol.model.ApprovalPendingResult
import com.hermes.android.protocol.model.GatewayEvent
import com.hermes.android.protocol.model.GeminiLiveTokenResponse
import com.hermes.android.protocol.model.PromptSubmitParams
import com.hermes.android.protocol.model.PromptSubmitResult
import com.hermes.android.protocol.model.SessionInterruptResult
import com.hermes.android.protocol.model.SessionStatusResult
import com.hermes.android.protocol.model.SubagentListResult
import com.hermes.android.protocol.model.VoiceTranscriptAppendParams
import com.hermes.android.protocol.model.VoiceTranscriptAppendResult
import java.time.Instant
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioPipelineAndPrivacyCurtainTest {

    @Test
    fun preRollRingBufferMaintainsChronologicalOrderAcrossWrapAround() {
        val ring = PcmPreRollRingBuffer(capacityBytes = 8)
        ring.write(byteArrayOf(1, 2, 3, 4))
        ring.write(byteArrayOf(5, 6, 7, 8))
        assertEquals(8, ring.sizeBytes())
        // Overwrite oldest 4 bytes
        ring.write(byteArrayOf(9, 10, 11, 12))
        assertEquals(8, ring.sizeBytes())
        assertArrayEquals(byteArrayOf(5, 6, 7, 8, 9, 10, 11, 12), ring.drainOrdered())
        assertEquals(0, ring.sizeBytes())
    }

    @Test
    fun bargeInInterruptedFlushesPlaybackSub20msAndDropsStalePcmGeneration() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val harness = createVoiceHarness(scope)

        try {
            harness.controller.startSession()
            withTimeout(5_000) {
                harness.controller.state.first { it.phase == VoicePhase.LISTENING }
            }

            // Emit 24kHz audio chunk from Gemini Live -> playback starts & phase becomes SPEAKING.
            val pcmSample = ByteArray(960) { idx -> if (idx % 2 == 0) 0x00 else 0x40 }
            val b64 = Base64.getEncoder().encodeToString(pcmSample)
            val preGen = harness.playback.currentGeneration
            harness.transportSession.inboundFrames.trySend(
                """{"serverContent":{"modelTurn":{"parts":[{"inlineData":{"mimeType":"audio/pcm;rate=24000","data":"$b64"}}]},"outputTranscription":{"text":"Sure, let me explain"}}}"""
            )
            withTimeout(5_000) {
                harness.controller.state.first { it.phase == VoicePhase.SPEAKING }
            }
            assertEquals(1, harness.playback.writtenChunks.size)

            // User barges in -> Gemini emits interrupted: true.
            harness.transportSession.inboundFrames.trySend(
                """{"serverContent":{"interrupted":true}}"""
            )

            val postBargeIn = withTimeout(5_000) {
                harness.controller.state.first { it.lastBargeInMetrics != null && it.phase == VoicePhase.LISTENING }
            }

            assertEquals(1, harness.playback.flushCount.get())
            assertNotNull(postBargeIn.lastBargeInMetrics)
            assertTrue(
                "Barge-in flush must clear in < 20ms (actual=${postBargeIn.lastBargeInMetrics!!.elapsedMs}ms)",
                postBargeIn.lastBargeInMetrics!!.elapsedMs < 20.0,
            )
            assertEquals(0f, postBargeIn.outputRms, 0.0001f)
            assertTrue(harness.playback.currentGeneration > preGen)

            // Stale audio chunk tagged with pre-barge-in generation MUST be dropped.
            assertFalse(harness.playback.writePcm(pcmSample, expectedGeneration = preGen))
        } finally {
            harness.controller.stopSession()
            scope.cancel()
        }
    }

    @Test
    fun privacyCurtainImmediatelyMutesMicSendsAudioStreamEndAndRestoresPriorMuteState() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val harness = createVoiceHarness(scope)

        try {
            harness.controller.startSession()
            withTimeout(5_000) {
                harness.controller.state.first { it.phase == VoicePhase.LISTENING }
            }

            // Emit one pre-curtain mic frame -> forwarded to Gemini Live.
            harness.capture.emitFrame(ByteArray(640) { 0x11 }, rms = 0.4f)
            assertTrue(harness.transportSession.sentFrames.any { it.contains("audio/pcm;rate=16000") })

            // Lane B Privacy Curtain engages!
            val sentEnd = harness.controller.enterPrivacyCurtain()
            assertTrue("Privacy Curtain must send audioStreamEnd: true", sentEnd)
            assertTrue(harness.capture.isMuted)
            assertTrue(harness.controller.state.value.privacyCurtainActive)
            assertTrue(harness.controller.state.value.isMuted)
            assertEquals(VoicePhase.MUTED, harness.controller.state.value.phase)
            assertTrue(
                "Gemini Live socket must receive {\"realtimeInput\":{\"audioStreamEnd\":true}}",
                harness.transportSession.sentFrames.any { it.contains("\"audioStreamEnd\":true") },
            )

            val audioFramesBeforeCurtainSpeak = harness.transportSession.sentFrames.count { it.contains("audio/pcm;rate=16000") }
            // Attempt to unmute while curtain is active must NOT unmute hardware mic.
            harness.controller.setMuted(false)
            assertTrue(harness.capture.isMuted)
            harness.capture.emitFrame(ByteArray(640) { 0x22 }, rms = 0.8f)
            assertEquals(
                audioFramesBeforeCurtainSpeak,
                harness.transportSession.sentFrames.count { it.contains("audio/pcm;rate=16000") },
            )

            // Exit Privacy Curtain -> restores prior unmuted mic state.
            harness.controller.exitPrivacyCurtain()
            assertFalse(harness.controller.state.value.privacyCurtainActive)
            assertFalse(harness.capture.isMuted)
            assertEquals(VoicePhase.LISTENING, harness.controller.state.value.phase)

            // Now test entering curtain when user was ALREADY muted -> remains muted on exit.
            harness.controller.setMuted(true)
            assertTrue(harness.capture.isMuted)
            harness.controller.enterPrivacyCurtain()
            harness.controller.exitPrivacyCurtain()
            assertTrue("Previously muted user stays muted after Privacy Curtain exits", harness.capture.isMuted)
            assertEquals(VoicePhase.MUTED, harness.controller.state.value.phase)
        } finally {
            harness.controller.stopSession()
            scope.cancel()
        }
    }

    @Test
    fun preRollPcmBufferedBeforeSetupCompleteIsDrainedOnceSocketBecomesReady() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val allowSetupComplete = CompletableDeferred<Unit>()
        val harness = createVoiceHarness(scope, delaySetupAck = allowSetupComplete)

        try {
            val startJob = kotlinx.coroutines.CoroutineScope(scope.coroutineContext).let { s ->
                val d = CompletableDeferred<Unit>()
                scope.launch {
                    harness.controller.startSession()
                    d.complete(Unit)
                }
                d
            }

            // Wait until capture has started while setupComplete is still pending.
            withTimeout(5_000) {
                while (!harness.capture.isRunning) {
                    kotlinx.coroutines.delay(10)
                }
            }

            // User starts speaking during connection setup -> buffered in pre-roll ring.
            harness.capture.emitFrame(ByteArray(640) { 0x3A }, rms = 0.5f)
            assertEquals(640, harness.preRoll.sizeBytes())
            assertFalse(harness.transportSession.sentFrames.any { it.contains("audio/pcm;rate=16000") })

            // Server sends setupComplete -> pre-roll drains chronologically to Gemini Live!
            allowSetupComplete.complete(Unit)
            withTimeout(5_000) { startJob.await() }
            withTimeout(5_000) {
                harness.controller.state.first { it.phase == VoicePhase.LISTENING }
            }

            assertEquals(0, harness.preRoll.sizeBytes())
            assertTrue(
                "Pre-roll audio must be flushed onto Gemini Live socket upon Ready",
                harness.transportSession.sentFrames.any { it.contains("audio/pcm;rate=16000") },
            )
        } finally {
            harness.controller.stopSession()
            scope.cancel()
        }
    }

    private data class VoiceHarness(
        val controller: VoiceSessionController,
        val capture: FakeCaptureSource,
        val playback: FakePlaybackSink,
        val transportSession: FakeSocketTransportSession,
        val preRoll: PcmPreRollRingBuffer,
    )

    private fun createVoiceHarness(
        scope: CoroutineScope,
        delaySetupAck: CompletableDeferred<Unit>? = null,
    ): VoiceHarness {
        val session = FakeSocketTransportSession()
        session.onSent = { frame ->
            if (frame.contains("\"setup\"")) {
                if (delaySetupAck == null) {
                    session.inboundFrames.trySend("{\"setupComplete\":{}}")
                } else {
                    scope.launch {
                        delaySetupAck.await()
                        session.inboundFrames.trySend("{\"setupComplete\":{}}")
                    }
                }
            }
        }
        val socket = GeminiLiveSocket(
            scope = scope,
            tokenProvider = GeminiLiveTokenProvider { _, _ ->
                GeminiLiveTokenResponse(
                    ok = true,
                    token = "auth_tokens/unit_test_tok",
                    wsUrl = "wss://generativelanguage.googleapis.com/ws/BidiGenerateContentConstrained",
                    model = "models/gemini-2.5-flash-native-audio-latest",
                    voice = "Aoede",
                    expiresAt = Instant.now().plusSeconds(1800).toString(),
                    newSessionExpiresAt = Instant.now().plusSeconds(120).toString(),
                )
            },
            transport = GeminiLiveWebSocketTransport { _, tokenChars, _ ->
                tokenChars.fill('\u0000')
                session
            },
        )
        val capture = FakeCaptureSource()
        val playback = FakePlaybackSink()
        val route = FakeRouteController()
        val gateway = NoOpGatewayAdapter()
        val bridge = HermesVoiceBridge(
            gateway = gateway,
            targetProvider = { VoiceBridgeSessionTarget(sessionId = "sess-1", profile = "default") },
        )
        val preRoll = PcmPreRollRingBuffer()
        val controller = VoiceSessionController(
            scope = scope,
            socket = socket,
            capture = capture,
            playback = playback,
            routeController = route,
            bridge = bridge,
            preRollBuffer = preRoll,
        )
        return VoiceHarness(controller, capture, playback, session, preRoll)
    }

    private class FakeSocketTransportSession : GeminiLiveTransportSession {
        override val inboundFrames: Channel<String> = Channel(capacity = 64)
        override val closeSignal: CompletableDeferred<GeminiLiveCloseSignal> = CompletableDeferred()
        val sentFrames = CopyOnWriteArrayList<String>()
        @Volatile var onSent: ((String) -> Unit)? = null
        @Volatile var closed = false

        override fun sendText(text: String): Boolean {
            if (closed) return false
            sentFrames.add(text)
            onSent?.invoke(text)
            return true
        }

        override fun close(code: Int, reason: String) {
            if (!closed) {
                closed = true
                inboundFrames.close()
                closeSignal.complete(GeminiLiveCloseSignal.RemoteClosed(code, reason))
            }
        }
    }

    private class FakeCaptureSource : AudioCaptureSource {
        private val mutedFlag = AtomicBoolean(false)
        private val runningFlag = AtomicBoolean(false)
        @Volatile private var callback: ((ByteArray, Float) -> Unit)? = null

        override val isMuted: Boolean get() = mutedFlag.get()
        override val isRunning: Boolean get() = runningFlag.get()

        override fun setMuted(muted: Boolean) {
            mutedFlag.set(muted)
        }

        override fun start(scope: CoroutineScope, onPcmFrame: (ByteArray, Float) -> Unit) {
            runningFlag.set(true)
            callback = onPcmFrame
        }

        fun emitFrame(bytes: ByteArray, rms: Float) {
            if (!runningFlag.get()) return
            if (mutedFlag.get()) {
                callback?.invoke(ByteArray(0), 0f)
            } else {
                callback?.invoke(bytes, rms)
            }
        }

        override fun stop() {
            runningFlag.set(false)
            callback = null
        }
    }

    private class FakePlaybackSink : AudioPlaybackSink {
        private val gen = AtomicLong(1L)
        val flushCount = AtomicInteger(0)
        val writtenChunks = CopyOnWriteArrayList<ByteArray>()

        override val currentGeneration: Long get() = gen.get()

        override fun start() = Unit

        override fun enqueueBase64Pcm(
            base64Pcm24k: String,
            expectedGeneration: Long,
            onRms: ((Float) -> Unit)?,
        ): Boolean {
            val decoded = Base64.getDecoder().decode(base64Pcm24k)
            return writePcm(decoded, expectedGeneration, onRms)
        }

        override fun writePcm(
            pcm24kBytes: ByteArray,
            expectedGeneration: Long,
            onRms: ((Float) -> Unit)?,
        ): Boolean {
            if (expectedGeneration != gen.get()) return false
            writtenChunks.add(pcm24kBytes)
            onRms?.invoke(0.6f)
            return true
        }

        override fun flushBargeIn(): BargeInFlushMetrics {
            val start = System.nanoTime()
            val next = gen.incrementAndGet()
            flushCount.incrementAndGet()
            return BargeInFlushMetrics(generationAfterFlush = next, elapsedNanos = (System.nanoTime() - start).coerceAtLeast(1L))
        }

        override fun stop() {
            gen.incrementAndGet()
        }
    }

    private class FakeRouteController : AudioRouteController {
        private val defaultOpt = AudioRouteOption("speaker", "Speaker", AudioRouteType.SPEAKER, true)
        override val availableRoutes: StateFlow<List<AudioRouteOption>> = MutableStateFlow(listOf(defaultOpt))
        override val activeRoute: StateFlow<AudioRouteOption> = MutableStateFlow(defaultOpt)
        override fun activateCommunicationMode() = Unit
        override fun refreshRoutes() = Unit
        override fun selectRoute(routeId: String): Boolean = true
        override fun release() = Unit
    }

    private class NoOpGatewayAdapter : HermesVoiceGatewayAdapter {
        override val events: Flow<GatewayEvent> = MutableSharedFlow()
        override suspend fun submitPrompt(params: PromptSubmitParams): PromptSubmitResult =
            PromptSubmitResult.VoiceStopped(true)
        override suspend fun appendVoiceTranscript(params: VoiceTranscriptAppendParams): VoiceTranscriptAppendResult =
            VoiceTranscriptAppendResult(params.sessionId, params.clientTurnId, 1L, false, 1)
        override suspend fun sessionStatus(sessionId: String, profile: String?): SessionStatusResult =
            SessionStatusResult("ok")
        override suspend fun interruptSession(sessionId: String, profile: String?): SessionInterruptResult =
            SessionInterruptResult("interrupted", true)
        override suspend fun listSubagents(sessionId: String, profile: String?): SubagentListResult =
            SubagentListResult()
        override suspend fun listPendingApprovals(sessionId: String, profile: String?): ApprovalPendingResult =
            ApprovalPendingResult()
    }
}
