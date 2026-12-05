package com.hermes.android.ui

import android.app.Application
import android.os.Looper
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
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.hermes.android.audio.VoiceSessionState
import com.hermes.android.data.repository.SettingsRepository
import com.hermes.android.database.HermesDatabase
import com.hermes.android.database.HermesDatabaseStore
import com.hermes.android.database.entity.PendingOutboundActionEntity
import com.hermes.android.database.entity.ProfileEntity
import com.hermes.android.database.entity.ServerEntity
import com.hermes.android.database.entity.SessionEntity
import com.hermes.android.protocol.auth.InMemoryDeviceCredentialStore
import com.hermes.android.protocol.client.HermesRestClient
import com.hermes.android.protocol.ws.JsonRpcGatewayClient
import com.hermes.android.ui.controlplane.ConsoleHomeScreen
import com.hermes.android.ui.controlplane.KanbanUiState
import com.hermes.android.ui.controlplane.SearchableSettingsScreen
import com.hermes.android.ui.dock.BottomLiveDockBar
import com.hermes.android.ui.shell.PendingMessagesModalSheet
import com.hermes.android.ui.shell.PendingMessagesTopStrip
import com.hermes.android.ui.state.HermesShellViewModel
import com.hermes.android.ui.state.LiveDockState
import com.hermes.android.ui.state.PendingMessageEntry
import com.hermes.android.ui.theme.BuiltinSkins
import com.hermes.android.ui.theme.HermesTheme
import com.hermes.android.ui.theme.ThemePolarity
import com.hermes.android.ui.theme.ThemeSource
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class Bundle2ExpressiveAndVoiceProfileTest {

    @get:Rule
    val composeRule = createComposeRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun homeVoiceProfileSelectionStaysDecoupledFromTextChatsAndPersistsAcrossRestart() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = HermesDatabase.buildInMemory(app)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dsFile = File(tempFolder.newFolder("ds-voice-pref"), "settings.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(scope = scope) { dsFile }

        val vmStore1 = ViewModelStore()
        val vmStore2 = ViewModelStore()
        try {
            val store = HermesDatabaseStore(db)
            val credStore = InMemoryDeviceCredentialStore()
            val restClient = HermesRestClient(credStore)
            val gatewayClient = JsonRpcGatewayClient(
                scope = scope,
                credentialStore = credStore,
                restClient = restClient,
                appVersion = "2.2",
            )
            val settingsRepo = SettingsRepository(dataStore)

            val serverId = "srv-voice-1"
            db.serverDao().upsertServer(
                ServerEntity(
                    serverId = serverId,
                    serverName = "homelab",
                    deviceId = "dev-1",
                    isActive = true,
                )
            )
            val defaultProfile = ProfileEntity(
                serverId = serverId,
                name = "default",
                displayName = "Default",
                isDefault = true,
            )
            val voiceProfile = ProfileEntity(
                serverId = serverId,
                name = "voice-ha",
                displayName = "Voice HA",
                isDefault = false,
            )
            store.upsertProfile(defaultProfile)
            store.upsertProfile(voiceProfile)

            fun createVm(targetStore: ViewModelStore): HermesShellViewModel =
                ViewModelProvider(
                    targetStore,
                    object : ViewModelProvider.Factory {
                        @Suppress("UNCHECKED_CAST")
                        override fun <T : ViewModel> create(modelClass: Class<T>): T =
                            HermesShellViewModel(
                                store = store,
                                credentialStore = credStore,
                                restClient = restClient,
                                gatewayClient = gatewayClient,
                                settingsRepository = settingsRepo,
                            ) as T
                    },
                )[HermesShellViewModel::class.java]

            val vm1 = createVm(vmStore1)
            repeat(50) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                if (vm1.uiState.value.profiles.size == 2) return@repeat
                delay(20L)
            }
            assertEquals("default", vm1.uiState.value.activeProfileName)

            // Picking a voice profile on Home must NOT switch text chats away from default.
            vm1.selectProfileOnHome(voiceProfile)
            repeat(20) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                delay(15L)
            }
            assertEquals("default", vm1.uiState.value.activeProfileName)
            assertEquals("voice-ha", vm1.uiState.value.preferredVoiceProfile)
            assertEquals("voice-ha", vm1.uiState.value.effectiveVoiceProfileName)
            assertEquals("voice-ha", vm1.uiState.value.voiceSetup.selectedVoiceProfile)

            // Simulate app restart with a fresh ViewModel reading the same persisted DataStore.
            vmStore1.clear()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            val vm2 = createVm(vmStore2)
            repeat(50) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                if (vm2.uiState.value.preferredVoiceProfile == "voice-ha" && vm2.uiState.value.profiles.size == 2) {
                    return@repeat
                }
                delay(20L)
            }
            assertEquals("default", vm2.uiState.value.activeProfileName)
            assertEquals("voice-ha", vm2.uiState.value.effectiveVoiceProfileName)
        } finally {
            vmStore1.clear()
            vmStore2.clear()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            delay(40L)
            scope.cancel()
            db.close()
        }
    }

    @Test
    fun consoleHomeScreenWrapsProfilePillsAndDisplaysIndependentVoiceSubtitle() {
        var pickedVoiceProfile: ProfileEntity? = null
        val profiles = listOf(
            ProfileEntity(serverId = "s1", name = "default", displayName = "Default", isDefault = true),
            ProfileEntity(serverId = "s1", name = "voice-ha", displayName = "Voice HA"),
            ProfileEntity(serverId = "s1", name = "coding", displayName = "Coding"),
            ProfileEntity(serverId = "s1", name = "ops-monitoring", displayName = "Ops Monitor"),
            ProfileEntity(serverId = "s1", name = "creative", displayName = "Creative"),
        )

        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                Box(modifier = Modifier.width(360.dp).height(760.dp)) {
                    ConsoleHomeScreen(
                        serverName = "homelab",
                        isOnline = true,
                        activeProfileName = "default",
                        selectedVoiceProfileName = "voice-ha",
                        profiles = profiles,
                        sessions = emptyList(),
                        kanban = KanbanUiState(),
                        cronJobs = emptyList(),
                        pendingApprovalCount = 0,
                        onRefresh = {},
                        onOpenSession = {},
                        onOpenBotChat = {},
                        onOpenDestination = {},
                        onNewChat = {},
                        onBack = {},
                        onSelectProfile = { pickedVoiceProfile = it },
                    )
                }
            }
        }

        composeRule.onNodeWithTag("home_voice_profile_wrap").assertIsDisplayed()
        composeRule.onNodeWithText("Voice calls use Voice HA · text chats stay on Default").assertIsDisplayed()
        composeRule.onNodeWithTag("home_voice_profile_creative").assertIsDisplayed()
        composeRule.onNodeWithTag("home_voice_profile_coding").performClick()
        assertEquals("coding", pickedVoiceProfile?.name)
    }

    @Test
    fun pendingMessagesStripAndOwnershipRescueSheetHandleSessionNotOwnedAndDiscard() = runBlocking {
        assertTrue(HermesShellViewModel.isSessionNotOwnedError("SESSION_NOT_OWNED: active elsewhere"))
        assertTrue(HermesShellViewModel.isSessionNotOwnedError("Session is owned by another client"))
        assertTrue(HermesShellViewModel.isSessionNotOwnedError("Chat open in another window"))
        assertFalse(HermesShellViewModel.isSessionNotOwnedError("Connection timed out"))

        // Verify permission_denied detection handles spaced messages AND structured JSON-RPC reason codes.
        assertTrue(
            HermesShellViewModel.isPermissionDeniedError(
                com.hermes.android.protocol.model.JsonRpcGatewayException(
                    code = -32001,
                    rawMessage = "Permission denied",
                    reason = "permission_denied",
                )
            )
        )
        assertTrue(
            HermesShellViewModel.isPermissionDeniedError(
                com.hermes.android.protocol.model.JsonRpcGatewayException(
                    code = -32001,
                    rawMessage = "Session refused",
                    reason = "permission_denied",
                )
            )
        )
        assertTrue(HermesShellViewModel.isPermissionDeniedError(IllegalStateException("Permission denied")))
        assertTrue(HermesShellViewModel.isPermissionDeniedError(IllegalStateException("Not subscribed to session")))
        assertFalse(HermesShellViewModel.isPermissionDeniedError(IllegalStateException("Network timeout")))

        var opened = false
        var retriedKey: String? = null
        var discardedKey: String? = null
        var newChatKey: String? = null

        val entries = listOf(
            PendingMessageEntry(
                idempotencyKey = "key-conflict",
                sessionId = "sess-1",
                profileName = "default",
                text = "Deploy staging release",
                status = "failed",
                isSessionNotOwned = true,
                errorDetail = "SESSION_NOT_OWNED",
                createdAt = 1_000L,
            ),
            PendingMessageEntry(
                idempotencyKey = "key-queued",
                sessionId = "sess-1",
                profileName = "default",
                text = "Summarize logs",
                status = "queued",
                isSessionNotOwned = false,
                createdAt = 2_000L,
            ),
        )

        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                Box(modifier = Modifier.width(390.dp).height(760.dp)) {
                    PendingMessagesTopStrip(
                        entries = entries,
                        onOpenSheet = { opened = true },
                    )
                    PendingMessagesModalSheet(
                        entries = entries,
                        onRetry = { retriedKey = it },
                        onDiscard = { discardedKey = it },
                        onStartNewConversation = { newChatKey = it },
                        onDismiss = {},
                    )
                }
            }
        }

        composeRule.onNodeWithTag("pending_messages_strip").assertIsDisplayed().performClick()
        assertTrue(opened)
        composeRule.onNodeWithText("2 pending messages · ownership conflict").assertIsDisplayed()

        composeRule.onNodeWithTag("pending_new_chat_key-conflict").assertIsDisplayed().performClick()
        assertEquals("key-conflict", newChatKey)

        composeRule.onNodeWithTag("pending_retry_key-queued").assertIsDisplayed().performClick()
        assertEquals("key-queued", retriedKey)

        composeRule.onNodeWithTag("pending_discard_key-queued").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("pending_discard_confirm").assertIsDisplayed().performClick()
        assertEquals("key-queued", discardedKey)

        // Verify ViewModel discard deletes the queued OutboundActionEntity from Room.
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = HermesDatabase.buildInMemory(app)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dsFile = File(tempFolder.newFolder("ds-pending"), "settings.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(scope = scope) { dsFile }
        val vmStore = ViewModelStore()
        try {
            val store = HermesDatabaseStore(db)
            val credStore = InMemoryDeviceCredentialStore()
            val restClient = HermesRestClient(credStore)
            val gatewayClient = JsonRpcGatewayClient(
                scope = scope,
                credentialStore = credStore,
                restClient = restClient,
                appVersion = "2.2",
            )
            val settingsRepo = SettingsRepository(dataStore)
            db.serverDao().upsertServer(
                ServerEntity(serverId = "s-pend", serverName = "home", deviceId = "d-1", isActive = true)
            )
            store.upsertProfile(ProfileEntity(serverId = "s-pend", name = "default", displayName = "Default", isDefault = true))
            store.upsertSession(
                SessionEntity(
                    serverId = "s-pend",
                    profileName = "default",
                    sessionId = "sess-p1",
                    storedSessionId = "sess-p1",
                    title = "Pending Test",
                    startedAt = 1_000L,
                    lastActiveAt = 1_000L,
                )
            )
            db.outboundActionDao().enqueue(
                PendingOutboundActionEntity(
                    idempotencyKey = "idem-1",
                    serverId = "s-pend",
                    profileName = "default",
                    sessionId = "sess-p1",
                    actionType = "prompt.submit",
                    payloadJson = """{"text":"Offline note"}""",
                    status = "queued",
                    createdAt = 1_000L,
                )
            )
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
                            settingsRepository = settingsRepo,
                        ) as T
                },
            )[HermesShellViewModel::class.java]
            repeat(40) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                if (vm.uiState.value.activeServer != null) return@repeat
                delay(20L)
            }
            vm.selectSession("sess-p1")
            repeat(30) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                if (vm.uiState.value.pendingSessionMessages.size == 1) return@repeat
                delay(20L)
            }
            assertEquals(1, vm.uiState.value.pendingSessionMessages.size)
            assertEquals("Offline note", vm.uiState.value.pendingSessionMessages.first().text)

            vm.discardPendingMessage("idem-1")
            repeat(30) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                if (vm.uiState.value.pendingSessionMessages.isEmpty()) return@repeat
                delay(20L)
            }
            assertTrue(vm.uiState.value.pendingSessionMessages.isEmpty())
        } finally {
            vmStore.clear()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            delay(40L)
            scope.cancel()
            db.close()
        }
    }

    @Test
    fun segmentedSettingsIndexShowsLiveSummariesDrillsIntoVoiceAndSupportsGlobalSearch() {
        var backPressed = false
        var voiceWizardOpened = false

        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                SearchableSettingsScreen(
                    themeSource = ThemeSource.SYNC_WITH_SERVER,
                    themePolarity = ThemePolarity.DARK,
                    activeSkin = BuiltinSkins.tokyoNight,
                    pushEndpoint = "",
                    pushStatusMessage = null,
                    onSelectThemeSource = {},
                    onSelectThemePolarity = {},
                    onSelectPreviewSkin = {},
                    onRegisterPushEndpoint = {},
                    onRequestUnifiedPushDistributor = {},
                    onOpenDestination = {},
                    onOpenPairing = {},
                    onBack = { backPressed = true },
                    serverName = "homelab",
                    isOnline = true,
                    voiceEngineLabel = "Chained Voice",
                    voiceProfileName = "voice-ha",
                    onOpenVoiceWizard = { voiceWizardOpened = true },
                )
            }
        }

        // Landing on Settings shows the clean segmented index with live summaries.
        composeRule.onNodeWithTag("settings_segmented_index").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_category_CONNECTION").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_category_APPEARANCE").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_category_CHAT").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_category_VOICE").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_category_NOTIFICATIONS").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_category_ABOUT").assertIsDisplayed()
        composeRule.onNodeWithText("Chained Voice · voice-ha").assertIsDisplayed()

        // Drill into Voice & Profile sub-page.
        composeRule.onNodeWithTag("settings_category_VOICE").performClick()
        composeRule.onNodeWithTag("settings_voice_section").assertIsDisplayed()
        composeRule.onNodeWithText("Voice profile: voice-ha (independent of text chats)").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_open_voice_wizard").performClick()
        assertTrue(voiceWizardOpened)

        // Back button inside a category returns to the segmented index without exiting Settings.
        composeRule.onNodeWithTag("settings_back_button").performClick()
        assertFalse(backPressed)
        composeRule.onNodeWithTag("settings_segmented_index").assertIsDisplayed()

        // Global search filters straight into matching sections across categories.
        composeRule.onNodeWithTag("settings_global_search").performTextInput("tokyo")
        composeRule.onNodeWithTag("settings_appearance_section").assertIsDisplayed()
    }

    @Test
    fun composerMorphsPrimaryActionAndWrapsModelPillOnNarrowWidth() {
        var draft by mutableStateOf("")
        var generating by mutableStateOf(false)
        var voiceStarted = false
        var sent = false
        var stopped = false

        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                Box(modifier = Modifier.width(320.dp).height(240.dp)) {
                    BottomLiveDockBar(
                        dockState = LiveDockState.TEXT_COMPOSER,
                        draft = draft,
                        isGenerating = generating,
                        queuedPromptCount = 0,
                        activeModelLabel = "claude-sonnet-4-6",
                        reasoningEffort = "medium",
                        voiceState = VoiceSessionState(),
                        inlineKeyboardOpen = false,
                        onDraftChange = { draft = it },
                        onSend = { sent = true },
                        onStopGenerating = { stopped = true },
                        onInsertSlash = {},
                        onStartVoice = { voiceStarted = true },
                        onExpandVoiceStage = {},
                        onToggleMute = {},
                        onToggleInlineKeyboard = {},
                    )
                }
            }
        }

        // At 320.dp width, the model pill wraps onto its own dedicated row above the toolbar.
        composeRule.onNodeWithTag("composer_model_pill_wrapped_row").assertIsDisplayed()
        composeRule.onNodeWithTag("composer_model_pill").assertIsDisplayed()

        // Empty + idle -> Voice primary button.
        composeRule.onNodeWithTag("live_waveform_pill").assertIsDisplayed().performClick()
        assertTrue(voiceStarted)

        // Non-empty draft -> morphs into Send button.
        draft = "Check server health"
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer_send_button").assertIsDisplayed().performClick()
        assertTrue(sent)

        // Empty + generating -> morphs into Stop button.
        draft = ""
        generating = true
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer_stop_button").assertIsDisplayed().performClick()
        assertTrue(stopped)
    }
}
