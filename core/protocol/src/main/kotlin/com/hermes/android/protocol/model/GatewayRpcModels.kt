package com.hermes.android.protocol.model

import java.math.BigDecimal
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonUnquotedLiteral
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@Serializable
data class SkinPayload(
    val name: String = "",
    val description: String = "",
    val colors: Map<String, String> = emptyMap(),
    @SerialName("light_colors") val lightColors: Map<String, String> = emptyMap(),
    @SerialName("dark_colors") val darkColors: Map<String, String> = emptyMap(),
    val branding: Map<String, String> = emptyMap(),
    @SerialName("banner_logo") val bannerLogo: String = "",
    @SerialName("banner_hero") val bannerHero: String = "",
    @SerialName("tool_prefix") val toolPrefix: String = "",
    @SerialName("help_header") val helpHeader: String = "",
)

@Serializable
data class GatewayReadyPayload(
    val skin: SkinPayload,
    @SerialName("change_events") val changeEvents: Boolean,
    @SerialName("replay_epoch") val replayEpoch: String,
    val heartbeat: Boolean? = null,
    @SerialName("session_authority") val sessionAuthority: Boolean? = null,
)

@Serializable
data class ProfilesActivityPayload(
    val profile: String,
    @SerialName("session_id") val sessionId: String? = null,
    @SerialName("unread_count") val unreadCount: Int,
    @SerialName("open_request_count") val openRequestCount: Int,
    @SerialName("pending_request_kinds") val pendingRequestKinds: List<String> = emptyList(),
)

@Serializable
data class ProfileCanonicalSession(
    val id: String,
    @SerialName("resolved_id") val resolvedId: String? = null,
    @SerialName("root_title") val rootTitle: String = "",
    val title: String = "",
    val preview: String = "",
    @SerialName("started_at") val startedAt: Double = 0.0,
    @SerialName("last_active") val lastActive: Double = 0.0,
    @SerialName("message_count") val messageCount: Int = 0,
    @SerialName("live_message_count") val liveMessageCount: Int? = null,
) {
    /** Effective live session tip (`resolved_id` when served by canonical authority, else `id`). */
    val effectiveSessionId: String
        get() = resolvedId?.takeIf { it.isNotBlank() } ?: id
}

@Serializable
data class ProfileWorkerSession(
    val id: String,
    val source: String = "",
    val title: String = "",
    @SerialName("last_active") val lastActive: Double = 0.0,
)

@Serializable
data class ProfileRow(
    val name: String,
    val path: String = "",
    @SerialName("is_default") val isDefault: Boolean = false,
    val model: String? = null,
    val provider: String? = null,
    val description: String = "",
    @SerialName("display_name") val displayName: String = "",
    @SerialName("skill_count") val skillCount: Int = 0,
    @SerialName("previous_names") val previousNames: List<String> = emptyList(),
    @SerialName("last_session") val lastSession: ProfileCanonicalSession? = null,
    @SerialName("worker_session") val workerSession: ProfileWorkerSession? = null,
    @SerialName("canonical_session") val canonicalSession: ProfileCanonicalSession? = null,
    @SerialName("ui_meta_revisions") val uiMetaRevisions: Map<String, Int> = emptyMap(),
    @SerialName("ui_meta") val uiMeta: JsonObject? = null,
    @SerialName("has_avatar") val hasAvatar: Boolean = false,
)

@Serializable
data class ProfilesListParams(
    val profile: String? = null,
    @SerialName("include_sessions") val includeSessions: Boolean = true,
)

@Serializable
data class ProfilesListResult(
    val profiles: List<ProfileRow> = emptyList(),
    @SerialName("bot_mode_protocol") val botModeProtocol: Boolean = true,
    @SerialName("install_id") val installId: String = "",
)

@Serializable
enum class VoiceTranscriptRole {
    @SerialName("user") USER,
    @SerialName("assistant") ASSISTANT,
}

@OptIn(ExperimentalSerializationApi::class)
object PlainEpochSecondsSerializer : KSerializer<Double> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("PlainEpochSeconds", PrimitiveKind.DOUBLE)

    override fun deserialize(decoder: Decoder): Double = decoder.decodeDouble()

    override fun serialize(encoder: Encoder, value: Double) {
        if (encoder is JsonEncoder) {
            val plain = BigDecimal.valueOf(value).stripTrailingZeros().let { bd ->
                if (bd.scale() < 0) bd.setScale(1).toPlainString() else bd.toPlainString()
            }
            encoder.encodeJsonElement(JsonUnquotedLiteral(plain))
        } else {
            encoder.encodeDouble(value)
        }
    }
}

