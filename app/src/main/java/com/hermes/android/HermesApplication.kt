package com.hermes.android

import android.app.Application
import android.app.PendingIntent
import android.content.ClipboardManager
import android.content.Intent
import android.util.Log
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.hermes.android.audio.VoiceSessionController
import com.hermes.android.audio.bridge.HermesVoiceBridge
import com.hermes.android.audio.bridge.JsonRpcGatewayVoiceAdapter
import com.hermes.android.audio.bridge.VoiceBridgeSessionTarget
import com.hermes.android.audio.pcm.AndroidAudioRecordCapture
import com.hermes.android.audio.pcm.AndroidAudioTrackPlayback
import com.hermes.android.audio.routing.AndroidAudioRouteController
import com.hermes.android.audio.service.VoiceServiceRuntimeRegistry
import com.hermes.android.audio.socket.GeminiLiveSocket
import com.hermes.android.audio.socket.GeminiLiveTokenProvider
import com.hermes.android.data.repository.GatewaySessionCoordinator
import com.hermes.android.data.repository.SettingsRepository
import com.hermes.android.database.HermesDatabase
import com.hermes.android.database.HermesDatabaseStore
import com.hermes.android.protocol.client.HermesRestClient
import com.hermes.android.protocol.client.RestApiException
import com.hermes.android.protocol.model.EndpointDescriptor
import com.hermes.android.protocol.model.EndpointKind
import com.hermes.android.protocol.model.GeminiLiveTokenRequest
import com.hermes.android.protocol.model.MobilePushRegisterRequest
import com.hermes.android.protocol.model.PushTransport
import com.hermes.android.protocol.ws.JsonRpcGatewayClient
import com.hermes.android.push.FlavorPushTransport
import com.hermes.android.push.PushKeyManager
import com.hermes.android.security.AndroidKeystoreTokenStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class HermesApplication : Application() {

    val appScope: CoroutineScope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.IO) }
    val credentialStore by lazy { AndroidKeystoreTokenStore(this) }
    val pushKeyManager by lazy { PushKeyManager(this) }
    val restClient by lazy { HermesRestClient(credentialStore) }
    val gatewayClient by lazy {
        JsonRpcGatewayClient(
            scope = appScope,
            credentialStore = credentialStore,
            restClient = restClient,
            appVersion = "2.2",
        )
    }
    val database: HermesDatabase by lazy { HermesDatabase.getDatabase(this) }
    val databaseStore: HermesDatabaseStore by lazy { HermesDatabaseStore(database) }
    val gatewayCoordinator: GatewaySessionCoordinator by lazy {
        GatewaySessionCoordinator(databaseStore)
    }
    val settingsRepository by lazy { SettingsRepository(this) }

    val clipboardManager: ClipboardManager by lazy {
        getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
    }

    @Volatile
    var activeVoiceProfile: String = "default"

    @Volatile
    var activeVoiceSessionId: String = "live"

    val voiceSessionController: VoiceSessionController by lazy {
        val tokenProvider = GeminiLiveTokenProvider { resumptionHandle, voice ->
            val server = database.serverDao().getActiveServer()
                ?: database.serverDao().listServers().firstOrNull()
                ?: throw IllegalStateException("No paired Hermes host. Pair a host first.")
            val epEntity = database.serverDao().getEndpoints(server.serverId).firstOrNull()
                ?: throw IllegalStateException("No endpoint configured for ${server.serverName}.")
            val endpoint = EndpointDescriptor(
                url = epEntity.url,
                kind = EndpointKind(epEntity.kind),
                spkiSha256 = epEntity.spkiSha256,
            )
            try {
                restClient.mintGeminiLiveToken(
                    serverId = server.serverId,
                    endpoint = endpoint,
                    request = GeminiLiveTokenRequest(
                        resumptionHandle = resumptionHandle,
                        voice = voice,
                    ),
                    profile = activeVoiceProfile,
                    allowInsecureLan = epEntity.allowInsecureLan,
                )
            } catch (e: RestApiException) {
                Log.w("HermesVoice", "Gemini Live token mint failed: HTTP ${e.statusCode}")
                val friendly = when (e.statusCode) {
                    404 -> "Gemini Live voice (/api/audio/gemini-live/token) is not enabled on this Hermes server yet."
                    503 -> "GEMINI_API_KEY is not configured on your Hermes host for profile '$activeVoiceProfile'."
                    else -> "Voice token request failed (HTTP ${e.statusCode})."
                }
                throw IllegalStateException(friendly, e)
            }
        }
        val socket = GeminiLiveSocket(
            scope = appScope,
            tokenProvider = tokenProvider,
        )
        val bridge = HermesVoiceBridge(
            gateway = JsonRpcGatewayVoiceAdapter(gatewayClient),
            targetProvider = {
                VoiceBridgeSessionTarget(
                    sessionId = activeVoiceSessionId,
                    profile = activeVoiceProfile,
                )
            },
        )
        VoiceSessionController(
            scope = appScope,
            socket = socket,
            capture = AndroidAudioRecordCapture(),
            playback = AndroidAudioTrackPlayback(),
            routeController = AndroidAudioRouteController(this),
            bridge = bridge,
        )
    }

    fun ensureVoiceRuntimeAttached() {
        VoiceServiceRuntimeRegistry.controller = voiceSessionController
        VoiceServiceRuntimeRegistry.contentIntentFactory = { ctx ->
            PendingIntent.getActivity(
                ctx,
                1001,
                Intent(ctx, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }

    suspend fun syncPushRegistrationIfPaired(endpointUrl: String): Result<String> {
        val server = database.serverDao().getActiveServer()
            ?: database.serverDao().listServers().firstOrNull()
            ?: return Result.failure(IllegalStateException("No paired Hermes host"))
        val endpoints = database.serverDao().getEndpoints(server.serverId)
        val epEntity = endpoints.firstOrNull()
            ?: return Result.failure(IllegalStateException("No host endpoint configured"))
        val material = pushKeyManager.getOrCreateKeyMaterial()
        val transportEnum = if (FlavorPushTransport.TRANSPORT_ID == "fcm") {
            PushTransport.FCM
        } else {
            PushTransport.UNIFIED_PUSH
        }
        val request = MobilePushRegisterRequest(
            transport = transportEnum,
            endpoint = endpointUrl.trim(),
            p256dh = material.p256dhBase64Url,
            auth = material.authBase64Url,
        )
        return runCatching {
            restClient.registerPush(
                serverId = server.serverId,
                deviceId = server.deviceId,
                endpoint = EndpointDescriptor(
                    url = epEntity.url,
                    kind = EndpointKind(epEntity.kind),
                    spkiSha256 = epEntity.spkiSha256,
                ),
                request = request,
                allowInsecureLan = epEntity.allowInsecureLan,
            )
            pushKeyManager.saveRegisteredEndpoint(FlavorPushTransport.TRANSPORT_ID, endpointUrl.trim())
            "Registered ${FlavorPushTransport.DISPLAY_NAME} (E2EE P-256)"
        }
    }

    override fun onCreate() {
        super.onCreate()
        runCatching { ensureVoiceRuntimeAttached() }
        publishVoiceStageShortcut()
    }

    private fun publishVoiceStageShortcut() {
        runCatching {
            val voiceIntent = Intent(this, MainActivity::class.java).apply {
                action = ACTION_START_VOICE_STAGE
            }
            val shortcut = ShortcutInfoCompat.Builder(this, SHORTCUT_ID_VOICE_STAGE)
                .setShortLabel("Hermes Voice")
                .setLongLabel("Start Hermes Live Voice")
                .setIcon(IconCompat.createWithResource(this, android.R.drawable.ic_btn_speak_now))
                .setIntent(voiceIntent)
                .build()
            ShortcutManagerCompat.pushDynamicShortcut(this, shortcut)
        }
    }

    companion object {
        const val ACTION_START_VOICE_STAGE = "com.hermes.android.action.START_VOICE_STAGE"
        const val SHORTCUT_ID_VOICE_STAGE = "hermes_start_voice_stage"
    }
}
