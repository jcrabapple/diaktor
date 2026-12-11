package com.hermes.android.wear

import android.content.Context
import android.content.Intent
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.hermes.android.audio.VoicePhase
import com.hermes.android.audio.VoiceSessionController
import com.hermes.android.audio.bridge.HermesVoiceBridge
import com.hermes.android.audio.bridge.JsonRpcGatewayVoiceAdapter
import com.hermes.android.audio.bridge.VoiceBridgeSessionTarget
import com.hermes.android.audio.chained.AndroidStreamingMediaPcmPlayer
import com.hermes.android.audio.chained.ChainedVoiceTurnRunner
import com.hermes.android.audio.chained.JsonRpcChainedVoiceGatewayAdapter
import com.hermes.android.audio.pcm.AudioCaptureSource
import com.hermes.android.audio.routing.AudioRouteController
import com.hermes.android.audio.routing.AudioRouteOption
import com.hermes.android.audio.routing.AudioRouteType
import com.hermes.android.audio.service.HermesVoiceService
import com.hermes.android.audio.service.VoiceServiceRuntimeRegistry
import com.hermes.android.protocol.auth.DeviceCredential
import com.hermes.android.protocol.client.HermesRestClient
import com.hermes.android.protocol.model.EndpointDescriptor
import com.hermes.android.protocol.model.EndpointKind
import com.hermes.android.protocol.ws.JsonRpcGatewayClient
import com.hermes.android.security.AndroidKeystoreTokenStore
import com.hermes.android.security.SecretKeyProvider
import com.hermes.android.security.ServerTransportAuthStore
import com.hermes.android.wear.data.PairedWatchHost
import com.hermes.android.wear.data.WearHandoffReceiver
import com.hermes.android.wear.data.WearPreferencesStore
import com.hermes.android.wear.data.WearVoiceProfile
import com.hermes.android.wear.ui.WearVoiceViewModel
import com.hermes.android.wear.voice.DisabledWearGeminiLive
import com.hermes.android.wear.voice.NoOpAudioPlaybackSink
import com.hermes.android.wear.voice.WearApprovalCoordinator
import com.hermes.android.wear.voice.WearAudioRouteBadge
import com.hermes.android.wear.voice.WearChainedVoiceBackend
import com.hermes.android.wear.voice.WearVoicePowerLockHandle
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * `REDCHECK-W2`: Verifies `:wear` runs strictly in chained-only voice mode (`chainedMode == true`),
 * NEVER requests `/api/audio/gemini-live/token`, fails closed via [DisabledWearGeminiLive] if
 * `preferChainedDirectly` is ever disabled, configures `HermesVoiceService` with
 * `telecomBridgeFactory = null` + 15-minute `WearVoicePowerLockHandle`, and auto-stops after idle
 * listening timeout.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WearChainedVoiceAndServiceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @After
    fun tearDown() {
        VoiceServiceRuntimeRegistry.reset()
        Dispatchers.resetMain()
    }

    @Test
    fun `REDCHECK-W2 wear starts chained-only voice session with zero Gemini Live calls, null Telecom, and idle auto-stop`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val mockServer = MockWebServer()
        val requestPaths = CopyOnWriteArrayList<String>()
        mockServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                requestPaths.add(path)
                return when {
                    path.startsWith("/api/audio/tts-lease") || path.startsWith("/api/audio/stt-lease") ->
                        MockResponse().setResponseCode(200).setBody("""{"ok":true,"active":true}""")
                    path.startsWith("/api/auth/ws-ticket") ->
                        MockResponse().setResponseCode(200).setBody("""{"ticket":"wstick_test_123","ttl_seconds":30}""")
                    else ->
                        MockResponse().setResponseCode(404).setBody("""{"error":"not_found"}""")
                }
            }
        }
        mockServer.start()

        val serviceController = Robolectric.buildService(HermesVoiceService::class.java).create()
        val service = serviceController.get()

        try {
            val aesKey: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
            val keyProvider = object : SecretKeyProvider {
                override fun getOrCreateSecretKey(): SecretKey = aesKey
            }
            val credStore = AndroidKeystoreTokenStore(
                PreferenceDataStoreFactory.create(scope = scope) {
                    File(tempFolder.newFolder("cred"), "cred.preferences_pb")
                },
                keyProvider,
            )
            val transportStore = ServerTransportAuthStore(
                PreferenceDataStoreFactory.create(scope = scope) {
                    File(tempFolder.newFolder("trans"), "trans.preferences_pb")
                },
                keyProvider,
            )
            val prefsStore = WearPreferencesStore(
                PreferenceDataStoreFactory.create(scope = scope) {
                    File(tempFolder.newFolder("prefs"), "wear.preferences_pb")
                }
            )

            val baseUrl = mockServer.url("/").toString().trimEnd('/')
            val endpoint = EndpointDescriptor(url = baseUrl, kind = EndpointKind.LAN)
            credStore.saveCredential(
                DeviceCredential(
                    serverId = "srv_watch_1",
                    deviceId = "dev_watch_1",
                    bearerToken = "hm_dev_112233445566_watch_test_secret",
                    profileScope = "host",
                    defaultProfile = "voice",
                )
            )
            prefsStore.savePairedHost(
                PairedWatchHost(
                    serverId = "srv_watch_1",
                    serverName = "Watch Test Host",
                    deviceId = "dev_watch_1",
                    profileScope = "host",
                    defaultProfile = "voice",
                    endpoints = listOf(endpoint),
                    allowInsecureLan = true,
                ),
                initialProfile = WearVoiceProfile.VOICE,
            )

            val restClient = HermesRestClient(credentialStore = credStore, allowLoopbackCleartext = true)
            val gatewayClient = JsonRpcGatewayClient(
                scope = scope,
                credentialStore = credStore,
                restClient = restClient,
                allowLoopbackCleartext = true,
            )
            val turnRunner = ChainedVoiceTurnRunner(
                scope = scope,
                gateway = JsonRpcChainedVoiceGatewayAdapter(gatewayClient),
                sessionTitle = "Watch Voice",
                submissionIdPrefix = "watch",
            )
            val geminiAttempts = AtomicInteger(0)
            val fakeCapture = FakeWatchCapture()
            val fakeRoute = FakeWatchRouteController()

            val backend = WearChainedVoiceBackend(
                restClient = restClient,
                gatewayClient = gatewayClient,
                turnRunner = turnRunner,
                streamingPcmPlayer = AndroidStreamingMediaPcmPlayer(),
                snapshotProvider = { prefsStore.getSnapshot() },
            )
            val controller = VoiceSessionController(
                scope = scope,
                socket = DisabledWearGeminiLive.createSocket(scope, geminiAttempts),
                capture = fakeCapture,
                playback = NoOpAudioPlaybackSink,
                routeController = fakeRoute,
                bridge = HermesVoiceBridge(
                    gateway = JsonRpcGatewayVoiceAdapter(gatewayClient),
                    targetProvider = { VoiceBridgeSessionTarget("live", "voice") },
                ),
                chainedBackend = backend,
            ).apply {
                preferChainedDirectly = true
            }

            // Attach Wear runtime registry (verifying WearHermesApplication contract: telecomBridgeFactory = null + 15m WakeLock)
            val wearApp = context.applicationContext as WearHermesApplication
            wearApp.ensureWearVoiceRuntimeAttached()
            assertNull(
                "REDCHECK-W2: WearHermesApplication must set telecomBridgeFactory = null",
                VoiceServiceRuntimeRegistry.telecomBridgeFactory,
            )
            val lockHandle = VoiceServiceRuntimeRegistry.powerLockFactory?.invoke(context) as? WearVoicePowerLockHandle
            assertEquals(15L * 60L * 1_000L, lockHandle?.maxWakeLockMs)

            // Swap controller to our MockWebServer-wired controller for end-to-end voice session verification
            VoiceServiceRuntimeRegistry.controller = controller

            val approvalCoord = WearApprovalCoordinator(
                scope = scope,
                gatewayClient = gatewayClient,
                activeProfileProvider = { WearVoiceProfile.VOICE },
            )
            val handoffReceiver = WearHandoffReceiver(
                scope = scope,
                credentialStore = credStore,
                transportAuthStore = transportStore,
                preferencesStore = prefsStore,
                restClient = restClient,
                connectedNodesProvider = { emptySet() },
                ackSender = { _, _ -> },
            )

            val stopServiceCalls = AtomicInteger(0)
            val viewModel = WearVoiceViewModel(
                preferencesStore = prefsStore,
                credentialStore = credStore,
                transportAuthStore = transportStore,
                restClient = restClient,
                gatewayClient = gatewayClient,
                voiceSessionController = controller,
                turnRunner = turnRunner,
                approvalCoordinator = approvalCoord,
                handoffReceiver = handoffReceiver,
                routeBadgeFlow = MutableStateFlow(WearAudioRouteBadge.WATCH_SPEAKER),
                onStartForegroundVoiceService = { displayName, sessionTag ->
                    service.onStartCommand(
                        Intent(service, HermesVoiceService::class.java).apply {
                            action = HermesVoiceService.ACTION_START_VOICE
                            putExtra(HermesVoiceService.EXTRA_DISPLAY_NAME, displayName)
                            putExtra(HermesVoiceService.EXTRA_SESSION_ID, sessionTag)
                        },
                        0,
                        1,
                    )
                },
                onStopForegroundVoiceService = {
                    stopServiceCalls.incrementAndGet()
                    service.onStartCommand(
                        Intent(service, HermesVoiceService::class.java).setAction(HermesVoiceService.ACTION_STOP_VOICE),
                        0,
                        2,
                    )
                },
                idleListeningTimeoutMs = 250L,
            )

            withTimeout(3_000L) {
                viewModel.uiState.first { it.isPaired && it.activeProfile == WearVoiceProfile.VOICE }
            }

            viewModel.startVoiceSession()

            withTimeout(3_000L) {
                controller.state.first { it.phase == VoicePhase.LISTENING && it.chainedMode }
            }

            assertTrue("Service must run in foreground during active turn", service.isForegroundRunning.value)
            assertTrue("Controller must run in chainedMode", controller.state.value.chainedMode)
            assertFalse("Capture must use VOICE_RECOGNITION (useCommunication=false)", fakeCapture.lastCommunicationMode.get())
            assertFalse("AudioManager must NOT enter MODE_IN_COMMUNICATION", fakeRoute.communicationActivated.get())
            assertEquals("Zero Gemini Live attempts permitted on Wear OS", 0, geminiAttempts.get())
            assertFalse(
                "REDCHECK-W2: Zero HTTP requests may hit /api/audio/gemini-live/token",
                requestPaths.any { it.contains("gemini-live") },
            )

            // Wait for 250ms idle listening watchdog -> auto-stops foreground voice session (`D9.2`)
            withTimeout(3_000L) {
                controller.state.first { it.phase == VoicePhase.IDLE }
                service.isForegroundRunning.first { !it }
            }
            assertTrue("Idle listening watchdog must stop foreground service", stopServiceCalls.get() >= 1)
            assertFalse(service.isForegroundRunning.value)

            // Defense-in-depth check: if preferChainedDirectly were ever mutated to false, DisabledWearGeminiLive fails closed!
            controller.preferChainedDirectly = false
            try {
                controller.startSession()
                fail("Expected DisabledWearGeminiLive to fail closed with UnsupportedOperationException")
            } catch (t: Throwable) {
                val uoe = (t as? UnsupportedOperationException) ?: (t.cause as? UnsupportedOperationException)
                assertTrue(
                    "Expected UnsupportedOperationException cause, got: $t",
                    uoe != null && uoe.message.orEmpty().contains("Gemini Live is disabled on Wear OS"),
                )
            }
            assertTrue(geminiAttempts.get() >= 1)
            assertFalse(
                "Even on fail-closed mutation, zero HTTP requests may hit /api/audio/gemini-live/token",
                requestPaths.any { it.contains("gemini-live") },
            )
        } finally {
            serviceController.destroy()
            mockServer.shutdown()
            scope.cancel()
        }
    }

    private class FakeWatchCapture : AudioCaptureSource {
        private val muted = AtomicBoolean(false)
        private val running = AtomicBoolean(false)
        val lastCommunicationMode = AtomicBoolean(true)

        override val isMuted: Boolean get() = muted.get()
        override val isRunning: Boolean get() = running.get()
        override fun setMuted(muted: Boolean) { this.muted.set(muted) }
        override fun setUseCommunicationSource(useCommunication: Boolean) {
            lastCommunicationMode.set(useCommunication)
        }
        override fun start(scope: CoroutineScope, onPcmFrame: (ByteArray, Float) -> Unit) {
            running.set(true)
        }
        override fun stop() {
            running.set(false)
        }
    }

    private class FakeWatchRouteController : AudioRouteController {
        private val spk = AudioRouteOption("speaker", "Speaker", AudioRouteType.SPEAKER, true)
        val communicationActivated = AtomicBoolean(false)
        override val availableRoutes: StateFlow<List<AudioRouteOption>> = MutableStateFlow(listOf(spk))
        override val activeRoute: StateFlow<AudioRouteOption> = MutableStateFlow(spk)
        override fun activateCommunicationMode() { communicationActivated.set(true) }
        override fun refreshRoutes() = Unit
        override fun selectRoute(routeId: String): Boolean = true
        override fun release() = Unit
    }
}
