package com.hermes.android.protocol

import com.hermes.android.protocol.model.AdmissionState
import com.hermes.android.protocol.model.ApprovalClientResponse
import com.hermes.android.protocol.model.ApprovalKind
import com.hermes.android.protocol.model.ApprovalRespondParams
import com.hermes.android.protocol.model.ClarifyClientResponse
import com.hermes.android.protocol.model.EndpointKind
import com.hermes.android.protocol.model.GatewayEvent
import com.hermes.android.protocol.model.GatewayEventDecoder
import com.hermes.android.protocol.model.GeminiLiveTokenRequest
import com.hermes.android.protocol.model.GeminiLiveTokenResponse
import com.hermes.android.protocol.model.JsonRpcNotification
import com.hermes.android.protocol.model.JsonRpcRequest
import com.hermes.android.protocol.model.JsonRpcServerRequestFrame
import com.hermes.android.protocol.model.MobileDeviceRevokeResponse
import com.hermes.android.protocol.model.MobilePairRequest
import com.hermes.android.protocol.model.MobilePairResponse
import com.hermes.android.protocol.model.MobilePushRegisterRequest
import com.hermes.android.protocol.model.MobilePushRegisterResponse
import com.hermes.android.protocol.model.PromptResponseResult
import com.hermes.android.protocol.model.PromptSubmitParams
import com.hermes.android.protocol.model.PromptSubmitResult
import com.hermes.android.protocol.model.PushTransport
import com.hermes.android.protocol.model.RawEventEnvelope
import com.hermes.android.protocol.model.ServerRequestDecoder
import com.hermes.android.protocol.model.ServerRequestPayload
import com.hermes.android.protocol.model.SessionEventsSinceParams
import com.hermes.android.protocol.model.SessionEventsSinceResult
import com.hermes.android.protocol.model.TypedJsonRpcResultFrame
import com.hermes.android.protocol.model.ValueResult
import com.hermes.android.protocol.model.VoiceTranscriptAppendParams
import com.hermes.android.protocol.model.VoiceTranscriptAppendResult
import com.hermes.android.protocol.model.VoiceTranscriptRole
import com.hermes.android.protocol.model.WsSubprotocol
import com.hermes.android.protocol.model.WsTicketResponse
import com.hermes.android.protocol.pairing.PairUriParseException
import com.hermes.android.protocol.pairing.PairUriParser
import com.hermes.android.protocol.ws.ProfilesActivityDeduplicator
import com.hermes.android.protocol.ws.VoiceTurnRequestTracker
import java.nio.charset.StandardCharsets
import java.util.Base64
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Contract verification suite consuming all 8 committed Wave 1 golden wire fixtures directly
 * from `fixtures/wave1/` (`WAVE2_ANDROID_SPEC.md` §§6.2, 6.3.1).
 */
class Wave1GoldenFixturesTest {

    private fun loadFixtureJson(filename: String): JsonObject {
        val resourcePath = "wave1/$filename"
        val stream = javaClass.classLoader?.getResourceAsStream(resourcePath)
        assertNotNull("Missing committed Wave 1 fixture '$resourcePath'", stream)
        val raw = stream!!.use { it.readBytes().toString(StandardCharsets.UTF_8) }
        return HermesJson.parseToJsonElement(raw).jsonObject
    }

    private fun <T> assertRoundTrip(serializer: KSerializer<T>, expectedJson: JsonElement): T {
        val decoded = HermesJson.decodeFromJsonElement(serializer, expectedJson)
        val reencoded = HermesJson.encodeToJsonElement(serializer, decoded)
        assertEquals(expectedJson, reencoded)
        return decoded
    }

    @Test
    fun `all 8 wave1 fixture files exist and parse cleanly`() {
        val requiredFiles = listOf(
            "auth_pair.json",
            "gateway.ready.json",
            "gemini_live_token.json",
            "profiles.activity.json",
            "prompt.submit.json",
            "server_requests.json",
            "session.events.since.json",
            "voice.transcript.append.json",
        )
        for (file in requiredFiles) {
            val obj = loadFixtureJson(file)
            assertTrue("Expected non-empty JSON object in $file", obj.isNotEmpty())
        }
    }

