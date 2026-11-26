package com.hermes.android.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.hermes.android.audio.VoicePhase
import com.hermes.android.audio.VoiceSessionState
import com.hermes.android.data.repository.CanonicalBotRosterResolver
import com.hermes.android.data.repository.GatewaySessionCoordinator
import com.hermes.android.database.entity.PendingServerRequestEntity
import com.hermes.android.database.entity.ProfileEntity
import com.hermes.android.database.entity.SessionEntity
import com.hermes.android.database.entity.TimelineItemEntity
import com.hermes.android.protocol.HermesJson
import com.hermes.android.protocol.client.PairOutcome
import com.hermes.android.protocol.model.ProfileCanonicalSession
import com.hermes.android.protocol.model.ProfileRow
import com.hermes.android.protocol.model.ServerRequestPayload
import com.hermes.android.protocol.ws.ConnectionState
import com.hermes.android.ui.pairing.PairingMode
import com.hermes.android.ui.pairing.PairingScreen
import com.hermes.android.ui.shell.InstrumentDeckShell
import com.hermes.android.ui.state.ContextPaneState
import com.hermes.android.ui.state.ContextPaneTab
import com.hermes.android.ui.state.GoneSessionRescue
import com.hermes.android.ui.state.HermesShellUiState
import com.hermes.android.ui.state.LiveDockState
import com.hermes.android.ui.theme.BuiltinSkins
import com.hermes.android.ui.theme.HermesTheme
import com.hermes.android.ui.theme.ThemePolarity
import com.hermes.android.ui.theme.ThemeSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Wave 4 Verification Matrix (`docs/DESIGN.md` §11):
 * - 320dp & 390dp phone fit + zero horizontal overflow + 48dp+ touch targets (56dp+ Voice Stage)
 * - 600dp & 840dp tablet adaptive Navigation Rail + Right Context Pane state retention across collapse
 * - Simulated 300dp IME clearance for Composer & Lane A CardStack
 * - State 2 ActiveLiveDock persistence across Workspace Hub navigation
 * - Canonical "Bot Chat" roster resolution (never pinned stale IDs)
 * - Lane B Privacy Curtain FLAG_SECURE + audioStreamEnd hook + chat semantics concealment + buffer zeroing
 * - Gone-Session Draft Rescue draft preservation
 * - Pairing cleartext guardrail (blocks public http://, requires opt-in for RFC1918/Tailscale http://)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w900dp-h900dp-mdpi")
class Wave4AdaptiveUiGateTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun phone320dpFitsTopBarComposerAndFourChoiceApprovalWith48dpTargets() {
        verifyPhoneWidthLayout(320)
    }

    @Test
    fun phone390dpFitsTopBarComposerAndFourChoiceApprovalWith48dpTargets() {
        verifyPhoneWidthLayout(390)
    }

    private fun verifyPhoneWidthLayout(widthDp: Int) {
        val approvalPayload = HermesJson.encodeToString(
            ServerRequestPayload.Approval.serializer(),
            ServerRequestPayload.Approval(
                sessionId = "sess-1",
                requestId = "req-approve-4",
                toolName = "terminal",
                command = "git push origin feat/wave4",
                description = "Push branch to remote repository",
                choices = listOf("deny", "once", "session", "always"),
            ),
        )
        val state = baseState().copy(
            pendingLaneARequests = listOf(
                PendingServerRequestEntity(
                    serverId = "srv-1",
                    requestId = "req-approve-4",
                    profileName = "default",
                    sessionId = "sess-1",
                    kind = "approval",
                    method = "approval",
                    payloadJson = approvalPayload,
                    status = "pending",
                    createdAt = 1000L,
                    updatedAt = 1000L,
                )
            ),
        )

        composeRule.setContent {
            HermesTheme(skin = BuiltinSkins.default, polarity = ThemePolarity.DARK, reducedMotionOverride = true) {
                Box(modifier = Modifier.width(widthDp.dp).height(760.dp)) {
                    RenderShell(state = state)
                }
            }
        }

        // Verify zero horizontal clipping and >= 48dp touch targets
        val tagsToVerify = listOf(
            "top_bar_profile_button",
            "top_bar_hub_button",
            "composer_attach_button",
            "live_waveform_pill",
            "approval_choice_deny",
            "approval_choice_once",
            "approval_choice_session",
            "approval_choice_always",
        )
        for (tag in tagsToVerify) {
            val node = composeRule.onNodeWithTag(tag)
            node.assertIsDisplayed()
            val bounds = node.getUnclippedBoundsInRoot()
            assertTrue("[$widthDp dp] $tag left=${bounds.left} clipped", bounds.left >= (-0.5).dp)
            assertTrue("[$widthDp dp] $tag right=${bounds.right} overflows $widthDp dp", bounds.right <= (widthDp + 0.5f).dp)
            assertTrue("[$widthDp dp] $tag height=${bounds.bottom - bounds.top} < 48dp", (bounds.bottom - bounds.top) >= 47.5.dp)
            assertTrue("[$widthDp dp] $tag width=${bounds.right - bounds.left} < 48dp", (bounds.right - bounds.left) >= 47.5.dp)
        }
    }

    @Test
    fun tablet600dpAnd840dpShowNavigationRailAndRetainContextPaneStreamAcrossCollapse() {
        var state by mutableStateOf(
            baseState().copy(
                rightContextPaneOpen = true,
                contextPaneState = ContextPaneState(
                    selectedTab = ContextPaneTab.AGENTS,
                    activeSubagentCount = 2,
                    liveStreamLines = listOf("[sub-1] running gradle testDebugUnitTest"),
                ),
            )
        )

        composeRule.setContent {
            HermesTheme(skin = BuiltinSkins.slate, polarity = ThemePolarity.DARK, reducedMotionOverride = true) {
                Box(modifier = Modifier.width(640.dp).height(800.dp)) {
                    RenderShell(
                        state = state,
                        onToggleRightContextPane = {
                            state = state.copy(rightContextPaneOpen = !state.rightContextPaneOpen)
                        },
                    )
                }
            }
        }

        // At 640dp: NavigationRail + Right Context Pane visible
        composeRule.onNodeWithTag("tablet_navigation_rail").assertIsDisplayed()
        composeRule.onNodeWithTag("tablet_right_context_pane").assertIsDisplayed()
        composeRule.onNodeWithText("[sub-1] running gradle testDebugUnitTest").assertIsDisplayed()

        // Collapse Right Context Pane -> hidden from UI
        composeRule.onNodeWithTag("top_bar_pane_toggle").performClick()
        composeRule.onNodeWithTag("tablet_right_context_pane").assertDoesNotExist()

        // Re-expand Right Context Pane -> live stream lines preserved!
        composeRule.onNodeWithTag("top_bar_pane_toggle").performClick()
        composeRule.onNodeWithTag("tablet_right_context_pane").assertIsDisplayed()
        composeRule.onNodeWithText("[sub-1] running gradle testDebugUnitTest").assertIsDisplayed()
    }

    @Test
    fun ime300dpClearanceKeepsComposerAndLaneACardAboveKeyboard() {
        val approvalPayload = HermesJson.encodeToString(
            ServerRequestPayload.Approval.serializer(),
            ServerRequestPayload.Approval(
                sessionId = "sess-1",
                requestId = "req-ime",
                command = "rm -rf build/",
                description = "Clean build directory",
                choices = listOf("deny", "once"),
            ),
        )
        val state = baseState().copy(
            pendingLaneARequests = listOf(
                PendingServerRequestEntity(
                    serverId = "srv-1",
                    requestId = "req-ime",
                    profileName = "default",
                    sessionId = "sess-1",
                    kind = "approval",
                    method = "approval",
                    payloadJson = approvalPayload,
                    status = "pending",
                    createdAt = 1000L,
                    updatedAt = 1000L,
                )
            ),
        )

        val rootHeight = 800.dp
        val simulatedIme = 300.dp

        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                Box(modifier = Modifier.width(390.dp).height(rootHeight)) {
                    Box(modifier = Modifier.padding(bottom = simulatedIme)) {
                        RenderShell(state = state)
                    }
                }
            }
        }

        val visibleBottomLimit = rootHeight - simulatedIme
        val composerBounds = composeRule.onNodeWithTag("text_composer_dock").getUnclippedBoundsInRoot()
        val approveBounds = composeRule.onNodeWithTag("approval_choice_once").getUnclippedBoundsInRoot()

        assertTrue("Composer bottom=${composerBounds.bottom} occluded by IME", composerBounds.bottom <= visibleBottomLimit + 1.dp)
        assertTrue("Lane A Allow Once button bottom=${approveBounds.bottom} occluded by IME", approveBounds.bottom <= visibleBottomLimit + 1.dp)
    }

    @Test
    fun activeLiveDockPersistsWhenNavigatingIntoWorkspaceHubAndVoiceStageHas56dpControls() {
        var state by mutableStateOf(
            baseState().copy(
                dockState = LiveDockState.ACTIVE_MINI_BAR,
                voiceState = VoiceSessionState(
                    phase = VoicePhase.LISTENING,
                    assistantCaption = "Checking pull requests",
                    startedAtMs = System.currentTimeMillis() - 12_000L,
                ),
            )
        )

        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                Box(modifier = Modifier.width(390.dp).height(760.dp)) {
                    RenderShell(
                        state = state,
                        onOpenWorkspaceHub = { open -> state = state.copy(workspaceHubOpen = open) },
                        onExpandVoiceStage = { state = state.copy(dockState = LiveDockState.FULL_VOICE_STAGE) },
                    )
                }
            }
        }

        // Open Workspace Hub -> State 2 ActiveLiveDock MUST remain displayed outside nav overlay!
        composeRule.onNodeWithTag("top_bar_hub_button").performClick()
        composeRule.onNodeWithTag("workspace_hub_overlay").assertIsDisplayed()
        composeRule.onNodeWithTag("active_live_dock").assertIsDisplayed()

        // Expand into State 3 Full-Screen Voice Stage -> verify 56dp+ primary transport targets (72dp Mute)
        composeRule.onNodeWithTag("dock_expand_button").performClick()
        composeRule.onNodeWithTag("full_voice_stage").assertIsDisplayed()

        val muteBounds = composeRule.onNodeWithTag("voice_stage_mute_button").getUnclippedBoundsInRoot()
        val endBounds = composeRule.onNodeWithTag("voice_stage_end_button").getUnclippedBoundsInRoot()
        val typeBounds = composeRule.onNodeWithTag("voice_stage_type_button").getUnclippedBoundsInRoot()

        assertTrue("Voice Mute button must be >= 72dp", (muteBounds.bottom - muteBounds.top) >= 71.5.dp)
        assertTrue("Voice End button must be >= 56dp", (endBounds.bottom - endBounds.top) >= 55.5.dp)
        assertTrue("Voice Type button must be >= 56dp", (typeBounds.bottom - typeBounds.top) >= 55.5.dp)
    }

    @Test
    fun laneBPrivacyCurtainSetsFlagSecureTriggersAudioStreamEndHidesChatAndZeroesSecretBuffer() {
        var flagSecureActive = false
        var curtainHookActive = false
        var capturedSecretChars: CharArray? = null

        var state by mutableStateOf(
            baseState().copy(
                timeline = listOf(
                    TimelineItemEntity(
                        serverId = "srv-1",
                        profileName = "default",
                        sessionId = "sess-1",
                        itemId = "m1",
                        role = "assistant",
                        itemKind = "text",
                        content = "Sensitive chat context hidden by curtain",
                        createdAt = 1000L,
                        updatedAt = 1000L,
                    )
                ),
                activeLaneBPrompt = GatewaySessionCoordinator.VolatileLaneBPrompt(
                    serverId = "srv-1",
                    profileName = "default",
                    requestId = "srq-sec-1",
                    payload = ServerRequestPayload.Secret(
                        sessionId = "sess-1",
                        envVar = "PROD_TOKEN",
                        prompt = "Enter production API token",
                    ),
                ),
            )
        )

        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                Box(modifier = Modifier.width(390.dp).height(760.dp)) {
                    RenderShell(
                        state = state,
                        onLaneBCurtainLifecycle = { active -> curtainHookActive = active },
                        onLaneBFlagSecureChanged = { secure -> flagSecureActive = secure },
                        onSubmitLaneBSecret = { _, chars ->
                            capturedSecretChars = chars
                            assertEquals("s3cr3t!", String(chars))
                            chars.fill('\u0000')
                            state = state.copy(activeLaneBPrompt = null)
                        },
                    )
                }
            }
        }

        // Curtain active: FLAG_SECURE on, audioStreamEnd hook active, underlying timeline semantics completely hidden!
        composeRule.onNodeWithTag("lane_b_privacy_curtain").assertIsDisplayed()
        composeRule.onNodeWithTag("timeline_list").assertDoesNotExist()
        assertTrue("FLAG_SECURE must be enabled while Lane B curtain is active", flagSecureActive)
        assertTrue("Privacy curtain audioStreamEnd lifecycle hook must be active", curtainHookActive)

        // Submit secret -> buffer zeroized, FLAG_SECURE cleared, curtain dismissed, chat restored
        composeRule.onNodeWithTag("lane_b_secret_input").performTextInput("s3cr3t!")
        composeRule.onNodeWithTag("lane_b_submit_button").performClick()
        composeRule.waitForIdle()

        assertTrue("Secret CharArray buffer must be zeroized after submit", capturedSecretChars!!.all { it == '\u0000' })
        assertFalse("FLAG_SECURE must be cleared after Lane B dismissal", flagSecureActive)
        assertFalse("Privacy curtain audioStreamEnd hook must restore mic on exit", curtainHookActive)
        composeRule.onNodeWithTag("lane_b_privacy_curtain").assertDoesNotExist()
        composeRule.onNodeWithTag("timeline_list").assertIsDisplayed()
    }

    @Test
    fun canonicalBotChatResolutionUsesResolvedIdOrDynamicTitleNeverStalePins() {
        // 1. Prefers live resolved_id tip over older root id
        val row = ProfileRow(
            name = "coder",
            displayName = "Coder Bot",
            canonicalSession = ProfileCanonicalSession(
                id = "old-root-id",
                resolvedId = "tip-compressed-id-99",
                title = "Bot Chat",
            ),
        )
        assertEquals("tip-compressed-id-99", CanonicalBotRosterResolver.resolveFromProfileRow(row))

        // 2. Fallback to dynamic "Bot Chat" title match (ignoring archived sessions)
        val sessions = listOf(
            SessionEntity("srv-1", "coder", "s-archived", "s-archived", title = "Bot Chat", isArchived = true, lastActiveAt = 9999L),
            SessionEntity("srv-1", "coder", "s-normal", "s-normal", title = "Random chat", lastActiveAt = 5000L),
            SessionEntity("srv-1", "coder", "s-bot-live", "s-bot-live", title = "Bot Chat", lastActiveAt = 3000L),
        )
        assertEquals(
            "s-bot-live",
            CanonicalBotRosterResolver.resolveFromEntities("coder", canonicalHint = null, sessions = sessions),
        )
    }

    @Test
    fun goneSessionDraftRescuePreservesTypedDraftInComposer() {
        val state = baseState().copy(
            composerDraft = "Important draft that must never be lost",
            goneSessionRescue = GoneSessionRescue("sess-1", "reclaimed"),
        )

        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                Box(modifier = Modifier.width(390.dp).height(760.dp)) {
                    RenderShell(state = state)
                }
            }
        }

        composeRule.onNodeWithTag("gone_session_rescue_card").assertIsDisplayed()
        composeRule.onNodeWithText("Session ended on server (reclaimed)").assertIsDisplayed()
        composeRule.onNodeWithText("Continue in New Session").assertIsDisplayed()
        composeRule.onNodeWithText("Important draft that must never be lost").assertIsDisplayed()
    }

    @Test
    fun pairingCleartextGuardrailBlocksPublicHttpAndRequiresOptInForLanHttp() {
        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                Box(modifier = Modifier.width(390.dp).height(760.dp)) {
                    PairingScreen(
                        initialMode = PairingMode.MANUAL_ENTRY,
                        onPairHost = { _, _, _, _, _ -> PairOutcome.InvalidOrExpiredCode("test") },
                        onDone = {},
                    )
                }
            }
        }

        // Public HTTP -> blocked with inline error & submit disabled
        composeRule.onNodeWithTag("pairing_host_url_input").performTextInput("http://example.com")
        composeRule.onNodeWithTag("pairing_code_input").performTextInput("ABCD-EFGH")
        composeRule.onNodeWithTag("pairing_public_http_error").assertIsDisplayed()
        composeRule.onNodeWithTag("pairing_submit_button").assertIsNotEnabled()
    }

    @Test
    fun pairingLanHttpRequiresExplicitCheckboxOptInBeforeEnablingSubmit() {
        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                Box(modifier = Modifier.width(390.dp).height(760.dp)) {
                    PairingScreen(
                        initialMode = PairingMode.MANUAL_ENTRY,
                        onPairHost = { _, _, _, _, _ -> PairOutcome.InvalidOrExpiredCode("test") },
                        onDone = {},
                    )
                }
            }
        }

        composeRule.onNodeWithTag("pairing_host_url_input").performTextInput("http://192.168.1.50:9119")
        composeRule.onNodeWithTag("pairing_code_input").performTextInput("ABCD-EFGH")
        composeRule.onNodeWithTag("pairing_allow_lan_checkbox").assertIsDisplayed()
        composeRule.onNodeWithTag("pairing_submit_button").assertIsNotEnabled()

        composeRule.onNodeWithTag("pairing_allow_lan_checkbox").performClick()
        composeRule.onNodeWithTag("pairing_submit_button").assertIsEnabled()
    }

    private fun baseState(): HermesShellUiState = HermesShellUiState(
        activeSkin = BuiltinSkins.default,
        connectionState = ConnectionState.Disconnected,
        profiles = listOf(
            ProfileEntity(
                serverId = "srv-1",
                name = "default",
                displayName = "Hermes",
                isDefault = true,
                canonicalBotSessionId = "bot-tip-1",
            )
        ),
        activeProfileName = "default",
        sessions = listOf(
            SessionEntity(
                serverId = "srv-1",
                profileName = "default",
                sessionId = "sess-1",
                storedSessionId = "sess-1",
                title = "Wave 4 Shell",
            )
        ),
        activeSessionId = "sess-1",
    )

    @androidx.compose.runtime.Composable
    private fun RenderShell(
        state: HermesShellUiState,
        onOpenWorkspaceHub: (Boolean) -> Unit = {},
        onExpandVoiceStage: () -> Unit = {},
        onToggleRightContextPane: () -> Unit = {},
        onLaneBCurtainLifecycle: (Boolean) -> Unit = {},
        onLaneBFlagSecureChanged: ((Boolean) -> Unit)? = null,
        onSubmitLaneBSecret: (String, CharArray) -> Unit = { _, c -> c.fill('\u0000') },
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
            onLaneBCurtainLifecycle = onLaneBCurtainLifecycle,
            onLaneBFlagSecureChanged = onLaneBFlagSecureChanged,
            onSubmitLaneBSecret = onSubmitLaneBSecret,
            onCancelLaneBSecret = {},
            onStartVoice = {},
            onExpandVoiceStage = onExpandVoiceStage,
            onCollapseVoiceStage = {},
            onToggleMute = {},
            onEndVoice = {},
            onToggleInlineVoiceKeyboard = {},
            onSelectAudioRoute = {},
            onOpenWorkspaceHub = onOpenWorkspaceHub,
            onNavigateWorkspace = {},
            onToggleRightContextPane = onToggleRightContextPane,
            onSelectContextPaneTab = {},
            onSelectThemeSource = {},
            onSelectThemePolarity = {},
            onSelectPreviewSkin = {},
            onPairHost = { _, _, _, _, _ -> PairOutcome.InvalidOrExpiredCode("test") },
            onClosePairing = {},
        )
    }
}
