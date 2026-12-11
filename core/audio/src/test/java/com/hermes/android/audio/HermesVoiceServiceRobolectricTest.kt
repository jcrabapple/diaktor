package com.hermes.android.audio

import android.app.Notification
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import com.hermes.android.audio.bridge.HermesVoiceBridge
import com.hermes.android.audio.bridge.HermesVoiceGatewayAdapter
import com.hermes.android.audio.bridge.VoiceBridgeSessionTarget
import com.hermes.android.audio.pcm.AudioCaptureSource
import com.hermes.android.audio.pcm.AudioPlaybackSink
import com.hermes.android.audio.pcm.BargeInFlushMetrics
import com.hermes.android.audio.routing.AndroidAudioRouteController
import com.hermes.android.audio.routing.AudioRouteController
import com.hermes.android.audio.routing.AudioRouteOption
import com.hermes.android.audio.routing.AudioRouteType
import com.hermes.android.audio.service.HermesVoiceService
import com.hermes.android.audio.service.VoiceNotificationFactory
import com.hermes.android.audio.service.VoiceServiceRuntimeRegistry
import com.hermes.android.audio.service.VoiceTelecomBridge
import com.hermes.android.audio.service.VoiceTelecomHandle
import com.hermes.android.audio.socket.GeminiLiveCloseSignal
import com.hermes.android.audio.socket.GeminiLiveSocket
import com.hermes.android.audio.socket.GeminiLiveTokenProvider
import com.hermes.android.audio.socket.GeminiLiveTransportSession
import com.hermes.android.audio.socket.GeminiLiveWebSocketTransport
import com.hermes.android.protocol.model.ApprovalPendingResult
import com.hermes.android.protocol.model.GatewayEvent
import com.hermes.android.protocol.model.GeminiLiveTokenResponse
import com.hermes.android.protocol.model.PromptSubmitParams
import com.hermes.android.protocol.model.PromptSubmitResult
import com.hermes.android.protocol.model.SessionInterruptResult
import com.hermes.android.protocol.model.SessionStatusResult
import com.hermes.android.protocol.model.SubagentListResult
import com.hermes.android.protocol.model.VoiceTranscriptAppendParams
import com.hermes.android.protocol.model.VoiceTranscriptAppendResult
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class HermesVoiceServiceRobolectricTest {

    @After
    fun tearDown() {
        VoiceServiceRuntimeRegistry.reset()
    }

    @Test
    fun callStyleNotificationContainsOngoingCallCategoryAndActions() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val notification = VoiceNotificationFactory.buildOngoingCallNotification(
            context = context,
            displayName = "Hermes Work",
            statusText = "Listening",
            isMuted = false,
            privacyCurtainActive = false,
        )

        assertEquals(NotificationCompat.CATEGORY_CALL, notification.category)
        assertTrue((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0)
        assertEquals("Hermes Work", notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
        assertEquals("Listening", notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())
        // CallStyle adds Hang Up + our Mute action.
        assertNotNull(notification.actions)
        assertTrue(notification.actions.isNotEmpty())
    }

    @Test
    fun voiceServiceAcquiresLocksStartsTelecomHandlesPrivacyCurtainAndReleasesOnStop() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val telecomStarted = AtomicBoolean(false)
        val telecomDisconnected = AtomicBoolean(false)
        val sentFrames = CopyOnWriteArrayList<String>()
        val fakeCapture = ServiceFakeCapture()

        val fakeTransportSession = object : GeminiLiveTransportSession {
            override val inboundFrames: Channel<String> = Channel(capacity = 32)
            override val closeSignal: CompletableDeferred<GeminiLiveCloseSignal> = CompletableDeferred()
            override fun sendText(text: String): Boolean {
                sentFrames.add(text)
                if (text.contains("\"setup\"")) {
                    inboundFrames.trySend("{\"setupComplete\":{}}")
                }
                return true
            }
            override fun close(code: Int, reason: String) {
                inboundFrames.close()
                closeSignal.complete(GeminiLiveCloseSignal.RemoteClosed(code, reason))
            }
        }

        val socket = GeminiLiveSocket(
            scope = scope,
            tokenProvider = GeminiLiveTokenProvider { _, _ ->
                GeminiLiveTokenResponse(
                    ok = true,
                    token = "auth_tokens/service_test_tok",
                    wsUrl = "wss://generativelanguage.googleapis.com/ws/BidiGenerateContentConstrained",
                    model = "models/gemini-2.5-flash-native-audio-latest",
                    voice = "Aoede",
                    expiresAt = Instant.now().plusSeconds(1800).toString(),
                    newSessionExpiresAt = Instant.now().plusSeconds(120).toString(),
                )
            },
            transport = GeminiLiveWebSocketTransport { _, tokenChars, _ ->
                tokenChars.fill('\u0000')
                fakeTransportSession
            },
        )

        val controller = VoiceSessionController(
            scope = scope,
            socket = socket,
            capture = fakeCapture,
            playback = ServiceFakePlayback(),
            routeController = ServiceFakeRoute(),
            bridge = HermesVoiceBridge(
                gateway = ServiceNoOpGateway(),
                targetProvider = { VoiceBridgeSessionTarget("sess-svc") },
            ),
        )

        val powerLockAcquireCount = java.util.concurrent.atomic.AtomicInteger(0)
        val powerLockReleaseCount = java.util.concurrent.atomic.AtomicInteger(0)
        VoiceServiceRuntimeRegistry.controller = controller
        VoiceServiceRuntimeRegistry.powerLockFactory = { ctx ->
            val realHandle = com.hermes.android.audio.service.AndroidVoicePowerLockHandle(ctx)
            object : com.hermes.android.audio.service.VoicePowerLockHandle {
                private val active = AtomicBoolean(false)
                override val isWakeLockHeld: Boolean get() = realHandle.isWakeLockHeld
                override val isWifiLockHeld: Boolean get() = active.get()
                override fun acquire() {
                    realHandle.acquire()
                    active.set(true)
                    powerLockAcquireCount.incrementAndGet()
                }
                override fun release() {
                    realHandle.release()
                    active.set(false)
                    powerLockReleaseCount.incrementAndGet()
                }
            }
        }
        VoiceServiceRuntimeRegistry.telecomBridgeFactory = {
            VoiceTelecomBridge { _, _, _, _ ->
                telecomStarted.set(true)
                object : VoiceTelecomHandle {
                    override val isActive: Boolean get() = !telecomDisconnected.get()
                    override suspend fun disconnect() {
                        telecomDisconnected.set(true)
                    }
                }
            }
        }

        val serviceController = Robolectric.buildService(HermesVoiceService::class.java).create()
        val service = serviceController.get()

        try {
            val startIntent = Intent(service, HermesVoiceService::class.java).apply {
                action = HermesVoiceService.ACTION_START_VOICE
                putExtra(HermesVoiceService.EXTRA_DISPLAY_NAME, "Hermes Live")
                putExtra(HermesVoiceService.EXTRA_SESSION_ID, "sess-svc")
            }
            service.onStartCommand(startIntent, 0, 1)

            assertTrue(service.isForegroundRunning.value)
            assertTrue("PARTIAL_WAKE_LOCK must be held while active", service.isWakeLockHeld())
            assertTrue("WifiLock must be held while active", service.isWifiLockHeld())
            assertTrue("CoreTelecom call must be started", telecomStarted.get())

            val shadowService = Shadows.shadowOf(service)
            val fgNotif = shadowService.lastForegroundNotification
            assertNotNull("Foreground CallStyle notification must be posted", fgNotif)
            assertEquals(NotificationCompat.CATEGORY_CALL, fgNotif.category)

            withTimeout(5_000) {
                controller.state.first { it.phase == VoicePhase.LISTENING }
            }

            // Trigger Privacy Curtain via service intent.
            service.onStartCommand(
                Intent(service, HermesVoiceService::class.java).setAction(HermesVoiceService.ACTION_ENTER_PRIVACY_CURTAIN),
                0,
                2,
            )
            assertTrue(fakeCapture.isMuted)
            assertTrue(controller.state.value.privacyCurtainActive)
            assertTrue(
                "Service Privacy Curtain intent must emit audioStreamEnd: true",
                sentFrames.any { it.contains("\"audioStreamEnd\":true") },
            )

            // Exit Privacy Curtain -> mic restores.
            service.onStartCommand(
                Intent(service, HermesVoiceService::class.java).setAction(HermesVoiceService.ACTION_EXIT_PRIVACY_CURTAIN),
                0,
                3,
            )
            assertFalse(fakeCapture.isMuted)
            assertFalse(controller.state.value.privacyCurtainActive)

            // Stop service -> locks released & foreground stopped.
            service.onStartCommand(
                Intent(service, HermesVoiceService::class.java).setAction(HermesVoiceService.ACTION_STOP_VOICE),
                0,
                4,
            )
            assertFalse(service.isForegroundRunning.value)
            assertFalse("PARTIAL_WAKE_LOCK must be released on stop", service.isWakeLockHeld())
            assertFalse("WifiLock must be released on stop", service.isWifiLockHeld())
        } finally {
            serviceController.destroy()
            scope.cancel()
        }
    }

    @Test
    fun audioRouteControllerPrioritizesBleOverScoOverWiredOverSpeaker() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val controller = AndroidAudioRouteController(context)
        val routes = listOf(
            AudioRouteOption("1", "Earpiece", AudioRouteType.EARPIECE),
            AudioRouteOption("2", "Speaker", AudioRouteType.SPEAKER),
            AudioRouteOption("3", "BT SCO", AudioRouteType.BLUETOOTH_SCO),
            AudioRouteOption("4", "Pixel Buds LE", AudioRouteType.BLE_HEADSET),
        )
        assertEquals("4", controller.pickPreferredRoute(routes)?.id)
        assertEquals("3", controller.pickPreferredRoute(routes.filter { it.type != AudioRouteType.BLE_HEADSET })?.id)
    }

    @Test
    fun nullTelecomBridgeFactorySkipsCoreTelecomOnWearOsWhileKeepingDefaultForPhone() = runBlocking {
        assertNotNull(
            "Default telecomBridgeFactory must remain non-null for :app phone calls",
            VoiceServiceRuntimeRegistry.telecomBridgeFactory,
        )

        val extenderStatuses = CopyOnWriteArrayList<String>()
        VoiceServiceRuntimeRegistry.telecomBridgeFactory = null
        VoiceServiceRuntimeRegistry.notificationExtender = { _, _, _, status ->
            extenderStatuses.add(status)
        }

        val serviceController = Robolectric.buildService(HermesVoiceService::class.java).create()
        val service = serviceController.get()
        try {
            val startIntent = Intent(service, HermesVoiceService::class.java).apply {
                action = HermesVoiceService.ACTION_START_VOICE
                putExtra(HermesVoiceService.EXTRA_DISPLAY_NAME, "Diaktor Watch")
                putExtra(HermesVoiceService.EXTRA_SESSION_ID, "watch-sess")
            }
            service.onStartCommand(startIntent, 0, 1)

            assertTrue(service.isForegroundRunning.value)
            assertFalse(
                "REDCHECK-W2 (D9): telecomBridgeFactory = null must skip CoreTelecomBridge completely",
                service.hasTelecomHandle(),
            )
            assertTrue("Notification extender hook must run for Wear OngoingActivity", extenderStatuses.isNotEmpty())

            service.onStartCommand(
                Intent(service, HermesVoiceService::class.java).setAction(HermesVoiceService.ACTION_STOP_VOICE),
                0,
                2,
            )
            assertFalse(service.isForegroundRunning.value)
        } finally {
            serviceController.destroy()
        }
    }

    private class ServiceFakeCapture : AudioCaptureSource {
        private val mutedFlag = AtomicBoolean(false)
        private val runningFlag = AtomicBoolean(false)
        override val isMuted: Boolean get() = mutedFlag.get()
        override val isRunning: Boolean get() = runningFlag.get()
        override fun setMuted(muted: Boolean) { mutedFlag.set(muted) }
        override fun start(scope: CoroutineScope, onPcmFrame: (ByteArray, Float) -> Unit) { runningFlag.set(true) }
        override fun stop() { runningFlag.set(false) }
    }

    private class ServiceFakePlayback : AudioPlaybackSink {
        override val currentGeneration: Long = 1L
        override fun start() = Unit
        override fun enqueueBase64Pcm(base64Pcm24k: String, expectedGeneration: Long, onRms: ((Float) -> Unit)?): Boolean = true
        override fun writePcm(pcm24kBytes: ByteArray, expectedGeneration: Long, onRms: ((Float) -> Unit)?): Boolean = true
        override fun flushBargeIn(): BargeInFlushMetrics = BargeInFlushMetrics(2L, 1000L)
        override fun stop() = Unit
    }

    private class ServiceFakeRoute : AudioRouteController {
        private val speaker = AudioRouteOption("speaker", "Speaker", AudioRouteType.SPEAKER, true)
        override val availableRoutes: StateFlow<List<AudioRouteOption>> = MutableStateFlow(listOf(speaker))
        override val activeRoute: StateFlow<AudioRouteOption> = MutableStateFlow(speaker)
        override fun activateCommunicationMode() = Unit
        override fun refreshRoutes() = Unit
        override fun selectRoute(routeId: String): Boolean = true
        override fun release() = Unit
    }

    private class ServiceNoOpGateway : HermesVoiceGatewayAdapter {
        override val events: Flow<GatewayEvent> = MutableSharedFlow()
        override suspend fun submitPrompt(params: PromptSubmitParams): PromptSubmitResult =
            PromptSubmitResult.VoiceStopped(true)
        override suspend fun appendVoiceTranscript(params: VoiceTranscriptAppendParams): VoiceTranscriptAppendResult =
            VoiceTranscriptAppendResult(params.sessionId, params.clientTurnId, 1L, false, 1)
        override suspend fun sessionStatus(sessionId: String, profile: String?): SessionStatusResult =
            SessionStatusResult("ok")
        override suspend fun interruptSession(sessionId: String, profile: String?): SessionInterruptResult =
            SessionInterruptResult("interrupted", true)
        override suspend fun listSubagents(sessionId: String, profile: String?): SubagentListResult =
            SubagentListResult()
        override suspend fun listPendingApprovals(sessionId: String, profile: String?): ApprovalPendingResult =
            ApprovalPendingResult()
    }
}
