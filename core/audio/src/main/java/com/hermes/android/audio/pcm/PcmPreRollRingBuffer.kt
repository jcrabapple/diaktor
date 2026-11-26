package com.hermes.android.audio.pcm

import kotlin.math.min
import kotlin.math.sqrt

/**
 * Thread-safe circular byte buffer storing up to [capacityBytes] of 16kHz 16-bit mono PCM audio
 * (default: 1.5 seconds = 48,000 bytes). Captures opening speech while the Gemini Live handshake
 * settles and drains in strict chronological order once `setupComplete` arrives.
 */
class PcmPreRollRingBuffer(
    val capacityBytes: Int = DEFAULT_PRE_ROLL_CAPACITY_BYTES,
) {
    init {
        require(capacityBytes > 0 && capacityBytes % 2 == 0) {
            "capacityBytes must be a positive even number for 16-bit PCM"
        }
    }

    private val buffer = ByteArray(capacityBytes)
    private var writeIndex = 0
    private var count = 0

    @Synchronized
    fun write(src: ByteArray, offset: Int = 0, length: Int = src.size - offset) {
        if (length <= 0) return
        require(offset >= 0 && offset + length <= src.size) {
            "Invalid slice offset=$offset length=$length size=${src.size}"
        }

        val effectiveOffset: Int
        val effectiveLen: Int
        if (length >= capacityBytes) {
            // Only the newest `capacityBytes` survive if a single chunk exceeds ring capacity.
            effectiveOffset = offset + (length - capacityBytes)
            effectiveLen = capacityBytes
            writeIndex = 0
            count = 0
        } else {
            effectiveOffset = offset
            effectiveLen = length
        }

        val firstPart = min(effectiveLen, capacityBytes - writeIndex)
        System.arraycopy(src, effectiveOffset, buffer, writeIndex, firstPart)
        val remaining = effectiveLen - firstPart
        if (remaining > 0) {
            System.arraycopy(src, effectiveOffset + firstPart, buffer, 0, remaining)
        }
        writeIndex = (writeIndex + effectiveLen) % capacityBytes
        count = min(capacityBytes, count + effectiveLen)
    }

    @Synchronized
    fun drainOrdered(): ByteArray {
        if (count == 0) return ByteArray(0)
        val out = ByteArray(count)
        val readStart = (writeIndex - count + capacityBytes) % capacityBytes
        val firstPart = min(count, capacityBytes - readStart)
        System.arraycopy(buffer, readStart, out, 0, firstPart)
        val remaining = count - firstPart
        if (remaining > 0) {
            System.arraycopy(buffer, 0, out, firstPart, remaining)
        }
        writeIndex = 0
        count = 0
        return out
    }

    @Synchronized
    fun clear() {
        buffer.fill(0)
        writeIndex = 0
        count = 0
    }

    @Synchronized
    fun sizeBytes(): Int = count

    companion object {
        const val SAMPLE_RATE_16K = 16_000
        const val BYTES_PER_SAMPLE_PCM16 = 2
        const val DEFAULT_PRE_ROLL_MS = 1_500
        const val DEFAULT_PRE_ROLL_CAPACITY_BYTES =
            (SAMPLE_RATE_16K * BYTES_PER_SAMPLE_PCM16 * DEFAULT_PRE_ROLL_MS) / 1_000 // 48,000 bytes
    }
}

object PcmLevelMeter {
    /**
     * Computes normalized RMS amplitude in `0f..1f` for little-endian signed 16-bit PCM bytes.
     */
    fun computeNormalizedRms(pcm16Le: ByteArray, length: Int = pcm16Le.size): Float {
        val sampleCount = (length.coerceAtMost(pcm16Le.size)) / 2
        if (sampleCount <= 0) return 0f
        var sumSquares = 0.0
        var i = 0
        while (i + 1 < sampleCount * 2) {
            val low = pcm16Le[i].toInt() and 0xFF
            val high = pcm16Le[i + 1].toInt()
            val sample = (high shl 8) or low
            val normalized = sample / 32768.0
            sumSquares += normalized * normalized
            i += 2
        }
        val rms = sqrt(sumSquares / sampleCount)
        return rms.toFloat().coerceIn(0f, 1f)
    }
}
