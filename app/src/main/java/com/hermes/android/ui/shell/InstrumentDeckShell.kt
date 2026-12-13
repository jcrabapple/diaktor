package com.hermes.android.ui.shell

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.ViewSidebar
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.BrightnessHigh
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Compress
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import com.hermes.android.protocol.client.DownloadedHostFile
import com.hermes.android.ui.chat.ChatSearchEngine
import com.hermes.android.ui.chat.KeepScreenAwakeEffect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hermes.android.audio.chained.VadSpeedPreset
import com.hermes.android.audio.chained.VoiceInputMode
import com.hermes.android.data.repository.ThinkingVerbosity
import com.hermes.android.data.repository.ToolCallLayout
import com.hermes.android.data.repository.ToolCallVerbosity
import com.hermes.android.database.entity.ProfileEntity
import com.hermes.android.protocol.client.PairOutcome
import com.hermes.android.protocol.model.CompletionItem
import com.hermes.android.protocol.model.SkinPayload
import com.hermes.android.protocol.ws.ConnectionState
import com.hermes.android.ui.controlplane.AnalyticsScreen
import com.hermes.android.ui.controlplane.ConnectorsAndWebhooksScreen
import com.hermes.android.ui.controlplane.ConsoleHomeScreen
import com.hermes.android.ui.controlplane.CronJobsScreen
import com.hermes.android.ui.controlplane.KanbanScreen
import com.hermes.android.ui.controlplane.MemoryScreen
import com.hermes.android.ui.controlplane.SearchableSettingsScreen
import com.hermes.android.ui.controlplane.SkillsMcpPluginsScreen
import com.hermes.android.ui.controlplane.StarmapScreen
import com.hermes.android.ui.controlplane.VoiceProfileWizardConfig
import com.hermes.android.ui.controlplane.VoiceProfileWizardSheet
import com.hermes.android.ui.dock.BottomLiveDockBar
import com.hermes.android.ui.dock.FullScreenVoiceStage
import com.hermes.android.ui.dock.ModelPickerBottomSheet
import com.hermes.android.ui.interruptions.LaneACardStack
import com.hermes.android.ui.interruptions.LaneBPrivacyCurtainOverlay
import com.hermes.android.ui.pairing.PairingScreen
import com.hermes.android.ui.rooms.CreateGroupRoomSheet
import com.hermes.android.ui.rooms.GroupRoomScreen
import com.hermes.android.ui.state.ContextPaneTab
import com.hermes.android.ui.state.HermesShellUiState
import com.hermes.android.ui.state.LiveDockState
import com.hermes.android.ui.state.WorkspaceDestination
import com.hermes.android.ui.theme.LocalHermesBranding
import com.hermes.android.ui.theme.LocalHermesColors
import com.hermes.android.ui.theme.LocalReducedMotion
import com.hermes.android.ui.theme.ThemePolarity
import com.hermes.android.ui.theme.ThemeSource
import com.hermes.android.ui.workspace.ArtifactItem
import com.hermes.android.ui.workspace.CommandCenterScreen
import com.hermes.android.ui.workspace.FilesAndGitScreen
import com.hermes.android.ui.workspace.TerminalOutputScreen
import com.hermes.android.ui.workspace.UnifiedDiffSheet
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private sealed interface StageRoute {
    data object Pairing : StageRoute
    data object Hub : StageRoute
    data object Chat : StageRoute
    data class Destination(val dest: WorkspaceDestination) : StageRoute
}

/**
 * Root adaptive Instrument Deck shell (`docs/DESIGN.md` §§5–7):
 * - Phone (`< 600.dp`, verified at `320.dp` & `390.dp`): Top Bar + Left Drawer + Workspace Hub.
 * - Medium Tablet (`600.dp..839.dp`): Left `80.dp` `NavigationRail` + Center Stage + toggleable Right Context Pane.
 * - Expanded Tablet (`>= 840.dp`): Persistent `300.dp` Sidebar (1-tap collapsible) + Center Stage + Right Context Pane.
 * - Bottom Live Dock is mounted outside navigation/Workspace Hub so State 2 audio never drops.
 * - Lane B Privacy Curtain takes absolute Z-order priority, concealing underlying chat semantics and setting `FLAG_SECURE`.
 */
