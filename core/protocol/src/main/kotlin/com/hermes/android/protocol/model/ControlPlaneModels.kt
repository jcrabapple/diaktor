package com.hermes.android.protocol.model

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/**
 * Decodes JSON booleans (`true`/`false`), SQLite integer flags (`1`/`0`), and string flags.
 */
@OptIn(ExperimentalSerializationApi::class)
object LenientBooleanSerializer : KSerializer<Boolean> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("LenientBoolean", PrimitiveKind.BOOLEAN)

    override fun deserialize(decoder: Decoder): Boolean {
        if (decoder is JsonDecoder) {
            val el = decoder.decodeJsonElement()
            if (el is JsonPrimitive) {
                el.booleanOrNull?.let { return it }
                el.intOrNull?.let { return it != 0 }
                return when (el.content.trim().lowercase()) {
                    "true", "1", "yes" -> true
                    else -> false
                }
            }
            return false
        }
        return decoder.decodeBoolean()
    }

    override fun serialize(encoder: Encoder, value: Boolean) {
        encoder.encodeBoolean(value)
    }
}

// ── Starmap (/api/learning/graph, /api/learning/node) ───────────────────────

@Serializable
data class StarmapGraphResponse(
    val nodes: List<StarmapNode> = emptyList(),
    val edges: List<StarmapEdge> = emptyList(),
    val clusters: List<StarmapCluster> = emptyList(),
    val memory: List<StarmapMemoryCard> = emptyList(),
    val stats: StarmapStats? = null,
)

@Serializable
data class StarmapNode(
    val id: String,
    val label: String,
    val kind: String = "skill", // "skill" | "memory"
    val category: String = "general",
    val timestamp: Long? = null,
    val useCount: Int = 0,
    val state: String = "active",
    val createdBy: String? = null,
    val pinned: Boolean = false,
    val memorySource: String? = null,
)

@Serializable
data class StarmapEdge(
    val source: String,
    val target: String,
)

@Serializable
data class StarmapCluster(
    val category: String,
    val count: Int = 0,
)

@Serializable
data class StarmapMemoryCard(
    val source: String = "memory",
    val timestamp: Long? = null,
    val title: String = "",
    val body: String = "",
    val fingerprint: String = "",
)

@Serializable
data class StarmapStats(
    val nodes: Int = 0,
    @SerialName("related_edges") val relatedEdges: Int = 0,
    @SerialName("memory_nodes") val memoryNodes: Int = 0,
    @SerialName("learned_skills") val learnedSkills: Int = 0,
)

// ── Cron (/api/cron/jobs) ───────────────────────────────────────────────────

@Serializable
data class CronJobSummary(
    val id: String = "",
    val name: String = "",
    val schedule: JsonElement? = null,
    @SerialName("schedule_display") val scheduleDisplay: String? = null,
    val prompt: String = "",
    val state: String = "active",
    val enabled: Boolean? = null,
    val paused: Boolean = false,
    val profile: String? = null,
    val timezone: String? = null,
    @SerialName("next_run") val nextRun: String? = null,
    @SerialName("next_run_at") val nextRunAt: String? = null,
    @SerialName("last_run_at") val lastRunAt: String? = null,
    @SerialName("last_run_status") val lastRunStatus: String? = null,
    @SerialName("last_status") val lastStatus: String? = null,
    @SerialName("last_error") val lastError: String? = null,
    val deliver: JsonElement? = null,
) {
    /** Human-readable schedule string from `schedule_display` or `schedule` object/primitive. */
    val displaySchedule: String
        get() {
            scheduleDisplay?.takeIf { it.isNotBlank() }?.let { return it }
            return when (val s = schedule) {
                is JsonPrimitive -> s.contentOrNull.orEmpty()
                is JsonObject -> (s["display"] as? JsonPrimitive)?.contentOrNull
                    ?: (s["expr"] as? JsonPrimitive)?.contentOrNull
                    ?: (s["kind"] as? JsonPrimitive)?.contentOrNull
                    ?: ""
                else -> ""
            }
        }

    /** Raw cron expression if present on a structured schedule object. */
    val rawScheduleExpr: String?
        get() = (schedule as? JsonObject)?.get("expr")?.let { (it as? JsonPrimitive)?.contentOrNull }
            ?.takeIf { it.isNotBlank() && it != displaySchedule }

    val effectiveNextRun: String?
        get() = nextRunAt?.takeIf { it.isNotBlank() } ?: nextRun?.takeIf { it.isNotBlank() }

    val effectiveStatus: String
        get() = lastStatus?.takeIf { it.isNotBlank() }
            ?: lastRunStatus?.takeIf { it.isNotBlank() }
            ?: state.ifBlank { "active" }

    val isPausedEffective: Boolean
        get() = paused || enabled == false || state.equals("paused", ignoreCase = true) || state.equals("disabled", ignoreCase = true)
}

