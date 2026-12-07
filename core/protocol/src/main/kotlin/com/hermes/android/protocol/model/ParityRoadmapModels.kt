package com.hermes.android.protocol.model

import com.hermes.android.protocol.security.SecretRedactor
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

// ── Priority 3: Full Bot CRUD, SOUL.md & Avatar Assets ────────────────────────────────────────

@Serializable
data class ProfilesCreateParams(
    val profile: String? = null,
    val name: String,
    val description: String? = null,
    @SerialName("clone_from") val cloneFrom: String? = null,
    @SerialName("clone_all") val cloneAll: Boolean? = null,
    val soul: String? = null,
    val model: String? = null,
    val provider: String? = null,
    @SerialName("share_auth") val shareAuth: Boolean? = null,
    @SerialName("mirror_credentials") val mirrorCredentials: Boolean? = null,
)

@Serializable
data class ProfileMirroredInfo(
    val env: Boolean = false,
    val auth: JsonElement? = null,
    @SerialName("model_inherited") val modelInherited: Boolean = false,
    val voice: Boolean = false,
)

@Serializable
data class ProfilesCreateResult(
    val ok: Boolean = true,
    val name: String,
    val path: String = "",
    @SerialName("soul_written") val soulWritten: Boolean = false,
    @SerialName("model_set") val modelSet: Boolean = false,
    val mirrored: ProfileMirroredInfo? = null,
    val warnings: List<String> = emptyList(),
)

@Serializable
data class ProfileNameParams(
    val profile: String? = null,
    val name: String? = null,
)

@Serializable
data class ProfileModelPin(
    val provider: String = "",
    val default: String = "",
)

@Serializable
data class ProfilesDescribeResult(
    val name: String,
    val description: String = "",
    val soul: String = "",
    val model: ProfileModelPin = ProfileModelPin(),
    @SerialName("toolsets_pinned") val toolsetsPinned: Boolean = false,
)

@Serializable
data class ProfilesConfigureParams(
    val profile: String? = null,
    val name: String? = null,
    @SerialName("ui_meta") val uiMeta: Map<String, JsonElement>? = null,
    val soul: String? = null,
    val description: String? = null,
    val model: String? = null,
    val provider: String? = null,
    @SerialName("confirm_expensive_model") val confirmExpensiveModel: Boolean? = null,
    @SerialName("disabled_skills") val disabledSkills: List<String>? = null,
    @SerialName("enabled_toolsets") val enabledToolsets: List<String>? = null,
    @SerialName("enabled_mcp_servers") val enabledMcpServers: List<String>? = null,
)

@Serializable
data class ProfilesConfigureResult(
    val ok: Boolean = true,
    val applied: JsonObject = JsonObject(emptyMap()),
    @SerialName("confirm_required") val confirmRequired: Boolean? = null,
    @SerialName("confirm_message") val confirmMessage: String? = null,
)

@Serializable
data class ProfilesSetAssetParams(
    val profile: String? = null,
    val name: String? = null,
    val asset: String = "avatar",
    val data: String? = null,
    val clear: Boolean? = null,
) {
    override fun toString(): String =
        "ProfilesSetAssetParams(profile=$profile, name=$name, asset=$asset, data=${if (data != null) "<${data.length} chars>" else "null"}, clear=$clear)"
}

@Serializable
data class ProfilesSetAssetResult(
    val ok: Boolean = true,
    val asset: String = "avatar",
    val size: Int = 0,
    val removed: Int? = null,
)

@Serializable
data class ProfilesGetAssetParams(
    val profile: String? = null,
    val name: String? = null,
    val asset: String = "avatar",
)

@Serializable
data class ProfilesGetAssetResult(
    val found: Boolean = false,
    val mime: String? = null,
    val size: Int? = null,
    val data: String? = null,
) {
    override fun toString(): String =
        "ProfilesGetAssetResult(found=$found, mime=$mime, size=$size, data=${if (data != null) "<${data.length} chars>" else "null"})"
}

@Serializable
data class ProfileSoulResponse(
    val content: String = "",
    val exists: Boolean = false,
)

