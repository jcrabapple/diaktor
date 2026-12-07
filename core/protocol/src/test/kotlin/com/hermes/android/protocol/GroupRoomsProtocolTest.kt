package com.hermes.android.protocol

import com.hermes.android.protocol.model.GatewayEvent
import com.hermes.android.protocol.model.GatewayEventDecoder
import com.hermes.android.protocol.model.GroupsApproveParams
import com.hermes.android.protocol.model.GroupsCapabilitiesResult
import com.hermes.android.protocol.model.GroupsContextParams
import com.hermes.android.protocol.model.GroupsCreateParams
import com.hermes.android.protocol.model.GroupsLogResult
import com.hermes.android.protocol.model.GroupsSendParams
import com.hermes.android.protocol.model.GroupsSendUserPayload
import com.hermes.android.protocol.model.GroupsStateResult
import com.hermes.android.protocol.model.RawEventEnvelope
import com.hermes.android.protocol.model.RoomAttachmentBytes
import com.hermes.android.protocol.model.RoomAttachmentManifestItem
import com.hermes.android.protocol.model.RoomMemberInput
import com.hermes.android.protocol.model.RoomPendingAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

class GroupRoomsProtocolTest {

    @Test
    fun `groups capabilities and state decode tolerant payloads`() {
        val capJson = """
            {
              "protocol_version": 2,
              "driver": true,
              "persistent_process": true,
              "authority_gateway_id": "gw-1",
              "room_link": {"enabled": false, "reason": "disabled"},
              "features": ["room_identity", "monotonic_log"],
              "methods": ["groups.list", "groups.create", "groups.send", "groups.approve"],
              "max_log_limit": 500,
              "seatable_profiles": ["default", "coder", "reviewer"]
            }
        """.trimIndent()
        val cap = HermesJson.decodeFromString(GroupsCapabilitiesResult.serializer(), capJson)
        assertTrue(cap.driver)
        assertEquals(listOf("default", "coder", "reviewer"), cap.seatableProfiles)

        val stateJson = """
            {
              "room": {
                "room_id": "room-1",
                "name": "Architecture Council",
                "members": [
                  {"member_id": "m1", "profile": "architect", "handle": "architect", "display_name": "Architect"},
                  {"member_id": "m2", "profile": "reviewer", "handle": "reviewer", "display_name": "Reviewer"}
                ],
                "authority_gateway_id": "gw-1",
                "authority_epoch": 2,
                "revision": 4,
                "created_at": 1700000000.0,
                "updated_at": 1700000010.0,
                "latest_seq": 12
              },
              "driver_status": {
                "running": true,
                "working": true,
                "blocked": true,
                "counts": {"running": 1, "blocked": 1},
                "pending_actions": [
                  {
                    "kind": "approval",
                    "member_id": "m1",
                    "task_id": "t-1",
                    "execution_generation": 3,
                    "request_id": "req-99",
                    "command": "rm -rf build/",
                    "description": "Clean build artifacts",
                    "choices": ["once", "deny"]
                  }
                ],
                "member_activity": [
                  {
                    "member_id": "m1",
                    "status": "running",
                    "thread_id": "th-1",
                    "round_index": 0,
                    "started_at": 1700000005.0,
                    "tool": "terminal"
                  }
                ],
                "peer_routes": []
              },
              "context": {
                "purpose": "Review wave architecture",
                "notes": "Focus on security invariants",
                "routing": "lead",
                "lead_member_id": "m1"
              },
              "change_events": true
            }
        """.trimIndent()

        val state = HermesJson.decodeFromString(GroupsStateResult.serializer(), stateJson)
        assertEquals("Architecture Council", state.room.name)
        assertEquals(2, state.room.authorityEpoch)
        assertEquals("lead", state.context?.routing)
        assertEquals("m1", state.context?.leadMemberId)
        val ds = state.driverStatus!!
        assertTrue(ds.working)
        assertEquals(1, ds.memberActivity.size)
        assertEquals("terminal", ds.memberActivity.first().tool)

        val action = RoomPendingAction.fromJson(ds.pendingActions.first())!!
        assertEquals("approval", action.kind)
        assertEquals("m1", action.memberId)
        assertEquals(3, action.executionGeneration)
        assertEquals("req-99", action.requestId)
        assertEquals(listOf("once", "deny"), action.choices)
    }