@Serializable
data class CronActionResponse(
    val ok: Boolean = true,
    val status: String? = null,
    val cancelled: Boolean? = null,
    @SerialName("job_id") val jobId: String? = null,
)

@Serializable
data class CreateCronJobRequest(
    val name: String = "",
    val schedule: String,
    val prompt: String = "",
    val deliver: String = "local",
    val timezone: String? = null,
)

@Serializable
data class UpdateCronJobRequest(
    val updates: Map<String, JsonElement>,
)

// ── Skills (/api/skills, /api/skills/content, /api/skills/hub/*) ────────────

@Serializable
data class SaveSkillContentRequest(
    val name: String,
    val content: String,
)

@Serializable
data class HubSkillSummary(
    val name: String,
    val description: String = "",
    val source: String? = null,
    val category: String? = null,
    val identifier: String? = null,
    @SerialName("trust_level") val trustLevel: String? = null,
    val repo: String? = null,
    val tags: List<String> = emptyList(),
) {
    val effectiveIdentifier: String
        get() = identifier?.takeIf { it.isNotBlank() } ?: name
}

@Serializable
data class SkillHubInstalledEntry(
    val name: String? = null,
    @SerialName("trust_level") val trustLevel: String? = null,
    @SerialName("scan_verdict") val scanVerdict: String? = null,
)

@Serializable
data class SkillHubSearchResponse(
    val results: List<HubSkillSummary> = emptyList(),
    @SerialName("source_counts") val sourceCounts: Map<String, Int> = emptyMap(),
    @SerialName("timed_out") val timedOut: List<String> = emptyList(),
    val installed: Map<String, SkillHubInstalledEntry> = emptyMap(),
)

@Serializable
data class SkillHubInstallRequest(
    val identifier: String,
    val profile: String? = null,
)

@Serializable
data class SkillHubActionResponse(
    val ok: Boolean = true,
    val message: String? = null,
    val error: String? = null,
)

// ── Host Logs (/api/logs) ───────────────────────────────────────────────────

@Serializable
data class HostLogsResponse(
    val lines: List<String>? = null,
    val logs: List<String>? = null,
) {
    val allLines: List<String>
        get() = lines ?: logs ?: emptyList()
}

// ── Smart Replies (/api/plugins/next-prompt/*) ──────────────────────────────

@Serializable
data class NextPromptSuggestion(
    val text: String = "",
    @SerialName("session_id") val sessionId: String = "",
    val timestamp: Double = 0.0,
)

@Serializable
data class NextPromptFailure(
    val kind: String = "other",
)

@Serializable
data class NextPromptStateResponse(
    val suggestion: NextPromptSuggestion? = null,
    val error: NextPromptFailure? = null,
)

@Serializable
data class PluginsManageParams(
    val action: String,
    val name: String? = null,
    val identifier: String? = null,
    val ref: String? = null,
    val enable: Boolean? = null,
    val profile: String? = null,
)

@Serializable
data class SkillSummary(
    val name: String,
    val description: String = "",
    val category: String = "general",
    val enabled: Boolean = true,
    val locked: Boolean = false,
    val usage: Int = 0,
    val provenance: String = "agent",
    val source: String? = null,
) {
    val effectiveSource: String
        get() = provenance.ifBlank { source.orEmpty().ifBlank { "agent" } }
}

@Serializable
data class SkillContentResponse(
    val name: String = "",
    val content: String = "",
    val path: String? = null,
)

