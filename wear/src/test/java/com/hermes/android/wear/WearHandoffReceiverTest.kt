package com.hermes.android.wear

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.hermes.android.audio.VoiceSessionController
import com.hermes.android.audio.bridge.HermesVoiceBridge
import com.hermes.android.audio.bridge.JsonRpcGatewayVoiceAdapter
import com.hermes.android.audio.bridge.VoiceBridgeSessionTarget
import com.hermes.android.audio.chained.ChainedVoiceTurnRunner
import com.hermes.android.audio.chained.JsonRpcChainedVoiceGatewayAdapter
import com.hermes.android.audio.pcm.AudioCaptureSource
import com.hermes.android.audio.routing.AudioRouteController
import com.hermes.android.audio.routing.AudioRouteOption
import com.hermes.android.audio.routing.AudioRouteType
import com.hermes.android.protocol.HermesJson
import com.hermes.android.protocol.client.HermesRestClient
import com.hermes.android.protocol.model.EndpointDescriptor
import com.hermes.android.protocol.model.EndpointKind
import com.hermes.android.protocol.ws.JsonRpcGatewayClient
import com.hermes.android.security.AndroidKeystoreTokenStore
import com.hermes.android.security.SecretKeyProvider
import com.hermes.android.security.ServerTransportAuthStore
import com.hermes.android.security.wear.WearHandedOffCredential
import com.hermes.android.security.wear.WearHandoffMode
import com.hermes.android.security.wear.WearPairAckPayload
import com.hermes.android.security.wear.WearPairHandoffPayload
import com.hermes.android.wear.data.HandoffReceiveOutcome
import com.hermes.android.wear.data.WearHandoffReceiver
import com.hermes.android.wear.data.WearPreferencesStore
import com.hermes.android.wear.data.WearVoiceProfile
import com.hermes.android.wear.ui.WearVoiceViewModel
import com.hermes.android.wear.voice.DisabledWearGeminiLive
import com.hermes.android.wear.voice.NoOpAudioPlaybackSink
import com.hermes.android.wear.voice.WearApprovalCoordinator
import com.hermes.android.wear.voice.WearAudioRouteBadge
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * `REDCHECK-W4` (watch receiver & unpair safety):
 * Verifies connected-node validation, 120s freshness skew, replay LRU guard, `LanSecurityPolicy`
 * enforcement, `MessageEvent.data` byte-array zeroing, overwrite consent staging, `platform = "android"`
 * on `PAIR_CODE_REDEEM`, and zero `DELETE /api/auth/devices/{id}` revocation calls when unpairing a
 * `CREDENTIAL_CLONE` watch (`ownsDistinctDeviceId == false`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WearHandoffReceiverTest {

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
        Dispatchers.resetMain()
    }

    @Test
    fun `REDCHECK-W4 rejects untrusted nodes, stale or replayed handoffs, public http, zeroes buffer, and enforces overwrite consent and safe clone unpair`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val nowMs = AtomicLong(1_796_950_000_000L)
        val mockServer = MockWebServer()
        val deleteRequests = CopyOnWriteArrayList<String>()
        val pairRequests = CopyOnWriteArrayList<String>()

        mockServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                if (request.method == "DELETE" && path.startsWith("/api/auth/devices/")) {
                    deleteRequests.add(path)
                    return MockResponse().setResponseCode(200).setBody("""{"ok":true,"revoked":true,"device_id":"dev_998877665544"}""")
                }
                if (request.method == "POST" && path == "/api/auth/pair") {
                    val body = request.body.readUtf8()
                    pairRequests.add(body)
                    val epUrl = mockServer.url("/").toString().trimEnd('/')
                    return MockResponse().setResponseCode(200).setBody(
                        """
                        {
                          "server_id": "srv_redeemed_2",
                          "server_name": "Snakepit Redeemed",
                          "device_id": "dev_998877665544",
                          "bearer_token": "hm_dev_998877665544_distinct_watch_token",
                          "default_profile": "voice",
                          "profile_scope": "host",
                          "endpoints": [{"url": "$epUrl", "kind": "lan"}]
                        }
                        """.trimIndent()
                    )
                }
                return MockResponse().setResponseCode(404).setBody("""{"error":"not_found"}""")
            }
        }
        mockServer.start()

        try {
            val aesKey: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
            val keyProvider = object : SecretKeyProvider {
                override fun getOrCreateSecretKey(): SecretKey = aesKey
            }
            val credFile = File(tempFolder.newFolder("cred"), "cred.preferences_pb")
            val credStore = AndroidKeystoreTokenStore(
                PreferenceDataStoreFactory.create(scope = scope) { credFile },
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
            val restClient = HermesRestClient(credentialStore = credStore, allowLoopbackCleartext = true)
            val sentAcks = CopyOnWriteArrayList<Pair<String, WearPairAckPayload>>()

            val receiver = WearHandoffReceiver(
                scope = scope,
                credentialStore = credStore,
                transportAuthStore = transportStore,
                preferencesStore = prefsStore,
                restClient = restClient,
                connectedNodesProvider = { setOf("phone_node_trusted") },
                ackSender = { nodeId, ack -> sentAcks.add(nodeId to ack) },
                watchDeviceNameProvider = { "Pixel Watch 5 (Wear OS)" },
                allowLoopbackCleartext = true,
                clockMs = { nowMs.get() },
            )

            val httpsEp = EndpointDescriptor("https://hermesapi.snakepit.us", EndpointKind.PUBLIC)
            val cloneToken = "hm_dev_abcdef123456_cloned_phone_bearer_secret"

            fun buildCloneBytes(
                handoffId: String = "hoff_valid_1",
                issuedAt: Long = nowMs.get(),
                serverId: String = "srv_clone_1",
                serverName: String = "Phone Host 1",
                endpoints: List<EndpointDescriptor> = listOf(httpsEp),
                allowLan: Boolean = false,
            ): ByteArray {
                val p = WearPairHandoffPayload(
                    handoffId = handoffId,
                    issuedAtEpochMs = issuedAt,
                    mode = WearHandoffMode.CREDENTIAL_CLONE,
                    serverId = serverId,
                    serverName = serverName,
                    endpoints = endpoints,
                    allowInsecureLan = allowLan,
                    credential = WearHandedOffCredential(
                        deviceId = "dev_shared_phone",
                        bearerToken = cloneToken,
                        profileScope = "host",
                        defaultProfile = "default",
                    ),
                )
                return HermesJson.encodeToString(WearPairHandoffPayload.serializer(), p)
                    .toByteArray(StandardCharsets.UTF_8)
            }

            // 1. Reject untrusted sourceNodeId AND zero input byte buffer
            val rogueBuf = buildCloneBytes(handoffId = "hoff_rogue")
            val rogueRes = receiver.onPairHandoffMessage("rogue_node_999", rogueBuf)
            assertTrue(rogueRes is HandoffReceiveOutcome.Rejected)
            assertTrue("REDCHECK-W4(b): MessageEvent.data buffer must be zeroed even on reject", rogueBuf.all { it == 0.toByte() })
            assertNull(prefsStore.getSnapshot().pairedHost)

            // 2. Reject stale timestamp (> 120_000 ms skew)
            val staleBuf = buildCloneBytes(handoffId = "hoff_stale", issuedAt = nowMs.get() - 125_000L)
            val staleRes = receiver.onPairHandoffMessage("phone_node_trusted", staleBuf)
            assertTrue(staleRes is HandoffReceiveOutcome.Rejected)
            assertTrue(staleBuf.all { it == 0.toByte() })

            // 3. Reject public cleartext http:// endpoint via LanSecurityPolicy
            val publicHttpBuf = buildCloneBytes(
                handoffId = "hoff_http_pub",
                endpoints = listOf(EndpointDescriptor("http://hermesapi.snakepit.us", EndpointKind.PUBLIC)),
                allowLan = true,
            )
            val publicHttpRes = receiver.onPairHandoffMessage("phone_node_trusted", publicHttpBuf)
            assertTrue(publicHttpRes is HandoffReceiveOutcome.Rejected)
            assertTrue(publicHttpBuf.all { it == 0.toByte() })

            // 4. Valid first-time CREDENTIAL_CLONE succeeds, zeroes buffer, stores AES-GCM token, sets ownsDistinctDeviceId = false
            val validBuf = buildCloneBytes(handoffId = "hoff_clone_ok")
            val validRes = receiver.onPairHandoffMessage("phone_node_trusted", validBuf)
            assertTrue("Valid handoff on unpaired watch must apply immediately", validRes is HandoffReceiveOutcome.Applied)
            assertTrue("REDCHECK-W4(b): MessageEvent.data buffer must be all zeros after apply", validBuf.all { it == 0.toByte() })
            val paired1 = prefsStore.getSnapshot().pairedHost
            assertNotNull(paired1)
            assertFalse("CREDENTIAL_CLONE must set ownsDistinctDeviceId = false", paired1!!.ownsDistinctDeviceId)
            assertEquals(cloneToken, credStore.getCredential("srv_clone_1")?.bearerToken)
            val rawCredDisk = credFile.readBytes().toString(StandardCharsets.ISO_8859_1)
            assertFalse("Token must be AES-GCM encrypted on disk", rawCredDisk.contains("cloned_phone_bearer_secret"))

            // 5. Reject replayed handoffId
            val replayBuf = buildCloneBytes(handoffId = "hoff_clone_ok")
            val replayRes = receiver.onPairHandoffMessage("phone_node_trusted", replayBuf)
            assertEquals(HandoffReceiveOutcome.Rejected("replayed_handoff_id"), replayRes)

            // 6. Second handoff while already paired MUST stage overwrite consent rather than silently replacing credentials
            val overwriteBuf = buildCloneBytes(
                handoffId = "hoff_overwrite_2",
                serverId = "srv_clone_2",
                serverName = "Replacement Host",
            )
            val stagedRes = receiver.onPairHandoffMessage("phone_node_trusted", overwriteBuf)
            assertTrue("REDCHECK-W4(d): Already-paired watch must stage overwrite consent", stagedRes is HandoffReceiveOutcome.StagedForOverwriteConsent)
            assertNotNull(receiver.stagedOverwritePrompt.value)
            assertEquals("srv_clone_1", prefsStore.getSnapshot().pairedHost?.serverId)

            // Decline overwrite -> original host stays intact and declined_on_watch ack is sent
            receiver.declineStagedOverwrite()
            assertNull(receiver.stagedOverwritePrompt.value)
            assertEquals("srv_clone_1", prefsStore.getSnapshot().pairedHost?.serverId)
            assertTrue(sentAcks.any { !it.second.accepted && it.second.errorReason == "declined_on_watch" })

            // 7. REDCHECK-W4(e) Unpair safety: unpairing CREDENTIAL_CLONE (`ownsDistinctDeviceId == false`)
            // MUST wipe local Keystore & DataStore while making ZERO `DELETE /api/auth/devices/{id}` calls!
            val gatewayClient = JsonRpcGatewayClient(scope, credStore, restClient, allowLoopbackCleartext = true)
            val turnRunner = ChainedVoiceTurnRunner(scope, JsonRpcChainedVoiceGatewayAdapter(gatewayClient))
            val controller = VoiceSessionController(
                scope = scope,
                socket = DisabledWearGeminiLive.createSocket(scope),
                capture = NoOpCapture,
                playback = NoOpAudioPlaybackSink,
                routeController = NoOpRoute,
                bridge = HermesVoiceBridge(
                    gateway = JsonRpcGatewayVoiceAdapter(gatewayClient),
                    targetProvider = { VoiceBridgeSessionTarget("live") },
                ),
            )
            val approvalCoord = WearApprovalCoordinator(scope, gatewayClient, { WearVoiceProfile.DEFAULT })
            val vm = WearVoiceViewModel(
                preferencesStore = prefsStore,
                credentialStore = credStore,
                transportAuthStore = transportStore,
                restClient = restClient,
                gatewayClient = gatewayClient,
                voiceSessionController = controller,
                turnRunner = turnRunner,
                approvalCoordinator = approvalCoord,
                handoffReceiver = receiver,
                routeBadgeFlow = MutableStateFlow(WearAudioRouteBadge.WATCH_SPEAKER),
            )
            withTimeout(3_000L) {
                vm.uiState.first { it.isPaired }
            }

            val cloneUnpairedDone = CompletableDeferred<Unit>()
            vm.confirmUnpair { cloneUnpairedDone.complete(Unit) }
            withTimeout(3_000L) { cloneUnpairedDone.await() }

            assertEquals(
                "REDCHECK-W4(e): Unpairing CREDENTIAL_CLONE watch MUST NOT call DELETE /api/auth/devices/{id}",
                0,
                deleteRequests.size,
            )
            assertNull(credStore.getCredential("srv_clone_1"))
            assertNull(prefsStore.getSnapshot().pairedHost)

            // 8. PAIR_CODE_REDEEM sends platform="android", sets ownsDistinctDeviceId=true, and unpairing DOES revoke!
            val mockLoopbackEp = EndpointDescriptor(
                url = mockServer.url("/").toString().trimEnd('/'),
                kind = EndpointKind.LAN,
            )
            val redeemPayload = WearPairHandoffPayload(
                handoffId = "hoff_redeem_3",
                issuedAtEpochMs = nowMs.get(),
                mode = WearHandoffMode.PAIR_CODE_REDEEM,
                serverId = "srv_redeemed_2",
                serverName = "Snakepit Redeemed",
                endpoints = listOf(mockLoopbackEp),
                allowInsecureLan = true,
                pairCode = "ABCD-EFGH",
            )
            val redeemBytes = HermesJson.encodeToString(WearPairHandoffPayload.serializer(), redeemPayload)
                .toByteArray(StandardCharsets.UTF_8)
            val redeemRes = receiver.onPairHandoffMessage("phone_node_trusted", redeemBytes)
            assertTrue(redeemRes is HandoffReceiveOutcome.Applied)
            assertEquals(1, pairRequests.size)
            val pairJson = HermesJson.parseToJsonElement(pairRequests.single()).jsonObject
            assertEquals("D7.2: platform must be 'android'", "android", pairJson["platform"]?.jsonPrimitive?.content)
            assertTrue(pairJson["device_name"]?.jsonPrimitive?.content.orEmpty().contains("Wear OS"))
            assertTrue(prefsStore.getSnapshot().pairedHost?.ownsDistinctDeviceId == true)

            withTimeout(3_000L) {
                vm.uiState.first { it.pairedHost?.serverId == "srv_redeemed_2" }
            }
            val distinctUnpairDone = CompletableDeferred<Unit>()
            vm.confirmUnpair { distinctUnpairDone.complete(Unit) }
            withTimeout(3_000L) { distinctUnpairDone.await() }

            assertEquals(
                "Distinct watch token (ownsDistinctDeviceId == true) must call DELETE /api/auth/devices/{id}",
                listOf("/api/auth/devices/dev_998877665544"),
                deleteRequests.toList(),
            )
            assertNull(credStore.getCredential("srv_redeemed_2"))
        } finally {
            mockServer.shutdown()
            scope.cancel()
        }
    }

    private object NoOpCapture : AudioCaptureSource {
        private val muted = AtomicBoolean(false)
        override val isMuted: Boolean get() = muted.get()
        override val isRunning: Boolean = false
        override fun setMuted(muted: Boolean) { this.muted.set(muted) }
        override fun start(scope: CoroutineScope, onPcmFrame: (ByteArray, Float) -> Unit) = Unit
        override fun stop() = Unit
    }

    private object NoOpRoute : AudioRouteController {
        private val spk = AudioRouteOption("speaker", "Speaker", AudioRouteType.SPEAKER, true)
        override val availableRoutes: StateFlow<List<AudioRouteOption>> = MutableStateFlow(listOf(spk))
        override val activeRoute: StateFlow<AudioRouteOption> = MutableStateFlow(spk)
        override fun activateCommunicationMode() = Unit
        override fun refreshRoutes() = Unit
        override fun selectRoute(routeId: String): Boolean = true
        override fun release() = Unit
    }
}
