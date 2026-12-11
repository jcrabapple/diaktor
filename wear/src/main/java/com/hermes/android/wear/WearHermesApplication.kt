package com.hermes.android.wear

import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.core.content.ContextCompat
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Wearable
import com.hermes.android.audio.VoicePhase
import com.hermes.android.audio.VoiceSessionController
import com.hermes.android.audio.bridge.HermesVoiceBridge
import com.hermes.android.audio.bridge.JsonRpcGatewayVoiceAdapter
import com.hermes.android.audio.bridge.VoiceBridgeSessionTarget
import com.hermes.android.audio.chained.AndroidMediaPlayerVoicePlayer
import com.hermes.android.audio.chained.AndroidStreamingMediaPcmPlayer
import com.hermes.android.audio.chained.ChainedVoiceTurnRunner
import com.hermes.android.audio.chained.DeviceLockGate
import com.hermes.android.audio.chained.JsonRpcChainedVoiceGatewayAdapter
import com.hermes.android.audio.pcm.AndroidAudioRecordCapture
import com.hermes.android.audio.routing.AndroidAudioRouteController
import com.hermes.android.audio.service.HermesVoiceService
import com.hermes.android.audio.service.VoiceServiceRuntimeRegistry
import com.hermes.android.protocol.HermesJson
import com.hermes.android.protocol.client.HermesRestClient
import com.hermes.android.protocol.network.HermesOkHttpFactory
import com.hermes.android.protocol.ws.JsonRpcGatewayClient
import com.hermes.android.security.AndroidKeystoreTokenStore
import com.hermes.android.security.ServerTransportAuthStore
import com.hermes.android.security.wear.WearHandoffConstants
import com.hermes.android.security.wear.WearPairAckPayload
import com.hermes.android.wear.data.WearHandoffReceiver
import com.hermes.android.wear.data.WearPreferencesStore
import com.hermes.android.wear.data.WearVoiceProfile
import com.hermes.android.wear.voice.DisabledWearGeminiLive
import com.hermes.android.wear.voice.NoOpAudioPlaybackSink
import com.hermes.android.wear.voice.WearApprovalCoordinator
import com.hermes.android.wear.voice.WearAudioOutputObserver
import com.hermes.android.wear.voice.WearChainedVoiceBackend
import com.hermes.android.wear.voice.WearVoicePowerLockHandle
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

class WearHermesApplication : Application() {

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val credentialStore: AndroidKeystoreTokenStore by lazy {
        AndroidKeystoreTokenStore(context = this, scope = appScope)
    }

    val serverTransportAuthStore: ServerTransportAuthStore by lazy {
        ServerTransportAuthStore(context = this, scope = appScope)
    }

    val preferencesStore: WearPreferencesStore by lazy {
        WearPreferencesStore(context = this, scope = appScope)
    }

    val restClient: HermesRestClient by lazy {
        HermesRestClient(credentialStore = credentialStore)
    }

    val gatewayClient: JsonRpcGatewayClient by lazy {
        JsonRpcGatewayClient(
            scope = appScope,
            credentialStore = credentialStore,
            restClient = restClient,
            appVersion = "1.3.0",
        )
    }

    val chainedTurnRunner: ChainedVoiceTurnRunner by lazy {
        ChainedVoiceTurnRunner(
            scope = appScope,
            gateway = JsonRpcChainedVoiceGatewayAdapter(gatewayClient),
            sessionTitle = "Watch Voice",
            submissionIdPrefix = "watch",
        )
    }

    val streamingPcmPlayer: AndroidStreamingMediaPcmPlayer by lazy {
        AndroidStreamingMediaPcmPlayer()
    }

    val audioOutputObserver: WearAudioOutputObserver by lazy {
        WearAudioOutputObserver(
            context = this,
            onAudioBecomingNoisy = {
                if (voiceSessionController.state.value.phase == VoicePhase.SPEAKING) {
                    voiceSessionController.interruptSpeaking()
                }
            },
        )
    }

    val deviceLockGate: DeviceLockGate by lazy {
        DeviceLockGate(this)
    }

    val disabledGeminiLiveAttempts = AtomicInteger(0)

