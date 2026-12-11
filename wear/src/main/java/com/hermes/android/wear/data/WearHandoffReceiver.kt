package com.hermes.android.wear.data

import com.hermes.android.protocol.HermesJson
import com.hermes.android.protocol.auth.DeviceCredential
import com.hermes.android.protocol.auth.DeviceCredentialStore
import com.hermes.android.protocol.client.HermesRestClient
import com.hermes.android.protocol.client.PairOutcome
import com.hermes.android.protocol.model.MobilePairRequest
import com.hermes.android.protocol.security.LanSecurityPolicy
import com.hermes.android.protocol.security.SecretRedactor
import com.hermes.android.security.ServerTransportAuthStore
import com.hermes.android.security.wear.WearHandedOffTransportAuth
import com.hermes.android.security.wear.WearHandoffConstants
import com.hermes.android.security.wear.WearHandoffMode
import com.hermes.android.security.wear.WearHostHintPayload
import com.hermes.android.security.wear.WearPairAckPayload
import com.hermes.android.security.wear.WearPairHandoffPayload
import com.hermes.android.wear.WearLaunchIntents
import java.nio.charset.StandardCharsets
import java.util.Base64
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

fun interface WearConnectedNodesProvider {
    suspend fun getConnectedNodeIds(): Set<String>
}

fun interface WearAckSender {
    suspend fun sendPairAck(targetNodeId: String, ack: WearPairAckPayload)
}

data class StagedOverwritePrompt(
    val handoffId: String,
    val sourceNodeId: String,
    val existingServerName: String,
    val incomingServerName: String,
    val expiresAtEpochMs: Long,
)

sealed interface HandoffReceiveOutcome {
    data class Applied(val host: PairedWatchHost) : HandoffReceiveOutcome
    data class StagedForOverwriteConsent(val prompt: StagedOverwritePrompt) : HandoffReceiveOutcome
    data class Rejected(val reason: String) : HandoffReceiveOutcome
}

/**
 * Application-layer verification & storage coordinator for Wear OS Data Layer pairing handoffs
 * (`WAVE8_WEAR_SPEC.md` §2.2.5 `D6`, `REDCHECK-W4`).
 *
 * Enforces:
 * 1. Connected-node verification (`sourceNodeId` must be non-blank and actively paired/connected).
 * 2. Schema version (`v1`), `120_000 ms` clock-skew freshness window, and 32-entry consumed-ID LRU replay guard.
 * 3. `LanSecurityPolicy` validation on all endpoints + watch 2-profile scope validation.
 * 4. Overwrite consent when the watch is already paired (`60_000 ms` volatile staging; never silently overwrites).
 * 5. Unconditional `rawData.fill(0)` zeroing of `MessageEvent.data` in `finally`.
 */
