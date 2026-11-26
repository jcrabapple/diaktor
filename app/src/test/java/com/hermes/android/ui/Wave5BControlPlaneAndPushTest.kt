package com.hermes.android.ui

import android.content.Intent
import android.content.pm.ServiceInfo
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.hermes.android.audio.VoicePhase
import com.hermes.android.audio.VoiceSessionState
import com.hermes.android.protocol.client.PairOutcome
import com.hermes.android.protocol.crypto.WebPushCrypto
import com.hermes.android.protocol.model.CronJobSummary
import com.hermes.android.protocol.model.McpServerSummary
import com.hermes.android.protocol.model.MemoryProviderSummary
import com.hermes.android.protocol.model.MemoryStatusResponse
import com.hermes.android.protocol.model.MessagingPlatformSummary
import com.hermes.android.protocol.model.ModelUsageEntry
import com.hermes.android.protocol.model.PluginSummary
import com.hermes.android.protocol.model.SkillSummary
import com.hermes.android.protocol.model.StarmapCluster
import com.hermes.android.protocol.model.StarmapEdge
import com.hermes.android.protocol.model.StarmapGraphResponse
import com.hermes.android.protocol.model.StarmapMemoryCard
import com.hermes.android.protocol.model.StarmapNode
import com.hermes.android.protocol.model.UsageAnalyticsResponse
import com.hermes.android.protocol.model.UsageTotals
import com.hermes.android.protocol.model.WebhookRouteSummary
import com.hermes.android.protocol.model.WebhooksListResponse
import com.hermes.android.push.HermesPushProcessor
import com.hermes.android.push.PushKeyManager
import com.hermes.android.service.ApprovalWatchShortService
import com.hermes.android.ui.controlplane.ControlPlaneUiState
import com.hermes.android.ui.shell.InstrumentDeckShell
import com.hermes.android.ui.state.HermesShellUiState
import com.hermes.android.ui.state.LiveDockState
import com.hermes.android.ui.state.WorkspaceDestination
import com.hermes.android.ui.theme.HermesTheme
import com.hermes.android.ui.theme.ThemePolarity
import com.hermes.android.ui.theme.ThemeSource
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w900dp-h900dp-mdpi")
class Wave5BControlPlaneAndPushTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val sampleGraph = StarmapGraphResponse(
        nodes = listOf(
            StarmapNode(id = "android-build", label = "android-build", kind = "skill", category = "mobile", useCount = 12, pinned = true),
            StarmapNode(id = "memory:memory:0:abc123", label = "Prefer Tailscale HTTPS", kind = "memory", category = "memory", useCount = 0),
        ),
        edges = listOf(StarmapEdge(source = "android-build", target = "memory:memory:0:abc123")),
        clusters = listOf(StarmapCluster("mobile", 1), StarmapCluster("memory", 1)),
        memory = listOf(
            StarmapMemoryCard(source = "memory", title = "Prefer Tailscale HTTPS", body = "Always use Tailscale Serve for remote hosts.", fingerprint = "abc123")
        ),
    )

    @Test
    fun starmapDefaultsToFocusAndNeighborsAt320dpPromotesNeighborAndTogglesCanvas() {
        val state = HermesShellUiState(
            activeWorkspaceDestination = WorkspaceDestination.STARMAP,
            dockState = LiveDockState.ACTIVE_MINI_BAR,
            voiceState = VoiceSessionState(phase = VoicePhase.LISTENING),
            controlPlane = ControlPlaneUiState(starmap = sampleGraph),
        )

        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                Box(modifier = Modifier.width(320.dp).height(760.dp)) {
                    RenderControlPlaneShell(state = state)
                }
            }
        }

        // Phone defaults to Focus-and-Neighbors and keeps State 2 ActiveLiveDock mounted
        composeRule.onNodeWithTag("starmap_focus_mode").assertIsDisplayed()
        composeRule.onNodeWithTag("active_live_dock").assertIsDisplayed()
        composeRule.onNodeWithTag("starmap_focus_card").assertIsDisplayed()

        // Tap connected neighbor -> promotes neighbor to Focus Card and renders memory body
        composeRule.onNodeWithTag("starmap_neighbor_memory:memory:0:abc123").performClick()
        composeRule.onNodeWithText("Always use Tailscale Serve for remote hosts.").assertIsDisplayed()

        // 1-tap Canvas toggle -> switches to Spatial Canvas with Reset Fit FAB
        composeRule.onNodeWithTag("starmap_canvas_toggle").performClick()
        composeRule.onNodeWithTag("starmap_spatial_canvas").assertIsDisplayed()
        composeRule.onNodeWithTag("starmap_reset_fit").assertIsDisplayed()
    }

    @Test
    fun starmapTabletDefaultsToSpatialCanvasAndDockedInspector() {
        val state = HermesShellUiState(
            activeWorkspaceDestination = WorkspaceDestination.STARMAP,
            rightContextPaneOpen = false,
            controlPlane = ControlPlaneUiState(starmap = sampleGraph),
        )

        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                Box(modifier = Modifier.width(840.dp).height(760.dp)) {
                    RenderControlPlaneShell(state = state)
                }
            }
        }

        composeRule.onNodeWithTag("starmap_spatial_canvas").assertIsDisplayed()
        composeRule.onNodeWithTag("starmap_focus_card").assertIsDisplayed()
    }

    @Test
    fun controlPlaneSurfacesWireCronSkillsMcpPluginsMemoryConnectorsAnalyticsAndSettingsSearch() {
        var cronActionRecorded: Pair<String, String>? = null
        var skillToggleRecorded: Pair<String, Boolean>? = null
        var webhookToggleRecorded: Pair<String, Boolean>? = null
        var pushRegisteredEndpoint: String? = null
        var jumpedDestination: WorkspaceDestination? = null

        var state by mutableStateOf(
            HermesShellUiState(
                activeWorkspaceDestination = WorkspaceDestination.CRON,
                controlPlane = ControlPlaneUiState(
                    cronJobs = listOf(
                        CronJobSummary(id = "job-1", name = "Nightly Backup", scheduleDisplay = "0 3 * * *", prompt = "Verify backups", enabled = true)
                    ),
                    skills = listOf(SkillSummary(name = "feedecho-dev", category = "dev", enabled = true, locked = false, usage = 9)),
                    mcpServers = listOf(McpServerSummary(name = "github", transport = "http", url = "https://mcp.example.com", enabled = true)),
                    plugins = listOf(PluginSummary(name = "voice-bridge", description = "Voice helper", enabled = true)),
                    memoryStatus = MemoryStatusResponse(
                        active = "builtin",
                        providers = listOf(MemoryProviderSummary(name = "builtin", displayName = "Builtin Markdown", ready = true)),
                        builtinFiles = mapOf("memory" to 2048L, "user" to 512L),
                    ),
                    memoryCards = sampleGraph.memory,
                    messagingPlatforms = listOf(MessagingPlatformSummary(id = "telegram", name = "Telegram", configured = true, connected = true)),
                    webhooks = WebhooksListResponse(
                        enabled = true,
                        subscriptions = listOf(WebhookRouteSummary(name = "github-pr", events = listOf("pull_request"), deliver = "telegram", enabled = true)),
                    ),
                    analytics = UsageAnalyticsResponse(
                        periodDays = 30,
                        totals = UsageTotals(inputTokens = 120_000, outputTokens = 30_000, estimatedCost = 1.425, apiCalls = 42, toolCalls = 18),
                        byModel = listOf(ModelUsageEntry(model = "claude-sonnet", inputTokens = 120_000, outputTokens = 30_000, estimatedCost = 1.425)),
                    ),
                ),
            )
        )

        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                Box(modifier = Modifier.width(390.dp).height(760.dp)) {
                    RenderControlPlaneShell(
                        state = state,
                        onNavigateWorkspace = { dest ->
                            jumpedDestination = dest
                            state = state.copy(activeWorkspaceDestination = dest)
                        },
                        onCronAction = { id, act -> cronActionRecorded = id to act },
                        onToggleSkill = { name, en -> skillToggleRecorded = name to en },
                        onToggleWebhook = { name, en -> webhookToggleRecorded = name to en },
                        onRegisterPushEndpoint = { ep -> pushRegisteredEndpoint = ep },
                    )
                }
            }
        }

        // Cron trigger
        composeRule.onNodeWithTag("cron_trigger_job-1").performClick()
        assertEquals("job-1" to "trigger", cronActionRecorded)

        // Skills / MCP / Plugins
        state = state.copy(activeWorkspaceDestination = WorkspaceDestination.SKILLS_MCP)
        composeRule.onNodeWithTag("skill_toggle_feedecho-dev").performClick()
        assertEquals("feedecho-dev" to false, skillToggleRecorded)
        composeRule.onNodeWithTag("skills_mcp_tab_1").performClick()
        composeRule.onNodeWithTag("mcp_row_github").assertIsDisplayed()
        composeRule.onNodeWithTag("skills_mcp_tab_2").performClick()
        composeRule.onNodeWithTag("plugin_row_voice-bridge").assertIsDisplayed()

        // Memory (files, entries, and providers)
        state = state.copy(activeWorkspaceDestination = WorkspaceDestination.MEMORY)
        composeRule.onNodeWithTag("memory_entry_abc123").assertIsDisplayed()
        composeRule.onNodeWithTag("memory_provider_builtin").assertIsDisplayed()

        // Connectors & Webhooks
        state = state.copy(activeWorkspaceDestination = WorkspaceDestination.CONNECTORS)
        composeRule.onNodeWithTag("platform_row_telegram").assertIsDisplayed()
        composeRule.onNodeWithTag("connectors_tab_1").performClick()
        composeRule.onNodeWithTag("webhook_toggle_github-pr").performClick()
        assertEquals("github-pr" to false, webhookToggleRecorded)

        // Analytics
        state = state.copy(activeWorkspaceDestination = WorkspaceDestination.ANALYTICS)
        composeRule.onNodeWithTag("analytics_total_cost").assertIsDisplayed()
        composeRule.onNodeWithTag("analytics_model_claude-sonnet").assertIsDisplayed()

        // Searchable Settings: E2EE push registration + global search jump
        state = state.copy(activeWorkspaceDestination = WorkspaceDestination.SETTINGS)
        composeRule.onNodeWithTag("settings_global_search").performTextInput("push")
        composeRule.onNodeWithTag("settings_push_endpoint_input").performTextInput("https://ntfy.example.com/up_123")
        composeRule.onNodeWithTag("settings_push_save").performClick()
        assertEquals("https://ntfy.example.com/up_123", pushRegisteredEndpoint)

        state = state.copy(activeWorkspaceDestination = WorkspaceDestination.SETTINGS)
        composeRule.onNodeWithTag("settings_global_search").performTextReplacement("cron")
        composeRule.onNodeWithTag("settings_jump_CRON").performClick()
        assertEquals(WorkspaceDestination.CRON, jumpedDestination)
    }

    @Test
    fun pushKeyManagerAndProcessorDecryptRfc8291CiphertextEndToEnd() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val wrapKey = SecretKeySpec(ByteArray(32) { (it + 1).toByte() }, "AES")
        val manager = PushKeyManager(context, fallbackCipherKey = wrapKey)

        val material = manager.getOrCreateKeyMaterial()
        val plaintext = """{"v":1,"lane":"A","kind":"approval","prompt_id":"apr-7","session_id":"sess-4","profile":"work","title":"Approval: git","preview":"Push branch"}"""
            .toByteArray(Charsets.UTF_8)
        val ciphertext = WebPushCrypto.encryptAes128Gcm(
            plaintext = plaintext,
            subscriberP256dhBase64Url = material.p256dhBase64Url,
            authSecretBase64Url = material.authBase64Url,
        )

        val decrypted = HermesPushProcessor.decryptPayload(manager, ciphertext)
        assertEquals("apr-7", decrypted.promptId)
        assertEquals("work", decrypted.profile)
        assertEquals("Approval: git", decrypted.title)
        assertEquals("Push branch", decrypted.preview)
    }

    @Test
    fun pairingScreenSupportsDashboardUsernameAndPasswordLoginWithCleartextGuardrail() {
        var submittedLogin: Triple<String, String, String>? = null
        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                Box(modifier = Modifier.width(360.dp).height(760.dp)) {
                    com.hermes.android.ui.pairing.PairingScreen(
                        onPairHost = { _, _, _, _, _ -> PairOutcome.Failure(null, "unused") },
                        onLoginWithPassword = { url, user, pass, _, _ ->
                            submittedLogin = Triple(url, user, pass)
                            PairOutcome.Success(
                                com.hermes.android.protocol.model.MobilePairResponse(
                                    serverId = "0123456789abcdef0123456789abcdef",
                                    serverName = "hermes-home",
                                    deviceId = "dev_112233445566",
                                    bearerToken = "hm_dev_112233445566_tok",
                                    defaultProfile = "default",
                                    profileScope = "host",
                                    endpoints = emptyList(),
                                )
                            )
                        },
                        onDone = {},
                    )
                }
            }
        }

        composeRule.onNodeWithTag("pairing_tab_login").performClick()
        composeRule.onNodeWithTag("pairing_host_url_input").performTextInput("https://hermes.tailnet.ts.net")
        composeRule.onNodeWithTag("pairing_username_input").performTextInput("jason")
        composeRule.onNodeWithTag("pairing_password_input").performTextInput("secret-pass")
        composeRule.onNodeWithTag("pairing_submit_button").performClick()

        assertEquals(Triple("https://hermes.tailnet.ts.net", "jason", "secret-pass"), submittedLogin)
        composeRule.onNodeWithTag("pairing_success_card").assertIsDisplayed()
    }

    @Test
    fun mainActivityColdStartsWithoutUninitializedViewModelCrash() {
        val controller = Robolectric.buildActivity(com.hermes.android.MainActivity::class.java).setup()
        assertTrue(!controller.get().isFinishing)
        controller.pause().stop().destroy()
    }

    @Test
    fun approvalWatchShortServiceStartsForegroundAndStopsCleanlyOnOsTimeout() {
        val controller = Robolectric.buildService(
            ApprovalWatchShortService::class.java,
            Intent(ApprovalWatchShortService.ACTION_START).putExtra(
                ApprovalWatchShortService.EXTRA_SUMMARY,
                "1 pending approval",
            ),
        ).create().startCommand(0, 1)

        val service = controller.get()
        service.onTimeout(1, ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE)
        assertTrue(org.robolectric.Shadows.shadowOf(service).isStoppedBySelf)
        controller.destroy()
    }

    @androidx.compose.runtime.Composable
    private fun RenderControlPlaneShell(
        state: HermesShellUiState,
        onNavigateWorkspace: (WorkspaceDestination?) -> Unit = {},
        onCronAction: (String, String) -> Unit = { _, _ -> },
        onToggleSkill: (String, Boolean) -> Unit = { _, _ -> },
        onToggleWebhook: (String, Boolean) -> Unit = { _, _ -> },
        onRegisterPushEndpoint: (String) -> Unit = {},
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
            onNavigateWorkspace = onNavigateWorkspace,
            onToggleRightContextPane = {},
            onSelectContextPaneTab = {},
            onSelectThemeSource = {},
            onSelectThemePolarity = {},
            onSelectPreviewSkin = {},
            onPairHost = { _, _, _, _, _ -> PairOutcome.Failure(null, "stub") },
            onClosePairing = {},
            onCronAction = onCronAction,
            onToggleSkill = onToggleSkill,
            onToggleWebhook = onToggleWebhook,
            onRegisterPushEndpoint = onRegisterPushEndpoint,
        )
    }
}
