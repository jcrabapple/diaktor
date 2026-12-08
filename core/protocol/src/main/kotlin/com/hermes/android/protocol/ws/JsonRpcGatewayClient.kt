package com.hermes.android.protocol.ws

import com.hermes.android.protocol.auth.AuthException
import com.hermes.android.protocol.auth.DeviceCredentialStore
import com.hermes.android.protocol.client.HermesRestClient
import com.hermes.android.protocol.model.ApprovalPendingParams
import com.hermes.android.protocol.model.ApprovalPendingResult
import com.hermes.android.protocol.model.ApprovalRespondParams
import com.hermes.android.protocol.model.ClarifyLockParams
import com.hermes.android.protocol.model.ClarifyLockResult
import com.hermes.android.protocol.model.CommandDispatchParams
import com.hermes.android.protocol.model.CommandDispatchResult
import com.hermes.android.protocol.model.CommandsCatalogParams
import com.hermes.android.protocol.model.CommandsCatalogResult
import com.hermes.android.protocol.model.CompletePathParams
import com.hermes.android.protocol.model.CompleteSlashParams
import com.hermes.android.protocol.model.CompleteSlashResult
import com.hermes.android.protocol.model.CompletionItemsResult
import com.hermes.android.protocol.model.EndpointDescriptor
import com.hermes.android.protocol.model.EventMeta
import com.hermes.android.protocol.model.GatewayEvent
import com.hermes.android.protocol.model.GatewayEventDecoder
import com.hermes.android.protocol.model.JsonRpcErrorCodes
import com.hermes.android.protocol.model.JsonRpcGatewayException
import com.hermes.android.protocol.model.ProcessKillParams
import com.hermes.android.protocol.model.ProcessKillResult
import com.hermes.android.protocol.model.ProcessListParams
import com.hermes.android.protocol.model.ProcessListResult
import com.hermes.android.protocol.model.ProfilesListParams
import com.hermes.android.protocol.model.ProfilesListResult
import com.hermes.android.protocol.model.PromptResponseResult
import com.hermes.android.protocol.model.PromptSubmitParams
import com.hermes.android.protocol.model.PromptSubmitResult
import com.hermes.android.protocol.model.RawEventEnvelope
import com.hermes.android.protocol.model.SessionActiveListParams
import com.hermes.android.protocol.model.SessionActiveListResult
import com.hermes.android.protocol.model.SessionCreateParams
import com.hermes.android.protocol.model.SessionEventsSinceParams
import com.hermes.android.protocol.model.SessionEventsSinceResult
import com.hermes.android.protocol.model.SessionInterruptParams
import com.hermes.android.protocol.model.SessionInterruptResult
import com.hermes.android.protocol.model.SessionResumeParams
import com.hermes.android.protocol.model.SessionSnapshotResult
import com.hermes.android.protocol.model.SessionStatusParams
import com.hermes.android.protocol.model.SessionStatusResult
import com.hermes.android.protocol.model.SlashExecParams
import com.hermes.android.protocol.model.SlashExecResult
import com.hermes.android.protocol.model.SubagentIdParams
import com.hermes.android.protocol.model.SubagentInterruptResult
import com.hermes.android.protocol.model.SubagentListParams
import com.hermes.android.protocol.model.SubagentListResult
import com.hermes.android.protocol.model.SubagentSteerParams
import com.hermes.android.protocol.model.SubagentSteerResult
import com.hermes.android.protocol.model.SubagentTailResult
import com.hermes.android.protocol.model.VoiceTranscriptAppendParams
import com.hermes.android.protocol.model.VoiceTranscriptAppendResult
import com.hermes.android.protocol.model.WsSubprotocol
import com.hermes.android.protocol.network.EndpointProbeOutcome
import com.hermes.android.protocol.network.EndpointProber
import com.hermes.android.protocol.network.HermesOkHttpFactory
import com.hermes.android.protocol.security.LanSecurityPolicy
import com.hermes.android.protocol.security.SecretRedactor
import com.hermes.android.protocol.security.SecurityPolicyException
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.min
import kotlin.random.Random
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.KSerializer
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

sealed interface TransportCloseSignal {
    data class RemoteClosed(val code: Int, val reason: String) : TransportCloseSignal
    data class Failure(val error: Throwable, val httpStatusCode: Int? = null) : TransportCloseSignal
}

interface GatewayWebSocketSession {
    val inboundFrames: Channel<String>
    val closeSignal: CompletableDeferred<TransportCloseSignal>
    fun sendText(text: String): Boolean
    fun close(code: Int = 1000, reason: String = "client_close")
    fun cancel(cause: Throwable) {
        close(4008, cause.message ?: "client_cancel")
    }
}

fun interface GatewayWebSocketTransport {
    suspend fun open(
        wsUrl: String,
        subprotocolHeader: String,
        endpoint: EndpointDescriptor,
        allowInsecureLan: Boolean,
        allowLoopbackCleartext: Boolean,
        connectTimeoutMs: Long,
    ): GatewayWebSocketSession
}

class OkHttpGatewayWebSocketTransport : GatewayWebSocketTransport {
    override suspend fun open(
        wsUrl: String,
        subprotocolHeader: String,
        endpoint: EndpointDescriptor,
        allowInsecureLan: Boolean,
        allowLoopbackCleartext: Boolean,
        connectTimeoutMs: Long,
    ): GatewayWebSocketSession {
        val okHttp = HermesOkHttpFactory.create(
            endpoint = endpoint,
            allowInsecureLan = allowInsecureLan,
            allowLoopbackCleartext = allowLoopbackCleartext,
            connectTimeoutMs = connectTimeoutMs,
            readTimeoutMs = 0L, // WebSocket keepalive is governed by 20s/45s gateway.ping
            writeTimeoutMs = 30_000L,
        )
        val httpEquivalentUrl = when {
            wsUrl.startsWith("wss://", ignoreCase = true) -> "https://" + wsUrl.substring(6)
            wsUrl.startsWith("ws://", ignoreCase = true) -> "http://" + wsUrl.substring(5)
            else -> throw SecurityPolicyException("WebSocket URL must start with wss:// or ws://")
        }
        val parsed = httpEquivalentUrl.toHttpUrlOrNull()
            ?: throw SecurityPolicyException("Invalid WebSocket URL: $wsUrl")
        if (parsed.query != null) {
            throw SecurityPolicyException("WebSocket URL must never contain query parameters")
        }

        val openSignal = CompletableDeferred<Unit>()
        val inbound = Channel<String>(capacity = JsonRpcGatewayClient.INBOUND_EVENT_BUFFER_CAPACITY)
        val closeDeferred = CompletableDeferred<TransportCloseSignal>()

        val request = Request.Builder()
            .url(parsed)
            .header("Sec-WebSocket-Protocol", subprotocolHeader)
            .build()

        val ws = okHttp.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    openSignal.complete(Unit)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    val sent = inbound.trySend(text)
                    if (sent.isFailure && !sent.isClosed) {
                        // Reader saturated past 512 frames: drop socket cleanly and recover via session.events.since.
                        webSocket.close(1013, "inbound_backpressure")
                    }
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(code, null)
                    inbound.close()
                    closeDeferred.complete(TransportCloseSignal.RemoteClosed(code, SecretRedactor.redact(reason)))
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    inbound.close()
                    closeDeferred.complete(TransportCloseSignal.RemoteClosed(code, SecretRedactor.redact(reason)))
                    okHttp.connectionPool.evictAll()
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    val status = response?.code
                    val wrapped = if (t is SecurityPolicyException) {
                        t
                    } else {
                        GatewayDisconnectedException(
                            rawMessage = t.message ?: "WebSocket transport failure",
                            cause = t,
                        )
                    }
                    inbound.close()
                    if (!openSignal.isCompleted) {
                        if (status == 401) {
                            openSignal.completeExceptionally(
                                AuthException.DeviceRevoked("ws-upgrade", "HTTP $status on /api/ws")
                            )
                        } else {
                            openSignal.completeExceptionally(wrapped)
                        }
                    }
                    closeDeferred.complete(TransportCloseSignal.Failure(wrapped, status))
                    okHttp.connectionPool.evictAll()
                }
            },
        )

        try {
            openSignal.await()
        } catch (t: Throwable) {
            ws.cancel()
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO + kotlinx.coroutines.NonCancellable) {
                okHttp.connectionPool.evictAll()
            }
            throw t
        }

        return object : GatewayWebSocketSession {
            override val inboundFrames: Channel<String> = inbound
            override val closeSignal: CompletableDeferred<TransportCloseSignal> = closeDeferred

            override fun sendText(text: String): Boolean = ws.send(text)

            override fun close(code: Int, reason: String) {
                ws.close(code, reason)
                inbound.close()
            }

            override fun cancel(cause: Throwable) {
                inbound.close()
                closeDeferred.complete(TransportCloseSignal.Failure(cause))
                ws.cancel()
                okHttp.connectionPool.evictAll()
            }
        }
    }
}

