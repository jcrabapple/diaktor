package com.hermes.android.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.hermes.android.protocol.model.EndpointDescriptor
import com.hermes.android.protocol.model.EndpointKind
import com.hermes.android.protocol.model.RollbackCheckpoint
import com.hermes.android.protocol.model.SessionControlSnapshot
import com.hermes.android.protocol.model.SessionControlSubgoal
import com.hermes.android.security.EncryptedBackupCodec
import com.hermes.android.ui.chat.AgentReactionBadgesRow
import com.hermes.android.ui.chat.AsideOverlayCard
import com.hermes.android.ui.chat.BackgroundTasksStrip
import com.hermes.android.ui.chat.MessageQuickReactionBar
import com.hermes.android.ui.chat.PassageCommentsStrip
import com.hermes.android.ui.chat.SessionControlStrip
import com.hermes.android.ui.controlplane.CronJobsScreen
import com.hermes.android.ui.state.AsideCardState
import com.hermes.android.ui.state.BackgroundTaskUiItem
import com.hermes.android.ui.state.CronRunEntry
import com.hermes.android.ui.state.PassageComment
import com.hermes.android.ui.state.PassageCommentFormatter
import com.hermes.android.ui.state.QuickReactionPreset
import com.hermes.android.ui.state.RollbackUiState
import com.hermes.android.ui.theme.HermesTheme
import com.hermes.android.ui.workspace.FilesAndGitScreen
import com.hermes.android.ui.workspace.FilesGitUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h892dp-mdpi")
class Tier2FeaturesTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun encryptedBackupCodecRoundTripsRejectsWrongPassphraseAndComputesDiff() {
        val payload = EncryptedBackupCodec.DiaktorBackupPayload(
            servers = listOf(
                EncryptedBackupCodec.BackupServerProfile(
                    serverId = "srv-prod",
                    serverName = "Home Server",
                    endpoints = listOf(
                        EndpointDescriptor(
                            url = "https://hermes.tailnet.ts.net",
                            kind = EndpointKind.TAILSCALE,
                            spkiSha256 = "sha256/abc123",
                        )
                    ),
                )
            ),
            settings = EncryptedBackupCodec.BackupSettingsSnapshot(
                pureBlackOled = true,
                flatNoGlow = true,
                hideComposerMic = true,
            ),
        )

        val encrypted = EncryptedBackupCodec.encrypt(payload, "correct-horse-battery")
        val rawText = String(encrypted, Charsets.UTF_8)
        assertFalse("Ciphertext must not leak server URL in plaintext", rawText.contains("hermes.tailnet.ts.net"))
        assertTrue(rawText.contains("diaktor-backup-v1"))

        val wrong = EncryptedBackupCodec.decrypt(encrypted, "wrong-passphrase")
        assertTrue("Wrong passphrase must fail decryption", wrong.isFailure)

        val decrypted = EncryptedBackupCodec.decrypt(encrypted, "correct-horse-battery").getOrThrow()
        assertEquals("Home Server", decrypted.servers.first().serverName)
        assertTrue(decrypted.settings.pureBlackOled)
        assertTrue(decrypted.settings.hideComposerMic)