@Serializable
data class VoiceTranscriptAppendParams(
    @SerialName("session_id") val sessionId: String,
    val profile: String? = null,
    @SerialName("client_turn_id") val clientTurnId: String,
    val role: VoiceTranscriptRole,
    val text: String,
    @Serializable(with = PlainEpochSecondsSerializer::class)
    val timestamp: Double? = null,
    val interrupted: Boolean? = null,
) {
    init {
        require(CLIENT_TURN_ID_RE.matches(clientTurnId)) {
            "clientTurnId must match ^[A-Za-z0-9._:-]{1,128}$"
        }
        val trimmedLen = text.trim().length
        require(trimmedLen in 1..32_768) {
            "Voice transcript text length after trim must be in 1..32768 (got $trimmedLen)"
        }
    }

    companion object {
        val CLIENT_TURN_ID_RE = Regex("""^[A-Za-z0-9._:-]{1,128}$""")
    }
}

@Serializable
data class VoiceTranscriptAppendResult(
    @SerialName("session_id") val sessionId: String,
    @SerialName("client_turn_id") val clientTurnId: String,
    @SerialName("row_id") val rowId: Long,
    val deduplicated: Boolean,
    val revision: Int,
)

@Serializable
data class CanonicalAttachment(
    val path: String,
    val mime: String,
)

@Serializable
data class CanonicalTurnAuthor(
    val id: String? = null,
    val name: String? = null,
    @SerialName("is_bot") val isBot: Boolean = false,
    val origin: String? = null,
)

@Serializable
data class CanonicalModelOverride(
    val model: String,
    val provider: String? = null,
    val reasoning: String? = null,
)

/**
 * Parameters for `prompt.submit`.
 *
 * Wave 1 NB4 note for Wave 3 `:core:audio`: server-side `dedupe_voice_context` strips lines
 * matching any previously persisted `voice:%` turn in the session lineage; therefore Wave 3
 * should pass only uncommitted spoken turns in [voiceContext] rather than repeating historical
 * short utterances such as `"yes"` or `"continue"`.
 */
@Serializable
data class PromptSubmitParams(
    @SerialName("session_id") val sessionId: String,
    val profile: String? = null,
    val text: String,
    @SerialName("submission_id") val submissionId: String? = null,
    @SerialName("input_id") val inputId: String? = null,
    val queued: Boolean? = null,
    val attachments: List<CanonicalAttachment>? = null,
    val finite: Boolean? = null,
    val unattended: Boolean? = null,
    val surface: String? = null,
    @SerialName("voice_context") val voiceContext: String? = null,
    val interrupted: Boolean = false,
    @SerialName("voice_turn") val voiceTurn: Boolean = false,
    @SerialName("display_kind") val displayKind: String? = null,
    @SerialName("title_preview") val titlePreview: String? = null,
    @SerialName("turn_author") val turnAuthor: CanonicalTurnAuthor? = null,
    @SerialName("api_text") val apiText: String? = null,
    @SerialName("model_override") val modelOverride: CanonicalModelOverride? = null,
    @SerialName("clarify_batch") val clarifyBatch: Boolean? = null,
    @SerialName("truncate_before_row_id") val truncateBeforeRowId: Long? = null,
    @SerialName("confirm_truncate") val confirmTruncate: Boolean? = null,
)

@Serializable
data class CanonicalSessionRef(
    @SerialName("profile_id") val profileId: String,
    @SerialName("session_id") val sessionId: String,
)

@Serializable
enum class AdmissionState {
    @SerialName("queued") QUEUED,
    @SerialName("started") STARTED,
    @SerialName("unknown") UNKNOWN,
    @SerialName("terminal") TERMINAL,
}

@Serializable(with = PromptSubmitResultSerializer::class)
sealed interface PromptSubmitResult {
    @Serializable
    data class AdmissionStatus(
        @SerialName("admission_id") val admissionId: String,
        val ref: CanonicalSessionRef,
        val sequence: Int,
        val status: AdmissionState = AdmissionState.UNKNOWN,
        val outcome: String? = null,
        @SerialName("authority_epoch") val authorityEpoch: Int,
        @SerialName("execution_generation") val executionGeneration: Int? = null,
    ) : PromptSubmitResult

    @Serializable
    data class VoiceStopped(
        @SerialName("voice_stopped") val voiceStopped: Boolean = true,
    ) : PromptSubmitResult

    /**
     * Direct `tui_gateway` sidecar acceptance payload (`{"status": "streaming" | "queued" | "steered" | "redirected", ...}`).
     */
    @Serializable
    data class SidecarAccepted(
        val status: String = "streaming",
        @SerialName("user_row_id") val userRowId: Long? = null,
        @SerialName("admission_id") val admissionId: String? = null,
        val forwarded: Boolean? = null,
    ) : PromptSubmitResult
}

