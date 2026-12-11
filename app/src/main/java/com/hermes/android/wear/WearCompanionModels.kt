package com.hermes.android.wear

data class ConnectedWatchNode(
    val nodeId: String,
    val displayName: String,
    val isNearby: Boolean,
)

sealed interface WearHandoffOutcome {
    data class Acked(
        val watchName: String,
        val deviceId: String?,
    ) : WearHandoffOutcome

    data class SentPendingAck(
        val watchName: String,
    ) : WearHandoffOutcome

    data class Rejected(
        val reason: String,
    ) : WearHandoffOutcome

    data class Failure(
        val message: String,
    ) : WearHandoffOutcome
}

data class WearCompanionUiState(
    val isSupported: Boolean = false,
    val connectedWatches: List<ConnectedWatchNode> = emptyList(),
    val isScanning: Boolean = false,
    val isSending: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
)
