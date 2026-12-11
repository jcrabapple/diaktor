package com.hermes.android.wear.service

import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import com.hermes.android.security.wear.WearHandoffConstants
import com.hermes.android.wear.WearHermesApplication
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.launch

/**
 * Wear OS Data Layer listener receiving ephemeral phone-to-watch pairing handoffs (`MessageClient`)
 * and non-secret host metadata hints (`DataClient`) under `/diaktor/wear/` (`WAVE8_WEAR_SPEC.md` §2.2.5 `D6`).
 *
 * Play Services verifies that the sender shares `applicationId = "com.hermes.android"` and the same
 * signing certificate before binding this service; [com.hermes.android.wear.data.WearHandoffReceiver]
 * applies connected-node, timestamp, replay, `LanSecurityPolicy`, and overwrite-consent checks.
 */
class WearPairingListenerService : WearableListenerService() {

    override fun onMessageReceived(messageEvent: MessageEvent) {
        val app = application as? WearHermesApplication ?: return
        if (messageEvent.path == WearHandoffConstants.PATH_PAIR_HANDOFF) {
            val payloadBytes = messageEvent.data
            // Zero the GMS-owned buffer immediately after taking our working copy, which
            // WearHandoffReceiver also zeroes in its own finally block.
            val copy = payloadBytes.copyOf()
            payloadBytes.fill(0)
            app.appScope.launch {
                app.handoffReceiver.onPairHandoffMessage(
                    sourceNodeId = messageEvent.sourceNodeId,
                    rawData = copy,
                )
            }
        }
    }

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        val app = application as? WearHermesApplication ?: run {
            dataEvents.release()
            return
        }
        try {
            for (event in dataEvents) {
                if (event.type != DataEvent.TYPE_CHANGED) continue
                val item = event.dataItem
                if (item.uri.path != WearHandoffConstants.PATH_HOST_HINT) continue
                val hintBytes = runCatching {
                    val mapJson = DataMapItem.fromDataItem(item).dataMap
                        .getString(WearHandoffConstants.DATA_KEY_HOST_HINT_JSON)
                    mapJson?.toByteArray(StandardCharsets.UTF_8)
                }.getOrNull() ?: item.data
                if (hintBytes != null && hintBytes.isNotEmpty()) {
                    val copy = hintBytes.copyOf()
                    app.appScope.launch {
                        app.handoffReceiver.onHostHintBytes(copy)
                    }
                }
            }
        } finally {
            dataEvents.release()
        }
    }
}
