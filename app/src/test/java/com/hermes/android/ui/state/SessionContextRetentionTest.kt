package com.hermes.android.ui.state

import android.app.Application
import android.os.Looper
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.hermes.android.data.repository.GatewaySessionCoordinator
import com.hermes.android.data.repository.SettingsRepository
import com.hermes.android.database.HermesDatabase
import com.hermes.android.database.HermesDatabaseStore
import com.hermes.android.database.entity.PendingServerRequestEntity
import com.hermes.android.database.entity.ProfileEntity
import com.hermes.android.database.entity.ServerEntity
import com.hermes.android.database.entity.SessionEntity
import com.hermes.android.protocol.auth.InMemoryDeviceCredentialStore
import com.hermes.android.protocol.client.HermesRestClient
import com.hermes.android.protocol.model.ServerRequestPayload
import com.hermes.android.protocol.ws.JsonRpcGatewayClient
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SessionContextRetentionTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun switchingBetweenSessionsRetainsContextWindowPerSession() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = HermesDatabase.buildInMemory(app)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dsFile = File(tempFolder.newFolder("ds"), "settings.preferences_pb")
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

            val serverId = "srv-ctx-1"
            db.serverDao().upsertServer(
                ServerEntity(
                    serverId = serverId,
                    serverName = "homelab",
                    deviceId = "dev-1",
                    isActive = true,
                )
            )
            store.upsertProfile(
                ProfileEntity(
                    serverId = serverId,
                    name = "default",
                    displayName = "Default",
                    isDefault = true,
                )
            )
            val now = System.currentTimeMillis()
            store.upsertSession(
                SessionEntity(
                    serverId = serverId,
                    profileName = "default",
                    sessionId = "sess-A",
                    storedSessionId = "sess-A",
                    title = "Chat A",
                    messageCount = 4,
                    startedAt = now - 20_000L,
                    lastActiveAt = now - 10_000L,
                )
            )
            store.upsertSession(
                SessionEntity(
                    serverId = serverId,
                    profileName = "default",
                    sessionId = "sess-B",
                    storedSessionId = "sess-B",
                    title = "Chat B",
                    messageCount = 2,
                    startedAt = now - 5_000L,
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

            // Wait for Room + Main looper observers to load activeServer & sessions
            repeat(50) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                if (vm.uiState.value.activeServer != null && vm.uiState.value.sessions.size == 2) return@repeat
                delay(20L)
            }
            assertNotNull("Expected activeServer to load before switching sessions", vm.uiState.value.activeServer)
            assertEquals(
                "App must launch directly onto the Voice-First Home screen",
                WorkspaceDestination.HOME,
                vm.uiState.value.activeWorkspaceDestination,
            )

            // 1. Select Chat A and apply live usage
            vm.selectSession("sess-A")
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            vm.applyUsageObject(
                buildJsonObject {
                    put("context_used", 42_500L)
                    put("context_max", 200_000L)
                    put("input_tokens", 85_000L)
                    put("output_tokens", 12_000L)
                },
                targetSessionId = "sess-A",
            )
            assertEquals(42_500L, vm.uiState.value.contextUsedTokens)
            assertEquals(200_000L, vm.uiState.value.contextMaxTokens)

            // 2. Switch to Chat B -> starts at 0 until Chat B reports its own usage
            vm.selectSession("sess-B")
            assertEquals("sess-B", vm.uiState.value.activeSessionId)
            assertEquals(0L, vm.uiState.value.contextUsedTokens)
            vm.applyUsageObject(
                buildJsonObject {
                    put("context_used", 12_800L)
                    put("context_max", 200_000L)
                },
                targetSessionId = "sess-B",
            )
            assertEquals(12_800L, vm.uiState.value.contextUsedTokens)

            // 3. Background usage update for Chat A must NOT clobber Chat B's displayed context
            vm.applyUsageObject(
                buildJsonObject {
                    put("context_used", 48_900L)
                    put("context_max", 200_000L)
                },
                targetSessionId = "sess-A",
            )
            assertEquals(12_800L, vm.uiState.value.contextUsedTokens)

            // 4. Switch back to Chat A -> immediately restores 48_900 (NOT 0!)
            vm.selectSession("sess-A")
            assertEquals("sess-A", vm.uiState.value.activeSessionId)
            assertEquals(48_900L, vm.uiState.value.contextUsedTokens)
            assertEquals(48_900L, vm.uiState.value.sessionUsage.contextUsedTokens)

            // 5. Open a brand-new blank chat -> 0, then switch to Chat B -> immediately restores 12_800
            vm.createNewChat()
            assertEquals(0L, vm.uiState.value.contextUsedTokens)
            vm.selectSession("sess-B")
            assertEquals(12_800L, vm.uiState.value.contextUsedTokens)
            assertEquals(12_800L, vm.uiState.value.sessionUsage.contextUsedTokens)
        } finally {
            vmStore.clear()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            delay(50L)
            scope.cancel()
            db.close()
        }
    }

    @Test
    fun clearedViewModelUnregistersServerRequestHandlerSoNewVmReceivesApprovals() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = HermesDatabase.buildInMemory(app)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dsFile = File(tempFolder.newFolder("ds-p0"), "settings.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(scope = scope) { dsFile }

        val vmStore1 = ViewModelStore()
        val vmStore2 = ViewModelStore()
        val restClient = HermesRestClient(InMemoryDeviceCredentialStore())
        try {
            val store = HermesDatabaseStore(db)
            val credStore = InMemoryDeviceCredentialStore()
            val gatewayClient = JsonRpcGatewayClient(
                scope = scope,
                credentialStore = credStore,
                restClient = restClient,
                appVersion = "2.2",
            )
            val settingsRepo = SettingsRepository(dataStore)
            val serverId = "srv-p0-1"
            db.serverDao().upsertServer(
                ServerEntity(
                    serverId = serverId,
                    serverName = "homelab",
                    deviceId = "dev-1",
                    isActive = true,
                )
            )
            store.upsertProfile(
                ProfileEntity(
                    serverId = serverId,
                    name = "default",
                    displayName = "Default",
                    isDefault = true,
                )
            )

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
            assertEquals(1, gatewayClient.registeredServerRequestHandlerCount())

            // Simulate user backing out of MainActivity (VM1 cleared, process stays alive).
            vmStore1.clear()
            assertEquals(0, gatewayClient.registeredServerRequestHandlerCount())

            // Reopen Activity -> VM2 registers its own live handler.
            val vm2 = createVm(vmStore2)
            assertEquals(1, gatewayClient.registeredServerRequestHandlerCount())
            repeat(50) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                if (vm2.uiState.value.activeServer != null) return@repeat
                delay(20L)
            }
            assertNotNull(vm2.uiState.value.activeServer)

            val handled = gatewayClient.dispatchServerRequestForTesting(
                id = "req-approval-1",
                method = "approval.request",
                payload = ServerRequestPayload.Approval(
                    sessionId = "sess-live",
                    requestId = "req-approval-1",
                    command = "rm -rf /tmp/test",
                    description = "Approve test command",
                ),
            )
            assertEquals(true, handled)

            repeat(50) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                if (vm2.uiState.value.pendingLaneARequests.any { it.requestId == "req-approval-1" }) return@repeat
                delay(20L)
            }
            assertEquals(
                "Live VM2 must receive approval after VM1 was cleared (P0-1)",
                1,
                vm2.uiState.value.pendingLaneARequests.count { it.requestId == "req-approval-1" },
            )
            // Keep vm1 referenced cleanly to silence unused warnings
            assertNotNull(vm1)
        } finally {
            vmStore1.clear()
            vmStore2.clear()
            restClient.close()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            delay(50L)
            scope.cancel()
            db.close()
        }
    }

    @Test
    fun laneBSecretPromptsQueueFifoWithoutDroppingConcurrentRequests() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = HermesDatabase.buildInMemory(app)
        try {
            val store = HermesDatabaseStore(db)
            val coordinator = GatewaySessionCoordinator(store)

            coordinator.onServerRequest(
                serverId = "srv-lb",
                profileName = "default",
                requestId = "secret-1",
                payload = ServerRequestPayload.Sudo(
                    sessionId = "sess-1",
                    command = "apt update",
                ),
            )
            coordinator.onServerRequest(
                serverId = "srv-lb",
                profileName = "default",
                requestId = "secret-2",
                payload = ServerRequestPayload.Secret(
                    sessionId = "sess-1",
                    envVar = "OPENAI_API_KEY",
                    prompt = "API key for secret #2",
                ),
            )

            assertEquals("secret-1", coordinator.activeLaneBPrompt.value?.requestId)

            coordinator.clearVolatileLaneBPrompt("secret-1")
            assertEquals("secret-2", coordinator.activeLaneBPrompt.value?.requestId)

            coordinator.clearVolatileLaneBPrompt("secret-2")
            assertEquals(null, coordinator.activeLaneBPrompt.value)
        } finally {
            db.close()
        }
    }

    @Test
    fun offlineApprovalResponseDoesNotMarkRequestSubmittedAndShowsBanner() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = HermesDatabase.buildInMemory(app)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dsFile = File(tempFolder.newFolder("ds-appr"), "settings.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(scope = scope) { dsFile }
        val vmStore = ViewModelStore()
        val credStore = InMemoryDeviceCredentialStore()
        val restClient = HermesRestClient(credStore)
        try {
            val store = HermesDatabaseStore(db)
            val gatewayClient = JsonRpcGatewayClient(
                scope = scope,
                credentialStore = credStore,
                restClient = restClient,
                appVersion = "2.2",
            )
            val settingsRepo = SettingsRepository(dataStore)
            val serverId = "srv-appr-1"
            db.serverDao().upsertServer(
                ServerEntity(
                    serverId = serverId,
                    serverName = "homelab",
                    deviceId = "dev-1",
                    isActive = true,
                )
            )
            store.upsertProfile(
                ProfileEntity(
                    serverId = serverId,
                    name = "default",
                    displayName = "Default",
                    isDefault = true,
                )
            )
            store.upsertSession(
                SessionEntity(
                    serverId = serverId,
                    profileName = "default",
                    sessionId = "sess-appr",
                    storedSessionId = "sess-appr",
                    startedAt = 1_000L,
                    lastActiveAt = 1_000L,
                )
            )
            store.upsertPendingServerRequest(
                PendingServerRequestEntity(
                    serverId = serverId,
                    requestId = "req-offline-1",
                    profileName = "default",
                    sessionId = "sess-appr",
                    kind = "approval",
                    method = "approval.request",
                    payloadJson = """{"prompt_id":"req-offline-1","command":"ls"}""",
                    status = "pending",
                    createdAt = 1_000L,
                    updatedAt = 1_000L,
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

            repeat(50) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                if (vm.uiState.value.pendingLaneARequests.any { it.requestId == "req-offline-1" }) return@repeat
                delay(20L)
            }
            assertEquals(1, vm.uiState.value.pendingLaneARequests.size)

            // Responding while gateway is disconnected must NOT falsely mark request as submitted!
            vm.respondToLaneAApproval("req-offline-1", "allow_once")
            repeat(40) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                if (vm.uiState.value.chatActionBanner != null) return@repeat
                delay(20L)
            }

            assertNotNull("Expected failure banner when approval cannot be delivered", vm.uiState.value.chatActionBanner)
            val row = db.pendingRequestDao().getRequest(serverId, "req-offline-1")
            assertEquals("pending", row?.status)
        } finally {
            vmStore.clear()
            restClient.close()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            delay(50L)
            scope.cancel()
            db.close()
        }
    }
}
