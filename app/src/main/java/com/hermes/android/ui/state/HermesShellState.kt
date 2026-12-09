package com.hermes.android.ui.state

import com.hermes.android.audio.VoiceSessionState
import com.hermes.android.audio.dictation.DictationState
import com.hermes.android.audio.readaloud.ReadAloudState
import com.hermes.android.data.repository.GatewaySessionCoordinator
import com.hermes.android.database.entity.PendingServerRequestEntity
import com.hermes.android.database.entity.ProfileEntity
import com.hermes.android.database.entity.ServerEntity
import com.hermes.android.database.entity.SessionEntity
import com.hermes.android.database.entity.TimelineItemEntity
import com.hermes.android.protocol.model.CompletionItem
import com.hermes.android.protocol.model.SkinPayload
import com.hermes.android.protocol.ws.ConnectionState
import com.hermes.android.ui.controlplane.ConnectionDiagnosticsState
import com.hermes.android.ui.controlplane.ControlPlaneUiState
import com.hermes.android.ui.controlplane.VoiceSetupUiState
import com.hermes.android.ui.dock.ComposerAttachmentChip
import com.hermes.android.ui.dock.ComposerTriggerDetector
import com.hermes.android.ui.theme.BuiltinSkins
import com.hermes.android.ui.workspace.ArtifactItem
import com.hermes.android.ui.workspace.CommandCenterUiState
import com.hermes.android.ui.workspace.FilesGitUiState
import com.hermes.android.ui.workspace.TerminalStreamEntry

enum class LiveDockState {
    TEXT_COMPOSER,
    ACTIVE_MINI_BAR,
    FULL_VOICE_STAGE,
}

enum class WorkspaceDestination(
    val title: String,
    val subtitle: String,
    val isSessionAttached: Boolean,
) {
    HOME("Home", "Now board & bots", false),
    GROUP_ROOM("Group Room", "Multi-bot discussion", false),
    KANBAN("Kanban", "Tasks & agent board", false),
    COMMAND_CENTER("Command Center", "Subagents & workers", true),
    FILES_GIT("Files & Git", "Workspace browser", true),
    ARTIFACTS("Artifacts & Diffs", "Outputs & patches", true),
    TERMINAL("Terminal Output", "Live command streams", true),
    STARMAP("Starmap", "Skills & memory graph", false),
    CRON("Cron Jobs", "Scheduled runs", false),
    SKILLS_MCP("Skills & MCP", "Tools & servers", false),
    MEMORY("Memory", "Persistent knowledge", false),
    CONNECTORS("Connectors", "Messaging & webhooks", false),
    ANALYTICS("Analytics", "Usage & billing", false),
    HOST_CONFIG("Host Config", "Schema, YAML & .env", false),
    LOGS("Host Logs", "Agent & gateway logs", false),
    VAULT_LOGINS("Saved Logins", "Gateway credential vault", false),
    SETTINGS("Settings", "Theme, hosts & privacy", false),
    PAIRING("Pair Host", "QR & manual code", false),
}

enum class ContextPaneTab(val label: String) {
    AGENTS("Agents"),
    FILES("Files"),
    MAP("Map"),
}

data class GoneSessionRescue(
    val sessionId: String,
    val reason: String,
)

data class ModelChoiceItem(
    val modelId: String,
    val displayName: String,
    val providerId: String = "",
    val providerLabel: String = "",
)

data class SessionUsageSnapshot(
    val sessionId: String? = null,
    val model: String = "",
    val provider: String? = null,
    val inputTokens: Long = 0L,
    val outputTokens: Long = 0L,
    val cacheReadTokens: Long = 0L,
    val cacheWriteTokens: Long = 0L,
    val reasoningTokens: Long = 0L,
    val totalTokens: Long = 0L,
    val contextUsedTokens: Long = 0L,
    val contextMaxTokens: Long = 0L,
    val compressionCount: Int = 0,
    val apiCallCount: Int = 0,
    val toolCallCount: Int = 0,
    val messageCount: Int = 0,
    val estimatedCostUsd: Double = 0.0,
    val actualCostUsd: Double = 0.0,
    val avgLatencySeconds: Double? = null,
    val tokensPerSecond: Double? = null,
    val cacheHitPercent: Int? = null,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
)

