package com.hermes.android.protocol.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

// ── Inline Ask Aside (/btw) ──────────────────────────────────────────────────

@Serializable
data class PromptBtwParams(
    @SerialName("session_id") val sessionId: String,
    val text: String,
    val quote: String? = null,
    val profile: String? = null,
)

@Serializable
data class PromptBtwResult(
    val text: String = "",
    val answer: String? = null,
    val output: String? = null,
    val error: String? = null,
) {
    val effectiveText: String
        get() = text.ifBlank { answer.orEmpty() }.ifBlank { output.orEmpty() }
}

// ── Background Prompts (/bg) ─────────────────────────────────────────────────

@Serializable
data class PromptBackgroundParams(
    @SerialName("session_id") val sessionId: String,
    val text: String,
    val profile: String? = null,
)

@Serializable
data class PromptBackgroundResult(
    @SerialName("task_id") val taskId: String = "",
    val id: String? = null,
    val status: String = "queued",
    val summary: String? = null,
) {
    val effectiveTaskId: String
        get() = taskId.ifBlank { id.orEmpty() }
}

@Serializable
data class BackgroundTaskEventPayload(
    @SerialName("task_id") val taskId: String = "",
    val id: String? = null,
    val prompt: String? = null,
    val status: String = "completed",
    val text: String? = null,
    val result: String? = null,
    val output: String? = null,
    val summary: String? = null,
    val error: String? = null,
) {
    val effectiveTaskId: String
        get() = taskId.ifBlank { id.orEmpty() }
    val effectiveOutput: String
        get() = text?.takeIf { it.isNotBlank() }
            ?: result?.takeIf { it.isNotBlank() }
            ?: output?.takeIf { it.isNotBlank() }
            ?: summary.orEmpty()
}

// ── Session Control (Goal / Loop / Heartbeat) ────────────────────────────────

@Serializable
data class SessionControlReadParams(
    @SerialName("session_id") val sessionId: String,
    val profile: String? = null,
)

@Serializable
data class SessionControlSubgoal(
    val id: String = "",
    val title: String = "",
    val done: Boolean = false,
    val status: String? = null,
) {
    val isCompleted: Boolean
        get() = done || status.equals("done", ignoreCase = true) || status.equals("completed", ignoreCase = true)
}

@Serializable
data class SessionControlSnapshot(
    val active: Boolean = false,
    val kind: String? = null, // "goal" | "loop" | "heartbeat"
    val mode: String? = null,
    val status: String = "idle", // "active" | "running" | "paused" | "waiting" | "stopped" | "idle"
    val title: String? = null,
    val goal: String? = null,
    val summary: String? = null,
    val iteration: Int? = null,
    @SerialName("max_iterations") val maxIterations: Int? = null,
    @SerialName("interval_seconds") val intervalSeconds: Int? = null,
    @SerialName("next_tick_at") val nextTickAt: String? = null,
    val subgoals: List<SessionControlSubgoal> = emptyList(),
) {
    val effectiveKind: String
        get() = kind?.takeIf { it.isNotBlank() }
            ?: mode?.takeIf { it.isNotBlank() }
            ?: "goal"

    val effectiveSummary: String
        get() = title?.takeIf { it.isNotBlank() }
            ?: goal?.takeIf { it.isNotBlank() }
            ?: summary.orEmpty()

    val isVisible: Boolean
        get() = active || (
            !status.equals("idle", ignoreCase = true) &&
                !status.equals("cleared", ignoreCase = true) &&
                !status.equals("none", ignoreCase = true) &&
                (effectiveSummary.isNotBlank() || !kind.isNullOrBlank() || !mode.isNullOrBlank())
        )
}

@Serializable
data class SessionControlUpdateParams(
    @SerialName("session_id") val sessionId: String,
    val action: String, // "pause" | "resume" | "unwait" | "stop" | "clear" | "set_subgoals"
    val subgoals: List<String>? = null,
    val profile: String? = null,
)

// ── Shadow Checkpoints / File Rollback (rollback.*) ──────────────────────────

@Serializable
data class RollbackListParams(
    @SerialName("session_id") val sessionId: String,
    val limit: Int = 50,
    val profile: String? = null,
)

@Serializable
data class RollbackCheckpoint(
    val id: String = "",
    @SerialName("checkpoint_id") val checkpointId: String? = null,
    val label: String = "",
    val summary: String = "",
    @SerialName("created_at") val createdAt: JsonElement? = null,
    @SerialName("turn_index") val turnIndex: Int? = null,
    val files: List<String> = emptyList(),
    @SerialName("file_count") val fileCount: Int? = null,
) {
    val effectiveId: String
        get() = id.ifBlank { checkpointId.orEmpty() }

    val effectiveTitle: String
        get() = label.ifBlank { summary }.ifBlank {
            turnIndex?.let { "Turn $it checkpoint" } ?: "Checkpoint ${effectiveId.take(8)}"
        }

    val effectiveFileCount: Int
        get() = fileCount ?: files.size

    val createdAtText: String?
        get() = (createdAt as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
}

@Serializable
data class RollbackListResult(
    val checkpoints: List<RollbackCheckpoint> = emptyList(),
    val items: List<RollbackCheckpoint> = emptyList(),
) {
    val effectiveCheckpoints: List<RollbackCheckpoint>
        get() = checkpoints.ifEmpty { items }
}

@Serializable
data class RollbackDiffParams(
    @SerialName("session_id") val sessionId: String,
    @SerialName("checkpoint_id") val checkpointId: String,
    val profile: String? = null,
)

@Serializable
data class RollbackDiffResult(
    @SerialName("checkpoint_id") val checkpointId: String = "",
    val diff: String = "",
    val files: List<String> = emptyList(),
)

@Serializable
data class RollbackRestoreParams(
    @SerialName("session_id") val sessionId: String,
    @SerialName("checkpoint_id") val checkpointId: String,
    @SerialName("restore_conversation") val restoreConversation: Boolean = false,
    val profile: String? = null,
)

@Serializable
data class RollbackRestoreResult(
    val ok: Boolean = true,
    val status: String? = null,
    @SerialName("restored_files") val restoredFiles: List<String> = emptyList(),
    val message: String? = null,
)

// ── Message Reactions (message.react & agent emoji badges) ───────────────────

@Serializable
data class MessageReactParams(
    @SerialName("session_id") val sessionId: String,
    @SerialName("message_id") val messageId: String,
    val emoji: String,
    val label: String? = null,
    val profile: String? = null,
)

@Serializable
data class MessageReactResult(
    val ok: Boolean = true,
    val emoji: String? = null,
    @SerialName("message_id") val messageId: String? = null,
)

@Serializable
data class MessageReactionEventPayload(
    @SerialName("message_id") val messageId: String = "",
    @SerialName("item_id") val itemId: String? = null,
    val emoji: String = "",
    val actor: String = "agent", // "agent" | "user"
    val removed: Boolean = false,
) {
    val effectiveMessageId: String
        get() = messageId.ifBlank { itemId.orEmpty() }
}
