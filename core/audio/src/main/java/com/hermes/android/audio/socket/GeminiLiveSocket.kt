package com.hermes.android.audio.socket

import com.hermes.android.audio.wire.GeminiLiveClientMessage
import com.hermes.android.audio.wire.GeminiLiveEvent
import com.hermes.android.audio.wire.GeminiLiveFunctionResponse
import com.hermes.android.audio.wire.GeminiLiveWireCodec
import com.hermes.android.protocol.model.GeminiLiveTokenResponse
import com.hermes.android.protocol.security.SecretRedactor
import com.hermes.android.protocol.security.SecurityPolicyException
import java.io.IOException
import java.time.Instant
import java.util.Base64
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString

fun interface GeminiLiveTokenProvider {
    suspend fun mintToken(resumptionHandle: String?, voice: String?): GeminiLiveTokenResponse
}

sealed interface GeminiLiveCloseSignal {
    data class RemoteClosed(val code: Int, val reason: String) : GeminiLiveCloseSignal
    data class Failure(val message: String, val httpStatusCode: Int? = null) : GeminiLiveCloseSignal
}

interface GeminiLiveTransportSession {
    val inboundFrames: Channel<String>
    val closeSignal: CompletableDeferred<GeminiLiveCloseSignal>
    fun sendText(text: String): Boolean
    fun close(code: Int = 1000, reason: String = "client_close")
}

fun interface GeminiLiveWebSocketTransport {
    suspend fun open(
        wsUrl: String,
        ephemeralToken: CharArray,
        connectTimeoutMs: Long,
    ): GeminiLiveTransportSession
}

/**
 * Default OkHttp transport for Google Gemini Live `BidiGenerateContentConstrained`.
 *
 * Security invariants:
 * - Authenticates strictly via `Authorization: Token <ephemeral_token>` HTTP header (never query params).
 * - Disables redirects (`followRedirects(false)`, `followSslRedirects(false)`).
 * - Zeroes the `ephemeralToken` [CharArray] immediately after building the handshake request.
 * - Accepts both text and UTF-8 binary WebSocket frames (Gemini Live sends JSON over binary frames).
 */
