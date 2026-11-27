package com.hermes.android.audio.routing

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import androidx.annotation.RequiresApi
import java.util.concurrent.Executor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AudioRouteType {
    BLE_HEADSET,
    BLUETOOTH_SCO,
    WIRED_HEADSET,
    SPEAKER,
    EARPIECE,
}

data class AudioRouteOption(
    val id: String,
    val label: String,
    val type: AudioRouteType,
    val isSelected: Boolean = false,
)

/**
 * Manages full-duplex communication audio routing (BLE Headset, Bluetooth SCO, Wired Headset,
 * Speaker, Earpiece) cleanly across API 31+ (`setCommunicationDevice`) and API 28–30 (legacy SCO).
 */
interface AudioRouteController {
    val availableRoutes: StateFlow<List<AudioRouteOption>>
    val activeRoute: StateFlow<AudioRouteOption>
    fun activateCommunicationMode()
    fun refreshRoutes()
    fun selectRoute(routeId: String): Boolean
    fun release()
    fun requestVoiceAudioFocus(forCommunication: Boolean = false) {}
    fun abandonVoiceAudioFocus() {}
}

class AndroidAudioRouteController(
    context: Context,
) : AudioRouteController {
    private val audioManager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val defaultSpeaker = AudioRouteOption(
        id = ROUTE_ID_SPEAKER,
        label = "Speaker",
        type = AudioRouteType.SPEAKER,
        isSelected = true,
    )

    private val _availableRoutes = MutableStateFlow(listOf(defaultSpeaker))
    override val availableRoutes: StateFlow<List<AudioRouteOption>> = _availableRoutes.asStateFlow()

    private val _activeRoute = MutableStateFlow(defaultSpeaker)
    override val activeRoute: StateFlow<AudioRouteOption> = _activeRoute.asStateFlow()

    private val routeLock = Any()
    private var previousAudioMode: Int? = null
    private var api31Router: Api31CommunicationRouter? = null
    private var legacyRouter: LegacyScoAudioRouter? = null
    private var activeFocusRequest: AudioFocusRequest? = null

    override fun requestVoiceAudioFocus(forCommunication: Boolean) = synchronized(routeLock) {
        abandonVoiceAudioFocusLocked()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val attrs = AudioAttributes.Builder()
                .setUsage(
                    if (forCommunication) AudioAttributes.USAGE_VOICE_COMMUNICATION
                    else AudioAttributes.USAGE_MEDIA
                )
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attrs)
                .setAcceptsDelayedFocusGain(false)
                .setWillPauseWhenDucked(false)
                .build()
            activeFocusRequest = req
            runCatching { audioManager.requestAudioFocus(req) }
        }
        Unit
    }

    override fun abandonVoiceAudioFocus() = synchronized(routeLock) {
        abandonVoiceAudioFocusLocked()
    }

    private fun abandonVoiceAudioFocusLocked() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            activeFocusRequest?.let { req ->
                runCatching { audioManager.abandonAudioFocusRequest(req) }
            }
            activeFocusRequest = null
        }
    }

    override fun activateCommunicationMode() = synchronized(routeLock) {
        requestVoiceAudioFocus(forCommunication = true)
        if (previousAudioMode == null) {
            previousAudioMode = audioManager.mode
        }
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val router = api31Router ?: Api31CommunicationRouter(audioManager) { refreshRoutes() }.also {
                api31Router = it
            }
            // Always ensure listener is registered even if refreshRoutes() instantiated router earlier!
            router.registerListener()
            refreshRoutesLocked()
            val preferred = pickPreferredRoute(_availableRoutes.value)
            if (preferred != null) {
                router.selectDevice(preferred.id)
                refreshRoutesLocked()
            }
        } else {
            val router = legacyRouter ?: LegacyScoAudioRouter(audioManager).also { legacyRouter = it }
            router.activatePreferredRoute()
            refreshRoutesLocked()
        }
    }

    override fun refreshRoutes() = synchronized(routeLock) {
        refreshRoutesLocked()
    }

    private fun refreshRoutesLocked() {
        val routes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val router = api31Router ?: Api31CommunicationRouter(audioManager) { refreshRoutes() }.also {
                api31Router = it
            }
            router.listRoutes()
        } else {
            val router = legacyRouter ?: LegacyScoAudioRouter(audioManager).also { legacyRouter = it }
            router.listRoutes()
        }

        val resolved = routes.ifEmpty { listOf(defaultSpeaker) }
        _availableRoutes.value = resolved
        _activeRoute.value = resolved.firstOrNull { it.isSelected } ?: resolved.first()
    }

    override fun selectRoute(routeId: String): Boolean = synchronized(routeLock) {
        val ok = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val router = api31Router ?: Api31CommunicationRouter(audioManager) { refreshRoutes() }.also {
                api31Router = it
            }
            router.selectDevice(routeId)
        } else {
            val router = legacyRouter ?: LegacyScoAudioRouter(audioManager).also { legacyRouter = it }
            router.selectRoute(routeId)
        }
        refreshRoutesLocked()
        ok
    }

    override fun release() = synchronized(routeLock) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            api31Router?.release()
            api31Router = null
            runCatching { audioManager.clearCommunicationDevice() }
        } else {
            legacyRouter?.release()
            legacyRouter = null
        }
        val targetMode = previousAudioMode?.takeIf { it != AudioManager.MODE_IN_COMMUNICATION }
            ?: AudioManager.MODE_NORMAL
        runCatching { audioManager.mode = targetMode }
        previousAudioMode = null
        abandonVoiceAudioFocusLocked()
    }

    internal fun pickPreferredRoute(routes: List<AudioRouteOption>): AudioRouteOption? {
        val priority = listOf(
            AudioRouteType.BLE_HEADSET,
            AudioRouteType.BLUETOOTH_SCO,
            AudioRouteType.WIRED_HEADSET,
            AudioRouteType.SPEAKER,
            AudioRouteType.EARPIECE,
        )
        for (type in priority) {
            val match = routes.firstOrNull { it.type == type }
            if (match != null) return match
        }
        return routes.firstOrNull()
    }

    companion object {
        const val ROUTE_ID_SPEAKER = "speaker"
        const val ROUTE_ID_EARPIECE = "earpiece"
        const val ROUTE_ID_LEGACY_SCO = "bt_sco"
    }
}

