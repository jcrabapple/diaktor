package com.hermes.android.ui

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.compose.material3.Text
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.NotificationCompat
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.hermes.android.applock.AppLockGate
import com.hermes.android.applock.AppLockPolicy
import com.hermes.android.applock.AppLockSettings
import com.hermes.android.applock.AppLockStore
import com.hermes.android.applock.ProfileLockStore
import com.hermes.android.data.repository.SettingsRepository
import com.hermes.android.database.HermesDatabase
import com.hermes.android.database.HermesDatabaseStore
import com.hermes.android.database.entity.ProfileEntity
import com.hermes.android.database.entity.ServerEntity
import com.hermes.android.protocol.auth.InMemoryDeviceCredentialStore
import com.hermes.android.protocol.client.HermesRestClient
import com.hermes.android.protocol.model.DecryptedPushPayload
import com.hermes.android.protocol.ws.JsonRpcGatewayClient
import com.hermes.android.push.ApprovalShadeHandler
import com.hermes.android.push.ApprovalShadeOutcome
import com.hermes.android.push.ApprovalShadeTransport
import com.hermes.android.push.HermesPushProcessor
import com.hermes.android.push.NotificationReplyHandler
import com.hermes.android.push.NotificationReplyOutcome
import com.hermes.android.push.NotificationReplyTransport
import com.hermes.android.ui.controlplane.SearchableSettingsScreen
import com.hermes.android.ui.state.HermesShellViewModel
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
class Bundle3AppLockAndNotificationsTest {

    @get:Rule
    val composeRule = createComposeRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun appLockPolicyEnforcesTimeoutsScreenOffClockSkewAndGeneration() {
        var policy = AppLockPolicy().configure(enabled = true, timeoutMs = 30_000L)
        assertTrue(policy.blocked)

        // Wrong generation cannot unlock.
        policy = policy.authenticated(policy.generation - 1)
        assertTrue(policy.blocked)

        // Matching generation unlocks.
        policy = policy.authenticated(policy.generation)
        assertFalse(policy.blocked)

        // Backgrounding covers immediately, returning before timeout keeps unlock.
        policy = policy.background(nowMs = 10_000L)
        assertTrue(policy.blocked)
        policy = policy.foreground(nowMs = 25_000L, deviceSecure = true)
        assertFalse(policy.blocked)

        // Returning after timeout revokes unlock and bumps generation.
        val genBeforeExpiry = policy.generation
        policy = policy.background(nowMs = 30_000L)
        policy = policy.foreground(nowMs = 65_000L, deviceSecure = true)
        assertTrue(policy.blocked)
        assertTrue(policy.generation > genBeforeExpiry)

        // Negative elapsed time (clock skew) fails closed.
        policy = policy.authenticated(policy.generation)
        policy = policy.background(nowMs = 100_000L)
        policy = policy.foreground(nowMs = 99_000L, deviceSecure = true)
        assertTrue(policy.blocked)

        // Screen off revokes immediately.
        policy = policy.authenticated(policy.generation)
        assertFalse(policy.blocked)
        policy = policy.screenOff()
        assertTrue(policy.blocked)

        // Immediate timeout (0L) revokes on background without waiting for foreground.
        policy = policy.configure(enabled = true, timeoutMs = 0L)
        policy = policy.authenticated(policy.generation)
        policy = policy.background(nowMs = 1_000L)
        assertFalse(policy.unlocked)
        assertTrue(policy.blocked)
    }

