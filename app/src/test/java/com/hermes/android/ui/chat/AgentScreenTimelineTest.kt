package com.hermes.android.ui.chat

import com.hermes.android.database.entity.TimelineItemEntity
import com.hermes.android.protocol.model.SHOW_UI_TOOL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentScreenTimelineTest {

    private fun toolItem(
        id: String,
        argsJson: String,
        toolName: String = SHOW_UI_TOOL,
        summary: String? = null,
        createdAt: Long = 1L,
    ) = TimelineItemEntity(
        serverId = "srv-1",
        profileName = "default",
        sessionId = "sess-1",
        itemId = id,
        role = "tool",
        itemKind = "tool_call",
        content = "",
        toolName = toolName,
        toolCallId = id,
        toolArgsJson = argsJson,
        toolResultSummary = summary,
        createdAt = createdAt,
    )

    private fun userItem(id: String, text: String, createdAt: Long = 10L) = TimelineItemEntity(
        serverId = "srv-1",
        profileName = "default",
        sessionId = "sess-1",
        itemId = id,
        role = "user",
        itemKind = "text",
        content = text,
        createdAt = createdAt,
    )

    @Test
    fun `merges surface updates onto owner card and locks historical or moved-on cards`() {
        val createArgs = """
            {
              "messages": [
                {"version":"v0.9","createSurface":{"surfaceId":"card1"}},
                {"version":"v0.9","updateComponents":{"surfaceId":"card1","components":[
                  {"id":"root","component":"QuickApproval","title":"Deploy?","approveAction":{"event":{"name":"approve"}},"denyAction":{"event":{"name":"deny"}}}
                ]}}
              ]
            }
        """.trimIndent()
        val updateArgs = """
            {
              "messages": [
                {"version":"v0.9","updateDataModel":{"surfaceId":"card1","path":"/note","value":"updated"}}
              ]
            }
        """.trimIndent()

        val items = listOf(
            toolItem("call-1", createArgs, createdAt = 1L),
            toolItem("call-2", updateArgs, createdAt = 2L),
        )

        val openViews = collectTimelineAgentScreens(items)
        assertEquals(1, openViews.size)
        val view = openViews["call-1"]!!
        assertEquals("call-2", view.latestItem.itemId)
        assertEquals(3, view.screen.messages.size)
        assertTrue(view.allowsInput)

        // Once answered, the card locks read-only.
        val answeredViews = collectTimelineAgentScreens(items, answeredCallIds = setOf("call-2"))
        assertFalse(answeredViews["call-1"]!!.allowsInput)

        // Once the user sends another message after it, the card locks read-only.
        val movedOnViews = collectTimelineAgentScreens(items + userItem("u-1", "Never mind"))
        assertFalse(movedOnViews["call-1"]!!.allowsInput)
    }
}
