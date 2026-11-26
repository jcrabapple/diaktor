package com.hermes.android.protocol.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// ── Slash Commands & Path Completions ─────────────────────────────────────────────────────────

@Serializable
data class CompletionItem(
    val text: String,
    val display: String = "",
    val meta: String = "",
    val kind: String? = null,
)

@Serializable
data class CompletionItemsResult(
    val items: List<CompletionItem> = emptyList(),
)

@Serializable
data class CompleteSlashParams(
    val text: String? = null,
    @SerialName("session_id") val sessionId: String? = null,
    val profile: String? = null,
)

@Serializable
data class CompleteSlashResult(
    val items: List<CompletionItem> = emptyList(),
    @SerialName("replace_from") val replaceFrom: Int? = null,
)

@Serializable
data class CompletePathParams(
    val word: String? = null,
    val cwd: String? = null,
    @SerialName("session_id") val sessionId: String? = null,
    val profile: String? = null,
)

@Serializable
data class CommandsCatalogParams(
    @SerialName("session_id") val sessionId: String? = null,
    val profile: String? = null,
)

@Serializable
data class CommandCategory(
    val name: String,
    val pairs: List<List<String>> = emptyList(),
)

@Serializable
data class SkillCatalogEntry(
    val usage: Int = 0,
    val origin: String = "local",
)

@Serializable
data class CommandsCatalogResult(
    val pairs: List<List<String>> = emptyList(),
    val categories: List<CommandCategory> = emptyList(),
    val skills: Map<String, SkillCatalogEntry> = emptyMap(),
    @SerialName("skill_count") val skillCount: Int = 0,
    val warning: String = "",
    @SerialName("plugin_commands") val pluginCommands: Map<String, String> = emptyMap(),
)

@Serializable
data class SlashExecParams(
    @SerialName("session_id") val sessionId: String,
    val command: String,
    val profile: String? = null,
)

@Serializable
data class SlashExecResult(
    val output: String? = null,
    val warning: String? = null,
    val type: String? = null,
    val target: String? = null,
    val message: String? = null,
    val notice: String? = null,
    val display: String? = null,
    val name: String? = null,
    val status: String? = null,
)

@Serializable
data class CommandDispatchParams(
    val name: String,
    val arg: String? = null,
    @SerialName("session_id") val sessionId: String? = null,
    val profile: String? = null,
)

@Serializable
data class CommandDispatchResult(
    val type: String,
    val output: String? = null,
    val target: String? = null,
    val message: String? = null,
    val notice: String? = null,
    val display: String? = null,
    val name: String? = null,
    val status: String? = null,
)

// ── Subagents & Background Processes ──────────────────────────────────────────────────────────

@Serializable
data class SubagentIdParams(
    @SerialName("session_id") val sessionId: String,
    @SerialName("subagent_id") val subagentId: String,
    val profile: String? = null,
)

@Serializable
data class SubagentTailResult(
    @SerialName("subagent_id") val subagentId: String,
    val available: Boolean = false,
    val text: String = "",
    val truncated: Boolean = false,
)

@Serializable
data class SubagentSteerParams(
    @SerialName("session_id") val sessionId: String,
    @SerialName("subagent_id") val subagentId: String,
    val text: String,
    val profile: String? = null,
)

@Serializable
data class SubagentSteerResult(
    val status: String,
    @SerialName("subagent_id") val subagentId: String,
    val text: String,
)

@Serializable
data class SubagentInterruptResult(
    val found: Boolean,
    @SerialName("subagent_id") val subagentId: String,
)

@Serializable
data class ProcessListParams(
    @SerialName("session_id") val sessionId: String,
    val profile: String? = null,
)

@Serializable
data class ProcessEntry(
    @SerialName("session_id") val sessionId: String,
    val command: String = "",
    val cwd: String? = null,
    val pid: Int? = null,
    @SerialName("uptime_seconds") val uptimeSeconds: Int? = null,
    val status: String = "running",
    @SerialName("output_preview") val outputPreview: String = "",
    @SerialName("output_tail") val outputTail: String? = null,
    @SerialName("exit_code") val exitCode: Int? = null,
)

@Serializable
data class ProcessListResult(
    val processes: List<ProcessEntry> = emptyList(),
)

@Serializable
data class ProcessKillParams(
    @SerialName("session_id") val sessionId: String,
    @SerialName("process_id") val processId: String,
    val profile: String? = null,
)

@Serializable
data class ProcessKillResult(
    val status: String,
    @SerialName("session_id") val sessionId: String? = null,
    val command: String? = null,
    @SerialName("exit_code") val exitCode: Int? = null,
    val output: String? = null,
    val error: String? = null,
)

// ── Workspace Files & Git REST DTOs ───────────────────────────────────────────────────────────

@Serializable
data class WorkspaceFileEntry(
    val name: String,
    val path: String,
    @SerialName("is_dir") val isDir: Boolean = false,
    val size: Long = 0L,
    val modified: Double? = null,
)

@Serializable
data class WorkspaceFileListResponse(
    val path: String = "",
    val entries: List<WorkspaceFileEntry> = emptyList(),
)

@Serializable
data class WorkspaceFileReadResponse(
    val path: String = "",
    val content: String = "",
    val truncated: Boolean = false,
)

@Serializable
data class GitChangedFile(
    val path: String,
    val status: String = "M",
    val staged: Boolean = false,
    val additions: Int = 0,
    val deletions: Int = 0,
)

@Serializable
data class GitStatusResponse(
    val branch: String = "",
    val ahead: Int = 0,
    val behind: Int = 0,
    val clean: Boolean = true,
    val files: List<GitChangedFile> = emptyList(),
)

@Serializable
data class GitFileDiffResponse(
    val path: String = "",
    val diff: String = "",
)
