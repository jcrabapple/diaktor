package com.hermes.android.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.hermes.android.database.entity.ProfileEntity
import com.hermes.android.protocol.HermesJson
import com.hermes.android.protocol.model.GroupsCapabilitiesResult
import com.hermes.android.protocol.model.GroupsStateResult
import com.hermes.android.protocol.model.Room
import com.hermes.android.protocol.model.RoomActor
import com.hermes.android.protocol.model.RoomContext
import com.hermes.android.protocol.model.RoomDriverStatus
import com.hermes.android.protocol.model.RoomEvent
import com.hermes.android.protocol.model.RoomMember
import com.hermes.android.protocol.model.RoomMemberActivity
import com.hermes.android.ui.rooms.GroupRoomScreen
import com.hermes.android.ui.shell.SessionAndBotRosterContent
import com.hermes.android.ui.state.GroupRoomHelpers
import com.hermes.android.ui.state.GroupRoomsUiState
import com.hermes.android.ui.theme.BuiltinSkins
import com.hermes.android.ui.theme.HermesTheme
import com.hermes.android.ui.theme.ThemePolarity
import com.hermes.android.ui.theme.ThemeSource
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-mdpi")
class GroupRoomUiAndHelpersTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun jsonObj(raw: String): JsonObject =
        HermesJson.parseToJsonElement(raw).jsonObject

    private fun sampleRoom(): Room = Room(
        roomId = "room-1",
        name = "Architecture Council",
        members = listOf(
            RoomMember(memberId = "m1", profile = "architect", handle = "architect", displayName = "Architect"),
            RoomMember(memberId = "m2", profile = "reviewer", handle = "reviewer", displayName = "Reviewer"),
        ),
        authorityGatewayId = "gw-1",
        authorityEpoch = 1,
    )

    @Test
    fun mentionAndRoutingHelpersWorkAccurately() {
        assertEquals("rev", GroupRoomHelpers.activeMentionQuery("Hey @rev"))
        assertEquals("", GroupRoomHelpers.activeMentionQuery("@"))
        assertNull(GroupRoomHelpers.activeMentionQuery("No mention here"))
        assertEquals("Hey @reviewer ", GroupRoomHelpers.applyMentionPick("Hey @rev", "reviewer"))

        val state = GroupsStateResult(
            room = sampleRoom(),
            context = RoomContext(
                purpose = "Design review",
                notes = "",
                routing = "lead",
                leadMemberId = "m1",
            ),
        )
        assertEquals("Lead bot @architect answers first", GroupRoomHelpers.describeWhoAnswers("Check this", state))
        assertEquals("Mentioned: @reviewer", GroupRoomHelpers.describeWhoAnswers("Check this @reviewer", state))
        assertEquals("Everyone in the room answers", GroupRoomHelpers.describeWhoAnswers("Thoughts @everyone?", state))

        val used = mutableSetOf("all", "coder")
        assertEquals("all-bot", GroupRoomHelpers.deriveSafeHandle("all", used))
        assertEquals("coder-2", GroupRoomHelpers.deriveSafeHandle("coder", used))
    }

    @Test
    fun boundedDiscussionDetectionClearsAfterContinueOrNewMessage() {
        val evUser = RoomEvent(
            roomId = "room-1",
            seq = 1,
            eventId = "user:1",
            kind = "message.user",
            actor = RoomActor(kind = "user", id = "desktop"),
            payload = jsonObj("""{"text":"Debate","thread_id":"user:1"}"""),
        )
        val evBounded = RoomEvent(
            roomId = "room-1",
            seq = 2,
            eventId = "act:1",
            kind = "room.activity",
            actor = RoomActor(kind = "gateway", id = "gw-1"),
            payload = jsonObj("""{"status":"bounded","discussion_event_id":"user:1","thread_id":"user:1"}"""),
        )
        assertEquals("user:1", GroupRoomHelpers.latestBoundedDiscussionEventId(listOf(evUser, evBounded)))

        val evContinued = RoomEvent(
            roomId = "room-1",
            seq = 3,
            eventId = "cont:1",
            kind = "room.continued",
            actor = RoomActor(kind = "gateway", id = "gw-1"),
            payload = jsonObj("""{"discussion_event_id":"user:1","thread_id":"user:1"}"""),
        )
        assertNull(GroupRoomHelpers.latestBoundedDiscussionEventId(listOf(evUser, evBounded, evContinued)))
    }

    @Test
    fun groupRoomScreenRendersTimelinePendingApprovalContinueAndMentionPopover() {
        var approvedChoice: String? = null
        var continuedDiscussionId: String? = null
        var updatedDraft = ""

        val room = sampleRoom()
        val uiState = GroupRoomsUiState(
            capabilities = GroupsCapabilitiesResult(
                protocolVersion = 2,
                driver = true,
                persistentProcess = true,
                methods = listOf(
                    "groups.list",
                    "groups.send",
                    "groups.stop",
                    "groups.continue",
                    "groups.approve",
                    "groups.rename",
                    "groups.context",
                    "groups.disband",
                ),
            ),
            rooms = listOf(room),
            activeRoomId = room.roomId,
            activeRoomState = GroupsStateResult(
                room = room,
                driverStatus = RoomDriverStatus(
                    running = true,
                    working = true,
                    blocked = true,
                    pendingActions = listOf(
                        jsonObj(
                            """
                            {
                              "kind": "approval",
                              "member_id": "m2",
                              "task_id": "task-9",
                              "execution_generation": 2,
                              "request_id": "req-9",
                              "command": "git status",
                              "description": "Inspect working tree",
                              "choices": ["once", "deny"]
                            }
                            """.trimIndent()
                        )
                    ),
                    memberActivity = listOf(
                        RoomMemberActivity(memberId = "m1", status = "running", tool = "read_file"),
                    ),
                ),
                context = RoomContext(purpose = "Review Wave 3", notes = "", routing = "everyone"),
            ),
            activeRoomEvents = listOf(
                RoomEvent(
                    roomId = room.roomId,
                    seq = 1,
                    eventId = "user:1",
                    kind = "message.user",
                    actor = RoomActor(kind = "user", id = "desktop"),
                    payload = jsonObj("""{"text":"Start review","thread_id":"user:1"}"""),
                ),
                RoomEvent(
                    roomId = room.roomId,
                    seq = 2,
                    eventId = "mem:1",
                    kind = "message.member",
                    actor = RoomActor(kind = "member", id = "m1", profile = "architect", displayName = "Architect"),
                    payload = jsonObj("""{"text":"Architecture looks solid.","thread_id":"user:1"}"""),
                ),
                RoomEvent(
                    roomId = room.roomId,
                    seq = 3,
                    eventId = "act:1",
                    kind = "room.activity",
                    actor = RoomActor(kind = "gateway", id = "gw-1"),
                    payload = jsonObj("""{"status":"bounded","discussion_event_id":"user:1","thread_id":"user:1"}"""),
                ),
            ),
            composerDraft = "Please check @rev",
        )

        composeRule.setContent {
            HermesTheme(
                skin = BuiltinSkins.tokyoNight,
                themeSource = ThemeSource.SYNC_WITH_SERVER,
                polarity = ThemePolarity.DARK,
            ) {
                GroupRoomScreen(
                    state = uiState,
                    onBack = {},
                    onDraftChange = { updatedDraft = it },
                    onSend = {},
                    onRetryPendingSend = {},
                    onDismissPendingSend = {},
                    onRemoveAttachment = {},
                    onPickPhotos = {},
                    onPickFiles = {},
                    onStopRoom = {},
                    onContinueDiscussion = { continuedDiscussionId = it },
                    onApproveTask = { _, choice -> approvedChoice = choice },
                    onRetryTask = {},
                    onDiscardTask = {},
                    onOpenSettings = {},
                    onDismissSettings = {},
                    onRenameRoom = {},
                    onUpdateContext = { _, _, _, _ -> },
                    onDisbandRoom = {},
                    onDownloadAttachment = { _, _ -> },
                    onCopyText = {},
                )
            }
        }

        composeRule.onNodeWithTag("group_room_screen").assertIsDisplayed()
        composeRule.onNodeWithText("Architecture Council").assertIsDisplayed()
        composeRule.onNodeWithText("Architecture looks solid.").assertIsDisplayed()
        composeRule.onNodeWithTag("group_room_pending_action_task-9").assertIsDisplayed()
        composeRule.onNodeWithTag("group_room_continue_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("group_room_mention_popover").assertIsDisplayed()

        composeRule.onNodeWithText("Allow once").performClick()
        assertEquals("once", approvedChoice)

        composeRule.onNodeWithText("Continue").performClick()
        assertEquals("user:1", continuedDiscussionId)

        composeRule.onNodeWithTag("group_room_mention_item_reviewer").performClick()
        assertEquals("Please check @reviewer ", updatedDraft)
    }

    @Test
    fun drawerBotsTabListsGroupRoomsAndOpensRoom() {
        var openedRoomId: String? = null
        var createClicked = false

        val profiles = listOf(
            ProfileEntity(serverId = "s1", name = "architect", displayName = "Architect", isDefault = false),
            ProfileEntity(serverId = "s1", name = "reviewer", displayName = "Reviewer", isDefault = false),
        )
        val room = sampleRoom()

        composeRule.setContent {
            HermesTheme(
                skin = BuiltinSkins.tokyoNight,
                themeSource = ThemeSource.SYNC_WITH_SERVER,
                polarity = ThemePolarity.DARK,
            ) {
                SessionAndBotRosterContent(
                    activeServer = null,
                    profiles = profiles,
                    activeProfileName = "architect",
                    sessions = emptyList(),
                    activeSessionId = null,
                    searchQuery = "",
                    onSearchQueryChange = {},
                    onNewChat = {},
                    onSelectSession = {},
                    onOpenBotChat = {},
                    onOpenPairing = {},
                    onOpenSettings = {},
                    groupRooms = listOf(room),
                    activeGroupRoomId = null,
                    groupRoomsSupported = true,
                    onOpenGroupRoom = { openedRoomId = it },
                    onCreateGroupRoom = { createClicked = true },
                )
            }
        }

        composeRule.onNodeWithTag("drawer_tab_bots").performClick()
        composeRule.onNodeWithTag("drawer_new_group_room_button").assertIsDisplayed()
        composeRule.onNodeWithTag("drawer_group_room_row_room-1").assertIsDisplayed().performClick()
        assertEquals("room-1", openedRoomId)

        composeRule.onNodeWithTag("drawer_new_group_room_button").performClick()
        assertEquals(true, createClicked)
    }
}