data class PendingMessageEntry(
    val idempotencyKey: String,
    val sessionId: String,
    val profileName: String,
    val text: String,
    val status: String, // "queued" | "in_flight" | "failed"
    val isSessionNotOwned: Boolean = false,
    val errorDetail: String? = null,
    val createdAt: Long = 0L,
    val admissionId: String? = null,
)

data class SmartReplySuggestion(
    val sessionId: String,
    val text: String,
)

data class VaultUiState(
    val logins: List<com.hermes.android.protocol.model.VaultLogin> = emptyList(),
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val removingId: String? = null,
    val errorMessage: String? = null,
    val statusMessage: String? = null,
    val boundServerId: String? = null,
    val boundProfileName: String? = null,
)

enum class SmartRepliesPluginStatus {
    UNKNOWN,
    READY,
    NOT_INSTALLED,
    INSTALLING,
    NEEDS_RESTART,
}

/**
 * Held above tablet collapse conditionals so hiding the Right Context Pane never cancels or loses
 * streaming subagent/terminal/artifact state (`docs/DESIGN.md` §5.2).
 */
data class ContextPaneState(
    val selectedTab: ContextPaneTab = ContextPaneTab.AGENTS,
    val activeSubagentCount: Int = 0,
    val liveStreamLines: List<String> = emptyList(),
    val selectedArtifactPath: String? = null,
)