    @Test
    fun `groups send and create omit null optional keys for strict gateway validation`() {
        val sendParams = GroupsSendParams(
            roomId = "room-1",
            eventId = "evt-123",
            payload = GroupsSendUserPayload(
                text = "@reviewer check this",
                threadId = "th-1",
                attachments = listOf(
                    RoomAttachmentManifestItem(
                        attachmentId = "att_0123456789abcdef0123456789abcdef",
                        kind = "image",
                        name = "shot.png",
                        size = 2048,
                        mime = "image/png",
                    )
                ),
            ),
        )
        val sendObj = HermesJson.encodeToJsonElement(GroupsSendParams.serializer(), sendParams).jsonObject
        assertFalse(sendObj.containsKey("profile"))
        assertEquals(setOf("room_id", "event_id", "payload"), sendObj.keys)

        val createParams = GroupsCreateParams(
            roomId = "room-2",
            name = "Triage",
            members = listOf(
                RoomMemberInput(memberId = "m1", profile = "coder", handle = "coder", displayName = "Coder"),
                RoomMemberInput(memberId = "m2", profile = "qa", handle = "qa", displayName = "QA"),
            ),
        )
        val createObj = HermesJson.encodeToJsonElement(GroupsCreateParams.serializer(), createParams).jsonObject
        assertFalse(createObj.containsKey("profile"))
        assertFalse(createObj.containsKey("authority_gateway_id"))

        val contextParams = GroupsContextParams(
            roomId = "room-1",
            eventId = "ctx-1",
            purpose = "Ship fast",
            notes = "",
            routing = "everyone",
        )
        val ctxObj = HermesJson.encodeToJsonElement(GroupsContextParams.serializer(), contextParams).jsonObject
        assertFalse(ctxObj.containsKey("lead_member_id"))

        val approveParams = GroupsApproveParams(
            roomId = "room-1",
            memberId = "m1",
            taskId = "t-1",
            executionGeneration = 2,
            choice = "once",
            requestId = "req-99",
        )
        val appObj = HermesJson.encodeToJsonElement(GroupsApproveParams.serializer(), approveParams).jsonObject
        assertEquals("once", appObj["choice"]?.toString()?.trim('"'))
    }

    @Test
    fun `groups changed event and log decode cleanly and attachment bytes redact base64`() {
        val raw = RawEventEnvelope(
            type = "groups.changed",
            sessionId = "",
            payload = HermesJson.parseToJsonElement(
                """{"room_ids":["room-1","room-2"],"broadcast_id":"b-7"}"""
            ) as JsonObject,
        )
        val decoded = GatewayEventDecoder.decode(raw) as GatewayEvent.GroupsChanged
        assertEquals(listOf("room-1", "room-2"), decoded.payload.roomIds)
        assertEquals("b-7", decoded.payload.broadcastId)

        val logJson = """
            {
              "events": [
                {
                  "room_id": "room-1",
                  "seq": 1,
                  "event_id": "user:abc",
                  "kind": "message.user",
                  "actor": {"kind": "user", "id": "desktop"},
                  "authority_epoch": 1,
                  "payload": {"text": "Hello bots", "thread_id": "th-1"},
                  "created_at": 1700000001.0
                },
                {
                  "room_id": "room-1",
                  "seq": 2,
                  "event_id": "mem:def",
                  "kind": "message.member",
                  "actor": {"kind": "member", "id": "m1", "profile": "coder", "display_name": "Coder"},
                  "authority_epoch": 1,
                  "payload": {"text": "On it!", "thread_id": "th-1", "round_index": 0},
                  "created_at": 1700000002.0
                }
              ],
              "cursor": 2,
              "latest_seq": 2,
              "has_more": false,
              "authority": {"gateway_id": "gw-1", "epoch": 1}
            }
        """.trimIndent()
        val log = HermesJson.decodeFromString(GroupsLogResult.serializer(), logJson)
        assertEquals(2, log.events.size)
        assertEquals("message.member", log.events[1].kind)
        assertEquals("Coder", log.events[1].actor.displayName)

        val bytes = RoomAttachmentBytes(
            attachmentId = "att_1",
            kind = "image",
            name = "a.png",
            size = 4,
            mime = "image/png",
            dataBase64 = "SECRET_PAYLOAD_BYTES",
        )
        assertFalse(bytes.toString().contains("SECRET_PAYLOAD_BYTES"))
    }
}