@Composable
fun InstrumentDeckShell(
    state: HermesShellUiState,
    themeSource: ThemeSource,
    themePolarity: ThemePolarity,
    onDraftChange: (String) -> Unit,
    onSendDraft: () -> Unit,
    onStopGenerating: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onNewChat: () -> Unit,
    onSelectSession: (String) -> Unit,
    onOpenBotChat: (ProfileEntity) -> Unit,
    onRetryConnection: () -> Unit,
    onContinueGoneSession: () -> Unit,
    onDismissGoneSession: () -> Unit,
    onRespondLaneAApproval: (requestId: String, choice: String, reason: String?) -> Unit,
    onRespondLaneAClarify: (requestId: String, answerText: String) -> Unit,
    onCancelLaneAClarify: (requestId: String) -> Unit,
    onRespondLaneAClarifyBatch: ((requestId: String, answers: Map<String, String?>) -> Unit)? = null,
    onLaneBCurtainLifecycle: (active: Boolean) -> Unit,
    onLaneBFlagSecureChanged: ((Boolean) -> Unit)? = null,
    onSubmitLaneBSecret: (requestId: String, secretChars: CharArray) -> Unit,
    onCancelLaneBSecret: (requestId: String) -> Unit,
    onStartVoice: () -> Unit,
    onExpandVoiceStage: () -> Unit,
    onCollapseVoiceStage: () -> Unit,
    onToggleMute: () -> Unit,
    onEndVoice: () -> Unit,
    onToggleInlineVoiceKeyboard: () -> Unit,
    onSelectAudioRoute: (String) -> Unit,
    onOpenWorkspaceHub: (Boolean) -> Unit,
    onNavigateWorkspace: (WorkspaceDestination?) -> Unit,
    onNavigateBackWorkspace: (() -> Unit)? = null,
    onToggleRightContextPane: () -> Unit,
    onSelectContextPaneTab: (ContextPaneTab) -> Unit,
    onSelectThemeSource: (ThemeSource) -> Unit,
    onSelectThemePolarity: (ThemePolarity) -> Unit,
    onSelectPreviewSkin: (SkinPayload) -> Unit,
    pureBlackOled: Boolean = false,
    flatNoGlow: Boolean = false,
    uiDesignStyle: com.hermes.android.ui.theme.UiDesignStyle = com.hermes.android.ui.theme.UiDesignStyle.AUTO,
    hapticsEnabled: Boolean = true,
    onTogglePureBlackOled: (Boolean) -> Unit = {},
    onToggleFlatNoGlow: (Boolean) -> Unit = {},
    onSelectUiDesignStyle: (com.hermes.android.ui.theme.UiDesignStyle) -> Unit = {},
    onToggleHapticsEnabled: (Boolean) -> Unit = {},
    hideComposerMic: Boolean = false,
    onToggleHideComposerMic: (Boolean) -> Unit = {},
    notifyChatTurnEnd: Boolean = true,
    cronNotificationMode: com.hermes.android.data.repository.CronNotificationMode = com.hermes.android.data.repository.CronNotificationMode.OFF,
    onToggleNotifyChatTurnEnd: (Boolean) -> Unit = {},
    onSelectCronNotificationMode: (com.hermes.android.data.repository.CronNotificationMode) -> Unit = {},
    onPairHost: suspend (url: String, code: String, deviceName: String, spki: String?, allowLan: Boolean) -> PairOutcome,
    onLoginWithPassword: suspend (url: String, username: String, password: String, deviceName: String, allowLan: Boolean) -> PairOutcome = { _, _, _, _, _ ->
        PairOutcome.Failure(null, "Password login unavailable")
    },
    onClosePairing: () -> Unit,
    onSelectCompletion: (CompletionItem) -> Unit = {},
    onRemoveAttachment: (String) -> Unit = {},
    onQueuePrompt: () -> Unit = onSendDraft,
    onRefreshCommandCenter: () -> Unit = {},
    onSelectSubagent: (String?) -> Unit = {},
    onSteerSubagent: (subagentId: String, text: String) -> Unit = { _, _ -> },
    onInterruptSubagent: (String) -> Unit = {},
    onKillProcess: (String) -> Unit = {},
    onRefreshFilesAndGit: (String?) -> Unit = {},
    onOpenWorkspaceFile: (String) -> Unit = {},
    onOpenGitFileDiff: (String) -> Unit = {},
    onOpenArtifact: (ArtifactItem?) -> Unit = {},
    onDismissDiffOrPreview: () -> Unit = {},
    onToggleSoftWrapDiffs: () -> Unit = {},
    onCopyText: (String) -> Unit = {},
    onRefreshStarmap: () -> Unit = {},
    onRefreshCron: () -> Unit = {},
    onCronAction: (jobId: String, action: String) -> Unit = { _, _ -> },
    onRefreshSkillsMcp: () -> Unit = {},
    onToggleSkill: (name: String, enabled: Boolean) -> Unit = { _, _ -> },
    onLockSkill: (name: String, locked: Boolean) -> Unit = { _, _ -> },
    onToggleMcp: (name: String, enabled: Boolean) -> Unit = { _, _ -> },
    onTestMcp: (name: String) -> Unit = {},
    onTogglePlugin: (name: String, enabled: Boolean) -> Unit = { _, _ -> },
    onRefreshMemory: () -> Unit = {},
    onSelectMemoryProvider: (String) -> Unit = {},
    onResetMemory: (String) -> Unit = {},
    onRefreshConnectors: () -> Unit = {},
    onToggleWebhook: (name: String, enabled: Boolean) -> Unit = { _, _ -> },
    onRefreshAnalytics: (days: Int) -> Unit = {},
    onRegisterPushEndpoint: (String) -> Unit = {},
    onRequestUnifiedPushDistributor: () -> Unit = {},
    onDismissVoiceBanner: () -> Unit = {},
    onOpenModelPicker: () -> Unit = {},
    onDismissModelPicker: () -> Unit = {},
    onSelectModel: (model: String, provider: String?) -> Unit = { _, _ -> },
    onSelectReasoning: (label: String?, wire: String?) -> Unit = { _, _ -> },
    onToggleStarModel: (String) -> Unit = {},
    onReadAloud: ((String) -> Unit)? = null,
    onBranchMessage: ((com.hermes.android.database.entity.TimelineItemEntity) -> Unit)? = null,
    onArchiveSession: ((sessionId: String, archived: Boolean) -> Unit)? = null,
    onPinSession: ((sessionId: String, pinned: Boolean) -> Unit)? = null,
    onDeleteSession: ((sessionId: String) -> Unit)? = null,
    onCompressSession: (() -> Unit)? = null,
    onOpenUsageModal: (() -> Unit)? = null,
    onDismissUsageModal: (() -> Unit)? = null,
    onRefreshUsageModal: (() -> Unit)? = null,
    onDismissChatActionBanner: (() -> Unit)? = null,
    onDrawerOpened: (() -> Unit)? = null,
    onOpenSkillDetail: ((String) -> Unit)? = null,
    onDismissSkillDetail: (() -> Unit)? = null,
    onRefreshHome: () -> Unit = {},
    onSelectProfileOnHome: (ProfileEntity) -> Unit = {},
    onCallBot: (ProfileEntity) -> Unit = { onStartVoice() },
    onOpenVoiceWizard: () -> Unit = {},
    onDismissVoiceWizard: () -> Unit = {},
    onSelectVoiceEngine: (String) -> Unit = {},
    onTestGeminiLive: () -> Unit = {},
    onSelectExistingVoiceProfile: (ProfileEntity) -> Unit = {},
    onRefreshVoiceDiagnostics: () -> Unit = {},
    onCreateVoiceProfile: (VoiceProfileWizardConfig) -> Unit = {},
    onStartVoiceWithProfileName: (String) -> Unit = { onStartVoice() },
    onInterruptSpeaking: () -> Unit = {},
    onSendVoiceNow: () -> Unit = {},
    onBeginPushToTalk: () -> Unit = {},
    onEndPushToTalk: () -> Unit = {},
    onSelectVoiceInputMode: (VoiceInputMode) -> Unit = {},
    onSelectVoiceVadSpeed: (VadSpeedPreset) -> Unit = {},
    onToggleVoiceEarcons: () -> Unit = {},
    thinkingVerbosity: ThinkingVerbosity = ThinkingVerbosity.SUMMARY,
    toolCallVerbosity: ToolCallVerbosity = ToolCallVerbosity.COMPACT,
    toolCallLayout: ToolCallLayout = ToolCallLayout.COLLAPSED_GROUP,
    toolCallsExpandedByDefault: Boolean = false,
    onSelectThinkingVerbosity: (ThinkingVerbosity) -> Unit = {},
    onSelectToolCallVerbosity: (ToolCallVerbosity) -> Unit = {},
    onSelectToolCallLayout: (ToolCallLayout) -> Unit = {},
    onSelectToolCallsExpandedByDefault: (Boolean) -> Unit = {},
    onToggleDictation: (() -> Unit)? = null,
    onToggleReadAloudPause: (() -> Unit)? = null,
    onStopReadAloud: (() -> Unit)? = null,
    onRunConnectionDiagnostics: () -> Unit = {},
    onCheckUndelivered: ((com.hermes.android.database.entity.TimelineItemEntity) -> Unit)? = null,
    onResendUndelivered: ((com.hermes.android.database.entity.TimelineItemEntity) -> Unit)? = null,
    onEditUndelivered: ((com.hermes.android.database.entity.TimelineItemEntity) -> Unit)? = null,
    onRefreshKanban: () -> Unit = {},
    onSelectKanbanBoard: (String) -> Unit = {},
    onToggleKanbanArchived: () -> Unit = {},
    onOpenKanbanTask: (String) -> Unit = {},
    onDismissKanbanTask: () -> Unit = {},
    onCreateKanbanTask: (String, String?, String?, Int, Boolean) -> Unit = { _, _, _, _, _ -> },
    onMoveKanbanTaskStatus: (String, String) -> Unit = { _, _ -> },
    onReassignKanbanTask: (String, String?) -> Unit = { _, _ -> },
    onAddKanbanComment: (String, String) -> Unit = { _, _ -> },
    onReclaimKanbanTask: (String) -> Unit = {},
    onDeleteKanbanTask: (String) -> Unit = {},
    onDownloadHostMedia: (suspend (String) -> Result<DownloadedHostFile>)? = null,
    onPickPhotos: (() -> Unit)? = null,
    onPickFiles: (() -> Unit)? = null,
    onPasteClipboardImage: (() -> Unit)? = null,
    onRetryPendingMessage: (String) -> Unit = {},
    onDiscardPendingMessage: (String) -> Unit = {},
    onMovePendingToNewChat: (String) -> Unit = {},
    onSetLockedProfile: (String?) -> Unit = {},
    onCreateCronJob: ((name: String, schedule: String, prompt: String, deliver: String) -> Unit)? = null,
    onUpdateCronJob: ((jobId: String, name: String, schedule: String, prompt: String, deliver: String) -> Unit)? = null,
    onDeleteCronJob: ((jobId: String) -> Unit)? = null,
    onSaveSkillContent: ((name: String, content: String) -> Unit)? = null,
    onSearchSkillHub: ((query: String) -> Unit)? = null,
    onInstallHubSkill: ((identifier: String) -> Unit)? = null,
    onRefreshHostLogs: (file: String, level: String) -> Unit = { _, _ -> },
    onToggleSmartStart: (Boolean) -> Unit = {},
    onChangeSmartStartInstruction: (String) -> Unit = {},
    onToggleSmartReplies: (Boolean) -> Unit = {},
    onInstallSmartRepliesPlugin: (() -> Unit)? = null,
    onUseSmartReply: () -> Unit = {},
    onDismissSmartReply: () -> Unit = {},
    // Tier 2 callbacks
    onAddPassageComment: ((quote: String, sourceLabel: String, note: String) -> Unit)? = null,
    onRemovePassageComment: (String) -> Unit = {},
    onClearPassageComments: () -> Unit = {},
    onExplainPassage: ((quote: String) -> Unit)? = null,
    onAskAsidePassage: ((quote: String, question: String) -> Unit)? = null,
    onDismissAsideCard: () -> Unit = {},
    onDismissBackgroundTask: (String) -> Unit = {},
    onUpdateSessionControl: (action: String, subgoals: List<String>?) -> Unit = { _, _ -> },
    onRefreshRollbacks: (() -> Unit)? = null,
    onOpenRollbackDiff: ((String) -> Unit)? = null,
    onRestoreRollback: ((checkpointId: String, restoreConversation: Boolean) -> Unit)? = null,
    onDismissRollbackDiff: (() -> Unit)? = null,
    onRefreshCronRuns: (() -> Unit)? = null,
    onAskAboutCronRun: ((com.hermes.android.ui.state.CronRunEntry) -> Unit)? = null,
    onContinueCronRun: ((com.hermes.android.ui.state.CronRunEntry) -> Unit)? = null,
    onReactMessage: ((messageId: String, preset: com.hermes.android.ui.state.QuickReactionPreset) -> Unit)? = null,
    onSaveCloudflareAccess: ((clientId: String, clientSecret: String) -> Unit)? = null,
    onImportClientCert: (() -> Unit)? = null,
    onClearTransportAuth: (() -> Unit)? = null,
    onExportEncryptedBackup: ((passphrase: String) -> Unit)? = null,
    onImportEncryptedBackup: (() -> Unit)? = null,
    canUndoBackupRestore: Boolean = false,
    onUndoBackupRestore: (() -> Unit)? = null,
    // Gateway Vault (Saved Logins) & Interactive Agent Cards (A2UI)
    onRefreshVaultLogins: () -> Unit = {},
    onAddVaultLogin: (
        origin: String,
        label: String,
        identifierType: com.hermes.android.protocol.model.LoginIdentifier,
        identifier: String,
        password: String,
        otpSecret: String?,
        onSuccess: () -> Unit,
    ) -> Unit = { _, _, _, _, _, _, _ -> },
    onRemoveVaultLogin: (com.hermes.android.protocol.model.VaultLogin) -> Unit = {},
    onClearVaultError: () -> Unit = {},
    onToggleInteractiveCards: (Boolean) -> Unit = {},
    onAgentScreenAction: ((toolCallId: String, surfaceId: String, payload: kotlinx.serialization.json.JsonObject, gatewayRequestId: String?) -> Unit)? = null,
    // Group Rooms (`groups.*`)
    onOpenGroupRoom: (String) -> Unit = {},
    onOpenCreateGroupRoom: () -> Unit = {},
    onDismissCreateGroupRoom: () -> Unit = {},
    onCreateGroupRoom: (
        name: String,
        memberProfiles: List<String>,
        handlesByProfile: Map<String, String>,
        purpose: String,
        routing: String,
        leadProfile: String?,
    ) -> Unit = { _, _, _, _, _, _ -> },
    onGroupDraftChange: (String) -> Unit = {},
    onSendGroupMessage: () -> Unit = {},
    onRetryPendingGroupSend: () -> Unit = {},
    onDismissPendingGroupSend: () -> Unit = {},
    onRemoveGroupAttachment: (String) -> Unit = {},
    onStopGroupRoom: () -> Unit = {},
    onContinueGroupDiscussion: (String) -> Unit = {},
    onApproveGroupTask: (com.hermes.android.protocol.model.RoomPendingAction, String) -> Unit = { _, _ -> },
    onRetryGroupTask: (com.hermes.android.protocol.model.RoomPendingAction) -> Unit = {},
    onDiscardGroupTask: (com.hermes.android.protocol.model.RoomPendingAction) -> Unit = {},
    onOpenGroupRoomSettings: () -> Unit = {},
    onDismissGroupRoomSettings: () -> Unit = {},
    onRenameGroupRoom: (String) -> Unit = {},
    onUpdateGroupRoomContext: (purpose: String, notes: String, routing: String, leadMemberId: String?) -> Unit = { _, _, _, _ -> },
    onDisbandGroupRoom: () -> Unit = {},
    onDownloadGroupAttachment: (eventId: String, attachmentId: String) -> Unit = { _, _ -> },
    parityActions: com.hermes.android.ui.state.ParityRoadmapActions = com.hermes.android.ui.state.ParityRoadmapActions(),
    modifier: Modifier = Modifier,
) {
    // Absolute Z-order priority: when Lane B Privacy Curtain is active, conceal all underlying
    // chat/voice UI and semantics completely (`docs/DESIGN.md` §7.2 & §11.6).
    val laneB = state.activeLaneBPrompt
    if (laneB != null) {
        LaneBPrivacyCurtainOverlay(
            prompt = laneB,
            onCurtainLifecycle = onLaneBCurtainLifecycle,
            onFlagSecureChanged = onLaneBFlagSecureChanged,
            onSubmitSecret = onSubmitLaneBSecret,
            onCancel = onCancelLaneBSecret,
            modifier = modifier,
        )
        return
    }

    val reducedMotion = LocalReducedMotion.current
    var pendingSheetOpen by rememberSaveable { mutableStateOf(false) }

    Box(modifier = modifier.fillMaxSize()) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .statusBarsPadding(),
        ) {
        val screenWidth = maxWidth
        val isTablet = screenWidth >= 600.dp
        val isExpandedTablet = screenWidth >= 840.dp
        val horizontalPadding = if (screenWidth < 360.dp) 12.dp else 18.dp

        val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
        val drawerScope = rememberCoroutineScope()
        val focusManager = LocalFocusManager.current
        var sidebarExpanded by remember(isExpandedTablet) { mutableStateOf(isExpandedTablet) }

        // Bundle 1: In-chat search & per-chat Keep Screen Awake state.
        var chatSearchOpen by rememberSaveable { mutableStateOf(false) }
        var chatSearchQuery by rememberSaveable { mutableStateOf("") }
        var chatSearchMatchIndex by rememberSaveable { mutableIntStateOf(-1) }
        var chatSearchScrollToken by remember { mutableIntStateOf(0) }
        var keepScreenAwake by rememberSaveable { mutableStateOf(false) }

        val isInChatTimeline = state.activeWorkspaceDestination == null && !state.workspaceHubOpen && !state.showPairingScreen
        KeepScreenAwakeEffect(enabled = keepScreenAwake && isInChatTimeline)

        LaunchedEffect(state.pendingSessionMessages.isEmpty()) {
            if (state.pendingSessionMessages.isEmpty()) {
                pendingSheetOpen = false
            }
        }

        LaunchedEffect(state.activeSessionId) {
            chatSearchOpen = false
            chatSearchQuery = ""
            chatSearchMatchIndex = -1
        }

        val chatSearchResult = remember(
            state.timeline,
            chatSearchQuery,
            chatSearchOpen,
            thinkingVerbosity,
            toolCallVerbosity,
        ) {
            if (!chatSearchOpen || chatSearchQuery.isBlank()) {
                com.hermes.android.ui.chat.ChatSearchResult(emptyList(), 0, capped = false)
            } else {
                ChatSearchEngine.findMatches(
                    items = state.timeline,
                    query = chatSearchQuery,
                    thinkingVerbosity = thinkingVerbosity,
                    toolCallVerbosity = toolCallVerbosity,
                )
            }
        }

        LaunchedEffect(chatSearchResult.matches) {
            if (chatSearchResult.matches.isEmpty()) {
                chatSearchMatchIndex = -1
            } else if (chatSearchMatchIndex !in chatSearchResult.matches.indices) {
                chatSearchMatchIndex = 0
                chatSearchScrollToken++
            }
        }

        val activeSearchItemId = chatSearchResult.matches.getOrNull(chatSearchMatchIndex)?.itemId

        // Keyboard yields smoothly as soon as the session drawer opens.
        LaunchedEffect(drawerState.targetValue) {
            if (drawerState.targetValue == DrawerValue.Open) {
                focusManager.clearFocus()
            }
        }

        val navigateBack: () -> Unit = onNavigateBackWorkspace ?: { onNavigateWorkspace(null) }

        // Layered Android Back-button ergonomics:
        // 1. Open drawer -> close drawer cleanly
        // 2. Voice stage -> collapse to mini bar
        // 3. Open in-chat search -> close search bar cleanly
        // 4. Workspace hub / sub-destinations -> return to previous destination cleanly
        // 5. Open chat on phone with drawer closed -> open session drawer
        // 6. Resting on Home -> leave unhandled for native Android predictive-back exit.
        BackHandler(enabled = state.dockState == LiveDockState.FULL_VOICE_STAGE) {
            onCollapseVoiceStage()
        }
        BackHandler(enabled = state.dockState != LiveDockState.FULL_VOICE_STAGE && chatSearchOpen) {
            chatSearchOpen = false
            chatSearchQuery = ""
            chatSearchMatchIndex = -1
        }
        BackHandler(enabled = state.dockState != LiveDockState.FULL_VOICE_STAGE && state.workspaceHubOpen) {
            onOpenWorkspaceHub(false)
        }
        BackHandler(
            enabled = state.dockState != LiveDockState.FULL_VOICE_STAGE &&
                !state.workspaceHubOpen &&
                state.activeWorkspaceDestination != null &&
                state.activeWorkspaceDestination != WorkspaceDestination.HOME,
        ) {
            navigateBack()
        }
        BackHandler(
            enabled = !isTablet &&
                state.dockState != LiveDockState.FULL_VOICE_STAGE &&
                !state.workspaceHubOpen &&
                !state.showPairingScreen &&
                state.activeWorkspaceDestination == null &&
                drawerState.isClosed,
        ) {
            onDrawerOpened?.invoke()
            drawerScope.launch { drawerState.open() }
        }
        // Highest priority whenever the modal drawer is open (declared last among sibling BackHandlers).
        BackHandler(
            enabled = state.dockState != LiveDockState.FULL_VOICE_STAGE && drawerState.isOpen,
        ) {
            drawerScope.launch { drawerState.close() }
        }

        val drawerBody: @Composable () -> Unit = {
            SessionAndBotRosterContent(
                activeServer = state.activeServer,
                profiles = state.profiles,
                activeProfileName = state.activeProfileName,
                sessions = state.sessions,
                activeSessionId = state.activeSessionId,
                searchQuery = state.sessionSearchQuery,
                onSearchQueryChange = onSearchQueryChange,
                onNewChat = {
                    onNewChat()
                    drawerScope.launch { drawerState.close() }
                },
                onNewVoiceChat = {
                    onStartVoice()
                    drawerScope.launch { drawerState.close() }
                },
                onSelectSession = { sid ->
                    onSelectSession(sid)
                    drawerScope.launch { drawerState.close() }
                },
                onOpenBotChat = { profile ->
                    onOpenBotChat(profile)
                    drawerScope.launch { drawerState.close() }
                },
                onOpenPairing = {
                    onNavigateWorkspace(WorkspaceDestination.PAIRING)
                    drawerScope.launch { drawerState.close() }
                },
                onOpenSettings = {
                    onNavigateWorkspace(WorkspaceDestination.SETTINGS)
                    drawerScope.launch { drawerState.close() }
                },
                connectionState = state.connectionState,
                onNavigateWorkspace = { dest ->
                    onNavigateWorkspace(dest)
                    drawerScope.launch { drawerState.close() }
                },
                onOpenWorkspaceHub = {
                    onOpenWorkspaceHub(true)
                    drawerScope.launch { drawerState.close() }
                },
                onArchiveSession = onArchiveSession,
                onPinSession = onPinSession,
                onDeleteSession = onDeleteSession,
                draftSessionIds = state.draftSessionIds,
                groupRooms = state.groupRooms.rooms,
                activeGroupRoomId = if (state.activeWorkspaceDestination == WorkspaceDestination.GROUP_ROOM) {
                    state.groupRooms.activeRoomId
                } else null,
                groupRoomsSupported = state.groupRooms.isSupported,
                onOpenGroupRoom = { roomId ->
                    onOpenGroupRoom(roomId)
                    drawerScope.launch { drawerState.close() }
                },
                onCreateGroupRoom = {
                    onOpenCreateGroupRoom()
                    drawerScope.launch { drawerState.close() }
                },
                botAvatarCache = state.parity.botAvatarCache,
                onCreateBot = {
                    parityActions.onCreateBot()
                    drawerScope.launch { drawerState.close() }
                },
                onEditBot = { name ->
                    parityActions.onEditBot(name)
                    drawerScope.launch { drawerState.close() }
                },
                onStartFreshBotChat = { profile ->
                    parityActions.onStartFreshBotChat(profile)
                    drawerScope.launch { drawerState.close() }
                },
                projectsState = state.parity.projects,
                onSelectProjectFilter = parityActions.onSelectProjectFilter,
                onCreateProject = parityActions.onCreateProject,
                onRenameProject = parityActions.onRenameProject,
                onDeleteProject = parityActions.onDeleteProject,
                onMoveSessionWorkspace = parityActions.onMoveSessionWorkspace,
            )
        }

        val hasOwnTopBar = state.workspaceHubOpen || (
            state.activeWorkspaceDestination != null &&
            state.activeWorkspaceDestination != WorkspaceDestination.HOME &&
            state.activeWorkspaceDestination != WorkspaceDestination.PAIRING &&
            !state.showPairingScreen
        )

        val centerStageWithDock: @Composable (Modifier) -> Unit = { stageModifier ->
            Column(
                modifier = stageModifier
                    .fillMaxHeight()
                    .navigationBarsPadding()
                    .imePadding(),
            ) {
                if (!hasOwnTopBar) {
                    InstrumentDeckTopBar(
                        screenWidth = screenWidth,
                        isTablet = isTablet,
                        state = state,
                        onProfileClick = {
                            onDrawerOpened?.invoke()
                            if (isExpandedTablet) {
                                sidebarExpanded = !sidebarExpanded
                            } else {
                                drawerScope.launch { drawerState.open() }
                            }
                        },
                        onHubOrPaneClick = {
                            if (isTablet) {
                                onToggleRightContextPane()
                            } else {
                                onOpenWorkspaceHub(!state.workspaceHubOpen)
                            }
                        },
                        onSubagentPillClick = {
                            if (isTablet) {
                                onSelectContextPaneTab(ContextPaneTab.AGENTS)
                                if (!state.rightContextPaneOpen) onToggleRightContextPane()
                            } else {
                                onNavigateWorkspace(WorkspaceDestination.COMMAND_CENTER)
                            }
                        },
                        onOpenUsageModal = onOpenUsageModal,
                        onCompressSession = onCompressSession,
                        onArchiveActiveChat = if (onArchiveSession != null && state.activeSessionId != null) {
                            { onArchiveSession(state.activeSessionId, true) }
                        } else null,
                        onDeleteActiveChat = if (onDeleteSession != null && state.activeSessionId != null) {
                            { onDeleteSession(state.activeSessionId) }
                        } else null,
                        onOpenChatSearch = {
                            chatSearchOpen = true
                        },
                        keepScreenAwake = keepScreenAwake,
                        onToggleKeepScreenAwake = { keepScreenAwake = !keepScreenAwake },
                        onRefreshHome = onRefreshHome,
                    )
                }

                AnimatedVisibility(
                    visible = chatSearchOpen && isInChatTimeline,
                    enter = if (reducedMotion) fadeIn(tween(0)) else expandVertically(tween(170, easing = FastOutSlowInEasing)) + fadeIn(tween(140)),
                    exit = if (reducedMotion) fadeOut(tween(0)) else shrinkVertically(tween(150, easing = FastOutSlowInEasing)) + fadeOut(tween(110)),
                ) {
                    InChatSearchBar(
                        query = chatSearchQuery,
                        matchIndex = chatSearchMatchIndex,
                        totalMatches = chatSearchResult.totalMatches,
                        capped = chatSearchResult.capped,
                        onQueryChange = { next ->
                            chatSearchQuery = next
                            chatSearchMatchIndex = -1
                        },
                        onPrevious = {
                            val next = ChatSearchEngine.navigate(chatSearchMatchIndex, chatSearchResult.matches.size, forward = false)
                            if (next >= 0) {
                                chatSearchMatchIndex = next
                                chatSearchScrollToken++
                            }
                        },
                        onNext = {
                            val next = ChatSearchEngine.navigate(chatSearchMatchIndex, chatSearchResult.matches.size, forward = true)
                            if (next >= 0) {
                                chatSearchMatchIndex = next
                                chatSearchScrollToken++
                            }
                        },
                        onClose = {
                            chatSearchOpen = false
                            chatSearchQuery = ""
                            chatSearchMatchIndex = -1
                        },
                    )
                }

                ConnectionStatusStrip(
                    connectionState = state.connectionState,
                    serverName = state.activeServer?.serverName ?: "Hermes",
                    hasPairedHost = state.servers.isNotEmpty() || state.activeServer != null,
                    suppressInitialConnectBanner = !state.serversLoaded || state.suppressInitialConnectBanner,
                    onRetry = onRetryConnection,
                    onOpenPairing = { onNavigateWorkspace(WorkspaceDestination.PAIRING) },
                )

                // Priority 9: Live gateway notification banners (`notification.show` / `notification.clear`)
                if (state.parity.gatewayNotices.isNotEmpty()) {
                    state.parity.gatewayNotices.entries.forEach { (noticeKey, notice) ->
                        val isError = notice.level.equals("error", ignoreCase = true)
                        val isWarn = notice.level.equals("warn", ignoreCase = true) ||
                            notice.level.equals("warning", ignoreCase = true)
                        val containerColor = when {
                            isError -> MaterialTheme.colorScheme.errorContainer
                            isWarn -> MaterialTheme.colorScheme.tertiaryContainer
                            else -> MaterialTheme.colorScheme.secondaryContainer
                        }
                        val contentColor = when {
                            isError -> MaterialTheme.colorScheme.onErrorContainer
                            isWarn -> MaterialTheme.colorScheme.onTertiaryContainer
                            else -> MaterialTheme.colorScheme.onSecondaryContainer
                        }
                        Surface(
                            color = containerColor,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("gateway_notice_$noticeKey"),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = notice.text,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = contentColor,
                                    modifier = Modifier.weight(1f),
                                )
                                androidx.compose.material3.TextButton(
                                    onClick = { parityActions.onDismissGatewayNotice(noticeKey) },
                                    modifier = Modifier.testTag("gateway_notice_dismiss_$noticeKey"),
                                ) {
                                    Text("Dismiss", color = contentColor)
                                }
                            }
                        }
                    }
                }

                if (isInChatTimeline && state.pendingSessionMessages.isNotEmpty()) {
                    PendingMessagesTopStrip(
                        entries = state.pendingSessionMessages,
                        onOpenSheet = { pendingSheetOpen = true },
                    )
                }

                val actionBanner = state.chatActionBanner
                if (!actionBanner.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("chat_action_banner"),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (state.isCompressing) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                            Text(
                                text = actionBanner,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.weight(1f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (!state.isCompressing && onDismissChatActionBanner != null) {
                                IconButton(
                                    onClick = onDismissChatActionBanner,
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Close,
                                        contentDescription = "Dismiss",
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                // Main content slot (Chat timeline, Workspace Hub, Settings, Pairing, or Workspace screen)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    val contentModifier = if (isTablet) {
                        Modifier
                            .fillMaxHeight()
                            .widthIn(max = 720.dp)
                            .fillMaxWidth()
                    } else {
                        Modifier.fillMaxSize()
                    }

                    val stageRoute = when {
                        state.showPairingScreen || state.activeWorkspaceDestination == WorkspaceDestination.PAIRING -> StageRoute.Pairing
                        state.workspaceHubOpen -> StageRoute.Hub
                        state.activeWorkspaceDestination != null -> StageRoute.Destination(state.activeWorkspaceDestination)
                        else -> StageRoute.Chat
                    }

                    Crossfade(
                        targetState = stageRoute,
                        animationSpec = tween(durationMillis = if (reducedMotion) 0 else 150, easing = FastOutSlowInEasing),
                        label = "stage_route_crossfade",
                    ) { route ->
                    when (route) {
                        StageRoute.Pairing -> {
                            PairingScreen(
                                onPairHost = onPairHost,
                                onLoginWithPassword = onLoginWithPassword,
                                onLoginWithOidc = parityActions.onLoginWithOidc,
                                wearCompanion = state.parity.wearCompanion,
                                onRefreshWatches = parityActions.onRefreshWatches,
                                onSendWatchHandoff = parityActions.onSendWatchHandoff,
                                onDone = onClosePairing,
                                modifier = contentModifier,
                            )
                        }
                        StageRoute.Hub -> {
                            WorkspaceHubOverlay(
                                onSelectDestination = { dest -> onNavigateWorkspace(dest) },
                                onDismiss = { onOpenWorkspaceHub(false) },
                                sessionTitle = state.activeSession?.title?.ifBlank { "New Chat" } ?: "New Chat",
                                profileName = state.activeProfile?.displayName?.ifBlank { state.activeProfileName }
                                    ?: state.activeProfileName,
                                activeModelLabel = state.activeModelLabel,
                                contextUsedTokens = state.contextUsedTokens,
                                contextMaxTokens = state.contextMaxTokens,
                                activeSubagentCount = state.contextPaneState.activeSubagentCount,
                                artifactCount = state.artifacts.size,
                                terminalStreamCount = state.terminalStreams.size,
                                onOpenUsageModal = onOpenUsageModal,
                                modifier = contentModifier,
                            )
                        }
                        StageRoute.Destination(WorkspaceDestination.HOME) -> {
                            ConsoleHomeScreen(
                                serverName = state.activeServer?.serverName ?: "Hermes",
                                isOnline = state.connectionState is ConnectionState.Connected,
                                isConnecting = state.connectionState !is ConnectionState.Connected &&
                                    state.connectionState !is ConnectionState.AuthRevoked &&
                                    (!state.serversLoaded ||
                                        state.suppressInitialConnectBanner ||
                                        state.connectionState is ConnectionState.Connecting ||
                                        state.connectionState is ConnectionState.ProbingEndpoints),
                                activeProfileName = state.activeProfileName,
                                selectedVoiceProfileName = state.effectiveVoiceProfileName,
                                lockedProfileName = state.lockedProfileName,
                                profiles = state.profiles,
                                sessions = state.sessions,
                                kanban = state.controlPlane.kanban,
                                cronJobs = state.controlPlane.cronJobs,
                                pendingApprovalCount = state.totalCrossProfileOpenRequests,
                                onRefresh = onRefreshHome,
                                onOpenSession = { sid ->
                                    onSelectSession(sid)
                                    onNavigateWorkspace(null)
                                },
                                onOpenBotChat = { profile ->
                                    onOpenBotChat(profile)
                                },
                                onOpenDestination = { dest -> onNavigateWorkspace(dest) },
                                onNewChat = {
                                    onNewChat()
                                    onNavigateWorkspace(null)
                                },
                                onBack = { onNavigateWorkspace(null) },
                                voiceState = state.voiceState,
                                onStartVoice = onStartVoice,
                                onExpandVoiceStage = onExpandVoiceStage,
                                onSelectProfile = onSelectProfileOnHome,
                                onCallBot = onCallBot,
                                onOpenVoiceWizard = onOpenVoiceWizard,
                                showInternalHeader = false,
                                modifier = contentModifier,
                            )
                        }
                        StageRoute.Destination(WorkspaceDestination.GROUP_ROOM) -> {
                            GroupRoomScreen(
                                state = state.groupRooms,
                                onBack = navigateBack,
                                onDraftChange = onGroupDraftChange,
                                onSend = onSendGroupMessage,
                                onRetryPendingSend = onRetryPendingGroupSend,
                                onDismissPendingSend = onDismissPendingGroupSend,
                                onRemoveAttachment = onRemoveGroupAttachment,
                                onPickPhotos = { onPickPhotos?.invoke() },
                                onPickFiles = { onPickFiles?.invoke() },
                                onStopRoom = onStopGroupRoom,
                                onContinueDiscussion = onContinueGroupDiscussion,
                                onApproveTask = onApproveGroupTask,
                                onRetryTask = onRetryGroupTask,
                                onDiscardTask = onDiscardGroupTask,
                                onOpenSettings = onOpenGroupRoomSettings,
                                onDismissSettings = onDismissGroupRoomSettings,
                                onRenameRoom = onRenameGroupRoom,
                                onUpdateContext = onUpdateGroupRoomContext,
                                onDisbandRoom = onDisbandGroupRoom,
                                onDownloadAttachment = onDownloadGroupAttachment,
                                onCopyText = onCopyText,
                                modifier = contentModifier,
                            )
                        }
                        StageRoute.Destination(WorkspaceDestination.KANBAN) -> {
                            KanbanScreen(
                                state = state.controlPlane.kanban,
                                availableProfiles = state.profiles.map { it.name },
                                onRefresh = onRefreshKanban,
                                onSelectBoard = onSelectKanbanBoard,
                                onToggleArchived = onToggleKanbanArchived,
                                onOpenTask = onOpenKanbanTask,
                                onDismissTask = onDismissKanbanTask,
                                onCreateTask = onCreateKanbanTask,
                                onMoveTaskStatus = onMoveKanbanTaskStatus,
                                onReassignTask = onReassignKanbanTask,
                                onAddComment = onAddKanbanComment,
                                onReclaimTask = onReclaimKanbanTask,
                                onDeleteTask = onDeleteKanbanTask,
                                onBack = navigateBack,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        StageRoute.Destination(WorkspaceDestination.SETTINGS) -> {
                            SearchableSettingsScreen(
                                themeSource = themeSource,
                                themePolarity = themePolarity,
                                activeSkin = state.activeSkin,
                                pushEndpoint = state.controlPlane.pushEndpoint,
                                pushStatusMessage = state.controlPlane.pushStatusMessage,
                                onSelectThemeSource = onSelectThemeSource,
                                onSelectThemePolarity = onSelectThemePolarity,
                                onSelectPreviewSkin = onSelectPreviewSkin,
                                pureBlackOled = pureBlackOled,
                                flatNoGlow = flatNoGlow,
                                uiDesignStyle = uiDesignStyle,
                                hapticsEnabled = hapticsEnabled,
                                onTogglePureBlackOled = onTogglePureBlackOled,
                                onToggleFlatNoGlow = onToggleFlatNoGlow,
                                onSelectUiDesignStyle = onSelectUiDesignStyle,
                                onToggleHapticsEnabled = onToggleHapticsEnabled,
                                hideComposerMic = hideComposerMic,
                                onToggleHideComposerMic = onToggleHideComposerMic,
                                notifyChatTurnEnd = notifyChatTurnEnd,
                                cronNotificationMode = cronNotificationMode,
                                onToggleNotifyChatTurnEnd = onToggleNotifyChatTurnEnd,
                                onSelectCronNotificationMode = onSelectCronNotificationMode,
                                onRegisterPushEndpoint = onRegisterPushEndpoint,
                                onRequestUnifiedPushDistributor = onRequestUnifiedPushDistributor,
                                onOpenDestination = { dest -> onNavigateWorkspace(dest) },
                                onOpenPairing = { onNavigateWorkspace(WorkspaceDestination.PAIRING) },
                                onBack = navigateBack,
                                thinkingVerbosity = thinkingVerbosity,
                                toolCallVerbosity = toolCallVerbosity,
                                toolCallLayout = toolCallLayout,
                                toolCallsExpandedByDefault = toolCallsExpandedByDefault,
                                onSelectThinkingVerbosity = onSelectThinkingVerbosity,
                                onSelectToolCallVerbosity = onSelectToolCallVerbosity,
                                onSelectToolCallLayout = onSelectToolCallLayout,
                                onSelectToolCallsExpandedByDefault = onSelectToolCallsExpandedByDefault,
                                connectionDiagnostics = state.connectionDiagnostics,
                                onRunConnectionDiagnostics = onRunConnectionDiagnostics,
                                serverName = state.activeServer?.serverName ?: "Hermes",
                                isOnline = state.connectionState is ConnectionState.Connected,
                                voiceEngineLabel = when (state.voiceSetup.selectedEngine) {
                                    "gemini_live" -> "Gemini Live"
                                    "chained_stream" -> "Chained STT/TTS"
                                    else -> "Auto"
                                },
                                voiceProfileName = state.effectiveVoiceProfile?.displayName?.ifBlank { state.effectiveVoiceProfileName }
                                    ?: state.effectiveVoiceProfileName,
                                onOpenVoiceWizard = onOpenVoiceWizard,
                                profiles = state.profiles,
                                lockedProfileName = state.lockedProfileName,
                                onSetLockedProfile = onSetLockedProfile,
                                smartStartEnabled = state.smartStartEnabled,
                                smartStartInstruction = state.smartStartInstruction,
                                onToggleSmartStart = onToggleSmartStart,
                                onChangeSmartStartInstruction = onChangeSmartStartInstruction,
                                shortAnswersEnabled = state.shortAnswersEnabled,
                                onToggleShortAnswers = parityActions.onToggleShortAnswers,
                                readingPreferences = state.readingPreferences,
                                onUpdateReadingPreferences = parityActions.onUpdateReadingPreferences,
                                onResetReadingPreferences = parityActions.onResetReadingPreferences,
                                customThemes = state.customThemes,
                                onSaveCustomTheme = parityActions.onSaveCustomTheme,
                                onDeleteCustomTheme = parityActions.onDeleteCustomTheme,
                                smartRepliesEnabled = state.smartRepliesEnabled,
                                smartRepliesPluginStatus = state.smartRepliesPluginStatus,
                                smartRepliesStatusNote = state.smartRepliesStatusNote,
                                onToggleSmartReplies = onToggleSmartReplies,
                                onInstallSmartRepliesPlugin = onInstallSmartRepliesPlugin,
                                transportAuthSummary = state.tier2.transportAuthSummary,
                                onSaveCloudflareAccess = onSaveCloudflareAccess,
                                onImportClientCert = onImportClientCert,
                                onClearTransportAuth = onClearTransportAuth,
                                onExportEncryptedBackup = onExportEncryptedBackup,
                                onImportEncryptedBackup = onImportEncryptedBackup,
                                canUndoBackupRestore = canUndoBackupRestore,
                                onUndoBackupRestore = onUndoBackupRestore,
                                interactiveCardsEnabled = state.interactiveCardsEnabled,
                                onToggleInteractiveCards = onToggleInteractiveCards,
                                wearCompanion = state.parity.wearCompanion,
                                onRefreshWatches = parityActions.onRefreshWatches,
                                onSendWatchHandoff = parityActions.onSendWatchHandoff,
                                modifier = contentModifier,
                            )
                        }
                        StageRoute.Destination(WorkspaceDestination.VAULT_LOGINS) -> {
                            com.hermes.android.ui.controlplane.VaultLoginsScreen(
                                serverId = state.activeServer?.serverId,
                                serverName = state.activeServer?.serverName ?: "Hermes",
                                profileName = state.activeProfileName,
                                isOnline = state.connectionState is ConnectionState.Connected,
                                vaultState = state.vault,
                                onRefresh = onRefreshVaultLogins,
                                onAddLogin = onAddVaultLogin,
                                onRemoveLogin = onRemoveVaultLogin,
                                onClearError = onClearVaultError,
                                onBack = navigateBack,
                                modifier = contentModifier,
                            )
                        }
                        StageRoute.Destination(WorkspaceDestination.STARMAP) -> {
                            StarmapScreen(
                                profileName = state.activeProfileName,
                                graph = state.controlPlane.starmap,
                                isLoading = state.controlPlane.isLoading,
                                onRefresh = onRefreshStarmap,
                                onBack = navigateBack,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        StageRoute.Destination(WorkspaceDestination.CRON) -> {
                            CronJobsScreen(
                                jobs = state.controlPlane.cronJobs,
                                isLoading = state.controlPlane.isLoading,
                                statusBanner = state.controlPlane.statusBanner,
                                onRefresh = onRefreshCron,
                                onCronAction = onCronAction,
                                onCreateCronJob = onCreateCronJob,
                                onUpdateCronJob = onUpdateCronJob,
                                onDeleteCronJob = onDeleteCronJob,
                                cronRuns = state.tier2.cronRuns,
                                isLoadingRuns = state.tier2.isLoadingCronRuns,
                                onRefreshRuns = onRefreshCronRuns,
                                onAskAboutCronRun = onAskAboutCronRun,
                                onContinueCronRun = onContinueCronRun,
                                onBack = navigateBack,
                                modifier = contentModifier,
                            )
                        }
                        StageRoute.Destination(WorkspaceDestination.SKILLS_MCP) -> {
                            SkillsMcpPluginsScreen(
                                skills = state.controlPlane.skills,
                                mcpServers = state.controlPlane.mcpServers,
                                plugins = state.controlPlane.plugins,
                                isLoading = state.controlPlane.isLoading,
                                statusBanner = state.controlPlane.statusBanner,
                                selectedSkillName = state.controlPlane.selectedSkillName,
                                selectedSkillContent = state.controlPlane.selectedSkillContent,
                                isLoadingSkillContent = state.controlPlane.isLoadingSkillContent,
                                isSavingSkillContent = state.controlPlane.isSavingSkillContent,
                                skillHubResults = state.controlPlane.skillHubResults,
                                isSearchingSkillHub = state.controlPlane.isSearchingSkillHub,
                                onRefresh = onRefreshSkillsMcp,
                                onToggleSkill = onToggleSkill,
                                onLockSkill = onLockSkill,
                                onOpenSkillDetail = onOpenSkillDetail,
                                onSaveSkillContent = onSaveSkillContent,
                                onDismissSkillDetail = onDismissSkillDetail,
                                onSearchSkillHub = onSearchSkillHub,
                                onInstallHubSkill = onInstallHubSkill,
                                onToggleMcp = onToggleMcp,
                                onTestMcp = onTestMcp,
                                onTogglePlugin = onTogglePlugin,
                                onBack = navigateBack,
                                modifier = contentModifier,
                            )
                        }
                        StageRoute.Destination(WorkspaceDestination.MEMORY) -> {
                            MemoryScreen(
                                status = state.controlPlane.memoryStatus,
                                memoryCards = state.controlPlane.memoryCards,
                                isLoading = state.controlPlane.isLoading,
                                statusBanner = state.controlPlane.statusBanner,
                                onRefresh = onRefreshMemory,
                                onSelectProvider = onSelectMemoryProvider,
                                onResetMemory = onResetMemory,
                                onBack = navigateBack,
                                modifier = contentModifier,
                            )
                        }
                        StageRoute.Destination(WorkspaceDestination.CONNECTORS) -> {
                            ConnectorsAndWebhooksScreen(
                                platforms = state.controlPlane.messagingPlatforms,
                                webhooks = state.controlPlane.webhooks,
                                isLoading = state.controlPlane.isLoading,
                                onRefresh = onRefreshConnectors,
                                onToggleWebhook = onToggleWebhook,
                                onBack = navigateBack,
                                modifier = contentModifier,
                            )
                        }
                        StageRoute.Destination(WorkspaceDestination.ANALYTICS) -> {
                            AnalyticsScreen(
                                analytics = state.controlPlane.analytics,
                                selectedDays = state.controlPlane.analyticsDays,
                                onSelectDays = onRefreshAnalytics,
                                onRefresh = { onRefreshAnalytics(state.controlPlane.analyticsDays) },
                                onBack = navigateBack,
                                accountUsage = state.parity.accountUsage,
                                modifier = contentModifier,
                            )
                        }
                        StageRoute.Destination(WorkspaceDestination.HOST_CONFIG) -> {
                            com.hermes.android.ui.controlplane.HostConfigScreen(
                                state = state.parity.hostConfig,
                                activeProfileName = state.activeProfileName,
                                onRefresh = parityActions.onRefreshHostConfig,
                                onUpdateConfigField = parityActions.onUpdateHostConfigField,
                                onSaveRawYaml = parityActions.onSaveHostConfigRawYaml,
                                onSaveEnvVar = parityActions.onSaveHostEnvVar,
                                onDeleteEnvVar = parityActions.onDeleteHostEnvVar,
                                onBack = navigateBack,
                                modifier = contentModifier,
                            )
                        }
                        StageRoute.Destination(WorkspaceDestination.LOGS) -> {
                            com.hermes.android.ui.controlplane.HostLogsScreen(
                                lines = state.controlPlane.hostLogLines,
                                selectedFile = state.controlPlane.hostLogFile,
                                selectedLevel = state.controlPlane.hostLogLevel,
                                isLoading = state.controlPlane.isLoading,
                                statusBanner = state.controlPlane.statusBanner,
                                onSelectFile = { file -> onRefreshHostLogs(file, state.controlPlane.hostLogLevel) },
                                onSelectLevel = { level -> onRefreshHostLogs(state.controlPlane.hostLogFile, level) },
                                onRefresh = { onRefreshHostLogs(state.controlPlane.hostLogFile, state.controlPlane.hostLogLevel) },
                                onCopyText = onCopyText,
                                onBack = navigateBack,
                                modifier = contentModifier,
                            )
                        }
                        StageRoute.Destination(WorkspaceDestination.COMMAND_CENTER) -> {
                            CommandCenterScreen(
                                state = state.commandCenter,
                                onRefresh = onRefreshCommandCenter,
                                onSelectSubagent = onSelectSubagent,
                                onSteerSubagent = onSteerSubagent,
                                onInterruptSubagent = onInterruptSubagent,
                                onKillProcess = onKillProcess,
                                onBack = navigateBack,
                                modifier = contentModifier,
                            )
                        }
                        StageRoute.Destination(WorkspaceDestination.FILES_GIT) -> {
                            FilesAndGitScreen(
                                state = state.filesGit,
                                softWrapDiffs = state.softWrapDiffs,
                                onRefresh = { onRefreshFilesAndGit(null) },
                                onOpenDirectory = { dir -> onRefreshFilesAndGit(dir) },
                                onOpenFile = onOpenWorkspaceFile,
                                onOpenGitFileDiff = onOpenGitFileDiff,
                                onToggleSoftWrap = onToggleSoftWrapDiffs,
                                onCopyText = onCopyText,
                                onDismissDiffOrPreview = onDismissDiffOrPreview,
                                rollbackState = state.tier2.rollback,
                                onRefreshRollbacks = onRefreshRollbacks,
                                onOpenRollbackDiff = onOpenRollbackDiff,
                                onRestoreRollback = onRestoreRollback,
                                onDismissRollbackDiff = onDismissRollbackDiff,
                                gitBranches = state.parity.gitBranches,
                                gitActionBusy = state.parity.gitActionBusy,
                                gitActionMessage = state.parity.gitActionMessage,
                                onGitStage = parityActions.onGitStage,
                                onGitUnstage = parityActions.onGitUnstage,
                                onGitRevert = parityActions.onGitRevert,
                                onGitCommit = parityActions.onGitCommit,
                                onGitPush = parityActions.onGitPush,
                                onGitCreatePr = parityActions.onGitCreatePr,
                                onGitSwitchBranch = parityActions.onGitSwitchBranch,
                                onWriteFile = parityActions.onWriteWorkspaceFile,
                                onCreateFolder = parityActions.onCreateWorkspaceFolder,
                                onDeletePath = parityActions.onDeleteWorkspacePath,
                                onUploadFile = parityActions.onUploadWorkspaceFile,
                                onSetSessionCwd = parityActions.onSetSessionCwd,
                                onBack = navigateBack,
                                modifier = contentModifier,
                            )
                        }
                        StageRoute.Destination(WorkspaceDestination.ARTIFACTS) -> {
                            ArtifactsDestinationView(
                                artifacts = state.artifacts,
                                activeArtifact = state.activeArtifact,
                                softWrapDiffs = state.softWrapDiffs,
                                onSelectArtifact = onOpenArtifact,
                                onToggleSoftWrap = onToggleSoftWrapDiffs,
                                onCopyText = onCopyText,
                                onCloseArtifact = { onOpenArtifact(null) },
                                onBack = navigateBack,
                                modifier = contentModifier,
                            )
                        }
                        StageRoute.Destination(WorkspaceDestination.TERMINAL) -> {
                            TerminalOutputScreen(
                                streams = state.terminalStreams,
                                onCopy = onCopyText,
                                onBack = navigateBack,
                                modifier = contentModifier,
                            )
                        }
                        is StageRoute.Destination -> {
                            WorkspacePlaceholderDestination(
                                destination = route.dest,
                                onBack = navigateBack,
                                modifier = contentModifier,
                            )
                        }
                        StageRoute.Chat -> {
                            key(state.activeSessionId) {
                                InstrumentDeckTimeline(
                                    items = state.timeline,
                                    activeModel = state.activeModelLabel,
                                    activeProfile = state.activeProfile?.displayName ?: state.activeProfileName,
                                    horizontalPadding = horizontalPadding,
                                    onStarterPrompt = { prompt ->
                                        onDraftChange(prompt)
                                        onSendDraft()
                                    },
                                    onStartVoice = onStartVoice,
                                    onCopyText = onCopyText,
                                    onReadAloud = onReadAloud,
                                    onBranchMessage = onBranchMessage,
                                    onEditSentMessage = parityActions.onEditSentMessage,
                                    onRegenerateMessage = parityActions.onRegenerateMessage,
                                    outboundStatusBySubmissionId = state.outboundStatusBySubmissionId,
                                    onCheckUndelivered = onCheckUndelivered,
                                    onResendUndelivered = onResendUndelivered,
                                    onEditUndelivered = onEditUndelivered,
                                    thinkingVerbosity = thinkingVerbosity,
                                    toolCallVerbosity = toolCallVerbosity,
                                    toolCallLayout = toolCallLayout,
                                    toolCallsExpandedByDefault = toolCallsExpandedByDefault,
                                    searchQuery = if (chatSearchOpen) chatSearchQuery else "",
                                    activeSearchItemId = if (chatSearchOpen) activeSearchItemId else null,
                                    activeSearchScrollToken = chatSearchScrollToken,
                                    isHistoryLoading = state.isHistoryLoading,
                                    unreadDividerItemId = state.unreadDividerItemId,
                                    onAddPassageComment = onAddPassageComment,
                                    onExplainPassage = onExplainPassage,
                                    onAskAsidePassage = onAskAsidePassage,
                                    reactionsByMessageId = state.tier2.reactionsByMessageId,
                                    userReactionsByMessageId = state.tier2.userReactionsByMessageId,
                                    onReactMessage = onReactMessage,
                                    onDownloadHostMedia = onDownloadHostMedia,
                                    interactiveCardsEnabled = state.interactiveCardsEnabled,
                                    answeredAgentScreenCallIds = state.answeredAgentScreenCallIds,
                                    gatewayPluginCards = state.gatewayPluginCards.filter {
                                        it.sessionId == null || it.sessionId == state.activeSessionId
                                    },
                                    onAgentScreenAction = onAgentScreenAction,
                                    modifier = contentModifier,
                                )
                            }
                        }
                    }
                    }
                }

                // Voice disconnect / error banner (`docs/DESIGN.md` §10)
                state.voiceDisconnectedBanner?.takeIf { it.isNotBlank() }?.let { bannerMsg ->
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                            .testTag("voice_disconnected_banner"),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = bannerMsg,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f),
                            )
                            androidx.compose.material3.TextButton(
                                onClick = onDismissVoiceBanner,
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text("Dismiss", color = MaterialTheme.colorScheme.onErrorContainer)
                            }
                        }
                    }
                }

                // Gone-Session Draft Rescue card directly above composer (chat timeline only, `UX-H5`)
                if (isInChatTimeline) {
                    state.goneSessionRescue?.let { rescue ->
                        GoneSessionDraftRescueCard(
                            rescue = rescue,
                            onContinueInNewSession = onContinueGoneSession,
                            onDismiss = onDismissGoneSession,
                        )
                    }
                }

                // Lane A Pinned CardStack (foreground session approvals / clarify, imePadding()-aware)
                val hasBlockingLaneA = state.foregroundLaneARequests.isNotEmpty() && !state.showPairingScreen
                if (hasBlockingLaneA) {
                    LaneACardStack(
                        requests = state.foregroundLaneARequests,
                        onRespondApproval = onRespondLaneAApproval,
                        onRespondClarify = onRespondLaneAClarify,
                        onRespondClarifyBatch = onRespondLaneAClarifyBatch,
                        onLockClarifyAnswer = parityActions.onLockClarifyAnswer,
                        onCancelClarify = onCancelLaneAClarify,
                        onCopyText = onCopyText,
                    )
                }

                // Tier 2 Chat Overlays above composer: Aside (/btw), Background tasks (/bg),
                // Goal/Loop/Heartbeat control strip, and numbered Passage Comment chips.
                if (isInChatTimeline && !hasBlockingLaneA && state.dockState == LiveDockState.TEXT_COMPOSER) {
                    state.tier2.asideCard?.let { aside ->
                        com.hermes.android.ui.chat.AsideOverlayCard(
                            aside = aside,
                            onCopy = onCopyText,
                            onInsertIntoComposer = { answer ->
                                val sep = if (state.composerDraft.isBlank()) "" else "\n\n"
                                onDraftChange(state.composerDraft + sep + answer)
                                onDismissAsideCard()
                            },
                            onDismiss = onDismissAsideCard,
                        )
                    }
                    if (state.tier2.backgroundTasks.isNotEmpty()) {
                        com.hermes.android.ui.chat.BackgroundTasksStrip(
                            tasks = state.tier2.backgroundTasks,
                            onCopy = onCopyText,
                            onInsertIntoComposer = { out ->
                                val sep = if (state.composerDraft.isBlank()) "" else "\n\n"
                                onDraftChange(state.composerDraft + sep + out)
                            },
                            onDismissTask = onDismissBackgroundTask,
                        )
                    }
                    state.tier2.sessionControl?.let { ctrl ->
                        com.hermes.android.ui.chat.SessionControlStrip(
                            control = ctrl,
                            onAction = onUpdateSessionControl,
                        )
                    }
                    if (state.tier2.passageComments.isNotEmpty()) {
                        com.hermes.android.ui.chat.PassageCommentsStrip(
                            comments = state.tier2.passageComments,
                            onRemove = onRemovePassageComment,
                            onClearAll = onClearPassageComments,
                        )
                    }
                }

                // Smart Replies chip: shown only above an empty composer when idle, enabled, and no Lane A card is blocking.
                val smartReply = state.smartReplySuggestion
                var lastSmartReplyText by remember { mutableStateOf(smartReply?.text.orEmpty()) }
                if (smartReply != null) lastSmartReplyText = smartReply.text
                val showSmartReply = smartReply != null &&
                    state.smartRepliesEnabled &&
                    isInChatTimeline &&
                    !hasBlockingLaneA &&
                    !state.isGenerating &&
                    state.composerDraft.isEmpty() &&
                    state.dockState == LiveDockState.TEXT_COMPOSER
                AnimatedVisibility(
                    visible = showSmartReply,
                    enter = if (reducedMotion) fadeIn(tween(0)) else expandVertically(tween(180, easing = FastOutSlowInEasing)) + fadeIn(tween(150)),
                    exit = if (reducedMotion) fadeOut(tween(0)) else shrinkVertically(tween(150, easing = FastOutSlowInEasing)) + fadeOut(tween(110)),
                ) {
                    if (lastSmartReplyText.isNotEmpty()) {
                        SmartReplySuggestionChip(
                            text = smartReply?.text ?: lastSmartReplyText,
                            onUse = onUseSmartReply,
                            onDismiss = onDismissSmartReply,
                        )
                    }
                }

                // Morphing Bottom Live Dock — ALWAYS keeps active voice call mini-bar mounted,
                // while showing the text chat composer only on the active chat timeline (`UX-B1`).
                val showTextComposer = !state.showPairingScreen &&
                    state.activeWorkspaceDestination == null &&
                    !state.workspaceHubOpen
                val showDock = showTextComposer || state.dockState == LiveDockState.ACTIVE_MINI_BAR
                if (showDock) {
                    val dockModifier = if (isTablet) {
                        Modifier
                            .align(Alignment.CenterHorizontally)
                            .widthIn(max = 720.dp)
                            .padding(horizontal = 16.dp)
                    } else {
                        Modifier.fillMaxWidth()
                    }
                    BottomLiveDockBar(
                        dockState = state.dockState,
                        draft = state.composerDraft,
                        isGenerating = state.isGenerating,
                        queuedPromptCount = state.queuedPromptCount,
                        activeModelLabel = state.activeModelLabel,
                        reasoningEffort = state.reasoningEffort,
                        reasoningEffortWire = state.reasoningEffortWire,
                        contextUsedTokens = state.contextUsedTokens,
                        contextMaxTokens = state.contextMaxTokens,
                        attachments = state.attachments,
                        slashCompletions = state.slashCompletions,
                        pathCompletions = state.pathCompletions,
                        voiceState = state.voiceState,
                        dictationState = state.dictationState,
                        readAloudState = state.readAloudState,
                        inlineKeyboardOpen = state.inlineVoiceKeyboardOpen,
                        hideComposerMic = hideComposerMic,
                        onDraftChange = onDraftChange,
                        onSelectCompletion = onSelectCompletion,
                        onRemoveAttachment = onRemoveAttachment,
                        onOpenModelPicker = onOpenModelPicker,
                        onOpenUsageModal = onOpenUsageModal,
                        onSend = onSendDraft,
                        onQueuePrompt = onQueuePrompt,
                        onStopGenerating = onStopGenerating,
                        onInsertSlash = {
                            if (!state.composerDraft.startsWith("/")) {
                                onDraftChange("/" + state.composerDraft)
                            }
                        },
                        onInsertAtRef = {
                            val sep = if (state.composerDraft.isEmpty() || state.composerDraft.endsWith(" ")) "" else " "
                            onDraftChange(state.composerDraft + sep + "@")
                        },
                        onPickPhotos = onPickPhotos,
                        onPickFiles = onPickFiles,
                        onPasteClipboardImage = onPasteClipboardImage,
                        onToggleDictation = onToggleDictation,
                        onToggleReadAloudPause = onToggleReadAloudPause,
                        onStopReadAloud = onStopReadAloud,
                        onStartVoice = onStartVoice,
                        onExpandVoiceStage = onExpandVoiceStage,
                        onToggleMute = onToggleMute,
                        onToggleInlineKeyboard = onToggleInlineVoiceKeyboard,
                        modifier = dockModifier,
                    )
                }
            }
        }

        if (!isTablet) {
            // Phone (< 600dp): ModalNavigationDrawer + Full-Width Stage
            ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = {
                    ModalDrawerSheet(
                        drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        drawerShape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp),
                        windowInsets = WindowInsets.navigationBars,
                        modifier = Modifier.width((screenWidth - 40.dp).coerceAtMost(360.dp)),
                    ) {
                        drawerBody()
                    }
                },
            ) {
                centerStageWithDock(Modifier.fillMaxSize())
            }
        } else {
            // Tablet / Unfolded (>= 600dp): Left Rail or Persistent Sidebar + Center Stage + Toggleable Right Context Pane.
            // Medium tablets (600dp..839dp) wrap the Rail + Stage in ModalNavigationDrawer so the Roster button opens the drawer (`UX-B2`).
            val tabletBody: @Composable () -> Unit = {
                Row(modifier = Modifier.fillMaxSize()) {
                    if (sidebarExpanded && isExpandedTablet) {
                        Box(
                            modifier = Modifier
                                .width(300.dp)
                                .fillMaxHeight()
                                .testTag("tablet_expanded_sidebar"),
                        ) {
                            drawerBody()
                        }
                        VerticalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
                    } else {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .width(80.dp)
                                .fillMaxHeight()
                                .testTag("tablet_navigation_rail"),
                        ) {
                            NavigationRailItem(
                                selected = false,
                                onClick = {
                                    onDrawerOpened?.invoke()
                                    if (isExpandedTablet) {
                                        sidebarExpanded = true
                                    } else {
                                        drawerScope.launch { drawerState.open() }
                                    }
                                },
                                icon = { Icon(Icons.Outlined.Menu, contentDescription = "Sessions & Bot Roster") },
                                label = { Text("Roster") },
                            )
                            NavigationRailItem(
                                selected = state.activeWorkspaceDestination == null && !state.workspaceHubOpen,
                                onClick = { onNavigateWorkspace(null) },
                                icon = { Icon(Icons.AutoMirrored.Outlined.Chat, contentDescription = "Chat") },
                                label = { Text("Chat") },
                            )
                            NavigationRailItem(
                                selected = state.workspaceHubOpen,
                                onClick = { onOpenWorkspaceHub(!state.workspaceHubOpen) },
                                icon = { Icon(Icons.Outlined.GridView, contentDescription = "Workspace Hub") },
                                label = { Text("Hub") },
                            )
                            NavigationRailItem(
                                selected = state.activeWorkspaceDestination == WorkspaceDestination.SETTINGS,
                                onClick = { onNavigateWorkspace(WorkspaceDestination.SETTINGS) },
                                icon = { Icon(Icons.Outlined.Settings, contentDescription = "Settings") },
                                label = { Text("Settings") },
                            )
                        }
                        VerticalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
                    }

                    centerStageWithDock(Modifier.weight(1f))

                    // Toggleable Right Context Pane (stream state lives in state.contextPaneState above this conditional!)
                    AnimatedVisibility(
                        visible = state.rightContextPaneOpen,
                        enter = if (reducedMotion) fadeIn(tween(0)) else expandHorizontally(tween(200, easing = FastOutSlowInEasing)) + fadeIn(tween(160)),
                        exit = if (reducedMotion) fadeOut(tween(0)) else shrinkHorizontally(tween(180, easing = FastOutSlowInEasing)) + fadeOut(tween(120)),
                    ) {
                        Row(modifier = Modifier.fillMaxHeight()) {
                            VerticalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
                            TabletRightContextPane(
                                state = state.contextPaneState,
                                onSelectTab = onSelectContextPaneTab,
                                modifier = Modifier
                                    .width(if (isExpandedTablet) 340.dp else 280.dp)
                                    .fillMaxHeight(),
                            )
                        }
                    }
                }
            }
            if (isExpandedTablet) {
                tabletBody()
            } else {
                ModalNavigationDrawer(
                    drawerState = drawerState,
                    drawerContent = {
                        ModalDrawerSheet(
                            drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            drawerShape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp),
                            windowInsets = WindowInsets.navigationBars,
                            modifier = Modifier.width(360.dp),
                        ) {
                            drawerBody()
                        }
                    },
                ) {
                    tabletBody()
                }
            }
        }
    }

        // State 3 Full-Screen Voice Stage (dark-first overlay, keeps chat mounted underneath for smooth zero-flash transitions)
        AnimatedVisibility(
            visible = state.dockState == LiveDockState.FULL_VOICE_STAGE,
            enter = fadeIn(animationSpec = tween(durationMillis = if (reducedMotion) 0 else 180)),
            exit = fadeOut(animationSpec = tween(durationMillis = if (reducedMotion) 0 else 150)),
            modifier = Modifier.fillMaxSize(),
        ) {
            FullScreenVoiceStage(
                sessionTitle = if (state.activeProfileName == state.effectiveVoiceProfileName) {
                    state.activeSession?.title ?: "Voice Chat"
                } else {
                    "Voice Chat"
                },
                profileName = state.effectiveVoiceProfile?.displayName?.ifBlank { state.effectiveVoiceProfileName }
                    ?: state.effectiveVoiceProfileName,
                voiceState = state.voiceState,
                needsManualConnectButton = state.launchedFromVoiceShortcut && !state.voiceState.isActive,
                laneASlot = if (state.foregroundLaneARequests.isNotEmpty()) {
                    {
                        LaneACardStack(
                            requests = state.foregroundLaneARequests,
                            onRespondApproval = onRespondLaneAApproval,
                            onRespondClarify = onRespondLaneAClarify,
                            onRespondClarifyBatch = onRespondLaneAClarifyBatch,
                            onLockClarifyAnswer = parityActions.onLockClarifyAnswer,
                            onCancelClarify = onCancelLaneAClarify,
                            onCopyText = onCopyText,
                        )
                    }
                } else {
                    null
                },
                onCollapseToMiniBar = onCollapseVoiceStage,
                onSelectAudioRoute = onSelectAudioRoute,
                onConnectNow = onStartVoice,
                onToggleMute = onToggleMute,
                onEndVoice = onEndVoice,
                onSwitchToType = {
                    onCollapseVoiceStage()
                    if (!state.inlineVoiceKeyboardOpen) onToggleInlineVoiceKeyboard()
                },
                onInterruptSpeaking = onInterruptSpeaking,
                onSendVoiceNow = onSendVoiceNow,
                onBeginPushToTalk = onBeginPushToTalk,
                onEndPushToTalk = onEndPushToTalk,
                onSelectInputMode = onSelectVoiceInputMode,
                onSelectVadSpeed = onSelectVoiceVadSpeed,
                onToggleEarcons = onToggleVoiceEarcons,
                modifier = Modifier.fillMaxSize(),
            )
        }

        if (pendingSheetOpen && state.pendingSessionMessages.isNotEmpty()) {
            PendingMessagesModalSheet(
                entries = state.pendingSessionMessages,
                onRetry = onRetryPendingMessage,
                onDiscard = onDiscardPendingMessage,
                onStartNewConversation = { key ->
                    pendingSheetOpen = false
                    onMovePendingToNewChat(key)
                },
                onEditQueued = parityActions.onEditQueuedPrompt,
                onSteerQueued = parityActions.onSteerQueuedPrompt,
                onDismiss = { pendingSheetOpen = false },
            )
        }

        if (state.parity.botEditor.isOpen) {
            com.hermes.android.ui.controlplane.BotEditorBottomSheet(
                state = state.parity.botEditor,
                existingProfileNames = state.profiles.map { it.name },
                onDismiss = parityActions.onDismissBotEditor,
                onSave = parityActions.onSaveBotEditor,
                onPickAvatar = parityActions.onPickBotAvatar,
                onRemoveAvatar = parityActions.onRemoveBotAvatar,
                onDeleteProfile = parityActions.onDeleteBotProfile,
            )
        }

        if (state.voiceSetup.sheetOpen) {
            VoiceProfileWizardSheet(
                setupState = state.voiceSetup,
                profiles = state.profiles,
                activeProfileName = state.activeProfileName,
                availableModels = state.availableModelOptions,
                onSelectEngine = onSelectVoiceEngine,
                onTestGeminiLive = onTestGeminiLive,
                onSelectExistingVoiceProfile = onSelectExistingVoiceProfile,
                onRefreshDiagnostics = onRefreshVoiceDiagnostics,
                onCopyTip = onCopyText,
                onCreateVoiceProfile = onCreateVoiceProfile,
                onStartVoiceWithCreatedProfile = { createdName ->
                    onDismissVoiceWizard()
                    onStartVoiceWithProfileName(createdName)
                },
                onDismiss = onDismissVoiceWizard,
            )
        }

        if (state.modelPickerOpen) {
            ModelPickerBottomSheet(
                activeModel = state.activeModelLabel,
                activeProvider = state.activeProviderName,
                activeReasoningWire = state.reasoningEffortWire,
                defaultReasoningEffort = state.defaultReasoningEffort,
                models = state.availableModelOptions,
                starredModels = state.starredModels,
                isLoading = state.isLoadingModels,
                onSelectModel = onSelectModel,
                onSelectReasoning = onSelectReasoning,
                onToggleStar = onToggleStarModel,
                fastModeEnabled = state.parity.fastModeEnabled,
                onToggleFastMode = parityActions.onToggleFastMode,
                accountUsage = state.parity.accountUsage,
                onDismiss = onDismissModelPicker,
            )
        }

        if (state.usageModalOpen) {
            SessionUsageModalSheet(
                sessionTitle = state.activeSession?.title?.ifBlank { "New Chat" } ?: "New Chat",
                usage = state.sessionUsage,
                isCompressing = state.isCompressing,
                onRefresh = { onRefreshUsageModal?.invoke() },
                onCompress = { onCompressSession?.invoke() },
                onSwitchModel = onOpenModelPicker,
                onOpenFullAnalytics = { onNavigateWorkspace(WorkspaceDestination.ANALYTICS) },
                onDismiss = { onDismissUsageModal?.invoke() },
            )
        }

        if (state.groupRooms.createRoomSheetOpen) {
            CreateGroupRoomSheet(
                profiles = state.profiles,
                seatableProfiles = state.groupRooms.capabilities?.seatableProfiles,
                isCreating = state.groupRooms.isCreatingRoom,
                errorMessage = state.groupRooms.createRoomError,
                onDismiss = onDismissCreateGroupRoom,
                onCreate = onCreateGroupRoom,
            )
        }
    }
}

