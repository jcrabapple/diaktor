package com.hermes.android.wear

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.hermes.android.audio.chained.AndroidStreamingMediaPcmPlayer
import com.hermes.android.audio.chained.ChainedVoiceGatewayAdapter
import com.hermes.android.audio.chained.ChainedVoiceTurnRunner
import com.hermes.android.protocol.auth.DeviceCredential
import com.hermes.android.protocol.client.HermesRestClient
import com.hermes.android.protocol.model.CanonicalSessionRef
import com.hermes.android.protocol.model.EndpointDescriptor
import com.hermes.android.protocol.model.EndpointKind
import com.hermes.android.protocol.model.EventMeta
import com.hermes.android.protocol.model.GatewayEvent
import com.hermes.android.protocol.model.MessageCompletePayload
import com.hermes.android.protocol.model.PromptSubmitParams
import com.hermes.android.protocol.model.PromptSubmitResult
import com.hermes.android.protocol.model.SessionInterruptResult
import com.hermes.android.protocol.model.SessionSnapshotResult
import com.hermes.android.protocol.ws.ConnectionState
import com.hermes.android.protocol.ws.JsonRpcGatewayClient
import com.hermes.android.security.AndroidKeystoreTokenStore
import com.hermes.android.security.SecretKeyProvider
import com.hermes.android.wear.data.PairedWatchHost
import com.hermes.android.wear.data.ProfileScopeResolution
import com.hermes.android.wear.data.WearPreferencesStore
import com.hermes.android.wear.data.WearVoiceProfile
import com.hermes.android.wear.data.resolveWatchProfileScope
import com.hermes.android.wear.voice.WearAudioRouteBadge
import com.hermes.android.wear.voice.WearChainedVoiceBackend
import java.io.File
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * `REDCHECK-W5`: Verifies the watch profile selector is strictly 2-way (`"default"` vs `"voice"`),
 * persists across `WearPreferencesStore` reloads, enforces profile-bound token locking, and
 * propagates `profile = activeProfile.wireName` across `session.create`, `prompt.submit`,
 * `/api/webapp/socket-ticket`, `/api/audio/transcribe`, `/api/audio/speak`, and `/api/audio/{tts,stt}-lease`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WearProfileAndVoiceSessionTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `REDCHECK-W5 closed 2-profile enum, DataStore persistence, profile-scope locking, and end-to-end wire propagation`() = runBlocking {
        // 1. Closed 2-way enum check
        assertEquals(
            listOf("default", "voice"),
            WearVoiceProfile.entries.map { it.wireName },
        )
        assertEquals(WearVoiceProfile.VOICE, WearVoiceProfile.DEFAULT.toggled())
        assertEquals(WearVoiceProfile.DEFAULT, WearVoiceProfile.VOICE.toggled())
        assertEquals(WearVoiceProfile.DEFAULT, WearVoiceProfile.fromWireOrDefault("coder"))

        // 2. Profile-bound token locking & unsupported scope rejection (`D11.2`)
        val lockedVoice = resolveWatchProfileScope("profile:voice", "default")
        assertTrue(lockedVoice is ProfileScopeResolution.Allowed)
        assertEquals(WearVoiceProfile.VOICE, (lockedVoice as ProfileScopeResolution.Allowed).initialProfile)
        assertTrue(lockedVoice.isLocked)

        val unsupportedCoder = resolveWatchProfileScope("profile:coder", "coder")
        assertTrue(unsupportedCoder is ProfileScopeResolution.Unsupported)

        // 3. Persistence across WearPreferencesStore instances sharing the same DataStore file
        val dsDir = tempFolder.newFolder("wear_prefs_reload")
        val dsFile = File(dsDir, "wear_preferences.preferences_pb")
        val scope1 = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val store1 = WearPreferencesStore(PreferenceDataStoreFactory.create(scope = scope1) { dsFile })
        store1.setActiveProfile(WearVoiceProfile.VOICE)
        assertEquals(WearVoiceProfile.VOICE, store1.getSnapshot().effectiveProfile)
        scope1.cancel()

        val scope2 = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val mockServer = MockWebServer()
        val observedHttpQueries = CopyOnWriteArrayList<String>()

        val tinyWavB64 = Base64.getEncoder().encodeToString(ByteArray(44) { 1 })
        mockServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val pathAndQuery = request.path.orEmpty()
                observedHttpQueries.add("${request.method} $pathAndQuery")
                return when {
                    pathAndQuery.startsWith("/api/audio/transcribe") ->
                        MockResponse().setResponseCode(200).setBody("""{"ok":true,"transcript":"What is the status"}""")
                    pathAndQuery.startsWith("/api/audio/speak") ->
                        MockResponse().setResponseCode(200).setBody("""{"ok":true,"data_url":"data:audio/wav;base64,$tinyWavB64","mime_type":"audio/wav"}""")
                    pathAndQuery.startsWith("/api/audio/tts-lease") || pathAndQuery.startsWith("/api/audio/stt-lease") ->
                        MockResponse().setResponseCode(200).setBody("""{"ok":true,"active":true}""")
                    pathAndQuery.startsWith("/api/webapp/socket-ticket") ->
                        MockResponse().setResponseCode(200).setBody("""{"ticket":"wstick_stream_1","ttl_seconds":30}""")
                    else ->
                        MockResponse().setResponseCode(404).setBody("""{"error":"not_found"}""")
                }
            }
        }
        mockServer.start()

        try {
            val store2 = WearPreferencesStore(PreferenceDataStoreFactory.create(scope = scope2) { dsFile })
            assertEquals(
                "REDCHECK-W5: Persisted VOICE profile must survive DataStore reload",
                WearVoiceProfile.VOICE,
                store2.getSnapshot().effectiveProfile,
            )

            val aesKey: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
            val credStore = AndroidKeystoreTokenStore(
                PreferenceDataStoreFactory.create(scope = scope2) {
                    File(tempFolder.newFolder("cred_w5"), "cred.preferences_pb")
                },
                object : SecretKeyProvider {
                    override fun getOrCreateSecretKey(): SecretKey = aesKey
                },
            )
            val ep = EndpointDescriptor(mockServer.url("/").toString().trimEnd('/'), EndpointKind.LAN)
            credStore.saveCredential(
                DeviceCredential(
                    serverId = "srv_w5",
                    deviceId = "dev_w5",
                    bearerToken = "hm_dev_555566667777_profile_test_tok",
                    profileScope = "host",
                    defaultProfile = "default",
                )
            )
            store2.savePairedHost(
                PairedWatchHost(
                    serverId = "srv_w5",
                    serverName = "Profile Test Host",
                    deviceId = "dev_w5",
                    profileScope = "host",
                    defaultProfile = "default",
                    endpoints = listOf(ep),
                    allowInsecureLan = true,
                ),
                initialProfile = WearVoiceProfile.DEFAULT,
            )

            val restClient = HermesRestClient(credentialStore = credStore, allowLoopbackCleartext = true)
            val gatewayClient = JsonRpcGatewayClient(scope2, credStore, restClient, allowLoopbackCleartext = true)

            val createdProfiles = CopyOnWriteArrayList<Pair<String?, String?>>()
            val submittedPrompts = CopyOnWriteArrayList<PromptSubmitParams>()
            val eventsFlow = MutableSharedFlow<GatewayEvent>(extraBufferCapacity = 32)
            val fakeAdapter = object : ChainedVoiceGatewayAdapter {
                override val state = MutableStateFlow<ConnectionState>(
                    ConnectionState.Connected(ep, "srv_w5", connectionGeneration = 1L)
                )
                override val events: Flow<GatewayEvent> = eventsFlow
                override suspend fun resumeSession(sessionId: String, profile: String?, omitMessages: Boolean?): SessionSnapshotResult =
                    SessionSnapshotResult(sessionId = "rt-$profile", storedSessionId = sessionId, running = false)
                override suspend fun createSession(profile: String?, title: String?): SessionSnapshotResult {
                    createdProfiles.add(profile to title)
                    return SessionSnapshotResult(sessionId = "rt-$profile", storedSessionId = "stored-$profile", running = false)
                }
                override suspend fun submitPrompt(params: PromptSubmitParams): PromptSubmitResult {
                    submittedPrompts.add(params)
                    return PromptSubmitResult.AdmissionStatus(
                        admissionId = "adm-$params",
                        ref = CanonicalSessionRef(sessionId = params.sessionId, profileId = params.profile ?: "default"),
                        sequence = 1,
                        authorityEpoch = 1,
                    )
                }
                override suspend fun interruptSession(sessionId: String, profile: String?): SessionInterruptResult =
                    SessionInterruptResult("interrupted", true)
            }

            val turnRunner = ChainedVoiceTurnRunner(
                scope = scope2,
                gateway = fakeAdapter,
                sessionTitle = "Watch Voice",
                submissionIdPrefix = "watch",
            )
            val backend = WearChainedVoiceBackend(
                restClient = restClient,
                gatewayClient = gatewayClient,
                turnRunner = turnRunner,
                streamingPcmPlayer = AndroidStreamingMediaPcmPlayer(),
                snapshotProvider = { store2.getSnapshot() },
                routeBadgeProvider = { WearAudioRouteBadge.WATCH_SPEAKER },
                onSessionResolved = { profile, _, storedSid ->
                    scope2.async { store2.setLastSessionId(profile, storedSid) }
                },
            )

            // Turn 1 under DEFAULT profile
            backend.acquireVoiceLeases()
            assertEquals("What is the status", backend.transcribeWav(ByteArray(32)))
            assertNotNull(backend.synthesizeSpeech("All clear"))
            val reply1Deferred = async {
                backend.streamAgentReply("What is the status") { _, _ -> }
            }
            delay(30L)
            eventsFlow.emit(
                GatewayEvent.MessageComplete(
                    meta = EventMeta(sessionId = "rt-default", seq = 1L),
                    payload = MessageCompletePayload(text = JsonPrimitive("Default profile reply.")),
                )
            )
            assertEquals("Default profile reply.", reply1Deferred.await())

            // Toggle to VOICE profile -> isolated session & profile="voice" on all endpoints
            store2.setActiveProfile(WearVoiceProfile.VOICE)
            backend.acquireVoiceLeases()
            assertEquals("What is the status", backend.transcribeWav(ByteArray(32)))
            assertNotNull(backend.synthesizeSpeech("Voice reply audio"))
            // Also verify prepareAudioStreamSocket carries socketName & profile="voice"
            val (_, sttReq) = restClient.prepareAudioStreamSocket(
                serverId = "srv_w5",
                endpoint = ep,
                path = "/api/audio/transcribe-stream",
                socketName = "transcribe-stream",
                profile = store2.getSnapshot().effectiveProfile.wireName,
                allowInsecureLan = true,
            )
            assertTrue(sttReq.url.toString().endsWith("/api/audio/transcribe-stream?profile=voice"))

            val reply2Deferred = async {
                backend.streamAgentReply("Hello voice profile") { _, _ -> }
            }
            delay(30L)
            eventsFlow.emit(
                GatewayEvent.MessageComplete(
                    meta = EventMeta(sessionId = "rt-voice", seq = 1L),
                    payload = MessageCompletePayload(text = JsonPrimitive("Voice profile reply.")),
                )
            )
            assertEquals("Voice profile reply.", reply2Deferred.await())

            // Assert isolated session creation & wire parameters for both profiles
            assertEquals(
                listOf("default" to "Watch Voice", "voice" to "Watch Voice"),
                createdProfiles.toList(),
            )
            assertEquals(2, submittedPrompts.size)
            assertEquals("default", submittedPrompts[0].profile)
            assertEquals("rt-default", submittedPrompts[0].sessionId)
            assertEquals("voice-live", submittedPrompts[0].surface)
            assertEquals(true, submittedPrompts[0].voiceTurn)
            assertTrue(submittedPrompts[0].submissionId.orEmpty().startsWith("watch-"))

            assertEquals("voice", submittedPrompts[1].profile)
            assertEquals("rt-voice", submittedPrompts[1].sessionId)

            // Assert REST paths carried ?profile=default and ?profile=voice
            assertTrue(observedHttpQueries.contains("POST /api/audio/tts-lease?profile=default"))
            assertTrue(observedHttpQueries.contains("POST /api/audio/stt-lease?profile=default"))
            assertTrue(observedHttpQueries.contains("POST /api/audio/transcribe?profile=default"))
            assertTrue(observedHttpQueries.contains("POST /api/audio/speak?profile=default"))

            assertTrue(observedHttpQueries.contains("POST /api/audio/tts-lease?profile=voice"))
            assertTrue(observedHttpQueries.contains("POST /api/audio/stt-lease?profile=voice"))
            assertTrue(observedHttpQueries.contains("POST /api/audio/transcribe?profile=voice"))
            assertTrue(observedHttpQueries.contains("POST /api/audio/speak?profile=voice"))
            assertTrue(observedHttpQueries.contains("POST /api/webapp/socket-ticket?socket=transcribe-stream&profile=voice"))

            // Locked profile scope ("profile:voice") refuses switching back to DEFAULT
            store2.savePairedHost(
                PairedWatchHost(
                    serverId = "srv_w5",
                    serverName = "Locked Host",
                    deviceId = "dev_w5",
                    profileScope = "profile:voice",
                    defaultProfile = "default",
                    endpoints = listOf(ep),
                    allowInsecureLan = true,
                )
            )
            store2.setActiveProfile(WearVoiceProfile.DEFAULT)
            assertTrue(store2.getSnapshot().isProfileLocked)
            assertEquals(
                "Locked profile:voice token must stay pinned to VOICE",
                WearVoiceProfile.VOICE,
                store2.getSnapshot().effectiveProfile,
            )
        } finally {
            mockServer.shutdown()
            scope2.cancel()
        }
    }
}