@Serializable
data class ProfileSoulUpdateBody(
    val content: String,
)

@Serializable
data class ProfileRenameBody(
    @SerialName("new_name") val newName: String,
)

@Serializable
data class ProfileDeleteResponse(
    val ok: Boolean = true,
    val path: String = "",
    @SerialName("settlement_pending") val settlementPending: Boolean = false,
)

// ── Priority 4: Projects Filter/CRUD, Threads & Workspace Move ────────────────────────────────

@Serializable
data class ProjectFolder(
    val path: String,
    val label: String? = null,
    @SerialName("is_primary") val isPrimary: Boolean = false,
    @SerialName("added_at") val addedAt: Long? = null,
)

@Serializable
data class ProjectInfo(
    val id: String,
    val slug: String = "",
    val name: String,
    val description: String? = null,
    val icon: String? = null,
    val color: String? = null,
    @SerialName("board_slug") val boardSlug: String? = null,
    @SerialName("primary_path") val primaryPath: String? = null,
    val archived: Boolean = false,
    @SerialName("created_at") val createdAt: Long = 0L,
    val folders: List<ProjectFolder> = emptyList(),
)

@Serializable
data class ProjectsPayload(
    val projects: List<ProjectInfo> = emptyList(),
    @SerialName("active_id") val activeId: String? = null,
)

@Serializable
data class ProjectResult(
    val project: ProjectInfo,
)

@Serializable
data class OptionalProjectResult(
    val project: ProjectInfo? = null,
)

@Serializable
data class ProjectIdParams(
    val profile: String? = null,
    val id: String,
)

@Serializable
data class ProjectsCreateParams(
    val profile: String? = null,
    val name: String,
    val folders: List<String>? = null,
    val slug: String? = null,
    @SerialName("primary_path") val primaryPath: String? = null,
    val description: String? = null,
    val icon: String? = null,
    val color: String? = null,
    val use: Boolean? = null,
)

@Serializable
data class ProjectsUpdateParams(
    val profile: String? = null,
    val id: String,
    val name: String? = null,
    val description: String? = null,
    val icon: String? = null,
    val color: String? = null,
)

@Serializable
data class ProjectsSetActiveParams(
    val profile: String? = null,
    val id: String? = null,
)

@Serializable
data class ActiveProjectIdResult(
    @SerialName("active_id") val activeId: String? = null,
)

@Serializable
data class ProjectTreeSession(
    val id: String = "",
    @SerialName("session_id") val sessionId: String = "",
    val title: String = "",
    val source: String? = null,
    @SerialName("started_at") val startedAt: Double? = null,
    @SerialName("last_active") val lastActive: Double? = null,
    @SerialName("message_count") val messageCount: Int = 0,
    val profile: String? = null,
) {
    val effectiveId: String get() = id.ifBlank { sessionId }
}

@Serializable
data class ProjectTreeLane(
    val id: String = "",
    val label: String = "",
    val path: String? = null,
    val isMain: Boolean = false,
    val isKanban: Boolean = false,
    val isGit: Boolean = true,
    val sessions: List<ProjectTreeSession> = emptyList(),
)

@Serializable
data class ProjectTreeRepo(
    val id: String = "",
    val label: String = "",
    val path: String? = null,
    val groups: List<ProjectTreeLane> = emptyList(),
    val sessionCount: Int = 0,
)

@Serializable
data class ProjectTreeNode(
    val id: String,
    val label: String,
    val path: String? = null,
    val color: String? = null,
    val icon: String? = null,
    val isAuto: Boolean = false,
    val isNoProject: Boolean = false,
    val sessionCount: Int = 0,
    val lastActive: Double = 0.0,
    val totalTokens: Long = 0L,
    val totalCostUsd: Double = 0.0,
    val repos: List<ProjectTreeRepo> = emptyList(),
    val previewSessions: List<ProjectTreeSession> = emptyList(),
    val sessionIds: List<String> = emptyList(),
)

