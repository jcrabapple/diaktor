package com.hermes.android.protocol.ws

import com.hermes.android.protocol.HermesJson
import com.hermes.android.protocol.model.EndpointDescriptor
import com.hermes.android.protocol.model.JsonRpcErrorCodes
import com.hermes.android.protocol.model.ProfilesActivityPayload
import com.hermes.android.protocol.model.ServerRequestPayload
import com.hermes.android.protocol.model.VoiceTranscriptRole
import com.hermes.android.protocol.security.SecretRedactor
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonElement

class BackpressureException(rawMessage: String) : IOException(SecretRedactor.redact(rawMessage))

class GatewayDisconnectedException(rawMessage: String, cause: Throwable? = null) :
    IOException(SecretRedactor.redact(rawMessage), cause)

class GatewayRpcTimeoutException(val method: String, val timeoutMs: Long) :
    IOException("JSON-RPC call '$method' timed out after ${timeoutMs}ms")

class GatewayHeartbeatTimeoutException(rawMessage: String) :
    IOException(SecretRedactor.redact(rawMessage))

data class ReplayCursor(
    val replayEpoch: String?,
    val lastSeq: Long,
)

sealed interface ConnectionState {
    data object Disconnected : ConnectionState
    data object ProbingEndpoints : ConnectionState
    data class Connecting(val endpoint: EndpointDescriptor, val attempt: Int) : ConnectionState
    data class Connected(
        val endpoint: EndpointDescriptor,
        val serverId: String,
        val replayEpoch: String? = null,
        val connectionGeneration: Long = 0L,
    ) : ConnectionState
    data class Reconnecting(
        val attempt: Int,
        val nextRetryMs: Long,
        val lastError: String? = null,
    ) : ConnectionState
    data class AuthRevoked(val reason: String) : ConnectionState
}

/**
 * Inbound server->client JSON-RPC request (`approval`, `clarify`, `sudo`, `secret`, `vault.*`)
 * with single-settlement guarantee (`AtomicBoolean`).
 */
class IncomingServerRequest internal constructor(
    val id: String,
    val method: String,
    val payload: ServerRequestPayload,
    val replayed: Boolean,
    private val backendCountsDeclinesProvider: () -> Boolean,
    private val sendResult: (JsonElement) -> Unit,
    private val sendError: (code: Int, message: String) -> Unit,
) {
    private val settled = AtomicBoolean(false)

    val isSettled: Boolean
        get() = settled.get()

    fun respond(result: JsonElement): Boolean {
        if (!settled.compareAndSet(false, true)) return false
        sendResult(result)
        return true
    }

    fun <R> respondTyped(serializer: KSerializer<R>, value: R): Boolean {
        val element = HermesJson.encodeToJsonElement(serializer, value)
        return respond(element)
    }

    fun fail(code: Int, message: String): Boolean {
        if (!settled.compareAndSet(false, true)) return false
        sendError(code, SecretRedactor.redact(message))
        return true
    }

    fun decline(message: String = "session not shown on this mobile window"): Boolean {
        if (!backendCountsDeclinesProvider()) return false
        if (!settled.compareAndSet(false, true)) return false
        sendError(JsonRpcErrorCodes.SESSION_NOT_SHOWN, SecretRedactor.redact(message))
        return true
    }
}

fun interface ServerRequestHandler {
    /**
     * Inspect [request]; return `true` if accepted (either settled synchronously or held open
     * for user UI interaction), or `false` to pass to the next handler / auto-reply `-32601`.
     */
    fun onServerRequest(request: IncomingServerRequest): Boolean
}

/**
 * Coalesces identical `profiles.activity` snapshots in memory so `1s` watcher ticks and prompt
 * hooks do not write unchanged rows to Room (`WAVE2_ANDROID_SPEC.md` §0.2 NB5).
 */
class ProfilesActivityDeduplicator {
    private val lastByProfile = ConcurrentHashMap<String, ProfilesActivityPayload>()

    fun shouldEmit(payload: ProfilesActivityPayload): Boolean {
        val previous = lastByProfile.put(payload.profile, payload)
        return previous != payload
    }

    fun clear() {
        lastByProfile.clear()
    }
}

/**
 * Generates and tracks `client_turn_id` values for `voice.transcript.append` (`WAVE2_ANDROID_SPEC.md` §0.2 NB6).
 *
 * Reuses an existing `client_turn_id` ONLY when retrying the exact unchanged `(sessionId, role, text)`
 * tuple; mints a fresh ID whenever any field changes so the server never silently deduplicates a distinct
 * spoken turn under a stale ID.
 */
class VoiceTurnRequestTracker(
    private val idFactory: () -> String = { "vturn-${UUID.randomUUID()}" },
) {
    private data class TurnSignature(
        val sessionId: String,
        val role: VoiceTranscriptRole,
        val text: String,
    )

    private data class ActiveTurn(
        val signature: TurnSignature,
        val clientTurnId: String,
    )

    @Volatile
    private var pendingTurn: ActiveTurn? = null

    @Synchronized
    fun turnIdFor(sessionId: String, role: VoiceTranscriptRole, text: String): String {
        val sig = TurnSignature(sessionId = sessionId, role = role, text = text)
        val current = pendingTurn
        if (current != null && current.signature == sig) {
            return current.clientTurnId
        }
        val fresh = idFactory()
        pendingTurn = ActiveTurn(signature = sig, clientTurnId = fresh)
        return fresh
    }

    @Synchronized
    fun acknowledge(clientTurnId: String) {
        if (pendingTurn?.clientTurnId == clientTurnId) {
            pendingTurn = null
        }
    }
}
