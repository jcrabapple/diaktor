package com.hermes.android.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.hermes.android.audio.VoiceSessionState
import com.hermes.android.database.entity.ProfileEntity
import com.hermes.android.database.entity.SessionEntity
import com.hermes.android.database.entity.TimelineItemEntity
import com.hermes.android.ui.controlplane.buildConnectionFixHint
import com.hermes.android.ui.dock.BottomLiveDockBar
import com.hermes.android.ui.dock.ComposerTextTransforms
import com.hermes.android.ui.shell.InstrumentDeckTimeline
import com.hermes.android.ui.shell.SessionAndBotRosterContent
import com.hermes.android.ui.state.LiveDockState
import com.hermes.android.ui.theme.BuiltinSkins
import com.hermes.android.ui.theme.HermesTheme
import com.hermes.android.ui.theme.SkinToColorScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h892dp-mdpi")
class Tier1FeaturesTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun pureBlackOledRemapsDarkCanvasOnly() {
        val dark = SkinToColorScheme.convert(BuiltinSkins.tokyoNight, darkTheme = true)
        val oledDark = SkinToColorScheme.applyPureBlackOled(dark)
        assertEquals(Color.Black, oledDark.colorScheme.background)
        assertEquals(Color.Black, oledDark.colorScheme.surface)
        assertEquals(Color.Black, oledDark.extendedColors.voiceStageBg)