class OkHttpGeminiLiveTransport(
    private val allowLoopbackCleartextForTest: Boolean = false,
) : GeminiLiveWebSocketTransport {
    override suspend fun open(
        wsUrl: String,
        ephemeralToken: CharArray,
        connectTimeoutMs: Long,
    ): GeminiLiveTransportSession {
        val cleanedUrl = wsUrl.trim()
        val httpEquivalent = when {
            cleanedUrl.startsWith("wss://", ignoreCase = true) -> "https://" + cleanedUrl.substring(6)
            cleanedUrl.startsWith("ws://", ignoreCase = true) -> {
                if (!allowLoopbackCleartextForTest) {
                    ephemeralToken.fill('\u0000')
                    throw SecurityPolicyException("Cleartext ws:// is prohibited for Gemini Live")
                }
                "http://" + cleanedUrl.substring(5)
            }
            else -> {
                ephemeralToken.fill('\u0000')
                throw SecurityPolicyException("Gemini Live URL must use wss://")
            }
        }
        val parsed = httpEquivalent.toHttpUrlOrNull() ?: run {
            ephemeralToken.fill('\u0000')
            throw SecurityPolicyException("Malformed Gemini Live WebSocket URL")
        }
        if (parsed.query != null) {
            ephemeralToken.fill('\u0000')
            throw SecurityPolicyException("Gemini Live WebSocket URL must not carry query parameters")
        }
        if (cleanedUrl.startsWith("ws://", ignoreCase = true) &&
            parsed.host !in setOf("127.0.0.1", "localhost", "::1")
        ) {
            ephemeralToken.fill('\u0000')
            throw SecurityPolicyException("Cleartext ws:// test override is restricted to loopback")
        }

        val okHttp = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(connectTimeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(0L, TimeUnit.MILLISECONDS)
            .writeTimeout(15_000L, TimeUnit.MILLISECONDS)
            .pingInterval(20_000L, TimeUnit.MILLISECONDS)
            .build()

        val request = try {
            val headerValue = "Token ${String(ephemeralToken)}"
            Request.Builder()
                .url(parsed)
                .header("Authorization", headerValue)
                .build()
        } finally {
            ephemeralToken.fill('\u0000')
        }

        val openSignal = CompletableDeferred<Unit>()
        val inbound = Channel<String>(capacity = INBOUND_FRAME_CAPACITY)
        val closeDeferred = CompletableDeferred<GeminiLiveCloseSignal>()

        val ws = okHttp.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    openSignal.complete(Unit)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (inbound.trySend(text).isFailure) {
                        // P1-5: Never silently drop control/resumption frames — force clean teardown/reconnect.
                        inbound.close()
                        closeDeferred.complete(GeminiLiveCloseSignal.Failure("Inbound frame buffer overflow", null))
                        runCatching { webSocket.close(1011, "backpressure") }
                    }
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    if (inbound.trySend(bytes.utf8()).isFailure) {
                        inbound.close()
                        closeDeferred.complete(GeminiLiveCloseSignal.Failure("Inbound frame buffer overflow", null))
                        runCatching { webSocket.close(1011, "backpressure") }
                    }
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(code, null)
                    inbound.close()
                    closeDeferred.complete(
                        GeminiLiveCloseSignal.RemoteClosed(code, SecretRedactor.redact(reason))
                    )
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    inbound.close()
                    closeDeferred.complete(
                        GeminiLiveCloseSignal.RemoteClosed(code, SecretRedactor.redact(reason))
                    )
                    okHttp.connectionPool.evictAll()
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    val safeMsg = SecretRedactor.redact(t.message ?: "Gemini Live transport failure")
                    inbound.close()
                    if (!openSignal.isCompleted) {
                        openSignal.completeExceptionally(IOException(safeMsg, t))
                    }
                    closeDeferred.complete(GeminiLiveCloseSignal.Failure(safeMsg, response?.code))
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

        return object : GeminiLiveTransportSession {
            override val inboundFrames: Channel<String> = inbound
            override val closeSignal: CompletableDeferred<GeminiLiveCloseSignal> = closeDeferred

            override fun sendText(text: String): Boolean = ws.send(text)

            override fun close(code: Int, reason: String) {
                ws.close(code, reason)
                inbound.close()
            }
        }
    }

    companion object {
        private const val INBOUND_FRAME_CAPACITY = 512
    }
}

sealed interface GeminiLiveSocketState {
    data object Idle : GeminiLiveSocketState
    data object MintingToken : GeminiLiveSocketState
    data object Connecting : GeminiLiveSocketState
    data object SetupPending : GeminiLiveSocketState
    data class Ready(
        val model: String,
        val voice: String,
        val expiresAt: String,
        val rotationCount: Int = 0,
    ) : GeminiLiveSocketState
    data class Rotating(val reason: String) : GeminiLiveSocketState
    data class Disconnected(val reason: String? = null) : GeminiLiveSocketState
}

/**
 * Manages a full-duplex Gemini Live WebSocket session with ephemeral token minting,
 * `Authorization: Token <ephemeral>` handshake, `sessionResumption` tracking, automatic
 * `goAway` + pre-30m `expireTime` token rotation, and non-logging token hygiene.
 */
class GeminiLiveSocket(
    private val scope: CoroutineScope,
    private val tokenProvider: GeminiLiveTokenProvider,
    private val transport: GeminiLiveWebSocketTransport = OkHttpGeminiLiveTransport(),
    private val connectTimeoutMs: Long = DEFAULT_CONNECT_TIMEOUT_MS,
    private val setupTimeoutMs: Long = DEFAULT_SETUP_TIMEOUT_MS,
    private val proactiveRotateLeadMs: Long = DEFAULT_PROACTIVE_ROTATE_LEAD_MS,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    private val _state = MutableStateFlow<GeminiLiveSocketState>(GeminiLiveSocketState.Idle)
    val state: StateFlow<GeminiLiveSocketState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<GeminiLiveEvent>(
        replay = 0,
        extraBufferCapacity = EVENT_BUFFER_CAPACITY,
        onBufferOverflow = BufferOverflow.SUSPEND,
    )
    val events: Flow<GeminiLiveEvent> = _events.asSharedFlow()

    private val lifecycleMutex = Mutex()
    private val closedByClient = AtomicBoolean(false)

    @Volatile
    private var activeSession: GeminiLiveTransportSession? = null

    @Volatile
    private var activeReaderJob: Job? = null

    @Volatile
    private var activeMonitorJob: Job? = null

    @Volatile
    private var proactiveRotateJob: Job? = null

    @Volatile
    private var activeVoice: String? = null

    @Volatile
    private var latestResumptionHandle: String? = null

    @Volatile
    private var rotationCount: Int = 0

    @Volatile
    private var sessionJob: Job? = null

    fun currentResumptionHandle(): String? = latestResumptionHandle

    suspend fun connect(voice: String? = null, initialResumptionHandle: String? = null) {
        lifecycleMutex.withLock {
            closeActiveLocked(emitDisconnected = false, reason = null)
            closedByClient.set(false)
            activeVoice = voice
            latestResumptionHandle = initialResumptionHandle?.takeIf { it.isNotBlank() }
            rotationCount = 0
            sessionJob = SupervisorJob(scope.coroutineContext[Job])

            try {
                openAndSetupLocked(
                    resumptionHandle = latestResumptionHandle,
                    voice = activeVoice,
                    isRotation = false,
                    rotationReason = null,
                )
            } catch (t: Throwable) {
                val safeMsg = SecretRedactor.redact(t.message ?: "Gemini Live connect failed")
                closeActiveLocked(emitDisconnected = true, reason = safeMsg)
                throw IOException(safeMsg, t)
            }
        }
    }

    suspend fun disconnect(reason: String = "client_disconnect") {
        lifecycleMutex.withLock {
            closedByClient.set(true)
            closeActiveLocked(emitDisconnected = true, reason = SecretRedactor.redact(reason))
        }
    }

    /**
     * Rotates the live Gemini session using the latest `sessionResumptionUpdate` handle and a
     * freshly minted ephemeral token, swapping sockets seamlessly without tearing down audio state.
     */
    suspend fun rotate(reason: String = "manual") {
        lifecycleMutex.withLock {
            if (closedByClient.get()) return
            if (_state.value is GeminiLiveSocketState.Idle || _state.value is GeminiLiveSocketState.Disconnected) {
                return
            }
            val oldSession = activeSession
            val oldReader = activeReaderJob
            val oldMonitor = activeMonitorJob
            proactiveRotateJob?.cancel()
            proactiveRotateJob = null

            _state.value = GeminiLiveSocketState.Rotating(SecretRedactor.redact(reason))
            try {
                rotationCount += 1
                openAndSetupLocked(
                    resumptionHandle = latestResumptionHandle,
                    voice = activeVoice,
                    isRotation = true,
                    rotationReason = reason,
                    onBeforePublishReady = {
                        oldMonitor?.cancel()
                        oldReader?.cancel()
                        oldSession?.close(1000, "rotated")
                    },
                )
            } catch (t: Throwable) {
                val safeMsg = SecretRedactor.redact(t.message ?: "Gemini Live rotation failed")
                oldMonitor?.cancel()
                oldReader?.cancel()
                oldSession?.close(1001, "rotation_failed")
                closeActiveLocked(emitDisconnected = true, reason = safeMsg)
            }
        }
    }

    fun sendPcmAudio(pcm16kBytes: ByteArray): Boolean {
        val session = activeSession ?: return false
        if (pcm16kBytes.isEmpty()) return true
        val encoded = Base64.getEncoder().encodeToString(pcm16kBytes)
        val frame = GeminiLiveWireCodec.encodeClientMessage(GeminiLiveClientMessage.audioChunk(encoded))
        return session.sendText(frame)
    }

    fun sendAudioStreamEnd(): Boolean {
        val session = activeSession ?: return false
        val frame = GeminiLiveWireCodec.encodeClientMessage(GeminiLiveClientMessage.audioStreamEnd())
        return session.sendText(frame)
    }

    fun sendToolResponse(responses: List<GeminiLiveFunctionResponse>): Boolean {
        val session = activeSession ?: return false
        if (responses.isEmpty()) return true
        val frame = GeminiLiveWireCodec.encodeClientMessage(GeminiLiveClientMessage.toolResponse(responses))
        return session.sendText(frame)
    }

    fun sendClientText(text: String, turnComplete: Boolean = true): Boolean {
        val session = activeSession ?: return false
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return false
        val frame = GeminiLiveWireCodec.encodeClientMessage(
            GeminiLiveClientMessage.clientText(cleaned, turnComplete = turnComplete)
        )
        return session.sendText(frame)
    }

    private suspend fun openAndSetupLocked(
        resumptionHandle: String?,
        voice: String?,
        isRotation: Boolean,
        rotationReason: String?,
        onBeforePublishReady: (() -> Unit)? = null,
    ) {
        if (!isRotation) {
            _state.value = GeminiLiveSocketState.MintingToken
        }
        val tokenResp = tokenProvider.mintToken(resumptionHandle = resumptionHandle, voice = voice)
        val tokenChars = tokenResp.token.toCharArray()
        if (tokenChars.isEmpty()) {
            throw IOException("Server returned empty Gemini Live ephemeral token")
        }

        if (!isRotation) {
            _state.value = GeminiLiveSocketState.Connecting
        }

        val wsSession = try {
            transport.open(
                wsUrl = tokenResp.wsUrl,
                ephemeralToken = tokenChars,
                connectTimeoutMs = connectTimeoutMs,
            )
        } finally {
            // Double-guarantee zeroization even if a custom test transport did not wipe it.
            tokenChars.fill('\u0000')
        }

        if (!isRotation) {
            _state.value = GeminiLiveSocketState.SetupPending
        }

        val setupFrame = GeminiLiveWireCodec.encodeClientMessage(
            GeminiLiveClientMessage.setup(
                model = tokenResp.model,
                resumptionHandle = resumptionHandle,
            )
        )
        if (!wsSession.sendText(setupFrame)) {
            wsSession.close(1011, "setup_send_failed")
            throw IOException("Failed to transmit Gemini Live setup frame")
        }

        val setupAck = CompletableDeferred<Unit>()
        val parent = sessionJob ?: SupervisorJob(scope.coroutineContext[Job]).also { sessionJob = it }
        val connectionScope = CoroutineScope(scope.coroutineContext + parent)

        val readerJob = connectionScope.launch {
            for (rawFrame in wsSession.inboundFrames) {
                val decodedEvents = GeminiLiveWireCodec.decodeServerEvents(rawFrame)
                for (event in decodedEvents) {
                    if (event is GeminiLiveEvent.SetupComplete && !setupAck.isCompleted) {
                        setupAck.complete(Unit)
                    }
                    if (event is GeminiLiveEvent.SessionResumptionUpdate && event.resumable && !event.newHandle.isNullOrBlank()) {
                        latestResumptionHandle = event.newHandle
                    }
                    _events.emit(event)
                    if (event is GeminiLiveEvent.GoAway && !closedByClient.get()) {
                        scope.launch {
                            rotate(reason = "go_away")
                        }
                    }
                }
            }
            if (!setupAck.isCompleted) {
                setupAck.completeExceptionally(IOException("Gemini Live socket closed before setupComplete"))
            }
        }

        try {
            withTimeout(setupTimeoutMs) {
                setupAck.await()
            }
        } catch (t: Throwable) {
            readerJob.cancel()
            wsSession.close(1001, "setup_timeout")
            throw t
        }

        activeSession = wsSession
        activeReaderJob = readerJob
        onBeforePublishReady?.invoke()
        _state.value = GeminiLiveSocketState.Ready(
            model = tokenResp.model,
            voice = tokenResp.voice,
            expiresAt = tokenResp.expiresAt,
            rotationCount = rotationCount,
        )

        activeMonitorJob = connectionScope.launch {
            val closeSignal = wsSession.closeSignal.await()
            // Ignore close signals from an already-swapped previous socket during rotation.
            if (activeSession === wsSession && !closedByClient.get()) {
                val reason = when (closeSignal) {
                    is GeminiLiveCloseSignal.RemoteClosed -> "remote_close_${closeSignal.code}:${closeSignal.reason}"
                    is GeminiLiveCloseSignal.Failure -> closeSignal.message
                }
                lifecycleMutex.withLock {
                    if (activeSession === wsSession && !closedByClient.get()) {
                        closeActiveLocked(emitDisconnected = true, reason = SecretRedactor.redact(reason))
                    }
                }
            }
        }

        scheduleProactiveRotation(tokenResp.expiresAt, connectionScope)
    }

    private fun scheduleProactiveRotation(expiresAtIso: String, connectionScope: CoroutineScope) {
        proactiveRotateJob?.cancel()
        val expiresMs = runCatching { Instant.parse(expiresAtIso).toEpochMilli() }.getOrNull() ?: return
        val delayMs = (expiresMs - clockMs() - proactiveRotateLeadMs).coerceAtLeast(MIN_ROTATE_DELAY_MS)
        proactiveRotateJob = connectionScope.launch {
            delay(delayMs)
            if (!closedByClient.get()) {
                // Dispatch on outer scope so rotate() cancelling proactiveRotateJob never self-cancels.
                scope.launch {
                    rotate(reason = "pre_expiry")
                }
            }
        }
    }

    private fun closeActiveLocked(emitDisconnected: Boolean, reason: String?) {
        proactiveRotateJob?.cancel()
        proactiveRotateJob = null
        activeMonitorJob?.cancel()
        activeMonitorJob = null
        activeReaderJob?.cancel()
        activeReaderJob = null
        activeSession?.close(1000, reason ?: "client_close")
        activeSession = null
        sessionJob?.cancel()
        sessionJob = null
        if (emitDisconnected) {
            _state.value = GeminiLiveSocketState.Disconnected(reason)
        }
    }

    companion object {
        const val DEFAULT_CONNECT_TIMEOUT_MS = 15_000L
        const val DEFAULT_SETUP_TIMEOUT_MS = 15_000L
        const val DEFAULT_PROACTIVE_ROTATE_LEAD_MS = 120_000L
        private const val MIN_ROTATE_DELAY_MS = 100L
        private const val EVENT_BUFFER_CAPACITY = 256
    }
}
