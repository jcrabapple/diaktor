package com.hermes.android.protocol.model

import com.hermes.android.protocol.security.SecretRedactor
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

// ── Hosted Multi-Bot Group Rooms (`groups.*`) ────────────────────────────────────────────────

@Serializable
data class RoomMember(
    @SerialName("member_id") val memberId: String? = null,
    val profile: String? = null,
    val handle: String? = null,
    @SerialName("display_name") val displayName: String? = null,
    val target: JsonObject? = null,
) {
    val effectiveId: String
        get() = memberId?.takeIf { it.isNotBlank() }
            ?: profile?.takeIf { it.isNotBlank() }
            ?: handle?.takeIf { it.isNotBlank() }
            ?: "member"

    val effectiveLabel: String
        get() = displayName?.takeIf { it.isNotBlank() }
            ?: profile?.takeIf { it.isNotBlank() }
            ?: handle?.takeIf { it.isNotBlank() }
            ?: effectiveId

    val effectiveHandle: String
        get() = handle?.takeIf { it.isNotBlank() }
            ?: profile?.takeIf { it.isNotBlank() }
            ?: effectiveId
}

@Serializable
data class RoomMemberInput(
    @SerialName("member_id") val memberId: String? = null,
    val profile: String? = null,
    val handle: String? = null,
    @SerialName("display_name") val displayName: String? = null,
    val target: JsonObject? = null,
)

@Serializable
data class RoomActor(
    val kind: String,
    val id: String,
    val profile: String? = null,
    @SerialName("display_name") val displayName: String? = null,
    @SerialName("connection_id") val connectionId: String? = null,
)

@Serializable
data class RoomEvent(
    @SerialName("room_id") val roomId: String,
    val seq: Long,
    @SerialName("event_id") val eventId: String,
    val kind: String,
    val actor: RoomActor,
    @SerialName("authority_epoch") val authorityEpoch: Int? = null,
    val payload: JsonObject = JsonObject(emptyMap()),
    @SerialName("created_at") val createdAt: Double = 0.0,
    val idempotent: Boolean = false,
)

@Serializable
data class Room(
    @SerialName("room_id") val roomId: String,
    val name: String,
    val members: List<RoomMember> = emptyList(),
    @SerialName("authority_gateway_id") val authorityGatewayId: String = "",
    @SerialName("authority_epoch") val authorityEpoch: Int = 1,
    val revision: Int = 1,
    @SerialName("created_at") val createdAt: Double = 0.0,
    @SerialName("updated_at") val updatedAt: Double = 0.0,
    val idempotent: Boolean = false,
    @SerialName("disbanded_at") val disbandedAt: Double? = null,
    @SerialName("latest_seq") val latestSeq: Long? = null,
    val adopted: Boolean? = null,
    @SerialName("claim_event") val claimEvent: RoomEvent? = null,
    @SerialName("authority_claim") val authorityClaim: RoomEvent? = null,
    val event: RoomEvent? = null,
)

@Serializable
data class RoomAuthority(
    @SerialName("gateway_id") val gatewayId: String,
    val epoch: Int,
)

@Serializable
data class RoomContext(
    val purpose: String = "",
    val notes: String = "",
    val routing: String = "everyone",
    @SerialName("lead_member_id") val leadMemberId: String = "",
)

@Serializable
data class RoomExecutionPolicy(
    val version: Int = 1,
    @SerialName("target_profile") val targetProfile: String = "",
    @SerialName("enabled_toolsets") val enabledToolsets: List<String> = emptyList(),
    @SerialName("approval_mode") val approvalMode: String = "",
    @SerialName("max_iterations") val maxIterations: Int = 0,
    @SerialName("policy_digest") val policyDigest: String = "",
)

@Serializable
data class RoomLinkEndpoint(
    val available: Boolean = false,
    val url: String? = null,
    @SerialName("transport_security") val transportSecurity: String? = null,
    val reason: String? = null,
)

@Serializable
data class RoomLinkCatalog(
    @SerialName("installation_id") val installationId: String = "",
    @SerialName("protocol_versions") val protocolVersions: List<Int> = emptyList(),
    @SerialName("link_modes") val linkModes: List<String> = emptyList(),
    @SerialName("persistent_process") val persistentProcess: Boolean = false,
    val text: Boolean = true,
    val attachments: Boolean = false,
    @SerialName("execution_policy") val executionPolicy: RoomExecutionPolicy? = null,
    @SerialName("catalog_digest") val catalogDigest: String = "",
    val endpoint: RoomLinkEndpoint? = null,
)