    @Test
    fun appLockStoreFailsClosedOnMissingKeyAndBlocksNotificationReplies() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("test_app_lock_store", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val fresh = AppLockStore(prefs, previouslyStored = false)
        assertFalse(fresh.read().enabled)
        assertEquals(30_000L, fresh.read().timeoutMs)

        // Previously stored file with missing enabled key fails closed (enabled = true).
        val corrupted = AppLockStore(prefs, previouslyStored = true)
        assertTrue(corrupted.read().enabled)

        // Synchronous save persists enabled & timeout cleanly.
        assertTrue(fresh.save(AppLockSettings(enabled = true, timeoutMs = 60_000L)))
        val reloaded = AppLockStore(prefs, previouslyStored = true).read()
        assertTrue(reloaded.enabled)
        assertEquals(60_000L, reloaded.timeoutMs)

        // Context-backed helper reflects persisted state.
        val appStore = AppLockStore(context)
        assertTrue(appStore.save(AppLockSettings(enabled = true, timeoutMs = 30_000L)))
        assertTrue(AppLockStore.blocksNotificationReplies(context))
        assertTrue(appStore.save(AppLockSettings(enabled = false, timeoutMs = 30_000L)))
        assertFalse(AppLockStore.blocksNotificationReplies(context))
    }

