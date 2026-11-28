package com.hermes.android.audio.chained

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import com.hermes.android.audio.pcm.PcmLevelMeter
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.withLock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class VadSpeedPreset(val label: String, val silenceFrames: Int) {
    FAST("Fast", 30),         // ~600ms
    BALANCED("Balanced", 43), // ~860ms
    THOUGHTFUL("Thoughtful", 65), // ~1.3s
}

enum class VoiceInputMode(val label: String) {
    HANDS_FREE("Hands-Free"),
    PUSH_TO_TALK("Hold to Talk"),
}

/**
 * Live streaming STT session (`/api/audio/transcribe-stream`) receiving 16kHz s16le mono PCM
 * frames while the user speaks and surfacing real-time partial transcripts.
 */
interface StreamingSttSession {
    fun sendPcm(pcmBytes: ByteArray)
    suspend fun finishAndGetTranscript(): String
    fun cancel()
}

/**
 * Live streaming TTS session (`/api/audio/speak-stream`) receiving incremental LLM text deltas
 * and emitting continuous raw int16 PCM audio directly to a low-latency `AudioTrack`.
 */
interface StreamingTtsSession {
    fun sendTextDelta(delta: String)
    suspend fun finishAndAwaitPlayback(): Boolean
    fun interrupt()
}

/**
 * Backend adapter for Stock Hermes Voice mode (preferring WebSocket streaming STT/TTS + warm
 * model leases, with seamless fallback to HTTP `/api/audio/transcribe` & `/api/audio/speak`).
 */
interface ChainedVoiceBackend {
    suspend fun transcribeWav(wavBytes: ByteArray): String
    suspend fun askAgent(transcript: String, onPartialReply: (String) -> Unit): String

    /**
     * Streams incremental text deltas as the agent responds so TTS can synthesize and play
     * completed sentences concurrently while the model is still generating.
     */
    suspend fun streamAgentReply(
        transcript: String,
        onToolActivity: (List<String>) -> Unit = {},
        onDelta: (delta: String, fullSoFar: String) -> Unit,
    ): String {
        var lastLen = 0
        val finalReply = askAgent(transcript) { full ->
            if (full.length > lastLen) {
                val delta = full.substring(lastLen)
                lastLen = full.length
                onDelta(delta, full)
            }
        }
        if (finalReply.length > lastLen) {
            onDelta(finalReply.substring(lastLen), finalReply)
        }
        return finalReply
    }

    suspend fun synthesizeSpeech(text: String): SynthesizedAudio?

    /** Optional: acquire warm STT/TTS model leases on call start so first-turn latency is minimal. */
    suspend fun acquireVoiceLeases() {}

    /** Optional: release warm STT/TTS model leases on call end. */
    suspend fun releaseVoiceLeases() {}

    /** Optional: interrupt an in-flight Hermes agent turn during voice barge-in. */
    suspend fun interruptAgentTurn() {}

    /** Optional: open a live WebSocket STT stream (`/api/audio/transcribe-stream`). Returns null to fall back to WAV POST. */
    suspend fun openStreamingStt(
        sampleRateHz: Int = 16_000,
        onPartialTranscript: (String) -> Unit,
    ): StreamingSttSession? = null

    /** Optional: open a live WebSocket PCM TTS stream (`/api/audio/speak-stream`). Returns null to fall back to per-sentence HTTP. */
    suspend fun openStreamingTts(
        onSpeakingStarted: () -> Unit,
        onOutputRms: (Float) -> Unit,
    ): StreamingTtsSession? = null
}

/**
 * Continuous low-latency PCM player using `USAGE_MEDIA` + `CONTENT_TYPE_SPEECH` so streaming
 * `/api/audio/speak-stream` audio plays at full stereo speaker / Bluetooth A2DP volume with
 * zero temp files, zero inter-sentence gaps, and instant `<20ms` barge-in flush.
 */
class AndroidStreamingMediaPcmPlayer {
    private val trackRwLock = ReentrantReadWriteLock()
    private val generation = AtomicLong(0L)

