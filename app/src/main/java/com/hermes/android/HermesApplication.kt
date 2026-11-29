package com.hermes.android

import android.app.Application
import android.app.PendingIntent
import android.content.ClipboardManager
import android.content.Intent
import android.util.Log
import com.hermes.android.audio.VoiceSessionController
import com.hermes.android.audio.bridge.HermesVoiceBridge
import com.hermes.android.audio.bridge.JsonRpcGatewayVoiceAdapter
import com.hermes.android.audio.bridge.VoiceBridgeSessionTarget
import com.hermes.android.audio.chained.AndroidMediaPlayerVoicePlayer
import com.hermes.android.audio.chained.AndroidStreamingMediaPcmPlayer
import com.hermes.android.audio.chained.AndroidVoiceEarconPlayer
import com.hermes.android.audio.chained.ChainedVoiceBackend
import com.hermes.android.audio.chained.StreamingSttSession
import com.hermes.android.audio.chained.StreamingTtsSession
import com.hermes.android.audio.chained.SynthesizedAudio
import com.hermes.android.audio.chained.decodeDataUrlAudio
import com.hermes.android.audio.chained.openHermesStreamingStt
import com.hermes.android.audio.chained.openHermesStreamingTts
import com.hermes.android.audio.dictation.ComposerDictationController
import com.hermes.android.audio.pcm.AndroidAudioRecordCapture
import com.hermes.android.audio.pcm.AndroidAudioTrackPlayback
import com.hermes.android.audio.readaloud.ReadAloudController
import com.hermes.android.audio.readaloud.ReadAloudService
import com.hermes.android.audio.readaloud.ReadAloudServiceRegistry
import com.hermes.android.audio.routing.AndroidAudioRouteController
import com.hermes.android.audio.service.VoiceServiceRuntimeRegistry
import com.hermes.android.audio.socket.GeminiLiveSocket
import com.hermes.android.audio.socket.GeminiLiveTokenProvider
import com.hermes.android.data.repository.DraftStore
import com.hermes.android.data.repository.GatewaySessionCoordinator
import com.hermes.android.data.repository.SettingsRepository
import com.hermes.android.data.repository.SlashUsageStore
import com.hermes.android.os.PastedImageStore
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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

class HermesApplication : Application() {

