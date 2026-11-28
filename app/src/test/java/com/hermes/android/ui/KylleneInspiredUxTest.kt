package com.hermes.android.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.hermes.android.database.entity.PendingServerRequestEntity
import com.hermes.android.ui.dock.scoreModelSearchMatch
import com.hermes.android.ui.interruptions.LaneACardStack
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
@Config(sdk = [34])
class KylleneInspiredUxTest {

    @get:Rule
    val composeRule = createComposeRule()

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
}