@Serializable
data class SkillToggleRequest(
    val name: String,
    val enabled: Boolean,
    val profile: String? = null,
)

@Serializable
data class SkillLockRequest(
    val name: String,
    val locked: Boolean,
    val profile: String? = null,
)

// ── MCP (/api/mcp/servers) ──────────────────────────────────────────────────

@Serializable
data class McpServersResponse(
    val servers: List<McpServerSummary> = emptyList(),
)

@Serializable
data class McpServerSummary(
    val name: String,
    val transport: String = "stdio",
    val url: String? = null,
    val command: String? = null,
    val args: List<String> = emptyList(),
    val auth: JsonElement? = null,
    val enabled: Boolean = true,
    val status: String? = null,
    val error: String? = null,
    val tools: JsonElement? = null,
    val source: String = "config",
    val plugin: String? = null,
) {
    val toolCount: Int?
        get() = when (val t = tools) {
            is JsonArray -> t.size
            is JsonObject -> (t["include"] as? JsonArray)?.size
            else -> null
        }

    val isPluginOwned: Boolean
        get() = source.equals("plugin", ignoreCase = true) || !plugin.isNullOrBlank()
}

@Serializable
data class McpEnabledToggleRequest(
    val enabled: Boolean,
    val profile: String? = null,
)

@Serializable
data class McpServerToolInfo(
    val name: String = "",
    val description: String? = null,
)

@Serializable
data class McpTestResponse(
    val ok: Boolean = false,
    val status: String? = null,
    val detail: String? = null,
    val error: String? = null,
    @SerialName("tool_count") val toolCount: Int? = null,
    val tools: List<McpServerToolInfo> = emptyList(),
) {
    val effectiveToolCount: Int
        get() = toolCount ?: tools.size
}

// ── Plugins (/api/dashboard/plugins/hub) ────────────────────────────────────

@Serializable
data class PluginHubResponse(
    val plugins: List<PluginSummary> = emptyList(),
    @SerialName("agent_plugins") val agentPlugins: List<PluginSummary> = emptyList(),
    @SerialName("orphan_dashboard_plugins") val orphanDashboardPlugins: List<PluginSummary> = emptyList(),
)

@Serializable
data class PluginSummary(
    val name: String = "",
    val label: String? = null,
    @SerialName("display_name") val displayName: String? = null,
    val description: String = "",
    val version: String? = null,
    val enabled: Boolean? = null,
    @SerialName("runtime_status") val runtimeStatus: String? = null,
    @SerialName("has_dashboard_manifest") val hasDashboardManifest: Boolean = false,
    @SerialName("auth_required") val authRequired: Boolean = false,
    val kind: String? = null,
    val source: String? = null,
) {
    val isEnabled: Boolean
        get() = when {
            runtimeStatus != null -> runtimeStatus.equals("enabled", ignoreCase = true)
            enabled != null -> enabled
            else -> true
        }

    val effectiveTitle: String
        get() = displayName?.takeIf { it.isNotBlank() }
            ?: label?.takeIf { it.isNotBlank() }
            ?: name

    val statusLabel: String
        get() = runtimeStatus?.takeIf { it.isNotBlank() }
            ?: if (isEnabled) "enabled" else "disabled"
}

// ── Memory (/api/memory) ────────────────────────────────────────────────────

@Serializable
data class MemoryStatusResponse(
    val active: String = "",
    val providers: List<MemoryProviderSummary> = emptyList(),
    @SerialName("builtin_files") val builtinFiles: Map<String, Long?> = emptyMap(),
)

@Serializable
data class MemoryProviderSummary(
    val name: String = "",
    @SerialName("display_name") val displayName: String? = null,
    val description: String = "",
    val status: String? = null,
    val ready: Boolean? = null,
    val available: Boolean = true,
    val configured: Boolean = false,
    val missing: Boolean = false,
) {
    val isReady: Boolean
        get() = ready ?: (available && configured && !missing)
}

@Serializable
data class MemoryProviderSelectRequest(
    val provider: String,
)

@Serializable
data class MemoryResetRequest(
    val target: String = "all",
)

// ── Messaging Connectors & Webhooks ─────────────────────────────────────────

