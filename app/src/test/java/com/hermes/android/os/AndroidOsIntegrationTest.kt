package com.hermes.android.os

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.widget.LinearLayout
import android.widget.TextView
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.hermes.android.R
import com.hermes.android.data.repository.DraftStore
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
        val inflated = views.apply(context, LinearLayout(context))
        assertEquals("DIAKTOR · JARVIS", inflated.findViewById<TextView>(R.id.widget_eyebrow).text.toString())
        assertEquals("Continue · Deploy checklist", inflated.findViewById<TextView>(R.id.widget_title).text.toString())
        assertNotNull(inflated.findViewById<android.widget.ListView>(R.id.widget_session_list))
        assertNotNull(inflated.findViewById<TextView>(R.id.widget_empty_view))
    }

    @Test
    fun widgetStoresUpToTenRecentSessionsAndFactoryRendersScrollableRows() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val candidates = (1..12).map { idx ->
            ShortcutSessionCandidate(
                sessionId = "srv-$idx",
                title = "Session $idx\nwith newline",
                profileName = "jarvis",
                isArchived = false,
                isHidden = false,
                lastActiveAt = idx * 1_000L,
            )
        }
        DiaktorShortcuts.publishRecentChats(
            context = context,
            profileDisplayName = "Jarvis",
            profileName = "jarvis",
            sessions = candidates,
        )

        val stored = DiaktorLauncherWidget.loadRecentSessions(context)
        assertEquals(DiaktorLauncherWidget.MAX_RECENT_SESSIONS, stored.size)
        assertEquals("srv-12", stored.first().sessionId)
        assertEquals("srv-3", stored.last().sessionId)
        assertEquals("Session 12 with newline", stored.first().title)

        val factory = DiaktorWidgetSessionsFactory(context)
        factory.onCreate()
        factory.onDataSetChanged()
        assertEquals(10, factory.count)
        assertTrue(factory.hasStableIds())

        val firstRowViews = factory.getViewAt(0)
        assertNotNull(firstRowViews)
        val firstRow = firstRowViews!!.apply(context, LinearLayout(context))
        assertEquals(
            "Session 12 with newline",
            firstRow.findViewById<TextView>(R.id.widget_session_row_title).text.toString(),
        )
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

    @Test
    fun isSafeExternalShareUri_acceptsExternalContentAndBlocksFileOrOwnAuthority() {
        val ownPkg = "com.hermes.android"
        assertTrue(
            SharePayloadExtractor.isSafeExternalShareUri(
                scheme = "content",
                authority = "com.android.providers.media.documents",
                ownPackageName = ownPkg,
            ),
        )
        assertFalse(
            SharePayloadExtractor.isSafeExternalShareUri(
                scheme = "file",
                authority = "",
                ownPackageName = ownPkg,
            ),
        )
        assertFalse(
            SharePayloadExtractor.isSafeExternalShareUri(
                scheme = "content",
                authority = "com.hermes.android.files",
                ownPackageName = ownPkg,
            ),
        )
        assertFalse(
            SharePayloadExtractor.isSafeExternalShareUri(
                scheme = "content",
                authority = "com.hermes.android",
                ownPackageName = ownPkg,
            ),
        )
        assertFalse(
            SharePayloadExtractor.isSafeExternalShareUri(
                scheme = "content",
                authority = "   ",
                ownPackageName = ownPkg,
            ),
        )
    }

    @Test
    fun switchingSessionsIsolatesSharedAttachmentsPerChat() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = HermesDatabase.buildInMemory(app)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dsFile = File(tempFolder.newFolder("ds-iso"), "settings.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(scope = scope) { dsFile }
        val sharedDir = tempFolder.newFolder("shared")
        val tempFile = File(sharedDir, "screenshot.png").apply { writeBytes(byteArrayOf(1, 2, 3)) }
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
            val serverId = "srv-iso"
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
                    sessionId = "sess-a",
                    storedSessionId = "sess-a",
                    title = "Chat A",
                    startedAt = now,
                    lastActiveAt = now,
                )
            )
            store.upsertSession(
                SessionEntity(
                    serverId = serverId,
                    profileName = "default",
                    sessionId = "sess-b",
                    storedSessionId = "sess-b",
                    title = "Chat B",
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
                ),
            )[HermesShellViewModel::class.java]

            repeat(20) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                if (vm.uiState.value.activeServer != null && vm.uiState.value.activeSessionId == "sess-a") return@repeat
                delay(25L)
            }

            vm.applySharedDraft(
                SharedDraft(
                    text = "Check screenshot",
                    attachments = listOf(SharedAttachment(tempFile.absolutePath, "screenshot.png", "image/png", 3L)),
                    targetSessionId = "sess-a",
                    targetProfileName = "default",
                    targetSessionTitle = "Chat A",
                )
            )
            assertEquals(1, vm.uiState.value.attachments.size)

            // Switching to Chat B must not leak Chat A's shared file chip.
            vm.selectSession("sess-b")
            assertEquals("sess-b", vm.uiState.value.activeSessionId)
            assertTrue("Shared attachments must not leak into another chat", vm.uiState.value.attachments.isEmpty())

            // Switching back to Chat A restores its staged attachment chip.
            vm.selectSession("sess-a")
            assertEquals(1, vm.uiState.value.attachments.size)
            assertEquals("screenshot.png", vm.uiState.value.attachments.first().label)
        } finally {
            vmStore.clear()
            db.close()
            scope.cancel()
        }
    }

    @Test
    fun coldStartDirectShare_defersUntilServerLoadsAndMergesExistingDraft() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = HermesDatabase.buildInMemory(app)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dsFile = File(tempFolder.newFolder("ds-cold"), "settings.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(scope = scope) { dsFile }
        val draftStore = DraftStore(File(tempFolder.newFolder("drafts-cold"), "drafts.json"))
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
            val serverId = "srv-cold-1"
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
                    sessionId = "sess-target",
                    storedSessionId = "sess-target",
                    title = "Target Chat",
                    startedAt = now,
                    lastActiveAt = now,
                )
            )
            draftStore.put(serverId, "default", "sess-target", "Existing unsent notes")

            val vm = ViewModelProvider(
                vmStore,
                HermesShellViewModelFactory(
                    store = store,
                    credentialStore = credStore,
                    restClient = restClient,
                    gatewayClient = gatewayClient,
                    settingsRepository = SettingsRepository(dataStore),
                    draftStore = draftStore,
                ),
            )[HermesShellViewModel::class.java]

            // Simulate cold-start MainActivity.onCreate calling applySharedDraft BEFORE Room emits servers.
            assertNull(vm.uiState.value.activeServer)
            vm.applySharedDraft(
                SharedDraft(
                    text = "https://example.com/article",
                    attachments = emptyList(),
                    targetSessionId = "sess-target",
                    targetProfileName = "default",
                    targetSessionTitle = "Target Chat",
                )
            )

            repeat(30) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                if (vm.uiState.value.activeServer != null && vm.uiState.value.composerDraft.contains("https://example.com/article")) {
                    return@repeat
                }
                delay(25L)
            }

            assertEquals("sess-target", vm.uiState.value.activeSessionId)
            assertEquals(
                "Existing unsent notes\n\nhttps://example.com/article",
                vm.uiState.value.composerDraft,
            )
            assertEquals(
                "Existing unsent notes\n\nhttps://example.com/article",
                draftStore.get(serverId, "default", "sess-target"),
            )
        } finally {
            vmStore.clear()
            db.close()
            scope.cancel()
        }
    }

    @Test
    fun openNotificationTarget_profileOnlySwitchDoesNotLeakPreviousProfileSessionId() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = HermesDatabase.buildInMemory(app)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dsFile = File(tempFolder.newFolder("ds-prof"), "settings.preferences_pb")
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
            val serverId = "srv-prof"
            db.serverDao().upsertServer(
                ServerEntity(serverId = serverId, serverName = "homelab", deviceId = "dev-1", isActive = true)
            )
            store.upsertProfile(
                ProfileEntity(serverId = serverId, name = "default", displayName = "Default", isDefault = true)
            )
            store.upsertProfile(
                ProfileEntity(serverId = serverId, name = "work", displayName = "Work", isDefault = false)
            )
            val now = System.currentTimeMillis()
            store.upsertSession(
                SessionEntity(
                    serverId = serverId,
                    profileName = "default",
                    sessionId = "sess-default-1",
                    storedSessionId = "sess-default-1",
                    title = "Personal Chat",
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
                if (vm.uiState.value.activeServer != null && vm.uiState.value.activeSessionId == "sess-default-1") return@repeat
                delay(25L)
            }

            vm.updateComposerDraft("Personal draft")
            vm.openNotificationTarget(profileName = "work", sessionId = null)

            assertEquals("work", vm.uiState.value.activeProfileName)
            assertNull("Old profile's sessionId must not carry over to new profile", vm.uiState.value.activeSessionId)
            assertEquals("", vm.uiState.value.composerDraft)
        } finally {
            vmStore.clear()
            db.close()
            scope.cancel()
        }
    }

    @Test
    fun queueCurrentDraft_disconnectedWithLocalAttachmentDoesNotIncrementQueuedCount() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = HermesDatabase.buildInMemory(app)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dsFile = File(tempFolder.newFolder("ds-queue"), "settings.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(scope = scope) { dsFile }
        val sharedDir = tempFolder.newFolder("shared")
        val tempFile = File(sharedDir, "doc.pdf").apply { writeBytes(byteArrayOf(4, 5, 6)) }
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
            val serverId = "srv-queue"
            db.serverDao().upsertServer(
                ServerEntity(serverId = serverId, serverName = "homelab", deviceId = "dev-1", isActive = true)
            )
            store.upsertProfile(
                ProfileEntity(serverId = serverId, name = "default", displayName = "Default", isDefault = true)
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
                if (vm.uiState.value.activeServer != null) return@repeat
                delay(25L)
            }

            // Generic share into new chat with attachment while disconnected: must stage without auto-sending.
            vm.applySharedDraft(
                SharedDraft(
                    text = "Summarize this",
                    attachments = listOf(SharedAttachment(tempFile.absolutePath, "doc.pdf", "application/pdf", 3L)),
                )
            )
            assertNull(vm.uiState.value.activeSessionId)
            assertEquals("Summarize this", vm.uiState.value.composerDraft)
            assertEquals(1, vm.uiState.value.attachments.size)

            // Queueing while disconnected with local attachments must reject cleanly without bumping queuedPromptCount.
            vm.queueCurrentDraft()
            assertEquals(0, vm.uiState.value.queuedPromptCount)
            assertEquals(1, vm.uiState.value.attachments.size)
        } finally {
            vmStore.clear()
            db.close()
            scope.cancel()
        }
    }
}
