package com.hermes.android.ui.chat

import android.app.Application
import android.os.Looper
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.hermes.android.data.repository.SettingsRepository
import com.hermes.android.data.repository.SlashUsageStore
import com.hermes.android.data.repository.ThinkingVerbosity
import com.hermes.android.data.repository.ToolCallVerbosity
import com.hermes.android.database.HermesDatabase
import com.hermes.android.database.HermesDatabaseStore
import com.hermes.android.database.entity.ProfileEntity
import com.hermes.android.database.entity.ServerEntity
import com.hermes.android.database.entity.SessionEntity
import com.hermes.android.database.entity.TimelineItemEntity
import com.hermes.android.os.SharedAttachment
import com.hermes.android.protocol.auth.InMemoryDeviceCredentialStore
import com.hermes.android.protocol.client.HermesRestClient
import com.hermes.android.protocol.model.CompletionItem
import com.hermes.android.protocol.ws.JsonRpcGatewayClient
import com.hermes.android.ui.state.HermesShellViewModel
import com.hermes.android.ui.state.HermesShellViewModelFactory
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ChatPowerUserBundleTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun timelineItem(
        id: String,
        role: String,
        kind: String = "message",
        content: String = "",
        toolName: String? = null,
        toolSummary: String? = null,
        toolArgsJson: String? = null,
    ) = TimelineItemEntity(
        serverId = "srv-1",
        profileName = "default",
        sessionId = "sess-1",
        itemId = id,
        seq = 1L,
        role = role,
        itemKind = kind,
        content = content,
        toolName = toolName,
        toolResultSummary = toolSummary,
        toolArgsJson = toolArgsJson,
        status = "final",
        createdAt = 1L,
        updatedAt = 1L,
    )

    @Test
    fun chatSearchEngine_scansVisibleSurfacesRespectsVerbosityAndSkipsRawToolArgs() {
        val items = listOf(
            timelineItem("u1", "user", content = "Check the Tokyo deploy logs"),
            timelineItem(
                id = "t1",
                role = "tool",
                kind = "tool_call",
                content = "Detailed output mentioning Tokyo",
                toolName = "shell_exec",
                toolSummary = "Checked Tokyo cluster",
                toolArgsJson = """{"secret_cmd":"tokyo_hidden_arg"}""",
            ),
            timelineItem("r1", "assistant", kind = "reasoning", content = "Thinking about Tokyo latency"),
            timelineItem(
                id = "a1",
                role = "assistant",
                content = "<think>Tokyo internal check</think>\nTokyo is green!\nMEDIA:/tmp/tokyo_chart.png",
            ),
        )

        val defaultHits = ChatSearchEngine.findMatches(items, "tokyo")
        assertEquals(5, defaultHits.totalMatches)
        assertEquals(
            listOf(
                "u1" to ChatSearchTarget.CONTENT,
                "t1" to ChatSearchTarget.TOOL,
                "r1" to ChatSearchTarget.REASONING,
                "a1" to ChatSearchTarget.REASONING,
                "a1" to ChatSearchTarget.CONTENT,
            ),
            defaultHits.matches.map { it.itemId to it.target },
        )

        // Hidden raw toolArgsJson must never match.
        assertEquals(0, ChatSearchEngine.findMatches(items, "tokyo_hidden_arg").totalMatches)

        // Verbosity OFF filters out reasoning and tool rows cleanly.
        val proseOnly = ChatSearchEngine.findMatches(
            items = items,
            query = "tokyo",
            thinkingVerbosity = ThinkingVerbosity.OFF,
            toolCallVerbosity = ToolCallVerbosity.OFF,
        )
        assertEquals(2, proseOnly.totalMatches)
        assertEquals(listOf("u1", "a1"), proseOnly.matches.map { it.itemId })
    }

    @Test
    fun chatSearchEngine_navigateWrapsAndHighlightPreservesExistingSpans() {
        assertEquals(-1, ChatSearchEngine.navigate(0, 0, forward = true))
        assertEquals(0, ChatSearchEngine.navigate(-1, 3, forward = true))
        assertEquals(2, ChatSearchEngine.navigate(-1, 3, forward = false))
        assertEquals(0, ChatSearchEngine.navigate(2, 3, forward = true))
        assertEquals(2, ChatSearchEngine.navigate(0, 3, forward = false))

        val base = buildAnnotatedString {
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                append("Hello Hermes world")
            }
        }
        val highlighted = ChatSearchEngine.applyHighlight(base, "hermes", Color.Yellow, Color.Black)
        assertEquals("Hello Hermes world", highlighted.text)
        assertTrue(highlighted.spanStyles.any { it.item.fontWeight == FontWeight.Bold })
        assertTrue(highlighted.spanStyles.any { it.item.background == Color.Yellow && it.start == 6 && it.end == 12 })
    }

    @Test
    fun hostMediaExtractor_parsesDirectivesStripsProseAndBlocksTraversal() {
        val raw = """
            Here is your chart and report:
            MEDIA:/var/tmp/chart.png
            `MEDIA:~/docs/summary.pdf`
            [Audio clip](MEDIA:/tmp/clip.mp3)
            MEDIA:/tmp/../etc/passwd
            MEDIA:relative/nope.png
        """.trimIndent()

        val extracted = HostMediaExtractor.extract(raw)
        assertEquals(3, extracted.size)
        assertEquals("/tmp/clip.mp3", extracted[0].path)
        assertEquals(HostMediaKind.AUDIO, extracted[0].kind)
        assertEquals("/var/tmp/chart.png", extracted[1].path)
        assertEquals(HostMediaKind.IMAGE, extracted[1].kind)
        assertEquals("~/docs/summary.pdf", extracted[2].path)
        assertEquals(HostMediaKind.PDF, extracted[2].kind)

        assertNull(HostMediaExtractor.normalizeHostPath("/tmp/../etc/passwd"))
        assertNull(HostMediaExtractor.normalizeHostPath("relative/file.png"))

        val stripped = HostMediaExtractor.strip(raw)
        assertTrue(stripped.contains("Here is your chart and report:"))
        assertFalse(stripped.contains("/var/tmp/chart.png"))
        assertFalse(stripped.contains("~/docs/summary.pdf"))
        assertFalse(stripped.contains("/tmp/clip.mp3"))
    }

    @Test
    fun slashUsageStore_persistsCountsAndRanksFrequentCommandsFirst() {
        val file = File(tempFolder.newFolder("slash"), "slash_usage.json")
        val store = SlashUsageStore.forFile(file)
        store.recordUse("/compress")
        store.recordUse("/compress")
        store.recordUse("/status")
        store.recordUse("not a slash command")

        // Reload from disk to verify atomic persistence.
        val reloaded = SlashUsageStore.forFile(file)
        val candidates = listOf(
            CompletionItem("/skills", "/skills", "Skills", "command"),
            CompletionItem("/status", "/status", "Status", "command"),
            CompletionItem("/model", "/model", "Model", "command"),
            CompletionItem("/compress", "/compress", "Compress", "command"),
        )
        val ranked = reloaded.rankCompletions(candidates)
        assertEquals(
            listOf("/compress", "/status", "/skills", "/model"),
            ranked.map { it.text },
        )
    }

    @Test
    fun viewModel_ranksSlashSuggestionsByUsageAndIsolatesAttachedLocalImages() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = HermesDatabase.buildInMemory(app)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dsFile = File(tempFolder.newFolder("ds-b1"), "settings.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(scope = scope) { dsFile }
        val slashStore = SlashUsageStore.forFile(File(tempFolder.newFolder("slash-vm"), "slash.json"))
        val sharedDir = tempFolder.newFolder("shared")
        val pastedImg = File(sharedDir, "paste.png").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        val vmStore = ViewModelStore()
        try {
            val store = HermesDatabaseStore(db)
            val credStore = InMemoryDeviceCredentialStore()
            val restClient = HermesRestClient(credStore)
            val gatewayClient = JsonRpcGatewayClient(
                scope = scope,
                credentialStore = credStore,
                restClient = restClient,
                appVersion = "2.2",
            )
            val serverId = "srv-b1"
            db.serverDao().upsertServer(
                ServerEntity(serverId = serverId, serverName = "homelab", deviceId = "dev-1", isActive = true)
            )
            store.upsertProfile(
                ProfileEntity(serverId = serverId, name = "default", displayName = "Default", isDefault = true)
            )
            val now = System.currentTimeMillis()
            store.upsertSession(
                SessionEntity(
                    serverId = serverId,
                    profileName = "default",
                    sessionId = "sess-1",
                    storedSessionId = "sess-1",
                    title = "Chat 1",
                    startedAt = now,
                    lastActiveAt = now,
                )
            )
            store.upsertSession(
                SessionEntity(
                    serverId = serverId,
                    profileName = "default",
                    sessionId = "sess-2",
                    storedSessionId = "sess-2",
                    title = "Chat 2",
                    startedAt = now - 1000L,
                    lastActiveAt = now - 1000L,
                )
            )

            val vm = ViewModelProvider(
                vmStore,
                HermesShellViewModelFactory(
                    store = store,
                    credentialStore = credStore,
                    restClient = restClient,
                    gatewayClient = gatewayClient,
                    settingsRepository = SettingsRepository(dataStore),
                    slashUsageStore = slashStore,
                ),
            )[HermesShellViewModel::class.java]

            repeat(20) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                if (vm.uiState.value.activeServer != null && vm.uiState.value.activeSessionId == "sess-1") return@repeat
                delay(25L)
            }

            // Selecting /compress bumps its local rank to the top of "/" completions.
            vm.updateComposerDraft("/com")
            vm.selectCompletionItem(CompletionItem("/compress", "/compress", "Compress", "command"))
            vm.updateComposerDraft("/")
            assertEquals("/compress", vm.uiState.value.slashCompletions.first().text)

            // Attaching a pasted image stages it in sess-1 only (isolated from sess-2).
            vm.attachLocalFiles(
                listOf(SharedAttachment(pastedImg.absolutePath, "paste.png", "image/png", 4L)),
                bannerMessage = "Pasted image to composer",
            )
            assertEquals(1, vm.uiState.value.attachments.size)
            assertEquals("image", vm.uiState.value.attachments.first().kind)

            vm.selectSession("sess-2")
            assertTrue(vm.uiState.value.attachments.isEmpty())
            vm.selectSession("sess-1")
            assertEquals(1, vm.uiState.value.attachments.size)
        } finally {
            vmStore.clear()
            db.close()
            scope.cancel()
        }
    }
}
