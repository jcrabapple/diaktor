package com.hermes.android.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.hermes.android.database.entity.PendingServerRequestEntity
import com.hermes.android.os.ImageAttachmentEncoder
import com.hermes.android.os.SharedAttachment
import com.hermes.android.ui.controlplane.SearchableSettingsScreen
import com.hermes.android.ui.dock.ActiveComposerTrigger
import com.hermes.android.ui.dock.ComposerTriggerDetector
import com.hermes.android.ui.interruptions.LaneACardStack
import com.hermes.android.ui.theme.BuiltinSkins
import com.hermes.android.ui.theme.HermesTheme
import com.hermes.android.ui.theme.ThemePolarity
import com.hermes.android.ui.theme.ThemeSource
import com.hermes.android.ui.workspace.buildPathBreadcrumbs
import com.hermes.android.ui.workspace.parentDirectoryPath
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h892dp-mdpi")
class UiUxAndImageAttachmentsTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun sharedAttachmentRecognizesHeicHeifAvifAndRejectsSvgAndPdf() {
        assertTrue(SharedAttachment("/tmp/a.heic", "a.heic", "image/heic", 100L).isImage)
        assertTrue(SharedAttachment("/tmp/b.heif", "b.heif", "image/heif", 100L).isImage)
        assertTrue(SharedAttachment("/tmp/c.avif", "c.avif", "image/avif", 100L).isImage)
        assertTrue(SharedAttachment("/tmp/d.jpg", "d.jpg", "image/jpeg", 100L).isImage)
        assertFalse(SharedAttachment("/tmp/e.svg", "e.svg", "image/svg+xml", 100L).isImage)
        assertFalse(SharedAttachment("/tmp/f.pdf", "f.pdf", "application/pdf", 100L).isImage)
    }

    @Test
    fun imageAttachmentEncoderPassesThroughSmallStandardPng() {
        val pngHeaderAndBytes = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
        )
        val tmp = File.createTempFile("diaktor_img_", ".png")
        try {
            tmp.writeBytes(pngHeaderAndBytes)
            val encoded = ImageAttachmentEncoder.encodeForUpload(
                file = tmp,
                originalFilename = "screenshot.png",
                originalMimeType = "image/png",
            )
            assertEquals("image/png", encoded.mimeType)
            assertEquals("screenshot.png", encoded.filename)
            assertTrue(encoded.bytes.contentEquals(pngHeaderAndBytes))
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun slashTriggerClosesOnceSpaceFollowsCommand() {
        val slash = ComposerTriggerDetector.detect("/mod")
        assertTrue(slash is ActiveComposerTrigger.Slash)
        assertEquals("/mod", (slash as ActiveComposerTrigger.Slash).query)

        assertNull(ComposerTriggerDetector.detect("/model "))
        assertNull(ComposerTriggerDetector.detect("/model gpt-5"))

        val atRef = ComposerTriggerDetector.detect("check @app/src")
        assertTrue(atRef is ActiveComposerTrigger.AtRef)
    }

    @Test
    fun filesAndGitParentPathAndBreadcrumbsHandleRelativeAndAbsolutePaths() {
        assertNull(parentDirectoryPath("."))
        assertNull(parentDirectoryPath("/"))
        assertEquals(".", parentDirectoryPath("app"))
        assertEquals("app", parentDirectoryPath("app/src"))
        assertEquals("/", parentDirectoryPath("/home"))
        assertEquals("/home", parentDirectoryPath("/home/jason"))

        assertEquals(
            listOf("Workspace" to ".", "app" to "app", "src" to "app/src"),
            buildPathBreadcrumbs("app/src"),
        )
        assertEquals(
            listOf("/" to "/", "home" to "/home", "jason" to "/home/jason"),
            buildPathBreadcrumbs("/home/jason"),
        )
    }

    @Test
    fun laneAApprovalRequiresConfirmationForPermanentChoice() {
        var responded: Pair<String, String>? = null
        val req = PendingServerRequestEntity(
            serverId = "srv-1",
            requestId = "req-perm-1",
            profileName = "default",
            sessionId = "sess-1",
            kind = "approval",
            method = "approval.request",
            payloadJson = """{"session_id":"sess-1","request_id":"req-perm-1","tool_name":"terminal","command":"git status","description":"Allow running git status","choices":["once","permanent","deny"]}""",
            status = "pending",
            createdAt = 1_000L,
            updatedAt = 1_000L,
        )

        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                Box(modifier = Modifier.width(360.dp).height(640.dp)) {
                    LaneACardStack(
                        requests = listOf(req),
                        onRespondApproval = { id, choice, _ -> responded = id to choice },
                        onRespondClarify = { _, _ -> },
                        onCancelClarify = {},
                        armDelayMs = 0L,
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("approval_choice_permanent").performClick()
        assertNull("Permanent choice must not execute on single tap", responded)
        composeRule.onNodeWithTag("approval_confirm_always_button").assertIsDisplayed()
        composeRule.onNodeWithTag("approval_confirm_always_button").performClick()
        assertEquals("req-perm-1" to "permanent", responded)
    }

    @Test
    fun settingsSearchShowsEmptyStateWhenNothingMatches() {
        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                Box(modifier = Modifier.width(390.dp).height(760.dp)) {
                    SearchableSettingsScreen(
                        themeSource = ThemeSource.SYNC_WITH_SERVER,
                        themePolarity = ThemePolarity.DARK,
                        activeSkin = BuiltinSkins.default,
                        pushEndpoint = "",
                        pushStatusMessage = null,
                        onSelectThemeSource = {},
                        onSelectThemePolarity = {},
                        onSelectPreviewSkin = {},
                        onRegisterPushEndpoint = {},
                        onRequestUnifiedPushDistributor = {},
                        onOpenDestination = {},
                        onOpenPairing = {},
                        onBack = {},
                    )
                }
            }
        }

        composeRule.onNodeWithTag("settings_global_search").performTextInput("zzzz_nonexistent_setting")
        composeRule.onNodeWithTag("settings_search_empty").assertIsDisplayed()
        composeRule.onNodeWithText("Clear search").performClick()
        composeRule.onNodeWithTag("settings_segmented_index").assertIsDisplayed()
    }
}
