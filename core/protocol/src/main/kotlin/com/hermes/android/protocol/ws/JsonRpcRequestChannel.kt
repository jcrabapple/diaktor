package com.hermes.android.protocol.ws

import com.hermes.android.protocol.HermesJson
import com.hermes.android.protocol.model.ClientCapabilitiesParams
import com.hermes.android.protocol.model.ClientCapabilitiesResult
import com.hermes.android.protocol.model.ClientIdentity
import com.hermes.android.protocol.model.GatewayReadyPayload
import com.hermes.android.protocol.model.JsonRpcErrorCodes
import com.hermes.android.protocol.model.JsonRpcErrorPayload
import com.hermes.android.protocol.model.JsonRpcGatewayException
import com.hermes.android.protocol.model.JsonRpcRequest
import com.hermes.android.protocol.model.RawEventEnvelope
import com.hermes.android.protocol.model.ServerRequestDecoder
import com.hermes.android.protocol.security.SecretRedactor
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * Multiplexed JSON-RPC 2.0 channel over a single WebSocket connection (`WAVE2_ANDROID_SPEC.md` §3.3).
 *
 * Responsibilities:
 * - Sequential outbound queue (`capacity = 256`); fails fast with [BackpressureException] on overflow.
 * - Client request correlation (`"m1"`, `"m2"`, ...), per-method timeouts, and socket-drop cleanup.
 * - Exact inbound frame demux matching `apps/shared/src/json-rpc-channel.ts`:
 *   server->client requests (`-32601` / `-32603` fallbacks, single settlement), JSON-RPC responses
 *   (including `open_requests` re-delivery prior to caller resolution), uncorrelated errors, and
 *   `"method": "event"` notifications.
 * - Automatic `client.capabilities` advertisement on `gateway.ready` (`server_requests: true` +
 *   isolated `client` identity call).
 * - `gateway.ping` heartbeat (`20_000 ms` interval, `45_000 ms` deadline) with `any-inbound` liveness
 *   and one-shot Doze late-tick grace probe.
 */
