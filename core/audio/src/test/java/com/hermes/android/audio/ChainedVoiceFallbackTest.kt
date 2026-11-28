package com.hermes.android.audio

import com.hermes.android.audio.bridge.HermesVoiceBridge
import com.hermes.android.audio.bridge.VoiceBridgeSessionTarget
import com.hermes.android.audio.chained.ChainedVoiceAudioPlayer
import com.hermes.android.audio.chained.ChainedVoiceBackend
import com.hermes.android.audio.chained.EnergyVadUtteranceDetector
import com.hermes.android.audio.chained.StreamingSentenceChunker
import com.hermes.android.audio.chained.SynthesizedAudio
import com.hermes.android.audio.chained.pcm16kMonoToWav
import com.hermes.android.audio.chained.stripMarkdownForSpeech
import com.hermes.android.audio.pcm.AudioCaptureSource
import com.hermes.android.audio.pcm.AudioPlaybackSink
import com.hermes.android.audio.pcm.BargeInFlushMetrics
import com.hermes.android.audio.routing.AudioRouteController
import com.hermes.android.audio.routing.AudioRouteOption
import com.hermes.android.audio.routing.AudioRouteType
import com.hermes.android.audio.socket.GeminiLiveSocket
import com.hermes.android.audio.socket.GeminiLiveTokenProvider
import com.hermes.android.protocol.client.RestApiException
import com.hermes.android.protocol.model.ApprovalPendingResult
import com.hermes.android.protocol.model.GatewayEvent
import com.hermes.android.protocol.model.PromptSubmitParams
import com.hermes.android.protocol.model.PromptSubmitResult
import com.hermes.android.protocol.model.SessionInterruptResult
import com.hermes.android.protocol.model.SessionStatusResult
import com.hermes.android.protocol.model.SubagentListResult
import com.hermes.android.protocol.model.VoiceTranscriptAppendParams
import com.hermes.android.protocol.model.VoiceTranscriptAppendResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChainedVoiceFallbackTest {

    @Test
    fun pcm16kMonoToWavProducesValidRiffWaveHeader() {
        val pcm = ByteArray(640) { (it % 127).toByte() }
        val wav = pcm16kMonoToWav(pcm)
        assertEquals(44 + 640, wav.size)
        assertEquals("RIFF", String(wav, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(wav, 8, 4, Charsets.US_ASCII))
        assertEquals("fmt ", String(wav, 12, 4, Charsets.US_ASCII))
        assertEquals("data", String(wav, 36, 4, Charsets.US_ASCII))
    }

    @Test
    fun energyVadDetectsSpeechOnsetAndEmitsWavAfterSilence() {
        val vad = EnergyVadUtteranceDetector(
            onsetFramesRequired = 2,
            silenceFramesToFinish = 4,
            preRollFrames = 2,
        )
        val frame = ByteArray(640) { 1 }
        // Quiet frames -> null
        repeat(3) { assertNull(vad.onPcmFrame(frame, 0.01f)) }
        // 25 loud frames (~500ms) -> still accumulating
        repeat(25) { assertNull(vad.onPcmFrame(frame, 0.25f)) }
        // 3 quiet frames -> still waiting for 4th
        repeat(3) { assertNull(vad.onPcmFrame(frame, 0.005f)) }
        // 4th quiet frame -> emits complete WAV!
        val wav = vad.onPcmFrame(frame, 0.005f)
        assertNotNull(wav)
        assertEquals("RIFF", String(wav!!, 0, 4, Charsets.US_ASCII))
    }

    @Test
    fun controllerFallsBackAutomaticallyToChainedVoiceOnHttp405() = runBlocking {
        val playedClips = mutableListOf<SynthesizedAudio>()
        var capturedCallback: ((ByteArray, Float) -> Unit)? = null

        val fakeCapture = object : AudioCaptureSource {
            private var mutedFlag = false
            override val isMuted: Boolean get() = mutedFlag
            override var isRunning: Boolean = false
            override fun setMuted(muted: Boolean) { mutedFlag = muted }
            override fun start(scope: CoroutineScope, onPcmFrame: (ByteArray, Float) -> Unit) {
                isRunning = true
                capturedCallback = onPcmFrame
            }
            override fun stop() { isRunning = false }
        }
        val fakePlayback = object : AudioPlaybackSink {
            override val currentGeneration: Long = 0L
            override fun start() {}
            override fun enqueueBase64Pcm(base64Pcm24k: String, expectedGeneration: Long, onRms: ((Float) -> Unit)?) = true
            override fun writePcm(pcm24kBytes: ByteArray, expectedGeneration: Long, onRms: ((Float) -> Unit)?) = true
            override fun flushBargeIn() = BargeInFlushMetrics(1L, 0L)
            override fun stop() {}
        }
        val defaultRoute = AudioRouteOption("speaker", "Speaker", AudioRouteType.SPEAKER, true)
        val fakeRoute = object : AudioRouteController {
            override val availableRoutes: StateFlow<List<AudioRouteOption>> = MutableStateFlow(listOf(defaultRoute))
            override val activeRoute: StateFlow<AudioRouteOption> = MutableStateFlow(defaultRoute)
            override fun activateCommunicationMode() {}
            override fun refreshRoutes() {}
            override fun selectRoute(routeId: String) = true
            override fun release() {}
        }
        val failingTokenProvider = GeminiLiveTokenProvider { _, _ ->
            throw IllegalStateException("Gemini Live unavailable", RestApiException(405, "Method Not Allowed"))
        }
        val fakeGateway = object : com.hermes.android.audio.bridge.HermesVoiceGatewayAdapter {
            override val events: Flow<GatewayEvent> = emptyFlow()
            override suspend fun submitPrompt(params: PromptSubmitParams): PromptSubmitResult = error("unused")
            override suspend fun appendVoiceTranscript(params: VoiceTranscriptAppendParams): VoiceTranscriptAppendResult = error("unused")
            override suspend fun sessionStatus(sessionId: String, profile: String?): SessionStatusResult = error("unused")
            override suspend fun interruptSession(sessionId: String, profile: String?): SessionInterruptResult = error("unused")
            override suspend fun listSubagents(sessionId: String, profile: String?): SubagentListResult = error("unused")
            override suspend fun listPendingApprovals(sessionId: String, profile: String?): ApprovalPendingResult = error("unused")
        }
        val fakeChainedBackend = object : ChainedVoiceBackend {
            override suspend fun transcribeWav(wavBytes: ByteArray): String = "What time is it?"
            override suspend fun askAgent(transcript: String, onPartialReply: (String) -> Unit): String = "It is 10 AM."
            override suspend fun synthesizeSpeech(text: String): SynthesizedAudio =
                SynthesizedAudio(byteArrayOf(1, 2, 3, 4), "audio/mpeg")
        }
        val fakePlayer = object : ChainedVoiceAudioPlayer {
            override suspend fun play(audio: SynthesizedAudio) { playedClips.add(audio) }
            override fun stop() {}
        }

        val controller = VoiceSessionController(
            scope = this,
            socket = GeminiLiveSocket(scope = this, tokenProvider = failingTokenProvider),
            capture = fakeCapture,
            playback = fakePlayback,
            routeController = fakeRoute,
            bridge = HermesVoiceBridge(fakeGateway, { VoiceBridgeSessionTarget("sess-1", "default") }),
            chainedBackend = fakeChainedBackend,
            chainedPlayer = fakePlayer,
            vadDetector = EnergyVadUtteranceDetector(onsetFramesRequired = 2, silenceFramesToFinish = 3, preRollFrames = 2),
        )

        // Start session -> HTTP 405 triggers automatic Chained Voice fallback instead of throwing!
        controller.startSession()
        assertEquals(VoicePhase.LISTENING, controller.state.value.phase)

        // Simulate spoken utterance + silence
        val pcm = ByteArray(640) { 2 }
        repeat(25) { capturedCallback?.invoke(pcm, 0.2f) }
        repeat(3) { capturedCallback?.invoke(pcm, 0.005f) }

        // Wait briefly for async turn completion
        repeat(30) {
            if (playedClips.isNotEmpty()) return@repeat
            delay(25)
        }
        assertEquals("What time is it?", controller.state.value.userCaption)
        assertEquals("It is 10 AM.", controller.state.value.assistantCaption)
        assertEquals(1, playedClips.size)
        assertTrue(controller.state.value.isActive)

        controller.stopSession()
    }

    @Test
    fun streamingSentenceChunkerSplitsSentencesAndStripsMarkdown() {
        val chunker = StreamingSentenceChunker(minSentenceChars = 20)
        val first = chunker.feed("Here is **bold** info with a [link](https://example.com). Next sentence ")
        assertEquals(listOf("Here is bold info with a link."), first)

        val second = chunker.feed("continues smoothly without waiting! And a trailing bit")
        assertEquals(listOf("Next sentence continues smoothly without waiting!"), second)

        val tail = chunker.flush()
        assertEquals(listOf("And a trailing bit"), tail)

        assertEquals(
            "Hello world",
            stripMarkdownForSpeech("<think>secret</think> **Hello** `world`"),
        )
    }

    @Test
    fun chainedVoiceStreamsAudioBeforeModelFinishesAndReleasesMicImmediately() = runBlocking {
        val synthesizedSentences = mutableListOf<String>()
        val playedTexts = mutableListOf<String>()
        var capturedCallback: ((ByteArray, Float) -> Unit)? = null
        var captureStoppedCount = 0
        var routeReleasedCount = 0
        val secondSentenceGate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val firstClipPlayed = kotlinx.coroutines.CompletableDeferred<Unit>()

        val fakeCapture = object : AudioCaptureSource {
            private var mutedFlag = false
            override val isMuted: Boolean get() = mutedFlag
            override var isRunning: Boolean = false
            override fun setMuted(muted: Boolean) { mutedFlag = muted }
            override fun start(scope: CoroutineScope, onPcmFrame: (ByteArray, Float) -> Unit) {
                isRunning = true
                capturedCallback = onPcmFrame
            }
            override fun stop() {
                isRunning = false
                captureStoppedCount++
            }
        }
        val fakePlayback = object : AudioPlaybackSink {
            override val currentGeneration: Long = 0L
            override fun start() {}
            override fun enqueueBase64Pcm(base64Pcm24k: String, expectedGeneration: Long, onRms: ((Float) -> Unit)?) = true
            override fun writePcm(pcm24kBytes: ByteArray, expectedGeneration: Long, onRms: ((Float) -> Unit)?) = true
            override fun flushBargeIn() = BargeInFlushMetrics(1L, 0L)
            override fun stop() {}
        }
        val defaultRoute = AudioRouteOption("speaker", "Speaker", AudioRouteType.SPEAKER, true)
        val fakeRoute = object : AudioRouteController {
            override val availableRoutes: StateFlow<List<AudioRouteOption>> = MutableStateFlow(listOf(defaultRoute))
            override val activeRoute: StateFlow<AudioRouteOption> = MutableStateFlow(defaultRoute)
            override fun activateCommunicationMode() {}
            override fun refreshRoutes() {}
            override fun selectRoute(routeId: String) = true
            override fun release() { routeReleasedCount++ }
        }
        val failingTokenProvider = GeminiLiveTokenProvider { _, _ ->
            throw IllegalStateException("Gemini Live unavailable", RestApiException(405, "Method Not Allowed"))
        }
        val fakeGateway = object : com.hermes.android.audio.bridge.HermesVoiceGatewayAdapter {
            override val events: Flow<GatewayEvent> = emptyFlow()
            override suspend fun submitPrompt(params: PromptSubmitParams): PromptSubmitResult = error("unused")
            override suspend fun appendVoiceTranscript(params: VoiceTranscriptAppendParams): VoiceTranscriptAppendResult = error("unused")
            override suspend fun sessionStatus(sessionId: String, profile: String?): SessionStatusResult = error("unused")
            override suspend fun interruptSession(sessionId: String, profile: String?): SessionInterruptResult = error("unused")
            override suspend fun listSubagents(sessionId: String, profile: String?): SubagentListResult = error("unused")
            override suspend fun listPendingApprovals(sessionId: String, profile: String?): ApprovalPendingResult = error("unused")
        }
        val streamingBackend = object : ChainedVoiceBackend {
            override suspend fun transcribeWav(wavBytes: ByteArray): String = "Tell me a story."
            override suspend fun askAgent(transcript: String, onPartialReply: (String) -> Unit): String = error("unused")
            override suspend fun streamAgentReply(
                transcript: String,
                onToolActivity: (List<String>) -> Unit,
                onDelta: (delta: String, fullSoFar: String) -> Unit,
            ): String {
                val s1 = "First sentence is ready to speak right away. "
                onDelta(s1, s1)
                // Hold the LLM stream open until Sentence 1 has ALREADY started playing!
                secondSentenceGate.await()
                val s2 = "Second sentence arrives much later."
                onDelta(s2, s1 + s2)
                return s1 + s2
            }
            override suspend fun synthesizeSpeech(text: String): SynthesizedAudio {
                synthesizedSentences.add(text)
                return SynthesizedAudio(text.toByteArray(Charsets.UTF_8), "audio/mpeg")
            }
        }
        val fakePlayer = object : ChainedVoiceAudioPlayer {
            var stopCalls = 0
            override suspend fun play(audio: SynthesizedAudio) {
                playedTexts.add(String(audio.bytes, Charsets.UTF_8))
                if (!firstClipPlayed.isCompleted) {
                    firstClipPlayed.complete(Unit)
                }
            }
            override fun stop() { stopCalls++ }
        }

        val controller = VoiceSessionController(
            scope = this,
            socket = GeminiLiveSocket(scope = this, tokenProvider = failingTokenProvider),
            capture = fakeCapture,
            playback = fakePlayback,
            routeController = fakeRoute,
            bridge = HermesVoiceBridge(fakeGateway, { VoiceBridgeSessionTarget("sess-1", "default") }),
            chainedBackend = streamingBackend,
            chainedPlayer = fakePlayer,
            vadDetector = EnergyVadUtteranceDetector(onsetFramesRequired = 2, silenceFramesToFinish = 3, preRollFrames = 2),
        )

        controller.startSession()
        assertTrue(controller.state.value.chainedMode)
        val pcm = ByteArray(640) { 2 }
        repeat(25) { capturedCallback?.invoke(pcm, 0.2f) }
        repeat(3) { capturedCallback?.invoke(pcm, 0.005f) }

        // Prove Sentence 1 ALREADY played BEFORE the model even finished generating Sentence 2!
        kotlinx.coroutines.withTimeout(3_000L) { firstClipPlayed.await() }
        assertEquals(listOf("First sentence is ready to speak right away."), playedTexts)

        // Toggle mic mute/unmute mid-response -> must NOT stop or skip TTS playback!
        val stopsBeforeMute = fakePlayer.stopCalls
        controller.setMuted(true)
        assertEquals(stopsBeforeMute, fakePlayer.stopCalls)
        controller.setMuted(false)
        assertEquals(stopsBeforeMute, fakePlayer.stopCalls)

        // Now release Sentence 2 and verify both played in order.
        secondSentenceGate.complete(Unit)
        repeat(40) {
            if (playedTexts.size >= 2) return@repeat
            delay(25)
        }
        assertEquals(
            listOf(
                "First sentence is ready to speak right away.",
                "Second sentence arrives much later.",
            ),
            playedTexts,
        )

        // Wait briefly for capture to resume in finally, then verify immediate hardware release!
        repeat(20) {
            if (fakeCapture.isRunning) return@repeat
            delay(15)
        }
        val beforeStop = captureStoppedCount
        val beforeRoute = routeReleasedCount
        controller.releaseAudioHardwareImmediate()
        assertTrue(!fakeCapture.isRunning)
        assertTrue(captureStoppedCount > beforeStop)
        assertTrue(routeReleasedCount > beforeRoute)
        assertEquals(VoicePhase.IDLE, controller.state.value.phase)
    }

    @Test
    fun thinkBlockDeltaFilterStripsReasoningAcrossDeltaBoundaries() {
        val filter = com.hermes.android.audio.chained.ThinkBlockDeltaFilter()
        val out = StringBuilder()
        out.append(filter.filter("Hello <thi"))
        out.append(filter.filter("nk>internal reasoning"))
        out.append(filter.filter(" still hidden</thi"))
        out.append(filter.filter("nk> world!"))
        out.append(filter.flush())
        assertEquals("Hello  world!", out.toString())
    }

    @Test
    fun streamingVoiceUsesLeasesNonCommMicPushToTalkAndInterruptBargeIn() = runBlocking {
        var commSourceUsed: Boolean? = null
        var commModeActivated = 0
        var leasesAcquired = 0
        var leasesReleased = 0
        var interruptedAgentCount = 0
        var ttsInterruptedCount = 0
        val streamedDeltas = mutableListOf<String>()
        var capturedCallback: ((ByteArray, Float) -> Unit)? = null
        val ttsHoldGate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val speakingStarted = kotlinx.coroutines.CompletableDeferred<Unit>()

        val fakeCapture = object : AudioCaptureSource {
            private var mutedFlag = false
            override val isMuted: Boolean get() = mutedFlag
            override var isRunning: Boolean = false
            override fun setUseCommunicationSource(useCommunication: Boolean) {
                commSourceUsed = useCommunication
            }
            override fun setMuted(muted: Boolean) { mutedFlag = muted }
            override fun start(scope: CoroutineScope, onPcmFrame: (ByteArray, Float) -> Unit) {
                isRunning = true
                capturedCallback = onPcmFrame
            }
            override fun stop() { isRunning = false }
        }
        val fakePlayback = object : AudioPlaybackSink {
            override val currentGeneration: Long = 0L
            override fun start() {}
            override fun enqueueBase64Pcm(base64Pcm24k: String, expectedGeneration: Long, onRms: ((Float) -> Unit)?) = true
            override fun writePcm(pcm24kBytes: ByteArray, expectedGeneration: Long, onRms: ((Float) -> Unit)?) = true
            override fun flushBargeIn() = BargeInFlushMetrics(1L, 0L)
            override fun stop() {}
        }
        val defaultRoute = AudioRouteOption("speaker", "Speaker", AudioRouteType.SPEAKER, true)
        val fakeRoute = object : AudioRouteController {
            override val availableRoutes: StateFlow<List<AudioRouteOption>> = MutableStateFlow(listOf(defaultRoute))
            override val activeRoute: StateFlow<AudioRouteOption> = MutableStateFlow(defaultRoute)
            override fun activateCommunicationMode() { commModeActivated++ }
            override fun refreshRoutes() {}
            override fun selectRoute(routeId: String) = true
            override fun release() {}
        }
        val fakeGateway = object : com.hermes.android.audio.bridge.HermesVoiceGatewayAdapter {
            override val events: Flow<GatewayEvent> = emptyFlow()
            override suspend fun submitPrompt(params: PromptSubmitParams): PromptSubmitResult = error("unused")
            override suspend fun appendVoiceTranscript(params: VoiceTranscriptAppendParams): VoiceTranscriptAppendResult = error("unused")
            override suspend fun sessionStatus(sessionId: String, profile: String?): SessionStatusResult = error("unused")
            override suspend fun interruptSession(sessionId: String, profile: String?): SessionInterruptResult = error("unused")
            override suspend fun listSubagents(sessionId: String, profile: String?): SubagentListResult = error("unused")
            override suspend fun listPendingApprovals(sessionId: String, profile: String?): ApprovalPendingResult = error("unused")
        }
        val streamingBackend = object : ChainedVoiceBackend {
            override suspend fun transcribeWav(wavBytes: ByteArray): String = "fallback wav"
            override suspend fun askAgent(transcript: String, onPartialReply: (String) -> Unit): String = error("unused")
            override suspend fun synthesizeSpeech(text: String): SynthesizedAudio? = null
            override suspend fun acquireVoiceLeases() { leasesAcquired++ }
            override suspend fun releaseVoiceLeases() { leasesReleased++ }
            override suspend fun interruptAgentTurn() { interruptedAgentCount++ }
            override suspend fun openStreamingStt(
                sampleRateHz: Int,
                onPartialTranscript: (String) -> Unit,
            ): com.hermes.android.audio.chained.StreamingSttSession {
                onPartialTranscript("Live partial…")
                return object : com.hermes.android.audio.chained.StreamingSttSession {
                    override fun sendPcm(pcmBytes: ByteArray) {}
                    override suspend fun finishAndGetTranscript(): String = "Check weather now"
                    override fun cancel() {}
                }
            }
            override suspend fun openStreamingTts(
                onSpeakingStarted: () -> Unit,
                onOutputRms: (Float) -> Unit,
            ): com.hermes.android.audio.chained.StreamingTtsSession {
                return object : com.hermes.android.audio.chained.StreamingTtsSession {
                    override fun sendTextDelta(delta: String) {
                        streamedDeltas.add(delta)
                        onSpeakingStarted()
                        onOutputRms(0.42f)
                        if (!speakingStarted.isCompleted) speakingStarted.complete(Unit)
                    }
                    override suspend fun finishAndAwaitPlayback(): Boolean {
                        ttsHoldGate.await()
                        return true
                    }
                    override fun interrupt() {
                        ttsInterruptedCount++
                        if (!ttsHoldGate.isCompleted) ttsHoldGate.complete(Unit)
                    }
                }
            }
            override suspend fun streamAgentReply(
                transcript: String,
                onToolActivity: (List<String>) -> Unit,
                onDelta: (delta: String, fullSoFar: String) -> Unit,
            ): String {
                onToolActivity(listOf("web search"))
                onDelta("It is sunny and 72 degrees.", "It is sunny and 72 degrees.")
                onToolActivity(emptyList())
                return "It is sunny and 72 degrees."
            }
        }

        val controller = VoiceSessionController(
            scope = this,
            socket = GeminiLiveSocket(scope = this, tokenProvider = GeminiLiveTokenProvider { _, _ -> error("should skip") }),
            capture = fakeCapture,
            playback = fakePlayback,
            routeController = fakeRoute,
            bridge = HermesVoiceBridge(fakeGateway, { VoiceBridgeSessionTarget("sess-1", "voice") }),
            chainedBackend = streamingBackend,
        )
        controller.preferChainedDirectly = true
        controller.setInputMode(com.hermes.android.audio.chained.VoiceInputMode.PUSH_TO_TALK)
        controller.setVadSpeed(com.hermes.android.audio.chained.VadSpeedPreset.FAST)

        controller.startSession()
        // Direct Hermes Streaming Voice skips MODE_IN_COMMUNICATION and uses VOICE_RECOGNITION!
        assertEquals(0, commModeActivated)
        assertEquals(false, commSourceUsed)
        assertTrue(controller.state.value.chainedMode)

        repeat(20) {
            if (leasesAcquired > 0) return@repeat
            delay(15)
        }
        assertEquals(1, leasesAcquired)

        // Hold Push-to-Talk, feed 20 PCM frames (~400ms), then release!
        controller.beginPushToTalk()
        assertTrue(controller.state.value.isPushToTalkPressed)
        val pcm = ByteArray(640) { 3 }
        repeat(20) { capturedCallback?.invoke(pcm, 0.2f) }
        controller.endPushToTalk()

        kotlinx.coroutines.withTimeout(3_000L) { speakingStarted.await() }
        assertEquals(VoicePhase.SPEAKING, controller.state.value.phase)
        assertTrue(controller.state.value.streamingAudioActive)
        assertEquals("Check weather now", controller.state.value.userCaption)
        assertEquals(listOf("It is sunny and 72 degrees."), streamedDeltas)

        // Tap-to-Interrupt barge-in!
        controller.interruptSpeaking()
        assertEquals(VoicePhase.LISTENING, controller.state.value.phase)
        assertTrue(ttsInterruptedCount >= 1)
        repeat(20) {
            if (interruptedAgentCount > 0) return@repeat
            delay(15)
        }
        assertEquals(1, interruptedAgentCount)

        controller.stopSession()
        assertEquals(1, leasesReleased)
    }

    @Test
    fun voiceEarconSynthesizerProducesNonEmpty16BitPcmForAllCues() {
        for (cue in com.hermes.android.audio.chained.VoiceEarconCue.entries) {
            val pcm = com.hermes.android.audio.chained.AndroidVoiceEarconPlayer.synthesizeEarconPcm(cue)
            assertTrue("Expected non-empty PCM for $cue", pcm.size >= 1000)
            assertEquals("Expected 16-bit aligned PCM for $cue", 0, pcm.size % 2)
        }
    }

    @Test
    fun stripMarkdownForSpeechStripsUnclosedThinkTag() {
        assertEquals("Visible prefix", stripMarkdownForSpeech("Visible prefix <think>hidden reasoning without closing tag"))
    }

    @Test
    fun startSessionSetsErrorPhaseWhenCaptureInitThrowsAndCurtainResetsChainedVad() = runBlocking {
        var sttCancelled = 0
        var capturedCallback: ((ByteArray, Float) -> Unit)? = null
        var shouldFailStart = true

        val fakeCapture = object : AudioCaptureSource {
            private var mutedFlag = false
            override val isMuted: Boolean get() = mutedFlag
            override var isRunning: Boolean = false
            override fun setMuted(muted: Boolean) { mutedFlag = muted }
            override fun start(scope: CoroutineScope, onPcmFrame: (ByteArray, Float) -> Unit) {
                if (shouldFailStart) throw IllegalStateException("AudioRecord failed to initialize")
                isRunning = true
                capturedCallback = onPcmFrame
            }
            override fun stop() { isRunning = false }
        }
        val fakePlayback = object : AudioPlaybackSink {
            override val currentGeneration: Long = 0L
            override fun start() {}
            override fun enqueueBase64Pcm(base64Pcm24k: String, expectedGeneration: Long, onRms: ((Float) -> Unit)?) = true
            override fun writePcm(pcm24kBytes: ByteArray, expectedGeneration: Long, onRms: ((Float) -> Unit)?) = true
            override fun flushBargeIn() = BargeInFlushMetrics(1L, 0L)
            override fun stop() {}
        }
        val defaultRoute = AudioRouteOption("speaker", "Speaker", AudioRouteType.SPEAKER, true)
        val fakeRoute = object : AudioRouteController {
            override val availableRoutes: StateFlow<List<AudioRouteOption>> = MutableStateFlow(listOf(defaultRoute))
            override val activeRoute: StateFlow<AudioRouteOption> = MutableStateFlow(defaultRoute)
            override fun activateCommunicationMode() {}
            override fun refreshRoutes() {}
            override fun selectRoute(routeId: String) = true
            override fun release() {}
        }
        val fakeGateway = object : com.hermes.android.audio.bridge.HermesVoiceGatewayAdapter {
            override val events: Flow<GatewayEvent> = emptyFlow()
            override suspend fun submitPrompt(params: PromptSubmitParams): PromptSubmitResult = error("unused")
            override suspend fun appendVoiceTranscript(params: VoiceTranscriptAppendParams): VoiceTranscriptAppendResult = error("unused")
            override suspend fun sessionStatus(sessionId: String, profile: String?): SessionStatusResult = error("unused")
            override suspend fun interruptSession(sessionId: String, profile: String?): SessionInterruptResult = error("unused")
            override suspend fun listSubagents(sessionId: String, profile: String?): SubagentListResult = error("unused")
            override suspend fun listPendingApprovals(sessionId: String, profile: String?): ApprovalPendingResult = error("unused")
        }
        val vad = EnergyVadUtteranceDetector(onsetFramesRequired = 2, silenceFramesToFinish = 4, preRollFrames = 2)
        val backend = object : ChainedVoiceBackend {
            override suspend fun transcribeWav(wavBytes: ByteArray): String = ""
            override suspend fun askAgent(transcript: String, onPartialReply: (String) -> Unit): String = ""
            override suspend fun synthesizeSpeech(text: String): SynthesizedAudio? = null
            override suspend fun openStreamingStt(
                sampleRateHz: Int,
                onPartialTranscript: (String) -> Unit,
            ): com.hermes.android.audio.chained.StreamingSttSession =
                object : com.hermes.android.audio.chained.StreamingSttSession {
                    override fun sendPcm(pcmBytes: ByteArray) {}
                    override suspend fun finishAndGetTranscript(): String = ""
                    override fun cancel() { sttCancelled++ }
                }
        }
        val controller = VoiceSessionController(
            scope = this,
            socket = GeminiLiveSocket(scope = this, tokenProvider = GeminiLiveTokenProvider { _, _ -> error("skip") }),
            capture = fakeCapture,
            playback = fakePlayback,
            routeController = fakeRoute,
            bridge = HermesVoiceBridge(fakeGateway, { VoiceBridgeSessionTarget("sess-1", "voice") }),
            chainedBackend = backend,
            vadDetector = vad,
        )
        controller.preferChainedDirectly = true

        // 1. P1-9: AudioRecord init failure sets VoicePhase.ERROR with readable errorMessage!
        val threw = runCatching { controller.startSession() }.isFailure
        assertTrue(threw)
        assertEquals(VoicePhase.ERROR, controller.state.value.phase)
        assertTrue(controller.state.value.errorMessage?.contains("AudioRecord") == true)

        // 2. P1-6: Privacy Curtain resets active chained VAD and cancels streaming STT!
        shouldFailStart = false
        controller.startSession()
        val pcm = ByteArray(640) { 4 }
        repeat(5) { capturedCallback?.invoke(pcm, 0.25f) }
        delay(30)
        assertTrue(vad.isSpeakingNow)

        controller.enterPrivacyCurtain()
        assertTrue(!vad.isSpeakingNow)
        assertTrue(sttCancelled >= 1)

        controller.stopSession()
    }

    @Test
    fun `voice stop command parser recognizes standalone stop phrases without catching real commands`() {
        assertTrue(com.hermes.android.audio.chained.isVoiceStopCommand("stop"))
        assertTrue(com.hermes.android.audio.chained.isVoiceStopCommand("Hey Hermes, stop."))
        assertTrue(com.hermes.android.audio.chained.isVoiceStopCommand("That's all!"))
        assertTrue(com.hermes.android.audio.chained.isVoiceStopCommand("Goodbye"))
        assertTrue(com.hermes.android.audio.chained.isVoiceStopCommand("Diaktor hang up"))

        assertTrue(!com.hermes.android.audio.chained.isVoiceStopCommand("stop the backup service"))
        assertTrue(!com.hermes.android.audio.chained.isVoiceStopCommand("please don't stop yet"))
        assertTrue(!com.hermes.android.audio.chained.isVoiceStopCommand("can you run the tests"))
    }

    @Test
    fun `VAD blip rejection ignores single-frame noise spikes during post-speech silence`() {
        val vad = EnergyVadUtteranceDetector(
            onsetFramesRequired = 2,
            silenceFramesToFinish = 6,
            preRollFrames = 2,
        )
        val pcm = ByteArray(640) { 2 }
        // 18 speech frames (>320ms)
        repeat(18) { assertEquals(null, vad.onPcmFrame(pcm, 0.25f)) }
        assertTrue(vad.isSpeakingNow)

        // 3 quiet frames, then 1 transient road-bump spike, then 2 quiet frames = 6 total -> finishes!
        repeat(3) { assertEquals(null, vad.onPcmFrame(pcm, 0.002f)) }
        assertEquals(null, vad.onPcmFrame(pcm, 0.20f)) // single-frame bump must not reset silence!
        assertEquals(null, vad.onPcmFrame(pcm, 0.002f))
        val wav = vad.onPcmFrame(pcm, 0.002f)
        assertTrue("Expected VAD to finish despite single-frame spike", wav != null && wav.size > 44)
    }

    @Test
    fun `StreamingSentenceChunker holds back unclosed code fences, markdown links, and MEDIA directives`() {
        val chunker = com.hermes.android.audio.chained.StreamingSentenceChunker(minSentenceChars = 10)
        // First sentence + unclosed code fence should emit first sentence and hold back the code block
        val out1 = chunker.feed("Here is the script to run. ```bash\nls -la")
        assertEquals(listOf("Here is the script to run."), out1)

        // Closing the code fence + next sentence should strip the code block and speak the follow-up
        val out2 = chunker.feed("\n```\nThat finishes the cleanup. ")
        assertEquals(listOf("That finishes the cleanup."), out2)

        // Unclosed link should be held back until closing paren arrives
        val out3 = chunker.feed("Check the [release notes](https://example.com/rel")
        assertTrue("Unclosed markdown link must be held back: $out3", out3.isEmpty())
        val out4 = chunker.feed("eases) right now.\nMEDIA:/tmp/chart.png")
        assertEquals(listOf("Check the release notes right now."), out4)
        val flushed = chunker.flush()
        assertTrue("MEDIA directive must not be spoken aloud: $flushed", flushed.isEmpty())
    }
}
