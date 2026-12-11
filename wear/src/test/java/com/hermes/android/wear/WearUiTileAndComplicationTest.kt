package com.hermes.android.wear

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.MonochromaticImageComplicationData
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.data.SmallImageComplicationData
import com.hermes.android.audio.VoicePhase
import com.hermes.android.audio.VoiceSessionState
import com.hermes.android.protocol.model.EndpointDescriptor
import com.hermes.android.protocol.model.EndpointKind
import com.hermes.android.protocol.ws.ConnectionState
import com.hermes.android.security.wear.WearHandoffConstants
import com.hermes.android.security.wear.WearHostHintPayload
import com.hermes.android.wear.complication.DiaktorVoiceComplicationService
import com.hermes.android.wear.data.PairedWatchHost
import com.hermes.android.wear.data.WearVoiceProfile
import com.hermes.android.wear.tile.DiaktorVoiceTileService
import com.hermes.android.wear.ui.WearAppRoot
import com.hermes.android.wear.ui.WearTranscriptTurn
import com.hermes.android.wear.ui.WearTurnRole
import com.hermes.android.wear.ui.WearUiState
import com.hermes.android.wear.voice.WearAudioRouteBadge
import com.hermes.android.wear.voice.WearPendingApproval
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WearUiTileAndComplicationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val testEndpoint = EndpointDescriptor(
        url = "https://hermesapi.snakepit.us",
        kind = EndpointKind.PUBLIC,
    )

    private val testHost = PairedWatchHost(
        serverId = "srv_ui_1",
        serverName = "Snakepit",
        deviceId = "dev_ui_1",
        profileScope = "host",
        defaultProfile = "default",
        endpoints = listOf(testEndpoint),
    )

    @Test
    fun `MainVoiceScreen exposes mandatory testTags, 48dp touch targets, profile toggle, transcript scroll, and ApprovalOverlay`() {
        var activeProfile by mutableStateOf(WearVoiceProfile.DEFAULT)
        var pendingApproval by mutableStateOf<WearPendingApproval?>(null)
        val settledChoices = mutableListOf<Boolean>()
        var ringTapped = 0
        var stopTapped = 0
        var newChatTapped = 0
        var unpairTapped = 0

        composeRule.setContent {
            val state = WearUiState(
                preferencesLoaded = true,
                pairedHost = testHost,
                activeProfile = activeProfile,
                connectionState = ConnectionState.Connected(testEndpoint, "srv_ui_1"),
                voiceState = VoiceSessionState(
                    phase = VoicePhase.SPEAKING,
                    assistantCaption = "Deployment status is healthy.",
                    chainedMode = true,
                ),
                audioRouteBadge = WearAudioRouteBadge.BT_AUDIO,
                transcriptTurns = listOf(
                    WearTranscriptTurn("t1", WearTurnRole.USER, "Check deployment", activeProfile),
                    WearTranscriptTurn("t2", WearTurnRole.ASSISTANT, "Deployment status is healthy.", activeProfile),
                ),
                pendingApproval = pendingApproval,
            )
            WearAppRoot(
                uiState = state,
                reducedMotionOverride = true,
                onToggleProfile = { activeProfile = activeProfile.toggled() },
                onSelectProfile = { activeProfile = it },
                onTapVoiceRing = { ringTapped++ },
                onToggleMute = {},
                onStopVoice = { stopTapped++ },
                onResumeMicFromPrivacyCurtain = {},
                onStartNewChat = { newChatTapped++ },
                onRequestUnpair = { unpairTapped++ },
                onCancelUnpair = {},
                onConfirmUnpair = {},
                onRespondApproval = { allow ->
                    settledChoices.add(allow)
                    pendingApproval = null
                },
                onAcceptHostOverwrite = {},
                onDeclineHostOverwrite = {},
                onPairManually = { _, _, _, _ -> },
            )
        }

        // Verify mandatory testTags & >= 48dp touch targets
        composeRule.onNodeWithTag("wear_profile_toggle")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeRule.waitForIdle()
        assertEquals(WearVoiceProfile.VOICE, activeProfile)

        composeRule.onNodeWithTag("wear_voice_state_ring")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(88.dp)
            .performClick()
        assertEquals(1, ringTapped)

        composeRule.onNodeWithTag("wear_live_caption").assertIsDisplayed()

        composeRule.onNodeWithTag("wear_stop_button")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertEquals(1, stopTapped)

        // Scroll transcript ScalingLazyColumn to footer chips (`wear_new_chat_button`, `wear_unpair_button`)
        composeRule.onNodeWithTag("wear_transcript_list").performTouchInput { swipeUp() }
        composeRule.onNodeWithTag("wear_transcript_list").performTouchInput { swipeUp() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("wear_new_chat_button")
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertEquals(1, newChatTapped)

        composeRule.onNodeWithTag("wear_transcript_list").performTouchInput { swipeUp() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("wear_unpair_button")
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertEquals(1, unpairTapped)

        // Mount Server Approval Overlay (`wear_approval_overlay`, `wear_approval_yes_button`, `wear_approval_no_button`)
        pendingApproval = WearPendingApproval(
            rpcId = "srq-1",
            requestId = "req_01",
            sessionId = "sess-1",
            profile = WearVoiceProfile.VOICE,
            toolName = "terminal",
            commandOrSummary = "git status --short",
            choices = listOf("once", "always", "deny"),
        )
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("wear_approval_overlay").assertIsDisplayed()
        composeRule.onNodeWithText("git status --short").assertIsDisplayed()
        composeRule.onNodeWithTag("wear_approval_no_button").assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithTag("wear_approval_yes_button")
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(true), settledChoices)
    }

    @Test
    fun `WearPairingScreen defaults to snakepit preset, blocks public http, and submits manual pair code`() {
        val submitted = mutableListOf<Triple<String, String, Boolean>>()

        composeRule.setContent {
            val state = WearUiState(
                preferencesLoaded = true,
                pairedHost = null,
                hostHint = WearHostHintPayload(
                    serverId = "srv_hint",
                    serverName = "Snakepit",
                    primaryUrl = WearHandoffConstants.PRESET_HOST_URL,
                    updatedAtEpochMs = 1L,
                ),
            )
            WearAppRoot(
                uiState = state,
                reducedMotionOverride = true,
                onToggleProfile = {},
                onSelectProfile = {},
                onTapVoiceRing = {},
                onToggleMute = {},
                onStopVoice = {},
                onResumeMicFromPrivacyCurtain = {},
                onStartNewChat = {},
                onRequestUnpair = {},
                onCancelUnpair = {},
                onConfirmUnpair = {},
                onRespondApproval = {},
                onAcceptHostOverwrite = {},
                onDeclineHostOverwrite = {},
                onPairManually = { url, code, _, allowLan ->
                    submitted.add(Triple(url, code, allowLan))
                },
            )
        }

        composeRule.onNodeWithText("Connect Watch").assertIsDisplayed()
        composeRule.onNodeWithTag("wear_host_hint_pill").assertIsDisplayed()
        composeRule.onNodeWithTag("wear_pair_manually_button")
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeRule.waitForIdle()

        // Verify preset URL `https://hermesapi.snakepit.us` is pre-populated
        composeRule.onNodeWithText(WearHandoffConstants.PRESET_HOST_URL).assertIsDisplayed()

        // Enter public http:// -> inline error blocks submission
        composeRule.onNodeWithTag("wear_pair_url_input").performTextReplacement("http://hermesapi.snakepit.us")
        composeRule.waitForIdle()
        // Tap "Use snakepit.us" reset chip while still near top, after scrolling down to verify public http error
        composeRule.onNodeWithTag("wear_pairing_screen").performTouchInput { swipeUp() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("wear_pair_code_input").performTextReplacement("abcd-efgh")
        composeRule.onNodeWithTag("wear_pairing_screen").performTouchInput { swipeUp() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("wear_pair_public_http_error").assertIsDisplayed()

        // Scroll back up to "Use snakepit.us" reset chip -> restores preset https URL and submits cleanly
        composeRule.onNodeWithTag("wear_pairing_screen").performTouchInput { swipeDown() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("wear_pair_preset_reset_button").performClick()
        composeRule.onNodeWithTag("wear_pairing_screen").performTouchInput { swipeUp() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("wear_pair_submit_button").performClick()
        composeRule.waitForIdle()

        assertEquals(
            listOf(Triple(WearHandoffConstants.PRESET_HOST_URL, "ABCD-EFGH", false)),
            submitted,
        )
    }

    @Test
    fun `DiaktorVoiceTileService and DiaktorVoiceComplicationService render paired and unpaired states accurately`() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        // 1. Tile unpaired vs paired (DEFAULT & VOICE)
        val unpairedTile = DiaktorVoiceTileService.buildVoiceTile(
            context = context,
            deviceParams = null,
            isPaired = false,
            activeProfile = WearVoiceProfile.DEFAULT,
            isProfileLocked = false,
        )
        val unpairedRoot = unpairedTile.tileTimeline!!.timelineEntries.single().layout!!.root!!
        val unpairedLayout = androidx.wear.protolayout.material.layouts.PrimaryLayout.fromLayoutElement(unpairedRoot)!!
        val unpairedChip = androidx.wear.protolayout.material.Chip.fromLayoutElement(unpairedLayout.content!!)!!
        assertEquals("Pair Diaktor", unpairedChip.primaryLabelContent)

        val voiceTile = DiaktorVoiceTileService.buildVoiceTile(
            context = context,
            deviceParams = null,
            isPaired = true,
            activeProfile = WearVoiceProfile.VOICE,
            isProfileLocked = false,
        )
        val voiceRoot = voiceTile.tileTimeline!!.timelineEntries.single().layout!!.root!!
        val voiceLayout = androidx.wear.protolayout.material.layouts.PrimaryLayout.fromLayoutElement(voiceRoot)!!
        val voiceHeader = androidx.wear.protolayout.material.Text.fromLayoutElement(voiceLayout.primaryLabelTextContent!!)!!
        val voiceMainChip = androidx.wear.protolayout.material.Chip.fromLayoutElement(voiceLayout.content!!)!!
        val voiceAltChip = androidx.wear.protolayout.material.CompactChip.fromLayoutElement(voiceLayout.primaryChipContent!!)!!
        assertEquals("DIAKTOR · VOICE", voiceHeader.text.value)
        assertEquals("Tap to Talk", voiceMainChip.primaryLabelContent)
        assertEquals("Voice", voiceMainChip.secondaryLabelContent)
        assertEquals("Use Default", voiceAltChip.text)
        assertTrue(voiceMainChip.clickable.toString().contains(WearLaunchIntents.EXTRA_PROFILE))

        // 2. Complication SHORT_TEXT, SMALL_IMAGE, MONOCHROMATIC_IMAGE
        val shortDefault = DiaktorVoiceComplicationService.buildComplicationData(
            context = context,
            type = ComplicationType.SHORT_TEXT,
            profile = WearVoiceProfile.DEFAULT,
            includeTapAction = true,
        ) as ShortTextComplicationData
        assertEquals("Hermes", shortDefault.text.getTextAt(context.resources, Instant.EPOCH).toString())
        assertEquals("Diaktor", shortDefault.title?.getTextAt(context.resources, Instant.EPOCH)?.toString())
        assertNotNull(shortDefault.monochromaticImage)
        assertNotNull(shortDefault.tapAction)

        val shortVoice = DiaktorVoiceComplicationService.buildComplicationData(
            context = context,
            type = ComplicationType.SHORT_TEXT,
            profile = WearVoiceProfile.VOICE,
            includeTapAction = true,
        ) as ShortTextComplicationData
        assertEquals("Voice", shortVoice.text.getTextAt(context.resources, Instant.EPOCH).toString())

        val smallImg = DiaktorVoiceComplicationService.buildComplicationData(
            context = context,
            type = ComplicationType.SMALL_IMAGE,
            profile = WearVoiceProfile.VOICE,
            includeTapAction = true,
        ) as SmallImageComplicationData
        assertNotNull(smallImg.tapAction)

        val monoImg = DiaktorVoiceComplicationService.buildComplicationData(
            context = context,
            type = ComplicationType.MONOCHROMATIC_IMAGE,
            profile = WearVoiceProfile.DEFAULT,
            includeTapAction = true,
        ) as MonochromaticImageComplicationData
        assertNotNull(monoImg.tapAction)
    }
}
