package com.hermes.android.wear

import android.content.Context
import com.hermes.android.security.wear.WearHostHintPayload
import com.hermes.android.security.wear.WearPairHandoffPayload

/**
 * FOSS flavor Wear bridge stub (`WAVE8_WEAR_SPEC.md` §1.4 `D4`, `REDCHECK-W3`).
 * Zero Google Play Services (`com.google.android.gms.*`) imports or dependencies.
 */
object FlavorWearBridge {
    const val IS_SUPPORTED: Boolean = false

    suspend fun discoverWatches(context: Context): List<ConnectedWatchNode> = emptyList()

    suspend fun publishNonSecretHostHint(context: Context, hint: WearHostHintPayload) = Unit

    suspend fun sendPairHandoff(
        context: Context,
        nodeId: String,
        watchName: String,
        payload: WearPairHandoffPayload,
    ): WearHandoffOutcome = WearHandoffOutcome.Failure(
        "Wear OS Data Layer handoff is unavailable in the FOSS build. Pair directly on the watch with a pair code."
    )
}
