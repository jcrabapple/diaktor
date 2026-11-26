package com.hermes.android.audio.chained

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

enum class VoiceEarconCue {
    CONNECTED,
    LISTENING_READY,
    THINKING,
    INTERRUPTED,
    ENDED,
}

interface VoiceEarconPlayer {
    var enabled: Boolean
    fun play(cue: VoiceEarconCue)
}

/**
 * Generates and plays ultra-lightweight, gentle harmonic PCM chimes (`USAGE_MEDIA` /
 * `CONTENT_TYPE_SONIFICATION`) with smooth exponential attack/decay envelopes so voice state
 * transitions feel tactile and eyes-free without jarring system beeps.
 */
class AndroidVoiceEarconPlayer(
    private val scope: CoroutineScope,
    @Volatile override var enabled: Boolean = true,
) : VoiceEarconPlayer {

    override fun play(cue: VoiceEarconCue) {
        if (!enabled) return
        val pcm = synthesizeEarconPcm(cue)
        if (pcm.isEmpty()) return
        scope.launch(Dispatchers.IO) {
            runCatching { playPcmOneShot(pcm) }
        }
    }

    private fun playPcmOneShot(pcmBytes: ByteArray) {
        val sampleRate = EARCON_SAMPLE_RATE
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(pcmBytes.size)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf.coerceAtLeast(pcmBytes.size))
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        try {
            track.write(pcmBytes, 0, pcmBytes.size)
            track.play()
            val durationMs = ((pcmBytes.size / 2L) * 1_000L / sampleRate) + 40L
            Thread.sleep(durationMs.coerceIn(60L, 450L))
        } finally {
            runCatching { track.stop() }
            runCatching { track.release() }
        }
    }

    companion object {
        const val EARCON_SAMPLE_RATE = 24_000

        internal fun synthesizeEarconPcm(cue: VoiceEarconCue): ByteArray = when (cue) {
            // Warm rising fifth (A4 -> E5)
            VoiceEarconCue.CONNECTED -> renderNotes(
                listOf(
                    ToneNote(440.0, durationMs = 75, gain = 0.14),
                    ToneNote(659.25, durationMs = 115, gain = 0.16),
                )
            )
            // Soft single crystalline ping (C5)
            VoiceEarconCue.LISTENING_READY -> renderNotes(
                listOf(ToneNote(523.25, durationMs = 65, gain = 0.11))
            )
            // Gentle muted low-mid pulse (G4)
            VoiceEarconCue.THINKING -> renderNotes(
                listOf(ToneNote(392.0, durationMs = 60, gain = 0.09))
            )
            // Crisp quick double-tap downward (E5 -> B4)
            VoiceEarconCue.INTERRUPTED -> renderNotes(
                listOf(
                    ToneNote(659.25, durationMs = 45, gain = 0.13),
                    ToneNote(493.88, durationMs = 55, gain = 0.11),
                )
            )
            // Soft resolving descent (E5 -> A4)
            VoiceEarconCue.ENDED -> renderNotes(
                listOf(
                    ToneNote(659.25, durationMs = 65, gain = 0.12),
                    ToneNote(440.0, durationMs = 110, gain = 0.11),
                )
            )
        }

        private data class ToneNote(
            val freqHz: Double,
            val durationMs: Int,
            val gain: Double,
        )

        private fun renderNotes(notes: List<ToneNote>): ByteArray {
            val totalSamples = notes.sumOf { (EARCON_SAMPLE_RATE * it.durationMs) / 1000 }
            val buf = ByteBuffer.allocate(totalSamples * 2).order(ByteOrder.LITTLE_ENDIAN)
            for (note in notes) {
                val count = (EARCON_SAMPLE_RATE * note.durationMs) / 1000
                val attackSamples = (EARCON_SAMPLE_RATE * 0.008).toInt().coerceAtLeast(1)
                for (i in 0 until count) {
                    val t = i.toDouble() / EARCON_SAMPLE_RATE
                    val envAttack = if (i < attackSamples) i.toDouble() / attackSamples else 1.0
                    val progress = i.toDouble() / count.coerceAtLeast(1)
                    val envDecay = exp(-4.2 * progress)
                    // Fundamental + subtle 2nd harmonic for warm marimba-like timbre
                    val wave = sin(2.0 * PI * note.freqHz * t) * 0.85 +
                        sin(2.0 * PI * (note.freqHz * 2.0) * t) * 0.15
                    val sample = (wave * note.gain * envAttack * envDecay * Short.MAX_VALUE)
                        .toInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                        .toShort()
                    buf.putShort(sample)
                }
            }
            return buf.array()
        }
    }
}
