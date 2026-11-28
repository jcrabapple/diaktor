package com.hermes.android.audio.pcm

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import java.util.Base64
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.withLock
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class BargeInFlushMetrics(
    val generationAfterFlush: Long,
    val elapsedNanos: Long,
) {
    val elapsedMs: Double get() = elapsedNanos / 1_000_000.0
}

/**
 * Full-duplex microphone capture abstraction (16kHz 16-bit mono PCM).
 */
interface AudioCaptureSource {
    val isMuted: Boolean
    val isRunning: Boolean
    fun setMuted(muted: Boolean)
    /**
     * Switches between `VOICE_COMMUNICATION` (full-duplex WebRTC/Gemini Live with hardware AEC)
     * and `VOICE_RECOGNITION` (half-duplex streaming chained mode that preserves full stereo
     * `USAGE_MEDIA` speaker volume on Samsung / Android devices).
     */
    fun setUseCommunicationSource(useCommunication: Boolean) {}
    fun start(
        scope: CoroutineScope,
        onPcmFrame: (pcmBytes: ByteArray, rms: Float) -> Unit,
    )
    fun stop()
}

/**
 * Full-duplex audio playback abstraction (24kHz 16-bit mono PCM) with low-latency barge-in flush.
 */
interface AudioPlaybackSink {
    val currentGeneration: Long
    fun start()
    fun enqueueBase64Pcm(
        base64Pcm24k: String,
        expectedGeneration: Long = currentGeneration,
        onRms: ((Float) -> Unit)? = null,
    ): Boolean
    fun writePcm(
        pcm24kBytes: ByteArray,
        expectedGeneration: Long = currentGeneration,
        onRms: ((Float) -> Unit)? = null,
    ): Boolean
    fun flushBargeIn(): BargeInFlushMetrics
    fun stop()
}

/**
 * Hardware-accelerated `AudioRecord` capture at 16kHz (`VOICE_COMMUNICATION`), attaching
 * `AcousticEchoCanceler` and `NoiseSuppressor` whenever supported by the device HAL.
 */
class AndroidAudioRecordCapture(
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val frameDurationMs: Int = DEFAULT_FRAME_DURATION_MS,
) : AudioCaptureSource {
    private val muted = AtomicBoolean(false)
    private val running = AtomicBoolean(false)
    private val useCommunicationSource = AtomicBoolean(true)

    @Volatile
    private var captureJob: Job? = null

    @Volatile
    private var audioRecord: AudioRecord? = null

    @Volatile
    private var aec: AcousticEchoCanceler? = null

    @Volatile
    private var noiseSuppressor: NoiseSuppressor? = null

    override val isMuted: Boolean get() = muted.get()
    override val isRunning: Boolean get() = running.get()

    override fun setMuted(muted: Boolean) {
        this.muted.set(muted)
    }

    override fun setUseCommunicationSource(useCommunication: Boolean) {
        this.useCommunicationSource.set(useCommunication)
    }

    @SuppressLint("MissingPermission")
    override fun start(
        scope: CoroutineScope,
        onPcmFrame: (pcmBytes: ByteArray, rms: Float) -> Unit,
    ) {
        if (!running.compareAndSet(false, true)) return

        val frameBytes = (SAMPLE_RATE_HZ * BYTES_PER_SAMPLE * frameDurationMs) / 1_000
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(frameBytes * 2)

        val audioSource = if (useCommunicationSource.get()) {
            MediaRecorder.AudioSource.VOICE_COMMUNICATION
        } else {
            MediaRecorder.AudioSource.VOICE_RECOGNITION
        }
        val record = AudioRecord(
            audioSource,
            SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBuf, frameBytes * 4),
        )
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            running.set(false)
            throw IllegalStateException("AudioRecord failed to initialize at ${SAMPLE_RATE_HZ}Hz")
        }
        audioRecord = record

        val sessionId = record.audioSessionId
        val createdAec = if (useCommunicationSource.get() && AcousticEchoCanceler.isAvailable()) {
            runCatching {
                AcousticEchoCanceler.create(sessionId)?.apply { enabled = true }
            }.getOrNull()
        } else {
            null
        }
        aec = createdAec

        val createdNs = if (NoiseSuppressor.isAvailable()) {
            runCatching {
                NoiseSuppressor.create(sessionId)?.apply { enabled = true }
            }.getOrNull()
        } else {
            null
        }
        noiseSuppressor = createdNs

        record.startRecording()

        captureJob = scope.launch(dispatcher) {
            val readBuf = ByteArray(frameBytes)
            var lastAudioMs = android.os.SystemClock.elapsedRealtime()
            try {
                while (isActive && running.get()) {
                    val readCount = record.read(readBuf, 0, readBuf.size, AudioRecord.READ_NON_BLOCKING)
                    if (readCount == AudioRecord.ERROR_DEAD_OBJECT || readCount == AudioRecord.ERROR_INVALID_OPERATION) {
                        running.set(false)
                        break
                    }
                    if (readCount <= 0) {
                        val now = android.os.SystemClock.elapsedRealtime()
                        if (!muted.get() && now - lastAudioMs >= NO_AUDIO_TIMEOUT_MS) {
                            running.set(false)
                            break
                        }
                        kotlinx.coroutines.delay(10L)
                        continue
                    }
                    lastAudioMs = android.os.SystemClock.elapsedRealtime()
                    if (muted.get()) {
                        onPcmFrame(ByteArray(0), 0f)
                        continue
                    }
                    val copy = readBuf.copyOf(readCount)
                    val rms = PcmLevelMeter.computeNormalizedRms(copy, readCount)
                    onPcmFrame(copy, rms)
                }
            } finally {
                releaseHardwareInstance(record, createdAec, createdNs)
            }
        }
    }

    override fun stop() {
        running.set(false)
        releaseHardware()
        captureJob?.cancel()
        captureJob = null
    }

    @Synchronized
    private fun releaseHardwareInstance(
        targetRecord: AudioRecord,
        targetAec: AcousticEchoCanceler?,
        targetNs: NoiseSuppressor?,
    ) {
        if (aec === targetAec) aec = null
        if (noiseSuppressor === targetNs) noiseSuppressor = null
        if (audioRecord === targetRecord) audioRecord = null
        runCatching { targetAec?.release() }
        runCatching { targetNs?.release() }
        runCatching {
            if (targetRecord.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                targetRecord.stop()
            }
        }
        runCatching { targetRecord.release() }
    }

    @Synchronized
    private fun releaseHardware() {
        val currentRec = audioRecord
        val currentAec = aec
        val currentNs = noiseSuppressor
        audioRecord = null
        aec = null
        noiseSuppressor = null
        runCatching { currentAec?.release() }
        runCatching { currentNs?.release() }
        currentRec?.let { rec ->
            runCatching {
                if (rec.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    rec.stop()
                }
            }
            runCatching { rec.release() }
        }
    }

    companion object {
        const val SAMPLE_RATE_HZ = 16_000
        const val BYTES_PER_SAMPLE = 2
        const val DEFAULT_FRAME_DURATION_MS = 20 // 640 bytes/frame
        private const val NO_AUDIO_TIMEOUT_MS = 5_000L
    }
}

