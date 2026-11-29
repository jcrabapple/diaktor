package com.hermes.android.ui

import android.app.Application
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.NotificationCompat
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.hermes.android.applock.ProfileLockStore
import com.hermes.android.data.repository.SettingsRepository
import com.hermes.android.database.HermesDatabase
import com.hermes.android.database.HermesDatabaseStore
import com.hermes.android.database.entity.ProfileEntity
import com.hermes.android.database.entity.ServerEndpointEntity
import com.hermes.android.database.entity.ServerEntity
import com.hermes.android.protocol.auth.DeviceCredential
import com.hermes.android.protocol.auth.InMemoryDeviceCredentialStore
import com.hermes.android.protocol.client.HermesRestClient
import com.hermes.android.protocol.client.PairOutcome
import com.hermes.android.protocol.model.DecryptedPushPayload
import com.hermes.android.protocol.ws.JsonRpcGatewayClient
import com.hermes.android.push.ApprovalShadeHandler
import com.hermes.android.push.ApprovalShadeOutcome
import com.hermes.android.push.ApprovalShadeTransport
import com.hermes.android.push.HermesPushProcessor
import com.hermes.android.push.NotificationReplyHandler
import com.hermes.android.push.NotificationReplyOutcome
import com.hermes.android.push.NotificationReplyTransport
import com.hermes.android.ui.shell.InstrumentDeckShell
import com.hermes.android.ui.state.HermesShellUiState
import com.hermes.android.ui.state.HermesShellViewModel
import com.hermes.android.ui.state.LiveDockState
import com.hermes.android.ui.state.SmartRepliesPluginStatus
import com.hermes.android.ui.state.WorkspaceDestination
import com.hermes.android.ui.theme.BuiltinSkins
import com.hermes.android.ui.theme.HermesTheme
import com.hermes.android.ui.theme.ThemePolarity
import com.hermes.android.ui.theme.ThemeSource
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-mdpi")
class Wave2UxAndSecurityRegressionTest {

