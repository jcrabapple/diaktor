package com.hermes.android.ui

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.hermes.android.data.repository.ThinkingVerbosity
import com.hermes.android.data.repository.ToolCallLayout
import com.hermes.android.data.repository.ToolCallVerbosity
import com.hermes.android.database.entity.TimelineItemEntity
import com.hermes.android.ui.chat.MarkdownBlock
import com.hermes.android.ui.chat.parseMarkdownBlocks
import com.hermes.android.ui.chat.splitInlineThinking
import com.hermes.android.ui.controlplane.SearchableSettingsScreen
import com.hermes.android.ui.shell.InstrumentDeckTimeline
import com.hermes.android.ui.theme.BuiltinSkins
import com.hermes.android.ui.theme.HermesTheme
import com.hermes.android.ui.theme.ThemePolarity
import com.hermes.android.ui.theme.ThemeSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-mdpi")
class ChatDisplayAndMarkdownUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleTimeline(): List<TimelineItemEntity> = listOf(
        TimelineItemEntity(
            serverId = "s1",
            profileName = "default",
            sessionId = "sess-1",
            itemId = "u1",
            role = "user",
            content = "Check **status** and run:\n- [x] Verify DNS\n- [ ] Check disk",
            createdAt = 1L,
        ),
        TimelineItemEntity(
            serverId = "s1",
            profileName = "default",
            sessionId = "sess-1",
            itemId = "r1",
            role = "assistant",
            itemKind = "reasoning",
            content = "Checking host metrics first.",
            createdAt = 2L,
        ),
        TimelineItemEntity(
            serverId = "s1",
            profileName = "default",
            sessionId = "sess-1",
            itemId = "t1",
            role = "tool",
            itemKind = "tool_call",
            toolName = "terminal",
            toolArgsJson = "{\"cmd\":\"df -h\"}",
            toolResultSummary = "/dev/nvme0n1 42% used",
            content = "/dev/nvme0n1 42% used",
            createdAt = 3L,
        ),
        TimelineItemEntity(
            serverId = "s1",
            profileName = "default",
            sessionId = "sess-1",
            itemId = "t2",
            role = "tool",
            itemKind = "tool_call",
            toolName = "web_search",
            toolArgsJson = "{\"q\":\"hermes status\"}",
            toolResultSummary = "All green",
            content = "All green",
            createdAt = 4L,
        ),
        TimelineItemEntity(
            serverId = "s1",
            profileName = "default",
            sessionId = "sess-1",
            itemId = "a1",
            role = "assistant",
            content = "<think>Synthesizing results</think>All systems are **healthy**.\n\nSee [docs](https://example.com).",
            createdAt = 5L,
        ),
    )

    @Test
    fun splitInlineThinkingHandlesClosedAndStreamingOpenTags() {
        val (closedThink, closedBody) = splitInlineThinking("<think>Step 1</think>Final answer")
        assertEquals("Step 1", closedThink)
        assertEquals("Final answer", closedBody)

        val (openThink, openBody) = splitInlineThinking("Prefix <think>Still streaming reasoning")
        assertEquals("Still streaming reasoning", openThink)
        assertEquals("Prefix", openBody)
    }

    @Test
    fun parseMarkdownBlocksSupportsTaskListsAndNestedBullets() {
        val blocks = parseMarkdownBlocks("- [x] Done task\n  - Nested bullet\n- [ ] Pending task")
        assertEquals(1, blocks.size)
        val list = blocks.first() as MarkdownBlock.BulletList
        assertEquals(3, list.items.size)
        assertEquals(true, list.items[0].checked)
        assertEquals(1, list.items[1].indentLevel)
        assertEquals(false, list.items[2].checked)
    }

    @Test
    fun userAndAgentMessagesHaveCopyButtonsMarkdownAndSelectTextSheet() {
        val copied = mutableListOf<String>()
        composeRule.setContent {
            HermesTheme(themeSource = ThemeSource.SYNC_WITH_SERVER, polarity = ThemePolarity.DARK) {
                InstrumentDeckTimeline(
                    items = sampleTimeline(),
                    activeModel = "claude-sonnet-4-6",
                    activeProfile = "default",
                    horizontalPadding = 16.dp,
                    onStarterPrompt = {},
                    onStartVoice = {},
                    onCopyText = { copied.add(it) },
                    thinkingVerbosity = ThinkingVerbosity.FULL,
                    toolCallVerbosity = ToolCallVerbosity.DETAILED,
                    toolCallLayout = ToolCallLayout.INDIVIDUAL_LINES,
                )
            }
        }

        // User message renders markdown task items AND has a dedicated Copy button
        composeRule.onNodeWithText("Verify DNS").assertIsDisplayed()
        composeRule.onNodeWithTag("user_message_copy_button").assertIsDisplayed().performClick()
        assertTrue(copied.last().contains("Verify DNS"))

        // Thinking = FULL expands reasoning text immediately inline
        composeRule.onNodeWithText("Checking host metrics first.").assertIsDisplayed()
        composeRule.onNodeWithText("Synthesizing results").assertIsDisplayed()

        // Tool layout = INDIVIDUAL_LINES + DETAILED shows both tool rows with inline Args
        composeRule.onAllNodesWithTag("tool_telemetry_row").assertCountEquals(2)
        composeRule.onNodeWithText("Args: {\"cmd\":\"df -h\"}").assertIsDisplayed()

        // Agent message has both Copy button and Select Text sheet trigger
        composeRule.onNodeWithTag("message_copy_button").assertIsDisplayed().performClick()
        assertTrue(copied.last().contains("All systems are **healthy**"))

        composeRule.onNodeWithTag("message_select_button").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("select_text_sheet").assertIsDisplayed()
    }

    @Test
    fun offVerbosityHidesThinkingAndToolsWhileCollapsedGroupsThem() {
        composeRule.setContent {
            HermesTheme(themeSource = ThemeSource.SYNC_WITH_SERVER, polarity = ThemePolarity.DARK) {
                InstrumentDeckTimeline(
                    items = sampleTimeline(),
                    activeModel = "claude-sonnet-4-6",
                    activeProfile = "default",
                    horizontalPadding = 16.dp,
                    onStarterPrompt = {},
                    onStartVoice = {},
                    thinkingVerbosity = ThinkingVerbosity.OFF,
                    toolCallVerbosity = ToolCallVerbosity.OFF,
                    toolCallLayout = ToolCallLayout.COLLAPSED_GROUP,
                )
            }
        }

        composeRule.onAllNodesWithTag("reasoning_disclosure").assertCountEquals(0)
        composeRule.onAllNodesWithTag("grouped_tool_pill").assertCountEquals(0)
        composeRule.onAllNodesWithTag("tool_telemetry_row").assertCountEquals(0)
    }

    @Test
    fun settingsScreenExposesThinkingAndToolDisplayControls() {
        var thinkingPicked: ThinkingVerbosity? = null
        var toolVerbPicked: ToolCallVerbosity? = null
        var toolLayoutPicked: ToolCallLayout? = null
        var toolDefaultExpandedPicked: Boolean? = null

        composeRule.setContent {
            HermesTheme(themeSource = ThemeSource.SYNC_WITH_SERVER, polarity = ThemePolarity.DARK) {
                SearchableSettingsScreen(
                    themeSource = ThemeSource.SYNC_WITH_SERVER,
                    themePolarity = ThemePolarity.DARK,
                    activeSkin = BuiltinSkins.tokyoNight,
                    pushEndpoint = "",
                    pushStatusMessage = null,
                    onSelectThemeSource = {},
                    onSelectThemePolarity = {},
                    onSelectPreviewSkin = {},
                    onRegisterPushEndpoint = {},
                    onRequestUnifiedPushDistributor = {},
                    onOpenDestination = {},
                    onOpenPairing = {},
                    onBack = {},
                    thinkingVerbosity = ThinkingVerbosity.SUMMARY,
                    toolCallVerbosity = ToolCallVerbosity.COMPACT,
                    toolCallLayout = ToolCallLayout.COLLAPSED_GROUP,
                    toolCallsExpandedByDefault = false,
                    onSelectThinkingVerbosity = { thinkingPicked = it },
                    onSelectToolCallVerbosity = { toolVerbPicked = it },
                    onSelectToolCallLayout = { toolLayoutPicked = it },
                    onSelectToolCallsExpandedByDefault = { toolDefaultExpandedPicked = it },
                )
            }
        }

        composeRule.onNodeWithTag("settings_category_CHAT").performClick()

        composeRule.onNodeWithTag("settings_thinking_FULL").performClick()
        assertEquals(ThinkingVerbosity.FULL, thinkingPicked)

        composeRule.onNodeWithTag("settings_tool_verbosity_DETAILED").performClick()
        assertEquals(ToolCallVerbosity.DETAILED, toolVerbPicked)

        composeRule.onNodeWithTag("settings_tool_layout_INDIVIDUAL_LINES").performClick()
        assertEquals(ToolCallLayout.INDIVIDUAL_LINES, toolLayoutPicked)

        composeRule.onNodeWithTag("settings_tool_default_expanded").performClick()
        assertEquals(true, toolDefaultExpandedPicked)
    }

    @Test
    fun toolCallsExpandedByDefaultExpandsGroupedToolsImmediatelyInTimeline() {
        composeRule.setContent {
            HermesTheme(themeSource = ThemeSource.SYNC_WITH_SERVER, polarity = ThemePolarity.DARK) {
                InstrumentDeckTimeline(
                    items = sampleTimeline(),
                    activeModel = "claude-sonnet-4-6",
                    activeProfile = "default",
                    horizontalPadding = 16.dp,
                    onStarterPrompt = {},
                    onStartVoice = {},
                    thinkingVerbosity = ThinkingVerbosity.SUMMARY,
                    toolCallVerbosity = ToolCallVerbosity.COMPACT,
                    toolCallLayout = ToolCallLayout.COLLAPSED_GROUP,
                    toolCallsExpandedByDefault = true,
                )
            }
        }

        composeRule.onNodeWithTag("grouped_tool_pill").assertIsDisplayed()
        composeRule.onAllNodesWithTag("tool_telemetry_row").assertCountEquals(2)
    }

    @Test
    fun toolCallsCollapsedByDefaultHidesGroupedToolRowsUntilTapped() {
        composeRule.setContent {
            HermesTheme(themeSource = ThemeSource.SYNC_WITH_SERVER, polarity = ThemePolarity.DARK) {
                InstrumentDeckTimeline(
                    items = sampleTimeline(),
                    activeModel = "claude-sonnet-4-6",
                    activeProfile = "default",
                    horizontalPadding = 16.dp,
                    onStarterPrompt = {},
                    onStartVoice = {},
                    thinkingVerbosity = ThinkingVerbosity.SUMMARY,
                    toolCallVerbosity = ToolCallVerbosity.COMPACT,
                    toolCallLayout = ToolCallLayout.COLLAPSED_GROUP,
                    toolCallsExpandedByDefault = false,
                )
            }
        }

        composeRule.onNodeWithTag("grouped_tool_pill").assertIsDisplayed()
        composeRule.onAllNodesWithTag("tool_telemetry_row").assertCountEquals(0)
    }
}
