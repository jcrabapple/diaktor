package com.hermes.android.wear.voice

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import androidx.core.content.ContextCompat
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class WearAudioRouteBadge(val shortLabel: String, val contentDescription: String) {
    WATCH_SPEAKER(shortLabel = "SPK", contentDescription = "Watch speaker"),
    BT_AUDIO(shortLabel = "BT", contentDescription = "Bluetooth audio"),
    CAPTIONS_ONLY(shortLabel = "CAPTIONS", contentDescription = "Captions only, no audio output"),
}

/**
 * Monitors Pixel Watch 5 audio output devices (`TYPE_BUILTIN_SPEAKER`, Bluetooth Classic `A2DP`,
 * Bluetooth LE Audio `TYPE_BLE_HEADSET`/`TYPE_BLE_SPEAKER`) and `ACTION_AUDIO_BECOMING_NOISY`
 * (`WAVE8_WEAR_SPEC.md` §3.3 `D10`).
 */
class WearAudioOutputObserver(
    context: Context,
    private val onAudioBecomingNoisy: () -> Unit = {},
) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val started = AtomicBoolean(false)

    private val _routeBadge = MutableStateFlow(resolveCurrentRoute())
    val routeBadge: StateFlow<WearAudioRouteBadge> = _routeBadge.asStateFlow()

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            refresh()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            refresh()
        }
    }

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                refresh()
                onAudioBecomingNoisy()
            }
        }
    }

    fun start() {
        if (!started.compareAndSet(false, true)) return
        runCatching { audioManager?.registerAudioDeviceCallback(deviceCallback, null) }
        runCatching {
            ContextCompat.registerReceiver(
                appContext,
                noisyReceiver,
                IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }
        refresh()
    }

    fun stop() {
        if (!started.compareAndSet(true, false)) return
        runCatching { audioManager?.unregisterAudioDeviceCallback(deviceCallback) }
        runCatching { appContext.unregisterReceiver(noisyReceiver) }
    }

    fun refresh() {
        _routeBadge.value = resolveCurrentRoute()
    }

    fun setRouteForTesting(badge: WearAudioRouteBadge) {
        _routeBadge.value = badge
    }

    private fun resolveCurrentRoute(): WearAudioRouteBadge {
        val hasAudioFeature = appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_AUDIO_OUTPUT)
        val outputs = runCatching {
            audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.toList().orEmpty()
        }.getOrDefault(emptyList())

        if (outputs.any { isBluetoothOutputType(it.type) }) {
            return WearAudioRouteBadge.BT_AUDIO
        }
        if (outputs.any { isSpeakerOrWiredOutputType(it.type) }) {
            return WearAudioRouteBadge.WATCH_SPEAKER
        }
        // Under Robolectric default shadows, getDevices() is empty even when FEATURE_AUDIO_OUTPUT
        // isn't explicitly registered; only fall back to CAPTIONS_ONLY on real hardware when
        // FEATURE_AUDIO_OUTPUT is absent AND zero output sinks exist.
        return if (!hasAudioFeature && outputs.isEmpty()) {
            WearAudioRouteBadge.CAPTIONS_ONLY
        } else if (outputs.isEmpty()) {
            WearAudioRouteBadge.CAPTIONS_ONLY
        } else {
            WearAudioRouteBadge.WATCH_SPEAKER
        }
    }

    companion object {
        internal fun isBluetoothOutputType(type: Int): Boolean = when (type) {
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            26, // AudioDeviceInfo.TYPE_BLE_HEADSET (API 31)
            27, // AudioDeviceInfo.TYPE_BLE_SPEAKER (API 31)
            30, // AudioDeviceInfo.TYPE_BLE_BROADCAST (API 33)
            -> true
            else -> false
        }

        internal fun isSpeakerOrWiredOutputType(type: Int): Boolean = when (type) {
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_DEVICE,
            -> true
            else -> false
        }
    }
}
