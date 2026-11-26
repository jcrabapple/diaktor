package com.hermes.android.ui.state

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.hermes.android.audio.VoicePhase
import com.hermes.android.audio.VoiceSessionState
import com.hermes.android.data.repository.CanonicalBotRosterResolver
import com.hermes.android.data.repository.GatewaySessionCoordinator
import com.hermes.android.data.repository.SettingsRepository
import com.hermes.android.database.HermesDatabaseStore
import com.hermes.android.database.SessionKey
import com.hermes.android.database.entity.PendingOutboundActionEntity
import com.hermes.android.database.entity.ProfileEntity
import com.hermes.android.database.entity.ServerEndpointEntity
import com.hermes.android.database.entity.ServerEntity
import com.hermes.android.database.entity.SessionEntity
import com.hermes.android.protocol.HermesJson
import com.hermes.android.protocol.auth.DeviceCredential
import com.hermes.android.protocol.auth.DeviceCredentialStore
import com.hermes.android.protocol.client.HermesRestClient
import com.hermes.android.protocol.client.PairOutcome
import com.hermes.android.protocol.model.ApprovalRespondParams
import com.hermes.android.protocol.model.EndpointDescriptor
import com.hermes.android.protocol.model.EndpointKind
import com.hermes.android.protocol.model.MobilePairRequest
import com.hermes.android.protocol.model.MobilePairResponse
import com.hermes.android.protocol.model.PromptSubmitParams
import com.hermes.android.protocol.model.SkinPayload
import com.hermes.android.protocol.model.ValueResult
import com.hermes.android.protocol.ws.ConnectionState
import com.hermes.android.protocol.ws.IncomingServerRequest
import com.hermes.android.protocol.ws.JsonRpcGatewayClient
import com.hermes.android.ui.theme.BuiltinSkins
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Primary application state controller unifying `:core:protocol`, `:core:database`, and `:core:audio`
 * hooks for the Wave 4 Instrument Deck shell.
 */
