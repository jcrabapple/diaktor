package com.hermes.android.protocol

import com.hermes.android.protocol.model.A2uiSurfaceReducer
import com.hermes.android.protocol.model.AgentScreen
import com.hermes.android.protocol.model.SHOW_UI_TOOL
import com.hermes.android.protocol.model.buildAgentScreenActionPayload
import com.hermes.android.protocol.model.compactAgentScreenHistory
import com.hermes.android.protocol.model.formatAgentScreenTapMessage
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentScreenModelsTest {

    @Test
    fun `parses direct phone_show_ui and bridged tool_call payloads`() {
        val directJson = """
            {
              "wait": true,
              "messages": [
                {"version":"v0.9","createSurface":{"surfaceId":"s1"}},
                {"version":"v0.9","updateComponents":{"surfaceId":"s1","components":[
                  {"id":"root","component":"Text","text":"Hello"}
                ]}}
              ]
            }
        """.trimIndent()
        val direct = AgentScreen.fromArgsJson(SHOW_UI_TOOL, directJson)
        assertNotNull(direct)
        assertEquals(setOf("s1"), direct!!.surfaceIds)
        assertTrue(direct.wait)
        assertNull(direct.layoutProblem)

        val bridgedJson = """
            {
              "name": "phone_show_ui",
              "arguments": {
                "wait": false,
                "messages": [
                  {"version":"v0.9","createSurface":{"surfaceId":"s2"}}
                ]
              }
            }
        """.trimIndent()
        val bridged = AgentScreen.fromArgsJson("tool_call", bridgedJson)
        assertNotNull(bridged)
        assertEquals(setOf("s2"), bridged!!.surfaceIds)
        assertFalse(bridged.wait)

        assertNull(AgentScreen.fromArgsJson("terminal", directJson))
    }

    @Test
    fun `detects cyclic component graphs before rendering`() {
        val cyclicJson = """
            {
              "messages": [
                {"version":"v0.9","createSurface":{"surfaceId":"loop"}},
                {"version":"v0.9","updateComponents":{"surfaceId":"loop","components":[
                  {"id":"root","component":"Column","children":["a"]},
                  {"id":"a","component":"Column","children":["b"]},
                  {"id":"b","component":"Column","children":["a"]}
                ]}}
              ]
            }
        """.trimIndent()
        val screen = AgentScreen.fromArgsJson(SHOW_UI_TOOL, cyclicJson)
        assertNotNull(screen)
        assertNotNull(screen!!.layoutProblem)
        assertTrue(screen.layoutProblem!!.contains("contains itself"))
    }

    @Test
    fun `reduces surfaces, resolves JSON pointer bindings, and handles deleteSurface`() {
        val messages = listOf(
            """{"version":"v0.9","createSurface":{"surfaceId":"form"}}""",
            """{"version":"v0.9","updateComponents":{"surfaceId":"form","components":[{"id":"root","component":"Text","text":{"path":"/user/name"}}]}}""",
            """{"version":"v0.9","updateDataModel":{"surfaceId":"form","path":"/user/name","value":"Jason"}}""",
        )
        val surfaces = A2uiSurfaceReducer.reduce(messages)
        val surface = surfaces["form"]
        assertNotNull(surface)
        val textProp = surface!!.components["root"]?.get("text")
        assertEquals("Jason", A2uiSurfaceReducer.resolveString(textProp, surface.dataModel))

        val deleted = A2uiSurfaceReducer.reduce(messages + """{"version":"v0.9","deleteSurface":{"surfaceId":"form"}}""")
        assertTrue(deleted.isEmpty())
    }

    @Test
    fun `compacts superseded updates and formats tap message`() {
        val compacted = compactAgentScreenHistory(
            listOf(
                """{"version":"v0.9","createSurface":{"surfaceId":"s1"}}""",
                """{"version":"v0.9","updateComponents":{"surfaceId":"s1","components":[{"id":"root","component":"Text","text":"v1"}]}}""",
                """{"version":"v0.9","updateComponents":{"surfaceId":"s1","components":[{"id":"root","component":"Text","text":"v2"}]}}""",
                """{"version":"v0.9","updateDataModel":{"surfaceId":"s1","path":"/count","value":1}}""",
                """{"version":"v0.9","updateDataModel":{"surfaceId":"s1","path":"/count","value":2}}""",
            ),
        )
        assertEquals(3, compacted.size)
        val reduced = A2uiSurfaceReducer.reduce(compacted)
        assertEquals(
            "v2",
            A2uiSurfaceReducer.resolveString(reduced["s1"]!!.components["root"]!!["text"], reduced["s1"]!!.dataModel),
        )
        assertEquals(2.0, A2uiSurfaceReducer.resolveDouble(buildJsonObject { put("path", "/count") }, reduced["s1"]!!.dataModel))

        val payload = buildAgentScreenActionPayload(
            eventName = "approve_format",
            context = buildJsonObject { put("file", "Main.kt") },
            data = JsonObject(mapOf("checked" to JsonPrimitive(true))),
        )
        val message = formatAgentScreenTapMessage(payload)
        assertTrue(message.startsWith("Tapped “approve_format” on the screen you showed:"))
        assertTrue(message.contains("Main.kt"))
        assertTrue(message.contains("checked"))
    }
}