    @Test
    fun appLockGateNeverComposesPrivateContentOnColdStartAndHidesOnRelock() {
        var blocked by mutableStateOf(true)
        var retainContent by mutableStateOf(false)
        var privateComposedCount = 0

        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                AppLockGate(
                    blocked = blocked,
                    retainContent = retainContent,
                    content = {
                        SideEffect { privateComposedCount++ }
                        Text("Secret Hermes Chat")
                    },
                    lockContent = {
                        Text("Diaktor is locked")
                    },
                )
            }
        }

        // Cold start: private content is never composed.
        assertEquals(0, privateComposedCount)
        composeRule.onNodeWithTag("app_lock_gate").assertIsDisplayed()
        composeRule.onNodeWithText("Diaktor is locked").assertIsDisplayed()

        // Unlock: private content composes and displays.
        retainContent = true
        blocked = false
        composeRule.waitForIdle()
        assertTrue(privateComposedCount > 0)
        composeRule.onNodeWithText("Secret Hermes Chat").assertIsDisplayed()

        // Re-lock: lock gate covers and private content is no longer placed/displayed.
        blocked = true
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("app_lock_gate").assertIsDisplayed()
        composeRule.onNodeWithText("Secret Hermes Chat").assertDoesNotExist()
    }

    @Test
    fun profileLockPinsTextChatsWhileKeepingHomeVoiceProfileIndependent() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = HermesDatabase.buildInMemory(app)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dsFile = File(tempFolder.newFolder("ds-proflock"), "settings.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(scope = scope) { dsFile }
        val lockPrefs = app.getSharedPreferences("test_profile_lock", Context.MODE_PRIVATE)
        lockPrefs.edit().clear().commit()
        val profileLockStore = ProfileLockStore(lockPrefs)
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
            val serverId = "srv-plock-1"
            db.serverDao().upsertServer(
                ServerEntity(serverId = serverId, serverName = "aurora", deviceId = "dev-1", isActive = true)
            )
            val defaultProfile = ProfileEntity(serverId = serverId, name = "default", displayName = "Default", isDefault = true)
            val workProfile = ProfileEntity(serverId = serverId, name = "work", displayName = "Work")
            val voiceProfile = ProfileEntity(serverId = serverId, name = "voice-ha", displayName = "Voice HA")
            store.upsertProfile(defaultProfile)
            store.upsertProfile(workProfile)
            store.upsertProfile(voiceProfile)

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
                            profileLockStore = profileLockStore,
                        ) as T
                },
            )[HermesShellViewModel::class.java]

            repeat(50) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                if (vm.uiState.value.profiles.size == 3) return@repeat
                delay(20L)
            }

            // Lock text chats to default.
            vm.setLockedProfile("default")
            assertEquals("default", profileLockStore.readLockedProfile())
            assertEquals("default", vm.uiState.value.lockedProfileName)

            // Switching text chats to work is blocked.
            vm.openCanonicalBotChat(workProfile)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals("default", vm.uiState.value.activeProfileName)
            assertTrue(vm.uiState.value.chatActionBanner.orEmpty().contains("Profile locked"))

            // Notification target for work is also blocked.
            vm.openNotificationTarget("work", "sess-work")
            assertEquals("default", vm.uiState.value.activeProfileName)

            // Independent Home voice profile selection still works cleanly!
            vm.selectProfileOnHome(voiceProfile)
            assertEquals("voice-ha", vm.uiState.value.effectiveVoiceProfileName)
            assertEquals("default", vm.uiState.value.activeProfileName)

            // Unlocking allows switching to work.
            vm.setLockedProfile(null)
            assertNull(profileLockStore.readLockedProfile())
            vm.openCanonicalBotChat(workProfile)
            repeat(20) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                if (vm.uiState.value.activeProfileName == "work") return@repeat
                delay(15L)
            }
            assertEquals("work", vm.uiState.value.activeProfileName)
        } finally {
            vmStore.clear()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            delay(40L)
            scope.cancel()
            db.close()
        }
    }

    @Test
    fun shadeApprovalAndReplyHandlersEnforceAppLockAndSecurityBoundaries() = runBlocking {
        var resolvedIds = mutableListOf<String>()
        var liveConnected = true
        var liveResponds = true

        val approvalTransport = object : ApprovalShadeTransport {
            override val isConnected: Boolean get() = liveConnected
            override fun respondLiveRequest(requestId: String, choice: String): Boolean = liveResponds
            override suspend fun respondRpc(
                sessionId: String,
                executionGeneration: Int,
                requestId: String,
                choice: String,
            ): Boolean = true
            override suspend fun markResolved(requestId: String) {
                resolvedIds.add(requestId)
            }
        }

        // App Lock blocks approval actions immediately.
        assertEquals(
            ApprovalShadeOutcome.REFUSED_APP_LOCKED,
            ApprovalShadeHandler.handle("req-1", "s1", 1, "once", appLocked = true, transport = approvalTransport),
        )
        // Permanent "always" choice is never allowed from the notification shade.
        assertEquals(
            ApprovalShadeOutcome.REFUSED_INVALID_CHOICE,
            ApprovalShadeHandler.handle("req-1", "s1", 1, "always", appLocked = false, transport = approvalTransport),
        )
        // Valid "once" resolves live request.
        assertEquals(
            ApprovalShadeOutcome.SENT,
            ApprovalShadeHandler.handle("req-1", "s1", 1, "once", appLocked = false, transport = approvalTransport),
        )
        assertEquals(listOf("req-1"), resolvedIds)

        // When live request is absent and socket is connected, falls back to RPC.
        liveResponds = false
        assertEquals(
            ApprovalShadeOutcome.RESOLVED,
            ApprovalShadeHandler.handle("req-2", "s1", 4, "deny", appLocked = false, transport = approvalTransport),
        )
        // When offline, returns DISCONNECTED.
        liveConnected = false
        assertEquals(
            ApprovalShadeOutcome.DISCONNECTED,
            ApprovalShadeHandler.handle("req-3", "s1", 4, "once", appLocked = false, transport = approvalTransport),
        )

        // Inline Reply handler tests.
        val recorded = mutableListOf<String>()
        val queued = mutableListOf<String>()
        var replyConnected = true
        val replyTransport = object : NotificationReplyTransport {
            override suspend fun sessionExists(serverId: String, profileName: String, sessionId: String): Boolean =
                sessionId == "sess-known"
            override val isConnected: Boolean get() = replyConnected
            override suspend fun submitPrompt(
                profileName: String,
                sessionId: String,
                text: String,
                submissionId: String,
            ): Boolean = true
            override suspend fun enqueueOfflinePrompt(
                serverId: String,
                profileName: String,
                sessionId: String,
                text: String,
                submissionId: String,
            ) {
                queued.add(text)
            }
            override suspend fun recordUserMessage(
                serverId: String,
                profileName: String,
                sessionId: String,
                text: String,
                submissionId: String,
            ) {
                recorded.add(text)
            }
        }

        assertEquals(
            NotificationReplyOutcome.REFUSED_APP_LOCKED,
            NotificationReplyHandler.handle("srv", "default", "sess-known", "hi", appLocked = true, lockedProfileName = null, transport = replyTransport),
        )
        assertEquals(
            NotificationReplyOutcome.REFUSED_PROFILE_LOCKED,
            NotificationReplyHandler.handle("srv", "work", "sess-known", "hi", appLocked = false, lockedProfileName = "default", transport = replyTransport),
        )
        assertEquals(
            NotificationReplyOutcome.UNKNOWN_SESSION,
            NotificationReplyHandler.handle("srv", "default", "sess-bogus", "hi", appLocked = false, lockedProfileName = null, transport = replyTransport),
        )
        assertEquals(
            NotificationReplyOutcome.SENT,
            NotificationReplyHandler.handle("srv", "default", "sess-known", "Ship it!", appLocked = false, lockedProfileName = "default", transport = replyTransport),
        )
        replyConnected = false
        assertEquals(
            NotificationReplyOutcome.QUEUED_OFFLINE,
            NotificationReplyHandler.handle("srv", "default", "sess-known", "Queued reply", appLocked = false, lockedProfileName = null, transport = replyTransport),
        )
        assertEquals(listOf("Ship it!", "Queued reply"), recorded)
        assertEquals(listOf("Queued reply"), queued)

        // Verify built notifications include actions when unlocked and redact/omit actions when locked!
        val context = ApplicationProvider.getApplicationContext<Context>()
        val payload = DecryptedPushPayload(
            kind = "approval",
            promptId = "apr-99",
            sessionId = "sess-1",
            profile = "default",
            title = "Approval: terminal",
            preview = "rm -rf /tmp/cache",
        )
        val unlockedApproval = HermesPushProcessor.buildApprovalNotification(context, payload, appLocked = false)
        assertEquals(2, unlockedApproval.actions?.size ?: 0)
        assertEquals("Allow Once", unlockedApproval.actions[0].title.toString())
        assertEquals("Deny", unlockedApproval.actions[1].title.toString())

        val lockedApproval = HermesPushProcessor.buildApprovalNotification(context, payload, appLocked = true)
        assertEquals(0, lockedApproval.actions?.size ?: 0)
        assertEquals(NotificationCompat.VISIBILITY_SECRET, lockedApproval.visibility)

        val unlockedReply = HermesPushProcessor.buildChatReplyNotification(context, "default", "sess-1", "Deploy", "Done!", appLocked = false)
        assertEquals(1, unlockedReply.actions?.size ?: 0)
        assertEquals("Reply", unlockedReply.actions[0].title.toString())
        assertEquals(1, unlockedReply.actions[0].remoteInputs?.size ?: 0)

        val lockedReply = HermesPushProcessor.buildChatReplyNotification(context, "default", "sess-1", "Deploy", "Done!", appLocked = true)
        assertEquals(0, lockedReply.actions?.size ?: 0)
        assertEquals(NotificationCompat.VISIBILITY_SECRET, lockedReply.visibility)
    }

    @Test
    fun settingsSecurityCategoryExposesAppLockAndProfileLockControls() {
        var lockedPicked: String? = "unset"
        val profiles = listOf(
            ProfileEntity(serverId = "s1", name = "default", displayName = "Default", isDefault = true),
            ProfileEntity(serverId = "s1", name = "work", displayName = "Work"),
        )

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
                    onBack = {},
                    profiles = profiles,
                    lockedProfileName = null,
                    onSetLockedProfile = { lockedPicked = it },
                )
            }
        }

        composeRule.onNodeWithTag("settings_category_SECURITY").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("settings_security_section").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_app_lock_toggle").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_profile_lock_section").assertIsDisplayed()

        composeRule.onNodeWithTag("settings_profile_lock_work").performClick()
        assertEquals("work", lockedPicked)

        composeRule.onNodeWithTag("settings_profile_lock_off").performClick()
        assertNull(lockedPicked)
    }
}
