package com.hermes.android.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.hermes.android.audio.VoiceSessionState
import com.hermes.android.database.entity.TimelineItemEntity
import com.hermes.android.ui.chat.MarkdownBlock
import com.hermes.android.ui.chat.parseMarkdownBlocks
import com.hermes.android.ui.chat.splitInlineThinking
import com.hermes.android.ui.dock.BottomLiveDockBar
import com.hermes.android.ui.dock.ModelPickerBottomSheet
import com.hermes.android.ui.shell.InstrumentDeckTimeline
import com.hermes.android.ui.shell.LiveWorkingStatusCard
import com.hermes.android.ui.state.LiveDockState
import com.hermes.android.ui.state.ModelChoiceItem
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
        composeRule.onNodeWithTag("reasoning_disclosure").assertIsDisplayed()
        composeRule.onNodeWithTag("markdown_code_block").assertIsDisplayed()
        composeRule.onNodeWithTag("live_working_status_card").assertIsDisplayed()
        composeRule.onNodeWithTag("context_window_bar").assertIsDisplayed()

        composeRule.onNodeWithTag("code_block_copy_button").performClick()
        assertEquals("echo done", copiedText)

        composeRule.onNodeWithTag("working_card_stop_button").performClick()
        assertTrue(stopped)

        // Open Model & Thinking Picker sheet via composer model pill and select Thinking + GPT-5
        composeRule.onNodeWithTag("composer_model_pill").performClick()
        composeRule.onNodeWithTag("model_picker_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("thinking_chip_high").performClick()
        assertEquals("high", selectedReasoning)
        composeRule.onNodeWithTag("model_option_gpt-5").performClick()
        assertEquals("gpt-5", selectedModel)
    }
}
