package com.hermes.android.wear

import android.content.Context
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.hermes.android.protocol.HermesJson
import com.hermes.android.protocol.security.LanSecurityPolicy
import com.hermes.android.protocol.security.SecretRedactor
import com.hermes.android.security.wear.WearHandoffConstants
import com.hermes.android.security.wear.WearHostHintPayload
import com.hermes.android.security.wear.WearPairAckPayload
import com.hermes.android.security.wear.WearPairHandoffPayload
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

interface WearDataLayerTransport {
    suspend fun discoverWatches(capability: String): List<ConnectedWatchNode>

    suspend fun putNonSecretHostHint(path: String, hintJson: String)

    suspend fun sendHandoffAndAwaitAck(
        targetNodeId: String,
        handoffPath: String,
        payloadBytes: ByteArray,
        ackPath: String,
        expectedHandoffId: String,
        timeoutMs: Long,
    ): WearPairAckPayload?
}

internal class PlayServicesWearDataLayerTransport(
    context: Context,
) : WearDataLayerTransport {
    private val appContext = context.applicationContext

    override suspend fun discoverWatches(capability: String): List<ConnectedWatchNode> {
        val byId = LinkedHashMap<String, ConnectedWatchNode>()
        runCatching {
            val capInfo = Wearable.getCapabilityClient(appContext)
                .getCapability(capability, CapabilityClient.FILTER_REACHABLE)
                .await()
            for (node in capInfo.nodes) {
                byId[node.id] = ConnectedWatchNode(
                    nodeId = node.id,
                    displayName = node.displayName.ifBlank { "Wear OS Watch" },
                    isNearby = node.isNearby,
                )
            }
        }
        runCatching {
            val connected = Wearable.getNodeClient(appContext).connectedNodes.await()
            for (node in connected) {
                if (node.id !in byId) {
                    byId[node.id] = ConnectedWatchNode(
                        nodeId = node.id,
                        displayName = node.displayName.ifBlank { "Wear OS Watch" },
                        isNearby = node.isNearby,
                    )
                }
            }
        }
        return byId.values.toList()
    }

    override suspend fun putNonSecretHostHint(path: String, hintJson: String) {
        val putDataMap = PutDataMapRequest.create(path).apply {
            dataMap.putString(WearHandoffConstants.DATA_KEY_HOST_HINT_JSON, hintJson)
        }
        val request = putDataMap.asPutDataRequest().setUrgent()
        Wearable.getDataClient(appContext).putDataItem(request).await()
    }

    override suspend fun sendHandoffAndAwaitAck(
        targetNodeId: String,
        handoffPath: String,
        payloadBytes: ByteArray,
        ackPath: String,
        expectedHandoffId: String,
        timeoutMs: Long,
    ): WearPairAckPayload? {
        val messageClient = Wearable.getMessageClient(appContext)
        val ackDeferred = CompletableDeferred<WearPairAckPayload>()
        val listener = MessageClient.OnMessageReceivedListener { event ->
            if (event.path == ackPath && event.sourceNodeId == targetNodeId) {
                val parsed = runCatching {
                    val json = String(event.data, StandardCharsets.UTF_8)
                    HermesJson.decodeFromString(WearPairAckPayload.serializer(), json)
                }.getOrNull()
                if (parsed != null && parsed.handoffId == expectedHandoffId && !ackDeferred.isCompleted) {
                    ackDeferred.complete(parsed)
                }
            }
        }
        messageClient.addListener(listener).await()
        return try {
            messageClient.sendMessage(targetNodeId, handoffPath, payloadBytes).await()
            withTimeoutOrNull(timeoutMs) { ackDeferred.await() }
        } finally {
            runCatching { messageClient.removeListener(listener).await() }
        }
    }
}

