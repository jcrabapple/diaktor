package com.hermes.android.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.hermes.android.data.repository.SettingsRepository
import com.hermes.android.database.entity.TimelineItemEntity
import com.hermes.android.protocol.model.SmartStartSeedBuilder
import com.hermes.android.ui.controlplane.SearchableSettingsScreen
import com.hermes.android.ui.shell.InstrumentDeckTimeline
import com.hermes.android.ui.shell.SmartReplySuggestionChip
import com.hermes.android.ui.state.SmartRepliesPluginStatus
import com.hermes.android.ui.theme.BuiltinSkins
import com.hermes.android.ui.theme.HermesTheme
import com.hermes.android.ui.theme.ThemePolarity
import com.hermes.android.ui.theme.ThemeSource
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-mdpi")
class SmartStartAndSmartRepliesTest {

    @get:Rule
    val composeRule = createComposeRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun smartStartSeedBuilderBuildsHiddenRowAndDetectsHiddenContent() {
        assertNull(SmartStartSeedBuilder.buildSeedMessages(enabled = false, instruction = "Keep it short"))
        assertNull(SmartStartSeedBuilder.buildSeedMessages(enabled = true, instruction = "   "))

        val seeds = SmartStartSeedBuilder.buildSeedMessages(enabled = true, instruction = "Keep replies short")
        assertEquals(1, seeds?.size)
        val seed = seeds!!.first()
        assertEquals("user", seed.role)
        assertEquals("hidden", seed.displayKind)
        assertTrue(seed.content.contains(SmartStartSeedBuilder.PREFACE))
        assertTrue(seed.content.contains("Keep replies short"))

        assertTrue(SmartStartSeedBuilder.isHiddenSeedContent("hidden", "anything"))
        assertTrue(SmartStartSeedBuilder.isHiddenSeedContent(null, seed.content))
        assertFalse(SmartStartSeedBuilder.isHiddenSeedContent(null, "Hello Hermes!"))
    }

    @Test
    fun timelineHidesSmartStartSeedRowsAndRendersNormalMessages() {
        val items = listOf(
            TimelineItemEntity(
                serverId = "s1",
                profileName = "default",
                sessionId = "sess-1",
                itemId = "seed-1",
                role = "user",
                content = "${SmartStartSeedBuilder.PREFACE}\n\nKeep replies short",
                displayKind = "hidden",
                createdAt = 1L,
            ),
            TimelineItemEntity(
                serverId = "s1",
                profileName = "default",
                sessionId = "sess-1",
                itemId = "u1",
                role = "user",
                content = "Check deployment status",
                createdAt = 2L,
            ),
        )

        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                InstrumentDeckTimeline(
                    items = items,
                    activeModel = "claude-sonnet-4-6",
                    activeProfile = "Default",
                    horizontalPadding = 16.dp,
                    onStarterPrompt = {},
                    onStartVoice = {},
                )
            }
        }

        composeRule.onNodeWithText("Check deployment status").assertIsDisplayed()
        composeRule.onNodeWithText("Keep replies short", substring = true).assertDoesNotExist()
    }

    @Test
    fun smartStartAndSmartRepliesPersistInSettingsRepository() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val dsFile = File(tempFolder.newFolder("ds-smart"), "settings.preferences_pb")
            val dataStore = PreferenceDataStoreFactory.create(scope = scope) { dsFile }
            val repo = SettingsRepository(dataStore)

            val initial = repo.settings.first()
            assertFalse(initial.smartStartEnabled)
            assertTrue(initial.smartRepliesEnabled)
            assertEquals(SmartStartSeedBuilder.DEFAULT_INSTRUCTION, initial.smartStartInstruction)

            repo.setSmartStartEnabled(true)
            repo.setSmartStartInstruction("Use concise bullet points.")
            repo.setSmartRepliesEnabled(false)

            val updated = repo.settings.first()
            assertTrue(updated.smartStartEnabled)
            assertEquals("Use concise bullet points.", updated.smartStartInstruction)
            assertFalse(updated.smartRepliesEnabled)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun settingsChatDisplayShowsSmartStartAndSmartRepliesTogglesAndDescriptions() {
        var smartStartToggled: Boolean? = null
        var smartStartInstructionChanged: String? = null
        var smartRepliesToggled: Boolean? = null
        var installClicked = false

        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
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
                    smartStartEnabled = true,
                    smartStartInstruction = SmartStartSeedBuilder.DEFAULT_INSTRUCTION,
                    onToggleSmartStart = { smartStartToggled = it },
                    onChangeSmartStartInstruction = { smartStartInstructionChanged = it },
                    smartRepliesEnabled = true,
                    smartRepliesPluginStatus = SmartRepliesPluginStatus.NOT_INSTALLED,
                    onToggleSmartReplies = { smartRepliesToggled = it },
                    onInstallSmartRepliesPlugin = { installClicked = true },
                )
            }
        }

        composeRule.onNodeWithTag("settings_category_CHAT").performClick()

        // Smart Start card with description, toggle, input, and preset chip.
        composeRule.onNodeWithTag("settings_list").performScrollToNode(hasTestTag("settings_smart_start_section"))
        composeRule.onNodeWithTag("settings_smart_start_section").assertIsDisplayed()
        composeRule.onNodeWithText("Automatically sends a hidden standing instruction", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("settings_smart_start_toggle").performClick()
        assertEquals(false, smartStartToggled)

        composeRule.onNodeWithTag("settings_smart_start_preset_direct_&_brief").performClick()
        assertTrue(smartStartInstructionChanged.orEmpty().contains("Be direct"))

        // Smart Replies card with description, toggle, and plugin install button.
        composeRule.onNodeWithTag("settings_list").performScrollToNode(hasTestTag("settings_smart_replies_section"))
        composeRule.onNodeWithTag("settings_smart_replies_section").assertIsDisplayed()
        composeRule.onNodeWithText("Suggests a likely follow-up reply", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("settings_smart_replies_toggle").performClick()
        assertEquals(false, smartRepliesToggled)

        composeRule.onNodeWithTag("settings_smart_replies_install_button").performClick()
        assertTrue(installClicked)
    }

    @Test
    fun smartReplyChipFillsComposerAndDismissesCleanly() {
        var used = false
        var dismissed = false

        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                SmartReplySuggestionChip(
                    text = "Run the unit tests next",
                    onUse = { used = true },
                    onDismiss = { dismissed = true },
                )
            }
        }

        composeRule.onNodeWithTag("smart_reply_chip").assertIsDisplayed().performClick()
        assertTrue(used)

        composeRule.onNodeWithTag("smart_reply_dismiss_button").performClick()
        assertTrue(dismissed)
    }
}