class HermesShellViewModel(
    private val store: HermesDatabaseStore,
    private val credentialStore: DeviceCredentialStore,
    private val restClient: HermesRestClient,
    private val gatewayClient: JsonRpcGatewayClient,
    val settingsRepository: SettingsRepository,
    private val onPrivacyCurtainChanged: ((active: Boolean) -> Unit)? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(HermesShellUiState())
    val uiState: StateFlow<HermesShellUiState> = _uiState.asStateFlow()

    private val openServerRequests = ConcurrentHashMap<String, IncomingServerRequest>()

    private val coordinator = GatewaySessionCoordinator(
        store = store,
        onSessionReclaimedCallback = { sessionId, reason ->
            handleGoneSession(sessionId, reason)
        },
        onSkinUpdatedCallback = { skin ->
            _uiState.update { it.copy(activeSkin = skin) }
        },
    )

    private var timelineJob: Job? = null
    private var sessionsJob: Job? = null
    private var profilesJob: Job? = null
    private var pendingRequestsJob: Job? = null
    private var lastEndpointKind: EndpointKind? = null

    init {
        observeGateway()
        observeServers()
        observeLaneB()
    }

    private fun observeGateway() {
        gatewayClient.registerServerRequestHandler { req ->
            openServerRequests[req.id] = req
            val serverId = _uiState.value.activeServer?.serverId ?: return@registerServerRequestHandler false
            val profile = _uiState.value.activeProfileName
            viewModelScope.launch {
                coordinator.onServerRequest(
                    serverId = serverId,
                    profileName = profile,
                    requestId = req.id,
                    payload = req.payload,
                )
            }
            true
        }

        viewModelScope.launch {
            gatewayClient.state.collect { conn ->
                val roaming = if (conn is ConnectionState.Connected) {
                    val prev = lastEndpointKind
                    lastEndpointKind = conn.endpoint.kind
                    if (prev != null && prev != conn.endpoint.kind) {
                        val label = when (conn.endpoint.kind) {
                            EndpointKind.TAILSCALE -> "Tailscale"
                            EndpointKind.LAN -> "LAN"
                            else -> conn.endpoint.kind.raw.replaceFirstChar { it.uppercaseChar() }
                        }
                        "Switched to $label endpoint"
                    } else {
                        null
                    }
                } else {
                    null
                }
                _uiState.update {
                    it.copy(
                        connectionState = conn,
                        roamingMessage = roaming ?: it.roamingMessage,
                    )
                }
                if (conn is ConnectionState.Connected) {
                    refreshProfilesAndFlushOutbox(conn.serverId)
                }
            }
        }

        viewModelScope.launch {
            gatewayClient.events.collect { event ->
                val serverId = _uiState.value.activeServer?.serverId ?: return@collect
                val profileName = _uiState.value.activeProfileName
                coordinator.onGatewayEvent(
                    serverId = serverId,
                    defaultProfileName = profileName,
                    event = event,
                )
            }
        }
    }

    private fun observeServers() {
        viewModelScope.launch {
            store.database.serverDao().observeServers().collect { servers ->
                val active = servers.firstOrNull { it.isActive } ?: servers.firstOrNull()
                val cachedSkin = active?.cachedSkinJson?.let { raw ->
                    runCatching { HermesJson.decodeFromString(SkinPayload.serializer(), raw) }.getOrNull()
                }
                _uiState.update { current ->
                    current.copy(
                        servers = servers,
                        activeServer = active,
                        activeSkin = cachedSkin ?: current.activeSkin,
                        showPairingScreen = servers.isEmpty() && current.showPairingScreen,
                    )
                }
                if (active != null) {
                    attachServerObservers(active)
                }
            }
        }
    }

    private fun observeLaneB() {
        viewModelScope.launch {
            coordinator.activeLaneBPrompt.collect { prompt ->
                val active = prompt != null
                onPrivacyCurtainChanged?.invoke(active)
                _uiState.update { current ->
                    current.copy(
                        activeLaneBPrompt = prompt,
                        voiceState = if (active && current.voiceState.isActive) {
                            current.voiceState.copy(
                                privacyCurtainActive = true,
                                isMuted = true,
                                phase = VoicePhase.MUTED,
                            )
                        } else if (!active && current.voiceState.privacyCurtainActive) {
                            current.voiceState.copy(privacyCurtainActive = false)
                        } else {
                            current.voiceState
                        },
                    )
                }
            }
        }
    }

    private fun attachServerObservers(server: ServerEntity) {
        profilesJob?.cancel()
        profilesJob = viewModelScope.launch {
            store.database.profileDao().observeProfiles(server.serverId).collect { profiles ->
                val chosenProfile = _uiState.value.activeProfileName.takeIf { name ->
                    profiles.any { it.name == name }
                } ?: profiles.firstOrNull { it.isDefault }?.name ?: server.defaultProfile
                _uiState.update {
                    it.copy(
                        profiles = profiles,
                        activeProfileName = chosenProfile,
                        activeModelLabel = profiles.firstOrNull { p -> p.name == chosenProfile }?.model
                            ?: it.activeModelLabel,
                    )
                }
                attachSessionObservers(server.serverId, chosenProfile)
            }
        }

        pendingRequestsJob?.cancel()
        pendingRequestsJob = viewModelScope.launch {
            store.database.pendingRequestDao().observeOpenRequestsForServer(server.serverId).collect { reqs ->
                _uiState.update { it.copy(pendingLaneARequests = reqs) }
            }
        }
    }

    private fun attachSessionObservers(serverId: String, profileName: String) {
        sessionsJob?.cancel()
        sessionsJob = viewModelScope.launch {
            store.database.sessionDao().observeSessions(serverId, profileName).collect { sessions ->
                val currentId = _uiState.value.activeSessionId
                val resolvedId = if (currentId != null && sessions.any { it.sessionId == currentId }) {
                    currentId
                } else {
                    sessions.firstOrNull()?.sessionId
                }
                _uiState.update { it.copy(sessions = sessions, activeSessionId = resolvedId) }
                if (resolvedId != null) {
                    observeTimelineFor(SessionKey(serverId, profileName, resolvedId))
                } else {
                    timelineJob?.cancel()
                    _uiState.update { it.copy(timeline = emptyList()) }
                }
            }
        }
    }

    private fun observeTimelineFor(key: SessionKey) {
        timelineJob?.cancel()
        timelineJob = viewModelScope.launch {
            store.observeTimeline(key).collect { items ->
                val streaming = items.any { it.status == "streaming" }
                _uiState.update { it.copy(timeline = items, isGenerating = streaming) }
            }
        }
    }

    fun updateComposerDraft(draft: String) {
        _uiState.update { it.copy(composerDraft = draft) }
    }

    fun updateSessionSearchQuery(query: String) {
        _uiState.update { it.copy(sessionSearchQuery = query) }
    }

    fun sendCurrentDraft() {
        val state = _uiState.value
        val text = state.composerDraft.trim()
        if (text.isEmpty()) return

        viewModelScope.launch {
            val serverId = state.activeServer?.serverId ?: LOCAL_OFFLINE_SERVER_ID
            val profileName = state.activeProfileName
            val sessionId = state.activeSessionId ?: createNewSessionInternal(serverId, profileName, title = text.take(48))
            val key = SessionKey(serverId, profileName, sessionId)
            val submissionId = "sub-${UUID.randomUUID()}"
            val nowMs = System.currentTimeMillis()

            _uiState.update { it.copy(composerDraft = "", goneSessionRescue = null) }

            store.commitUserMessage(
                key = key,
                itemId = "user:$submissionId",
                content = text,
                submissionId = submissionId,
                nowMs = nowMs,
            )

            val params = PromptSubmitParams(
                sessionId = sessionId,
                profile = profileName,
                text = text,
                submissionId = submissionId,
            )
            val payloadJson = HermesJson.encodeToString(PromptSubmitParams.serializer(), params)
            store.enqueueOutboundAction(
                PendingOutboundActionEntity(
                    idempotencyKey = submissionId,
                    serverId = serverId,
                    profileName = profileName,
                    sessionId = sessionId,
                    actionType = "prompt.submit",
                    payloadJson = payloadJson,
                    status = "queued",
                    createdAt = nowMs,
                )
            )

            if (_uiState.value.connectionState is ConnectionState.Connected) {
                runCatching {
                    gatewayClient.submitPrompt(params)
                }.onSuccess {
                    store.ackOutboundAction(submissionId)
                }.onFailure { err ->
                    val msg = err.message.orEmpty()
                    if (msg.contains("not_found", ignoreCase = true) || msg.contains("404")) {
                        // Restore draft so user never loses typed prompt on gone session!
                        _uiState.update { it.copy(composerDraft = text) }
                        handleGoneSession(sessionId, "session not found")
                    }
                }
            }
        }
    }

    fun createNewChat(carryDraft: String? = null) {
        viewModelScope.launch {
            val state = _uiState.value
            val serverId = state.activeServer?.serverId ?: LOCAL_OFFLINE_SERVER_ID
            val profileName = state.activeProfileName
            val newId = createNewSessionInternal(serverId, profileName, title = "New Chat")
            _uiState.update {
                it.copy(
                    activeSessionId = newId,
                    goneSessionRescue = null,
                    activeWorkspaceDestination = null,
                    composerDraft = carryDraft ?: it.composerDraft,
                )
            }
            observeTimelineFor(SessionKey(serverId, profileName, newId))
        }
    }

    fun continueGoneSessionInNewChat() {
        val draft = _uiState.value.composerDraft
        createNewChat(carryDraft = draft)
    }

    fun dismissGoneSessionRescue() {
        _uiState.update { it.copy(goneSessionRescue = null) }
    }

    fun selectSession(sessionId: String) {
        val serverId = _uiState.value.activeServer?.serverId ?: return
        val profileName = _uiState.value.activeProfileName
        _uiState.update {
            it.copy(
                activeSessionId = sessionId,
                activeWorkspaceDestination = null,
                goneSessionRescue = null,
            )
        }
        observeTimelineFor(SessionKey(serverId, profileName, sessionId))
    }

    /**
     * Switches active profile and navigates directly to its dynamically resolved canonical `"Bot Chat"`
     * (`docs/DESIGN.md` §5.3). Never pins stale IDs across compression/rotation boundaries.
     */
    fun openCanonicalBotChat(profile: ProfileEntity) {
        viewModelScope.launch {
            val serverId = profile.serverId
            val allProfileSessions = store.database.sessionDao().listSessions(serverId, profile.name)
            val resolvedBotId = CanonicalBotRosterResolver.resolveFromEntities(
                profileName = profile.name,
                canonicalHint = profile.canonicalBotSessionId,
                sessions = allProfileSessions,
            ) ?: createNewSessionInternal(
                serverId = serverId,
                profileName = profile.name,
                title = CanonicalBotRosterResolver.CANONICAL_BOT_CHAT_TITLE,
                isCanonicalBotChat = true,
            )

            _uiState.update {
                it.copy(
                    activeProfileName = profile.name,
                    activeSessionId = resolvedBotId,
                    activeWorkspaceDestination = null,
                    goneSessionRescue = null,
                )
            }
            attachSessionObservers(serverId, profile.name)
            observeTimelineFor(SessionKey(serverId, profile.name, resolvedBotId))
        }
    }

    fun handleGoneSession(sessionId: String, reason: String) {
        _uiState.update { current ->
            if (current.activeSessionId == sessionId || current.composerDraft.isNotBlank()) {
                current.copy(goneSessionRescue = GoneSessionRescue(sessionId, reason))
            } else {
                current
            }
        }
    }

    fun respondToLaneAApproval(requestId: String, choice: String, reason: String? = null) {
        viewModelScope.launch {
            val serverId = _uiState.value.activeServer?.serverId ?: return@launch
            val pending = _uiState.value.pendingLaneARequests.firstOrNull { it.requestId == requestId }
            val incoming = openServerRequests.remove(requestId)
            if (incoming != null) {
                incoming.respondTyped(
                    com.hermes.android.protocol.model.ApprovalClientResponse.serializer(),
                    com.hermes.android.protocol.model.ApprovalClientResponse(
                        choice = choice,
                        reason = reason?.takeIf { it.isNotBlank() },
                    ),
                )
            } else if (pending != null && pending.executionGeneration != null) {
                runCatching {
                    gatewayClient.respondApproval(
                        ApprovalRespondParams(
                            sessionId = pending.sessionId,
                            executionGeneration = pending.executionGeneration!!,
                            promptId = requestId,
                            choice = choice,
                        )
                    )
                }
            }
            store.resolvePendingServerRequest(serverId, requestId, status = "submitted")
        }
    }

    fun submitLaneBSecret(requestId: String, secretChars: CharArray) {
        try {
            val valueResult = ValueResult.consumeCharsAndZero(secretChars)
            val incoming = openServerRequests.remove(requestId)
            incoming?.respondTyped(ValueResult.serializer(), valueResult)
        } finally {
            secretChars.fill('\u0000')
            coordinator.clearVolatileLaneBPrompt(requestId)
        }
    }

    fun cancelLaneBSecret(requestId: String) {
        val incoming = openServerRequests.remove(requestId)
        incoming?.respondTyped(ValueResult.serializer(), ValueResult(""))
        coordinator.clearVolatileLaneBPrompt(requestId)
    }

    fun openWorkspaceHub(open: Boolean) {
        _uiState.update { it.copy(workspaceHubOpen = open) }
    }

    fun navigateToWorkspace(destination: WorkspaceDestination?) {
        _uiState.update {
            it.copy(
                activeWorkspaceDestination = destination,
                workspaceHubOpen = false,
                showPairingScreen = destination == WorkspaceDestination.PAIRING,
            )
        }
    }

    fun toggleRightContextPane() {
        _uiState.update { it.copy(rightContextPaneOpen = !it.rightContextPaneOpen) }
    }

    fun selectContextPaneTab(tab: ContextPaneTab) {
        _uiState.update { it.copy(contextPaneState = it.contextPaneState.copy(selectedTab = tab)) }
    }

    fun setDockState(dockState: LiveDockState) {
        _uiState.update {
            it.copy(
                dockState = dockState,
                inlineVoiceKeyboardOpen = if (dockState != LiveDockState.ACTIVE_MINI_BAR) false else it.inlineVoiceKeyboardOpen,
            )
        }
    }

    fun toggleInlineVoiceKeyboard() {
        _uiState.update { it.copy(inlineVoiceKeyboardOpen = !it.inlineVoiceKeyboardOpen) }
    }

    fun updateVoiceState(voiceState: VoiceSessionState) {
        _uiState.update { current ->
            val nextDock = when {
                voiceState.isActive && current.dockState == LiveDockState.TEXT_COMPOSER -> LiveDockState.ACTIVE_MINI_BAR
                !voiceState.isActive && current.dockState != LiveDockState.TEXT_COMPOSER -> LiveDockState.TEXT_COMPOSER
                else -> current.dockState
            }
            current.copy(voiceState = voiceState, dockState = nextDock)
        }
    }

    fun handleVoiceShortcutLaunch(micPermissionGranted: Boolean) {
        _uiState.update {
            it.copy(
                dockState = LiveDockState.FULL_VOICE_STAGE,
                launchedFromVoiceShortcut = true,
                micPermissionGranted = micPermissionGranted,
            )
        }
    }

    fun setPairingVisible(visible: Boolean) {
        _uiState.update { it.copy(showPairingScreen = visible) }
    }

    suspend fun pairHost(
        endpointUrl: String,
        pairCode: String,
        deviceName: String,
        spkiSha256: String? = null,
        allowInsecureLan: Boolean = false,
    ): PairOutcome {
        val kind = when {
            endpointUrl.contains(".ts.net", ignoreCase = true) || endpointUrl.contains("100.") -> EndpointKind.TAILSCALE
            endpointUrl.contains("192.168.") || endpointUrl.contains("10.") || endpointUrl.contains("172.") -> EndpointKind.LAN
            else -> EndpointKind.PUBLIC
        }
        val descriptor = EndpointDescriptor(
            url = endpointUrl.trim().trimEnd('/'),
            kind = kind,
            spkiSha256 = spkiSha256?.takeIf { it.isNotBlank() },
        )
        val outcome = restClient.pair(
            endpoint = descriptor,
            request = MobilePairRequest(
                pairCode = pairCode.trim(),
                deviceName = deviceName.trim().ifBlank { "Android Device" },
                appVersion = "2.2",
            ),
            allowInsecureLan = allowInsecureLan,
        )
        if (outcome is PairOutcome.Success) {
            persistPairedHost(outcome.response, descriptor, allowInsecureLan)
        }
        return outcome
    }

    fun retryConnection() {
        val server = _uiState.value.activeServer ?: return
        viewModelScope.launch {
            val endpoints = store.database.serverDao().getEndpoints(server.serverId)
            if (endpoints.isEmpty()) return@launch
            val allowLan = endpoints.any { it.allowInsecureLan }
            gatewayClient.connect(
                serverId = server.serverId,
                endpoints = endpoints.map {
                    EndpointDescriptor(
                        url = it.url,
                        kind = EndpointKind(it.kind),
                        spkiSha256 = it.spkiSha256,
                    )
                },
                allowInsecureLan = allowLan,
            )
        }
    }

    fun clearRoamingMessage() {
        _uiState.update { it.copy(roamingMessage = null) }
    }

    fun previewSkin(skin: SkinPayload) {
        _uiState.update { it.copy(activeSkin = skin) }
    }

    private suspend fun persistPairedHost(
        response: MobilePairResponse,
        primaryEndpoint: EndpointDescriptor,
        allowInsecureLan: Boolean,
    ) {
        credentialStore.saveCredential(
            DeviceCredential(
                serverId = response.serverId,
                deviceId = response.deviceId,
                bearerToken = response.bearerToken,
                profileScope = response.profileScope,
                defaultProfile = response.defaultProfile,
            )
        )
        val now = System.currentTimeMillis()
        val serverEntity = ServerEntity(
            serverId = response.serverId,
            serverName = response.serverName,
            deviceId = response.deviceId,
            defaultProfile = response.defaultProfile,
            profileScope = response.profileScope,
            isActive = true,
            lastConnectedAt = now,
        )
        val endpointEntities = (response.endpoints.ifEmpty { listOf(primaryEndpoint) })
            .distinctBy { it.url }
            .mapIndexed { idx, ep ->
                ServerEndpointEntity(
                    serverId = response.serverId,
                    url = ep.url,
                    kind = ep.kind.raw,
                    spkiSha256 = ep.spkiSha256 ?: primaryEndpoint.spkiSha256.takeIf { ep.url == primaryEndpoint.url },
                    allowInsecureLan = allowInsecureLan && ep.url.startsWith("http://", ignoreCase = true),
                    priority = idx,
                )
            }
        store.upsertServerWithEndpoints(serverEntity, endpointEntities)
        store.upsertProfile(
            ProfileEntity(
                serverId = response.serverId,
                name = response.defaultProfile,
                displayName = response.defaultProfile,
                isDefault = true,
                updatedAt = now,
            )
        )
        gatewayClient.connect(
            serverId = response.serverId,
            endpoints = endpointEntities.map {
                EndpointDescriptor(it.url, EndpointKind(it.kind), it.spkiSha256)
            },
            allowInsecureLan = allowInsecureLan,
        )
    }

    private suspend fun refreshProfilesAndFlushOutbox(serverId: String) {
        runCatching { gatewayClient.listProfiles(includeSessions = true) }
            .onSuccess { list -> coordinator.ingestProfilesList(serverId, list) }

        val queued = store.database.outboundActionDao().listPendingForServer(serverId)
        for (action in queued) {
            if (action.actionType == "prompt.submit") {
                val params = runCatching {
                    HermesJson.decodeFromString(PromptSubmitParams.serializer(), action.payloadJson)
                }.getOrNull() ?: continue
                runCatching { gatewayClient.submitPrompt(params) }
                    .onSuccess { store.ackOutboundAction(action.idempotencyKey) }
            }
        }
    }

    private suspend fun createNewSessionInternal(
        serverId: String,
        profileName: String,
        title: String,
        isCanonicalBotChat: Boolean = false,
    ): String {
        val now = System.currentTimeMillis()
        if (store.database.serverDao().getServer(serverId) == null) {
            store.database.serverDao().upsertServer(
                ServerEntity(
                    serverId = serverId,
                    serverName = "Hermes Host",
                    deviceId = "local",
                    defaultProfile = profileName,
                    isActive = true,
                    lastConnectedAt = now,
                )
            )
        }
        if (store.database.profileDao().getProfile(serverId, profileName) == null) {
            store.upsertProfile(
                ProfileEntity(
                    serverId = serverId,
                    name = profileName,
                    displayName = profileName,
                    isDefault = true,
                    updatedAt = now,
                )
            )
        }
        val sessionId = "local-${UUID.randomUUID().toString().take(12)}"
        store.upsertSession(
            SessionEntity(
                serverId = serverId,
                profileName = profileName,
                sessionId = sessionId,
                storedSessionId = sessionId,
                title = title,
                isCanonicalBotChat = isCanonicalBotChat,
                startedAt = now,
                lastActiveAt = now,
            )
        )
        return sessionId
    }

    companion object {
        private const val LOCAL_OFFLINE_SERVER_ID = "local_offline_host"
    }
}

class HermesShellViewModelFactory(
    private val store: HermesDatabaseStore,
    private val credentialStore: DeviceCredentialStore,
    private val restClient: HermesRestClient,
    private val gatewayClient: JsonRpcGatewayClient,
    private val settingsRepository: SettingsRepository,
    private val onPrivacyCurtainChanged: ((active: Boolean) -> Unit)? = null,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return HermesShellViewModel(
            store = store,
            credentialStore = credentialStore,
            restClient = restClient,
            gatewayClient = gatewayClient,
            settingsRepository = settingsRepository,
            onPrivacyCurtainChanged = onPrivacyCurtainChanged,
        ) as T
    }
}