@Composable
private fun InChatSearchBar(
    query: String,
    matchIndex: Int,
    totalMatches: Int,
    capped: Boolean,
    onQueryChange: (String) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val countLabel = when {
        query.isBlank() -> ""
        totalMatches == 0 -> "0 / 0"
        capped -> "${matchIndex + 1} / ${com.hermes.android.ui.chat.ChatSearchEngine.MAX_MATCHES}+"
        else -> "${matchIndex + 1} / $totalMatches"
    }

    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    Surface(
        color = cs.surfaceContainerHigh,
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("in_chat_search_bar"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Search,
                contentDescription = null,
                tint = cs.onSurfaceVariant,
                modifier = Modifier
                    .padding(start = 6.dp)
                    .size(18.dp),
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = "Search messages…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = cs.onSurface),
                    cursorBrush = SolidColor(cs.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .testTag("in_chat_search_input"),
                )
            }
            if (countLabel.isNotEmpty()) {
                Text(
                    text = countLabel,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = com.hermes.android.ui.theme.HermesMono),
                    color = if (totalMatches > 0) cs.primary else cs.onSurfaceVariant,
                    modifier = Modifier
                        .padding(horizontal = 4.dp)
                        .testTag("in_chat_search_count"),
                )
            }
            IconButton(
                onClick = onPrevious,
                enabled = totalMatches > 0,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("in_chat_search_prev"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.KeyboardArrowUp,
                    contentDescription = "Previous match",
                    tint = if (totalMatches > 0) cs.onSurface else cs.onSurfaceVariant.copy(alpha = 0.4f),
                    modifier = Modifier.size(20.dp),
                )
            }
            IconButton(
                onClick = onNext,
                enabled = totalMatches > 0,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("in_chat_search_next"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.KeyboardArrowDown,
                    contentDescription = "Next match",
                    tint = if (totalMatches > 0) cs.onSurface else cs.onSurfaceVariant.copy(alpha = 0.4f),
                    modifier = Modifier.size(20.dp),
                )
            }
            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("in_chat_search_close"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "Close search",
                    tint = cs.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun InstrumentDeckTopBar(
    screenWidth: Dp,
    isTablet: Boolean,
    state: HermesShellUiState,
    onProfileClick: () -> Unit,
    onHubOrPaneClick: () -> Unit,
    onSubagentPillClick: () -> Unit,
    onOpenUsageModal: (() -> Unit)? = null,
    onCompressSession: (() -> Unit)? = null,
    onArchiveActiveChat: (() -> Unit)? = null,
    onDeleteActiveChat: (() -> Unit)? = null,
    onOpenChatSearch: (() -> Unit)? = null,
    keepScreenAwake: Boolean = false,
    onToggleKeepScreenAwake: (() -> Unit)? = null,
    onRefreshHome: (() -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current
    var chatMenuExpanded by remember { mutableStateOf(false) }
    var confirmDeleteActiveChat by remember { mutableStateOf(false) }
    val isHomeScreen = state.activeWorkspaceDestination == WorkspaceDestination.HOME && !state.workspaceHubOpen
    val showChatMenu = state.activeWorkspaceDestination == null && !state.workspaceHubOpen

    val badgeCount = if (state.totalCrossProfileOpenRequests > 0) {
        state.totalCrossProfileOpenRequests
    } else {
        state.totalCrossProfileUnread
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(62.dp)
                .background(cs.background)
                .padding(horizontal = 10.dp)
                .testTag("instrument_top_bar"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Left Slot (48dp min touch target): Clean hamburger menu + badge only when unread/pending approvals exist
            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .widthIn(min = 48.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onProfileClick)
                    .padding(horizontal = 8.dp)
                    .semantics { contentDescription = "Open profiles and sessions" }
                    .testTag("top_bar_profile_button"),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Menu,
                        contentDescription = null,
                        tint = cs.onSurface,
                        modifier = Modifier.size(22.dp),
                    )
                    if (badgeCount > 0) {
                        Surface(
                            color = if (state.totalCrossProfileOpenRequests > 0) cs.errorContainer else cs.primaryContainer,
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Text(
                                text = badgeCount.toString(),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = if (state.totalCrossProfileOpenRequests > 0) cs.onErrorContainer else cs.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
            }

            // Center Slot: Diaktor status on Home, or full-width Session title + active profile subtitle on Chat
            Column(modifier = Modifier.weight(1f)) {
                if (isHomeScreen) {
                    val srvName = state.activeServer?.serverName?.ifBlank { "Hermes" } ?: "Hermes"
                    val suppressOffline = !state.serversLoaded || state.suppressInitialConnectBanner
                    val (statusColor, statusLabel) = when (val conn = state.connectionState) {
                        is ConnectionState.Connected -> hermesColors.ok to "online"
                        is ConnectionState.AuthRevoked -> cs.error to "revoked"
                        is ConnectionState.Reconnecting ->
                            if (suppressOffline && conn.attempt < 2) cs.onSurfaceVariant to "connecting"
                            else hermesColors.warn to "reconnecting"
                        is ConnectionState.Connecting,
                        is ConnectionState.ProbingEndpoints ->
                            if (suppressOffline) cs.onSurfaceVariant to "connecting"
                            else hermesColors.warn to "connecting"
                        else ->
                            if (suppressOffline) cs.onSurfaceVariant to "connecting"
                            else cs.error to "offline"
                    }
                    Text(
                        text = "Diaktor",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(statusColor),
                        )
                        Text(
                            text = "$statusLabel · $srvName",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    // Hermes Desktop v1.0 floating pill chat header
                    val chatTitle = state.activeSession?.title?.ifBlank { "New Chat" } ?: "New Chat"
                    val profileSubtitle = state.activeProfile?.displayName?.ifBlank { state.activeProfileName }
                        ?: state.activeProfileName
                    Surface(
                        color = cs.surfaceContainer,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.85f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 38.dp)
                            .testTag("top_bar_title_pill"),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(start = 6.dp, end = 12.dp, top = 5.dp, bottom = 5.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(cs.primaryContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = profileSubtitle.ifBlank { "H" }.take(1).uppercase(),
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = cs.onPrimaryContainer,
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = chatTitle,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = cs.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (profileSubtitle.isNotBlank() && screenWidth >= 360.dp) {
                                    Text(
                                        text = profileSubtitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = cs.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Right Slots: In-chat actions menu (⋮) + Workspace Hub (phone) or Right Context Pane toggle (tablet)
            if (showChatMenu) {
                Box {
                    IconButton(
                        onClick = { chatMenuExpanded = true },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("top_bar_chat_menu_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.MoreVert,
                            contentDescription = "Chat actions",
                            tint = cs.onSurfaceVariant,
                        )
                    }
                    DropdownMenu(
                        expanded = chatMenuExpanded,
                        onDismissRequest = { chatMenuExpanded = false },
                        modifier = Modifier.testTag("chat_actions_menu"),
                    ) {
                        if (onOpenChatSearch != null) {
                            DropdownMenuItem(
                                text = { Text("Search in chat") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.Search,
                                        contentDescription = null,
                                    )
                                },
                                onClick = {
                                    chatMenuExpanded = false
                                    onOpenChatSearch()
                                },
                                modifier = Modifier.testTag("chat_menu_search"),
                            )
                        }
                        if (onToggleKeepScreenAwake != null) {
                            DropdownMenuItem(
                                text = { Text("Keep screen awake") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.BrightnessHigh,
                                        contentDescription = null,
                                    )
                                },
                                trailingIcon = {
                                    Checkbox(
                                        checked = keepScreenAwake,
                                        onCheckedChange = null,
                                        modifier = Modifier.testTag("chat_menu_keep_awake_checkbox"),
                                    )
                                },
                                onClick = {
                                    onToggleKeepScreenAwake()
                                },
                                modifier = Modifier.testTag("chat_menu_keep_awake"),
                            )
                        }
                        if (onOpenUsageModal != null) {
                            DropdownMenuItem(
                                text = { Text("Usage & Cost") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.BarChart,
                                        contentDescription = null,
                                    )
                                },
                                onClick = {
                                    chatMenuExpanded = false
                                    onOpenUsageModal()
                                },
                                modifier = Modifier.testTag("chat_menu_usage_cost"),
                            )
                        }
                        if (onCompressSession != null) {
                            DropdownMenuItem(
                                text = {
                                    Text(if (state.isCompressing) "Compressing…" else "Compress context")
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.Compress,
                                        contentDescription = null,
                                    )
                                },
                                enabled = !state.isCompressing,
                                onClick = {
                                    chatMenuExpanded = false
                                    onCompressSession()
                                },
                                modifier = Modifier.testTag("chat_menu_compress"),
                            )
                        }
                        if (onArchiveActiveChat != null) {
                            DropdownMenuItem(
                                text = { Text("Archive chat") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.Archive,
                                        contentDescription = null,
                                    )
                                },
                                onClick = {
                                    chatMenuExpanded = false
                                    onArchiveActiveChat()
                                },
                                modifier = Modifier.testTag("chat_menu_archive"),
                            )
                        }
                        if (onDeleteActiveChat != null) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                            DropdownMenuItem(
                                text = { Text("Delete chat", color = cs.error) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteOutline,
                                        contentDescription = null,
                                        tint = cs.error,
                                    )
                                },
                                onClick = {
                                    chatMenuExpanded = false
                                    confirmDeleteActiveChat = true
                                },
                                modifier = Modifier.testTag("chat_menu_delete"),
                            )
                        }
                    }
                }
            }

            if (isHomeScreen && onRefreshHome != null) {
                IconButton(
                    onClick = onRefreshHome,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("console_home_refresh"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = "Refresh Home",
                        tint = cs.onSurfaceVariant,
                    )
                }
            }
            if (state.activeWorkspaceDestination == null || isTablet) {
                IconButton(
                    onClick = onHubOrPaneClick,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag(if (isTablet) "top_bar_pane_toggle" else "top_bar_hub_button"),
                ) {
                    Icon(
                        imageVector = if (isTablet) {
                            Icons.AutoMirrored.Outlined.ViewSidebar
                        } else {
                            Icons.Outlined.GridView
                        },
                        contentDescription = if (isTablet) "Toggle context pane" else "Session Workspace",
                        tint = if (state.workspaceHubOpen) cs.primary else cs.onSurfaceVariant,
                    )
                }
            }
        }
        if (!isHomeScreen && state.activeWorkspaceDestination == null) {
            val usage = state.sessionUsage
            val displayCost = if (usage.actualCostUsd > 0.0) usage.actualCostUsd else usage.estimatedCostUsd
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(cs.background)
                    .padding(start = 66.dp, end = 16.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (state.isGenerating) {
                    var elapsedSec by remember { mutableLongStateOf(0L) }
                    LaunchedEffect(state.isGenerating) {
                        elapsedSec = 0L
                        while (true) {
                            delay(1000L)
                            elapsedSec += 1L
                        }
                    }
                    val mins = elapsedSec / 60L
                    val secs = elapsedSec % 60L
                    Surface(
                        color = cs.primaryContainer,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.testTag("top_bar_live_timer_pill"),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(cs.primary),
                            )
                            Text(
                                text = String.format(Locale.US, "%d:%02d", mins, secs),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = com.hermes.android.ui.theme.HermesMono,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = cs.onPrimaryContainer,
                            )
                        }
                    }
                }
                Surface(
                    color = cs.surfaceContainer,
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.85f)),
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .then(
                            if (onOpenUsageModal != null) Modifier.clickable(onClick = onOpenUsageModal)
                            else Modifier
                        )
                        .testTag("top_bar_session_cost_pill"),
                ) {
                    Text(
                        text = formatUsdCost(displayCost),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = com.hermes.android.ui.theme.HermesMono,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
                if (state.contextPaneState.activeSubagentCount > 0) {
                    Surface(
                        color = cs.surfaceContainerHigh,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(onClick = onSubagentPillClick),
                    ) {
                        Text(
                            text = "${state.contextPaneState.activeSubagentCount}⚡",
                            style = MaterialTheme.typography.labelSmall,
                            color = hermesColors.toolAccent,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = cs.outlineVariant.copy(alpha = 0.6f))
    }

    if (confirmDeleteActiveChat && onDeleteActiveChat != null) {
        AlertDialog(
            onDismissRequest = { confirmDeleteActiveChat = false },
            title = { Text("Delete this chat?") },
            text = {
                Text(
                    "Permanently delete \"${state.activeSession?.title?.ifBlank { "New Chat" } ?: "New Chat"}\" and start a fresh chat?"
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDeleteActiveChat = false
                        onDeleteActiveChat()
                    },
                    modifier = Modifier.testTag("confirm_delete_active_chat_button"),
                ) {
                    Text("Delete", color = cs.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteActiveChat = false }) {
                    Text("Cancel")
                }
            },
            modifier = Modifier.testTag("delete_active_chat_dialog"),
        )
    }
}

@Composable
private fun ArtifactsDestinationView(
    artifacts: List<ArtifactItem>,
    activeArtifact: ArtifactItem?,
    softWrapDiffs: Boolean,
    onSelectArtifact: (ArtifactItem?) -> Unit,
    onToggleSoftWrap: () -> Unit,
    onCopyText: (String) -> Unit,
    onCloseArtifact: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    var fullHeight by remember { mutableStateOf(true) }

    if (activeArtifact != null) {
        UnifiedDiffSheet(
            filePath = activeArtifact.path,
            rawDiff = activeArtifact.unifiedDiff ?: activeArtifact.contentText.orEmpty(),
            softWrap = softWrapDiffs,
            expandedFullHeight = fullHeight,
            onToggleSoftWrap = onToggleSoftWrap,
            onToggleHeightDetent = { fullHeight = !fullHeight },
            onCopy = onCopyText,
            onClose = onCloseArtifact,
            modifier = modifier
                .fillMaxSize()
                .padding(8.dp),
        )
        return
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp)
            .testTag("artifacts_list_view"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Artifacts & Diffs", style = MaterialTheme.typography.titleLarge, color = cs.onSurface)
            Surface(
                color = cs.surfaceContainerHigh,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(MaterialTheme.shapes.small)
                    .clickable(onClick = onBack),
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 14.dp)) {
                    Text("Back to Chat", style = MaterialTheme.typography.labelLarge, color = cs.primary)
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
        if (artifacts.isEmpty()) {
            Text("No artifacts or diffs generated in this session yet.", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
        } else {
            for (art in artifacts) {
                Surface(
                    color = cs.surfaceContainer,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, cs.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .clip(MaterialTheme.shapes.medium)
                        .clickable { onSelectArtifact(art) }
                        .testTag("artifact_row_${art.id}"),
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(art.title, style = MaterialTheme.typography.titleSmall, color = cs.onSurface)
                        Text(
                            text = com.hermes.android.ui.workspace.formatPathStartEllipsis(art.path),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkspacePlaceholderDestination(
    destination: WorkspaceDestination,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp)
            .testTag("workspace_destination_${destination.name}"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text(destination.title, style = MaterialTheme.typography.titleLarge, color = cs.onSurface)
                Text(destination.subtitle, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
            Surface(
                color = cs.surfaceContainerHigh,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(MaterialTheme.shapes.small)
                    .clickable(onClick = onBack),
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 14.dp)) {
                    Text("Back to Chat", style = MaterialTheme.typography.labelLarge, color = cs.primary)
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
        Text(
            text = when (destination) {
                WorkspaceDestination.COMMAND_CENTER -> "No active subagents or background processes in this session."
                WorkspaceDestination.STARMAP -> "No skills or memories mapped yet for this profile."
                else -> "${destination.title} ready for live session telemetry."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = cs.onSurfaceVariant,
        )
    }
}

@Composable
fun SmartReplySuggestionChip(
    text: String,
    onUse: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        color = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, cs.primary.copy(alpha = 0.4f)),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(18.dp)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clickable(onClick = onUse)
                    .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp)
                    .testTag("smart_reply_chip"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.AutoAwesome,
                    contentDescription = null,
                    tint = cs.primary,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("smart_reply_dismiss_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "Dismiss smart reply",
                    tint = cs.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
