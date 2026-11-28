package com.hermes.android.os

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AndroidOsIntegrationTest {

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
}
