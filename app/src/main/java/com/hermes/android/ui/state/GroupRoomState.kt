package com.hermes.android.ui.state

import com.hermes.android.protocol.model.GroupsCapabilitiesResult
import com.hermes.android.protocol.model.GroupsStateResult
import com.hermes.android.protocol.model.Room
import com.hermes.android.protocol.model.RoomAttachmentBytes
import com.hermes.android.protocol.model.RoomAttachmentManifestItem
import com.hermes.android.protocol.model.RoomEvent
import com.hermes.android.protocol.model.RoomMember
import com.hermes.android.protocol.model.RoomPendingAction
import com.hermes.android.ui.dock.ComposerAttachmentChip
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

data class PendingGroupSendIntent(
    val roomId: String,
    val eventId: String,
    val threadId: String,
    val text: String,
    val uploadedManifest: List<RoomAttachmentManifestItem> = emptyList(),
)

data class GroupRoomsUiState(
    val capabilities: GroupsCapabilitiesResult? = null,
    val isSupported: Boolean = true,
    val unavailableReason: String? = null,
    val rooms: List<Room> = emptyList(),
    val isLoadingRooms: Boolean = false,
    val roomsError: String? = null,
    val activeRoomId: String? = null,
    val activeRoomState: GroupsStateResult? = null,
    val activeRoomEvents: List<RoomEvent> = emptyList(),
    val activeRoomAuthorityEpoch: Int? = null,
    val latestSeq: Long = 0L,
    val isLoadingActiveRoom: Boolean = false,
    val activeRoomError: String? = null,
    val composerDraft: String = "",
    val attachments: List<ComposerAttachmentChip> = emptyList(),
    val isSending: Boolean = false,
    val pendingSendIntent: PendingGroupSendIntent? = null,
    val sendError: String? = null,
    val isStopping: Boolean = false,
    val isUpdatingRoom: Boolean = false,
    val downloadedAttachments: Map<String, RoomAttachmentBytes> = emptyMap(),
    val downloadingAttachmentIds: Set<String> = emptySet(),
    val createRoomSheetOpen: Boolean = false,
    val isCreatingRoom: Boolean = false,
    val createRoomError: String? = null,
    val roomSettingsSheetOpen: Boolean = false,
) {
    val activeRoom: Room?
        get() = activeRoomState?.room ?: rooms.firstOrNull { it.roomId == activeRoomId }

    val pendingActions: List<RoomPendingAction>
        get() = activeRoomState?.driverStatus?.pendingActions
            ?.mapNotNull(RoomPendingAction::fromJson)
            .orEmpty()

    val isDriverUnavailable: Boolean
        get() = capabilities != null && !capabilities.driver && activeRoomState?.driverStatus == null

    fun canUseMethod(method: String): Boolean {
        val methods = capabilities?.methods ?: return true
        return methods.isEmpty() || method in methods
    }
}

object GroupRoomHelpers {
    private val MENTION_TRIGGER_RE = Regex("""(?:^|\s)@([A-Za-z0-9._:-]*)$""")
    private val MENTION_TOKEN_RE = Regex("""@([A-Za-z0-9][A-Za-z0-9._:-]*)""")
    val RESERVED_HANDLES = setOf("all", "everyone")

    fun activeMentionQuery(text: String): String? {
        val m = MENTION_TRIGGER_RE.find(text) ?: return null
        return m.groupValues[1]
    }

    fun applyMentionPick(text: String, handle: String): String {
        val m = MENTION_TRIGGER_RE.find(text) ?: return if (text.isBlank()) "@$handle " else "$text @$handle "
        val startOfAt = text.lastIndexOf('@', startIndex = m.range.last)
        if (startOfAt < 0) return "$text @$handle "
        val prefix = text.substring(0, startOfAt)
        return "$prefix@$handle "
    }

    fun extractMentionedHandles(text: String): Set<String> =
        MENTION_TOKEN_RE.findAll(text).map { it.groupValues[1].lowercase() }.toSet()

