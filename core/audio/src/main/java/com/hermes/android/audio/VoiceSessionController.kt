package com.hermes.android.audio

import com.hermes.android.audio.bridge.HermesVoiceBridge
import com.hermes.android.audio.chained.ChainedVoiceAudioPlayer
import com.hermes.android.audio.chained.ChainedVoiceBackend
import com.hermes.android.audio.chained.EnergyVadUtteranceDetector
import com.hermes.android.audio.chained.StreamingSentenceChunker
import com.hermes.android.audio.chained.SynthesizedAudio
import com.hermes.android.audio.pcm.AudioCaptureSource
import com.hermes.android.audio.pcm.AudioPlaybackSink
import com.hermes.android.audio.pcm.BargeInFlushMetrics
import com.hermes.android.audio.pcm.PcmPreRollRingBuffer
import com.hermes.android.audio.routing.AudioRouteController
import com.hermes.android.audio.routing.AudioRouteOption
import com.hermes.android.audio.routing.AudioRouteType
import com.hermes.android.audio.socket.GeminiLiveSocket
import com.hermes.android.audio.socket.GeminiLiveSocketState
import com.hermes.android.audio.wire.GeminiLiveEvent
import com.hermes.android.protocol.client.RestApiException
import com.hermes.android.protocol.security.SecretRedactor
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class VoicePhase {
    IDLE,
    CONNECTING,
    LISTENING,
    THINKING,
    SPEAKING,
    MUTED,
    ROTATING,
    ERROR,
}

data class VoiceSessionState(
    val phase: VoicePhase = VoicePhase.IDLE,
    val isMuted: Boolean = false,
    val privacyCurtainActive: Boolean = false,
    val inputRms: Float = 0f,
    val outputRms: Float = 0f,
    val userCaption: String = "",
    val assistantCaption: String = "",
    val activeTools: List<String> = emptyList(),
    val activeRoute: AudioRouteOption = AudioRouteOption("speaker", "Speaker", AudioRouteType.SPEAKER, true),
    val availableRoutes: List<AudioRouteOption> = listOf(
        AudioRouteOption("speaker", "Speaker", AudioRouteType.SPEAKER, true)
    ),
    val startedAtMs: Long? = null,
    val lastBargeInMetrics: BargeInFlushMetrics? = null,
    val errorMessage: String? = null,
    val chainedMode: Boolean = false,
) {
    val isActive: Boolean
        get() = phase != VoicePhase.IDLE && phase != VoicePhase.ERROR
}

/**
 * Coordinates the full-duplex Gemini Live audio session:
 * - 16kHz capture + 1.5s pre-roll ring buffer drained once `setupComplete` arrives
 * - 24kHz low-latency playback with `<20ms` barge-in flush on `interrupted` / `toolCallCancellation`
 * - `hermes_delegate` / `hermes_status` / `hermes_control` tool bridging + `voice.transcript.append`
 * - Atomic Privacy Curtain hook (`mute + audioStreamEnd: true` on Lane B entry, restore on exit)
 */
