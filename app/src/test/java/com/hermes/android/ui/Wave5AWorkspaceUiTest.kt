package com.hermes.android.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.hermes.android.protocol.client.PairOutcome
import com.hermes.android.protocol.model.CompletionItem
import com.hermes.android.protocol.model.GitChangedFile
import com.hermes.android.protocol.model.GitStatusResponse
import com.hermes.android.protocol.model.ProcessEntry
import com.hermes.android.protocol.model.SubagentSnapshot
import com.hermes.android.protocol.model.WorkspaceFileEntry
import com.hermes.android.ui.dock.ComposerAttachmentChip
import com.hermes.android.ui.dock.ComposerTriggerDetector
import com.hermes.android.ui.shell.InstrumentDeckShell
import com.hermes.android.ui.state.HermesShellUiState
import com.hermes.android.ui.state.WorkspaceDestination
import com.hermes.android.ui.theme.HermesTheme
import com.hermes.android.ui.theme.ThemePolarity
import com.hermes.android.ui.theme.ThemeSource
import com.hermes.android.ui.workspace.CommandCenterUiState
import com.hermes.android.ui.workspace.DiffLineKind
import com.hermes.android.ui.workspace.FilesGitUiState
import com.hermes.android.ui.workspace.TerminalStreamEntry
import com.hermes.android.ui.workspace.UnifiedDiffParser
import com.hermes.android.ui.workspace.UnifiedDiffSheet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Wave 5A Session-Attached Workspace Verification Suite:
 * - `/` slash command drawer + `@` file/context ref popover + attachment chips + model/reasoning pill
 * - Command Center / Subagent Rail (`subagent.tail`, `subagent.steer`, `subagent.interrupt`, `process.kill`, `tnum` timers)
 * - Artifacts & Unified Diff Sheet (`320dp` single-gutter collapse with softWrap vs dual-gutter, `48dp+` controls)
 * - Files & Git switcher + Terminal live output stream
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w900dp-h900dp-mdpi")
class Wave5AWorkspaceUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun unifiedDiffParserTracksLineNumbersAndHunkKindsAccurately() {
        val sample = """
            --- a/app/Main.kt
            +++ b/app/Main.kt
            @@ -10,3 +10,4 @@ fun main()
             val a = 1
            -val b = 2
            +val b = 3
            +val c = 4
        """.trimIndent()

        val lines = UnifiedDiffParser.parse(sample)
        val removed = lines.single { it.kind == DiffLineKind.REMOVED }
        val added = lines.filter { it.kind == DiffLineKind.ADDED }

