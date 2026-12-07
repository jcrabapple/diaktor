package com.hermes.android.protocol

import com.hermes.android.protocol.client.HermesRestClient
import com.hermes.android.protocol.model.ConfigSchemaResponse
import com.hermes.android.protocol.model.EndpointDescriptor
import com.hermes.android.protocol.model.EndpointKind
import com.hermes.android.protocol.model.EnvVarUpdateBody
import com.hermes.android.protocol.model.GatewayEvent
import com.hermes.android.protocol.model.GatewayEventDecoder
import com.hermes.android.protocol.model.ProfilesCreateParams
import com.hermes.android.protocol.model.ProfilesSetAssetParams
import com.hermes.android.protocol.model.ProjectsTreeResult
import com.hermes.android.protocol.model.PromptReplaceQueuedParams
import com.hermes.android.protocol.model.PromptSubmitParams
import com.hermes.android.protocol.model.RawEventEnvelope
import com.hermes.android.protocol.model.SessionAccountUsage
import com.hermes.android.protocol.auth.DeviceCredential
import com.hermes.android.protocol.auth.InMemoryDeviceCredentialStore
import com.hermes.android.protocol.security.SecretRedactor
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ParityRoadmapProtocolTest {

    @Test
    fun parityDtosSerializeCleanlyAndRedactSecrets() {
        val envUpdate = EnvVarUpdateBody(key = "OPENAI_API_KEY", value = "sk-super-secret-value-12345", profile = "work")
        assertFalse(envUpdate.toString().contains("sk-super-secret"))
        assertTrue(envUpdate.toString().contains(SecretRedactor.REDACTED))

        val asset = ProfilesSetAssetParams(name = "coder", data = "data:image/png;base64,AAAA")
        assertFalse(asset.toString().contains("AAAA"))

        val createParams = ProfilesCreateParams(name = "ops", description = "Ops bot", cloneFrom = "default")
        val createJson = HermesJson.encodeToJsonElement(ProfilesCreateParams.serializer(), createParams).jsonObject
        assertEquals("ops", (createJson["name"] as JsonPrimitive).content)
        assertEquals("default", (createJson["clone_from"] as JsonPrimitive).content)
        assertFalse("soul omitted when null", "soul" in createJson)

        val replace = PromptReplaceQueuedParams(
            sessionId = "s1",
            admissionId = "adm-1",
            submissionId = "sub-2",
            text = "Edited prompt",
        )
        val replaceJson = HermesJson.encodeToJsonElement(PromptReplaceQueuedParams.serializer(), replace).jsonObject
        assertEquals("adm-1", (replaceJson["admission_id"] as JsonPrimitive).content)
        assertEquals("sub-2", (replaceJson["submission_id"] as JsonPrimitive).content)

        val submitTruncate = PromptSubmitParams(
            sessionId = "s1",
            text = "Regenerated prompt",
            truncateBeforeRowId = 42L,
            confirmTruncate = true,
        )
        val submitJson = HermesJson.encodeToJsonElement(PromptSubmitParams.serializer(), submitTruncate).jsonObject
        assertEquals("42", (submitJson["truncate_before_row_id"] as JsonPrimitive).content)
        assertEquals("true", (submitJson["confirm_truncate"] as JsonPrimitive).content)
    }

    @Test
    fun decodesProjectsTreeAccountUsageAndGatewayNotifications() {
        val tree = HermesJson.decodeFromString(
            ProjectsTreeResult.serializer(),
            """
            {
              "projects": [
                {
                  "id": "proj-1",
                  "label": "Diaktor",
                  "path": "/home/jason/projects/hermes-android",
                  "sessionCount": 4,
                  "sessionIds": ["s1", "s2"]
                }
              ],
              "active_id": "proj-1"
            }
            """.trimIndent(),
        )
        assertEquals("proj-1", tree.activeId)
        assertEquals(1, tree.projects.size)
        assertEquals(listOf("s1", "s2"), tree.projects.first().sessionIds)

        val usage = HermesJson.decodeFromString(
            SessionAccountUsage.serializer(),
            """
            {
              "lines": ["OpenRouter: 72% remaining (resets in 3h)"],
              "nous_lines": ["Nous Plan: $14.50 / $20.00"],
              "nous_route": true,
              "nous_usage": {
                "available": true,
                "plan_name": "Pro",
                "renews_display": "May 1",
                "total_spendable_usd": 14.5,
                "plan_bar": {"label": "Monthly Plan", "remaining_usd": 14.5, "total_usd": 20.0, "spent_usd": 5.5}
              }
            }
            """.trimIndent(),
        )
        assertTrue(usage.nousRoute)
        assertEquals("Pro", usage.nousUsage?.planName)
        assertEquals(14.5, usage.nousUsage?.planBar?.remainingUsd ?: 0.0, 0.01)

        val showEnv = HermesJson.decodeFromString(
            RawEventEnvelope.serializer(),
            """{"session_id":"s1","type":"notification.show","payload":{"text":"Low disk space","level":"warn","kind":"sticky","key":"disk"}}""",
        )
        val showEvt = GatewayEventDecoder.decode(showEnv) as GatewayEvent.NotificationShow
        assertEquals("Low disk space", showEvt.payload.text)
        assertEquals("disk", showEvt.payload.key)

        val clearEnv = HermesJson.decodeFromString(
            RawEventEnvelope.serializer(),
            """{"session_id":"s1","type":"notification.clear","payload":{"key":"disk","scope":"account"}}""",
        )
        val clearEvt = GatewayEventDecoder.decode(clearEnv) as GatewayEvent.NotificationClear
        assertEquals("disk", clearEvt.payload.key)

        val clearAllEnv = HermesJson.decodeFromString(
            RawEventEnvelope.serializer(),
            """{"session_id":"s1","type":"notification.clear","payload":{"scope":"all"}}""",
        )
        val clearAllEvt = GatewayEventDecoder.decode(clearAllEnv) as GatewayEvent.NotificationClear
        assertEquals(null, clearAllEvt.payload.key)
        assertEquals("all", clearAllEvt.payload.scope)

        val rawCfg = com.hermes.android.protocol.model.ConfigRawResponse(yaml = "api_key: super-secret-yaml")
        assertEquals("api_key: super-secret-yaml", rawCfg.effectiveYaml)
        assertFalse(rawCfg.toString().contains("super-secret-yaml"))

        val rawUpd = com.hermes.android.protocol.model.ConfigRawUpdateBody(yamlText = "token: super-secret-token")
        assertFalse(rawUpd.toString().contains("super-secret-token"))

        val cfgSet = com.hermes.android.protocol.model.SessionConfigSetParams(
            sessionId = "s1",
            key = "service_tier",
            value = JsonPrimitive("fast"),
            profile = "work",
        )
        val cfgSetJson = HermesJson.encodeToJsonElement(
            com.hermes.android.protocol.model.SessionConfigSetParams.serializer(),
            cfgSet,
        ).jsonObject
        assertEquals("service_tier", (cfgSetJson["key"] as JsonPrimitive).content)
        assertEquals("fast", (cfgSetJson["value"] as JsonPrimitive).content)
    }

    @Test
    fun restClientExecutesProfileSoulGitConfigEnvAndFileWriteRoutes() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val baseUrl = server.url("/").toString().trimEnd('/')
            val endpoint = EndpointDescriptor(url = baseUrl, kind = EndpointKind.LAN)
            val store = InMemoryDeviceCredentialStore().apply {
                saveCredential(
                    DeviceCredential(
                        serverId = "srv-1",
                        deviceId = "dev_112233445566",
                        bearerToken = "tok-abc",
                        defaultProfile = "default",
                        profileScope = "host",
                    )
                )
            }
            val client = HermesRestClient(store, allowLoopbackCleartext = true)

            server.enqueue(MockResponse().setBody("""{"content":"# Soul\nBe concise.","exists":true}"""))
            val soul = client.getProfileSoul("srv-1", endpoint, "coder", allowInsecureLan = true)
            assertTrue(soul.exists)
            assertTrue(soul.content.contains("Be concise"))
            assertEquals("/api/profiles/coder/soul", server.takeRequest().path)

            server.enqueue(MockResponse().setBody("""{"ok":true,"commit":"abc123"}"""))
            val commit = client.gitCommit("srv-1", endpoint, message = "feat: ship parity", push = false, repoPath = "/repo", allowInsecureLan = true)
            assertTrue(commit.ok)
            assertEquals("abc123", commit.commit)
            assertEquals("/api/git/review/commit", server.takeRequest().path)

            server.enqueue(MockResponse().setBody("""{"fields":[{"path":"model.default","label":"Default Model","category":"model","type":"string"}],"category_order":["model"]}"""))
            val schema: ConfigSchemaResponse = client.getConfigSchema("srv-1", endpoint, allowInsecureLan = true)
            assertEquals(1, schema.fields.size)
            assertEquals("model.default", schema.fields.first().effectiveKey)
            assertEquals("/api/config/schema", server.takeRequest().path)

            server.enqueue(MockResponse().setBody("""{"ok":true,"path":"/repo/hello.txt"}"""))
            val writeRes = client.writeWorkspaceTextFile("srv-1", endpoint, path = "/repo/hello.txt", content = "hi", allowInsecureLan = true)
            assertTrue(writeRes.ok)
            assertEquals("/api/fs/write-text", server.takeRequest().path)

            server.enqueue(MockResponse().setBody("""{"OPENAI_API_KEY":{"label":"OpenAI","category":"providers","is_set":true,"is_password":true,"masked":"sk-...42"}}"""))
            val envs = client.listEnvVars("srv-1", endpoint, allowInsecureLan = true)
            assertEquals(1, envs.size)
            assertEquals("OPENAI_API_KEY", envs.first().key)
            assertEquals("/api/env", server.takeRequest().path)

            server.enqueue(MockResponse().setBody("""{"fields":{"model.default":{"label":"Default Model","category":"model","type":"string"}},"category_order":["model"]}"""))
            val schemaObj: ConfigSchemaResponse = client.getConfigSchema("srv-1", endpoint, allowInsecureLan = true)
            assertEquals(1, schemaObj.fields.size)
            assertEquals("model.default", schemaObj.fields.first().effectiveKey)
            assertEquals("/api/config/schema", server.takeRequest().path)

            server.enqueue(MockResponse().setBody("""{"yaml":"model:\n  default: claude\n","path":"/home/.hermes/config.yaml"}"""))
            val rawGet = client.getConfigRaw("srv-1", endpoint, allowInsecureLan = true)
            assertTrue(rawGet.effectiveYaml.contains("claude"))
            assertEquals("/api/config/raw", server.takeRequest().path)

            server.enqueue(MockResponse().setBody("""{"ok":true}"""))
            client.updateConfigRaw("srv-1", endpoint, yamlContent = "model:\n  default: gpt-5\n", allowInsecureLan = true)
            val rawPutReq = server.takeRequest()
            assertEquals("/api/config/raw", rawPutReq.path)
            assertTrue(rawPutReq.body.readUtf8().contains("\"yaml_text\""))

            server.enqueue(MockResponse().setBody("""{"branch":"main","files":[]}"""))
            client.getGitStatus("srv-1", endpoint, cwd = null, allowInsecureLan = true)
            assertEquals("/api/git/status?path=.", server.takeRequest().path)

            server.enqueue(MockResponse().setBody("""{"diff":"--- a\n+++ b"}"""))
            client.getGitFileDiff("srv-1", endpoint, path = "README.md", cwd = "/repo", allowInsecureLan = true)
            assertEquals("/api/git/file-diff?path=%2Frepo&file=README.md", server.takeRequest().path)

            server.enqueue(MockResponse().setBody("""{"ok":true}"""))
            client.gitStageFile("srv-1", endpoint, file = "README.md", repoPath = null, allowInsecureLan = true)
            val stageReq = server.takeRequest()
            assertEquals("/api/git/review/stage", stageReq.path)
            assertTrue(stageReq.body.readUtf8().contains("\"path\":\".\""))

            server.enqueue(MockResponse().setBody("""{"ok":true,"path":"/repo/upload.bin","size":4}"""))
            val uploaded = client.uploadManagedFileStream(
                serverId = "srv-1",
                endpoint = endpoint,
                targetPath = "/repo/upload.bin",
                fileName = "evil\"\r\nX-Injected: 1.bin",
                bytes = byteArrayOf(1, 2, 3, 4),
                allowInsecureLan = true,
            )
            assertTrue(uploaded.ok)
            val uploadReq = server.takeRequest()
            assertEquals("/api/files/upload-stream", uploadReq.path)
            val uploadBody = uploadReq.body.readUtf8()
            assertFalse("CRLF injection must be stripped from filename", uploadBody.contains("\r\nX-Injected"))
            assertFalse("Quote breakout must be stripped from filename", uploadBody.contains("evil\""))
            assertTrue(uploadReq.getHeader("Content-Type")?.contains("multipart/form-data") == true)

            client.close()
        } finally {
            server.shutdown()
        }
    }
}