class WearHandoffReceiver(
    private val scope: CoroutineScope,
    private val credentialStore: DeviceCredentialStore,
    private val transportAuthStore: ServerTransportAuthStore,
    private val preferencesStore: WearPreferencesStore,
    private val restClient: HermesRestClient,
    private val connectedNodesProvider: WearConnectedNodesProvider,
    private val ackSender: WearAckSender,
    private val onHostApplied: suspend (PairedWatchHost) -> Unit = {},
    private val watchDeviceNameProvider: () -> String = WearLaunchIntents::watchHardwareDeviceName,
    private val allowLoopbackCleartext: Boolean = false,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    private data class StagedVolatileHandoff(
        val sourceNodeId: String,
        val payload: WearPairHandoffPayload,
        val prompt: StagedOverwritePrompt,
    )

    private val mutex = Mutex()
    private val consumedHandoffIds = LinkedHashSet<String>()

    @Volatile
    private var stagedHandoff: StagedVolatileHandoff? = null

    @Volatile
    private var stagedExpiryJob: Job? = null

    private val _stagedOverwritePrompt = MutableStateFlow<StagedOverwritePrompt?>(null)
    val stagedOverwritePrompt: StateFlow<StagedOverwritePrompt?> = _stagedOverwritePrompt.asStateFlow()

    suspend fun onHostHintBytes(rawBytes: ByteArray): Boolean {
        return try {
            val hint = WearHostHintPayload.decodeValidatedUtf8(
                bytes = rawBytes,
                allowLoopbackCleartext = allowLoopbackCleartext,
            )
            preferencesStore.saveHostHint(hint)
            true
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            false
        }
    }

    suspend fun onPairHandoffMessage(
        sourceNodeId: String,
        rawData: ByteArray,
    ): HandoffReceiveOutcome {
        val decodedJson = try {
            if (rawData.isEmpty()) "" else String(rawData, StandardCharsets.UTF_8)
        } finally {
            // Mandatory buffer zeroing (`D6.5.5`, `REDCHECK-W4(b)`).
            rawData.fill(0)
        }

        val trimmedNode = sourceNodeId.trim()
        if (trimmedNode.isEmpty()) {
            return HandoffReceiveOutcome.Rejected("blank_source_node")
        }

        val connectedIds = runCatching { connectedNodesProvider.getConnectedNodeIds() }.getOrDefault(emptySet())
        if (trimmedNode !in connectedIds) {
            return HandoffReceiveOutcome.Rejected("untrusted_source_node")
        }

        val payload = try {
            if (decodedJson.isBlank()) {
                throw IllegalArgumentException("Empty handoff payload")
            }
            HermesJson.decodeFromString(WearPairHandoffPayload.serializer(), decodedJson)
        } catch (_: Throwable) {
            return HandoffReceiveOutcome.Rejected("malformed_payload")
        }

        suspend fun rejectWithAck(reason: String): HandoffReceiveOutcome.Rejected {
            sendSafeAck(
                targetNodeId = trimmedNode,
                handoffId = payload.handoffId,
                accepted = false,
                distinctDeviceId = null,
                errorReason = reason,
            )
            return HandoffReceiveOutcome.Rejected(reason)
        }

        if (payload.schemaVersion != WearHandoffConstants.SCHEMA_VERSION) {
            return rejectWithAck("unsupported_schema_version")
        }
        val handoffId = payload.handoffId.trim()
        if (handoffId.isEmpty()) {
            return rejectWithAck("blank_handoff_id")
        }
        val now = clockMs()
        if (abs(now - payload.issuedAtEpochMs) > WearHandoffConstants.MAX_HANDOFF_SKEW_MS) {
            return rejectWithAck("stale_handoff_timestamp")
        }
        if (payload.endpoints.isEmpty()) {
            return rejectWithAck("empty_endpoints")
        }
        for (ep in payload.endpoints) {
            try {
                LanSecurityPolicy.validate(
                    endpoint = ep,
                    allowInsecureLan = payload.allowInsecureLan,
                    allowLoopbackCleartext = allowLoopbackCleartext,
                )
            } catch (_: Throwable) {
                return rejectWithAck("endpoint_security_policy_rejected")
            }
        }

        when (payload.mode) {
            WearHandoffMode.CREDENTIAL_CLONE -> {
                val cred = payload.credential
                if (cred == null || cred.bearerToken.isBlank() || cred.deviceId.isBlank() || payload.serverId.isBlank()) {
                    return rejectWithAck("missing_clone_credential")
                }
                when (val scopeRes = resolveWatchProfileScope(cred.profileScope, cred.defaultProfile)) {
                    is ProfileScopeResolution.Unsupported -> return rejectWithAck(scopeRes.message)
                    is ProfileScopeResolution.Allowed -> Unit
                }
            }
            WearHandoffMode.PAIR_CODE_REDEEM -> {
                if (payload.pairCode.isNullOrBlank()) {
                    return rejectWithAck("missing_pair_code")
                }
            }
        }

        return mutex.withLock {
            if (handoffId in consumedHandoffIds) {
                return@withLock rejectWithAck("replayed_handoff_id")
            }
            recordConsumedHandoffIdLocked(handoffId)

            val existingHost = preferencesStore.getSnapshot().pairedHost
            if (existingHost != null) {
                // Watch is already paired: stage in volatile memory for explicit wrist consent (`D6.5.4`, `REDCHECK-W4(d)`).
                clearStagedLocked(sendDeclineAck = true)
                val expiresAt = now + WearHandoffConstants.OVERWRITE_STAGE_TTL_MS
                val prompt = StagedOverwritePrompt(
                    handoffId = handoffId,
                    sourceNodeId = trimmedNode,
                    existingServerName = existingHost.serverName,
                    incomingServerName = payload.serverName.ifBlank { "Hermes Host" },
                    expiresAtEpochMs = expiresAt,
                )
                stagedHandoff = StagedVolatileHandoff(
                    sourceNodeId = trimmedNode,
                    payload = payload,
                    prompt = prompt,
                )
                _stagedOverwritePrompt.value = prompt
                stagedExpiryJob = scope.launch {
                    delay(WearHandoffConstants.OVERWRITE_STAGE_TTL_MS)
                    declineStagedOverwrite(expectedHandoffId = handoffId)
                }
                HandoffReceiveOutcome.StagedForOverwriteConsent(prompt)
            } else {
                applyValidatedHandoffInternal(sourceNodeId = trimmedNode, payload = payload)
            }
        }
    }

    suspend fun acceptStagedOverwrite(): HandoffReceiveOutcome = mutex.withLock {
        val current = stagedHandoff ?: return@withLock HandoffReceiveOutcome.Rejected("no_staged_handoff")
        stagedExpiryJob?.cancel()
        stagedExpiryJob = null
        stagedHandoff = null
        _stagedOverwritePrompt.value = null
        if (clockMs() > current.prompt.expiresAtEpochMs) {
            sendSafeAck(
                targetNodeId = current.sourceNodeId,
                handoffId = current.payload.handoffId,
                accepted = false,
                distinctDeviceId = null,
                errorReason = "declined_on_watch",
            )
            return@withLock HandoffReceiveOutcome.Rejected("staged_handoff_expired")
        }
        applyValidatedHandoffInternal(
            sourceNodeId = current.sourceNodeId,
            payload = current.payload,
        )
    }

    suspend fun declineStagedOverwrite(expectedHandoffId: String? = null) {
        mutex.withLock {
            val current = stagedHandoff ?: return@withLock
            if (expectedHandoffId != null && current.payload.handoffId != expectedHandoffId) {
                return@withLock
            }
            clearStagedLocked(sendDeclineAck = true)
        }
    }

    private suspend fun clearStagedLocked(sendDeclineAck: Boolean) {
        stagedExpiryJob?.cancel()
        stagedExpiryJob = null
        val old = stagedHandoff
        stagedHandoff = null
        _stagedOverwritePrompt.value = null
        if (sendDeclineAck && old != null) {
            sendSafeAck(
                targetNodeId = old.sourceNodeId,
                handoffId = old.payload.handoffId,
                accepted = false,
                distinctDeviceId = null,
                errorReason = "declined_on_watch",
            )
        }
    }

    private suspend fun applyValidatedHandoffInternal(
        sourceNodeId: String,
        payload: WearPairHandoffPayload,
    ): HandoffReceiveOutcome {
        return when (payload.mode) {
            WearHandoffMode.CREDENTIAL_CLONE -> {
                val cred = payload.credential!!
                val scopeRes = resolveWatchProfileScope(cred.profileScope, cred.defaultProfile)
                    as ProfileScopeResolution.Allowed
                val serverId = payload.serverId.trim()
                persistTransportAuthIfPresent(serverId, payload.endpoints.map { it.url }, payload.transportAuth)
                credentialStore.saveCredential(
                    DeviceCredential(
                        serverId = serverId,
                        deviceId = cred.deviceId,
                        bearerToken = cred.bearerToken,
                        profileScope = cred.profileScope,
                        defaultProfile = cred.defaultProfile,
                        refreshToken = cred.refreshToken,
                        accessTokenExpiresAtMs = cred.accessTokenExpiresAtMs,
                        authProvider = cred.authProvider,
                    )
                )
                val host = PairedWatchHost(
                    serverId = serverId,
                    serverName = payload.serverName.ifBlank { "Hermes" },
                    deviceId = cred.deviceId,
                    profileScope = cred.profileScope,
                    defaultProfile = cred.defaultProfile,
                    endpoints = payload.endpoints,
                    allowInsecureLan = payload.allowInsecureLan,
                    ownsDistinctDeviceId = false,
                )
                preferencesStore.savePairedHost(host, initialProfile = scopeRes.initialProfile)
                onHostApplied(host)
                sendSafeAck(
                    targetNodeId = sourceNodeId,
                    handoffId = payload.handoffId,
                    accepted = true,
                    distinctDeviceId = null,
                    errorReason = null,
                )
                HandoffReceiveOutcome.Applied(host)
            }

            WearHandoffMode.PAIR_CODE_REDEEM -> {
                val tempServerKey = payload.serverId.ifBlank { "pending_watch_pair" }
                persistTransportAuthIfPresent(tempServerKey, payload.endpoints.map { it.url }, payload.transportAuth)
                val primaryEndpoint = payload.endpoints.first()
                val outcome = try {
                    restClient.pair(
                        endpoint = primaryEndpoint,
                        request = MobilePairRequest(
                            pairCode = payload.pairCode!!.trim(),
                            platform = "android",
                            deviceName = watchDeviceNameProvider(),
                            appVersion = "1.3.0",
                        ),
                        allowInsecureLan = payload.allowInsecureLan,
                    )
                } finally {
                    if (tempServerKey == "pending_watch_pair") {
                        runCatching { transportAuthStore.clearForServer(tempServerKey) }
                    }
                }

                when (outcome) {
                    is PairOutcome.Success -> {
                        val resp = outcome.response
                        val scopeRes = resolveWatchProfileScope(resp.profileScope, resp.defaultProfile)
                        if (scopeRes is ProfileScopeResolution.Unsupported) {
                            sendSafeAck(
                                targetNodeId = sourceNodeId,
                                handoffId = payload.handoffId,
                                accepted = false,
                                distinctDeviceId = null,
                                errorReason = scopeRes.message,
                            )
                            return HandoffReceiveOutcome.Rejected(scopeRes.message)
                        }
                        val allowed = scopeRes as ProfileScopeResolution.Allowed
                        val resolvedEndpoints = resp.endpoints.ifEmpty { payload.endpoints }
                        persistTransportAuthIfPresent(
                            serverId = resp.serverId,
                            endpointUrls = resolvedEndpoints.map { it.url },
                            transportAuth = payload.transportAuth,
                        )
                        credentialStore.saveCredential(
                            DeviceCredential(
                                serverId = resp.serverId,
                                deviceId = resp.deviceId,
                                bearerToken = resp.bearerToken,
                                profileScope = resp.profileScope,
                                defaultProfile = resp.defaultProfile,
                                refreshToken = resp.refreshToken,
                                accessTokenExpiresAtMs = resp.accessTokenExpiresAtMs,
                                authProvider = resp.authProvider,
                            )
                        )
                        val host = PairedWatchHost(
                            serverId = resp.serverId,
                            serverName = resp.serverName.ifBlank { payload.serverName.ifBlank { "Hermes" } },
                            deviceId = resp.deviceId,
                            profileScope = resp.profileScope,
                            defaultProfile = resp.defaultProfile,
                            endpoints = resolvedEndpoints,
                            allowInsecureLan = payload.allowInsecureLan,
                            ownsDistinctDeviceId = true,
                        )
                        preferencesStore.savePairedHost(host, initialProfile = allowed.initialProfile)
                        onHostApplied(host)
                        sendSafeAck(
                            targetNodeId = sourceNodeId,
                            handoffId = payload.handoffId,
                            accepted = true,
                            distinctDeviceId = resp.deviceId,
                            errorReason = null,
                        )
                        HandoffReceiveOutcome.Applied(host)
                    }

                    is PairOutcome.RateLimited -> {
                        val msg = "Retry in ${outcome.retryAfterSeconds}s"
                        sendSafeAck(sourceNodeId, payload.handoffId, false, null, msg)
                        HandoffReceiveOutcome.Rejected(msg)
                    }

                    is PairOutcome.InvalidOrExpiredCode -> {
                        val msg = "Invalid or expired pair code"
                        sendSafeAck(sourceNodeId, payload.handoffId, false, null, msg)
                        HandoffReceiveOutcome.Rejected(msg)
                    }

                    is PairOutcome.Failure -> {
                        val msg = SecretRedactor.redact(outcome.message)
                        sendSafeAck(sourceNodeId, payload.handoffId, false, null, msg)
                        HandoffReceiveOutcome.Rejected(msg)
                    }
                }
            }
        }
    }

    private suspend fun persistTransportAuthIfPresent(
        serverId: String,
        endpointUrls: List<String>,
        transportAuth: WearHandedOffTransportAuth?,
    ) {
        transportAuthStore.registerServerOrigins(serverId, endpointUrls)
        if (transportAuth == null || transportAuth.isEmpty) return
        if (!transportAuth.cfAccessClientId.isNullOrBlank() || !transportAuth.cfAccessClientSecret.isNullOrBlank()) {
            transportAuthStore.saveCloudflareAccess(
                serverId = serverId,
                clientId = transportAuth.cfAccessClientId,
                clientSecret = transportAuth.cfAccessClientSecret,
            )
        }
        if (!transportAuth.clientCertPkcs12Base64.isNullOrBlank()) {
            val decoded = runCatching { Base64.getDecoder().decode(transportAuth.clientCertPkcs12Base64) }.getOrNull()
            if (decoded != null && decoded.isNotEmpty()) {
                try {
                    transportAuthStore.saveClientCertificate(
                        serverId = serverId,
                        pkcs12Bytes = decoded,
                        passphrase = transportAuth.clientCertPassphrase,
                        label = transportAuth.clientCertLabel,
                    )
                } finally {
                    decoded.fill(0)
                }
            }
        }
    }

    private fun recordConsumedHandoffIdLocked(handoffId: String) {
        consumedHandoffIds.remove(handoffId)
        consumedHandoffIds.add(handoffId)
        while (consumedHandoffIds.size > WearHandoffConstants.CONSUMED_HANDOFF_LRU_MAX) {
            val eldest = consumedHandoffIds.iterator().next()
            consumedHandoffIds.remove(eldest)
        }
    }

    private suspend fun sendSafeAck(
        targetNodeId: String,
        handoffId: String,
        accepted: Boolean,
        distinctDeviceId: String?,
        errorReason: String?,
    ) {
        if (targetNodeId.isBlank() || handoffId.isBlank()) return
        val ack = WearPairAckPayload(
            handoffId = handoffId,
            accepted = accepted,
            watchDeviceName = watchDeviceNameProvider(),
            distinctDeviceId = distinctDeviceId,
            errorReason = errorReason?.let(SecretRedactor::redact),
        )
        runCatching {
            ackSender.sendPairAck(targetNodeId, ack)
        }
    }
}
