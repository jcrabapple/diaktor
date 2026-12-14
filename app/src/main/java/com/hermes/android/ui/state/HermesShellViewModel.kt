package com.hermes.android.ui.state

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.hermes.android.applock.ProfileLockStore
import com.hermes.android.audio.VoicePhase
import com.hermes.android.push.NotificationActionRegistry
import com.hermes.android.protocol.model.ServerRequestPayload
import com.hermes.android.audio.VoiceSessionState
import com.hermes.android.audio.chained.SpokenApprovalDecision
import com.hermes.android.audio.chained.parseSpokenApproval
import com.hermes.android.audio.chained.parseSpokenClarifyChoice
import com.hermes.android.audio.dictation.DictationDraftMerger
import com.hermes.android.audio.dictation.DictationState
import com.hermes.android.audio.readaloud.ReadAloudState
import com.hermes.android.data.repository.CanonicalBotRosterResolver
import com.hermes.android.data.repository.DraftStore
import com.hermes.android.data.repository.GatewaySessionCoordinator
import com.hermes.android.data.repository.SettingsRepository
import com.hermes.android.data.repository.SlashUsageStore
import com.hermes.android.data.repository.ThinkingVerbosity
import com.hermes.android.data.repository.ToolCallLayout
import com.hermes.android.data.repository.ToolCallVerbosity
import com.hermes.android.ui.theme.ThemePolarity
import com.hermes.android.ui.theme.ThemeSource
import kotlinx.coroutines.flow.first
import com.hermes.android.os.ImageAttachmentEncoder
import com.hermes.android.os.SharedAttachment
import com.hermes.android.protocol.client.DownloadedHostFile
import com.hermes.android.database.HermesDatabaseStore
import com.hermes.android.database.LocalSessionIds
import com.hermes.android.database.SessionKey
import com.hermes.android.database.entity.PendingOutboundActionEntity
import com.hermes.android.database.entity.ProfileEntity
import com.hermes.android.database.entity.ServerEndpointEntity
import com.hermes.android.database.entity.ServerEntity
import com.hermes.android.database.entity.SessionEntity
import com.hermes.android.database.security.DatabaseSecretGuard
import com.hermes.android.protocol.HermesJson
import com.hermes.android.protocol.auth.DeviceCredential
import com.hermes.android.protocol.auth.DeviceCredentialStore
import com.hermes.android.protocol.client.HermesRestClient
import com.hermes.android.protocol.client.PairOutcome
import com.hermes.android.protocol.client.RestApiException
import com.hermes.android.protocol.model.ApprovalRespondParams
import com.hermes.android.protocol.model.CanonicalAttachment
import com.hermes.android.protocol.model.CanonicalModelOverride
import com.hermes.android.protocol.model.CompletionItem
import com.hermes.android.protocol.model.EndpointDescriptor
import com.hermes.android.protocol.model.EndpointKind
import com.hermes.android.protocol.model.GatewayEvent
import com.hermes.android.protocol.model.GeminiLiveTokenRequest
import com.hermes.android.protocol.model.JsonRpcGatewayException
import com.hermes.android.protocol.model.MobilePairRequest
import com.hermes.android.protocol.model.MobilePairResponse
import com.hermes.android.protocol.model.ProfileCreateRequest
import com.hermes.android.protocol.model.PromptSubmitParams
import com.hermes.android.protocol.model.Room
import com.hermes.android.protocol.model.RoomAttachmentBytes
import com.hermes.android.protocol.model.RoomAttachmentManifestItem
import com.hermes.android.protocol.model.RoomEvent
import com.hermes.android.protocol.model.RoomMemberInput
import com.hermes.android.protocol.model.RoomPendingAction
import com.hermes.android.protocol.model.SessionMutateParams
import com.hermes.android.protocol.model.SessionPatchRequest
import com.hermes.android.protocol.model.SkinPayload
import com.hermes.android.protocol.model.ToolsetSummary
import com.hermes.android.protocol.model.ValueResult
import com.hermes.android.protocol.model.VoiceConfigResponse
import com.hermes.android.protocol.model.VoiceEndpointChannelConfig
import com.hermes.android.protocol.model.VoiceLiveStatusResponse
import com.hermes.android.protocol.ws.ConnectionState
import com.hermes.android.protocol.ws.IncomingServerRequest
import com.hermes.android.protocol.ws.JsonRpcGatewayClient
import com.hermes.android.protocol.ws.ServerRequestHandler
import com.hermes.android.ui.controlplane.ConnectionDiagnosticsState
import com.hermes.android.ui.controlplane.ControlPlaneUiState
import com.hermes.android.ui.controlplane.DiagnosticStep
import com.hermes.android.ui.controlplane.DiagnosticStepStatus
import com.hermes.android.ui.controlplane.GeminiLiveValidationState
import com.hermes.android.ui.controlplane.GeminiLiveValidationStatus
import com.hermes.android.ui.controlplane.VoiceEngineOption
import com.hermes.android.ui.controlplane.VoiceProfileWizardConfig
import com.hermes.android.ui.controlplane.VoiceRecommendationItem
import com.hermes.android.ui.controlplane.buildConnectionFixHint
import com.hermes.android.ui.dock.ActiveComposerTrigger
import com.hermes.android.ui.dock.ComposerAttachmentChip
import com.hermes.android.ui.dock.ComposerTriggerDetector
import com.hermes.android.ui.theme.BuiltinSkins
import com.hermes.android.os.SharePayloadExtractor
import com.hermes.android.os.SharedDraft
import com.hermes.android.ui.workspace.ArtifactItem
import com.hermes.android.ui.workspace.FilesGitUiState
import com.hermes.android.ui.workspace.TerminalStreamEntry
import java.io.File
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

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
    private val draftStore: DraftStore? = null,
    private val slashUsageStore: SlashUsageStore? = null,
    private val profileLockStore: ProfileLockStore? = null,
    private val serverTransportAuthStore: com.hermes.android.security.ServerTransportAuthStore? = null,
    private val onBackgroundApprovalArrived: ((requestId: String, profileName: String, sessionId: String?, title: String, preview: String) -> Unit)? = null,
    private val onBackgroundReplyArrived: ((profileName: String, sessionId: String, title: String, preview: String) -> Unit)? = null,
    private val onBackgroundLiveTurnUpdate: ((active: Boolean, title: String, statusText: String, progress: Int?, sessionId: String?, profileName: String?) -> Unit)? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        HermesShellUiState(
            activeWorkspaceDestination = WorkspaceDestination.HOME,
            lockedProfileName = profileLockStore?.readLockedProfile(),
            activeProfileName = profileLockStore?.readLockedProfile() ?: "default",
            serversLoaded = false,
            suppressInitialConnectBanner = true,
        )
    )
    val uiState: StateFlow<HermesShellUiState> = _uiState.asStateFlow()

    private val openServerRequests = ConcurrentHashMap<String, IncomingServerRequest>()
    private val inFlightApprovals = java.util.Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    private val outboxMutex = kotlinx.coroutines.sync.Mutex()
    private val sendInFlight = java.util.concurrent.atomic.AtomicBoolean(false)
    private val dictationDraftMerger = DictationDraftMerger()
    private var completionJob: Job? = null
    private var outboundObserverJob: Job? = null
    private var diagnosticsJob: Job? = null
    private var smartReplyPollJob: Job? = null
    private val smartRepliesInstallInFlight = java.util.concurrent.atomic.AtomicBoolean(false)
    private val dismissedSmartReplies = ConcurrentHashMap<String, String>()
    private val nextPromptPluginCache = ConcurrentHashMap<String, Pair<Boolean, Long>>()
    // Tracks (profileName -> Set<sessionId>) currently subscribed via session.create / session.resume
    // on the active WS connection; cleared whenever the WS disconnects so re-attach runs on reconnect.
    private val subscribedServerSessions = ConcurrentHashMap<String, MutableSet<String>>()
    // Maps sessionId -> owning profileName so cross-profile events/approvals never write into the wrong profile.
    private val sessionProfileIndex = ConcurrentHashMap<String, String>()
    // Preserves unsent composer drafts per conversation across chat/profile switches.
    private val perSessionDrafts = ConcurrentHashMap<String, String>()
    // Preserves staged attachment chips per conversation so shared files never leak into another chat.
    private val perSessionAttachments = ConcurrentHashMap<String, List<ComposerAttachmentChip>>()
    // Preserves measured context window & usage snapshots per session across chat/profile switches.
    private val perSessionUsage = ConcurrentHashMap<String, SessionUsageSnapshot>()
    // Tracks the last seen timeline itemId per session so opening an unread chat places a "New messages" watermark accurately.
    private val lastReadItemIdBySession = ConcurrentHashMap<String, String>()
    private val pendingUnreadWatermarkForSession = ConcurrentHashMap<String, Boolean>()
    // Snapshot of pre-restore settings so the user can Undo an encrypted backup restore in one tap.
    private var previousBackupSettingsSnapshot: com.hermes.android.security.EncryptedBackupCodec.BackupSettingsSnapshot? = null
    // Retains failed / SESSION_NOT_OWNED pending entries per session for the Pending Messages rescue sheet.
    private val failedPendingBySession = ConcurrentHashMap<String, ConcurrentHashMap<String, PendingMessageEntry>>()
    // Tracks whether Room has emitted the initial server list so cold-start Direct Share waits for real serverId.
    @Volatile
    private var serversLoaded: Boolean = false
    private val pendingSharedDraft = java.util.concurrent.atomic.AtomicReference<SharedDraft?>(null)
    private val pendingNotificationTarget = java.util.concurrent.atomic.AtomicReference<Pair<String?, String?>?>(null)
    @Volatile
    private var pendingHydratingSessionId: String? = null
    private var profileSwitchJob: Job? = null
    private var sessionsRefreshJob: Job? = null
    private var sessionsChangedDebounceJob: Job? = null
    private var groupRoomPollJob: Job? = null
    private var groupRoomsChangedDebounceJob: Job? = null
    private val groupRoomSyncMutex = kotlinx.coroutines.sync.Mutex()
    private val gatewayNoticeTimers = ConcurrentHashMap<String, Job>()
    private val serverQueuedBySession = ConcurrentHashMap<String, ConcurrentHashMap<String, PendingMessageEntry>>()
    private var projectsRefreshJob: Job? = null
    private var hostConfigRefreshJob: Job? = null
    private var accountUsageRefreshJob: Job? = null
    private var filesGitRefreshJob: Job? = null
    private var groupRoomsListRefreshJob: Job? = null
    private var lastObservedServerId: String? = null
    private val perRoomDrafts = ConcurrentHashMap<String, String>()
    private val perRoomAttachments = ConcurrentHashMap<String, List<ComposerAttachmentChip>>()
    // Lightweight destination history so Home -> Settings -> Back returns to Home, and Settings -> Pairing -> Back returns to Settings.
    private val workspaceBackStack = ArrayDeque<WorkspaceDestination?>()
    // Tombstones for sessions currently being deleted (value = Long.MAX_VALUE) or recently deleted
    // (value = grace expiry epoch ms) so in-flight list/profile refreshes cannot resurrect them.
    private val pendingDeletedSessions = ConcurrentHashMap<String, Long>()
    // Bidirectional mapping between durable stored session IDs (Room / REST `/api/sessions`) and
    // ephemeral WS runtime `session_id`s minted by `session.resume` / `session.create`.
    private val runtimeToStoredSessionId = ConcurrentHashMap<String, String>()
    private val storedToRuntimeSessionId = ConcurrentHashMap<String, String>()
    @Volatile
    private var lastConnectedGeneration: Long = -1L

    private fun clearGatewaySessionCaches() {
        subscribedServerSessions.clear()
        runtimeToStoredSessionId.clear()
        storedToRuntimeSessionId.clear()
    }

    private fun evictSessionAttachment(profileName: String, sessionId: String) {
        subscribedServerSessions[profileName]?.remove(sessionId)
        val removedRuntime = storedToRuntimeSessionId.remove(sessionId)
        if (removedRuntime != null) {
            runtimeToStoredSessionId.remove(removedRuntime)
        }
        val removedStored = runtimeToStoredSessionId.remove(sessionId)
        if (removedStored != null) {
            subscribedServerSessions[profileName]?.remove(removedStored)
            storedToRuntimeSessionId.remove(removedStored)
        }
    }

    private fun recordSessionIdAlias(storedId: String, runtimeId: String) {
        if (storedId.isBlank() || runtimeId.isBlank()) return
        storedToRuntimeSessionId[storedId] = runtimeId
        if (runtimeId != storedId) {
            runtimeToStoredSessionId[runtimeId] = storedId
        }
    }

    private fun resolveStoredSessionId(rawId: String): String =
        runtimeToStoredSessionId[rawId] ?: rawId

    private fun resolveRuntimeSessionId(storedId: String): String =
        storedToRuntimeSessionId[storedId] ?: storedId

    private fun isSessionTombstoned(sessionId: String?): Boolean {
        val id = sessionId?.takeIf { it.isNotBlank() } ?: return false
        val expiry = pendingDeletedSessions[id] ?: return false
        if (expiry == Long.MAX_VALUE) return true
        if (System.currentTimeMillis() < expiry) return true
        pendingDeletedSessions.remove(id, expiry)
        return false
    }

    private fun normalizeEpochMs(raw: Double?): Long {
        if (raw == null || !raw.isFinite() || raw <= 0.0) return 0L
        return if (raw > 1e12) raw.toLong() else (raw * 1000.0).toLong()
    }

    private fun isMissingMutationSnapshotRoute(err: Throwable): Boolean {
        if (err !is RestApiException || err.statusCode != 404) return false
        val msg = err.message.orEmpty()
        return msg.contains("Not Found", ignoreCase = true) ||
            msg.contains("No such API endpoint", ignoreCase = true)
    }

    private val coordinator = GatewaySessionCoordinator(
        store = store,
        onSessionReclaimedCallback = { sessionId, reason ->
            handleGoneSession(sessionId, reason)
        },
        onSkinUpdatedCallback = { _ ->
            // App theme defaults to Tokyo Night and respects the user's selected theme in Settings.
        },
        isSessionPendingDelete = ::isSessionTombstoned,
        resolveCanonicalSessionId = ::resolveStoredSessionId,
    )

    private var timelineJob: Job? = null
    private var sessionsJob: Job? = null
    private var profilesJob: Job? = null
    private var pendingRequestsJob: Job? = null
    private var initialConnectGraceJob: Job? = null
    private var lastEndpointKind: EndpointKind? = null
    @Volatile
    private var inEphemeralNewChat: Boolean = false
    private var registeredServerRequestHandler: ServerRequestHandler? = null

    init {
        armConnectBannerGrace()
        observePersistedTheme()
        observeGateway()
        observeServers()
        observeLaneB()
    }

    private fun armConnectBannerGrace(durationMs: Long = INITIAL_CONNECT_BANNER_GRACE_MS) {
        initialConnectGraceJob?.cancel()
        _uiState.update { it.copy(suppressInitialConnectBanner = true) }
        initialConnectGraceJob = viewModelScope.launch {
            delay(durationMs)
            _uiState.update { current ->
                if (current.suppressInitialConnectBanner) {
                    current.copy(suppressInitialConnectBanner = false)
                } else {
                    current
                }
            }
        }
    }

    private fun clearConnectBannerGrace() {
        initialConnectGraceJob?.cancel()
        initialConnectGraceJob = null
        _uiState.update { current ->
            if (current.suppressInitialConnectBanner) {
                current.copy(suppressInitialConnectBanner = false)
            } else {
                current
            }
        }
    }

    override fun onCleared() {
        registeredServerRequestHandler?.let { handler ->
            gatewayClient.unregisterServerRequestHandler(handler)
        }
        registeredServerRequestHandler = null
        openServerRequests.keys.forEach { NotificationActionRegistry.openApprovalRequests.remove(it) }
        openServerRequests.clear()
        super.onCleared()
    }

    private fun observePersistedTheme() {
        viewModelScope.launch {
            settingsRepository.settings.collect { settings ->
                val resolvedSkin = settings.customThemes.firstOrNull { it.id == settings.previewSkinName }?.toSkinPayload()
                    ?: com.hermes.android.ui.theme.BuiltinSkins.findByName(settings.previewSkinName)
                    ?: com.hermes.android.ui.theme.BuiltinSkins.nous
                _uiState.update { current ->
                    val skinChanged = current.activeSkin != resolvedSkin || current.customThemes != settings.customThemes
                    val engineChanged = current.voiceSetup.selectedEngine != settings.voiceEnginePreference
                    val profileChanged = current.voiceSetup.selectedVoiceProfile != settings.preferredVoiceProfile ||
                        current.preferredVoiceProfile != settings.preferredVoiceProfile
                    val smartChanged = current.smartStartEnabled != settings.smartStartEnabled ||
                        current.smartStartInstruction != settings.smartStartInstruction ||
                        current.shortAnswersEnabled != settings.shortAnswersEnabled ||
                        current.readingPreferences != settings.readingPreferences ||
                        current.smartRepliesEnabled != settings.smartRepliesEnabled ||
                        current.interactiveCardsEnabled != settings.interactiveCardsEnabled
                    val presetsChanged = current.parity.modelPresets != settings.modelPresets
                    val starredChanged = current.starredModels != settings.starredModels
                    if (!skinChanged && !engineChanged && !profileChanged && !smartChanged && !presetsChanged && !starredChanged) current
                    else current.copy(
                        activeSkin = resolvedSkin,
                        customThemes = settings.customThemes,
                        preferredVoiceProfile = settings.preferredVoiceProfile,
                        smartStartEnabled = settings.smartStartEnabled,
                        smartStartInstruction = settings.smartStartInstruction,
                        shortAnswersEnabled = settings.shortAnswersEnabled,
                        readingPreferences = settings.readingPreferences,
                        smartRepliesEnabled = settings.smartRepliesEnabled,
                        interactiveCardsEnabled = settings.interactiveCardsEnabled,
                        smartReplySuggestion = if (settings.smartRepliesEnabled) current.smartReplySuggestion else null,
                        starredModels = settings.starredModels,
                        voiceSetup = current.voiceSetup.copy(
                            selectedEngine = settings.voiceEnginePreference,
                            selectedVoiceProfile = settings.preferredVoiceProfile,
                        ),
                        parity = current.parity.copy(modelPresets = settings.modelPresets),
                    )
                }
            }
        }
    }

    private suspend fun resolveProfileForSession(
        serverId: String,
        sessionId: String?,
        fallbackProfile: String,
    ): String {
        val sid = sessionId?.takeIf { it.isNotBlank() } ?: return fallbackProfile
        sessionProfileIndex[sid]?.let { return it }
        val fromDb = runCatching {
            store.database.sessionDao().findProfileForSession(serverId, sid)
        }.getOrNull()?.takeIf { it.isNotBlank() }
        if (fromDb != null) {
            sessionProfileIndex[sid] = fromDb
            return fromDb
        }
        return fallbackProfile
    }

    private fun observeGateway() {
        val handler = ServerRequestHandler { req ->
            openServerRequests[req.id] = req
            if (req.payload is ServerRequestPayload.Approval) {
                NotificationActionRegistry.openApprovalRequests[req.id] = req
            }
            val serverId = _uiState.value.activeServer?.serverId ?: return@ServerRequestHandler false
            val fallbackProfile = _uiState.value.activeProfileName
            val reqSessionId = req.payload.sessionId?.takeIf { it.isNotBlank() }
            val fallbackSessionId = _uiState.value.activeSessionId
            viewModelScope.launch {
                val targetProfile = resolveProfileForSession(serverId, reqSessionId, fallbackProfile)
                coordinator.onServerRequest(
                    serverId = serverId,
                    profileName = targetProfile,
                    requestId = req.id,
                    payload = req.payload,
                )
                if (!NotificationActionRegistry.isAppInForeground) {
                    when (val p = req.payload) {
                        is ServerRequestPayload.Approval -> {
                            val title = "Approval: ${p.toolName?.takeIf { it.isNotBlank() } ?: "Tool"}"
                            val preview = p.command.takeIf { it.isNotBlank() }
                                ?: p.description.takeIf { it.isNotBlank() }
                                ?: "Action requires approval"
                            onBackgroundApprovalArrived?.invoke(
                                req.id,
                                targetProfile,
                                reqSessionId ?: fallbackSessionId,
                                title,
                                preview,
                            )
                        }
                        is ServerRequestPayload.Clarify -> {
                            val firstQ = p.questions.firstOrNull()?.question?.takeIf { it.isNotBlank() }
                                ?: "Hermes has a question for you"
                            onBackgroundApprovalArrived?.invoke(
                                req.id,
                                targetProfile,
                                reqSessionId ?: fallbackSessionId,
                                "Question from Hermes",
                                firstQ,
                            )
                        }
                        else -> Unit
                    }
                }
            }
            true
        }
        registeredServerRequestHandler = handler
        gatewayClient.registerServerRequestHandler(handler)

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
                val clearGraceNow = conn is ConnectionState.Connected ||
                    conn is ConnectionState.AuthRevoked ||
                    (conn is ConnectionState.Reconnecting && conn.attempt >= 2)
                if (clearGraceNow) {
                    initialConnectGraceJob?.cancel()
                    initialConnectGraceJob = null
                }
                _uiState.update {
                    it.copy(
                        connectionState = conn,
                        suppressInitialConnectBanner = if (clearGraceNow) false else it.suppressInitialConnectBanner,
                        roamingMessage = roaming ?: it.roamingMessage,
                    )
                }
                if (conn is ConnectionState.Connected) {
                    if (conn.connectionGeneration != lastConnectedGeneration) {
                        lastConnectedGeneration = conn.connectionGeneration
                        clearGatewaySessionCaches()
                    }
                    refreshProfilesAndFlushOutbox(conn.serverId)
                    refreshRecentSessionsForActiveProfile()
                    refreshGroupRooms()
                    refreshActiveModelInfo()
                    if (_uiState.value.activeWorkspaceDestination == WorkspaceDestination.HOME) {
                        refreshHomeOverview()
                    }
                    val activeSid = _uiState.value.activeSessionId
                    if (!activeSid.isNullOrBlank()) {
                        hydrateServerSessionHistoryIfConnected(
                            serverId = conn.serverId,
                            profileName = _uiState.value.activeProfileName,
                            sessionId = activeSid,
                        )
                    }
                } else {
                    lastConnectedGeneration = -1L
                    clearGatewaySessionCaches()
                    // P0-A: drop stale channel request handles on disconnect so both in-app and
                    // notification shade replies fall back to `approval.respond` RPC instead of
                    // writing to a dead queue!
                    openServerRequests.keys.forEach { NotificationActionRegistry.openApprovalRequests.remove(it) }
                    openServerRequests.clear()
                    // ARCH-H3: clear dead Lane B privacy curtain & stop background smart-reply polling.
                    coordinator.clearVolatileLaneBPrompt()
                    smartReplyPollJob?.cancel()
                    smartReplyPollJob = null
                    stopGroupRoomPolling()
                    serverQueuedBySession.clear()
                    onBackgroundLiveTurnUpdate?.invoke(false, "", "", null, _uiState.value.activeSessionId, _uiState.value.activeProfileName)
                    _uiState.value.activeServer?.serverId?.let { activeServerId ->
                        viewModelScope.launch {
                            runCatching { store.clearRunningSessions(activeServerId) }
                        }
                    }
                }
            }
        }

        viewModelScope.launch {
            gatewayClient.events.collect { event ->
                val serverId = _uiState.value.activeServer?.serverId ?: return@collect
                val canonicalEventSessionId = event.meta.sessionId
                    .takeIf { it.isNotBlank() }
                    ?.let(::resolveStoredSessionId)
                val profileName = resolveProfileForSession(
                    serverId = serverId,
                    sessionId = canonicalEventSessionId,
                    fallbackProfile = _uiState.value.activeProfileName,
                )
                try {
                    coordinator.onGatewayEvent(
                        serverId = serverId,
                        defaultProfileName = profileName,
                        event = event,
                    )
                    handleWorkspaceStreamEvent(event)
                } catch (err: Throwable) {
                    if (err is kotlinx.coroutines.CancellationException) throw err
                    runCatching {
                        android.util.Log.e(
                            "DiaktorGateway",
                            "Gateway event handling failed (${event::class.simpleName}, session=$canonicalEventSessionId): ${err.message}",
                            err,
                        )
                    }
                }
            }
        }
    }

    private fun isEventForActiveSession(event: GatewayEvent): Boolean {
        val eventSid = event.meta.sessionId
        if (eventSid.isBlank()) return true
        val activeSid = _uiState.value.activeSessionId ?: return false
        return eventSid == activeSid ||
            eventSid == resolveRuntimeSessionId(activeSid) ||
            resolveStoredSessionId(eventSid) == activeSid
    }

    private fun handleWorkspaceStreamEvent(event: GatewayEvent) {
        when (event) {
            is GatewayEvent.TerminalOutput -> {
                if (!isEventForActiveSession(event)) return
                val pid = event.payload.processId
                val chunk = event.payload.chunk
                _uiState.update { current ->
                    val existing = current.terminalStreams.firstOrNull { it.processId == pid }
                    val updatedStreams = if (existing == null) {
                        current.terminalStreams + TerminalStreamEntry(pid, chunk)
                    } else {
                        current.terminalStreams.map {
                            if (it.processId == pid) it.copy(output = (it.output + chunk).takeLast(16_384)) else it
                        }
                    }
                    val lines = (current.contextPaneState.liveStreamLines + chunk.lines().filter { it.isNotBlank() }).takeLast(40)
                    current.copy(
                        terminalStreams = updatedStreams,
                        contextPaneState = current.contextPaneState.copy(liveStreamLines = lines),
                    )
                }
            }
            is GatewayEvent.TerminalClose -> {
                if (!isEventForActiveSession(event)) return
                val pid = event.payload.processId
                _uiState.update { current ->
                    current.copy(
                        terminalStreams = current.terminalStreams.map {
                            if (it.processId == pid) it.copy(isClosed = true) else it
                        }
                    )
                }
            }
            is GatewayEvent.BackgroundTaskEvent -> {
                if (!isEventForActiveSession(event)) return
                val payload = event.payload
                val taskId = payload.effectiveTaskId.ifBlank { "bg-${System.currentTimeMillis()}" }
                val nextStatus = when (event.eventType) {
                    "background.start" -> "running"
                    "background.failed" -> "failed"
                    else -> if (!payload.error.isNullOrBlank()) "failed" else "completed"
                }
                _uiState.update { cur ->
                    val existing = cur.tier2.backgroundTasks
                    val idx = existing.indexOfFirst { it.taskId == taskId }
                    val updated = if (idx >= 0) {
                        existing.toMutableList().apply {
                            val old = this[idx]
                            this[idx] = old.copy(
                                prompt = payload.prompt?.takeIf { it.isNotBlank() } ?: old.prompt,
                                status = nextStatus,
                                output = payload.effectiveOutput.ifBlank { old.output },
                                error = payload.error ?: old.error,
                            )
                        }
                    } else {
                        (existing + BackgroundTaskUiItem(
                            taskId = taskId,
                            prompt = payload.prompt?.takeIf { it.isNotBlank() } ?: "Background task",
                            status = nextStatus,
                            output = payload.effectiveOutput,
                            error = payload.error,
                        )).takeLast(8)
                    }
                    cur.copy(tier2 = cur.tier2.copy(backgroundTasks = updated))
                }
            }
            is GatewayEvent.SessionControlUpdated -> {
                val activeSid = _uiState.value.activeSessionId
                val eventSid = event.meta.sessionId
                if (activeSid == null || eventSid.isBlank() || eventSid == activeSid || eventSid == resolveRuntimeSessionId(activeSid)) {
                    _uiState.update { cur ->
                        cur.copy(
                            tier2 = cur.tier2.copy(
                                sessionControl = event.payload.takeIf { it.isVisible }
                            )
                        )
                    }
                }
            }
            is GatewayEvent.MessageReaction -> {
                val msgId = event.payload.effectiveMessageId
                val emoji = event.payload.emoji.trim()
                if (msgId.isNotBlank() && emoji.isNotEmpty()) {
                    _uiState.update { cur ->
                        val currentList = cur.tier2.reactionsByMessageId[msgId].orEmpty()
                        val nextList = if (event.payload.removed) {
                            currentList.filterNot { it == emoji }
                        } else {
                            (currentList + emoji).distinct()
                        }
                        val nextMap = cur.tier2.reactionsByMessageId.toMutableMap()
                        if (nextList.isEmpty()) nextMap.remove(msgId) else nextMap[msgId] = nextList
                        cur.copy(tier2 = cur.tier2.copy(reactionsByMessageId = nextMap))
                    }
                }
            }
            is GatewayEvent.ClarifyRequest -> {
                if (!NotificationActionRegistry.isAppInForeground) {
                    val canonicalSid = event.meta.sessionId
                        .takeIf { it.isNotBlank() }
                        ?.let(::resolveStoredSessionId)
                        ?: _uiState.value.activeSessionId
                    val profile = sessionProfileIndex[canonicalSid] ?: _uiState.value.activeProfileName
                    val qText = event.payload.question?.takeIf { it.isNotBlank() }
                        ?: "Hermes has a question for you"
                    onBackgroundApprovalArrived?.invoke(
                        event.payload.promptId,
                        profile,
                        canonicalSid,
                        "Question from Hermes",
                        qText,
                    )
                }
            }
            is GatewayEvent.ApprovalRequest -> {
                if (!NotificationActionRegistry.isAppInForeground) {
                    val canonicalSid = event.meta.sessionId
                        .takeIf { it.isNotBlank() }
                        ?.let(::resolveStoredSessionId)
                        ?: _uiState.value.activeSessionId
                    val profile = sessionProfileIndex[canonicalSid] ?: _uiState.value.activeProfileName
                    val isClarify = event.payload.kind == "clarify"
                    val title = if (isClarify) "Question from Hermes" else "Approval required"
                    val preview = (if (isClarify) event.payload.question else event.payload.command)
                        ?.takeIf { it.isNotBlank() }
                        ?: event.payload.description?.takeIf { it.isNotBlank() }
                        ?: if (isClarify) "Hermes has a question for you" else "Action requires approval"
                    onBackgroundApprovalArrived?.invoke(
                        event.payload.promptId,
                        profile,
                        canonicalSid,
                        title,
                        preview,
                    )
                }
            }
            is GatewayEvent.ToolComplete -> {
                if (!isEventForActiveSession(event)) return
                val diff = event.payload.inlineDiff?.takeIf { it.isNotBlank() } ?: return
                val artifact = ArtifactItem(
                    id = "tool-${event.payload.toolId}",
                    path = event.payload.summary?.takeIf { it.isNotBlank() } ?: event.payload.name,
                    title = event.payload.name,
                    unifiedDiff = diff,
                )
                _uiState.update { current ->
                    current.copy(
                        artifacts = (listOf(artifact) + current.artifacts.filterNot { it.id == artifact.id }).take(50),
                    )
                }
            }
            is GatewayEvent.SubagentEvent -> {
                if (isEventForActiveSession(event)) {
                    refreshCommandCenter()
                }
            }
            is GatewayEvent.SessionsChanged -> {
                sessionsChangedDebounceJob?.cancel()
                sessionsChangedDebounceJob = viewModelScope.launch {
                    delay(450L)
                    refreshRecentSessionsForActiveProfile()
                }
            }
            is GatewayEvent.GroupsChanged -> {
                groupRoomsChangedDebounceJob?.cancel()
                groupRoomsChangedDebounceJob = viewModelScope.launch {
                    delay(350L)
                    refreshGroupRooms()
                    val curRoomId = _uiState.value.groupRooms.activeRoomId
                    val targetIds = event.payload.roomIds
                    if (_uiState.value.activeWorkspaceDestination == WorkspaceDestination.GROUP_ROOM &&
                        !curRoomId.isNullOrBlank() &&
                        (targetIds == null || curRoomId in targetIds)
                    ) {
                        syncActiveGroupRoom(curRoomId)
                    }
                }
            }
            is GatewayEvent.SessionUsage -> {
                val canonicalSid = event.meta.sessionId
                    .takeIf { it.isNotBlank() }
                    ?.let(::resolveStoredSessionId)
                applyUsageObject(
                    usage = event.payload,
                    targetSessionId = canonicalSid,
                )
            }
            is GatewayEvent.MessageComplete -> {
                val canonicalSid = event.meta.sessionId
                    .takeIf { it.isNotBlank() }
                    ?.let(::resolveStoredSessionId)
                event.payload.usage?.let {
                    applyUsageObject(
                        usage = it,
                        targetSessionId = canonicalSid,
                    )
                }
                if (!NotificationActionRegistry.isAppInForeground) {
                    val sid = canonicalSid ?: _uiState.value.activeSessionId
                    val preview = event.payload.rendered?.trim()?.takeIf { it.isNotBlank() }
                        ?: (event.payload.text as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                    if (!sid.isNullOrBlank() && preview != null) {
                        val sessionMatch = _uiState.value.sessions.firstOrNull { it.sessionId == sid }
                        val isCronSession = sessionMatch?.source?.startsWith("cron", ignoreCase = true) == true ||
                            sid.startsWith("cron", ignoreCase = true)
                        // Never route scheduled cron job completions through live-chat reply notifications!
                        if (!isCronSession) {
                            val profile = sessionMatch?.profileName?.takeIf { it.isNotBlank() }
                                ?: sessionProfileIndex[sid]
                                ?: _uiState.value.activeProfileName
                            val title = sessionMatch?.title?.takeIf { it.isNotBlank() } ?: "Hermes"
                            onBackgroundReplyArrived?.invoke(profile, sid, title, preview.take(280))
                        }
                    }
                }
                val completedSid = canonicalSid ?: _uiState.value.activeSessionId
                if (!completedSid.isNullOrBlank()) {
                    dismissedSmartReplies.remove(completedSid)
                    val completedSubId = event.payload.persistedTurn?.submissionId
                    if (!completedSubId.isNullOrBlank()) {
                        serverQueuedBySession[completedSid]?.remove(completedSubId)
                        failedPendingBySession[completedSid]?.remove(completedSubId)
                        viewModelScope.launch {
                            runCatching { store.ackOutboundAction(completedSubId) }
                        }
                        if (completedSid == _uiState.value.activeSessionId) {
                            _uiState.update { cur ->
                                val remaining = cur.pendingSessionMessages.filterNot { it.idempotencyKey == completedSubId }
                                cur.copy(
                                    pendingSessionMessages = remaining,
                                    queuedPromptCount = remaining.count { it.status == "queued" || it.status == "server_queued" },
                                    outboundStatusBySubmissionId = cur.outboundStatusBySubmissionId - completedSubId,
                                )
                            }
                        }
                    }
                }
                if (!completedSid.isNullOrBlank() && completedSid == _uiState.value.activeSessionId) {
                    scheduleSmartReplyPoll(completedSid, afterTurnEnded = true)
                }
                onBackgroundLiveTurnUpdate?.invoke(false, "", "", null, completedSid, _uiState.value.activeProfileName)
            }
            is GatewayEvent.MessageStart -> {
                val startedSid = event.meta.sessionId.takeIf { it.isNotBlank() }?.let(::resolveStoredSessionId)
                    ?: _uiState.value.activeSessionId
                if (!startedSid.isNullOrBlank()) {
                    val map = serverQueuedBySession[startedSid]
                    val oldestKey = map?.values?.minByOrNull { it.createdAt }?.idempotencyKey
                    if (oldestKey != null) {
                        map.remove(oldestKey)
                        if (startedSid == _uiState.value.activeSessionId) {
                            _uiState.update { cur ->
                                val remaining = cur.pendingSessionMessages.filterNot { it.idempotencyKey == oldestKey }
                                cur.copy(
                                    pendingSessionMessages = remaining,
                                    queuedPromptCount = remaining.count { it.status == "queued" || it.status == "server_queued" },
                                    outboundStatusBySubmissionId = cur.outboundStatusBySubmissionId - oldestKey,
                                )
                            }
                        }
                    }
                }
                if (!NotificationActionRegistry.isAppInForeground) {
                    val sid = startedSid
                    val title = _uiState.value.sessions.firstOrNull { it.sessionId == sid }?.title?.ifBlank { null }
                        ?: "Hermes"
                    onBackgroundLiveTurnUpdate?.invoke(
                        true,
                        title,
                        "Thinking…",
                        20,
                        sid,
                        _uiState.value.activeProfileName,
                    )
                }
            }
            is GatewayEvent.ToolStart -> {
                if (!NotificationActionRegistry.isAppInForeground) {
                    val sid = event.meta.sessionId.takeIf { it.isNotBlank() }?.let(::resolveStoredSessionId)
                        ?: _uiState.value.activeSessionId
                    val title = _uiState.value.sessions.firstOrNull { it.sessionId == sid }?.title?.ifBlank { null }
                        ?: "Hermes"
                    val toolName = event.payload.name.ifBlank { "tool" }
                    onBackgroundLiveTurnUpdate?.invoke(
                        true,
                        title,
                        "Running $toolName…",
                        55,
                        sid,
                        _uiState.value.activeProfileName,
                    )
                }
            }
            is GatewayEvent.ToolProgress -> {
                if (!NotificationActionRegistry.isAppInForeground) {
                    val sid = event.meta.sessionId.takeIf { it.isNotBlank() }?.let(::resolveStoredSessionId)
                        ?: _uiState.value.activeSessionId
                    val title = _uiState.value.sessions.firstOrNull { it.sessionId == sid }?.title?.ifBlank { null }
                        ?: "Hermes"
                    val statusText = event.payload.message?.takeIf { it.isNotBlank() }
                        ?: "Running ${event.payload.name.ifBlank { "tool" }}…"
                    val pct = event.payload.percent ?: 75
                    onBackgroundLiveTurnUpdate?.invoke(
                        true,
                        title,
                        statusText.take(96),
                        pct,
                        sid,
                        _uiState.value.activeProfileName,
                    )
                }
            }
            is GatewayEvent.ErrorEvent -> {
                onBackgroundLiveTurnUpdate?.invoke(false, "", "", null, _uiState.value.activeSessionId, _uiState.value.activeProfileName)
            }
            is GatewayEvent.NotificationShow -> {
                val payload = event.payload
                val key = payload.key?.takeIf { it.isNotBlank() }
                    ?: payload.id?.takeIf { it.isNotBlank() }
                    ?: "notice_${System.currentTimeMillis()}"
                gatewayNoticeTimers.remove(key)?.cancel()
                _uiState.update { cur ->
                    cur.copy(
                        parity = cur.parity.copy(
                            gatewayNotices = cur.parity.gatewayNotices + (key to payload),
                        )
                    )
                }
                val ttl = payload.ttlMs
                if (ttl != null && ttl > 0L) {
                    gatewayNoticeTimers[key] = viewModelScope.launch {
                        delay(ttl.coerceAtMost(60_000L))
                        dismissGatewayNotice(key)
                    }
                }
            }
            is GatewayEvent.NotificationClear -> {
                val clearKey = event.payload.key?.trim()
                val clearScope = event.payload.scope?.trim()
                if (clearKey.isNullOrBlank() || clearScope.equals("all", ignoreCase = true)) {
                    gatewayNoticeTimers.values.forEach { it.cancel() }
                    gatewayNoticeTimers.clear()
                } else {
                    gatewayNoticeTimers.remove(clearKey)?.cancel()
                }
                _uiState.update { cur ->
                    val next = if (clearKey.isNullOrBlank() || clearScope.equals("all", ignoreCase = true)) {
                        emptyMap()
                    } else {
                        cur.parity.gatewayNotices - clearKey
                    }
                    cur.copy(parity = cur.parity.copy(gatewayNotices = next))
                }
            }
            else -> Unit
        }
    }

    private fun saveSessionUsageSnapshot(state: HermesShellUiState) {
        val sid = state.activeSessionId?.takeIf { it.isNotBlank() } ?: return
        val used = maxOf(state.contextUsedTokens, state.sessionUsage.contextUsedTokens)
        val max = state.contextMaxTokens.takeIf { it > 0L } ?: state.sessionUsage.contextMaxTokens
        val hasData = used > 0L ||
            state.sessionUsage.totalTokens > 0L ||
            state.sessionUsage.inputTokens > 0L ||
            state.sessionUsage.apiCallCount > 0 ||
            state.sessionUsage.actualCostUsd > 0.0 ||
            state.sessionUsage.estimatedCostUsd > 0.0
        if (hasData) {
            perSessionUsage[sid] = state.sessionUsage.copy(
                sessionId = sid,
                model = state.sessionUsage.model.ifBlank { state.activeModelLabel },
                provider = state.sessionUsage.provider ?: state.activeProviderName,
                contextUsedTokens = used,
                contextMaxTokens = max,
                isLoading = false,
            )
        }
    }

    private fun restoredUsageFor(sessionId: String?, state: HermesShellUiState): SessionUsageSnapshot {
        val cached = sessionId?.let { perSessionUsage[it] }
        if (cached != null) {
            return cached.copy(
                sessionId = sessionId,
                contextMaxTokens = cached.contextMaxTokens.takeIf { it > 0L } ?: state.contextMaxTokens,
                isLoading = false,
            )
        }
        return SessionUsageSnapshot(
            sessionId = sessionId,
            model = state.activeModelLabel,
            provider = state.activeProviderName,
            contextMaxTokens = state.contextMaxTokens,
        )
    }

    internal fun applyUsageObject(
        usage: JsonObject,
        targetSessionId: String? = null,
    ) {
        val nested = usage["usage"] as? JsonObject
        fun pickLong(vararg keys: String): Long? {
            for (k in keys) {
                (nested?.get(k) as? JsonPrimitive)?.longOrNull?.let { return it }
                (usage[k] as? JsonPrimitive)?.longOrNull?.let { return it }
            }
            return null
        }
        fun pickInt(vararg keys: String): Int? {
            for (k in keys) {
                (nested?.get(k) as? JsonPrimitive)?.intOrNull?.let { return it }
                (usage[k] as? JsonPrimitive)?.intOrNull?.let { return it }
            }
            return null
        }
        fun pickDouble(vararg keys: String): Double? {
            for (k in keys) {
                (nested?.get(k) as? JsonPrimitive)?.doubleOrNull?.let { return it }
                (usage[k] as? JsonPrimitive)?.doubleOrNull?.let { return it }
            }
            return null
        }
        fun pickString(vararg keys: String): String? {
            for (k in keys) {
                (nested?.get(k) as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }?.let { return it }
                (usage[k] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }?.let { return it }
            }
            return null
        }

        val calls = pickInt("api_calls", "api_call_count", "calls")
        val directCtxUsed = pickLong("context_used", "context_tokens", "last_prompt_tokens")
            ?.takeIf { it > 0L }
            ?: pickLong("estimated_total")?.takeIf { it > 0L }
        val singleTurnFallbackUsed = if (directCtxUsed == null && (calls == null || calls <= 1)) {
            pickLong("input_tokens", "prompt_tokens")?.takeIf { it > 0L }
        } else {
            null
        }
        val explicitZeroCtx = pickLong("context_used", "context_tokens", "last_prompt_tokens")
        val used = directCtxUsed ?: singleTurnFallbackUsed ?: explicitZeroCtx
        val max = pickLong("context_max", "context_length", "max_context_tokens", "context_window", "effective_context_length")
        val input = pickLong("input_tokens", "input", "prompt_tokens", "prompt")
        val output = pickLong("output_tokens", "output", "completion_tokens", "completion")
        val cacheRead = pickLong("cache_read_tokens")
        val cacheWrite = pickLong("cache_write_tokens")
        val reasoning = pickLong("reasoning_tokens", "reasoning")
        val total = pickLong("total_tokens", "total")
        val compressions = pickInt("compression_count", "compressions")
        val avgLat = pickDouble("avg_latency_s")
        val tps = pickDouble("avg_tps", "tokens_per_s")
        val cacheHit = pickInt("cache_hit_pct")
        val estCost = pickDouble("estimated_cost_usd", "estimated_cost")
        val actCost = pickDouble("actual_cost_usd", "actual_cost")
        val model = pickString("model")
        val provider = pickString("provider")

        _uiState.update { current ->
            val sid = targetSessionId?.takeIf { it.isNotBlank() } ?: current.activeSessionId
            val isForActive = sid == null || sid == current.activeSessionId
            val prev = if (isForActive) {
                current.sessionUsage
            } else {
                perSessionUsage[sid] ?: SessionUsageSnapshot(
                    sessionId = sid,
                    model = current.activeModelLabel,
                    provider = current.activeProviderName,
                    contextMaxTokens = current.contextMaxTokens,
                )
            }
            val prevCtxUsed = if (isForActive) maxOf(current.contextUsedTokens, prev.contextUsedTokens) else prev.contextUsedTokens
            val prevCtxMax = if (isForActive) {
                current.contextMaxTokens.takeIf { it > 0L } ?: prev.contextMaxTokens
            } else {
                prev.contextMaxTokens.takeIf { it > 0L } ?: current.contextMaxTokens
            }
            val nextCtxUsed = when {
                used != null && used > 0L -> used
                used == 0L && prevCtxUsed == 0L -> 0L
                else -> prevCtxUsed
            }
            val nextCtxMax = max?.takeIf { it > 0L } ?: prevCtxMax
            val nextIn = input?.takeIf { it > 0L } ?: prev.inputTokens
            val nextOut = output?.takeIf { it > 0L } ?: prev.outputTokens
            val nextTotal = total?.takeIf { it > 0L } ?: (nextIn + nextOut).takeIf { it > 0L } ?: prev.totalTokens
            val mergedSnapshot = prev.copy(
                sessionId = sid ?: prev.sessionId,
                model = model ?: prev.model.ifBlank { current.activeModelLabel },
                provider = provider ?: prev.provider ?: current.activeProviderName,
                inputTokens = nextIn,
                outputTokens = nextOut,
                cacheReadTokens = cacheRead ?: prev.cacheReadTokens,
                cacheWriteTokens = cacheWrite ?: prev.cacheWriteTokens,
                reasoningTokens = reasoning ?: prev.reasoningTokens,
                totalTokens = nextTotal,
                contextUsedTokens = nextCtxUsed,
                contextMaxTokens = nextCtxMax,
                compressionCount = compressions ?: prev.compressionCount,
                apiCallCount = calls ?: prev.apiCallCount,
                estimatedCostUsd = estCost ?: prev.estimatedCostUsd,
                actualCostUsd = actCost ?: prev.actualCostUsd,
                avgLatencySeconds = avgLat ?: prev.avgLatencySeconds,
                tokensPerSecond = tps ?: prev.tokensPerSecond,
                cacheHitPercent = cacheHit ?: prev.cacheHitPercent,
            )
            if (!sid.isNullOrBlank()) {
                perSessionUsage[sid] = mergedSnapshot
            }
            if (isForActive) {
                current.copy(
                    contextUsedTokens = nextCtxUsed,
                    contextMaxTokens = nextCtxMax,
                    sessionUsage = mergedSnapshot,
                )
            } else {
                current
            }
        }
    }

    private fun observeServers() {
        viewModelScope.launch {
            store.database.serverDao().observeServers().collect { servers ->
                val active = servers.firstOrNull { it.isActive } ?: servers.firstOrNull()
                serversLoaded = true
                val serverChanged = active?.serverId != lastObservedServerId
                if (serverChanged) {
                    lastObservedServerId = active?.serverId
                    stopGroupRoomPolling()
                    projectsRefreshJob?.cancel()
                    hostConfigRefreshJob?.cancel()
                    accountUsageRefreshJob?.cancel()
                    filesGitRefreshJob?.cancel()
                    groupRoomsListRefreshJob?.cancel()
                    gatewayNoticeTimers.values.forEach { it.cancel() }
                    gatewayNoticeTimers.clear()
                    serverQueuedBySession.clear()
                    failedPendingBySession.clear()
                    perRoomDrafts.clear()
                    perRoomAttachments.clear()
                }
                _uiState.update { current ->
                    val base = if (serverChanged) {
                        current.copy(
                            activeSessionId = null,
                            activeSessionCwd = null,
                            timeline = emptyList(),
                            artifacts = emptyList(),
                            terminalStreams = emptyList(),
                            filesGit = FilesGitUiState(),
                            controlPlane = ControlPlaneUiState(),
                            tier2 = Tier2SessionState(),
                            groupRooms = GroupRoomsUiState(),
                            parity = ParityRoadmapUiState(
                                modelPresets = current.parity.modelPresets,
                                wearCompanion = current.parity.wearCompanion,
                            ),
                        )
                    } else {
                        current
                    }
                    base.copy(
                        servers = servers,
                        activeServer = active,
                        serversLoaded = true,
                        suppressInitialConnectBanner = if (servers.isEmpty()) false else base.suppressInitialConnectBanner,
                        showPairingScreen = servers.isEmpty() && current.showPairingScreen,
                    )
                }
                if (servers.isEmpty()) {
                    clearConnectBannerGrace()
                }
                pendingSharedDraft.getAndSet(null)?.let { deferred ->
                    applySharedDraftImmediate(deferred)
                }
                pendingNotificationTarget.getAndSet(null)?.let { (targetProfile, targetSessionId) ->
                    openNotificationTarget(targetProfile, targetSessionId)
                }
                if (active != null) {
                    attachServerObservers(active)
                    if (_uiState.value.connectionState is ConnectionState.Disconnected) {
                        retryConnection()
                    }
                }
            }
        }
    }

    private fun observeLaneB() {
        viewModelScope.launch {
            var lastCurtainActive = false
            coordinator.activeLaneBPrompt.collect { prompt ->
                val active = prompt != null
                if (active != lastCurtainActive) {
                    lastCurtainActive = active
                    onPrivacyCurtainChanged?.invoke(active)
                }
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
        clearVaultState()
        profilesJob?.cancel()
        profilesJob = viewModelScope.launch {
            store.database.profileDao().observeProfiles(server.serverId).collect { profiles ->
                val locked = _uiState.value.lockedProfileName
                val chosenProfile = locked?.takeIf { name -> profiles.any { it.name == name } }
                    ?: _uiState.value.activeProfileName.takeIf { name ->
                        profiles.any { it.name == name }
                    }
                    ?: profiles.firstOrNull { it.isDefault }?.name
                    ?: server.defaultProfile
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
            runCatching {
                store.database.sessionDao().deleteEmptyLocalSessions(serverId, profileName)
            }
            store.database.sessionDao().observeSessions(serverId, profileName).collect { sessions ->
                val currentId = _uiState.value.activeSessionId
                val hydratingId = pendingHydratingSessionId
                if (hydratingId != null && sessions.any { it.sessionId == hydratingId }) {
                    pendingHydratingSessionId = null
                }
                val resolvedId = when {
                    inEphemeralNewChat -> null
                    currentId != null && sessions.any { it.sessionId == currentId } -> currentId
                    currentId != null && currentId == hydratingId -> currentId
                    else -> sessions.firstOrNull { !it.isArchived }?.sessionId
                }
                val switched = resolvedId != currentId
                if (switched) {
                    saveSessionUsageSnapshot(_uiState.value)
                }
                _uiState.update { cur ->
                    if (switched) {
                        val restored = restoredUsageFor(resolvedId, cur)
                        cur.copy(
                            sessions = sessions,
                            activeSessionId = resolvedId,
                            contextUsedTokens = restored.contextUsedTokens,
                            contextMaxTokens = restored.contextMaxTokens.takeIf { it > 0L } ?: cur.contextMaxTokens,
                            sessionUsage = restored,
                        )
                    } else {
                        cur.copy(sessions = sessions, activeSessionId = resolvedId)
                    }
                }
                if (resolvedId != null) {
                    if (switched || timelineJob == null) {
                        observeTimelineFor(SessionKey(serverId, profileName, resolvedId))
                        hydrateServerSessionHistoryIfConnected(serverId, profileName, resolvedId)
                    }
                } else {
                    timelineJob?.cancel()
                    timelineJob = null
                    outboundObserverJob?.cancel()
                    outboundObserverJob = null
                    _uiState.update {
                        it.copy(
                            timeline = emptyList(),
                            outboundStatusBySubmissionId = emptyMap(),
                            pendingSessionMessages = emptyList(),
                        )
                    }
                }
            }
        }
    }

    private fun observeTimelineFor(key: SessionKey) {
        sessionProfileIndex[key.sessionId] = key.profileName
        timelineJob?.cancel()
        timelineJob = viewModelScope.launch {
            store.observeTimeline(key).collect { items ->
                val streaming = items.any { it.status == "streaming" }
                var resolvedDivider: String? = null
                var updateDivider = false
                if (items.isNotEmpty() && pendingUnreadWatermarkForSession.remove(key.sessionId) == true) {
                    updateDivider = true
                    val prevReadId = lastReadItemIdBySession[key.sessionId]
                    resolvedDivider = if (prevReadId != null) {
                        val idx = items.indexOfFirst { it.itemId == prevReadId }
                        if (idx >= 0) items.getOrNull(idx + 1)?.itemId else null
                    } else {
                        val lastUserIdx = items.indexOfLast { it.role == "user" }
                        items.drop(lastUserIdx + 1)
                            .firstOrNull { it.role == "assistant" && it.itemKind != "reasoning" }
                            ?.itemId
                    }
                }
                if (items.isNotEmpty()) {
                    lastReadItemIdBySession[key.sessionId] = items.last().itemId
                }
                _uiState.update { cur ->
                    cur.copy(
                        timeline = items,
                        isGenerating = streaming,
                        isHistoryLoading = if (items.isNotEmpty()) false else cur.isHistoryLoading,
                        unreadDividerItemId = if (updateDivider) resolvedDivider else cur.unreadDividerItemId,
                    )
                }
            }
        }
        outboundObserverJob?.cancel()
        outboundObserverJob = viewModelScope.launch {
            store.database.outboundActionDao()
                .observePendingForSession(key.serverId, key.profileName, key.sessionId)
                .collect { pending ->
                    val statusMap = LinkedHashMap<String, String>()
                    val mergedEntries = LinkedHashMap<String, PendingMessageEntry>()
                    failedPendingBySession[key.sessionId]?.values?.forEach { failedEntry ->
                        mergedEntries[failedEntry.idempotencyKey] = failedEntry
                        statusMap[failedEntry.idempotencyKey] = "failed"
                    }
                    serverQueuedBySession[key.sessionId]?.values?.forEach { queuedEntry ->
                        mergedEntries[queuedEntry.idempotencyKey] = queuedEntry
                        statusMap[queuedEntry.idempotencyKey] = queuedEntry.status
                    }
                    // Preserve explicit failed badges only for items still present in this session's
                    // failed or pending outbox rows so acknowledged turns never stay stuck as failed.
                    val pendingKeys = pending.map { it.idempotencyKey }.toHashSet()
                    val existingFailed = _uiState.value.outboundStatusBySubmissionId
                        .filter { (k, v) -> v == "failed" && (k in pendingKeys || k in statusMap) }
                    statusMap.putAll(existingFailed)
                    for (row in pending) {
                        if (statusMap[row.idempotencyKey] != "failed") {
                            statusMap[row.idempotencyKey] = row.status
                        }
                        if (row.actionType == "prompt.submit") {
                            val promptText = runCatching {
                                HermesJson.decodeFromString(PromptSubmitParams.serializer(), row.payloadJson).text
                            }.getOrElse {
                                runCatching {
                                    val obj = HermesJson.parseToJsonElement(row.payloadJson) as? kotlinx.serialization.json.JsonObject
                                    (obj?.get("text") as? kotlinx.serialization.json.JsonPrimitive)?.content
                                }.getOrNull().orEmpty()
                            }
                            mergedEntries[row.idempotencyKey] = PendingMessageEntry(
                                idempotencyKey = row.idempotencyKey,
                                sessionId = row.sessionId,
                                profileName = row.profileName,
                                text = promptText,
                                status = statusMap[row.idempotencyKey] ?: row.status,
                                createdAt = row.createdAt,
                                admissionId = mergedEntries[row.idempotencyKey]?.admissionId,
                            )
                        }
                    }
                    val sortedEntries = mergedEntries.values.sortedBy { it.createdAt }
                    _uiState.update {
                        it.copy(
                            queuedPromptCount = sortedEntries.count { p -> p.status == "queued" || p.status == "server_queued" },
                            outboundStatusBySubmissionId = statusMap,
                            pendingSessionMessages = sortedEntries,
                        )
                    }
                }
        }
    }

    private fun refreshDraftSessionIds() {
        val st = _uiState.value
        val serverId = st.activeServer?.serverId ?: LOCAL_OFFLINE_SERVER_ID
        val profile = st.activeProfileName
        val fromDisk = draftStore?.sessionIdsWithDrafts(serverId, profile).orEmpty()
        val fromMem = perSessionDrafts.entries.filter { it.value.isNotBlank() }.map { it.key }.toSet()
        val nextIds = fromDisk + fromMem
        if (nextIds != st.draftSessionIds) {
            _uiState.update { it.copy(draftSessionIds = nextIds) }
        }
    }

    fun onAppBackgrounded() {
        smartReplyPollJob?.cancel()
        smartReplyPollJob = null
        stopGroupRoomPolling()
        draftStore?.flush()
    }

    fun onAppForegrounded() {
        onBackgroundLiveTurnUpdate?.invoke(false, "", "", null, _uiState.value.activeSessionId, _uiState.value.activeProfileName)
        val st = _uiState.value
        if (st.activeWorkspaceDestination == WorkspaceDestination.GROUP_ROOM && !st.groupRooms.activeRoomId.isNullOrBlank()) {
            startGroupRoomPolling(st.groupRooms.activeRoomId)
        }
        if (st.activeServer == null) return
        when (st.connectionState) {
            is ConnectionState.Disconnected,
            is ConnectionState.Reconnecting -> {
                armConnectBannerGrace(RESUME_CONNECT_BANNER_GRACE_MS)
                retryConnection()
            }
            else -> Unit
        }
    }

    private fun savePersistedDraft(serverId: String, profileName: String, sessionId: String?, text: String) {
        if (sessionId != null) {
            if (text.isNotBlank()) perSessionDrafts[sessionId] = text else perSessionDrafts.remove(sessionId)
        }
        draftStore?.put(serverId, profileName, sessionId, text)
        refreshDraftSessionIds()
    }

    private fun loadPersistedDraft(serverId: String, profileName: String, sessionId: String?): String {
        val disk = draftStore?.get(serverId, profileName, sessionId).orEmpty()
        if (disk.isNotBlank()) return disk
        return sessionId?.let { perSessionDrafts[it] }.orEmpty()
    }

    fun updateComposerDraft(draft: String) {
        val cur = _uiState.value
        val previousDraft = cur.composerDraft

        // 1. Long-paste auto-collapse: large pasted logs/stack traces (>= 3,000 chars) become a paste.txt chip
        // while keeping the user's instructions clean in the composer.
        val longPaste = com.hermes.android.ui.dock.ComposerTextTransforms.detectLongPaste(
            previous = previousDraft,
            incoming = draft,
        )
        val effectiveDraft = if (longPaste != null) {
            val attachedName = stageLongPasteAttachment(longPaste.pastedText, cur.attachments)
            if (attachedName != null) {
                longPaste.remainingDraft
            } else {
                draft
            }
        } else {
            com.hermes.android.ui.dock.ComposerTextTransforms.applyMarkdownListAutoContinue(
                previous = previousDraft,
                incoming = draft,
            )
        }

        dictationDraftMerger.onUserDraftChanged(effectiveDraft)
        _uiState.update { it.copy(composerDraft = effectiveDraft) }
        val serverId = cur.activeServer?.serverId ?: LOCAL_OFFLINE_SERVER_ID
        savePersistedDraft(serverId, cur.activeProfileName, cur.activeSessionId, effectiveDraft)
        completionJob?.cancel()
        completionJob = null
        when (val trigger = ComposerTriggerDetector.detect(effectiveDraft)) {
            is ActiveComposerTrigger.Slash -> {
                val query = trigger.query
                val localMatches = ComposerTriggerDetector.defaultBuiltinSlashItems.filter {
                    it.text.startsWith(query, ignoreCase = true)
                }.let { slashUsageStore?.rankCompletions(it) ?: it }
                _uiState.update { it.copy(slashCompletions = localMatches, pathCompletions = emptyList()) }
                if (_uiState.value.connectionState is ConnectionState.Connected) {
                    completionJob = viewModelScope.launch {
                        delay(120L)
                        runCatching {
                            gatewayClient.completeSlash(
                                text = query,
                                sessionId = _uiState.value.activeSessionId,
                                profile = _uiState.value.activeProfileName,
                            )
                        }.onSuccess { result ->
                            if (_uiState.value.composerDraft == effectiveDraft && result.items.isNotEmpty()) {
                                val ranked = slashUsageStore?.rankCompletions(result.items) ?: result.items
                                _uiState.update { it.copy(slashCompletions = ranked) }
                            }
                        }
                    }
                }
            }
            is ActiveComposerTrigger.AtRef -> {
                if (_uiState.value.connectionState is ConnectionState.Connected) {
                    completionJob = viewModelScope.launch {
                        delay(120L)
                        runCatching {
                            gatewayClient.completePath(
                                word = trigger.query,
                                sessionId = _uiState.value.activeSessionId,
                                profile = _uiState.value.activeProfileName,
                            )
                        }.onSuccess { result ->
                            if (_uiState.value.composerDraft == effectiveDraft) {
                                _uiState.update { it.copy(pathCompletions = result.items) }
                            }
                        }
                    }
                }
            }
            null -> {
                if (cur.pathCompletions.isNotEmpty() || cur.slashCompletions.size != ComposerTriggerDetector.defaultBuiltinSlashItems.size) {
                    val rankedDefault = slashUsageStore?.rankCompletions(ComposerTriggerDetector.defaultBuiltinSlashItems)
                        ?: ComposerTriggerDetector.defaultBuiltinSlashItems
                    _uiState.update {
                        it.copy(
                            pathCompletions = emptyList(),
                            slashCompletions = rankedDefault,
                        )
                    }
                }
            }
        }
    }

    fun selectCompletionItem(item: CompletionItem) {
        val currentDraft = _uiState.value.composerDraft
        when (val trigger = ComposerTriggerDetector.detect(currentDraft)) {
            is ActiveComposerTrigger.Slash -> {
                val cmd = item.text.trim()
                slashUsageStore?.recordUse(cmd)
                // Insert command + trailing space into composer so user can add arguments (e.g. /model <id>)
                // or tap Send immediately without silently discarding errors or args.
                _uiState.update { it.copy(composerDraft = "$cmd ") }
            }
            is ActiveComposerTrigger.AtRef -> {
                val prefix = currentDraft.substring(0, trigger.tokenStartIndex)
                val inserted = if (item.text.startsWith("@")) item.text else "@${item.text}"
                val chip = ComposerAttachmentChip(
                    id = "ref:${item.text}",
                    label = inserted,
                    kind = "ref",
                )
                _uiState.update { current ->
                    current.copy(
                        composerDraft = "$prefix$inserted ",
                        attachments = (current.attachments.filterNot { it.id == chip.id } + chip),
                    )
                }
            }
            null -> Unit
        }
    }

    fun removeAttachmentChip(chipId: String) {
        val current = _uiState.value
        val removed = current.attachments.firstOrNull { it.id == chipId }
        val remaining = current.attachments.filterNot { it.id == chipId }
        _uiState.update { it.copy(attachments = remaining) }
        current.activeSessionId?.let { sid ->
            if (remaining.isNotEmpty()) perSessionAttachments[sid] = remaining else perSessionAttachments.remove(sid)
        }
        deleteSharedTempFile(removed?.localPath)
    }

    private fun saveSessionAttachments(sessionId: String?, attachments: List<ComposerAttachmentChip>) {
        if (sessionId != null) {
            if (attachments.isNotEmpty()) {
                perSessionAttachments[sessionId] = attachments
            } else {
                perSessionAttachments.remove(sessionId)
            }
        } else {
            for (chip in attachments) {
                deleteSharedTempFile(chip.localPath)
            }
        }
    }

    private fun restoreSessionAttachments(sessionId: String?): List<ComposerAttachmentChip> {
        if (sessionId == null) return emptyList()
        val stored = perSessionAttachments[sessionId].orEmpty()
        if (stored.isEmpty()) return emptyList()
        val valid = stored.filter { chip ->
            chip.localPath.isNullOrBlank() || File(chip.localPath).isFile
        }
        if (valid.size != stored.size) {
            if (valid.isNotEmpty()) perSessionAttachments[sessionId] = valid else perSessionAttachments.remove(sessionId)
        }
        return valid
    }

    private fun deleteSharedTempFile(localPath: String?) {
        if (localPath.isNullOrBlank()) return
        runCatching {
            val file = File(localPath)
            if (file.isFile && file.parentFile?.name == "shared") {
                file.delete()
            }
        }
    }

    private fun stageLongPasteAttachment(
        pastedText: String,
        existingAttachments: List<ComposerAttachmentChip>,
    ): String? {
        return runCatching {
            val tmpRoot = File(System.getProperty("java.io.tmpdir") ?: ".")
            val sharedDir = File(tmpRoot, "shared").apply { mkdirs() }
            val existingLabels = existingAttachments.map { it.label }.toSet()
            var index = 1
            var displayName = "paste.txt"
            while (displayName in existingLabels) {
                index++
                displayName = "paste-$index.txt"
            }
            val file = File(sharedDir, "paste_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.txt")
            val bytes = pastedText.toByteArray(Charsets.UTF_8)
            file.writeBytes(bytes)
            attachLocalFiles(
                attachments = listOf(
                    SharedAttachment(
                        localPath = file.absolutePath,
                        displayName = displayName,
                        mimeType = "text/plain",
                        sizeBytes = bytes.size.toLong(),
                    )
                ),
                bannerMessage = "Long paste (${pastedText.length} chars) attached as $displayName",
            )
            displayName
        }.getOrNull()
    }

    /**
     * Stages text and/or files shared into Diaktor from another Android app into the composer
     * without auto-sending. Supports both generic Share (starts a new chat) and Direct Share
     * (opens the chosen recent session and merges with any existing unsent draft).
     *
     * On cold start (before Room emits the active server), defers staging until `observeServers()`
     * resolves the real server ID so existing persisted drafts and timeline observers are never missed.
     */
    fun applySharedDraft(draft: SharedDraft) {
        if (draft.isEmpty) return
        if (!serversLoaded) {
            pendingSharedDraft.set(draft)
            return
        }
        applySharedDraftImmediate(draft)
    }

    private fun applySharedDraftImmediate(draft: SharedDraft) {
        if (draft.isEmpty) return
        val newChips = draft.attachments.map { attachment ->
            ComposerAttachmentChip(
                id = "shared:${UUID.randomUUID()}",
                label = attachment.displayName,
                kind = attachment.chipKind,
                localPath = attachment.localPath,
                mimeType = attachment.mimeType,
                sizeBytes = attachment.sizeBytes,
            )
        }
        val current = _uiState.value
        val serverId = current.activeServer?.serverId ?: LOCAL_OFFLINE_SERVER_ID
        val targetSessionId = draft.targetSessionId?.takeIf { it.isNotBlank() }

        if (targetSessionId != null) {
            val targetProfile = draft.targetProfileName?.takeIf { it.isNotBlank() } ?: current.activeProfileName
            val locked = current.lockedProfileName
            if (!locked.isNullOrBlank() && !locked.equals(targetProfile, ignoreCase = true)) {
                _uiState.update {
                    it.copy(chatActionBanner = "Profile locked to $locked. Unlock in Settings → Security & Lock.")
                }
                return
            }
            val sameSession = current.activeSessionId == targetSessionId && current.activeProfileName == targetProfile
            inEphemeralNewChat = false
            saveSessionUsageSnapshot(current)
            savePersistedDraft(serverId, current.activeProfileName, current.activeSessionId, current.composerDraft)
            if (!sameSession) {
                saveSessionAttachments(current.activeSessionId, current.attachments)
            }

            val existingDraft = if (sameSession) {
                current.composerDraft
            } else {
                loadPersistedDraft(serverId, targetProfile, targetSessionId)
            }
            val mergedDraft = SharePayloadExtractor.mergeDraftText(existingDraft, draft.text)
            val existingAttachments = if (sameSession) {
                current.attachments
            } else {
                restoreSessionAttachments(targetSessionId)
            }
            val mergedAttachments = existingAttachments + newChips
            perSessionAttachments[targetSessionId] = mergedAttachments
            val profileChanged = targetProfile != current.activeProfileName
            _uiState.update { cur ->
                val restoredUsage = restoredUsageFor(targetSessionId, cur)
                cur.copy(
                    activeProfileName = targetProfile,
                    activeSessionId = targetSessionId,
                    activeWorkspaceDestination = null,
                    workspaceHubOpen = false,
                    goneSessionRescue = null,
                    smartReplySuggestion = if (sameSession) cur.smartReplySuggestion else null,
                    composerDraft = mergedDraft,
                    attachments = mergedAttachments,
                    outboundStatusBySubmissionId = emptyMap(),
                    contextUsedTokens = restoredUsage.contextUsedTokens,
                    contextMaxTokens = restoredUsage.contextMaxTokens.takeIf { it > 0L } ?: cur.contextMaxTokens,
                    sessionUsage = restoredUsage,
                )
            }
            savePersistedDraft(serverId, targetProfile, targetSessionId, mergedDraft)
            if (profileChanged && current.activeServer != null) {
                attachSessionObservers(serverId, targetProfile)
            }
            if (current.activeServer != null) {
                observeTimelineFor(SessionKey(serverId, targetProfile, targetSessionId))
                hydrateServerSessionHistoryIfConnected(serverId, targetProfile, targetSessionId)
            }
            val targetLabel = draft.targetSessionTitle?.trim()?.take(28)?.ifBlank { null } ?: "chat"
            showTransientChatBanner("Shared to $targetLabel — review and send")
        } else {
            savePersistedDraft(serverId, current.activeProfileName, current.activeSessionId, current.composerDraft)
            createNewChat(carryDraft = draft.text)
            _uiState.update { cur ->
                cur.copy(
                    workspaceHubOpen = false,
                    attachments = newChips,
                )
            }
            savePersistedDraft(serverId, current.activeProfileName, null, draft.text)
            showTransientChatBanner("Shared to composer — review and send")
        }
    }

    /**
     * Stages locally imported images/files (e.g., pasted from clipboard/Gboard or picked via the
     * photo/file picker) into the active chat composer without auto-sending.
     */
    fun attachLocalFiles(attachments: List<SharedAttachment>, bannerMessage: String? = null) {
        if (attachments.isEmpty()) return
        val newChips = attachments.map { attachment ->
            ComposerAttachmentChip(
                id = "local:${UUID.randomUUID()}",
                label = attachment.displayName,
                kind = attachment.chipKind,
                localPath = attachment.localPath,
                mimeType = attachment.mimeType,
                sizeBytes = attachment.sizeBytes,
            )
        }
        val stateNow = _uiState.value
        val activeRoomId = stateNow.groupRooms.activeRoomId
        if (stateNow.activeWorkspaceDestination == WorkspaceDestination.GROUP_ROOM && activeRoomId != null) {
            _uiState.update { cur ->
                val updated = (cur.groupRooms.attachments + newChips).take(8)
                perRoomAttachments[activeRoomId] = updated
                cur.copy(groupRooms = cur.groupRooms.copy(attachments = updated))
            }
            if (!bannerMessage.isNullOrBlank()) {
                showTransientChatBanner(bannerMessage)
            }
            return
        }
        val activeSid = stateNow.activeSessionId
        _uiState.update { cur ->
            val updated = cur.attachments + newChips
            if (activeSid != null) {
                perSessionAttachments[activeSid] = updated
            }
            cur.copy(attachments = updated)
        }
        if (!bannerMessage.isNullOrBlank()) {
            showTransientChatBanner(bannerMessage)
        }
    }

    /**
     * Downloads raw bytes for a host/workspace file referenced by `MEDIA:<path>` using the active
     * server endpoint and profile scope.
     */
    suspend fun downloadHostMedia(path: String): Result<DownloadedHostFile> {
        val ctx = activeEndpointContext()
            ?: return Result.failure(IllegalStateException("Not connected to a paired Hermes host"))
        return runCatching {
            restClient.downloadHostFile(
                serverId = ctx.serverId,
                endpoint = ctx.endpoint,
                path = path,
                profile = ctx.profile,
                allowInsecureLan = ctx.allowInsecureLan,
            )
        }
    }

    fun queueCurrentDraft() {
        val state = _uiState.value
        val text = state.composerDraft.trim()
        val hasLocalAttachments = state.attachments.any { !it.localPath.isNullOrBlank() }
        if (text.isEmpty() && !hasLocalAttachments) return
        if (hasLocalAttachments && state.connectionState !is ConnectionState.Connected) {
            showTransientChatBanner("Connect to Hermes to send shared attachments")
            return
        }
        if (sendInFlight.get()) return
        _uiState.update { it.copy(queuedPromptCount = it.queuedPromptCount + 1) }
        sendCurrentDraft(queued = true)
    }

    fun refreshCommandCenter() {
        val sessionId = _uiState.value.activeSessionId ?: return
        val profile = _uiState.value.activeProfileName
        if (_uiState.value.connectionState !is ConnectionState.Connected) return
        viewModelScope.launch {
            val subagents = runCatching { gatewayClient.listSubagents(sessionId, profile).subagents }.getOrDefault(emptyList())
            val processes = runCatching { gatewayClient.listProcesses(sessionId, profile).processes }.getOrDefault(emptyList())
            _uiState.update { current ->
                current.copy(
                    commandCenter = current.commandCenter.copy(subagents = subagents, processes = processes),
                    contextPaneState = current.contextPaneState.copy(
                        activeSubagentCount = subagents.count { it.status == "running" || it.status == "queued" } +
                            processes.count { it.status == "running" },
                    ),
                )
            }
        }
    }

    fun selectSubagentForTail(subagentId: String?) {
        _uiState.update { it.copy(commandCenter = it.commandCenter.copy(selectedSubagentId = subagentId)) }
        val sid = _uiState.value.activeSessionId ?: return
        if (subagentId == null || _uiState.value.connectionState !is ConnectionState.Connected) return
        viewModelScope.launch {
            runCatching {
                gatewayClient.subagentTail(sid, subagentId, _uiState.value.activeProfileName)
            }.onSuccess { tail ->
                _uiState.update { current ->
                    current.copy(
                        commandCenter = current.commandCenter.copy(
                            tailTextBySubagent = current.commandCenter.tailTextBySubagent + (subagentId to tail.text),
                        )
                    )
                }
            }
        }
    }

    fun steerSubagent(subagentId: String, text: String) {
        val sid = _uiState.value.activeSessionId ?: return
        if (_uiState.value.connectionState !is ConnectionState.Connected) return
        viewModelScope.launch {
            runCatching { gatewayClient.subagentSteer(sid, subagentId, text, _uiState.value.activeProfileName) }
            selectSubagentForTail(subagentId)
        }
    }

    fun interruptSubagent(subagentId: String) {
        val sid = _uiState.value.activeSessionId ?: return
        if (_uiState.value.connectionState !is ConnectionState.Connected) return
        viewModelScope.launch {
            runCatching { gatewayClient.subagentInterrupt(sid, subagentId, _uiState.value.activeProfileName) }
            refreshCommandCenter()
        }
    }

    fun killBackgroundProcess(processId: String) {
        val sid = _uiState.value.activeSessionId ?: return
        if (_uiState.value.connectionState !is ConnectionState.Connected) return
        viewModelScope.launch {
            runCatching { gatewayClient.killProcess(sid, processId, _uiState.value.activeProfileName) }
            refreshCommandCenter()
        }
    }

    private fun effectiveRepoPath(explicitPath: String? = null): String {
        val state = _uiState.value
        val selectedProjectPath = state.parity.projects.selectedProjectId?.let { pid ->
            state.parity.projects.projects.firstOrNull { it.id == pid }?.path
        }
        return explicitPath?.trim()?.takeIf { it.isNotBlank() }
            ?: state.activeSessionCwd?.trim()?.takeIf { it.isNotBlank() }
            ?: selectedProjectPath?.trim()?.takeIf { it.isNotBlank() }
            ?: state.filesGit.currentPath.trim().takeIf { it.isNotBlank() }
            ?: "."
    }

    fun refreshFilesAndGit(path: String? = null) {
        val conn = _uiState.value.connectionState as? ConnectionState.Connected ?: return
        val profile = _uiState.value.activeProfileName
        val targetPath = path ?: _uiState.value.filesGit.currentPath
        val repoPath = effectiveRepoPath(path)
        filesGitRefreshJob?.cancel()
        filesGitRefreshJob = viewModelScope.launch {
            val allowLan = store.database.serverDao().getEndpoints(conn.serverId).any { it.allowInsecureLan }
            val filesResp = runCatching {
                restClient.listWorkspaceFiles(conn.serverId, conn.endpoint, targetPath, profile, allowLan)
            }.getOrNull()
            val gitResp = runCatching {
                restClient.getGitStatus(conn.serverId, conn.endpoint, repoPath, profile, allowLan)
            }.getOrNull()
            _uiState.update { current ->
                current.copy(
                    filesGit = current.filesGit.copy(
                        currentPath = filesResp?.path?.ifBlank { targetPath } ?: targetPath,
                        entries = filesResp?.entries ?: current.filesGit.entries,
                        gitStatus = gitResp ?: current.filesGit.gitStatus,
                    )
                )
            }
        }
    }

    fun openWorkspaceFile(path: String) {
        val conn = _uiState.value.connectionState as? ConnectionState.Connected ?: return
        val profile = _uiState.value.activeProfileName
        viewModelScope.launch {
            val allowLan = store.database.serverDao().getEndpoints(conn.serverId).any { it.allowInsecureLan }
            runCatching {
                restClient.readWorkspaceFile(conn.serverId, conn.endpoint, path, profile, allowLan)
            }.onSuccess { readResp ->
                _uiState.update { current ->
                    current.copy(
                        filesGit = current.filesGit.copy(
                            previewFilePath = readResp.path.ifBlank { path },
                            previewFileContent = readResp.content,
                            activeDiffPath = null,
                            activeDiffContent = null,
                        )
                    )
                }
            }
        }
    }

    fun openGitFileDiff(path: String) {
        val conn = _uiState.value.connectionState as? ConnectionState.Connected ?: return
        val profile = _uiState.value.activeProfileName
        val repoPath = effectiveRepoPath()
        viewModelScope.launch {
            val allowLan = store.database.serverDao().getEndpoints(conn.serverId).any { it.allowInsecureLan }
            runCatching {
                restClient.getGitFileDiff(conn.serverId, conn.endpoint, path, repoPath, profile, allowLan)
            }.onSuccess { diffResp ->
                _uiState.update { current ->
                    current.copy(
                        filesGit = current.filesGit.copy(
                            activeDiffPath = diffResp.path.ifBlank { path },
                            activeDiffContent = diffResp.diff,
                            previewFilePath = null,
                            previewFileContent = null,
                        )
                    )
                }
            }
        }
    }

    fun dismissFilePreviewOrDiff() {
        _uiState.update { current ->
            current.copy(
                filesGit = current.filesGit.copy(
                    previewFilePath = null,
                    previewFileContent = null,
                    activeDiffPath = null,
                    activeDiffContent = null,
                ),
                activeArtifact = null,
            )
        }
    }

    fun openArtifact(item: ArtifactItem?) {
        _uiState.update { it.copy(activeArtifact = item) }
    }

    fun toggleSoftWrapDiffs() {
        val next = !_uiState.value.softWrapDiffs
        _uiState.update { it.copy(softWrapDiffs = next) }
        viewModelScope.launch {
            settingsRepository.setSoftWrapDiffs(next)
        }
    }

    fun updateSessionSearchQuery(query: String) {
        _uiState.update { it.copy(sessionSearchQuery = query) }
    }

    private suspend fun ensureServerSessionAttached(
        serverId: String,
        profileName: String,
        localOrServerSessionId: String,
        titleHint: String,
        forceCreateNew: Boolean = false,
    ): String {
        val connectGenAtStart = (gatewayClient.state.value as? ConnectionState.Connected)?.connectionGeneration
        val profileSet = subscribedServerSessions.computeIfAbsent(profileName) {
            java.util.Collections.newSetFromMap(ConcurrentHashMap())
        }
        if (!forceCreateNew &&
            !LocalSessionIds.isOfflinePlaceholder(localOrServerSessionId) &&
            profileSet.contains(localOrServerSessionId) &&
            connectGenAtStart != null &&
            connectGenAtStart == lastConnectedGeneration
        ) {
            return localOrServerSessionId
        }
        if (!forceCreateNew && !LocalSessionIds.isOfflinePlaceholder(localOrServerSessionId)) {
            val resumedResult = runCatching {
                gatewayClient.resumeSession(localOrServerSessionId, profile = profileName)
            }
            resumedResult.onFailure { err ->
                logSendFailure("session.resume", profileName, localOrServerSessionId, err)
            }
            val resumed = resumedResult.getOrNull()
            if (resumed != null) {
                val canonicalStoredId = localOrServerSessionId
                val currentGen = (gatewayClient.state.value as? ConnectionState.Connected)?.connectionGeneration
                if (currentGen != null && currentGen == connectGenAtStart) {
                    recordSessionIdAlias(canonicalStoredId, resumed.sessionId)
                    if (resumed.canonicalStoredSessionId != canonicalStoredId) {
                        recordSessionIdAlias(resumed.canonicalStoredSessionId, resumed.sessionId)
                    }
                    profileSet.add(canonicalStoredId)
                }
                sessionProfileIndex[canonicalStoredId] = profileName
                return canonicalStoredId
            }
        }
        val seedMessages = com.hermes.android.protocol.model.SmartStartSeedBuilder.buildSeedMessages(
            enabled = _uiState.value.smartStartEnabled,
            instruction = _uiState.value.smartStartInstruction,
        )
        val created = try {
            gatewayClient.createSession(
                profile = profileName,
                title = titleHint.take(48),
                seedMessages = seedMessages,
            )
        } catch (err: Throwable) {
            if (err is kotlinx.coroutines.CancellationException) throw err
            logSendFailure("session.create(seed=${seedMessages != null})", profileName, localOrServerSessionId, err)
            if (seedMessages != null) {
                // Retry without Smart Start seed messages in case the host gateway rejects `messages` on `session.create`.
                gatewayClient.createSession(
                    profile = profileName,
                    title = titleHint.take(48),
                    seedMessages = null,
                )
            } else {
                throw err
            }
        }
        val canonicalStoredId = created.canonicalStoredSessionId
        val currentGen = (gatewayClient.state.value as? ConnectionState.Connected)?.connectionGeneration
        if (currentGen != null && currentGen == connectGenAtStart) {
            recordSessionIdAlias(canonicalStoredId, created.sessionId)
            profileSet.add(canonicalStoredId)
        }
        sessionProfileIndex[canonicalStoredId] = profileName
        val now = System.currentTimeMillis()
        store.upsertSession(
            SessionEntity(
                serverId = serverId,
                profileName = profileName,
                sessionId = canonicalStoredId,
                storedSessionId = canonicalStoredId,
                title = DatabaseSecretGuard.redactSecrets(titleHint.take(48)).ifBlank { "New Chat" },
                startedAt = now,
                lastActiveAt = now,
            )
        )
        return canonicalStoredId
    }

    private fun logSendFailure(
        stage: String,
        profileName: String,
        sessionId: String?,
        err: Throwable,
    ) {
        val gwErr = err as? JsonRpcGatewayException
        val safeMsg = com.hermes.android.protocol.security.SecretRedactor.redact(err.message.orEmpty())
        val safeDetail = gwErr?.detail?.let(com.hermes.android.protocol.security.SecretRedactor::redact)
        runCatching {
            android.util.Log.w(
                "DiaktorSend",
                "stage=$stage profile=$profileName sid=$sessionId code=${gwErr?.code} reason=${gwErr?.reason} field=${gwErr?.field} msg=$safeMsg detail=$safeDetail",
            )
        }
    }

    /**
     * Recovers from a `permission_denied` refusal on `prompt.submit`:
     * 1. Evicts stale WS subscription / runtime alias state for `(profileName, sessionId)`.
     * 2. First attempts `session.resume` on the EXISTING session so chat continuity is preserved
     *    whenever the WS socket simply lost or had not yet registered its subscription.
     * 3. Only if re-attaching the existing session fails or is still denied (and
     *    [allowFreshSessionFallback] is enabled), attaches a brand-new session and retries once.
     */
    private suspend fun recoverPromptAfterPermissionDenied(
        serverId: String,
        profileName: String,
        sessionId: String,
        params: PromptSubmitParams,
        finalText: String,
        submissionId: String,
        nowMs: Long,
        allowFreshSessionFallback: Boolean = true,
    ): Boolean {
        evictSessionAttachment(profileName, sessionId)

        if (!LocalSessionIds.isOfflinePlaceholder(sessionId)) {
            val reattachedAndSent = runCatching {
                val resumed = gatewayClient.resumeSession(
                    sessionId = sessionId,
                    profile = profileName,
                    omitMessages = true,
                )
                recordSessionIdAlias(sessionId, resumed.sessionId)
                if (resumed.canonicalStoredSessionId != sessionId) {
                    recordSessionIdAlias(resumed.canonicalStoredSessionId, resumed.sessionId)
                }
                subscribedServerSessions
                    .computeIfAbsent(profileName) { java.util.Collections.newSetFromMap(ConcurrentHashMap()) }
                    .add(sessionId)
                sessionProfileIndex[sessionId] = profileName
                gatewayClient.submitPrompt(params.copy(sessionId = resumed.sessionId))
            }
            if (reattachedAndSent.isSuccess) {
                return true
            }
            reattachedAndSent.exceptionOrNull()?.let { err ->
                logSendFailure("recover.resume+submit", profileName, sessionId, err)
            }
            evictSessionAttachment(profileName, sessionId)
        }

        if (!allowFreshSessionFallback) {
            return false
        }

        val freshResult = runCatching {
            val freshSid = ensureServerSessionAttached(
                serverId = serverId,
                profileName = profileName,
                localOrServerSessionId = sessionId,
                titleHint = finalText.take(48),
                forceCreateNew = true,
            )
            store.commitUserMessage(
                key = SessionKey(serverId, profileName, freshSid),
                itemId = "user:$submissionId",
                content = finalText,
                submissionId = submissionId,
                nowMs = nowMs,
            )
            if (_uiState.value.activeProfileName == profileName && _uiState.value.activeSessionId == sessionId) {
                _uiState.update { it.copy(activeSessionId = freshSid) }
                observeTimelineFor(SessionKey(serverId, profileName, freshSid))
            }
            gatewayClient.submitPrompt(params.copy(sessionId = resolveRuntimeSessionId(freshSid)))
        }
        freshResult.exceptionOrNull()?.let { err ->
            logSendFailure("recover.create+submit", profileName, sessionId, err)
        }
        return freshResult.isSuccess
    }

    fun sendCurrentDraft(queued: Boolean = false) {
        val state = _uiState.value
        val rawText = state.composerDraft.trim()
        val passageComments = state.tier2.passageComments

        // Intercept `/bg <prompt>` -> submit via `prompt.background` into a dismissible side-task card!
        if (rawText.startsWith("/bg ", ignoreCase = true) && passageComments.isEmpty() && state.attachments.isEmpty()) {
            val bgPrompt = rawText.substring(4).trim()
            if (bgPrompt.isNotEmpty()) {
                _uiState.update { it.copy(composerDraft = "") }
                submitBackgroundPrompt(bgPrompt)
                return
            }
        }
        // Intercept `/btw <question>` -> submit via `prompt.btw` into a dismissible inline aside card!
        if (rawText.startsWith("/btw ", ignoreCase = true) && passageComments.isEmpty() && state.attachments.isEmpty()) {
            val btwQuestion = rawText.substring(5).trim()
            if (btwQuestion.isNotEmpty()) {
                _uiState.update { it.copy(composerDraft = "") }
                askAsideBtw(quote = null, question = btwQuestion)
                return
            }
        }

        val text = if (passageComments.isNotEmpty()) {
            PassageCommentFormatter.composePrompt(passageComments, rawText)
        } else {
            rawText
        }
        val nonLocalAttachments = state.attachments.filter { it.localPath.isNullOrBlank() }
        val localAttachments = state.attachments.filter { !it.localPath.isNullOrBlank() }
        if (text.isEmpty() && localAttachments.isEmpty()) return
        if (localAttachments.isNotEmpty() && state.connectionState !is ConnectionState.Connected) {
            showTransientChatBanner("Connect to Hermes to send shared attachments")
            return
        }
        if (!sendInFlight.compareAndSet(false, true)) return
        clearSmartReplySuggestion()
        if (text.startsWith("/")) {
            slashUsageStore?.recordUse(text)
        }

        // Clear composer state synchronously before launching async uploads/submission so a rapid
        // double-tap cannot re-enter with the same draft or local files.
        state.activeSessionId?.let { perSessionAttachments.remove(it) }
        _uiState.update {
            it.copy(
                composerDraft = "",
                attachments = emptyList(),
                goneSessionRescue = null,
                unreadDividerItemId = null,
                tier2 = it.tier2.copy(passageComments = emptyList()),
            )
        }

        viewModelScope.launch {
            try {
                val serverId = state.activeServer?.serverId ?: LOCAL_OFFLINE_SERVER_ID
                val profileName = state.activeProfileName
                val isConnected = _uiState.value.connectionState is ConnectionState.Connected
                inEphemeralNewChat = false

                val titleHint = text.ifBlank {
                    localAttachments.firstOrNull()?.label ?: "Shared attachment"
                }.take(48)

                var sessionId: String
                var attachError: Throwable? = null
                val existingSid = state.activeSessionId
                if (isConnected) {
                    val attachedResult = runCatching {
                        ensureServerSessionAttached(
                            serverId = serverId,
                            profileName = profileName,
                            localOrServerSessionId = existingSid ?: "${LocalSessionIds.OFFLINE_PREFIX}new",
                            titleHint = titleHint,
                            forceCreateNew = existingSid == null,
                        )
                    }
                    attachedResult.onFailure { err ->
                        attachError = err
                        logSendFailure("send.attach", profileName, existingSid, err)
                    }
                    sessionId = attachedResult.getOrNull()
                        ?: existingSid
                        ?: createNewSessionInternal(serverId, profileName, title = titleHint)
                } else {
                    sessionId = existingSid ?: createNewSessionInternal(serverId, profileName, title = titleHint)
                }
                if (sessionId != existingSid) {
                    val stillSameContext = _uiState.value.activeProfileName == profileName &&
                        _uiState.value.activeSessionId == existingSid
                    if (stillSameContext) {
                        _uiState.update { it.copy(activeSessionId = sessionId) }
                        observeTimelineFor(SessionKey(serverId, profileName, sessionId))
                    }
                }

                // Stage any shared image/file attachments via Hermes RPCs before prompt.submit.
                var finalText = text
                val uploadedAttachments = mutableListOf<CanonicalAttachment>()
                val uploadedImageMediaPaths = mutableListOf<String>()
                if (localAttachments.isNotEmpty()) {
                    if (LocalSessionIds.isOfflinePlaceholder(sessionId)) {
                        val restoredChips = nonLocalAttachments + localAttachments
                        perSessionAttachments[sessionId] = restoredChips
                        val stillOnSession = _uiState.value.activeProfileName == profileName &&
                            _uiState.value.activeSessionId == sessionId
                        if (stillOnSession) {
                            _uiState.update { cur ->
                                cur.copy(
                                    composerDraft = SharePayloadExtractor.mergeDraftText(cur.composerDraft, text),
                                    attachments = restoredChips + cur.attachments,
                                )
                            }
                        } else {
                            savePersistedDraft(
                                serverId,
                                profileName,
                                sessionId,
                                SharePayloadExtractor.mergeDraftText(loadPersistedDraft(serverId, profileName, sessionId), text),
                            )
                        }
                        val errMsg = attachError?.message?.take(64)?.ifBlank { null } ?: "could not start session"
                        showTransientChatBanner("Could not upload attachment: $errMsg")
                        return@launch
                    }

                    val uploadedRefs = mutableListOf<String>()
                    val remainingAttachments = localAttachments.toMutableList()
                    var uploadedImages = 0
                    var uploadedCount = 0
                    showTransientChatBanner("Uploading ${localAttachments.size} attachment(s)…", autoClearMs = 10_000L)
                    for (chip in localAttachments) {
                        val path = chip.localPath ?: continue
                        val uploadResult = runCatching {
                            val file = File(path)
                            if (!file.isFile) {
                                throw IllegalStateException("File unavailable")
                            }
                            val isImageChip = chip.kind == "image" ||
                                chip.mimeType?.startsWith("image/", ignoreCase = true) == true
                            val encodedPayload = if (isImageChip) {
                                withContext(Dispatchers.IO) {
                                    ImageAttachmentEncoder.encodeForUpload(
                                        file = file,
                                        originalFilename = chip.label,
                                        originalMimeType = chip.mimeType,
                                    )
                                }
                            } else {
                                val bytes = withContext(Dispatchers.IO) { file.readBytes() }
                                com.hermes.android.os.EncodedImageAttachment(
                                    bytes = bytes,
                                    mimeType = chip.mimeType?.takeIf { it.isNotBlank() } ?: "application/octet-stream",
                                    filename = chip.label,
                                )
                            }
                            val encoded = withContext(Dispatchers.Default) {
                                Base64.getEncoder().encodeToString(encodedPayload.bytes)
                            }

                            data class UploadedItemOutcome(
                                val refText: String? = null,
                                val attachment: CanonicalAttachment? = null,
                                val mediaPath: String? = null,
                                val isImage: Boolean = false,
                            )

                            fun extractImageAttachment(
                                obj: JsonObject,
                                fallbackMime: String,
                            ): Pair<CanonicalAttachment?, String?> {
                                fun JsonObject.str(key: String): String? =
                                    (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                                val nested = obj["attachment"] as? JsonObject
                                    ?: (obj["image"] as? JsonObject)
                                val hostPath = nested?.str("path")
                                    ?: obj.str("path")
                                    ?: obj.str("file_path")
                                    ?: obj.str("image_path")
                                val mime = nested?.str("mime")
                                    ?: nested?.str("mime_type")
                                    ?: obj.str("mime")
                                    ?: obj.str("mime_type")
                                    ?: fallbackMime
                                val ref = obj.str("ref_text")
                                val canonical = hostPath?.let { CanonicalAttachment(path = it, mime = mime) }
                                return canonical to ref
                            }

                            suspend fun uploadWithSession(targetSid: String): UploadedItemOutcome {
                                val wireSessionId = resolveRuntimeSessionId(targetSid)
                                return if (isImageChip) {
                                    try {
                                        val resObj = gatewayClient.attachImageBytes(
                                            sessionId = wireSessionId,
                                            contentBase64 = encoded,
                                            filename = encodedPayload.filename,
                                            profile = profileName,
                                        )
                                        val (canonical, ref) = extractImageAttachment(resObj, encodedPayload.mimeType)
                                        if (canonical != null) {
                                            com.hermes.android.ui.chat.HostMediaCache.decodeDownsampled(encodedPayload.bytes)
                                                ?.let { bmp ->
                                                    com.hermes.android.ui.chat.HostMediaCache.putBitmap(canonical.path, bmp)
                                                }
                                        }
                                        UploadedItemOutcome(
                                            refText = ref,
                                            attachment = canonical,
                                            mediaPath = canonical?.path,
                                            isImage = true,
                                        )
                                    } catch (imgErr: JsonRpcGatewayException) {
                                        // Older/alternative gateways may only expose `file.attach`.
                                        if (imgErr.code == -32601 || imgErr.code == 4000) {
                                            val res = gatewayClient.attachFileDataUrl(
                                                sessionId = wireSessionId,
                                                dataUrl = "data:${encodedPayload.mimeType};base64,$encoded",
                                                name = encodedPayload.filename,
                                                path = "",
                                                profile = profileName,
                                            )
                                            val hostPath = res.path?.takeIf { it.isNotBlank() }
                                            val canonical = hostPath?.let {
                                                CanonicalAttachment(path = it, mime = encodedPayload.mimeType)
                                            }
                                            if (canonical != null) {
                                                com.hermes.android.ui.chat.HostMediaCache.decodeDownsampled(encodedPayload.bytes)
                                                    ?.let { bmp ->
                                                        com.hermes.android.ui.chat.HostMediaCache.putBitmap(canonical.path, bmp)
                                                    }
                                            }
                                            val ref = res.refText?.takeIf { it.startsWith("@file:") }
                                                ?: hostPath?.let { "@file:$it" }
                                            UploadedItemOutcome(
                                                refText = if (canonical == null) ref else null,
                                                attachment = canonical,
                                                mediaPath = canonical?.path,
                                                isImage = true,
                                            )
                                        } else {
                                            throw imgErr
                                        }
                                    }
                                } else {
                                    val res = gatewayClient.attachFileDataUrl(
                                        sessionId = wireSessionId,
                                        dataUrl = "data:${encodedPayload.mimeType};base64,$encoded",
                                        name = encodedPayload.filename,
                                        path = "",
                                        profile = profileName,
                                    )
                                    val ref = res.refText?.takeIf { it.startsWith("@file:") }
                                        ?: res.path?.takeIf { it.isNotBlank() }?.let { "@file:$it" }
                                    UploadedItemOutcome(refText = ref, isImage = false)
                                }
                            }
                            try {
                                uploadWithSession(sessionId)
                            } catch (uploadErr: Throwable) {
                                if (isPermissionDeniedError(uploadErr)) {
                                    evictSessionAttachment(profileName, sessionId)
                                    val reattachedSid = ensureServerSessionAttached(
                                        serverId = serverId,
                                        profileName = profileName,
                                        localOrServerSessionId = sessionId,
                                        titleHint = titleHint,
                                        forceCreateNew = LocalSessionIds.isOfflinePlaceholder(sessionId),
                                    )
                                    sessionId = reattachedSid
                                    uploadWithSession(reattachedSid)
                                } else {
                                    throw uploadErr
                                }
                            }
                        }
                        uploadResult.onSuccess { outcome ->
                            if (!outcome.refText.isNullOrBlank()) uploadedRefs += outcome.refText
                            outcome.attachment?.let { uploadedAttachments += it }
                            outcome.mediaPath?.let { uploadedImageMediaPaths += it }
                            if (outcome.isImage) uploadedImages++
                            uploadedCount++
                            remainingAttachments.remove(chip)
                            deleteSharedTempFile(chip.localPath)
                        }.onFailure { err ->
                            logSendFailure("send.upload(${chip.kind})", profileName, sessionId, err)
                            val reason = err.message?.take(64)?.ifBlank { null } ?: "upload failed"
                            val restoredDraftBase = (listOf(text) + uploadedRefs)
                                .filter { it.isNotBlank() }
                                .joinToString("\n")
                            val restoredChips = nonLocalAttachments + remainingAttachments
                            perSessionAttachments[sessionId] = restoredChips
                            val stillOnSession = _uiState.value.activeProfileName == profileName &&
                                _uiState.value.activeSessionId == sessionId
                            if (stillOnSession) {
                                _uiState.update { cur ->
                                    cur.copy(
                                        composerDraft = SharePayloadExtractor.mergeDraftText(cur.composerDraft, restoredDraftBase),
                                        attachments = restoredChips + cur.attachments,
                                    )
                                }
                            } else {
                                savePersistedDraft(
                                    serverId,
                                    profileName,
                                    sessionId,
                                    SharePayloadExtractor.mergeDraftText(loadPersistedDraft(serverId, profileName, sessionId), restoredDraftBase),
                                )
                            }
                            val banner = if (uploadedCount > 0) {
                                "Uploaded $uploadedCount of ${localAttachments.size}; failed on ${chip.label}: $reason"
                            } else {
                                "Could not upload ${chip.label}: $reason"
                            }
                            showTransientChatBanner(banner)
                            return@launch
                        }
                    }
                    dismissChatActionBanner()
                    finalText = (listOf(text) + uploadedRefs)
                        .filter { it.isNotBlank() }
                        .joinToString("\n")
                        .ifBlank {
                            if (uploadedImages == 1) "Shared image" else "Shared $uploadedImages images"
                        }
                }

                val key = SessionKey(serverId, profileName, sessionId)
                val submissionId = "sub-${UUID.randomUUID()}"
                val nowMs = System.currentTimeMillis()
                val localBubbleContent = if (uploadedImageMediaPaths.isNotEmpty()) {
                    val mediaLines = uploadedImageMediaPaths.joinToString("\n") { "MEDIA:$it" }
                    val captionText = if (text.isBlank() && (finalText == "Shared image" || finalText.startsWith("Shared ") && finalText.endsWith(" images"))) {
                        ""
                    } else {
                        finalText
                    }
                    listOf(captionText, mediaLines).filter { it.isNotBlank() }.joinToString("\n")
                } else {
                    finalText
                }

                store.commitUserMessage(
                    key = key,
                    itemId = "user:$submissionId",
                    content = localBubbleContent,
                    submissionId = submissionId,
                    nowMs = nowMs,
                )

                val modelOverride = if (state.modelOverrideActive || !state.reasoningEffortWire.isNullOrBlank()) {
                    CanonicalModelOverride(
                        model = state.activeModelLabel,
                        provider = state.activeProviderName,
                        reasoning = state.reasoningEffortWire,
                    )
                } else {
                    null
                }
                val wireText = com.hermes.android.protocol.model.ShortAnswersPromptShaper.apply(
                    text = finalText,
                    enabled = state.shortAnswersEnabled,
                )
                val params = PromptSubmitParams(
                    sessionId = sessionId,
                    profile = profileName,
                    text = wireText,
                    submissionId = submissionId,
                    queued = if (queued) true else null,
                    clarifyBatch = if (gatewayClient.backendClarifyBatch) true else null,
                    attachments = uploadedAttachments.takeIf { it.isNotEmpty() },
                    modelOverride = modelOverride,
                )
                savePersistedDraft(serverId, profileName, sessionId, "")
                draftStore?.clear(serverId, profileName, null)
                val sanitizedOutboxParams = params.copy(
                    text = DatabaseSecretGuard.redactSecrets(params.text),
                )
                val payloadJson = HermesJson.encodeToString(PromptSubmitParams.serializer(), sanitizedOutboxParams)
                val initialOutboxStatus = if (
                    _uiState.value.connectionState is ConnectionState.Connected &&
                    !LocalSessionIds.isOfflinePlaceholder(sessionId)
                ) {
                    "in_flight"
                } else {
                    "queued"
                }
                runCatching {
                    store.enqueueOutboundAction(
                        PendingOutboundActionEntity(
                            idempotencyKey = submissionId,
                            serverId = serverId,
                            profileName = profileName,
                            sessionId = sessionId,
                            actionType = "prompt.submit",
                            payloadJson = payloadJson,
                            status = initialOutboxStatus,
                            createdAt = nowMs,
                        )
                    )
                }.onFailure { err ->
                    android.util.Log.w(
                        "DiaktorOutbox",
                        "Skipped durable outbox enqueue after guard rejection: ${com.hermes.android.protocol.security.SecretRedactor.redact(err.message)}",
                    )
                }

                if (_uiState.value.connectionState is ConnectionState.Connected) {
                    outboxMutex.withLock {
                        val currentStatus = store.database.outboundActionDao().getAction(submissionId)?.status
                        if (currentStatus == "acked" || currentStatus == "failed") return@withLock
                        if (LocalSessionIds.isOfflinePlaceholder(sessionId)) {
                            // Never submit an offline placeholder `local-...` ID to the live server
                            // (it would always fail with misleading `permission_denied`); surface the
                            // real session-creation failure instead.
                            val errDetail = attachError?.let {
                                val gw = it as? JsonRpcGatewayException
                                listOfNotNull(gw?.reason, it.message?.takeIf { m -> m.isNotBlank() })
                                    .distinct()
                                    .joinToString(": ")
                            }?.take(80)
                            store.database.outboundActionDao().updateStatus(
                                idempotencyKey = submissionId,
                                status = "queued",
                                attemptIncrement = 0,
                                attemptAt = System.currentTimeMillis(),
                            )
                            _uiState.update {
                                it.copy(outboundStatusBySubmissionId = it.outboundStatusBySubmissionId + (submissionId to "failed"))
                            }
                            if (!errDetail.isNullOrBlank()) {
                                showTransientChatBanner("Could not start session: $errDetail")
                            }
                            return@withLock
                        }
                        store.markOutboundActionInFlight(submissionId)
                        val wireSid = resolveRuntimeSessionId(sessionId)
                        runCatching {
                            gatewayClient.submitPrompt(params.copy(sessionId = wireSid))
                        }.onSuccess { submitResult ->
                            store.ackOutboundAction(submissionId)
                            failedPendingBySession[sessionId]?.remove(submissionId)
                            if (submitResult is com.hermes.android.protocol.model.PromptSubmitResult.SidecarAccepted &&
                                submitResult.userRowId != null
                            ) {
                                runCatching {
                                    val existing = store.database.timelineDao().getItem(
                                        serverId = serverId,
                                        profileName = profileName,
                                        sessionId = sessionId,
                                        itemId = "user:$submissionId",
                                    )
                                    if (existing != null && existing.serverRowId == null) {
                                        store.database.timelineDao().upsertDeduped(
                                            existing.copy(serverRowId = submitResult.userRowId)
                                        )
                                    }
                                }
                            }
                            val queuedAdmissionId = when (submitResult) {
                                is com.hermes.android.protocol.model.PromptSubmitResult.AdmissionStatus ->
                                    if (submitResult.status == com.hermes.android.protocol.model.AdmissionState.QUEUED) {
                                        submitResult.admissionId.takeIf { it.isNotBlank() }
                                    } else {
                                        null
                                    }
                                is com.hermes.android.protocol.model.PromptSubmitResult.SidecarAccepted ->
                                    if (submitResult.status.equals("queued", ignoreCase = true)) {
                                        submitResult.admissionId?.takeIf { it.isNotBlank() } ?: ""
                                    } else {
                                        null
                                    }
                                is com.hermes.android.protocol.model.PromptSubmitResult.VoiceStopped -> null
                            }
                            if (queuedAdmissionId != null) {
                                val queuedEntry = PendingMessageEntry(
                                    idempotencyKey = submissionId,
                                    sessionId = sessionId,
                                    profileName = profileName,
                                    text = finalText,
                                    status = "server_queued",
                                    createdAt = nowMs,
                                    admissionId = queuedAdmissionId.takeIf { it.isNotBlank() },
                                )
                                serverQueuedBySession
                                    .computeIfAbsent(sessionId) { ConcurrentHashMap() }[submissionId] = queuedEntry
                                if (_uiState.value.activeSessionId == sessionId) {
                                    _uiState.update { cur ->
                                        val nextPending = (cur.pendingSessionMessages.filterNot { it.idempotencyKey == submissionId } + queuedEntry)
                                            .sortedBy { it.createdAt }
                                        cur.copy(
                                            queuedPromptCount = nextPending.count { it.status == "queued" || it.status == "server_queued" },
                                            pendingSessionMessages = nextPending,
                                            outboundStatusBySubmissionId = cur.outboundStatusBySubmissionId + (submissionId to "server_queued"),
                                        )
                                    }
                                }
                            } else if (_uiState.value.activeSessionId == sessionId) {
                                _uiState.update { cur ->
                                    cur.copy(
                                        outboundStatusBySubmissionId = cur.outboundStatusBySubmissionId - submissionId,
                                    )
                                }
                            }
                        }.onFailure { err ->
                            logSendFailure("send.submit(wire=$wireSid)", profileName, sessionId, err)
                            if (isPermissionDeniedError(err)) {
                                val recovered = recoverPromptAfterPermissionDenied(
                                    serverId = serverId,
                                    profileName = profileName,
                                    sessionId = sessionId,
                                    params = params,
                                    finalText = finalText,
                                    submissionId = submissionId,
                                    nowMs = nowMs,
                                    allowFreshSessionFallback = true,
                                )
                                if (recovered) {
                                    store.ackOutboundAction(submissionId)
                                    failedPendingBySession[sessionId]?.remove(submissionId)
                                    _uiState.update {
                                        it.copy(outboundStatusBySubmissionId = it.outboundStatusBySubmissionId - submissionId)
                                    }
                                } else {
                                    store.database.outboundActionDao().updateStatus(
                                        idempotencyKey = submissionId,
                                        status = "queued",
                                        attemptIncrement = 0,
                                        attemptAt = System.currentTimeMillis(),
                                    )
                                    _uiState.update {
                                        it.copy(outboundStatusBySubmissionId = it.outboundStatusBySubmissionId + (submissionId to "failed"))
                                    }
                                }
                            } else if (isSessionNotOwnedError(err)) {
                                store.markOutboundActionFailed(submissionId)
                                val conflictEntry = PendingMessageEntry(
                                    idempotencyKey = submissionId,
                                    sessionId = sessionId,
                                    profileName = profileName,
                                    text = finalText,
                                    status = "failed",
                                    isSessionNotOwned = true,
                                    errorDetail = "This chat is open in another window. Start a new conversation with this message?",
                                    createdAt = nowMs,
                                )
                                failedPendingBySession
                                    .computeIfAbsent(sessionId) { ConcurrentHashMap() }[submissionId] = conflictEntry
                                _uiState.update { cur ->
                                    val updatedPending = (cur.pendingSessionMessages.filterNot { it.idempotencyKey == submissionId } + conflictEntry)
                                        .sortedBy { it.createdAt }
                                    cur.copy(
                                        outboundStatusBySubmissionId = cur.outboundStatusBySubmissionId + (submissionId to "failed"),
                                        pendingSessionMessages = updatedPending,
                                    )
                                }
                            } else if (isNotFoundError(err)) {
                                // Mark stale outbox row failed so re-sending after draft restore never duplicates it.
                                store.markOutboundActionFailed(submissionId)
                                val stillOnSession = _uiState.value.activeProfileName == profileName &&
                                    _uiState.value.activeSessionId == sessionId
                                if (stillOnSession) {
                                    _uiState.update {
                                        it.copy(
                                            composerDraft = finalText,
                                            outboundStatusBySubmissionId = it.outboundStatusBySubmissionId + (submissionId to "failed"),
                                        )
                                    }
                                    handleGoneSession(sessionId, "session not found")
                                } else {
                                    savePersistedDraft(serverId, profileName, sessionId, finalText)
                                }
                            } else {
                                store.database.outboundActionDao().updateStatus(
                                    idempotencyKey = submissionId,
                                    status = "queued",
                                    attemptIncrement = 0,
                                    attemptAt = System.currentTimeMillis(),
                                )
                                _uiState.update {
                                    it.copy(outboundStatusBySubmissionId = it.outboundStatusBySubmissionId + (submissionId to "failed"))
                                }
                            }
                        }
                    }
                }
            } finally {
                sendInFlight.set(false)
            }
        }
    }

    fun discardPendingMessage(idempotencyKey: String) {
        viewModelScope.launch {
            runCatching { store.database.outboundActionDao().deleteAction(idempotencyKey) }
            failedPendingBySession.values.forEach { it.remove(idempotencyKey) }
            _uiState.update { cur ->
                cur.copy(
                    pendingSessionMessages = cur.pendingSessionMessages.filterNot { it.idempotencyKey == idempotencyKey },
                    outboundStatusBySubmissionId = cur.outboundStatusBySubmissionId - idempotencyKey,
                )
            }
        }
    }

    fun retryPendingMessage(idempotencyKey: String) {
        val entry = _uiState.value.pendingSessionMessages.firstOrNull { it.idempotencyKey == idempotencyKey } ?: return
        viewModelScope.launch {
            if (_uiState.value.connectionState !is ConnectionState.Connected) {
                showTransientChatBanner("Connect to Hermes to send pending message")
                return@launch
            }
            val serverId = _uiState.value.activeServer?.serverId ?: return@launch
            val action = store.database.outboundActionDao().getAction(idempotencyKey)
            val params = action?.let {
                runCatching { HermesJson.decodeFromString(PromptSubmitParams.serializer(), it.payloadJson) }.getOrNull()
            } ?: PromptSubmitParams(
                sessionId = entry.sessionId,
                profile = entry.profileName,
                text = entry.text,
                submissionId = idempotencyKey,
            )
            outboxMutex.withLock {
                runCatching {
                    val targetSid = ensureServerSessionAttached(
                        serverId = serverId,
                        profileName = entry.profileName,
                        localOrServerSessionId = params.sessionId,
                        titleHint = entry.text.take(48),
                        forceCreateNew = LocalSessionIds.isOfflinePlaceholder(params.sessionId),
                    )
                    gatewayClient.submitPrompt(
                        params.copy(
                            sessionId = resolveRuntimeSessionId(targetSid),
                            clarifyBatch = if (gatewayClient.backendClarifyBatch) true else null,
                        )
                    )
                }.onSuccess {
                    store.ackOutboundAction(idempotencyKey)
                    failedPendingBySession[entry.sessionId]?.remove(idempotencyKey)
                    _uiState.update { cur ->
                        cur.copy(
                            pendingSessionMessages = cur.pendingSessionMessages.filterNot { it.idempotencyKey == idempotencyKey },
                            outboundStatusBySubmissionId = cur.outboundStatusBySubmissionId - idempotencyKey,
                        )
                    }
                    showTransientChatBanner("Pending message sent")
                }.onFailure { err ->
                    val msg = err.message.orEmpty()
                    if (isPermissionDeniedError(err)) {
                        val recovered = recoverPromptAfterPermissionDenied(
                            serverId = serverId,
                            profileName = entry.profileName,
                            sessionId = params.sessionId,
                            params = params,
                            finalText = entry.text,
                            submissionId = idempotencyKey,
                            nowMs = entry.createdAt,
                            allowFreshSessionFallback = true,
                        )
                        if (recovered) {
                            store.ackOutboundAction(idempotencyKey)
                            failedPendingBySession[entry.sessionId]?.remove(idempotencyKey)
                            _uiState.update { cur ->
                                cur.copy(
                                    pendingSessionMessages = cur.pendingSessionMessages.filterNot { it.idempotencyKey == idempotencyKey },
                                    outboundStatusBySubmissionId = cur.outboundStatusBySubmissionId - idempotencyKey,
                                )
                            }
                            showTransientChatBanner("Pending message sent")
                        } else {
                            showTransientChatBanner("Retry failed: ${msg.take(64).ifBlank { "error" }}")
                        }
                    } else if (isSessionNotOwnedError(err)) {
                        val updated = entry.copy(
                            status = "failed",
                            isSessionNotOwned = true,
                            errorDetail = "This chat is open in another window. Start a new conversation with this message?",
                        )
                        failedPendingBySession
                            .computeIfAbsent(entry.sessionId) { ConcurrentHashMap() }[idempotencyKey] = updated
                        _uiState.update { cur ->
                            cur.copy(
                                pendingSessionMessages = cur.pendingSessionMessages.map {
                                    if (it.idempotencyKey == idempotencyKey) updated else it
                                },
                            )
                        }
                    } else {
                        showTransientChatBanner("Retry failed: ${msg.take(64).ifBlank { "error" }}")
                    }
                }
            }
        }
    }

    fun movePendingMessageToNewChat(idempotencyKey: String) {
        val entry = _uiState.value.pendingSessionMessages.firstOrNull { it.idempotencyKey == idempotencyKey } ?: return
        discardPendingMessage(idempotencyKey)
        createNewChat(carryDraft = entry.text)
        if (_uiState.value.connectionState is ConnectionState.Connected) {
            sendCurrentDraft(queued = false)
        } else {
            showTransientChatBanner("Moved to new conversation — review and send")
        }
    }

    /**
     * Opens a fresh blank chat WITHOUT persisting an empty row in the sidebar.
     * The conversation is created and added to the sidebar only when the first message is sent.
     */
    fun createNewChat(carryDraft: String? = null) {
        val prev = _uiState.value
        saveSessionUsageSnapshot(prev)
        saveSessionAttachments(prev.activeSessionId, prev.attachments)
        inEphemeralNewChat = true
        timelineJob?.cancel()
        timelineJob = null
        outboundObserverJob?.cancel()
        outboundObserverJob = null
        clearSmartReplySuggestion()
        _uiState.update {
            it.copy(
                activeSessionId = null,
                activeSessionCwd = null,
                timeline = emptyList(),
                isGenerating = false,
                goneSessionRescue = null,
                pendingSessionMessages = emptyList(),
                outboundStatusBySubmissionId = emptyMap(),
                activeWorkspaceDestination = null,
                modelOverrideActive = false,
                reasoningEffort = null,
                reasoningEffortWire = null,
                composerDraft = carryDraft ?: "",
                attachments = emptyList(),
                artifacts = emptyList(),
                terminalStreams = emptyList(),
                tier2 = it.tier2.copy(
                    sessionControl = null,
                    backgroundTasks = emptyList(),
                    rollback = RollbackUiState(),
                ),
                contextUsedTokens = 0L,
                sessionUsage = SessionUsageSnapshot(
                    sessionId = null,
                    model = it.activeModelLabel,
                    provider = it.activeProviderName,
                    contextMaxTokens = it.contextMaxTokens,
                ),
            )
        }
    }

    /**
     * Pulls up to the most recent conversations from the Hermes server for the active profile,
     * reconciles live running status via `session.active_list` (never `/api/sessions`'s `is_active`
     * which only means "loaded/recent"), prunes stale or server-deleted rows, and respects
     * in-flight local delete tombstones.
     */
    fun refreshRecentSessionsForActiveProfile(limit: Int = 100) {
        sessionsRefreshJob?.cancel()
        sessionsRefreshJob = viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            val profileName = ctx.profile
            val isConnected = _uiState.value.connectionState is ConnectionState.Connected
            val currentSid = _uiState.value.activeSessionId
            val fetchResult = runCatching {
                coroutineScope {
                    val listDeferred = async {
                        restClient.listSessions(
                            serverId = ctx.serverId,
                            endpoint = ctx.endpoint,
                            limit = limit,
                            profile = profileName,
                            archived = "include",
                            excludeSources = "cron",
                            allowInsecureLan = ctx.allowInsecureLan,
                        )
                    }
                    val activeDeferred = if (isConnected) {
                        async {
                            runCatching {
                                gatewayClient.listActiveSessions(currentSessionId = currentSid)
                            }.getOrNull()
                        }
                    } else {
                        null
                    }
                    listDeferred.await() to activeDeferred?.await()
                }
            }
            fetchResult.onSuccess { (resp, activeList) ->
                val sessionDao = store.database.sessionDao()
                val timelineDao = store.database.timelineDao()
                val outboundDao = store.database.outboundActionDao()
                // Ensure profile exists so foreign key constraint on sessions is satisfied.
                if (store.database.profileDao().getProfile(ctx.serverId, profileName) == null) {
                    store.upsertProfile(
                        ProfileEntity(
                            serverId = ctx.serverId,
                            name = profileName,
                            displayName = profileName,
                            isDefault = profileName == "default",
                            updatedAt = System.currentTimeMillis(),
                        )
                    )
                }

                // Build true live turn-running set from `session.active_list` (never `row.isActive`).
                val liveRunningIds: Set<String>? = activeList?.let { list ->
                    buildSet {
                        for (item in list.sessions) {
                            if (!item.isTurnRunning) continue
                            if (item.sessionKey.isNotBlank()) add(item.sessionKey)
                            if (item.id.isNotBlank()) add(item.id)
                        }
                    }
                }

                val returnedIds = HashSet<String>(resp.items.size)
                val returnedLineageIds = HashSet<String>()
                var oldestReturnedNonPinnedMs: Long? = null

                for (row in resp.items) {
                    if (row.id.isBlank()) continue
                    if (isSessionTombstoned(row.id) ||
                        isSessionTombstoned(row.lineageRootId) ||
                        row.lineageIds.any(::isSessionTombstoned)
                    ) {
                        continue
                    }
                    returnedIds.add(row.id)
                    row.lineageRootId?.takeIf { it.isNotBlank() }?.let { returnedLineageIds.add(it) }
                    row.lineageIds.forEach { lid -> if (lid.isNotBlank()) returnedLineageIds.add(lid) }

                    val existing = sessionDao.getSession(ctx.serverId, profileName, row.id)
                    val startedMs = normalizeEpochMs(row.startedAt).takeIf { it > 0L }
                        ?: existing?.startedAt ?: 0L
                    val lastActiveMs = normalizeEpochMs(row.lastActive).takeIf { it > 0L }
                        ?: startedMs.takeIf { it > 0L }
                        ?: existing?.lastActiveAt
                        ?: 0L
                    if (!row.pinned && lastActiveMs > 0L) {
                        val curOldest = oldestReturnedNonPinnedMs
                        if (curOldest == null || lastActiveMs < curOldest) {
                            oldestReturnedNonPinnedMs = lastActiveMs
                        }
                    }

                    val resolvedTitle = row.title?.trim()?.takeIf { it.isNotBlank() }
                        ?: existing?.title?.takeIf { it.isNotBlank() }
                        ?: row.preview?.trim()?.take(48)?.takeIf { it.isNotBlank() }
                        ?: "Untitled Chat"
                    val safeTitle = DatabaseSecretGuard.redactSecrets(resolvedTitle).ifBlank { "Untitled Chat" }
                    val safePreview = DatabaseSecretGuard.redactSecrets(row.preview?.trim() ?: existing?.preview.orEmpty())

                    val sessionKey = SessionKey(ctx.serverId, profileName, row.id)
                    val hasLocalStream = store.overlay.snapshotSession(sessionKey)?.hasDraftContent == true
                    val isRowRunning = when {
                        hasLocalStream -> true
                        liveRunningIds != null -> row.id in liveRunningIds ||
                            (row.lineageRootId != null && row.lineageRootId in liveRunningIds) ||
                            row.lineageIds.any { it in liveRunningIds }
                        else -> false
                    }

                    sessionProfileIndex[row.id] = profileName
                    store.upsertSession(
                        SessionEntity(
                            serverId = ctx.serverId,
                            profileName = profileName,
                            sessionId = row.id,
                            storedSessionId = row.id,
                            lineageRootId = row.lineageRootId ?: existing?.lineageRootId,
                            title = safeTitle,
                            preview = safePreview,
                            model = row.model ?: existing?.model,
                            source = row.source ?: existing?.source,
                            isCanonicalBotChat = existing?.isCanonicalBotChat == true ||
                                resolvedTitle.equals(CanonicalBotRosterResolver.CANONICAL_BOT_CHAT_TITLE, ignoreCase = true),
                            isRunning = isRowRunning,
                            isArchived = row.archived,
                            isHidden = row.hidden,
                            isPinned = row.pinned,
                            unread = row.unread,
                            messageCount = maxOf(row.messageCount, existing?.messageCount ?: 0),
                            revision = existing?.revision ?: 0,
                            executionGeneration = existing?.executionGeneration ?: 0,
                            authorityEpoch = existing?.authorityEpoch ?: 0,
                            replayEpoch = existing?.replayEpoch,
                            lastSeq = existing?.lastSeq ?: 0L,
                            startedAt = startedMs,
                            lastActiveAt = lastActiveMs,
                        )
                    )
                }

                // Prune cached server sessions that were deleted remotely or superseded by compression.
                val fetchedCompleteProfile = (resp.total > 0 && resp.items.size >= resp.total) ||
                    (resp.offset == 0 && resp.items.size < limit)
                val cachedRows = sessionDao.listSessions(ctx.serverId, profileName)
                for (cached in cachedRows) {
                    val sid = cached.sessionId
                    if (sid in returnedIds) continue
                    if (LocalSessionIds.isOfflinePlaceholder(sid)) continue
                    if (sid == pendingHydratingSessionId) continue
                    if (outboundDao.countPendingForSession(ctx.serverId, profileName, sid) > 0) continue

                    val isSupersededLineage = sid in returnedLineageIds ||
                        (cached.lineageRootId != null && cached.lineageRootId in returnedLineageIds)
                    val missingFromRecencyWindow = oldestReturnedNonPinnedMs != null &&
                        !cached.isPinned &&
                        cached.lastActiveAt >= oldestReturnedNonPinnedMs
                    if (isSessionTombstoned(sid) || fetchedCompleteProfile || isSupersededLineage || missingFromRecencyWindow) {
                        subscribedServerSessions[profileName]?.remove(sid)
                        timelineDao.deleteSessionItems(ctx.serverId, profileName, sid)
                        sessionDao.deleteSession(ctx.serverId, profileName, sid)
                    }
                }
            }.onFailure { err ->
                if (err is kotlinx.coroutines.CancellationException) throw err
                android.util.Log.w("DiaktorSessions", "listSessions($profileName) failed: ${err.message}")
            }
        }
    }

    fun dismissChatActionBanner() {
        _uiState.update { it.copy(chatActionBanner = null) }
    }

    private fun showTransientChatBanner(message: String, autoClearMs: Long = 3_500L) {
        _uiState.update { it.copy(chatActionBanner = message) }
        viewModelScope.launch {
            delay(autoClearMs)
            _uiState.update { cur ->
                if (cur.chatActionBanner == message) cur.copy(chatActionBanner = null) else cur
            }
        }
    }

    fun archiveSession(sessionId: String, archived: Boolean = true) {
        viewModelScope.launch {
            val state = _uiState.value
            val serverId = state.activeServer?.serverId ?: LOCAL_OFFLINE_SERVER_ID
            val profileName = store.database.sessionDao().findProfileForSession(serverId, sessionId)
                ?: state.activeProfileName
            store.database.sessionDao().setArchived(
                serverId = serverId,
                profileName = profileName,
                sessionId = sessionId,
                archived = archived,
            )
            if (archived && state.activeSessionId == sessionId) {
                createNewChat(carryDraft = "")
            }
            var serverOk = true
            if (!LocalSessionIds.isOfflinePlaceholder(sessionId)) {
                val ctx = activeEndpointContext()
                if (ctx != null) {
                    suspend fun attemptPatch(): Result<Unit> = runCatching {
                        val snapResult = runCatching {
                            restClient.getSessionMutationSnapshot(
                                serverId = ctx.serverId,
                                endpoint = ctx.endpoint,
                                sessionId = sessionId,
                                profile = profileName,
                                allowInsecureLan = ctx.allowInsecureLan,
                            )
                        }
                        val snap = snapResult.getOrElse { err ->
                            if (isMissingMutationSnapshotRoute(err)) null else throw err
                        }
                        restClient.patchSession(
                            serverId = ctx.serverId,
                            endpoint = ctx.endpoint,
                            sessionId = sessionId,
                            patch = SessionPatchRequest(
                                requestId = snap?.let { UUID.randomUUID().toString().replace("-", "") },
                                expectedRevision = snap?.runtimeRevision,
                                expectedGeneration = snap?.runtimeGeneration,
                                archived = archived,
                                profile = profileName,
                            ),
                            profile = profileName,
                            allowInsecureLan = ctx.allowInsecureLan,
                        )
                        Unit
                    }
                    var result = attemptPatch()
                    val firstErr = result.exceptionOrNull()
                    if (firstErr is RestApiException && firstErr.statusCode == 409) {
                        delay(200L)
                        result = attemptPatch()
                    }
                    result.onFailure { err ->
                        serverOk = false
                        android.util.Log.w("DiaktorSessions", "archiveSession($sessionId) failed: ${err.message}")
                        refreshRecentSessionsForActiveProfile()
                    }
                }
            }
            showTransientChatBanner(
                when {
                    !serverOk -> "Could not sync archive status with server"
                    archived -> "Chat archived"
                    else -> "Chat restored"
                }
            )
        }
    }

    fun pinSession(sessionId: String, pinned: Boolean) {
        viewModelScope.launch {
            val state = _uiState.value
            val serverId = state.activeServer?.serverId ?: LOCAL_OFFLINE_SERVER_ID
            val profileName = store.database.sessionDao().findProfileForSession(serverId, sessionId)
                ?: state.activeProfileName
            store.database.sessionDao().setPinned(
                serverId = serverId,
                profileName = profileName,
                sessionId = sessionId,
                pinned = pinned,
            )
            var serverOk = true
            if (!LocalSessionIds.isOfflinePlaceholder(sessionId)) {
                val ctx = activeEndpointContext()
                if (ctx != null) {
                    suspend fun attemptPatch(): Result<Unit> = runCatching {
                        val snapResult = runCatching {
                            restClient.getSessionMutationSnapshot(
                                serverId = ctx.serverId,
                                endpoint = ctx.endpoint,
                                sessionId = sessionId,
                                profile = profileName,
                                allowInsecureLan = ctx.allowInsecureLan,
                            )
                        }
                        val snap = snapResult.getOrElse { err ->
                            if (isMissingMutationSnapshotRoute(err)) null else throw err
                        }
                        restClient.patchSession(
                            serverId = ctx.serverId,
                            endpoint = ctx.endpoint,
                            sessionId = sessionId,
                            patch = SessionPatchRequest(
                                requestId = snap?.let { UUID.randomUUID().toString().replace("-", "") },
                                expectedRevision = snap?.runtimeRevision,
                                expectedGeneration = snap?.runtimeGeneration,
                                pinned = pinned,
                                profile = profileName,
                            ),
                            profile = profileName,
                            allowInsecureLan = ctx.allowInsecureLan,
                        )
                        Unit
                    }
                    var result = attemptPatch()
                    val firstErr = result.exceptionOrNull()
                    if (firstErr is RestApiException && firstErr.statusCode == 409) {
                        delay(200L)
                        result = attemptPatch()
                    }
                    result.onFailure { err ->
                        serverOk = false
                        android.util.Log.w("DiaktorSessions", "pinSession($sessionId) failed: ${err.message}")
                        refreshRecentSessionsForActiveProfile()
                    }
                }
            }
            showTransientChatBanner(
                when {
                    !serverOk -> "Could not sync pin status with server"
                    pinned -> "Chat pinned"
                    else -> "Chat unpinned"
                }
            )
        }
    }

    fun deleteSession(sessionId: String, openNewChatIfActive: Boolean = true) {
        viewModelScope.launch {
            val state = _uiState.value
            val serverId = state.activeServer?.serverId ?: LOCAL_OFFLINE_SERVER_ID
            val sessionDao = store.database.sessionDao()
            val timelineDao = store.database.timelineDao()
            val profileName = sessionDao.findProfileForSession(serverId, sessionId)
                ?: state.activeProfileName
            val existingRow = sessionDao.getSession(serverId, profileName, sessionId)
            val lineageRootId = existingRow?.lineageRootId?.takeIf { it.isNotBlank() }
            val storedSid = existingRow?.storedSessionId?.takeIf { it.isNotBlank() && it != sessionId }
            val wasActive = state.activeSessionId == sessionId

            // Tombstone immediately and cancel any stale list refresh so an in-flight GET /api/sessions
            // cannot resurrect this session while DELETE is still running on the server.
            val tombstonedIds = buildSet {
                add(sessionId)
                if (storedSid != null) add(storedSid)
                if (lineageRootId != null) add(lineageRootId)
            }
            tombstonedIds.forEach { pendingDeletedSessions[it] = Long.MAX_VALUE }
            sessionsRefreshJob?.cancel()

            perSessionDrafts.remove(sessionId)
            perSessionAttachments.remove(sessionId)?.forEach { deleteSharedTempFile(it.localPath) }
            if (wasActive) {
                state.attachments.forEach { deleteSharedTempFile(it.localPath) }
                _uiState.update { it.copy(attachments = emptyList()) }
            }
            perSessionUsage.remove(sessionId)
            subscribedServerSessions[profileName]?.remove(sessionId)
            store.overlay.clearSession(SessionKey(serverId, profileName, sessionId))
            timelineDao.deleteSessionItems(serverId, profileName, sessionId)
            sessionDao.deleteSession(serverId, profileName, sessionId)
            if (lineageRootId != null) {
                sessionDao.deleteSessionsByLineageRoot(serverId, profileName, lineageRootId)
            }

            if (wasActive && openNewChatIfActive) {
                createNewChat(carryDraft = "")
            }

            var serverDeleted = true
            var busyRefusal = false
            val serverDeletedIds = mutableListOf<String>()
            if (!LocalSessionIds.isOfflinePlaceholder(sessionId)) {
                val ctx = activeEndpointContext()
                if (ctx != null) {
                    suspend fun attemptFencedDelete(): Result<List<String>> = runCatching {
                        val snapResult = runCatching {
                            restClient.getSessionMutationSnapshot(
                                serverId = ctx.serverId,
                                endpoint = ctx.endpoint,
                                sessionId = sessionId,
                                profile = profileName,
                                allowInsecureLan = ctx.allowInsecureLan,
                            )
                        }
                        val snap = snapResult.getOrElse { err ->
                            if (isMissingMutationSnapshotRoute(err)) null else throw err
                        }
                        if (snap != null && !snap.exists) {
                            return@runCatching listOf(sessionId)
                        }
                        val deleteResp = try {
                            restClient.deleteSession(
                                serverId = ctx.serverId,
                                endpoint = ctx.endpoint,
                                sessionId = sessionId,
                                profile = profileName,
                                requestId = snap?.let { UUID.randomUUID().toString().replace("-", "") },
                                expectedRevision = snap?.runtimeRevision,
                                expectedGeneration = snap?.runtimeGeneration,
                                allowInsecureLan = ctx.allowInsecureLan,
                            )
                        } catch (err: RestApiException) {
                            // 404 means the session is already absent on the server (idempotent success).
                            if (err.statusCode == 404) {
                                return@runCatching listOf(sessionId)
                            }
                            throw err
                        }
                        deleteResp.deletedIds.ifEmpty { listOf(sessionId) }
                    }

                    var result = attemptFencedDelete()
                    var retryAttempt = 0
                    while (result.isFailure && retryAttempt < 2) {
                        val err = result.exceptionOrNull()
                        if (err !is RestApiException || err.statusCode != 409) break
                        retryAttempt++
                        val body = err.message.orEmpty()
                        val isBusy = body.contains("busy", ignoreCase = true) ||
                            body.contains("active_turn", ignoreCase = true)
                        if (isBusy) {
                            runCatching {
                                gatewayClient.interruptSession(
                                    sessionId = resolveRuntimeSessionId(sessionId),
                                    profile = profileName,
                                )
                            }
                            delay(400L * retryAttempt)
                        } else {
                            // revision_conflict / stale_generation — re-fetch snapshot and retry.
                            delay(150L * retryAttempt)
                        }
                        result = attemptFencedDelete()
                    }
                    result.onSuccess { ids ->
                        serverDeletedIds.addAll(ids)
                    }.onFailure { err ->
                        serverDeleted = false
                        busyRefusal = err is RestApiException &&
                            err.statusCode == 409 &&
                            (err.message.orEmpty().contains("busy", ignoreCase = true) ||
                                err.message.orEmpty().contains("active_turn", ignoreCase = true))
                        android.util.Log.w("DiaktorSessions", "deleteSession($sessionId) failed: ${err.message}")
                    }
                }
            }

            if (serverDeleted) {
                val graceUntil = System.currentTimeMillis() + 6_000L
                val allRemoved = (tombstonedIds + serverDeletedIds).filter { it.isNotBlank() }
                for (removedId in allRemoved) {
                    pendingDeletedSessions[removedId] = graceUntil
                    subscribedServerSessions[profileName]?.remove(removedId)
                    timelineDao.deleteSessionItems(serverId, profileName, removedId)
                    sessionDao.deleteSession(serverId, profileName, removedId)
                }
            } else {
                // Server refused or failed — lift tombstones immediately and restore real server list.
                tombstonedIds.forEach { pendingDeletedSessions.remove(it) }
                refreshRecentSessionsForActiveProfile()
            }

            showTransientChatBanner(
                when {
                    serverDeleted -> "Chat deleted"
                    busyRefusal -> "Chat is busy right now — try again in a moment"
                    else -> "Could not delete chat on server"
                }
            )
        }
    }

    fun compressActiveSession(focusTopic: String? = null) {
        val state = _uiState.value
        val sid = state.activeSessionId ?: return
        if (state.isCompressing) return
        if (LocalSessionIds.isOfflinePlaceholder(sid) || state.connectionState !is ConnectionState.Connected) {
            showTransientChatBanner("Send a message first to compress context")
            return
        }
        viewModelScope.launch {
            val serverId = state.activeServer?.serverId ?: return@launch
            val profileName = state.activeProfileName
            _uiState.update { it.copy(isCompressing = true, chatActionBanner = "Compressing context…") }
            try {
                val snapshot = gatewayClient.resumeSession(
                    sessionId = sid,
                    profile = profileName,
                    omitMessages = true,
                )
                recordSessionIdAlias(sid, snapshot.sessionId)
                val payload = buildJsonObject {
                    if (!focusTopic.isNullOrBlank()) put("focus", focusTopic.trim())
                }
                val result = runCatching {
                    gatewayClient.mutateSession(
                        SessionMutateParams(
                            sessionId = snapshot.sessionId,
                            requestId = UUID.randomUUID().toString().replace("-", ""),
                            operation = "compress",
                            expectedRevision = snapshot.revision,
                            expectedGeneration = snapshot.executionGeneration,
                            payload = payload,
                            profile = profileName,
                        )
                    )
                }
                result.onSuccess { res ->
                    val status = (res["status"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                    if (status.equals("noop", ignoreCase = true)) {
                        showTransientChatBanner("Context is already compact")
                    } else {
                        hydrateServerSessionHistoryIfConnected(serverId, profileName, sid)
                        refreshSessionUsage()
                        showTransientChatBanner("Context compressed")
                    }
                }.onFailure { err ->
                    // Fallback for older servers that don't expose session.mutate: send /compress via prompt.submit.
                    val msg = err.message.orEmpty()
                    if (msg.contains("-32601") || msg.contains("unknown method", ignoreCase = true)) {
                        val cmd = if (focusTopic.isNullOrBlank()) "/compress" else "/compress ${focusTopic.trim()}"
                        runCatching {
                            gatewayClient.submitPrompt(
                                PromptSubmitParams(
                                    sessionId = snapshot.sessionId,
                                    profile = profileName,
                                    text = cmd,
                                    submissionId = "compress-${UUID.randomUUID()}",
                                )
                            )
                        }.onSuccess {
                            showTransientChatBanner("Compression requested")
                        }.onFailure {
                            showTransientChatBanner("Compression failed")
                        }
                    } else {
                        showTransientChatBanner("Compression failed: ${msg.take(64)}")
                    }
                }
            } catch (e: Exception) {
                showTransientChatBanner("Compression failed: ${e.message.orEmpty().take(64)}")
            } finally {
                _uiState.update { it.copy(isCompressing = false) }
            }
        }
    }

    fun openUsageModal() {
        _uiState.update { st ->
            st.copy(
                usageModalOpen = true,
                sessionUsage = st.sessionUsage.copy(
                    sessionId = st.activeSessionId,
                    model = st.sessionUsage.model.ifBlank { st.activeModelLabel },
                    provider = st.sessionUsage.provider ?: st.activeProviderName,
                    contextUsedTokens = st.contextUsedTokens,
                    contextMaxTokens = st.contextMaxTokens,
                    errorMessage = null,
                ),
            )
        }
        refreshSessionUsage()
    }

    fun dismissUsageModal() {
        _uiState.update { it.copy(usageModalOpen = false) }
    }

    fun refreshSessionUsage() {
        val state = _uiState.value
        val sid = state.activeSessionId
        val profileName = state.activeProfileName
        viewModelScope.launch {
            _uiState.update { st ->
                st.copy(sessionUsage = st.sessionUsage.copy(isLoading = true, errorMessage = null))
            }
            val ctx = activeEndpointContext()
            var detailRecord: com.hermes.android.protocol.model.SessionDetailRecord? = null
            if (ctx != null && !sid.isNullOrBlank() && !LocalSessionIds.isOfflinePlaceholder(sid)) {
                detailRecord = runCatching {
                    restClient.getSessionDetail(
                        serverId = ctx.serverId,
                        endpoint = ctx.endpoint,
                        sessionId = sid,
                        profile = profileName,
                        allowInsecureLan = ctx.allowInsecureLan,
                    ).session
                }.getOrNull()
            }
            if (ctx != null && _uiState.value.contextMaxTokens <= 0L) {
                runCatching {
                    restClient.getModelInfo(ctx.serverId, ctx.endpoint, profileName, ctx.allowInsecureLan)
                }.onSuccess { info ->
                    val maxCtx = info.effectiveContextLength.takeIf { it > 0L }
                        ?: info.autoContextLength.takeIf { it > 0L }
                        ?: info.configContextLength
                    if (maxCtx > 0L) {
                        _uiState.update { cur ->
                            cur.copy(
                                contextMaxTokens = maxCtx,
                                activeProviderName = info.provider.takeIf { it.isNotBlank() } ?: cur.activeProviderName,
                            )
                        }
                    }
                }
            }
            if (!sid.isNullOrBlank() && !LocalSessionIds.isOfflinePlaceholder(sid) && _uiState.value.connectionState is ConnectionState.Connected) {
                fetchServerSessionContextUsage(sessionId = sid, profileName = profileName)
            }
            _uiState.update { cur ->
                val isForActive = sid == null || cur.activeSessionId == sid
                val base = if (isForActive) {
                    cur.sessionUsage
                } else {
                    perSessionUsage[sid] ?: SessionUsageSnapshot(sessionId = sid)
                }
                val activeCtxUsed = if (isForActive) maxOf(cur.contextUsedTokens, base.contextUsedTokens) else base.contextUsedTokens
                val activeCtxMax = if (isForActive) {
                    cur.contextMaxTokens.takeIf { it > 0L } ?: base.contextMaxTokens
                } else {
                    base.contextMaxTokens.takeIf { it > 0L } ?: cur.contextMaxTokens
                }
                val merged = if (detailRecord != null) {
                    val inTok = maxOf(base.inputTokens, detailRecord.inputTokens)
                    val outTok = maxOf(base.outputTokens, detailRecord.outputTokens)
                    val cacheRead = maxOf(base.cacheReadTokens, detailRecord.cacheReadTokens)
                    val cacheWrite = maxOf(base.cacheWriteTokens, detailRecord.cacheWriteTokens)
                    val reasoning = maxOf(base.reasoningTokens, detailRecord.reasoningTokens)
                    val promptTotal = inTok + cacheRead + cacheWrite
                    val hitPct = base.cacheHitPercent ?: if (promptTotal > 0L && cacheRead > 0L) {
                        ((cacheRead * 100L) / promptTotal).toInt().coerceIn(0, 100)
                    } else null
                    base.copy(
                        sessionId = sid,
                        model = detailRecord.model?.takeIf { it.isNotBlank() } ?: base.model.ifBlank { cur.activeModelLabel },
                        provider = base.provider ?: cur.activeProviderName,
                        inputTokens = inTok,
                        outputTokens = outTok,
                        cacheReadTokens = cacheRead,
                        cacheWriteTokens = cacheWrite,
                        reasoningTokens = reasoning,
                        totalTokens = maxOf(base.totalTokens, inTok + outTok),
                        contextUsedTokens = activeCtxUsed,
                        contextMaxTokens = activeCtxMax,
                        apiCallCount = maxOf(base.apiCallCount, detailRecord.apiCallCount),
                        toolCallCount = maxOf(base.toolCallCount, detailRecord.toolCallCount),
                        messageCount = maxOf(base.messageCount, detailRecord.messageCount),
                        estimatedCostUsd = if (detailRecord.estimatedCostUsd > 0.0) detailRecord.estimatedCostUsd else base.estimatedCostUsd,
                        actualCostUsd = if (detailRecord.actualCostUsd > 0.0) detailRecord.actualCostUsd else base.actualCostUsd,
                        cacheHitPercent = hitPct,
                        isLoading = false,
                    )
                } else {
                    base.copy(
                        sessionId = sid,
                        model = base.model.ifBlank { cur.activeModelLabel },
                        provider = base.provider ?: cur.activeProviderName,
                        contextUsedTokens = activeCtxUsed,
                        contextMaxTokens = activeCtxMax,
                        messageCount = maxOf(base.messageCount, if (isForActive) cur.timeline.size else base.messageCount),
                        isLoading = false,
                    )
                }
                if (!sid.isNullOrBlank()) {
                    perSessionUsage[sid] = merged
                }
                if (isForActive) {
                    cur.copy(
                        contextUsedTokens = activeCtxUsed,
                        contextMaxTokens = activeCtxMax,
                        sessionUsage = merged,
                    )
                } else {
                    cur
                }
            }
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
        val current = _uiState.value
        val serverId = current.activeServer?.serverId ?: return
        val profileName = current.activeProfileName
        val sameSession = current.activeSessionId == sessionId
        val targetWasUnread = !sameSession && current.sessions.firstOrNull { it.sessionId == sessionId }?.unread == true
        if (!sameSession) {
            current.activeSessionId?.let { prevSid ->
                current.timeline.lastOrNull()?.itemId?.let { lastId ->
                    lastReadItemIdBySession[prevSid] = lastId
                }
            }
            if (targetWasUnread) {
                pendingUnreadWatermarkForSession[sessionId] = true
                viewModelScope.launch {
                    runCatching {
                        store.database.sessionDao().setUnread(serverId, profileName, sessionId, false)
                    }
                }
            } else {
                pendingUnreadWatermarkForSession.remove(sessionId)
            }
        }
        inEphemeralNewChat = false
        saveSessionUsageSnapshot(current)
        savePersistedDraft(serverId, profileName, current.activeSessionId, current.composerDraft)
        if (!sameSession) {
            saveSessionAttachments(current.activeSessionId, current.attachments)
        }
        val restoredDraft = loadPersistedDraft(serverId, profileName, sessionId)
        val restoredAttachments = if (sameSession) current.attachments else restoreSessionAttachments(sessionId)
        val shouldShowSkeleton = !sameSession && !LocalSessionIds.isOfflinePlaceholder(sessionId)
        _uiState.update { cur ->
            val restoredUsage = restoredUsageFor(sessionId, cur)
            cur.copy(
                activeSessionId = sessionId,
                activeSessionCwd = if (sameSession) cur.activeSessionCwd else null,
                activeWorkspaceDestination = null,
                goneSessionRescue = null,
                isHistoryLoading = shouldShowSkeleton,
                unreadDividerItemId = null,
                modelOverrideActive = if (sameSession) cur.modelOverrideActive else false,
                composerDraft = restoredDraft,
                attachments = restoredAttachments,
                artifacts = if (sameSession) cur.artifacts else emptyList(),
                terminalStreams = if (sameSession) cur.terminalStreams else emptyList(),
                tier2 = if (sameSession) cur.tier2 else cur.tier2.copy(
                    sessionControl = null,
                    backgroundTasks = emptyList(),
                    rollback = RollbackUiState(),
                ),
                outboundStatusBySubmissionId = emptyMap(),
                contextUsedTokens = restoredUsage.contextUsedTokens,
                contextMaxTokens = restoredUsage.contextMaxTokens.takeIf { it > 0L } ?: cur.contextMaxTokens,
                sessionUsage = restoredUsage,
            )
        }
        observeTimelineFor(SessionKey(serverId, profileName, sessionId))
        hydrateServerSessionHistoryIfConnected(serverId, profileName, sessionId)
        scheduleSmartReplyPoll(sessionId, afterTurnEnded = false)
    }

    /**
     * Switches active profile and navigates directly to its dynamically resolved canonical `"Bot Chat"`
     * (`docs/DESIGN.md` §5.3). Never pins stale IDs across compression/rotation boundaries.
     */
    /**
     * Selects the preferred voice-call profile on the Home screen WITHOUT switching the active
     * text-chat profile. Persists the choice so it stays selected across app restarts.
     */
    fun selectProfileOnHome(profile: ProfileEntity) {
        _uiState.update { cur ->
            cur.copy(
                preferredVoiceProfile = profile.name,
                voiceSetup = cur.voiceSetup.copy(selectedVoiceProfile = profile.name),
            )
        }
        viewModelScope.launch {
            settingsRepository.setPreferredVoiceProfile(profile.name)
        }
    }

    fun setLockedProfile(profileName: String?) {
        val clean = profileName?.trim()?.takeIf { it.isNotBlank() }
        profileLockStore?.setLockedProfile(clean)
        val cur = _uiState.value
        _uiState.update { it.copy(lockedProfileName = clean) }
        if (clean != null && clean != cur.activeProfileName) {
            val target = cur.profiles.firstOrNull { it.name == clean }
            if (target != null) {
                openCanonicalBotChatInternal(target)
            } else {
                _uiState.update { it.copy(activeProfileName = clean) }
            }
        }
    }

    fun openCanonicalBotChat(profile: ProfileEntity) {
        val locked = _uiState.value.lockedProfileName
        if (!locked.isNullOrBlank() && !locked.equals(profile.name, ignoreCase = true)) {
            _uiState.update {
                it.copy(chatActionBanner = "Profile locked to $locked. Unlock in Settings → Security & Lock.")
            }
            return
        }
        openCanonicalBotChatInternal(profile)
    }

    private fun openCanonicalBotChatInternal(profile: ProfileEntity) {
        profileSwitchJob?.cancel()
        profileSwitchJob = viewModelScope.launch {
            val prevState = _uiState.value
            inEphemeralNewChat = false
            pendingHydratingSessionId = null
            saveSessionUsageSnapshot(prevState)
            val prevServerId = prevState.activeServer?.serverId ?: profile.serverId
            savePersistedDraft(prevServerId, prevState.activeProfileName, prevState.activeSessionId, prevState.composerDraft)
            saveSessionAttachments(prevState.activeSessionId, prevState.attachments)
            val serverId = profile.serverId
            val allProfileSessions = store.database.sessionDao().listSessions(serverId, profile.name)
            val resolvedBotId = CanonicalBotRosterResolver.resolveFromEntities(
                profileName = profile.name,
                canonicalHint = profile.canonicalBotSessionId,
                sessions = allProfileSessions,
            )
            val restoredDraft = loadPersistedDraft(serverId, profile.name, resolvedBotId)
            val restoredAttachments = restoreSessionAttachments(resolvedBotId)
            if (resolvedBotId == null) {
                inEphemeralNewChat = true
                timelineJob?.cancel()
                timelineJob = null
                outboundObserverJob?.cancel()
                outboundObserverJob = null
            }

            _uiState.update { cur ->
                val restoredUsage = restoredUsageFor(resolvedBotId, cur)
                cur.copy(
                    activeProfileName = profile.name,
                    activeSessionId = resolvedBotId,
                    activeSessionCwd = null,
                    timeline = if (resolvedBotId == null) emptyList() else cur.timeline,
                    outboundStatusBySubmissionId = emptyMap(),
                    pendingSessionMessages = emptyList(),
                    activeModelLabel = profile.model?.takeIf { m -> m.isNotBlank() } ?: cur.activeModelLabel,
                    activeProviderName = profile.provider?.takeIf { p -> p.isNotBlank() } ?: cur.activeProviderName,
                    modelOverrideActive = false,
                    reasoningEffort = null,
                    reasoningEffortWire = null,
                    defaultReasoningEffort = null,
                    activeWorkspaceDestination = null,
                    goneSessionRescue = null,
                    composerDraft = restoredDraft,
                    attachments = restoredAttachments,
                    artifacts = emptyList(),
                    terminalStreams = emptyList(),
                    filesGit = FilesGitUiState(),
                    controlPlane = ControlPlaneUiState(),
                    tier2 = cur.tier2.copy(
                        sessionControl = null,
                        backgroundTasks = emptyList(),
                        rollback = RollbackUiState(),
                    ),
                    parity = cur.parity.copy(
                        projects = ProjectsUiState(),
                        hostConfig = HostConfigUiState(),
                        gitBranches = emptyList(),
                        activeGitBranch = "",
                        gitActionMessage = null,
                        accountUsage = null,
                    ),
                    contextUsedTokens = restoredUsage.contextUsedTokens,
                    contextMaxTokens = restoredUsage.contextMaxTokens.takeIf { it > 0L } ?: cur.contextMaxTokens,
                    sessionUsage = restoredUsage,
                )
            }
            attachSessionObservers(serverId, profile.name)
            if (resolvedBotId != null) {
                observeTimelineFor(SessionKey(serverId, profile.name, resolvedBotId))
                hydrateServerSessionHistoryIfConnected(serverId, profile.name, resolvedBotId)
                scheduleSmartReplyPoll(resolvedBotId, afterTurnEnded = false)
            } else {
                clearSmartReplySuggestion()
            }
            refreshRecentSessionsForActiveProfile()
            refreshActiveModelInfo()
        }
    }

    private suspend fun fetchServerSessionContextUsage(
        sessionId: String,
        profileName: String,
    ) {
        if (LocalSessionIds.isOfflinePlaceholder(sessionId)) return
        if (_uiState.value.connectionState !is ConnectionState.Connected) return
        val wireSessionId = resolveRuntimeSessionId(sessionId)
        runCatching {
            gatewayClient.sessionUsage(sessionId = wireSessionId, profile = profileName)
        }.onSuccess { usageObj ->
            applyUsageObject(usageObj, targetSessionId = sessionId)
        }
        val afterUsage = perSessionUsage[sessionId]?.contextUsedTokens ?: 0L
        if (afterUsage <= 0L) {
            runCatching {
                gatewayClient.sessionContextBreakdown(sessionId = wireSessionId, profile = profileName)
            }.onSuccess { breakdownObj ->
                applyUsageObject(breakdownObj, targetSessionId = sessionId)
            }
        }
        val afterBreakdown = perSessionUsage[sessionId]?.contextUsedTokens ?: 0L
        if (afterBreakdown <= 0L) {
            runCatching {
                gatewayClient.sessionStats(sessionId = wireSessionId, profile = profileName)
            }.onSuccess { statsObj ->
                applyUsageObject(statsObj, targetSessionId = sessionId)
            }
        }
    }

    private fun hydrateServerSessionHistoryIfConnected(
        serverId: String,
        profileName: String,
        sessionId: String,
    ) {
        if (LocalSessionIds.isOfflinePlaceholder(sessionId)) {
            if (_uiState.value.activeSessionId == sessionId) {
                _uiState.update { it.copy(isHistoryLoading = false) }
            }
            return
        }
        viewModelScope.launch {
            try {
            // 1. Read-only bounded REST transcript (`GET /api/sessions/{id}/messages`) loads older,
            //    compressed, archived, and large chats immediately without minting a runtime session.
            var restIngestedCount = 0
            val ctx = activeEndpointContext()
            if (ctx != null && ctx.serverId == serverId) {
                val restResp = runCatching {
                    restClient.getSessionMessages(
                        serverId = ctx.serverId,
                        endpoint = ctx.endpoint,
                        sessionId = sessionId,
                        limit = 200,
                        profile = profileName,
                        order = "latest",
                        includeCompacted = true,
                        inlineImages = true,
                        allowInsecureLan = ctx.allowInsecureLan,
                    )
                }.getOrNull()
                if (restResp != null && restResp.messages.isNotEmpty()) {
                    restIngestedCount = coordinator.ingestRestSessionMessages(
                        serverId = serverId,
                        profileName = profileName,
                        sessionId = sessionId,
                        rawRows = restResp.messages,
                    )
                }
            }

            // 2. When the WS gateway is connected, attach via `session.resume` to capture the
            //    runtime<->stored session ID mapping, live `running` state, model/usage metadata,
            //    and (only if REST returned nothing) fallback transcript rows.
            val connectGenAtStart = (gatewayClient.state.value as? ConnectionState.Connected)?.connectionGeneration
                ?: return@launch
            val snapshot = runCatching {
                gatewayClient.resumeSession(
                    sessionId = sessionId,
                    profile = profileName,
                    omitMessages = restIngestedCount > 0,
                )
            }.getOrNull() ?: return@launch

            val currentGen = (gatewayClient.state.value as? ConnectionState.Connected)?.connectionGeneration
            if (currentGen == connectGenAtStart) {
                recordSessionIdAlias(sessionId, snapshot.sessionId)
                if (snapshot.canonicalStoredSessionId != sessionId) {
                    recordSessionIdAlias(snapshot.canonicalStoredSessionId, snapshot.sessionId)
                }
                subscribedServerSessions
                    .computeIfAbsent(profileName) { java.util.Collections.newSetFromMap(ConcurrentHashMap()) }
                    .add(sessionId)
            }
            sessionProfileIndex[sessionId] = profileName
            if (snapshot.lastSequence > 0L) {
                gatewayClient.seedReplayCursor(
                    sessionId = snapshot.sessionId,
                    replayEpoch = snapshot.replayEpoch,
                    lastSeq = snapshot.lastSequence,
                    profile = profileName,
                )
            }

            snapshot.info?.let { info ->
                val model = (info["model"] as? JsonPrimitive)?.contentOrNull
                val cwd = (info["cwd"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                if (_uiState.value.activeSessionId == sessionId && (!model.isNullOrBlank() || cwd != null)) {
                    _uiState.update { cur ->
                        cur.copy(
                            activeModelLabel = model?.takeIf { it.isNotBlank() } ?: cur.activeModelLabel,
                            activeSessionCwd = cwd ?: cur.activeSessionCwd,
                        )
                    }
                }
                applyUsageObject(info, targetSessionId = sessionId)
            }

            if (_uiState.value.parity.fastModeEnabled && _uiState.value.activeSessionId == sessionId) {
                runCatching {
                    gatewayClient.setSessionConfig(
                        sessionId = snapshot.sessionId,
                        key = "service_tier",
                        value = JsonPrimitive("fast"),
                        profile = profileName,
                    )
                }
            }

            if (restIngestedCount == 0) {
                coordinator.ingestSessionSnapshot(
                    serverId = serverId,
                    profileName = profileName,
                    snapshot = snapshot,
                    targetSessionId = sessionId,
                )
            } else {
                store.setSessionRunning(
                    SessionKey(serverId, profileName, sessionId),
                    isRunning = snapshot.running,
                )
                coordinator.reconcileSnapshotPrompts(
                    serverId = serverId,
                    profileName = profileName,
                    sessionId = sessionId,
                    prompts = snapshot.prompts,
                    openRequests = snapshot.openRequests,
                )
            }

            fetchServerSessionContextUsage(
                sessionId = sessionId,
                profileName = profileName,
            )
            refreshSessionControl(sessionId, profileName)
            } finally {
                if (_uiState.value.activeSessionId == sessionId) {
                    _uiState.update { it.copy(isHistoryLoading = false) }
                }
            }
        }
    }

    fun stopCurrentGeneration() {
        val state = _uiState.value
        val sid = state.activeSessionId ?: return
        if (LocalSessionIds.isOfflinePlaceholder(sid) || state.connectionState !is ConnectionState.Connected) return
        viewModelScope.launch {
            runCatching {
                gatewayClient.interruptSession(
                    sessionId = resolveRuntimeSessionId(sid),
                    profile = state.activeProfileName,
                )
            }
        }
    }

    fun branchFromMessage(item: com.hermes.android.database.entity.TimelineItemEntity) {
        val excerpt = item.content.trim().take(280).replace("\n", "\n> ")
        createNewChat(carryDraft = "Continuing from previous answer:\n> $excerpt\n\n")
    }

    fun openModelPicker() {
        _uiState.update { it.copy(modelPickerOpen = true) }
        refreshModelOptionsCatalog()
        refreshAccountUsage()
    }

    fun dismissModelPicker() {
        _uiState.update { it.copy(modelPickerOpen = false) }
    }

    fun openVoiceProfileWizard() {
        _uiState.update { cur ->
            val targetProfile = cur.voiceSetup.selectedVoiceProfile
                ?.takeIf { cand -> cur.profiles.any { it.name == cand } }
                ?: cur.activeProfileName
            cur.copy(
                voiceSetup = cur.voiceSetup.copy(
                    sheetOpen = true,
                    inspectedProfileName = targetProfile,
                    errorMessage = null,
                    createErrorMessage = null,
                    createSuccessMessage = null,
                    createdProfileName = null,
                    suggestedProfileName = suggestVoiceProfileName(cur.profiles),
                )
            )
        }
        refreshVoiceSetupDiagnostics()
    }

    fun dismissVoiceProfileWizard() {
        _uiState.update { cur ->
            cur.copy(voiceSetup = cur.voiceSetup.copy(sheetOpen = false))
        }
    }

    fun selectVoiceEngine(engineId: String) {
        _uiState.update { cur ->
            cur.copy(voiceSetup = cur.voiceSetup.copy(selectedEngine = engineId))
        }
        viewModelScope.launch {
            runCatching { settingsRepository.setVoiceEnginePreference(engineId) }
        }
        if (engineId == VoiceEngineOption.GEMINI_LIVE.id) {
            validateGeminiLiveSetup()
        }
    }

    fun selectExistingVoiceProfile(profile: ProfileEntity) {
        selectProfileOnHome(profile)
        _uiState.update { cur ->
            cur.copy(
                voiceSetup = cur.voiceSetup.copy(
                    selectedVoiceProfile = profile.name,
                    inspectedProfileName = profile.name,
                )
            )
        }
        viewModelScope.launch {
            runCatching { settingsRepository.setPreferredVoiceProfile(profile.name) }
        }
        refreshVoiceSetupDiagnostics(targetProfileOverride = profile.name)
    }

    fun validateGeminiLiveSetup(targetProfileOverride: String? = null) {
        viewModelScope.launch {
            val ctx = activeEndpointContext()
            if (ctx == null) {
                _uiState.update { cur ->
                    cur.copy(
                        voiceSetup = cur.voiceSetup.copy(
                            geminiValidation = GeminiLiveValidationState(
                                status = GeminiLiveValidationStatus.ERROR,
                                detail = "Connect to a Hermes host first to validate Gemini Live.",
                            )
                        )
                    )
                }
                return@launch
            }
            val targetProfile = targetProfileOverride
                ?: _uiState.value.voiceSetup.selectedVoiceProfile
                    ?.takeIf { cand -> _uiState.value.profiles.any { it.name == cand } }
                ?: ctx.profile

            _uiState.update { cur ->
                cur.copy(
                    voiceSetup = cur.voiceSetup.copy(
                        inspectedProfileName = targetProfile,
                        geminiValidation = GeminiLiveValidationState(
                            status = GeminiLiveValidationStatus.CHECKING,
                            detail = "Checking GEMINI_API_KEY and testing Gemini Live on profile '$targetProfile'…",
                        ),
                    )
                )
            }

            val envVars = runCatching {
                restClient.getEnvVars(ctx.serverId, ctx.endpoint, targetProfile, ctx.allowInsecureLan)
            }.getOrNull()
            val geminiRow = (envVars?.get("GEMINI_API_KEY") as? JsonObject)
                ?: (envVars?.get("GOOGLE_API_KEY") as? JsonObject)
            val keyPresent = (geminiRow?.get("is_set") as? JsonPrimitive)?.booleanOrNull == true
            val keyPreview = (geminiRow?.get("redacted_value") as? JsonPrimitive)?.contentOrNull
                ?.takeIf { it.isNotBlank() }

            val result = try {
                restClient.mintGeminiLiveToken(
                    serverId = ctx.serverId,
                    endpoint = ctx.endpoint,
                    request = GeminiLiveTokenRequest(),
                    profile = targetProfile,
                    allowInsecureLan = ctx.allowInsecureLan,
                )
                GeminiLiveValidationState(
                    status = GeminiLiveValidationStatus.READY,
                    keyPresent = true,
                    keyPreview = keyPreview,
                    detail = buildString {
                        append("GEMINI_API_KEY is present")
                        if (keyPreview != null) append(" ($keyPreview)")
                        append(" and Gemini Live token minting succeeded! Full-duplex calls are ready.")
                    },
                )
            } catch (e: RestApiException) {
                when (e.statusCode) {
                    404, 405 -> {
                        if (keyPresent) {
                            GeminiLiveValidationState(
                                status = GeminiLiveValidationStatus.KEY_OK_NO_ENDPOINT,
                                keyPresent = true,
                                keyPreview = keyPreview,
                                detail = buildString {
                                    append("GEMINI_API_KEY is present on Hermes")
                                    if (keyPreview != null) append(" ($keyPreview)")
                                    append(", so Gemini models and Gemini TTS work — but this Hermes server does not expose /api/audio/gemini-live/token yet. Calls will automatically use Hermes Streaming Voice instead.")
                                },
                            )
                        } else {
                            GeminiLiveValidationState(
                                status = GeminiLiveValidationStatus.KEY_MISSING,
                                keyPresent = false,
                                detail = "GEMINI_API_KEY is not set on profile '$targetProfile', and /api/audio/gemini-live/token is not enabled on this server. Use Auto or Hermes Streaming Voice.",
                            )
                        }
                    }
                    503 -> GeminiLiveValidationState(
                        status = GeminiLiveValidationStatus.KEY_MISSING,
                        keyPresent = keyPresent,
                        keyPreview = keyPreview,
                        detail = "GEMINI_API_KEY is not configured for Gemini Live on profile '$targetProfile'.",
                    )
                    400, 401, 403, 500, 502 -> GeminiLiveValidationState(
                        status = GeminiLiveValidationStatus.KEY_INVALID,
                        keyPresent = keyPresent,
                        keyPreview = keyPreview,
                        detail = buildString {
                            if (keyPresent) {
                                append("GEMINI_API_KEY is set")
                                if (keyPreview != null) append(" ($keyPreview)")
                                append(", but the live Gemini test failed (HTTP ${e.statusCode}).")
                            } else {
                                append("Gemini Live test failed (HTTP ${e.statusCode}).")
                            }
                            val detailText = e.message.orEmpty().take(120).trim()
                            if (detailText.isNotBlank()) append(" $detailText")
                        },
                    )
                    else -> GeminiLiveValidationState(
                        status = GeminiLiveValidationStatus.ERROR,
                        keyPresent = keyPresent,
                        keyPreview = keyPreview,
                        detail = "Gemini Live check returned HTTP ${e.statusCode}.",
                    )
                }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (t: Throwable) {
                GeminiLiveValidationState(
                    status = GeminiLiveValidationStatus.ERROR,
                    keyPresent = keyPresent,
                    keyPreview = keyPreview,
                    detail = t.message?.take(160) ?: "Unable to test Gemini Live on host.",
                )
            }

            _uiState.update { cur ->
                cur.copy(voiceSetup = cur.voiceSetup.copy(geminiValidation = result))
            }
        }
    }

    fun refreshVoiceSetupDiagnostics(targetProfileOverride: String? = null) {
        viewModelScope.launch {
            val ctx = activeEndpointContext()
            if (ctx == null) {
                _uiState.update { cur ->
                    cur.copy(
                        voiceSetup = cur.voiceSetup.copy(
                            isLoading = false,
                            errorMessage = "Pair or connect to a Hermes host to inspect voice configuration.",
                        )
                    )
                }
                return@launch
            }
            val targetProfile = targetProfileOverride
                ?: _uiState.value.voiceSetup.selectedVoiceProfile
                    ?.takeIf { cand -> _uiState.value.profiles.any { it.name == cand } }
                ?: ctx.profile

            _uiState.update { cur ->
                cur.copy(
                    voiceSetup = cur.voiceSetup.copy(
                        isLoading = true,
                        inspectedProfileName = targetProfile,
                        errorMessage = null,
                    )
                )
            }

            if (_uiState.value.availableModelOptions.isEmpty()) {
                refreshModelOptionsCatalog()
            }

            val profileConfig = runCatching {
                restClient.getProfileConfig(
                    serverId = ctx.serverId,
                    endpoint = ctx.endpoint,
                    profile = targetProfile,
                    includeDefaults = true,
                    allowInsecureLan = ctx.allowInsecureLan,
                )
            }.getOrNull()
            val envVars = runCatching {
                restClient.getEnvVars(ctx.serverId, ctx.endpoint, targetProfile, ctx.allowInsecureLan)
            }.getOrNull()
            val clientVoiceCfg = runCatching {
                restClient.getVoiceConfig(ctx.serverId, ctx.endpoint, targetProfile, ctx.allowInsecureLan)
            }.getOrNull()
            val liveStatus = runCatching {
                restClient.getVoiceLiveStatus(ctx.serverId, ctx.endpoint, targetProfile, ctx.allowInsecureLan)
            }.getOrNull()
            val toolsets = runCatching {
                restClient.getToolsets(ctx.serverId, ctx.endpoint, targetProfile, ctx.allowInsecureLan)
            }.getOrElse { emptyList() }

            val resolvedVoiceCfg = resolveAuthoritativeVoiceConfig(
                profileConfig = profileConfig,
                clientDirectConfig = clientVoiceCfg,
                envVars = envVars,
            )

            val models = _uiState.value.availableModelOptions
            val recommendedModel = pickRecommendedFastVoiceModel(models)
            val profiles = _uiState.value.profiles
            val recommendations = buildVoiceRecommendations(
                voiceConfig = resolvedVoiceCfg,
                liveStatus = liveStatus,
                envVars = envVars,
                profiles = profiles,
                recommendedModel = recommendedModel,
            )

            _uiState.update { cur ->
                cur.copy(
                    voiceSetup = cur.voiceSetup.copy(
                        isLoading = false,
                        inspectedProfileName = targetProfile,
                        voiceConfig = resolvedVoiceCfg,
                        voiceLiveStatus = liveStatus,
                        availableToolsets = toolsets,
                        recommendations = recommendations,
                        suggestedProfileName = suggestVoiceProfileName(cur.profiles),
                        recommendedModel = recommendedModel ?: pickRecommendedFastVoiceModel(cur.availableModelOptions),
                        errorMessage = if (profileConfig == null && clientVoiceCfg == null && liveStatus == null && toolsets.isEmpty()) {
                            "Could not read voice diagnostics from Hermes. Ensure your host is online."
                        } else {
                            null
                        },
                    )
                )
            }

            if (_uiState.value.voiceSetup.selectedEngine == VoiceEngineOption.GEMINI_LIVE.id) {
                validateGeminiLiveSetup(targetProfileOverride = targetProfile)
            }
        }
    }

    private fun resolveAuthoritativeVoiceConfig(
        profileConfig: JsonObject?,
        clientDirectConfig: VoiceConfigResponse?,
        envVars: JsonObject?,
    ): VoiceConfigResponse {
        fun JsonObject.str(key: String): String? =
            (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

        fun envIsSet(varName: String): Boolean =
            ((envVars?.get(varName) as? JsonObject)?.get("is_set") as? JsonPrimitive)?.booleanOrNull == true

        // ── TTS from /api/config (`tts.provider` + `tts.<provider>.model/voice`) ──
        val ttsObj = profileConfig?.get("tts") as? JsonObject
        val ttsProvider = ttsObj?.str("provider")
            ?: clientDirectConfig?.tts?.provider?.takeIf { it.isNotBlank() }
        val ttsSub = ttsProvider?.let { ttsObj?.get(it.lowercase()) as? JsonObject }
        val ttsModel = ttsSub?.str("model")
            ?: ttsSub?.str("model_id")
            ?: clientDirectConfig?.tts?.model
        val ttsVoice = ttsSub?.str("voice")
            ?: ttsSub?.str("voice_id")
            ?: ttsSub?.str("voice_name")
            ?: clientDirectConfig?.tts?.voice
        val resolvedTts = VoiceEndpointChannelConfig(
            mode = clientDirectConfig?.tts?.mode ?: "relay",
            provider = ttsProvider,
            model = ttsModel,
            voice = ttsVoice,
            reason = clientDirectConfig?.tts?.reason,
        )

        // ── STT from /api/config (`stt.enabled`, `stt.provider` or autodetected `local`) ──
        val sttObj = profileConfig?.get("stt") as? JsonObject
        val sttEnabled = (sttObj?.get("enabled") as? JsonPrimitive)?.booleanOrNull ?: true
        val explicitSttProvider = sttObj?.str("provider")
            ?: clientDirectConfig?.stt?.provider?.takeIf { it.isNotBlank() }
        val sttProvider = when {
            !sttEnabled -> null
            !explicitSttProvider.isNullOrBlank() -> explicitSttProvider
            sttObj != null -> {
                // Hermes autodetects STT when `stt.enabled: true` and `stt.provider` is unset.
                when {
                    (sttObj["local"] as? JsonObject)?.str("model") != null -> "local"
                    envIsSet("GROQ_API_KEY") -> "groq"
                    envIsSet("OPENAI_API_KEY") -> "openai"
                    envIsSet("ELEVENLABS_API_KEY") -> "elevenlabs"
                    envIsSet("MISTRAL_API_KEY") -> "mistral"
                    else -> "local"
                }
            }
            else -> null
        }
        val sttSub = sttProvider?.let { sttObj?.get(it.lowercase()) as? JsonObject }
        val sttModel = sttSub?.str("model")
            ?: sttSub?.str("model_id")
            ?: clientDirectConfig?.stt?.model
        val sttStreaming = (sttObj?.get("streaming") as? JsonPrimitive)?.booleanOrNull == true
        val resolvedStt = VoiceEndpointChannelConfig(
            mode = if (sttStreaming) "streaming" else (clientDirectConfig?.stt?.mode ?: "relay"),
            provider = sttProvider,
            model = sttModel,
            reason = if (!sttEnabled) "disabled in config.yaml" else clientDirectConfig?.stt?.reason,
        )

        return VoiceConfigResponse(
            ok = profileConfig != null || clientDirectConfig?.ok == true,
            stt = resolvedStt,
            tts = resolvedTts,
        )
    }

    fun createRecommendedVoiceProfile(config: VoiceProfileWizardConfig) {
        viewModelScope.launch {
            val ctx = activeEndpointContext()
            if (ctx == null) {
                _uiState.update { cur ->
                    cur.copy(
                        voiceSetup = cur.voiceSetup.copy(
                            createErrorMessage = "No active Hermes host connection.",
                        )
                    )
                }
                return@launch
            }
            val cleanName = config.name.trim().lowercase()
                .filter { it.isLetterOrDigit() || it == '-' || it == '_' }
                .ifBlank { "voice" }

            _uiState.update { cur ->
                cur.copy(
                    voiceSetup = cur.voiceSetup.copy(
                        isCreatingProfile = true,
                        createErrorMessage = null,
                        createSuccessMessage = null,
                        createdProfileName = null,
                    )
                )
            }

            try {
                val created = restClient.createProfile(
                    serverId = ctx.serverId,
                    endpoint = ctx.endpoint,
                    request = ProfileCreateRequest(
                        name = cleanName,
                        soul = config.soulText.ifBlank { null },
                        cloneFrom = "default",
                        cloneChannels = false,
                        noSkills = !config.copySkillsFromDefault,
                        description = "Fast voice-optimized Hermes profile (low thinking, lean tools)",
                        provider = config.providerId?.takeIf { it.isNotBlank() },
                        model = config.modelId?.takeIf { it.isNotBlank() },
                        mirrorCredentials = true,
                        shareAuth = true,
                    ),
                    allowInsecureLan = ctx.allowInsecureLan,
                )
                val finalName = created.name.ifBlank { cleanName }

                // Apply low-latency reasoning effort on both general turns and voice turns.
                val effortPatch = buildJsonObject {
                    put(
                        "agent",
                        buildJsonObject {
                            put("reasoning_effort", config.reasoningEffort)
                        },
                    )
                    put(
                        "auxiliary",
                        buildJsonObject {
                            put(
                                "voice_chat",
                                buildJsonObject {
                                    put("reasoning_effort", config.reasoningEffort)
                                },
                            )
                        },
                    )
                }
                runCatching {
                    restClient.updateProfileConfig(
                        serverId = ctx.serverId,
                        endpoint = ctx.endpoint,
                        configPatch = effortPatch,
                        profile = finalName,
                        allowInsecureLan = ctx.allowInsecureLan,
                    )
                }

                // Configure lean toolsets on the new voice profile.
                val hostToolsets = _uiState.value.voiceSetup.availableToolsets
                for (ts in hostToolsets) {
                    val shouldEnable = ts.name in config.enabledToolsets
                    runCatching {
                        restClient.toggleToolset(
                            serverId = ctx.serverId,
                            endpoint = ctx.endpoint,
                            toolsetName = ts.name,
                            enabled = shouldEnable,
                            profile = finalName,
                            allowInsecureLan = ctx.allowInsecureLan,
                        )
                    }
                }

                // Refresh profile list from host and pin only the dedicated voice profile (never switches text chat / Profile Lock).
                runCatching { refreshProfilesAndFlushOutbox(ctx.serverId) }
                runCatching { settingsRepository.setPreferredVoiceProfile(finalName) }
                _uiState.update { cur ->
                    val modelNote = config.modelId?.substringAfterLast('/')?.let { " · $it" }.orEmpty()
                    cur.copy(
                        preferredVoiceProfile = finalName,
                        voiceSetup = cur.voiceSetup.copy(
                            isCreatingProfile = false,
                            selectedVoiceProfile = finalName,
                            inspectedProfileName = finalName,
                            createdProfileName = finalName,
                            createSuccessMessage = "Created '$finalName'$modelNote (thinking: ${config.reasoningEffort}, ${config.enabledToolsets.size} tools). You can customize it anytime in Hermes.",
                        ),
                    )
                }
            } catch (t: Throwable) {
                _uiState.update { cur ->
                    cur.copy(
                        voiceSetup = cur.voiceSetup.copy(
                            isCreatingProfile = false,
                            createErrorMessage = t.message?.take(220) ?: "Failed to create voice profile",
                        )
                    )
                }
            }
        }
    }

    private fun suggestVoiceProfileName(profiles: List<ProfileEntity>): String {
        val existing = profiles.map { it.name.lowercase() }.toSet()
        if ("voice" !in existing) return "voice"
        if ("voice-fast" !in existing) return "voice-fast"
        var n = 2
        while ("voice-$n" in existing) n++
        return "voice-$n"
    }

    private fun pickRecommendedFastVoiceModel(models: List<ModelChoiceItem>): ModelChoiceItem? {
        if (models.isEmpty()) return null
        fun score(item: ModelChoiceItem): Int {
            val id = "${item.providerId}/${item.modelId}".lowercase()
            var s = 0
            if (id.contains("flash")) s += 45
            if (id.contains("mini")) s += 40
            if (id.contains("haiku")) s += 40
            if (id.contains("nano")) s += 35
            if (id.contains("fast") || id.contains("turbo") || id.contains("instant")) s += 25
            if (id.contains("sonnet")) s += 18
            if (id.contains("4o-mini") || id.contains("4.1-mini") || id.contains("2.5-flash") || id.contains("5-mini")) s += 20
            if (id.contains("opus") || id.contains("o1") || id.contains("o3") || id.contains("r1") || id.contains("reasoner")) s -= 40
            if (id.contains("pro") && !id.contains("flash")) s -= 12
            if (id.contains("thinking") || id.contains("deep")) s -= 25
            return s
        }
        return models.maxByOrNull { score(it) }
    }

    private fun buildVoiceRecommendations(
        voiceConfig: VoiceConfigResponse?,
        liveStatus: VoiceLiveStatusResponse?,
        envVars: JsonObject?,
        profiles: List<ProfileEntity>,
        recommendedModel: ModelChoiceItem?,
    ): List<VoiceRecommendationItem> = buildList {
        val geminiKeySet = ((envVars?.get("GEMINI_API_KEY") as? JsonObject)?.get("is_set") as? JsonPrimitive)?.booleanOrNull == true ||
            ((envVars?.get("GOOGLE_API_KEY") as? JsonObject)?.get("is_set") as? JsonPrimitive)?.booleanOrNull == true
        val sttProv = voiceConfig?.stt?.provider?.trim().orEmpty()
        val sttModel = voiceConfig?.stt?.model?.trim().orEmpty()
        if (sttProv.isBlank() || sttProv.equals("none", ignoreCase = true)) {
            add(
                VoiceRecommendationItem(
                    id = "stt_setup",
                    title = "Speech-to-Text (STT) not configured",
                    detail = "Configure fast local Whisper (faster-whisper / whisper.cpp) or Groq/OpenAI Whisper on your Hermes host for instant voice transcription.",
                    badge = "Recommended",
                    isConfigured = false,
                    commandOrTip = "hermes config set stt.provider local",
                )
            )
        } else {
            add(
                VoiceRecommendationItem(
                    id = "stt_ok",
                    title = "STT Ready: $sttProv",
                    detail = buildString {
                        append("Hermes is transcribing speech with $sttProv")
                        if (sttModel.isNotBlank()) append(" ($sttModel)")
                        if (voiceConfig?.stt?.mode == "streaming") {
                            append(" with live partial streaming enabled.")
                        } else {
                            append(". Streaming STT is used automatically when supported.")
                        }
                    },
                    badge = "Active",
                    isConfigured = true,
                )
            )
        }

        val ttsProv = voiceConfig?.tts?.provider?.trim().orEmpty()
        val ttsVoice = voiceConfig?.tts?.voice?.trim().orEmpty()
        val ttsModel = voiceConfig?.tts?.model?.trim().orEmpty()
        if (ttsProv.isBlank() || ttsProv.equals("none", ignoreCase = true)) {
            add(
                VoiceRecommendationItem(
                    id = "tts_setup",
                    title = "Add a Fast Streaming TTS Voice",
                    detail = "Install local Kokoro/Piper (~150ms first audio, private & free), Edge TTS (free, zero API key), or OpenAI/ElevenLabs streaming TTS.",
                    badge = "Recommended",
                    isConfigured = false,
                    commandOrTip = "hermes config set tts.provider edge",
                )
            )
        } else {
            val isFastStreaming = ttsProv.lowercase() in setOf(
                "kokoro", "piper", "kittentts", "local", "edge", "openai", "elevenlabs", "gemini", "neutts",
            )
            add(
                VoiceRecommendationItem(
                    id = "tts_ok",
                    title = "TTS Ready: $ttsProv",
                    detail = buildString {
                        append("Speaking via /api/audio/speak-stream using $ttsProv")
                        val details = listOfNotNull(
                            ttsVoice.takeIf { it.isNotBlank() },
                            ttsModel.takeIf { it.isNotBlank() },
                        )
                        if (details.isNotEmpty()) append(" (${details.joinToString(" · ")})")
                        if (!isFastStreaming) {
                            append(". Tip: local Piper/KittenTTS/Kokoro or Edge/OpenAI/ElevenLabs delivers the lowest first-word latency.")
                        }
                    },
                    badge = "Streaming",
                    isConfigured = true,
                    commandOrTip = if (!isFastStreaming) "hermes voice setup" else null,
                )
            )
        }

        val liveReady = liveStatus?.available == true && liveStatus.enabled
        if (liveReady) {
            add(
                VoiceRecommendationItem(
                    id = "live_ok",
                    title = "Realtime Live Voice Available",
                    detail = "Your host supports native realtime voice (${liveStatus?.model ?: liveStatus?.mode}).",
                    badge = "Available",
                    isConfigured = true,
                )
            )
        } else if (geminiKeySet) {
            add(
                VoiceRecommendationItem(
                    id = "gemini_key_present",
                    title = "GEMINI_API_KEY Detected on Host",
                    detail = "Your Hermes host already has GEMINI_API_KEY configured. Select Gemini Live above to test live token support, or use Hermes Streaming Voice with your configured TTS.",
                    badge = "Key Set",
                    isConfigured = true,
                )
            )
        } else {
            add(
                VoiceRecommendationItem(
                    id = "live_optional",
                    title = "Optional: Native Full-Duplex Voice",
                    detail = "Hermes Streaming Voice works great right now with any model. To also enable Gemini Live or GPT-Live, set GEMINI_API_KEY or OPENAI_API_KEY on your host.",
                    badge = "Optional",
                    isConfigured = false,
                    commandOrTip = "hermes env set GEMINI_API_KEY <your-key>",
                )
            )
        }

        val hasVoiceProfile = profiles.any {
            it.name.contains("voice", ignoreCase = true) ||
                it.displayName.contains("voice", ignoreCase = true)
        }
        if (!hasVoiceProfile) {
            val fastHint = recommendedModel?.displayName?.substringAfterLast('/') ?: "a fast model"
            add(
                VoiceRecommendationItem(
                    id = "fast_profile",
                    title = "Create a Dedicated Fast Voice Profile",
                    detail = "Pick an existing profile below, or create a lean profile with $fastHint, low thinking, and spoken SOUL.md for snappy calls.",
                    badge = "1-Tap Below",
                    isConfigured = false,
                )
            )
        }
    }

    fun selectModelForChat(model: String, provider: String?) {
        val prevFastMode = _uiState.value.parity.fastModeEnabled
        val nextFastMode = _uiState.value.parity.modelPresets[model]?.fastMode ?: prevFastMode
        _uiState.update { cur ->
            val savedPreset = cur.parity.modelPresets[model]
            val restoredWire = savedPreset?.reasoningEffortWire ?: cur.reasoningEffortWire
            val restoredLabel = if (savedPreset != null) {
                com.hermes.android.ui.dock.formatReasoningEffortLabel(savedPreset.reasoningEffortWire)
            } else {
                cur.reasoningEffort
            }
            cur.copy(
                activeModelLabel = model,
                activeProviderName = provider ?: cur.activeProviderName,
                modelOverrideActive = true,
                reasoningEffort = restoredLabel,
                reasoningEffortWire = restoredWire,
                parity = cur.parity.copy(
                    fastModeEnabled = nextFastMode,
                ),
            )
        }
        if (nextFastMode != prevFastMode) {
            syncFastModeToActiveSession(nextFastMode)
        }
    }

    fun selectReasoningForChat(label: String?, wire: String?) {
        val currentModel = _uiState.value.activeModelLabel
        val fastMode = _uiState.value.parity.fastModeEnabled
        _uiState.update {
            it.copy(
                reasoningEffort = label,
                reasoningEffortWire = wire,
            )
        }
        if (currentModel.isNotBlank()) {
            viewModelScope.launch {
                runCatching {
                    settingsRepository.saveModelPreset(
                        currentModel,
                        ModelPreset(reasoningEffortWire = wire, fastMode = fastMode),
                    )
                }
            }
        }
    }

    fun toggleStarModel(modelId: String) {
        var updatedStars: Set<String> = emptySet()
        _uiState.update { cur ->
            val next = if (modelId in cur.starredModels) {
                cur.starredModels - modelId
            } else {
                cur.starredModels + modelId
            }
            updatedStars = next
            cur.copy(starredModels = next)
        }
        viewModelScope.launch {
            runCatching { settingsRepository.setStarredModels(updatedStars) }
        }
    }

    fun refreshActiveModelInfo() {
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            val info = runCatching {
                restClient.getModelInfo(ctx.serverId, ctx.endpoint, ctx.profile, ctx.allowInsecureLan)
            }.getOrNull()
            val profileConfig = runCatching {
                restClient.getProfileConfig(
                    serverId = ctx.serverId,
                    endpoint = ctx.endpoint,
                    profile = ctx.profile,
                    includeDefaults = true,
                    allowInsecureLan = ctx.allowInsecureLan,
                )
            }.getOrNull()
            val hostDefaultReasoning = extractDefaultReasoningEffort(profileConfig)
            if (info == null && hostDefaultReasoning == null) return@launch
            _uiState.update { cur ->
                cur.copy(
                    activeModelLabel = if (!cur.modelOverrideActive && info != null && info.model.isNotBlank()) {
                        info.model
                    } else {
                        cur.activeModelLabel
                    },
                    activeProviderName = if (!cur.modelOverrideActive && info != null && info.provider.isNotBlank()) {
                        info.provider
                    } else {
                        cur.activeProviderName
                    },
                    contextMaxTokens = info?.effectiveContextLength?.takeIf { it > 0L } ?: cur.contextMaxTokens,
                    defaultReasoningEffort = hostDefaultReasoning ?: cur.defaultReasoningEffort,
                )
            }
        }
    }

    private fun extractDefaultReasoningEffort(profileConfig: JsonObject?): String? {
        if (profileConfig == null) return null
        fun JsonObject.str(key: String): String? =
            (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        return (profileConfig["agent"] as? JsonObject)?.str("reasoning_effort")
            ?: (profileConfig["model"] as? JsonObject)?.str("reasoning_effort")
            ?: profileConfig.str("reasoning_effort")
    }

    fun refreshModelOptionsCatalog() {
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            _uiState.update { it.copy(isLoadingModels = true) }
            val resp = runCatching {
                restClient.getModelOptions(ctx.serverId, ctx.endpoint, ctx.profile, ctx.allowInsecureLan)
            }.getOrNull()
            if (resp == null) {
                _uiState.update { cur ->
                    val fallback = cur.availableModelOptions.ifEmpty {
                        listOf(
                            ModelChoiceItem(
                                modelId = cur.activeModelLabel,
                                displayName = cur.activeModelLabel,
                                providerId = cur.activeProviderName.orEmpty(),
                                providerLabel = cur.activeProviderName.orEmpty().ifBlank { "Active" },
                            )
                        )
                    }
                    cur.copy(availableModelOptions = fallback, isLoadingModels = false)
                }
                return@launch
            }
            val parsed = buildList {
                for (prov in resp.providers) {
                    val provId = prov.effectiveId
                    val provLabel = prov.effectiveLabel
                    for (entry in prov.models) {
                        when (entry) {
                            is JsonPrimitive -> {
                                val id = entry.contentOrNull?.trim().orEmpty()
                                if (id.isNotEmpty()) {
                                    add(ModelChoiceItem(id, id.substringAfterLast('/'), provId, provLabel))
                                }
                            }
                            is JsonObject -> {
                                val id = (entry["id"] as? JsonPrimitive)?.contentOrNull?.trim()
                                    ?: (entry["model"] as? JsonPrimitive)?.contentOrNull?.trim()
                                    ?: ""
                                val name = (entry["name"] as? JsonPrimitive)?.contentOrNull?.trim()
                                    ?: (entry["label"] as? JsonPrimitive)?.contentOrNull?.trim()
                                    ?: id.substringAfterLast('/')
                                if (id.isNotEmpty()) {
                                    add(ModelChoiceItem(id, name.ifBlank { id }, provId, provLabel))
                                }
                            }
                            else -> Unit
                        }
                    }
                }
            }.distinctBy { "${it.providerId}:${it.modelId}" }

            _uiState.update { cur ->
                val resolved = parsed.ifEmpty {
                    listOf(
                        ModelChoiceItem(
                            modelId = resp.model.ifBlank { cur.activeModelLabel },
                            displayName = resp.model.ifBlank { cur.activeModelLabel },
                            providerId = resp.provider,
                            providerLabel = resp.provider.ifBlank { "Active" },
                        )
                    )
                }
                cur.copy(
                    availableModelOptions = resolved,
                    activeModelLabel = if (!cur.modelOverrideActive && resp.model.isNotBlank()) resp.model else cur.activeModelLabel,
                    activeProviderName = if (!cur.modelOverrideActive && resp.provider.isNotBlank()) resp.provider else cur.activeProviderName,
                    isLoadingModels = false,
                )
            }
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
        if (!inFlightApprovals.add(requestId)) return
        viewModelScope.launch {
            try {
                val serverId = _uiState.value.activeServer?.serverId ?: return@launch
                val pending = _uiState.value.pendingLaneARequests.firstOrNull { it.requestId == requestId }
                val incoming = openServerRequests.remove(requestId)
                NotificationActionRegistry.openApprovalRequests.remove(requestId)
                var delivered = false
                if (incoming != null) {
                    delivered = runCatching {
                        incoming.respondTyped(
                            com.hermes.android.protocol.model.ApprovalClientResponse.serializer(),
                            com.hermes.android.protocol.model.ApprovalClientResponse(
                                choice = choice,
                                reason = reason?.takeIf { it.isNotBlank() },
                            ),
                        )
                    }.isSuccess
                }
                if (!delivered && pending != null && pending.executionGeneration != null) {
                    delivered = try {
                        gatewayClient.respondApproval(
                            ApprovalRespondParams(
                                sessionId = resolveRuntimeSessionId(pending.sessionId),
                                executionGeneration = pending.executionGeneration!!,
                                promptId = requestId,
                                choice = choice,
                                profile = pending.profileName.takeIf { it.isNotBlank() && it != "default" },
                            )
                        )
                        true
                    } catch (ce: kotlinx.coroutines.CancellationException) {
                        throw ce
                    } catch (t: Throwable) {
                        _uiState.update {
                            it.copy(chatActionBanner = "Approval send failed: ${t.message?.take(120) ?: "disconnected"}")
                        }
                        false
                    }
                }
                if (delivered) {
                    store.resolvePendingServerRequest(serverId, requestId, status = "submitted")
                } else if (incoming == null && pending?.executionGeneration == null) {
                    _uiState.update {
                        it.copy(chatActionBanner = "Unable to submit approval while offline — reconnect and retry.")
                    }
                }
            } finally {
                inFlightApprovals.remove(requestId)
            }
        }
    }

    fun respondToLaneAClarify(
        requestId: String,
        answerText: String,
        answersByQid: Map<String, String?>? = null,
        cancelled: Boolean = false,
    ) {
        if (!inFlightApprovals.add(requestId)) return
        viewModelScope.launch {
            try {
                val serverId = _uiState.value.activeServer?.serverId ?: return@launch
                val pending = _uiState.value.pendingLaneARequests.firstOrNull { it.requestId == requestId }
                val incoming = openServerRequests.remove(requestId)
                var delivered = false

                if (incoming != null) {
                    val response = if (cancelled) {
                        com.hermes.android.protocol.model.ClarifyClientResponse(
                            answers = null,
                            outcome = "cancelled",
                        )
                    } else {
                        val map = answersByQid?.takeIf { it.isNotEmpty() } ?: run {
                            val clarifyPayload = (incoming.payload as? ServerRequestPayload.Clarify)
                                ?: pending?.payloadJson?.let { raw ->
                                    runCatching {
                                        HermesJson.decodeFromString(ServerRequestPayload.Clarify.serializer(), raw)
                                    }.getOrNull()
                                }
                            val firstQid = clarifyPayload?.questions?.firstOrNull()?.qid ?: "q0"
                            mapOf(firstQid to answerText)
                        }
                        com.hermes.android.protocol.model.ClarifyClientResponse(
                            answers = map,
                            outcome = "submitted",
                        )
                    }
                    delivered = runCatching {
                        incoming.respondTyped(
                            com.hermes.android.protocol.model.ClarifyClientResponse.serializer(),
                            response,
                        )
                    }.isSuccess
                }

                if (!delivered && pending != null && pending.executionGeneration != null) {
                    val structuredAnswer: kotlinx.serialization.json.JsonElement = when {
                        cancelled -> JsonPrimitive("")
                        !answersByQid.isNullOrEmpty() -> kotlinx.serialization.json.buildJsonObject {
                            answersByQid.forEach { (qid, ans) ->
                                put(qid, ans?.let(::JsonPrimitive) ?: kotlinx.serialization.json.JsonNull)
                            }
                        }
                        else -> JsonPrimitive(answerText)
                    }
                    delivered = try {
                        gatewayClient.respondClarify(
                            com.hermes.android.protocol.model.ClarifyRespondParams(
                                sessionId = resolveRuntimeSessionId(pending.sessionId),
                                executionGeneration = pending.executionGeneration!!,
                                promptId = requestId,
                                answer = structuredAnswer,
                                profile = pending.profileName.takeIf { it.isNotBlank() && it != "default" },
                            )
                        )
                        true
                    } catch (ce: kotlinx.coroutines.CancellationException) {
                        throw ce
                    } catch (t: Throwable) {
                        _uiState.update {
                            it.copy(chatActionBanner = "Clarify reply failed: ${t.message?.take(120) ?: "disconnected"}")
                        }
                        false
                    }
                }

                if (delivered) {
                    store.resolvePendingServerRequest(
                        serverId = serverId,
                        requestId = requestId,
                        status = if (cancelled) "cancelled" else "submitted",
                    )
                } else if (incoming == null && pending?.executionGeneration == null) {
                    _uiState.update {
                        it.copy(chatActionBanner = "Unable to submit answer while offline — reconnect and retry.")
                    }
                }
            } finally {
                inFlightApprovals.remove(requestId)
            }
        }
    }

    fun cancelLaneAClarify(requestId: String) {
        respondToLaneAClarify(requestId = requestId, answerText = "", cancelled = true)
    }

    fun lockLaneAClarifyAnswer(requestId: String, questionId: String, answer: String?) {
        if (_uiState.value.connectionState !is ConnectionState.Connected) return
        val profile = _uiState.value.activeProfileName
        viewModelScope.launch {
            runCatching {
                gatewayClient.lockClarifyAnswer(
                    com.hermes.android.protocol.model.ClarifyLockParams(
                        requestId = requestId,
                        questionId = questionId,
                        answer = answer?.let(::JsonPrimitive) ?: kotlinx.serialization.json.JsonNull,
                        profile = profile.takeIf { it.isNotBlank() && it != "default" },
                    )
                )
            }
        }
    }

    fun submitLaneBSecret(requestId: String, secretChars: CharArray) {
        try {
            val valueResult = ValueResult.consumeCharsAndZero(secretChars)
            val incoming = openServerRequests.remove(requestId)
            val sent = incoming != null && runCatching {
                incoming.respondTyped(ValueResult.serializer(), valueResult)
            }.isSuccess
            if (!sent) {
                _uiState.update {
                    it.copy(chatActionBanner = "Connection dropped before secret could be delivered. Retry when reconnected.")
                }
            }
        } finally {
            secretChars.fill('\u0000')
            coordinator.clearVolatileLaneBPrompt(requestId)
        }
    }

    fun cancelLaneBSecret(requestId: String) {
        val incoming = openServerRequests.remove(requestId)
        if (incoming != null) {
            runCatching { incoming.respondTyped(ValueResult.serializer(), ValueResult("")) }
        }
        coordinator.clearVolatileLaneBPrompt(requestId)
    }

    fun openWorkspaceHub(open: Boolean) {
        _uiState.update { it.copy(workspaceHubOpen = open) }
    }

    fun navigateToWorkspace(destination: WorkspaceDestination?, pushHistory: Boolean = true) {
        val previous = _uiState.value.activeWorkspaceDestination
        if (pushHistory && previous != destination) {
            if (destination == WorkspaceDestination.HOME || destination == null) {
                workspaceBackStack.clear()
            } else {
                if (workspaceBackStack.size >= 16) workspaceBackStack.removeFirst()
                workspaceBackStack.addLast(previous)
            }
        }
        _uiState.update {
            it.copy(
                activeWorkspaceDestination = destination,
                workspaceHubOpen = false,
                showPairingScreen = destination == WorkspaceDestination.PAIRING,
                controlPlane = it.controlPlane.copy(statusBanner = null),
            )
        }
        if (destination != WorkspaceDestination.GROUP_ROOM) {
            stopGroupRoomPolling()
        }
        when (destination) {
            WorkspaceDestination.HOME -> refreshHomeOverview()
            WorkspaceDestination.KANBAN -> refreshKanban()
            WorkspaceDestination.COMMAND_CENTER -> refreshCommandCenter()
            WorkspaceDestination.FILES_GIT -> {
                refreshFilesAndGit()
                refreshGitBranches()
                refreshRollbackCheckpoints()
            }
            WorkspaceDestination.STARMAP -> refreshStarmap()
            WorkspaceDestination.CRON -> {
                refreshCronJobs()
                refreshCronRuns()
            }
            WorkspaceDestination.SKILLS_MCP -> refreshSkillsMcpPlugins()
            WorkspaceDestination.MEMORY -> refreshMemoryStatus()
            WorkspaceDestination.CONNECTORS -> refreshConnectorsAndWebhooks()
            WorkspaceDestination.ANALYTICS -> {
                refreshAnalytics()
                refreshAccountUsage()
            }
            WorkspaceDestination.HOST_CONFIG -> refreshHostConfig()
            WorkspaceDestination.LOGS -> refreshHostLogs()
            WorkspaceDestination.VAULT_LOGINS -> refreshVaultLogins()
            WorkspaceDestination.SETTINGS -> {
                refreshSmartRepliesPluginStatus()
                refreshTransportAuthSummary()
            }
            else -> Unit
        }
    }

    fun navigateBackWorkspace() {
        val target = if (workspaceBackStack.isNotEmpty()) {
            workspaceBackStack.removeLast()
        } else {
            null
        }
        navigateToWorkspace(target, pushHistory = false)
    }

    // ── Console Home & Mobile Kanban Actions ────────────────────────────────

    fun refreshHomeOverview() {
        refreshKanban()
        refreshCronJobs()
        refreshRecentSessionsForActiveProfile()
    }

    fun refreshKanban(
        boardSlug: String? = _uiState.value.controlPlane.kanban.activeBoardSlug.takeIf { it.isNotBlank() },
        includeArchived: Boolean = _uiState.value.controlPlane.kanban.includeArchived,
    ) {
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            _uiState.update { st ->
                st.copy(
                    controlPlane = st.controlPlane.copy(
                        kanban = st.controlPlane.kanban.copy(
                            isLoading = true,
                            statusBanner = null,
                            includeArchived = includeArchived,
                        )
                    )
                )
            }
            val boardsResp = runCatching {
                restClient.getKanbanBoards(ctx.serverId, ctx.endpoint, ctx.profile, ctx.allowInsecureLan)
            }.onFailure { err ->
                android.util.Log.w("DiaktorKanban", "getKanbanBoards failed: ${err.message}")
            }.getOrNull()
            val resolvedSlug = boardSlug ?: boardsResp?.current ?: "default"
            val boardResult = runCatching {
                restClient.getKanbanBoard(
                    serverId = ctx.serverId,
                    endpoint = ctx.endpoint,
                    boardSlug = resolvedSlug,
                    includeArchived = includeArchived,
                    profile = ctx.profile,
                    allowInsecureLan = ctx.allowInsecureLan,
                )
            }
            boardResult.onSuccess { board ->
                _uiState.update { st ->
                    st.copy(
                        controlPlane = st.controlPlane.copy(
                            kanban = st.controlPlane.kanban.copy(
                                boards = boardsResp?.boards ?: st.controlPlane.kanban.boards,
                                activeBoardSlug = resolvedSlug,
                                columns = board.columns,
                                assignees = board.assignees,
                                includeArchived = includeArchived,
                                isLoading = false,
                                statusBanner = null,
                            )
                        )
                    )
                }
            }.onFailure { err ->
                android.util.Log.w("DiaktorKanban", "getKanbanBoard($resolvedSlug) failed: ${err.message}", err)
                val friendly = if (err.message.orEmpty().contains("404")) {
                    "Kanban plugin is not enabled on this Hermes server."
                } else {
                    "Could not load Kanban board: ${err.message.orEmpty().take(80)}"
                }
                _uiState.update { st ->
                    st.copy(
                        controlPlane = st.controlPlane.copy(
                            kanban = st.controlPlane.kanban.copy(
                                boards = boardsResp?.boards ?: st.controlPlane.kanban.boards,
                                isLoading = false,
                                statusBanner = friendly,
                            )
                        )
                    )
                }
            }
        }
    }

    fun selectKanbanBoard(slug: String) {
        _uiState.update { st ->
            st.copy(controlPlane = st.controlPlane.copy(kanban = st.controlPlane.kanban.copy(activeBoardSlug = slug)))
        }
        refreshKanban(boardSlug = slug)
    }

    fun toggleKanbanArchived() {
        val next = !_uiState.value.controlPlane.kanban.includeArchived
        refreshKanban(includeArchived = next)
    }

    fun openKanbanTask(taskId: String) {
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            val boardSlug = _uiState.value.controlPlane.kanban.activeBoardSlug
            val previewTask = _uiState.value.controlPlane.kanban.allTasks.firstOrNull { it.id == taskId }
            _uiState.update { st ->
                st.copy(
                    controlPlane = st.controlPlane.copy(
                        kanban = st.controlPlane.kanban.copy(
                            selectedTaskId = taskId,
                            selectedTaskDetail = previewTask?.let {
                                com.hermes.android.protocol.model.KanbanTaskDetailResponse(task = it)
                            },
                            isLoadingTaskDetail = true,
                        )
                    )
                )
            }
            runCatching {
                restClient.getKanbanTaskDetail(ctx.serverId, ctx.endpoint, taskId, boardSlug, ctx.profile, ctx.allowInsecureLan)
            }.onSuccess { detail ->
                _uiState.update { st ->
                    st.copy(
                        controlPlane = st.controlPlane.copy(
                            kanban = st.controlPlane.kanban.copy(
                                selectedTaskDetail = detail,
                                isLoadingTaskDetail = false,
                            )
                        )
                    )
                }
            }.onFailure { err ->
                android.util.Log.w("DiaktorKanban", "getKanbanTaskDetail($taskId) failed: ${err.message}")
                _uiState.update { st ->
                    st.copy(
                        controlPlane = st.controlPlane.copy(
                            kanban = st.controlPlane.kanban.copy(isLoadingTaskDetail = false)
                        )
                    )
                }
            }
        }
    }

    fun dismissKanbanTask() {
        _uiState.update { st ->
            st.copy(
                controlPlane = st.controlPlane.copy(
                    kanban = st.controlPlane.kanban.copy(
                        selectedTaskId = null,
                        selectedTaskDetail = null,
                        isLoadingTaskDetail = false,
                    )
                )
            )
        }
    }

    fun createKanbanTask(
        title: String,
        body: String?,
        assignee: String?,
        priority: Int,
        triage: Boolean,
    ) {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            val boardSlug = _uiState.value.controlPlane.kanban.activeBoardSlug
            runCatching {
                restClient.createKanbanTask(
                    serverId = ctx.serverId,
                    endpoint = ctx.endpoint,
                    request = com.hermes.android.protocol.model.KanbanCreateTaskRequest(
                        title = cleanTitle,
                        body = body?.trim()?.takeIf { it.isNotEmpty() },
                        assignee = assignee?.trim()?.takeIf { it.isNotEmpty() },
                        priority = priority,
                        triage = triage,
                    ),
                    boardSlug = boardSlug,
                    profile = ctx.profile,
                    allowInsecureLan = ctx.allowInsecureLan,
                )
            }.onSuccess { res ->
                refreshKanban(boardSlug = boardSlug)
                res.warning?.takeIf { it.isNotBlank() }?.let { warn ->
                    _uiState.update { st ->
                        st.copy(controlPlane = st.controlPlane.copy(kanban = st.controlPlane.kanban.copy(statusBanner = warn)))
                    }
                }
            }.onFailure { err ->
                _uiState.update { st ->
                    st.copy(
                        controlPlane = st.controlPlane.copy(
                            kanban = st.controlPlane.kanban.copy(statusBanner = "Create task failed: ${err.message.orEmpty().take(70)}")
                        )
                    )
                }
            }
        }
    }

    fun moveKanbanTaskStatus(taskId: String, newStatus: String) {
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            val boardSlug = _uiState.value.controlPlane.kanban.activeBoardSlug
            runCatching {
                restClient.patchKanbanTask(
                    serverId = ctx.serverId,
                    endpoint = ctx.endpoint,
                    taskId = taskId,
                    patch = com.hermes.android.protocol.model.KanbanPatchTaskRequest(status = newStatus),
                    boardSlug = boardSlug,
                    profile = ctx.profile,
                    allowInsecureLan = ctx.allowInsecureLan,
                )
            }.onSuccess {
                refreshKanban(boardSlug = boardSlug)
                if (_uiState.value.controlPlane.kanban.selectedTaskId == taskId) {
                    openKanbanTask(taskId)
                }
            }.onFailure { err ->
                _uiState.update { st ->
                    st.copy(
                        controlPlane = st.controlPlane.copy(
                            kanban = st.controlPlane.kanban.copy(statusBanner = "Move failed: ${err.message.orEmpty().take(80)}")
                        )
                    )
                }
            }
        }
    }

    fun reassignKanbanTask(taskId: String, assignee: String?) {
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            val boardSlug = _uiState.value.controlPlane.kanban.activeBoardSlug
            runCatching {
                restClient.patchKanbanTask(
                    serverId = ctx.serverId,
                    endpoint = ctx.endpoint,
                    taskId = taskId,
                    patch = com.hermes.android.protocol.model.KanbanPatchTaskRequest(assignee = assignee.orEmpty()),
                    boardSlug = boardSlug,
                    profile = ctx.profile,
                    allowInsecureLan = ctx.allowInsecureLan,
                )
            }.onSuccess {
                refreshKanban(boardSlug = boardSlug)
                if (_uiState.value.controlPlane.kanban.selectedTaskId == taskId) {
                    openKanbanTask(taskId)
                }
            }
        }
    }

    fun addKanbanComment(taskId: String, body: String) {
        val clean = body.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            val boardSlug = _uiState.value.controlPlane.kanban.activeBoardSlug
            runCatching {
                restClient.addKanbanComment(ctx.serverId, ctx.endpoint, taskId, clean, boardSlug, ctx.profile, ctx.allowInsecureLan)
            }.onSuccess {
                openKanbanTask(taskId)
                refreshKanban(boardSlug = boardSlug)
            }
        }
    }

    fun reclaimKanbanTask(taskId: String) {
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            val boardSlug = _uiState.value.controlPlane.kanban.activeBoardSlug
            runCatching {
                restClient.reclaimKanbanTask(ctx.serverId, ctx.endpoint, taskId, boardSlug, ctx.profile, ctx.allowInsecureLan)
            }.onSuccess {
                refreshKanban(boardSlug = boardSlug)
                if (_uiState.value.controlPlane.kanban.selectedTaskId == taskId) {
                    openKanbanTask(taskId)
                }
            }
        }
    }

    fun deleteKanbanTask(taskId: String) {
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            val boardSlug = _uiState.value.controlPlane.kanban.activeBoardSlug
            dismissKanbanTask()
            runCatching {
                restClient.deleteKanbanTask(ctx.serverId, ctx.endpoint, taskId, boardSlug, ctx.profile, ctx.allowInsecureLan)
            }.onSuccess {
                refreshKanban(boardSlug = boardSlug)
            }.onFailure { err ->
                _uiState.update { st ->
                    st.copy(
                        controlPlane = st.controlPlane.copy(
                            kanban = st.controlPlane.kanban.copy(statusBanner = "Delete failed: ${err.message.orEmpty().take(70)}")
                        )
                    )
                }
            }
        }
    }

    // ── Wave 5B Control Plane Actions ───────────────────────────────────────

    fun refreshStarmap() {
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            _uiState.update { it.copy(controlPlane = it.controlPlane.copy(isLoading = true)) }
            runCatching {
                restClient.getStarmapGraph(ctx.serverId, ctx.endpoint, ctx.profile, ctx.allowInsecureLan)
            }.onSuccess { graph ->
                _uiState.update { it.copy(controlPlane = it.controlPlane.copy(starmap = graph, isLoading = false)) }
            }.onFailure {
                _uiState.update { it.copy(controlPlane = it.controlPlane.copy(isLoading = false)) }
            }
        }
    }

    fun refreshCronJobs(preserveBanner: Boolean = false) {
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            _uiState.update {
                it.copy(
                    controlPlane = it.controlPlane.copy(
                        isLoading = true,
                        statusBanner = if (preserveBanner) it.controlPlane.statusBanner else null,
                    )
                )
            }
            runCatching {
                restClient.getCronJobs(ctx.serverId, ctx.endpoint, ctx.profile, ctx.allowInsecureLan)
            }.onSuccess { jobs ->
                _uiState.update {
                    it.copy(
                        controlPlane = it.controlPlane.copy(
                            cronJobs = jobs,
                            isLoading = false,
                            statusBanner = if (preserveBanner) it.controlPlane.statusBanner else null,
                        )
                    )
                }
            }.onFailure { err ->
                android.util.Log.w("DiaktorControlPlane", "getCronJobs failed: ${err.message}", err)
                _uiState.update {
                    it.copy(
                        controlPlane = it.controlPlane.copy(
                            isLoading = false,
                            statusBanner = "Cron jobs error: ${err.message.orEmpty().take(90)}",
                        )
                    )
                }
            }
        }
    }

    fun triggerCronAction(jobId: String, action: String) {
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            runCatching {
                restClient.triggerCronJobAction(ctx.serverId, ctx.endpoint, jobId, action, ctx.profile, ctx.allowInsecureLan)
            }.onSuccess { refreshCronJobs() }
                .onFailure { err ->
                    android.util.Log.w("DiaktorControlPlane", "triggerCronAction($jobId, $action) failed: ${err.message}")
                    _uiState.update { it.copy(controlPlane = it.controlPlane.copy(statusBanner = "Cron action failed: ${err.message.orEmpty().take(80)}")) }
                }
        }
    }

    fun createCronJob(name: String, schedule: String, prompt: String, deliver: String) {
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            runCatching {
                restClient.createCronJob(
                    serverId = ctx.serverId,
                    endpoint = ctx.endpoint,
                    request = com.hermes.android.protocol.model.CreateCronJobRequest(
                        name = name,
                        schedule = schedule,
                        prompt = prompt,
                        deliver = deliver,
                    ),
                    profile = ctx.profile,
                    allowInsecureLan = ctx.allowInsecureLan,
                )
            }.onSuccess {
                _uiState.update { it.copy(controlPlane = it.controlPlane.copy(statusBanner = "Created scheduled job \"$name\".")) }
                refreshCronJobs(preserveBanner = true)
            }.onFailure { err ->
                _uiState.update { it.copy(controlPlane = it.controlPlane.copy(statusBanner = "Create cron job failed: ${err.message.orEmpty().take(80)}")) }
            }
        }
    }

    fun updateCronJob(jobId: String, name: String, schedule: String, prompt: String, deliver: String) {
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            runCatching {
                restClient.updateCronJob(
                    serverId = ctx.serverId,
                    endpoint = ctx.endpoint,
                    jobId = jobId,
                    updates = mapOf(
                        "name" to JsonPrimitive(name),
                        "schedule" to JsonPrimitive(schedule),
                        "prompt" to JsonPrimitive(prompt),
                        "deliver" to JsonPrimitive(deliver),
                    ),
                    profile = ctx.profile,
                    allowInsecureLan = ctx.allowInsecureLan,
                )
            }.onSuccess {
                _uiState.update { it.copy(controlPlane = it.controlPlane.copy(statusBanner = "Updated scheduled job \"$name\".")) }
                refreshCronJobs(preserveBanner = true)
            }.onFailure { err ->
                _uiState.update { it.copy(controlPlane = it.controlPlane.copy(statusBanner = "Update cron job failed: ${err.message.orEmpty().take(80)}")) }
            }
        }
    }

    fun deleteCronJob(jobId: String) {
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            runCatching {
                restClient.deleteCronJob(ctx.serverId, ctx.endpoint, jobId, ctx.profile, ctx.allowInsecureLan)
            }.onSuccess {
                _uiState.update { it.copy(controlPlane = it.controlPlane.copy(statusBanner = "Deleted scheduled job.")) }
                refreshCronJobs(preserveBanner = true)
            }.onFailure { err ->
                _uiState.update { it.copy(controlPlane = it.controlPlane.copy(statusBanner = "Delete cron job failed: ${err.message.orEmpty().take(80)}")) }
            }
        }
    }

    fun refreshSkillsMcpPlugins(preserveBanner: Boolean = false) {
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            _uiState.update {
                it.copy(
                    controlPlane = it.controlPlane.copy(
                        isLoading = true,
                        statusBanner = if (preserveBanner) it.controlPlane.statusBanner else null,
                    )
                )
            }
            val errors = java.util.Collections.synchronizedList(mutableListOf<String>())
            val (skills, mcp, hub) = coroutineScope {
                val skillsDeferred = async {
                    runCatching {
                        restClient.getSkills(ctx.serverId, ctx.endpoint, ctx.profile, ctx.allowInsecureLan)
                    }.onFailure { err ->
                        android.util.Log.w("DiaktorControlPlane", "getSkills failed: ${err.message}", err)
                        errors += "Skills: ${err.message.orEmpty().take(50)}"
                    }.getOrNull()
                }
                val mcpDeferred = async {
                    runCatching {
                        restClient.getMcpServers(ctx.serverId, ctx.endpoint, ctx.profile, ctx.allowInsecureLan)
                    }.onFailure { err ->
                        android.util.Log.w("DiaktorControlPlane", "getMcpServers failed: ${err.message}", err)
                        errors += "MCP: ${err.message.orEmpty().take(50)}"
                    }.getOrNull()
                }
                val hubDeferred = async {
                    runCatching {
                        restClient.getPluginsHub(ctx.serverId, ctx.endpoint, ctx.profile, ctx.allowInsecureLan)
                    }.onFailure { err ->
                        android.util.Log.w("DiaktorControlPlane", "getPluginsHub failed: ${err.message}", err)
                        errors += "Plugins: ${err.message.orEmpty().take(50)}"
                    }.getOrNull()
                }
                Triple(skillsDeferred.await(), mcpDeferred.await(), hubDeferred.await())
            }
            _uiState.update { st ->
                val mergedPlugins = hub?.let {
                    (it.plugins + it.agentPlugins + it.orphanDashboardPlugins)
                        .filter { p -> p.name.isNotBlank() }
                        .distinctBy { p -> p.name }
                }
                st.copy(
                    controlPlane = st.controlPlane.copy(
                        skills = skills ?: st.controlPlane.skills,
                        mcpServers = mcp?.servers ?: st.controlPlane.mcpServers,
                        plugins = mergedPlugins ?: st.controlPlane.plugins,
                        isLoading = false,
                        statusBanner = errors.takeIf { it.isNotEmpty() }?.joinToString(" · ")
                            ?: if (preserveBanner) st.controlPlane.statusBanner else null,
                    )
                )
            }
        }
    }

    fun openSkillDetail(name: String) {
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            _uiState.update {
                it.copy(
                    controlPlane = it.controlPlane.copy(
                        selectedSkillName = name,
                        selectedSkillContent = null,
                        isLoadingSkillContent = true,
                    )
                )
            }
            runCatching {
                restClient.getSkillContent(ctx.serverId, ctx.endpoint, name, ctx.profile, ctx.allowInsecureLan)
            }.onSuccess { resp ->
                _uiState.update {
                    it.copy(
                        controlPlane = it.controlPlane.copy(
                            selectedSkillName = resp.name.ifBlank { name },
                            selectedSkillContent = resp.content,
                            isLoadingSkillContent = false,
                        )
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        controlPlane = it.controlPlane.copy(
                            selectedSkillContent = "Could not load SKILL.md: ${err.message.orEmpty()}",
                            isLoadingSkillContent = false,
                        )
                    )
                }
            }
        }
    }

    fun dismissSkillDetail() {
        _uiState.update {
            it.copy(
                controlPlane = it.controlPlane.copy(
                    selectedSkillName = null,
                    selectedSkillContent = null,
                    isLoadingSkillContent = false,
                    isSavingSkillContent = false,
                )
            )
        }
    }

    fun saveSkillContent(name: String, content: String) {
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            _uiState.update { it.copy(controlPlane = it.controlPlane.copy(isSavingSkillContent = true)) }
            runCatching {
                restClient.saveSkillContent(ctx.serverId, ctx.endpoint, name, content, ctx.profile, ctx.allowInsecureLan)
            }.onSuccess {
                _uiState.update {
                    it.copy(
                        controlPlane = it.controlPlane.copy(
                            selectedSkillContent = content,
                            isSavingSkillContent = false,
                            statusBanner = "Saved $name SKILL.md.",
                        )
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        controlPlane = it.controlPlane.copy(
                            isSavingSkillContent = false,
                            statusBanner = "Save SKILL.md failed: ${err.message.orEmpty().take(80)}",
                        )
                    )
                }
            }
        }
    }

    fun searchSkillsHub(query: String) {
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            _uiState.update {
                it.copy(
                    controlPlane = it.controlPlane.copy(
                        skillHubQuery = query,
                        isSearchingSkillHub = true,
                        statusBanner = null,
                    )
                )
            }
            runCatching {
                restClient.searchSkillsHub(ctx.serverId, ctx.endpoint, query, limit = 30, profile = ctx.profile, allowInsecureLan = ctx.allowInsecureLan)
            }.onSuccess { resp ->
                _uiState.update {
                    it.copy(
                        controlPlane = it.controlPlane.copy(
                            skillHubResults = resp.results,
                            isSearchingSkillHub = false,
                        )
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        controlPlane = it.controlPlane.copy(
                            isSearchingSkillHub = false,
                            statusBanner = "Skills Hub search failed: ${err.message.orEmpty().take(80)}",
                        )
                    )
                }
            }
        }
    }

    fun installHubSkill(identifier: String) {
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            runCatching {
                restClient.installHubSkill(ctx.serverId, ctx.endpoint, identifier, ctx.profile, ctx.allowInsecureLan)
            }.onSuccess { resp ->
                _uiState.update {
                    it.copy(
                        controlPlane = it.controlPlane.copy(
                            statusBanner = resp.message?.takeIf { m -> m.isNotBlank() } ?: "Installed skill $identifier.",
                        )
                    )
                }
                refreshSkillsMcpPlugins(preserveBanner = true)
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        controlPlane = it.controlPlane.copy(
                            statusBanner = "Install skill failed: ${err.message.orEmpty().take(80)}",
                        )
                    )
                }
            }
        }
    }

    fun refreshHostLogs(
        file: String = _uiState.value.controlPlane.hostLogFile,
        level: String = _uiState.value.controlPlane.hostLogLevel,
    ) {
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            _uiState.update {
                it.copy(
                    controlPlane = it.controlPlane.copy(
                        hostLogFile = file,
                        hostLogLevel = level,
                        isLoading = true,
                        statusBanner = null,
                    )
                )
            }
            runCatching {
                restClient.getHostLogs(
                    serverId = ctx.serverId,
                    endpoint = ctx.endpoint,
                    file = file,
                    lines = 200,
                    level = level,
                    profile = ctx.profile,
                    allowInsecureLan = ctx.allowInsecureLan,
                )
            }.onSuccess { resp ->
                _uiState.update {
                    it.copy(
                        controlPlane = it.controlPlane.copy(
                            hostLogLines = resp.allLines,
                            isLoading = false,
                        )
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        controlPlane = it.controlPlane.copy(
                            isLoading = false,
                            statusBanner = "Host logs error: ${err.message.orEmpty().take(80)}",
                        )
                    )
                }
            }
        }
    }

    fun toggleSkill(name: String, enabled: Boolean) {
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            runCatching { restClient.toggleSkill(ctx.serverId, ctx.endpoint, name, enabled, ctx.profile, ctx.allowInsecureLan) }
                .onSuccess { refreshSkillsMcpPlugins() }
                .onFailure { err ->
                    _uiState.update { it.copy(controlPlane = it.controlPlane.copy(statusBanner = "Skill update failed: ${err.message.orEmpty().take(80)}")) }
                }
        }
    }

    fun lockSkill(name: String, locked: Boolean) {
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            runCatching { restClient.lockSkill(ctx.serverId, ctx.endpoint, name, locked, ctx.profile, ctx.allowInsecureLan) }
                .onSuccess { refreshSkillsMcpPlugins() }
                .onFailure { err ->
                    _uiState.update { it.copy(controlPlane = it.controlPlane.copy(statusBanner = "Skill lock failed: ${err.message.orEmpty().take(80)}")) }
                }
        }
    }

    fun toggleMcpServer(name: String, enabled: Boolean) {
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            runCatching { restClient.toggleMcpServer(ctx.serverId, ctx.endpoint, name, enabled, ctx.profile, ctx.allowInsecureLan) }
                .onSuccess { refreshSkillsMcpPlugins() }
                .onFailure { err ->
                    _uiState.update { it.copy(controlPlane = it.controlPlane.copy(statusBanner = "MCP update failed: ${err.message.orEmpty().take(80)}")) }
                }
        }
    }

    fun testMcpServer(name: String) {
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            val res = runCatching {
                restClient.testMcpServer(ctx.serverId, ctx.endpoint, name, ctx.profile, ctx.allowInsecureLan)
            }.getOrNull()
            _uiState.update { st ->
                st.copy(
                    controlPlane = st.controlPlane.copy(
                        statusBanner = if (res?.ok == true) {
                            "MCP '$name' OK (${res.effectiveToolCount} tools)"
                        } else {
                            "MCP '$name' test failed${res?.error?.let { ": $it" }.orEmpty()}"
                        },
                    )
                )
            }
        }
    }

    fun togglePlugin(name: String, enabled: Boolean) {
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            runCatching { restClient.setPluginEnabled(ctx.serverId, ctx.endpoint, name, enabled, ctx.profile, ctx.allowInsecureLan) }
                .onSuccess { refreshSkillsMcpPlugins() }
                .onFailure { err ->
                    _uiState.update { it.copy(controlPlane = it.controlPlane.copy(statusBanner = "Plugin update failed: ${err.message.orEmpty().take(80)}")) }
                }
        }
    }

    fun refreshMemoryStatus() {
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            _uiState.update { it.copy(controlPlane = it.controlPlane.copy(isLoading = true, statusBanner = null)) }
            val errors = mutableListOf<String>()
            val mem = runCatching {
                restClient.getMemoryStatus(ctx.serverId, ctx.endpoint, ctx.profile, ctx.allowInsecureLan)
            }.onFailure { err ->
                android.util.Log.w("DiaktorControlPlane", "getMemoryStatus failed: ${err.message}", err)
                errors += "Memory: ${err.message.orEmpty().take(60)}"
            }.getOrNull()
            val graph = runCatching {
                restClient.getStarmapGraph(ctx.serverId, ctx.endpoint, ctx.profile, ctx.allowInsecureLan)
            }.onFailure { err ->
                android.util.Log.w("DiaktorControlPlane", "getStarmapGraph(memory) failed: ${err.message}", err)
            }.getOrNull()
            _uiState.update { st ->
                st.copy(
                    controlPlane = st.controlPlane.copy(
                        memoryStatus = mem ?: st.controlPlane.memoryStatus,
                        memoryCards = graph?.memory ?: st.controlPlane.memoryCards,
                        starmap = graph ?: st.controlPlane.starmap,
                        isLoading = false,
                        statusBanner = errors.takeIf { it.isNotEmpty() }?.joinToString(" · "),
                    )
                )
            }
        }
    }

    fun selectMemoryProvider(provider: String) {
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            runCatching { restClient.setMemoryProvider(ctx.serverId, ctx.endpoint, provider, ctx.profile, ctx.allowInsecureLan) }
                .onSuccess { refreshMemoryStatus() }
                .onFailure { err ->
                    _uiState.update { it.copy(controlPlane = it.controlPlane.copy(statusBanner = "Memory provider update failed: ${err.message.orEmpty().take(80)}")) }
                }
        }
    }

    fun resetMemory(target: String = "all") {
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            runCatching { restClient.resetMemory(ctx.serverId, ctx.endpoint, target, ctx.profile, ctx.allowInsecureLan) }
                .onSuccess { refreshMemoryStatus() }
                .onFailure { err ->
                    _uiState.update { it.copy(controlPlane = it.controlPlane.copy(statusBanner = "Memory reset failed: ${err.message.orEmpty().take(80)}")) }
                }
        }
    }

    fun refreshConnectorsAndWebhooks() {
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            _uiState.update { it.copy(controlPlane = it.controlPlane.copy(isLoading = true)) }
            val platforms = runCatching { restClient.getMessagingPlatforms(ctx.serverId, ctx.endpoint, ctx.profile, ctx.allowInsecureLan) }.getOrNull()
            val webhooks = runCatching { restClient.getWebhooks(ctx.serverId, ctx.endpoint, ctx.profile, ctx.allowInsecureLan) }.getOrNull()
            _uiState.update { st ->
                st.copy(
                    controlPlane = st.controlPlane.copy(
                        messagingPlatforms = platforms?.platforms ?: st.controlPlane.messagingPlatforms,
                        webhooks = webhooks ?: st.controlPlane.webhooks,
                        isLoading = false,
                    )
                )
            }
        }
    }

    fun toggleWebhook(name: String, enabled: Boolean) {
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            runCatching { restClient.toggleWebhook(ctx.serverId, ctx.endpoint, name, enabled, ctx.profile, ctx.allowInsecureLan) }
                .onSuccess { refreshConnectorsAndWebhooks() }
        }
    }

    fun refreshAnalytics(days: Int = _uiState.value.controlPlane.analyticsDays) {
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            _uiState.update { it.copy(controlPlane = it.controlPlane.copy(analyticsDays = days, isLoading = true)) }
            runCatching { restClient.getUsageAnalytics(ctx.serverId, ctx.endpoint, days, ctx.profile, ctx.allowInsecureLan) }
                .onSuccess { data ->
                    _uiState.update { it.copy(controlPlane = it.controlPlane.copy(analytics = data, analyticsDays = days, isLoading = false)) }
                }
                .onFailure {
                    _uiState.update { it.copy(controlPlane = it.controlPlane.copy(isLoading = false)) }
                }
        }
    }

    fun updatePushRegistrationStatus(endpoint: String, message: String) {
        _uiState.update {
            it.copy(
                controlPlane = it.controlPlane.copy(
                    pushEndpoint = endpoint,
                    pushStatusMessage = message,
                )
            )
        }
    }

    fun openNotificationTarget(profileName: String?, sessionId: String?) {
        val current = _uiState.value
        val locked = current.lockedProfileName
        val requestedProfile = profileName?.takeIf { it.isNotBlank() } ?: current.activeProfileName
        if (!locked.isNullOrBlank() && !locked.equals(requestedProfile, ignoreCase = true)) {
            _uiState.update {
                it.copy(chatActionBanner = "Profile locked to $locked. Unlock in Settings → Security & Lock.")
            }
            return
        }
        val serverId = current.activeServer?.serverId
        if (!serversLoaded || serverId == null) {
            pendingNotificationTarget.set(profileName to sessionId)
            return
        }
        val targetProfile = requestedProfile
        val profileChanged = targetProfile != current.activeProfileName
        val resolvedSessionId = when {
            !sessionId.isNullOrBlank() -> sessionId
            profileChanged -> null
            else -> current.activeSessionId
        }
        val sameSession = !profileChanged && resolvedSessionId == current.activeSessionId
        inEphemeralNewChat = false
        pendingHydratingSessionId = resolvedSessionId
        saveSessionUsageSnapshot(current)
        savePersistedDraft(serverId, current.activeProfileName, current.activeSessionId, current.composerDraft)
        if (!sameSession) {
            saveSessionAttachments(current.activeSessionId, current.attachments)
        }
        val restoredDraft = when {
            resolvedSessionId != null -> loadPersistedDraft(serverId, targetProfile, resolvedSessionId)
            profileChanged -> ""
            else -> current.composerDraft
        }
        val restoredAttachments = if (sameSession) current.attachments else restoreSessionAttachments(resolvedSessionId)
        _uiState.update {
            it.copy(
                activeProfileName = targetProfile,
                activeSessionId = resolvedSessionId,
                activeWorkspaceDestination = null,
                workspaceHubOpen = false,
                goneSessionRescue = null,
                composerDraft = restoredDraft,
                attachments = restoredAttachments,
            )
        }
        if (profileChanged) {
            attachSessionObservers(serverId, targetProfile)
        }
        if (!resolvedSessionId.isNullOrBlank()) {
            observeTimelineFor(SessionKey(serverId, targetProfile, resolvedSessionId))
            hydrateServerSessionHistoryIfConnected(serverId, targetProfile, resolvedSessionId)
            scheduleSmartReplyPoll(resolvedSessionId, afterTurnEnded = false)
        } else {
            clearSmartReplySuggestion()
        }
    }

    private data class EndpointCallContext(
        val serverId: String,
        val endpoint: EndpointDescriptor,
        val profile: String,
        val allowInsecureLan: Boolean,
    )

    private suspend fun activeEndpointContext(): EndpointCallContext? {
        val state = _uiState.value
        val server = state.activeServer ?: return null
        val savedEndpoints = store.database.serverDao().getEndpoints(server.serverId)
        val connectedEndpoint = (state.connectionState as? ConnectionState.Connected)?.endpoint
        if (connectedEndpoint != null) {
            val matchingSaved = savedEndpoints.firstOrNull {
                it.url.trimEnd('/').equals(connectedEndpoint.url.trimEnd('/'), ignoreCase = true)
            }
            val allowLan = matchingSaved?.allowInsecureLan
                ?: savedEndpoints.any { it.allowInsecureLan }
                ?: connectedEndpoint.url.startsWith("http://", ignoreCase = true)
            return EndpointCallContext(
                serverId = server.serverId,
                endpoint = connectedEndpoint,
                profile = state.activeProfileName,
                allowInsecureLan = allowLan,
            )
        }
        val ep = savedEndpoints.firstOrNull() ?: return null
        return EndpointCallContext(
            serverId = server.serverId,
            endpoint = EndpointDescriptor(ep.url, EndpointKind(ep.kind), ep.spkiSha256),
            profile = state.activeProfileName,
            allowInsecureLan = ep.allowInsecureLan || ep.url.startsWith("http://", ignoreCase = true),
        )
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

    fun updateDictationState(dictationState: DictationState) {
        _uiState.update { it.copy(dictationState = dictationState) }
        if (!dictationState.errorMessage.isNullOrBlank()) {
            showTransientChatBanner(dictationState.errorMessage!!)
        }
    }

    fun beginDictationDraftTracking() {
        dictationDraftMerger.begin(_uiState.value.composerDraft)
    }

    fun applyDictationPartial(partial: String) {
        val merged = dictationDraftMerger.applyPartial(partial) ?: return
        _uiState.update { it.copy(composerDraft = merged) }
    }

    fun finishDictationTranscript(finalText: String) {
        val merged = dictationDraftMerger.finish(finalText) ?: return
        val cur = _uiState.value
        _uiState.update { it.copy(composerDraft = merged) }
        val serverId = cur.activeServer?.serverId ?: LOCAL_OFFLINE_SERVER_ID
        savePersistedDraft(serverId, cur.activeProfileName, cur.activeSessionId, merged)
    }

    fun cancelDictationTranscript() {
        val restored = dictationDraftMerger.cancel() ?: return
        val cur = _uiState.value
        _uiState.update { it.copy(composerDraft = restored) }
        val serverId = cur.activeServer?.serverId ?: LOCAL_OFFLINE_SERVER_ID
        savePersistedDraft(serverId, cur.activeProfileName, cur.activeSessionId, restored)
    }

    fun updateReadAloudState(readAloudState: ReadAloudState) {
        _uiState.update { it.copy(readAloudState = readAloudState) }
    }

    /**
     * Lockscreen-gated hands-free spoken approval & clarify handler during voice calls.
     * Returns `true` if a pending foreground Lane A request consumed the spoken utterance.
     */
    fun handleSpokenVoiceTranscript(transcript: String, isDeviceLocked: Boolean): Boolean {
        val pending = _uiState.value.foregroundLaneARequests.firstOrNull() ?: return false
        if (isDeviceLocked) {
            showTransientChatBanner("Unlock your phone to approve by voice")
            return true
        }
        if (pending.kind == "clarify") {
            val clarifyChoices = runCatching {
                HermesJson.decodeFromString(
                    com.hermes.android.protocol.model.ServerRequestPayload.Clarify.serializer(),
                    pending.payloadJson,
                ).questions.firstOrNull()?.choices
            }.getOrNull() ?: runCatching {
                HermesJson.decodeFromString(
                    com.hermes.android.protocol.model.CanonicalPendingPrompt.serializer(),
                    pending.payloadJson,
                ).choices
            }.getOrNull().orEmpty()
            val matched = parseSpokenClarifyChoice(transcript, clarifyChoices)
            if (matched != null) {
                respondToLaneAClarify(pending.requestId, matched)
                showTransientChatBanner("Answered: $matched")
                return true
            }
            return false
        }
        return when (parseSpokenApproval(transcript)) {
            SpokenApprovalDecision.ALLOW_ONCE -> {
                respondToLaneAApproval(pending.requestId, "once")
                showTransientChatBanner("Approved once by voice")
                true
            }
            SpokenApprovalDecision.DENY -> {
                respondToLaneAApproval(pending.requestId, "deny")
                showTransientChatBanner("Denied by voice")
                true
            }
            SpokenApprovalDecision.AMBIGUOUS -> {
                showTransientChatBanner("Approval waiting — say \"allow once\" or \"deny\"")
                true
            }
        }
    }

    /**
     * Runs the 3-stage Connection Diagnostics stepper (`Server → Sign-in → Live`) with address-aware FixHints.
     */
    fun runConnectionDiagnostics() {
        diagnosticsJob?.cancel()
        diagnosticsJob = viewModelScope.launch {
            val ctx = activeEndpointContext()
            if (ctx == null) {
                _uiState.update {
                    it.copy(
                        connectionDiagnostics = ConnectionDiagnosticsState(
                            isRunning = false,
                            targetUrl = "",
                            steps = listOf(
                                DiagnosticStep(
                                    id = "server",
                                    title = "1. Server reachable",
                                    status = DiagnosticStepStatus.FAILED,
                                    detail = "No paired Hermes host configured",
                                    fixHint = "Open Pair Hermes Host below to scan a QR code or sign in with your host address.",
                                ),
                                DiagnosticStep(id = "auth", title = "2. Sign-in & device token", status = DiagnosticStepStatus.SKIPPED),
                                DiagnosticStep(id = "live", title = "3. Live gateway socket", status = DiagnosticStepStatus.SKIPPED),
                            ),
                        )
                    )
                }
                return@launch
            }

            val url = ctx.endpoint.url
            fun updateSteps(running: Boolean, steps: List<DiagnosticStep>) {
                _uiState.update {
                    it.copy(
                        connectionDiagnostics = ConnectionDiagnosticsState(
                            isRunning = running,
                            targetUrl = url,
                            steps = steps,
                        )
                    )
                }
            }

            // Stage 1: Server reachability
            updateSteps(
                running = true,
                steps = listOf(
                    DiagnosticStep("server", "1. Server reachable", DiagnosticStepStatus.CHECKING, "Probing $url…"),
                    DiagnosticStep("auth", "2. Sign-in & device token", DiagnosticStepStatus.PENDING),
                    DiagnosticStep("live", "3. Live gateway socket", DiagnosticStepStatus.PENDING),
                ),
            )
            val t0 = System.currentTimeMillis()
            val healthResult = runCatching { restClient.probeServerHealth(ctx.endpoint, ctx.allowInsecureLan) }
            val elapsed1 = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
            val serverCode = healthResult.getOrNull()
            if (healthResult.isFailure || serverCode == null || serverCode >= 500) {
                val err = healthResult.exceptionOrNull()?.message ?: "HTTP $serverCode"
                updateSteps(
                    running = false,
                    steps = listOf(
                        DiagnosticStep(
                            "server",
                            "1. Server reachable",
                            DiagnosticStepStatus.FAILED,
                            err,
                            fixHint = buildConnectionFixHint("server", url, err),
                        ),
                        DiagnosticStep("auth", "2. Sign-in & device token", DiagnosticStepStatus.SKIPPED),
                        DiagnosticStep("live", "3. Live gateway socket", DiagnosticStepStatus.SKIPPED),
                    ),
                )
                return@launch
            }
            val step1Passed = DiagnosticStep(
                "server",
                "1. Server reachable",
                DiagnosticStepStatus.PASSED,
                "Responded in ${elapsed1}ms (HTTP $serverCode)",
            )

            // Stage 2: Sign-in & device bearer token (mint WS ticket)
            updateSteps(
                running = true,
                steps = listOf(
                    step1Passed,
                    DiagnosticStep("auth", "2. Sign-in & device token", DiagnosticStepStatus.CHECKING, "Verifying device token…"),
                    DiagnosticStep("live", "3. Live gateway socket", DiagnosticStepStatus.PENDING),
                ),
            )
            val authResult = runCatching { restClient.mintWsTicket(ctx.serverId, ctx.endpoint, ctx.allowInsecureLan) }
            if (authResult.isFailure) {
                val err = authResult.exceptionOrNull()?.message ?: "Authentication failed"
                updateSteps(
                    running = false,
                    steps = listOf(
                        step1Passed,
                        DiagnosticStep(
                            "auth",
                            "2. Sign-in & device token",
                            DiagnosticStepStatus.FAILED,
                            err,
                            fixHint = buildConnectionFixHint("auth", url, err),
                        ),
                        DiagnosticStep("live", "3. Live gateway socket", DiagnosticStepStatus.SKIPPED),
                    ),
                )
                return@launch
            }
            val step2Passed = DiagnosticStep(
                "auth",
                "2. Sign-in & device token",
                DiagnosticStepStatus.PASSED,
                "Device credential verified",
            )

            // Stage 3: Live WebSocket gateway readiness
            updateSteps(
                running = true,
                steps = listOf(
                    step1Passed,
                    step2Passed,
                    DiagnosticStep("live", "3. Live gateway socket", DiagnosticStepStatus.CHECKING, "Checking WebSocket stream…"),
                ),
            )
            val liveConnected = _uiState.value.connectionState is ConnectionState.Connected
            if (!liveConnected) {
                retryConnection()
                delay(2_000L)
            }
            val finalState = _uiState.value.connectionState
            val step3 = if (finalState is ConnectionState.Connected) {
                DiagnosticStep(
                    "live",
                    "3. Live gateway socket",
                    DiagnosticStepStatus.PASSED,
                    "Connected via ${finalState.endpoint.kind.raw}",
                )
            } else {
                val errDetail = when (finalState) {
                    is ConnectionState.Reconnecting -> "Reconnecting (attempt ${finalState.attempt})"
                    else -> "Socket state: ${finalState::class.simpleName ?: "Disconnected"}"
                }
                DiagnosticStep(
                    "live",
                    "3. Live gateway socket",
                    DiagnosticStepStatus.FAILED,
                    errDetail,
                    fixHint = buildConnectionFixHint("live", url, errDetail),
                )
            }
            updateSteps(running = false, steps = listOf(step1Passed, step2Passed, step3))
        }
    }

    /**
     * Delivery check for an unsettled user message: re-hydrates server history to check whether the
     * prompt arrived without blindly double-sending.
     */
    fun checkUndeliveredPrompt(item: com.hermes.android.database.entity.TimelineItemEntity) {
        val subId = item.submissionId ?: return
        val cur = _uiState.value
        val serverId = cur.activeServer?.serverId ?: return
        val profile = cur.activeProfileName
        val sid = cur.activeSessionId ?: return
        viewModelScope.launch {
            showTransientChatBanner("Checking server transcript…")
            val resumed = runCatching {
                gatewayClient.resumeSession(sid, profile = profile, omitMessages = false)
            }.getOrNull()
            if (resumed != null) {
                coordinator.ingestSessionSnapshot(serverId, profile, resumed)
                val rawRows = resumed.displayMessages.ifEmpty { resumed.messages }
                val needle = item.content.trim()
                val foundOnServer = rawRows.any { row ->
                    val role = (row["role"] as? JsonPrimitive)?.contentOrNull?.lowercase()
                    val body = (row["content"] as? JsonPrimitive)?.contentOrNull?.trim()
                        ?: (row["text"] as? JsonPrimitive)?.contentOrNull?.trim()
                    role == "user" && body == needle
                }
                if (foundOnServer) {
                    store.ackOutboundAction(subId)
                    _uiState.update {
                        it.copy(outboundStatusBySubmissionId = it.outboundStatusBySubmissionId - subId)
                    }
                    showTransientChatBanner("Prompt arrived on server")
                } else {
                    _uiState.update {
                        it.copy(outboundStatusBySubmissionId = it.outboundStatusBySubmissionId + (subId to "failed"))
                    }
                    showTransientChatBanner("Not found on server yet — tap Resend or Edit")
                }
            } else {
                showTransientChatBanner("Offline — cannot verify delivery yet")
            }
        }
    }

    /** Explicitly resends an unsettled user prompt using its original idempotency key. */
    fun resendUndeliveredPrompt(item: com.hermes.android.database.entity.TimelineItemEntity) {
        val subId = item.submissionId ?: return
        val cur = _uiState.value
        val serverId = cur.activeServer?.serverId ?: return
        val profile = cur.activeProfileName
        val sid = cur.activeSessionId ?: return
        viewModelScope.launch {
            outboxMutex.withLock {
                val attachResult = runCatching {
                    ensureServerSessionAttached(
                        serverId = serverId,
                        profileName = profile,
                        localOrServerSessionId = sid,
                        titleHint = item.content.take(48),
                        forceCreateNew = LocalSessionIds.isOfflinePlaceholder(sid),
                    )
                }
                attachResult.onFailure { err ->
                    logSendFailure("resend.attach", profile, sid, err)
                }
                val targetSid = attachResult.getOrNull() ?: sid
                if (LocalSessionIds.isOfflinePlaceholder(targetSid)) {
                    val cause = attachResult.exceptionOrNull()?.message?.take(64) ?: "could not create session"
                    showTransientChatBanner("Resend failed: $cause")
                    return@withLock
                }
                val wireSid = resolveRuntimeSessionId(targetSid)
                val params = PromptSubmitParams(
                    sessionId = wireSid,
                    profile = profile,
                    text = item.content,
                    submissionId = subId,
                )
                runCatching { gatewayClient.submitPrompt(params) }
                    .onSuccess {
                        store.ackOutboundAction(subId)
                        _uiState.update {
                            it.copy(outboundStatusBySubmissionId = it.outboundStatusBySubmissionId - subId)
                        }
                        showTransientChatBanner("Prompt resent")
                    }
                    .onFailure { err ->
                        logSendFailure("resend.submit(wire=$wireSid)", profile, targetSid, err)
                        if (isPermissionDeniedError(err)) {
                            val recovered = recoverPromptAfterPermissionDenied(
                                serverId = serverId,
                                profileName = profile,
                                sessionId = targetSid,
                                params = params,
                                finalText = item.content,
                                submissionId = subId,
                                nowMs = item.createdAt,
                                allowFreshSessionFallback = true,
                            )
                            if (recovered) {
                                store.ackOutboundAction(subId)
                                _uiState.update {
                                    it.copy(outboundStatusBySubmissionId = it.outboundStatusBySubmissionId - subId)
                                }
                                showTransientChatBanner("Prompt resent")
                                return@onFailure
                            }
                        }
                        showTransientChatBanner("Resend failed: ${err.message ?: "offline"}")
                    }
            }
        }
    }

    /** Pulls an undelivered prompt back into the composer for editing and retires its failed outbox row. */
    fun editUndeliveredPrompt(item: com.hermes.android.database.entity.TimelineItemEntity) {
        val subId = item.submissionId
        viewModelScope.launch {
            if (subId != null) {
                store.markOutboundActionFailed(subId)
            }
            _uiState.update { cur ->
                val merged = if (cur.composerDraft.isBlank()) item.content else "${item.content}\n${cur.composerDraft}"
                cur.copy(
                    composerDraft = merged,
                    outboundStatusBySubmissionId = if (subId != null) cur.outboundStatusBySubmissionId - subId else cur.outboundStatusBySubmissionId,
                )
            }
            val cur = _uiState.value
            val serverId = cur.activeServer?.serverId ?: LOCAL_OFFLINE_SERVER_ID
            savePersistedDraft(serverId, cur.activeProfileName, cur.activeSessionId, cur.composerDraft)
        }
    }

    fun updateVoiceState(voiceState: VoiceSessionState) {
        val wasActive = _uiState.value.voiceState.isActive
        _uiState.update { current ->
            val justEndedOrErrored = (current.voiceState.isActive && !voiceState.isActive) ||
                voiceState.phase == VoicePhase.ERROR
            val nextDock = when {
                voiceState.isActive && current.dockState == LiveDockState.TEXT_COMPOSER -> LiveDockState.FULL_VOICE_STAGE
                justEndedOrErrored && current.dockState != LiveDockState.TEXT_COMPOSER -> LiveDockState.TEXT_COMPOSER
                else -> current.dockState
            }
            val nextBanner = when {
                voiceState.isActive -> null
                !voiceState.errorMessage.isNullOrBlank() -> voiceState.errorMessage
                else -> current.voiceDisconnectedBanner
            }
            current.copy(
                voiceState = voiceState,
                dockState = nextDock,
                voiceDisconnectedBanner = nextBanner,
            )
        }
        if (wasActive && !voiceState.isActive) {
            val st = _uiState.value
            val serverId = st.activeServer?.serverId
            val sid = st.activeSessionId
            if (serverId != null && !sid.isNullOrBlank()) {
                hydrateServerSessionHistoryIfConnected(serverId, st.activeProfileName, sid)
            }
            refreshRecentSessionsForActiveProfile()
        }
    }

    /**
     * Prepares chat UI state for a brand-new voice call so the Voice Stage and underlying chat
     * do not inherit or resume the previously open text session.
     */
    fun prepareForNewVoiceCall(profileName: String) {
        if (profileName == _uiState.value.activeProfileName) {
            createNewChat()
        }
    }

    /**
     * Registers a freshly created or re-attached voice session synchronously for event routing
     * and attaches it to the active chat UI when it belongs to the active profile.
     */
    fun onVoiceSessionAttached(
        profileName: String,
        runtimeSessionId: String,
        storedSessionId: String,
    ) {
        val canonicalStoredId = storedSessionId.ifBlank { runtimeSessionId }
        if (canonicalStoredId.isBlank()) return
        recordSessionIdAlias(canonicalStoredId, runtimeSessionId)
        sessionProfileIndex[canonicalStoredId] = profileName
        subscribedServerSessions
            .computeIfAbsent(profileName) { ConcurrentHashMap.newKeySet() }
            .add(canonicalStoredId)

        viewModelScope.launch {
            val current = _uiState.value
            val serverId = current.activeServer?.serverId ?: return@launch
            val existing = runCatching {
                store.database.sessionDao().getSession(serverId, profileName, canonicalStoredId)
            }.getOrNull()
            if (existing == null) {
                val now = System.currentTimeMillis()
                runCatching {
                    store.upsertSession(
                        SessionEntity(
                            serverId = serverId,
                            profileName = profileName,
                            sessionId = canonicalStoredId,
                            storedSessionId = canonicalStoredId,
                            title = "Voice Chat",
                            startedAt = now,
                            lastActiveAt = now,
                        )
                    )
                }
            }
            val latest = _uiState.value
            if (profileName == latest.activeProfileName &&
                (latest.activeSessionId == null || inEphemeralNewChat)
            ) {
                inEphemeralNewChat = false
                pendingHydratingSessionId = canonicalStoredId
                _uiState.update { cur ->
                    cur.copy(
                        activeSessionId = canonicalStoredId,
                        goneSessionRescue = null,
                    )
                }
                observeTimelineFor(SessionKey(serverId, profileName, canonicalStoredId))
            }
        }
    }

    fun dismissVoiceDisconnectedBanner() {
        _uiState.update { it.copy(voiceDisconnectedBanner = null) }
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

    suspend fun loginWithPassword(
        endpointUrl: String,
        username: String,
        password: String,
        deviceName: String,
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
        )
        val outcome = restClient.loginWithPassword(
            endpoint = descriptor,
            username = username.trim(),
            password = password,
            deviceName = deviceName.trim().ifBlank { "Android Device" },
            appVersion = "2.2",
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

    fun setSmartStartEnabled(enabled: Boolean) {
        _uiState.update { it.copy(smartStartEnabled = enabled) }
        viewModelScope.launch { settingsRepository.setSmartStartEnabled(enabled) }
    }

    fun setSmartStartInstruction(instruction: String) {
        _uiState.update { it.copy(smartStartInstruction = instruction) }
        viewModelScope.launch { settingsRepository.setSmartStartInstruction(instruction) }
    }

    fun setShortAnswersEnabled(enabled: Boolean) {
        _uiState.update { it.copy(shortAnswersEnabled = enabled) }
        viewModelScope.launch { settingsRepository.setShortAnswersEnabled(enabled) }
    }

    fun updateReadingPreferences(preferences: com.hermes.android.ui.theme.ReadingPreferences) {
        val normalized = preferences.normalized()
        _uiState.update { it.copy(readingPreferences = normalized) }
        viewModelScope.launch { settingsRepository.setReadingPreferences(normalized) }
    }

    fun resetReadingPreferences() {
        updateReadingPreferences(com.hermes.android.ui.theme.ReadingPreferences.DEFAULT)
    }

    fun saveCustomTheme(theme: com.hermes.android.ui.theme.CustomTheme) {
        val current = _uiState.value.customThemes.filterNot { it.id == theme.id }
        val updated = current + theme
        _uiState.update { it.copy(customThemes = updated, activeSkin = theme.toSkinPayload()) }
        viewModelScope.launch {
            settingsRepository.setCustomThemes(updated)
            settingsRepository.setPreviewSkinName(theme.id)
        }
    }

    fun deleteCustomTheme(themeId: String) {
        val updated = _uiState.value.customThemes.filterNot { it.id == themeId }
        val wasActive = _uiState.value.activeSkin.name == themeId
        _uiState.update { cur ->
            cur.copy(
                customThemes = updated,
                activeSkin = if (wasActive) com.hermes.android.ui.theme.BuiltinSkins.nous else cur.activeSkin,
            )
        }
        viewModelScope.launch {
            settingsRepository.setCustomThemes(updated)
            if (wasActive) {
                settingsRepository.setPreviewSkinName(com.hermes.android.ui.theme.BuiltinSkins.nous.name)
            }
        }
    }

    fun refreshConnectedWatches(context: android.content.Context) {
        if (!com.hermes.android.wear.FlavorWearBridge.IS_SUPPORTED) return
        _uiState.update { cur ->
            cur.copy(
                parity = cur.parity.copy(
                    wearCompanion = cur.parity.wearCompanion.copy(
                        isScanning = true,
                        errorMessage = null,
                    )
                )
            )
        }
        viewModelScope.launch {
            val watches = com.hermes.android.wear.FlavorWearBridge.discoverWatches(context)
            _uiState.update { cur ->
                cur.copy(
                    parity = cur.parity.copy(
                        wearCompanion = cur.parity.wearCompanion.copy(
                            connectedWatches = watches,
                            isScanning = false,
                        )
                    )
                )
            }
        }
    }

    fun sendWatchPairHandoff(
        context: android.content.Context,
        nodeId: String,
        watchName: String,
        optionalPairCode: String? = null,
    ) {
        if (!com.hermes.android.wear.FlavorWearBridge.IS_SUPPORTED) return
        if (_uiState.value.parity.wearCompanion.isSending) return

        _uiState.update { cur ->
            cur.copy(
                parity = cur.parity.copy(
                    wearCompanion = cur.parity.wearCompanion.copy(
                        isSending = true,
                        statusMessage = null,
                        errorMessage = null,
                    )
                )
            )
        }

        viewModelScope.launch {
            try {
                val server = _uiState.value.activeServer
                    ?: store.database.serverDao().getActiveServer()
                    ?: store.database.serverDao().listServers().firstOrNull()
                if (server == null) {
                    _uiState.update { cur ->
                        cur.copy(
                            parity = cur.parity.copy(
                                wearCompanion = cur.parity.wearCompanion.copy(
                                    isSending = false,
                                    errorMessage = "Pair a Hermes host on your phone first.",
                                )
                            )
                        )
                    }
                    return@launch
                }

                val epEntities = store.database.serverDao().getEndpoints(server.serverId)
                if (epEntities.isEmpty()) {
                    _uiState.update { cur ->
                        cur.copy(
                            parity = cur.parity.copy(
                                wearCompanion = cur.parity.wearCompanion.copy(
                                    isSending = false,
                                    errorMessage = "No endpoints configured for ${server.serverName}.",
                                )
                            )
                        )
                    }
                    return@launch
                }

                val endpoints = epEntities.map {
                    EndpointDescriptor(
                        url = it.url,
                        kind = EndpointKind(it.kind),
                        spkiSha256 = it.spkiSha256,
                    )
                }
                val allowInsecureLan = epEntities.any { it.allowInsecureLan }

                // Best-effort publish of non-secret host metadata hint via DataClient.
                val primaryEp = endpoints.first()
                runCatching {
                    com.hermes.android.wear.FlavorWearBridge.publishNonSecretHostHint(
                        context = context,
                        hint = com.hermes.android.security.wear.WearHostHintPayload(
                            serverId = server.serverId,
                            serverName = server.serverName,
                            primaryUrl = primaryEp.url,
                            spkiSha256 = primaryEp.spkiSha256,
                            allowInsecureLan = allowInsecureLan,
                            updatedAtEpochMs = System.currentTimeMillis(),
                        ),
                    )
                }

                val transportCfg = serverTransportAuthStore?.getConfigForServer(server.serverId)
                val transportSummary = serverTransportAuthStore?.summaryFor(server.serverId)
                val handedOffTransport = if (transportCfg != null && (transportCfg.hasCloudflareAccess || transportCfg.hasClientCert)) {
                    val certB64 = transportCfg.clientCertPkcs12Bytes
                        ?.takeIf { it.isNotEmpty() }
                        ?.let { Base64.getEncoder().encodeToString(it) }
                    com.hermes.android.security.wear.WearHandedOffTransportAuth(
                        cfAccessClientId = transportCfg.cfAccessClientId,
                        cfAccessClientSecret = transportCfg.cfAccessClientSecret,
                        clientCertPkcs12Base64 = certB64,
                        clientCertPassphrase = transportCfg.clientCertPassphrase,
                        clientCertLabel = transportSummary?.clientCertLabel?.takeIf { it.isNotBlank() },
                    )
                } else {
                    null
                }

                val cleanedPairCode = optionalPairCode?.trim()?.takeIf { it.isNotEmpty() }
                val payload = if (cleanedPairCode != null) {
                    com.hermes.android.security.wear.WearPairHandoffPayload(
                        handoffId = "hoff-${UUID.randomUUID()}",
                        issuedAtEpochMs = System.currentTimeMillis(),
                        mode = com.hermes.android.security.wear.WearHandoffMode.PAIR_CODE_REDEEM,
                        serverId = server.serverId,
                        serverName = server.serverName,
                        endpoints = endpoints,
                        allowInsecureLan = allowInsecureLan,
                        pairCode = cleanedPairCode,
                        transportAuth = handedOffTransport,
                    )
                } else {
                    val cred = credentialStore.getCredential(server.serverId)
                    if (cred == null || cred.bearerToken.isBlank()) {
                        _uiState.update { cur ->
                            cur.copy(
                                parity = cur.parity.copy(
                                    wearCompanion = cur.parity.wearCompanion.copy(
                                        isSending = false,
                                        errorMessage = "Active host credential is unavailable in Keystore.",
                                    )
                                )
                            )
                        }
                        return@launch
                    }
                    com.hermes.android.security.wear.WearPairHandoffPayload(
                        handoffId = "hoff-${UUID.randomUUID()}",
                        issuedAtEpochMs = System.currentTimeMillis(),
                        mode = com.hermes.android.security.wear.WearHandoffMode.CREDENTIAL_CLONE,
                        serverId = server.serverId,
                        serverName = server.serverName,
                        endpoints = endpoints,
                        allowInsecureLan = allowInsecureLan,
                        credential = com.hermes.android.security.wear.WearHandedOffCredential(
                            deviceId = cred.deviceId,
                            bearerToken = cred.bearerToken,
                            profileScope = cred.profileScope,
                            defaultProfile = cred.defaultProfile,
                            refreshToken = cred.refreshToken,
                            accessTokenExpiresAtMs = cred.accessTokenExpiresAtMs,
                            authProvider = cred.authProvider,
                        ),
                        transportAuth = handedOffTransport,
                    )
                }

                val outcome = com.hermes.android.wear.FlavorWearBridge.sendPairHandoff(
                    context = context,
                    nodeId = nodeId,
                    watchName = watchName,
                    payload = payload,
                )
                val (statusMsg, errMsg) = when (outcome) {
                    is com.hermes.android.wear.WearHandoffOutcome.Acked ->
                        "Paired with ${outcome.watchName}" to null
                    is com.hermes.android.wear.WearHandoffOutcome.SentPendingAck ->
                        "Sent to ${outcome.watchName} — check your watch screen" to null
                    is com.hermes.android.wear.WearHandoffOutcome.Rejected ->
                        null to "Watch declined handoff: ${outcome.reason}"
                    is com.hermes.android.wear.WearHandoffOutcome.Failure ->
                        null to outcome.message
                }
                _uiState.update { cur ->
                    cur.copy(
                        parity = cur.parity.copy(
                            wearCompanion = cur.parity.wearCompanion.copy(
                                isSending = false,
                                statusMessage = statusMsg,
                                errorMessage = errMsg,
                            )
                        )
                    )
                }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (t: Throwable) {
                val safe = com.hermes.android.protocol.security.SecretRedactor.redact(
                    t.message ?: "Failed to send watch handoff."
                )
                _uiState.update { cur ->
                    cur.copy(
                        parity = cur.parity.copy(
                            wearCompanion = cur.parity.wearCompanion.copy(
                                isSending = false,
                                errorMessage = safe,
                            )
                        )
                    )
                }
            }
        }
    }

    fun setSmartRepliesEnabled(enabled: Boolean) {
        _uiState.update { cur ->
            cur.copy(
                smartRepliesEnabled = enabled,
                smartReplySuggestion = if (enabled) cur.smartReplySuggestion else null,
            )
        }
        viewModelScope.launch { settingsRepository.setSmartRepliesEnabled(enabled) }
        if (!enabled) {
            smartReplyPollJob?.cancel()
            smartReplyPollJob = null
        } else {
            refreshSmartRepliesPluginStatus()
            _uiState.value.activeSessionId?.takeIf { !LocalSessionIds.isOfflinePlaceholder(it) }?.let { sid ->
                scheduleSmartReplyPoll(sid, afterTurnEnded = false)
            }
        }
    }

    // ── Interactive Agent Cards (A2UI) & Gateway Vault (Saved Logins) ────────

    private val vaultRefreshGeneration = java.util.concurrent.atomic.AtomicLong(0L)

    fun setInteractiveCardsEnabled(enabled: Boolean) {
        _uiState.update { it.copy(interactiveCardsEnabled = enabled) }
        viewModelScope.launch { settingsRepository.setInteractiveCardsEnabled(enabled) }
    }

    /**
     * Handles an interactive tap on an A2UI card (either a timeline `phone_show_ui` screen or a
     * standalone gateway plugin card). Locks the card immediately to prevent double submission
     * and dispatches the structured tap response into the active session.
     */
    fun submitAgentScreenAction(
        toolCallId: String,
        surfaceId: String,
        payload: kotlinx.serialization.json.JsonObject,
        gatewayRequestId: String? = null,
    ) {
        if (toolCallId in _uiState.value.answeredAgentScreenCallIds) return
        _uiState.update { cur ->
            cur.copy(
                answeredAgentScreenCallIds = cur.answeredAgentScreenCallIds + toolCallId,
                gatewayPluginCards = if (gatewayRequestId != null) {
                    cur.gatewayPluginCards.filterNot { it.requestId == gatewayRequestId }
                } else {
                    cur.gatewayPluginCards
                },
            )
        }
        val tapText = com.hermes.android.protocol.model.formatAgentScreenTapMessage(payload)
        updateComposerDraft(tapText)
        sendCurrentDraft(queued = false)
    }

    fun clearVaultError() {
        _uiState.update { cur ->
            cur.copy(vault = cur.vault.copy(errorMessage = null, statusMessage = null))
        }
    }

    fun clearVaultState() {
        vaultRefreshGeneration.incrementAndGet()
        _uiState.update { cur -> cur.copy(vault = VaultUiState()) }
    }

    fun refreshVaultLogins() {
        val state = _uiState.value
        val serverId = state.activeServer?.serverId ?: return
        val profile = state.activeProfileName
        if (state.connectionState !is ConnectionState.Connected) {
            _uiState.update { cur ->
                cur.copy(
                    vault = cur.vault.copy(
                        isLoading = false,
                        boundServerId = serverId,
                        boundProfileName = profile,
                    ),
                )
            }
            return
        }
        val gen = vaultRefreshGeneration.incrementAndGet()
        _uiState.update { cur ->
            val switched = cur.vault.boundServerId != serverId || cur.vault.boundProfileName != profile
            cur.copy(
                vault = cur.vault.copy(
                    logins = if (switched) emptyList() else cur.vault.logins,
                    isLoading = true,
                    errorMessage = null,
                    boundServerId = serverId,
                    boundProfileName = profile,
                ),
            )
        }
        viewModelScope.launch {
            val result = runCatching {
                gatewayClient.listVaultLogins(
                    expectedServerId = serverId,
                    profile = profile,
                )
            }
            if (vaultRefreshGeneration.get() != gen) return@launch
            if (_uiState.value.activeServer?.serverId != serverId || _uiState.value.activeProfileName != profile) {
                return@launch
            }
            result.fold(
                onSuccess = { logins ->
                    _uiState.update { cur ->
                        cur.copy(
                            vault = cur.vault.copy(
                                logins = logins,
                                isLoading = false,
                                errorMessage = null,
                                boundServerId = serverId,
                                boundProfileName = profile,
                            ),
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update { cur ->
                        cur.copy(
                            vault = cur.vault.copy(
                                isLoading = false,
                                errorMessage = err.message?.takeIf { it.isNotBlank() }
                                    ?: "Could not load saved logins from the gateway.",
                            ),
                        )
                    }
                },
            )
        }
    }

    fun addVaultLogin(
        origin: String,
        label: String,
        identifierType: com.hermes.android.protocol.model.LoginIdentifier,
        identifier: String,
        password: String,
        otpSecret: String?,
        onSuccess: () -> Unit = {},
    ) {
        val state = _uiState.value
        val serverId = state.activeServer?.serverId ?: return
        val profile = state.activeProfileName
        if (state.vault.isSaving) return
        _uiState.update { cur ->
            cur.copy(vault = cur.vault.copy(isSaving = true, errorMessage = null, statusMessage = null))
        }
        viewModelScope.launch {
            val result = runCatching {
                gatewayClient.addVaultLogin(
                    expectedServerId = serverId,
                    profile = profile,
                    label = label,
                    origin = origin,
                    identifierType = identifierType,
                    identifier = identifier,
                    password = password,
                    otpSecret = otpSecret,
                )
            }
            if (_uiState.value.activeServer?.serverId != serverId || _uiState.value.activeProfileName != profile) {
                _uiState.update { cur -> cur.copy(vault = cur.vault.copy(isSaving = false)) }
                return@launch
            }
            result.fold(
                onSuccess = {
                    _uiState.update { cur ->
                        cur.copy(
                            vault = cur.vault.copy(
                                isSaving = false,
                                errorMessage = null,
                                statusMessage = "Saved login for $label.",
                            ),
                        )
                    }
                    onSuccess()
                    refreshVaultLogins()
                },
                onFailure = { err ->
                    _uiState.update { cur ->
                        cur.copy(
                            vault = cur.vault.copy(
                                isSaving = false,
                                errorMessage = err.message?.takeIf { it.isNotBlank() }
                                    ?: "Could not save login to the gateway vault.",
                            ),
                        )
                    }
                },
            )
        }
    }

    fun removeVaultLogin(login: com.hermes.android.protocol.model.VaultLogin) {
        if (!login.removable) return
        val state = _uiState.value
        val serverId = state.activeServer?.serverId ?: return
        val profile = state.activeProfileName
        if (state.vault.removingId != null) return
        // Bump generation so any in-flight list refresh cannot resurrect the login we are removing.
        vaultRefreshGeneration.incrementAndGet()
        _uiState.update { cur ->
            cur.copy(vault = cur.vault.copy(removingId = login.id, errorMessage = null, statusMessage = null))
        }
        viewModelScope.launch {
            val result = runCatching {
                gatewayClient.removeVaultLogin(
                    expectedServerId = serverId,
                    profile = profile,
                    id = login.id,
                )
            }
            if (_uiState.value.activeServer?.serverId != serverId || _uiState.value.activeProfileName != profile) {
                _uiState.update { cur -> cur.copy(vault = cur.vault.copy(removingId = null)) }
                return@launch
            }
            result.fold(
                onSuccess = {
                    _uiState.update { cur ->
                        cur.copy(
                            vault = cur.vault.copy(
                                logins = cur.vault.logins.filterNot { it.id == login.id },
                                removingId = null,
                                statusMessage = "Removed ${login.label}.",
                            ),
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update { cur ->
                        cur.copy(
                            vault = cur.vault.copy(
                                removingId = null,
                                errorMessage = err.message?.takeIf { it.isNotBlank() }
                                    ?: "Could not remove saved login.",
                            ),
                        )
                    }
                },
            )
        }
    }

    fun useSmartReply() {
        val suggestion = _uiState.value.smartReplySuggestion ?: return
        dismissedSmartReplies[suggestion.sessionId] = suggestion.text
        _uiState.update { it.copy(smartReplySuggestion = null) }
        updateComposerDraft(suggestion.text)
        dismissSmartReplyOnGateway(suggestion.sessionId)
    }

    fun dismissSmartReply() {
        val suggestion = _uiState.value.smartReplySuggestion ?: return
        dismissedSmartReplies[suggestion.sessionId] = suggestion.text
        _uiState.update { it.copy(smartReplySuggestion = null) }
        dismissSmartReplyOnGateway(suggestion.sessionId)
    }

    private fun clearSmartReplySuggestion() {
        smartReplyPollJob?.cancel()
        smartReplyPollJob = null
        if (_uiState.value.smartReplySuggestion != null) {
            _uiState.update { it.copy(smartReplySuggestion = null) }
        }
    }

    private fun dismissSmartReplyOnGateway(sessionId: String) {
        if (LocalSessionIds.isOfflinePlaceholder(sessionId)) return
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            runCatching {
                restClient.dismissNextPromptSuggestion(
                    serverId = ctx.serverId,
                    endpoint = ctx.endpoint,
                    sessionId = sessionId,
                    profile = ctx.profile,
                    allowInsecureLan = ctx.allowInsecureLan,
                )
            }
        }
    }

    private fun scheduleSmartReplyPoll(sessionId: String, afterTurnEnded: Boolean) {
        smartReplyPollJob?.cancel()
        _uiState.update { cur ->
            if (cur.smartReplySuggestion?.sessionId == sessionId && cur.smartRepliesEnabled && !afterTurnEnded) {
                cur
            } else {
                cur.copy(smartReplySuggestion = null)
            }
        }
        val state = _uiState.value
        if (!state.smartRepliesEnabled || LocalSessionIds.isOfflinePlaceholder(sessionId)) return
        if (state.connectionState !is ConnectionState.Connected) return

        smartReplyPollJob = viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            val cacheKey = "${ctx.serverId}:${ctx.profile}"
            val nowMs = System.currentTimeMillis()
            val cached = nextPromptPluginCache[cacheKey]
            val pluginAvailable = if (cached != null && nowMs - cached.second < if (cached.first) 300_000L else 30_000L) {
                cached.first
            } else {
                val installed = runCatching {
                    val hub = restClient.getPluginsHub(ctx.serverId, ctx.endpoint, ctx.profile, ctx.allowInsecureLan)
                    (hub.plugins + hub.agentPlugins + hub.orphanDashboardPlugins)
                        .any { it.name.equals(HermesRestClient.NEXT_PROMPT_PLUGIN_NAME, ignoreCase = true) && it.enabled != false }
                }.getOrDefault(false)
                nextPromptPluginCache[cacheKey] = installed to nowMs
                installed
            }
            if (!pluginAvailable) {
                _uiState.update {
                    if (it.smartRepliesPluginStatus == SmartRepliesPluginStatus.UNKNOWN) {
                        it.copy(smartRepliesPluginStatus = SmartRepliesPluginStatus.NOT_INSTALLED)
                    } else it
                }
                return@launch
            }

            val waits = if (afterTurnEnded) {
                if (!NotificationActionRegistry.isAppInForeground) return@launch
                listOf(1_000L, 2_000L, 4_000L, 8_000L, 15_000L)
            } else {
                listOf(0L)
            }
            for (waitMs in waits) {
                if (waitMs > 0L) delay(waitMs)
                val cur = _uiState.value
                if (!cur.smartRepliesEnabled ||
                    cur.activeSessionId != sessionId ||
                    cur.activeProfileName != ctx.profile ||
                    cur.activeServer?.serverId != ctx.serverId ||
                    cur.isGenerating
                ) {
                    return@launch
                }
                val outcome = runCatching {
                    restClient.getNextPromptSuggestion(
                        serverId = ctx.serverId,
                        endpoint = ctx.endpoint,
                        sessionId = sessionId,
                        profile = ctx.profile,
                        allowInsecureLan = ctx.allowInsecureLan,
                    )
                }
                val err = outcome.exceptionOrNull()
                if (err is RestApiException && err.statusCode == 404) {
                    nextPromptPluginCache[cacheKey] = false to System.currentTimeMillis()
                    _uiState.update {
                        it.copy(
                            smartRepliesPluginStatus = SmartRepliesPluginStatus.NEEDS_RESTART,
                            smartRepliesStatusNote = "Next Prompt plugin is installed; restart Hermes gateway to activate its route.",
                        )
                    }
                    return@launch
                }
                val resp = outcome.getOrNull() ?: continue
                val text = resp.suggestion?.text?.trim().orEmpty()
                if (text.isNotEmpty()) {
                    if (dismissedSmartReplies[sessionId] == text) {
                        return@launch
                    }
                    _uiState.update { st ->
                        if (st.smartRepliesEnabled &&
                            st.activeSessionId == sessionId &&
                            st.activeProfileName == ctx.profile &&
                            st.activeServer?.serverId == ctx.serverId &&
                            !st.isGenerating
                        ) {
                            st.copy(
                                smartReplySuggestion = SmartReplySuggestion(sessionId = sessionId, text = text),
                                smartRepliesPluginStatus = SmartRepliesPluginStatus.READY,
                            )
                        } else st
                    }
                    return@launch
                }
                if (resp.error != null) return@launch
            }
        }
    }

    fun refreshSmartRepliesPluginStatus() {
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            val cacheKey = "${ctx.serverId}:${ctx.profile}"
            val listed = runCatching {
                val hub = restClient.getPluginsHub(ctx.serverId, ctx.endpoint, ctx.profile, ctx.allowInsecureLan)
                (hub.plugins + hub.agentPlugins + hub.orphanDashboardPlugins)
                    .any { it.name.equals(HermesRestClient.NEXT_PROMPT_PLUGIN_NAME, ignoreCase = true) && it.enabled != false }
            }.getOrNull()
            if (listed == null) {
                _uiState.update {
                    it.copy(
                        smartRepliesPluginStatus = SmartRepliesPluginStatus.UNKNOWN,
                        smartRepliesStatusNote = null,
                    )
                }
                return@launch
            }
            if (!listed) {
                nextPromptPluginCache[cacheKey] = false to System.currentTimeMillis()
                _uiState.update {
                    it.copy(
                        smartRepliesPluginStatus = SmartRepliesPluginStatus.NOT_INSTALLED,
                        smartRepliesStatusNote = "Requires the community Next Prompt plugin on your Hermes host.",
                    )
                }
                return@launch
            }
            val probeOutcome = runCatching {
                restClient.getNextPromptSuggestion(ctx.serverId, ctx.endpoint, "", ctx.profile, ctx.allowInsecureLan)
            }
            val probeErr = probeOutcome.exceptionOrNull()
            when {
                probeOutcome.isSuccess -> {
                    nextPromptPluginCache[cacheKey] = true to System.currentTimeMillis()
                    _uiState.update {
                        it.copy(
                            smartRepliesPluginStatus = SmartRepliesPluginStatus.READY,
                            smartRepliesStatusNote = "Next Prompt plugin active on this host.",
                        )
                    }
                }
                probeErr is RestApiException && probeErr.statusCode == 404 -> {
                    nextPromptPluginCache[cacheKey] = false to System.currentTimeMillis()
                    _uiState.update {
                        it.copy(
                            smartRepliesPluginStatus = SmartRepliesPluginStatus.NEEDS_RESTART,
                            smartRepliesStatusNote = "Plugin installed — restart Hermes gateway to activate Smart Replies.",
                        )
                    }
                }
                else -> {
                    _uiState.update {
                        it.copy(
                            smartRepliesPluginStatus = SmartRepliesPluginStatus.UNKNOWN,
                            smartRepliesStatusNote = "Could not verify Smart Replies route: ${probeErr?.message.orEmpty().take(80)}",
                        )
                    }
                }
            }
        }
    }

    fun installSmartRepliesPlugin() {
        if (!smartRepliesInstallInFlight.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                val ctx = activeEndpointContext() ?: return@launch
                _uiState.update {
                    it.copy(
                        smartRepliesPluginStatus = SmartRepliesPluginStatus.INSTALLING,
                        smartRepliesStatusNote = "Installing Next Prompt plugin on Hermes host…",
                    )
                }
                val toggled = runCatching {
                    val reply = gatewayClient.managePlugin(
                        com.hermes.android.protocol.model.PluginsManageParams(
                            action = "toggle",
                            name = HermesRestClient.NEXT_PROMPT_PLUGIN_NAME,
                            enable = true,
                            profile = ctx.profile,
                        )
                    )
                    ((reply as? JsonObject)?.get("ok") as? JsonPrimitive)?.booleanOrNull == true
                }.getOrDefault(false)

                val installedOk = toggled && runCatching {
                    restClient.rescanDashboardPlugins(ctx.serverId, ctx.endpoint, ctx.profile, ctx.allowInsecureLan)
                    val hub = restClient.getPluginsHub(ctx.serverId, ctx.endpoint, ctx.profile, ctx.allowInsecureLan)
                    (hub.plugins + hub.agentPlugins + hub.orphanDashboardPlugins)
                        .any { it.name.equals(HermesRestClient.NEXT_PROMPT_PLUGIN_NAME, ignoreCase = true) && it.enabled != false }
                }.getOrDefault(false)

                if (!installedOk) {
                    val installResult = runCatching {
                        val reply = gatewayClient.managePlugin(
                            com.hermes.android.protocol.model.PluginsManageParams(
                                action = "install",
                                identifier = HermesRestClient.NEXT_PROMPT_PLUGIN_REPO,
                                ref = HermesRestClient.NEXT_PROMPT_PLUGIN_REF,
                                enable = true,
                                profile = ctx.profile,
                            )
                        )
                        val replyObj = reply as? JsonObject
                        val okFlag = (replyObj?.get("ok") as? JsonPrimitive)?.booleanOrNull
                        if (okFlag == false) {
                            val detail = (replyObj["error"] as? JsonPrimitive)?.contentOrNull
                                ?: (replyObj["message"] as? JsonPrimitive)?.contentOrNull
                                ?: "host rejected plugin install"
                            throw IllegalStateException(detail)
                        }
                        restClient.rescanDashboardPlugins(ctx.serverId, ctx.endpoint, ctx.profile, ctx.allowInsecureLan)
                    }
                    if (installResult.isFailure) {
                        _uiState.update {
                            it.copy(
                                smartRepliesPluginStatus = SmartRepliesPluginStatus.NOT_INSTALLED,
                                smartRepliesStatusNote = "Install failed: ${installResult.exceptionOrNull()?.message.orEmpty().take(90)}",
                            )
                        }
                        return@launch
                    }
                }
                nextPromptPluginCache.clear()
                refreshSmartRepliesPluginStatus()
            } finally {
                smartRepliesInstallInFlight.set(false)
            }
        }
    }

    fun clearRoamingMessage() {
        _uiState.update { it.copy(roamingMessage = null) }
    }

    fun previewSkin(skin: SkinPayload) {
        _uiState.update { it.copy(activeSkin = skin) }
        viewModelScope.launch {
            settingsRepository.setPreviewSkinName(skin.name)
        }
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
                refreshToken = response.refreshToken,
                accessTokenExpiresAtMs = response.accessTokenExpiresAtMs,
                authProvider = response.authProvider,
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
        coordinator.markServerPaired(response.serverId)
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
            .onSuccess { list ->
                coordinator.ingestProfilesList(serverId, list)
                // Warm bot avatar cache in the background for profiles reporting a custom avatar.
                val missingAvatars = list.profiles
                    .filter { it.hasAvatar && it.name !in _uiState.value.parity.botAvatarCache }
                    .take(12)
                if (missingAvatars.isNotEmpty()) {
                    viewModelScope.launch {
                        for (row in missingAvatars) {
                            val asset = runCatching {
                                gatewayClient.getProfileAsset(name = row.name, asset = "avatar", profile = row.name)
                            }.getOrNull()?.data?.takeIf { it.isNotBlank() }
                            if (asset != null) {
                                _uiState.update { cur ->
                                    cur.copy(
                                        parity = cur.parity.copy(
                                            botAvatarCache = cur.parity.botAvatarCache + (row.name to asset)
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }

        outboxMutex.withLock {
            val queued = store.database.outboundActionDao().listPendingForServer(serverId)
            val resolvedLocalSessions = mutableMapOf<Pair<String, String>, String>()
            for (action in queued) {
                if (action.actionType != "prompt.submit") continue
                if (action.attemptCount >= MAX_OUTBOX_ATTEMPTS) {
                    store.markOutboundActionFailed(action.idempotencyKey)
                    continue
                }
                val params = runCatching {
                    HermesJson.decodeFromString(PromptSubmitParams.serializer(), action.payloadJson)
                }.getOrNull()
                if (params == null) {
                    store.markOutboundActionFailed(action.idempotencyKey)
                    continue
                }
                store.markOutboundActionInFlight(action.idempotencyKey)
                val targetSid = if (LocalSessionIds.isOfflinePlaceholder(params.sessionId)) {
                    val mapKey = action.profileName to params.sessionId
                    resolvedLocalSessions[mapKey] ?: runCatching {
                        ensureServerSessionAttached(
                            serverId = serverId,
                            profileName = action.profileName,
                            localOrServerSessionId = params.sessionId,
                            titleHint = params.text.take(48),
                            forceCreateNew = true,
                        )
                    }.getOrNull()?.also { freshSid ->
                        resolvedLocalSessions[mapKey] = freshSid
                        if (_uiState.value.activeSessionId == params.sessionId) {
                            _uiState.update { it.copy(activeSessionId = freshSid) }
                            observeTimelineFor(SessionKey(serverId, action.profileName, freshSid))
                        }
                    }
                } else {
                    runCatching {
                        ensureServerSessionAttached(
                            serverId = serverId,
                            profileName = action.profileName,
                            localOrServerSessionId = params.sessionId,
                            titleHint = params.text.take(48),
                            forceCreateNew = false,
                        )
                    }.getOrNull()
                }

                if (targetSid == null) {
                    val nextStatus = if (action.attemptCount + 1 >= MAX_OUTBOX_ATTEMPTS) "failed" else "queued"
                    store.database.outboundActionDao().updateStatus(
                        idempotencyKey = action.idempotencyKey,
                        status = nextStatus,
                        attemptIncrement = 0,
                        attemptAt = System.currentTimeMillis(),
                    )
                    continue
                }

                if (targetSid != params.sessionId) {
                    store.commitUserMessage(
                        key = SessionKey(serverId, action.profileName, targetSid),
                        itemId = "user:${action.idempotencyKey}",
                        content = params.text,
                        submissionId = params.submissionId,
                        nowMs = action.createdAt,
                    )
                }

                runCatching {
                    gatewayClient.submitPrompt(
                        params.copy(
                            sessionId = resolveRuntimeSessionId(targetSid),
                            clarifyBatch = if (gatewayClient.backendClarifyBatch) true else null,
                        )
                    )
                }
                    .onSuccess {
                        store.ackOutboundAction(action.idempotencyKey)
                        failedPendingBySession[targetSid]?.remove(action.idempotencyKey)
                        if (_uiState.value.activeSessionId == targetSid) {
                            _uiState.update { cur ->
                                cur.copy(
                                    outboundStatusBySubmissionId = cur.outboundStatusBySubmissionId - action.idempotencyKey,
                                )
                            }
                        }
                    }
                    .onFailure { err ->
                        if (isPermissionDeniedError(err)) {
                            val recovered = recoverPromptAfterPermissionDenied(
                                serverId = serverId,
                                profileName = action.profileName,
                                sessionId = targetSid,
                                params = params,
                                finalText = params.text,
                                submissionId = action.idempotencyKey,
                                nowMs = action.createdAt,
                                allowFreshSessionFallback = true,
                            )
                            if (recovered) {
                                store.ackOutboundAction(action.idempotencyKey)
                            } else {
                                store.database.outboundActionDao().updateStatus(
                                    idempotencyKey = action.idempotencyKey,
                                    status = if (action.attemptCount + 1 >= MAX_OUTBOX_ATTEMPTS) "failed" else "queued",
                                    attemptIncrement = 0,
                                    attemptAt = System.currentTimeMillis(),
                                )
                            }
                        } else if (isSessionNotOwnedError(err)) {
                            store.markOutboundActionFailed(action.idempotencyKey)
                            val conflictEntry = PendingMessageEntry(
                                idempotencyKey = action.idempotencyKey,
                                sessionId = targetSid,
                                profileName = action.profileName,
                                text = params.text,
                                status = "failed",
                                isSessionNotOwned = true,
                                errorDetail = "This chat is open in another window. Start a new conversation with this message?",
                                createdAt = action.createdAt,
                            )
                            failedPendingBySession
                                .computeIfAbsent(targetSid) { ConcurrentHashMap() }[action.idempotencyKey] = conflictEntry
                            if (_uiState.value.activeSessionId == targetSid && _uiState.value.activeProfileName == action.profileName) {
                                _uiState.update { cur ->
                                    val updatedPending = (cur.pendingSessionMessages.filterNot { it.idempotencyKey == action.idempotencyKey } + conflictEntry)
                                        .sortedBy { it.createdAt }
                                    cur.copy(
                                        outboundStatusBySubmissionId = cur.outboundStatusBySubmissionId + (action.idempotencyKey to "failed"),
                                        pendingSessionMessages = updatedPending,
                                    )
                                }
                            }
                        } else {
                            val permanent = isNotFoundError(err) ||
                                action.attemptCount + 1 >= MAX_OUTBOX_ATTEMPTS
                            if (permanent) {
                                store.markOutboundActionFailed(action.idempotencyKey)
                            } else {
                                store.database.outboundActionDao().updateStatus(
                                    idempotencyKey = action.idempotencyKey,
                                    status = "queued",
                                    attemptIncrement = 0,
                                    attemptAt = System.currentTimeMillis(),
                                )
                            }
                        }
                    }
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
        val sessionId = LocalSessionIds.newOfflineSessionId()
        store.upsertSession(
            SessionEntity(
                serverId = serverId,
                profileName = profileName,
                sessionId = sessionId,
                storedSessionId = sessionId,
                title = DatabaseSecretGuard.redactSecrets(title).ifBlank { "New Chat" },
                isCanonicalBotChat = isCanonicalBotChat,
                startedAt = now,
                lastActiveAt = now,
            )
        )
        return sessionId
    }

    companion object {
        private const val LOCAL_OFFLINE_SERVER_ID = "local_offline_host"
        private const val MAX_OUTBOX_ATTEMPTS = 5
        private const val INITIAL_CONNECT_BANNER_GRACE_MS = 2_500L
        private const val RESUME_CONNECT_BANNER_GRACE_MS = 1_500L

        fun isSessionNotOwnedError(message: String): Boolean =
            message.contains("SESSION_NOT_OWNED", ignoreCase = true) ||
                message.contains("not owned", ignoreCase = true) ||
                message.contains("owned by another", ignoreCase = true) ||
                message.contains("open in another", ignoreCase = true)

        fun isSessionNotOwnedError(err: Throwable): Boolean {
            if (err is JsonRpcGatewayException) {
                val r = err.reason.orEmpty()
                if (r.equals("session_not_owned", ignoreCase = true) ||
                    r.equals("not_owned", ignoreCase = true)
                ) {
                    return true
                }
                if (isSessionNotOwnedError(err.detail.orEmpty())) return true
            }
            return isSessionNotOwnedError(err.message.orEmpty())
        }

        fun isPermissionDeniedError(err: Throwable): Boolean {
            if (err is JsonRpcGatewayException) {
                if (err.isPermissionDenied || err.isProfileMismatch) return true
                val detail = err.detail.orEmpty()
                if (detail.contains("permission_denied", ignoreCase = true) ||
                    detail.contains("permission denied", ignoreCase = true) ||
                    detail.contains("not subscribed", ignoreCase = true)
                ) {
                    return true
                }
            }
            val msg = err.message.orEmpty()
            return msg.contains("permission_denied", ignoreCase = true) ||
                msg.contains("permission denied", ignoreCase = true) ||
                msg.contains("not subscribed", ignoreCase = true)
        }

        fun isNotFoundError(err: Throwable): Boolean {
            if (err is JsonRpcGatewayException && err.isNotFound) return true
            val msg = err.message.orEmpty()
            return msg.contains("not_found", ignoreCase = true) || msg.contains("404")
        }
    }

    // ── Tier 2: Passage Actions (Comment / Explain / Ask Aside /btw) ────────

    fun addPassageComment(quote: String, sourceLabel: String = "Reply", note: String = "") {
        val cleanQuote = quote.trim()
        if (cleanQuote.isEmpty()) return
        _uiState.update { cur ->
            val existing = cur.tier2.passageComments
            val nextNum = (existing.maxOfOrNull { it.number } ?: 0) + 1
            val chip = PassageComment(
                id = "pc:${UUID.randomUUID()}",
                number = nextNum,
                quote = cleanQuote.take(600),
                sourceLabel = sourceLabel,
                note = note.trim(),
            )
            cur.copy(tier2 = cur.tier2.copy(passageComments = existing + chip))
        }
    }

    fun removePassageComment(id: String) {
        _uiState.update { cur ->
            val remaining = cur.tier2.passageComments
                .filterNot { it.id == id }
                .mapIndexed { idx, c -> c.copy(number = idx + 1) }
            cur.copy(tier2 = cur.tier2.copy(passageComments = remaining))
        }
    }

    fun clearPassageComments() {
        _uiState.update { cur ->
            cur.copy(tier2 = cur.tier2.copy(passageComments = emptyList()))
        }
    }

    fun explainPassage(quote: String) {
        val cleanQuote = quote.trim()
        if (cleanQuote.isEmpty()) return
        val formatted = "Explain this passage clearly:\n> ${cleanQuote.take(800).replace("\n", "\n> ")}"
        if (_uiState.value.isGenerating) {
            updateComposerDraft(formatted)
            showTransientChatBanner("Explanation draft ready in composer")
        } else {
            _uiState.update { it.copy(composerDraft = formatted) }
            sendCurrentDraft()
        }
    }

    fun askAsideBtw(quote: String?, question: String) {
        val cleanQ = question.trim()
        if (cleanQ.isEmpty()) return
        val state = _uiState.value
        val sid = state.activeSessionId
        if (state.connectionState !is ConnectionState.Connected || sid == null || LocalSessionIds.isOfflinePlaceholder(sid)) {
            _uiState.update { cur ->
                cur.copy(
                    tier2 = cur.tier2.copy(
                        asideCard = AsideCardState(
                            quote = quote,
                            question = cleanQ,
                            error = "Connect to an active chat session to use /btw.",
                        )
                    )
                )
            }
            return
        }
        _uiState.update { cur ->
            cur.copy(
                tier2 = cur.tier2.copy(
                    asideCard = AsideCardState(quote = quote, question = cleanQ, isLoading = true)
                )
            )
        }
        viewModelScope.launch {
            val result = runCatching {
                gatewayClient.promptBtw(
                    sessionId = resolveRuntimeSessionId(sid),
                    text = cleanQ,
                    quote = quote?.take(800),
                    profile = state.activeProfileName,
                )
            }
            _uiState.update { cur ->
                val card = result.fold(
                    onSuccess = { res ->
                        AsideCardState(
                            quote = quote,
                            question = cleanQ,
                            answer = res.effectiveText.ifBlank { "No answer returned." },
                            error = res.error,
                            isLoading = false,
                        )
                    },
                    onFailure = { err ->
                        val unsupported = err is JsonRpcGatewayException && err.code == -32601
                        AsideCardState(
                            quote = quote,
                            question = cleanQ,
                            error = if (unsupported) {
                                "Your Hermes host does not support prompt.btw yet. Update Hermes to use inline asides."
                            } else {
                                err.message ?: "Aside request failed."
                            },
                            isLoading = false,
                        )
                    },
                )
                cur.copy(tier2 = cur.tier2.copy(asideCard = card))
            }
        }
    }

    fun dismissAsideCard() {
        _uiState.update { cur -> cur.copy(tier2 = cur.tier2.copy(asideCard = null)) }
    }

    // ── Tier 2: Background Prompts (/bg) ────────────────────────────────────

    fun submitBackgroundPrompt(prompt: String) {
        val clean = prompt.trim()
        if (clean.isEmpty()) return
        val state = _uiState.value
        val sid = state.activeSessionId
        if (state.connectionState !is ConnectionState.Connected || sid == null || LocalSessionIds.isOfflinePlaceholder(sid)) {
            showTransientChatBanner("Connect to an active chat session to run /bg tasks")
            return
        }
        val localTempId = "bg-${UUID.randomUUID().toString().take(8)}"
        _uiState.update { cur ->
            cur.copy(
                tier2 = cur.tier2.copy(
                    backgroundTasks = (cur.tier2.backgroundTasks + BackgroundTaskUiItem(
                        taskId = localTempId,
                        prompt = clean,
                        status = "running",
                    )).takeLast(8)
                )
            )
        }
        viewModelScope.launch {
            runCatching {
                gatewayClient.submitBackgroundPrompt(
                    sessionId = resolveRuntimeSessionId(sid),
                    text = clean,
                    profile = state.activeProfileName,
                )
            }.onSuccess { res ->
                val realId = res.effectiveTaskId.ifBlank { localTempId }
                _uiState.update { cur ->
                    val updated = cur.tier2.backgroundTasks.map { item ->
                        if (item.taskId == localTempId) {
                            item.copy(
                                taskId = realId,
                                status = if (res.status.equals("completed", ignoreCase = true)) "completed" else "running",
                                output = res.summary.orEmpty(),
                            )
                        } else item
                    }
                    cur.copy(tier2 = cur.tier2.copy(backgroundTasks = updated))
                }
            }.onFailure { err ->
                val unsupported = err is JsonRpcGatewayException && err.code == -32601
                val msg = if (unsupported) {
                    "Host does not support prompt.background (/bg) yet."
                } else {
                    err.message ?: "Background task failed."
                }
                _uiState.update { cur ->
                    val updated = cur.tier2.backgroundTasks.map { item ->
                        if (item.taskId == localTempId) item.copy(status = "failed", error = msg) else item
                    }
                    cur.copy(tier2 = cur.tier2.copy(backgroundTasks = updated))
                }
            }
        }
    }

    fun dismissBackgroundTask(taskId: String) {
        _uiState.update { cur ->
            cur.copy(
                tier2 = cur.tier2.copy(
                    backgroundTasks = cur.tier2.backgroundTasks.filterNot { it.taskId == taskId }
                )
            )
        }
    }

    // ── Tier 2: Session Control (Goal / Loop / Heartbeat) ───────────────────

    fun refreshSessionControl(
        sessionId: String? = _uiState.value.activeSessionId,
        profileName: String = _uiState.value.activeProfileName,
    ) {
        val sid = sessionId ?: return
        if (LocalSessionIds.isOfflinePlaceholder(sid) || _uiState.value.connectionState !is ConnectionState.Connected) return
        viewModelScope.launch {
            runCatching {
                gatewayClient.readSessionControl(
                    sessionId = resolveRuntimeSessionId(sid),
                    profile = profileName,
                )
            }.onSuccess { snap ->
                if (_uiState.value.activeSessionId == sid) {
                    _uiState.update { cur ->
                        cur.copy(tier2 = cur.tier2.copy(sessionControl = snap.takeIf { it.isVisible }))
                    }
                }
            }
        }
    }

    fun updateSessionControl(action: String, subgoals: List<String>? = null) {
        val state = _uiState.value
        val sid = state.activeSessionId ?: return
        if (LocalSessionIds.isOfflinePlaceholder(sid) || state.connectionState !is ConnectionState.Connected) return
        viewModelScope.launch {
            runCatching {
                gatewayClient.updateSessionControl(
                    sessionId = resolveRuntimeSessionId(sid),
                    action = action,
                    subgoals = subgoals,
                    profile = state.activeProfileName,
                )
            }.onSuccess { snap ->
                _uiState.update { cur ->
                    cur.copy(tier2 = cur.tier2.copy(sessionControl = snap.takeIf { it.isVisible }))
                }
                showTransientChatBanner("Updated control: $action")
            }.onFailure { err ->
                showTransientChatBanner(err.message ?: "Could not update session control")
            }
        }
    }

    // ── Tier 2: Shadow Checkpoints / File Rollback ──────────────────────────

    fun refreshRollbackCheckpoints() {
        val state = _uiState.value
        val sid = state.activeSessionId ?: return
        if (LocalSessionIds.isOfflinePlaceholder(sid) || state.connectionState !is ConnectionState.Connected) return
        _uiState.update { cur ->
            cur.copy(tier2 = cur.tier2.copy(rollback = cur.tier2.rollback.copy(isLoading = true, statusMessage = null)))
        }
        viewModelScope.launch {
            runCatching {
                gatewayClient.listRollbackCheckpoints(
                    sessionId = resolveRuntimeSessionId(sid),
                    profile = state.activeProfileName,
                )
            }.onSuccess { res ->
                _uiState.update { cur ->
                    cur.copy(
                        tier2 = cur.tier2.copy(
                            rollback = cur.tier2.rollback.copy(
                                checkpoints = res.effectiveCheckpoints,
                                isLoading = false,
                            )
                        )
                    )
                }
            }.onFailure { err ->
                val unsupported = err is JsonRpcGatewayException && err.code == -32601
                _uiState.update { cur ->
                    cur.copy(
                        tier2 = cur.tier2.copy(
                            rollback = cur.tier2.rollback.copy(
                                isLoading = false,
                                statusMessage = if (unsupported) {
                                    "Shadow checkpoints (rollback.*) are not enabled on this Hermes host."
                                } else {
                                    err.message ?: "Failed to load checkpoints."
                                },
                            )
                        )
                    )
                }
            }
        }
    }

    fun openRollbackDiff(checkpointId: String) {
        val state = _uiState.value
        val sid = state.activeSessionId ?: return
        if (LocalSessionIds.isOfflinePlaceholder(sid) || state.connectionState !is ConnectionState.Connected) return
        val title = state.tier2.rollback.checkpoints.firstOrNull { it.effectiveId == checkpointId }?.effectiveTitle ?: checkpointId
        _uiState.update { cur ->
            cur.copy(tier2 = cur.tier2.copy(rollback = cur.tier2.rollback.copy(isLoading = true, statusMessage = null)))
        }
        viewModelScope.launch {
            runCatching {
                gatewayClient.getRollbackDiff(
                    sessionId = resolveRuntimeSessionId(sid),
                    checkpointId = checkpointId,
                    profile = state.activeProfileName,
                )
            }.onSuccess { res ->
                _uiState.update { cur ->
                    cur.copy(
                        tier2 = cur.tier2.copy(
                            rollback = cur.tier2.rollback.copy(
                                isLoading = false,
                                activeDiffCheckpointId = checkpointId,
                                activeDiffTitle = title,
                                activeDiffContent = res.diff.ifBlank { "No file changes in this checkpoint." },
                            )
                        )
                    )
                }
            }.onFailure { err ->
                _uiState.update { cur ->
                    cur.copy(
                        tier2 = cur.tier2.copy(
                            rollback = cur.tier2.rollback.copy(
                                isLoading = false,
                                statusMessage = err.message ?: "Failed to load checkpoint diff.",
                            )
                        )
                    )
                }
            }
        }
    }

    fun dismissRollbackDiff() {
        _uiState.update { cur ->
            cur.copy(
                tier2 = cur.tier2.copy(
                    rollback = cur.tier2.rollback.copy(
                        activeDiffCheckpointId = null,
                        activeDiffTitle = null,
                        activeDiffContent = null,
                    )
                )
            )
        }
    }

    fun restoreRollbackCheckpoint(checkpointId: String, restoreConversation: Boolean = false) {
        val state = _uiState.value
        val sid = state.activeSessionId ?: return
        if (LocalSessionIds.isOfflinePlaceholder(sid) || state.connectionState !is ConnectionState.Connected) return
        _uiState.update { cur ->
            cur.copy(tier2 = cur.tier2.copy(rollback = cur.tier2.rollback.copy(isRestoring = true, statusMessage = null)))
        }
        viewModelScope.launch {
            runCatching {
                gatewayClient.restoreRollbackCheckpoint(
                    sessionId = resolveRuntimeSessionId(sid),
                    checkpointId = checkpointId,
                    restoreConversation = restoreConversation,
                    profile = state.activeProfileName,
                )
            }.onSuccess { res ->
                val count = res.restoredFiles.size
                val msg = res.message?.takeIf { it.isNotBlank() }
                    ?: "Restored $count file${if (count == 1) "" else "s"} from checkpoint."
                _uiState.update { cur ->
                    cur.copy(
                        tier2 = cur.tier2.copy(
                            rollback = cur.tier2.rollback.copy(
                                isRestoring = false,
                                activeDiffCheckpointId = null,
                                activeDiffTitle = null,
                                activeDiffContent = null,
                                statusMessage = msg,
                            )
                        )
                    )
                }
                refreshFilesAndGit()
                refreshRollbackCheckpoints()
            }.onFailure { err ->
                _uiState.update { cur ->
                    cur.copy(
                        tier2 = cur.tier2.copy(
                            rollback = cur.tier2.rollback.copy(
                                isRestoring = false,
                                statusMessage = err.message ?: "Restore failed.",
                            )
                        )
                    )
                }
            }
        }
    }

    // ── Tier 2: Cron Runs Inbox ─────────────────────────────────────────────

    fun refreshCronRuns() {
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            _uiState.update { cur -> cur.copy(tier2 = cur.tier2.copy(isLoadingCronRuns = true)) }
            runCatching {
                restClient.listCronRunSessions(
                    serverId = ctx.serverId,
                    endpoint = ctx.endpoint,
                    limit = 60,
                    profile = ctx.profile,
                    allowInsecureLan = ctx.allowInsecureLan,
                )
            }.onSuccess { resp ->
                val entries = resp.sessions.map { row ->
                    val startedMs = ((row.lastActive ?: row.startedAt ?: 0.0) * 1000.0).toLong()
                    val previewText = row.preview.orEmpty()
                    val titleText = row.title?.takeIf { it.isNotBlank() } ?: "Scheduled run"
                    val isErr = previewText.contains("error", ignoreCase = true) ||
                        previewText.contains("failed", ignoreCase = true) ||
                        titleText.contains("failed", ignoreCase = true)
                    val jobName = titleText.substringBefore(" ·").substringBefore(" -").trim().ifBlank { "Cron" }
                    CronRunEntry(
                        sessionId = row.id,
                        jobName = jobName,
                        title = titleText,
                        preview = previewText,
                        isError = isErr,
                        unread = row.unread,
                        startedAtMs = startedMs,
                        dayBucket = CronRunEntry.computeDayBucket(startedMs),
                    )
                }.sortedByDescending { it.startedAtMs }
                _uiState.update { cur ->
                    cur.copy(tier2 = cur.tier2.copy(cronRuns = entries, isLoadingCronRuns = false))
                }
            }.onFailure {
                _uiState.update { cur -> cur.copy(tier2 = cur.tier2.copy(isLoadingCronRuns = false)) }
            }
        }
    }

    fun askAboutCronRun(run: CronRunEntry) {
        val snippet = buildString {
            append("Regarding the scheduled cron run \"${run.title}\" (${run.dayBucket}):\n")
            if (run.preview.isNotBlank()) {
                append("> ${run.preview.take(600).replace("\n", "\n> ")}\n\n")
            }
            append("Can you summarize what happened and flag anything that needs attention?")
        }
        createNewChat(carryDraft = snippet)
    }

    fun continueCronRunChat(run: CronRunEntry) {
        selectSession(run.sessionId)
    }

    // ── Tier 2: Message Reactions ───────────────────────────────────────────

    fun reactToAssistantMessage(messageId: String, preset: QuickReactionPreset) {
        val state = _uiState.value
        val sid = state.activeSessionId
        _uiState.update { cur ->
            val currentSet = cur.tier2.userReactionsByMessageId[messageId].orEmpty()
            val nextSet = currentSet + preset.emoji
            val nextMap = cur.tier2.userReactionsByMessageId.toMutableMap()
            nextMap[messageId] = nextSet
            cur.copy(tier2 = cur.tier2.copy(userReactionsByMessageId = nextMap))
        }
        if (state.connectionState is ConnectionState.Connected && sid != null && !LocalSessionIds.isOfflinePlaceholder(sid)) {
            viewModelScope.launch {
                runCatching {
                    gatewayClient.reactToMessage(
                        sessionId = resolveRuntimeSessionId(sid),
                        messageId = messageId,
                        emoji = preset.emoji,
                        label = preset.label,
                        profile = state.activeProfileName,
                    )
                }
            }
        }
        val followUp = preset.followUpPrompt
        if (!followUp.isNullOrBlank() && !state.isGenerating) {
            _uiState.update { it.copy(composerDraft = followUp) }
            sendCurrentDraft()
        } else if (followUp == null) {
            showTransientChatBanner("Reacted ${preset.emoji} ${preset.label}")
        }
    }

    // ── Tier 2: mTLS & Cloudflare Access + Encrypted Backup / Restore ───────

    fun refreshTransportAuthSummary() {
        val server = _uiState.value.activeServer ?: return
        val storeRef = serverTransportAuthStore ?: return
        viewModelScope.launch {
            val endpoints = store.database.serverDao().getEndpoints(server.serverId)
            storeRef.registerServerOrigins(server.serverId, endpoints.map { it.url })
            val summary = storeRef.summaryFor(server.serverId)
            _uiState.update { cur -> cur.copy(tier2 = cur.tier2.copy(transportAuthSummary = summary)) }
        }
    }

    fun saveCloudflareAccess(clientId: String, clientSecret: String) {
        val server = _uiState.value.activeServer ?: return
        val storeRef = serverTransportAuthStore ?: return
        viewModelScope.launch {
            val endpoints = store.database.serverDao().getEndpoints(server.serverId)
            storeRef.registerServerOrigins(server.serverId, endpoints.map { it.url })
            storeRef.saveCloudflareAccess(server.serverId, clientId, clientSecret)
            restClient.evictPools()
            val summary = storeRef.summaryFor(server.serverId)
            _uiState.update { cur -> cur.copy(tier2 = cur.tier2.copy(transportAuthSummary = summary)) }
            showTransientChatBanner("Saved Cloudflare Access headers for ${server.serverName}")
            retryConnection()
        }
    }

    fun saveClientCertificate(pkcs12Bytes: ByteArray, passphrase: String, label: String) {
        val server = _uiState.value.activeServer ?: return
        val storeRef = serverTransportAuthStore ?: return
        viewModelScope.launch {
            val validated = runCatching {
                com.hermes.android.protocol.network.HermesOkHttpFactory.buildPkcs12KeyManagers(pkcs12Bytes, passphrase)
            }
            if (validated.isFailure) {
                showTransientChatBanner("Could not unlock client certificate: check passphrase")
                return@launch
            }
            val endpoints = store.database.serverDao().getEndpoints(server.serverId)
            storeRef.registerServerOrigins(server.serverId, endpoints.map { it.url })
            storeRef.saveClientCertificate(server.serverId, pkcs12Bytes, passphrase, label)
            restClient.evictPools()
            val summary = storeRef.summaryFor(server.serverId)
            _uiState.update { cur -> cur.copy(tier2 = cur.tier2.copy(transportAuthSummary = summary)) }
            showTransientChatBanner("Imported mTLS certificate ($label)")
            retryConnection()
        }
    }

    fun clearServerTransportAuth() {
        val server = _uiState.value.activeServer ?: return
        val storeRef = serverTransportAuthStore ?: return
        viewModelScope.launch {
            storeRef.clearForServer(server.serverId)
            restClient.evictPools()
            val summary = storeRef.summaryFor(server.serverId)
            _uiState.update { cur -> cur.copy(tier2 = cur.tier2.copy(transportAuthSummary = summary)) }
            showTransientChatBanner("Cleared mTLS & Cloudflare Access credentials")
            retryConnection()
        }
    }

    suspend fun exportEncryptedBackup(passphrase: String): Result<ByteArray> = runCatching {
        val servers = store.database.serverDao().listServers()
        val serverProfiles = servers.map { srv ->
            val eps = store.database.serverDao().getEndpoints(srv.serverId).map { ep ->
                EndpointDescriptor(url = ep.url, kind = EndpointKind(ep.kind), spkiSha256 = ep.spkiSha256)
            }
            com.hermes.android.security.EncryptedBackupCodec.BackupServerProfile(
                serverId = srv.serverId,
                serverName = srv.serverName,
                defaultProfile = srv.defaultProfile,
                profileScope = srv.profileScope,
                endpoints = eps,
            )
        }
        val currentSettings = settingsRepository.settings.first()
        val payload = com.hermes.android.security.EncryptedBackupCodec.DiaktorBackupPayload(
            servers = serverProfiles,
            settings = com.hermes.android.security.EncryptedBackupCodec.BackupSettingsSnapshot.fromSettings(currentSettings),
        )
        com.hermes.android.security.EncryptedBackupCodec.encrypt(payload, passphrase)
    }

    suspend fun previewEncryptedBackup(
        encryptedBytes: ByteArray,
        passphrase: String,
    ): Result<com.hermes.android.security.EncryptedBackupCodec.BackupDiffPreview> {
        val decoded = com.hermes.android.security.EncryptedBackupCodec.decrypt(encryptedBytes, passphrase)
        return decoded.map { payload ->
            val existingIds = store.database.serverDao().listServers().map { it.serverId }.toSet()
            val currentSettings = com.hermes.android.security.EncryptedBackupCodec.BackupSettingsSnapshot.fromSettings(
                settingsRepository.settings.first()
            )
            com.hermes.android.security.EncryptedBackupCodec.computeDiff(payload, existingIds, currentSettings)
        }
    }

    suspend fun applyEncryptedBackup(
        payload: com.hermes.android.security.EncryptedBackupCodec.DiaktorBackupPayload,
    ): Result<Unit> = runCatching {
        previousBackupSettingsSnapshot = com.hermes.android.security.EncryptedBackupCodec.BackupSettingsSnapshot.fromSettings(
            settingsRepository.settings.first()
        )
        applyBackupSettingsSnapshot(payload.settings)
        for (srv in payload.servers) {
            val existing = store.database.serverDao().listServers().firstOrNull { it.serverId == srv.serverId }
            val existingEndpoints = if (existing != null) {
                store.database.serverDao().getEndpoints(srv.serverId)
            } else emptyList()
            val sanitizedEndpoints = srv.endpoints.filter { ep ->
                val parsed = ep.url.trim().toHttpUrlOrNull()
                parsed != null && (parsed.scheme.equals("https", ignoreCase = true) || parsed.scheme.equals("http", ignoreCase = true))
            }
            val endpointsChanged = existing != null && sanitizedEndpoints.isNotEmpty() && (
                existingEndpoints.map { Triple(it.url.trim().trimEnd('/'), it.kind, it.spkiSha256) } !=
                    sanitizedEndpoints.map { Triple(it.url.trim().trimEnd('/'), it.kind.raw, it.spkiSha256) }
                )
            if (endpointsChanged) {
                // Never redirect an existing device bearer token to changed backup endpoints/SPKI pins.
                credentialStore.deleteCredential(srv.serverId)
                if (_uiState.value.activeServer?.serverId == srv.serverId) {
                    gatewayClient.disconnect()
                }
            }
            store.database.serverDao().upsertServer(
                ServerEntity(
                    serverId = srv.serverId,
                    serverName = srv.serverName,
                    deviceId = if (endpointsChanged) {
                        "restored-${UUID.randomUUID().toString().take(8)}"
                    } else {
                        existing?.deviceId ?: "restored-${UUID.randomUUID().toString().take(8)}"
                    },
                    defaultProfile = srv.defaultProfile,
                    profileScope = srv.profileScope,
                    cachedSkinJson = existing?.cachedSkinJson,
                    isActive = existing?.isActive ?: false,
                    lastConnectedAt = existing?.lastConnectedAt ?: 0L,
                )
            )
            if (sanitizedEndpoints.isNotEmpty()) {
                store.database.serverDao().deleteAllEndpointsForServer(srv.serverId)
                store.database.serverDao().upsertEndpoints(
                    sanitizedEndpoints.mapIndexed { idx, ep ->
                        com.hermes.android.database.entity.ServerEndpointEntity(
                            serverId = srv.serverId,
                            url = ep.url.trim().trimEnd('/'),
                            kind = ep.kind.raw,
                            spkiSha256 = ep.spkiSha256,
                            allowInsecureLan = ep.url.startsWith("http://", ignoreCase = true),
                            priority = idx,
                        )
                    }
                )
            }
        }
        showTransientChatBanner("Backup restored (${payload.servers.size} server profile(s))")
    }

    fun hasUndoableBackupRestore(): Boolean = previousBackupSettingsSnapshot != null

    suspend fun undoLastBackupRestore(): Result<Unit> = runCatching {
        val prev = previousBackupSettingsSnapshot
            ?: throw IllegalStateException("No recent backup restore to undo")
        applyBackupSettingsSnapshot(prev)
        previousBackupSettingsSnapshot = null
        showTransientChatBanner("Reverted restored settings")
    }

    private suspend fun applyBackupSettingsSnapshot(s: com.hermes.android.security.EncryptedBackupCodec.BackupSettingsSnapshot) {
        runCatching { ThemeSource.valueOf(s.themeSource) }.getOrNull()?.let { settingsRepository.setThemeSource(it) }
        runCatching { ThemePolarity.valueOf(s.themePolarity) }.getOrNull()?.let { settingsRepository.setThemePolarity(it) }
        settingsRepository.setPreviewSkinName(s.previewSkinName)
        settingsRepository.setPureBlackOled(s.pureBlackOled)
        settingsRepository.setFlatNoGlow(s.flatNoGlow)
        settingsRepository.setHideComposerMic(s.hideComposerMic)
        settingsRepository.setSoftWrapDiffs(s.softWrapDiffs)
        runCatching { ThinkingVerbosity.valueOf(s.thinkingVerbosity) }.getOrNull()?.let { settingsRepository.setThinkingVerbosity(it) }
        runCatching { ToolCallVerbosity.valueOf(s.toolCallVerbosity) }.getOrNull()?.let { settingsRepository.setToolCallVerbosity(it) }
        runCatching { ToolCallLayout.valueOf(s.toolCallLayout) }.getOrNull()?.let { settingsRepository.setToolCallLayout(it) }
        settingsRepository.setToolCallsExpandedByDefault(s.toolCallsExpandedByDefault)
        settingsRepository.setSmartStartEnabled(s.smartStartEnabled)
        settingsRepository.setSmartStartInstruction(s.smartStartInstruction)
        settingsRepository.setShortAnswersEnabled(s.shortAnswersEnabled)
        settingsRepository.setReadingPreferences(s.readingPreferences)
        settingsRepository.setCustomThemes(s.customThemes)
        settingsRepository.setSmartRepliesEnabled(s.smartRepliesEnabled)
        settingsRepository.setVoiceEnginePreference(s.voiceEnginePreference)
        settingsRepository.setVoiceInputMode(s.voiceInputMode)
        settingsRepository.setVoiceVadSpeed(s.voiceVadSpeed)
        settingsRepository.setVoiceEarconsEnabled(s.voiceEarconsEnabled)
        settingsRepository.setPreferredVoiceProfile(s.preferredVoiceProfile)
        settingsRepository.setNotifyChatTurnEnd(s.notifyChatTurnEnd)
        runCatching { com.hermes.android.data.repository.CronNotificationMode.valueOf(s.cronNotificationMode) }
            .getOrNull()?.let { settingsRepository.setCronNotificationMode(it) }
        runCatching { com.hermes.android.ui.theme.UiDesignStyle.valueOf(s.uiDesignStyle) }
            .getOrNull()?.let { settingsRepository.setUiDesignStyle(it) }
        settingsRepository.setHapticsEnabled(s.hapticsEnabled)
        settingsRepository.setModelPresets(s.modelPresets)
        settingsRepository.setStarredModels(s.starredModels)
    }

    // ── Hosted Multi-Bot Group Rooms (`groups.*`) ───────────────────────────────────────────

    fun refreshGroupRooms() {
        val state = _uiState.value
        if (state.connectionState !is ConnectionState.Connected) return
        val profile = state.activeProfileName
        groupRoomsListRefreshJob?.cancel()
        groupRoomsListRefreshJob = viewModelScope.launch {
            _uiState.update { it.copy(groupRooms = it.groupRooms.copy(isLoadingRooms = true, roomsError = null)) }
            val capResult = runCatching { gatewayClient.getGroupCapabilities(profile = profile) }
            capResult.onFailure { err ->
                val isUnsupported = err is JsonRpcGatewayException && err.code == -32601
                _uiState.update { cur ->
                    cur.copy(
                        groupRooms = cur.groupRooms.copy(
                            isLoadingRooms = false,
                            isSupported = !isUnsupported,
                            unavailableReason = if (isUnsupported) {
                                "Gateway does not support hosted group rooms yet. Update Hermes Agent to enable them."
                            } else {
                                err.message
                            },
                            roomsError = if (isUnsupported) null else (err.message ?: "Failed to load group capabilities"),
                        )
                    )
                }
                return@launch
            }
            val caps = capResult.getOrNull()
            val listResult = runCatching { gatewayClient.listGroupRooms(profile = profile) }
            listResult.onSuccess { res ->
                val driverMissingReason = if (caps != null && !caps.driver) {
                    "Group room driver is not running on the gateway."
                } else null
                _uiState.update { cur ->
                    cur.copy(
                        groupRooms = cur.groupRooms.copy(
                            capabilities = caps,
                            isSupported = true,
                            unavailableReason = driverMissingReason,
                            rooms = res.rooms,
                            isLoadingRooms = false,
                            roomsError = null,
                        )
                    )
                }
            }.onFailure { err ->
                _uiState.update { cur ->
                    cur.copy(
                        groupRooms = cur.groupRooms.copy(
                            capabilities = caps ?: cur.groupRooms.capabilities,
                            isLoadingRooms = false,
                            roomsError = err.message ?: "Failed to load group rooms",
                        )
                    )
                }
            }
        }
    }

    fun openCreateGroupRoomSheet() {
        refreshGroupRooms()
        _uiState.update { cur ->
            cur.copy(
                groupRooms = cur.groupRooms.copy(
                    createRoomSheetOpen = true,
                    createRoomError = null,
                )
            )
        }
    }

    fun dismissCreateGroupRoomSheet() {
        _uiState.update { cur ->
            cur.copy(
                groupRooms = cur.groupRooms.copy(
                    createRoomSheetOpen = false,
                    createRoomError = null,
                )
            )
        }
    }

    fun createGroupRoom(
        name: String,
        memberProfiles: List<String>,
        handlesByProfile: Map<String, String>,
        purpose: String,
        routing: String,
        leadProfile: String?,
    ) {
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) {
            _uiState.update { it.copy(groupRooms = it.groupRooms.copy(createRoomError = "Enter a room name")) }
            return
        }
        val distinctProfiles = memberProfiles.distinct()
        if (distinctProfiles.size !in 2..6) {
            _uiState.update { it.copy(groupRooms = it.groupRooms.copy(createRoomError = "Pick between 2 and 6 bots")) }
            return
        }
        val state = _uiState.value
        val activeProfile = state.activeProfileName
        val usedHandles = HashSet<String>()
        val inputs = distinctProfiles.map { profName ->
            val profileRow = state.profiles.firstOrNull { it.name == profName }
            val rawHandle = handlesByProfile[profName]?.trim().orEmpty().ifBlank { profName }
            val handle = GroupRoomHelpers.deriveSafeHandle(rawHandle, usedHandles)
            usedHandles.add(handle)
            val memberId = "m-${profName.lowercase().replace(Regex("[^a-z0-9._-]+"), "-")}-${UUID.randomUUID().toString().take(6)}"
            RoomMemberInput(
                memberId = memberId,
                profile = profName,
                handle = handle,
                displayName = profileRow?.displayName?.takeIf { it.isNotBlank() } ?: profName,
            )
        }
        val roomId = "room-${UUID.randomUUID().toString().take(12)}"
        viewModelScope.launch {
            _uiState.update { it.copy(groupRooms = it.groupRooms.copy(isCreatingRoom = true, createRoomError = null)) }
            runCatching {
                val created = gatewayClient.createGroupRoom(
                    roomId = roomId,
                    name = trimmedName,
                    members = inputs,
                    profile = activeProfile,
                )
                val cleanPurpose = purpose.trim()
                val cleanRouting = routing.takeIf { it in setOf("everyone", "lead", "auto") } ?: "everyone"
                val leadMemberId = if (cleanRouting == "lead") {
                    created.room.members.firstOrNull { it.profile == leadProfile }?.effectiveId
                } else null
                if (cleanPurpose.isNotEmpty() || cleanRouting != "everyone") {
                    runCatching {
                        gatewayClient.setGroupRoomContext(
                            roomId = created.room.roomId,
                            eventId = "ctx-${UUID.randomUUID()}",
                            purpose = cleanPurpose,
                            notes = "",
                            routing = cleanRouting,
                            leadMemberId = leadMemberId,
                            profile = activeProfile,
                        )
                    }
                }
                created.room
            }.onSuccess { room ->
                _uiState.update { cur ->
                    val updatedRooms = listOf(room) + cur.groupRooms.rooms.filterNot { it.roomId == room.roomId }
                    cur.copy(
                        groupRooms = cur.groupRooms.copy(
                            rooms = updatedRooms,
                            createRoomSheetOpen = false,
                            isCreatingRoom = false,
                            createRoomError = null,
                        )
                    )
                }
                openGroupRoom(room.roomId)
            }.onFailure { err ->
                _uiState.update { cur ->
                    cur.copy(
                        groupRooms = cur.groupRooms.copy(
                            isCreatingRoom = false,
                            createRoomError = err.message ?: "Could not create group room",
                        )
                    )
                }
            }
        }
    }

    fun openGroupRoom(roomId: String) {
        val prevRoomId = _uiState.value.groupRooms.activeRoomId
        if (prevRoomId != null && prevRoomId != roomId) {
            perRoomDrafts[prevRoomId] = _uiState.value.groupRooms.composerDraft
            perRoomAttachments[prevRoomId] = _uiState.value.groupRooms.attachments
        }
        val restoredDraft = perRoomDrafts[roomId].orEmpty()
        val restoredAttachments = perRoomAttachments[roomId].orEmpty()
        _uiState.update { cur ->
            val switchingRoom = cur.groupRooms.activeRoomId != roomId
            cur.copy(
                groupRooms = cur.groupRooms.copy(
                    activeRoomId = roomId,
                    activeRoomState = if (switchingRoom) null else cur.groupRooms.activeRoomState,
                    activeRoomEvents = if (switchingRoom) emptyList() else cur.groupRooms.activeRoomEvents,
                    activeRoomAuthorityEpoch = if (switchingRoom) null else cur.groupRooms.activeRoomAuthorityEpoch,
                    latestSeq = if (switchingRoom) 0L else cur.groupRooms.latestSeq,
                    isLoadingActiveRoom = true,
                    activeRoomError = null,
                    composerDraft = restoredDraft,
                    attachments = restoredAttachments,
                    downloadedAttachments = if (switchingRoom) emptyMap() else cur.groupRooms.downloadedAttachments,
                    downloadingAttachmentIds = if (switchingRoom) emptySet() else cur.groupRooms.downloadingAttachmentIds,
                    pendingSendIntent = if (switchingRoom) null else cur.groupRooms.pendingSendIntent,
                    sendError = null,
                )
            )
        }
        navigateToWorkspace(WorkspaceDestination.GROUP_ROOM)
        startGroupRoomPolling(roomId)
    }

    private fun startGroupRoomPolling(roomId: String) {
        groupRoomPollJob?.cancel()
        groupRoomPollJob = viewModelScope.launch {
            while (true) {
                if (_uiState.value.activeWorkspaceDestination != WorkspaceDestination.GROUP_ROOM ||
                    _uiState.value.groupRooms.activeRoomId != roomId
                ) {
                    break
                }
                if (_uiState.value.connectionState is ConnectionState.Connected) {
                    syncActiveGroupRoom(roomId)
                }
                val intervalMs = if (_uiState.value.groupRooms.activeRoomState?.changeEvents == true) 3_500L else 2_000L
                delay(intervalMs)
            }
        }
    }

    private fun stopGroupRoomPolling() {
        groupRoomPollJob?.cancel()
        groupRoomPollJob = null
    }

    suspend fun syncActiveGroupRoom(roomId: String) = groupRoomSyncMutex.withLock {
        val state = _uiState.value
        if (state.connectionState !is ConnectionState.Connected) return@withLock
        val profile = state.activeProfileName
        val stateRes = runCatching {
            gatewayClient.getGroupRoomState(roomId = roomId, profile = profile)
        }.onFailure { err ->
            _uiState.update { cur ->
                if (cur.groupRooms.activeRoomId != roomId) cur
                else cur.copy(
                    groupRooms = cur.groupRooms.copy(
                        isLoadingActiveRoom = false,
                        activeRoomError = err.message ?: "Failed to refresh room state",
                    )
                )
            }
        }.getOrNull() ?: return@withLock

        val curGroupState = _uiState.value.groupRooms
        if (curGroupState.activeRoomId != roomId) return@withLock

        val newEpoch = stateRes.room.authorityEpoch
        val epochChanged = curGroupState.activeRoomAuthorityEpoch != null &&
            curGroupState.activeRoomAuthorityEpoch != newEpoch
        var sinceSeq = if (epochChanged) 0L else curGroupState.latestSeq
        val accumulated = if (epochChanged) mutableListOf() else curGroupState.activeRoomEvents.toMutableList()
        val seenIds = accumulated.mapTo(HashSet()) { it.eventId }

        var hasMore = true
        var pages = 0
        while (hasMore && pages < 8) {
            val logPage = runCatching {
                gatewayClient.getGroupRoomLog(
                    roomId = roomId,
                    sinceSeq = sinceSeq,
                    limit = 200,
                    profile = profile,
                )
            }.getOrNull() ?: break
            for (ev in logPage.events) {
                if (seenIds.add(ev.eventId)) {
                    accumulated.add(ev)
                }
            }
            val nextCursor = maxOf(sinceSeq, logPage.cursor, logPage.latestSeq)
            hasMore = logPage.hasMore && nextCursor > sinceSeq
            sinceSeq = nextCursor
            pages += 1
        }
        accumulated.sortBy { it.seq }
        val boundedEvents = if (accumulated.size > 500) accumulated.takeLast(500) else accumulated

        _uiState.update { cur ->
            if (cur.groupRooms.activeRoomId != roomId) cur
            else cur.copy(
                groupRooms = cur.groupRooms.copy(
                    activeRoomState = stateRes,
                    activeRoomEvents = boundedEvents,
                    activeRoomAuthorityEpoch = newEpoch,
                    latestSeq = sinceSeq,
                    isLoadingActiveRoom = false,
                    activeRoomError = null,
                    rooms = cur.groupRooms.rooms.map { if (it.roomId == roomId) stateRes.room else it },
                )
            )
        }
    }

    fun updateGroupComposerDraft(text: String) {
        val roomId = _uiState.value.groupRooms.activeRoomId
        if (roomId != null) {
            if (text.isNotBlank()) perRoomDrafts[roomId] = text else perRoomDrafts.remove(roomId)
        }
        _uiState.update { cur ->
            cur.copy(groupRooms = cur.groupRooms.copy(composerDraft = text, sendError = null))
        }
    }

    fun removeGroupAttachment(chipId: String) {
        val roomId = _uiState.value.groupRooms.activeRoomId ?: return
        val removedChip = _uiState.value.groupRooms.attachments.firstOrNull { it.id == chipId }
        _uiState.update { cur ->
            val updated = cur.groupRooms.attachments.filterNot { it.id == chipId }
            perRoomAttachments[roomId] = updated
            cur.copy(groupRooms = cur.groupRooms.copy(attachments = updated))
        }
        removedChip?.localPath?.let { path ->
            viewModelScope.launch(Dispatchers.IO) { runCatching { File(path).delete() } }
        }
    }

    fun sendGroupMessage() {
        val cur = _uiState.value
        val roomId = cur.groupRooms.activeRoomId ?: return
        val text = cur.groupRooms.composerDraft.trim()
        val staged = cur.groupRooms.attachments
        if ((text.isEmpty() && staged.isEmpty()) || cur.groupRooms.isSending) return
        if (cur.connectionState !is ConnectionState.Connected) {
            _uiState.update { it.copy(groupRooms = it.groupRooms.copy(sendError = "Not connected to gateway")) }
            return
        }
        val eventId = "evt-${UUID.randomUUID()}"
        val activeThreadId = cur.groupRooms.activeRoomEvents
            .lastOrNull { ev -> (ev.payload["thread_id"] as? JsonPrimitive)?.contentOrNull?.isNotBlank() == true }
            ?.let { ev -> (ev.payload["thread_id"] as? JsonPrimitive)?.contentOrNull }
        val threadId = activeThreadId ?: eventId
        val profile = cur.activeProfileName
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    groupRooms = it.groupRooms.copy(
                        isSending = true,
                        sendError = null,
                        composerDraft = "",
                        attachments = emptyList(),
                    )
                )
            }
            perRoomDrafts.remove(roomId)
            perRoomAttachments.remove(roomId)

            val uploaded = mutableListOf<RoomAttachmentManifestItem>()
            var uploadError: String? = null
            for (chip in staged) {
                val path = chip.localPath ?: continue
                val file = File(path)
                if (!file.exists()) continue
                val bytes = runCatching { withContext(Dispatchers.IO) { file.readBytes() } }.getOrNull() ?: continue
                if (bytes.size > 15_000_000) {
                    uploadError = "${chip.label} exceeds 15 MB room attachment limit"
                    break
                }
                val b64 = Base64.getEncoder().encodeToString(bytes)
                val mime = chip.mimeType ?: if (chip.kind == "image") "image/jpeg" else "application/octet-stream"
                val kind = when {
                    chip.kind == "image" || mime.startsWith("image/") -> "image"
                    mime == "application/pdf" -> "pdf"
                    else -> "file"
                }
                val res = runCatching {
                    gatewayClient.uploadGroupAttachment(
                        roomId = roomId,
                        uploadId = "up-${UUID.randomUUID()}",
                        kind = kind,
                        name = chip.label,
                        mime = mime,
                        dataBase64 = b64,
                        profile = profile,
                    )
                }
                res.onSuccess { att -> uploaded.add(att.toManifestItem()) }
                    .onFailure { err -> uploadError = err.message ?: "Attachment upload failed" }
                if (uploadError != null) break
            }

            if (uploadError != null) {
                perRoomDrafts[roomId] = text
                perRoomAttachments[roomId] = staged
                _uiState.update { st ->
                    st.copy(
                        groupRooms = st.groupRooms.copy(
                            isSending = false,
                            composerDraft = text,
                            attachments = staged,
                            sendError = uploadError,
                        )
                    )
                }
                return@launch
            }

            val intent = PendingGroupSendIntent(
                roomId = roomId,
                eventId = eventId,
                threadId = threadId,
                text = text,
                uploadedManifest = uploaded,
            )
            executeGroupSendIntent(intent, profile)
        }
    }

    fun retryPendingGroupSend() {
        val intent = _uiState.value.groupRooms.pendingSendIntent ?: return
        if (_uiState.value.groupRooms.isSending) return
        val profile = _uiState.value.activeProfileName
        viewModelScope.launch {
            _uiState.update { it.copy(groupRooms = it.groupRooms.copy(isSending = true, sendError = null)) }
            executeGroupSendIntent(intent, profile)
        }
    }

    fun dismissPendingGroupSend() {
        val intent = _uiState.value.groupRooms.pendingSendIntent ?: return
        perRoomDrafts[intent.roomId] = intent.text
        _uiState.update { st ->
            st.copy(
                groupRooms = st.groupRooms.copy(
                    pendingSendIntent = null,
                    sendError = null,
                    composerDraft = if (st.groupRooms.composerDraft.isBlank()) intent.text else st.groupRooms.composerDraft,
                )
            )
        }
    }

    private suspend fun executeGroupSendIntent(intent: PendingGroupSendIntent, profile: String) {
        val res = runCatching {
            gatewayClient.sendGroupMessage(
                roomId = intent.roomId,
                eventId = intent.eventId,
                text = intent.text,
                threadId = intent.threadId,
                attachments = intent.uploadedManifest.takeIf { it.isNotEmpty() },
                profile = profile,
            )
        }
        res.onSuccess { sent ->
            _uiState.update { st ->
                val curEvents = st.groupRooms.activeRoomEvents
                val nextEvents = if (curEvents.any { it.eventId == sent.event.eventId }) {
                    curEvents
                } else {
                    (curEvents + sent.event).sortedBy { it.seq }
                }
                st.copy(
                    groupRooms = st.groupRooms.copy(
                        isSending = false,
                        pendingSendIntent = null,
                        sendError = null,
                        activeRoomEvents = nextEvents,
                        latestSeq = maxOf(st.groupRooms.latestSeq, sent.event.seq),
                    )
                )
            }
            syncActiveGroupRoom(intent.roomId)
        }.onFailure { err ->
            val isProvedUnadmitted = err is JsonRpcGatewayException && err.admitted == false
            if (isProvedUnadmitted) {
                perRoomDrafts[intent.roomId] = intent.text
                _uiState.update { st ->
                    st.copy(
                        groupRooms = st.groupRooms.copy(
                            isSending = false,
                            pendingSendIntent = null,
                            composerDraft = if (st.groupRooms.composerDraft.isBlank()) intent.text else st.groupRooms.composerDraft,
                            sendError = err.message ?: "Message not admitted by room driver",
                        )
                    )
                }
            } else {
                // Keep exact eventId in pendingSendIntent so Retry is guaranteed idempotent on the gateway.
                _uiState.update { st ->
                    st.copy(
                        groupRooms = st.groupRooms.copy(
                            isSending = false,
                            pendingSendIntent = intent,
                            sendError = err.message ?: "Delivery unconfirmed -- tap Retry to resend safely",
                        )
                    )
                }
            }
        }
    }

    fun stopGroupRoom() {
        val roomId = _uiState.value.groupRooms.activeRoomId ?: return
        val profile = _uiState.value.activeProfileName
        viewModelScope.launch {
            _uiState.update { it.copy(groupRooms = it.groupRooms.copy(isStopping = true)) }
            runCatching {
                gatewayClient.stopGroupRoom(
                    roomId = roomId,
                    cancelId = "stop-${UUID.randomUUID()}",
                    profile = profile,
                )
            }.onFailure { err ->
                showTransientChatBanner(err.message ?: "Stop failed")
            }
            _uiState.update { it.copy(groupRooms = it.groupRooms.copy(isStopping = false)) }
            syncActiveGroupRoom(roomId)
        }
    }

    fun continueGroupDiscussion(discussionEventId: String) {
        val roomId = _uiState.value.groupRooms.activeRoomId ?: return
        val profile = _uiState.value.activeProfileName
        viewModelScope.launch {
            runCatching {
                gatewayClient.continueGroupRoom(
                    roomId = roomId,
                    discussionEventId = discussionEventId,
                    profile = profile,
                )
            }.onFailure { err ->
                showTransientChatBanner(err.message ?: "Could not continue discussion")
            }
            syncActiveGroupRoom(roomId)
        }
    }

    fun approveGroupTask(action: RoomPendingAction, choice: String) {
        val roomId = _uiState.value.groupRooms.activeRoomId ?: return
        val reqId = action.requestId ?: return
        val profile = _uiState.value.activeProfileName
        viewModelScope.launch {
            runCatching {
                gatewayClient.approveGroupTask(
                    roomId = roomId,
                    memberId = action.memberId,
                    taskId = action.taskId,
                    executionGeneration = action.executionGeneration,
                    choice = choice,
                    requestId = reqId,
                    profile = profile,
                )
            }.onFailure { err ->
                showTransientChatBanner(err.message ?: "Approval failed")
            }
            syncActiveGroupRoom(roomId)
        }
    }

    fun retryGroupTask(action: RoomPendingAction) {
        val roomId = _uiState.value.groupRooms.activeRoomId ?: return
        val profile = _uiState.value.activeProfileName
        viewModelScope.launch {
            runCatching {
                gatewayClient.retryGroupTask(
                    roomId = roomId,
                    taskId = action.taskId,
                    memberId = action.memberId.takeIf { it.isNotBlank() },
                    executionGeneration = action.executionGeneration.takeIf { it > 0 },
                    profile = profile,
                )
            }.onFailure { err ->
                showTransientChatBanner(err.message ?: "Retry failed")
            }
            syncActiveGroupRoom(roomId)
        }
    }

    fun discardGroupTask(action: RoomPendingAction) {
        val roomId = _uiState.value.groupRooms.activeRoomId ?: return
        val profile = _uiState.value.activeProfileName
        viewModelScope.launch {
            runCatching {
                gatewayClient.discardGroupTask(
                    roomId = roomId,
                    memberId = action.memberId,
                    taskId = action.taskId,
                    executionGeneration = action.executionGeneration,
                    profile = profile,
                )
            }.onFailure { err ->
                showTransientChatBanner(err.message ?: "Discard failed")
            }
            syncActiveGroupRoom(roomId)
        }
    }

    fun openGroupRoomSettings() {
        _uiState.update { it.copy(groupRooms = it.groupRooms.copy(roomSettingsSheetOpen = true)) }
    }

    fun dismissGroupRoomSettings() {
        _uiState.update { it.copy(groupRooms = it.groupRooms.copy(roomSettingsSheetOpen = false)) }
    }

    fun renameGroupRoom(newName: String) {
        val roomId = _uiState.value.groupRooms.activeRoomId ?: return
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        val profile = _uiState.value.activeProfileName
        viewModelScope.launch {
            _uiState.update { it.copy(groupRooms = it.groupRooms.copy(isUpdatingRoom = true)) }
            runCatching {
                gatewayClient.renameGroupRoom(
                    roomId = roomId,
                    eventId = "rename-${UUID.randomUUID()}",
                    name = trimmed,
                    profile = profile,
                )
            }.onSuccess { res ->
                _uiState.update { cur ->
                    cur.copy(
                        groupRooms = cur.groupRooms.copy(
                            isUpdatingRoom = false,
                            rooms = cur.groupRooms.rooms.map { if (it.roomId == roomId) res.room else it },
                        )
                    )
                }
                syncActiveGroupRoom(roomId)
            }.onFailure { err ->
                _uiState.update { it.copy(groupRooms = it.groupRooms.copy(isUpdatingRoom = false)) }
                showTransientChatBanner(err.message ?: "Rename failed")
            }
        }
    }

    fun updateGroupRoomContext(purpose: String, notes: String, routing: String, leadMemberId: String?) {
        val roomId = _uiState.value.groupRooms.activeRoomId ?: return
        val profile = _uiState.value.activeProfileName
        viewModelScope.launch {
            _uiState.update { it.copy(groupRooms = it.groupRooms.copy(isUpdatingRoom = true)) }
            runCatching {
                gatewayClient.setGroupRoomContext(
                    roomId = roomId,
                    eventId = "ctx-${UUID.randomUUID()}",
                    purpose = purpose.trim(),
                    notes = notes.trim(),
                    routing = routing,
                    leadMemberId = if (routing == "lead") leadMemberId else null,
                    profile = profile,
                )
            }.onSuccess {
                _uiState.update { it.copy(groupRooms = it.groupRooms.copy(isUpdatingRoom = false, roomSettingsSheetOpen = false)) }
                syncActiveGroupRoom(roomId)
            }.onFailure { err ->
                _uiState.update { it.copy(groupRooms = it.groupRooms.copy(isUpdatingRoom = false)) }
                showTransientChatBanner(err.message ?: "Failed to update room settings")
            }
        }
    }

    fun disbandGroupRoom() {
        val roomId = _uiState.value.groupRooms.activeRoomId ?: return
        val profile = _uiState.value.activeProfileName
        viewModelScope.launch {
            _uiState.update { it.copy(groupRooms = it.groupRooms.copy(isUpdatingRoom = true)) }
            runCatching {
                gatewayClient.disbandGroupRoom(
                    roomId = roomId,
                    cancelId = "disband-${UUID.randomUUID()}",
                    profile = profile,
                )
            }.onSuccess {
                stopGroupRoomPolling()
                perRoomDrafts.remove(roomId)
                val removedFiles = perRoomAttachments.remove(roomId).orEmpty() + _uiState.value.groupRooms.attachments
                if (removedFiles.isNotEmpty()) {
                    viewModelScope.launch(Dispatchers.IO) {
                        removedFiles.forEach { chip -> chip.localPath?.let { runCatching { File(it).delete() } } }
                    }
                }
                _uiState.update { cur ->
                    cur.copy(
                        groupRooms = cur.groupRooms.copy(
                            isUpdatingRoom = false,
                            roomSettingsSheetOpen = false,
                            activeRoomId = null,
                            activeRoomState = null,
                            activeRoomEvents = emptyList(),
                            downloadedAttachments = emptyMap(),
                            downloadingAttachmentIds = emptySet(),
                            attachments = emptyList(),
                            rooms = cur.groupRooms.rooms.filterNot { it.roomId == roomId },
                        )
                    )
                }
                navigateBackWorkspace()
                showTransientChatBanner("Group room disbanded")
            }.onFailure { err ->
                _uiState.update { it.copy(groupRooms = it.groupRooms.copy(isUpdatingRoom = false)) }
                showTransientChatBanner(err.message ?: "Could not disband room")
            }
        }
    }

    fun downloadGroupAttachment(eventId: String, attachmentId: String) {
        val roomId = _uiState.value.groupRooms.activeRoomId ?: return
        val key = "$eventId:$attachmentId"
        if (key in _uiState.value.groupRooms.downloadedAttachments ||
            key in _uiState.value.groupRooms.downloadingAttachmentIds
        ) {
            return
        }
        val profile = _uiState.value.activeProfileName
        viewModelScope.launch {
            _uiState.update { cur ->
                cur.copy(
                    groupRooms = cur.groupRooms.copy(
                        downloadingAttachmentIds = cur.groupRooms.downloadingAttachmentIds + key,
                    )
                )
            }
            runCatching {
                gatewayClient.downloadGroupAttachment(
                    roomId = roomId,
                    eventId = eventId,
                    attachmentId = attachmentId,
                    profile = profile,
                )
            }.onSuccess { downloaded ->
                _uiState.update { cur ->
                    val nextCache = LinkedHashMap(cur.groupRooms.downloadedAttachments)
                    nextCache[key] = downloaded
                    while (nextCache.size > 3) {
                        val oldest = nextCache.keys.firstOrNull() ?: break
                        nextCache.remove(oldest)
                    }
                    cur.copy(
                        groupRooms = cur.groupRooms.copy(
                            downloadedAttachments = nextCache,
                            downloadingAttachmentIds = cur.groupRooms.downloadingAttachmentIds - key,
                        )
                    )
                }
            }.onFailure { err ->
                _uiState.update { cur ->
                    cur.copy(
                        groupRooms = cur.groupRooms.copy(
                            downloadingAttachmentIds = cur.groupRooms.downloadingAttachmentIds - key,
                        )
                    )
                }
                showTransientChatBanner(err.message ?: "Attachment download failed")
            }
        }
    }

    // ── Priority 3: Full Bot CRUD, SOUL.md & Avatar Assets ───────────────────────────────────

    fun openCreateBotEditor() {
        _uiState.update { cur ->
            cur.copy(
                parity = cur.parity.copy(
                    botEditor = BotEditorUiState(
                        isOpen = true,
                        isCreateMode = true,
                        model = cur.activeModelLabel,
                        provider = cur.activeProviderName.orEmpty(),
                    )
                )
            )
        }
    }

    fun openEditBotEditor(profileName: String) {
        val target = profileName.trim().ifBlank { return }
        _uiState.update { cur ->
            val cachedAvatar = cur.parity.botAvatarCache[target]
            cur.copy(
                parity = cur.parity.copy(
                    botEditor = BotEditorUiState(
                        isOpen = true,
                        isCreateMode = false,
                        profileName = target,
                        avatarDataUrl = cachedAvatar,
                        isLoading = true,
                    )
                )
            )
        }
        viewModelScope.launch {
            val ctx = activeEndpointContext()
            val described = runCatching { gatewayClient.describeProfile(name = target, profile = target) }.getOrNull()
            val soulFromRest = if (ctx != null) {
                runCatching {
                    restClient.getProfileSoul(ctx.serverId, ctx.endpoint, target, ctx.allowInsecureLan).content
                }.getOrNull()
            } else null
            val avatarResp = runCatching { gatewayClient.getProfileAsset(name = target, asset = "avatar", profile = target) }.getOrNull()
            val avatarData = avatarResp?.takeIf { it.found }?.data
            _uiState.update { cur ->
                val nextCache = if (!avatarData.isNullOrBlank()) {
                    cur.parity.botAvatarCache + (target to avatarData)
                } else {
                    cur.parity.botAvatarCache
                }
                cur.copy(
                    parity = cur.parity.copy(
                        botAvatarCache = nextCache,
                        botEditor = cur.parity.botEditor.copy(
                            description = described?.description.orEmpty(),
                            soulMarkdown = soulFromRest ?: described?.soul.orEmpty(),
                            model = described?.model?.default.orEmpty(),
                            provider = described?.model?.provider.orEmpty(),
                            avatarDataUrl = avatarData ?: cur.parity.botEditor.avatarDataUrl,
                            isLoading = false,
                        )
                    )
                )
            }
        }
    }

    fun closeBotEditor() {
        _uiState.update { cur ->
            cur.copy(parity = cur.parity.copy(botEditor = BotEditorUiState(isOpen = false)))
        }
    }

    fun saveBotEditor(
        name: String,
        description: String,
        soulMarkdown: String,
        model: String,
        provider: String,
        cloneFrom: String?,
    ) {
        val editor = _uiState.value.parity.botEditor
        val targetName = if (editor.isCreateMode) name.trim() else editor.profileName.trim()
        if (targetName.isBlank()) {
            _uiState.update { cur ->
                cur.copy(parity = cur.parity.copy(botEditor = cur.parity.botEditor.copy(error = "Bot name is required.")))
            }
            return
        }
        _uiState.update { cur ->
            cur.copy(parity = cur.parity.copy(botEditor = cur.parity.botEditor.copy(isSaving = true, error = null)))
        }
        viewModelScope.launch {
            val ctx = activeEndpointContext()
            val result = runCatching {
                if (editor.isCreateMode) {
                    gatewayClient.createProfile(
                        com.hermes.android.protocol.model.ProfilesCreateParams(
                            name = targetName,
                            description = description.takeIf { it.isNotBlank() },
                            cloneFrom = cloneFrom?.takeIf { it.isNotBlank() },
                            soul = soulMarkdown.takeIf { it.isNotBlank() },
                            model = model.takeIf { it.isNotBlank() },
                            provider = provider.takeIf { it.isNotBlank() },
                            shareAuth = true,
                        )
                    )
                } else {
                    gatewayClient.configureProfile(
                        com.hermes.android.protocol.model.ProfilesConfigureParams(
                            profile = targetName,
                            name = targetName,
                            description = description,
                            soul = soulMarkdown,
                            model = model.takeIf { it.isNotBlank() },
                            provider = provider.takeIf { it.isNotBlank() },
                        )
                    )
                    if (ctx != null) {
                        runCatching {
                            restClient.updateProfileSoul(
                                serverId = ctx.serverId,
                                endpoint = ctx.endpoint,
                                name = targetName,
                                content = soulMarkdown,
                                allowInsecureLan = ctx.allowInsecureLan,
                            )
                        }
                    }
                }
                if (ctx != null) {
                    runCatching { refreshProfilesAndFlushOutbox(ctx.serverId) }
                }
            }
            result.onSuccess {
                _uiState.update { cur ->
                    cur.copy(parity = cur.parity.copy(botEditor = BotEditorUiState(isOpen = false)))
                }
                showTransientChatBanner(if (editor.isCreateMode) "Created bot '$targetName'" else "Saved bot '$targetName'")
            }.onFailure { err ->
                _uiState.update { cur ->
                    cur.copy(
                        parity = cur.parity.copy(
                            botEditor = cur.parity.botEditor.copy(
                                isSaving = false,
                                error = err.message ?: "Failed to save bot profile.",
                            )
                        )
                    )
                }
            }
        }
    }

    fun uploadBotAvatar(profileName: String, rawImageBytes: ByteArray) {
        val target = profileName.trim().ifBlank { return }
        viewModelScope.launch {
            val dataUrl = withContext(Dispatchers.Default) {
                com.hermes.android.ui.controlplane.BotAvatarEncoder.encodeSquareAvatarDataUrl(rawImageBytes, 256)
            }
            if (dataUrl.isNullOrBlank()) {
                showTransientChatBanner("Could not encode avatar image")
                return@launch
            }
            runCatching {
                gatewayClient.setProfileAsset(
                    com.hermes.android.protocol.model.ProfilesSetAssetParams(
                        profile = target,
                        name = target,
                        asset = "avatar",
                        data = dataUrl,
                    )
                )
            }.onSuccess {
                _uiState.update { cur ->
                    cur.copy(
                        parity = cur.parity.copy(
                            botAvatarCache = cur.parity.botAvatarCache + (target to dataUrl),
                            botEditor = if (cur.parity.botEditor.profileName == target) {
                                cur.parity.botEditor.copy(avatarDataUrl = dataUrl)
                            } else cur.parity.botEditor,
                        )
                    )
                }
                showTransientChatBanner("Updated avatar for $target")
            }.onFailure { err ->
                showTransientChatBanner(err.message ?: "Failed to upload avatar")
            }
        }
    }

    fun removeBotAvatar(profileName: String) {
        val target = profileName.trim().ifBlank { return }
        viewModelScope.launch {
            runCatching {
                gatewayClient.setProfileAsset(
                    com.hermes.android.protocol.model.ProfilesSetAssetParams(
                        profile = target,
                        name = target,
                        asset = "avatar",
                        clear = true,
                    )
                )
            }.onSuccess {
                _uiState.update { cur ->
                    cur.copy(
                        parity = cur.parity.copy(
                            botAvatarCache = cur.parity.botAvatarCache - target,
                            botEditor = if (cur.parity.botEditor.profileName == target) {
                                cur.parity.botEditor.copy(avatarDataUrl = null)
                            } else cur.parity.botEditor,
                        )
                    )
                }
                showTransientChatBanner("Removed avatar for $target")
            }.onFailure { err ->
                showTransientChatBanner(err.message ?: "Failed to remove avatar")
            }
        }
    }

    fun deleteBotProfile(profileName: String) {
        val target = profileName.trim()
        if (target.isBlank() || target.equals("default", ignoreCase = true)) return
        val locked = _uiState.value.lockedProfileName
        if (!locked.isNullOrBlank() && locked.equals(target, ignoreCase = true)) {
            _uiState.update { cur ->
                cur.copy(
                    parity = cur.parity.copy(
                        botEditor = cur.parity.botEditor.copy(
                            error = "Profile '$target' is locked. Unlock it in Settings → Security & Lock before deleting."
                        )
                    )
                )
            }
            return
        }
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            runCatching {
                restClient.deleteProfile(ctx.serverId, ctx.endpoint, target, ctx.allowInsecureLan)
            }.onSuccess {
                runCatching { store.database.profileDao().deleteProfile(ctx.serverId, target) }
                _uiState.update { cur ->
                    cur.copy(
                        parity = cur.parity.copy(
                            botAvatarCache = cur.parity.botAvatarCache - target,
                            botEditor = BotEditorUiState(isOpen = false),
                        )
                    )
                }
                runCatching { refreshProfilesAndFlushOutbox(ctx.serverId) }
                if (_uiState.value.activeProfileName == target) {
                    val fallback = _uiState.value.profiles.firstOrNull { it.name != target && it.isDefault }
                        ?: _uiState.value.profiles.firstOrNull { it.name != target }
                    if (fallback != null) {
                        openCanonicalBotChatInternal(fallback)
                    } else {
                        createNewChat()
                    }
                }
                showTransientChatBanner("Deleted bot '$target'")
            }.onFailure { err ->
                _uiState.update { cur ->
                    cur.copy(
                        parity = cur.parity.copy(
                            botEditor = cur.parity.botEditor.copy(error = err.message ?: "Delete failed")
                        )
                    )
                }
            }
        }
    }

    fun startFreshBotChat(profile: ProfileEntity) {
        val locked = _uiState.value.lockedProfileName
        if (!locked.isNullOrBlank() && !locked.equals(profile.name, ignoreCase = true)) {
            showTransientChatBanner("Profile locked to $locked. Unlock in Settings → Security & Lock.")
            return
        }
        profileSwitchJob?.cancel()
        val prevState = _uiState.value
        val prevServerId = prevState.activeServer?.serverId ?: profile.serverId
        saveSessionUsageSnapshot(prevState)
        savePersistedDraft(prevServerId, prevState.activeProfileName, prevState.activeSessionId, prevState.composerDraft)
        saveSessionAttachments(prevState.activeSessionId, prevState.attachments)
        inEphemeralNewChat = true
        pendingHydratingSessionId = null
        timelineJob?.cancel()
        timelineJob = null
        outboundObserverJob?.cancel()
        outboundObserverJob = null
        clearSmartReplySuggestion()
        _uiState.update { cur ->
            cur.copy(
                activeProfileName = profile.name,
                activeSessionId = null,
                activeSessionCwd = null,
                timeline = emptyList(),
                isGenerating = false,
                goneSessionRescue = null,
                pendingSessionMessages = emptyList(),
                outboundStatusBySubmissionId = emptyMap(),
                activeWorkspaceDestination = null,
                activeModelLabel = profile.model?.takeIf { it.isNotBlank() } ?: cur.activeModelLabel,
                activeProviderName = profile.provider?.takeIf { it.isNotBlank() } ?: cur.activeProviderName,
                modelOverrideActive = false,
                reasoningEffort = null,
                reasoningEffortWire = null,
                defaultReasoningEffort = null,
                composerDraft = "",
                attachments = emptyList(),
                artifacts = emptyList(),
                terminalStreams = emptyList(),
                filesGit = FilesGitUiState(),
                controlPlane = ControlPlaneUiState(),
                tier2 = cur.tier2.copy(
                    sessionControl = null,
                    backgroundTasks = emptyList(),
                    rollback = RollbackUiState(),
                ),
                parity = cur.parity.copy(
                    projects = ProjectsUiState(),
                    hostConfig = HostConfigUiState(),
                    gitBranches = emptyList(),
                    activeGitBranch = "",
                    gitActionMessage = null,
                    accountUsage = null,
                ),
                contextUsedTokens = 0L,
                sessionUsage = SessionUsageSnapshot(
                    sessionId = null,
                    model = profile.model?.takeIf { it.isNotBlank() } ?: cur.activeModelLabel,
                    provider = profile.provider?.takeIf { it.isNotBlank() } ?: cur.activeProviderName,
                    contextMaxTokens = cur.contextMaxTokens,
                ),
            )
        }
        attachSessionObservers(profile.serverId, profile.name)
        refreshRecentSessionsForActiveProfile()
        refreshActiveModelInfo()
        showTransientChatBanner("Started fresh Bot Chat on ${profile.displayName.ifBlank { profile.name }}")
    }

    // ── Priority 4: Projects Filter/CRUD, Threads & Workspace Move ───────────────────────────

    fun refreshProjects() {
        if (_uiState.value.connectionState !is ConnectionState.Connected) return
        val profile = _uiState.value.activeProfileName
        projectsRefreshJob?.cancel()
        projectsRefreshJob = viewModelScope.launch {
            _uiState.update { cur ->
                cur.copy(parity = cur.parity.copy(projects = cur.parity.projects.copy(isLoading = true, error = null)))
            }
            val tree = runCatching {
                gatewayClient.getProjectsTree(profile = profile, previewLimit = 10, sessionLimit = 100)
            }.getOrNull()
            if (tree != null) {
                _uiState.update { cur ->
                    cur.copy(
                        parity = cur.parity.copy(
                            projects = cur.parity.projects.copy(
                                projects = tree.projects,
                                selectedProjectId = cur.parity.projects.selectedProjectId ?: tree.activeId,
                                scopedSessionIds = tree.scopedSessionIds.toSet(),
                                isLoading = false,
                            )
                        )
                    )
                }
            } else {
                val listFallback = runCatching { gatewayClient.listProjects(profile = profile) }.getOrNull()
                _uiState.update { cur ->
                    val nodes = listFallback?.projects.orEmpty().map { p ->
                        com.hermes.android.protocol.model.ProjectTreeNode(
                            id = p.id,
                            label = p.name,
                            path = p.primaryPath ?: p.folders.firstOrNull()?.path,
                            color = p.color,
                            icon = p.icon,
                        )
                    }
                    cur.copy(
                        parity = cur.parity.copy(
                            projects = cur.parity.projects.copy(
                                projects = nodes,
                                selectedProjectId = cur.parity.projects.selectedProjectId ?: listFallback?.activeId,
                                isLoading = false,
                            )
                        )
                    )
                }
            }
        }
    }

    fun selectProjectFilter(projectId: String?) {
        val profile = _uiState.value.activeProfileName
        _uiState.update { cur ->
            val node = cur.parity.projects.projects.firstOrNull { it.id == projectId }
            val knownIds = node?.let { n ->
                buildSet {
                    addAll(n.sessionIds)
                    n.previewSessions.forEach { if (it.effectiveId.isNotBlank()) add(it.effectiveId) }
                    n.repos.forEach { repo ->
                        repo.groups.forEach { lane ->
                            lane.sessions.forEach { if (it.effectiveId.isNotBlank()) add(it.effectiveId) }
                        }
                    }
                }
            }.orEmpty()
            cur.copy(
                parity = cur.parity.copy(
                    projects = cur.parity.projects.copy(
                        selectedProjectId = projectId,
                        scopedSessionIds = if (projectId == null) emptySet() else knownIds,
                    )
                )
            )
        }
        if (_uiState.value.connectionState !is ConnectionState.Connected) return
        viewModelScope.launch {
            runCatching { gatewayClient.setActiveProject(projectId = projectId, profile = profile) }
            if (projectId != null) {
                val resp = runCatching {
                    gatewayClient.getProjectSessions(projectId = projectId, profile = profile, sessionLimit = 200)
                }.getOrNull()
                val fetched = resp?.project?.let { n ->
                    buildSet {
                        addAll(n.sessionIds)
                        n.previewSessions.forEach { if (it.effectiveId.isNotBlank()) add(it.effectiveId) }
                        n.repos.forEach { r -> r.groups.forEach { l -> l.sessions.forEach { if (it.effectiveId.isNotBlank()) add(it.effectiveId) } } }
                    }
                }
                if (fetched != null) {
                    _uiState.update { cur ->
                        if (cur.parity.projects.selectedProjectId != projectId) cur
                        else cur.copy(
                            parity = cur.parity.copy(
                                projects = cur.parity.projects.copy(scopedSessionIds = fetched)
                            )
                        )
                    }
                }
            }
        }
    }

    fun createProject(name: String, primaryPath: String?, description: String?) {
        val cleanName = name.trim().ifBlank { return }
        val profile = _uiState.value.activeProfileName
        viewModelScope.launch {
            runCatching {
                gatewayClient.createProject(
                    com.hermes.android.protocol.model.ProjectsCreateParams(
                        profile = profile,
                        name = cleanName,
                        primaryPath = primaryPath?.trim()?.takeIf { it.isNotBlank() },
                        folders = primaryPath?.trim()?.takeIf { it.isNotBlank() }?.let { listOf(it) },
                        description = description?.trim()?.takeIf { it.isNotBlank() },
                        use = true,
                    )
                )
            }.onSuccess {
                refreshProjects()
                showTransientChatBanner("Created project '$cleanName'")
            }.onFailure { err ->
                showTransientChatBanner(err.message ?: "Failed to create project")
            }
        }
    }

    fun renameProject(projectId: String, newName: String) {
        val cleanName = newName.trim().ifBlank { return }
        val profile = _uiState.value.activeProfileName
        viewModelScope.launch {
            runCatching {
                gatewayClient.updateProject(
                    com.hermes.android.protocol.model.ProjectsUpdateParams(
                        profile = profile,
                        id = projectId,
                        name = cleanName,
                    )
                )
            }.onSuccess {
                refreshProjects()
                showTransientChatBanner("Renamed project to '$cleanName'")
            }.onFailure { err ->
                showTransientChatBanner(err.message ?: "Failed to rename project")
            }
        }
    }

    fun deleteProject(projectId: String) {
        val profile = _uiState.value.activeProfileName
        viewModelScope.launch {
            runCatching {
                gatewayClient.deleteProject(projectId = projectId, profile = profile)
            }.onSuccess {
                if (_uiState.value.parity.projects.selectedProjectId == projectId) {
                    selectProjectFilter(null)
                }
                refreshProjects()
                showTransientChatBanner("Deleted project")
            }.onFailure { err ->
                showTransientChatBanner(err.message ?: "Failed to delete project")
            }
        }
    }

    fun moveSessionToWorkspace(sessionId: String, cwd: String) {
        val cleanCwd = cwd.trim().ifBlank { return }
        val profile = _uiState.value.activeProfileName
        viewModelScope.launch {
            val runtimeSid = resolveRuntimeSessionId(sessionId)
            val result = runCatching {
                try {
                    gatewayClient.mutateSession(
                        com.hermes.android.protocol.model.SessionMutateParams(
                            sessionId = runtimeSid,
                            requestId = "ws-${UUID.randomUUID()}",
                            operation = "workspace",
                            payload = kotlinx.serialization.json.buildJsonObject {
                                put("cwd", JsonPrimitive(cleanCwd))
                            },
                            profile = profile,
                        )
                    )
                    cleanCwd
                } catch (e: JsonRpcGatewayException) {
                    if (e.code != -32601) throw e
                    // Legacy fallback expects durable session_key (NOT runtime WS id).
                    val res = gatewayClient.moveSessionWorkspace(
                        sessionKey = sessionId,
                        cwd = cleanCwd,
                        profile = profile,
                    )
                    res.cwd.ifBlank { cleanCwd }
                }
            }
            result.onSuccess { resolvedCwd ->
                if (_uiState.value.activeSessionId == sessionId) {
                    _uiState.update { it.copy(activeSessionCwd = resolvedCwd) }
                }
                refreshProjects()
                showTransientChatBanner("Moved chat to $resolvedCwd")
            }.onFailure { err ->
                showTransientChatBanner(err.message ?: "Failed to move session workspace")
            }
        }
    }

    fun setActiveSessionCwd(cwd: String) {
        val sid = _uiState.value.activeSessionId ?: return
        val cleanCwd = cwd.trim().ifBlank { return }
        val profile = _uiState.value.activeProfileName
        viewModelScope.launch {
            runCatching {
                gatewayClient.setSessionCwd(
                    sessionId = resolveRuntimeSessionId(sid),
                    cwd = cleanCwd,
                    profile = profile,
                )
            }.onSuccess {
                _uiState.update { it.copy(activeSessionCwd = cleanCwd) }
                showTransientChatBanner("Session working dir set to $cleanCwd")
                refreshFilesAndGit(cleanCwd)
            }.onFailure { err ->
                showTransientChatBanner(err.message ?: "Failed to set working dir")
            }
        }
    }

    // ── Priority 5: Edit / Steer Queued Prompts & Edit/Regenerate Sent Messages ──────────────

    fun editQueuedPrompt(idempotencyKey: String, newText: String) {
        val trimmed = newText.trim().ifBlank { return }
        val entry = _uiState.value.pendingSessionMessages.firstOrNull { it.idempotencyKey == idempotencyKey } ?: return
        viewModelScope.launch {
            val admissionId = entry.admissionId?.takeIf { it.isNotBlank() }
            if (admissionId != null && _uiState.value.connectionState is ConnectionState.Connected) {
                val newSubmissionId = UUID.randomUUID().toString()
                runCatching {
                    gatewayClient.replaceQueuedPrompt(
                        com.hermes.android.protocol.model.PromptReplaceQueuedParams(
                            sessionId = resolveRuntimeSessionId(entry.sessionId),
                            profile = entry.profileName,
                            admissionId = admissionId,
                            submissionId = newSubmissionId,
                            text = trimmed,
                        )
                    )
                }.onSuccess { res ->
                    val nextAdmissionId = (res as? com.hermes.android.protocol.model.PromptSubmitResult.AdmissionStatus)
                        ?.admissionId?.takeIf { it.isNotBlank() } ?: admissionId
                    val updatedEntry = entry.copy(text = trimmed, admissionId = nextAdmissionId)
                    serverQueuedBySession[entry.sessionId]?.put(idempotencyKey, updatedEntry)
                    _uiState.update { cur ->
                        cur.copy(
                            pendingSessionMessages = cur.pendingSessionMessages.map {
                                if (it.idempotencyKey == idempotencyKey) updatedEntry else it
                            }
                        )
                    }
                    showTransientChatBanner("Updated queued prompt")
                }.onFailure { err ->
                    showTransientChatBanner(err.message ?: "Could not update queued prompt")
                }
                return@launch
            }

            // Local/offline outbox edit: persist updated text in OutboundActionDao & local TimelineItemEntity.
            val existingAction = store.database.outboundActionDao().getAction(idempotencyKey)
            if (existingAction != null) {
                val decoded = runCatching {
                    HermesJson.decodeFromString(PromptSubmitParams.serializer(), existingAction.payloadJson)
                }.getOrNull()
                if (decoded != null) {
                    val sanitizedParams = decoded.copy(text = DatabaseSecretGuard.redactSecrets(trimmed))
                    val nextPayload = HermesJson.encodeToString(PromptSubmitParams.serializer(), sanitizedParams)
                    runCatching {
                        store.database.outboundActionDao().enqueue(
                            existingAction.copy(payloadJson = nextPayload)
                        )
                    }
                }
                val serverId = _uiState.value.activeServer?.serverId
                if (serverId != null) {
                    val localItem = store.database.timelineDao().getItem(
                        serverId = serverId,
                        profileName = entry.profileName,
                        sessionId = entry.sessionId,
                        itemId = "user:$idempotencyKey",
                    )
                    if (localItem != null) {
                        runCatching {
                            store.database.timelineDao().upsertItemRaw(
                                localItem.copy(
                                    content = DatabaseSecretGuard.redactSecrets(trimmed),
                                    updatedAt = System.currentTimeMillis(),
                                )
                            )
                        }
                    }
                }
            }
            failedPendingBySession[entry.sessionId]?.get(idempotencyKey)?.let { failed ->
                failedPendingBySession[entry.sessionId]?.put(idempotencyKey, failed.copy(text = trimmed))
            }
            _uiState.update { cur ->
                cur.copy(
                    pendingSessionMessages = cur.pendingSessionMessages.map {
                        if (it.idempotencyKey == idempotencyKey) it.copy(text = trimmed) else it
                    }
                )
            }
            showTransientChatBanner("Updated pending message")
        }
    }

    fun steerQueuedPrompt(idempotencyKey: String) {
        val entry = _uiState.value.pendingSessionMessages.firstOrNull { it.idempotencyKey == idempotencyKey } ?: return
        val admissionId = entry.admissionId?.takeIf { it.isNotBlank() }
        val connected = _uiState.value.connectionState is ConnectionState.Connected
        viewModelScope.launch {
            if (admissionId != null && connected) {
                runCatching {
                    gatewayClient.steerQueuedPrompt(
                        sessionId = resolveRuntimeSessionId(entry.sessionId),
                        admissionId = admissionId,
                        profile = entry.profileName,
                    )
                }.onSuccess {
                    showTransientChatBanner("Steering active turn with queued message")
                }.onFailure { err ->
                    showTransientChatBanner(err.message ?: "Could not steer queued prompt")
                }
            } else if (connected) {
                retryPendingMessage(idempotencyKey)
            } else {
                showTransientChatBanner("Reconnect to steer queued message")
            }
        }
    }

    fun editAndResendSentMessage(item: com.hermes.android.database.entity.TimelineItemEntity, editedText: String) {
        val trimmed = editedText.trim().ifBlank { return }
        val state = _uiState.value
        val sid = state.activeSessionId ?: return
        val rowId = item.serverRowId ?: item.itemId.removePrefix("row:").toLongOrNull()
        viewModelScope.launch {
            if (state.connectionState is ConnectionState.Connected && !LocalSessionIds.isOfflinePlaceholder(sid)) {
                val submissionId = UUID.randomUUID().toString()
                val runtimeSid = resolveRuntimeSessionId(sid)
                val modelOverride = if (state.modelOverrideActive || !state.reasoningEffortWire.isNullOrBlank()) {
                    CanonicalModelOverride(
                        model = state.activeModelLabel,
                        provider = state.activeProviderName,
                        reasoning = state.reasoningEffortWire,
                    )
                } else null
                var useLegacyTruncate = false
                if (rowId != null) {
                    val serverId = state.activeServer?.serverId
                    val sessionRow = if (serverId != null) {
                        store.database.sessionDao().getSession(serverId, state.activeProfileName, sid)
                    } else null
                    val rewindOutcome = runCatching {
                        gatewayClient.mutateSession(
                            com.hermes.android.protocol.model.SessionMutateParams(
                                sessionId = runtimeSid,
                                requestId = "rewind-${UUID.randomUUID()}",
                                operation = "rewind",
                                expectedRevision = sessionRow?.revision?.takeIf { it > 0 },
                                expectedGeneration = sessionRow?.executionGeneration?.takeIf { it > 0 },
                                payload = kotlinx.serialization.json.buildJsonObject {
                                    put("target_message_id", JsonPrimitive(rowId))
                                },
                                profile = state.activeProfileName,
                            )
                        )
                    }
                    if (rewindOutcome.isFailure) {
                        val err = rewindOutcome.exceptionOrNull()
                        if (err is JsonRpcGatewayException && err.code == -32601) {
                            useLegacyTruncate = true
                        } else {
                            showTransientChatBanner(err?.message ?: "Rewind failed")
                            return@launch
                        }
                    }
                }
                runCatching {
                    gatewayClient.submitPrompt(
                        PromptSubmitParams(
                            sessionId = runtimeSid,
                            profile = state.activeProfileName,
                            text = trimmed,
                            submissionId = submissionId,
                            clarifyBatch = if (gatewayClient.backendClarifyBatch) true else null,
                            modelOverride = modelOverride,
                            truncateBeforeRowId = if (useLegacyTruncate) rowId else null,
                            confirmTruncate = if (useLegacyTruncate && rowId != null) true else null,
                        )
                    )
                }.onSuccess {
                    showTransientChatBanner("Edited message & rewound turn")
                    val serverId = state.activeServer?.serverId
                    if (serverId != null) {
                        val snap = runCatching {
                            gatewayClient.resumeSession(sessionId = sid, profile = state.activeProfileName, omitMessages = false)
                        }.getOrNull()
                        if (snap != null) {
                            coordinator.ingestSessionSnapshot(
                                serverId = serverId,
                                profileName = state.activeProfileName,
                                snapshot = snap,
                                targetSessionId = sid,
                                allowEmptyReconcile = true,
                            )
                        } else {
                            hydrateServerSessionHistoryIfConnected(serverId, state.activeProfileName, sid)
                        }
                    }
                }.onFailure { err ->
                    showTransientChatBanner(err.message ?: "Edit & resend failed")
                }
            } else {
                updateComposerDraft(trimmed)
                showTransientChatBanner("Loaded edited prompt into composer")
            }
        }
    }

    fun regenerateFromMessage(assistantItem: com.hermes.android.database.entity.TimelineItemEntity) {
        val timeline = _uiState.value.timeline
        val idx = timeline.indexOfFirst { it.itemId == assistantItem.itemId }
        val precedingUser = if (idx > 0) {
            timeline.subList(0, idx).lastOrNull { it.role.equals("user", ignoreCase = true) && it.content.isNotBlank() }
        } else {
            timeline.lastOrNull { it.role.equals("user", ignoreCase = true) && it.content.isNotBlank() }
        }
        if (precedingUser == null) {
            showTransientChatBanner("No preceding user prompt found to regenerate")
            return
        }
        editAndResendSentMessage(precedingUser, precedingUser.content)
    }

    // ── Priority 6: Git Write Operations & File Mutations ────────────────────────────────────

    fun refreshGitBranches() {
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            val repoPath = effectiveRepoPath()
            runCatching {
                restClient.gitListBranches(ctx.serverId, ctx.endpoint, repoPath, ctx.profile, ctx.allowInsecureLan)
            }.onSuccess { resp ->
                _uiState.update { cur ->
                    cur.copy(
                        parity = cur.parity.copy(
                            gitBranches = resp.branches,
                            activeGitBranch = resp.current.ifBlank { cur.filesGit.gitStatus.branch },
                        )
                    )
                }
            }
        }
    }

    private fun runGitWriteAction(label: String, action: suspend (EndpointCallContext) -> com.hermes.android.protocol.model.GitActionResult) {
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            _uiState.update { cur -> cur.copy(parity = cur.parity.copy(gitActionBusy = true, gitActionMessage = null)) }
            runCatching { action(ctx) }
                .onSuccess { res ->
                    if (!res.ok || !res.error.isNullOrBlank()) {
                        val errText = res.error?.takeIf { it.isNotBlank() }
                            ?: res.message?.takeIf { it.isNotBlank() }
                            ?: "$label failed"
                        _uiState.update { cur ->
                            cur.copy(parity = cur.parity.copy(gitActionBusy = false, gitActionMessage = errText))
                        }
                        return@onSuccess
                    }
                    val msg = res.url?.takeIf { it.isNotBlank() }?.let { "PR created: $it" }
                        ?: res.message?.takeIf { it.isNotBlank() }
                        ?: label
                    _uiState.update { cur ->
                        cur.copy(parity = cur.parity.copy(gitActionBusy = false, gitActionMessage = msg))
                    }
                    refreshFilesAndGit()
                    refreshGitBranches()
                }
                .onFailure { err ->
                    _uiState.update { cur ->
                        cur.copy(
                            parity = cur.parity.copy(
                                gitActionBusy = false,
                                gitActionMessage = err.message ?: "$label failed",
                            )
                        )
                    }
                }
        }
    }

    fun gitStageFile(file: String) = runGitWriteAction("Staged $file") { ctx ->
        restClient.gitStageFile(ctx.serverId, ctx.endpoint, file, effectiveRepoPath(), ctx.profile, ctx.allowInsecureLan)
    }

    fun gitUnstageFile(file: String) = runGitWriteAction("Unstaged $file") { ctx ->
        restClient.gitUnstageFile(ctx.serverId, ctx.endpoint, file, effectiveRepoPath(), ctx.profile, ctx.allowInsecureLan)
    }

    fun gitRevertFile(file: String) = runGitWriteAction("Discarded changes to $file") { ctx ->
        restClient.gitRevertFile(ctx.serverId, ctx.endpoint, file, effectiveRepoPath(), ctx.profile, ctx.allowInsecureLan)
    }

    fun gitCommit(message: String, push: Boolean) {
        val clean = message.trim().ifBlank { return }
        runGitWriteAction(if (push) "Committed & pushed" else "Committed") { ctx ->
            restClient.gitCommit(ctx.serverId, ctx.endpoint, clean, push, effectiveRepoPath(), ctx.profile, ctx.allowInsecureLan)
        }
    }

    fun gitPush() = runGitWriteAction("Pushed to remote") { ctx ->
        restClient.gitPush(ctx.serverId, ctx.endpoint, effectiveRepoPath(), ctx.profile, ctx.allowInsecureLan)
    }

    fun gitCreatePr() = runGitWriteAction("Pull request created") { ctx ->
        restClient.gitCreatePr(ctx.serverId, ctx.endpoint, effectiveRepoPath(), ctx.profile, ctx.allowInsecureLan)
    }

    fun gitSwitchBranch(branch: String) = runGitWriteAction("Switched to $branch") { ctx ->
        restClient.gitSwitchBranch(ctx.serverId, ctx.endpoint, branch, effectiveRepoPath(), ctx.profile, ctx.allowInsecureLan)
    }

    fun writeWorkspaceFile(path: String, content: String) {
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            val liveSessionId = _uiState.value.activeSessionId
                ?.takeUnless { LocalSessionIds.isOfflinePlaceholder(it) }
            runCatching {
                restClient.writeWorkspaceTextFile(
                    serverId = ctx.serverId,
                    endpoint = ctx.endpoint,
                    path = path,
                    content = content,
                    sessionId = liveSessionId,
                    profile = ctx.profile,
                    allowInsecureLan = ctx.allowInsecureLan,
                )
            }.onSuccess {
                _uiState.update { cur ->
                    cur.copy(
                        filesGit = if (cur.filesGit.previewFilePath == path) {
                            cur.filesGit.copy(previewFileContent = content)
                        } else cur.filesGit,
                        parity = cur.parity.copy(gitActionMessage = "Saved $path"),
                    )
                }
                refreshFilesAndGit()
            }.onFailure { err ->
                _uiState.update { cur ->
                    cur.copy(parity = cur.parity.copy(gitActionMessage = err.message ?: "Save failed"))
                }
            }
        }
    }

    fun createWorkspaceDirectory(path: String) {
        val clean = path.trim().ifBlank { return }
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            runCatching {
                restClient.createManagedDirectory(ctx.serverId, ctx.endpoint, clean, ctx.profile, ctx.allowInsecureLan)
            }.onSuccess {
                _uiState.update { cur -> cur.copy(parity = cur.parity.copy(gitActionMessage = "Created folder $clean")) }
                refreshFilesAndGit()
            }.onFailure { err ->
                _uiState.update { cur -> cur.copy(parity = cur.parity.copy(gitActionMessage = err.message ?: "mkdir failed")) }
            }
        }
    }

    fun deleteWorkspacePath(path: String, recursive: Boolean) {
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            runCatching {
                restClient.deleteManagedFile(ctx.serverId, ctx.endpoint, path, recursive, ctx.profile, ctx.allowInsecureLan)
            }.onSuccess {
                _uiState.update { cur -> cur.copy(parity = cur.parity.copy(gitActionMessage = "Deleted $path")) }
                refreshFilesAndGit()
            }.onFailure { err ->
                _uiState.update { cur -> cur.copy(parity = cur.parity.copy(gitActionMessage = err.message ?: "Delete failed")) }
            }
        }
    }

    fun uploadWorkspaceFile(targetDir: String, fileName: String, bytes: ByteArray, mimeType: String) {
        val cleanDir = targetDir.trim().trimEnd('/')
        val targetPath = if (cleanDir.isBlank() || cleanDir == ".") fileName else "$cleanDir/$fileName"
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            runCatching {
                restClient.uploadManagedFileStream(
                    serverId = ctx.serverId,
                    endpoint = ctx.endpoint,
                    targetPath = targetPath,
                    fileName = fileName,
                    bytes = bytes,
                    mimeType = mimeType,
                    overwrite = true,
                    profile = ctx.profile,
                    allowInsecureLan = ctx.allowInsecureLan,
                )
            }.onSuccess {
                _uiState.update { cur -> cur.copy(parity = cur.parity.copy(gitActionMessage = "Uploaded $fileName")) }
                refreshFilesAndGit()
            }.onFailure { err ->
                _uiState.update { cur -> cur.copy(parity = cur.parity.copy(gitActionMessage = err.message ?: "Upload failed")) }
            }
        }
    }

    // ── Priority 7: Host Config Schema, Raw YAML & Env Editor ────────────────────────────────

    fun refreshHostConfig() {
        hostConfigRefreshJob?.cancel()
        hostConfigRefreshJob = viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            _uiState.update { cur ->
                cur.copy(
                    parity = cur.parity.copy(
                        hostConfig = cur.parity.hostConfig.copy(isLoading = true, error = null)
                    )
                )
            }
            val results = kotlinx.coroutines.coroutineScope {
                val schemaDef = async { runCatching { restClient.getConfigSchema(ctx.serverId, ctx.endpoint, ctx.profile, ctx.allowInsecureLan) } }
                val valuesDef = async { runCatching { restClient.getConfig(ctx.serverId, ctx.endpoint, ctx.profile, ctx.allowInsecureLan) } }
                val rawDef = async { runCatching { restClient.getConfigRaw(ctx.serverId, ctx.endpoint, ctx.profile, ctx.allowInsecureLan) } }
                val envDef = async { runCatching { restClient.listEnvVars(ctx.serverId, ctx.endpoint, ctx.profile, ctx.allowInsecureLan) } }
                arrayOf(schemaDef.await(), valuesDef.await(), rawDef.await(), envDef.await())
            }
            @Suppress("UNCHECKED_CAST")
            val schemaRes = results[0] as Result<com.hermes.android.protocol.model.ConfigSchemaResponse>
            @Suppress("UNCHECKED_CAST")
            val valuesRes = results[1] as Result<JsonObject>
            @Suppress("UNCHECKED_CAST")
            val rawRes = results[2] as Result<com.hermes.android.protocol.model.ConfigRawResponse>
            @Suppress("UNCHECKED_CAST")
            val envRes = results[3] as Result<List<com.hermes.android.protocol.model.EnvVarRow>>
            val firstError = listOf(schemaRes, valuesRes, rawRes, envRes)
                .firstOrNull { it.isFailure }
                ?.exceptionOrNull()
                ?.message
            val allFailed = schemaRes.isFailure && valuesRes.isFailure && rawRes.isFailure && envRes.isFailure
            _uiState.update { cur ->
                cur.copy(
                    parity = cur.parity.copy(
                        hostConfig = cur.parity.hostConfig.copy(
                            schema = schemaRes.getOrNull() ?: cur.parity.hostConfig.schema,
                            configValues = valuesRes.getOrNull() ?: cur.parity.hostConfig.configValues,
                            rawYaml = rawRes.getOrNull()?.effectiveYaml ?: cur.parity.hostConfig.rawYaml,
                            envVars = envRes.getOrNull() ?: cur.parity.hostConfig.envVars,
                            isLoading = false,
                            error = if (allFailed) (firstError ?: "Failed to load host configuration") else null,
                        )
                    )
                )
            }
        }
    }

    fun updateHostConfigField(dotPath: String, value: kotlinx.serialization.json.JsonElement) {
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            _uiState.update { cur ->
                cur.copy(parity = cur.parity.copy(hostConfig = cur.parity.hostConfig.copy(isSaving = true, error = null, statusMessage = null)))
            }
            val patch = com.hermes.android.ui.controlplane.buildNestedConfigPatch(dotPath, value)
            runCatching {
                restClient.updateConfig(ctx.serverId, ctx.endpoint, patch, ctx.profile, ctx.allowInsecureLan)
            }.onSuccess {
                _uiState.update { cur ->
                    cur.copy(parity = cur.parity.copy(hostConfig = cur.parity.hostConfig.copy(isSaving = false, statusMessage = "Saved $dotPath")))
                }
                refreshHostConfig()
            }.onFailure { err ->
                _uiState.update { cur ->
                    cur.copy(parity = cur.parity.copy(hostConfig = cur.parity.hostConfig.copy(isSaving = false, error = err.message ?: "Save failed")))
                }
            }
        }
    }

    fun saveHostConfigRawYaml(yaml: String) {
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            _uiState.update { cur ->
                cur.copy(parity = cur.parity.copy(hostConfig = cur.parity.hostConfig.copy(isSaving = true, error = null, statusMessage = null)))
            }
            runCatching {
                restClient.updateConfigRaw(ctx.serverId, ctx.endpoint, yaml, ctx.profile, ctx.allowInsecureLan)
            }.onSuccess {
                _uiState.update { cur ->
                    cur.copy(parity = cur.parity.copy(hostConfig = cur.parity.hostConfig.copy(isSaving = false, rawYaml = yaml, statusMessage = "Saved config.yaml")))
                }
                refreshHostConfig()
            }.onFailure { err ->
                _uiState.update { cur ->
                    cur.copy(parity = cur.parity.copy(hostConfig = cur.parity.hostConfig.copy(isSaving = false, error = err.message ?: "YAML save failed")))
                }
            }
        }
    }

    fun saveHostEnvVar(key: String, value: String) {
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            runCatching {
                restClient.setEnvVar(ctx.serverId, ctx.endpoint, key, value, ctx.profile, false, ctx.allowInsecureLan)
            }.onSuccess {
                _uiState.update { cur ->
                    cur.copy(parity = cur.parity.copy(hostConfig = cur.parity.hostConfig.copy(statusMessage = "Updated $key")))
                }
                refreshHostConfig()
            }.onFailure { err ->
                _uiState.update { cur ->
                    cur.copy(parity = cur.parity.copy(hostConfig = cur.parity.hostConfig.copy(error = err.message ?: "Env update failed")))
                }
            }
        }
    }

    fun deleteHostEnvVar(key: String) {
        viewModelScope.launch {
            val ctx = activeEndpointContext() ?: return@launch
            runCatching {
                restClient.deleteEnvVar(ctx.serverId, ctx.endpoint, key, ctx.profile, ctx.allowInsecureLan)
            }.onSuccess {
                _uiState.update { cur ->
                    cur.copy(parity = cur.parity.copy(hostConfig = cur.parity.hostConfig.copy(statusMessage = "Removed $key")))
                }
                refreshHostConfig()
            }.onFailure { err ->
                _uiState.update { cur ->
                    cur.copy(parity = cur.parity.copy(hostConfig = cur.parity.hostConfig.copy(error = err.message ?: "Env delete failed")))
                }
            }
        }
    }

    // ── Priority 8: Fast Mode Toggle, Per-Model Presets & Live Account Usage ─────────────────

    private fun syncFastModeToActiveSession(enabled: Boolean) {
        val state = _uiState.value
        if (state.connectionState !is ConnectionState.Connected) return
        val sid = state.activeSessionId?.takeUnless { LocalSessionIds.isOfflinePlaceholder(it) } ?: return
        val runtimeSid = resolveRuntimeSessionId(sid)
        val profile = state.activeProfileName
        viewModelScope.launch {
            runCatching {
                gatewayClient.setSessionConfig(
                    sessionId = runtimeSid,
                    key = "service_tier",
                    value = JsonPrimitive(if (enabled) "fast" else "normal"),
                    profile = profile,
                )
            }
        }
    }

    fun setFastMode(enabled: Boolean) {
        val currentModel = _uiState.value.activeModelLabel
        val wire = _uiState.value.reasoningEffortWire
        _uiState.update { cur ->
            cur.copy(parity = cur.parity.copy(fastModeEnabled = enabled))
        }
        syncFastModeToActiveSession(enabled)
        if (currentModel.isNotBlank()) {
            viewModelScope.launch {
                runCatching {
                    settingsRepository.saveModelPreset(
                        currentModel,
                        ModelPreset(reasoningEffortWire = wire, fastMode = enabled),
                    )
                }
            }
        }
    }

    fun refreshAccountUsage() {
        val state = _uiState.value
        if (state.connectionState !is ConnectionState.Connected) return
        val sid = state.activeSessionId?.takeIf { !LocalSessionIds.isOfflinePlaceholder(it) } ?: return
        accountUsageRefreshJob?.cancel()
        accountUsageRefreshJob = viewModelScope.launch {
            runCatching {
                gatewayClient.getSessionAccountUsage(
                    sessionId = resolveRuntimeSessionId(sid),
                    profile = state.activeProfileName,
                )
            }.onSuccess { usage ->
                _uiState.update { cur ->
                    cur.copy(parity = cur.parity.copy(accountUsage = usage))
                }
            }
        }
    }

    // ── Priority 9: Gateway Notice Banners & OIDC PKCE Browser Sign-In ───────────────────────

    fun dismissGatewayNotice(key: String) {
        gatewayNoticeTimers.remove(key)?.cancel()
        _uiState.update { cur ->
            cur.copy(parity = cur.parity.copy(gatewayNotices = cur.parity.gatewayNotices - key))
        }
    }

    suspend fun loginWithOidcLoopback(
        endpointUrl: String,
        providerHint: String? = null,
        allowInsecureLan: Boolean = false,
        launchBrowser: (String) -> Boolean,
    ): PairOutcome {
        val cleanUrl = endpointUrl.trim().trimEnd('/')
        val parsedUrl = cleanUrl.toHttpUrlOrNull()
            ?: return PairOutcome.Failure(null, "Invalid server URL.")
        val host = parsedUrl.host.lowercase()
        val kind = when {
            host.endsWith(".ts.net") || host.startsWith("100.") -> EndpointKind.TAILSCALE
            host == "localhost" || host == "127.0.0.1" || host == "::1" ||
                host.endsWith(".local") || host.startsWith("192.168.") || host.startsWith("10.") ||
                Regex("""^172\.(1[6-9]|2\d|3[01])\.""").containsMatchIn(host) -> EndpointKind.LAN
            else -> EndpointKind.PUBLIC
        }
        val descriptor = EndpointDescriptor(url = cleanUrl, kind = kind)
        try {
            com.hermes.android.protocol.security.LanSecurityPolicy.validate(descriptor, allowInsecureLan)
        } catch (err: com.hermes.android.protocol.security.SecurityPolicyException) {
            return PairOutcome.Failure(null, err.message ?: "Blocked by transport security policy.")
        }
        val pkce = com.hermes.android.security.OidcLoopbackAuth.generatePkceSession()
        val callback = try {
            com.hermes.android.security.OidcLoopbackAuth.awaitLoopbackCallback { redirectUri ->
                val authorizeUrl = com.hermes.android.security.OidcLoopbackAuth.buildAuthorizeUrl(
                    hostOrigin = cleanUrl,
                    redirectUri = redirectUri,
                    pkce = pkce,
                    providerHint = providerHint,
                )
                if (!launchBrowser(authorizeUrl)) {
                    throw IllegalStateException("No browser available to open sign-in page")
                }
            }
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (err: Throwable) {
            return PairOutcome.Failure(null, err.message ?: "Browser sign-in timed out or was cancelled.")
        }
        if (!callback.error.isNullOrBlank()) {
            return PairOutcome.Failure(null, "Sign-in returned error: ${callback.error}")
        }
        if (callback.code.isNullOrBlank() || callback.state != pkce.state) {
            return PairOutcome.Failure(null, "OIDC state verification failed.")
        }
        val outcome = restClient.exchangeNativeOidcCode(
            endpoint = descriptor,
            code = callback.code,
            codeVerifier = pkce.codeVerifier,
            providerHint = providerHint,
            allowInsecureLan = allowInsecureLan,
        )
        if (outcome is PairOutcome.Success) {
            persistPairedHost(outcome.response, descriptor, allowInsecureLan)
        }
        return outcome
    }
}

class HermesShellViewModelFactory(
    private val store: HermesDatabaseStore,
    private val credentialStore: DeviceCredentialStore,
    private val restClient: HermesRestClient,
    private val gatewayClient: JsonRpcGatewayClient,
    private val settingsRepository: SettingsRepository,
    private val onPrivacyCurtainChanged: ((active: Boolean) -> Unit)? = null,
    private val draftStore: DraftStore? = null,
    private val slashUsageStore: SlashUsageStore? = null,
    private val profileLockStore: ProfileLockStore? = null,
    private val serverTransportAuthStore: com.hermes.android.security.ServerTransportAuthStore? = null,
    private val onBackgroundApprovalArrived: ((requestId: String, profileName: String, sessionId: String?, title: String, preview: String) -> Unit)? = null,
    private val onBackgroundReplyArrived: ((profileName: String, sessionId: String, title: String, preview: String) -> Unit)? = null,
    private val onBackgroundLiveTurnUpdate: ((active: Boolean, title: String, statusText: String, progress: Int?, sessionId: String?, profileName: String?) -> Unit)? = null,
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
            draftStore = draftStore,
            slashUsageStore = slashUsageStore,
            profileLockStore = profileLockStore,
            serverTransportAuthStore = serverTransportAuthStore,
            onBackgroundApprovalArrived = onBackgroundApprovalArrived,
            onBackgroundReplyArrived = onBackgroundReplyArrived,
            onBackgroundLiveTurnUpdate = onBackgroundLiveTurnUpdate,
        ) as T
    }
}