        val diff = EncryptedBackupCodec.computeDiff(
            incoming = decrypted,
            existingServerIds = emptySet(),
            currentSettings = EncryptedBackupCodec.BackupSettingsSnapshot(),
        )
        assertEquals(listOf("Home Server"), diff.serversToAdd)
        assertTrue(diff.changedSettings.any { it.contains("Pure-Black OLED") })
        assertTrue(diff.changedSettings.any { it.contains("Hide composer mic") })
    }

    @Test
    fun passageCommentFormatterBatchesMultipleCommentsWithDraft() {
        val comments = listOf(
            PassageComment("1", 1, "val x = 42", "Assistant reply", "Why 42?"),
            PassageComment("2", 2, "exit code 1", "Tool: terminal", ""),
        )
        val composed = PassageCommentFormatter.composePrompt(comments, "Please fix both.")
        assertTrue(composed.contains("[1] (Assistant reply):"))
        assertTrue(composed.contains("> val x = 42"))
        assertTrue(composed.contains("Comment: Why 42?"))
        assertTrue(composed.contains("[2] (Tool: terminal):"))
        assertTrue(composed.endsWith("Please fix both."))
    }

    @Test
    fun tier2ChatOverlaysRenderAndDispatchActions() {
        var controlAction: String? = null
        var dismissedAside = false
        var reactedPreset: QuickReactionPreset? = null

        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                Box(modifier = Modifier.width(390.dp).height(760.dp)) {
                    androidx.compose.foundation.layout.Column {
                        AsideOverlayCard(
                            aside = AsideCardState(question = "What does O(n log n) mean?", answer = "Linearithmic time."),
                            onCopy = {},
                            onInsertIntoComposer = {},
                            onDismiss = { dismissedAside = true },
                        )
                        BackgroundTasksStrip(
                            tasks = listOf(
                                BackgroundTaskUiItem("bg-1", "scan repo", status = "completed", output = "No vulnerabilities")
                            ),
                            onCopy = {},
                            onInsertIntoComposer = {},
                            onDismissTask = {},
                        )
                        SessionControlStrip(
                            control = SessionControlSnapshot(
                                active = true,
                                kind = "goal",
                                status = "waiting",
                                title = "Monitor deploy",
                                subgoals = listOf(SessionControlSubgoal("1", "Check health", done = true)),
                            ),
                            onAction = { act, _ -> controlAction = act },
                        )
                        PassageCommentsStrip(
                            comments = listOf(PassageComment("c1", 1, "quoted line", "Reply", "Check this")),
                            onRemove = {},
                            onClearAll = {},
                        )
                        MessageQuickReactionBar(
                            selectedEmojis = emptySet(),
                            onReact = { reactedPreset = it },
                        )
                        AgentReactionBadgesRow(emojis = listOf("🔥", "✅"))
                    }
                }
            }
        }

        composeRule.onNodeWithTag("aside_overlay_card").assertIsDisplayed()
        composeRule.onNodeWithTag("background_task_card_bg-1").assertIsDisplayed()
        composeRule.onNodeWithTag("session_control_strip").assertIsDisplayed()
        composeRule.onNodeWithTag("passage_comment_chip_1").assertIsDisplayed()
        composeRule.onNodeWithTag("agent_reaction_badges").assertIsDisplayed()

        composeRule.onNodeWithTag("session_control_unwait").performClick()
        assertEquals("unwait", controlAction)

        composeRule.onNodeWithTag("aside_dismiss_button").performClick()
        assertTrue(dismissedAside)

        composeRule.onNodeWithTag("quick_reaction_verify").performClick()
        assertEquals(QuickReactionPreset.VERIFY, reactedPreset)
    }

    @Test
    fun filesAndGitRollbackTabShowsCheckpointsAndConfirmsRestore() {
        var restoredId: String? = null
        var diffedId: String? = null

        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                Box(modifier = Modifier.width(390.dp).height(760.dp)) {
                    FilesAndGitScreen(
                        state = FilesGitUiState(),
                        softWrapDiffs = true,
                        onRefresh = {},
                        onOpenDirectory = {},
                        onOpenFile = {},
                        onOpenGitFileDiff = {},
                        onToggleSoftWrap = {},
                        onCopyText = {},
                        onDismissDiffOrPreview = {},
                        rollbackState = RollbackUiState(
                            checkpoints = listOf(
                                RollbackCheckpoint(
                                    id = "cp-9",
                                    label = "Before refactor",
                                    files = listOf("MainActivity.kt", "Theme.kt"),
                                )
                            )
                        ),
                        onOpenRollbackDiff = { diffedId = it },
                        onRestoreRollback = { id, _ -> restoredId = id },
                    )
                }
            }
        }

        composeRule.onNodeWithTag("files_git_tab_checkpoints").performClick()
        composeRule.onNodeWithTag("rollback_row_cp-9").assertIsDisplayed()
        composeRule.onNodeWithTag("rollback_diff_cp-9").performClick()
        assertEquals("cp-9", diffedId)

        composeRule.onNodeWithTag("rollback_restore_cp-9").performClick()
        assertEquals(null, restoredId)
        composeRule.onNodeWithTag("confirm_rollback_restore_button").performClick()
        assertEquals("cp-9", restoredId)
    }

    @Test
    fun cronRunsInboxFiltersFailuresAndSupportsAskAndContinueActions() {
        var askedRunId: String? = null
        var continuedRunId: String? = null
        val runs = listOf(
            CronRunEntry("run-ok", "Morning Brief", "Morning Brief", "All clear", isError = false, unread = false, startedAtMs = 2_000L, dayBucket = "Today"),
            CronRunEntry("run-fail", "Nightly Backup", "Nightly Backup", "Error: disk full", isError = true, unread = true, startedAtMs = 1_000L, dayBucket = "Today"),
        )

        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                Box(modifier = Modifier.width(390.dp).height(760.dp)) {
                    CronJobsScreen(
                        jobs = emptyList(),
                        isLoading = false,
                        onRefresh = {},
                        onCronAction = { _, _ -> },
                        cronRuns = runs,
                        onAskAboutCronRun = { askedRunId = it.sessionId },
                        onContinueCronRun = { continuedRunId = it.sessionId },
                        onBack = {},
                    )
                }
            }
        }

        composeRule.onNodeWithTag("cron_tab_runs").performClick()
        composeRule.onNodeWithTag("cron_run_row_run-ok").assertIsDisplayed()
        composeRule.onNodeWithTag("cron_run_row_run-fail").assertIsDisplayed()

        composeRule.onNodeWithTag("cron_runs_filter_failures").performClick()
        composeRule.onNodeWithTag("cron_run_row_run-ok").assertDoesNotExist()
        composeRule.onNodeWithTag("cron_run_row_run-fail").assertIsDisplayed()

        composeRule.onNodeWithTag("cron_run_ask_run-fail").performClick()
        assertEquals("run-fail", askedRunId)

        composeRule.onNodeWithTag("cron_run_continue_run-fail").performClick()
        assertEquals("run-fail", continuedRunId)
    }

    @Test
    fun liveChatReplyNotificationsAreDecoupledFromCronJobNotifications() {
        val liveReply = com.hermes.android.protocol.model.DecryptedPushPayload(
            kind = "chat_reply",
            sessionId = "sess-live-1",
            title = "Refactor plan",
            preview = "Finished analyzing the module.",
        )
        val routineCron = com.hermes.android.protocol.model.DecryptedPushPayload(
            kind = "cron_run",
            source = "cron",
            sessionId = "cron-42",
            title = "Hourly digest",
            preview = "No changes found.",
            status = "ok",
        )
        val failedCron = com.hermes.android.protocol.model.DecryptedPushPayload(
            kind = "cron_run",
            source = "cron",
            sessionId = "cron-43",
            title = "Nightly backup failed",
            preview = "Error: permission denied",
            status = "failed",
        )
        val approval = com.hermes.android.protocol.model.DecryptedPushPayload(
            kind = "approval",
            promptId = "req-1",
            sessionId = "sess-live-1",
            title = "Approval required",
            preview = "git push",
        )

        // Default: live chat replies ON, cron notifications OFF
        assertTrue(
            com.hermes.android.push.HermesPushProcessor.shouldDeliverPush(
                liveReply,
                notifyChatTurnEnd = true,
                cronMode = com.hermes.android.data.repository.CronNotificationMode.OFF,
            )
        )
        assertFalse(
            "Routine cron jobs must NEVER fire when cron alerts are Off",
            com.hermes.android.push.HermesPushProcessor.shouldDeliverPush(
                routineCron,
                notifyChatTurnEnd = true,
                cronMode = com.hermes.android.data.repository.CronNotificationMode.OFF,
            ),
        )
        assertFalse(
            com.hermes.android.push.HermesPushProcessor.shouldDeliverPush(
                failedCron,
                notifyChatTurnEnd = true,
                cronMode = com.hermes.android.data.repository.CronNotificationMode.OFF,
            )
        )

        // Failures-only mode: routine cron stays silent, failed cron alerts
        assertFalse(
            com.hermes.android.push.HermesPushProcessor.shouldDeliverPush(
                routineCron,
                notifyChatTurnEnd = true,
                cronMode = com.hermes.android.data.repository.CronNotificationMode.FAILURES_ONLY,
            )
        )
        assertTrue(
            com.hermes.android.push.HermesPushProcessor.shouldDeliverPush(
                failedCron,
                notifyChatTurnEnd = true,
                cronMode = com.hermes.android.data.repository.CronNotificationMode.FAILURES_ONLY,
            )
        )

        // Turning off live chat replies suppresses live replies without suppressing approvals
        assertFalse(
            com.hermes.android.push.HermesPushProcessor.shouldDeliverPush(
                liveReply,
                notifyChatTurnEnd = false,
                cronMode = com.hermes.android.data.repository.CronNotificationMode.ALL,
            )
        )
        assertTrue(
            com.hermes.android.push.HermesPushProcessor.shouldDeliverPush(
                approval,
                notifyChatTurnEnd = false,
                cronMode = com.hermes.android.data.repository.CronNotificationMode.OFF,
            )
        )
    }
}
