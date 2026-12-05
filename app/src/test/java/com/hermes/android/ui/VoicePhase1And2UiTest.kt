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
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import com.hermes.android.audio.VoicePhase
import com.hermes.android.audio.VoiceSessionState
import com.hermes.android.audio.chained.VadSpeedPreset
import com.hermes.android.audio.chained.VoiceInputMode
import com.hermes.android.database.entity.ProfileEntity
import com.hermes.android.protocol.model.ToolsetSummary
import com.hermes.android.protocol.model.VoiceConfigResponse
import com.hermes.android.protocol.model.VoiceEndpointChannelConfig
import com.hermes.android.ui.controlplane.GeminiLiveValidationState
import com.hermes.android.ui.controlplane.GeminiLiveValidationStatus
import com.hermes.android.ui.controlplane.VoiceEngineOption
import com.hermes.android.ui.controlplane.VoiceProfileWizardConfig
import com.hermes.android.ui.controlplane.VoiceProfileWizardSheet
import com.hermes.android.ui.controlplane.VoiceRecommendationItem
import com.hermes.android.ui.controlplane.VoiceSetupUiState
import com.hermes.android.ui.dock.FullScreenVoiceStage
import com.hermes.android.ui.shell.InstrumentDeckShell
import com.hermes.android.ui.state.HermesShellUiState
import com.hermes.android.ui.state.ModelChoiceItem
import com.hermes.android.ui.state.WorkspaceDestination
import com.hermes.android.ui.theme.HermesTheme
import com.hermes.android.ui.theme.ThemePolarity
import com.hermes.android.ui.theme.ThemeSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-mdpi")
class VoicePhase1And2UiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun homeVoiceHeroShowsVoiceSetupButtonAt320dpAndOpensWizard() {
        var wizardOpened = false
        val state = HermesShellUiState(
            activeWorkspaceDestination = WorkspaceDestination.HOME,
            activeProfileName = "default",
        )
        composeRule.setContent {
            HermesTheme(themeSource = ThemeSource.SYNC_WITH_SERVER, polarity = ThemePolarity.DARK) {
                Box(modifier = Modifier.width(320.dp).height(700.dp)) {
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
                        onSubmitLaneBSecret = { _, _ -> },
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
                        onPairHost = { _, _, _, _, _ -> error("unused") },
                        onClosePairing = {},
                        onOpenVoiceWizard = { wizardOpened = true },
                    )
                }
            }
        }

        composeRule.onNodeWithTag("console_home_voice_setup_button").assertIsDisplayed().performClick()
        assertTrue(wizardOpened)
    }

    @Test
    fun fullScreenVoiceStageExposesTapToInterruptAndModeSpeedToggles() {
        var interrupted = false
        var selectedMode: VoiceInputMode? = null
        var selectedSpeed: VadSpeedPreset? = null
        var earconsToggled = false

        val speakingState = VoiceSessionState(
            phase = VoicePhase.SPEAKING,
            chainedMode = true,
            streamingAudioActive = true,
            inputMode = VoiceInputMode.HANDS_FREE,
            vadSpeed = VadSpeedPreset.BALANCED,
            activeTools = listOf("web search"),
            assistantCaption = "Checking your calendar now.",
        )

        composeRule.setContent {
            HermesTheme(themeSource = ThemeSource.SYNC_WITH_SERVER, polarity = ThemePolarity.DARK) {
                FullScreenVoiceStage(
                    sessionTitle = "Voice Chat",
                    profileName = "voice",
                    voiceState = speakingState,
                    needsManualConnectButton = false,
                    laneASlot = null,
                    onCollapseToMiniBar = {},
                    onSelectAudioRoute = {},
                    onConnectNow = {},
                    onToggleMute = {},
                    onEndVoice = {},
                    onSwitchToType = {},
                    onInterruptSpeaking = { interrupted = true },
                    onSelectInputMode = { selectedMode = it },
                    onSelectVadSpeed = { selectedSpeed = it },
                    onToggleEarcons = { earconsToggled = true },
                )
            }
        }

        composeRule.onNodeWithText("web search").assertIsDisplayed()
        composeRule.onNodeWithTag("voice_stage_ring_hint").assertIsDisplayed().performClick()
        assertTrue(interrupted)

        composeRule.onNodeWithTag("voice_stage_input_mode_toggle").assertIsDisplayed().performClick()
        assertEquals(VoiceInputMode.PUSH_TO_TALK, selectedMode)

        composeRule.onNodeWithTag("voice_stage_vad_speed_toggle").assertIsDisplayed().performClick()
        assertEquals(VadSpeedPreset.THOUGHTFUL, selectedSpeed)

        composeRule.onNodeWithTag("voice_stage_earcons_toggle").assertIsDisplayed().performClick()
        assertTrue(earconsToggled)
    }

    @Test
    fun voiceStageToolCallsRenderCenteredBelowOrbWithoutShiftingOrbPosition() {
        var tools by mutableStateOf<List<String>>(emptyList())

        composeRule.setContent {
            HermesTheme(themeSource = ThemeSource.SYNC_WITH_SERVER, polarity = ThemePolarity.DARK) {
                FullScreenVoiceStage(
                    sessionTitle = "Voice Chat",
                    profileName = "voice",
                    voiceState = VoiceSessionState(
                        phase = VoicePhase.THINKING,
                        chainedMode = true,
                        activeTools = tools,
                        assistantCaption = "Working on it…",
                    ),
                    needsManualConnectButton = false,
                    laneASlot = null,
                    onCollapseToMiniBar = {},
                    onSelectAudioRoute = {},
                    onConnectNow = {},
                    onToggleMute = {},
                    onEndVoice = {},
                    onSwitchToType = {},
                )
            }
        }

        val orbBoundsBefore = composeRule.onNodeWithTag("voice_stage_interactive_ring").getUnclippedBoundsInRoot()
        val stageBounds = composeRule.onNodeWithTag("full_voice_stage").getUnclippedBoundsInRoot()

        composeRule.runOnUiThread {
            tools = listOf("web search")
        }
        composeRule.waitForIdle()

        val orbBoundsAfter = composeRule.onNodeWithTag("voice_stage_interactive_ring", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val toolsStripBounds = composeRule.onNodeWithTag("voice_stage_active_tools_strip", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val chipBounds = composeRule.onNodeWithText("web search", useUnmergedTree = true).getUnclippedBoundsInRoot()

        assertEquals(
            "Orb vertical position must not shift when tool calls appear",
            orbBoundsBefore.top.value,
            orbBoundsAfter.top.value,
            0.5f,
        )
        assertTrue(
            "Tool calls strip (${toolsStripBounds.top}) must render below the orb (${orbBoundsAfter.bottom})",
            toolsStripBounds.top >= orbBoundsAfter.bottom,
        )
        val stageCenterX = (stageBounds.left.value + stageBounds.right.value) / 2f
        val chipCenterX = (chipBounds.left.value + chipBounds.right.value) / 2f
        assertTrue(
            "Tool chip center ($chipCenterX) should be horizontally centered with stage ($stageCenterX)",
            abs(chipCenterX - stageCenterX) <= 4f,
        )
    }

    @Test
    fun voiceProfileWizardSelectsEngineAndSubmitsRecommendedProfileConfig() {
        var selectedEngine: String? = null
        var createdConfig: VoiceProfileWizardConfig? = null

        val setupState = VoiceSetupUiState(
            sheetOpen = true,
            selectedEngine = VoiceEngineOption.AUTO.id,
            suggestedProfileName = "voice",
            voiceConfig = VoiceConfigResponse(
                ok = true,
                stt = VoiceEndpointChannelConfig(provider = "local", model = "faster-whisper"),
                tts = VoiceEndpointChannelConfig(provider = "edge", voice = "en-US-AriaNeural"),
            ),
            availableToolsets = listOf(
                ToolsetSummary(name = "web", label = "Web", enabled = true),
                ToolsetSummary(name = "memory", label = "Memory", enabled = true),
                ToolsetSummary(name = "terminal", label = "Terminal", enabled = true),
            ),
            recommendations = listOf(
                VoiceRecommendationItem(
                    id = "tts_ok",
                    title = "TTS Ready: edge",
                    detail = "Speaking via /api/audio/speak-stream",
                    badge = "Streaming",
                    isConfigured = true,
                )
            ),
            recommendedModel = ModelChoiceItem("gemini-2.5-flash", "gemini-2.5-flash", "google", "Google"),
        )

        composeRule.setContent {
            HermesTheme(themeSource = ThemeSource.SYNC_WITH_SERVER, polarity = ThemePolarity.DARK) {
                VoiceProfileWizardSheet(
                    setupState = setupState,
                    availableModels = listOf(
                        ModelChoiceItem("gemini-2.5-flash", "gemini-2.5-flash", "google", "Google"),
                        ModelChoiceItem("gpt-4.1-mini", "gpt-4.1-mini", "openai", "OpenAI"),
                    ),
                    onSelectEngine = { selectedEngine = it },
                    onRefreshDiagnostics = {},
                    onCopyTip = {},
                    onCreateVoiceProfile = { createdConfig = it },
                    onStartVoiceWithCreatedProfile = {},
                    onDismiss = {},
                )
            }
        }

        composeRule.onNodeWithTag("voice_engine_option_chained_stream").performScrollTo().performClick()
        assertEquals("chained_stream", selectedEngine)

        composeRule.onNodeWithText("TTS Ready: edge").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("voice_wizard_create_button").performScrollTo().performClick()

        assertNotNull(createdConfig)
        assertEquals("voice", createdConfig!!.name)
        assertEquals("gemini-2.5-flash", createdConfig!!.modelId)
        assertEquals("low", createdConfig!!.reasoningEffort)
        assertTrue("web" in createdConfig!!.enabledToolsets)
        assertTrue("memory" in createdConfig!!.enabledToolsets)
        assertTrue("terminal" !in createdConfig!!.enabledToolsets)
    }

    @Test
    fun voiceProfileWizardShowsGeminiLiveValidationAndExistingProfileSelector() {
        var retested = false
        var selectedExisting: ProfileEntity? = null
        var calledProfileName: String? = null

        val profiles = listOf(
            ProfileEntity(
                serverId = "srv-1",
                name = "default",
                displayName = "Default",
                model = "claude-sonnet-4-6",
                updatedAt = 0L,
            ),
            ProfileEntity(
                serverId = "srv-1",
                name = "home-assistant",
                displayName = "Home Assistant Voice",
                model = "gemini-2.5-flash",
                updatedAt = 0L,
            ),
        )
        val setupState = VoiceSetupUiState(
            sheetOpen = true,
            inspectedProfileName = "home-assistant",
            selectedVoiceProfile = "home-assistant",
            selectedEngine = VoiceEngineOption.GEMINI_LIVE.id,
            geminiValidation = GeminiLiveValidationState(
                status = GeminiLiveValidationStatus.KEY_OK_NO_ENDPOINT,
                keyPresent = true,
                keyPreview = "AIza...9012",
                detail = "GEMINI_API_KEY is present on Hermes (AIza...9012).",
            ),
            voiceConfig = VoiceConfigResponse(
                ok = true,
                stt = VoiceEndpointChannelConfig(provider = "local", model = "base"),
                tts = VoiceEndpointChannelConfig(provider = "gemini", model = "gemini-2.5-flash-preview-tts", voice = "Leda"),
            ),
        )

        composeRule.setContent {
            HermesTheme(themeSource = ThemeSource.SYNC_WITH_SERVER, polarity = ThemePolarity.DARK) {
                VoiceProfileWizardSheet(
                    setupState = setupState,
                    profiles = profiles,
                    activeProfileName = "home-assistant",
                    availableModels = listOf(ModelChoiceItem("gemini-2.5-flash", "gemini-2.5-flash", "google", "Google")),
                    onSelectEngine = {},
                    onTestGeminiLive = { retested = true },
                    onSelectExistingVoiceProfile = { selectedExisting = it },
                    onRefreshDiagnostics = {},
                    onCopyTip = {},
                    onCreateVoiceProfile = {},
                    onStartVoiceWithCreatedProfile = { calledProfileName = it },
                    onDismiss = {},
                )
            }
        }

        composeRule.onNodeWithTag("voice_gemini_validation_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("voice_gemini_retest_button").performScrollTo().performClick()
        assertTrue(retested)

        composeRule.onNodeWithTag("voice_wizard_existing_profile_home-assistant").performScrollTo().performClick()
        assertEquals("home-assistant", selectedExisting?.name)

        composeRule.onNodeWithTag("voice_wizard_call_selected_profile_button").performScrollTo().performClick()
        assertEquals("home-assistant", calledProfileName)
    }
}