    @Test
    fun `auth_pair fixture round-trips all pairing, ws-ticket, push, and revoke payloads`() {
        val root = loadFixtureJson("auth_pair.json")

        val pairReq = assertRoundTrip(MobilePairRequest.serializer(), root.getValue("pair_request"))
        assertEquals("android", pairReq.platform)
        assertEquals("Pixel 9 Pro", pairReq.deviceName)

        val pairResp = assertRoundTrip(MobilePairResponse.serializer(), root.getValue("pair_response"))
        assertEquals("0123456789abcdef0123456789abcdef", pairResp.serverId)
        assertEquals("host", pairResp.profileScope)
        assertEquals(2, pairResp.endpoints.size)
        assertEquals(EndpointKind.TAILSCALE, pairResp.endpoints[0].kind)
        assertNull(pairResp.endpoints[0].spkiSha256)
        assertEquals(EndpointKind.LAN, pairResp.endpoints[1].kind)
        assertNotNull(pairResp.endpoints[1].spkiSha256)

        val wsTicket = assertRoundTrip(WsTicketResponse.serializer(), root.getValue("ws_ticket_response"))
        assertEquals(30, wsTicket.ttlSeconds)
        val expectedHeader = root.getValue("ws_subprotocol_header").jsonPrimitive.content
        assertEquals(expectedHeader, WsSubprotocol.formatHeader(wsTicket.ticket))

        val upPush = assertRoundTrip(
            MobilePushRegisterRequest.serializer(),
            root.getValue("push_register_unifiedpush_request"),
        )
        assertEquals(PushTransport.UNIFIED_PUSH, upPush.transport)

        val fcmPush = assertRoundTrip(
            MobilePushRegisterRequest.serializer(),
            root.getValue("push_register_fcm_request"),
        )
        assertEquals(PushTransport.FCM, fcmPush.transport)

        val pushResp = assertRoundTrip(
            MobilePushRegisterResponse.serializer(),
            root.getValue("push_register_response"),
        )
        assertTrue(pushResp.ok)

        val revokeResp = assertRoundTrip(
            MobileDeviceRevokeResponse.serializer(),
            root.getValue("device_revoke_response"),
        )
        assertTrue(revokeResp.revoked)
    }

    @Test
    fun `gemini_live_token fixture omits null resumption_handle and round-trips`() {
        val root = loadFixtureJson("gemini_live_token.json")

        val reqNoResume = assertRoundTrip(GeminiLiveTokenRequest.serializer(), root.getValue("token_request"))
        assertNull(reqNoResume.resumptionHandle)
        assertEquals("Aoede", reqNoResume.voice)
        val encodedNoResume = HermesJson.encodeToJsonElement(GeminiLiveTokenRequest.serializer(), reqNoResume).jsonObject
        assertFalse("Null resumption_handle must be omitted on wire", "resumption_handle" in encodedNoResume)

        val reqResume = assertRoundTrip(
            GeminiLiveTokenRequest.serializer(),
            root.getValue("token_resumption_request"),
        )
        assertEquals("handles/gemini_live_resume_fixture_0001", reqResume.resumptionHandle)

        val resp = assertRoundTrip(GeminiLiveTokenResponse.serializer(), root.getValue("token_response"))
        assertTrue(resp.ok)
        assertTrue(resp.wsUrl.startsWith("wss://generativelanguage.googleapis.com/"))
    }

    @Test
    fun `gateway ready fixture decodes into typed GatewayEvent and round-trips`() {
        val root = loadFixtureJson("gateway.ready.json")
        val notif = assertRoundTrip(
            JsonRpcNotification.serializer(RawEventEnvelope.serializer()),
            root,
        )
        val decoded = GatewayEventDecoder.decode(notif.params)
        assertTrue(decoded is GatewayEvent.GatewayReady)
        val ready = decoded as GatewayEvent.GatewayReady
        assertEquals("default", ready.payload.skin.name)
        assertEquals("Hermes", ready.payload.skin.branding["agent_name"])
        assertEquals("ep_9f8e7d6c5b4a", ready.payload.replayEpoch)
        assertEquals(true, ready.payload.heartbeat)
        assertEquals(true, ready.payload.sessionAuthority)
    }

