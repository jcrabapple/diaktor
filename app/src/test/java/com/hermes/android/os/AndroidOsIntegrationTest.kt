package com.hermes.android.os

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.hermes.android.data.repository.SettingsRepository
import com.hermes.android.database.HermesDatabase
import com.hermes.android.database.HermesDatabaseStore
import com.hermes.android.database.entity.ProfileEntity
import com.hermes.android.database.entity.ServerEntity
import com.hermes.android.database.entity.SessionEntity
import com.hermes.android.protocol.auth.InMemoryDeviceCredentialStore
import com.hermes.android.protocol.client.HermesRestClient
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
import org.junit.Assert.assertNotNull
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
class AndroidOsIntegrationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun combineSharedText_deduplicatesBrowserTitleWhenContainedInText() {
        val combined = SharePayloadExtractor.combineSharedText(
            subject = "Hermes Agent Docs",
            text = "Hermes Agent Docs\nhttps://hermes.example/docs",
        )
        assertEquals("Hermes Agent Docs\nhttps://hermes.example/docs", combined)
    }

    @Test
    fun combineSharedText_keepsBothTitleAndUrlWhenDistinct() {
        val combined = SharePayloadExtractor.combineSharedText(
            subject = "Release Notes",
            text = "https://github.com/example/repo/releases/tag/v2",
        )
        assertEquals("Release Notes\nhttps://github.com/example/repo/releases/tag/v2", combined)
    }

    @Test
    fun combineSharedText_handlesNullAndBlankInputs() {
        assertEquals("", SharePayloadExtractor.combineSharedText(null, "   "))
        assertEquals("hello", SharePayloadExtractor.combineSharedText("  ", " hello "))
    }

    @Test
    fun sanitizeFileName_stripsTraversalAndControlChars() {
        assertEquals("report.pdf", SharePayloadExtractor.sanitizeFileName("../../etc/report.pdf"))
        assertEquals("photo.jpg", SharePayloadExtractor.sanitizeFileName("C:\\Users\\demo\\photo.jpg"))
        assertEquals("shared_file", SharePayloadExtractor.sanitizeFileName("   /  "))
        assertEquals("a_b.txt", SharePayloadExtractor.sanitizeFileName("a\u0000b.txt"))
    }

    @Test
    fun mergeDraftText_preservesExistingUnsentDraftWithoutDuplicating() {
        assertEquals("https://a.test", SharePayloadExtractor.mergeDraftText("", "https://a.test"))
        assertEquals(
            "Check this out\n\nhttps://a.test",
            SharePayloadExtractor.mergeDraftText("Check this out", "https://a.test"),
        )
        assertEquals(
            "Already has https://a.test",
            SharePayloadExtractor.mergeDraftText("Already has https://a.test", "https://a.test"),
        )
        assertEquals("Draft only", SharePayloadExtractor.mergeDraftText("Draft only", "   "))
    }

    @Test
    fun sharedAttachment_classifiesImagePdfAndGenericFile() {
        val img = SharedAttachment("/tmp/a.png", "a.png", "image/png", 1024L)
        val pdf = SharedAttachment("/tmp/b.pdf", "b.pdf", "application/pdf", 2048L)
        val doc = SharedAttachment("/tmp/c.txt", "c.txt", "text/plain", 128L)

        assertTrue(img.isImage)
        assertEquals("image", img.chipKind)
        assertFalse(pdf.isImage)
        assertEquals("pdf", pdf.chipKind)
        assertEquals("file", doc.chipKind)
    }

    @Test
    fun pruneStaleCacheFiles_deletesOnlyFilesOlderThanThreeDays() {
        val dir = File.createTempFile("diaktor-shared-test", "").apply {
            delete()
            mkdirs()
        }
        try {
            val now = 1_000_000_000_000L
            val stale = File(dir, "stale.png").apply {
                writeText("old")
                setLastModified(now - SharePayloadExtractor.STALE_CACHE_TTL_MS - 1_000L)
            }
            val fresh = File(dir, "fresh.png").apply {
                writeText("new")
                setLastModified(now - 60_000L)
            }
            SharePayloadExtractor.pruneStaleCacheFiles(dir, nowMs = now)
            assertFalse("Stale shared file must be pruned", stale.exists())
            assertTrue("Fresh shared file must be preserved", fresh.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun selectRecentShortcutSessions_filtersArchivedHiddenLocalAndCapsAtThree() {
        val sessions = listOf(
            ShortcutSessionCandidate("srv-1", "Oldest", "default", false, false, 100L),
            ShortcutSessionCandidate("srv-archived", "Archived", "default", true, false, 900L),
            ShortcutSessionCandidate("srv-hidden", "Hidden", "default", false, true, 850L),
            ShortcutSessionCandidate("local-abc", "Local unsynced", "default", false, false, 800L),
            ShortcutSessionCandidate("srv-4", "Newest", "default", false, false, 500L),
            ShortcutSessionCandidate("srv-3", "Second", "default", false, false, 400L),
            ShortcutSessionCandidate("srv-2", "Third", "default", false, false, 300L),
        )
        val selected = DiaktorShortcuts.selectRecentShortcutSessions(sessions)
        assertEquals(listOf("srv-4", "srv-3", "srv-2"), selected.map { it.sessionId })
    }

    @Test
    fun widgetFormattingAndRemoteViewsBuildCleanly() {
        assertEquals("DIAKTOR", DiaktorLauncherWidget.formatEyebrow("default"))
        assertEquals("DIAKTOR", DiaktorLauncherWidget.formatEyebrow(""))
        assertEquals("DIAKTOR · HOME ASSISTANT", DiaktorLauncherWidget.formatEyebrow("Home Assistant"))
        assertEquals("Open recent chats", DiaktorLauncherWidget.formatSubtitle(null))
        assertEquals("Continue · Morning plan", DiaktorLauncherWidget.formatSubtitle("Morning plan"))

        val context = ApplicationProvider.getApplicationContext<Context>()
        DiaktorLauncherWidget.updateRecent(
            context = context,
            profileDisplayName = "Jarvis",
            profileName = "jarvis",
            sessionId = "srv-42",
            sessionTitle = "Deploy checklist",
        )
        val views = DiaktorLauncherWidget.buildRemoteViews(context)
        assertNotNull(views)
    }

    @Test
    fun launchIntentBuildersPopulateExpectedActionsAndExtras() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        val newChat = DiaktorLaunchIntents.newChatIntent(context)
        assertEquals(DiaktorLaunchIntents.ACTION_LAUNCH_NEW_CHAT, newChat.action)

        val voice = DiaktorLaunchIntents.voiceCallIntent(context)
        assertEquals(DiaktorLaunchIntents.ACTION_START_VOICE_STAGE, voice.action)

        val open = DiaktorLaunchIntents.openSessionIntent(context, "srv-9", "work", "Sprint review")
        assertEquals(DiaktorLaunchIntents.ACTION_OPEN_SESSION, open.action)
        assertEquals("srv-9", open.getStringExtra(DiaktorLaunchIntents.EXTRA_SESSION_ID))
        assertEquals("work", open.getStringExtra(DiaktorLaunchIntents.EXTRA_PROFILE_NAME))
        assertEquals("Sprint review", open.getStringExtra(DiaktorLaunchIntents.EXTRA_SESSION_TITLE))
        assertTrue((open.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP) != 0)
    }

    @Test
    fun shouldConsumeInitialLaunchIntent_blocksRecreationAndRecentsHistory() {
        assertTrue(DiaktorLaunchIntents.shouldConsumeInitialLaunchIntent(savedInstanceStatePresent = false, intentFlags = 0))
        assertTrue(
            DiaktorLaunchIntents.shouldConsumeInitialLaunchIntent(
                savedInstanceStatePresent = false,
                intentFlags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP,
            ),
        )
        assertFalse(DiaktorLaunchIntents.shouldConsumeInitialLaunchIntent(savedInstanceStatePresent = true, intentFlags = 0))
        assertFalse(
            DiaktorLaunchIntents.shouldConsumeInitialLaunchIntent(
                savedInstanceStatePresent = false,
                intentFlags = Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY,
            ),
        )
        assertFalse(
            DiaktorLaunchIntents.shouldConsumeInitialLaunchIntent(
                savedInstanceStatePresent = true,
                intentFlags = Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY,
            ),
        )
    }

    @Test
    fun sharedDraftEmptyCheckReflectsTextAndAttachments() {
        assertTrue(SharedDraft("", emptyList()).isEmpty)
        assertTrue(SharedDraft("   ", emptyList()).isEmpty)
        assertFalse(SharedDraft("hello", emptyList()).isEmpty)
        assertFalse(
            SharedDraft(
                "",
                listOf(SharedAttachment("/tmp/a.png", "a.png", "image/png", 12L)),
            ).isEmpty,
        )
        assertNull(SharedDraft("hello", emptyList()).targetSessionId)
    }

    @Test
    fun sendCurrentDraft_doubleTapClearsImmediatelyAndCommitsOnlyOnce() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = HermesDatabase.buildInMemory(app)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dsFile = File(tempFolder.newFolder("ds-send"), "settings.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(scope = scope) { dsFile }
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
            val serverId = "srv-send-guard"
            db.serverDao().upsertServer(
                ServerEntity(
                    serverId = serverId,
                    serverName = "homelab",
                    deviceId = "dev-1",
                    isActive = true,
                )
            )
            store.upsertProfile(
                ProfileEntity(
                    serverId = serverId,
                    name = "default",
                    displayName = "Default",
                    isDefault = true,
                )
            )
            val now = System.currentTimeMillis()
            store.upsertSession(
                SessionEntity(
                    serverId = serverId,
                    profileName = "default",
                    sessionId = "sess-1",
                    storedSessionId = "sess-1",
                    title = "Test Chat",
                    startedAt = now,
                    lastActiveAt = now,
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
                ),
            )[HermesShellViewModel::class.java]

            repeat(20) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                if (vm.uiState.value.activeServer != null && vm.uiState.value.activeSessionId == "sess-1") return@repeat
                delay(25L)
            }

            vm.updateComposerDraft("Only send once")
            vm.sendCurrentDraft()
            // Composer must clear synchronously on the first tap before the coroutine completes.
            assertEquals("", vm.uiState.value.composerDraft)
            // Immediate second tap must be ignored.
            vm.sendCurrentDraft()

            repeat(20) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                delay(25L)
            }

            val pending = db.outboundActionDao().listPendingForServer(serverId)
            assertEquals("Double-tapping Send must enqueue exactly one prompt", 1, pending.size)
        } finally {
            vmStore.clear()
            db.close()
            scope.cancel()
        }
    }
}
