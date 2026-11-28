package com.hermes.android.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.hermes.android.data.repository.DraftStore
import com.hermes.android.database.entity.PendingServerRequestEntity
import com.hermes.android.database.entity.TimelineItemEntity
import com.hermes.android.ui.controlplane.buildConnectionFixHint
import com.hermes.android.ui.dock.scoreModelSearchMatch
import com.hermes.android.ui.interruptions.LaneACardStack
import com.hermes.android.ui.shell.InstrumentDeckTimeline
import com.hermes.android.ui.state.ModelChoiceItem
import com.hermes.android.ui.theme.HermesTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class KylleneInspiredUxTest {

    @get:Rule
    val composeRule = createComposeRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun rankedFuzzyModelSearchMatchesCompactQueriesAndOrdersPrefixFirst() {
        val opus55 = ModelChoiceItem(
            modelId = "anthropic/claude-opus-5.5",
            displayName = "Opus 5.5",
            providerId = "openrouter",
            providerLabel = "OpenRouter",
        )
        val sonnet = ModelChoiceItem(
            modelId = "anthropic/claude-sonnet-4.5",
            displayName = "Sonnet 4.5",
            providerId = "anthropic",
            providerLabel = "Anthropic",
        )

        assertTrue("Compact subsequence 'op55' should match Opus 5.5", scoreModelSearchMatch(opus55, "op55") > 0)
        assertEquals(0, scoreModelSearchMatch(sonnet, "op55"))
        assertTrue(
            "Prefix match should outrank substring match",
            scoreModelSearchMatch(opus55, "opus") > scoreModelSearchMatch(opus55, "5.5"),
        )
    }

    @Test
    fun approvalCardMinimizesToPillAndRestoresAndArmsAfterDelay() {
        val responded = mutableListOf<String>()
        val request = PendingServerRequestEntity(
            serverId = "srv-1",
            requestId = "req-min-1",
            profileName = "default",
            sessionId = "sess-1",
            kind = "approval",
            method = "approval.request",
            payloadJson = """{"prompt_id":"req-min-1","tool_name":"terminal","command":"systemctl restart backup.service","description":"Restart nightly backup","choices":["deny","once","always"]}""",
            status = "pending",
            createdAt = 1_000L,
            updatedAt = 1_000L,
        )

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            HermesTheme {
                LaneACardStack(
                    requests = listOf(request),
                    onRespondApproval = { _, choice, _ -> responded.add(choice) },
                    onRespondClarify = { _, _ -> },
                    onCancelClarify = {},
                )
            }
        }
        composeRule.mainClock.advanceTimeBy(100L)
        composeRule.waitForIdle()

        // Premature click within 700ms arming delay must be safely ignored.
        composeRule.onNodeWithTag("approval_choice_once").performClick()
        assertTrue("Click before 700ms arming delay must not approve", responded.isEmpty())

        // Minimize card to pill so user can read chat behind it.
        composeRule.onNodeWithTag("lane_a_minimize_button").performClick()
        composeRule.mainClock.advanceTimeBy(100L)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("lane_a_minimized_pill").assertIsDisplayed()
        composeRule.onNodeWithText("Approval waiting").assertIsDisplayed()

        // Expand pill back to full card.
        composeRule.onNodeWithTag("lane_a_minimized_pill").performClick()
        composeRule.mainClock.advanceTimeBy(800L)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("lane_a_approval_card").assertIsDisplayed()

        // Once armed past 700ms, Allow Once succeeds!
        composeRule.onNodeWithTag("approval_choice_once").performClick()
        assertEquals(listOf("once"), responded)
    }

    @Test
    fun draftStorePersistsAcrossReopenAndRedactsSecrets() {
        val file = File(tempFolder.newFolder("drafts"), "diaktor_drafts.json")
        val store1 = DraftStore(file)
        store1.put("srv-1", "default", "sess-a", "Remember token hm_dev_0123456789ab_secretTokenValue123")
        store1.put("srv-1", "default", null, "New chat unsent idea")
        store1.migrateNewChatDraft("srv-1", "default", "sess-b")

        val store2 = DraftStore(file)
        val restoredA = store2.get("srv-1", "default", "sess-a")
        assertFalse("Raw bearer token must never persist in DraftStore", restoredA.contains("secretTokenValue123"))
        assertTrue(restoredA.contains("<REDACTED>"))
        assertEquals("New chat unsent idea", store2.get("srv-1", "default", "sess-b"))
        assertEquals(setOf("sess-a", "sess-b"), store2.sessionIdsWithDrafts("srv-1", "default"))
    }

    @Test
    fun connectionDiagnosticsFixHintsAreAddressAware() {
        val loopback = buildConnectionFixHint("server", "http://127.0.0.1:8080", "Connection refused")
        assertTrue(loopback.contains("phone itself", ignoreCase = true))

        val tailscale = buildConnectionFixHint("server", "https://homelab.tail1234.ts.net", "timeout")
        assertTrue(tailscale.contains("Tailscale", ignoreCase = true))

        val lan = buildConnectionFixHint("server", "http://192.168.1.50:9119", "refused")
        assertTrue(lan.contains("Wi-Fi", ignoreCase = true))

        val auth401 = buildConnectionFixHint("auth", "https://hermes.example.com", "HTTP 401 Unauthorized")
        assertTrue(auth401.contains("re-pair", ignoreCase = true))

        val wsProxy = buildConnectionFixHint("live", "https://hermes.example.com", "WebSocket upgrade failed")
        assertTrue(wsProxy.contains("Upgrade", ignoreCase = true))
    }

    @Test
    fun timelineShowsDeliveryCheckAndResendEditChipsForUnsettledUserPrompts() {
        val actions = mutableListOf<String>()
        val failedItem = TimelineItemEntity(
            serverId = "srv-1",
            profileName = "default",
            sessionId = "sess-1",
            itemId = "user:sub-1",
            submissionId = "sub-1",
            role = "user",
            content = "Run the nightly backup",
            createdAt = 1_000L,
        )
        val pendingItem = TimelineItemEntity(
            serverId = "srv-1",
            profileName = "default",
            sessionId = "sess-1",
            itemId = "user:sub-2",
            submissionId = "sub-2",
            role = "user",
            content = "Email me the report",
            createdAt = 2_000L,
        )

        composeRule.setContent {
            HermesTheme {
                InstrumentDeckTimeline(
                    items = listOf(failedItem, pendingItem),
                    activeModel = "opus-5.5",
                    activeProfile = "Default",
                    horizontalPadding = androidx.compose.ui.unit.Dp(16f),
                    onStarterPrompt = {},
                    onStartVoice = {},
                    outboundStatusBySubmissionId = mapOf(
                        "sub-1" to "failed",
                        "sub-2" to "queued",
                    ),
                    onCheckUndelivered = { actions.add("check:${it.submissionId}") },
                    onResendUndelivered = { actions.add("resend:${it.submissionId}") },
                    onEditUndelivered = { actions.add("edit:${it.submissionId}") },
                )
            }
        }

        composeRule.onNodeWithText("Not delivered").assertIsDisplayed()
        composeRule.onNodeWithText("May not have arrived").assertIsDisplayed()
        composeRule.onNodeWithTag("delivery_check_chip").performClick()
        composeRule.onNodeWithTag("delivery_edit_chip").performClick()
        assertEquals(listOf("check:sub-2", "edit:sub-1"), actions)
    }
}