    @Volatile
    private var track: AudioTrack? = null

    @Volatile
    private var currentSampleRate: Int = 0

    @Volatile
    private var currentChannels: Int = 1

    fun beginSession(): Long = generation.incrementAndGet()

    fun writePcm(
        pcmBytes: ByteArray,
        sampleRateHz: Int,
        channels: Int = 1,
        expectedGeneration: Long = generation.get(),
        onRms: ((Float) -> Unit)? = null,
    ): Boolean {
        if (pcmBytes.isEmpty() || expectedGeneration != generation.get()) return false
        val safeRate = sampleRateHz.coerceIn(8_000, 48_000)
        val safeChannels = if (channels >= 2) 2 else 1
        if (track == null || currentSampleRate != safeRate || currentChannels != safeChannels) {
            trackRwLock.writeLock().withLock {
                if (expectedGeneration != generation.get()) return false
                ensureTrackLocked(safeRate, safeChannels)
            }
        }
        val sliceBytes = ((safeRate * safeChannels * 2) / 50).coerceAtLeast(640)
        var offset = 0
        var totalWritten = 0
        while (offset < pcmBytes.size && expectedGeneration == generation.get()) {
            val len = (pcmBytes.size - offset).coerceAtMost(sliceBytes)
            val written = trackRwLock.readLock().withLock {
                if (expectedGeneration != generation.get()) return@withLock -1
                val active = track ?: return@withLock -1
                runCatching {
                    active.write(pcmBytes, offset, len, AudioTrack.WRITE_BLOCKING)
                }.getOrDefault(-1)
            }
            if (written <= 0 || expectedGeneration != generation.get()) break
            totalWritten += written
            offset += written
        }
        if (totalWritten > 0 && expectedGeneration == generation.get()) {
            onRms?.invoke(PcmLevelMeter.computeNormalizedRms(pcmBytes, totalWritten))
            return true
        }
        return false
    }

    fun flushAndStop() {
        generation.incrementAndGet()
        // Immediately interrupt any in-flight write() before acquiring writeLock to safely release().
        track?.let { active ->
            runCatching {
                if (active.playState == AudioTrack.PLAYSTATE_PLAYING) {
                    active.pause()
                }
                active.flush()
            }
        }
        trackRwLock.writeLock().withLock {
            val active = track ?: return
            track = null
            currentSampleRate = 0
            runCatching {
                active.pause()
                active.flush()
                active.stop()
            }
            runCatching { active.release() }
        }
    }