class JsonRpcRequestChannel(
    parentScope: CoroutineScope,
    private val appVersion: String = "2.1",
    val outboundCapacity: Int = DEFAULT_OUTBOUND_CAPACITY,
    val heartbeatIntervalMs: Long = DEFAULT_HEARTBEAT_INTERVAL_MS,
    val heartbeatDeadlineMs: Long = DEFAULT_HEARTBEAT_DEADLINE_MS,
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val serverRequestHandlers: List<ServerRequestHandler> = emptyList(),
    private val onRawEvent: suspend (RawEventEnvelope) -> Unit = {},
    private val onUncorrelatedError: (JsonRpcGatewayException) -> Unit = {},
    private val onParseError: (String) -> Unit = {},
    private val onHeartbeatTimeout: (GatewayHeartbeatTimeoutException) -> Unit = {},
) {
    private val channelJob = SupervisorJob(parentScope.coroutineContext[Job])
    private val channelScope = CoroutineScope(parentScope.coroutineContext + channelJob)

    private val outboundChannel = Channel<String>(capacity = outboundCapacity)
    val outboundFrames: ReceiveChannel<String>
        get() = outboundChannel

    private val requestIdCounter = AtomicLong(0L)
    private val heartbeatSeqCounter = AtomicLong(0L)
    private val pendingCalls = ConcurrentHashMap<String, CompletableDeferred<JsonElement>>()
    private val dynamicHandlers = CopyOnWriteArrayList<ServerRequestHandler>(serverRequestHandlers)

    private val outstandingPings = LinkedHashSet<String>()
    private val lastInboundAtMs = AtomicLong(clockMs())
    private val closed = AtomicBoolean(false)
    private val capabilitiesAnnounced = AtomicBoolean(false)

    @Volatile
    var backendCountsDeclines: Boolean = false
        private set

    @Volatile
    var backendClarifyBatch: Boolean = false
        private set

    @Volatile
    var backendClientActivity: Boolean = false
        private set

    private var heartbeatJob: Job? = null

    fun addServerRequestHandler(handler: ServerRequestHandler) {
        dynamicHandlers.add(handler)
    }

    fun removeServerRequestHandler(handler: ServerRequestHandler) {
        dynamicHandlers.remove(handler)
    }

    fun enqueueRawFrame(frameJson: String) {
        if (closed.get()) {
            throw GatewayDisconnectedException("JSON-RPC channel is closed")
        }
        val result = outboundChannel.trySend(frameJson)
        if (result.isFailure) {
            if (closed.get() || result.isClosed) {
                throw GatewayDisconnectedException("JSON-RPC outbound channel closed")
            }
            throw BackpressureException("Outbound WebSocket queue full (capacity=$outboundCapacity)")
        }
    }

    suspend fun <P, R> request(
        method: String,
        paramsSerializer: KSerializer<P>,
        params: P,
        resultSerializer: KSerializer<R>,
        timeoutMs: Long = defaultTimeoutForMethod(method),
    ): R {
        val rawElement = requestRaw(
            method = method,
            params = HermesJson.encodeToJsonElement(paramsSerializer, params),
            timeoutMs = timeoutMs,
        )
        return HermesJson.decodeFromJsonElement(resultSerializer, rawElement)
    }

    suspend fun requestRaw(
        method: String,
        params: JsonElement = JsonObject(emptyMap()),
        timeoutMs: Long = defaultTimeoutForMethod(method),
    ): JsonElement {
        if (closed.get()) {
            throw GatewayDisconnectedException("Cannot send '$method': WebSocket is disconnected")
        }
        val id = "m${requestIdCounter.incrementAndGet()}"
        val deferred = CompletableDeferred<JsonElement>()
        pendingCalls[id] = deferred

        val requestFrame = JsonRpcRequest(
            id = JsonPrimitive(id),
            method = method,
            params = params,
        )
        val encoded = HermesJson.encodeToString(
            JsonRpcRequest.serializer(JsonElement.serializer()),
            requestFrame,
        )

        try {
            enqueueRawFrame(encoded)
        } catch (t: Throwable) {
            pendingCalls.remove(id)
            throw t
        }

        return try {
            withTimeout(timeoutMs) {
                deferred.await()
            }
        } catch (_: TimeoutCancellationException) {
            pendingCalls.remove(id)
            throw GatewayRpcTimeoutException(method, timeoutMs)
        } catch (t: Throwable) {
            pendingCalls.remove(id)
            throw t
        }
    }

    suspend fun handleFrame(rawText: String) {
        val rootElement = try {
            HermesJson.parseToJsonElement(rawText)
        } catch (_: Exception) {
            onParseError(SecretRedactor.redact(rawText.take(256)))
            return
        }
        val obj = rootElement as? JsonObject
        if (obj == null) {
            onParseError("Non-object JSON-RPC frame ignored")
            return
        }

        lastInboundAtMs.set(clockMs())

        val idElement = obj["id"]
        val method = (obj["method"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

        // 1. Server -> Client Request (`id` is String AND `method` is String AND `method != "event"`)
        if (idElement is JsonPrimitive && idElement.isString && !method.isNullOrEmpty() && method != "event") {
            val paramsObj = (obj["params"] as? JsonObject) ?: JsonObject(emptyMap())
            deliverServerRequest(
                id = idElement.content,
                method = method,
                params = paramsObj,
                replayed = false,
            )
            return
        }

        // 2. JSON-RPC Response (`id != null`)
        if (idElement != null && idElement !is JsonNull) {
            val idKey = (idElement as? JsonPrimitive)?.contentOrNull ?: idElement.toString()
            settleResponse(idKey, obj)
            return
        }

        // 3. Uncorrelated Error (`error != null` without `id`)
        val errorObj = obj["error"] as? JsonObject
        if (errorObj != null) {
            val decodedErr = try {
                HermesJson.decodeFromJsonElement(JsonRpcErrorPayload.serializer(), errorObj)
            } catch (_: Exception) {
                JsonRpcErrorPayload(code = JsonRpcErrorCodes.PARSE_ERROR, message = "Malformed JSON-RPC error frame")
            }
            onUncorrelatedError(JsonRpcGatewayException.fromPayload(decodedErr))
            return
        }

        // 4. Notification Event (`method == "event"`)
        if (method == "event") {
            val paramsObj = obj["params"] as? JsonObject ?: return
            val envelope = try {
                HermesJson.decodeFromJsonElement(RawEventEnvelope.serializer(), paramsObj)
            } catch (_: Exception) {
                return
            }
            if (envelope.type.isEmpty()) return

            if (envelope.type == "gateway.ready") {
                val readyPayload = try {
                    HermesJson.decodeFromJsonElement(GatewayReadyPayload.serializer(), envelope.payload)
                } catch (_: Exception) {
                    null
                }
                advertiseCapabilities()
                if (readyPayload?.heartbeat != false) {
                    startHeartbeat()
                }
            }

            onRawEvent(envelope)
        }
    }

    fun startHeartbeat() {
        stopHeartbeat()
        if (heartbeatIntervalMs <= 0L || heartbeatDeadlineMs <= 0L || closed.get()) return
        lastInboundAtMs.set(clockMs())

        heartbeatJob = channelScope.launch {
            var lastPingAt = 0L
            var lastTickAt = clockMs()
            var previousTickLate = false
            var graceProbeSent = false

            while (isActive && !closed.get()) {
                delay(heartbeatIntervalMs)
                if (closed.get()) break

                val now = clockMs()
                val late = (now - lastTickAt) >= heartbeatIntervalMs * LATE_TICK_INTERVALS
                val stalled = late && !previousTickLate
                lastTickAt = now
                previousTickLate = late

                val lastLive = lastInboundAtMs.get()
                val unanswered = lastPingAt > lastLive
                if (!unanswered) {
                    graceProbeSent = false
                }

                if (unanswered && (now - lastLive) >= heartbeatDeadlineMs) {
                    if (!stalled || graceProbeSent) {
                        onHeartbeatTimeout(
                            GatewayHeartbeatTimeoutException(
                                "WebSocket heartbeat acknowledgement timed out after ${now - lastLive}ms"
                            )
                        )
                        return@launch
                    }
                    graceProbeSent = true
                }

                val pingId = "heartbeat-${heartbeatSeqCounter.incrementAndGet()}"
                synchronized(outstandingPings) {
                    outstandingPings.add(pingId)
                    if (outstandingPings.size > MAX_OUTSTANDING_PINGS) {
                        val iter = outstandingPings.iterator()
                        if (iter.hasNext()) {
                            iter.next()
                            iter.remove()
                        }
                    }
                }
                lastPingAt = now
                val pingFrame = """{"jsonrpc":"2.0","id":"$pingId","method":"gateway.ping","params":{}}"""
                if (outboundChannel.trySend(pingFrame).isFailure) {
                    onHeartbeatTimeout(
                        GatewayHeartbeatTimeoutException("WebSocket outbound queue unavailable for gateway.ping")
                    )
                    return@launch
                }
            }
        }
    }

    fun stopHeartbeat() {
        heartbeatJob?.cancel()
        heartbeatJob = null
        synchronized(outstandingPings) {
            outstandingPings.clear()
        }
    }

    fun close(cause: Throwable = GatewayDisconnectedException("WebSocket disconnected")) {
        if (!closed.compareAndSet(false, true)) return
        stopHeartbeat()
        outboundChannel.close()
        val disconnectErr = cause as? GatewayDisconnectedException
            ?: GatewayDisconnectedException(cause.message ?: "WebSocket disconnected", cause)
        val keys = pendingCalls.keys.toList()
        for (key in keys) {
            pendingCalls.remove(key)?.completeExceptionally(disconnectErr)
        }
        channelScope.cancel()
    }

    private fun advertiseCapabilities() {
        if (!capabilitiesAnnounced.compareAndSet(false, true)) return

        channelScope.launch {
            try {
                val res = request(
                    method = "client.capabilities",
                    paramsSerializer = ClientCapabilitiesParams.serializer(),
                    params = ClientCapabilitiesParams(serverRequests = true),
                    resultSerializer = ClientCapabilitiesResult.serializer(),
                    timeoutMs = 15_000L,
                )
                backendCountsDeclines = res.declinesNotShown
                backendClarifyBatch = res.canonicalClarifyBatch
                backendClientActivity = res.clientActivity
            } catch (_: Exception) {
                // Older backends answering -32601 or closing during handshake are tolerated cleanly.
            }

            try {
                requestRaw(
                    method = "client.capabilities",
                    params = HermesJson.encodeToJsonElement(
                        ClientCapabilitiesParams.serializer(),
                        ClientCapabilitiesParams(
                            client = ClientIdentity(
                                name = "hermes-android",
                                version = appVersion,
                                kind = "mobile",
                            )
                        ),
                    ),
                    timeoutMs = 15_000L,
                )
            } catch (_: Exception) {
                // Separate call so an older backend refusing `client` never drops `server_requests: true`.
            }
        }
    }

    private fun settleResponse(idKey: String, frame: JsonObject) {
        val wasPing = synchronized(outstandingPings) {
            outstandingPings.remove(idKey)
        }
        if (wasPing) {
            lastInboundAtMs.set(clockMs())
            return
        }

        val deferred = pendingCalls.remove(idKey) ?: return
        lastInboundAtMs.set(clockMs())

        val errorObj = frame["error"] as? JsonObject
        if (errorObj != null) {
            val payload = try {
                HermesJson.decodeFromJsonElement(JsonRpcErrorPayload.serializer(), errorObj)
            } catch (_: Exception) {
                JsonRpcErrorPayload(code = JsonRpcErrorCodes.INTERNAL_ERROR, message = "Malformed RPC error payload")
            }
            deferred.completeExceptionally(JsonRpcGatewayException.fromPayload(payload))
            return
        }

        val resultElement = frame["result"] ?: JsonNull
        deliverOpenRequestsIfPresent(resultElement)
        deferred.complete(resultElement)
    }

    private fun deliverOpenRequestsIfPresent(resultElement: JsonElement) {
        val obj = resultElement as? JsonObject ?: return
        val openArray = obj["open_requests"] as? JsonArray ?: return
        for (item in openArray) {
            val entryObj = item as? JsonObject ?: continue
            val reqId = (entryObj["id"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull ?: continue
            val reqMethod = (entryObj["method"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull ?: continue
            val reqParams = (entryObj["params"] as? JsonObject) ?: JsonObject(emptyMap())
            deliverServerRequest(
                id = reqId,
                method = reqMethod,
                params = reqParams,
                replayed = true,
            )
        }
    }

    private fun deliverServerRequest(
        id: String,
        method: String,
        params: JsonObject,
        replayed: Boolean,
    ) {
        val decodedPayload = ServerRequestDecoder.decode(method, params)
        val incoming = IncomingServerRequest(
            id = id,
            method = method,
            payload = decodedPayload,
            replayed = replayed,
            backendCountsDeclinesProvider = { backendCountsDeclines },
            sendResult = { resultJson ->
                val responseObj = buildJsonObject {
                    put("jsonrpc", "2.0")
                    put("id", id)
                    put("result", resultJson)
                }
                try {
                    enqueueRawFrame(HermesJson.encodeToString(JsonObject.serializer(), responseObj))
                } catch (_: Exception) {
                    // Connection already gone; server withdraws/replays on next attach.
                }
            },
            sendError = { code, message ->
                val responseObj = buildJsonObject {
                    put("jsonrpc", "2.0")
                    put("id", id)
                    put(
                        "error",
                        buildJsonObject {
                            put("code", code)
                            put("message", message)
                        }
                    )
                }
                try {
                    enqueueRawFrame(HermesJson.encodeToString(JsonObject.serializer(), responseObj))
                } catch (_: Exception) {
                    // Connection already gone.
                }
            },
        )

        for (handler in dynamicHandlers) {
            val accepted = try {
                handler.onServerRequest(incoming)
            } catch (_: Throwable) {
                incoming.fail(JsonRpcErrorCodes.INTERNAL_ERROR, "server request handler crashed: $method")
                return
            }
            if (accepted) {
                return
            }
        }

        incoming.fail(JsonRpcErrorCodes.METHOD_NOT_FOUND, "no handler for server request: $method")
    }

    companion object {
        const val DEFAULT_OUTBOUND_CAPACITY = 256
        const val DEFAULT_CALL_TIMEOUT_MS = 120_000L
        const val APPROVAL_RESPOND_TIMEOUT_MS = 300_000L
        const val SESSION_EVENTS_SINCE_TIMEOUT_MS = 10_000L
        const val DEFAULT_HEARTBEAT_INTERVAL_MS = 20_000L
        const val DEFAULT_HEARTBEAT_DEADLINE_MS = 45_000L
        private const val LATE_TICK_INTERVALS = 2L
        private const val MAX_OUTSTANDING_PINGS = 8

        fun defaultTimeoutForMethod(method: String): Long = when (method) {
            "approval.respond" -> APPROVAL_RESPOND_TIMEOUT_MS
            "session.events.since" -> SESSION_EVENTS_SINCE_TIMEOUT_MS
            else -> DEFAULT_CALL_TIMEOUT_MS
        }
    }
}
