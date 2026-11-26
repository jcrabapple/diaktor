package com.hermes.android.protocol.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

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
    val schedule: String = "",
    val prompt: String = "",
    val state: String = "active",
    val enabled: Boolean = true,
    val paused: Boolean = false,
    val profile: String? = null,
    @SerialName("next_run_at") val nextRunAt: String? = null,
    @SerialName("last_run_at") val lastRunAt: String? = null,
    @SerialName("last_status") val lastStatus: String? = null,
    @SerialName("last_error") val lastError: String? = null,
    val deliver: String? = null,
)

@Serializable
data class CronActionResponse(
    val ok: Boolean = true,
    val status: String? = null,
    val cancelled: Boolean? = null,
    @SerialName("job_id") val jobId: String? = null,
)

// ── Skills (/api/skills) ────────────────────────────────────────────────────

@Serializable
data class SkillSummary(
    val name: String,
    val description: String = "",
    val category: String = "general",
    val enabled: Boolean = true,
    val locked: Boolean = false,
    val usage: Int = 0,
    val provenance: String = "agent",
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
    val auth: String? = null,
    val enabled: Boolean = true,
    val plugin: String? = null,
)

@Serializable
data class McpEnabledToggleRequest(
    val enabled: Boolean,
    val profile: String? = null,
)

@Serializable
data class McpTestResponse(
    val ok: Boolean = false,
    val status: String? = null,
    val detail: String? = null,
    @SerialName("tool_count") val toolCount: Int? = null,
)

// ── Plugins (/api/dashboard/plugins/hub) ────────────────────────────────────

@Serializable
data class PluginHubResponse(
    val plugins: List<PluginSummary> = emptyList(),
    @SerialName("agent_plugins") val agentPlugins: List<PluginSummary> = emptyList(),
)

@Serializable
data class PluginSummary(
    val name: String,
    @SerialName("display_name") val displayName: String? = null,
    val description: String = "",
    val version: String? = null,
    val enabled: Boolean = true,
    val kind: String? = null,
    val source: String? = null,
)

// ── Memory (/api/memory) ────────────────────────────────────────────────────

@Serializable
data class MemoryStatusResponse(
    val active: String = "",
    val providers: List<MemoryProviderSummary> = emptyList(),
    @SerialName("builtin_files") val builtinFiles: Map<String, Long> = emptyMap(),
)

@Serializable
data class MemoryProviderSummary(
    val name: String,
    @SerialName("display_name") val displayName: String? = null,
    val description: String = "",
    val ready: Boolean = false,
    val available: Boolean = true,
    val configured: Boolean = false,
)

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
)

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
data class SessionPatchRequest(
    val title: String? = null,
    val pinned: Boolean? = null,
    val archived: Boolean? = null,
    val hidden: Boolean? = null,
    val unread: Boolean? = null,
)

@Serializable
data class SessionDeleteResponse(
    val id: String = "",
    val deleted: Boolean = false,
)
