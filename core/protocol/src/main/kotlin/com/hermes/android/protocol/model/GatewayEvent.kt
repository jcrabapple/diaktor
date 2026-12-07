package com.hermes.android.protocol.model

import com.hermes.android.protocol.HermesJson
import com.hermes.android.protocol.security.SecretRedactor
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

data class EventMeta(
    val sessionId: String,
    val seq: Long? = null,
    val replayEpoch: String? = null,
    val authorityEpoch: Int? = null,
    val executionGeneration: Int? = null,
    val admissionId: String? = null,
) {
    companion object {
        fun fromEnvelope(env: RawEventEnvelope): EventMeta = EventMeta(
            sessionId = env.sessionId,
            seq = env.seq,
            replayEpoch = env.replayEpoch,
            authorityEpoch = env.authorityEpoch,
            executionGeneration = env.executionGeneration,
            admissionId = env.admissionId,
        )
    }
}

@Serializable
data class MessageStartPayload(
    @SerialName("display_kind") val displayKind: String? = null,
    @SerialName("display_text") val displayText: String? = null,
    @SerialName("notification_category") val notificationCategory: String? = null,
    val text: String? = null,
    @SerialName("turn_id") val turnId: String? = null,
)

@Serializable
data class MessageDeltaPayload(
    val text: String? = null,
    val rendered: String? = null,
    val verbose: Boolean? = null,
    @SerialName("turn_id") val turnId: String? = null,
    val segment: Int? = null,
    val offset: Int? = null,
)

@Serializable
data class MessageInterimPayload(
    val text: String,
    @SerialName("already_streamed") val alreadyStreamed: Boolean,
    @SerialName("turn_id") val turnId: String? = null,
    val segment: Int? = null,
)

@Serializable
data class PersistedTurnPayload(
    @SerialName("row_ids") val rowIds: List<Long> = emptyList(),
    val complete: Boolean = false,
    @SerialName("user_row_id") val userRowId: Long? = null,
    @SerialName("final_assistant_row_id") val finalAssistantRowId: Long? = null,
    @SerialName("user_row_ids") val userRowIds: List<Long>? = null,
    @SerialName("submission_id") val submissionId: String? = null,
)

@Serializable
data class MessageCompletePayload(
    val text: JsonElement? = null,
    val usage: JsonObject? = null,
    val status: String? = null,
    val reasoning: String? = null,
    val warning: String? = null,
    @SerialName("response_previewed") val responsePreviewed: Boolean? = null,
    @SerialName("response_reused") val responseReused: Boolean? = null,
    @SerialName("response_transformed") val responseTransformed: Boolean? = null,
    val billing: JsonObject? = null,
    @SerialName("failure_reason") val failureReason: String? = null,
    val rendered: String? = null,
    val error: String? = null,
    val recoverable: Boolean? = null,
    @SerialName("error_surface") val errorSurface: JsonObject? = null,
    val partial: Boolean? = null,
    @SerialName("persisted_turn") val persistedTurn: PersistedTurnPayload? = null,
    val paused: Boolean? = null,
)

@Serializable
data class StreamDeltaPayload(
    val text: String,
    val rendered: String? = null,
    val verbose: Boolean? = null,
)

@Serializable
data class ToolStartPayload(
    @SerialName("tool_id") val toolId: String,
    val name: String,
    val context: String? = null,
    val args: JsonObject? = null,
    @SerialName("args_text") val argsText: String? = null,
    val preview: String? = null,
    val labels: List<JsonObject>? = null,
)

@Serializable
data class ToolCompletePayload(
    @SerialName("tool_id") val toolId: String,
    val name: String,
    val args: JsonObject? = null,
    @SerialName("duration_s") val durationSeconds: Double? = null,
    val result: JsonElement? = null,
    val summary: String? = null,
    @SerialName("result_text") val resultText: String? = null,
    @SerialName("inline_diff") val inlineDiff: String? = null,
    val todos: List<JsonElement>? = null,
    val revision: Int? = null,
    val labels: List<JsonObject>? = null,
    @SerialName("image_path") val imagePath: String? = null,
)