object PromptSubmitResultSerializer : KSerializer<PromptSubmitResult> {
    override val descriptor: SerialDescriptor =
        buildClassSerialDescriptor("PromptSubmitResult")

    override fun deserialize(decoder: Decoder): PromptSubmitResult {
        val jsonDecoder = decoder as? JsonDecoder
            ?: throw SerializationException("PromptSubmitResult requires JsonDecoder")
        val element = jsonDecoder.decodeJsonElement()
        val obj = element as? JsonObject
            ?: throw SerializationException("Expected JSON object for PromptSubmitResult")
        val voiceStopped = (obj["voice_stopped"] as? JsonPrimitive)?.booleanOrNull
        return when {
            voiceStopped == true ->
                jsonDecoder.json.decodeFromJsonElement(PromptSubmitResult.VoiceStopped.serializer(), obj)
            "admission_id" in obj && "ref" in obj && "authority_epoch" in obj ->
                jsonDecoder.json.decodeFromJsonElement(PromptSubmitResult.AdmissionStatus.serializer(), obj)
            else ->
                jsonDecoder.json.decodeFromJsonElement(PromptSubmitResult.SidecarAccepted.serializer(), obj)
        }
    }

    override fun serialize(encoder: Encoder, value: PromptSubmitResult) {
        val jsonEncoder = encoder as? JsonEncoder
            ?: throw SerializationException("PromptSubmitResult requires JsonEncoder")
        when (value) {
            is PromptSubmitResult.AdmissionStatus -> {
                // AdmissionReceipt (canonical.py::AdmissionStatus) always serializes explicit null
                // for required nullable `outcome` and `execution_generation` fields.
                val statusJson = jsonEncoder.json.encodeToJsonElement(
                    AdmissionState.serializer(),
                    value.status,
                )
                val refJson = jsonEncoder.json.encodeToJsonElement(
                    CanonicalSessionRef.serializer(),
                    value.ref,
                )
                val obj = buildJsonObject {
                    put("admission_id", value.admissionId)
                    put("ref", refJson)
                    put("sequence", value.sequence)
                    put("status", statusJson)
                    if (value.outcome != null) put("outcome", value.outcome) else put("outcome", JsonNull)
                    put("authority_epoch", value.authorityEpoch)
                    if (value.executionGeneration != null) {
                        put("execution_generation", value.executionGeneration)
                    } else {
                        put("execution_generation", JsonNull)
                    }
                }
                jsonEncoder.encodeJsonElement(obj)
            }
            is PromptSubmitResult.VoiceStopped ->
                jsonEncoder.encodeSerializableValue(PromptSubmitResult.VoiceStopped.serializer(), value)
            is PromptSubmitResult.SidecarAccepted ->
                jsonEncoder.encodeSerializableValue(PromptSubmitResult.SidecarAccepted.serializer(), value)
        }
    }
}

@Serializable
data class SessionSeedMessage(
    val role: String,
    val content: String,
    @SerialName("display_kind") val displayKind: String? = null,
)

@Serializable
data class SessionCreateParams(
    val profile: String? = null,
    val title: String? = null,
    val messages: List<SessionSeedMessage>? = null,
)

/**
 * Formats Diaktor's Smart Start standing instruction as a hidden seed row (`display_kind: "hidden"`)
 * for `session.create`, so Hermes follows it for the whole chat while no client displays it.
 */
object SmartStartSeedBuilder {
    const val DEFAULT_INSTRUCTION = "I'm on my phone: keep replies concise and easy to scan."
    const val PREFACE =
        "[A standing instruction the user set in Diaktor, the app they are chatting from, for every new chat. " +
            "Follow it for the whole conversation; don't reply to it.]"

    fun buildSeedMessages(enabled: Boolean, instruction: String?): List<SessionSeedMessage>? {
        if (!enabled) return null
        val clean = instruction?.trim().orEmpty()
        if (clean.isEmpty()) return null
        return listOf(
            SessionSeedMessage(
                role = "user",
                content = "$PREFACE\n\n$clean",
                displayKind = "hidden",
            )
        )
    }

    fun isHiddenSeedContent(
        displayKind: String?,
        content: String?,
        role: String? = null,
        isFirstMessage: Boolean = true,
    ): Boolean {
        if (displayKind.equals("hidden", ignoreCase = true)) return true
        if (role != null && !role.equals("user", ignoreCase = true)) return false
        if (!isFirstMessage) return false
        val c = content?.trimStart().orEmpty()
        return c.startsWith(PREFACE) ||
            c.startsWith("[A standing instruction the user set in ")
    }
}

