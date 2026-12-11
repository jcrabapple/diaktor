package com.hermes.android.ui.state

import com.hermes.android.database.entity.ProfileEntity
import com.hermes.android.database.entity.TimelineItemEntity
import com.hermes.android.protocol.client.PairOutcome
import com.hermes.android.protocol.model.ConfigSchemaResponse
import com.hermes.android.protocol.model.EnvVarRow
import com.hermes.android.protocol.model.NotificationShowPayload
import com.hermes.android.protocol.model.ProjectTreeNode
import com.hermes.android.protocol.model.SessionAccountUsage
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

@Serializable
data class ModelPreset(
    val reasoningEffortWire: String? = null,
    val fastMode: Boolean = false,
)

data class BotEditorUiState(
    val isOpen: Boolean = false,
    val isCreateMode: Boolean = false,
    val profileName: String = "",
    val description: String = "",
    val soulMarkdown: String = "",
    val model: String = "",
    val provider: String = "",
    val cloneFrom: String? = null,
    val avatarDataUrl: String? = null,
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val error: String? = null,
)

data class ProjectsUiState(
    val projects: List<ProjectTreeNode> = emptyList(),
    val selectedProjectId: String? = null,
    val scopedSessionIds: Set<String> = emptySet(),
    val isLoading: Boolean = false,
    val error: String? = null,
)

data class HostConfigUiState(
    val schema: ConfigSchemaResponse = ConfigSchemaResponse(),
    val configValues: JsonObject = JsonObject(emptyMap()),
    val rawYaml: String = "",
    val envVars: List<EnvVarRow> = emptyList(),
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val statusMessage: String? = null,
    val error: String? = null,
)

data class ParityRoadmapUiState(
    val botEditor: BotEditorUiState = BotEditorUiState(),
    val botAvatarCache: Map<String, String> = emptyMap(),
    val projects: ProjectsUiState = ProjectsUiState(),
    val hostConfig: HostConfigUiState = HostConfigUiState(),
    val gitBranches: List<String> = emptyList(),
    val activeGitBranch: String = "",
    val gitActionBusy: Boolean = false,
    val gitActionMessage: String? = null,
    val accountUsage: SessionAccountUsage? = null,
    val fastModeEnabled: Boolean = false,
    val modelPresets: Map<String, ModelPreset> = emptyMap(),
    val gatewayNotices: Map<String, NotificationShowPayload> = emptyMap(),
    val wearCompanion: com.hermes.android.wear.WearCompanionUiState = com.hermes.android.wear.WearCompanionUiState(
        isSupported = com.hermes.android.wear.FlavorWearBridge.IS_SUPPORTED,
    ),
)

/**
 * Bundled action callbacks for Peer-Client Parity Roadmap features (Priorities 3–9),
 * keeping [com.hermes.android.ui.shell.InstrumentDeckShell] and [com.hermes.android.MainActivity]
 * concise and safely below JVM method bytecode limits.
 */
data class ParityRoadmapActions(
    val onCreateBot: () -> Unit = {},
    val onEditBot: (String) -> Unit = {},
    val onDismissBotEditor: () -> Unit = {},
    val onSaveBotEditor: (
        name: String,
        description: String,
        soulMarkdown: String,
        model: String,
        provider: String,
        cloneFrom: String?,
    ) -> Unit = { _, _, _, _, _, _ -> },
    val onPickBotAvatar: () -> Unit = {},
    val onRemoveBotAvatar: () -> Unit = {},
    val onDeleteBotProfile: (String) -> Unit = {},
    val onStartFreshBotChat: (ProfileEntity) -> Unit = {},
    val onSelectProjectFilter: (String?) -> Unit = {},
    val onCreateProject: (name: String, primaryPath: String?, description: String?) -> Unit = { _, _, _ -> },
    val onRenameProject: (projectId: String, newName: String) -> Unit = { _, _ -> },
    val onDeleteProject: (projectId: String) -> Unit = {},
    val onMoveSessionWorkspace: (sessionId: String, cwd: String) -> Unit = { _, _ -> },
    val onEditQueuedPrompt: ((idempotencyKey: String, newText: String) -> Unit)? = null,
    val onSteerQueuedPrompt: ((idempotencyKey: String) -> Unit)? = null,
    val onEditSentMessage: ((item: TimelineItemEntity, editedText: String) -> Unit)? = null,
    val onRegenerateMessage: ((TimelineItemEntity) -> Unit)? = null,
    val onGitStage: ((String) -> Unit)? = null,
    val onGitUnstage: ((String) -> Unit)? = null,
    val onGitRevert: ((String) -> Unit)? = null,
    val onGitCommit: ((message: String, push: Boolean) -> Unit)? = null,
    val onGitPush: (() -> Unit)? = null,
    val onGitCreatePr: (() -> Unit)? = null,
    val onGitSwitchBranch: ((String) -> Unit)? = null,
    val onWriteWorkspaceFile: ((path: String, content: String) -> Unit)? = null,
    val onCreateWorkspaceFolder: ((path: String) -> Unit)? = null,
    val onDeleteWorkspacePath: ((path: String, recursive: Boolean) -> Unit)? = null,
    val onUploadWorkspaceFile: ((targetDir: String) -> Unit)? = null,
    val onSetSessionCwd: ((String) -> Unit)? = null,
    val onRefreshHostConfig: () -> Unit = {},
    val onUpdateHostConfigField: (path: String, value: JsonElement) -> Unit = { _, _ -> },
    val onSaveHostConfigRawYaml: (String) -> Unit = {},
    val onSaveHostEnvVar: (key: String, value: String) -> Unit = { _, _ -> },
    val onDeleteHostEnvVar: (key: String) -> Unit = {},
    val onToggleFastMode: ((Boolean) -> Unit)? = null,
    val onLockClarifyAnswer: ((requestId: String, questionId: String, answer: String?) -> Unit)? = null,
    val onDismissGatewayNotice: (String) -> Unit = {},
    val onLoginWithOidc: (suspend (url: String, providerHint: String?, allowLan: Boolean) -> PairOutcome)? = null,
    val onToggleShortAnswers: (Boolean) -> Unit = {},
    val onUpdateReadingPreferences: (com.hermes.android.ui.theme.ReadingPreferences) -> Unit = {},
    val onResetReadingPreferences: () -> Unit = {},
    val onSaveCustomTheme: (com.hermes.android.ui.theme.CustomTheme) -> Unit = {},
    val onDeleteCustomTheme: (String) -> Unit = {},
    val onRefreshWatches: () -> Unit = {},
    val onSendWatchHandoff: (nodeId: String, watchName: String, optionalPairCode: String?) -> Unit = { _, _, _ -> },
)
