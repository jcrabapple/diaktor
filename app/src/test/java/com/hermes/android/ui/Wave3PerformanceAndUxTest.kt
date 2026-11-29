package com.hermes.android.ui

import android.app.Application
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.hermes.android.applock.AppLockAuthAction
import com.hermes.android.applock.AppLockSession
import com.hermes.android.data.repository.DraftStore
import com.hermes.android.database.SessionKey
import com.hermes.android.database.overlay.LiveTimelineOverlay
import com.hermes.android.ui.shell.SmartReplySuggestionChip
import com.hermes.android.ui.theme.BuiltinSkins
import com.hermes.android.ui.theme.HermesTheme
import com.hermes.android.ui.theme.ThemePolarity
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-mdpi")
class Wave3PerformanceAndUxTest {

    @get:Rule
    val composeRule = createComposeRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun perfB2DraftStorePersistsAtomicallyWithoutDeletingFileFirst() {
        val file = File(tempFolder.newFolder("draft-w3"), "diaktor_drafts.json")
        val store = DraftStore(file, asyncPersist = false)
        store.put("srv-1", "default", "s1", "First draft")
        assertTrue(file.isFile)
        store.put("srv-1", "default", "s1", "Updated draft with Authorization: Bearer secret123")
        val reloaded = DraftStore(file, asyncPersist = false)
        val restored = reloaded.get("srv-1", "default", "s1")
        assertTrue(restored.startsWith("Updated draft"))
        assertFalse(restored.contains("secret123"))
    }

    @Test
    fun perfH1LiveTimelineOverlayWindowRedactionCatchesSplitSecretsInLongStream() {
        val overlay = LiveTimelineOverlay()
        val key = SessionKey("srv-1", "default", "s-stream")
        // Stream > 1KB of normal text, then a bearer token split across two adjacent chunks.
        val filler = "word ".repeat(260)
        overlay.onMessageDelta(key, filler, turnId = "t1", segment = 0, utf16Offset = 0)
        overlay.onMessageDelta(key, "Authorization: Bear", turnId = "t1", segment = 0, utf16Offset = filler.length)
        overlay.onMessageDelta(
            key,
            "er sk_live_split_secret_98765 done",
            turnId = "t1",
            segment = 0,
            utf16Offset = filler.length + "Authorization: Bear".length,
        )
        val snap = overlay.snapshotSession(key)!!
        assertFalse("Split bearer token must still be redacted", snap.accumulatedText.contains("sk_live_split_secret_98765"))
        assertTrue(snap.accumulatedText.contains("Bearer <REDACTED>"))
        assertTrue(snap.accumulatedText.endsWith(" done"))
    }

    @Test
    fun uxH4SmartReplyDismissButtonIsAtLeast48dpAndSeparatedFromUseClick() {
        var used = 0
        var dismissed = 0
        composeRule.setContent {
            HermesTheme(skin = BuiltinSkins.default, polarity = ThemePolarity.DARK, reducedMotionOverride = true) {
                SmartReplySuggestionChip(
                    text = "Run the full test suite",
                    onUse = { used++ },
                    onDismiss = { dismissed++ },
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("smart_reply_dismiss_button")
            .assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertEquals(0, used)
        assertEquals(1, dismissed)

        composeRule.onNodeWithTag("smart_reply_chip").performClick()
        assertEquals(1, used)
    }

    @Test
    fun uxH6AppLockSessionForwardsHardwareErrorAndClearsOnScreenOff() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val session = AppLockSession(app)
        session.resume(nowMs = 1_000L, secure = true)
        val req = session.beginAuthentication(AppLockAuthAction.ENABLE, secure = true)!!
        session.completeAuthentication(
            request = req,
            success = false,
            secure = true,
            nowMs = 1_500L,
            failureMessage = "Too many attempts. Try again later.",
        )
        assertEquals("Too many attempts. Try again later.", session.errorMessage)
        session.screenOff()
        assertNull(session.errorMessage)
    }
}
