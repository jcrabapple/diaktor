package com.hermes.android.wear.voice

import com.hermes.android.audio.chained.SpokenApprovalDecision
import com.hermes.android.audio.chained.parseSpokenApproval
import com.hermes.android.protocol.model.ApprovalClientResponse
import com.hermes.android.protocol.model.ApprovalRespondParams
import com.hermes.android.protocol.model.GatewayEvent
import com.hermes.android.protocol.model.ServerRequestPayload
import com.hermes.android.protocol.ws.IncomingServerRequest
import com.hermes.android.protocol.ws.JsonRpcGatewayClient
import com.hermes.android.protocol.ws.ServerRequestHandler
import com.hermes.android.wear.data.WearVoiceProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class WearPendingApproval(
    val rpcId: String?,
    val requestId: String,
    val sessionId: String,
    val profile: WearVoiceProfile,
    val toolName: String,
    val commandOrSummary: String,
    val choices: List<String>,
    val executionGeneration: Int? = null,
)

/**
 * Coordinates Lane A tool/exec approvals and Lane B secret / clarify deferral on Wear OS
 * (`WAVE8_WEAR_SPEC.md` §5.2 `D13`, `REDCHECK-W6`).
 *
 * Security invariants:
 * - Watch UI settles `"once"` / `"allow_once"` or `"deny"` ONLY — never `"always"`.
 * - Spoken approval (`"allow once"`, `"yes"`, `"deny"`, `"no"`) is strictly refused when the
 *   watch lockscreen/keyguard is locked (`isDeviceLockedProvider() == true`).
 * - Lane B secrets (`sudo`, `secret`, `vault.*`) immediately trigger `enterPrivacyCurtain()`
 *   (muting mic & discarding buffered STT frames) and `request.decline(...)` (`4404`
 *   `SESSION_NOT_SHOWN`) without ever displaying or echoing secret prompts/values.
 */