    @Test
    fun `profiles activity fixture decodes and deduplicates identical snapshots`() {
        val root = loadFixtureJson("profiles.activity.json")
        val activeNotif = assertRoundTrip(
            JsonRpcNotification.serializer(RawEventEnvelope.serializer()),
            root.getValue("event_frame"),
        )
        val idleNotif = assertRoundTrip(
            JsonRpcNotification.serializer(RawEventEnvelope.serializer()),
            root.getValue("idle_frame"),
        )

        val activeEvent = GatewayEventDecoder.decode(activeNotif.params) as GatewayEvent.ProfilesActivity
        assertEquals("work", activeEvent.payload.profile)
        assertEquals(2, activeEvent.payload.unreadCount)
        assertEquals(1, activeEvent.payload.openRequestCount)
        assertEquals(listOf("approval"), activeEvent.payload.pendingRequestKinds)

        val idleEvent = GatewayEventDecoder.decode(idleNotif.params) as GatewayEvent.ProfilesActivity
        assertEquals(0, idleEvent.payload.openRequestCount)
        assertTrue(idleEvent.payload.pendingRequestKinds.isEmpty())

        // Wave 1 NB5: deduplicate identical per-profile activity snapshots
        val dedup = ProfilesActivityDeduplicator()
        assertTrue(dedup.shouldEmit(activeEvent.payload))
        assertFalse("Identical profiles.activity snapshot must be suppressed", dedup.shouldEmit(activeEvent.payload))
        val updated = activeEvent.payload.copy(unreadCount = 3)
        assertTrue("Changed unreadCount must emit", dedup.shouldEmit(updated))
    }

    @Test
    fun `voice transcript append fixture round-trips and enforces role, turn id, and NB6 idempotency`() {
        val root = loadFixtureJson("voice.transcript.append.json")

        val userReq = assertRoundTrip(
            JsonRpcRequest.serializer(VoiceTranscriptAppendParams.serializer()),
            root.getValue("user_turn_request"),
        )
        assertNull(userReq.params.profile)
        assertEquals(VoiceTranscriptRole.USER, userReq.params.role)
        assertEquals(false, userReq.params.interrupted)
        val reencodedUserParams = HermesJson.encodeToJsonElement(
            VoiceTranscriptAppendParams.serializer(),
            userReq.params,
        ).jsonObject
        assertFalse("Null optional profile must be omitted", "profile" in reencodedUserParams)
        assertEquals(JsonPrimitive(false), reencodedUserParams["interrupted"])

        val userResp = assertRoundTrip(
            TypedJsonRpcResultFrame.serializer(VoiceTranscriptAppendResult.serializer()),
            root.getValue("user_turn_response"),
        )
        assertEquals(41L, userResp.result.rowId)
        assertFalse(userResp.result.deduplicated)

        val assistantReq = assertRoundTrip(
            JsonRpcRequest.serializer(VoiceTranscriptAppendParams.serializer()),
            root.getValue("assistant_turn_request"),
        )
        assertEquals("work", assistantReq.params.profile)
        assertEquals(VoiceTranscriptRole.ASSISTANT, assistantReq.params.role)

        val dedupResp = assertRoundTrip(
            TypedJsonRpcResultFrame.serializer(VoiceTranscriptAppendResult.serializer()),
            root.getValue("deduplicated_retry_response"),
        )
        assertTrue(dedupResp.result.deduplicated)

        // Closed enum: system/tool roles are unrepresentable
        try {
            HermesJson.decodeFromString(
                VoiceTranscriptAppendParams.serializer(),
                """{"session_id":"s1","client_turn_id":"t1","role":"system","text":"bad"}""",
            )
            fail("Expected system role to fail deserialization")
        } catch (_: Exception) {
            // Expected
        }

        // Wave 1 NB6: client_turn_id reused ONLY for exact unchanged (sessionId, role, text)
        var counter = 0
        val tracker = VoiceTurnRequestTracker { "vturn-seq-${++counter}" }
        val firstId = tracker.turnIdFor("s1", VoiceTranscriptRole.USER, "Check my PRs")
        val retrySameId = tracker.turnIdFor("s1", VoiceTranscriptRole.USER, "Check my PRs")
        assertEquals(firstId, retrySameId)
        val changedTextId = tracker.turnIdFor("s1", VoiceTranscriptRole.USER, "Check my issues instead")
        assertNotEquals("Modified utterance text must mint a new client_turn_id", firstId, changedTextId)
    }