/**
 * Low-latency `AudioTrack` sink for Gemini Live 24kHz 16-bit mono PCM output.
 *
 * Implements `<20ms` barge-in cancellation via atomic generation bump + `pause()`/`flush()`/`play()`.
 */
class AndroidAudioTrackPlayback(
    private val nanoClock: () -> Long = System::nanoTime,
) : AudioPlaybackSink {
    private val generation = AtomicLong(0L)
    private val trackRwLock = ReentrantReadWriteLock()

    @Volatile
    private var audioTrack: AudioTrack? = null

    override val currentGeneration: Long get() = generation.get()

    override fun start() {
        trackRwLock.writeLock().withLock {
            if (audioTrack != null) return
            val minBuf = AudioTrack.getMinBufferSize(
                SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            ).coerceAtLeast(DEFAULT_FRAME_BYTES * 2)

            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(SAMPLE_RATE_HZ)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .build()

            track.play()
            audioTrack = track
        }
    }

    override fun enqueueBase64Pcm(
        base64Pcm24k: String,
        expectedGeneration: Long,
        onRms: ((Float) -> Unit)?,
    ): Boolean {
        if (expectedGeneration != generation.get()) return false
        val decoded = runCatching { Base64.getDecoder().decode(base64Pcm24k) }.getOrNull() ?: return false
        return writePcm(decoded, expectedGeneration = expectedGeneration, onRms = onRms)
    }

    override fun writePcm(
        pcm24kBytes: ByteArray,
        expectedGeneration: Long,
        onRms: ((Float) -> Unit)?,
    ): Boolean {
        if (pcm24kBytes.isEmpty() || expectedGeneration != generation.get()) return false
        // Write in small 20ms slices under readLock so flushBargeIn() stays lock-free (<5ms)
        // while stop() acquires writeLock AFTER pause()+flush(), preventing native write-vs-release crashes.
        var offset = 0
        var totalWritten = 0
        while (offset < pcm24kBytes.size && expectedGeneration == generation.get()) {
            val len = (pcm24kBytes.size - offset).coerceAtMost(DEFAULT_FRAME_BYTES)
            val written = trackRwLock.readLock().withLock {
                if (expectedGeneration != generation.get()) return@withLock -1
                val track = audioTrack ?: return@withLock -1
                runCatching {
                    track.write(pcm24kBytes, offset, len, AudioTrack.WRITE_BLOCKING)
                }.getOrDefault(-1)
            }
            if (written <= 0 || expectedGeneration != generation.get()) break
            totalWritten += written
            offset += written
        }
        if (totalWritten > 0 && expectedGeneration == generation.get()) {
            onRms?.invoke(PcmLevelMeter.computeNormalizedRms(pcm24kBytes, totalWritten))
            return true
        }
        return false
    }

    override fun flushBargeIn(): BargeInFlushMetrics {
        val startNs = nanoClock()
        val nextGen = generation.incrementAndGet()
        // Pause + flush immediately without waiting for writeLock — unblocks any in-flight slice.
        audioTrack?.let { track ->
            runCatching {
                track.pause()
                track.flush()
                track.play()
            }
        }
        val elapsedNs = (nanoClock() - startNs).coerceAtLeast(0L)
        return BargeInFlushMetrics(generationAfterFlush = nextGen, elapsedNanos = elapsedNs)
    }

    override fun stop() {
        generation.incrementAndGet()
        // Immediately interrupt any in-flight write() before acquiring writeLock for safe release().
        audioTrack?.let { track ->
            runCatching {
                track.pause()
                track.flush()
            }
        }
        trackRwLock.writeLock().withLock {
            audioTrack?.let { track ->
                runCatching {
                    track.pause()
                    track.flush()
                    track.stop()
                }
                runCatching { track.release() }
            }
            audioTrack = null
        }
    }

    companion object {
        const val SAMPLE_RATE_HZ = 24_000
        const val DEFAULT_FRAME_BYTES = 960 // 20ms at 24kHz PCM16
    }
}