    private val appExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        val safeMsg = com.hermes.android.protocol.security.SecretRedactor.redact(
            throwable.message ?: throwable.javaClass.simpleName
        )
        Log.e("HermesApp", "Uncaught background coroutine error: $safeMsg")
    }

    val appScope: CoroutineScope by lazy {
        CoroutineScope(SupervisorJob() + Dispatchers.IO + appExceptionHandler)
    }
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
    val draftStore by lazy { DraftStore(this) }
    val slashUsageStore by lazy { SlashUsageStore(this) }
    val pastedImageStore by lazy { PastedImageStore(this) }
    val profileLockStore by lazy { com.hermes.android.applock.ProfileLockStore(this) }

    val clipboardManager: ClipboardManager by lazy {
        getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
    }

    private val streamingPcmPlayer: AndroidStreamingMediaPcmPlayer by lazy {
        AndroidStreamingMediaPcmPlayer()
    }

    val composerDictationController: ComposerDictationController by lazy {
        ComposerDictationController(
            context = this,
            scope = appScope,
            transcribeViaGateway = { wavBytes ->
                val server = database.serverDao().getActiveServer()
                    ?: database.serverDao().listServers().firstOrNull()
                    ?: throw IllegalStateException("No paired Hermes host.")
                val epEntity = database.serverDao().getEndpoints(server.serverId).firstOrNull()
                    ?: throw IllegalStateException("No endpoint configured.")
                restClient.transcribeAudio(
                    serverId = server.serverId,
                    endpoint = EndpointDescriptor(epEntity.url, EndpointKind(epEntity.kind), epEntity.spkiSha256),
                    wavBytes = wavBytes,
                    profile = activeVoiceProfile,
                    allowInsecureLan = epEntity.allowInsecureLan,
                ).transcript.trim()
            },
        )
    }

    val readAloudController: ReadAloudController by lazy {
        ReadAloudController(
            context = this,
            scope = appScope,
            synthesizeChunk = { chunkText ->
                val server = database.serverDao().getActiveServer()
                    ?: database.serverDao().listServers().firstOrNull()
                    ?: return@ReadAloudController null
                val epEntity = database.serverDao().getEndpoints(server.serverId).firstOrNull()
                    ?: return@ReadAloudController null
                val resp = restClient.speakText(
                    serverId = server.serverId,
                    endpoint = EndpointDescriptor(epEntity.url, EndpointKind(epEntity.kind), epEntity.spkiSha256),
                    text = chunkText,
                    profile = activeVoiceProfile,
                    allowInsecureLan = epEntity.allowInsecureLan,
                )
                decodeDataUrlAudio(resp.dataUrl, resp.mimeType)
            },
            onBeforeStart = {
                // Single audio owner: stop inline dictation if active before Read Aloud starts.
                composerDictationController.cancel()
            },
            onServiceStartRequested = { title ->
                ReadAloudServiceRegistry.controller = readAloudController
                ReadAloudServiceRegistry.contentIntentFactory = { ctx ->
                    PendingIntent.getActivity(
                        ctx,
                        1002,
                        Intent(ctx, MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        },
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    )
                }
                runCatching {
                    val intent = Intent(this, ReadAloudService::class.java).apply {
                        action = ReadAloudService.ACTION_START
                        putExtra(ReadAloudService.EXTRA_TITLE, title)
                    }
                    androidx.core.content.ContextCompat.startForegroundService(this, intent)
                }
            },
            onServiceStopRequested = {
                runCatching {
                    startService(Intent(this, ReadAloudService::class.java).setAction(ReadAloudService.ACTION_STOP))
                }
            },
        )
    }

    fun speakMessageAloud(text: String, title: String = "Hermes Reply") {
        val serverId = database.serverDao().let { "active" }
        readAloudController.speak(
            rawText = text,
            title = title,
            cacheScopeKey = "$serverId|$activeVoiceProfile",
        )
    }

    @Volatile
    var activeVoiceProfile: String = "default"

    @Volatile
    var activeVoiceSessionId: String = "live"

    private val pendingSharedDraftRef = java.util.concurrent.atomic.AtomicReference<com.hermes.android.os.SharedDraft?>(null)

    fun stageSharedDraft(draft: com.hermes.android.os.SharedDraft) {
        pendingSharedDraftRef.set(draft)
    }

    fun consumeSharedDraft(): com.hermes.android.os.SharedDraft? =
        pendingSharedDraftRef.getAndSet(null)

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
            // Keyed by profileName -> subscribed server sessionId on the current WS connection.
            private val attachedServerSessions = ConcurrentHashMap<String, String>()

            init {
                // Whenever the WS drops/reconnects, server-side subscriptions reset — clear cache!
                appScope.launch {
                    gatewayClient.state.collect { st ->
                        if (st !is com.hermes.android.protocol.ws.ConnectionState.Connected) {
                            attachedServerSessions.clear()
                        }
                    }
                }
            }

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

            private suspend fun ensureAttachedSession(profile: String, forceCreateNew: Boolean = false): String {
                if (!forceCreateNew) {
                    val current = activeVoiceSessionId.takeIf {
                        it.isNotBlank() && it != "live" &&
                            !com.hermes.android.database.LocalSessionIds.isOfflinePlaceholder(it)
                    }
                    val cachedForProfile = attachedServerSessions[profile]
                    if (current != null && cachedForProfile == current) {
                        return current
                    }
                    if (current != null) {
                        val resumed = runCatching {
                            gatewayClient.resumeSession(current, profile = profile)
                        }.getOrNull()
                        if (resumed != null) {
                            attachedServerSessions[profile] = resumed.sessionId
                            activeVoiceSessionId = resumed.sessionId
                            return resumed.sessionId
                        }
                    }
                    if (cachedForProfile != null) {
                        return cachedForProfile
                    }
                }
                val created = gatewayClient.createSession(profile = profile, title = "Voice Chat")
                attachedServerSessions[profile] = created.sessionId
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

            override suspend fun askAgent(transcript: String, onPartialReply: (String) -> Unit): String =
                streamAgentReply(transcript) { _, full -> onPartialReply(full) }

            override suspend fun streamAgentReply(
                transcript: String,
                onToolActivity: (List<String>) -> Unit,
                onDelta: (delta: String, fullSoFar: String) -> Unit,
            ): String {
                if (gatewayClient.state.value !is com.hermes.android.protocol.ws.ConnectionState.Connected) {
                    withTimeoutOrNull(8_000L) {
                        gatewayClient.state.first { it is com.hermes.android.protocol.ws.ConnectionState.Connected }
                    }
                }
                val profile = activeVoiceProfile
                var sid = try {
                    ensureAttachedSession(profile = profile, forceCreateNew = false)
                } catch (t: Throwable) {
                    Log.w("HermesVoice", "Failed to attach session for profile '$profile': ${t.message}", t)
                    throw t
                }
                val replyDeferred = CompletableDeferred<String>()
                val partialBuilder = StringBuilder()
                val lastActivityMs = AtomicLong(System.currentTimeMillis())
                val runningTools = LinkedHashMap<String, String>()
                val promptSubmitted = java.util.concurrent.atomic.AtomicBoolean(false)

                // P1-8: Start collector UNDISPATCHED so it subscribes to SharedFlow BEFORE submitPrompt fires!
                val collector = appScope.launch(start = CoroutineStart.UNDISPATCHED) {
                    gatewayClient.events.collect { ev ->
                        when (ev) {
                            is GatewayEvent.MessageDelta -> {
                                if (promptSubmitted.get() && ev.meta.sessionId == sid) {
                                    lastActivityMs.set(System.currentTimeMillis())
                                    val chunk = ev.payload.text ?: ev.payload.rendered.orEmpty()
                                    if (chunk.isNotEmpty()) {
                                        partialBuilder.append(chunk)
                                        onDelta(chunk, partialBuilder.toString())
                                    }
                                }
                            }
                            is GatewayEvent.ToolStart -> {
                                if (promptSubmitted.get() && ev.meta.sessionId == sid) {
                                    lastActivityMs.set(System.currentTimeMillis())
                                    val label = ev.payload.name.replace('_', ' ').trim().ifBlank { "tool" }
                                    runningTools[ev.payload.toolId] = label
                                    onToolActivity(runningTools.values.toList())
                                }
                            }
                            is GatewayEvent.ToolComplete -> {
                                if (promptSubmitted.get() && ev.meta.sessionId == sid) {
                                    lastActivityMs.set(System.currentTimeMillis())
                                    runningTools.remove(ev.payload.toolId)
                                    onToolActivity(runningTools.values.toList())
                                }
                            }
                            is GatewayEvent.ReasoningDelta,
                            is GatewayEvent.ThinkingDelta,
                            is GatewayEvent.ToolProgress -> {
                                if (promptSubmitted.get() && ev.meta.sessionId == sid) {
                                    lastActivityMs.set(System.currentTimeMillis())
                                }
                            }
                            is GatewayEvent.MessageComplete -> {
                                if (promptSubmitted.get() && ev.meta.sessionId == sid) {
                                    lastActivityMs.set(System.currentTimeMillis())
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
                                // Only match errors strictly scoped to this active voice session (P1-8).
                                if (promptSubmitted.get() && ev.meta.sessionId == sid) {
                                    if (!replyDeferred.isCompleted) {
                                        replyDeferred.complete(ev.payload.message.ifBlank { "Agent returned an error." })
                                    }
                                }
                            }
                            else -> Unit
                        }
                    }
                }
                // Sliding 60s inactivity watchdog: interrupts server-side turn if Hermes stalls
                // instead of silently speaking a truncated partial sentence (P1-8).
                val watchdog = appScope.launch {
                    while (!replyDeferred.isCompleted) {
                        delay(2_000L)
                        if (System.currentTimeMillis() - lastActivityMs.get() >= 60_000L) {
                            if (!replyDeferred.isCompleted) {
                                runCatching { gatewayClient.interruptSession(sid, profile = profile) }
                                replyDeferred.complete(
                                    "I lost connection to Hermes while waiting for a reply. Please try again."
                                )
                            }
                        }
                    }
                }
                return try {
                    suspend fun submitFor(targetSid: String) {
                        promptSubmitted.set(true)
                        gatewayClient.submitPrompt(
                            PromptSubmitParams(
                                sessionId = targetSid,
                                profile = profile,
                                text = transcript,
                                submissionId = "voice-${UUID.randomUUID()}",
                                surface = "voice-live",
                                voiceTurn = true,
                            )
                        )
                    }
                    try {
                        submitFor(sid)
                    } catch (e: Exception) {
                        val msg = e.message.orEmpty()
                        if (msg.contains("permission_denied", ignoreCase = true) ||
                            msg.contains("not_found", ignoreCase = true)
                        ) {
                            Log.i("HermesVoice", "Voice session $sid not subscribed on profile '$profile'; creating fresh session")
                            attachedServerSessions.remove(profile)
                            sid = ensureAttachedSession(profile = profile, forceCreateNew = true)
                            submitFor(sid)
                        } else {
                            throw e
                        }
                    }
                    replyDeferred.await()
                } finally {
                    watchdog.cancel()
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

            override suspend fun acquireVoiceLeases() {
                val (serverId, endpoint, allowLan) = try {
                    activeEndpoint()
                } catch (ce: kotlinx.coroutines.CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    return
                }
                val profile = activeVoiceProfile
                try {
                    restClient.setTtsLease(
                        serverId = serverId,
                        endpoint = endpoint,
                        lease = "diaktor:voice",
                        active = true,
                        profile = profile,
                        allowInsecureLan = allowLan,
                    )
                } catch (ce: kotlinx.coroutines.CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    // Best-effort warmup
                }
                try {
                    restClient.setSttLease(
                        serverId = serverId,
                        endpoint = endpoint,
                        lease = "diaktor:voice",
                        active = true,
                        profile = profile,
                        allowInsecureLan = allowLan,
                    )
                } catch (ce: kotlinx.coroutines.CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    // Best-effort warmup
                }
            }

            override suspend fun releaseVoiceLeases() {
                val (serverId, endpoint, allowLan) = try {
                    activeEndpoint()
                } catch (ce: kotlinx.coroutines.CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    return
                }
                val profile = activeVoiceProfile
                try {
                    restClient.setTtsLease(
                        serverId = serverId,
                        endpoint = endpoint,
                        lease = "diaktor:voice",
                        active = false,
                        profile = profile,
                        allowInsecureLan = allowLan,
                    )
                } catch (ce: kotlinx.coroutines.CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    // Best-effort release
                }
                try {
                    restClient.setSttLease(
                        serverId = serverId,
                        endpoint = endpoint,
                        lease = "diaktor:voice",
                        active = false,
                        profile = profile,
                        allowInsecureLan = allowLan,
                    )
                } catch (ce: kotlinx.coroutines.CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    // Best-effort release
                }
            }

            override suspend fun interruptAgentTurn() {
                val sid = activeVoiceSessionId.takeIf {
                    it.isNotBlank() && it != "live" &&
                        !com.hermes.android.database.LocalSessionIds.isOfflinePlaceholder(it)
                } ?: return
                try {
                    gatewayClient.interruptSession(sessionId = sid, profile = activeVoiceProfile)
                } catch (ce: kotlinx.coroutines.CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    // Best-effort interrupt
                }
            }

            override suspend fun openStreamingStt(
                sampleRateHz: Int,
                onPartialTranscript: (String) -> Unit,
            ): StreamingSttSession? {
                return try {
                    val (serverId, endpoint, allowLan) = activeEndpoint()
                    val (client, req) = restClient.prepareAudioStreamSocket(
                        serverId = serverId,
                        endpoint = endpoint,
                        path = "/api/audio/transcribe-stream",
                        socketName = "transcribe-stream",
                        profile = activeVoiceProfile,
                        allowInsecureLan = allowLan,
                    )
                    openHermesStreamingStt(
                        client = client,
                        request = req,
                        sampleRateHz = sampleRateHz,
                        onPartialTranscript = onPartialTranscript,
                    )
                } catch (ce: kotlinx.coroutines.CancellationException) {
                    throw ce
                } catch (err: Throwable) {
                    Log.d("HermesVoice", "Streaming STT unavailable, using WAV fallback: ${err.message}")
                    null
                }
            }

            override suspend fun openStreamingTts(
                onSpeakingStarted: () -> Unit,
                onOutputRms: (Float) -> Unit,
            ): StreamingTtsSession? {
                return try {
                    val (serverId, endpoint, allowLan) = activeEndpoint()
                    val (client, req) = restClient.prepareAudioStreamSocket(
                        serverId = serverId,
                        endpoint = endpoint,
                        path = "/api/audio/speak-stream",
                        socketName = "speak-stream",
                        profile = activeVoiceProfile,
                        allowInsecureLan = allowLan,
                    )
                    openHermesStreamingTts(
                        client = client,
                        request = req,
                        pcmPlayer = streamingPcmPlayer,
                        onSpeakingStarted = onSpeakingStarted,
                        onOutputRms = onOutputRms,
                    )
                } catch (ce: kotlinx.coroutines.CancellationException) {
                    throw ce
                } catch (err: Throwable) {
                    Log.d("HermesVoice", "Streaming TTS unavailable, using HTTP sentence fallback: ${err.message}")
                    null
                }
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
            earconPlayer = AndroidVoiceEarconPlayer(scope = appScope),
        )
    }

    fun ensureVoiceRuntimeAttached() {
        // Single audio owner: stop Read Aloud and composer dictation before starting a live voice call.
        readAloudController.stop()
        composerDictationController.cancel()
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
        // PERF-H4: keep voice/audio/network runtime lazy until voice call starts (`ensureVoiceRuntimeAttached`).
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            com.hermes.android.ui.chat.HostMediaCache.evictBitmaps()
        }
    }

    companion object {
        const val ACTION_START_VOICE_STAGE = "com.hermes.android.action.START_VOICE_STAGE"
        const val SHORTCUT_ID_VOICE_STAGE = "hermes_start_voice_stage"
    }
}