@Serializable
data class MessagingPlatformsResponse(
    val platforms: List<MessagingPlatformSummary> = emptyList(),
)

@Serializable
data class MessagingPlatformSummary(
    val id: String = "",
    val name: String = "",
    val configured: Boolean = false,
    val enabled: Boolean = false,
    val connected: Boolean = false,
    val status: String? = null,
    val description: String? = null,
)

@Serializable
data class WebhooksListResponse(
    val enabled: Boolean = false,
    @SerialName("base_url") val baseUrl: String? = null,
    val subscriptions: List<WebhookRouteSummary> = emptyList(),
)

@Serializable
data class WebhookRouteSummary(
    val name: String,
    val description: String = "",
    val events: List<String> = emptyList(),
    val deliver: String = "log",
    val enabled: Boolean = true,
    val url: String? = null,
)

@Serializable
data class WebhookEnabledToggleRequest(
    val enabled: Boolean,
)

// ── Usage Analytics (/api/analytics/usage) ──────────────────────────────────

@Serializable
data class UsageAnalyticsResponse(
    @SerialName("period_days") val periodDays: Int = 30,
    val totals: UsageTotals = UsageTotals(),
    @SerialName("by_model") val byModel: List<ModelUsageEntry> = emptyList(),
    val daily: List<DailyUsageEntry> = emptyList(),
)

@Serializable
data class UsageTotals(
    val sessions: Int = 0,
    @SerialName("input_tokens") val inputTokens: Long = 0L,
    @SerialName("output_tokens") val outputTokens: Long = 0L,
    @SerialName("cache_read_tokens") val cacheReadTokens: Long = 0L,
    @SerialName("reasoning_tokens") val reasoningTokens: Long = 0L,
    @SerialName("estimated_cost") val estimatedCost: Double = 0.0,
    @SerialName("actual_cost") val actualCost: Double = 0.0,
    @SerialName("api_calls") val apiCalls: Int = 0,
    @SerialName("tool_calls") val toolCalls: Int = 0,
)

@Serializable
data class ModelUsageEntry(
    val model: String = "",
    @SerialName("input_tokens") val inputTokens: Long = 0L,
    @SerialName("output_tokens") val outputTokens: Long = 0L,
    @SerialName("estimated_cost") val estimatedCost: Double = 0.0,
    @SerialName("actual_cost") val actualCost: Double = 0.0,
    @SerialName("api_calls") val apiCalls: Int = 0,
)

@Serializable
data class DailyUsageEntry(
    val day: String = "",
    @SerialName("input_tokens") val inputTokens: Long = 0L,
    @SerialName("output_tokens") val outputTokens: Long = 0L,
    @SerialName("estimated_cost") val estimatedCost: Double = 0.0,
)

// ── Decrypted RFC 8291 Push Payload ─────────────────────────────────────────

@Serializable
data class DecryptedPushPayload(
    val v: Int = 1,
    val lane: String = "A",
    val kind: String = "approval",
    @SerialName("prompt_id") val promptId: String = "",
    @SerialName("session_id") val sessionId: String = "",
    val profile: String = "default",
    val title: String = "Hermes Alert",
    val preview: String = "",
    val source: String? = null,
    @SerialName("notification_category") val notificationCategory: String? = null,
    val status: String? = null,
) {
    val isCronNotification: Boolean
        get() = kind.contains("cron", ignoreCase = true) ||
            source?.startsWith("cron", ignoreCase = true) == true ||
            notificationCategory?.startsWith("cron", ignoreCase = true) == true ||
            sessionId.startsWith("cron", ignoreCase = true)

    val isCronFailure: Boolean
        get() = isCronNotification && (
            kind.contains("fail", ignoreCase = true) ||
                kind.contains("error", ignoreCase = true) ||
                notificationCategory?.contains("fail", ignoreCase = true) == true ||
                status.equals("error", ignoreCase = true) ||
                status.equals("failed", ignoreCase = true) ||
                title.contains("failed", ignoreCase = true) ||
                preview.contains("error", ignoreCase = true)
            )

    val isChatTurnEndNotification: Boolean
        get() = !isCronNotification && (
            kind.equals("reply", ignoreCase = true) ||
                kind.equals("message", ignoreCase = true) ||
                kind.equals("turn_end", ignoreCase = true) ||
                kind.equals("chat_reply", ignoreCase = true) ||
                notificationCategory.equals("chat_reply", ignoreCase = true)
            )
}

