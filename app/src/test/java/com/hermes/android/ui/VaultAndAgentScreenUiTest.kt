package com.hermes.android.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.hermes.android.protocol.model.AgentScreen
import com.hermes.android.protocol.model.LoginIdentifier
import com.hermes.android.protocol.model.SHOW_UI_TOOL
import com.hermes.android.protocol.model.VaultLogin
import com.hermes.android.protocol.model.VaultOrigin
import com.hermes.android.ui.chat.AgentScreenCard
import com.hermes.android.ui.controlplane.VaultLoginsScreen
import com.hermes.android.ui.state.VaultUiState
import com.hermes.android.ui.theme.HermesTheme
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h900dp-mdpi")
class VaultAndAgentScreenUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun quickApprovalDispatchesActionWhenInteractiveAndShowsGatewayShield() {
        val screen = AgentScreen.fromArgsJson(
            toolName = SHOW_UI_TOOL,
            argsJson = """
                {
                  "messages": [
                    {"version":"v0.9","createSurface":{"surfaceId":"deploy-1"}},
                    {"version":"v0.9","updateComponents":{"surfaceId":"deploy-1","components":[
                      {
                        "id": "root",
                        "component": "QuickApproval",
                        "title": "Deploy v2.4 to prod?",
                        "summary": "2 migrations pending",
                        "approveLabel": "Ship it",
                        "denyLabel": "Cancel",
                        "approveAction": {"event": {"name": "approve_deploy"}},
                        "denyAction": {"event": {"name": "deny_deploy"}}
                      }
                    ]}}
                  ]
                }
            """.trimIndent(),
        )!!

        var dispatchedSurface: String? = null
        var dispatchedPayload: JsonObject? = null

        composeRule.setContent {
            HermesTheme {
                AgentScreenCard(
                    cardKey = "card-live",
                    screen = screen,
                    allowsInput = true,
                    isGatewayPluginCard = true,
                    onAction = { surfaceId, payload ->
                        dispatchedSurface = surfaceId
                        dispatchedPayload = payload
                    },
                )
            }
        }

        composeRule.onNodeWithText("Gateway tool request").assertIsDisplayed()
        composeRule.onNodeWithText("Deploy v2.4 to prod?").assertIsDisplayed()
        composeRule.onNodeWithText("Ship it").performClick()

        assertEquals("deploy-1", dispatchedSurface)
        assertTrue(dispatchedPayload.toString().contains("approve_deploy"))
    }

    @Test
    fun quietCardBlocksButtonClicks() {
        val screen = AgentScreen.fromArgsJson(
            toolName = SHOW_UI_TOOL,
            argsJson = """
                {
                  "messages": [
                    {"version":"v0.9","createSurface":{"surfaceId":"hist-1"}},
                    {"version":"v0.9","updateComponents":{"surfaceId":"hist-1","components":[
                      {
                        "id": "root",
                        "component": "QuickApproval",
                        "title": "Old Approval",
                        "approveLabel": "Approve Old",
                        "approveAction": {"event": {"name": "old_approve"}}
                      }
                    ]}}
                  ]
                }
            """.trimIndent(),
        )!!

        var dispatchedPayload: JsonObject? = null

        composeRule.setContent {
            HermesTheme {
                AgentScreenCard(
                    cardKey = "card-quiet",
                    screen = screen,
                    allowsInput = false,
                    onAction = { _, payload -> dispatchedPayload = payload },
                )
            }
        }

        composeRule.onNodeWithText("Old Approval").assertIsDisplayed()
        composeRule.onNodeWithText("Approve Old").performClick()
        assertNull("Historical quiet card must not dispatch actions", dispatchedPayload)
    }

    @Test
    fun customCatalogCodeBlockAndDiffCardRender() {
        val screen = AgentScreen.fromArgsJson(
            toolName = SHOW_UI_TOOL,
            argsJson = """
                {
                  "messages": [
                    {"version":"v0.9","createSurface":{"surfaceId":"code-1"}},
                    {"version":"v0.9","updateComponents":{"surfaceId":"code-1","components":[
                      {"id":"root","component":"Column","children":["c1","d1"]},
                      {"id":"c1","component":"CodeBlock","language":"kotlin","filename":"Main.kt","code":"fun main() = println(42)"},
                      {"id":"d1","component":"DiffCard","path":"app/Config.kt","diff":"-val old = 1\n+val new = 2"}
                    ]}}
                  ]
                }
            """.trimIndent(),
        )!!

        composeRule.setContent {
            HermesTheme {
                AgentScreenCard(
                    cardKey = "card-code",
                    screen = screen,
                    allowsInput = false,
                    onAction = { _, _ -> },
                )
            }
        }

        composeRule.onNodeWithText("Main.kt").assertIsDisplayed()
        composeRule.onNodeWithText("app/Config.kt").assertIsDisplayed()
        composeRule.onNodeWithText("+1").assertIsDisplayed()
        composeRule.onNodeWithText("-1").assertIsDisplayed()
    }

    @Test
    fun vaultLoginsScreenShowsLocalAndReadOnlyEntriesAndConfirmsRemove() {
        val logins = listOf(
            VaultLogin(
                id = "github_personal",
                label = "GitHub",
                origin = "https://github.com",
                identifier = "octocat",
                identifierType = LoginIdentifier.USERNAME,
                hasOtp = true,
                backend = VaultOrigin.LOCAL_BACKEND,
            ),
            VaultLogin(
                id = "aws_corp",
                label = "AWS Console",
                origin = "https://console.aws.amazon.com",
                identifier = "dev@corp.example",
                identifierType = LoginIdentifier.EMAIL,
                hasOtp = false,
                backend = "onepassword",
            ),
        )

        var removed: VaultLogin? = null

        composeRule.setContent {
            HermesTheme {
                VaultLoginsScreen(
                    serverId = "srv-1",
                    serverName = "Home Gateway",
                    profileName = "default",
                    isOnline = true,
                    vaultState = VaultUiState(
                        logins = logins,
                        boundServerId = "srv-1",
                        boundProfileName = "default",
                    ),
                    onRefresh = {},
                    onAddLogin = { _, _, _, _, _, _, _ -> },
                    onRemoveLogin = { removed = it },
                    onClearError = {},
                    onBack = {},
                )
            }
        }

        composeRule.onNodeWithText("Saved Logins").assertIsDisplayed()
        composeRule.onNodeWithText("GitHub").assertIsDisplayed()
        composeRule.onNodeWithText("2FA").assertIsDisplayed()
        composeRule.onNodeWithText("AWS Console").assertIsDisplayed()
        composeRule.onNodeWithText("onepassword").assertIsDisplayed()
        composeRule.onNodeWithTag("vault_remove_aws_corp").assertDoesNotExist()

        // Local entry can be removed via confirmation dialog.
        composeRule.onNodeWithTag("vault_remove_github_personal").performClick()
        composeRule.onNodeWithText("Remove saved login?").assertIsDisplayed()
        composeRule.onNodeWithText("Remove").performClick()
        assertEquals("github_personal", removed?.id)
    }
}