    fun describeWhoAnswers(draft: String, state: GroupsStateResult?): String {
        val mentions = extractMentionedHandles(draft)
        val members = state?.room?.members.orEmpty()
        if ("everyone" in mentions || "all" in mentions) {
            return "Everyone in the room answers"
        }
        val matched = members.filter { m -> m.effectiveHandle.lowercase() in mentions }
        if (matched.isNotEmpty()) {
            return "Mentioned: ${matched.joinToString(", ") { "@${it.effectiveHandle}" }}"
        }
        val ctx = state?.context
        return when (ctx?.routing) {
            "lead" -> {
                val lead = members.firstOrNull { it.effectiveId == ctx.leadMemberId || it.profile == ctx.leadMemberId }
                if (lead != null) "Lead bot @${lead.effectiveHandle} answers first" else "Lead bot answers first"
            }
            "auto" -> "Gateway auto-picks who answers"
            else -> "All bots in room can answer"
        }
    }

    fun deriveSafeHandle(raw: String, used: Set<String>): String {
        val cleaned = raw.lowercase()
            .replace(Regex("""[^a-z0-9._:-]+"""), "-")
            .trim('-', '.', '_', ':')
            .ifBlank { "bot" }
        var candidate = if (cleaned in RESERVED_HANDLES) "${cleaned}-bot" else cleaned
        var idx = 2
        while (candidate in used || candidate in RESERVED_HANDLES) {
            candidate = "${cleaned}-$idx"
            idx += 1
        }
        return candidate
    }

    fun extractAttachmentsFromPayload(payload: JsonObject): List<RoomAttachmentManifestItem> {
        val arr = payload["attachments"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val id = obj["attachment_id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val kind = obj["kind"]?.jsonPrimitive?.contentOrNull ?: "file"
            val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: "file"
            val size = obj["size"]?.jsonPrimitive?.intOrNull?.toLong() ?: 0L
            val mime = obj["mime"]?.jsonPrimitive?.contentOrNull ?: "application/octet-stream"
            RoomAttachmentManifestItem(id, kind, name, size, mime)
        }
    }

    fun latestBoundedDiscussionEventId(events: List<RoomEvent>): String? {
        // Find the latest room.activity event with status == "bounded" that has not been followed by
        // room.continued or a newer message.user on the same discussion/thread.
        var candidateId: String? = null
        var candidateThread: String? = null
        for (ev in events) {
            when (ev.kind) {
                "room.activity" -> {
                    val status = ev.payload["status"]?.jsonPrimitive?.contentOrNull
                    val discId = ev.payload["discussion_event_id"]?.jsonPrimitive?.contentOrNull
                    val threadId = ev.payload["thread_id"]?.jsonPrimitive?.contentOrNull
                    if (status == "bounded" && !discId.isNullOrBlank()) {
                        candidateId = discId
                        candidateThread = threadId
                    } else if (status == "settled" && discId == candidateId) {
                        candidateId = null
                        candidateThread = null
                    }
                }
                "room.continued" -> {
                    val discId = ev.payload["discussion_event_id"]?.jsonPrimitive?.contentOrNull
                    if (discId == candidateId) {
                        candidateId = null
                        candidateThread = null
                    }
                }
                "message.user" -> {
                    val threadId = ev.payload["thread_id"]?.jsonPrimitive?.contentOrNull
                    if (candidateThread == null || threadId == candidateThread) {
                        candidateId = null
                        candidateThread = null
                    }
                }
            }
        }
        return candidateId
    }

    fun memberOutcomeLabel(member: RoomMember, events: List<RoomEvent>): String? {
        val memberId = member.effectiveId
        val latest = events.lastOrNull { ev ->
            (ev.kind == "message.member" && (ev.actor.id == memberId || ev.actor.profile == member.profile)) ||
                (ev.kind in setOf("turn.settled", "turn.failed", "turn.cancelled", "turn.deferred") &&
                    ev.payload["member_id"]?.jsonPrimitive?.contentOrNull == memberId)
        } ?: return null
        return when (latest.kind) {
            "message.member" -> "Replied"
            "turn.settled" -> {
                val passed = latest.payload["passed"]?.jsonPrimitive?.contentOrNull == "true"
                if (passed) "Passed" else "Replied"
            }
            "turn.failed" -> "Failed"
            "turn.cancelled" -> "Stopped"
            "turn.deferred" -> "Deferred"
            else -> null
        }
    }
}