    @get:Rule
    val composeRule = createComposeRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Composable
    private fun RenderShell(state: HermesShellUiState) {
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
            onLaneBFlagSecureChanged = null,
            onSubmitLaneBSecret = { _, c -> c.fill('\u0000') },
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
            onPairHost = { _, _, _, _, _ -> PairOutcome.InvalidOrExpiredCode("test") },
            onClosePairing = {},
        )
    }

    @Test
    fun uxB1HidesTextComposerAndShellTopBarOnSettings() {
        composeRule.setContent {
            HermesTheme(skin = BuiltinSkins.default, polarity = ThemePolarity.DARK, reducedMotionOverride = true) {
                RenderShell(
                    state = HermesShellUiState(
                        activeWorkspaceDestination = WorkspaceDestination.SETTINGS,
                        dockState = LiveDockState.TEXT_COMPOSER,
                    ),
                )
            }
        }
        composeRule.waitForIdle()
        assertEquals(
            "Text composer must NOT stay mounted on Settings",
            0,
            composeRule.onAllNodesWithTag("composer_input").fetchSemanticsNodes().size,
        )
        assertEquals(
            "Shell top bar must NOT stack above Settings top bar",
            0,
            composeRule.onAllNodesWithTag("topbar_menu_button").fetchSemanticsNodes().size,
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "w700dp-h900dp-mdpi")
    fun uxB2MediumTabletRosterButtonOpensModalDrawer() {
        composeRule.setContent {
            HermesTheme(skin = BuiltinSkins.default, polarity = ThemePolarity.DARK, reducedMotionOverride = true) {
                RenderShell(
                    state = HermesShellUiState(
                        activeProfileName = "default",
                        profiles = listOf(
                            ProfileEntity("s1", "default", "Default Bot", isDefault = true, updatedAt = 1L)
                        ),
                    ),
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tablet_navigation_rail").assertIsDisplayed()
        composeRule.onNodeWithText("Roster").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_new_chat_button").assertIsDisplayed()
    }

    @Test
    fun secH1H2H5NotificationAuthProfileLockAndServerMismatchEnforcement() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()

        // SEC-H1 + SEC-H5: approval notification actions require authentication & have distinct URIs.
        val approvalNotif = HermesPushProcessor.buildApprovalNotification(
            context = context,
            payload = DecryptedPushPayload(
                kind = "approval",
                promptId = "req-99",
                sessionId = "sess-1",
                profile = "work",
                title = "Approval",
                preview = "Run command",
            ),
            appLocked = false,
            serverId = "srv-origin",
        )
        assertEquals(2, NotificationCompat.getActionCount(approvalNotif))
        val allowAction = NotificationCompat.getAction(approvalNotif, 0)
        val denyAction = NotificationCompat.getAction(approvalNotif, 1)
        assertTrue("Allow Once must require device authentication", allowAction!!.isAuthenticationRequired)
        assertTrue("Deny must require device authentication", denyAction!!.isAuthenticationRequired)

        val allowIntent = Shadows.shadowOf(allowAction.actionIntent).savedIntent
        val denyIntent = Shadows.shadowOf(denyAction.actionIntent).savedIntent
        assertFalse("Allow Once and Deny PendingIntents must not filterEquals", allowIntent.filterEquals(denyIntent))

        // Reply action also requires device authentication.
        val replyNotif = HermesPushProcessor.buildChatReplyNotification(
            context = context,
            profileName = "work",
            sessionId = "sess-1",
            title = "Hermes",
            preview = "Ready",
            appLocked = false,
            serverId = "srv-origin",
        )
        assertEquals(1, NotificationCompat.getActionCount(replyNotif))
        assertTrue(NotificationCompat.getAction(replyNotif, 0)!!.isAuthenticationRequired)

        // ApprovalShadeHandler checks deviceLocked, Profile Lock, and server mismatch.
        val dummyApprovalTransport = object : ApprovalShadeTransport {
            override val isConnected = true
            override fun respondLiveRequest(requestId: String, choice: String) = true
            override suspend fun respondRpc(sessionId: String, executionGeneration: Int, requestId: String, choice: String) = true
            override suspend fun markResolved(requestId: String) = Unit
        }
        assertEquals(
            ApprovalShadeOutcome.REFUSED_DEVICE_LOCKED,
            ApprovalShadeHandler.handle("r1", "s1", 1, "once", false, dummyApprovalTransport, deviceLocked = true),
        )
        assertEquals(
            ApprovalShadeOutcome.REFUSED_PROFILE_LOCKED,
            ApprovalShadeHandler.handle("r1", "s1", 1, "once", false, dummyApprovalTransport, profileName = "personal", lockedProfileName = "work"),
        )
        assertEquals(
            ApprovalShadeOutcome.REFUSED_SERVER_MISMATCH,
            ApprovalShadeHandler.handle("r1", "s1", 1, "once", false, dummyApprovalTransport, originServerId = "srv-A", activeServerId = "srv-B"),
        )

        // NotificationReplyHandler checks deviceLocked and server mismatch.
        val dummyReplyTransport = object : NotificationReplyTransport {
            override suspend fun sessionExists(serverId: String, profileName: String, sessionId: String) = true
            override val isConnected = true
            override suspend fun submitPrompt(profileName: String, sessionId: String, text: String, submissionId: String) = true
            override suspend fun enqueueOfflinePrompt(serverId: String, profileName: String, sessionId: String, text: String, submissionId: String) = Unit
            override suspend fun recordUserMessage(serverId: String, profileName: String, sessionId: String, text: String, submissionId: String) = Unit
        }
        assertEquals(
            NotificationReplyOutcome.REFUSED_DEVICE_LOCKED,
            NotificationReplyHandler.handle("srv-1", "work", "s1", "hi", false, null, dummyReplyTransport, deviceLocked = true),
        )
        assertEquals(
            NotificationReplyOutcome.REFUSED_SERVER_MISMATCH,
            NotificationReplyHandler.handle("srv-B", "work", "s1", "hi", false, null, dummyReplyTransport, originServerId = "srv-A"),
        )

        // SEC-H2: ProfileLockStore.isProfileAllowed fails closed when locked and profileName is blank.
        val profileStore = ProfileLockStore(context)
        try {
            profileStore.setLockedProfile("work")
            assertFalse(ProfileLockStore.isProfileAllowed(context, null))
            assertFalse(ProfileLockStore.isProfileAllowed(context, ""))
            assertFalse(ProfileLockStore.isProfileAllowed(context, "default"))
            assertTrue(ProfileLockStore.isProfileAllowed(context, "work"))
        } finally {
            profileStore.setLockedProfile(null)
        }
    }

    @Test
    fun archH5AndH6NavigateClearsBannerAndSmartRepliesProbe500DoesNotReportReady() = runBlocking {
        val serverSocket = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val serverThread = thread(isDaemon = true) {
            while (!serverSocket.isClosed) {
                val sock = runCatching { serverSocket.accept() }.getOrNull() ?: break
                runCatching {
                    sock.use { s ->
                        val reqLine = s.getInputStream().bufferedReader().readLine().orEmpty()
                        val path = reqLine.split(" ").getOrNull(1).orEmpty()
                        val (statusLine, body) = when {
                            path.startsWith("/api/plugins/next-prompt/state") ->
                                "HTTP/1.1 500 Internal Server Error" to """{"error":"boom"}"""
                            path.startsWith("/api/plugins") ->
                                "HTTP/1.1 200 OK" to """{"plugins":[{"name":"next-prompt","enabled":true}]}"""
                            else -> "HTTP/1.1 404 Not Found" to """{"error":"not_found"}"""
                        }
                        val bytes = body.toByteArray(Charsets.UTF_8)
                        val resp = "$statusLine\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                        s.getOutputStream().write(resp.toByteArray(Charsets.US_ASCII))
                        s.getOutputStream().write(bytes)
                        s.getOutputStream().flush()
                    }
                }
            }
        }
        val baseUrl = "http://127.0.0.1:${serverSocket.localPort}"

        val context = ApplicationProvider.getApplicationContext<Application>()
        val db = HermesDatabase.buildInMemory(context)
        val store = HermesDatabaseStore(db)
        val dsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = PreferenceDataStoreFactory.create(scope = dsScope) {
            File(tempFolder.newFolder("ds-wave2"), "settings.preferences_pb")
        }
        val credStore = InMemoryDeviceCredentialStore().apply {
            saveCredential(DeviceCredential("srv-w2", "dev_aabbccddeeff", "hm_dev_aabbccddeeff_secret"))
        }
        val restClient = HermesRestClient(credStore, allowLoopbackCleartext = true)
        val gatewayClient = JsonRpcGatewayClient(dsScope, credStore, restClient, allowLoopbackCleartext = true)

        val vmStore = ViewModelStore()
        try {
            val now = System.currentTimeMillis()
            db.serverDao().upsertServer(
                ServerEntity(
                    serverId = "srv-w2",
                    serverName = "Host",
                    deviceId = "dev_aabbccddeeff",
                    defaultProfile = "default",
                    isActive = true,
                    lastConnectedAt = now,
                )
            )
            db.serverDao().upsertEndpoints(
                listOf(
                    ServerEndpointEntity(
                        serverId = "srv-w2",
                        url = baseUrl,
                        kind = "lan",
                        priority = 0,
                        allowInsecureLan = true,
                    )
                )
            )
            store.upsertProfile(ProfileEntity("srv-w2", "default", "Default", isDefault = true, updatedAt = now))

            val vm = ViewModelProvider(
                vmStore,
                object : ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : ViewModel> create(modelClass: Class<T>): T =
                        HermesShellViewModel(
                            store = store,
                            credentialStore = credStore,
                            restClient = restClient,
                            gatewayClient = gatewayClient,
                            settingsRepository = SettingsRepository(dataStore),
                        ) as T
                },
            )[HermesShellViewModel::class.java]
            repeat(10) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                delay(25L)
            }

            // ARCH-H6: HTTP 500 on next-prompt route MUST report UNKNOWN (never READY).
            vm.refreshSmartRepliesPluginStatus()
            repeat(15) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                delay(25L)
            }
            assertEquals(SmartRepliesPluginStatus.UNKNOWN, vm.uiState.value.smartRepliesPluginStatus)

            // ARCH-H5: navigating between destinations clears stale statusBanner.
            vm.navigateToWorkspace(WorkspaceDestination.CRON)
            assertNull(vm.uiState.value.controlPlane.statusBanner)
        } finally {
            vmStore.clear()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            gatewayClient.disconnect()
            db.close()
            dsScope.cancel()
            runCatching { serverSocket.close() }
            serverThread.join(1_000L)
        }
    }
}
