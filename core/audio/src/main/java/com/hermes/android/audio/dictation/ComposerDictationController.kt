package com.hermes.android.audio.dictation

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.hermes.android.audio.chained.pcm16kMonoToWav
import com.hermes.android.audio.pcm.AndroidAudioRecordCapture
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class DictationPhase {
    IDLE,
    LISTENING,
    TRANSCRIBING,
    ERROR,
}

data class DictationState(
    val phase: DictationPhase = DictationPhase.IDLE,
    val partialText: String = "",
    val audioLevel: Float = 0f,
    val usingGatewayFallback: Boolean = false,
    val errorMessage: String? = null,
) {
    val isActive: Boolean
        get() = phase == DictationPhase.LISTENING || phase == DictationPhase.TRANSCRIBING
}

/**
 * Pure helper that tracks how live dictation partials merge into an existing composer draft
 * without clobbering manual edits the user makes mid-dictation.
 */
class DictationDraftMerger {
    private var active: Boolean = false
    private var baseDraft: String = ""
    private var lastAppliedDraft: String = ""
    private var userEditedManually: Boolean = false

    val isActive: Boolean get() = active
    val wasManuallyEdited: Boolean get() = userEditedManually

    fun begin(currentDraft: String) {
        active = true
        baseDraft = currentDraft
        lastAppliedDraft = currentDraft
        userEditedManually = false
    }

    fun onUserDraftChanged(newDraft: String) {
        if (!active) return
        if (newDraft != lastAppliedDraft) {
            userEditedManually = true
        }
    }

    fun applyPartial(partial: String): String? {
        if (!active || userEditedManually) return null
        val merged = joinDictationText(baseDraft, partial)
        lastAppliedDraft = merged
        return merged
    }

    fun finish(finalText: String): String? {
        if (!active) return null
        val wasEdited = userEditedManually
        val merged = if (!wasEdited && finalText.isNotBlank()) {
            joinDictationText(baseDraft, finalText)
        } else {
            null
        }
        reset()
        return merged
    }

    fun cancel(): String? {
        if (!active) return null
        val restore = if (!userEditedManually) baseDraft else null
        reset()
        return restore
    }

    fun reset() {
        active = false
        baseDraft = ""
        lastAppliedDraft = ""
        userEditedManually = false
    }

    companion object {
        fun joinDictationText(prefix: String, spoken: String): String {
            val cleanSpoken = spoken.trim()
            if (cleanSpoken.isEmpty()) return prefix
            if (prefix.isEmpty()) return cleanSpoken
            val sep = if (prefix.last().isWhitespace()) "" else " "
            return "$prefix$sep$cleanSpoken"
        }
    }
}

/**
 * Coordinates inline text-composer dictation:
 * 1. Tries Android's on-device `SpeechRecognizer` (API 31+) first, then walks installed external
 *    `RecognitionService`s (skipping Diaktor's own package).
 * 2. If speech recognition fails before speech begins (missing pack, service unavailable, OEM restriction),
 *    automatically falls back to recording 16kHz PCM and transcribing via Hermes `/api/audio/transcribe`.
 */
