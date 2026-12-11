package com.hermes.android.wear.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.hermes.android.audio.VoicePhase
import com.hermes.android.audio.VoiceSessionController
import com.hermes.android.audio.VoiceSessionState
import com.hermes.android.audio.chained.ChainedVoiceTurnRunner
import com.hermes.android.protocol.auth.DeviceCredential
import com.hermes.android.protocol.auth.DeviceCredentialStore
import com.hermes.android.protocol.client.HermesRestClient
import com.hermes.android.protocol.client.PairOutcome
import com.hermes.android.protocol.model.EndpointDescriptor
import com.hermes.android.protocol.model.EndpointKind
import com.hermes.android.protocol.model.MobilePairRequest
import com.hermes.android.protocol.security.LanSecurityPolicy
import com.hermes.android.protocol.security.SecretRedactor
import com.hermes.android.protocol.ws.ConnectionState
import com.hermes.android.protocol.ws.JsonRpcGatewayClient
import com.hermes.android.security.ServerTransportAuthStore
import com.hermes.android.security.wear.WearHandoffConstants
import com.hermes.android.security.wear.WearHostHintPayload
import com.hermes.android.wear.WearLaunchIntents
import com.hermes.android.wear.data.PairedWatchHost
import com.hermes.android.wear.data.ProfileScopeResolution
import com.hermes.android.wear.data.StagedOverwritePrompt
import com.hermes.android.wear.data.WearHandoffReceiver
import com.hermes.android.wear.data.WearPreferencesStore
import com.hermes.android.wear.data.WearVoiceProfile
import com.hermes.android.wear.data.resolveWatchProfileScope
import com.hermes.android.wear.voice.WearApprovalCoordinator
import com.hermes.android.wear.voice.WearAudioRouteBadge
import com.hermes.android.wear.voice.WearPendingApproval
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

enum class WearTurnRole {
    USER,
    ASSISTANT,
}

data class WearTranscriptTurn(
    val id: String,
    val role: WearTurnRole,
    val text: String,
    val profile: WearVoiceProfile,
)

enum class WearCleartextState {
    HTTPS_OR_EMPTY,
    PRIVATE_LAN_HTTP_ALLOWED_WITH_OPT_IN,
    PUBLIC_HTTP_BLOCKED,
}

fun classifyWearPairingUrl(rawUrl: String): WearCleartextState {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty() || trimmed.startsWith("https://", ignoreCase = true)) {
        return WearCleartextState.HTTPS_OR_EMPTY
    }
    if (!trimmed.startsWith("http://", ignoreCase = true)) {
        return WearCleartextState.PUBLIC_HTTP_BLOCKED
    }
    val ok = runCatching {
        LanSecurityPolicy.validateUrl(trimmed, allowInsecureLan = true, allowLoopbackCleartext = false)
    }.isSuccess
    return if (ok) {
        WearCleartextState.PRIVATE_LAN_HTTP_ALLOWED_WITH_OPT_IN
    } else {
        WearCleartextState.PUBLIC_HTTP_BLOCKED
    }
}

data class WearUiState(
    val preferencesLoaded: Boolean = false,
    val pairedHost: PairedWatchHost? = null,
    val hostHint: WearHostHintPayload? = null,
    val activeProfile: WearVoiceProfile = WearVoiceProfile.DEFAULT,
    val isProfileLocked: Boolean = false,
    val connectionState: ConnectionState = ConnectionState.Disconnected,
    val voiceState: VoiceSessionState = VoiceSessionState(),
    val audioRouteBadge: WearAudioRouteBadge = WearAudioRouteBadge.WATCH_SPEAKER,
    val transcriptTurns: List<WearTranscriptTurn> = emptyList(),
    val pendingApproval: WearPendingApproval? = null,
    val stagedOverwritePrompt: StagedOverwritePrompt? = null,
    val deferredBannerMessage: String? = null,
    val isDeviceLocked: Boolean = false,
    val manualPairingBusy: Boolean = false,
    val manualPairingError: String? = null,
    val rateLimitedSeconds: Int? = null,
    val showUnpairConfirm: Boolean = false,
) {
    val isPaired: Boolean
        get() = pairedHost != null

    val isAuthRevoked: Boolean
        get() = connectionState is ConnectionState.AuthRevoked
}

