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

    @Test
    fun streamingToolBurstStaysInSinglePillAndFoldsSmoothlyWhenDone() {
        val timeline = androidx.compose.runtime.mutableStateOf(
            listOf(
                TimelineItemEntity(
                    itemId = "t-live-1",
                    serverId = "s1",
                    profileName = "default",
                    sessionId = "sess1",
                    role = "tool",
                    itemKind = "tool_call",
                    toolName = "terminal",
                    toolResultSummary = "Running pytest",
                    content = "Running pytest",
                    status = "streaming",
                    createdAt = 1L,
                    updatedAt = 1L,
                )
            )
        )

        composeRule.setContent {
            HermesTheme(
                themeSource = ThemeSource.SYNC_WITH_SERVER,
                polarity = ThemePolarity.DARK,
                reducedMotionOverride = true,
            ) {
                InstrumentDeckTimeline(
                    items = timeline.value,
                    activeModel = "claude-sonnet-4-6",
                    activeProfile = "default",
                    horizontalPadding = 16.dp,
                    onStarterPrompt = {},
                    onStartVoice = {},
                    toolCallVerbosity = ToolCallVerbosity.COMPACT,
                    toolCallLayout = ToolCallLayout.COLLAPSED_GROUP,
                    toolCallsExpandedByDefault = false,
                )
            }
        }

        // While running, stays inside the single grouped pill with live row visible underneath.
        composeRule.onAllNodesWithTag("grouped_tool_pill").assertCountEquals(1)
        composeRule.onNodeWithText("Running terminal…").assertIsDisplayed()
        composeRule.onAllNodesWithTag("tool_telemetry_row").assertCountEquals(1)

        // Second tool starts while first finishes — still one unified pill, zero key swapping.
        timeline.value = listOf(
            timeline.value.first().copy(status = "committed"),
            TimelineItemEntity(
                itemId = "t-live-2",
                serverId = "s1",
                profileName = "default",
                sessionId = "sess1",
                role = "tool",
                itemKind = "tool_call",
                toolName = "read_file",
                toolResultSummary = "Reading README.md",
                content = "Reading README.md",
                status = "streaming",
                createdAt = 2L,
                updatedAt = 2L,
            ),
        )
        composeRule.onAllNodesWithTag("grouped_tool_pill").assertCountEquals(1)
        composeRule.onNodeWithText("Running read_file (2)…").assertIsDisplayed()
        composeRule.onAllNodesWithTag("tool_telemetry_row").assertCountEquals(2)

        // Burst completes — smoothly folds back into the compact "Ran 2 tools" pill.
        timeline.value = timeline.value.map { it.copy(status = "committed") }
        composeRule.onAllNodesWithTag("grouped_tool_pill").assertCountEquals(1)
        composeRule.onNodeWithText("Ran 2 tools").assertIsDisplayed()
        composeRule.onAllNodesWithTag("tool_telemetry_row").assertCountEquals(0)
    }

    @Test
    fun texMathAndRichPreviewsRenderSafelyAndPreserveCurrency() {
        val sample = """
            Price is ${'$'}5 and ${'$'}10 total, while inline energy is ${'$'}E = mc^2${'$'} and \(\alpha + \beta\).

            $$
            \frac{a + b}{2} \leq \sqrt{a^2 + b^2}
            $$

            :::preview[Metrics Card]
            <div><strong>Latency:</strong> 12ms</div>
            :::

            ```mermaid
            graph LR
              A[Phone] --> B[Hermes]
            ```

            ```svg
            <svg width="40" height="40"><circle cx="20" cy="20" r="15"/></svg>
            ```
        """.trimIndent()

        val blocks = com.hermes.android.ui.chat.parseMarkdownBlocks(sample)
        assertTrue(blocks.any { it is com.hermes.android.ui.chat.MarkdownBlock.MathBlock })
        assertTrue(blocks.any { it is com.hermes.android.ui.chat.MarkdownBlock.RichPreview && it.kind == com.hermes.android.ui.chat.RichPreviewKind.PREVIEW })
        assertTrue(blocks.any { it is com.hermes.android.ui.chat.MarkdownBlock.RichPreview && it.kind == com.hermes.android.ui.chat.RichPreviewKind.MERMAID })
        assertTrue(blocks.any { it is com.hermes.android.ui.chat.MarkdownBlock.RichPreview && it.kind == com.hermes.android.ui.chat.RichPreviewKind.SVG })

        val inline = com.hermes.android.ui.chat.buildInlineMarkdown(
            text = "Costs ${'$'}5 and ${'$'}10 but ${'$'}x^2 + \\alpha${'$'} is math.",
            inlineCodeBg = androidx.compose.ui.graphics.Color.Transparent,
            inlineCodeFg = androidx.compose.ui.graphics.Color.White,
            linkColor = androidx.compose.ui.graphics.Color.Cyan,
        ).text
        assertTrue("Currency must remain untouched: $inline", inline.contains("${'$'}5 and ${'$'}10"))
        assertTrue("Inline TeX should render Unicode math: $inline", inline.contains("x²") && inline.contains("α"))

        composeRule.setContent {
            HermesTheme(themeSource = ThemeSource.SYNC_WITH_SERVER, polarity = ThemePolarity.DARK, reducedMotionOverride = true) {
                com.hermes.android.ui.chat.MarkdownContent(
                    text = sample,
                    onCopyCode = {},
                )
            }
        }

        composeRule.onNodeWithTag("markdown_math_block").assertIsDisplayed()
        composeRule.onNodeWithTag("rich_preview_card_preview").assertIsDisplayed()
        composeRule.onNodeWithTag("rich_preview_card_mermaid").assertIsDisplayed()
        composeRule.onNodeWithTag("rich_preview_card_svg").assertIsDisplayed()
    }

    @Test
    fun readingPreferencesRenderSerifWideSpacingAndWrappedCode() {
        val prefs = com.hermes.android.ui.theme.ReadingPreferences(
            bodyFont = com.hermes.android.ui.theme.ReadingBodyFont.SERIF,
            textScale = 1.25f,
            lineHeightMultiplier = 1.75f,
            paragraphGapDp = 16,
            wideTextSpacing = true,
            codeTextScale = 1.15f,
            codeLigatures = false,
            wrapCodeLines = true,
            readingWidth = com.hermes.android.ui.theme.ReadingWidthMode.CH_65,
        )
        assertTrue(!prefs.isDefault)
        assertEquals(1.50f, prefs.copy(textScale = 3.0f).normalized().textScale)

        composeRule.setContent {
            HermesTheme(
                themeSource = ThemeSource.SYNC_WITH_SERVER,
                polarity = ThemePolarity.DARK,
                readingPreferences = prefs,
                reducedMotionOverride = true,
            ) {
                com.hermes.android.ui.chat.MarkdownContent(
                    text = "# Reading Ergonomics\n\nLong prose paragraph for **scanning**.\n\n```kotlin\nval longLine = \"0123456789012345678901234567890123456789\"\n```",
                    onCopyCode = {},
                )
            }
        }

        composeRule.onNodeWithText("Reading Ergonomics").assertIsDisplayed()
        composeRule.onNodeWithTag("markdown_code_block").assertIsDisplayed()
    }

    @Test
    fun headingOutlineExtractsSectionsAndSupportsJumpAndBack() {
        val sample = """
            # Overview

            Intro paragraph.

            ## Architecture

            Details about architecture.

            ```kotlin
            val ok = true
            ```

            | Key | Value |
            | --- | --- |
            | A | 1 |
        """.trimIndent()

        val blocks = com.hermes.android.ui.chat.parseMarkdownBlocks(sample)
        val outline = com.hermes.android.ui.chat.extractMarkdownOutline(blocks)
        assertEquals(4, outline.size)
        assertEquals("Overview", outline[0].title)
        assertEquals("Architecture", outline[1].title)

        composeRule.setContent {
            HermesTheme(
                themeSource = ThemeSource.SYNC_WITH_SERVER,
                polarity = ThemePolarity.DARK,
                readingPreferences = com.hermes.android.ui.theme.ReadingPreferences(headingNavigation = true),
                reducedMotionOverride = true,
            ) {
                com.hermes.android.ui.chat.MarkdownContent(
                    text = sample,
                    onCopyCode = {},
                )
            }
        }

        composeRule.onNodeWithTag("markdown_outline_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("markdown_outline_toggle").performClick()
        composeRule.onNodeWithTag("markdown_outline_list").assertIsDisplayed()
        composeRule.onNodeWithTag("markdown_outline_item_${outline[1].blockIndex}").performClick()
        composeRule.onNodeWithTag("markdown_outline_back").assertIsDisplayed()
        composeRule.onNodeWithTag("markdown_outline_back").performClick()
        composeRule.onNodeWithTag("markdown_outline_back").assertDoesNotExist()
    }

    @Test
    fun paragraphFocusStepsThroughBlocksAndReadingRulerRendersInTimeline() {
        val focusPrefs = com.hermes.android.ui.theme.ReadingPreferences(
            paragraphFocus = true,
            readingRuler = true,
            readingRulerPosition = 0.45f,
        )
        val items = listOf(
            TimelineItemEntity(
                itemId = "a-p2",
                serverId = "s1",
                profileName = "default",
                sessionId = "sess1",
                role = "assistant",
                itemKind = "message",
                content = "First paragraph.\n\nSecond paragraph.\n\nThird paragraph.",
                status = "committed",
                createdAt = 1L,
                updatedAt = 1L,
            ),
        )

        composeRule.setContent {
            HermesTheme(
                themeSource = ThemeSource.SYNC_WITH_SERVER,
                polarity = ThemePolarity.DARK,
                readingPreferences = focusPrefs,
                reducedMotionOverride = true,
            ) {
                InstrumentDeckTimeline(
                    items = items,
                    activeModel = "claude-sonnet-4-6",
                    activeProfile = "default",
                    horizontalPadding = 16.dp,
                    onStarterPrompt = {},
                    onStartVoice = {},
                )
            }
        }

        composeRule.onNodeWithTag("chat_reading_ruler").assertExists()
        composeRule.onNodeWithTag("markdown_paragraph_focus_bar").assertIsDisplayed()
        composeRule.onNodeWithText("First paragraph.").performClick()
        composeRule.onNodeWithTag("markdown_focused_block").assertIsDisplayed()
        composeRule.onNodeWithText("1/3").assertIsDisplayed()
        composeRule.onNodeWithTag("markdown_focus_next").performClick()
        composeRule.onNodeWithText("2/3").assertIsDisplayed()
        composeRule.onNodeWithTag("markdown_focus_clear").performClick()
        composeRule.onNodeWithTag("markdown_focused_block").assertDoesNotExist()
    }

    @Test
    fun tableCardSupportsPinnedFirstColumnCopyAndReaderModals() {
        var copiedPayload: String? = null
        val sample = """
            | Service | Latency | Status |
            | --- | --- | --- |
            | Gateway | 12ms | Healthy |
            | Room | 3ms | Healthy |

            ```kotlin
            fun greet() = "hi"
            ```
        """.trimIndent()

        composeRule.setContent {
            HermesTheme(
                themeSource = ThemeSource.SYNC_WITH_SERVER,
                polarity = ThemePolarity.DARK,
                readingPreferences = com.hermes.android.ui.theme.ReadingPreferences(
                    tablePinnedFirstColumn = true,
                    tableStripedRows = true,
                    tableRowLines = true,
                ),
                reducedMotionOverride = true,
            ) {
                com.hermes.android.ui.chat.MarkdownContent(
                    text = sample,
                    onCopyCode = { copiedPayload = it },
                )
            }
        }

        composeRule.onNodeWithTag("markdown_table_card").assertIsDisplayed()
        composeRule.onNodeWithTag("table_copy_button").performClick()
        assertTrue(copiedPayload?.contains("| Service | Latency | Status |") == true)

        composeRule.onNodeWithTag("table_reader_button").performClick()
        composeRule.onNodeWithTag("table_reader_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("table_reader_close").performClick()
        composeRule.onNodeWithTag("table_reader_dialog").assertDoesNotExist()

        composeRule.onNodeWithTag("code_block_reader_button").performClick()
        composeRule.onNodeWithTag("code_reader_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("code_reader_close").performClick()
        composeRule.onNodeWithTag("code_reader_dialog").assertDoesNotExist()
    }

    @Test
    fun completionOnlyAnnouncementEmitsLiveRegionWhenStreamingFinishes() {
        val timeline = androidx.compose.runtime.mutableStateOf(
            listOf(
                TimelineItemEntity(
                    itemId = "a-stream",
                    serverId = "s1",
                    profileName = "default",
                    sessionId = "sess1",
                    role = "assistant",
                    itemKind = "message",
                    content = "Working…",
                    status = "streaming",
                    createdAt = 1L,
                    updatedAt = 1L,
                ),
            ),
        )

        composeRule.setContent {
            HermesTheme(
                themeSource = ThemeSource.SYNC_WITH_SERVER,
                polarity = ThemePolarity.DARK,
                readingPreferences = com.hermes.android.ui.theme.ReadingPreferences(announceCompletionOnly = true),
                reducedMotionOverride = true,
            ) {
                InstrumentDeckTimeline(
                    items = timeline.value,
                    activeModel = "claude-sonnet-4-6",
                    activeProfile = "default",
                    horizontalPadding = 16.dp,
                    onStarterPrompt = {},
                    onStartVoice = {},
                )
            }
        }

        composeRule.onNodeWithTag("chat_completion_announcer").assertDoesNotExist()
        timeline.value = timeline.value.map { it.copy(status = "committed", content = "Done.") }
        composeRule.onNodeWithTag("chat_completion_announcer").assertExists()
    }

    @Test
    fun customThemeEditorShowsContrastReadoutFixesAllAndSaves() {
        var savedTheme: com.hermes.android.ui.theme.CustomTheme? = null
        val lowContrast = com.hermes.android.ui.theme.CustomTheme(
            id = "custom:demo",
            name = "Midnight Draft",
            palette = com.hermes.android.ui.theme.CustomThemePalette(
                background = "#10141A",
                surface = "#1A2029",
                text = "#353B45",
                secondary = "#2B313B",
                link = "#254070",
            ),
        )

        composeRule.setContent {
            HermesTheme(
                themeSource = ThemeSource.SYNC_WITH_SERVER,
                polarity = ThemePolarity.DARK,
                reducedMotionOverride = true,
            ) {
                com.hermes.android.ui.controlplane.CustomThemeEditorDialog(
                    initialTheme = lowContrast,
                    onDismiss = {},
                    onSave = { savedTheme = it },
                )
            }
        }

        composeRule.onNodeWithTag("custom_theme_editor_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("custom_theme_live_preview").assertIsDisplayed()
        composeRule.onNodeWithTag("custom_theme_contrast_readout").assertIsDisplayed()
        composeRule.onNodeWithTag("custom_theme_fix_all_button").assertIsDisplayed()
        composeRule.onNodeWithTag("custom_theme_fix_all_button").performClick()
        composeRule.onNodeWithTag("custom_theme_fix_all_button").assertDoesNotExist()
        composeRule.onNodeWithTag("custom_theme_save_button").performClick()

        assertTrue(savedTheme != null)
        assertTrue(
            com.hermes.android.ui.theme.CustomThemeContrastEngine.failingPairs(savedTheme!!.palette).isEmpty(),
        )
    }
}
