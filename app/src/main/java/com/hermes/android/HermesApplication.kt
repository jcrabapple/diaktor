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
import com.hermes.android.audio.chained.AndroidMediaPlayerVoicePlayer
import com.hermes.android.audio.chained.ChainedVoiceBackend
import com.hermes.android.audio.chained.SynthesizedAudio
import com.hermes.android.audio.chained.decodeDataUrlAudio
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
import com.hermes.android.protocol.model.GatewayEvent
import com.hermes.android.protocol.model.GeminiLiveTokenRequest
import com.hermes.android.protocol.model.MobilePushRegisterRequest
import com.hermes.android.protocol.model.PromptSubmitParams
import com.hermes.android.protocol.model.PushTransport
import com.hermes.android.protocol.ws.JsonRpcGatewayClient
import com.hermes.android.push.FlavorPushTransport
import com.hermes.android.push.PushKeyManager
import com.hermes.android.security.AndroidKeystoreTokenStore
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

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
                if (e.statusCode in setOf(404, 405)) {
                    Log.i("HermesVoice", "Gemini Live endpoint unavailable (HTTP ${e.statusCode}); falling back to chained voice mode")
                } else {
                    Log.w("HermesVoice", "Gemini Live token mint failed: HTTP ${e.statusCode}")
                }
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
        val chainedBackend = object : ChainedVoiceBackend {
            @Volatile
            private var attachedServerSessionId: String? = null

            private suspend fun activeEndpoint(): Triple<String, EndpointDescriptor, Boolean> {
                val server = database.serverDao().getActiveServer()
                    ?: database.serverDao().listServers().firstOrNull()
                    ?: throw IllegalStateException("No paired Hermes host.")
                val epEntity = database.serverDao().getEndpoints(server.serverId).firstOrNull()
                    ?: throw IllegalStateException("No endpoint configured.")
                return Triple(
                    server.serverId,
                    EndpointDescriptor(epEntity.url, EndpointKind(epEntity.kind), epEntity.spkiSha256),
                    epEntity.allowInsecureLan,
                )
            }

            private suspend fun ensureAttachedSession(): String {
                val current = activeVoiceSessionId.takeIf {
                    it.isNotBlank() && it != "live" && !it.startsWith("local-")
                }
                if (current != null && attachedServerSessionId == current) {
                    return current
                }
                if (current != null) {
                    val resumed = runCatching {
                        gatewayClient.resumeSession(current, profile = activeVoiceProfile)
                    }.getOrNull()
                    if (resumed != null) {
                        attachedServerSessionId = resumed.sessionId
                        activeVoiceSessionId = resumed.sessionId
                        return resumed.sessionId
                    }
                }
                attachedServerSessionId?.let { existing -> return existing }
                val created = gatewayClient.createSession(profile = activeVoiceProfile, title = "Voice Chat")
                attachedServerSessionId = created.sessionId
                activeVoiceSessionId = created.sessionId
                return created.sessionId
            }

            override suspend fun transcribeWav(wavBytes: ByteArray): String {
                val (serverId, endpoint, allowLan) = activeEndpoint()
                val resp = restClient.transcribeAudio(
                    serverId = serverId,
                    endpoint = endpoint,
                    wavBytes = wavBytes,
                    profile = activeVoiceProfile,
                    allowInsecureLan = allowLan,
                )
                return resp.transcript.trim()
            }

            override suspend fun askAgent(transcript: String, onPartialReply: (String) -> Unit): String {
                if (gatewayClient.state.value !is com.hermes.android.protocol.ws.ConnectionState.Connected) {
                    withTimeoutOrNull(8_000L) {
                        gatewayClient.state.first { it is com.hermes.android.protocol.ws.ConnectionState.Connected }
                    }
                }
                val sid = ensureAttachedSession()
                val replyDeferred = CompletableDeferred<String>()
                val partialBuilder = StringBuilder()
                val collector = appScope.launch {
                    gatewayClient.events.collect { ev ->
                        when (ev) {
                            is GatewayEvent.MessageDelta -> {
                                if (ev.meta.sessionId == sid) {
                                    val chunk = ev.payload.text ?: ev.payload.rendered.orEmpty()
                                    if (chunk.isNotEmpty()) {
                                        partialBuilder.append(chunk)
                                        onPartialReply(partialBuilder.toString())
                                    }
                                }
                            }
                            is GatewayEvent.MessageComplete -> {
                                if (ev.meta.sessionId == sid) {
                                    val payloadText = (ev.payload.text as? JsonPrimitive)?.contentOrNull
                                        ?: ev.payload.rendered
                                        ?: ev.payload.error
                                        ?: ""
                                    val finalText = payloadText.ifBlank { partialBuilder.toString() }
                                    if (!replyDeferred.isCompleted) {
                                        replyDeferred.complete(finalText)
                                    }
                                }
                            }
                            is GatewayEvent.ErrorEvent -> {
                                if (ev.meta.sessionId.isBlank() || ev.meta.sessionId == sid) {
                                    if (!replyDeferred.isCompleted) {
                                        replyDeferred.complete(ev.payload.message.ifBlank { "Agent returned an error." })
                                    }
                                }
                            }
                            else -> Unit
                        }
                    }
                }
                return try {
                    gatewayClient.submitPrompt(
                        PromptSubmitParams(
                            sessionId = sid,
                            profile = activeVoiceProfile,
                            text = transcript,
                            submissionId = "voice-${UUID.randomUUID()}",
                            surface = "voice-live",
                            voiceTurn = true,
                        )
                    )
                    withTimeout(90_000L) { replyDeferred.await() }
                } finally {
                    collector.cancel()
                }
            }

            override suspend fun synthesizeSpeech(text: String): SynthesizedAudio? {
                val (serverId, endpoint, allowLan) = activeEndpoint()
                val resp = restClient.speakText(
                    serverId = serverId,
                    endpoint = endpoint,
                    text = text,
                    profile = activeVoiceProfile,
                    allowInsecureLan = allowLan,
                )
                return decodeDataUrlAudio(resp.dataUrl, resp.mimeType)
            }
        }
        VoiceSessionController(
            scope = appScope,
            socket = socket,
            capture = AndroidAudioRecordCapture(),
            playback = AndroidAudioTrackPlayback(),
            routeController = AndroidAudioRouteController(this),
            bridge = bridge,
            chainedBackend = chainedBackend,
            chainedPlayer = AndroidMediaPlayerVoicePlayer(this),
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