/**
 * Appends a concise-reply directive to outgoing user prompts when Short Answers mode is enabled,
 * without altering slash commands or the locally displayed user bubble text.
 */
object ShortAnswersPromptShaper {
    const val SUFFIX = "[Short answers mode: keep your reply brief, direct, and easy to scan.]"

    fun apply(text: String, enabled: Boolean): String {
        if (!enabled) return text
        val trimmed = text.trimEnd()
        if (trimmed.isBlank()) return text
        if (trimmed.trimStart().startsWith("/")) return text
        if (trimmed.endsWith(SUFFIX)) return text
        return "$trimmed\n\n$SUFFIX"
    }
}

@Serializable
data class SessionResumeParams(
    @SerialName("session_id") val sessionId: String,
    val profile: String? = null,
    @SerialName("omit_messages") val omitMessages: Boolean? = null,
)

@Serializable
data class SessionSnapshotResult(
    @SerialName("session_id") val sessionId: String,
    @SerialName("stored_session_id") val storedSessionId: String? = null,
    @SerialName("session_key") val sessionKey: String? = null,
    val resumed: String? = null,
    val messages: List<JsonObject> = emptyList(),
    @SerialName("display_messages") val displayMessages: List<JsonObject> = emptyList(),
    val running: Boolean = false,
    @SerialName("replay_epoch") val replayEpoch: String? = null,
    @SerialName("last_sequence") val lastSequence: Long = 0L,
    val revision: Int? = null,
    @SerialName("execution_generation") val executionGeneration: Int? = null,
    val prompts: List<CanonicalPendingPrompt> = emptyList(),
    @SerialName("open_requests") val openRequests: List<OpenRequestEntry> = emptyList(),
    val info: JsonObject? = null,
) {
    /** Durable stored conversation ID (distinct from the ephemeral WS runtime `session_id`). */
    val canonicalStoredSessionId: String
        get() = sessionKey?.takeIf { it.isNotBlank() }
            ?: storedSessionId?.takeIf { it.isNotBlank() }
            ?: resumed?.takeIf { it.isNotBlank() }
            ?: sessionId
}

@Serializable
data class SessionEventsSinceParams(
    @SerialName("session_id") val sessionId: String,
    val profile: String? = null,
    @SerialName("last_sequence") val lastSequence: Long = 0,
    @SerialName("last_seen") val lastSeen: Long? = null,
    @SerialName("replay_epoch") val replayEpoch: String? = null,
)

@Serializable
data class OpenRequestEntry(
    val id: String,
    val method: String,
    val params: JsonObject = JsonObject(emptyMap()),
)

@Serializable
data class SessionEventsSinceResult(
    val events: List<RawEventEnvelope> = emptyList(),
    @SerialName("latest_seq") val latestSeq: Long,
    @SerialName("last_sequence") val lastSequence: Long? = null,
    val epoch: String,
    @SerialName("replay_epoch") val replayEpoch: String? = null,
    val truncated: Boolean,
    @SerialName("snapshot_required") val snapshotRequired: Boolean = false,
    val count: Int,
    @SerialName("open_requests") val openRequests: List<OpenRequestEntry> = emptyList(),
)

@Serializable
data class ClientIdentity(
    val name: String = "hermes-android",
    val version: String? = null,
    val kind: String? = "mobile",
)

@Serializable
data class ClientCapabilitiesParams(
    @SerialName("server_requests") val serverRequests: Boolean? = null,
    val client: ClientIdentity? = null,
)

@Serializable
data class ClientCapabilitiesResult(
    @SerialName("server_requests") val serverRequests: List<String> = emptyList(),
    @SerialName("declines_not_shown") val declinesNotShown: Boolean = false,
    @SerialName("canonical_clarify_batch") val canonicalClarifyBatch: Boolean = false,
    @SerialName("client_activity") val clientActivity: Boolean = false,
)

@Serializable
class EmptyParams

@Serializable
data class PingResult(
    val pong: Boolean = true,
)

@Serializable
data class SessionStatusParams(
    @SerialName("session_id") val sessionId: String,
    val profile: String? = null,
)

@Serializable
data class SessionStatusResult(
    val output: String = "",
)

@Serializable
data class SessionActiveListParams(
    @SerialName("current_session_id") val currentSessionId: String? = null,
)