    private fun ensureTrackLocked(sampleRateHz: Int, channels: Int): AudioTrack? {
        val safeRate = sampleRateHz.coerceIn(8_000, 48_000)
        val safeChannels = if (channels >= 2) 2 else 1
        if (track != null && currentSampleRate == safeRate && currentChannels == safeChannels) {
            return track
        }
        track?.let { old ->
            runCatching {
                old.pause()
                old.flush()
                old.stop()
                old.release()
            }
        }
        val channelMask = if (safeChannels == 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
        val minBuf = AudioTrack.getMinBufferSize(safeRate, channelMask, AudioFormat.ENCODING_PCM_16BIT)
            .coerceAtLeast(safeRate * safeChannels * 2 / 10)
        val built = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(safeRate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(channelMask)
                    .build()
            )
            .setBufferSizeInBytes(minBuf * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        built.play()
        track = built
        currentSampleRate = safeRate
        currentChannels = safeChannels
        return built
    }
}

data class SynthesizedAudio(
    val bytes: ByteArray,
    val mimeType: String,
)

interface ChainedVoiceAudioPlayer {
    suspend fun play(audio: SynthesizedAudio)
    fun pause() {}
    fun resume() {}
    fun stop()
}

/**
 * Plays synthesized TTS clips (`audio/mpeg`, `audio/wav`, `audio/ogg`) via Android [MediaPlayer]
 * routed through `USAGE_MEDIA` / `CONTENT_TYPE_SPEECH` so chained half-duplex voice plays at full
 * stereo speaker / Bluetooth A2DP media volume instead of the quiet narrowband call channel.
 */
class AndroidMediaPlayerVoicePlayer(
    private val context: Context,
) : ChainedVoiceAudioPlayer {
    private val lock = Any()

    @Volatile
    private var activePlayer: MediaPlayer? = null

    @Volatile
    private var activeDone: CompletableDeferred<Unit>? = null

    override suspend fun play(audio: SynthesizedAudio) = withContext(Dispatchers.IO) {
        if (audio.bytes.isEmpty()) return@withContext
        stop()
        val ext = when {
            audio.mimeType.contains("wav", ignoreCase = true) -> ".wav"
            audio.mimeType.contains("ogg", ignoreCase = true) -> ".ogg"
            audio.mimeType.contains("opus", ignoreCase = true) -> ".opus"
            else -> ".mp3"
        }
        val tmp = File.createTempFile("hermes_tts_", ext, context.cacheDir)
        try {
            tmp.writeBytes(audio.bytes)
            val done = CompletableDeferred<Unit>()
            val player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(tmp.absolutePath)
                setOnCompletionListener { done.complete(Unit) }
                setOnErrorListener { _, _, _ ->
                    done.complete(Unit)
                    true
                }
                prepare()
            }
            synchronized(lock) {
                activePlayer = player
                activeDone = done
            }
            player.start()
            done.await()
        } finally {
            stop()
            runCatching { tmp.delete() }
        }
    }

    override fun pause() {
        synchronized(lock) {
            runCatching {
                val p = activePlayer
                if (p != null && p.isPlaying) p.pause()
            }
        }
    }

    override fun resume() {
        synchronized(lock) {
            runCatching {
                val p = activePlayer
                if (p != null && !p.isPlaying) p.start()
            }
        }
    }

    override fun stop() {
        val player: MediaPlayer?
        val done: CompletableDeferred<Unit>?
        synchronized(lock) {
            player = activePlayer
            done = activeDone
            activePlayer = null
            activeDone = null
        }
        done?.complete(Unit)
        if (player != null) {
            runCatching {
                if (player.isPlaying) player.stop()
            }
            runCatching { player.release() }
        }
    }
}

/**
 * Adaptive energy-based VAD accumulator for 16kHz 16-bit mono PCM frames (20ms = 640 bytes).
 * Continuously tracks the ambient noise floor so car/AC noise doesn't jam VAD open, buffers a
 * 400ms pre-roll before speech onset, and emits a complete WAV clip (and optional live speech
 * onset/frame hooks for streaming STT) after configurable silence.
 */
class EnergyVadUtteranceDetector(
    private val onsetRms: Float = 0.026f,
    private val silenceRms: Float = 0.017f,
    private val onsetFramesRequired: Int = 3,
    silenceFramesToFinish: Int = VadSpeedPreset.BALANCED.silenceFrames,
    private val maxUtteranceBytes: Int = 16_000 * 2 * 25, // 25s max
    private val preRollFrames: Int = 20, // 400ms
) {
    private val preRoll = ArrayDeque<ByteArray>(preRollFrames + 1)
    private val speechBuffer = ByteArrayOutputStream()
    private var inSpeech = false
    private var consecutiveSpeechFrames = 0
    private var consecutiveSilenceFrames = 0
    private var consecutiveResumeSpeechFrames = 0
    private var consecutiveResumeMurmurFrames = 0
    private var noiseFloorRms = 0.006f
    @Volatile
    private var targetSilenceFrames = silenceFramesToFinish

    val isSpeakingNow: Boolean
        @Synchronized get() = inSpeech

    @Synchronized
    fun setSpeedPreset(preset: VadSpeedPreset) {
        targetSilenceFrames = preset.silenceFrames
    }

    @Synchronized
    fun reset() {
        preRoll.clear()
        speechBuffer.reset()
        inSpeech = false
        consecutiveSpeechFrames = 0
        consecutiveSilenceFrames = 0
        consecutiveResumeSpeechFrames = 0
        consecutiveResumeMurmurFrames = 0
    }

    /**
     * Feeds one 20ms PCM frame and returns a complete 16kHz mono WAV byte array once an utterance
     * finishes, or `null` while still listening/accumulating.
     * Optional [onSpeechStarted] receives buffered pre-roll PCM at onset, and [onSpeechFrame]
     * receives each live PCM frame during speech (used to feed `WS /api/audio/transcribe-stream`).
     */
    @Synchronized
    fun onPcmFrame(
        pcmBytes: ByteArray,
        rms: Float,
        onSpeechStarted: ((preRollPcm: ByteArray) -> Unit)? = null,
        onSpeechFrame: ((pcm: ByteArray) -> Unit)? = null,
    ): ByteArray? {
        if (pcmBytes.isEmpty()) return null
        val effectiveOnset = maxOf(onsetRms, (noiseFloorRms * 2.6f).coerceAtMost(0.085f))
        val effectiveSilence = maxOf(silenceRms, (noiseFloorRms * 1.75f).coerceAtMost(effectiveOnset * 0.8f))

        if (!inSpeech) {
            // Asymmetric ambient noise floor tracking: drops fast when room quiets, rises slowly
            // so steady fans/car noise don't jam VAD open or mask quiet speech.
            if (rms < effectiveOnset) {
                val alpha = if (rms < noiseFloorRms) 0.25f else 0.025f
                noiseFloorRms = (noiseFloorRms * (1f - alpha)) + (rms * alpha)
            }
            preRoll.addLast(pcmBytes.copyOf())
            while (preRoll.size > preRollFrames) preRoll.removeFirst()

            if (rms >= effectiveOnset) {
                consecutiveSpeechFrames++
                if (consecutiveSpeechFrames >= onsetFramesRequired) {
                    inSpeech = true
                    consecutiveSilenceFrames = 0
                    consecutiveResumeSpeechFrames = 0
                    consecutiveResumeMurmurFrames = 0
                    speechBuffer.reset()
                    for (chunk in preRoll) {
                        speechBuffer.write(chunk)
                    }
                    val initialBytes = speechBuffer.toByteArray()
                    preRoll.clear()
                    onSpeechStarted?.invoke(initialBytes)
                }
            } else {
                consecutiveSpeechFrames = 0
            }
            return null
        }

        speechBuffer.write(pcmBytes)
        onSpeechFrame?.invoke(pcmBytes)
        if (rms < effectiveSilence) {
            consecutiveSilenceFrames++
            consecutiveResumeSpeechFrames = 0
            consecutiveResumeMurmurFrames = 0
        } else if (consecutiveSilenceFrames > 0) {
            // Blip/spike rejection: during post-speech silence, require a brief sustained run
            // (60ms of speech or 160ms of murmur) before resetting the silence timer so car bumps
            // or background clicks don't perpetually delay end-of-speech.
            consecutiveSilenceFrames++
            if (rms >= effectiveOnset) {
                consecutiveResumeSpeechFrames++
                consecutiveResumeMurmurFrames++
            } else {
                consecutiveResumeSpeechFrames = 0
                consecutiveResumeMurmurFrames++
            }
            if (consecutiveResumeSpeechFrames >= 3 || consecutiveResumeMurmurFrames >= 8) {
                consecutiveSilenceFrames = 0
                consecutiveResumeSpeechFrames = 0
                consecutiveResumeMurmurFrames = 0
            }
        } else {
            consecutiveSilenceFrames = 0
            consecutiveResumeSpeechFrames = 0
            consecutiveResumeMurmurFrames = 0
        }

        val reachedEnd = consecutiveSilenceFrames >= targetSilenceFrames ||
            speechBuffer.size() >= maxUtteranceBytes
        if (!reachedEnd) return null

        val pcm = speechBuffer.toByteArray()
        reset()
        // Ignore ultra-short clicks (< 320ms)
        if (pcm.size < 16_000 * 2 * 32 / 100) return null
        return pcm16kMonoToWav(pcm)
    }

    /** Manually forces utterance completion (used when releasing Push-to-Talk). */
    @Synchronized
    fun forceFinish(): ByteArray? {
        val pcm = speechBuffer.toByteArray()
        reset()
        if (pcm.size < 16_000 * 2 * 25 / 100) return null
        return pcm16kMonoToWav(pcm)
    }

    /** Accumulates raw PCM frames unconditionally while the user holds the Push-to-Talk orb. */
    @Synchronized
    fun appendPushToTalkFrame(pcmBytes: ByteArray): Boolean {
        if (pcmBytes.isEmpty()) return false
        if (!inSpeech) {
            inSpeech = true
            speechBuffer.reset()
        }
        if (speechBuffer.size() < maxUtteranceBytes) {
            speechBuffer.write(pcmBytes)
            return true
        }
        return false
    }
}

fun pcm16kMonoToWav(pcmBytes: ByteArray): ByteArray {
    val sampleRate = 16_000
    val channels = 1
    val bitsPerSample = 16
    val byteRate = sampleRate * channels * bitsPerSample / 8
    val blockAlign = channels * bitsPerSample / 8
    val dataSize = pcmBytes.size
    val riffSize = 36 + dataSize

    val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
        put("RIFF".toByteArray(Charsets.US_ASCII))
        putInt(riffSize)
        put("WAVE".toByteArray(Charsets.US_ASCII))
        put("fmt ".toByteArray(Charsets.US_ASCII))
        putInt(16) // PCM fmt chunk size
        putShort(1.toShort()) // AudioFormat = PCM
        putShort(channels.toShort())
        putInt(sampleRate)
        putInt(byteRate)
        putShort(blockAlign.toShort())
        putShort(bitsPerSample.toShort())
        put("data".toByteArray(Charsets.US_ASCII))
        putInt(dataSize)
    }.array()

