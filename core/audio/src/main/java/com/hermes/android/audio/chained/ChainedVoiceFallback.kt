package com.hermes.android.audio.chained

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Backend adapter for Stock Hermes Chained Voice mode (`/api/audio/transcribe` -> gateway prompt ->
 * `/api/audio/speak`), automatically used when `/api/audio/gemini-live/token` is not available on
 * the host (HTTP 404/405/503).
 */
interface ChainedVoiceBackend {
    suspend fun transcribeWav(wavBytes: ByteArray): String
    suspend fun askAgent(transcript: String, onPartialReply: (String) -> Unit): String
    suspend fun synthesizeSpeech(text: String): SynthesizedAudio?
}

data class SynthesizedAudio(
    val bytes: ByteArray,
    val mimeType: String,
)

interface ChainedVoiceAudioPlayer {
    suspend fun play(audio: SynthesizedAudio)
    fun stop()
}

/**
 * Plays synthesized TTS clips (`audio/mpeg`, `audio/wav`, `audio/ogg`) via Android [MediaPlayer]
 * routed through `USAGE_VOICE_COMMUNICATION` so it honors Bluetooth/Speaker routing.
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
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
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
 * Simple energy-based VAD accumulator for 16kHz 16-bit mono PCM frames (20ms = 640 bytes).
 * Buffers a short pre-roll before speech onset and emits a complete WAV clip after silence.
 */
class EnergyVadUtteranceDetector(
    private val onsetRms: Float = 0.028f,
    private val silenceRms: Float = 0.018f,
    private val onsetFramesRequired: Int = 3,
    private val silenceFramesToFinish: Int = 55, // ~1.1s at 20ms/frame
    private val maxUtteranceBytes: Int = 16_000 * 2 * 20, // 20s max
    private val preRollFrames: Int = 20, // 400ms
) {
    private val preRoll = ArrayDeque<ByteArray>(preRollFrames + 1)
    private val speechBuffer = ByteArrayOutputStream()
    private var inSpeech = false
    private var consecutiveSpeechFrames = 0
    private var consecutiveSilenceFrames = 0

    @Synchronized
    fun reset() {
        preRoll.clear()
        speechBuffer.reset()
        inSpeech = false
        consecutiveSpeechFrames = 0
        consecutiveSilenceFrames = 0
    }

    /**
     * Feeds one 20ms PCM frame and returns a complete 16kHz mono WAV byte array once an utterance
     * finishes, or `null` while still listening/accumulating.
     */
    @Synchronized
    fun onPcmFrame(pcmBytes: ByteArray, rms: Float): ByteArray? {
        if (pcmBytes.isEmpty()) return null
        if (!inSpeech) {
            preRoll.addLast(pcmBytes.copyOf())
            while (preRoll.size > preRollFrames) preRoll.removeFirst()

            if (rms >= onsetRms) {
                consecutiveSpeechFrames++
                if (consecutiveSpeechFrames >= onsetFramesRequired) {
                    inSpeech = true
                    consecutiveSilenceFrames = 0
                    speechBuffer.reset()
                    for (chunk in preRoll) {
                        speechBuffer.write(chunk)
                    }
                    preRoll.clear()
                }
            } else {
                consecutiveSpeechFrames = 0
            }
            return null
        }

        speechBuffer.write(pcmBytes)
        if (rms < silenceRms) {
            consecutiveSilenceFrames++
        } else {
            consecutiveSilenceFrames = 0
        }

        val reachedEnd = consecutiveSilenceFrames >= silenceFramesToFinish ||
            speechBuffer.size() >= maxUtteranceBytes
        if (!reachedEnd) return null

        val pcm = speechBuffer.toByteArray()
        reset()
        // Ignore ultra-short clicks (< 350ms)
        if (pcm.size < 16_000 * 2 * 35 / 100) return null
        return pcm16kMonoToWav(pcm)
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