@RequiresApi(Build.VERSION_CODES.S)
private class Api31CommunicationRouter(
    private val audioManager: AudioManager,
    private val onChanged: () -> Unit,
) {
    private val directExecutor = Executor { command -> command.run() }
    private val listener = AudioManager.OnCommunicationDeviceChangedListener { onChanged() }
    private var listenerRegistered = false

    fun registerListener() {
        if (!listenerRegistered) {
            runCatching {
                audioManager.addOnCommunicationDeviceChangedListener(directExecutor, listener)
                listenerRegistered = true
            }
        }
    }

    fun listRoutes(): List<AudioRouteOption> {
        val currentId = runCatching { audioManager.communicationDevice?.id }.getOrNull()
        val devices = runCatching { audioManager.availableCommunicationDevices }.getOrDefault(emptyList())
        return devices.mapNotNull { device ->
            val routeType = mapDeviceType(device.type) ?: return@mapNotNull null
            val defaultLabel = when (routeType) {
                AudioRouteType.BLE_HEADSET -> "Bluetooth LE"
                AudioRouteType.BLUETOOTH_SCO -> "Bluetooth"
                AudioRouteType.WIRED_HEADSET -> "Headset"
                AudioRouteType.SPEAKER -> "Speaker"
                AudioRouteType.EARPIECE -> "Earpiece"
            }
            val label = device.productName?.toString()?.takeIf { it.isNotBlank() } ?: defaultLabel
            AudioRouteOption(
                id = device.id.toString(),
                label = label,
                type = routeType,
                isSelected = device.id == currentId,
            )
        }
    }

    fun selectDevice(routeId: String): Boolean {
        val numericId = routeId.toIntOrNull()
        val devices = runCatching { audioManager.availableCommunicationDevices }.getOrDefault(emptyList())
        val target = if (numericId != null) {
            devices.firstOrNull { it.id == numericId }
        } else {
            when (routeId) {
                AndroidAudioRouteController.ROUTE_ID_SPEAKER ->
                    devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                AndroidAudioRouteController.ROUTE_ID_EARPIECE ->
                    devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
                else -> null
            }
        } ?: return false
        return runCatching { audioManager.setCommunicationDevice(target) }.getOrDefault(false)
    }

    fun release() {
        if (listenerRegistered) {
            runCatching { audioManager.removeOnCommunicationDeviceChangedListener(listener) }
            listenerRegistered = false
        }
        runCatching { audioManager.clearCommunicationDevice() }
    }

    private fun mapDeviceType(type: Int): AudioRouteType? = when (type) {
        AudioDeviceInfo.TYPE_BLE_HEADSET -> AudioRouteType.BLE_HEADSET
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> AudioRouteType.BLUETOOTH_SCO
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_USB_HEADSET -> AudioRouteType.WIRED_HEADSET
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> AudioRouteType.SPEAKER
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> AudioRouteType.EARPIECE
        else -> null
    }
}