@Serializable
data class RoomLinkStatus(
    val enabled: Boolean = false,
    val profile: String? = null,
    val catalog: RoomLinkCatalog? = null,
    val endpoint: RoomLinkEndpoint? = null,
    val reason: String? = null,
)

@Serializable
data class PeerRouteStatus(
    @SerialName("room_id") val roomId: String,
    @SerialName("member_id") val memberId: String,
    val status: String,
)

@Serializable
data class RoomMemberActivity(
    @SerialName("member_id") val memberId: String,
    val status: String,
    @SerialName("thread_id") val threadId: String? = null,
    @SerialName("round_index") val roundIndex: Int? = null,
    @SerialName("started_at") val startedAt: Double? = null,
    val tool: String? = null,
    @SerialName("progress_at") val progressAt: Double? = null,
)

@Serializable
data class RoomDriverStatus(
    val running: Boolean = false,
    val working: Boolean = false,
    val blocked: Boolean = false,
    val counts: Map<String, Int> = emptyMap(),
    @SerialName("pending_actions") val pendingActions: List<JsonObject> = emptyList(),
    @SerialName("member_activity") val memberActivity: List<RoomMemberActivity> = emptyList(),
    @SerialName("last_error") val lastError: String? = null,
    @SerialName("max_rounds") val maxRounds: Int? = null,
    @SerialName("max_continues") val maxContinues: Int? = null,
    @SerialName("routing_modes") val routingModes: List<String>? = null,
    @SerialName("peer_routes") val peerRoutes: List<PeerRouteStatus> = emptyList(),
)

/**
 * Typed view over `driver_status.pending_actions[]` rows (`attempt_action` or approval prompt).
 */
