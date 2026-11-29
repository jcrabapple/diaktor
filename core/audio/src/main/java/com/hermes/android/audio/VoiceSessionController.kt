package com.hermes.android.audio

import com.hermes.android.audio.bridge.HermesVoiceBridge
import com.hermes.android.audio.chained.ChainedVoiceAudioPlayer
import com.hermes.android.audio.chained.ChainedVoiceBackend
import com.hermes.android.audio.chained.EnergyVadUtteranceDetector
import com.hermes.android.audio.chained.StreamingSentenceChunker
import com.hermes.android.audio.chained.StreamingSttSession
import com.hermes.android.audio.chained.StreamingTtsSession
import com.hermes.android.audio.chained.SynthesizedAudio
import com.hermes.android.audio.chained.VadSpeedPreset
import com.hermes.android.audio.chained.VoiceEarconCue
import com.hermes.android.audio.chained.VoiceEarconPlayer
import com.hermes.android.audio.chained.VoiceInputMode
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
import java.util.concurrent.atomic.AtomicLong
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
    val previousAssistantCaption: String = "",
    val userSpeakingNow: Boolean = false,
    val activeTools: List<String> = emptyList(),
    val activeRoute: AudioRouteOption = AudioRouteOption("speaker", "Speaker", AudioRouteType.SPEAKER, true),
    val availableRoutes: List<AudioRouteOption> = listOf(
        AudioRouteOption("speaker", "Speaker", AudioRouteType.SPEAKER, true)
    ),
    val startedAtMs: Long? = null,
    val lastBargeInMetrics: BargeInFlushMetrics? = null,
    val errorMessage: String? = null,
    val chainedMode: Boolean = false,
    val inputMode: VoiceInputMode = VoiceInputMode.HANDS_FREE,
    val vadSpeed: VadSpeedPreset = VadSpeedPreset.BALANCED,
    val isPushToTalkPressed: Boolean = false,
    val streamingAudioActive: Boolean = false,
    val earconsEnabled: Boolean = true,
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
    private val earconPlayer: VoiceEarconPlayer? = null,
) {
    private val _state = MutableStateFlow(VoiceSessionState())
    val state: StateFlow<VoiceSessionState> = _state.asStateFlow()

    private val lifecycleMutex = Mutex()
    private val socketReadyForAudio = AtomicBoolean(false)
    private val chainedModeActive = AtomicBoolean(false)
    private val chainedTurnBusy = AtomicBoolean(false)
    private val curtainPriorMute = AtomicBoolean(false)
    private val pushToTalkActive = AtomicBoolean(false)
    private val chainedTurnSeq = AtomicLong(0L)
    private val activeChainedTurnId = AtomicLong(0L)
    private val sttLock = Any()

    private inline fun <T> runCatchingCancellable(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (ce: CancellationException) {
        throw ce
    } catch (t: Throwable) {
        Result.failure(t)
    }

    @Volatile
    private var preferredInputMode: VoiceInputMode = VoiceInputMode.HANDS_FREE

    @Volatile
    private var preferredVadSpeed: VadSpeedPreset = VadSpeedPreset.BALANCED

    @Volatile
    var preferChainedDirectly: Boolean = false

    /**
     * Optional hook allowing `:app` to intercept spoken transcripts during chained voice calls
     * (e.g. lockscreen-gated hands-free Lane A Approval / Clarify answers). Return `true` if
     * the transcript was consumed locally and should not be forwarded as a chat prompt.
     */
    @Volatile
    var spokenTranscriptInterceptor: (suspend (transcript: String) -> Boolean)? = null

    @Volatile
    private var lastSpokenAssistantText: String = ""

    @Volatile
    private var sessionJob: Job? = null

    @Volatile
    private var activeRunScope: CoroutineScope? = null

    @Volatile
    private var chainedTurnJob: Job? = null

    @Volatile
    private var activeStreamingStt: StreamingSttSession? = null

    @Volatile
    private var activeStreamingSttDeferred: Deferred<StreamingSttSession?>? = null

    @Volatile
    private var activeStreamingTts: StreamingTtsSession? = null

    private fun startStreamingSttForUtterance(runScope: CoroutineScope, preRollPcm: ByteArray) {
        val backend = chainedBackend ?: return
        synchronized(sttLock) {
            if (activeStreamingStt != null || activeStreamingSttDeferred?.isActive == true) return
            activeStreamingSttDeferred = runScope.async(Dispatchers.IO) {
                val session = runCatchingCancellable {
                    backend.openStreamingStt(sampleRateHz = 16_000) { partial ->
                        if (partial.isNotBlank() && chainedModeActive.get() && !chainedTurnBusy.get()) {
                            _state.update { it.copy(userCaption = partial) }
                        }
                    }
                }.getOrNull() ?: return@async null
                if (!chainedModeActive.get()) {
                    session.cancel()
                    return@async null
                }
                synchronized(sttLock) {
                    if (activeStreamingStt == null) {
                        activeStreamingStt = session
                        if (preRollPcm.isNotEmpty()) {
                            session.sendPcm(preRollPcm)
                        }
                        session
                    } else {
                        session.cancel()
                        null
                    }
                }
            }
        }
    }

    private fun cancelActiveStreamingStt() {
        val (session, deferred) = synchronized(sttLock) {
            val s = activeStreamingStt.also { activeStreamingStt = null }
            val d = activeStreamingSttDeferred.also { activeStreamingSttDeferred = null }
            s to d
        }
        runCatching { deferred?.cancel() }
        runCatching { session?.cancel() }
    }

    private fun startCaptureLoop(runScope: CoroutineScope) {
        var lastInputRmsPushMs = 0L
        var lastInputRmsValue = -1f
        capture.start(runScope) { pcmBytes, rms ->
            val busyChained = chainedModeActive.get() && chainedTurnBusy.get()
            val pttSilent = chainedModeActive.get() &&
                preferredInputMode == VoiceInputMode.PUSH_TO_TALK &&
                !pushToTalkActive.get()
            val effectiveRms = if (_state.value.isMuted || busyChained || pttSilent) 0f else rms
            val nowMs = System.currentTimeMillis()
            val zeroTransition = (effectiveRms == 0f) != (lastInputRmsValue == 0f)
            if (zeroTransition || (nowMs - lastInputRmsPushMs >= 50L && kotlin.math.abs(effectiveRms - lastInputRmsValue) >= 0.02f)) {
                lastInputRmsPushMs = nowMs
                lastInputRmsValue = effectiveRms
                _state.update {
                    it.copy(inputRms = if (it.isMuted || busyChained || pttSilent) 0f else rms)
                }
            }
            if (pcmBytes.isEmpty() || capture.isMuted) return@start
            if (chainedModeActive.get()) {
                if (!busyChained) {
                    if (preferredInputMode == VoiceInputMode.PUSH_TO_TALK) {
                        if (pushToTalkActive.get()) {
                            vadDetector.appendPushToTalkFrame(pcmBytes)
                            synchronized(sttLock) { activeStreamingStt }?.sendPcm(pcmBytes)
                        }
                    } else {
                        val utteranceWav = vadDetector.onPcmFrame(
                            pcmBytes = pcmBytes,
                            rms = rms,
                            onSpeechStarted = { preRoll ->
                                _state.update { current ->
                                    val prev = current.assistantCaption.takeIf {
                                        it.isNotBlank() &&
                                            !it.startsWith("Listening", ignoreCase = true) &&
                                            !it.startsWith("Connecting", ignoreCase = true) &&
                                            !it.startsWith("Hold the orb", ignoreCase = true) &&
                                            !it.startsWith("Interrupted", ignoreCase = true) &&
                                            !it.startsWith("Thinking", ignoreCase = true)
                                    } ?: current.previousAssistantCaption
                                    current.copy(
                                        userSpeakingNow = true,
                                        userCaption = "",
                                        previousAssistantCaption = prev,
                                    )
                                }
                                startStreamingSttForUtterance(runScope, preRoll)
                            },
                            onSpeechFrame = { frame ->
                                synchronized(sttLock) { activeStreamingStt }?.sendPcm(frame)
                            },
                        )
                        if (utteranceWav != null && chainedTurnBusy.compareAndSet(false, true)) {
                            _state.update { it.copy(userSpeakingNow = false) }
                            chainedTurnJob = runScope.launch {
                                runChainedVoiceTurn(runScope, utteranceWav)
                            }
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
                inputMode = preferredInputMode,
                vadSpeed = preferredVadSpeed,
            )

            // Fast path: when Hermes Streaming Voice is explicitly selected and a chained backend
            // is available, enter chained mode directly without touching MODE_IN_COMMUNICATION or
            // probing Gemini Live!
            if (preferChainedDirectly && chainedBackend != null) {
                chainedModeActive.set(true)
                chainedTurnBusy.set(false)
                pushToTalkActive.set(false)
                vadDetector.reset()
                routeController.requestVoiceAudioFocus(forCommunication = false)
                capture.setUseCommunicationSource(false)
                capture.setMuted(false)
                try {
                    startCaptureLoop(runScope)
                } catch (t: Throwable) {
                    val safeMsg = SecretRedactor.redact(t.message ?: "Unable to start microphone capture")
                    stopSessionLocked(finalPhase = VoicePhase.ERROR, errorMessage = safeMsg)
                    throw t
                }
                runScope.launch(Dispatchers.IO) {
                    runCatchingCancellable { chainedBackend.acquireVoiceLeases() }
                }
                earconPlayer?.play(VoiceEarconCue.CONNECTED)
                _state.update { current ->
                    current.copy(
                        phase = VoicePhase.LISTENING,
                        assistantCaption = if (preferredInputMode == VoiceInputMode.PUSH_TO_TALK) {
                            "Hold the orb to talk…"
                        } else {
                            "Listening (Hermes voice mode)…"
                        },
                        errorMessage = null,
                        chainedMode = true,
                        inputMode = preferredInputMode,
                        vadSpeed = preferredVadSpeed,
                        earconsEnabled = earconPlayer?.enabled ?: current.earconsEnabled,
                    )
                }
                return@withLock
            }

            try {
                routeController.activateCommunicationMode()
                playback.start()
            } catch (t: Throwable) {
                val safeMsg = SecretRedactor.redact(t.message ?: "Unable to initialize audio playback")
                stopSessionLocked(finalPhase = VoicePhase.ERROR, errorMessage = safeMsg)
                throw t
            }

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
            pushToTalkActive.set(false)
            capture.setUseCommunicationSource(true)
            capture.setMuted(false)
            try {
                startCaptureLoop(runScope)
            } catch (t: Throwable) {
                val safeMsg = SecretRedactor.redact(t.message ?: "Unable to start microphone capture")
                stopSessionLocked(finalPhase = VoicePhase.ERROR, errorMessage = safeMsg)
                throw t
            }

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
                    // Chained mode is half-duplex: switch AudioRecord away from VOICE_COMMUNICATION
                    // and exit MODE_IN_COMMUNICATION so Samsung/Android HAL routes TTS at full stereo
                    // media volume instead of the quiet narrowband call/speakerphone DSP!
                    capture.stop()
                    capture.setUseCommunicationSource(false)
                    routeController.release()
                    routeController.requestVoiceAudioFocus(forCommunication = false)
                    preRollBuffer.clear()
                    vadDetector.reset()
                    capture.setMuted(_state.value.isMuted || _state.value.privacyCurtainActive)
                    startCaptureLoop(runScope)
                    runScope.launch(Dispatchers.IO) {
                        runCatching { chainedBackend.acquireVoiceLeases() }
                    }
                    earconPlayer?.play(VoiceEarconCue.CONNECTED)
                    _state.update { current ->
                        current.copy(
                            phase = if (current.isMuted || current.privacyCurtainActive) {
                                VoicePhase.MUTED
                            } else {
                                VoicePhase.LISTENING
                            },
                            assistantCaption = if (preferredInputMode == VoiceInputMode.PUSH_TO_TALK) {
                                "Hold the orb to talk…"
                            } else {
                                "Listening (Hermes voice mode)…"
                            },
                            errorMessage = null,
                            chainedMode = true,
                            inputMode = preferredInputMode,
                            vadSpeed = preferredVadSpeed,
                            earconsEnabled = earconPlayer?.enabled ?: current.earconsEnabled,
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
        pushToTalkActive.set(false)
        chainedTurnJob?.cancel()
        chainedTurnJob = null
        cancelActiveStreamingStt()
        runCatching { activeStreamingTts?.interrupt() }
        activeStreamingTts = null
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
                userSpeakingNow = false,
                previousAssistantCaption = "",
                activeTools = emptyList(),
                startedAtMs = null,
                errorMessage = if (keepErr) current.errorMessage else null,
                chainedMode = false,
                isPushToTalkPressed = false,
                streamingAudioActive = false,
            )
        }
    }

    suspend fun stopSession(reason: String = "user_ended") {
        lifecycleMutex.withLock {
            stopSessionLocked(finalPhase = VoicePhase.IDLE, errorMessage = null, disconnectReason = reason)
        }
    }

    fun setInputMode(mode: VoiceInputMode) {
        preferredInputMode = mode
        pushToTalkActive.set(false)
        cancelActiveStreamingStt()
        vadDetector.reset()
        _state.update { current ->
            val hint = if (current.chainedMode && current.phase == VoicePhase.LISTENING) {
                if (mode == VoiceInputMode.PUSH_TO_TALK) "Hold the orb to talk…" else "Listening (Hermes voice mode)…"
            } else {
                current.assistantCaption
            }
            current.copy(
                inputMode = mode,
                isPushToTalkPressed = false,
                assistantCaption = hint,
            )
        }
    }

    fun setVadSpeed(preset: VadSpeedPreset) {
        preferredVadSpeed = preset
        vadDetector.setSpeedPreset(preset)
        _state.update { it.copy(vadSpeed = preset) }
    }

    fun setEarconsEnabled(enabled: Boolean) {
        earconPlayer?.enabled = enabled
        _state.update { it.copy(earconsEnabled = enabled) }
    }

    /**
     * Begins Push-to-Talk capture. If Hermes is mid-reply, automatically barges in first.
     */
    fun beginPushToTalk() {
        val runScope = activeRunScope ?: return
        if (!chainedModeActive.get() || _state.value.privacyCurtainActive) return
        if (chainedTurnBusy.get()) {
            interruptSpeaking()
        }
        if (_state.value.isMuted) {
            setMuted(false)
        }
        vadDetector.reset()
        cancelActiveStreamingStt()
        pushToTalkActive.set(true)
        _state.update {
            it.copy(
                isPushToTalkPressed = true,
                userCaption = "",
                phase = VoicePhase.LISTENING,
            )
        }
        startStreamingSttForUtterance(runScope, ByteArray(0))
    }

    /**
     * Finishes Push-to-Talk capture and dispatches the spoken turn immediately without VAD delay.
     */
    fun endPushToTalk() {
        if (!pushToTalkActive.compareAndSet(true, false)) return
        _state.update { it.copy(isPushToTalkPressed = false, inputRms = 0f) }
        val runScope = activeRunScope
        val wav = vadDetector.forceFinish()
        if (wav != null && runScope != null && chainedModeActive.get() && chainedTurnBusy.compareAndSet(false, true)) {
            chainedTurnJob = runScope.launch {
                runChainedVoiceTurn(runScope, wav)
            }
        } else {
            cancelActiveStreamingStt()
        }
    }

    /**
     * Noise-escape "Send now" control for hands-free chained listening: immediately dispatches
     * accumulated speech without waiting for VAD silence (useful in wind/traffic/noisy rooms).
     */
    fun sendCurrentUtteranceNow() {
        val runScope = activeRunScope ?: return
        if (!chainedModeActive.get() || chainedTurnBusy.get() || _state.value.privacyCurtainActive) return
        val wav = vadDetector.forceFinish()
        _state.update { it.copy(userSpeakingNow = false, inputRms = 0f) }
        if (wav != null && chainedTurnBusy.compareAndSet(false, true)) {
            chainedTurnJob = runScope.launch {
                runChainedVoiceTurn(runScope, wav)
            }
        } else {
            cancelActiveStreamingStt()
        }
    }

    /**
     * Tap-to-Interrupt (Barge-In): instantly stops TTS audio playback (`<20ms` flush), interrupts
     * any in-flight Hermes agent turn, and returns cleanly to LISTENING.
     */
    fun interruptSpeaking() {
        if (!chainedModeActive.get()) {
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
            return
        }
        // Invalidate the current turn ID BEFORE cancelling so the cancelled turn's finally block
        // can NEVER clobber a newly started utterance's VAD or busy state (P1-5).
        activeChainedTurnId.incrementAndGet()
        chainedTurnJob?.cancel()
        chainedTurnJob = null
        runCatching { activeStreamingTts?.interrupt() }
        activeStreamingTts = null
        runCatching { chainedPlayer?.stop() }
        cancelActiveStreamingStt()
        vadDetector.reset()
        chainedTurnBusy.set(false)
        earconPlayer?.play(VoiceEarconCue.INTERRUPTED)
        val runScope = activeRunScope
        if (runScope != null) {
            runScope.launch(Dispatchers.IO) {
                runCatchingCancellable { chainedBackend?.interruptAgentTurn() }
            }
            val keepMuted = _state.value.isMuted || _state.value.privacyCurtainActive
            capture.setMuted(keepMuted)
            runCatching { startCaptureLoop(runScope) }
        }
        _state.update { current ->
            current.copy(
                outputRms = 0f,
                streamingAudioActive = false,
                assistantCaption = if (preferredInputMode == VoiceInputMode.PUSH_TO_TALK) {
                    "Interrupted — hold the orb to talk"
                } else {
                    "Interrupted — listening…"
                },
                phase = if (current.isMuted || current.privacyCurtainActive) {
                    VoicePhase.MUTED
                } else {
                    VoicePhase.LISTENING
                },
            )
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
        // Also discard any in-progress chained utterance / streaming STT so pre-curtain audio
        // can never leak into a post-curtain turn (P1-6).
        pushToTalkActive.set(false)
        vadDetector.reset()
        cancelActiveStreamingStt()
        val sentEnd = if (socketReadyForAudio.get()) {
            socket.sendAudioStreamEnd()
        } else {
            false
        }
        _state.update { current ->
            current.copy(
                privacyCurtainActive = true,
                isMuted = true,
                isPushToTalkPressed = false,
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
        val wasChained = chainedModeActive.getAndSet(false)
        socketReadyForAudio.set(false)
        chainedTurnBusy.set(false)
        pushToTalkActive.set(false)
        chainedTurnJob?.cancel()
        chainedTurnJob = null
        cancelActiveStreamingStt()
        runCatching { activeStreamingTts?.interrupt() }
        activeStreamingTts = null
        vadDetector.reset()
        chainedPlayer?.stop()
        bridge.cancelAllToolCalls()
        capture.stop()
        playback.stop()
        preRollBuffer.clear()
        routeController.release()
        socket.disconnect(disconnectReason)
        if (wasChained) {
            earconPlayer?.play(VoiceEarconCue.ENDED)
            runCatching { chainedBackend?.releaseVoiceLeases() }
        }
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
                userSpeakingNow = false,
                previousAssistantCaption = "",
                activeTools = emptyList(),
                startedAtMs = null,
                errorMessage = errorMessage,
                chainedMode = false,
                isPushToTalkPressed = false,
                streamingAudioActive = false,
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
        val myTurnId = chainedTurnSeq.incrementAndGet()
        activeChainedTurnId.set(myTurnId)
        val (immediateStt, pendingStt) = synchronized(sttLock) {
            val s = activeStreamingStt.also { activeStreamingStt = null }
            val d = activeStreamingSttDeferred.also { activeStreamingSttDeferred = null }
            s to d
        }
        val sttSession = immediateStt ?: runCatchingCancellable {
            kotlinx.coroutines.withTimeoutOrNull(250L) { pendingStt?.await() }
        }.getOrNull().also {
            synchronized(sttLock) {
                if (activeStreamingStt === it) activeStreamingStt = null
            }
        }
        try {
            // Pause microphone capture during chained half-duplex playback so the audio HAL never
            // ducks stereo media speaker volume into narrowband call/AEC mode and never echoes.
            capture.stop()
            _state.update { it.copy(phase = VoicePhase.THINKING, inputRms = 0f, activeTools = emptyList()) }
            earconPlayer?.play(VoiceEarconCue.THINKING)

            val streamedTranscript = runCatchingCancellable { sttSession?.finishAndGetTranscript()?.trim() }.getOrNull()
            val transcript = if (!streamedTranscript.isNullOrBlank()) {
                streamedTranscript
            } else {
                backend.transcribeWav(wavBytes).trim()
            }
            if (transcript.isEmpty() || !chainedModeActive.get()) {
                return
            }
            // Discard residual TTS self-echo picked up right after playback ends.
            val recentSpoken = lastSpokenAssistantText
            if (recentSpoken.isNotBlank() &&
                com.hermes.android.audio.chained.isTtsSelfEcho(transcript, recentSpoken)
            ) {
                return
            }
            // Hands-free stop phrase ("stop", "goodbye", "that's all", "hey hermes stop"):
            // end the voice session cleanly without wasting an LLM round-trip.
            if (com.hermes.android.audio.chained.isVoiceStopCommand(transcript)) {
                _state.update { it.copy(userCaption = transcript, assistantCaption = "Ending voice session…") }
                scope.launch {
                    stopSession(reason = "voice_stop_command")
                }
                return
            }
            // Allow lockscreen-gated Lane A spoken approval/clarify handling to consume the utterance.
            val interceptor = spokenTranscriptInterceptor
            if (interceptor != null && runCatchingCancellable { interceptor(transcript) }.getOrDefault(false)) {
                _state.update { it.copy(userCaption = transcript) }
                return
            }
            _state.update { it.copy(userCaption = transcript, assistantCaption = "Thinking…") }

            // Path A: Try native Hermes WebSocket streaming TTS (/api/audio/speak-stream) first for
            // gapless continuous PCM playback with sub-second first-audio latency and instant barge-in.
            val streamingTts = runCatchingCancellable {
                backend.openStreamingTts(
                    onSpeakingStarted = {
                        _state.update { current ->
                            if (current.privacyCurtainActive) current
                            else current.copy(phase = VoicePhase.SPEAKING, streamingAudioActive = true)
                        }
                    },
                    onOutputRms = { rms ->
                        _state.update { current ->
                            if (current.privacyCurtainActive) current
                            else current.copy(phase = VoicePhase.SPEAKING, outputRms = rms, streamingAudioActive = true)
                        }
                    },
                )
            }.getOrNull()

            if (streamingTts != null) {
                activeStreamingTts = streamingTts
                _state.update { it.copy(streamingAudioActive = true) }
                var streamedReply = ""
                var streamSucceeded = false
                try {
                    streamedReply = backend.streamAgentReply(
                        transcript = transcript,
                        onToolActivity = { tools ->
                            _state.update { it.copy(activeTools = tools) }
                        },
                    ) { delta, fullSoFar ->
                        if (fullSoFar.isNotBlank()) {
                            _state.update { it.copy(assistantCaption = fullSoFar) }
                        }
                        if (delta.isNotEmpty() && chainedModeActive.get()) {
                            streamingTts.sendTextDelta(delta)
                        }
                    }.trim()
                    if (streamedReply.isNotEmpty()) {
                        lastSpokenAssistantText = streamedReply
                        _state.update { it.copy(assistantCaption = streamedReply) }
                    }
                    if (chainedModeActive.get()) {
                        streamSucceeded = streamingTts.finishAndAwaitPlayback()
                    }
                } finally {
                    if (activeStreamingTts === streamingTts) {
                        activeStreamingTts = null
                    }
                    _state.update { it.copy(streamingAudioActive = false) }
                }
                // Safety net: if Hermes returned {"type":"fallback"} before playing any PCM audio,
                // seamlessly synthesize and play via HTTP /api/audio/speak so the user hears the reply!
                if (!streamSucceeded && streamedReply.isNotEmpty() && chainedModeActive.get()) {
                    val clean = com.hermes.android.audio.chained.stripMarkdownForSpeech(streamedReply)
                    if (clean.isNotEmpty()) {
                        val audio = runCatchingCancellable { backend.synthesizeSpeech(clean) }.getOrNull()
                        if (audio != null && chainedModeActive.get()) {
                            _state.update { current ->
                                if (current.privacyCurtainActive) current
                                else current.copy(phase = VoicePhase.SPEAKING, outputRms = 0.5f)
                            }
                            chainedPlayer?.play(audio)
                        }
                    }
                }
                return
            }

            // Path B: Fallback per-sentence HTTP TTS synthesis + MediaPlayer queue.
            coroutineScope {
                val chunker = StreamingSentenceChunker()
                val audioQueue = Channel<Deferred<SynthesizedAudio?>>(capacity = 2)
                var playedAny = false

                fun enqueueSentences(sentences: List<String>) {
                    for (sentence in sentences) {
                        if (!chainedModeActive.get()) return
                        val job = async(Dispatchers.IO) {
                            runCatchingCancellable { backend.synthesizeSpeech(sentence) }.getOrNull()
                        }
                        if (audioQueue.trySend(job).isFailure) {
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

                val playbackJob = launch {
                    for (deferredAudio in audioQueue) {
                        if (!chainedModeActive.get()) {
                            deferredAudio.cancel()
                            continue
                        }
                        val audio = runCatchingCancellable { deferredAudio.await() }.getOrNull() ?: continue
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
                    val reply = backend.streamAgentReply(
                        transcript = transcript,
                        onToolActivity = { tools ->
                            _state.update { it.copy(activeTools = tools) }
                        },
                    ) { delta, fullSoFar ->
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
                        lastSpokenAssistantText = reply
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
            runCatching { sttSession?.cancel() }
            runCatching { activeStreamingTts?.interrupt() }
            activeStreamingTts = null
            throw ce
        } catch (t: Throwable) {
            val safe = SecretRedactor.redact(t.message ?: "Voice turn failed")
            _state.update { it.copy(assistantCaption = safe) }
        } finally {
            // Only clean up shared turn state if this turn is still the active one;
            // prevents a cancelled turn from clobbering a newer post-barge-in turn (P1-5).
            if (activeChainedTurnId.get() == myTurnId) {
                vadDetector.reset()
                val wasBusy = chainedTurnBusy.getAndSet(false)
                if (wasBusy && chainedModeActive.get()) {
                    val keepMuted = _state.value.isMuted || _state.value.privacyCurtainActive
                    capture.setMuted(keepMuted)
                    runCatching { startCaptureLoop(runScope) }
                    _state.update { current ->
                        current.copy(
                            outputRms = 0f,
                            activeTools = emptyList(),
                            streamingAudioActive = false,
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
