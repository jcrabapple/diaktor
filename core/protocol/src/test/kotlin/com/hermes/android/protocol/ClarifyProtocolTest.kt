package com.hermes.android.protocol

import com.hermes.android.protocol.model.ClarifyRespondParams
import com.hermes.android.protocol.model.GatewayEvent
import com.hermes.android.protocol.model.GatewayEventDecoder
import com.hermes.android.protocol.model.RawEventEnvelope
import com.hermes.android.protocol.model.SessionSnapshotResult
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClarifyProtocolTest {

    @Test
    fun gatewayEventDecoderDecodesClarifyRequestAndSettledEvents() {
        val rawClarify = HermesJson.decodeFromString(
            RawEventEnvelope.serializer(),
            """
            {
              "session_id": "sess-42",
              "type": "clarify.request",
              "seq": 12,
              "replay_epoch": "ep-1",
              "payload": {
                "kind": "clarify",
                "prompt_id": "clr-99",
                "execution_generation": 3,
                "question": "Which database backend should we target?",
                "choices": ["SQLite", "PostgreSQL"],
                "multi_select": false
              }
            }
            """.trimIndent(),
        )

        val decoded = GatewayEventDecoder.decode(rawClarify) as GatewayEvent.ClarifyRequest
        assertEquals("sess-42", decoded.meta.sessionId)
        assertEquals("clr-99", decoded.payload.promptId)
        assertEquals(3, decoded.payload.executionGeneration)
        assertEquals("Which database backend should we target?", decoded.payload.question)
        assertEquals(listOf("SQLite", "PostgreSQL"), decoded.payload.choices)
        assertEquals(false, decoded.payload.multiSelect)

        val rawSettled = HermesJson.decodeFromString(
            RawEventEnvelope.serializer(),
            """
            {
              "session_id": "sess-42",
              "type": "clarify.settled",
              "seq": 13,
              "replay_epoch": "ep-1",
              "payload": {
                "prompt_id": "clr-99",
                "execution_generation": 3
              }
            }
            """.trimIndent(),
        )
        val settled = GatewayEventDecoder.decode(rawSettled) as GatewayEvent.PromptSettled
        assertEquals("clarify", settled.kind)
        assertEquals("clr-99", settled.payload.promptId)
        assertEquals(3, settled.payload.executionGeneration)
    }

    @Test
    fun sessionSnapshotResultDecodesPendingClarifyPrompts() {
        val snapshot = HermesJson.decodeFromString(
            SessionSnapshotResult.serializer(),
            """
            {
              "session_id": "rt-1",
              "stored_session_id": "sess-1",
              "running": true,
              "prompts": [
                {
                  "kind": "clarify",
                  "prompt_id": "clr-7",
                  "execution_generation": 2,
                  "question": "Deploy to staging or production?",
                  "choices": ["Staging", "Production"],
                  "multi_select": false
                }
              ]
            }
            """.trimIndent(),
        )
        assertEquals(1, snapshot.prompts.size)
        assertEquals("clarify", snapshot.prompts[0].kind)
        assertEquals("clr-7", snapshot.prompts[0].promptId)
        assertEquals("Deploy to staging or production?", snapshot.prompts[0].question)
    }

    @Test
    fun clarifyRespondParamsSerializesExactClosedKeySetWhenProfileNull() {
        val params = ClarifyRespondParams(
            sessionId = "sess-1",
            executionGeneration = 4,
            promptId = "clr-1",
            answer = JsonPrimitive("PostgreSQL"),
        )
        val encoded = HermesJson.encodeToJsonElement(ClarifyRespondParams.serializer(), params).jsonObject
        assertEquals(
            setOf("session_id", "execution_generation", "prompt_id", "answer"),
            encoded.keys,
        )
        assertFalse("profile should be omitted when null", "profile" in encoded)
        assertTrue(encoded["answer"] is JsonPrimitive)
    }
}