    private val activeSessionIdsByProfile = ConcurrentHashMap<WearVoiceProfile, Set<String>>()

    @Volatile
    var onCompletedTurnCallback: ((WearVoiceProfile, String, String) -> Unit)? = null

    val approvalCoordinator: WearApprovalCoordinator by lazy {
        WearApprovalCoordinator(
            scope = appScope,
            gatewayClient = gatewayClient,
            activeProfileProvider = { currentActiveProfileCached },
            activeSessionIdsProvider = {
                activeSessionIdsByProfile[currentActiveProfileCached].orEmpty()
            },
            isDeviceLockedProvider = { deviceLockGate.isDeviceLocked() },
            onEnterPrivacyCurtain = {
                voiceSessionController.enterPrivacyCurtain()
            },
            onApprovalArrived = {
                pulseApprovalHaptic()
            },
        )
    }

    @Volatile
    private var currentActiveProfileCached: WearVoiceProfile = WearVoiceProfile.DEFAULT

    val chainedVoiceBackend: WearChainedVoiceBackend by lazy {
        WearChainedVoiceBackend(
            restClient = restClient,
            gatewayClient = gatewayClient,
            turnRunner = chainedTurnRunner,
            streamingPcmPlayer = streamingPcmPlayer,
            snapshotProvider = { preferencesStore.getSnapshot() },
            routeBadgeProvider = { audioOutputObserver.routeBadge.value },
            onSessionResolved = { profile, runtimeSid, storedSid ->
                activeSessionIdsByProfile[profile] = setOf(runtimeSid, storedSid).filter { it.isNotBlank() }.toSet()
                appScope.launch {
                    preferencesStore.setLastSessionId(profile, storedSid)
                }
            },
            onTurnCompleted = { profile, userText, assistantText ->
                onCompletedTurnCallback?.invoke(profile, userText, assistantText)
            },
        )
    }

    val voiceSessionController: VoiceSessionController by lazy {
        val bridge = HermesVoiceBridge(
            gateway = JsonRpcGatewayVoiceAdapter(gatewayClient),
            targetProvider = {
                val profile = currentActiveProfileCached
                val attached = chainedTurnRunner.getAttachedSession(profile.wireName)
                VoiceBridgeSessionTarget(
                    sessionId = attached?.runtimeSessionId ?: "live",
                    profile = profile.wireName,
                )
            },
        )
        VoiceSessionController(
            scope = appScope,
            socket = DisabledWearGeminiLive.createSocket(appScope, disabledGeminiLiveAttempts),
            capture = AndroidAudioRecordCapture(),
            playback = NoOpAudioPlaybackSink,
            routeController = AndroidAudioRouteController(this),
            bridge = bridge,
            chainedBackend = chainedVoiceBackend,
            chainedPlayer = AndroidMediaPlayerVoicePlayer(this),
        ).apply {
            preferChainedDirectly = true
            spokenTranscriptInterceptor = { transcript ->
                approvalCoordinator.tryConsumeSpokenApproval(transcript)
            }
        }
    }

    val handoffReceiver: WearHandoffReceiver by lazy {
        WearHandoffReceiver(
            scope = appScope,
            credentialStore = credentialStore,
            transportAuthStore = serverTransportAuthStore,
            preferencesStore = preferencesStore,
            restClient = restClient,
            connectedNodesProvider = {
                runCatching {
                    Wearable.getNodeClient(this@WearHermesApplication)
                        .connectedNodes
                        .await()
                        .map { it.id }
                        .toSet()
                }.getOrDefault(emptySet())
            },
            ackSender = { targetNodeId, ack ->
                val utf8 = HermesJson.encodeToString(WearPairAckPayload.serializer(), ack)
                    .toByteArray(StandardCharsets.UTF_8)
                Wearable.getMessageClient(this@WearHermesApplication)
                    .sendMessage(targetNodeId, WearHandoffConstants.PATH_PAIR_ACK, utf8)
                    .await()
            },
            onHostApplied = {
                WearSurfaceRefreshRequester.requestRefreshAll(this@WearHermesApplication)
            },
        )
    }

