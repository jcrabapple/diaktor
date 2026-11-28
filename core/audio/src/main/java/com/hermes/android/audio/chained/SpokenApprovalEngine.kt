package com.hermes.android.audio.chained

import android.app.KeyguardManager
import android.content.Context
import java.util.Locale

enum class SpokenApprovalDecision {
    ALLOW_ONCE,
    DENY,
    AMBIGUOUS,
}

/**
 * Safety-first lockscreen gate: hands-free voice approval of shell commands is strictly refused
 * while the Android device keyguard is locked.
 */
class DeviceLockGate(context: Context) {
    private val keyguardManager = context.applicationContext
        .getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager

    fun isDeviceLocked(): Boolean = keyguardManager?.isKeyguardLocked == true
}

private val APPROVAL_PUNCT_RE = Regex("""[^\p{L}\p{N}\s']""")
private val APPROVAL_WS_RE = Regex("""\s+""")

private val LEADING_FILLERS = listOf(
    "um ",
    "uh ",
    "well ",
    "so ",
    "hey hermes ",
    "hermes ",
    "diaktor ",
)

private val HEDGE_OR_QUESTION_TOKENS = setOf(
    "but",
    "if",
    "wait",
    "hold",
    "maybe",
    "perhaps",
    "think",
    "what",
    "why",
    "how",
    "which",
    "should",
    "could",
    "would",
    "explain",
    "unsure",
)

private val EXPLICIT_APPROVE_PHRASES = setOf(
    "yes",
    "yeah",
    "yep",
    "yup",
    "sure",
    "approve",
    "approved",
    "allow",
    "allow once",
    "allow it",
    "go ahead",
    "run it",
    "do it",
    "confirm",
    "confirmed",
    "proceed",
    "yes allow",
    "yes allow once",
    "yes run it",
    "yes go ahead",
    "yes please",
    "okay go ahead",
    "ok go ahead",
    "okay run it",
    "ok run it",
)

private val EXPLICIT_DENY_PHRASES = setOf(
    "no",
    "nope",
    "nah",
    "deny",
    "denied",
    "reject",
    "rejected",
    "block",
    "block it",
    "cancel",
    "stop",
    "don't",
    "dont",
    "don't run it",
    "dont run it",
    "do not run it",
    "no don't",
    "no deny",
    "no cancel",
)

/**
 * Conservative voice approval parser for Lane A shell/tool approvals:
 * - Rejects questions (even when STT drops `?`), hedges (`"yes, but..."`), and unsure statements
 *   (`"I don't know"`, `"no, wait"`) as [SpokenApprovalDecision.AMBIGUOUS] so a misheard phrase
 *   never silently executes or denies a command.
 */
fun parseSpokenApproval(rawTranscript: String): SpokenApprovalDecision {
    if (rawTranscript.contains('?')) return SpokenApprovalDecision.AMBIGUOUS
    var normalized = APPROVAL_PUNCT_RE.replace(rawTranscript.lowercase(Locale.US), " ")
        .replace(APPROVAL_WS_RE, " ")
        .trim()
    if (normalized.isEmpty()) return SpokenApprovalDecision.AMBIGUOUS

    var stripped = true
    while (stripped) {
        stripped = false
        for (filler in LEADING_FILLERS) {
            if (normalized.startsWith(filler)) {
                normalized = normalized.removePrefix(filler).trim()
                stripped = true
            }
        }
    }
    if (normalized.isEmpty()) return SpokenApprovalDecision.AMBIGUOUS

    val tokens = normalized.split(' ')
    if (tokens.firstOrNull() in setOf("can", "do", "does", "is", "are", "will", "what", "why", "how", "should", "could", "would")) {
        if (normalized !in EXPLICIT_APPROVE_PHRASES && normalized !in EXPLICIT_DENY_PHRASES) {
            return SpokenApprovalDecision.AMBIGUOUS
        }
    }
    if (tokens.any { it in HEDGE_OR_QUESTION_TOKENS }) {
        return SpokenApprovalDecision.AMBIGUOUS
    }
    if (normalized.contains("don't know") || normalized.contains("dont know") || normalized.contains("not sure")) {
        return SpokenApprovalDecision.AMBIGUOUS
    }

    return when (normalized) {
        in EXPLICIT_APPROVE_PHRASES -> SpokenApprovalDecision.ALLOW_ONCE
        in EXPLICIT_DENY_PHRASES -> SpokenApprovalDecision.DENY
        else -> SpokenApprovalDecision.AMBIGUOUS
    }
}

private val ORDINAL_WORDS = mapOf(
    "1" to 0, "one" to 0, "first" to 0,
    "2" to 1, "two" to 1, "second" to 1,
    "3" to 2, "three" to 2, "third" to 2,
    "4" to 3, "four" to 3, "fourth" to 3,
    "5" to 4, "five" to 4, "fifth" to 4,
    "6" to 5, "six" to 5, "sixth" to 5,
)

/**
 * Matches a spoken clarify answer to one of [choices] either by exact label or by a pure ordinal
 * selection (`"the second one"`, `"option 2"`, `"last"`), refusing utterances with unrelated words
 * so phrases like `"wait 2 minutes"` are never misinterpreted as option 2.
 */
fun parseSpokenClarifyChoice(rawTranscript: String, choices: List<String>): String? {
    if (choices.isEmpty()) return null
    val normalized = APPROVAL_PUNCT_RE.replace(rawTranscript.lowercase(Locale.US), " ")
        .replace(APPROVAL_WS_RE, " ")
        .trim()
    if (normalized.isEmpty()) return null

    // 1. Exact choice text match (case-insensitive, punctuation-stripped)
    for (choice in choices) {
        val cleanChoice = APPROVAL_PUNCT_RE.replace(choice.lowercase(Locale.US), " ")
            .replace(APPROVAL_WS_RE, " ")
            .trim()
        if (cleanChoice.isNotEmpty() && normalized == cleanChoice) {
            return choice
        }
    }

    // 2. Pure ordinal/number selection (ignoring only harmless selector words)
    val selectorNoise = setOf("the", "option", "choice", "number", "one", "pick", "choose", "select")
    val tokens = normalized.split(' ').filter { it.isNotEmpty() }
    val meaningful = tokens.filterNot { it in selectorNoise && tokens.size > 1 }
    if (meaningful.size != 1) return null

    val key = meaningful.first()
    if (key == "last") return choices.last()
    val idx = ORDINAL_WORDS[key] ?: return null
    return choices.getOrNull(idx)
}