// ── Model Info & Picker Catalog (/api/model/info, /api/model/options) ───────

@Serializable
data class ModelInfoResponse(
    val model: String = "",
    val provider: String = "",
    @SerialName("auto_context_length") val autoContextLength: Long = 0L,
    @SerialName("config_context_length") val configContextLength: Long = 0L,
    @SerialName("effective_context_length") val effectiveContextLength: Long = 0L,
)

@Serializable
data class ModelProviderOptionRow(
    val id: String = "",
    val slug: String = "",
    val name: String = "",
    val label: String = "",
    val models: List<kotlinx.serialization.json.JsonElement> = emptyList(),
    val authenticated: Boolean = true,
) {
    val effectiveId: String get() = slug.ifBlank { id.ifBlank { name } }
    val effectiveLabel: String get() = label.ifBlank { name.ifBlank { effectiveId } }
}

@Serializable
data class ModelOptionsResponse(
    val model: String = "",
    val provider: String = "",
    val providers: List<ModelProviderOptionRow> = emptyList(),
)

// ── Session Detail, Archive/Patch, Delete (/api/sessions/{id}) ───────────────

@Serializable
data class SessionDetailRecord(
    val id: String = "",
    val source: String? = null,
    val model: String? = null,
    val title: String? = null,
    @SerialName("started_at") val startedAt: Double? = null,
    @SerialName("last_active") val lastActive: Double? = null,
    @SerialName("message_count") val messageCount: Int = 0,
    @SerialName("tool_call_count") val toolCallCount: Int = 0,
    @SerialName("input_tokens") val inputTokens: Long = 0L,
    @SerialName("output_tokens") val outputTokens: Long = 0L,
    @SerialName("cache_read_tokens") val cacheReadTokens: Long = 0L,
    @SerialName("cache_write_tokens") val cacheWriteTokens: Long = 0L,
    @SerialName("reasoning_tokens") val reasoningTokens: Long = 0L,
    @SerialName("estimated_cost_usd") val estimatedCostUsd: Double = 0.0,
    @SerialName("actual_cost_usd") val actualCostUsd: Double = 0.0,
    @SerialName("api_call_count") val apiCallCount: Int = 0,
    val pinned: Boolean = false,
    val archived: Boolean = false,
    val hidden: Boolean = false,
)

@Serializable
data class SessionDetailResponse(
    val session: SessionDetailRecord? = null,
)

@Serializable
data class SessionMutationSnapshotResponse(
    @SerialName("session_id") val sessionId: String = "",
    val exists: Boolean = false,
    @SerialName("runtime_revision") val runtimeRevision: Int = 0,
    @SerialName("runtime_generation") val runtimeGeneration: Int? = null,
)

@Serializable
data class SessionPatchRequest(
    @SerialName("request_id") val requestId: String? = null,
    @SerialName("expected_revision") val expectedRevision: Int? = null,
    @SerialName("expected_generation") val expectedGeneration: Int? = null,
    val title: String? = null,
    val pinned: Boolean? = null,
    val archived: Boolean? = null,
    val hidden: Boolean? = null,
    val unread: Boolean? = null,
    val profile: String? = null,
)

@Serializable
data class SessionDeleteResponse(
    val ok: Boolean = false,
    val id: String = "",
    val deleted: Boolean = false,
    @SerialName("already_absent") val alreadyAbsent: Boolean = false,
    @SerialName("deleted_ids") val deletedIds: List<String> = emptyList(),
)

// ── Session History Listing (/api/sessions) ─────────────────────────────────

