package com.hermes.android.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.hermes.android.database.entity.SessionEntity
import com.hermes.android.ui.shell.SessionAndBotRosterContent
import com.hermes.android.ui.shell.SessionSubtitleKind
import com.hermes.android.ui.shell.resolveSessionDrawerDisplayText
import com.hermes.android.ui.theme.HermesTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h892dp-mdpi")
class SessionDrawerDisplayTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun resolveSessionDrawerDisplayTextSuppressesIdenticalAndPrefixPreview() {
        val exact = resolveSessionDrawerDisplayText(
            title = "Hey maybe we can use a wider drawer",
            preview = "Hey maybe we can use a wider drawer",
            isRunning = false,
            unread = false,
            hasDraft = false,
        )
        assertEquals("Hey maybe we can use a wider drawer", exact.title)
        assertNull(exact.subtitle)
        assertNull(exact.subtitleKind)

        val truncatedTitle = resolveSessionDrawerDisplayText(
            title = "The user opened 'Chrome' and tried to debug...",
            preview = "The user opened 'Chrome' and tried to debug the sidebar drawer width issue",
            isRunning = false,
            unread = false,
            hasDraft = false,
        )
        assertEquals(
            "The user opened 'Chrome' and tried to debug the sidebar drawer width issue",
            truncatedTitle.title,
        )
        assertNull(truncatedTitle.subtitle)

        val midWordTake48 = resolveSessionDrawerDisplayText(
            title = "I need you to remove the duplicate text shown in",
            preview = "I need you to remove the duplicate text shown in the pull-out drawer list",
            isRunning = false,
            unread = false,
            hasDraft = false,
        )
        assertEquals(
            "I need you to remove the duplicate text shown in the pull-out drawer list",
            midWordTake48.title,
        )
        assertNull(midWordTake48.subtitle)

        val truncatedPreview = resolveSessionDrawerDisplayText(
            title = "I want you to find an easy way to wrap the session title",
            preview = "I want you to find an easy way...",
            isRunning = false,
            unread = false,
            hasDraft = false,
        )
        assertEquals("I want you to find an easy way to wrap the session title", truncatedPreview.title)
        assertNull(truncatedPreview.subtitle)
    }

    @Test
    fun resolveSessionDrawerDisplayTextKeepsDistinctPreviewAndStatusSubtitles() {
        val voice = resolveSessionDrawerDisplayText(
            title = "Voice Chat",
            preview = "quick research on",
            isRunning = false,
            unread = false,
            hasDraft = false,
        )
        assertEquals("Voice Chat", voice.title)
        assertEquals("quick research on", voice.subtitle)
        assertEquals(SessionSubtitleKind.PREVIEW, voice.subtitleKind)

        val running = resolveSessionDrawerDisplayText(
            title = "The user opened 'Chrome'...",
            preview = "The user opened 'Chrome' and asked for help",
            isRunning = true,
            unread = false,
            hasDraft = false,
        )
        assertEquals("The user opened 'Chrome' and asked for help", running.title)
        assertEquals("Running", running.subtitle)
        assertEquals(SessionSubtitleKind.RUNNING, running.subtitleKind)
    }

    @Test
    fun drawerSessionRowRendersRedundantTitleOnceAndKeepsDistinctPreview() {
        val sessions = listOf(
            SessionEntity(
                serverId = "srv-1",
                profileName = "default",
                sessionId = "s-voice",
                title = "Voice Chat",
                preview = "quick research on",
                lastActiveAt = System.currentTimeMillis(),
            ),
            SessionEntity(
                serverId = "srv-1",
                profileName = "default",
                sessionId = "s-dup",
                title = "Hey maybe we can use a wider drawer",
                preview = "Hey maybe we can use a wider drawer and wrap titles onto two lines",
                lastActiveAt = System.currentTimeMillis() - 60_000L,
            ),
        )

        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                Box(modifier = Modifier.width(360.dp).height(760.dp)) {
                    SessionAndBotRosterContent(
                        activeServer = null,
                        profiles = emptyList(),
                        activeProfileName = "default",
                        sessions = sessions,
                        activeSessionId = "s-voice",
                        searchQuery = "",
                        onSearchQueryChange = {},
                        onNewChat = {},
                        onSelectSession = {},
                        onOpenBotChat = {},
                        onOpenPairing = {},
                        onOpenSettings = {},
                    )
                }
            }
        }

        // Distinct title + preview both shown
        composeRule.onNodeWithText("Voice Chat").assertIsDisplayed()
        composeRule.onNodeWithText("quick research on").assertIsDisplayed()

        // Redundant prefix title + longer preview merged into a single wrapped title node
        composeRule.onAllNodesWithText(
            "Hey maybe we can use a wider drawer and wrap titles onto two lines"
        ).assertCountEquals(1)
        composeRule.onAllNodesWithText("Hey maybe we can use a wider drawer").assertCountEquals(0)
    }
}
