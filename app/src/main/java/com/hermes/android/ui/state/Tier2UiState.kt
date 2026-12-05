package com.hermes.android.ui.state

import com.hermes.android.protocol.model.RollbackCheckpoint
import com.hermes.android.protocol.model.SessionControlSnapshot
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class PassageComment(
    val id: String,
    val number: Int,
    val quote: String,
    val sourceLabel: String = "Reply",
    val note: String = "",
)

object PassageCommentFormatter {
    /**
     * Combines batched passage review comments with the user's composer draft into one clean prompt.
     */
    fun composePrompt(comments: List<PassageComment>, draft: String): String {
        if (comments.isEmpty()) return draft.trim()
        val sb = StringBuilder()
        sb.append("Regarding these passages:\n")
        for (c in comments) {
            val cleanQuote = c.quote.trim().replace("\n", "\n> ")
            sb.append("\n[${c.number}] (${c.sourceLabel}):\n> ").append(cleanQuote).append('\n')
            if (c.note.isNotBlank()) {
                sb.append("Comment: ").append(c.note.trim()).append('\n')
            }
        }
        val trimmedDraft = draft.trim()
        if (trimmedDraft.isNotEmpty()) {
            sb.append('\n').append(trimmedDraft)
        }
        return sb.toString().trim()
    }
}

data class AsideCardState(
    val quote: String? = null,
    val question: String = "",
    val answer: String = "",
    val isLoading: Boolean = false,
    val error: String? = null,
)

data class BackgroundTaskUiItem(
    val taskId: String,
    val prompt: String,
    val status: String = "running", // "running" | "completed" | "failed"
    val output: String = "",
    val error: String? = null,
)

enum class QuickReactionPreset(
    val id: String,
    val label: String,
    val emoji: String,
    val followUpPrompt: String?,
) {
    GOT_IT("got_it", "Got it", "👍", null),
    CONTINUE("continue", "Continue", "➡️", "Continue from where you left off."),
    VERIFY("verify", "Verify", "🔍", "Double-check and verify the claims and code in your previous reply."),
    EXPLAIN("explain", "Explain", "💡", "Explain your previous reply more clearly step by step."),
}

data class CronRunEntry(
    val sessionId: String,
    val jobName: String,
    val title: String,
    val preview: String,
    val isError: Boolean,
    val unread: Boolean,
    val startedAtMs: Long,
    val dayBucket: String,
) {
    companion object {
        private val DATE_FMT = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)

        fun computeDayBucket(epochMs: Long, nowMs: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String {
            if (epochMs <= 0L) return "Earlier"
            val date = Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate()
            val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
            return when (date) {
                today -> "Today"
                today.minusDays(1) -> "Yesterday"
                else -> date.format(DATE_FMT)
            }
        }
    }
}

data class RollbackUiState(
    val checkpoints: List<RollbackCheckpoint> = emptyList(),
    val isLoading: Boolean = false,
    val isRestoring: Boolean = false,
    val activeDiffCheckpointId: String? = null,
    val activeDiffTitle: String? = null,
    val activeDiffContent: String? = null,
    val statusMessage: String? = null,
)

data class ServerTransportAuthSummary(
    val serverId: String = "",
    val hasCloudflareAccess: Boolean = false,
    val cfClientIdPreview: String = "",
    val hasClientCert: Boolean = false,
    val clientCertLabel: String = "",
)

data class Tier2SessionState(
    val passageComments: List<PassageComment> = emptyList(),
    val asideCard: AsideCardState? = null,
    val backgroundTasks: List<BackgroundTaskUiItem> = emptyList(),
    val sessionControl: SessionControlSnapshot? = null,
    val reactionsByMessageId: Map<String, List<String>> = emptyMap(),
    val userReactionsByMessageId: Map<String, Set<String>> = emptyMap(),
    val rollback: RollbackUiState = RollbackUiState(),
    val cronRuns: List<CronRunEntry> = emptyList(),
    val isLoadingCronRuns: Boolean = false,
    val transportAuthSummary: ServerTransportAuthSummary = ServerTransportAuthSummary(),
)
