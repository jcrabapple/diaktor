package com.hermes.android.wear

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.hermes.android.protocol.HermesJson
import com.hermes.android.protocol.model.EndpointDescriptor
import com.hermes.android.protocol.model.EndpointKind
import com.hermes.android.security.wear.WearHandedOffCredential
import com.hermes.android.security.wear.WearHandoffConstants
import com.hermes.android.security.wear.WearHandoffMode
import com.hermes.android.security.wear.WearHostHintPayload
import com.hermes.android.security.wear.WearPairAckPayload
import com.hermes.android.security.wear.WearPairHandoffPayload
import com.hermes.android.ui.pairing.SendToWatchCardSection
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * `REDCHECK-W4` (phone Play-flavor Data Layer bridge & explicit user confirmation):
 * Verifies `FlavorWearBridge` discovery, non-secret `DataClient` hint push, ephemeral `MessageClient`
 * credential/pair-code push, `LanSecurityPolicy` guard, secret redaction on transport errors, and
 * explicit user confirmation in `SendToWatchCardSection`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlayWearBridgeTest {

    @get:Rule
    val composeRule = createComposeRule()

    @After
    fun tearDown() {
        FlavorWearBridge.resetTransportFactoryForTesting()
    }

    @Test
    fun `REDCHECK-W4 Play FlavorWearBridge discovers watches, enforces non-secret DataClient hints, validates LanSecurityPolicy, and redacts errors`() = runBlocking {
        assertTrue(FlavorWearBridge.IS_SUPPORTED)
        val context = ApplicationProvider.getApplicationContext<Context>()

        val publishedHints = CopyOnWriteArrayList<Pair<String, String>>()
        val sentMessages = CopyOnWriteArrayList<Triple<String, String, WearPairHandoffPayload>>()
        var simulatedAck: WearPairAckPayload? = null
        var simulatedThrowMessage: String? = null

        FlavorWearBridge.transportFactory = {
            object : WearDataLayerTransport {
                override suspend fun discoverWatches(capability: String): List<ConnectedWatchNode> {
                    assertEquals(WearHandoffConstants.CAPABILITY_WEAR_COMPANION, capability)
                    return listOf(ConnectedWatchNode("node_pw5", "Pixel Watch 5", isNearby = true))
                }

                override suspend fun putNonSecretHostHint(path: String, hintJson: String) {
                    publishedHints.add(path to hintJson)
                }

                override suspend fun sendHandoffAndAwaitAck(
                    targetNodeId: String,
                    handoffPath: String,
                    payloadBytes: ByteArray,
                    ackPath: String,
                    expectedHandoffId: String,
                    timeoutMs: Long,
                ): WearPairAckPayload? {
                    simulatedThrowMessage?.let { throw RuntimeException(it) }
                    val decoded = HermesJson.decodeFromString(
                        WearPairHandoffPayload.serializer(),
                        String(payloadBytes, StandardCharsets.UTF_8),
                    )
                    sentMessages.add(Triple(targetNodeId, handoffPath, decoded))
                    return simulatedAck
                }
            }
        }

        // 1. Discover watches
        val watches = FlavorWearBridge.discoverWatches(context)
        assertEquals(1, watches.size)
        assertEquals("Pixel Watch 5", watches.single().displayName)

        // 2. Non-secret host hint published to /diaktor/wear/host_hint with zero secret fields
        FlavorWearBridge.publishNonSecretHostHint(
            context = context,
            hint = WearHostHintPayload(
                serverId = "srv_play_1",
                serverName = "Snakepit",
                primaryUrl = "https://hermesapi.snakepit.us",
                updatedAtEpochMs = 1_796_950_000_000L,
            ),
        )
        assertEquals(1, publishedHints.size)
        assertEquals(WearHandoffConstants.PATH_HOST_HINT, publishedHints.single().first)
        assertFalse(publishedHints.single().second.contains("hm_dev_"))
        assertFalse(publishedHints.single().second.contains("bearer"))

        // 3. Reject public cleartext http:// endpoint before touching Data Layer
        val badPublicHttpPayload = WearPairHandoffPayload(
            handoffId = "hoff_bad_http",
            issuedAtEpochMs = 1_796_950_000_000L,
            mode = WearHandoffMode.CREDENTIAL_CLONE,
            serverId = "srv_play_1",
            serverName = "Snakepit",
            endpoints = listOf(EndpointDescriptor("http://hermesapi.snakepit.us", EndpointKind.PUBLIC)),
            allowInsecureLan = true,
            credential = WearHandedOffCredential(
                deviceId = "dev_phone_1",
                bearerToken = "hm_dev_112233445566_phone_secret_token",
            ),
        )
        val badHttpOutcome = FlavorWearBridge.sendPairHandoff(
            context = context,
            nodeId = "node_pw5",
            watchName = "Pixel Watch 5",
            payload = badPublicHttpPayload,
        )
        assertTrue(badHttpOutcome is WearHandoffOutcome.Failure)
        assertEquals("Blocked endpoint must never transmit over MessageClient", 0, sentMessages.size)

        // 4. Valid CREDENTIAL_CLONE handoff acknowledged by watch
        val validPayload = badPublicHttpPayload.copy(
            handoffId = "hoff_good_1",
            endpoints = listOf(EndpointDescriptor("https://hermesapi.snakepit.us", EndpointKind.PUBLIC)),
            allowInsecureLan = false,
        )
        simulatedAck = WearPairAckPayload(
            handoffId = "hoff_good_1",
            accepted = true,
            watchDeviceName = "Pixel Watch 5 (Wear OS)",
        )
        val ackOutcome = FlavorWearBridge.sendPairHandoff(
            context = context,
            nodeId = "node_pw5",
            watchName = "Pixel Watch 5",
            payload = validPayload,
        )
        assertEquals(
            WearHandoffOutcome.Acked(watchName = "Pixel Watch 5 (Wear OS)", deviceId = null),
            ackOutcome,
        )
        assertEquals(1, sentMessages.size)
        assertEquals(WearHandoffConstants.PATH_PAIR_HANDOFF, sentMessages.single().second)

        // 5. Transport exception never leaks raw bearer token
        simulatedThrowMessage = "GMS send failed for hm_dev_112233445566_phone_secret_token"
        val errOutcome = FlavorWearBridge.sendPairHandoff(
            context = context,
            nodeId = "node_pw5",
            watchName = "Pixel Watch 5",
            payload = validPayload.copy(handoffId = "hoff_err_2"),
        )
        assertTrue(errOutcome is WearHandoffOutcome.Failure)
        val errMsg = (errOutcome as WearHandoffOutcome.Failure).message
        assertFalse("Raw token must be redacted from error messages", errMsg.contains("phone_secret_token"))
    }

    @Test
    fun `REDCHECK-W4 SendToWatchCardSection requires explicit Confirm and Send user gesture before transmitting`() {
        var refreshCalls = 0
        val confirmedSends = mutableListOf<Triple<String, String, String?>>()

        composeRule.setContent {
            SendToWatchCardSection(
                serverName = "Snakepit",
                wearCompanion = WearCompanionUiState(
                    isSupported = true,
                    connectedWatches = listOf(
                        ConnectedWatchNode(nodeId = "node_pw5", displayName = "Pixel Watch 5", isNearby = true)
                    ),
                ),
                onRefreshWatches = { refreshCalls++ },
                onSendWatchHandoff = { nodeId, watchName, pairCode ->
                    confirmedSends.add(Triple(nodeId, watchName, pairCode))
                },
            )
        }

        // Mounting the card must NOT auto-push credentials
        assertEquals(0, confirmedSends.size)

        // Tap "Send to Watch" -> opens confirmation dialog naming watch & host, still 0 sends
        composeRule.onNodeWithTag("send_to_watch_button").performClick()
        composeRule.waitForIdle()
        assertEquals(1, refreshCalls)
        assertEquals(0, confirmedSends.size)

        composeRule.onNodeWithText("Send Host to Watch?").assertIsDisplayed()
        composeRule.onNodeWithText("Host: Snakepit").assertIsDisplayed()
        composeRule.onNodeWithText("Pixel Watch 5 (Nearby)").assertIsDisplayed()

        // Enter optional pair code & tap "Confirm & Send" -> dispatches exactly once
        composeRule.onNodeWithTag("send_to_watch_pair_code_input").performTextInput("wxyz-1234")
        composeRule.onNodeWithTag("send_to_watch_confirm_button").performClick()
        composeRule.waitForIdle()

        assertEquals(
            listOf(Triple("node_pw5", "Pixel Watch 5", "WXYZ-1234")),
            confirmedSends,
        )
    }
}