@Serializable
data class ToolGeneratingPayload(
    val name: String,
)

@Serializable
data class ToolProgressPayload(
    @SerialName("tool_id") val toolId: String,
    val name: String,
    val progress: Double,
    val total: Double? = null,
    val percent: Int? = null,
    val message: String? = null,
)

@Serializable
data class ToolOutputRiskPayload(
    @SerialName("tool_id") val toolId: String,
    val name: String,
    val risk: String,
    val findings: List<String> = emptyList(),
    val redacted: Boolean = false,
)

@Serializable
data class TodoUpdatedPayload(
    val todos: List<JsonElement> = emptyList(),
    val revision: Int,
)

@Serializable
data class StatusUpdatePayload(
    val kind: String,
    val text: String,
)

@Serializable
data class SessionTitlePayload(
    @SerialName("session_id") val sessionId: String,
    val title: String,
)

@Serializable
data class SubagentOutputTailEntry(
    val tool: String,
    val preview: String,
    @SerialName("is_error") val isError: Boolean = false,
)

@Serializable
data class SubagentEventPayload(
    val goal: String,
    @SerialName("task_count") val taskCount: Int,
    @SerialName("task_index") val taskIndex: Int,
    @SerialName("subagent_id") val subagentId: String? = null,
    @SerialName("parent_id") val parentId: String? = null,
    @SerialName("child_session_id") val childSessionId: String? = null,
    @SerialName("delegation_id") val delegationId: String? = null,
    val depth: Int? = null,
    val model: String? = null,
    @SerialName("tool_count") val toolCount: Int? = null,
    val toolsets: List<String>? = null,
    @SerialName("input_tokens") val inputTokens: Int? = null,
    @SerialName("output_tokens") val outputTokens: Int? = null,
    @SerialName("reasoning_tokens") val reasoningTokens: Int? = null,
    @SerialName("api_calls") val apiCalls: Int? = null,
    @SerialName("files_read") val filesRead: List<String>? = null,
    @SerialName("files_written") val filesWritten: List<String>? = null,
    @SerialName("output_tail") val outputTail: List<SubagentOutputTailEntry>? = null,
    @SerialName("tool_name") val toolName: String? = null,
    val text: String? = null,
    val status: String? = null,
    val summary: String? = null,
    @SerialName("duration_seconds") val durationSeconds: Double? = null,
    @SerialName("tool_preview") val toolPreview: String? = null,
)

@Serializable
data class TerminalOutputPayload(
    @SerialName("process_id") val processId: String,
    val chunk: String,
)

@Serializable
data class TerminalClosePayload(
    @SerialName("process_id") val processId: String,
)

/**
 * Typed gateway notification event hierarchy with lossless [Unknown] fallback (`WAVE2_ANDROID_SPEC.md` §2.3.H).
 */
sealed interface GatewayEvent {
    val meta: EventMeta

    data class GatewayReady(override val meta: EventMeta, val payload: GatewayReadyPayload) : GatewayEvent
    data class SkinChanged(override val meta: EventMeta, val payload: SkinPayload) : GatewayEvent
    data class ProfilesActivity(override val meta: EventMeta, val payload: ProfilesActivityPayload) : GatewayEvent

    data class MessageStart(override val meta: EventMeta, val payload: MessageStartPayload) : GatewayEvent
    data class MessageDelta(override val meta: EventMeta, val payload: MessageDeltaPayload) : GatewayEvent
    data class MessageInterim(override val meta: EventMeta, val payload: MessageInterimPayload) : GatewayEvent
    data class MessageComplete(override val meta: EventMeta, val payload: MessageCompletePayload) : GatewayEvent
    data class ReasoningDelta(override val meta: EventMeta, val payload: StreamDeltaPayload) : GatewayEvent
    data class ReasoningAvailable(override val meta: EventMeta, val payload: StreamDeltaPayload) : GatewayEvent
    data class ThinkingDelta(override val meta: EventMeta, val payload: StreamDeltaPayload) : GatewayEvent