    fun ensureWearVoiceRuntimeAttached() {
        VoiceServiceRuntimeRegistry.controller = voiceSessionController
        // D9: Wear OS skips Jetpack CoreTelecom CallsManager registration completely.
        VoiceServiceRuntimeRegistry.telecomBridgeFactory = null
        VoiceServiceRuntimeRegistry.powerLockFactory = { ctx ->
            WearVoicePowerLockHandle(ctx)
        }
        VoiceServiceRuntimeRegistry.contentIntentFactory = { ctx ->
            buildReturnToWatchVoicePendingIntent(ctx)
        }
        VoiceServiceRuntimeRegistry.notificationExtender = { ctx, notifId, builder, statusText ->
            val touchIntent = buildReturnToWatchVoicePendingIntent(ctx)
            val ongoing = OngoingActivity.Builder(ctx, notifId, builder)
                .setStaticIcon(R.drawable.ic_diaktor_mono)
                .setTouchIntent(touchIntent)
                .setStatus(Status.forPart(Status.TextPart("Diaktor · $statusText")))
                .build()
            ongoing.apply(ctx)
        }
    }

    fun startWearVoiceForegroundService(displayName: String, sessionTag: String) {
        ensureWearVoiceRuntimeAttached()
        val intent = Intent(this, HermesVoiceService::class.java).apply {
            action = HermesVoiceService.ACTION_START_VOICE
            putExtra(HermesVoiceService.EXTRA_DISPLAY_NAME, displayName)
            putExtra(HermesVoiceService.EXTRA_SESSION_ID, sessionTag)
        }
        ContextCompat.startForegroundService(this, intent)
    }

    fun stopWearVoiceForegroundService() {
        val intent = Intent(this, HermesVoiceService::class.java).apply {
            action = HermesVoiceService.ACTION_STOP_VOICE
        }
        runCatching { startService(intent) }
    }

    private fun buildReturnToWatchVoicePendingIntent(context: android.content.Context): PendingIntent =
        PendingIntent.getActivity(
            context,
            REQ_CODE_ONGOING_RETURN,
            Intent(context, WearMainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun pulseApprovalHaptic() {
        runCatching {
            val vibrator = getSystemService(Vibrator::class.java) ?: return
            if (vibrator.hasVibrator()) {
                vibrator.vibrate(
                    VibrationEffect.createWaveform(longArrayOf(0L, 45L, 65L, 60L), -1)
                )
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        HermesOkHttpFactory.setTransportAuthProvider(serverTransportAuthStore::resolveForEndpoint)
        audioOutputObserver.start()
        approvalCoordinator.attach()

        appScope.launch {
            runCatching { serverTransportAuthStore.hydrateAllFromDisk() }
            preferencesStore.snapshotFlow.collect { snap ->
                currentActiveProfileCached = snap.effectiveProfile
                snap.pairedHost?.let { host ->
                    val stored = snap.lastSessionIdFor(snap.effectiveProfile)
                    if (!stored.isNullOrBlank()) {
                        activeSessionIdsByProfile.putIfAbsent(snap.effectiveProfile, setOf(stored))
                    }
                    serverTransportAuthStore.registerServerOrigins(host.serverId, host.endpoints.map { it.url })
                }
            }
        }

        // Best-effort read of any existing non-secret /diaktor/wear/host_hint DataItem from a paired phone.
        appScope.launch {
            runCatching {
                val uri = Uri.parse("wear://*${WearHandoffConstants.PATH_HOST_HINT}")
                val buffer = Wearable.getDataClient(this@WearHermesApplication).getDataItems(uri).await()
                try {
                    for (item in buffer) {
                        val mapJson = runCatching {
                            DataMapItem.fromDataItem(item).dataMap
                                .getString(WearHandoffConstants.DATA_KEY_HOST_HINT_JSON)
                        }.getOrNull()
                        val bytes = mapJson?.toByteArray(StandardCharsets.UTF_8) ?: item.data
                        if (bytes != null && bytes.isNotEmpty()) {
                            handoffReceiver.onHostHintBytes(bytes.copyOf())
                        }
                    }
                } finally {
                    buffer.release()
                }
            }
        }
    }

    companion object {
        private const val REQ_CODE_ONGOING_RETURN = 4102
    }
}