class WearVoiceViewModel(
    private val preferencesStore: WearPreferencesStore,
    private val credentialStore: DeviceCredentialStore,
    private val transportAuthStore: ServerTransportAuthStore,
    private val restClient: HermesRestClient,
    private val gatewayClient: JsonRpcGatewayClient,
    private val voiceSessionController: VoiceSessionController,
    private val turnRunner: ChainedVoiceTurnRunner,
    private val approvalCoordinator: WearApprovalCoordinator,
    private val handoffReceiver: WearHandoffReceiver,
    private val routeBadgeFlow: StateFlow<WearAudioRouteBadge>,
    private val isDeviceLockedProvider: () -> Boolean = { false },
    private val onStartForegroundVoiceService: (displayName: String, sessionTag: String) -> Unit = { _, _ -> },
    private val onStopForegroundVoiceService: () -> Unit = {},
    private val onRequestSurfaceRefresh: () -> Unit = {},
    private val watchDeviceNameProvider: () -> String = WearLaunchIntents::watchHardwareDeviceName,
    private val idleListeningTimeoutMs: Long = DEFAULT_IDLE_LISTENING_TIMEOUT_MS,
) : ViewModel() {

    private val transcriptsByProfile = ConcurrentHashMap<WearVoiceProfile, ArrayDeque<WearTranscriptTurn>>()
    private val _uiState = MutableStateFlow(WearUiState())
    val uiState: StateFlow<WearUiState> = _uiState.asStateFlow()

    private var idleWatchdogJob: Job? = null
    private var lastConnectedServerId: String? = null

    init {
        observePreferences()
        observeGatewayAndVoice()
        observeApprovalsAndHandoff()
    }

    private fun observePreferences() {
        viewModelScope.launch {
            preferencesStore.snapshotFlow.collect { snap ->
                val activeProfile = snap.effectiveProfile
                val turns = snapshotTurns(activeProfile)
                _uiState.update { cur ->
                    cur.copy(
                        preferencesLoaded = true,
                        pairedHost = snap.pairedHost,
                        hostHint = snap.hostHint,
                        activeProfile = activeProfile,
                        isProfileLocked = snap.isProfileLocked,
                        transcriptTurns = turns,
                    )
                }

                val host = snap.pairedHost
                if (host != null && host.serverId != lastConnectedServerId) {
                    lastConnectedServerId = host.serverId
                    transportAuthStore.registerServerOrigins(host.serverId, host.endpoints.map { it.url })
                    gatewayClient.connect(
                        serverId = host.serverId,
                        endpoints = host.endpoints,
                        allowInsecureLan = host.allowInsecureLan,
                    )
                } else if (host == null && lastConnectedServerId != null) {
                    lastConnectedServerId = null
                    gatewayClient.disconnect()
                }
            }
        }
    }

    private fun observeGatewayAndVoice() {
        viewModelScope.launch {
            gatewayClient.state.collect { conn ->
                _uiState.update { it.copy(connectionState = conn) }
                if (conn is ConnectionState.AuthRevoked) {
                    stopVoiceSession()
                }
            }
        }

        viewModelScope.launch {
            combine(
                voiceSessionController.state,
                routeBadgeFlow,
            ) { vState, badge -> vState to badge }.collect { (vState, badge) ->
                _uiState.update {
                    it.copy(
                        voiceState = vState,
                        audioRouteBadge = badge,
                        isDeviceLocked = isDeviceLockedProvider(),
                    )
                }
                rescheduleIdleListeningAutoStop(vState)
            }
        }
    }

    private fun observeApprovalsAndHandoff() {
        viewModelScope.launch {
            approvalCoordinator.pendingApproval.collect { pending ->
                _uiState.update {
                    it.copy(
                        pendingApproval = pending,
                        isDeviceLocked = isDeviceLockedProvider(),
                    )
                }
                rescheduleIdleListeningAutoStop(_uiState.value.voiceState)
            }
        }
        viewModelScope.launch {
            approvalCoordinator.deferredBannerMessage.collect { msg ->
                _uiState.update { it.copy(deferredBannerMessage = msg) }
            }
        }
        viewModelScope.launch {
            handoffReceiver.stagedOverwritePrompt.collect { prompt ->
                _uiState.update { it.copy(stagedOverwritePrompt = prompt) }
            }
        }
    }

    /**
     * 45-second idle listening auto-stop (`WAVE8_WEAR_SPEC.md` §3.2.2 `D9`).
     */
    private fun rescheduleIdleListeningAutoStop(voiceState: VoiceSessionState) {
        idleWatchdogJob?.cancel()
        idleWatchdogJob = null
        val hasPendingApproval = _uiState.value.pendingApproval != null
        val isIdleListening = voiceState.phase == VoicePhase.LISTENING &&
            !voiceState.userSpeakingNow &&
            voiceState.activeTools.isEmpty() &&
            !hasPendingApproval
        if (!isIdleListening || idleListeningTimeoutMs <= 0L) return

        idleWatchdogJob = viewModelScope.launch {
            delay(idleListeningTimeoutMs)
            val current = _uiState.value
            if (current.voiceState.phase == VoicePhase.LISTENING &&
                !current.voiceState.userSpeakingNow &&
                current.pendingApproval == null
            ) {
                stopVoiceSession()
            }
        }
    }

    fun appendCompletedTurn(
        profile: WearVoiceProfile,
        userTranscript: String,
        assistantReply: String,
    ) {
        val deque = transcriptsByProfile.getOrPut(profile) { ArrayDeque() }
        synchronized(deque) {
            if (userTranscript.isNotBlank()) {
                deque.addLast(
                    WearTranscriptTurn(
                        id = "u-${UUID.randomUUID()}",
                        role = WearTurnRole.USER,
                        text = userTranscript.trim(),
                        profile = profile,
                    )
                )
            }
            if (assistantReply.isNotBlank()) {
                deque.addLast(
                    WearTranscriptTurn(
                        id = "a-${UUID.randomUUID()}",
                        role = WearTurnRole.ASSISTANT,
                        text = assistantReply.trim(),
                        profile = profile,
                    )
                )
            }
            while (deque.size > MAX_TRANSCRIPT_ITEMS) {
                deque.removeFirst()
            }
        }
        if (_uiState.value.activeProfile == profile) {
            _uiState.update { it.copy(transcriptTurns = snapshotTurns(profile)) }
        }
    }

    fun recordResolvedSession(profile: WearVoiceProfile, storedSessionId: String) {
        if (storedSessionId.isBlank()) return
        viewModelScope.launch {
            preferencesStore.setLastSessionId(profile, storedSessionId)
        }
    }

    private fun snapshotTurns(profile: WearVoiceProfile): List<WearTranscriptTurn> {
        val deque = transcriptsByProfile[profile] ?: return emptyList()
        return synchronized(deque) { deque.toList() }
    }

    fun toggleProfile() {
        val cur = _uiState.value
        if (cur.isProfileLocked) return
        selectProfile(cur.activeProfile.toggled())
    }

    fun selectProfile(target: WearVoiceProfile) {
        val cur = _uiState.value
        if (cur.isProfileLocked || cur.activeProfile == target) return
        if (cur.voiceState.phase == VoicePhase.SPEAKING || cur.voiceState.phase == VoicePhase.THINKING) {
            voiceSessionController.interruptSpeaking()
        }
        _uiState.update {
            it.copy(
                activeProfile = target,
                transcriptTurns = snapshotTurns(target),
            )
        }
        viewModelScope.launch {
            preferencesStore.setActiveProfile(target)
            onRequestSurfaceRefresh()
        }
    }

    fun startVoiceSession(targetProfile: WearVoiceProfile? = null) {
        val cur = _uiState.value
        if (!cur.isPaired) return
        if (targetProfile != null && !cur.isProfileLocked && targetProfile != cur.activeProfile) {
            selectProfile(targetProfile)
        }
        val effective = targetProfile?.takeIf { !cur.isProfileLocked } ?: _uiState.value.activeProfile
        val displayName = "Diaktor · ${effective.displayLabel}"
        onStartForegroundVoiceService(displayName, "watch-${effective.wireName}")
    }

    fun stopVoiceSession() {
        idleWatchdogJob?.cancel()
        idleWatchdogJob = null
        onStopForegroundVoiceService()
        viewModelScope.launch {
            runCatching { voiceSessionController.stopSession("watch_user_stop") }
        }
    }

    fun onStateRingTapped(hasAudioPermission: Boolean, onRequestAudioPermission: () -> Unit) {
        val cur = _uiState.value
        if (cur.isAuthRevoked) {
            setShowUnpairConfirm(true)
            return
        }
        when (cur.voiceState.phase) {
            VoicePhase.IDLE, VoicePhase.ERROR -> {
                if (!hasAudioPermission) {
                    onRequestAudioPermission()
                } else {
                    startVoiceSession()
                }
            }
            VoicePhase.LISTENING -> {
                if (cur.voiceState.userSpeakingNow) {
                    voiceSessionController.sendCurrentUtteranceNow()
                } else {
                    voiceSessionController.toggleMute()
                }
            }
            VoicePhase.MUTED -> {
                if (cur.voiceState.privacyCurtainActive) {
                    exitPrivacyCurtain()
                } else {
                    voiceSessionController.toggleMute()
                }
            }
            VoicePhase.THINKING, VoicePhase.SPEAKING -> {
                voiceSessionController.interruptSpeaking()
            }
            VoicePhase.CONNECTING, VoicePhase.ROTATING -> {
                stopVoiceSession()
            }
        }
    }

    fun toggleMute() {
        voiceSessionController.toggleMute()
    }

    fun exitPrivacyCurtain() {
        voiceSessionController.exitPrivacyCurtain()
        approvalCoordinator.clearDeferredBanner()
    }

    fun startNewChat() {
        val profile = _uiState.value.activeProfile
        if (_uiState.value.voiceState.phase == VoicePhase.SPEAKING ||
            _uiState.value.voiceState.phase == VoicePhase.THINKING
        ) {
            voiceSessionController.interruptSpeaking()
        }
        turnRunner.resetSession(profile.wireName)
        transcriptsByProfile[profile]?.let { deque ->
            synchronized(deque) { deque.clear() }
        }
        _uiState.update { it.copy(transcriptTurns = emptyList()) }
        viewModelScope.launch {
            preferencesStore.setLastSessionId(profile, null)
        }
    }

    fun respondApproval(allow: Boolean) {
        viewModelScope.launch {
            approvalCoordinator.respondToActiveApproval(allow = allow)
        }
    }

    fun acceptStagedHostOverwrite() {
        viewModelScope.launch {
            stopVoiceSession()
            turnRunner.resetSession()
            transcriptsByProfile.clear()
            handoffReceiver.acceptStagedOverwrite()
            onRequestSurfaceRefresh()
        }
    }

    fun declineStagedHostOverwrite() {
        viewModelScope.launch {
            handoffReceiver.declineStagedOverwrite()
        }
    }

    fun pairManually(
        hostUrl: String,
        pairCode: String,
        spkiSha256: String? = null,
        allowInsecureLan: Boolean = false,
    ) {
        if (_uiState.value.manualPairingBusy) return
        val cleanedUrl = hostUrl.trim().trimEnd('/')
        val cleanedCode = pairCode.trim()
        if (cleanedUrl.isEmpty() || cleanedCode.isEmpty()) {
            _uiState.update { it.copy(manualPairingError = "Enter both host URL and pair code.") }
            return
        }
        val kind = when {
            cleanedUrl.contains(".ts.net", ignoreCase = true) || cleanedUrl.contains("://100.") -> EndpointKind.TAILSCALE
            cleanedUrl.contains("://192.168.") || cleanedUrl.contains("://10.") || cleanedUrl.contains("://172.") -> EndpointKind.LAN
            else -> EndpointKind.PUBLIC
        }
        val descriptor = EndpointDescriptor(
            url = cleanedUrl,
            kind = kind,
            spkiSha256 = spkiSha256?.trim()?.takeIf { it.isNotEmpty() },
        )

        _uiState.update {
            it.copy(
                manualPairingBusy = true,
                manualPairingError = null,
                rateLimitedSeconds = null,
            )
        }

        viewModelScope.launch {
            val outcome = try {
                restClient.pair(
                    endpoint = descriptor,
                    request = MobilePairRequest(
                        pairCode = cleanedCode,
                        platform = "android", // Mandatory backend Literal["android", "ios"] (`D7.2`)
                        deviceName = watchDeviceNameProvider(),
                        appVersion = "1.3.0",
                    ),
                    allowInsecureLan = allowInsecureLan,
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                PairOutcome.Failure(null, SecretRedactor.redact(t.message ?: "Pairing failed"))
            }

            when (outcome) {
                is PairOutcome.Success -> {
                    val resp = outcome.response
                    when (val scopeRes = resolveWatchProfileScope(resp.profileScope, resp.defaultProfile)) {
                        is ProfileScopeResolution.Unsupported -> {
                            _uiState.update {
                                it.copy(
                                    manualPairingBusy = false,
                                    manualPairingError = scopeRes.message,
                                )
                            }
                        }
                        is ProfileScopeResolution.Allowed -> {
                            val endpoints = resp.endpoints.ifEmpty { listOf(descriptor) }
                            transportAuthStore.registerServerOrigins(resp.serverId, endpoints.map { it.url })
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
                                serverName = resp.serverName.ifBlank { "Hermes" },
                                deviceId = resp.deviceId,
                                profileScope = resp.profileScope,
                                defaultProfile = resp.defaultProfile,
                                endpoints = endpoints,
                                allowInsecureLan = allowInsecureLan,
                                ownsDistinctDeviceId = true,
                            )
                            preferencesStore.savePairedHost(host, initialProfile = scopeRes.initialProfile)
                            _uiState.update {
                                it.copy(
                                    manualPairingBusy = false,
                                    manualPairingError = null,
                                    rateLimitedSeconds = null,
                                )
                            }
                            onRequestSurfaceRefresh()
                        }
                    }
                }

                is PairOutcome.RateLimited -> {
                    _uiState.update {
                        it.copy(
                            manualPairingBusy = false,
                            rateLimitedSeconds = outcome.retryAfterSeconds,
                            manualPairingError = "Retry in ${outcome.retryAfterSeconds}s",
                        )
                    }
                }

                is PairOutcome.InvalidOrExpiredCode -> {
                    _uiState.update {
                        it.copy(
                            manualPairingBusy = false,
                            manualPairingError = "Invalid or expired pair code.",
                        )
                    }
                }

                is PairOutcome.Failure -> {
                    _uiState.update {
                        it.copy(
                            manualPairingBusy = false,
                            manualPairingError = SecretRedactor.redact(outcome.message).ifBlank { "Unable to reach host." },
                        )
                    }
                }
            }
        }
    }

    fun setShowUnpairConfirm(show: Boolean) {
        _uiState.update { it.copy(showUnpairConfirm = show) }
    }

    /**
     * Unpairs the watch safely (`WAVE8_WEAR_SPEC.md` §2.3.3 `D7.3`, `REDCHECK-W4(e)`):
     * - Calls `DELETE /api/auth/devices/{device_id}` ONLY when `ownsDistinctDeviceId == true`.
     * - When `ownsDistinctDeviceId == false` (`CREDENTIAL_CLONE` from phone), wipes local Keystore
     *   and DataStore state ONLY so the phone's shared `device_id` is never revoked (`4401`).
     */
    fun confirmUnpair(onComplete: () -> Unit = {}) {
        val host = _uiState.value.pairedHost ?: run {
            setShowUnpairConfirm(false)
            return
        }
        setShowUnpairConfirm(false)
        stopVoiceSession()
        gatewayClient.disconnect()
        lastConnectedServerId = null

        viewModelScope.launch {
            try {
                if (host.ownsDistinctDeviceId && host.deviceId.isNotBlank() && host.endpoints.isNotEmpty()) {
                    withTimeoutOrNull(UNPAIR_REVOKE_TIMEOUT_MS) {
                        runCatching {
                            restClient.revokeDevice(
                                serverId = host.serverId,
                                endpoint = host.primaryEndpoint,
                                deviceId = host.deviceId,
                                allowInsecureLan = host.allowInsecureLan,
                            )
                        }
                    }
                }
            } finally {
                runCatching { credentialStore.deleteCredential(host.serverId) }
                runCatching { transportAuthStore.clearForServer(host.serverId) }
                runCatching { preferencesStore.clearHostAndSessions() }
                turnRunner.resetSession()
                transcriptsByProfile.clear()
                approvalCoordinator.clearDeferredBanner()
                _uiState.update {
                    it.copy(
                        pairedHost = null,
                        transcriptTurns = emptyList(),
                        pendingApproval = null,
                        deferredBannerMessage = null,
                        showUnpairConfirm = false,
                    )
                }
                onRequestSurfaceRefresh()
                onComplete()
            }
        }
    }

    class Factory(
        private val creator: () -> WearVoiceViewModel,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = creator() as T
    }

    companion object {
        const val DEFAULT_IDLE_LISTENING_TIMEOUT_MS = 45_000L
        const val MAX_TRANSCRIPT_ITEMS = 40
        private const val UNPAIR_REVOKE_TIMEOUT_MS = 3_000L
    }
}