        val light = SkinToColorScheme.convert(BuiltinSkins.tokyoNight, darkTheme = false)
        val oledLight = SkinToColorScheme.applyPureBlackOled(light)
        assertEquals(light.colorScheme.background, oledLight.colorScheme.background)
    }

    @Test
    fun longPasteDetectionExtractsLargePasteAndPreservesDraftInstructions() {
        val bigLog = "E/Crash: stack frame\n".repeat(200) // > 3,000 chars
        val extracted = ComposerTextTransforms.detectLongPaste(
            previous = "Explain this error: ",
            incoming = "Explain this error: $bigLog",
        )
        assertNotNull(extracted)
        assertEquals("Explain this error: ", extracted!!.remainingDraft)
        assertEquals(bigLog, extracted.pastedText)

        assertNull(
            ComposerTextTransforms.detectLongPaste(
                previous = "hi ",
                incoming = "hi short paste",
            )
        )
    }

    @Test
    fun markdownListAutoContinueHandlesBulletsTasksNumbersEmptyTerminationAndCodeFences() {
        assertEquals("- first\n- ", ComposerTextTransforms.applyMarkdownListAutoContinue("- first", "- first\n"))
        assertEquals("  * nested\n  * ", ComposerTextTransforms.applyMarkdownListAutoContinue("  * nested", "  * nested\n"))
        assertEquals("- [x] done\n- [ ] ", ComposerTextTransforms.applyMarkdownListAutoContinue("- [x] done", "- [x] done\n"))
        assertEquals("1. step one\n2. ", ComposerTextTransforms.applyMarkdownListAutoContinue("1. step one", "1. step one\n"))
        // Pressing Enter on an empty bullet terminates the list cleanly
        assertEquals("- first\n", ComposerTextTransforms.applyMarkdownListAutoContinue("- first\n- ", "- first\n- \n"))
        // Inside an unclosed code fence, Enter must NOT insert a bullet
        val fenced = "```md\n- literal"
        assertEquals("$fenced\n", ComposerTextTransforms.applyMarkdownListAutoContinue(fenced, "$fenced\n"))
    }

    @Test
    fun diagnosticsCopyCoversAndroid16LocalNetworkAndWebSocket4401Vs4403() {
        val lanHint = buildConnectionFixHint("server", "http://192.168.1.50:8787", "EPERM: Operation not permitted")
        assertTrue(lanHint.contains("Local Network", ignoreCase = true))

        val ws4401 = buildConnectionFixHint("live", "https://hermes.example.com", "close code 4401")
        assertTrue(ws4401.contains("4401"))
        assertTrue(ws4401.contains("Re-pair", ignoreCase = true))

        val ws4403 = buildConnectionFixHint("live", "https://hermes.example.com", "close code 4403")
        assertTrue(ws4403.contains("4403"))
        assertTrue(ws4403.contains("proxy", ignoreCase = true) || ws4403.contains("scope", ignoreCase = true))
    }

    @Test
    fun drawerFiltersCronSessionsSurfacesNeedsYouAndShowsArchiveUndo() {
        val archivedCalls = mutableListOf<Pair<String, Boolean>>()
        val sessions = listOf(
            SessionEntity(
                serverId = "srv-1",
                profileName = "default",
                sessionId = "cron-job-1",
                title = "Nightly cron run",
                preview = "Completed",
                source = "cron",
                lastActiveAt = 3_000L,
            ),
            SessionEntity(
                serverId = "srv-1",
                profileName = "default",
                sessionId = "chat-unread",
                title = "Deploy review",
                preview = "Ready for approval",
                unread = true,
                lastActiveAt = 2_000L,
            ),
            SessionEntity(
                serverId = "srv-1",
                profileName = "default",
                sessionId = "chat-regular",
                title = "Refactor notes",
                preview = "Looks good",
                lastActiveAt = 1_000L,
            ),
        )
        val profiles = listOf(
            ProfileEntity(
                serverId = "srv-1",
                name = "default",
                displayName = "Hermes",
                openRequestCount = 1,
            ),
        )

        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                Box(modifier = Modifier.width(320.dp).height(760.dp)) {
                    SessionAndBotRosterContent(
                        activeServer = null,
                        profiles = profiles,
                        activeProfileName = "default",
                        sessions = sessions,
                        activeSessionId = "chat-regular",
                        searchQuery = "",
                        onSearchQueryChange = {},
                        onNewChat = {},
                        onSelectSession = {},
                        onOpenBotChat = {},
                        onOpenPairing = {},
                        onOpenSettings = {},
                        onArchiveSession = { sid, archived -> archivedCalls += sid to archived },
                        onPinSession = { _, _ -> },
                    )
                }
            }
        }

        // Cron session is filtered out of main Chats list
        composeRule.onNodeWithTag("drawer_session_row_cron-job-1").assertDoesNotExist()
        // Top "Needs You" priority section is visible with blocked bot & unread chat
        composeRule.onNodeWithTag("drawer_needs_you_section").assertIsDisplayed()
        composeRule.onNodeWithTag("drawer_needs_you_bot_default").assertIsDisplayed()
        // Archiving from row menu shows inline Undo bar and reverts when tapped
        composeRule.onNodeWithTag("session_row_menu_chat-regular").performClick()
        composeRule.onNodeWithTag("session_action_archive_chat-regular").performClick()
        composeRule.onNodeWithTag("drawer_undo_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("drawer_undo_button").performClick()
        assertEquals(listOf("chat-regular" to true, "chat-regular" to false), archivedCalls)
    }

    @Test
    fun timelineShowsSkeletonWhenLoadingAndUnreadWatermarkAboveUnreadItem() {
        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                Box(modifier = Modifier.width(390.dp).height(760.dp)) {
                    InstrumentDeckTimeline(
                        items = emptyList(),
                        activeModel = "claude-sonnet",
                        activeProfile = "Hermes",
                        horizontalPadding = 16.dp,
                        onStarterPrompt = {},
                        onStartVoice = {},
                        isHistoryLoading = true,
                    )
                }
            }
        }
        composeRule.onNodeWithTag("timeline_loading_skeleton").assertIsDisplayed()
    }

    @Test
    fun timelineRendersNewMessagesWatermarkDivider() {
        val items = listOf(
            TimelineItemEntity(
                serverId = "srv-1",
                profileName = "default",
                sessionId = "s-1",
                itemId = "m-1",
                role = "user",
                itemKind = "message",
                content = "Check build status",
                createdAt = 1_000L,
            ),
            TimelineItemEntity(
                serverId = "srv-1",
                profileName = "default",
                sessionId = "s-1",
                itemId = "m-2",
                role = "assistant",
                itemKind = "message",
                content = "All checks passed!",
                createdAt = 2_000L,
            ),
        )

        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                Box(modifier = Modifier.width(390.dp).height(760.dp)) {
                    InstrumentDeckTimeline(
                        items = items,
                        activeModel = "claude-sonnet",
                        activeProfile = "Hermes",
                        horizontalPadding = 16.dp,
                        onStarterPrompt = {},
                        onStartVoice = {},
                        unreadDividerItemId = "m-2",
                    )
                }
            }
        }
        composeRule.onNodeWithTag("unread_watermark_divider").assertIsDisplayed()
        composeRule.onNodeWithText("New messages").assertIsDisplayed()
    }

    @Test
    fun composerHidesMicButtonWhenHideComposerMicIsEnabled() {
        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                Box(modifier = Modifier.width(320.dp).height(240.dp)) {
                    BottomLiveDockBar(
                        dockState = LiveDockState.TEXT_COMPOSER,
                        draft = "",
                        isGenerating = false,
                        queuedPromptCount = 0,
                        activeModelLabel = "claude-sonnet",
                        voiceState = VoiceSessionState(),
                        inlineKeyboardOpen = false,
                        hideComposerMic = true,
                        onDraftChange = {},
                        onSend = {},
                        onStopGenerating = {},
                        onInsertSlash = {},
                        onToggleDictation = {},
                        onStartVoice = {},
                        onExpandVoiceStage = {},
                        onToggleMute = {},
                        onToggleInlineKeyboard = {},
                    )
                }
            }
        }
        composeRule.onNodeWithTag("composer_dictation_button").assertDoesNotExist()
    }
}