class WearApprovalCoordinator(
    private val scope: CoroutineScope,
    private val gatewayClient: JsonRpcGatewayClient,
    private val activeProfileProvider: () -> WearVoiceProfile,
    private val activeSessionIdsProvider: () -> Set<String> = { emptySet() },
    private val isDeviceLockedProvider: () -> Boolean = { true },
    private val onEnterPrivacyCurtain: () -> Unit = {},
    private val onApprovalArrived: () -> Unit = {},
) : ServerRequestHandler {

    private val lock = Any()
    private val openIncomingByRequestId = LinkedHashMap<String, IncomingServerRequest>()
    private val openIncomingByRpcId = LinkedHashMap<String, String>()

    private val _pendingApproval = MutableStateFlow<WearPendingApproval?>(null)
    val pendingApproval: StateFlow<WearPendingApproval?> = _pendingApproval.asStateFlow()

    private val _deferredBannerMessage = MutableStateFlow<String?>(null)
    val deferredBannerMessage: StateFlow<String?> = _deferredBannerMessage.asStateFlow()

    fun attach() {
        gatewayClient.registerServerRequestHandler(this)
        scope.launch {
            gatewayClient.events.collect(::onGatewayEvent)
        }
    }

    fun detach() {
        gatewayClient.unregisterServerRequestHandler(this)
    }

    fun clearDeferredBanner() {
        _deferredBannerMessage.value = null
    }

    override fun onServerRequest(request: IncomingServerRequest): Boolean {
        val payload = request.payload
        if (payload.isLaneBSecret || isSecretMethodName(request.method)) {
            onEnterPrivacyCurtain()
            request.decline(SECRET_DEFERRED_REASON)
            _deferredBannerMessage.value = BANNER_SECRET_REQUIRED
            return true
        }

        return when (payload) {
            is ServerRequestPayload.Clarify -> {
                request.decline(CLARIFY_DEFERRED_REASON)
                _deferredBannerMessage.value = BANNER_CLARIFY_WAITING
                true
            }

            is ServerRequestPayload.Approval -> {
                if (!matchesActiveWatchSession(payload.sessionId)) {
                    request.decline("session not shown on this watch")
                    return true
                }
                val summary = payload.command.trim().ifBlank {
                    payload.description.trim().ifBlank {
                        payload.path?.trim()?.takeIf { it.isNotEmpty() }
                            ?: payload.host?.trim()?.takeIf { it.isNotEmpty() }
                            ?: "Action requires approval"
                    }
                }
                val toolHeader = payload.toolName?.trim()?.takeIf { it.isNotEmpty() }
                    ?: payload.kind?.name?.lowercase()
                    ?: "approval"
                val pending = WearPendingApproval(
                    rpcId = request.id,
                    requestId = payload.requestId,
                    sessionId = payload.sessionId,
                    profile = activeProfileProvider(),
                    toolName = toolHeader,
                    commandOrSummary = summary,
                    choices = payload.choices,
                    executionGeneration = null,
                )
                synchronized(lock) {
                    openIncomingByRequestId[payload.requestId] = request
                    openIncomingByRpcId[request.id] = payload.requestId
                    _pendingApproval.value = pending
                }
                onApprovalArrived()
                true
            }

            else -> false
        }
    }

    private fun onGatewayEvent(event: GatewayEvent) {
        when (event) {
            is GatewayEvent.ApprovalRequest -> {
                if (!matchesActiveWatchSession(event.meta.sessionId)) return
                val p = event.payload
                if (!p.kind.equals("approval", ignoreCase = true)) return
                val existing = _pendingApproval.value
                val summary = p.command?.trim()?.takeIf { it.isNotEmpty() }
                    ?: p.description?.trim()?.takeIf { it.isNotEmpty() }
                    ?: existing?.commandOrSummary
                    ?: "Action requires approval"
                val updated = WearPendingApproval(
                    rpcId = existing?.rpcId?.takeIf { existing.requestId == p.promptId },
                    requestId = p.promptId,
                    sessionId = event.meta.sessionId,
                    profile = activeProfileProvider(),
                    toolName = existing?.toolName?.takeIf { existing.requestId == p.promptId } ?: "approval",
                    commandOrSummary = summary,
                    choices = p.choices.ifEmpty { existing?.choices.orEmpty() },
                    executionGeneration = p.executionGeneration,
                )
                val isNew = synchronized(lock) {
                    val wasNew = _pendingApproval.value?.requestId != p.promptId
                    _pendingApproval.value = updated
                    wasNew
                }
                if (isNew) {
                    onApprovalArrived()
                }
            }

            is GatewayEvent.ApprovalCancelled -> {
                val ids = event.payload.requestIds.toSet()
                synchronized(lock) {
                    val current = _pendingApproval.value
                    if (current != null && (ids.isEmpty() && matchesSessionPair(current.sessionId, event.payload.sessionId, event.payload.storedSessionId) || current.requestId in ids)) {
                        openIncomingByRequestId.remove(current.requestId)
                        current.rpcId?.let { openIncomingByRpcId.remove(it) }
                        _pendingApproval.value = null
                    }
                }
            }

            is GatewayEvent.RequestCancel -> {
                synchronized(lock) {
                    val reqId = openIncomingByRpcId.remove(event.payload.id)
                    if (reqId != null) {
                        openIncomingByRequestId.remove(reqId)
                        if (_pendingApproval.value?.requestId == reqId) {
                            _pendingApproval.value = null
                        }
                    } else if (_pendingApproval.value?.rpcId == event.payload.id) {
                        _pendingApproval.value = null
                    }
                }
            }

            is GatewayEvent.PromptSettled -> {
                synchronized(lock) {
                    if (_pendingApproval.value?.requestId == event.payload.promptId) {
                        openIncomingByRequestId.remove(event.payload.promptId)
                        _pendingApproval.value = null
                    }
                }
            }

            else -> Unit
        }
    }

    suspend fun respondToActiveApproval(allow: Boolean): Boolean {
        val (pending, incoming) = synchronized(lock) {
            val current = _pendingApproval.value ?: return false
            val inc = openIncomingByRequestId.remove(current.requestId)
            current.rpcId?.let { openIncomingByRpcId.remove(it) }
            _pendingApproval.value = null
            current to inc
        }
        val resolvedChoice = if (allow) resolveWatchAllowChoice(pending.choices) else CHOICE_DENY
        if (incoming != null) {
            val settled = runCatching {
                incoming.respondTyped(
                    ApprovalClientResponse.serializer(),
                    ApprovalClientResponse(choice = resolvedChoice),
                )
            }.getOrDefault(false)
            if (settled) return true
        }
        val execGen = pending.executionGeneration ?: return false
        return try {
            gatewayClient.respondApproval(
                ApprovalRespondParams(
                    sessionId = pending.sessionId,
                    executionGeneration = execGen,
                    promptId = pending.requestId,
                    choice = resolvedChoice,
                    profile = pending.profile.wireName.takeIf { it != "default" },
                )
            )
            true
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Lockscreen-gated spoken approval interceptor (`D13.1`, `REDCHECK-W6`).
     */
    suspend fun tryConsumeSpokenApproval(transcript: String): Boolean {
        if (_pendingApproval.value == null) return false
        if (isDeviceLockedProvider()) return false
        return when (parseSpokenApproval(transcript)) {
            SpokenApprovalDecision.ALLOW_ONCE -> {
                respondToActiveApproval(allow = true)
                true
            }
            SpokenApprovalDecision.DENY -> {
                respondToActiveApproval(allow = false)
                true
            }
            SpokenApprovalDecision.AMBIGUOUS -> false
        }
    }

    private fun matchesActiveWatchSession(requestSessionId: String?): Boolean {
        val activeIds = activeSessionIdsProvider()
        if (activeIds.isEmpty()) return true
        val sid = requestSessionId?.trim().orEmpty()
        return sid.isEmpty() || sid in activeIds
    }

    private fun matchesSessionPair(target: String, runtimeSid: String, storedSid: String): Boolean =
        target == runtimeSid || target == storedSid

    companion object {
        const val CHOICE_DENY = "deny"
        const val SECRET_DEFERRED_REASON = "Secret input deferred from Wear OS to phone or desktop"
        const val CLARIFY_DEFERRED_REASON = "Clarify prompt deferred from Wear OS to phone or desktop"
        const val BANNER_SECRET_REQUIRED = "Secret required on phone/desktop"
        const val BANNER_CLARIFY_WAITING = "Question waiting on phone/desktop"

        private fun isSecretMethodName(method: String): Boolean {
            val m = method.trim().lowercase()
            return m == "sudo" || m == "secret" || m.startsWith("vault.")
        }

        /**
         * Resolves the single-execution Allow choice while strictly refusing `"always"` (`D13.1`, `REDCHECK-W6`).
         */
        fun resolveWatchAllowChoice(choices: List<String>): String {
            choices.firstOrNull { it.equals("once", ignoreCase = true) }?.let { return it }
            choices.firstOrNull { it.equals("allow_once", ignoreCase = true) }?.let { return it }
            return choices.firstOrNull {
                !it.equals("deny", ignoreCase = true) && !it.equals("always", ignoreCase = true)
            } ?: "once"
        }
    }
}