object WsUrlBuilder {
    /**
     * Converts an HTTP/HTTPS endpoint base URL into a strict `/api/ws` WebSocket URL with
     * zero query parameters, zero fragments, and zero credentials (`REDCHECK-P1`).
     */
    fun buildWsUrl(endpointUrl: String): String {
        val cleaned = endpointUrl.trim().trimEnd('/')
        if ('?' in cleaned || '#' in cleaned) {
            throw SecurityPolicyException("Endpoint URL must not contain query parameters or fragments")
        }
        val httpUrl = cleaned.toHttpUrlOrNull()
            ?: throw SecurityPolicyException("Malformed endpoint URL: $endpointUrl")
        if (httpUrl.username.isNotEmpty() || httpUrl.password.isNotEmpty()) {
            throw SecurityPolicyException("Endpoint URL must not contain userinfo credentials")
        }
        if (httpUrl.query != null) {
            throw SecurityPolicyException("WebSocket URL must never carry query parameters")
        }
        val basePath = httpUrl.encodedPath.trimEnd('/')
        val wsUrlWithHttpScheme = httpUrl.newBuilder()
            .encodedPath("$basePath/api/ws")
            .query(null)
            .fragment(null)
            .build()
            .toString()

        return when {
            wsUrlWithHttpScheme.startsWith("https://", ignoreCase = true) ->
                "wss://" + wsUrlWithHttpScheme.substring(8)
            wsUrlWithHttpScheme.startsWith("http://", ignoreCase = true) ->
                "ws://" + wsUrlWithHttpScheme.substring(7)
            else -> throw SecurityPolicyException("Unsupported scheme for WebSocket URL")
        }
    }
}

/**
 * High-level `/api/ws` gateway client implementing ticket subprotocol handshake, endpoint probing,
 * `session.events.since` catch-up with `replayHold` live-frame deduplication, bounded backpressure,
 * `profiles.activity` deduplication, reconnect backoff, and `4401`/`401` terminal revocation halt
 * (`WAVE2_ANDROID_SPEC.md` §§3.2–3.4, §6.1).
 */