@Serializable
data class SessionListItem(
    val id: String,
    val title: String? = null,
    val preview: String? = null,
    val model: String? = null,
    val source: String? = null,
    val profile: String? = null,
    @SerialName("started_at") val startedAt: Double? = null,
    @SerialName("last_active") val lastActive: Double? = null,
    @SerialName("message_count") val messageCount: Int = 0,
    @SerialName("is_active") @Serializable(with = LenientBooleanSerializer::class) val isActive: Boolean = false,
    @Serializable(with = LenientBooleanSerializer::class) val pinned: Boolean = false,
    @Serializable(with = LenientBooleanSerializer::class) val archived: Boolean = false,
    @Serializable(with = LenientBooleanSerializer::class) val hidden: Boolean = false,
    @Serializable(with = LenientBooleanSerializer::class) val unread: Boolean = false,
    @SerialName("_lineage_root_id") val lineageRootId: String? = null,
    @SerialName("_lineage_ids") val lineageIds: List<String> = emptyList(),
)

@Serializable
data class SessionMessagesResponse(
    @SerialName("session_id") val sessionId: String = "",
    val profile: String? = null,
    val messages: List<JsonObject> = emptyList(),
)

@Serializable
data class SessionListResponse(
    val sessions: List<SessionListItem> = emptyList(),
    val data: List<SessionListItem> = emptyList(),
    val total: Int = 0,
    val limit: Int = 25,
    val offset: Int = 0,
) {
    /** Unified list supporting both dashboard (`sessions`) and OpenAI/API (`data`) shapes. */
    val items: List<SessionListItem>
        get() = if (sessions.isNotEmpty()) sessions else data
}

// ── Hermes Kanban Plugin (/api/plugins/kanban/*) ────────────────────────────

@Serializable
data class KanbanBoardSummary(
    val slug: String = "default",
    val name: String = "",
    val description: String? = null,
    @SerialName("is_current") val isCurrent: Boolean = false,
    val total: Int = 0,
    val counts: Map<String, Int> = emptyMap(),
    @SerialName("project_name") val projectName: String? = null,
) {
    val effectiveName: String
        get() = name.ifBlank { slug.replaceFirstChar { it.uppercase() } }
}

@Serializable
data class KanbanBoardsResponse(
    val boards: List<KanbanBoardSummary> = emptyList(),
    val current: String = "default",
)

@Serializable
data class KanbanTaskProgress(
    val done: Int = 0,
    val total: Int = 0,
)

@Serializable
data class KanbanLinkCounts(
    val parents: Int = 0,
    val children: Int = 0,
)

@Serializable
data class KanbanTaskWarnings(
    val count: Int = 0,
    @SerialName("highest_severity") val highestSeverity: String? = null,
)

@Serializable
data class KanbanTaskSummary(
    val id: String = "",
    val title: String = "",
    val body: String? = null,
    val assignee: String? = null,
    val status: String = "todo",
    val priority: Int = 0,
    @SerialName("created_by") val createdBy: String? = null,
    @SerialName("created_at") val createdAt: Long? = null,
    @SerialName("started_at") val startedAt: Long? = null,
    @SerialName("completed_at") val completedAt: Long? = null,
    @SerialName("current_run_started_at") val currentRunStartedAt: Long? = null,
    @SerialName("latest_summary") val latestSummary: String? = null,
    val result: String? = null,
    @SerialName("last_failure_error") val lastFailureError: String? = null,
    @SerialName("block_kind") val blockKind: String? = null,
    @SerialName("comment_count") val commentCount: Int = 0,
    val progress: KanbanTaskProgress? = null,
    @SerialName("link_counts") val linkCounts: KanbanLinkCounts? = null,
    val warnings: KanbanTaskWarnings? = null,
    @SerialName("session_id") val sessionId: String? = null,
)

@Serializable
data class KanbanColumnGroup(
    val name: String = "",
    val tasks: List<KanbanTaskSummary> = emptyList(),
)

@Serializable
data class KanbanBoardResponse(
    val columns: List<KanbanColumnGroup> = emptyList(),
    val tenants: List<String> = emptyList(),
    val assignees: List<String> = emptyList(),
    @SerialName("latest_event_id") val latestEventId: Long = 0L,
    val now: Long = 0L,
)

@Serializable
data class KanbanComment(
    val id: Long = 0L,
    @SerialName("task_id") val taskId: String = "",
    val author: String = "",
    val body: String = "",
    @SerialName("created_at") val createdAt: Long? = null,
)

