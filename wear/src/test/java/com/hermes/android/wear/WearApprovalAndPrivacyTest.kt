package com.hermes.android.wear

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.hermes.android.audio.VoicePhase
import com.hermes.android.audio.VoiceSessionController
import com.hermes.android.audio.bridge.HermesVoiceBridge
import com.hermes.android.audio.bridge.JsonRpcGatewayVoiceAdapter
import com.hermes.android.audio.bridge.VoiceBridgeSessionTarget
import com.hermes.android.audio.pcm.AudioCaptureSource
import com.hermes.android.audio.routing.AudioRouteController
import com.hermes.android.audio.routing.AudioRouteOption
import com.hermes.android.audio.routing.AudioRouteType
import com.hermes.android.protocol.HermesJson
import com.hermes.android.protocol.client.HermesRestClient
import com.hermes.android.protocol.model.JsonRpcErrorCodes
import com.hermes.android.protocol.ws.JsonRpcGatewayClient
import com.hermes.android.protocol.ws.JsonRpcRequestChannel
import com.hermes.android.security.AndroidKeystoreTokenStore
import com.hermes.android.security.SecretKeyProvider
import com.hermes.android.wear.data.WearVoiceProfile
import com.hermes.android.wear.voice.DisabledWearGeminiLive
import com.hermes.android.wear.voice.NoOpAudioPlaybackSink
import com.hermes.android.wear.voice.WearApprovalCoordinator
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * `REDCHECK-W6`: Feeds canonical wire fixtures from `fixtures/wave1/server_requests.json` through
 * [JsonRpcRequestChannel] + [WearApprovalCoordinator] + [VoiceSessionController]:
 * - Approving settles `"once"` (and NEVER `"always"`), denying settles `"deny"`.
 * - Spoken approval is strictly refused when `isDeviceLocked == true` and accepted when unlocked.
 * - Lane B secrets (`sudo`, `secret`, `vault.*`) immediately activate Privacy Curtain (muting
 *   capture) and decline with `4404` (`SESSION_NOT_SHOWN`) without echoing secret values.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WearApprovalAndPrivacyTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun loadWave1ServerRequestsFixture(): JsonObject {
        val candidates = listOf(
            File("../fixtures/wave1/server_requests.json"),
            File("fixtures/wave1/server_requests.json"),
            File("/home/jason/projects/hermes-android/fixtures/wave1/server_requests.json"),
        )
        val file = candidates.first { it.exists() }
        return HermesJson.parseToJsonElement(file.readText()).jsonObject
    }

    @Test
    fun `REDCHECK-W6 settles once and deny accurately, refuses always, gates spoken approval on lockscreen, and triggers Privacy Curtain plus 4404 on Lane B secrets`() = runBlocking {
        val fixtures = loadWave1ServerRequestsFixture()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        try {
            val aesKey: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
            val credStore = AndroidKeystoreTokenStore(
                PreferenceDataStoreFactory.create(scope = scope) {
                    File(tempFolder.newFolder("cred_w6"), "cred.preferences_pb")
                },
                object : SecretKeyProvider {
                    override fun getOrCreateSecretKey(): SecretKey = aesKey
                },
            )
            val restClient = HermesRestClient(credStore)
            val gatewayClient = JsonRpcGatewayClient(scope, credStore, restClient)
            val fakeCapture = PrivacyCaptureDouble()
            val deviceLocked = AtomicBoolean(true)

            val controller = VoiceSessionController(
                scope = scope,
                socket = DisabledWearGeminiLive.createSocket(scope),
                capture = fakeCapture,
                playback = NoOpAudioPlaybackSink,
                routeController = PrivacyRouteDouble(),
                bridge = HermesVoiceBridge(
                    gateway = JsonRpcGatewayVoiceAdapter(gatewayClient),
                    targetProvider = { VoiceBridgeSessionTarget("local-a1b2c3d4e5f60718") },
                ),
                chainedBackend = object : com.hermes.android.audio.chained.ChainedVoiceBackend {
                    override suspend fun transcribeWav(wavBytes: ByteArray): String = ""
                    override suspend fun askAgent(transcript: String, onPartialReply: (String) -> Unit): String = ""
                    override suspend fun synthesizeSpeech(text: String) = null
                },
            ).apply {
                preferChainedDirectly = true
            }
            controller.startSession()
            assertEquals(VoicePhase.LISTENING, controller.state.value.phase)
            assertFalse(fakeCapture.isMuted)

            val coordinator = WearApprovalCoordinator(
                scope = scope,
                gatewayClient = gatewayClient,
                activeProfileProvider = { WearVoiceProfile.DEFAULT },
                activeSessionIdsProvider = { setOf("local-a1b2c3d4e5f60718") },
                isDeviceLockedProvider = { deviceLocked.get() },
                onEnterPrivacyCurtain = { controller.enterPrivacyCurtain() },
            )

            val channel = JsonRpcRequestChannel(
                parentScope = scope,
                heartbeatIntervalMs = 0L,
                heartbeatDeadlineMs = 0L,
                serverRequestHandlers = listOf(coordinator),
            )

            // Handshake gateway.ready -> client.capabilities with declines_not_shown = true
            channel.handleFrame("""{"jsonrpc":"2.0","method":"event","params":{"type":"gateway.ready","session_id":"","payload":{"version":"0.23.4"}}}""")
            val cap1 = HermesJson.parseToJsonElement(channel.outboundFrames.receive()).jsonObject
            val cap1Id = cap1["id"]!!.jsonPrimitive.content
            channel.handleFrame("""{"jsonrpc":"2.0","id":"$cap1Id","result":{"server_requests":["approval","clarify","sudo","secret"],"declines_not_shown":true}}""")
            // Drain second client.capabilities identity call
            val cap2 = HermesJson.parseToJsonElement(channel.outboundFrames.receive()).jsonObject
            val cap2Id = cap2["id"]!!.jsonPrimitive.content
            channel.handleFrame("""{"jsonrpc":"2.0","id":"$cap2Id","result":{"server_requests":[]}}""")

            // 1. Feed canonical approval fixture ("once", "session", "always", "deny")
            val approvalReqJson = fixtures.getValue("approval").jsonObject.getValue("server_request").toString()
            channel.handleFrame(approvalReqJson)

            val pending1 = coordinator.pendingApproval.value
            assertNotNull("Lane A approval must populate pendingApproval", pending1)
            assertEquals("terminal", pending1!!.toolName)
            assertEquals("rm -rf ./build/tmp", pending1.commandOrSummary)

            // Spoken approval MUST be rejected while device is locked (`isDeviceLocked == true`)
            deviceLocked.set(true)
            assertFalse(
                "REDCHECK-W6: Spoken approval MUST be refused when watch lockscreen is locked",
                coordinator.tryConsumeSpokenApproval("allow once"),
            )
            assertNotNull("Pending approval must remain unsettled after locked spoken attempt", coordinator.pendingApproval.value)

            // Tap Allow -> settles "once" (never "always")
            assertTrue(coordinator.respondToActiveApproval(allow = true))
            assertNull(coordinator.pendingApproval.value)
            val allowFrame = HermesJson.parseToJsonElement(channel.outboundFrames.receive()).jsonObject
            assertEquals("srq-app000000001", allowFrame["id"]?.jsonPrimitive?.content)
            assertEquals("once", allowFrame["result"]?.jsonObject?.get("choice")?.jsonPrimitive?.content)

            // Verify resolveWatchAllowChoice NEVER chooses "always" even if "once" is omitted
            assertEquals(
                "session",
                WearApprovalCoordinator.resolveWatchAllowChoice(listOf("always", "session", "deny")),
            )
            assertEquals(
                "once",
                WearApprovalCoordinator.resolveWatchAllowChoice(listOf("always", "deny")),
            )

            // 2. Feed second approval -> unlock watch -> spoken "deny" settles "deny"
            val denyReqJson = approvalReqJson
                .replace("srq-app000000001", "srq-app000000002")
                .replace("req_cmd_01", "req_cmd_02")
            channel.handleFrame(denyReqJson)
            assertNotNull(coordinator.pendingApproval.value)
            deviceLocked.set(false)
            assertTrue(
                "Unlocked watch must consume explicit spoken 'deny'",
                coordinator.tryConsumeSpokenApproval("no deny"),
            )
            val denyFrame = HermesJson.parseToJsonElement(channel.outboundFrames.receive()).jsonObject
            assertEquals("srq-app000000002", denyFrame["id"]?.jsonPrimitive?.content)
            assertEquals("deny", denyFrame["result"]?.jsonObject?.get("choice")?.jsonPrimitive?.content)

            // 3. Feed Lane B `secret` & `sudo` fixtures -> immediate Privacy Curtain + 4404 decline, zero secret echo!
            val secretReqJson = fixtures.getValue("secret").jsonObject.getValue("server_request").toString()
            channel.handleFrame(secretReqJson)

            assertTrue(
                "REDCHECK-W6: Lane B secret request must immediately engage Privacy Curtain",
                controller.state.value.privacyCurtainActive,
            )
            assertTrue("Capture must be muted immediately on Lane B secret", fakeCapture.isMuted)
            assertEquals(VoicePhase.MUTED, controller.state.value.phase)
            assertEquals(WearApprovalCoordinator.BANNER_SECRET_REQUIRED, coordinator.deferredBannerMessage.value)

            val secretDeclineRaw = channel.outboundFrames.receive()
            val secretDeclineFrame = HermesJson.parseToJsonElement(secretDeclineRaw).jsonObject
            assertEquals("srq-sec000000001", secretDeclineFrame["id"]?.jsonPrimitive?.content)
            assertEquals(
                JsonRpcErrorCodes.SESSION_NOT_SHOWN,
                secretDeclineFrame["error"]?.jsonObject?.get("code")?.jsonPrimitive?.int,
            )
            assertFalse("Decline frame must not echo env_var or prompt details", secretDeclineRaw.contains("CLOUDFLARE_API_TOKEN"))

            // Exit Privacy Curtain, then verify `sudo` fixture behaves identically
            controller.exitPrivacyCurtain()
            assertFalse(controller.state.value.privacyCurtainActive)

            val sudoReqJson = fixtures.getValue("sudo").jsonObject.getValue("server_request").toString()
            channel.handleFrame(sudoReqJson)
            assertTrue(controller.state.value.privacyCurtainActive)
            assertTrue(fakeCapture.isMuted)
            val sudoDeclineFrame = HermesJson.parseToJsonElement(channel.outboundFrames.receive()).jsonObject
            assertEquals("srq-sud000000001", sudoDeclineFrame["id"]?.jsonPrimitive?.content)
            assertEquals(
                JsonRpcErrorCodes.SESSION_NOT_SHOWN,
                sudoDeclineFrame["error"]?.jsonObject?.get("code")?.jsonPrimitive?.int,
            )

            // 4. Feed `clarify` fixture -> deferred with 4404
            val clarifyReqJson = fixtures.getValue("clarify").jsonObject.getValue("server_request").toString()
            channel.handleFrame(clarifyReqJson)
            val clarifyDeclineFrame = HermesJson.parseToJsonElement(channel.outboundFrames.receive()).jsonObject
            assertEquals("srq-clr000000001", clarifyDeclineFrame["id"]?.jsonPrimitive?.content)
            assertEquals(
                JsonRpcErrorCodes.SESSION_NOT_SHOWN,
                clarifyDeclineFrame["error"]?.jsonObject?.get("code")?.jsonPrimitive?.int,
            )
            assertEquals(WearApprovalCoordinator.BANNER_CLARIFY_WAITING, coordinator.deferredBannerMessage.value)

            channel.close()
        } finally {
            scope.cancel()
        }
    }

    private class PrivacyCaptureDouble : AudioCaptureSource {
        private val muted = AtomicBoolean(false)
        private val running = AtomicBoolean(false)
        override val isMuted: Boolean get() = muted.get()
        override val isRunning: Boolean get() = running.get()
        override fun setMuted(muted: Boolean) { this.muted.set(muted) }
        override fun start(scope: CoroutineScope, onPcmFrame: (ByteArray, Float) -> Unit) { running.set(true) }
        override fun stop() { running.set(false) }
    }

    private class PrivacyRouteDouble : AudioRouteController {
        private val spk = AudioRouteOption("speaker", "Speaker", AudioRouteType.SPEAKER, true)
        override val availableRoutes: StateFlow<List<AudioRouteOption>> = MutableStateFlow(listOf(spk))
        override val activeRoute: StateFlow<AudioRouteOption> = MutableStateFlow(spk)
        override fun activateCommunicationMode() = Unit
        override fun refreshRoutes() = Unit
        override fun selectRoute(routeId: String): Boolean = true
        override fun release() = Unit
    }
}