    data class ToolStart(override val meta: EventMeta, val payload: ToolStartPayload) : GatewayEvent
    data class ToolComplete(override val meta: EventMeta, val payload: ToolCompletePayload) : GatewayEvent
    data class ToolGenerating(override val meta: EventMeta, val payload: ToolGeneratingPayload) : GatewayEvent
    data class ToolProgress(override val meta: EventMeta, val payload: ToolProgressPayload) : GatewayEvent
    data class ToolOutputRisk(override val meta: EventMeta, val payload: ToolOutputRiskPayload) : GatewayEvent
    data class TodoUpdated(override val meta: EventMeta, val payload: TodoUpdatedPayload) : GatewayEvent

    data class StatusUpdate(override val meta: EventMeta, val payload: StatusUpdatePayload) : GatewayEvent
    data class SessionUsage(override val meta: EventMeta, val payload: JsonObject) : GatewayEvent
    data class SessionTitle(override val meta: EventMeta, val payload: SessionTitlePayload) : GatewayEvent
    data class SessionInfo(override val meta: EventMeta, val payload: JsonObject) : GatewayEvent
    data class SessionReclaimed(override val meta: EventMeta, val payload: SessionReclaimedPayload) : GatewayEvent
    data class SessionsChanged(override val meta: EventMeta, val payload: JsonObject) : GatewayEvent

    /**
     * Synthetic client event emitted when `session.events.since` reports `snapshot_required`,
     * `truncated`, an epoch reset, or when an LRU cursor beyond `REPLAY_CURSOR_MAX = 256` is evicted.
     */
    data class SessionReplayGap(
        override val meta: EventMeta,
        val epoch: String?,
        val latestSeq: Long,
        val reason: String,
    ) : GatewayEvent

    data class ApprovalRequest(override val meta: EventMeta, val payload: CanonicalPendingPrompt) : GatewayEvent
    data class ClarifyRequest(override val meta: EventMeta, val payload: CanonicalPendingPrompt) : GatewayEvent
    data class PromptSettled(
        override val meta: EventMeta,
        val kind: String,
        val payload: PromptSettledPayload,
    ) : GatewayEvent
    data class ApprovalCancelled(override val meta: EventMeta, val payload: ApprovalCancelledPayload) : GatewayEvent
    data class RequestCancel(override val meta: EventMeta, val payload: RequestCancelPayload) : GatewayEvent

    data class ErrorEvent(override val meta: EventMeta, val payload: ErrorEventPayload) : GatewayEvent
    data class NoticeEvent(override val meta: EventMeta, val payload: NoticeEventPayload) : GatewayEvent
    data class NotificationShow(override val meta: EventMeta, val payload: NotificationShowPayload) : GatewayEvent
    data class NotificationClear(override val meta: EventMeta, val payload: NotificationClearPayload) : GatewayEvent

    data class SubagentEvent(
        override val meta: EventMeta,
        val eventType: String,
        val payload: SubagentEventPayload,
    ) : GatewayEvent

    data class TerminalOutput(override val meta: EventMeta, val payload: TerminalOutputPayload) : GatewayEvent
    data class TerminalClose(override val meta: EventMeta, val payload: TerminalClosePayload) : GatewayEvent

    data class BackgroundTaskEvent(
        override val meta: EventMeta,
        val eventType: String,
        val payload: BackgroundTaskEventPayload,
    ) : GatewayEvent

    data class SessionControlUpdated(
        override val meta: EventMeta,
        val payload: SessionControlSnapshot,
    ) : GatewayEvent

    data class MessageReaction(
        override val meta: EventMeta,
        val payload: MessageReactionEventPayload,
    ) : GatewayEvent

    data class GroupsChanged(
        override val meta: EventMeta,
        val payload: GroupsChangedPayload,
    ) : GatewayEvent

    data class Unknown(
        override val meta: EventMeta,
        val rawType: String,
        val rawPayload: JsonObject,
    ) : GatewayEvent
}