@Serializable
data class ProjectsTreeParams(
    val profile: String? = null,
    @SerialName("preview_limit") val previewLimit: Int? = null,
    @SerialName("session_limit") val sessionLimit: Int? = null,
)

@Serializable
data class ProjectsTreeResult(
    val projects: List<ProjectTreeNode> = emptyList(),
    @SerialName("active_id") val activeId: String? = null,
    @SerialName("scoped_session_ids") val scopedSessionIds: List<String> = emptyList(),
)

@Serializable
data class ProjectsProjectSessionsParams(
    val profile: String? = null,
    @SerialName("project_id") val projectId: String,
    @SerialName("session_limit") val sessionLimit: Int? = null,
)

@Serializable
data class ProjectsProjectSessionsResult(
    val project: ProjectTreeNode? = null,
)

@Serializable
data class SessionWorkspaceMoveParams(
    val profile: String? = null,
    @SerialName("session_key") val sessionKey: String,
    val cwd: String,
)

@Serializable
data class SessionWorkspaceMoveResult(
    val cwd: String = "",
    val branch: String? = null,
    @SerialName("git_repo_root") val gitRepoRoot: String? = null,
)

@Serializable
data class SessionCwdSetParams(
    @SerialName("session_id") val sessionId: String,
    val profile: String? = null,
    val cwd: String,
)

// ── Priority 5: Edit Queued Prompts & Edit/Regenerate Sent Prompts ────────────────────────────

@Serializable
data class PromptReplaceQueuedParams(
    @SerialName("session_id") val sessionId: String,
    val profile: String? = null,
    @SerialName("admission_id") val admissionId: String,
    @SerialName("submission_id") val submissionId: String,
    val text: String,
    val attachments: List<CanonicalAttachment>? = null,
    @SerialName("display_kind") val displayKind: String? = null,
    @SerialName("title_preview") val titlePreview: String? = null,
)

@Serializable
data class PromptSteerQueuedParams(
    @SerialName("session_id") val sessionId: String,
    val profile: String? = null,
    @SerialName("admission_id") val admissionId: String,
)

// ── Priority 6: Git Write Ops & Workspace File Mutations ──────────────────────────────────────

@Serializable
data class GitFileBody(
    val path: String = ".",
    val file: String,
)

@Serializable
data class GitCommitBody(
    val path: String = ".",
    val message: String,
    val push: Boolean = false,
)

@Serializable
data class GitPathBody(
    val path: String = ".",
)

@Serializable
data class GitBranchSwitchBody(
    val path: String = ".",
    val branch: String,
)

@Serializable
data class GitActionResult(
    val ok: Boolean = true,
    val message: String? = null,
    val output: String? = null,
    val url: String? = null,
    val branch: String? = null,
    val commit: String? = null,
    val error: String? = null,
)

@Serializable
data class GitBranchesResponse(
    val current: String = "",
    val branches: List<String> = emptyList(),
)

@Serializable
data class FsWriteTextBody(
    val path: String,
    val content: String,
    @SerialName("session_id") val sessionId: String? = null,
)

@Serializable
data class ManagedDirectoryCreateBody(
    val path: String,
)

@Serializable
data class ManagedFileDeleteBody(
    val path: String,
    val recursive: Boolean = false,
)

@Serializable
data class FileMutationResult(
    val ok: Boolean = true,
    val path: String = "",
    val size: Long? = null,
)

// ── Priority 7: Searchable Host Config Schema & Env Editor ────────────────────────────────────

@Serializable
data class ConfigSchemaField(
    val key: String = "",
    val path: String = "",
    val label: String = "",
    val description: String = "",
    val category: String = "general",
    val type: String = "string",
    val options: List<String> = emptyList(),
    val default: JsonElement? = null,
    @SerialName("secret") val isSecret: Boolean = false,
) {
    val effectiveKey: String get() = path.ifBlank { key }
}

@Serializable
data class ConfigSchemaResponse(
    val fields: List<ConfigSchemaField> = emptyList(),
    @SerialName("category_order") val categoryOrder: List<String> = emptyList(),
)