    @Test
    fun `prompt submit fixture round-trips AdmissionStatus and VoiceStopped union`() {
        val root = loadFixtureJson("prompt.submit.json")

        val submitReq = assertRoundTrip(
            JsonRpcRequest.serializer(PromptSubmitParams.serializer()),
            root.getValue("voice_delegation_request"),
        )
        assertEquals("voice-live", submitReq.params.surface)
        assertFalse(submitReq.params.interrupted)
        assertFalse(submitReq.params.voiceTurn)

        val submitResp = assertRoundTrip(
            TypedJsonRpcResultFrame.serializer(PromptSubmitResult.serializer()),
            root.getValue("voice_delegation_response"),
        )
        val admission = submitResp.result as PromptSubmitResult.AdmissionStatus
        assertEquals("adm_8899aabbccddeeff", admission.admissionId)
        assertEquals(AdmissionState.QUEUED, admission.status)

        val voiceStoppedJson = HermesJson.parseToJsonElement("""{"voice_stopped":true}""")
        val voiceStopped = assertRoundTrip(PromptSubmitResult.serializer(), voiceStoppedJson)
        assertTrue(voiceStopped is PromptSubmitResult.VoiceStopped)

        val sidecarStreaming = HermesJson.decodeFromString(
            PromptSubmitResult.serializer(),
            """{"status":"streaming","user_row_id":42}""",
        ) as PromptSubmitResult.SidecarAccepted
        assertEquals("streaming", sidecarStreaming.status)
        assertEquals(42L, sidecarStreaming.userRowId)

        val sidecarQueued = HermesJson.decodeFromString(
            PromptSubmitResult.serializer(),
            """{"status":"queued","forwarded":true}""",
        ) as PromptSubmitResult.SidecarAccepted
        assertEquals("queued", sidecarQueued.status)
        assertEquals(true, sidecarQueued.forwarded)

        val sidecarSteered = HermesJson.decodeFromString(
            PromptSubmitResult.serializer(),
            """{"status":"steered","user_row_id":99}""",
        ) as PromptSubmitResult.SidecarAccepted
        assertEquals("steered", sidecarSteered.status)
        assertEquals(99L, sidecarSteered.userRowId)
    }

    @Test
    fun `session events since fixture round-trips catch-up events, open_requests, and snapshot_required`() {
        val root = loadFixtureJson("session.events.since.json")

        val req = assertRoundTrip(
            JsonRpcRequest.serializer(SessionEventsSinceParams.serializer()),
            root.getValue("request"),
        )
        assertEquals(14L, req.params.lastSequence)
        assertEquals("ep_9f8e7d6c5b4a", req.params.replayEpoch)

        val catchUp = assertRoundTrip(
            TypedJsonRpcResultFrame.serializer(SessionEventsSinceResult.serializer()),
            root.getValue("catch_up_response"),
        )
        assertEquals(1, catchUp.result.events.size)
        assertEquals(15L, catchUp.result.events[0].seq)
        assertEquals(1, catchUp.result.openRequests.size)
        assertEquals("sudo", catchUp.result.openRequests[0].method)

        val snapReq = assertRoundTrip(
            TypedJsonRpcResultFrame.serializer(SessionEventsSinceResult.serializer()),
            root.getValue("snapshot_required_response"),
        )
        assertTrue(snapReq.result.snapshotRequired)
        assertTrue(snapReq.result.truncated)
    }