@Serializable
data class KanbanRunSummary(
    val id: Long = 0L,
    @SerialName("task_id") val taskId: String = "",
    val status: String? = null,
    val outcome: String? = null,
    @SerialName("started_at") val startedAt: Long? = null,
    @SerialName("finished_at") val finishedAt: Long? = null,
    val summary: String? = null,
    val error: String? = null,
)

@Serializable
data class KanbanTaskDetailResponse(
    val task: KanbanTaskSummary? = null,
    val comments: List<KanbanComment> = emptyList(),
    val runs: List<KanbanRunSummary> = emptyList(),
)

@Serializable
data class KanbanCreateTaskRequest(
    val title: String,
    val body: String? = null,
    val assignee: String? = null,
    val priority: Int = 0,
    val triage: Boolean = false,
)

@Serializable
data class KanbanPatchTaskRequest(
    val status: String? = null,
    val assignee: String? = null,
    val priority: Int? = null,
    val title: String? = null,
    val body: String? = null,
)

@Serializable
data class KanbanCommentRequest(
    val body: String,
    val author: String = "diaktor",
)

@Serializable
data class KanbanTaskMutationResponse(
    val task: KanbanTaskSummary? = null,
    val warning: String? = null,
)

// ── Voice Diagnostics, Leases & Profile Provisioning ────────────────────────

@Serializable
data class AudioLeaseRequest(
    val lease: String,
    val active: Boolean = true,
)

@Serializable
data class AudioLeaseResponse(
    val ok: Boolean = false,
    val lease: String = "",
    val active: Boolean = false,
    val action: String? = null,
    val error: String? = null,
)

@Serializable
data class VoiceEndpointChannelConfig(
    val mode: String = "relay",
    val provider: String? = null,
    val model: String? = null,
    val voice: String? = null,
    val reason: String? = null,
)

@Serializable
data class VoiceConfigResponse(
    val ok: Boolean = false,
    val stt: VoiceEndpointChannelConfig = VoiceEndpointChannelConfig(),
    val tts: VoiceEndpointChannelConfig = VoiceEndpointChannelConfig(),
)

@Serializable
data class VoiceLiveStatusResponse(
    val ok: Boolean = false,
    val mode: String = "chained",
    val enabled: Boolean = false,
    val available: Boolean = false,
    val model: String? = null,
    val voice: String? = null,
    val reason: String? = null,
)

@Serializable
data class ToolsetSummary(
    val name: String = "",
    val label: String = "",
    val description: String = "",
    val platform: String = "cli",
    val enabled: Boolean = false,
    val available: Boolean = false,
    val configured: Boolean = true,
    val tools: List<String> = emptyList(),
)

@Serializable
data class ToolsetToggleRequest(
    val enabled: Boolean,
    val profile: String? = null,
)

@Serializable
data class ConfigUpdateRequest(
    val config: kotlinx.serialization.json.JsonObject,
    val profile: String? = null,
)

@Serializable
data class ProfileCreateRequest(
    val name: String,
    val soul: String? = null,
    @SerialName("clone_from") val cloneFrom: String? = "default",
    @SerialName("clone_from_default") val cloneFromDefault: Boolean = false,
    @SerialName("clone_all") val cloneAll: Boolean = false,
    @SerialName("clone_channels") val cloneChannels: Boolean = false,
    @SerialName("no_skills") val noSkills: Boolean = true,
    val description: String? = null,
    val provider: String? = null,
    val model: String? = null,
    @SerialName("keep_skills") val keepSkills: List<String> = emptyList(),
    @SerialName("mirror_credentials") val mirrorCredentials: Boolean = true,
    @SerialName("share_auth") val shareAuth: Boolean = true,
)

@Serializable
data class ProfileCreateResponse(
    val ok: Boolean = false,
    val name: String = "",
    val path: String = "",
    @SerialName("model_set") val modelSet: Boolean = false,
    @SerialName("model_error") val modelError: String? = null,
    @SerialName("skills_disabled") val skillsDisabled: Int = 0,
    @SerialName("soul_set") val soulSet: Boolean = false,
    val warnings: List<String> = emptyList(),
)