@Serializable
data class ConfigUpdateBody(
    val config: JsonObject,
    val profile: String? = null,
)

@Serializable
data class ConfigRawResponse(
    val yaml: String = "",
    val raw: String = "",
    val content: String = "",
    val path: String = "",
) {
    val effectiveYaml: String get() = yaml.ifBlank { raw.ifBlank { content } }

    override fun toString(): String =
        "ConfigRawResponse(path=$path, yaml=<${effectiveYaml.length} chars>)"
}

@Serializable
data class ConfigRawUpdateBody(
    @SerialName("yaml_text") val yamlText: String? = null,
    val raw: String? = null,
    val content: String? = null,
    val profile: String? = null,
) {
    override fun toString(): String =
        "ConfigRawUpdateBody(profile=$profile, yaml=<${(yamlText ?: raw ?: content).orEmpty().length} chars>)"
}

@Serializable
data class EnvVarRow(
    val key: String = "",
    val label: String = "",
    val category: String = "custom",
    val description: String = "",
    @SerialName("is_set") val isSet: Boolean = false,
    @SerialName("is_password") val isPassword: Boolean = true,
    val masked: String = "",
    val value: String = "",
    val custom: Boolean = false,
) {
    override fun toString(): String =
        "EnvVarRow(key=$key, category=$category, isSet=$isSet, isPassword=$isPassword, value=${SecretRedactor.REDACTED})"
}

@Serializable
data class EnvVarUpdateBody(
    val key: String,
    val value: String,
    val profile: String? = null,
    @SerialName("provider_setup") val providerSetup: Boolean = false,
) {
    override fun toString(): String =
        "EnvVarUpdateBody(key=$key, profile=$profile, value=${SecretRedactor.REDACTED})"
}

@Serializable
data class EnvVarDeleteBody(
    val key: String,
    val profile: String? = null,
)

// ── Priority 8: Live Provider Quota Bars & Per-Model Fast Mode ────────────────────────────────

@Serializable
data class SessionAccountUsageParams(
    @SerialName("session_id") val sessionId: String,
    val profile: String? = null,
)

@Serializable
data class NousUsageBar(
    val label: String = "",
    @SerialName("remaining_usd") val remainingUsd: Double = 0.0,
    @SerialName("total_usd") val totalUsd: Double = 0.0,
    @SerialName("spent_usd") val spentUsd: Double = 0.0,
)

@Serializable
data class NousUsageDollars(
    val available: Boolean = false,
    val status: String = "free",
    @SerialName("plan_name") val planName: String? = null,
    @SerialName("renews_at") val renewsAt: String? = null,
    @SerialName("renews_display") val renewsDisplay: String? = null,
    @SerialName("subscription_remaining_usd") val subscriptionRemainingUsd: Double? = null,
    @SerialName("topup_remaining_usd") val topupRemainingUsd: Double? = null,
    @SerialName("total_spendable_usd") val totalSpendableUsd: Double? = null,
    @SerialName("plan_bar") val planBar: NousUsageBar? = null,
    @SerialName("topup_bar") val topupBar: NousUsageBar? = null,
)

@Serializable
data class SessionAccountUsage(
    val lines: List<String> = emptyList(),
    @SerialName("nous_lines") val nousLines: List<String> = emptyList(),
    @SerialName("nous_route") val nousRoute: Boolean = false,
    @SerialName("nous_usage") val nousUsage: NousUsageDollars? = null,
)

// ── Priority 9: Gateway Out-of-Band Notifications ─────────────────────────────────────────────

@Serializable
data class NotificationShowPayload(
    val text: String = "",
    val level: String = "info",
    val kind: String = "ttl",
    @SerialName("ttl_ms") val ttlMs: Long? = null,
    val key: String? = null,
    val id: String? = null,
    val detail: String? = null,
)

@Serializable
data class SessionConfigSetParams(
    @SerialName("session_id") val sessionId: String,
    val key: String,
    val value: JsonElement,
    val profile: String? = null,
)

@Serializable
data class NotificationClearPayload(
    val key: String? = null,
    val scope: String? = null,
)
