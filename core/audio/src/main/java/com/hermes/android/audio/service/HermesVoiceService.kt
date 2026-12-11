package com.hermes.android.audio.service

import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import com.hermes.android.audio.VoicePhase
import com.hermes.android.audio.VoiceSessionController
import com.hermes.android.audio.VoiceSessionState
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

interface VoicePowerLockHandle {
    val isWakeLockHeld: Boolean
    val isWifiLockHeld: Boolean
    fun acquire()
    fun release()
}

class AndroidVoicePowerLockHandle(
    context: Context,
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
                runCatching { lock.acquire(MAX_WAKE_LOCK_MS) }
            }
        }

        if (wifiLock == null) {
            wifiLock = runCatching {
                val wm = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                val lockMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    @Suppress("DEPRECATION")
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wm?.createWifiLock(lockMode, WIFI_LOCK_TAG)?.apply {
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
        private const val WAKE_LOCK_TAG = "hermes:voice_live"
        private const val WIFI_LOCK_TAG = "hermes:voice_wifi_low_latency"
        private const val MAX_WAKE_LOCK_MS = 4 * 60 * 60 * 1_000L
    }
}

/**
 * Runtime registry allowing `:app` (or Robolectric tests) to attach the active [VoiceSessionController]
 * and optional [VoiceTelecomBridge] / [VoicePowerLockHandle] / launch [PendingIntent] before starting [HermesVoiceService].
 */
object VoiceServiceRuntimeRegistry {
    val DEFAULT_TELECOM_BRIDGE_FACTORY: (Context) -> VoiceTelecomBridge = { ctx -> CoreTelecomBridge(ctx) }

    @Volatile
    var controller: VoiceSessionController? = null

    @Volatile
    var telecomBridgeFactory: ((Context) -> VoiceTelecomBridge)? = DEFAULT_TELECOM_BRIDGE_FACTORY

    @Volatile
    var powerLockFactory: ((Context) -> VoicePowerLockHandle)? = null

    @Volatile
    var contentIntentFactory: ((Context) -> PendingIntent?)? = null

    @Volatile
    var notificationExtender: ((Context, Int, androidx.core.app.NotificationCompat.Builder, String) -> Unit)? = null

    fun reset() {
        controller = null
        telecomBridgeFactory = DEFAULT_TELECOM_BRIDGE_FACTORY
        powerLockFactory = null
        contentIntentFactory = null
        notificationExtender = null
    }
}

/**
 * Foreground service (`foregroundServiceType="microphone|mediaPlayback"`) hosting active Gemini Live
 * audio sessions with:
 * - `Notification.CallStyle.forOngoingCall` (via `NotificationCompat.CallStyle`)
 * - Jetpack `core-telecom` `CallsManager` call registration
 * - `PARTIAL_WAKE_LOCK` + `WIFI_MODE_FULL_LOW_LATENCY` held strictly while voice is active
 * - Atomic Privacy Curtain hook (`ACTION_ENTER_PRIVACY_CURTAIN` / `ACTION_EXIT_PRIVACY_CURTAIN`)
 */
class HermesVoiceService : Service() {
    inner class LocalBinder : Binder() {
        fun getService(): HermesVoiceService = this@HermesVoiceService
    }

    private val binder = LocalBinder()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val foregroundActive = AtomicBoolean(false)
    private val _isForegroundRunning = MutableStateFlow(false)
    val isForegroundRunning: StateFlow<Boolean> = _isForegroundRunning.asStateFlow()

    @Volatile
    private var powerLockHandle: VoicePowerLockHandle? = null

    @Volatile
    private var telecomHandle: VoiceTelecomHandle? = null

    @Volatile
    private var stateCollectorJob: Job? = null

    @Volatile
    private var activeDisplayName: String = DEFAULT_DISPLAY_NAME

    @Volatile
    private var activeSessionTag: String = "live"

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_VOICE, null -> {
                activeDisplayName = intent?.getStringExtra(EXTRA_DISPLAY_NAME)?.takeIf { it.isNotBlank() }
                    ?: DEFAULT_DISPLAY_NAME
                activeSessionTag = intent?.getStringExtra(EXTRA_SESSION_ID)?.takeIf { it.isNotBlank() }
                    ?: "live"
                val voiceName = intent?.getStringExtra(EXTRA_VOICE_NAME)
                startVoiceForeground(voiceName)
            }
            ACTION_TOGGLE_MUTE -> {
                toggleMute()
            }
            ACTION_ENTER_PRIVACY_CURTAIN -> {
                enterPrivacyCurtain()
            }
            ACTION_EXIT_PRIVACY_CURTAIN -> {
                exitPrivacyCurtain()
            }
            ACTION_STOP_VOICE -> {
                stopVoiceForeground()
            }
        }
        return START_NOT_STICKY
    }

    fun startVoiceForeground(voiceName: String? = null) {
        val controller = VoiceServiceRuntimeRegistry.controller
        val initialState = controller?.state?.value ?: VoiceSessionState(phase = VoicePhase.CONNECTING)
        val notification = VoiceNotificationFactory.buildOngoingCallNotification(
            context = this,
            displayName = activeDisplayName,
            statusText = phaseLabel(initialState.phase),
            isMuted = initialState.isMuted,
            privacyCurtainActive = initialState.privacyCurtainActive,
            contentIntent = VoiceServiceRuntimeRegistry.contentIntentFactory?.invoke(this),
        )

        val fgTypes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        } else {
            0
        }

        ServiceCompat.startForeground(
            this,
            VoiceNotificationFactory.NOTIFICATION_ID,
            notification,
            fgTypes,
        )
        foregroundActive.set(true)
        _isForegroundRunning.value = true

        acquireActiveLocks()

        if (telecomHandle == null) {
            val bridge = VoiceServiceRuntimeRegistry.telecomBridgeFactory?.invoke(this)
            if (bridge != null) {
                telecomHandle = bridge.startCall(
                    scope = serviceScope,
                    displayName = activeDisplayName,
                    sessionTag = activeSessionTag,
                    onRemoteDisconnect = { stopVoiceForeground() },
                )
            }
        }

        if (controller != null) {
            observeControllerState(controller)
            if (!controller.state.value.isActive) {
                serviceScope.launch {
                    runCatching { controller.startSession(voice = voiceName) }
                        .onFailure { stopVoiceForeground(preserveError = true) }
                }
            }
        }
    }

    fun toggleMute(): Boolean {
        val controller = VoiceServiceRuntimeRegistry.controller ?: return false
        val muted = controller.toggleMute()
        updateNotification(controller.state.value)
        return muted
    }

    fun enterPrivacyCurtain(): Boolean {
        val controller = VoiceServiceRuntimeRegistry.controller ?: return false
        val sentEnd = controller.enterPrivacyCurtain()
        updateNotification(controller.state.value)
        return sentEnd
    }

    fun exitPrivacyCurtain() {
        val controller = VoiceServiceRuntimeRegistry.controller ?: return
        controller.exitPrivacyCurtain()
        updateNotification(controller.state.value)
    }

    fun stopVoiceForeground(preserveError: Boolean = false) {
        stateCollectorJob?.cancel()
        stateCollectorJob = null

        val handle = telecomHandle
        telecomHandle = null

        val controller = VoiceServiceRuntimeRegistry.controller
        // Release microphone, AudioTrack, MediaPlayer, and AudioManager communication mode
        // SYNCHRONOUSLY before stopSelf()/onDestroy() can cancel serviceScope!
        controller?.releaseAudioHardwareImmediate(preserveError = preserveError)

        // Complete async Telecom/socket teardown on a detached scope that outlives serviceScope.
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            if (!preserveError) {
                runCatching { controller?.stopSession("service_stopped") }
            }
            runCatching { handle?.disconnect() }
        }

        releaseActiveLocks()
        if (foregroundActive.compareAndSet(true, false)) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        _isForegroundRunning.value = false
        stopSelf()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        stopVoiceForeground(preserveError = false)
        super.onTaskRemoved(rootIntent)
    }

    internal fun isWakeLockHeld(): Boolean = powerLockHandle?.isWakeLockHeld == true

    internal fun isWifiLockHeld(): Boolean = powerLockHandle?.isWifiLockHeld == true

    internal fun hasTelecomHandle(): Boolean = telecomHandle != null

    override fun onDestroy() {
        stateCollectorJob?.cancel()
        stateCollectorJob = null
        VoiceServiceRuntimeRegistry.controller?.releaseAudioHardwareImmediate(preserveError = true)
        val handle = telecomHandle
        telecomHandle = null
        if (handle != null) {
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                runCatching { handle.disconnect() }
            }
        }
        releaseActiveLocks()
        foregroundActive.set(false)
        _isForegroundRunning.value = false
        serviceScope.cancel()
        super.onDestroy()
    }

    private data class NotificationKeyState(
        val phase: VoicePhase,
        val isMuted: Boolean,
        val privacyCurtainActive: Boolean,
        val chainedMode: Boolean,
    )

    private fun observeControllerState(controller: VoiceSessionController) {
        stateCollectorJob?.cancel()
        stateCollectorJob = serviceScope.launch {
            controller.state
                .map { NotificationKeyState(it.phase, it.isMuted, it.privacyCurtainActive, it.chainedMode) }
                .distinctUntilChanged()
                .collect { keyState ->
                    if (keyState.chainedMode) {
                        // Release VoIP Telecom call session in half-duplex chained mode so Android
                        // routes TTS audio over the full-volume stereo MEDIA channel instead of
                        // the quiet telephony earpiece/speakerphone channel.
                        val handle = telecomHandle
                        if (handle != null) {
                            telecomHandle = null
                            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                                runCatching { handle.disconnect() }
                            }
                        }
                    }
                    if (foregroundActive.get()) {
                        updateNotification(
                            phase = keyState.phase,
                            isMuted = keyState.isMuted,
                            privacyCurtainActive = keyState.privacyCurtainActive,
                        )
                    }
                }
        }
    }

    private fun updateNotification(state: VoiceSessionState) {
        updateNotification(
            phase = state.phase,
            isMuted = state.isMuted,
            privacyCurtainActive = state.privacyCurtainActive,
        )
    }

    private fun updateNotification(
        phase: VoicePhase,
        isMuted: Boolean,
        privacyCurtainActive: Boolean,
    ) {
        val notification = VoiceNotificationFactory.buildOngoingCallNotification(
            context = this,
            displayName = activeDisplayName,
            statusText = phaseLabel(phase),
            isMuted = isMuted,
            privacyCurtainActive = privacyCurtainActive,
            contentIntent = VoiceServiceRuntimeRegistry.contentIntentFactory?.invoke(this),
        )
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        manager.notify(VoiceNotificationFactory.NOTIFICATION_ID, notification)
    }

    private fun acquireActiveLocks() {
        val handle = powerLockHandle ?: (VoiceServiceRuntimeRegistry.powerLockFactory?.invoke(this)
            ?: AndroidVoicePowerLockHandle(this)).also { powerLockHandle = it }
        handle.acquire()
    }

    private fun releaseActiveLocks() {
        powerLockHandle?.release()
        powerLockHandle = null
    }

    private fun phaseLabel(phase: VoicePhase): String = when (phase) {
        VoicePhase.IDLE -> "Idle"
        VoicePhase.CONNECTING -> "Connecting…"
        VoicePhase.LISTENING -> "Listening"
        VoicePhase.THINKING -> "Hermes thinking…"
        VoicePhase.SPEAKING -> "Speaking"
        VoicePhase.MUTED -> "Muted"
        VoicePhase.ROTATING -> "Refreshing connection…"
        VoicePhase.ERROR -> "Disconnected"
    }

    companion object {
        const val ACTION_START_VOICE = "com.hermes.android.audio.action.START_VOICE"
        const val ACTION_STOP_VOICE = "com.hermes.android.audio.action.STOP_VOICE"
        const val ACTION_TOGGLE_MUTE = "com.hermes.android.audio.action.TOGGLE_MUTE"
        const val ACTION_ENTER_PRIVACY_CURTAIN = "com.hermes.android.audio.action.ENTER_PRIVACY_CURTAIN"
        const val ACTION_EXIT_PRIVACY_CURTAIN = "com.hermes.android.audio.action.EXIT_PRIVACY_CURTAIN"

        const val EXTRA_DISPLAY_NAME = "extra_display_name"
        const val EXTRA_SESSION_ID = "extra_session_id"
        const val EXTRA_VOICE_NAME = "extra_voice_name"

        private const val DEFAULT_DISPLAY_NAME = "Hermes Voice"
        private const val WAKE_LOCK_TAG = "hermes:voice_live"
        private const val WIFI_LOCK_TAG = "hermes:voice_wifi_low_latency"
        private const val MAX_WAKE_LOCK_MS = 4 * 60 * 60 * 1_000L // 4 hours safety cap
    }
}