data class HermesShellUiState(
    val activeSkin: SkinPayload = BuiltinSkins.nous,
    val connectionState: ConnectionState = ConnectionState.Disconnected,
    val serversLoaded: Boolean = true,
    val suppressInitialConnectBanner: Boolean = false,
    val activeServer: ServerEntity? = null,
    val servers: List<ServerEntity> = emptyList(),
    val profiles: List<ProfileEntity> = emptyList(),
    val activeProfileName: String = "default",
    val preferredVoiceProfile: String? = null,
    val lockedProfileName: String? = null,
    val sessions: List<SessionEntity> = emptyList(),
    val activeSessionId: String? = null,
    val activeSessionCwd: String? = null,
    val timeline: List<TimelineItemEntity> = emptyList(),
    val isGenerating: Boolean = false,
    val queuedPromptCount: Int = 0,
    val activeModelLabel: String = "hermes-agent",
    val activeProviderName: String? = null,
    val modelOverrideActive: Boolean = false,
    val reasoningEffort: String? = null,
    val reasoningEffortWire: String? = null,
    val defaultReasoningEffort: String? = null,
    val contextUsedTokens: Long = 0L,
    val contextMaxTokens: Long = 0L,
    val availableModelOptions: List<ModelChoiceItem> = emptyList(),
    val starredModels: Set<String> = emptySet(),
    val modelPickerOpen: Boolean = false,
    val isLoadingModels: Boolean = false,
    val usageModalOpen: Boolean = false,
    val sessionUsage: SessionUsageSnapshot = SessionUsageSnapshot(),
    val isCompressing: Boolean = false,
    val isHistoryLoading: Boolean = false,
    val unreadDividerItemId: String? = null,
    val chatActionBanner: String? = null,
    val composerDraft: String = "",
    val attachments: List<ComposerAttachmentChip> = emptyList(),
    val slashCompletions: List<CompletionItem> = ComposerTriggerDetector.defaultBuiltinSlashItems,
    val pathCompletions: List<CompletionItem> = emptyList(),
    val sessionSearchQuery: String = "",
    val goneSessionRescue: GoneSessionRescue? = null,
    val roamingMessage: String? = null,
    val voiceDisconnectedBanner: String? = null,
    val dockState: LiveDockState = LiveDockState.TEXT_COMPOSER,
    val inlineVoiceKeyboardOpen: Boolean = false,
    val voiceState: VoiceSessionState = VoiceSessionState(),
    val dictationState: DictationState = DictationState(),
    val readAloudState: ReadAloudState = ReadAloudState(),
    val connectionDiagnostics: ConnectionDiagnosticsState = ConnectionDiagnosticsState(),
    val draftSessionIds: Set<String> = emptySet(),
    val outboundStatusBySubmissionId: Map<String, String> = emptyMap(),
    val pendingSessionMessages: List<PendingMessageEntry> = emptyList(),
    val smartStartEnabled: Boolean = false,
    val smartStartInstruction: String = com.hermes.android.protocol.model.SmartStartSeedBuilder.DEFAULT_INSTRUCTION,
    val shortAnswersEnabled: Boolean = false,
    val readingPreferences: com.hermes.android.ui.theme.ReadingPreferences = com.hermes.android.ui.theme.ReadingPreferences.DEFAULT,
    val customThemes: List<com.hermes.android.ui.theme.CustomTheme> = emptyList(),
    val smartRepliesEnabled: Boolean = true,
    val smartReplySuggestion: SmartReplySuggestion? = null,
    val smartRepliesPluginStatus: SmartRepliesPluginStatus = SmartRepliesPluginStatus.UNKNOWN,
    val smartRepliesStatusNote: String? = null,
    val pendingLaneARequests: List<PendingServerRequestEntity> = emptyList(),
    val activeLaneBPrompt: GatewaySessionCoordinator.VolatileLaneBPrompt? = null,
    val activeWorkspaceDestination: WorkspaceDestination? = null,
    val workspaceHubOpen: Boolean = false,
    val rightContextPaneOpen: Boolean = true,
    val contextPaneState: ContextPaneState = ContextPaneState(),
    val commandCenter: CommandCenterUiState = CommandCenterUiState(),
    val filesGit: FilesGitUiState = FilesGitUiState(),
    val artifacts: List<ArtifactItem> = emptyList(),
    val activeArtifact: ArtifactItem? = null,
    val terminalStreams: List<TerminalStreamEntry> = emptyList(),
    val controlPlane: ControlPlaneUiState = ControlPlaneUiState(),
    val voiceSetup: VoiceSetupUiState = VoiceSetupUiState(),
    val softWrapDiffs: Boolean = true,
    val showPairingScreen: Boolean = false,
    val launchedFromVoiceShortcut: Boolean = false,
    val micPermissionGranted: Boolean = false,
    val tier2: Tier2SessionState = Tier2SessionState(),
    val groupRooms: GroupRoomsUiState = GroupRoomsUiState(),
    val parity: ParityRoadmapUiState = ParityRoadmapUiState(),
    val vault: VaultUiState = VaultUiState(),
    val interactiveCardsEnabled: Boolean = true,
    val answeredAgentScreenCallIds: Set<String> = emptySet(),
    val gatewayPluginCards: List<com.hermes.android.protocol.model.GatewayPluginCardRequest> = emptyList(),
) {
    val activeProfile: ProfileEntity?
        get() = profiles.firstOrNull { it.name == activeProfileName } ?: profiles.firstOrNull()

    /**
     * Voice profile used for Home / Live Voice calls, intentionally decoupled from [activeProfileName]
     * so choosing a dedicated voice profile never switches the user's text chats.
     */
    val effectiveVoiceProfileName: String
        get() = preferredVoiceProfile?.takeIf { pref ->
            pref.isNotBlank() && (profiles.isEmpty() || profiles.any { it.name == pref })
        } ?: activeProfileName

    val effectiveVoiceProfile: ProfileEntity?
        get() = profiles.firstOrNull { it.name == effectiveVoiceProfileName } ?: activeProfile

    val activeSession: SessionEntity?
        get() = sessions.firstOrNull { it.sessionId == activeSessionId }

    val totalCrossProfileUnread: Int
        get() = profiles.sumOf { it.unreadCount }

    val totalCrossProfileOpenRequests: Int
        get() = profiles.sumOf { it.openRequestCount }

    /** Strictly foreground-session Lane A requests for the CardStack (`docs/DESIGN.md` §7.1). */
    val foregroundLaneARequests: List<PendingServerRequestEntity>
        get() = pendingLaneARequests.filter {
            it.status == "pending" &&
                it.profileName == activeProfileName &&
                it.sessionId == activeSessionId
        }
}