    @Test
    fun `server requests fixture round-trips all 7 prompt kinds, canonical approval, and request cancel`() {
        val root = loadFixtureJson("server_requests.json")

        // 1. approval
        val approvalSection = root.getValue("approval").jsonObject
        val approvalFrame = HermesJson.decodeFromJsonElement(
            JsonRpcServerRequestFrame.serializer(JsonObject.serializer()),
            approvalSection.getValue("server_request"),
        )
        val approvalPayload = ServerRequestDecoder.decode(approvalFrame.method, approvalFrame.params)
            as ServerRequestPayload.Approval
        assertEquals(ApprovalKind.COMMAND, approvalPayload.kind)
        assertEquals("req_cmd_01", approvalPayload.requestId)
        assertEquals(approvalFrame.params, ServerRequestDecoder.encodeToJsonObject(approvalPayload))

        // Verify open `extra` keys round-trip without nesting under `"extra"`
        val approvalWithExtra = buildJsonObject {
            for ((k, v) in approvalFrame.params) put(k, v)
            put("sandbox_profile", "strict")
        }
        val decodedExtra = ServerRequestDecoder.decode("approval", approvalWithExtra) as ServerRequestPayload.Approval
        assertEquals("strict", decodedExtra.extra["sandbox_profile"]?.jsonPrimitive?.content)
        assertEquals(approvalWithExtra, ServerRequestDecoder.encodeToJsonObject(decodedExtra))

        assertRoundTrip(
            TypedJsonRpcResultFrame.serializer(ApprovalClientResponse.serializer()),
            approvalSection.getValue("client_response"),
        )
        val canonicalApprovalEvent = assertRoundTrip(
            JsonRpcNotification.serializer(RawEventEnvelope.serializer()),
            approvalSection.getValue("canonical_prompt_event"),
        )
        assertTrue(GatewayEventDecoder.decode(canonicalApprovalEvent.params) is GatewayEvent.ApprovalRequest)

        val canonicalRpc = approvalSection.getValue("canonical_respond_rpc").jsonObject
        assertRoundTrip(
            JsonRpcRequest.serializer(ApprovalRespondParams.serializer()),
            canonicalRpc.getValue("request"),
        )
        assertRoundTrip(
            TypedJsonRpcResultFrame.serializer(PromptResponseResult.serializer()),
            canonicalRpc.getValue("response"),
        )

        // 2. clarify
        val clarifySection = root.getValue("clarify").jsonObject
        val clarifyFrame = HermesJson.decodeFromJsonElement(
            JsonRpcServerRequestFrame.serializer(JsonObject.serializer()),
            clarifySection.getValue("server_request"),
        )
        val clarifyPayload = ServerRequestDecoder.decode(clarifyFrame.method, clarifyFrame.params)
            as ServerRequestPayload.Clarify
        assertEquals(1, clarifyPayload.questions.size)
        assertEquals(clarifyFrame.params, ServerRequestDecoder.encodeToJsonObject(clarifyPayload))
        assertRoundTrip(
            TypedJsonRpcResultFrame.serializer(ClarifyClientResponse.serializer()),
            clarifySection.getValue("client_response"),
        )

        // 3..7. Lane B prompts (sudo, secret, vault.unlock_prompt, vault.code, vault.save_login)
        val laneBMethods = listOf(
            "sudo",
            "secret",
            "vault.unlock_prompt",
            "vault.code",
            "vault.save_login",
        )
        for (method in laneBMethods) {
            val section = root.getValue(method).jsonObject
            val srvReq = HermesJson.decodeFromJsonElement(
                JsonRpcServerRequestFrame.serializer(JsonObject.serializer()),
                section.getValue("server_request"),
            )
            val decoded = ServerRequestDecoder.decode(srvReq.method, srvReq.params)
            assertTrue("Expected $method to be marked Lane B secret", decoded.isLaneBSecret)
            assertEquals(srvReq.params, ServerRequestDecoder.encodeToJsonObject(decoded))
            assertRoundTrip(
                TypedJsonRpcResultFrame.serializer(ValueResult.serializer()),
                section.getValue("client_response"),
            )
        }

        // 8. request.cancel event
        val cancelFrame = root.getValue("request.cancel").jsonObject.getValue("event_frame")
        val cancelNotif = assertRoundTrip(
            JsonRpcNotification.serializer(RawEventEnvelope.serializer()),
            cancelFrame,
        )
        val cancelEvent = GatewayEventDecoder.decode(cancelNotif.params) as GatewayEvent.RequestCancel
        assertEquals("srq-sud000000001", cancelEvent.payload.id)
        assertEquals("resolved", cancelEvent.payload.reason)
    }

    @Test
    fun `PairUriParser parses compact QR URI with base64url fallback endpoints and rejects bearer tokens`() {
        val altJson = """["https://192.168.1.50:9119","http://100.64.0.12:9119"]"""
        val encodedAlts = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(altJson.toByteArray(StandardCharsets.UTF_8))
        val uri = "hermes://pair?v=1&url=https%3A%2F%2Fhermes.tailnet.ts.net" +
            "&code=K7M9-P4Q2&server_id=0123456789abcdef0123456789abcdef" +
            "&name=Aurora%20Host&scope=profile%3Awork&spki=SjgiCkgBIx66iAYCyiHF90zj31jVf4avQBq%2F6mNJ09E%3D" +
            "&e=$encodedAlts"

        val parsed = PairUriParser.parse(uri)
        assertEquals("1", parsed.version)
        assertEquals("https://hermes.tailnet.ts.net", parsed.primaryUrl)
        assertEquals("K7M9-P4Q2", parsed.pairCode)
        assertEquals("Aurora Host", parsed.serverName)
        assertEquals("profile:work", parsed.profileScope)
        assertEquals(3, parsed.endpoints.size)
        assertEquals(EndpointKind.TAILSCALE, parsed.endpoints[0].kind)
        assertEquals(EndpointKind.LAN, parsed.endpoints[1].kind)
        assertEquals(EndpointKind.TAILSCALE, parsed.endpoints[2].kind)
        assertFalse("toString() must redact pairCode", parsed.toString().contains("K7M9-P4Q2"))

        try {
            PairUriParser.parse(
                "hermes://pair?v=1&url=https%3A%2F%2Fhermes.ts.net&code=K7M9-P4Q2&server_id=abc&bearer_token=hm_dev_a1b2c3d4e5f6_secret"
            )
            fail("Expected PairUriParser to reject URI carrying bearer_token")
        } catch (_: PairUriParseException) {
            // Expected
        }
    }
}