@Serializable
data class ActiveLiveSessionItem(
    val id: String = "",
    @SerialName("session_key") val sessionKey: String = "",
    val status: String = "",
    val title: String = "",
    val profile: String? = null,
) {
    /**
     * Only active turn execution states mean a turn is actually running; `"idle"` and `"starting"`
     * (agent loaded/warmed without a turn) must not display as "Running".
     */
    val isTurnRunning: Boolean
        get() = when (status.lowercase()) {
            "working", "waiting", "streaming", "resuming" -> true
            else -> false
        }
}

@Serializable
data class SessionActiveListResult(
    val sessions: List<ActiveLiveSessionItem> = emptyList(),
)

@Serializable
data class SessionInterruptParams(
    @SerialName("session_id") val sessionId: String,
    val profile: String? = null,
    @SerialName("expected_hosted_task_id") val expectedHostedTaskId: String? = null,
    val resume: Boolean? = null,
)

@Serializable
data class SessionInterruptResult(
    val status: String,
    val interrupted: Boolean? = null,
    @SerialName("turn_isolation") val turnIsolation: Boolean? = null,
)

@Serializable
data class SubagentListParams(
    @SerialName("session_id") val sessionId: String,
    val profile: String? = null,
)

@Serializable
data class SubagentSnapshot(
    @SerialName("subagent_id") val subagentId: String,
    @SerialName("parent_id") val parentId: String? = null,
    val depth: Int? = null,
    val goal: String? = null,
    @SerialName("delegation_id") val delegationId: String? = null,
    val model: String? = null,
    @SerialName("started_at") val startedAt: Double? = null,
    val status: String? = null,
    @SerialName("tool_count") val toolCount: Int? = null,
    @SerialName("last_tool") val lastTool: String? = null,
    @SerialName("accepting_steer") val acceptingSteer: Boolean? = null,
    @SerialName("child_session_id") val childSessionId: String? = null,
)

@Serializable
data class FailedDelegation(
    @SerialName("delegation_id") val delegationId: String,
    @SerialName("task_index") val taskIndex: Int = 0,
    val status: String,
    val goal: String = "",
    val error: String? = null,
    @SerialName("dispatched_at") val dispatchedAt: Double? = null,
    @SerialName("completed_at") val completedAt: Double? = null,
)

@Serializable
data class SubagentListResult(
    val subagents: List<SubagentSnapshot> = emptyList(),
    val delegations: List<FailedDelegation> = emptyList(),
)

@Serializable
data class ApprovalPendingParams(
    @SerialName("session_id") val sessionId: String,
    val profile: String? = null,
)

@Serializable
data class PendingApprovalEntry(
    @SerialName("request_id") val requestId: String = "",
    val kind: String? = null,
    val command: String = "",
    val description: String = "",
    val choices: List<String> = emptyList(),
    @SerialName("tool_name") val toolName: String? = null,
    val path: String? = null,
    val host: String? = null,
    val risk: String? = null,
)

@Serializable
data class ApprovalPendingResult(
    val approvals: List<PendingApprovalEntry> = emptyList(),
)

@Serializable
data class SessionStatsParams(
    @SerialName("session_id") val sessionId: String,
    val profile: String? = null,
)

@Serializable
data class SessionMutateParams(
    @SerialName("session_id") val sessionId: String,
    @SerialName("request_id") val requestId: String,
    val operation: String,
    @SerialName("expected_revision") val expectedRevision: Int? = null,
    @SerialName("expected_generation") val expectedGeneration: Int? = null,
    val payload: kotlinx.serialization.json.JsonObject = kotlinx.serialization.json.JsonObject(emptyMap()),
    val profile: String? = null,
)

@Serializable
data class ImageAttachBytesParams(
    @SerialName("session_id") val sessionId: String,
    @SerialName("content_base64") val contentBase64: String,
    val filename: String,
    val profile: String? = null,
) {
    override fun toString(): String =
        "ImageAttachBytesParams(sessionId=$sessionId, filename=$filename, contentBase64=<${contentBase64.length} chars>, profile=$profile)"
}

@Serializable
data class FileAttachParams(
    @SerialName("session_id") val sessionId: String,
    @SerialName("data_url") val dataUrl: String,
    val name: String,
    val path: String = "",
    val profile: String? = null,
) {
    override fun toString(): String =
        "FileAttachParams(sessionId=$sessionId, name=$name, path=$path, dataUrl=<${dataUrl.length} chars>, profile=$profile)"
}

@Serializable
data class FileAttachResult(
    @SerialName("ref_text") val refText: String? = null,
    val path: String? = null,
    val name: String? = null,
)

// Helper alias to preserve explicit null values in Map<String, JsonElement> where needed.
typealias JsonMap = Map<String, JsonElement>
