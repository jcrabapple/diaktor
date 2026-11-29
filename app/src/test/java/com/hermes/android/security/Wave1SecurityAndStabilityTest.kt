package com.hermes.android.security

import android.app.Application
import android.content.Intent
import android.os.Looper
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.hermes.android.MainActivity
import com.hermes.android.applock.AppLockSettings
import com.hermes.android.applock.AppLockStore
import com.hermes.android.data.repository.SettingsRepository
import com.hermes.android.database.HermesDatabase
import com.hermes.android.database.HermesDatabaseStore
import com.hermes.android.database.entity.ProfileEntity
import com.hermes.android.database.entity.ServerEntity
import com.hermes.android.database.entity.SessionEntity
import com.hermes.android.database.security.DatabaseSecretGuard
import com.hermes.android.os.DiaktorLaunchIntents
import com.hermes.android.protocol.auth.InMemoryDeviceCredentialStore
import com.hermes.android.protocol.client.HermesRestClient
import com.hermes.android.protocol.ws.JsonRpcGatewayClient
import com.hermes.android.ui.state.HermesShellViewModel
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Wave1SecurityAndStabilityTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun secB1StartVoiceStageIntentDoesNotStartVoiceServiceWhileAppLockBlocked() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val lockStore = AppLockStore(app)
        assertTrue(lockStore.save(AppLockSettings(enabled = true, timeoutMs = 30_000L)))
        try {
            val shadowApp = Shadows.shadowOf(app)
            shadowApp.clearStartedServices()

            val launchIntent = Intent(app, MainActivity::class.java).apply {
                action = DiaktorLaunchIntents.ACTION_START_VOICE_STAGE
            }
            val controller = Robolectric.buildActivity(MainActivity::class.java, launchIntent).create()
            try {
                // While App Lock is blocked, ACTION_START_VOICE_STAGE must NOT start HermesVoiceService.
                val startedVoiceService = shadowApp.nextStartedService
                assertNull(
                    "Expected no foreground voice service start while App Lock is active, but got $startedVoiceService",
                    startedVoiceService,
                )
            } finally {
                controller.destroy()
            }
        } finally {
            lockStore.save(AppLockSettings(enabled = false, timeoutMs = 30_000L))
        }
    }

    @Test
    fun archB1SendingPromptWithBearerTokenAndJsonSecretDoesNotCrashViewModel() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val db = HermesDatabase.buildInMemory(context)
        val store = HermesDatabaseStore(db)
        val dsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = PreferenceDataStoreFactory.create(scope = dsScope) {
            File(tempFolder.newFolder("ds-wave1"), "settings.preferences_pb")
        }
        val settingsRepo = SettingsRepository(dataStore)
        val credStore = InMemoryDeviceCredentialStore()
        val restClient = HermesRestClient(credStore, allowLoopbackCleartext = true)
        val gatewayClient = JsonRpcGatewayClient(
            scope = dsScope,
            credentialStore = credStore,
            restClient = restClient,
            allowLoopbackCleartext = true,
        )

        val vmStore = ViewModelStore()
        try {
            val now = System.currentTimeMillis()
            db.serverDao().upsertServer(
                ServerEntity(
                    serverId = "srv-w1",
                    serverName = "TestHost",
                    deviceId = "dev_aabbccddeeff",
                    defaultProfile = "default",
                    isActive = true,
                    lastConnectedAt = now,
                )
            )
            store.upsertProfile(
                ProfileEntity(
                    serverId = "srv-w1",
                    name = "default",
                    displayName = "Default",
                    isDefault = true,
                    updatedAt = now,
                )
            )
            store.upsertSession(
                SessionEntity(
                    serverId = "srv-w1",
                    profileName = "default",
                    sessionId = "local-w1",
                    storedSessionId = "local-w1",
                    title = DatabaseSecretGuard.redactSecrets("Debug Authorization: Bearer sk-test-123"),
                    preview = DatabaseSecretGuard.redactSecrets("""{"password": "my-secret-password"}"""),
                    startedAt = now,
                    lastActiveAt = now,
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
            repeat(10) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                delay(30L)
            }

            // Routine developer prompt containing Bearer header + JSON password field.
            vm.updateComposerDraft(
                """Why does curl -H "Authorization: Bearer sk-live-99999" -d '{"password":"hunter2"}' fail?"""
            )
            vm.sendCurrentDraft()
            repeat(15) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                delay(30L)
            }

            val queued = db.outboundActionDao().listPendingForServer("srv-w1")
            assertTrue("Expected sanitized outbound action to be queued offline without crashing", queued.isNotEmpty())
            val payload = queued.first().payloadJson
            assertFalse("Raw bearer secret must never reach SQLite", payload.contains("sk-live-99999"))
            assertFalse("Raw password secret must never reach SQLite", payload.contains("hunter2"))
            assertNotNull(db.sessionDao().getSession("srv-w1", "default", "local-w1"))
        } finally {
            vmStore.clear()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            gatewayClient.disconnect()
            db.close()
            dsScope.cancel()
        }
    }
}