        assertEquals(11, removed.oldLineNumber)
        assertEquals(null, removed.newLineNumber)
        assertEquals(listOf(11, 12), added.map { it.newLineNumber })
    }

    @Test
    fun unifiedDiffSheetCollapsesToSingleGutterAt320dpWithSoftWrapAndTogglesToDualGutter() {
        val sampleDiff = """
            @@ -1,2 +1,2 @@
            -val oldLine = "before"
            +val newLine = "after"
        """.trimIndent()
        var softWrap by mutableStateOf(true)

        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                Box(modifier = Modifier.width(320.dp).height(600.dp)) {
                    UnifiedDiffSheet(
                        filePath = "app/src/main/java/com/hermes/android/MainActivity.kt",
                        rawDiff = sampleDiff,
                        softWrap = softWrap,
                        expandedFullHeight = true,
                        onToggleSoftWrap = { softWrap = !softWrap },
                        onToggleHeightDetent = {},
                        onCopy = {},
                        onClose = {},
                    )
                }
            }
        }

        // At 320dp + softWrap = true -> single 32dp gutter active & 48dp+ header buttons fit cleanly
        composeRule.onNodeWithTag("diff_single_gutter_list").assertIsDisplayed()
        val wrapBounds = composeRule.onNodeWithTag("diff_soft_wrap_toggle").getUnclippedBoundsInRoot()
        assertTrue((wrapBounds.bottom - wrapBounds.top) >= 47.5.dp)
        assertTrue(wrapBounds.right <= 320.5.dp)

        // Toggle softWrap off -> switches to dual-gutter horizontally scrollable mode
        composeRule.onNodeWithTag("diff_soft_wrap_toggle").performClick()
        composeRule.onNodeWithTag("diff_dual_gutter_list").assertIsDisplayed()
    }

    @Test
    fun slashDrawerAndAtRefPopoverRenderAboveComposerAndApplySelections() {
        var selectedSlash: CompletionItem? = null
        var state by mutableStateOf(
            HermesShellUiState(
                composerDraft = "/sk",
                reasoningEffort = "high",
                reasoningEffortWire = "max",
                slashCompletions = listOf(
                    CompletionItem("/skills", "/skills", "Browse installed skills", "skill"),
                    CompletionItem("/status", "/status", "Session status", "command"),
                ),
                pathCompletions = listOf(
                    CompletionItem("app/build.gradle.kts", "app/build.gradle.kts", "Gradle build script", "file"),
                ),
                attachments = listOf(
                    ComposerAttachmentChip("ref:README.md", "@README.md", "ref"),
                ),
            )
        )

        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                Box(modifier = Modifier.width(390.dp).height(760.dp)) {
                    RenderWorkspaceShell(
                        state = state,
                        onSelectCompletion = { item -> selectedSlash = item },
                    )
                }
            }
        }

        composeRule.onNodeWithTag("composer_model_pill").assertIsDisplayed()
        composeRule.onNodeWithText("hermes-agent · high (clamped: max)").assertIsDisplayed()
        composeRule.onNodeWithTag("attachment_chip_ref:README.md").assertIsDisplayed()
        composeRule.onNodeWithTag("slash_command_drawer").assertIsDisplayed()
        composeRule.onNodeWithTag("completion_row_/skills").performClick()
        assertEquals("/skills", selectedSlash?.text)

        // Switch draft to '@' trigger -> path ref popover appears
        state = state.copy(composerDraft = "Check @app/")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("at_ref_popover").assertIsDisplayed()
        composeRule.onNodeWithTag("completion_row_app/build.gradle.kts").assertIsDisplayed()
    }

    @Test
    fun commandCenterExpandsSubagentTailSupportsSteerInterruptAndProcessKill() {
        var steeredText: String? = null
        var interruptedId: String? = null
        var killedProcessId: String? = null

        var state by mutableStateOf(
            HermesShellUiState(
                activeWorkspaceDestination = WorkspaceDestination.COMMAND_CENTER,
                commandCenter = CommandCenterUiState(
                    subagents = listOf(
                        SubagentSnapshot(
                            subagentId = "sub-1",
                            goal = "Audit protocol security pins",
                            model = "claude-sonnet",
                            status = "running",
                            toolCount = 4,
                            lastTool = "read_file",
                            acceptingSteer = true,
                            startedAt = (System.currentTimeMillis() / 1000.0) - 75.0,
                        )
                    ),
                    processes = listOf(
                        ProcessEntry(
                            sessionId = "proc-9",
                            command = "./gradlew testDebugUnitTest",
                            status = "running",
                            outputPreview = "Running 60 tests...",
                        )
                    ),
                    tailTextBySubagent = mapOf("sub-1" to "Checking SPKI chain validator..."),
                ),
            )
        )

        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                Box(modifier = Modifier.width(390.dp).height(760.dp)) {
                    RenderWorkspaceShell(
                        state = state,
                        onSelectSubagent = { id ->
                            state = state.copy(commandCenter = state.commandCenter.copy(selectedSubagentId = id))
                        },
                        onSteerSubagent = { _, text -> steeredText = text },
                        onInterruptSubagent = { id -> interruptedId = id },
                        onKillProcess = { pid -> killedProcessId = pid },
                    )
                }
            }
        }

        // Expand subagent card -> live tail, Steer input, and Interrupt button appear
        composeRule.onNodeWithTag("subagent_card_sub-1").performClick()
        composeRule.onNodeWithTag("subagent_tail_text_sub-1").assertIsDisplayed()
        composeRule.onNodeWithText("Checking SPKI chain validator...").assertIsDisplayed()

        composeRule.onNodeWithTag("subagent_steer_input_sub-1").performTextInput("Focus on leaf pins")
        composeRule.onNodeWithTag("subagent_steer_send_sub-1").performClick()
        assertEquals("Focus on leaf pins", steeredText)

        composeRule.onNodeWithTag("subagent_interrupt_sub-1").performClick()
        assertEquals(null, interruptedId)
        composeRule.onNodeWithTag("confirm_interrupt_subagent_button").performClick()
        assertEquals("sub-1", interruptedId)

        composeRule.onNodeWithTag("command_center_list").performScrollToKey("proc-9")
        composeRule.onNodeWithTag("process_kill_proc-9").performClick()
        assertEquals(null, killedProcessId)
        composeRule.onNodeWithTag("confirm_kill_process_button").performClick()
        assertEquals("proc-9", killedProcessId)
    }

    @Test
    fun filesGitAndTerminalViewsRenderEntriesOpenGitDiffAndStreamTerminalOutput() {
        var requestedDiffPath: String? = null
        var state by mutableStateOf(
            HermesShellUiState(
                activeWorkspaceDestination = WorkspaceDestination.FILES_GIT,
                filesGit = FilesGitUiState(
                    currentPath = "app/src",
                    entries = listOf(
                        WorkspaceFileEntry("MainActivity.kt", "app/src/MainActivity.kt", isDir = false, size = 4096L)
                    ),
                    gitStatus = GitStatusResponse(
                        branch = "main",
                        ahead = 2,
                        behind = 0,
                        clean = false,
                        files = listOf(GitChangedFile("app/build.gradle.kts", "M", additions = 12, deletions = 3)),
                    ),
                ),
                terminalStreams = listOf(
                    TerminalStreamEntry("term-1", "BUILD SUCCESSFUL in 14s", isClosed = false)
                ),
            )
        )

        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                Box(modifier = Modifier.width(390.dp).height(760.dp)) {
                    RenderWorkspaceShell(
                        state = state,
                        onOpenGitFileDiff = { path -> requestedDiffPath = path },
                    )
                }
            }
        }

        composeRule.onNodeWithTag("file_row_MainActivity.kt").assertIsDisplayed()
        composeRule.onNodeWithTag("files_git_tab_git").performClick()
        composeRule.onNodeWithTag("git_file_row_app/build.gradle.kts").performClick()
        assertEquals("app/build.gradle.kts", requestedDiffPath)

        // Switch to Terminal Output view -> verifies live stream text
        state = state.copy(activeWorkspaceDestination = WorkspaceDestination.TERMINAL)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("terminal_output_screen").assertIsDisplayed()
        composeRule.onNodeWithText("BUILD SUCCESSFUL in 14s").assertIsDisplayed()
    }

    @androidx.compose.runtime.Composable
    private fun RenderWorkspaceShell(
        state: HermesShellUiState,
        onSelectCompletion: (CompletionItem) -> Unit = {},
        onSelectSubagent: (String?) -> Unit = {},
        onSteerSubagent: (String, String) -> Unit = { _, _ -> },
        onInterruptSubagent: (String) -> Unit = {},
        onKillProcess: (String) -> Unit = {},
        onOpenGitFileDiff: (String) -> Unit = {},
    ) {
        InstrumentDeckShell(
            state = state,
            themeSource = ThemeSource.SYNC_WITH_SERVER,
            themePolarity = ThemePolarity.DARK,
            onDraftChange = {},
            onSendDraft = {},
            onStopGenerating = {},
            onSearchQueryChange = {},
            onNewChat = {},
            onSelectSession = {},
            onOpenBotChat = {},
            onRetryConnection = {},
            onContinueGoneSession = {},
            onDismissGoneSession = {},
            onRespondLaneAApproval = { _, _, _ -> },
            onRespondLaneAClarify = { _, _ -> },
            onCancelLaneAClarify = {},
            onLaneBCurtainLifecycle = {},
            onSubmitLaneBSecret = { _, c -> c.fill('\u0000') },
            onCancelLaneBSecret = {},
            onStartVoice = {},
            onExpandVoiceStage = {},
            onCollapseVoiceStage = {},
            onToggleMute = {},
            onEndVoice = {},
            onToggleInlineVoiceKeyboard = {},
            onSelectAudioRoute = {},
            onOpenWorkspaceHub = {},
            onNavigateWorkspace = {},
            onToggleRightContextPane = {},
            onSelectContextPaneTab = {},
            onSelectThemeSource = {},
            onSelectThemePolarity = {},
            onSelectPreviewSkin = {},
            onPairHost = { _, _, _, _, _ -> PairOutcome.InvalidOrExpiredCode("test") },
            onClosePairing = {},
            onSelectCompletion = onSelectCompletion,
            onSelectSubagent = onSelectSubagent,
            onSteerSubagent = onSteerSubagent,
            onInterruptSubagent = onInterruptSubagent,
            onKillProcess = onKillProcess,
            onOpenGitFileDiff = onOpenGitFileDiff,
        )
    }
}