data class RoomPendingAction(
    val kind: String,
    val memberId: String,
    val taskId: String,
    val executionGeneration: Int,
    val requestId: String? = null,
    val command: String? = null,
    val description: String? = null,
    val toolName: String? = null,
    val choices: List<String> = emptyList(),
    val reason: String? = null,
    val raw: JsonObject = JsonObject(emptyMap()),
) {
    companion object {
        fun fromJson(obj: JsonObject): RoomPendingAction? {
            val kind = obj["kind"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
            val memberId = obj["member_id"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val taskId = obj["task_id"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val generation = obj["execution_generation"]?.jsonPrimitive?.intOrNull ?: 1
            val requestId = obj["request_id"]?.jsonPrimitive?.contentOrNull
                ?: obj["prompt_id"]?.jsonPrimitive?.contentOrNull
            val command = obj["command"]?.jsonPrimitive?.contentOrNull
            val description = obj["description"]?.jsonPrimitive?.contentOrNull
            val toolName = obj["tool_name"]?.jsonPrimitive?.contentOrNull
            val choices = runCatching {
                obj["choices"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
            }.getOrDefault(emptyList())
            val reason = obj["reason"]?.jsonPrimitive?.contentOrNull
            return RoomPendingAction(
                kind = kind,
                memberId = memberId,
                taskId = taskId,
                executionGeneration = generation,
                requestId = requestId,
                command = command,
                description = description,
                toolName = toolName,
                choices = choices,
                reason = reason,
                raw = obj,
            )
        }
    }
}

@Serializable
data class RoomAttachmentManifestItem(
    @SerialName("attachment_id") val attachmentId: String,
    val kind: String,
    val name: String,
    val size: Long,
    val mime: String,
)

@Serializable
data class RoomAttachment(
    @SerialName("attachment_id") val attachmentId: String,
    val kind: String,
    val name: String,
    val size: Long,
    val mime: String,
    val sha256: String = "",
    val state: String = "",
    @SerialName("created_at") val createdAt: Double = 0.0,
    val idempotent: Boolean = false,
    @SerialName("event_id") val eventId: String? = null,
) {
    fun toManifestItem(): RoomAttachmentManifestItem = RoomAttachmentManifestItem(
        attachmentId = attachmentId,
        kind = kind,
        name = name,
        size = size,
        mime = mime,
    )
}

@Serializable
data class RoomAttachmentBytes(
    @SerialName("attachment_id") val attachmentId: String,
    val kind: String,
    val name: String,
    val size: Long,
    val mime: String,
    val sha256: String = "",
    val state: String = "",
    @SerialName("created_at") val createdAt: Double = 0.0,
    val idempotent: Boolean = false,
    @SerialName("event_id") val eventId: String? = null,
    @SerialName("data_base64") val dataBase64: String,
) {
    override fun toString(): String =
        "RoomAttachmentBytes(attachmentId='$attachmentId', name='$name', size=$size, mime='$mime', dataBase64=***)"
}

@Serializable
data class RoomTaskReceipt(
    @SerialName("room_id") val roomId: String,
    @SerialName("task_id") val taskId: String,
    @SerialName("thread_id") val threadId: String,
    @SerialName("turn_id") val turnId: String,
    val status: String,
    @SerialName("execution_generation") val executionGeneration: Int,
    @SerialName("cancel_generation") val cancelGeneration: Int,
)

@Serializable
data class RoomTombstone(
    @SerialName("room_id") val roomId: String,
    @SerialName("disbanded_at") val disbandedAt: Double,
    val idempotent: Boolean = false,
    @SerialName("history_expired") val historyExpired: Boolean? = null,
    val event: RoomEvent? = null,
)

// ── RPC Params & Results ─────────────────────────────────────────────────────────────────────

@Serializable
data class GroupsCapabilitiesParams(
    val profile: String? = null,
)

@Serializable
data class GroupsCapabilitiesResult(
    @SerialName("protocol_version") val protocolVersion: Int = 1,
    val driver: Boolean = false,
    @SerialName("persistent_process") val persistentProcess: Boolean = false,
    @SerialName("authority_gateway_id") val authorityGatewayId: String = "",
    @SerialName("room_link") val roomLink: RoomLinkStatus = RoomLinkStatus(),
    val features: List<String> = emptyList(),
    val methods: List<String> = emptyList(),
    @SerialName("max_log_limit") val maxLogLimit: Int = 500,
    @SerialName("seatable_profiles") val seatableProfiles: List<String>? = null,
)

@Serializable
data class GroupsListParams(
    val profile: String? = null,
    @SerialName("include_disbanded") val includeDisbanded: Boolean? = null,
    val limit: Int? = null,
    val offset: Int? = null,
)

@Serializable
data class GroupsListResult(
    val rooms: List<Room> = emptyList(),
    @SerialName("next_offset") val nextOffset: Int? = null,
)

@Serializable
data class GroupsCreateParams(
    val profile: String? = null,
    @SerialName("room_id") val roomId: String,
    val name: String,
    val members: List<RoomMemberInput>,
    @SerialName("authority_gateway_id") val authorityGatewayId: String? = null,
)

@Serializable
data class GroupsCreateResult(
    val room: Room,
)

@Serializable
data class GroupsStateParams(
    val profile: String? = null,
    @SerialName("room_id") val roomId: String,
    @SerialName("include_disbanded") val includeDisbanded: Boolean? = null,
)

@Serializable
data class GroupsStateResult(
    val room: Room,
    @SerialName("driver_status") val driverStatus: RoomDriverStatus? = null,
    val context: RoomContext? = null,
    @SerialName("change_events") val changeEvents: Boolean? = null,
)

@Serializable
data class GroupsLogParams(
    val profile: String? = null,
    @SerialName("room_id") val roomId: String,
    @SerialName("since_seq") val sinceSeq: Long? = null,
    val limit: Int? = null,
    @SerialName("include_disbanded") val includeDisbanded: Boolean? = null,
)

@Serializable
data class GroupsLogResult(
    val events: List<RoomEvent> = emptyList(),
    val cursor: Long = 0L,
    @SerialName("latest_seq") val latestSeq: Long = 0L,
    @SerialName("has_more") val hasMore: Boolean = false,
    val authority: RoomAuthority? = null,
)

@Serializable
data class GroupsSendUserPayload(
    val text: String,
    @SerialName("thread_id") val threadId: String,
    val attachments: List<RoomAttachmentManifestItem>? = null,
)

@Serializable
data class GroupsSendParams(
    val profile: String? = null,
    @SerialName("room_id") val roomId: String,
    @SerialName("event_id") val eventId: String? = null,
    val payload: GroupsSendUserPayload,
)

@Serializable
data class GroupsSendResult(
    val event: RoomEvent,
    @SerialName("client_event_id") val clientEventId: String? = null,
    val accepted: Boolean = true,
    @SerialName("driver_started") val driverStarted: Boolean = false,
)

@Serializable
data class GroupsRenameParams(
    val profile: String? = null,
    @SerialName("room_id") val roomId: String,
    @SerialName("event_id") val eventId: String,
    val name: String,
)

@Serializable
data class GroupsRenameResult(
    val room: Room,
)

@Serializable
data class GroupsContextParams(
    val profile: String? = null,
    @SerialName("room_id") val roomId: String,
    @SerialName("event_id") val eventId: String,
    val purpose: String,
    val notes: String,
    val routing: String? = null,
    @SerialName("lead_member_id") val leadMemberId: String? = null,
)

@Serializable
data class GroupsContextResult(
    val context: RoomContext,
    val event: RoomEvent,
)

@Serializable
data class GroupsStopParams(
    val profile: String? = null,
    @SerialName("room_id") val roomId: String,
    @SerialName("cancel_id") val cancelId: String? = null,
)

@Serializable
data class GroupsStopResult(
    val cancelled: Int = 0,
)

@Serializable
data class GroupsContinueParams(
    val profile: String? = null,
    @SerialName("room_id") val roomId: String,
    @SerialName("discussion_event_id") val discussionEventId: String,
)

@Serializable
data class GroupsContinueResult(
    val continued: Boolean = true,
    val event: RoomEvent,
)

@Serializable
data class GroupsRetryParams(
    val profile: String? = null,
    @SerialName("room_id") val roomId: String,
    @SerialName("task_id") val taskId: String,
    @SerialName("member_id") val memberId: String? = null,
    @SerialName("execution_generation") val executionGeneration: Int? = null,
)

@Serializable
data class GroupsRetryResult(
    val retried: Boolean = true,
    val task: RoomTaskReceipt,
)

@Serializable
data class GroupsDiscardParams(
    val profile: String? = null,
    @SerialName("room_id") val roomId: String,
    @SerialName("member_id") val memberId: String,
    @SerialName("task_id") val taskId: String,
    @SerialName("execution_generation") val executionGeneration: Int,
)

@Serializable
data class GroupsDiscardResult(
    val discarded: Boolean = true,
    val task: RoomTaskReceipt,
)

@Serializable
data class GroupsApproveParams(
    val profile: String? = null,
    @SerialName("room_id") val roomId: String,
    @SerialName("member_id") val memberId: String,
    @SerialName("task_id") val taskId: String,
    @SerialName("execution_generation") val executionGeneration: Int,
    val choice: String,
    @SerialName("request_id") val requestId: String,
)

@Serializable
data class GroupsApproveResult(
    val approved: Boolean = true,
    val result: JsonObject = JsonObject(emptyMap()),
)

@Serializable
data class GroupsDisbandParams(
    val profile: String? = null,
    @SerialName("room_id") val roomId: String,
    @SerialName("cancel_id") val cancelId: String? = null,
)

@Serializable
data class GroupsDisbandResult(
    val tombstone: RoomTombstone,
)

@Serializable
data class GroupsAttachmentUploadParams(
    val profile: String? = null,
    @SerialName("room_id") val roomId: String,
    @SerialName("upload_id") val uploadId: String,
    val kind: String,
    val name: String,
    val mime: String,
    @SerialName("data_base64") val dataBase64: String,
) {
    override fun toString(): String =
        "GroupsAttachmentUploadParams(roomId='$roomId', uploadId='$uploadId', kind='$kind', name='$name', mime='$mime', dataBase64=***)"
}

@Serializable
data class GroupsAttachmentDownloadParams(
    val profile: String? = null,
    @SerialName("room_id") val roomId: String,
    @SerialName("event_id") val eventId: String,
    @SerialName("attachment_id") val attachmentId: String,
)

@Serializable
data class GroupsChangedPayload(
    @SerialName("room_ids") val roomIds: List<String>? = null,
    @SerialName("broadcast_id") val broadcastId: String? = null,
)
