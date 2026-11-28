package com.hermes.android.protocol

import com.hermes.android.protocol.auth.DeviceCredential
import com.hermes.android.protocol.auth.InMemoryDeviceCredentialStore
import com.hermes.android.protocol.client.HermesRestClient
import com.hermes.android.protocol.model.CreateCronJobRequest
import com.hermes.android.protocol.model.EndpointDescriptor
import com.hermes.android.protocol.model.EndpointKind
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Bundle4ControlPlaneRestTest {

    @Test
    fun cronCrudSkillSaveHubSearchInstallAndHostLogsWorkOverRest() = runBlocking {
        val seenMethods = mutableListOf<String>()
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                val method = request.method.orEmpty()
                seenMethods += "$method ${path.substringBefore('?')}"
                return when {
                    method == "POST" && path.startsWith("/api/cron/jobs") -> MockResponse()
                        .setResponseCode(200)
                        .addHeader("Content-Type", "application/json")
                        .setBody("""{"id":"job-9","name":"Briefing","schedule":"0 9 * * 1-5","prompt":"Daily summary"}""")
                    method == "PUT" && path.startsWith("/api/cron/jobs/job-9") -> MockResponse()
                        .setResponseCode(200)
                        .addHeader("Content-Type", "application/json")
                        .setBody("""{"id":"job-9","name":"Briefing v2","schedule":"*/15 * * * *","prompt":"Updated"}""")
                    method == "DELETE" && path.startsWith("/api/cron/jobs/job-9") -> MockResponse()
                        .setResponseCode(200)
                        .setBody("{}")
                    method == "PUT" && path.startsWith("/api/skills/content") -> MockResponse()
                        .setResponseCode(200)
                        .setBody("{}")
                    method == "GET" && path.startsWith("/api/skills/hub/search") -> MockResponse()
                        .setResponseCode(200)
                        .addHeader("Content-Type", "application/json")
                        .setBody("""{"results":[{"name":"docker-ops","identifier":"official/docker-ops","description":"Manage containers","source":"official","trust_level":"trusted"}]}""")
                    method == "POST" && path.startsWith("/api/skills/hub/install") -> MockResponse()
                        .setResponseCode(200)
                        .addHeader("Content-Type", "application/json")
                        .setBody("""{"ok":true,"message":"Installed docker-ops"}""")
                    method == "GET" && path.startsWith("/api/logs") -> MockResponse()
                        .setResponseCode(200)
                        .addHeader("Content-Type", "application/json")
                        .setBody("""{"lines":["2026-11-28 INFO Gateway ready","2026-11-28 ERROR Timeout on tool"]}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        try {
            val credStore = InMemoryDeviceCredentialStore().apply {
                saveCredential(DeviceCredential("srv-b4", "dev_112233445566", "hm_dev_112233445566_tok"))
            }
            val client = HermesRestClient(credStore, allowLoopbackCleartext = true)
            val endpoint = EndpointDescriptor(server.url("/").toString().trimEnd('/'), EndpointKind.LAN)

            val created = client.createCronJob(
                serverId = "srv-b4",
                endpoint = endpoint,
                request = CreateCronJobRequest(name = "Briefing", schedule = "0 9 * * 1-5", prompt = "Daily summary"),
                allowInsecureLan = true,
            )
            assertEquals("job-9", created.id)

            val updated = client.updateCronJob(
                serverId = "srv-b4",
                endpoint = endpoint,
                jobId = "job-9",
                updates = mapOf("name" to JsonPrimitive("Briefing v2")),
                allowInsecureLan = true,
            )
            assertEquals("Briefing v2", updated.name)

            client.deleteCronJob("srv-b4", endpoint, "job-9", allowInsecureLan = true)
            client.saveSkillContent("srv-b4", endpoint, "feedecho-dev", "# Updated SKILL", allowInsecureLan = true)

            val hubResp = client.searchSkillsHub("srv-b4", endpoint, "docker", allowInsecureLan = true)
            assertEquals(1, hubResp.results.size)
            assertEquals("official/docker-ops", hubResp.results.first().effectiveIdentifier)

            val installResp = client.installHubSkill("srv-b4", endpoint, "official/docker-ops", allowInsecureLan = true)
            assertTrue(installResp.ok)

            val logsResp = client.getHostLogs("srv-b4", endpoint, file = "gateway", level = "ERROR", allowInsecureLan = true)
            assertEquals(2, logsResp.allLines.size)
            assertTrue(logsResp.allLines[1].contains("Timeout"))

            assertTrue(seenMethods.contains("POST /api/cron/jobs"))
            assertTrue(seenMethods.contains("PUT /api/cron/jobs/job-9"))
            assertTrue(seenMethods.contains("DELETE /api/cron/jobs/job-9"))
            assertTrue(seenMethods.contains("PUT /api/skills/content"))
            assertTrue(seenMethods.contains("GET /api/skills/hub/search"))
            assertTrue(seenMethods.contains("POST /api/skills/hub/install"))
            assertTrue(seenMethods.contains("GET /api/logs"))
        } finally {
            server.shutdown()
        }
    }
}