class ComposerDictationController(
    context: Context,
    private val scope: CoroutineScope,
    private val transcribeViaGateway: suspend (wavBytes: ByteArray) -> String,
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val _state = MutableStateFlow(DictationState())
    val state: StateFlow<DictationState> = _state.asStateFlow()

    private val fallbackActive = AtomicBoolean(false)
    private val fallbackPcmLock = Any()
    private val fallbackPcm = ByteArrayOutputStream()
    private var fallbackCapture: AndroidAudioRecordCapture? = null
    private var fallbackJob: Job? = null

    private var activeRecognizer: SpeechRecognizer? = null
    private var candidateIndex = 0
    private var candidates: List<RecognizerCandidate> = emptyList()
    private var heardSpeechOnRecognizer = false

    @Volatile
    private var onPartialCallback: ((String) -> Unit)? = null

    @Volatile
    private var onFinalCallback: ((String) -> Unit)? = null

    @Volatile
    private var onCancelledCallback: (() -> Unit)? = null

    private sealed interface RecognizerCandidate {
        data object OnDevice : RecognizerCandidate
        data class Service(val component: ComponentName) : RecognizerCandidate
        data object SystemDefault : RecognizerCandidate
    }

    fun start(
        onPartial: (String) -> Unit,
        onFinal: (String) -> Unit,
        onCancelled: () -> Unit = {},
    ) {
        stopInternal(notifyCancel = false)
        onPartialCallback = onPartial
        onFinalCallback = onFinal
        onCancelledCallback = onCancelled

        candidates = discoverRecognizerCandidates()
        candidateIndex = 0
        heardSpeechOnRecognizer = false
        _state.value = DictationState(phase = DictationPhase.LISTENING)

        if (candidates.isEmpty()) {
            startGatewayCaptureFallback()
        } else {
            mainHandler.post { tryNextRecognizerOnMain() }
        }
    }

    fun finishAndTranscribe() {
        if (fallbackActive.get()) {
            finishGatewayCaptureFallback()
            return
        }
        mainHandler.post {
            val recognizer = activeRecognizer
            if (recognizer != null) {
                _state.update { it.copy(phase = DictationPhase.TRANSCRIBING, audioLevel = 0f) }
                runCatching { recognizer.stopListening() }
            } else {
                _state.value = DictationState()
            }
        }
    }

    fun cancel() {
        stopInternal(notifyCancel = true)
    }

    private fun stopInternal(notifyCancel: Boolean) {
        fallbackActive.set(false)
        fallbackJob?.cancel()
        fallbackJob = null
        runCatching { fallbackCapture?.stop() }
        fallbackCapture = null
        synchronized(fallbackPcmLock) { fallbackPcm.reset() }

        mainHandler.post {
            destroyRecognizerOnMain()
        }
        _state.value = DictationState()
        if (notifyCancel) {
            onCancelledCallback?.invoke()
        }
    }

    private fun discoverRecognizerCandidates(): List<RecognizerCandidate> {
        val list = mutableListOf<RecognizerCandidate>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext)
        ) {
            list.add(RecognizerCandidate.OnDevice)
        }
        val queryIntent = Intent(RecognitionService.SERVICE_INTERFACE)
        val services = runCatching {
            @Suppress("DEPRECATION")
            appContext.packageManager.queryIntentServices(queryIntent, PackageManager.MATCH_ALL)
        }.getOrDefault(emptyList())

        val ownPkg = appContext.packageName
        val ranked = services
            .mapNotNull { it.serviceInfo }
            .filter { it.packageName != ownPkg }
            .sortedBy { info ->
                when (info.packageName) {
                    "com.google.android.googlequicksearchbox" -> 0
                    "com.google.android.tts" -> 1
                    "com.google.android.as" -> 2
                    else -> 3
                }
            }
            .map { RecognizerCandidate.Service(ComponentName(it.packageName, it.name)) }

        list.addAll(ranked)
        if (list.isEmpty() && SpeechRecognizer.isRecognitionAvailable(appContext)) {
            list.add(RecognizerCandidate.SystemDefault)
        }
        return list
    }

    private fun tryNextRecognizerOnMain() {
        destroyRecognizerOnMain()
        if (candidateIndex >= candidates.size) {
            startGatewayCaptureFallback()
            return
        }
        val candidate = candidates[candidateIndex++]
        heardSpeechOnRecognizer = false

        val recognizer = runCatching {
            when (candidate) {
                RecognizerCandidate.OnDevice -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    SpeechRecognizer.createOnDeviceSpeechRecognizer(appContext)
                } else {
                    null
                }
                is RecognizerCandidate.Service -> SpeechRecognizer.createSpeechRecognizer(appContext, candidate.component)
                RecognizerCandidate.SystemDefault -> SpeechRecognizer.createSpeechRecognizer(appContext)
            }
        }.getOrNull()

        if (recognizer == null) {
            tryNextRecognizerOnMain()
            return
        }

        activeRecognizer = recognizer
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                _state.update { it.copy(phase = DictationPhase.LISTENING, usingGatewayFallback = false) }
            }

            override fun onBeginningOfSpeech() {
                heardSpeechOnRecognizer = true
            }

            private var lastRmsUpdateMs = 0L
            private var lastRmsLevel = -1f

            override fun onRmsChanged(rmsdB: Float) {
                val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                val nowMs = System.currentTimeMillis()
                if (nowMs - lastRmsUpdateMs >= 50L && kotlin.math.abs(normalized - lastRmsLevel) >= 0.03f) {
                    lastRmsUpdateMs = nowMs
                    lastRmsLevel = normalized
                    _state.update { it.copy(audioLevel = normalized) }
                }
            }

            override fun onBufferReceived(buffer: ByteArray?) = Unit

            override fun onEndOfSpeech() {
                _state.update { it.copy(phase = DictationPhase.TRANSCRIBING, audioLevel = 0f) }
            }

            override fun onError(error: Int) {
                val canRetryAnother = !heardSpeechOnRecognizer && error in setOf(
                    SpeechRecognizer.ERROR_CLIENT,
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                    SpeechRecognizer.ERROR_SERVER,
                    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
                    SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE,
                    SpeechRecognizer.ERROR_NETWORK,
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
                )
                if (canRetryAnother && candidateIndex <= candidates.size) {
                    tryNextRecognizerOnMain()
                    return
                }
                destroyRecognizerOnMain()
                val partial = _state.value.partialText.trim()
                if (partial.isNotEmpty() && error == SpeechRecognizer.ERROR_NO_MATCH) {
                    _state.value = DictationState()
                    onFinalCallback?.invoke(partial)
                } else if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                    _state.value = DictationState()
                    onCancelledCallback?.invoke()
                } else {
                    _state.value = DictationState(
                        phase = DictationPhase.ERROR,
                        errorMessage = "Dictation error ($error)",
                    )
                }
            }

            override fun onResults(results: Bundle?) {
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()
                destroyRecognizerOnMain()
                _state.value = DictationState()
                if (text.isNotEmpty()) {
                    onFinalCallback?.invoke(text)
                } else {
                    onCancelledCallback?.invoke()
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()
                if (partial.isNotEmpty()) {
                    heardSpeechOnRecognizer = true
                    _state.update { it.copy(partialText = partial) }
                    onPartialCallback?.invoke(partial)
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        runCatching { recognizer.startListening(intent) }.onFailure {
            tryNextRecognizerOnMain()
        }
    }

    private fun destroyRecognizerOnMain() {
        val rec = activeRecognizer ?: return
        activeRecognizer = null
        runCatching { rec.cancel() }
        runCatching { rec.destroy() }
    }

    private fun startGatewayCaptureFallback() {
        fallbackActive.set(true)
        synchronized(fallbackPcmLock) { fallbackPcm.reset() }
        _state.value = DictationState(
            phase = DictationPhase.LISTENING,
            usingGatewayFallback = true,
        )
        val capture = AndroidAudioRecordCapture()
        capture.setUseCommunicationSource(false)
        capture.setMuted(false)
        fallbackCapture = capture
        runCatching {
            capture.start(scope) { pcm, rms ->
                if (!fallbackActive.get() || pcm.isEmpty()) return@start
                synchronized(fallbackPcmLock) {
                    if (fallbackPcm.size() < MAX_FALLBACK_BYTES) {
                        fallbackPcm.write(pcm)
                    }
                }
                _state.update { it.copy(audioLevel = (rms * 4f).coerceIn(0f, 1f)) }
            }
        }.onFailure { err ->
            fallbackActive.set(false)
            fallbackCapture = null
            _state.value = DictationState(
                phase = DictationPhase.ERROR,
                errorMessage = err.message ?: "Unable to start microphone",
            )
        }
    }

    private fun finishGatewayCaptureFallback() {
        if (!fallbackActive.compareAndSet(true, false)) return
        runCatching { fallbackCapture?.stop() }
        fallbackCapture = null
        val pcmBytes = synchronized(fallbackPcmLock) {
            val out = fallbackPcm.toByteArray()
            fallbackPcm.reset()
            out
        }
        if (pcmBytes.size < MIN_FALLBACK_BYTES) {
            _state.value = DictationState()
            onCancelledCallback?.invoke()
            return
        }
        _state.update { it.copy(phase = DictationPhase.TRANSCRIBING, audioLevel = 0f) }
        fallbackJob = scope.launch(Dispatchers.IO) {
            val wav = pcm16kMonoToWav(pcmBytes)
            val result = runCatching { transcribeViaGateway(wav).trim() }
            result.onSuccess { text ->
                _state.value = DictationState()
                if (text.isNotEmpty()) {
                    onFinalCallback?.invoke(text)
                } else {
                    onCancelledCallback?.invoke()
                }
            }.onFailure { err ->
                _state.value = DictationState(
                    phase = DictationPhase.ERROR,
                    errorMessage = err.message ?: "Transcription failed",
                )
            }
        }
    }

    companion object {
        private const val MIN_FALLBACK_BYTES = 16_000 * 2 / 4 // 250ms
        private const val MAX_FALLBACK_BYTES = 16_000 * 2 * 90 // 90s cap
    }
}
