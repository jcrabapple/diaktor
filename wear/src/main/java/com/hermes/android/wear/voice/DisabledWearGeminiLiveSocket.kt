package com.hermes.android.wear.voice

import android.content.Context
import android.net.wifi.WifiManager
import android.os.PowerManager
import com.hermes.android.audio.pcm.AudioPlaybackSink
import com.hermes.android.audio.pcm.BargeInFlushMetrics
import com.hermes.android.audio.service.VoicePowerLockHandle
import com.hermes.android.audio.socket.GeminiLiveSocket
import com.hermes.android.audio.socket.GeminiLiveTokenProvider
import com.hermes.android.audio.socket.GeminiLiveWebSocketTransport
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope

/**
 * Fail-closed [GeminiLiveSocket] for Wear OS (`WAVE8_WEAR_SPEC.md` §3.1.1 `D8`, `REDCHECK-W2`).
 *
 * `:wear` runs strictly in chained half-duplex voice mode (`preferChainedDirectly = true`).
 * If any code path ever attempts to mint a Gemini Live token or open a Gemini Live WebSocket,
 * both callbacks throw [UnsupportedOperationException] immediately.
 */
object DisabledWearGeminiLive {
    const val ERROR_MESSAGE = "Gemini Live is disabled on Wear OS"

    fun createSocket(
        scope: CoroutineScope,
        attemptedCallCounter: AtomicInteger? = null,
    ): GeminiLiveSocket = GeminiLiveSocket(
        scope = scope,
        tokenProvider = GeminiLiveTokenProvider { _, _ ->
            attemptedCallCounter?.incrementAndGet()
            throw UnsupportedOperationException(ERROR_MESSAGE)
        },
        transport = GeminiLiveWebSocketTransport { _, tokenChars, _ ->
            tokenChars.fill('\u0000')
            attemptedCallCounter?.incrementAndGet()
            throw UnsupportedOperationException(ERROR_MESSAGE)
        },
    )
}

/**
 * Unused in chained half-duplex mode (TTS plays via [com.hermes.android.audio.chained.AndroidStreamingMediaPcmPlayer]
 * or [com.hermes.android.audio.chained.AndroidMediaPlayerVoicePlayer]).
 */
object NoOpAudioPlaybackSink : AudioPlaybackSink {
    override val currentGeneration: Long = 0L
    override fun start() = Unit
    override fun enqueueBase64Pcm(
        base64Pcm24k: String,
        expectedGeneration: Long,
        onRms: ((Float) -> Unit)?,
    ): Boolean = false

    override fun writePcm(
        pcm24kBytes: ByteArray,
        expectedGeneration: Long,
        onRms: ((Float) -> Unit)?,
    ): Boolean = false

    override fun flushBargeIn(): BargeInFlushMetrics = BargeInFlushMetrics(0L, 0L)
    override fun stop() = Unit
}

/**
 * Watch-scoped power & low-latency Wi-Fi lock handle capped at 15 minutes (`WAVE8_WEAR_SPEC.md` §3.2.2 `D9`).
 */
class WearVoicePowerLockHandle(
    context: Context,
    val maxWakeLockMs: Long = DEFAULT_WATCH_MAX_WAKE_LOCK_MS,
) : VoicePowerLockHandle {
    private val appContext = context.applicationContext

    @Volatile
    private var wakeLock: PowerManager.WakeLock? = null

    @Volatile
    private var wifiLock: WifiManager.WifiLock? = null

    override val isWakeLockHeld: Boolean get() = wakeLock?.isHeld == true
    override val isWifiLockHeld: Boolean get() = wifiLock?.isHeld == true

    override fun acquire() {
        if (wakeLock == null) {
            val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)?.apply {
                setReferenceCounted(false)
            }
        }
        wakeLock?.let { lock ->
            if (!lock.isHeld) {
                runCatching { lock.acquire(maxWakeLockMs) }
            }
        }

        if (wifiLock == null) {
            wifiLock = runCatching {
                val wm = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                wm?.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, WIFI_LOCK_TAG)?.apply {
                    setReferenceCounted(false)
                }
            }.getOrNull()
        }
        wifiLock?.let { lock ->
            if (!lock.isHeld) {
                runCatching { lock.acquire() }
            }
        }
    }

    override fun release() {
        wakeLock?.let { lock ->
            if (lock.isHeld) {
                runCatching { lock.release() }
            }
        }
        wakeLock = null

        wifiLock?.let { lock ->
            if (lock.isHeld) {
                runCatching { lock.release() }
            }
        }
        wifiLock = null
    }

    companion object {
        const val DEFAULT_WATCH_MAX_WAKE_LOCK_MS = 15L * 60L * 1_000L
        private const val WAKE_LOCK_TAG = "hermes:wear_voice_live"
        private const val WIFI_LOCK_TAG = "hermes:wear_wifi_low_latency"
    }
}