class JsonRpcGatewayClient(
    private val scope: CoroutineScope,
    private val credentialStore: DeviceCredentialStore,
    private val restClient: HermesRestClient = HermesRestClient(credentialStore),
    private val endpointProber: EndpointProber = EndpointProber(),
    private val transport: GatewayWebSocketTransport = OkHttpGatewayWebSocketTransport(),
    private val appVersion: String = "2.1",
    private val allowLoopbackCleartext: Boolean = false,
    private val connectTimeoutMs: Long = DEFAULT_CONNECT_TIMEOUT_MS,
    private val heartbeatIntervalMs: Long = JsonRpcRequestChannel.DEFAULT_HEARTBEAT_INTERVAL_MS,
    private val heartbeatDeadlineMs: Long = JsonRpcRequestChannel.DEFAULT_HEARTBEAT_DEADLINE_MS,
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val jitterFactorProvider: () -> Double = { Random.nextDouble(0.8, 1.2) },
) {
    private val _state = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    val state: StateFlow<ConnectionState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<GatewayEvent>(
        replay = 0,
        extraBufferCapacity = INBOUND_EVENT_BUFFER_CAPACITY,
        onBufferOverflow = BufferOverflow.SUSPEND,
    )
    val events: Flow<GatewayEvent> = _events.asSharedFlow()

    private val cursorTracker = ReplayCursorTracker()
    private val activityDeduplicator = ProfilesActivityDeduplicator()
    private val serverRequestHandlers = CopyOnWriteArrayList<ServerRequestHandler>()

    private val eventDispatchMutex = Mutex()
    private val replayHoldBuffers = HashMap<String, ArrayDeque<RawEventEnvelope>>()
    private val replayProfileBySession = java.util.concurrent.ConcurrentHashMap<String, String>()

    @Volatile
    private var activeChannel: JsonRpcRequestChannel? = null

    /** True when the active gateway advertised `canonical_clarify_batch` during `client.capabilities`. */
    val backendClarifyBatch: Boolean
        get() = activeChannel?.backendClarifyBatch == true

    @Volatile
    private var activeSession: GatewayWebSocketSession? = null

    @Volatile
    private var connectionLoopJob: Job? = null

    @Volatile
    private var processReplayEpoch: String? = null

    private val connectionGenerationCounter = java.util.concurrent.atomic.AtomicLong(0L)

    fun registerServerRequestHandler(handler: ServerRequestHandler) {
        serverRequestHandlers.add(handler)
        activeChannel?.addServerRequestHandler(handler)
    }

    fun unregisterServerRequestHandler(handler: ServerRequestHandler) {
        serverRequestHandlers.remove(handler)
        activeChannel?.removeServerRequestHandler(handler)
    }

    fun registeredServerRequestHandlerCount(): Int = serverRequestHandlers.size

    fun dispatchServerRequestForTesting(
        id: String,
        method: String,
        payload: com.hermes.android.protocol.model.ServerRequestPayload,
    ): Boolean {
        val req = IncomingServerRequest(
            id = id,
            method = method,
            payload = payload,
            replayed = false,
            backendCountsDeclinesProvider = { false },
            sendResult = {},
            sendError = { _, _ -> },
        )
        return serverRequestHandlers.any { it.onServerRequest(req) }
    }

    fun seedReplayCursor(
        sessionId: String,
        replayEpoch: String?,
        lastSeq: Long,
        profile: String? = null,
    ) {
        if (!profile.isNullOrBlank()) {
            replayProfileBySession[sessionId] = profile
        }
        val evicted = cursorTracker.seedCursor(sessionId, replayEpoch, lastSeq)
        if (evicted != null) {
            replayProfileBySession.remove(evicted.sessionId)
            scope.launch {
                emitEvictedGap(evicted)
            }
        }
    }

    fun activeWatermarks(): Map<String, ReplayCursor> = cursorTracker.snapshot()

    fun connect(
        serverId: String,
        endpoints: List<EndpointDescriptor>,
        allowInsecureLan: Boolean = false,
        preferLan: Boolean = true,
    ) {
        require(endpoints.isNotEmpty()) { "At least one EndpointDescriptor is required to connect" }
        disconnectInternal(resetState = false)

        connectionLoopJob = scope.launch {
            kotlinx.coroutines.supervisorScope {
            var attempt = 0
            while (isActive) {
                val chosenEndpoint = if (endpoints.size == 1) {
                    val only = endpoints.first()
                    try {
                        LanSecurityPolicy.validate(only, allowInsecureLan, allowLoopbackCleartext)
                        only
                    } catch (_: SecurityPolicyException) {
                        _state.value = ConnectionState.Disconnected
                        return@supervisorScope
                    }
                } else {
                    _state.value = ConnectionState.ProbingEndpoints
                    when (
                        val probe = endpointProber.probeReachableEndpoint(
                            endpoints = endpoints,
                            allowInsecureLan = allowInsecureLan,
                            preferLan = preferLan,
                        )
                    ) {
                        is EndpointProbeOutcome.Reachable -> probe.result.endpoint
                        // Never silently fail over past TLS cert errors or HTTP 401/403/5xx; stay on the failing endpoint.
                        is EndpointProbeOutcome.HardFailure -> probe.endpoint
                        EndpointProbeOutcome.AllUnreachable -> endpoints.firstOrNull { ep ->
                            runCatching {
                                LanSecurityPolicy.validate(ep, allowInsecureLan, allowLoopbackCleartext)
                            }.isSuccess
                        } ?: run {
                            _state.value = ConnectionState.Disconnected
                            return@supervisorScope
                        }
                    }
                }

                _state.value = ConnectionState.Connecting(chosenEndpoint, attempt + 1)

                val terminalStop = runSingleConnectionAttempt(
                    serverId = serverId,
                    endpoint = chosenEndpoint,
                    allowInsecureLan = allowInsecureLan,
                    onConnectedResetAttempt = { attempt = 0 },
                )

                if (terminalStop || !isActive) {
                    return@supervisorScope
                }

                attempt += 1
                val retryDelayMs = computeBackoffMs(attempt)
                _state.value = ConnectionState.Reconnecting(
                    attempt = attempt,
                    nextRetryMs = retryDelayMs,
                )
                delay(retryDelayMs)
            }
            }
        }
    }

    fun disconnect() {
        disconnectInternal(resetState = true)
    }

    /**
     * Unpairs/revokes this mobile device (`DELETE /api/auth/devices/{device_id}`) while immediately
     * closing the local `/api/ws` socket and wiping local credentials regardless of server close timing
     * (`WAVE2_ANDROID_SPEC.md` §0.2 NB2).
     */
    suspend fun unpairAndDisconnect(
        serverId: String,
        endpoint: EndpointDescriptor,
        deviceId: String,
        allowInsecureLan: Boolean = false,
    ) {
        disconnectInternal(resetState = true)
        cursorTracker.clear()
        try {
            restClient.revokeDevice(
                serverId = serverId,
                endpoint = endpoint,
                deviceId = deviceId,
                allowInsecureLan = allowInsecureLan,
            )
        } finally {
            credentialStore.deleteCredential(serverId)
        }
    }

    suspend fun <P, R> request(
        method: String,
        paramsSerializer: KSerializer<P>,
        params: P,
        resultSerializer: KSerializer<R>,
        timeoutMs: Long = JsonRpcRequestChannel.defaultTimeoutForMethod(method),
    ): R {
        val ch = activeChannel
            ?: throw GatewayDisconnectedException("Cannot call '$method': gateway WebSocket is not connected")
        return ch.request(
            method = method,
            paramsSerializer = paramsSerializer,
            params = params,
            resultSerializer = resultSerializer,
            timeoutMs = timeoutMs,
        )
    }

    suspend fun createSession(
        profile: String? = null,
        title: String? = null,
        seedMessages: List<com.hermes.android.protocol.model.SessionSeedMessage>? = null,
    ): SessionSnapshotResult =
        request(
            "session.create",
            SessionCreateParams.serializer(),
            SessionCreateParams(profile = profile, title = title, messages = seedMessages),
            SessionSnapshotResult.serializer(),
        )

    suspend fun managePlugin(
        params: com.hermes.android.protocol.model.PluginsManageParams,
        timeoutMs: Long = 180_000L,
    ): kotlinx.serialization.json.JsonElement =
        request(
            method = "plugins.manage",
            paramsSerializer = com.hermes.android.protocol.model.PluginsManageParams.serializer(),
            params = params,
            resultSerializer = kotlinx.serialization.json.JsonElement.serializer(),
            timeoutMs = timeoutMs,
        )

    suspend fun resumeSession(sessionId: String, profile: String? = null, omitMessages: Boolean? = true): SessionSnapshotResult =
        request(
            "session.resume",
            SessionResumeParams.serializer(),
            SessionResumeParams(sessionId = sessionId, profile = profile, omitMessages = omitMessages),
            SessionSnapshotResult.serializer(),
        )

    suspend fun submitPrompt(params: PromptSubmitParams): PromptSubmitResult =
        request("prompt.submit", PromptSubmitParams.serializer(), params, PromptSubmitResult.serializer())

    suspend fun attachImageBytes(
        sessionId: String,
        contentBase64: String,
        filename: String,
        profile: String? = null,
    ): kotlinx.serialization.json.JsonObject =
        request(
            method = "image.attach_bytes",
            paramsSerializer = com.hermes.android.protocol.model.ImageAttachBytesParams.serializer(),
            params = com.hermes.android.protocol.model.ImageAttachBytesParams(
                sessionId = sessionId,
                contentBase64 = contentBase64,
                filename = filename,
                profile = profile,
            ),
            resultSerializer = kotlinx.serialization.json.JsonObject.serializer(),
            timeoutMs = 120_000L,
        )

    suspend fun attachFileDataUrl(
        sessionId: String,
        dataUrl: String,
        name: String,
        path: String = "",
        profile: String? = null,
    ): com.hermes.android.protocol.model.FileAttachResult =
        request(
            method = "file.attach",
            paramsSerializer = com.hermes.android.protocol.model.FileAttachParams.serializer(),
            params = com.hermes.android.protocol.model.FileAttachParams(
                sessionId = sessionId,
                dataUrl = dataUrl,
                name = name,
                path = path,
                profile = profile,
            ),
            resultSerializer = com.hermes.android.protocol.model.FileAttachResult.serializer(),
            timeoutMs = 120_000L,
        )

    suspend fun appendVoiceTranscript(params: VoiceTranscriptAppendParams): VoiceTranscriptAppendResult =
        request(
            "voice.transcript.append",
            VoiceTranscriptAppendParams.serializer(),
            params,
            VoiceTranscriptAppendResult.serializer(),
        )

    suspend fun respondApproval(params: ApprovalRespondParams): PromptResponseResult =
        request("approval.respond", ApprovalRespondParams.serializer(), params, PromptResponseResult.serializer())

    suspend fun respondClarify(params: com.hermes.android.protocol.model.ClarifyRespondParams): PromptResponseResult =
        request(
            "clarify.respond",
            com.hermes.android.protocol.model.ClarifyRespondParams.serializer(),
            params,
            PromptResponseResult.serializer(),
        )

    suspend fun lockClarifyAnswer(params: ClarifyLockParams): ClarifyLockResult =
        request("clarify.lock", ClarifyLockParams.serializer(), params, ClarifyLockResult.serializer())

    suspend fun listProfiles(includeSessions: Boolean = true, profile: String? = null): ProfilesListResult =
        request(
            "profiles.list",
            ProfilesListParams.serializer(),
            ProfilesListParams(profile = profile, includeSessions = includeSessions),
            ProfilesListResult.serializer(),
        )

    suspend fun sessionStatus(sessionId: String, profile: String? = null): SessionStatusResult =
        request(
            "session.status",
            SessionStatusParams.serializer(),
            SessionStatusParams(sessionId = sessionId, profile = profile),
            SessionStatusResult.serializer(),
        )

    suspend fun listActiveSessions(currentSessionId: String? = null): SessionActiveListResult =
        request(
            "session.active_list",
            SessionActiveListParams.serializer(),
            SessionActiveListParams(currentSessionId = currentSessionId),
            SessionActiveListResult.serializer(),
        )

    suspend fun sessionStats(sessionId: String, profile: String? = null): kotlinx.serialization.json.JsonObject =
        request(
            "session.stats",
            com.hermes.android.protocol.model.SessionStatsParams.serializer(),
            com.hermes.android.protocol.model.SessionStatsParams(sessionId = sessionId, profile = profile),
            kotlinx.serialization.json.JsonObject.serializer(),
        )

    suspend fun sessionUsage(sessionId: String, profile: String? = null): kotlinx.serialization.json.JsonObject =
        request(
            "session.usage",
            com.hermes.android.protocol.model.SessionStatsParams.serializer(),
            com.hermes.android.protocol.model.SessionStatsParams(sessionId = sessionId, profile = profile),
            kotlinx.serialization.json.JsonObject.serializer(),
        )

    suspend fun sessionContextBreakdown(sessionId: String, profile: String? = null): kotlinx.serialization.json.JsonObject =
        request(
            "session.context_breakdown",
            com.hermes.android.protocol.model.SessionStatsParams.serializer(),
            com.hermes.android.protocol.model.SessionStatsParams(sessionId = sessionId, profile = profile),
            kotlinx.serialization.json.JsonObject.serializer(),
        )

    suspend fun mutateSession(params: com.hermes.android.protocol.model.SessionMutateParams): kotlinx.serialization.json.JsonObject =
        request(
            "session.mutate",
            com.hermes.android.protocol.model.SessionMutateParams.serializer(),
            params,
            kotlinx.serialization.json.JsonObject.serializer(),
        )

    suspend fun interruptSession(
        sessionId: String,
        profile: String? = null,
        resume: Boolean? = null,
    ): SessionInterruptResult =
        request(
            "session.interrupt",
            SessionInterruptParams.serializer(),
            SessionInterruptParams(sessionId = sessionId, profile = profile, resume = resume),
            SessionInterruptResult.serializer(),
        )

    suspend fun listSubagents(sessionId: String, profile: String? = null): SubagentListResult =
        request(
            "subagent.list",
            SubagentListParams.serializer(),
            SubagentListParams(sessionId = sessionId, profile = profile),
            SubagentListResult.serializer(),
        )

    suspend fun listPendingApprovals(sessionId: String, profile: String? = null): ApprovalPendingResult =
        request(
            "approval.pending",
            ApprovalPendingParams.serializer(),
            ApprovalPendingParams(sessionId = sessionId, profile = profile),
            ApprovalPendingResult.serializer(),
        )

    suspend fun commandsCatalog(sessionId: String? = null, profile: String? = null): CommandsCatalogResult =
        request(
            "commands.catalog",
            CommandsCatalogParams.serializer(),
            CommandsCatalogParams(sessionId = sessionId, profile = profile),
            CommandsCatalogResult.serializer(),
        )

    suspend fun completeSlash(
        text: String,
        sessionId: String? = null,
        profile: String? = null,
    ): CompleteSlashResult =
        request(
            "complete.slash",
            CompleteSlashParams.serializer(),
            CompleteSlashParams(text = text, sessionId = sessionId, profile = profile),
            CompleteSlashResult.serializer(),
        )

    suspend fun completePath(
        word: String,
        sessionId: String? = null,
        cwd: String? = null,
        profile: String? = null,
    ): CompletionItemsResult =
        request(
            "complete.path",
            CompletePathParams.serializer(),
            CompletePathParams(word = word, cwd = cwd, sessionId = sessionId, profile = profile),
            CompletionItemsResult.serializer(),
        )

    suspend fun slashExec(
        sessionId: String,
        command: String,
        profile: String? = null,
    ): SlashExecResult =
        request(
            "slash.exec",
            SlashExecParams.serializer(),
            SlashExecParams(sessionId = sessionId, command = command, profile = profile),
            SlashExecResult.serializer(),
        )

    suspend fun commandDispatch(
        name: String,
        arg: String? = null,
        sessionId: String? = null,
        profile: String? = null,
    ): CommandDispatchResult =
        request(
            "command.dispatch",
            CommandDispatchParams.serializer(),
            CommandDispatchParams(name = name, arg = arg, sessionId = sessionId, profile = profile),
            CommandDispatchResult.serializer(),
        )

    suspend fun subagentTail(
        sessionId: String,
        subagentId: String,
        profile: String? = null,
    ): SubagentTailResult =
        request(
            "subagent.tail",
            SubagentIdParams.serializer(),
            SubagentIdParams(sessionId = sessionId, subagentId = subagentId, profile = profile),
            SubagentTailResult.serializer(),
        )

    suspend fun subagentSteer(
        sessionId: String,
        subagentId: String,
        text: String,
        profile: String? = null,
    ): SubagentSteerResult =
        request(
            "subagent.steer",
            SubagentSteerParams.serializer(),
            SubagentSteerParams(sessionId = sessionId, subagentId = subagentId, text = text, profile = profile),
            SubagentSteerResult.serializer(),
        )

    suspend fun subagentInterrupt(
        sessionId: String,
        subagentId: String,
        profile: String? = null,
    ): SubagentInterruptResult =
        request(
            "subagent.interrupt",
            SubagentIdParams.serializer(),
            SubagentIdParams(sessionId = sessionId, subagentId = subagentId, profile = profile),
            SubagentInterruptResult.serializer(),
        )

    suspend fun listProcesses(sessionId: String, profile: String? = null): ProcessListResult =
        request(
            "process.list",
            ProcessListParams.serializer(),
            ProcessListParams(sessionId = sessionId, profile = profile),
            ProcessListResult.serializer(),
        )

    suspend fun killProcess(
        sessionId: String,
        processId: String,
        profile: String? = null,
    ): ProcessKillResult =
        request(
            "process.kill",
            ProcessKillParams.serializer(),
            ProcessKillParams(sessionId = sessionId, processId = processId, profile = profile),
            ProcessKillResult.serializer(),
        )

    suspend fun promptBtw(
        sessionId: String,
        text: String,
        quote: String? = null,
        profile: String? = null,
    ): com.hermes.android.protocol.model.PromptBtwResult =
        request(
            "prompt.btw",
            com.hermes.android.protocol.model.PromptBtwParams.serializer(),
            com.hermes.android.protocol.model.PromptBtwParams(
                sessionId = sessionId,
                text = text,
                quote = quote,
                profile = profile,
            ),
            com.hermes.android.protocol.model.PromptBtwResult.serializer(),
        )

    suspend fun submitBackgroundPrompt(
        sessionId: String,
        text: String,
        profile: String? = null,
    ): com.hermes.android.protocol.model.PromptBackgroundResult =
        request(
            "prompt.background",
            com.hermes.android.protocol.model.PromptBackgroundParams.serializer(),
            com.hermes.android.protocol.model.PromptBackgroundParams(
                sessionId = sessionId,
                text = text,
                profile = profile,
            ),
            com.hermes.android.protocol.model.PromptBackgroundResult.serializer(),
        )

    suspend fun readSessionControl(
        sessionId: String,
        profile: String? = null,
    ): com.hermes.android.protocol.model.SessionControlSnapshot =
        request(
            "session.control.read",
            com.hermes.android.protocol.model.SessionControlReadParams.serializer(),
            com.hermes.android.protocol.model.SessionControlReadParams(
                sessionId = sessionId,
                profile = profile,
            ),
            com.hermes.android.protocol.model.SessionControlSnapshot.serializer(),
        )

    suspend fun updateSessionControl(
        sessionId: String,
        action: String,
        subgoals: List<String>? = null,
        profile: String? = null,
    ): com.hermes.android.protocol.model.SessionControlSnapshot =
        request(
            "session.control.update",
            com.hermes.android.protocol.model.SessionControlUpdateParams.serializer(),
            com.hermes.android.protocol.model.SessionControlUpdateParams(
                sessionId = sessionId,
                action = action,
                subgoals = subgoals,
                profile = profile,
            ),
            com.hermes.android.protocol.model.SessionControlSnapshot.serializer(),
        )

    suspend fun listRollbackCheckpoints(
        sessionId: String,
        limit: Int = 50,
        profile: String? = null,
    ): com.hermes.android.protocol.model.RollbackListResult =
        request(
            "rollback.list",
            com.hermes.android.protocol.model.RollbackListParams.serializer(),
            com.hermes.android.protocol.model.RollbackListParams(
                sessionId = sessionId,
                limit = limit,
                profile = profile,
            ),
            com.hermes.android.protocol.model.RollbackListResult.serializer(),
        )

    suspend fun getRollbackDiff(
        sessionId: String,
        checkpointId: String,
        profile: String? = null,
    ): com.hermes.android.protocol.model.RollbackDiffResult =
        request(
            "rollback.diff",
            com.hermes.android.protocol.model.RollbackDiffParams.serializer(),
            com.hermes.android.protocol.model.RollbackDiffParams(
                sessionId = sessionId,
                checkpointId = checkpointId,
                profile = profile,
            ),
            com.hermes.android.protocol.model.RollbackDiffResult.serializer(),
        )

    suspend fun restoreRollbackCheckpoint(
        sessionId: String,
        checkpointId: String,
        restoreConversation: Boolean = false,
        profile: String? = null,
    ): com.hermes.android.protocol.model.RollbackRestoreResult =
        request(
            "rollback.restore",
            com.hermes.android.protocol.model.RollbackRestoreParams.serializer(),
            com.hermes.android.protocol.model.RollbackRestoreParams(
                sessionId = sessionId,
                checkpointId = checkpointId,
                restoreConversation = restoreConversation,
                profile = profile,
            ),
            com.hermes.android.protocol.model.RollbackRestoreResult.serializer(),
        )

    suspend fun reactToMessage(
        sessionId: String,
        messageId: String,
        emoji: String,
        label: String? = null,
        profile: String? = null,
    ): com.hermes.android.protocol.model.MessageReactResult =
        request(
            "message.react",
            com.hermes.android.protocol.model.MessageReactParams.serializer(),
            com.hermes.android.protocol.model.MessageReactParams(
                sessionId = sessionId,
                messageId = messageId,
                emoji = emoji,
                label = label,
                profile = profile,
            ),
            com.hermes.android.protocol.model.MessageReactResult.serializer(),
        )

    // ── Hosted Multi-Bot Group Rooms (`groups.*`) ───────────────────────────────────────────

    suspend fun getGroupCapabilities(profile: String? = null): com.hermes.android.protocol.model.GroupsCapabilitiesResult =
        request(
            "groups.capabilities",
            com.hermes.android.protocol.model.GroupsCapabilitiesParams.serializer(),
            com.hermes.android.protocol.model.GroupsCapabilitiesParams(profile = profile),
            com.hermes.android.protocol.model.GroupsCapabilitiesResult.serializer(),
        )

    suspend fun listGroupRooms(
        includeDisbanded: Boolean? = null,
        limit: Int? = null,
        offset: Int? = null,
        profile: String? = null,
    ): com.hermes.android.protocol.model.GroupsListResult =
        request(
            "groups.list",
            com.hermes.android.protocol.model.GroupsListParams.serializer(),
            com.hermes.android.protocol.model.GroupsListParams(
                profile = profile,
                includeDisbanded = includeDisbanded,
                limit = limit,
                offset = offset,
            ),
            com.hermes.android.protocol.model.GroupsListResult.serializer(),
        )

    suspend fun createGroupRoom(
        roomId: String,
        name: String,
        members: List<com.hermes.android.protocol.model.RoomMemberInput>,
        profile: String? = null,
    ): com.hermes.android.protocol.model.GroupsCreateResult =
        request(
            "groups.create",
            com.hermes.android.protocol.model.GroupsCreateParams.serializer(),
            com.hermes.android.protocol.model.GroupsCreateParams(
                profile = profile,
                roomId = roomId,
                name = name,
                members = members,
            ),
            com.hermes.android.protocol.model.GroupsCreateResult.serializer(),
        )

    suspend fun getGroupRoomState(
        roomId: String,
        includeDisbanded: Boolean? = null,
        profile: String? = null,
    ): com.hermes.android.protocol.model.GroupsStateResult =
        request(
            "groups.state",
            com.hermes.android.protocol.model.GroupsStateParams.serializer(),
            com.hermes.android.protocol.model.GroupsStateParams(
                profile = profile,
                roomId = roomId,
                includeDisbanded = includeDisbanded,
            ),
            com.hermes.android.protocol.model.GroupsStateResult.serializer(),
        )

    suspend fun getGroupRoomLog(
        roomId: String,
        sinceSeq: Long? = null,
        limit: Int? = null,
        includeDisbanded: Boolean? = null,
        profile: String? = null,
    ): com.hermes.android.protocol.model.GroupsLogResult =
        request(
            "groups.log",
            com.hermes.android.protocol.model.GroupsLogParams.serializer(),
            com.hermes.android.protocol.model.GroupsLogParams(
                profile = profile,
                roomId = roomId,
                sinceSeq = sinceSeq,
                limit = limit,
                includeDisbanded = includeDisbanded,
            ),
            com.hermes.android.protocol.model.GroupsLogResult.serializer(),
        )

    suspend fun sendGroupMessage(
        roomId: String,
        eventId: String?,
        text: String,
        threadId: String,
        attachments: List<com.hermes.android.protocol.model.RoomAttachmentManifestItem>? = null,
        profile: String? = null,
    ): com.hermes.android.protocol.model.GroupsSendResult =
        request(
            "groups.send",
            com.hermes.android.protocol.model.GroupsSendParams.serializer(),
            com.hermes.android.protocol.model.GroupsSendParams(
                profile = profile,
                roomId = roomId,
                eventId = eventId,
                payload = com.hermes.android.protocol.model.GroupsSendUserPayload(
                    text = text,
                    threadId = threadId,
                    attachments = attachments,
                ),
            ),
            com.hermes.android.protocol.model.GroupsSendResult.serializer(),
        )

    suspend fun renameGroupRoom(
        roomId: String,
        eventId: String,
        name: String,
        profile: String? = null,
    ): com.hermes.android.protocol.model.GroupsRenameResult =
        request(
            "groups.rename",
            com.hermes.android.protocol.model.GroupsRenameParams.serializer(),
            com.hermes.android.protocol.model.GroupsRenameParams(
                profile = profile,
                roomId = roomId,
                eventId = eventId,
                name = name,
            ),
            com.hermes.android.protocol.model.GroupsRenameResult.serializer(),
        )

    suspend fun setGroupRoomContext(
        roomId: String,
        eventId: String,
        purpose: String,
        notes: String,
        routing: String? = null,
        leadMemberId: String? = null,
        profile: String? = null,
    ): com.hermes.android.protocol.model.GroupsContextResult =
        request(
            "groups.context",
            com.hermes.android.protocol.model.GroupsContextParams.serializer(),
            com.hermes.android.protocol.model.GroupsContextParams(
                profile = profile,
                roomId = roomId,
                eventId = eventId,
                purpose = purpose,
                notes = notes,
                routing = routing,
                leadMemberId = leadMemberId,
            ),
            com.hermes.android.protocol.model.GroupsContextResult.serializer(),
        )

    suspend fun stopGroupRoom(
        roomId: String,
        cancelId: String? = null,
        profile: String? = null,
    ): com.hermes.android.protocol.model.GroupsStopResult =
        request(
            "groups.stop",
            com.hermes.android.protocol.model.GroupsStopParams.serializer(),
            com.hermes.android.protocol.model.GroupsStopParams(
                profile = profile,
                roomId = roomId,
                cancelId = cancelId,
            ),
            com.hermes.android.protocol.model.GroupsStopResult.serializer(),
        )

    suspend fun continueGroupRoom(
        roomId: String,
        discussionEventId: String,
        profile: String? = null,
    ): com.hermes.android.protocol.model.GroupsContinueResult =
        request(
            "groups.continue",
            com.hermes.android.protocol.model.GroupsContinueParams.serializer(),
            com.hermes.android.protocol.model.GroupsContinueParams(
                profile = profile,
                roomId = roomId,
                discussionEventId = discussionEventId,
            ),
            com.hermes.android.protocol.model.GroupsContinueResult.serializer(),
        )

    suspend fun retryGroupTask(
        roomId: String,
        taskId: String,
        memberId: String? = null,
        executionGeneration: Int? = null,
        profile: String? = null,
    ): com.hermes.android.protocol.model.GroupsRetryResult =
        request(
            "groups.retry",
            com.hermes.android.protocol.model.GroupsRetryParams.serializer(),
            com.hermes.android.protocol.model.GroupsRetryParams(
                profile = profile,
                roomId = roomId,
                taskId = taskId,
                memberId = memberId,
                executionGeneration = executionGeneration,
            ),
            com.hermes.android.protocol.model.GroupsRetryResult.serializer(),
        )

    suspend fun discardGroupTask(
        roomId: String,
        memberId: String,
        taskId: String,
        executionGeneration: Int,
        profile: String? = null,
    ): com.hermes.android.protocol.model.GroupsDiscardResult =
        request(
            "groups.discard",
            com.hermes.android.protocol.model.GroupsDiscardParams.serializer(),
            com.hermes.android.protocol.model.GroupsDiscardParams(
                profile = profile,
                roomId = roomId,
                memberId = memberId,
                taskId = taskId,
                executionGeneration = executionGeneration,
            ),
            com.hermes.android.protocol.model.GroupsDiscardResult.serializer(),
        )

    suspend fun approveGroupTask(
        roomId: String,
        memberId: String,
        taskId: String,
        executionGeneration: Int,
        choice: String,
        requestId: String,
        profile: String? = null,
    ): com.hermes.android.protocol.model.GroupsApproveResult =
        request(
            "groups.approve",
            com.hermes.android.protocol.model.GroupsApproveParams.serializer(),
            com.hermes.android.protocol.model.GroupsApproveParams(
                profile = profile,
                roomId = roomId,
                memberId = memberId,
                taskId = taskId,
                executionGeneration = executionGeneration,
                choice = choice,
                requestId = requestId,
            ),
            com.hermes.android.protocol.model.GroupsApproveResult.serializer(),
            timeoutMs = JsonRpcRequestChannel.APPROVAL_RESPOND_TIMEOUT_MS,
        )

    suspend fun disbandGroupRoom(
        roomId: String,
        cancelId: String? = null,
        profile: String? = null,
    ): com.hermes.android.protocol.model.GroupsDisbandResult =
        request(
            "groups.disband",
            com.hermes.android.protocol.model.GroupsDisbandParams.serializer(),
            com.hermes.android.protocol.model.GroupsDisbandParams(
                profile = profile,
                roomId = roomId,
                cancelId = cancelId,
            ),
            com.hermes.android.protocol.model.GroupsDisbandResult.serializer(),
        )

    suspend fun uploadGroupAttachment(
        roomId: String,
        uploadId: String,
        kind: String,
        name: String,
        mime: String,
        dataBase64: String,
        profile: String? = null,
    ): com.hermes.android.protocol.model.RoomAttachment =
        request(
            "groups.attachment.upload",
            com.hermes.android.protocol.model.GroupsAttachmentUploadParams.serializer(),
            com.hermes.android.protocol.model.GroupsAttachmentUploadParams(
                profile = profile,
                roomId = roomId,
                uploadId = uploadId,
                kind = kind,
                name = name,
                mime = mime,
                dataBase64 = dataBase64,
            ),
            com.hermes.android.protocol.model.RoomAttachment.serializer(),
        )

    suspend fun downloadGroupAttachment(
        roomId: String,
        eventId: String,
        attachmentId: String,
        profile: String? = null,
    ): com.hermes.android.protocol.model.RoomAttachmentBytes =
        request(
            "groups.attachment.download",
            com.hermes.android.protocol.model.GroupsAttachmentDownloadParams.serializer(),
            com.hermes.android.protocol.model.GroupsAttachmentDownloadParams(
                profile = profile,
                roomId = roomId,
                eventId = eventId,
                attachmentId = attachmentId,
            ),
            com.hermes.android.protocol.model.RoomAttachmentBytes.serializer(),
        )

    // ── Priority 3: Profile / Bot CRUD & Asset RPCs ──────────────────────────────────────────

    suspend fun createProfile(
        params: com.hermes.android.protocol.model.ProfilesCreateParams,
    ): com.hermes.android.protocol.model.ProfilesCreateResult =
        request(
            "profiles.create",
            com.hermes.android.protocol.model.ProfilesCreateParams.serializer(),
            params,
            com.hermes.android.protocol.model.ProfilesCreateResult.serializer(),
            timeoutMs = 45_000L,
        )

    suspend fun describeProfile(
        name: String? = null,
        profile: String? = null,
    ): com.hermes.android.protocol.model.ProfilesDescribeResult =
        request(
            "profiles.describe",
            com.hermes.android.protocol.model.ProfileNameParams.serializer(),
            com.hermes.android.protocol.model.ProfileNameParams(profile = profile, name = name),
            com.hermes.android.protocol.model.ProfilesDescribeResult.serializer(),
        )

    suspend fun configureProfile(
        params: com.hermes.android.protocol.model.ProfilesConfigureParams,
    ): com.hermes.android.protocol.model.ProfilesConfigureResult =
        request(
            "profiles.configure",
            com.hermes.android.protocol.model.ProfilesConfigureParams.serializer(),
            params,
            com.hermes.android.protocol.model.ProfilesConfigureResult.serializer(),
        )

    suspend fun setProfileAsset(
        params: com.hermes.android.protocol.model.ProfilesSetAssetParams,
    ): com.hermes.android.protocol.model.ProfilesSetAssetResult =
        request(
            "profiles.set_asset",
            com.hermes.android.protocol.model.ProfilesSetAssetParams.serializer(),
            params,
            com.hermes.android.protocol.model.ProfilesSetAssetResult.serializer(),
        )

    suspend fun getProfileAsset(
        name: String? = null,
        asset: String = "avatar",
        profile: String? = null,
    ): com.hermes.android.protocol.model.ProfilesGetAssetResult =
        request(
            "profiles.get_asset",
            com.hermes.android.protocol.model.ProfilesGetAssetParams.serializer(),
            com.hermes.android.protocol.model.ProfilesGetAssetParams(
                profile = profile,
                name = name,
                asset = asset,
            ),
            com.hermes.android.protocol.model.ProfilesGetAssetResult.serializer(),
        )

    // ── Priority 4: Projects & Workspace Move RPCs ───────────────────────────────────────────

    suspend fun listProjects(
        profile: String? = null,
    ): com.hermes.android.protocol.model.ProjectsPayload =
        request(
            "projects.list",
            com.hermes.android.protocol.model.ProfileNameParams.serializer(),
            com.hermes.android.protocol.model.ProfileNameParams(profile = profile),
            com.hermes.android.protocol.model.ProjectsPayload.serializer(),
        )

    suspend fun getProjectsTree(
        profile: String? = null,
        previewLimit: Int? = null,
        sessionLimit: Int? = null,
    ): com.hermes.android.protocol.model.ProjectsTreeResult =
        request(
            "projects.tree",
            com.hermes.android.protocol.model.ProjectsTreeParams.serializer(),
            com.hermes.android.protocol.model.ProjectsTreeParams(
                profile = profile,
                previewLimit = previewLimit,
                sessionLimit = sessionLimit,
            ),
            com.hermes.android.protocol.model.ProjectsTreeResult.serializer(),
        )

    suspend fun getProjectSessions(
        projectId: String,
        profile: String? = null,
        sessionLimit: Int? = null,
    ): com.hermes.android.protocol.model.ProjectsProjectSessionsResult =
        request(
            "projects.project_sessions",
            com.hermes.android.protocol.model.ProjectsProjectSessionsParams.serializer(),
            com.hermes.android.protocol.model.ProjectsProjectSessionsParams(
                profile = profile,
                projectId = projectId,
                sessionLimit = sessionLimit,
            ),
            com.hermes.android.protocol.model.ProjectsProjectSessionsResult.serializer(),
        )

    suspend fun createProject(
        params: com.hermes.android.protocol.model.ProjectsCreateParams,
    ): com.hermes.android.protocol.model.OptionalProjectResult =
        request(
            "projects.create",
            com.hermes.android.protocol.model.ProjectsCreateParams.serializer(),
            params,
            com.hermes.android.protocol.model.OptionalProjectResult.serializer(),
        )

    suspend fun updateProject(
        params: com.hermes.android.protocol.model.ProjectsUpdateParams,
    ): com.hermes.android.protocol.model.ProjectResult =
        request(
            "projects.update",
            com.hermes.android.protocol.model.ProjectsUpdateParams.serializer(),
            params,
            com.hermes.android.protocol.model.ProjectResult.serializer(),
        )

    suspend fun deleteProject(
        projectId: String,
        profile: String? = null,
    ): com.hermes.android.protocol.model.ProjectsPayload =
        request(
            "projects.delete",
            com.hermes.android.protocol.model.ProjectIdParams.serializer(),
            com.hermes.android.protocol.model.ProjectIdParams(profile = profile, id = projectId),
            com.hermes.android.protocol.model.ProjectsPayload.serializer(),
        )

    suspend fun setActiveProject(
        projectId: String?,
        profile: String? = null,
    ): com.hermes.android.protocol.model.ActiveProjectIdResult {
        val paramsObj = kotlinx.serialization.json.buildJsonObject {
            if (!profile.isNullOrBlank()) {
                put("profile", kotlinx.serialization.json.JsonPrimitive(profile))
            }
            put("id", projectId?.let { kotlinx.serialization.json.JsonPrimitive(it) } ?: kotlinx.serialization.json.JsonNull)
        }
        return request(
            "projects.set_active",
            kotlinx.serialization.json.JsonObject.serializer(),
            paramsObj,
            com.hermes.android.protocol.model.ActiveProjectIdResult.serializer(),
        )
    }

    suspend fun setSessionConfig(
        sessionId: String,
        key: String,
        value: kotlinx.serialization.json.JsonElement,
        profile: String? = null,
    ): kotlinx.serialization.json.JsonObject =
        request(
            "config.set",
            com.hermes.android.protocol.model.SessionConfigSetParams.serializer(),
            com.hermes.android.protocol.model.SessionConfigSetParams(
                sessionId = sessionId,
                key = key,
                value = value,
                profile = profile,
            ),
            kotlinx.serialization.json.JsonObject.serializer(),
        )

    suspend fun moveSessionWorkspace(
        sessionKey: String,
        cwd: String,
        profile: String? = null,
    ): com.hermes.android.protocol.model.SessionWorkspaceMoveResult =
        request(
            "session.workspace.move",
            com.hermes.android.protocol.model.SessionWorkspaceMoveParams.serializer(),
            com.hermes.android.protocol.model.SessionWorkspaceMoveParams(
                profile = profile,
                sessionKey = sessionKey,
                cwd = cwd,
            ),
            com.hermes.android.protocol.model.SessionWorkspaceMoveResult.serializer(),
        )

    suspend fun setSessionCwd(
        sessionId: String,
        cwd: String,
        profile: String? = null,
    ): kotlinx.serialization.json.JsonObject =
        request(
            "session.cwd.set",
            com.hermes.android.protocol.model.SessionCwdSetParams.serializer(),
            com.hermes.android.protocol.model.SessionCwdSetParams(
                sessionId = sessionId,
                profile = profile,
                cwd = cwd,
            ),
            kotlinx.serialization.json.JsonObject.serializer(),
        )

    // ── Priority 5: Queued Prompt Edit / Steer ───────────────────────────────────────────────

    suspend fun replaceQueuedPrompt(
        params: com.hermes.android.protocol.model.PromptReplaceQueuedParams,
    ): PromptSubmitResult =
        request(
            "prompt.replace_queued",
            com.hermes.android.protocol.model.PromptReplaceQueuedParams.serializer(),
            params,
            PromptSubmitResult.serializer(),
        )

    suspend fun steerQueuedPrompt(
        sessionId: String,
        admissionId: String,
        profile: String? = null,
    ): PromptSubmitResult =
        request(
            "prompt.steer_queued",
            com.hermes.android.protocol.model.PromptSteerQueuedParams.serializer(),
            com.hermes.android.protocol.model.PromptSteerQueuedParams(
                sessionId = sessionId,
                profile = profile,
                admissionId = admissionId,
            ),
            PromptSubmitResult.serializer(),
        )

    // ── Priority 8: Live Account Usage / Quota Bars ──────────────────────────────────────────

    suspend fun getSessionAccountUsage(
        sessionId: String,
        profile: String? = null,
    ): com.hermes.android.protocol.model.SessionAccountUsage =
        request(
            "session.account_usage",
            com.hermes.android.protocol.model.SessionAccountUsageParams.serializer(),
            com.hermes.android.protocol.model.SessionAccountUsageParams(
                sessionId = sessionId,
                profile = profile,
            ),
            com.hermes.android.protocol.model.SessionAccountUsage.serializer(),
        )

    // ── Gateway Credential Vault (Saved Logins: vault.list / vault.add / vault.remove) ───────

    /**
     * Ensures the active WebSocket is connected to [expectedServerId] before sending any vault
     * operation so credentials entered for one gateway can never be sent to another.
     */
    private fun requireConnectedServer(expectedServerId: String) {
        val connected = _state.value as? ConnectionState.Connected
            ?: throw GatewayDisconnectedException("Not connected to the gateway.")
        if (connected.serverId != expectedServerId) {
            throw GatewayDisconnectedException("Gateway changed before vault call could run.")
        }
    }

    /** `vault.list`: returns saved logins for [profile] (never includes passwords or OTP secrets). */
    suspend fun listVaultLogins(
        expectedServerId: String,
        profile: String? = null,
        timeoutMs: Long = 60_000L,
    ): List<com.hermes.android.protocol.model.VaultLogin> {
        requireConnectedServer(expectedServerId)
        val params = kotlinx.serialization.json.buildJsonObject {
            profile?.takeIf { it.isNotBlank() }?.let { put("profile", kotlinx.serialization.json.JsonPrimitive(it)) }
        }
        val reply = request(
            method = "vault.list",
            paramsSerializer = kotlinx.serialization.json.JsonObject.serializer(),
            params = params,
            resultSerializer = kotlinx.serialization.json.JsonElement.serializer(),
            timeoutMs = timeoutMs,
        )
        return com.hermes.android.protocol.model.VaultOrigin.parseLogins(reply)
    }

    /** `vault.add`: saves a login for [origin] in [profile]'s vault and returns its assigned id. */
    suspend fun addVaultLogin(
        expectedServerId: String,
        profile: String?,
        label: String,
        origin: String,
        identifierType: com.hermes.android.protocol.model.LoginIdentifier,
        identifier: String,
        password: String,
        otpSecret: String? = null,
    ): String? {
        requireConnectedServer(expectedServerId)
        val params = kotlinx.serialization.json.buildJsonObject {
            profile?.takeIf { it.isNotBlank() }?.let { put("profile", kotlinx.serialization.json.JsonPrimitive(it)) }
            put("kind", kotlinx.serialization.json.JsonPrimitive("login"))
            put("label", kotlinx.serialization.json.JsonPrimitive(label))
            put("origin", kotlinx.serialization.json.JsonPrimitive(origin))
            put(
                "secret",
                kotlinx.serialization.json.buildJsonObject {
                    put("identifier_type", kotlinx.serialization.json.JsonPrimitive(identifierType.wire))
                    put("identifier", kotlinx.serialization.json.JsonPrimitive(identifier))
                    put("password", kotlinx.serialization.json.JsonPrimitive(password))
                    otpSecret?.takeIf { it.isNotBlank() }?.let {
                        put("otp_secret", kotlinx.serialization.json.JsonPrimitive(it))
                    }
                },
            )
        }
        val reply = request(
            method = "vault.add",
            paramsSerializer = kotlinx.serialization.json.JsonObject.serializer(),
            params = params,
            resultSerializer = kotlinx.serialization.json.JsonElement.serializer(),
        ) as? kotlinx.serialization.json.JsonObject
        val idElem = reply?.get("id") as? kotlinx.serialization.json.JsonPrimitive
        return idElem?.takeIf { it.isString }?.content
    }

    /** `vault.remove`: deletes local login [id] from [profile]'s vault; returns true if removed. */
    suspend fun removeVaultLogin(
        expectedServerId: String,
        profile: String?,
        id: String,
    ): Boolean {
        requireConnectedServer(expectedServerId)
        val params = kotlinx.serialization.json.buildJsonObject {
            profile?.takeIf { it.isNotBlank() }?.let { put("profile", kotlinx.serialization.json.JsonPrimitive(it)) }
            put("id", kotlinx.serialization.json.JsonPrimitive(id))
        }
        val reply = request(
            method = "vault.remove",
            paramsSerializer = kotlinx.serialization.json.JsonObject.serializer(),
            params = params,
            resultSerializer = kotlinx.serialization.json.JsonElement.serializer(),
        ) as? kotlinx.serialization.json.JsonObject
        val removed = reply?.get("removed") as? kotlinx.serialization.json.JsonPrimitive
        return removed?.content == "true"
    }

    /**
     * Answers a pending gateway plugin `phone_show_ui` request via `/herald-push phone answer`
     * when the `herald-push` plugin is active on the gateway.
     */
    suspend fun answerGatewayPluginCard(
        sessionId: String,
        deviceId: String,
        key: String,
        requestId: String,
        result: kotlinx.serialization.json.JsonElement?,
        error: String? = null,
    ): Boolean {
        val body = kotlinx.serialization.json.buildJsonObject {
            put("device_id", kotlinx.serialization.json.JsonPrimitive(deviceId))
            put("key", kotlinx.serialization.json.JsonPrimitive(key))
            put("id", kotlinx.serialization.json.JsonPrimitive(requestId))
            if (error != null) {
                put("error", kotlinx.serialization.json.JsonPrimitive(error))
            } else {
                put("result", result ?: kotlinx.serialization.json.JsonNull)
            }
        }
        val exec = slashExec(
            sessionId = sessionId,
            command = "/herald-push phone answer $body",
        )
        val output = exec.output?.trim().orEmpty()
        val obj = runCatching {
            com.hermes.android.protocol.HermesJson.parseToJsonElement(output) as? kotlinx.serialization.json.JsonObject
        }.getOrNull()
        val ok = (obj?.get("ok") as? kotlinx.serialization.json.JsonPrimitive)?.content == "true"
        return ok
    }

    internal fun computeBackoffMs(attempt: Int): Long {
        val cappedShift = min(attempt - 1, 5).coerceAtLeast(0)
        val baseMs = min(MAX_BACKOFF_MS, BASE_BACKOFF_MS * (1L shl cappedShift))
        val factor = jitterFactorProvider().coerceIn(0.8, 1.2)
        return (baseMs * factor).toLong().coerceIn(100L, MAX_BACKOFF_MS)
    }

    /**
     * Executes one ticket-authenticated `/api/ws` session lifecycle.
     *
     * @return `true` if a terminal condition occurred (`AuthRevoked`, `SecurityPolicyException`)
     *   and reconnect MUST stop; `false` if transient disconnect occurred and backoff retry may proceed.
     */
    private suspend fun CoroutineScope.runSingleConnectionAttempt(
        serverId: String,
        endpoint: EndpointDescriptor,
        allowInsecureLan: Boolean,
        onConnectedResetAttempt: () -> Unit,
    ): Boolean {
        activityDeduplicator.clear()

        val wsTicket = try {
            restClient.mintWsTicket(
                serverId = serverId,
                endpoint = endpoint,
                allowInsecureLan = allowInsecureLan,
            )
        } catch (e: AuthException) {
            haltOnAuthRevoked(e.message ?: "Auth revoked during ws-ticket mint")
            return true
        } catch (_: SecurityPolicyException) {
            _state.value = ConnectionState.Disconnected
            return true
        } catch (_: Exception) {
            return false
        }

        val wsUrl = try {
            LanSecurityPolicy.validate(endpoint, allowInsecureLan, allowLoopbackCleartext)
            WsUrlBuilder.buildWsUrl(endpoint.url)
        } catch (_: SecurityPolicyException) {
            _state.value = ConnectionState.Disconnected
            return true
        }

        val subprotocolHeader = try {
            WsSubprotocol.formatHeader(wsTicket.ticket)
        } catch (_: IllegalArgumentException) {
            return false
        }

        // Install per-session replayHold barriers BEFORE opening the socket so live events arriving
        // immediately after gateway.ready are parked until session.events.since settles.
        val trackedSessionsAtAttach = cursorTracker.snapshot().filterValues { it.lastSeq > 0L }
        eventDispatchMutex.withLock {
            replayHoldBuffers.clear()
            for (sessionId in trackedSessionsAtAttach.keys) {
                replayHoldBuffers[sessionId] = ArrayDeque()
            }
        }

        val wsSession = try {
            transport.open(
                wsUrl = wsUrl,
                subprotocolHeader = subprotocolHeader,
                endpoint = endpoint,
                allowInsecureLan = allowInsecureLan,
                allowLoopbackCleartext = allowLoopbackCleartext,
                connectTimeoutMs = connectTimeoutMs,
            )
        } catch (e: AuthException) {
            clearReplayHolds()
            haltOnAuthRevoked(e.message ?: "Auth rejected during /api/ws handshake")
            return true
        } catch (_: SecurityPolicyException) {
            clearReplayHolds()
            _state.value = ConnectionState.Disconnected
            return true
        } catch (_: Exception) {
            clearReplayHolds()
            return false
        }

        val connectionGeneration = connectionGenerationCounter.incrementAndGet()
        activeSession = wsSession
        val attemptScope = CoroutineScope(coroutineContext + SupervisorJob(coroutineContext[Job]))
        val replayStarted = CompletableDeferred<Unit>()

        lateinit var channel: JsonRpcRequestChannel
        channel = JsonRpcRequestChannel(
            parentScope = attemptScope,
            appVersion = appVersion,
            heartbeatIntervalMs = heartbeatIntervalMs,
            heartbeatDeadlineMs = heartbeatDeadlineMs,
            clockMs = clockMs,
            serverRequestHandlers = serverRequestHandlers,
            onRawEvent = { envelope ->
                handleInboundEventEnvelope(
                    envelope = envelope,
                    serverId = serverId,
                    endpoint = endpoint,
                    connectionGeneration = connectionGeneration,
                    onConnectedResetAttempt = onConnectedResetAttempt,
                    onStartReplay = {
                        if (replayStarted.complete(Unit)) {
                            attemptScope.launch {
                                runReconnectReplay(channel, trackedSessionsAtAttach)
                            }
                        }
                    },
                )
            },
            onHeartbeatTimeout = { timeoutErr ->
                wsSession.cancel(timeoutErr)
                channel.close(timeoutErr)
            },
        )
        activeChannel = channel

        val writerJob = attemptScope.launch {
            for (outbound in channel.outboundFrames) {
                if (!wsSession.sendText(outbound)) {
                    break
                }
            }
        }

        val readerJob = attemptScope.launch {
            for (inbound in wsSession.inboundFrames) {
                channel.handleFrame(inbound)
            }
        }

        val closeSignal = try {
            wsSession.closeSignal.await()
        } finally {
            activeChannel = null
            activeSession = null
            channel.close()
            writerJob.cancel()
            readerJob.cancel()
            attemptScope.coroutineContext[Job]?.cancel()
            clearReplayHolds()
        }

        return when (closeSignal) {
            is TransportCloseSignal.RemoteClosed -> {
                if (closeSignal.code == JsonRpcErrorCodes.WS_CLOSE_AUTH_REVOKED) {
                    haltOnAuthRevoked("WS 4401: ${closeSignal.reason}")
                    true
                } else {
                    false
                }
            }
            is TransportCloseSignal.Failure -> {
                if (closeSignal.httpStatusCode == 401) {
                    haltOnAuthRevoked("HTTP ${closeSignal.httpStatusCode}")
                    true
                } else {
                    false
                }
            }
        }
    }

    private suspend fun handleInboundEventEnvelope(
        envelope: RawEventEnvelope,
        serverId: String,
        endpoint: EndpointDescriptor,
        connectionGeneration: Long,
        onConnectedResetAttempt: () -> Unit,
        onStartReplay: () -> Unit,
    ) {
        eventDispatchMutex.withLock {
            val holdQueue = if (envelope.sessionId.isNotEmpty()) {
                replayHoldBuffers[envelope.sessionId]
            } else {
                null
            }
            if (holdQueue != null) {
                holdQueue.addLast(envelope)
                return
            }

            val decoded = GatewayEventDecoder.decode(envelope)
            if (decoded is GatewayEvent.GatewayReady) {
                processReplayEpoch = decoded.payload.replayEpoch
                onConnectedResetAttempt()
                _state.value = ConnectionState.Connected(
                    endpoint = endpoint,
                    serverId = serverId,
                    replayEpoch = decoded.payload.replayEpoch,
                    connectionGeneration = connectionGeneration,
                )
                _events.emit(decoded)
                onStartReplay()
                return
            }

            if (decoded is GatewayEvent.ProfilesActivity && !activityDeduplicator.shouldEmit(decoded.payload)) {
                return
            }

            val seqDecision = cursorTracker.evaluateAndAdvance(
                sessionId = envelope.sessionId,
                replayEpoch = envelope.replayEpoch ?: processReplayEpoch,
                seq = envelope.seq,
            )
            when (seqDecision) {
                is ReplayCursorTracker.SeqDecision.DuplicateOrStale -> return
                is ReplayCursorTracker.SeqDecision.Accept -> {
                    seqDecision.evicted?.let { emitEvictedGap(it) }
                    _events.emit(decoded)
                }
            }
        }
    }

    private suspend fun runReconnectReplay(
        channel: JsonRpcRequestChannel,
        sessionsToReplay: Map<String, ReplayCursor>,
    ) {
        for ((sessionId, cursor) in sessionsToReplay) {
            try {
                val result = channel.request(
                    method = "session.events.since",
                    paramsSerializer = SessionEventsSinceParams.serializer(),
                    params = SessionEventsSinceParams(
                        sessionId = sessionId,
                        profile = replayProfileBySession[sessionId],
                        lastSequence = cursor.lastSeq,
                        lastSeen = cursor.lastSeq,
                        replayEpoch = cursor.replayEpoch,
                    ),
                    resultSerializer = SessionEventsSinceResult.serializer(),
                )

                eventDispatchMutex.withLock {
                    val effectiveEpoch = result.replayEpoch ?: result.epoch
                    val epochChanged = (cursor.replayEpoch != null && effectiveEpoch != cursor.replayEpoch) ||
                        (cursor.replayEpoch == null && processReplayEpoch != null && result.epoch != processReplayEpoch)
                    val hasGap = result.snapshotRequired || result.truncated || epochChanged

                    if (hasGap) {
                        replayHoldBuffers.remove(sessionId)
                        val evicted = cursorTracker.resetForGap(sessionId, effectiveEpoch)
                        evicted?.let { emitEvictedGap(it) }
                        val reason = when {
                            result.snapshotRequired -> "snapshot_required"
                            result.truncated -> "truncated"
                            else -> "epoch_changed"
                        }
                        _events.emit(
                            GatewayEvent.SessionReplayGap(
                                meta = EventMeta(
                                    sessionId = sessionId,
                                    seq = result.latestSeq,
                                    replayEpoch = effectiveEpoch,
                                ),
                                epoch = effectiveEpoch,
                                latestSeq = result.latestSeq,
                                reason = reason,
                            )
                        )
                    } else {
                        for (replayedEnv in result.events) {
                            dispatchReplayedOrBufferedLocked(replayedEnv, effectiveEpoch)
                        }
                        val parked = replayHoldBuffers.remove(sessionId)
                        if (parked != null) {
                            while (parked.isNotEmpty()) {
                                val liveEnv = parked.removeFirst()
                                dispatchReplayedOrBufferedLocked(liveEnv, liveEnv.replayEpoch ?: effectiveEpoch)
                            }
                        }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                eventDispatchMutex.withLock {
                    replayHoldBuffers.remove(sessionId)
                }
                throw e
            } catch (e: JsonRpcGatewayException) {
                eventDispatchMutex.withLock {
                    val parked = replayHoldBuffers.remove(sessionId)
                    if (e.isNotFound) {
                        cursorTracker.remove(sessionId)
                        replayProfileBySession.remove(sessionId)
                    } else {
                        _events.emit(
                            GatewayEvent.SessionReplayGap(
                                meta = EventMeta(
                                    sessionId = sessionId,
                                    seq = cursor.lastSeq,
                                    replayEpoch = processReplayEpoch ?: cursor.replayEpoch,
                                ),
                                epoch = processReplayEpoch ?: cursor.replayEpoch,
                                latestSeq = cursor.lastSeq,
                                reason = "replay_rpc_error",
                            )
                        )
                        if (parked != null) {
                            while (parked.isNotEmpty()) {
                                val liveEnv = parked.removeFirst()
                                dispatchReplayedOrBufferedLocked(liveEnv, liveEnv.replayEpoch ?: processReplayEpoch)
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                // Socket closed or timed out mid-replay; drain any buffered live frames and emit gap so coordinator can reconcile.
                eventDispatchMutex.withLock {
                    val parked = replayHoldBuffers.remove(sessionId)
                    _events.emit(
                        GatewayEvent.SessionReplayGap(
                            meta = EventMeta(
                                sessionId = sessionId,
                                seq = cursor.lastSeq,
                                replayEpoch = processReplayEpoch ?: cursor.replayEpoch,
                            ),
                            epoch = processReplayEpoch ?: cursor.replayEpoch,
                            latestSeq = cursor.lastSeq,
                            reason = "replay_transport_error",
                        )
                    )
                    if (parked != null) {
                        while (parked.isNotEmpty()) {
                            val liveEnv = parked.removeFirst()
                            dispatchReplayedOrBufferedLocked(liveEnv, liveEnv.replayEpoch ?: processReplayEpoch)
                        }
                    }
                }
            }
        }
    }

    private suspend fun dispatchReplayedOrBufferedLocked(
        envelope: RawEventEnvelope,
        fallbackEpoch: String?,
    ) {
        val decision = cursorTracker.evaluateAndAdvance(
            sessionId = envelope.sessionId,
            replayEpoch = envelope.replayEpoch ?: fallbackEpoch,
            seq = envelope.seq,
        )
        if (decision is ReplayCursorTracker.SeqDecision.Accept) {
            decision.evicted?.let { emitEvictedGap(it) }
            val decoded = GatewayEventDecoder.decode(envelope)
            if (decoded !is GatewayEvent.ProfilesActivity || activityDeduplicator.shouldEmit(decoded.payload)) {
                _events.emit(decoded)
            }
        }
    }

    private suspend fun emitEvictedGap(evicted: ReplayCursorTracker.EvictedCursor) {
        _events.emit(
            GatewayEvent.SessionReplayGap(
                meta = EventMeta(
                    sessionId = evicted.sessionId,
                    seq = evicted.cursor.lastSeq,
                    replayEpoch = evicted.cursor.replayEpoch,
                ),
                epoch = evicted.cursor.replayEpoch,
                latestSeq = evicted.cursor.lastSeq,
                reason = "lru_evicted",
            )
        )
    }

    private suspend fun clearReplayHolds() {
        eventDispatchMutex.withLock {
            replayHoldBuffers.clear()
        }
    }

    private fun haltOnAuthRevoked(rawReason: String) {
        processReplayEpoch = null
        activityDeduplicator.clear()
        _state.value = ConnectionState.AuthRevoked(SecretRedactor.redact(rawReason))
    }

    private fun disconnectInternal(resetState: Boolean) {
        connectionLoopJob?.cancel()
        connectionLoopJob = null
        activeChannel?.close(GatewayDisconnectedException("Client disconnected"))
        activeChannel = null
        activeSession?.close(1000, "client_disconnect")
        activeSession = null
        if (resetState) {
            _state.value = ConnectionState.Disconnected
        }
    }

    companion object {
        const val INBOUND_EVENT_BUFFER_CAPACITY = 512
        const val DEFAULT_CONNECT_TIMEOUT_MS = 15_000L
        private const val BASE_BACKOFF_MS = 1_000L
        private const val MAX_BACKOFF_MS = 30_000L
    }
}