    return ByteArray(header.size + pcmBytes.size).also { out ->
        header.copyInto(out, 0)
        pcmBytes.copyInto(out, header.size)
    }
}

fun decodeDataUrlAudio(dataUrl: String, fallbackMime: String = "audio/mpeg"): SynthesizedAudio? {
    val comma = dataUrl.indexOf(',')
    if (comma <= 0) return null
    val header = dataUrl.substring(0, comma)
    val mime = header.removePrefix("data:").substringBefore(';').ifBlank { fallbackMime }
    val b64 = dataUrl.substring(comma + 1).trim()
    val bytes = runCatching { Base64.getDecoder().decode(b64) }.getOrNull() ?: return null
    if (bytes.isEmpty()) return null
    return SynthesizedAudio(bytes = bytes, mimeType = mime)
}

/**
 * Incrementally splits streamed LLM text deltas into natural speakable sentence chunks so TTS can
 * start speaking the opening sentence while the model is still generating the rest of the reply.
 */
class StreamingSentenceChunker(
    private val minSentenceChars: Int = 28,
    private val softClauseSplitChars: Int = 140,
    private val hardSplitChars: Int = 260,
) {
    private val buf = StringBuilder()

    @Synchronized
    fun feed(delta: String): List<String> {
        if (delta.isEmpty()) return emptyList()
        buf.append(delta)
        return drainReady(flushAll = false)
    }

    @Synchronized
    fun flush(): List<String> = drainReady(flushAll = true)

    @Synchronized
    fun reset() {
        buf.setLength(0)
    }

    private fun drainReady(flushAll: Boolean): List<String> {
        val out = mutableListOf<String>()
        while (buf.isNotEmpty()) {
            val current = buf.toString()
            // Hold back incomplete <think>...</think> blocks so internal reasoning isn't spoken.
            val thinkStart = current.indexOf("<think", ignoreCase = true)
            if (thinkStart >= 0 && current.indexOf("</think>", thinkStart, ignoreCase = true) < 0) {
                if (!flushAll) {
                    if (thinkStart > 0) {
                        val before = stripMarkdownForSpeech(current.substring(0, thinkStart))
                        if (before.isNotEmpty()) out.add(before)
                        buf.delete(0, thinkStart)
                    }
                    break
                }
            }

            // Hold back unclosed fenced code blocks (``` ...), unclosed Markdown links `[label](url`,
            // or incomplete `MEDIA:` directives so raw syntax is never read aloud mid-stream.
            if (!flushAll) {
                val holdIdx = findStreamingHoldbackIndex(current)
                if (holdIdx >= 0) {
                    if (holdIdx > 0) {
                        val safePrefix = current.substring(0, holdIdx)
                        val splitInSafe = findSplitIndex(safePrefix)
                        if (splitInSafe > 0) {
                            val rawPiece = safePrefix.substring(0, splitInSafe)
                            buf.delete(0, splitInSafe)
                            val cleaned = stripMarkdownForSpeech(rawPiece)
                            if (cleaned.isNotEmpty()) out.addAll(splitOversized(cleaned))
                            continue
                        }
                    }
                    break
                }
            }

            if (flushAll) {
                val cleaned = stripMarkdownForSpeech(current)
                buf.setLength(0)
                if (cleaned.isNotEmpty()) {
                    out.addAll(splitOversized(cleaned))
                }
                break
            }

            val splitIdx = findSplitIndex(current)
            if (splitIdx <= 0) break

            val rawPiece = current.substring(0, splitIdx)
            buf.delete(0, splitIdx)
            val cleaned = stripMarkdownForSpeech(rawPiece)
            if (cleaned.isNotEmpty()) {
                out.addAll(splitOversized(cleaned))
            }
        }
        return out
    }

    private fun findSplitIndex(text: String): Int {
        // 1. Prefer paragraph / newline break once we have enough text.
        val nl = text.indexOf('\n')
        if (nl >= minSentenceChars) {
            return nl + 1
        }
        // 2. Sentence-ending punctuation followed by whitespace (avoids splitting decimals like 3.14).
        for (i in minSentenceChars until text.length - 1) {
            val ch = text[i]
            val next = text[i + 1]
            if ((ch == '.' || ch == '!' || ch == '?' || ch == '…') && next.isWhitespace()) {
                return i + 1
            }
        }
        // 3. Long run-on sentence: split on clause punctuation (comma/semicolon/colon) past soft limit.
        if (text.length >= softClauseSplitChars) {
            for (i in softClauseSplitChars until text.length - 1) {
                val ch = text[i]
                if ((ch == ',' || ch == ';' || ch == ':') && text[i + 1].isWhitespace()) {
                    return i + 1
                }
            }
        }
        // 4. Hard cap: split at the last whitespace before hardSplitChars.
        if (text.length >= hardSplitChars) {
            val ws = text.lastIndexOf(' ', hardSplitChars)
            return if (ws > minSentenceChars) ws + 1 else hardSplitChars
        }
        return -1
    }

    private fun splitOversized(text: String): List<String> {
        if (text.length <= hardSplitChars) return listOf(text)
        val pieces = mutableListOf<String>()
        var start = 0
        while (start < text.length) {
            val end = (start + hardSplitChars).coerceAtMost(text.length)
            if (end == text.length) {
                pieces.add(text.substring(start).trim())
                break
            }
            val ws = text.lastIndexOf(' ', end)
            val cut = if (ws > start + minSentenceChars) ws else end
            val piece = text.substring(start, cut).trim()
            if (piece.isNotEmpty()) pieces.add(piece)
            start = cut
            while (start < text.length && text[start].isWhitespace()) start++
        }
        return pieces.filter { it.isNotEmpty() }
    }

    /**
     * Returns the earliest index where an unclosed code fence, unclosed markdown link, or trailing
     * `MEDIA:` directive begins, or `-1` if the buffer is safe to split normally.
     */
    private fun findStreamingHoldbackIndex(text: String): Int {
        var earliest = -1
        // Odd count of ``` means we are currently inside an unclosed fenced code block.
        var fenceIdx = text.indexOf("```")
        var fenceCount = 0
        var lastFenceIdx = -1
        while (fenceIdx >= 0) {
            fenceCount++
            lastFenceIdx = fenceIdx
            fenceIdx = text.indexOf("```", fenceIdx + 3)
        }
        if (fenceCount % 2 == 1 && lastFenceIdx >= 0) {
            earliest = lastFenceIdx
        }
        // Unclosed Markdown link `[label](url...` without closing `)`
        val openLink = text.lastIndexOf("](")
        if (openLink > 0 && text.indexOf(')', openLink + 2) < 0) {
            val bracketStart = text.lastIndexOf('[', openLink)
            val linkIdx = if (bracketStart >= 0) bracketStart else openLink
            earliest = if (earliest < 0) linkIdx else minOf(earliest, linkIdx)
        }
        // Trailing MEDIA: line without newline yet
        val mediaIdx = text.lastIndexOf("MEDIA:")
        if (mediaIdx >= 0 && text.indexOf('\n', mediaIdx) < 0) {
            earliest = if (earliest < 0) mediaIdx else minOf(earliest, mediaIdx)
        }
        return earliest
    }
}