object GatewayEventDecoder {
    fun decode(
        envelope: RawEventEnvelope,
        onMalformedKnownEvent: ((type: String, redactedReason: String) -> Unit)? = null,
    ): GatewayEvent {
        val meta = EventMeta.fromEnvelope(envelope)
        val p = envelope.payload
        return try {
            when (val t = envelope.type) {
                "gateway.ready" -> GatewayEvent.GatewayReady(
                    meta,
                    HermesJson.decodeFromJsonElement(GatewayReadyPayload.serializer(), p),
                )
                "skin.changed" -> GatewayEvent.SkinChanged(
                    meta,
                    HermesJson.decodeFromJsonElement(SkinPayload.serializer(), p),
                )
                "profiles.activity" -> GatewayEvent.ProfilesActivity(
                    meta,
                    HermesJson.decodeFromJsonElement(ProfilesActivityPayload.serializer(), p),
                )
                "message.start" -> GatewayEvent.MessageStart(
                    meta,
                    HermesJson.decodeFromJsonElement(MessageStartPayload.serializer(), p),
                )
                "message.delta" -> GatewayEvent.MessageDelta(
                    meta,
                    HermesJson.decodeFromJsonElement(MessageDeltaPayload.serializer(), p),
                )
                "message.interim" -> GatewayEvent.MessageInterim(
                    meta,
                    HermesJson.decodeFromJsonElement(MessageInterimPayload.serializer(), p),
                )
                "message.complete" -> GatewayEvent.MessageComplete(
                    meta,
                    HermesJson.decodeFromJsonElement(MessageCompletePayload.serializer(), p),
                )
                "reasoning.delta" -> GatewayEvent.ReasoningDelta(
                    meta,
                    HermesJson.decodeFromJsonElement(StreamDeltaPayload.serializer(), p),
                )
                "reasoning.available" -> GatewayEvent.ReasoningAvailable(
                    meta,
                    HermesJson.decodeFromJsonElement(StreamDeltaPayload.serializer(), p),
                )
                "thinking.delta" -> GatewayEvent.ThinkingDelta(
                    meta,
                    HermesJson.decodeFromJsonElement(StreamDeltaPayload.serializer(), p),
                )
                "tool.start" -> GatewayEvent.ToolStart(
                    meta,
                    HermesJson.decodeFromJsonElement(ToolStartPayload.serializer(), p),
                )
                "tool.complete" -> GatewayEvent.ToolComplete(
                    meta,
                    HermesJson.decodeFromJsonElement(ToolCompletePayload.serializer(), p),
                )
                "tool.generating" -> GatewayEvent.ToolGenerating(
                    meta,
                    HermesJson.decodeFromJsonElement(ToolGeneratingPayload.serializer(), p),
                )
                "tool.progress" -> GatewayEvent.ToolProgress(
                    meta,
                    HermesJson.decodeFromJsonElement(ToolProgressPayload.serializer(), p),
                )
                "tool.output_risk" -> GatewayEvent.ToolOutputRisk(
                    meta,
                    HermesJson.decodeFromJsonElement(ToolOutputRiskPayload.serializer(), p),
                )
                "todo.updated" -> GatewayEvent.TodoUpdated(
                    meta,
                    HermesJson.decodeFromJsonElement(TodoUpdatedPayload.serializer(), p),
                )
                "status.update" -> GatewayEvent.StatusUpdate(
                    meta,
                    HermesJson.decodeFromJsonElement(StatusUpdatePayload.serializer(), p),
                )
                "session.usage" -> GatewayEvent.SessionUsage(meta, p)
                "session.title" -> GatewayEvent.SessionTitle(
                    meta,
                    HermesJson.decodeFromJsonElement(SessionTitlePayload.serializer(), p),
                )
                "session.info" -> GatewayEvent.SessionInfo(meta, p)
                "session.reclaimed" -> GatewayEvent.SessionReclaimed(
                    meta,
                    HermesJson.decodeFromJsonElement(SessionReclaimedPayload.serializer(), p),
                )
                "sessions.changed" -> GatewayEvent.SessionsChanged(meta, p)
                "approval.request" -> GatewayEvent.ApprovalRequest(
                    meta,
                    HermesJson.decodeFromJsonElement(CanonicalPendingPrompt.serializer(), p),
                )
                "clarify.request" -> GatewayEvent.ClarifyRequest(
                    meta,
                    HermesJson.decodeFromJsonElement(CanonicalPendingPrompt.serializer(), p),
                )
                "approval.settled" -> GatewayEvent.PromptSettled(
                    meta,
                    kind = "approval",
                    payload = HermesJson.decodeFromJsonElement(PromptSettledPayload.serializer(), p),
                )
                "clarify.settled" -> GatewayEvent.PromptSettled(
                    meta,
                    kind = "clarify",
                    payload = HermesJson.decodeFromJsonElement(PromptSettledPayload.serializer(), p),
                )
                "approval.cancelled" -> GatewayEvent.ApprovalCancelled(
                    meta,
                    HermesJson.decodeFromJsonElement(ApprovalCancelledPayload.serializer(), p),
                )
                "request.cancel" -> GatewayEvent.RequestCancel(
                    meta,
                    HermesJson.decodeFromJsonElement(RequestCancelPayload.serializer(), p),
                )
                "error" -> GatewayEvent.ErrorEvent(
                    meta,
                    HermesJson.decodeFromJsonElement(ErrorEventPayload.serializer(), p),
                )
                "notice" -> GatewayEvent.NoticeEvent(
                    meta,
                    HermesJson.decodeFromJsonElement(NoticeEventPayload.serializer(), p),
                )
                "notification.show" -> GatewayEvent.NotificationShow(
                    meta,
                    HermesJson.decodeFromJsonElement(NotificationShowPayload.serializer(), p),
                )
                "notification.clear" -> GatewayEvent.NotificationClear(
                    meta,
                    HermesJson.decodeFromJsonElement(NotificationClearPayload.serializer(), p),
                )
                "subagent.spawn_requested",
                "subagent.start",
                "subagent.progress",
                "subagent.thinking",
                "subagent.tool",
                "subagent.complete" -> GatewayEvent.SubagentEvent(
                    meta,
                    t,
                    HermesJson.decodeFromJsonElement(SubagentEventPayload.serializer(), p),
                )
                "agent.terminal.output" -> GatewayEvent.TerminalOutput(
                    meta,
                    HermesJson.decodeFromJsonElement(TerminalOutputPayload.serializer(), p),
                )
                "terminal.close" -> GatewayEvent.TerminalClose(
                    meta,
                    HermesJson.decodeFromJsonElement(TerminalClosePayload.serializer(), p),
                )
                "background.start",
                "background.complete",
                "background.failed" -> GatewayEvent.BackgroundTaskEvent(
                    meta,
                    t,
                    HermesJson.decodeFromJsonElement(BackgroundTaskEventPayload.serializer(), p),
                )
                "session.control",
                "session.control.updated" -> GatewayEvent.SessionControlUpdated(
                    meta,
                    HermesJson.decodeFromJsonElement(SessionControlSnapshot.serializer(), p),
                )
                "message.reaction",
                "message.react" -> GatewayEvent.MessageReaction(
                    meta,
                    HermesJson.decodeFromJsonElement(MessageReactionEventPayload.serializer(), p),
                )
                "groups.changed" -> GatewayEvent.GroupsChanged(
                    meta,
                    HermesJson.decodeFromJsonElement(GroupsChangedPayload.serializer(), p),
                )
                else -> GatewayEvent.Unknown(meta = meta, rawType = t, rawPayload = p)
            }
        } catch (e: Exception) {
            onMalformedKnownEvent?.invoke(envelope.type, SecretRedactor.redact(e.message))
            GatewayEvent.Unknown(meta = meta, rawType = envelope.type, rawPayload = p)
        }
    }
}