/**
 * Isolated API 28–30 Bluetooth SCO / speakerphone fallback (`@Suppress("DEPRECATION")` scoped
 * strictly to pre-Android 12 devices).
 */
@Suppress("DEPRECATION")
private class LegacyScoAudioRouter(
    private val audioManager: AudioManager,
) {
    private var scoStarted = false

    fun activatePreferredRoute() {
        if (audioManager.isBluetoothScoAvailableOffCall) {
            runCatching {
                audioManager.startBluetoothSco()
                audioManager.isBluetoothScoOn = true
                audioManager.isSpeakerphoneOn = false
                scoStarted = true
            }
        } else {
            audioManager.isSpeakerphoneOn = true
        }
    }

    fun listRoutes(): List<AudioRouteOption> {
        val routes = mutableListOf<AudioRouteOption>()
        val scoActive = audioManager.isBluetoothScoOn
        val speakerActive = !scoActive && audioManager.isSpeakerphoneOn

        if (audioManager.isBluetoothScoAvailableOffCall) {
            routes.add(
                AudioRouteOption(
                    id = AndroidAudioRouteController.ROUTE_ID_LEGACY_SCO,
                    label = "Bluetooth",
                    type = AudioRouteType.BLUETOOTH_SCO,
                    isSelected = scoActive,
                )
            )
        }
        routes.add(
            AudioRouteOption(
                id = AndroidAudioRouteController.ROUTE_ID_SPEAKER,
                label = "Speaker",
                type = AudioRouteType.SPEAKER,
                isSelected = speakerActive,
            )
        )
        routes.add(
            AudioRouteOption(
                id = AndroidAudioRouteController.ROUTE_ID_EARPIECE,
                label = "Earpiece",
                type = AudioRouteType.EARPIECE,
                isSelected = !scoActive && !speakerActive,
            )
        )
        return routes
    }

    fun selectRoute(routeId: String): Boolean = when (routeId) {
        AndroidAudioRouteController.ROUTE_ID_LEGACY_SCO -> {
            if (!audioManager.isBluetoothScoAvailableOffCall) {
                false
            } else {
                audioManager.isSpeakerphoneOn = false
                audioManager.startBluetoothSco()
                audioManager.isBluetoothScoOn = true
                scoStarted = true
                true
            }
        }
        AndroidAudioRouteController.ROUTE_ID_SPEAKER -> {
            stopScoIfNeeded()
            audioManager.isSpeakerphoneOn = true
            true
        }
        AndroidAudioRouteController.ROUTE_ID_EARPIECE -> {
            stopScoIfNeeded()
            audioManager.isSpeakerphoneOn = false
            true
        }
        else -> false
    }

    fun release() {
        stopScoIfNeeded()
        runCatching { audioManager.isSpeakerphoneOn = false }
    }

    private fun stopScoIfNeeded() {
        if (scoStarted || audioManager.isBluetoothScoOn) {
            runCatching {
                audioManager.isBluetoothScoOn = false
                audioManager.stopBluetoothSco()
            }
            scoStarted = false
        }
    }
}