private val THINK_BLOCK_RE = Regex("""<think[^>]*>.*?</think>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
private val UNCLOSED_THINK_RE = Regex("""<think[^>]*>.*$""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
private val FENCED_CODE_RE = Regex("""```[\s\S]*?```""")
private val UNCLOSED_FENCE_RE = Regex("""```[\s\S]*$""")
private val MEDIA_DIRECTIVE_RE = Regex("""(?m)^\s*MEDIA:[^\n]*$""")
private val MARKDOWN_LINK_RE = Regex("""\[([^\]]+)]\([^)]+\)""")
private val INLINE_CODE_RE = Regex("""`([^`]+)`""")
private val MARKDOWN_HEADING_OR_BULLET_RE = Regex("""(?m)^\s*(?:#{1,6}\s+|[-*+]\s+|\d+\.\s+)""")
private val MARKDOWN_EMPHASIS_RE = Regex("""[*_~]{1,3}""")
private val MULTI_SPACE_RE = Regex("""\s+""")

fun stripMarkdownForSpeech(raw: String): String {
    var text = THINK_BLOCK_RE.replace(raw, " ")
    text = UNCLOSED_THINK_RE.replace(text, " ")
    text = FENCED_CODE_RE.replace(text, " ")
    text = UNCLOSED_FENCE_RE.replace(text, " ")
    text = MEDIA_DIRECTIVE_RE.replace(text, " ")
    text = MARKDOWN_LINK_RE.replace(text, "$1")
    text = INLINE_CODE_RE.replace(text, "$1")
    text = MARKDOWN_HEADING_OR_BULLET_RE.replace(text, "")
    text = MARKDOWN_EMPHASIS_RE.replace(text, "")
    text = MULTI_SPACE_RE.replace(text, " ").trim()
    return text
}

private val STOP_COMMAND_PUNCT_RE = Regex("""[^\p{L}\p{N}\s']""")
private val VOICE_STOP_PHRASES = setOf(
    "stop",
    "stop listening",
    "stop voice",
    "stop voice chat",
    "end call",
    "end voice",
    "end voice chat",
    "hang up",
    "goodbye",
    "good bye",
    "bye",
    "bye bye",
    "that's all",
    "thats all",
    "never mind",
    "nevermind",
    "cancel",
    "quit",
    "exit",
    "done",
)

/**
 * Recognizes standalone hands-free stop phrases (optionally prefixed with `"hey hermes"` / `"hermes"` / `"diaktor"`)
 * so the user can end a call naturally without wasting an LLM round-trip — while allowing real commands
 * like `"stop the backup service"` to pass through untouched.
 */
fun isVoiceStopCommand(transcript: String): Boolean {
    val cleaned = STOP_COMMAND_PUNCT_RE.replace(transcript.lowercase(), " ")
        .replace(MULTI_SPACE_RE, " ")
        .trim()
    if (cleaned.isEmpty()) return false
    val withoutWake = cleaned
        .removePrefix("hey hermes ")
        .removePrefix("ok hermes ")
        .removePrefix("hermes ")
        .removePrefix("hey diaktor ")
        .removePrefix("diaktor ")
        .trim()
    return withoutWake in VOICE_STOP_PHRASES
}
