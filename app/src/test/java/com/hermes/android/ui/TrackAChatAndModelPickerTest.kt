package com.hermes.android.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import com.hermes.android.audio.VoiceSessionState
import com.hermes.android.database.entity.ProfileEntity
import com.hermes.android.database.entity.ServerEntity
import com.hermes.android.database.entity.SessionEntity
import com.hermes.android.database.entity.TimelineItemEntity
import com.hermes.android.protocol.model.CronJobSummary
import com.hermes.android.protocol.model.KanbanBoardSummary
import com.hermes.android.protocol.model.KanbanColumnGroup
import com.hermes.android.protocol.model.KanbanTaskDetailResponse
import com.hermes.android.protocol.model.KanbanTaskSummary
import com.hermes.android.ui.chat.MarkdownBlock
import com.hermes.android.ui.chat.parseMarkdownBlocks
import com.hermes.android.ui.chat.splitInlineThinking
import com.hermes.android.ui.controlplane.ConsoleHomeScreen
import com.hermes.android.ui.controlplane.KanbanScreen
import com.hermes.android.ui.controlplane.KanbanUiState
import com.hermes.android.ui.dock.BottomLiveDockBar
import com.hermes.android.ui.dock.ModelPickerBottomSheet
import com.hermes.android.ui.shell.InstrumentDeckShell
import com.hermes.android.ui.shell.InstrumentDeckTimeline
import com.hermes.android.ui.shell.LiveWorkingStatusCard
import com.hermes.android.ui.shell.SessionAndBotRosterContent
import com.hermes.android.ui.state.HermesShellUiState
import com.hermes.android.ui.state.LiveDockState
import com.hermes.android.ui.state.ModelChoiceItem
import com.hermes.android.ui.state.SessionUsageSnapshot
import com.hermes.android.ui.state.WorkspaceDestination
import com.hermes.android.ui.theme.HermesTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class TrackAChatAndModelPickerTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun markdownParserHandlesHeadingsListsTablesAndCodeBlocks() {
        val sample = """
            <think>Checking disk space first.</think>
            # Backup Fix
            The share is **full**.
            - Keeps last 14 snapshots
            - Same schedule

            ```bash
            ls -1d "/mnt/nas"/20* | head -n -14
            ```

            | Host | Free |
            |---|---|
            | nas01 | 1.3 TB |
        """.trimIndent()

        val (thinking, body) = splitInlineThinking(sample)
        assertEquals("Checking disk space first.", thinking)
        val blocks = parseMarkdownBlocks(body)
        assertTrue(blocks.any { it is MarkdownBlock.Heading && it.text == "Backup Fix" })
        assertTrue(blocks.any { it is MarkdownBlock.BulletList && it.items.size == 2 })
        assertTrue(blocks.any { it is MarkdownBlock.CodeBlock && it.language == "bash" })
        assertTrue(blocks.any { it is MarkdownBlock.Table && it.headers == listOf("Host", "Free") })
    }

    @Test
    fun timelineRendersGroupedToolsCodeCardWorkingStatusContextBarAndModelPicker() {
        var copiedText = ""
        var selectedModel = "claude-sonnet-4"
        var selectedReasoning: String? = null
        var stopped = false

        val timeline = listOf(
            TimelineItemEntity(
                serverId = "s1",
                profileName = "default",
                sessionId = "sess-1",
                itemId = "t1",
                role = "tool",
                itemKind = "tool_call",
                toolName = "terminal",
                content = "df -h",
                status = "committed",
                createdAt = 1000L,
            ),
            TimelineItemEntity(
                serverId = "s1",
                profileName = "default",
                sessionId = "sess-1",
                itemId = "t2",
                role = "tool",
                itemKind = "tool_call",
                toolName = "read_file",
                content = "/opt/backup.sh",
                status = "committed",
                createdAt = 1001L,
            ),
            TimelineItemEntity(
                serverId = "s1",
                profileName = "default",
                sessionId = "sess-1",
                itemId = "r1",
                role = "assistant",
                itemKind = "reasoning",
                content = "Comparing snapshot timestamps before pruning.",
                status = "committed",
                createdAt = 1002L,
            ),
            TimelineItemEntity(
                serverId = "s1",
                profileName = "default",
                sessionId = "sess-1",
                itemId = "m1",
                role = "assistant",
                itemKind = "text",
                content = "Fixed backup:\n```bash\necho done\n```",
                status = "committed",
                createdAt = 1003L,
            ),
        )

        val models = listOf(
            ModelChoiceItem("claude-sonnet-4", "Sonnet 4", "anthropic", "Anthropic"),
            ModelChoiceItem("gpt-5", "GPT-5", "openai", "OpenAI"),
        )

        composeRule.setContent {
            var pickerOpen by remember { mutableStateOf(false) }
            var activeModel by remember { mutableStateOf(selectedModel) }
            var reasoningWire by remember { mutableStateOf<String?>(null) }

            HermesTheme {
                Column(modifier = Modifier.fillMaxSize()) {
                    InstrumentDeckTimeline(
                        items = timeline,
                        activeModel = activeModel,
                        activeProfile = "default",
                        horizontalPadding = 16.dp,
                        onStarterPrompt = {},
                        onStartVoice = {},
                        onCopyText = { copiedText = it },
                        modifier = Modifier.weight(1f),
                    )
                    LiveWorkingStatusCard(
                        activeToolName = "read_file",
                        activeToolSummary = "/opt/backup.sh",
                        onStopGenerating = { stopped = true },
                    )
                    BottomLiveDockBar(
                        dockState = LiveDockState.TEXT_COMPOSER,
                        draft = "",
                        isGenerating = true,
                        queuedPromptCount = 0,
                        activeModelLabel = activeModel,
                        contextUsedTokens = 28_500L,
                        contextMaxTokens = 200_000L,
                        voiceState = VoiceSessionState(),
                        inlineKeyboardOpen = false,
                        onDraftChange = {},
                        onOpenModelPicker = { pickerOpen = true },
                        onSend = {},
                        onStopGenerating = { stopped = true },
                        onInsertSlash = {},
                        onStartVoice = {},
                        onExpandVoiceStage = {},
                        onToggleMute = {},
                        onToggleInlineKeyboard = {},
                    )
                }

                if (pickerOpen) {
                    ModelPickerBottomSheet(
                        activeModel = activeModel,
                        activeProvider = null,
                        activeReasoningWire = reasoningWire,
                        defaultReasoningEffort = "medium",
                        models = models,
                        starredModels = emptySet(),
                        isLoading = false,
                        onSelectModel = { m, _ ->
                            activeModel = m
                            selectedModel = m
                        },
                        onSelectReasoning = { _, w ->
                            reasoningWire = w
                            selectedReasoning = w
                        },
                        onToggleStar = {},
                        onDismiss = { pickerOpen = false },
                    )
                }
            }
        }

        composeRule.onNodeWithTag("grouped_tool_pill").assertIsDisplayed()
        composeRule.onNodeWithText("Ran 2 tools").assertIsDisplayed()
        composeRule.onNodeWithText("Hermes (default)").assertIsDisplayed()
        composeRule.onNodeWithTag("reasoning_disclosure").assertIsDisplayed()
        composeRule.onNodeWithTag("markdown_code_block").assertIsDisplayed()
        composeRule.onNodeWithTag("live_working_status_card").assertIsDisplayed()
        composeRule.onNodeWithTag("context_window_bar").assertIsDisplayed()

        composeRule.onNodeWithTag("code_block_copy_button").performClick()
        assertEquals("echo done", copiedText)

        composeRule.onNodeWithTag("working_card_stop_button").performClick()
        assertTrue(stopped)

        // Open Model & Thinking Picker sheet via composer model pill and verify Default vs Off vs High
        composeRule.onNodeWithTag("composer_model_pill").performClick()
        composeRule.onNodeWithTag("model_picker_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("thinking_chip_default").assertIsDisplayed()
        composeRule.onNodeWithText("Hermes default: Medium").assertIsDisplayed()
        composeRule.onNodeWithTag("thinking_chip_off").performClick()
        assertEquals("none", selectedReasoning)
        composeRule.onNodeWithTag("thinking_chip_default").performClick()
        assertEquals(null, selectedReasoning)
        composeRule.onNodeWithTag("thinking_chip_high").performClick()
        assertEquals("high", selectedReasoning)
        composeRule.onNodeWithTag("model_option_gpt-5").performClick()
        assertEquals("gpt-5", selectedModel)
    }

    @Test
    fun redesignedDrawerSwitchesBetweenChatsAndBotsTabsAndTriggersActions() {
        var navigatedDest: WorkspaceDestination? = null
        var openedBotName: String? = null
        var newChatClicked = false

        val server = ServerEntity(
            serverId = "srv-1",
            serverName = "homelab",
            deviceId = "dev-1",
        )
        val profiles = listOf(
            ProfileEntity(
                serverId = "srv-1",
                name = "default",
                displayName = "Default",
                model = "anthropic/claude-sonnet-4",
                openRequestCount = 0,
            ),
            ProfileEntity(
                serverId = "srv-1",
                name = "voice",
                displayName = "Voice Ops",
                model = "openai/gpt-5",
                openRequestCount = 1,
            ),
        )
        val sessions = listOf(
            SessionEntity(
                serverId = "srv-1",
                profileName = "default",
                sessionId = "s1",
                storedSessionId = "s1",
                title = "Fix NAS backups",
                preview = "Pruned old snapshots cleanly",
                isRunning = false,
                startedAt = 1000L,
                lastActiveAt = System.currentTimeMillis() - 120_000L,
            ),
        )

        composeRule.setContent {
            HermesTheme {
                SessionAndBotRosterContent(
                    activeServer = server,
                    profiles = profiles,
                    activeProfileName = "default",
                    sessions = sessions,
                    activeSessionId = "s1",
                    searchQuery = "",
                    onSearchQueryChange = {},
                    onNewChat = { newChatClicked = true },
                    onSelectSession = {},
                    onOpenBotChat = { openedBotName = it.name },
                    onOpenPairing = {},
                    onOpenSettings = {},
                    onNavigateWorkspace = { navigatedDest = it },
                    onOpenWorkspaceHub = {},
                )
            }
        }

        // Default Chats tab displays Diaktor header, segmented switcher, Home/Kanban shortcuts, and sessions
        composeRule.onNodeWithText("Diaktor").assertIsDisplayed()
        composeRule.onNodeWithTag("drawer_mode_switcher").assertIsDisplayed()
        composeRule.onNodeWithText("Fix NAS backups").assertIsDisplayed()
        composeRule.onNodeWithTag("drawer_tile_HOME").performClick()
        assertEquals(WorkspaceDestination.HOME, navigatedDest)

        // Switch to Tools tab -> shows top-level control plane items (Cron, Skills, Memory, Connectors, etc.)
        composeRule.onNodeWithTag("drawer_tab_tools").performClick()
        composeRule.onNodeWithTag("drawer_tools_section").assertIsDisplayed()
        composeRule.onNodeWithTag("drawer_tile_CRON").performClick()
        assertEquals(WorkspaceDestination.CRON, navigatedDest)

        // Switch to Bots tab -> shows triage banner + 2-column bot cards
        composeRule.onNodeWithTag("drawer_tab_bots").performClick()
        composeRule.onNodeWithTag("bot_roster_section").assertIsDisplayed()
        composeRule.onNodeWithText("Voice Ops needs you").assertIsDisplayed()
        composeRule.onNodeWithTag("bot_roster_row_voice").performClick()
        assertEquals("voice", openedBotName)

        // Pinned bottom + New chat button
        composeRule.onNodeWithTag("drawer_new_chat_button").performClick()
        assertTrue(newChatClicked)
    }

    @Test
    fun sessionWorkspaceOverlayContainsOnlyActiveSessionTools() {
        var pickedDest: WorkspaceDestination? = null
        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                com.hermes.android.ui.shell.WorkspaceHubOverlay(
                    onSelectDestination = { pickedDest = it },
                    onDismiss = {},
                    sessionTitle = "Fix NAS backups",
                    profileName = "default",
                    activeModelLabel = "anthropic/claude-sonnet-4",
                    contextUsedTokens = 28_000L,
                    contextMaxTokens = 200_000L,
                    activeSubagentCount = 2,
                    artifactCount = 1,
                )
            }
        }

        // Session-attached tools are present
        composeRule.onNodeWithTag("workspace_hub_overlay").assertIsDisplayed()
        composeRule.onNodeWithText("Session Workspace").assertIsDisplayed()
        composeRule.onNodeWithTag("session_workspace_usage_card").assertIsDisplayed()
        composeRule.onNodeWithTag("hub_tile_COMMAND_CENTER").assertIsDisplayed()
        composeRule.onNodeWithTag("hub_tile_FILES_GIT").assertIsDisplayed()
        composeRule.onNodeWithTag("hub_tile_ARTIFACTS").assertIsDisplayed()
        composeRule.onNodeWithTag("hub_tile_TERMINAL").assertIsDisplayed()

        // Global / profile-level destinations are NOT mixed into the session workspace menu
        composeRule.onNodeWithTag("hub_tile_KANBAN").assertDoesNotExist()
        composeRule.onNodeWithTag("hub_tile_CRON").assertDoesNotExist()
        composeRule.onNodeWithTag("hub_tile_MEMORY").assertDoesNotExist()
        composeRule.onNodeWithTag("hub_tile_SETTINGS").assertDoesNotExist()

        composeRule.onNodeWithTag("hub_tile_FILES_GIT").performClick()
        assertEquals(WorkspaceDestination.FILES_GIT, pickedDest)
    }

    @Test
    fun sidebarHidesEmptyLocalDraftSessionsUntilAMessageIsSent() {
        val server = ServerEntity(serverId = "srv-1", serverName = "homelab", deviceId = "dev-1")
        val sessions = listOf(
            SessionEntity(
                serverId = "srv-1",
                profileName = "default",
                sessionId = "local-empty-1",
                storedSessionId = "local-empty-1",
                title = "New Chat",
                preview = "",
                messageCount = 0,
                startedAt = 2000L,
                lastActiveAt = 2000L,
            ),
            SessionEntity(
                serverId = "srv-1",
                profileName = "default",
                sessionId = "srv-real-1",
                storedSessionId = "srv-real-1",
                title = "Real Server Chat",
                preview = "Here are your cron jobs",
                messageCount = 2,
                startedAt = 1000L,
                lastActiveAt = 1000L,
            ),
        )

        composeRule.setContent {
            HermesTheme {
                SessionAndBotRosterContent(
                    activeServer = server,
                    profiles = emptyList(),
                    activeProfileName = "default",
                    sessions = sessions,
                    activeSessionId = null,
                    searchQuery = "",
                    onSearchQueryChange = {},
                    onNewChat = {},
                    onSelectSession = {},
                    onOpenBotChat = {},
                    onOpenPairing = {},
                    onOpenSettings = {},
                )
            }
        }

        composeRule.onNodeWithText("Real Server Chat").assertIsDisplayed()
        composeRule.onNodeWithTag("drawer_session_row_local-empty-1").assertDoesNotExist()
    }

    @Test
    fun sidebarArchiveDeleteAndInChatMenuCompressUsageModalWorkEndToEnd() {
        var archivedPair: Pair<String, Boolean>? = null
        var deletedId: String? = null
        var compressed = false

        val server = ServerEntity(serverId = "srv-1", serverName = "homelab", deviceId = "dev-1")
        val session = SessionEntity(
            serverId = "srv-1",
            profileName = "default",
            sessionId = "s-active",
            storedSessionId = "s-active",
            title = "Server Tuning",
            preview = "Checking swap & zram",
            startedAt = 1000L,
            lastActiveAt = System.currentTimeMillis(),
        )

        var uiState by mutableStateOf(
            HermesShellUiState(
                activeServer = server,
                sessions = listOf(session),
                activeSessionId = "s-active",
                activeModelLabel = "anthropic/claude-sonnet-4",
                sessionUsage = SessionUsageSnapshot(
                    sessionId = "s-active",
                    model = "anthropic/claude-sonnet-4",
                    provider = "anthropic",
                    inputTokens = 14_200L,
                    outputTokens = 3_100L,
                    cacheReadTokens = 9_500L,
                    totalTokens = 17_300L,
                    contextUsedTokens = 28_000L,
                    contextMaxTokens = 200_000L,
                    apiCallCount = 4,
                    toolCallCount = 6,
                    estimatedCostUsd = 0.042,
                    actualCostUsd = 0.039,
                    cacheHitPercent = 66,
                ),
            )
        )

        composeRule.setContent {
            HermesTheme {
                Column(modifier = Modifier.fillMaxSize()) {
                    // 1. Verify sidebar archive & delete menu actions
                    SessionAndBotRosterContent(
                        activeServer = server,
                        profiles = emptyList(),
                        activeProfileName = "default",
                        sessions = uiState.sessions,
                        activeSessionId = uiState.activeSessionId,
                        searchQuery = "",
                        onSearchQueryChange = {},
                        onNewChat = {},
                        onSelectSession = {},
                        onOpenBotChat = {},
                        onOpenPairing = {},
                        onOpenSettings = {},
                        onArchiveSession = { id, arch -> archivedPair = id to arch },
                        onDeleteSession = { id -> deletedId = id },
                    )
                }
            }
        }

        // Open row overflow menu -> Archive
        composeRule.onNodeWithTag("session_row_menu_s-active").performClick()
        composeRule.onNodeWithTag("session_action_archive_s-active").performClick()
        assertEquals("s-active" to true, archivedPair)

        // Open row overflow menu -> Delete -> confirm dialog
        composeRule.onNodeWithTag("session_row_menu_s-active").performClick()
        composeRule.onNodeWithTag("session_action_delete_s-active").performClick()
        composeRule.onNodeWithTag("delete_session_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("confirm_delete_session_button").performClick()
        assertEquals("s-active", deletedId)
    }

    @Test
    fun inChatTopMenuOpensUsageModalTriggersCompressAndConfirmsDelete() {
        var compressed = false
        var deletedId: String? = null
        val server = ServerEntity(serverId = "srv-1", serverName = "homelab", deviceId = "dev-1")
        val session = SessionEntity(
            serverId = "srv-1",
            profileName = "default",
            sessionId = "s-chat",
            storedSessionId = "s-chat",
            title = "Deploy Check",
            startedAt = 1000L,
            lastActiveAt = System.currentTimeMillis(),
        )
        var state by mutableStateOf(
            HermesShellUiState(
                activeServer = server,
                sessions = listOf(session),
                activeSessionId = "s-chat",
                activeModelLabel = "anthropic/claude-sonnet-4",
                sessionUsage = SessionUsageSnapshot(
                    sessionId = "s-chat",
                    model = "anthropic/claude-sonnet-4",
                    provider = "anthropic",
                    inputTokens = 12_000L,
                    outputTokens = 2_400L,
                    contextUsedTokens = 24_000L,
                    contextMaxTokens = 200_000L,
                    apiCallCount = 3,
                    toolCallCount = 2,
                    actualCostUsd = 0.025,
                ),
            )
        )

        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                InstrumentDeckShell(
                    state = state,
                    themeSource = com.hermes.android.ui.theme.ThemeSource.SYNC_WITH_SERVER,
                    themePolarity = com.hermes.android.ui.theme.ThemePolarity.DARK,
                    onSelectThemeSource = {},
                    onSelectThemePolarity = {},
                    onSelectPreviewSkin = {},
                    onDraftChange = {},
                    onSendDraft = {},
                    onStopGenerating = {},
                    onNewChat = {},
                    onSelectSession = {},
                    onOpenBotChat = {},
                    onSearchQueryChange = {},
                    onStartVoice = {},
                    onExpandVoiceStage = {},
                    onCollapseVoiceStage = {},
                    onToggleMute = {},
                    onEndVoice = {},
                    onToggleInlineVoiceKeyboard = {},
                    onSelectAudioRoute = {},
                    onRespondLaneAApproval = { _, _, _ -> },
                    onRespondLaneAClarify = { _, _ -> },
                    onCancelLaneAClarify = {},
                    onSubmitLaneBSecret = { _, _ -> },
                    onCancelLaneBSecret = {},
                    onLaneBCurtainLifecycle = {},
                    onLaneBFlagSecureChanged = {},
                    onContinueGoneSession = {},
                    onDismissGoneSession = {},
                    onOpenWorkspaceHub = {},
                    onNavigateWorkspace = {},
                    onToggleRightContextPane = {},
                    onSelectContextPaneTab = {},
                    onPairHost = { _, _, _, _, _ -> error("unused") },
                    onClosePairing = {},
                    onRetryConnection = {},
                    onArchiveSession = { _, _ -> },
                    onDeleteSession = { id -> deletedId = id },
                    onCompressSession = { compressed = true },
                    onOpenUsageModal = { state = state.copy(usageModalOpen = true) },
                    onDismissUsageModal = { state = state.copy(usageModalOpen = false) },
                )
            }
        }

        // Open top bar chat menu -> click Usage & Cost -> verify modal shows cost & Compress button
        composeRule.onNodeWithTag("top_bar_chat_menu_button").performClick()
        composeRule.onNodeWithTag("chat_menu_usage_cost").performClick()
        composeRule.onNodeWithTag("session_usage_modal").assertIsDisplayed()
        composeRule.onNodeWithTag("usage_modal_cost_value").assertIsDisplayed()
        composeRule.onNodeWithTag("usage_modal_compress_button").performClick()
        assertTrue(compressed)

        // Dismiss usage modal -> open chat menu -> Delete chat -> confirm
        state = state.copy(usageModalOpen = false)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("top_bar_chat_menu_button").performClick()
        composeRule.onNodeWithTag("chat_menu_delete").performClick()
        composeRule.onNodeWithTag("delete_active_chat_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("confirm_delete_active_chat_button").performClick()
        assertEquals("s-chat", deletedId)
    }

    @Test
    fun kanbanScreenRendersListAndBoardModesOpensDetailSheetAndCreateSheet() {
        var movedPair: Pair<String, String>? = null
        val reviewTask = KanbanTaskSummary(
            id = "t-review",
            title = "Approve NAS prune script",
            status = "review",
            priority = 1,
            assignee = "default",
            latestSummary = "Ready for review",
        )
        val runningTask = KanbanTaskSummary(
            id = "t-run",
            title = "Index weekly notes",
            status = "running",
            priority = 2,
            assignee = "voice",
        )
        val readyTask = KanbanTaskSummary(
            id = "t-ready",
            title = "Rotate backup key",
            status = "ready",
            priority = 3,
            assignee = "default",
        )
        var kanbanState by mutableStateOf(
            KanbanUiState(
                boards = listOf(KanbanBoardSummary(slug = "default", name = "Home Ops", total = 3)),
                activeBoardSlug = "default",
                assignees = listOf("default", "voice"),
                columns = listOf(
                    KanbanColumnGroup(name = "review", tasks = listOf(reviewTask)),
                    KanbanColumnGroup(name = "running", tasks = listOf(runningTask)),
                    KanbanColumnGroup(name = "ready", tasks = listOf(readyTask)),
                ),
            )
        )

        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                KanbanScreen(
                    state = kanbanState,
                    availableProfiles = listOf("default", "voice"),
                    onRefresh = {},
                    onSelectBoard = {},
                    onToggleArchived = {},
                    onOpenTask = { id ->
                        if (id == "t-review") {
                            kanbanState = kanbanState.copy(
                                selectedTaskId = id,
                                selectedTaskDetail = KanbanTaskDetailResponse(task = reviewTask),
                            )
                        }
                    },
                    onDismissTask = {
                        kanbanState = kanbanState.copy(selectedTaskId = null, selectedTaskDetail = null)
                    },
                    onCreateTask = { _, _, _, _, _ -> },
                    onMoveTaskStatus = { id, status -> movedPair = id to status },
                    onReassignTask = { _, _ -> },
                    onAddComment = { _, _ -> },
                    onReclaimTask = {},
                    onDeleteTask = {},
                    onBack = {},
                )
            }
        }

        // List view semantic sections
        composeRule.onNodeWithTag("kanban_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("kanban_list_view").assertIsDisplayed()
        composeRule.onNodeWithText("NEEDS YOUR ATTENTION").assertIsDisplayed()
        composeRule.onNodeWithText("WORKING NOW").assertIsDisplayed()
        composeRule.onNodeWithText("QUEUED").assertIsDisplayed()
        composeRule.onNodeWithText("Approve NAS prune script").assertIsDisplayed()

        // Open task detail sheet & trigger 1-tap workflow move
        composeRule.onNodeWithTag("kanban_task_t-review").performClick()
        composeRule.onNodeWithTag("kanban_task_detail_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("kanban_move_done").performClick()
        assertEquals("t-review" to "done", movedPair)

        // Dismiss detail sheet, switch to Board mode, verify peeking columns
        kanbanState = kanbanState.copy(selectedTaskId = null, selectedTaskDetail = null)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("kanban_tab_board").performClick()
        composeRule.onNodeWithTag("kanban_board_view").assertIsDisplayed()
        composeRule.onNodeWithTag("kanban_board_card_t-review").assertIsDisplayed()

        // Open Create Task sheet
        composeRule.onNodeWithTag("kanban_add_task_button").performClick()
        composeRule.onNodeWithTag("kanban_create_task_sheet").assertIsDisplayed()
    }

    @Test
    fun consoleHomeScreenRendersNowBotsKanbanAndCronBentoCards() {
        var navigatedDest: WorkspaceDestination? = null
        var newChatClicked = false
        var startVoiceClicked = false
        var selectedVoiceProfile: String? = null
        var calledBotName: String? = null
        val profiles = listOf(
            ProfileEntity(serverId = "s1", name = "default", displayName = "Default", model = "claude-sonnet-4"),
            ProfileEntity(serverId = "s1", name = "voice", displayName = "Voice Ops", model = "gpt-5"),
        )
        val runningSession = SessionEntity(
            serverId = "s1",
            profileName = "default",
            sessionId = "sess-live",
            storedSessionId = "sess-live",
            title = "Checking docker health",
            isRunning = true,
            startedAt = 1000L,
            lastActiveAt = System.currentTimeMillis(),
        )
        val kanban = KanbanUiState(
            columns = listOf(
                KanbanColumnGroup(
                    name = "running",
                    tasks = listOf(KanbanTaskSummary(id = "t1", title = "Sync feeds", status = "running")),
                ),
                KanbanColumnGroup(
                    name = "review",
                    tasks = listOf(KanbanTaskSummary(id = "t2", title = "Verify backups", status = "review")),
                ),
            ),
        )
        val crons = listOf(
            CronJobSummary(
                id = "c1",
                name = "Morning Digest",
                scheduleDisplay = "07:00 daily",
                enabled = true,
            ),
        )

        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                ConsoleHomeScreen(
                    serverName = "homelab",
                    isOnline = true,
                    activeProfileName = "default",
                    profiles = profiles,
                    sessions = listOf(runningSession),
                    kanban = kanban,
                    cronJobs = crons,
                    pendingApprovalCount = 0,
                    onRefresh = {},
                    onOpenSession = {},
                    onOpenBotChat = {},
                    onOpenDestination = { navigatedDest = it },
                    onNewChat = { newChatClicked = true },
                    onBack = {},
                    onStartVoice = { startVoiceClicked = true },
                    onSelectProfile = { selectedVoiceProfile = it.name },
                    onCallBot = { calledBotName = it.name },
                )
            }
        }

        // Prominent Voice Call Hero at top of Home
        composeRule.onNodeWithTag("console_home_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("console_home_voice_hero").assertIsDisplayed()
        composeRule.onNodeWithTag("home_voice_profile_voice").performClick()
        assertEquals("voice", selectedVoiceProfile)
        composeRule.onNodeWithTag("console_home_start_voice_button").performClick()
        assertTrue(startVoiceClicked)
        composeRule.onNodeWithTag("console_home_new_chat_button").performClick()
        assertTrue(newChatClicked)

        // Scroll to Now, Bots quick-call, and Kanban/Cron bento cards
        composeRule.onNodeWithTag("console_home_list").performScrollToNode(hasTestTag("console_home_now_card"))
        composeRule.onNodeWithTag("console_home_now_card").assertIsDisplayed()

        composeRule.onNodeWithTag("console_home_list").performScrollToNode(hasTestTag("home_call_bot_voice"))
        composeRule.onNodeWithTag("home_call_bot_voice").performClick()
        assertEquals("voice", calledBotName)

        composeRule.onNodeWithTag("console_home_list").performScrollToNode(hasTestTag("console_home_kanban_card"))
        composeRule.onNodeWithTag("console_home_kanban_card").performClick()
        assertEquals(WorkspaceDestination.KANBAN, navigatedDest)

        composeRule.onNodeWithTag("console_home_cron_card").performClick()
        assertEquals(WorkspaceDestination.CRON, navigatedDest)
    }

    @Test
    fun staleWorkerSessionDoesNotShowIdleBotAsWorking() {
        val staleWorkerBot = ProfileEntity(
            serverId = "s1",
            name = "ops",
            displayName = "Ops Bot",
            model = "anthropic/claude-sonnet-4",
            workerSessionId = "old-worker-1",
            updatedAt = System.currentTimeMillis() - 600_000L, // 10 minutes stale
        )
        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                ConsoleHomeScreen(
                    serverName = "homelab",
                    isOnline = true,
                    activeProfileName = "default",
                    profiles = listOf(staleWorkerBot),
                    sessions = emptyList(),
                    kanban = KanbanUiState(),
                    cronJobs = emptyList(),
                    pendingApprovalCount = 0,
                    onRefresh = {},
                    onOpenSession = {},
                    onOpenBotChat = {},
                    onOpenDestination = {},
                    onNewChat = {},
                    onBack = {},
                )
            }
        }
        composeRule.onNodeWithTag("console_home_list").performScrollToNode(hasTestTag("console_home_bots_card"))
        composeRule.onNodeWithText("Ops Bot").assertIsDisplayed()
        composeRule.onNodeWithText("claude-sonnet-4").assertIsDisplayed()
        composeRule.onNodeWithText("● Working").assertDoesNotExist()
    }

    @Test
    fun drawerDisplaysNewTextAndVoiceChatButtonsAndTriggersBoth() {
        var newTextClicked = false
        var newVoiceClicked = false
        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                SessionAndBotRosterContent(
                    activeServer = ServerEntity(
                        serverId = "s1",
                        serverName = "homelab",
                        deviceId = "dev-1",
                    ),
                    profiles = emptyList(),
                    activeProfileName = "default",
                    sessions = emptyList(),
                    activeSessionId = null,
                    searchQuery = "",
                    onSearchQueryChange = {},
                    onNewChat = { newTextClicked = true },
                    onNewVoiceChat = { newVoiceClicked = true },
                    onSelectSession = {},
                    onOpenBotChat = {},
                    onOpenPairing = {},
                    onOpenSettings = {},
                )
            }
        }

        composeRule.onNodeWithText("New Text Chat").assertIsDisplayed()
        composeRule.onNodeWithText("New Voice Chat").assertIsDisplayed()
        composeRule.onNodeWithTag("drawer_new_chat_button").performClick()
        assertTrue(newTextClicked)
        composeRule.onNodeWithTag("drawer_new_voice_chat_button").performClick()
        assertTrue(newVoiceClicked)
    }

    @Test
    fun topBarShowsTimerAndSessionCostBelowTitlePill() {
        var usageOpened = false
        val state = HermesShellUiState(
            activeServer = ServerEntity(
                serverId = "s1",
                serverName = "homelab",
                deviceId = "dev-1",
            ),
            activeProfileName = "default",
            activeSessionId = "s-chat",
            sessions = listOf(
                SessionEntity(
                    sessionId = "s-chat",
                    storedSessionId = "s-chat",
                    serverId = "s1",
                    profileName = "default",
                    title = "Research other Hermes clients",
                    startedAt = 1000L,
                    lastActiveAt = 2000L,
                ),
            ),
            isGenerating = true,
            sessionUsage = SessionUsageSnapshot(
                sessionId = "s-chat",
                actualCostUsd = 0.042,
            ),
        )

        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                InstrumentDeckShell(
                    state = state,
                    themeSource = com.hermes.android.ui.theme.ThemeSource.SYNC_WITH_SERVER,
                    themePolarity = com.hermes.android.ui.theme.ThemePolarity.DARK,
                    onSelectThemeSource = {},
                    onSelectThemePolarity = {},
                    onSelectPreviewSkin = {},
                    onDraftChange = {},
                    onSendDraft = {},
                    onStopGenerating = {},
                    onNewChat = {},
                    onSelectSession = {},
                    onOpenBotChat = {},
                    onSearchQueryChange = {},
                    onStartVoice = {},
                    onExpandVoiceStage = {},
                    onCollapseVoiceStage = {},
                    onToggleMute = {},
                    onEndVoice = {},
                    onToggleInlineVoiceKeyboard = {},
                    onSelectAudioRoute = {},
                    onRespondLaneAApproval = { _, _, _ -> },
                    onRespondLaneAClarify = { _, _ -> },
                    onCancelLaneAClarify = {},
                    onSubmitLaneBSecret = { _, _ -> },
                    onCancelLaneBSecret = {},
                    onLaneBCurtainLifecycle = {},
                    onLaneBFlagSecureChanged = {},
                    onContinueGoneSession = {},
                    onDismissGoneSession = {},
                    onOpenWorkspaceHub = {},
                    onNavigateWorkspace = {},
                    onToggleRightContextPane = {},
                    onSelectContextPaneTab = {},
                    onPairHost = { _, _, _, _, _ -> error("unused") },
                    onClosePairing = {},
                    onRetryConnection = {},
                    onOpenUsageModal = { usageOpened = true },
                )
            }
        }

        val titleBounds = composeRule.onNodeWithTag("top_bar_title_pill")
            .assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        val timerBounds = composeRule.onNodeWithTag("top_bar_live_timer_pill")
            .assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        val costBounds = composeRule.onNodeWithTag("top_bar_session_cost_pill")
            .assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot

        assertTrue("Expected timer pill below title pill", timerBounds.top >= titleBounds.bottom)
        assertTrue("Expected cost pill below title pill", costBounds.top >= titleBounds.bottom)
        assertTrue("Expected cost pill to the right of timer pill", costBounds.left >= timerBounds.right)
        composeRule.onNodeWithText("$0.042").assertIsDisplayed()
        composeRule.onNodeWithTag("top_bar_session_cost_pill").performClick()
        assertTrue(usageOpened)
    }
}