/**
 * Play-flavor Wear OS Data Layer pairing bridge (`WAVE8_WEAR_SPEC.md` §1.4 `D4`, §2.2 `D6`, `REDCHECK-W4`).
 *
 * Security invariants:
 * - Never auto-pushes credentials; invoked strictly after explicit user confirmation in UI.
 * - `DataClient` (`PATH_HOST_HINT`) carries validated non-secret host metadata ONLY.
 * - Credentials & pair codes ride strictly over ephemeral `MessageClient` (`PATH_PAIR_HANDOFF`),
 *   and serialized UTF-8 secret bytes are zeroed (`fill(0)`) in `finally`.
 * - Zero secrets are logged or echoed in exception/error strings.
 */
object FlavorWearBridge {
    const val IS_SUPPORTED: Boolean = true

    @Volatile
    internal var transportFactory: (Context) -> WearDataLayerTransport = { ctx ->
        PlayServicesWearDataLayerTransport(ctx)
    }

    internal fun resetTransportFactoryForTesting() {
        transportFactory = { ctx -> PlayServicesWearDataLayerTransport(ctx) }
    }

    suspend fun discoverWatches(context: Context): List<ConnectedWatchNode> {
        return try {
            transportFactory(context).discoverWatches(WearHandoffConstants.CAPABILITY_WEAR_COMPANION)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            emptyList()
        }
    }

    suspend fun publishNonSecretHostHint(context: Context, hint: WearHostHintPayload) {
        val validatedUtf8 = hint.encodeValidatedUtf8()
        val hintJson = String(validatedUtf8, StandardCharsets.UTF_8)
        try {
            transportFactory(context).putNonSecretHostHint(
                path = WearHandoffConstants.PATH_HOST_HINT,
                hintJson = hintJson,
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            // Best-effort non-secret hint sync
        }
    }

    suspend fun sendPairHandoff(
        context: Context,
        nodeId: String,
        watchName: String,
        payload: WearPairHandoffPayload,
        ackTimeoutMs: Long = WearHandoffConstants.ACK_TIMEOUT_MS,
        allowLoopbackCleartext: Boolean = false,
    ): WearHandoffOutcome {
        val trimmedNode = nodeId.trim()
        if (trimmedNode.isEmpty()) {
            return WearHandoffOutcome.Failure("No Wear OS watch node selected.")
        }
        if (payload.endpoints.isEmpty()) {
            return WearHandoffOutcome.Failure("No host endpoints configured to send.")
        }
        for (ep in payload.endpoints) {
            try {
                LanSecurityPolicy.validate(
                    endpoint = ep,
                    allowInsecureLan = payload.allowInsecureLan,
                    allowLoopbackCleartext = allowLoopbackCleartext,
                )
            } catch (t: Throwable) {
                return WearHandoffOutcome.Failure(
                    SecretRedactor.redact(t.message ?: "Endpoint rejected by security policy.")
                )
            }
        }

        val utf8Bytes = HermesJson.encodeToString(WearPairHandoffPayload.serializer(), payload)
            .toByteArray(StandardCharsets.UTF_8)
        return try {
            val ack = transportFactory(context).sendHandoffAndAwaitAck(
                targetNodeId = trimmedNode,
                handoffPath = WearHandoffConstants.PATH_PAIR_HANDOFF,
                payloadBytes = utf8Bytes,
                ackPath = WearHandoffConstants.PATH_PAIR_ACK,
                expectedHandoffId = payload.handoffId,
                timeoutMs = ackTimeoutMs,
            )
            when {
                ack == null -> WearHandoffOutcome.SentPendingAck(watchName.ifBlank { "Watch" })
                ack.accepted -> WearHandoffOutcome.Acked(
                    watchName = ack.watchDeviceName.ifBlank { watchName.ifBlank { "Watch" } },
                    deviceId = ack.distinctDeviceId,
                )
                else -> WearHandoffOutcome.Rejected(
                    reason = SecretRedactor.redact(ack.errorReason ?: "Declined on watch"),
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            WearHandoffOutcome.Failure(
                SecretRedactor.redact(t.message ?: "Failed to deliver watch handoff.")
            )
        } finally {
            utf8Bytes.fill(0)
        }
    }
}