class VoiceSessionController(
    private val scope: CoroutineScope,
    private val socket: GeminiLiveSocket,
    private val capture: AudioCaptureSource,
    private val playback: AudioPlaybackSink,
    private val routeController: AudioRouteController,
    private val bridge: HermesVoiceBridge,
    private val preRollBuffer: PcmPreRollRingBuffer = PcmPreRollRingBuffer(),
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val chainedBackend: ChainedVoiceBackend? = null,
    private val chainedPlayer: ChainedVoiceAudioPlayer? = null,
    private val vadDetector: EnergyVadUtteranceDetector = EnergyVadUtteranceDetector(),
) {
    private val _state = MutableStateFlow(VoiceSessionState())
    val state: StateFlow<VoiceSessionState> = _state.asStateFlow()

    private val lifecycleMutex = Mutex()
    private val socketReadyForAudio = AtomicBoolean(false)
    private val chainedModeActive = AtomicBoolean(false)
    private val chainedTurnBusy = AtomicBoolean(false)
    private val curtainPriorMute = AtomicBoolean(false)

    @Volatile
    private var sessionJob: Job? = null

    @Volatile
    private var activeRunScope: CoroutineScope? = null

    private fun startCaptureLoop(runScope: CoroutineScope) {
        capture.start(runScope) { pcmBytes, rms ->
            val busyChained = chainedModeActive.get() && chainedTurnBusy.get()
            _state.update { it.copy(inputRms = if (it.isMuted || busyChained) 0f else rms) }
            if (pcmBytes.isEmpty() || capture.isMuted) return@start
            if (chainedModeActive.get()) {
                if (!busyChained) {
                    val utteranceWav = vadDetector.onPcmFrame(pcmBytes, rms)
                    if (utteranceWav != null && chainedTurnBusy.compareAndSet(false, true)) {
                        runScope.launch {
                            runChainedVoiceTurn(runScope, utteranceWav)
                        }
                    }
                }
                return@start
            }
            if (socketReadyForAudio.get()) {
                socket.sendPcmAudio(pcmBytes)
            } else {
                preRollBuffer.write(pcmBytes)
            }
        }
    }

    suspend fun startSession(voice: String? = null) {
        lifecycleMutex.withLock {
            cleanupSessionResourcesLocked(disconnectReason = "restart")

            val job = SupervisorJob(scope.coroutineContext[Job])
            sessionJob = job
            val runScope = CoroutineScope(scope.coroutineContext + job)
            activeRunScope = runScope

            socketReadyForAudio.set(false)
            preRollBuffer.clear()
            bridge.clearTurnBuffers()

            _state.value = VoiceSessionState(
                phase = VoicePhase.CONNECTING,
                isMuted = false,
                privacyCurtainActive = false,
                startedAtMs = clockMs(),
                activeRoute = routeController.activeRoute.value,
                availableRoutes = routeController.availableRoutes.value,
            )

            routeController.activateCommunicationMode()
            playback.start()

            runScope.launch {
                routeController.availableRoutes.collect { routes ->
                    _state.update { it.copy(availableRoutes = routes) }
                }
            }
            runScope.launch {
                routeController.activeRoute.collect { route ->
                    _state.update { it.copy(activeRoute = route) }
                }
            }
            runScope.launch {
                bridge.activeTools.collect { tools ->
                    _state.update { current ->
                        val nextPhase = when {
                            current.privacyCurtainActive || current.isMuted -> VoicePhase.MUTED
                            tools.isNotEmpty() && current.phase == VoicePhase.LISTENING -> VoicePhase.THINKING
                            tools.isEmpty() && current.phase == VoicePhase.THINKING -> VoicePhase.LISTENING
                            else -> current.phase
                        }
                        current.copy(activeTools = tools, phase = nextPhase)
                    }
                }
            }

            // Start 16kHz mic capture immediately so up to 1.5s of opening speech is buffered in pre-roll.
            vadDetector.reset()
            chainedModeActive.set(false)
            chainedTurnBusy.set(false)
            capture.setMuted(false)
            startCaptureLoop(runScope)

            runScope.launch {
                socket.state.collect { sockState ->
                    if (!chainedModeActive.get()) {
                        handleSocketState(sockState)
                    }
                }
            }
            runScope.launch {
                socket.events.collect { event ->
                    if (!chainedModeActive.get()) {
                        handleGeminiEvent(runScope, event)
                    }
                }
            }

            try {
                socket.connect(voice = voice)
            } catch (t: Throwable) {
                if (chainedBackend != null && isChainedFallbackEligible(t)) {
                    chainedModeActive.set(true)
                    playback.stop()
                    // Chained mode is half-duplex: exit MODE_IN_COMMUNICATION so TTS plays at full
                    // stereo media volume instead of the quiet narrowband call/speakerphone DSP.
                    routeController.release()
                    preRollBuffer.clear()
                    vadDetector.reset()
                    _state.update { current ->
                        current.copy(
                            phase = if (current.isMuted || current.privacyCurtainActive) {
                                VoicePhase.MUTED
                            } else {
                                VoicePhase.LISTENING
                            },
                            assistantCaption = "Listening (Hermes voice mode)…",
                            errorMessage = null,
                            chainedMode = true,
                        )
                    }
                } else {
                    val safeMsg = SecretRedactor.redact(t.message ?: "Unable to connect voice session")
                    stopSessionLocked(finalPhase = VoicePhase.ERROR, errorMessage = safeMsg)
                    throw t
                }
            }
        }
    }

    /**
     * Synchronously releases microphone capture, playback sinks, MediaPlayer, and AudioManager
     * communication mode without waiting on coroutines or mutexes. Safe to call from
     * `Service.onDestroy()` / `Service.onTaskRemoved()` / `stopVoiceForeground()`.
     */
    fun releaseAudioHardwareImmediate(preserveError: Boolean = false) {
        socketReadyForAudio.set(false)
        chainedModeActive.set(false)
        chainedTurnBusy.set(false)
        vadDetector.reset()
        runCatching { chainedPlayer?.stop() }
        runCatching { bridge.cancelAllToolCalls() }
        runCatching { capture.stop() }
        runCatching { playback.stop() }
        preRollBuffer.clear()
        runCatching { routeController.release() }
        sessionJob?.cancel()
        sessionJob = null
        _state.update { current ->
            val keepErr = preserveError && current.phase == VoicePhase.ERROR
            current.copy(
                phase = if (keepErr) VoicePhase.ERROR else VoicePhase.IDLE,
                isMuted = false,
                privacyCurtainActive = false,
                inputRms = 0f,
                outputRms = 0f,
                activeTools = emptyList(),
                startedAtMs = null,
                errorMessage = if (keepErr) current.errorMessage else null,
                chainedMode = false,
            )
        }
    }

    suspend fun stopSession(reason: String = "user_ended") {
        lifecycleMutex.withLock {
            stopSessionLocked(finalPhase = VoicePhase.IDLE, errorMessage = null, disconnectReason = reason)
        }
    }

    fun setMuted(muted: Boolean) {
        if (_state.value.privacyCurtainActive && !muted) {
            // Privacy Curtain holds absolute mute authority until exited.
            curtainPriorMute.set(false)
            return
        }
        capture.setMuted(muted)
        if (muted) {
            preRollBuffer.clear()
            vadDetector.reset()
            // Never stop or skip chained TTS playback when muting the microphone!
            if (socketReadyForAudio.get()) {
                socket.sendAudioStreamEnd()
            }
        }
        _state.update { current ->
            current.copy(
                isMuted = muted,
                inputRms = if (muted) 0f else current.inputRms,
                phase = when {
                    !current.isActive -> current.phase
                    // Keep showing SPEAKING/THINKING while Hermes finishes its active chained turn
                    // so toggling mic mute never disrupts or skips the assistant's reply.
                    chainedModeActive.get() && chainedTurnBusy.get() -> current.phase
                    muted -> VoicePhase.MUTED
                    current.activeTools.isNotEmpty() -> VoicePhase.THINKING
                    else -> VoicePhase.LISTENING
                },
            )
        }
    }

    fun toggleMute(): Boolean {
        val next = !_state.value.isMuted
        setMuted(next)
        return _state.value.isMuted
    }

    /**
     * Lane B Privacy Curtain hook (`sudo`, `secret`, `vault.*`):
     * Immediately mutes `AudioRecord`, drops any buffered pre-roll PCM, and sends
     * `realtimeInput.audioStreamEnd: true` to Gemini Live.
     */
    fun enterPrivacyCurtain(): Boolean {
        val alreadyActive = _state.value.privacyCurtainActive
        if (!alreadyActive) {
            curtainPriorMute.set(_state.value.isMuted)
        }
        capture.setMuted(true)
        preRollBuffer.clear()
        val sentEnd = if (socketReadyForAudio.get()) {
            socket.sendAudioStreamEnd()
        } else {
            false
        }
        _state.update { current ->
            current.copy(
                privacyCurtainActive = true,
                isMuted = true,
                inputRms = 0f,
                phase = if (current.isActive) VoicePhase.MUTED else current.phase,
            )
        }
        return sentEnd
    }

    /**
     * Restores the microphone to its exact pre-curtain mute state after Lane B closes.
     */
    fun exitPrivacyCurtain() {
        if (!_state.value.privacyCurtainActive) return
        val restoreMuted = curtainPriorMute.get()
        capture.setMuted(restoreMuted)
        _state.update { current ->
            current.copy(
                privacyCurtainActive = false,
                isMuted = restoreMuted,
                phase = when {
                    !current.isActive -> current.phase
                    restoreMuted -> VoicePhase.MUTED
                    current.activeTools.isNotEmpty() -> VoicePhase.THINKING
                    else -> VoicePhase.LISTENING
                },
            )
        }
    }

    fun selectAudioRoute(routeId: String): Boolean = routeController.selectRoute(routeId)

    private fun handleSocketState(sockState: GeminiLiveSocketState) {
        when (sockState) {
            is GeminiLiveSocketState.Ready -> {
                socketReadyForAudio.set(true)
                drainPreRollToSocket()
                _state.update { current ->
                    current.copy(
                        phase = if (current.isMuted || current.privacyCurtainActive) {
                            VoicePhase.MUTED
                        } else {
                            VoicePhase.LISTENING
                        },
                        errorMessage = null,
                    )
                }
            }
            is GeminiLiveSocketState.Rotating -> {
                socketReadyForAudio.set(false)
                _state.update { it.copy(phase = VoicePhase.ROTATING) }
            }
            is GeminiLiveSocketState.Disconnected -> {
                socketReadyForAudio.set(false)
                val reason = sockState.reason
                if (_state.value.isActive) {
                    _state.update {
                        it.copy(
                            phase = VoicePhase.IDLE,
                            inputRms = 0f,
                            outputRms = 0f,
                            errorMessage = reason,
                        )
                    }
                }
            }
            else -> Unit
        }
    }

    private suspend fun handleGeminiEvent(runScope: CoroutineScope, event: GeminiLiveEvent) {
        when (event) {
            is GeminiLiveEvent.AudioOutput -> {
                val gen = playback.currentGeneration
                val played = playback.enqueueBase64Pcm(
                    base64Pcm24k = event.base64Data,
                    expectedGeneration = gen,
                    onRms = { rms ->
                        _state.update { current ->
                            current.copy(
                                outputRms = rms,
                                phase = if (current.isMuted || current.privacyCurtainActive) {
                                    VoicePhase.MUTED
                                } else {
                                    VoicePhase.SPEAKING
                                },
                            )
                        }
                    },
                )
                if (!played) {
                    _state.update { it.copy(outputRms = 0f) }
                }
            }

            is GeminiLiveEvent.InputTranscription -> {
                bridge.onInputTranscription(event.text)
                _state.update { current ->
                    val updated = mergeCaption(current.userCaption, event.text)
                    current.copy(userCaption = updated)
                }
            }

            is GeminiLiveEvent.OutputTranscription -> {
                bridge.onOutputTranscription(event.text)
                _state.update { current ->
                    val updated = mergeCaption(current.assistantCaption, event.text)
                    current.copy(assistantCaption = updated)
                }
            }

            is GeminiLiveEvent.Interrupted -> {
                val metrics = playback.flushBargeIn()
                _state.update { current ->
                    current.copy(
                        outputRms = 0f,
                        lastBargeInMetrics = metrics,
                        phase = if (current.isMuted || current.privacyCurtainActive) {
                            VoicePhase.MUTED
                        } else {
                            VoicePhase.LISTENING
                        },
                    )
                }
                bridge.onTurnBoundary(interrupted = true)
                _state.update { it.copy(userCaption = "", assistantCaption = "") }
            }

            is GeminiLiveEvent.TurnComplete -> {
                _state.update { current ->
                    current.copy(
                        outputRms = 0f,
                        phase = if (current.isMuted || current.privacyCurtainActive) {
                            VoicePhase.MUTED
                        } else if (current.activeTools.isNotEmpty()) {
                            VoicePhase.THINKING
                        } else {
                            VoicePhase.LISTENING
                        },
                    )
                }
                bridge.onTurnBoundary(interrupted = false)
            }

            is GeminiLiveEvent.ToolCall -> {
                _state.update { current ->
                    current.copy(
                        phase = if (current.isMuted || current.privacyCurtainActive) {
                            VoicePhase.MUTED
                        } else {
                            VoicePhase.THINKING
                        },
                    )
                }
                bridge.handleToolCalls(
                    scope = runScope,
                    calls = event.calls,
                    onToolResponse = { response ->
                        socket.sendToolResponse(listOf(response))
                    },
                    onApprovalPending = { toolName ->
                        val label = toolName ?: "action"
                        socket.sendClientText(
                            "Approval needed for $label. Tell the user briefly to check their screen to allow or deny.",
                            turnComplete = true,
                        )
                    },
                )
            }

            is GeminiLiveEvent.ToolCallCancellation -> {
                val metrics = playback.flushBargeIn()
                bridge.cancelToolCalls(event.ids)
                _state.update { current ->
                    current.copy(
                        outputRms = 0f,
                        lastBargeInMetrics = metrics,
                        phase = if (current.isMuted || current.privacyCurtainActive) {
                            VoicePhase.MUTED
                        } else {
                            VoicePhase.LISTENING
                        },
                    )
                }
            }

            else -> Unit
        }
    }

    private fun drainPreRollToSocket() {
        if (capture.isMuted || _state.value.privacyCurtainActive) {
            preRollBuffer.clear()
            return
        }
        val buffered = preRollBuffer.drainOrdered()
        if (buffered.isEmpty()) return
        var offset = 0
        while (offset < buffered.size) {
            val end = (offset + PRE_ROLL_CHUNK_BYTES).coerceAtMost(buffered.size)
            socket.sendPcmAudio(buffered.copyOfRange(offset, end))
            offset = end
        }
    }

    private suspend fun cleanupSessionResourcesLocked(disconnectReason: String) {
        socketReadyForAudio.set(false)
        chainedModeActive.set(false)
        chainedTurnBusy.set(false)
        vadDetector.reset()
        chainedPlayer?.stop()
        bridge.cancelAllToolCalls()
        capture.stop()
        playback.stop()
        preRollBuffer.clear()
        routeController.release()
        socket.disconnect(disconnectReason)
        sessionJob?.cancel()
        sessionJob = null
    }

    private suspend fun stopSessionLocked(
        finalPhase: VoicePhase,
        errorMessage: String?,
        disconnectReason: String = "client_stop",
    ) {
        cleanupSessionResourcesLocked(disconnectReason)
        _state.update { current ->
            current.copy(
                phase = finalPhase,
                isMuted = false,
                privacyCurtainActive = false,
                inputRms = 0f,
                outputRms = 0f,
                activeTools = emptyList(),
                startedAtMs = null,
                errorMessage = errorMessage,
                chainedMode = false,
            )
        }
    }

    private fun isChainedFallbackEligible(t: Throwable): Boolean {
        var cur: Throwable? = t
        while (cur != null) {
            if (cur is RestApiException && cur.statusCode in setOf(404, 405, 503)) {
                return true
            }
            cur = cur.cause
        }
        return false
    }

    private suspend fun runChainedVoiceTurn(runScope: CoroutineScope, wavBytes: ByteArray) {
        val backend = chainedBackend ?: return
        try {
            // Pause microphone capture during chained half-duplex playback so the audio HAL never
            // ducks stereo media speaker volume into narrowband call/AEC mode and never echoes.
            capture.stop()
            _state.update { it.copy(phase = VoicePhase.THINKING, inputRms = 0f) }
            val transcript = backend.transcribeWav(wavBytes).trim()
            if (transcript.isEmpty() || !chainedModeActive.get()) {
                return
            }
            _state.update { it.copy(userCaption = transcript, assistantCaption = "Thinking…") }

            coroutineScope {
                val chunker = StreamingSentenceChunker()
                // Prefetch up to 2 sentences ahead while sentence N is playing so playback is gapless.
                val audioQueue = Channel<Deferred<SynthesizedAudio?>>(capacity = 2)
                var playedAny = false

                fun enqueueSentences(sentences: List<String>) {
                    for (sentence in sentences) {
                        if (!chainedModeActive.get()) return
                        val job = async(Dispatchers.IO) {
                            runCatching { backend.synthesizeSpeech(sentence) }.getOrNull()
                        }
                        if (audioQueue.trySend(job).isFailure) {
                            // Queue full — launch suspended send preserving strict ordering.
                            launch {
                                try {
                                    audioQueue.send(job)
                                } catch (_: Throwable) {
                                    job.cancel()
                                }
                            }
                        }
                    }
                }

                // Concurrent playback consumer: speaks Sentence 1 as soon as it is ready while
                // the LLM is still streaming Sentence 2, 3, 4… Mic mute NEVER skips or stops TTS.
                val playbackJob = launch {
                    for (deferredAudio in audioQueue) {
                        if (!chainedModeActive.get()) {
                            deferredAudio.cancel()
                            continue
                        }
                        val audio = runCatching { deferredAudio.await() }.getOrNull() ?: continue
                        if (!chainedModeActive.get()) break
                        playedAny = true
                        _state.update { current ->
                            if (current.privacyCurtainActive) {
                                current
                            } else {
                                current.copy(phase = VoicePhase.SPEAKING, outputRms = 0.5f)
                            }
                        }
                        chainedPlayer?.play(audio)
                    }
                }

                try {
                    val reply = backend.streamAgentReply(transcript) { delta, fullSoFar ->
                        if (fullSoFar.isNotBlank()) {
                            _state.update { it.copy(assistantCaption = fullSoFar) }
                        }
                        if (delta.isNotEmpty() && chainedModeActive.get()) {
                            val ready = chunker.feed(delta)
                            if (ready.isNotEmpty()) {
                                enqueueSentences(ready)
                            }
                        }
                    }.trim()

                    if (reply.isNotEmpty()) {
                        _state.update { it.copy(assistantCaption = reply) }
                    }
                    if (chainedModeActive.get()) {
                        val remaining = chunker.flush()
                        if (remaining.isNotEmpty()) {
                            enqueueSentences(remaining)
                        } else if (!playedAny && reply.isNotEmpty()) {
                            enqueueSentences(listOf(reply))
                        }
                    }
                } finally {
                    audioQueue.close()
                }
                playbackJob.join()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            val safe = SecretRedactor.redact(t.message ?: "Voice turn failed")
            _state.update { it.copy(assistantCaption = safe) }
        } finally {
            vadDetector.reset()
            chainedTurnBusy.set(false)
            if (chainedModeActive.get()) {
                val keepMuted = _state.value.isMuted || _state.value.privacyCurtainActive
                capture.setMuted(keepMuted)
                runCatching { startCaptureLoop(runScope) }
                _state.update { current ->
                    current.copy(
                        outputRms = 0f,
                        phase = if (current.isMuted || current.privacyCurtainActive) {
                            VoicePhase.MUTED
                        } else {
                            VoicePhase.LISTENING
                        },
                    )
                }
            }
        }
    }

    private fun mergeCaption(existing: String, incoming: String): String {
        if (incoming.isEmpty()) return existing
        if (existing.isEmpty()) return incoming
        return if (incoming.length >= existing.length && incoming.startsWith(existing)) {
            incoming
        } else {
            existing + incoming
        }
    }

    companion object {
        private const val PRE_ROLL_CHUNK_BYTES = 640 // 20ms @ 16kHz PCM16
    }
}
