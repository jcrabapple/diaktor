package com.hermes.android.protocol

import com.hermes.android.protocol.model.CronJobSummary
import com.hermes.android.protocol.model.McpServersResponse
import com.hermes.android.protocol.model.MemoryStatusResponse
import com.hermes.android.protocol.model.PluginHubResponse
import com.hermes.android.protocol.model.SessionListResponse
import com.hermes.android.protocol.model.SkillSummary
import kotlinx.serialization.builtins.ListSerializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ControlPlaneModelsTest {

    @Test
    fun decodesRealHermesCronJobWithStructuredScheduleObject() {
        val raw = """
            [
              {
                "id": "job_daily",
                "name": "Daily Summary",
                "schedule": {"kind": "cron", "expr": "0 21 * * *", "display": "At 21:00 every day"},
                "schedule_display": "At 21:00 every day",
                "prompt": "Summarize today's notes",
                "state": "active",
                "enabled": true,
                "next_run_at": "2026-11-26T21:00:00Z",
                "deliver": "local"
              }
            ]
        """.trimIndent()
        val jobs = HermesJson.decodeFromString(ListSerializer(CronJobSummary.serializer()), raw)
        assertEquals(1, jobs.size)
        assertEquals("At 21:00 every day", jobs[0].displaySchedule)
        assertEquals("0 21 * * *", jobs[0].rawScheduleExpr)
        assertFalse(jobs[0].isPausedEffective)
    }

    @Test
    fun decodesRealHermesPluginsHubWithRuntimeStatusAndOrphans() {
        val raw = """
            {
              "plugins": [
                {
                  "name": "hermes-memory-wiki",
                  "version": "1.2.0",
                  "description": "Memory Wiki dashboard tab",
                  "source": "user",
                  "runtime_status": "enabled",
                  "has_dashboard_manifest": true
                },
                {
                  "name": "sample-disabled",
                  "version": "0.1.0",
                  "description": null,
                  "source": "bundled",
                  "runtime_status": "disabled"
                }
              ],
              "orphan_dashboard_plugins": [
                {"name": "legacy-tab", "label": "Legacy Tab", "description": "Orphan plugin"}
              ]
            }
        """.trimIndent()
        val hub = HermesJson.decodeFromString(PluginHubResponse.serializer(), raw)
        assertEquals(2, hub.plugins.size)
        assertTrue(hub.plugins[0].isEnabled)
        assertFalse(hub.plugins[1].isEnabled)
        assertEquals(1, hub.orphanDashboardPlugins.size)
        assertEquals("Legacy Tab", hub.orphanDashboardPlugins[0].effectiveTitle)
    }

    @Test
    fun decodesRealHermesMcpSkillsMemoryAndSessionsPayloads() {
        val mcpRaw = """
            {
              "servers": [
                {
                  "name": "open-knowledge",
                  "transport": "http",
                  "url": "https://kb.local/mcp",
                  "auth": {"kind": "header"},
                  "enabled": true,
                  "tools": ["search", "read", "write"],
                  "source": "config"
                }
              ]
            }
        """.trimIndent()
        val mcp = HermesJson.decodeFromString(McpServersResponse.serializer(), mcpRaw)
        assertEquals(1, mcp.servers.size)
        assertEquals(3, mcp.servers[0].toolCount)

        val skillsRaw = """
            [
              {"name": "android-build", "description": null, "category": null, "enabled": true, "locked": false, "usage": 4, "provenance": "agent"}
            ]
        """.trimIndent()
        val skills = HermesJson.decodeFromString(ListSerializer(SkillSummary.serializer()), skillsRaw)
        assertEquals(1, skills.size)
        assertEquals("general", skills[0].category)

        val memRaw = """
            {
              "active": "",
              "providers": [
                {"name": "hindsight", "description": "Long-term memory", "available": true, "configured": true, "missing": false}
              ],
              "builtin_files": {"memory": 4096, "user": 1024}
            }
        """.trimIndent()
        val mem = HermesJson.decodeFromString(MemoryStatusResponse.serializer(), memRaw)
        assertEquals(4096L, mem.builtinFiles["memory"])
        assertTrue(mem.providers[0].isReady)

        val sessionsRaw = """
            {
              "sessions": [
                {
                  "id": "sess_abc123",
                  "title": "Home server audit",
                  "preview": "All services healthy",
                  "last_active": 1764178800.0,
                  "message_count": 6,
                  "pinned": 1,
                  "archived": 0,
                  "unread": 1
                }
              ],
              "total": 1,
              "limit": 25,
              "offset": 0
            }
        """.trimIndent()
        val list = HermesJson.decodeFromString(SessionListResponse.serializer(), sessionsRaw)
        assertEquals(1, list.items.size)
        assertTrue(list.items[0].pinned)
        assertFalse(list.items[0].archived)
        assertTrue(list.items[0].unread)
    }
}
