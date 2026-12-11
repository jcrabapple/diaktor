package com.hermes.android.wear

import android.content.Context
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.test.core.app.ApplicationProvider
import com.hermes.android.protocol.model.EndpointDescriptor
import com.hermes.android.protocol.model.EndpointKind
import com.hermes.android.security.wear.WearHandoffMode
import com.hermes.android.security.wear.WearPairHandoffPayload
import com.hermes.android.ui.pairing.SendToWatchCardSection
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * `REDCHECK-W3`: Proves `:app` `foss` flavor has ZERO `play-services-wearable` dependency or runtime coupling.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FossNoPlayServicesWearTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `REDCHECK-W3 foss flavor has IS_SUPPORTED false, zero GMS Wearable classes on classpath, and hides Send to Watch UI`() = runBlocking {
        assertFalse(
            "REDCHECK-W3: FlavorWearBridge.IS_SUPPORTED must be false in FOSS flavor",
            FlavorWearBridge.IS_SUPPORTED,
        )

        try {
            Class.forName("com.google.android.gms.wearable.Wearable")
            fail("REDCHECK-W3: com.google.android.gms.wearable.Wearable MUST NOT exist on the FOSS classpath")
        } catch (_: ClassNotFoundException) {
            // Expected: FOSS build is 100% free of Google Play Services Wearable
        }

        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(emptyList<ConnectedWatchNode>(), FlavorWearBridge.discoverWatches(context))

        val outcome = FlavorWearBridge.sendPairHandoff(
            context = context,
            nodeId = "watch_1",
            watchName = "Pixel Watch 5",
            payload = WearPairHandoffPayload(
                handoffId = "hoff_foss",
                issuedAtEpochMs = 1L,
                mode = WearHandoffMode.PAIR_CODE_REDEEM,
                serverName = "Snakepit",
                endpoints = listOf(EndpointDescriptor("https://hermesapi.snakepit.us", EndpointKind.PUBLIC)),
                pairCode = "ABCD-EFGH",
            ),
        )
        assertTrue(outcome is WearHandoffOutcome.Failure)

        composeRule.setContent {
            SendToWatchCardSection(
                serverName = "Snakepit",
                wearCompanion = WearCompanionUiState(isSupported = FlavorWearBridge.IS_SUPPORTED),
                onRefreshWatches = {},
                onSendWatchHandoff = { _, _, _ -> },
            )
        }
        assertEquals(
            "FOSS flavor must render zero Send to Watch cards",
            0,
            composeRule.onAllNodesWithTag("wear_send_to_watch_card").fetchSemanticsNodes().size,
        )
    }
}
