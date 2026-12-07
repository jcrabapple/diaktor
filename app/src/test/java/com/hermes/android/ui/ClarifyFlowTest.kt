package com.hermes.android.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hermes.android.data.repository.GatewaySessionCoordinator
import com.hermes.android.database.HermesDatabase
import com.hermes.android.database.HermesDatabaseStore
import com.hermes.android.database.entity.PendingServerRequestEntity
import com.hermes.android.protocol.HermesJson
import com.hermes.android.protocol.model.CanonicalPendingPrompt
import com.hermes.android.protocol.model.ClarifyQuestion
import com.hermes.android.protocol.model.EventMeta
import com.hermes.android.protocol.model.GatewayEvent
import com.hermes.android.protocol.model.PromptSettledPayload
import com.hermes.android.protocol.model.ServerRequestPayload
import com.hermes.android.ui.interruptions.LaneACardStack
import com.hermes.android.ui.theme.HermesTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ClarifyFlowTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun coordinatorPersistsCanonicalClarifyRequestAndDismissesOnClarifySettled() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = Room.inMemoryDatabaseBuilder(context, HermesDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val store = HermesDatabaseStore(db)
            val coordinator = GatewaySessionCoordinator(store)

            val prompt = CanonicalPendingPrompt(
                kind = "clarify",
                promptId = "clr-101",
                executionGeneration = 5,
                question = "Which target environment?",
                choices = listOf("Staging", "Production"),
                multiSelect = false,
            )
            coordinator.onGatewayEvent(
                serverId = "srv-1",
                defaultProfileName = "default",
                event = GatewayEvent.ClarifyRequest(
                    meta = EventMeta(sessionId = "sess-1", seq = 10L, replayEpoch = "ep-1"),
                    payload = prompt,
                ),
            )

            val pending = db.pendingRequestDao().listOpenRequestsForServer("srv-1")
            assertEquals(1, pending.size)
            assertEquals("clarify", pending[0].kind)
            assertEquals("clr-101", pending[0].requestId)
            assertEquals(5, pending[0].executionGeneration)

            coordinator.onGatewayEvent(
                serverId = "srv-1",
                defaultProfileName = "default",
                event = GatewayEvent.PromptSettled(
                    meta = EventMeta(sessionId = "sess-1", seq = 11L, replayEpoch = "ep-1"),
                    kind = "clarify",
                    payload = PromptSettledPayload(promptId = "clr-101", executionGeneration = 5),
                ),
            )

            val afterSettled = db.pendingRequestDao().listOpenRequestsForServer("srv-1")
            assertTrue("Expected clarify card to dismiss on clarify.settled", afterSettled.isEmpty())
        } finally {
            db.close()
        }
    }

    @Test
    fun clarifyCardRendersCanonicalClarifyPromptWithChoicesAndSubmitsAnswer() {
        val canonicalPayload = HermesJson.encodeToString(
            CanonicalPendingPrompt.serializer(),
            CanonicalPendingPrompt(
                kind = "clarify",
                promptId = "clr-canonical-1",
                executionGeneration = 2,
                question = "Pick your preferred test runner",
                choices = listOf("Gradle", "Bazel"),
                multiSelect = false,
            ),
        )
        val entity = PendingServerRequestEntity(
            serverId = "srv-1",
            requestId = "clr-canonical-1",
            profileName = "default",
            sessionId = "sess-1",
            kind = "clarify",
            method = "clarify.request",
            payloadJson = canonicalPayload,
            status = "pending",
            executionGeneration = 2,
            createdAt = 1L,
            updatedAt = 1L,
        )

        var submittedAnswer: Pair<String, String>? = null
        var cancelledId: String? = null

        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                Box(modifier = Modifier.width(390.dp).height(600.dp)) {
                    LaneACardStack(
                        requests = listOf(entity),
                        onRespondApproval = { _, _, _ -> },
                        onRespondClarify = { id, ans -> submittedAnswer = id to ans },
                        onCancelClarify = { id -> cancelledId = id },
                        armDelayMs = 0L,
                    )
                }
            }
        }

        composeRule.onNodeWithTag("lane_a_clarify_card").assertIsDisplayed()
        composeRule.onNodeWithText("Pick your preferred test runner").assertIsDisplayed()
        composeRule.onNodeWithText("Gradle").assertIsDisplayed()
        composeRule.onNodeWithText("Bazel").assertIsDisplayed().performClick()

        assertEquals("clr-canonical-1" to "Bazel", submittedAnswer)
        assertEquals(null, cancelledId)
    }

    @Test
    fun clarifyCardStepsThroughMultiQuestionBatchAndSubmitsAllAnswers() {
        val batchPayload = HermesJson.encodeToString(
            ServerRequestPayload.Clarify.serializer(),
            ServerRequestPayload.Clarify(
                sessionId = "sess-1",
                questions = listOf(
                    ClarifyQuestion(
                        qid = "q1",
                        question = "Which language?",
                        choices = listOf("Kotlin", "Python"),
                        multiSelect = false,
                    ),
                    ClarifyQuestion(
                        qid = "q2",
                        question = "Any extra notes?",
                        choices = null,
                        multiSelect = false,
                    ),
                ),
            ),
        )
        val entity = PendingServerRequestEntity(
            serverId = "srv-1",
            requestId = "req-batch-1",
            profileName = "default",
            sessionId = "sess-1",
            kind = "clarify",
            method = "clarify",
            payloadJson = batchPayload,
            status = "pending",
            createdAt = 1L,
            updatedAt = 1L,
        )

        var submittedBatch: Pair<String, Map<String, String?>>? = null

        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                Box(modifier = Modifier.width(390.dp).height(600.dp)) {
                    LaneACardStack(
                        requests = listOf(entity),
                        onRespondApproval = { _, _, _ -> },
                        onRespondClarify = { _, _ -> },
                        onRespondClarifyBatch = { id, map -> submittedBatch = id to map },
                        onCancelClarify = {},
                        armDelayMs = 0L,
                    )
                }
            }
        }

        composeRule.onNodeWithText("Clarification · Q 1/2").assertIsDisplayed()
        composeRule.onNodeWithText("Which language?").assertIsDisplayed()
        composeRule.onNodeWithText("Kotlin").performClick()

        // Advances automatically to Question 2/2!
        composeRule.onNodeWithText("Clarification · Q 2/2").assertIsDisplayed()
        composeRule.onNodeWithText("Any extra notes?").assertIsDisplayed()
        composeRule.onNodeWithTag("lane_a_clarify_custom_input").performTextInput("Keep it minimal")
        composeRule.onNodeWithTag("lane_a_clarify_submit").performClick()

        assertEquals(
            "req-batch-1" to mapOf("q1" to "Kotlin", "q2" to "Keep it minimal"),
            submittedBatch,
        )
    }
}
