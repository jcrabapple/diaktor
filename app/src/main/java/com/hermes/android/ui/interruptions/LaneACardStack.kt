package com.hermes.android.ui.interruptions

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hermes.android.database.entity.PendingServerRequestEntity
import com.hermes.android.protocol.HermesJson
import com.hermes.android.protocol.model.ApprovalKind
import com.hermes.android.protocol.model.CanonicalPendingPrompt
import com.hermes.android.protocol.model.ClarifyQuestion
import com.hermes.android.protocol.model.ServerRequestPayload
import com.hermes.android.ui.components.DiaktorHaptics
import com.hermes.android.ui.components.LocalDiaktorHapticsEnabled
import com.hermes.android.ui.theme.LocalHermesColors
import com.hermes.android.ui.theme.LocalReducedMotion
import kotlinx.coroutines.delay

internal const val APPROVAL_ARM_DELAY_MS = 700L
private val ALWAYS_CHOICES = setOf("always", "allow_always", "allow_permanent", "permanent")

/**
 * Lane A pinned `CardStack` host (`docs/DESIGN.md` §7.1):
 * Renders foreground-session `approval` and `clarify` cards directly above the Live Dock
 * (respecting `imePadding()`), with minimize-to-pill so the user can inspect the transcript
 * behind the card, a 700ms arming delay to prevent accidental thumb taps, wrapped commands,
 * and `FlowRow` wrapping so 4-choice cards fit `320.dp` widths with every button `>= 48.dp`.
 */
@Composable
fun LaneACardStack(
    requests: List<PendingServerRequestEntity>,
    onRespondApproval: (requestId: String, choice: String, reason: String?) -> Unit,
    onRespondClarify: (requestId: String, answerText: String) -> Unit,
    onCancelClarify: (requestId: String) -> Unit,
    onRespondClarifyBatch: ((requestId: String, answers: Map<String, String?>) -> Unit)? = null,
    onLockClarifyAnswer: ((requestId: String, questionId: String, answer: String?) -> Unit)? = null,
    onCopyText: (String) -> Unit = {},
    armDelayMs: Long = APPROVAL_ARM_DELAY_MS,
    modifier: Modifier = Modifier,
) {
    if (requests.isEmpty()) return

    val active = requests.first()
    val totalCount = requests.size
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current

    // Persist minimized request ID across rotation; automatically opens when a different request arrives.
    var minimizedRequestId by rememberSaveable { mutableStateOf<String?>(null) }
    val isMinimized = minimizedRequestId == active.requestId

    LaunchedEffect(active.requestId) {
        if (minimizedRequestId != null && minimizedRequestId != active.requestId) {
            minimizedRequestId = null
        }
    }

    val stackReducedMotion = LocalReducedMotion.current
    val stackView = LocalView.current
    val stackHapticsEnabled = LocalDiaktorHapticsEnabled.current

    AnimatedContent(
        targetState = isMinimized,
        transitionSpec = {
            if (stackReducedMotion) {
                fadeIn(tween(0)) togetherWith fadeOut(tween(0))
            } else {
                (fadeIn(tween(150, easing = FastOutSlowInEasing)) + scaleIn(tween(170, easing = FastOutSlowInEasing), initialScale = 0.94f)) togetherWith
                    (fadeOut(tween(110)) + scaleOut(tween(130), targetScale = 0.94f))
            }
        },
        label = "lane_a_minimize_expand",
    ) { minimized ->
        if (minimized) {
            val label = buildString {
                append(if (active.kind == "clarify") "Question waiting" else "Approval waiting")
                if (totalCount > 1) append(" · +${totalCount - 1} more")
            }
            Box(
                modifier = modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    color = hermesColors.warnContainer,
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, hermesColors.warn.copy(alpha = 0.75f)),
                    shadowElevation = 3.dp,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .clickable {
                            DiaktorHaptics.tick(stackView, stackHapticsEnabled)
                            minimizedRequestId = null
                        }
                        .testTag("lane_a_minimized_pill"),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Shield,
                            contentDescription = null,
                            tint = hermesColors.warn,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = hermesColors.onWarnContainer,
                        )
                        Icon(
                            imageVector = Icons.Outlined.KeyboardArrowUp,
                            contentDescription = "Expand request",
                            tint = hermesColors.onWarnContainer,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        } else {
            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .testTag("lane_a_card_stack"),
            ) {
                // Subtle stacked card edge preview when >1 Lane A requests await attention
                if (totalCount > 1) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                            .height(4.dp)
                            .background(cs.outlineVariant, MaterialTheme.shapes.extraSmall),
                    )
                    Spacer(Modifier.height(2.dp))
                }

                if (active.kind == "clarify") {
                    ClarifyCard(
                        entity = active,
                        stackCount = totalCount,
                        armDelayMs = armDelayMs,
                        onMinimize = { minimizedRequestId = active.requestId },
                        onSubmit = { ans -> onRespondClarify(active.requestId, ans) },
                        onSubmitBatch = { answers ->
                            if (onRespondClarifyBatch != null) {
                                onRespondClarifyBatch(active.requestId, answers)
                            } else {
                                val combined = answers.values.filterNotNull().joinToString("\n")
                                onRespondClarify(active.requestId, combined)
                            }
                        },
                        onLockAnswer = { qid, ans ->
                            onLockClarifyAnswer?.invoke(active.requestId, qid, ans)
                        },
                        onCancel = { onCancelClarify(active.requestId) },
                    )
                } else {
                    ApprovalCard(
                        entity = active,
                        stackCount = totalCount,
                        armDelayMs = armDelayMs,
                        onMinimize = { minimizedRequestId = active.requestId },
                        onCopyText = onCopyText,
                        onRespond = { choice, reason -> onRespondApproval(active.requestId, choice, reason) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ApprovalCard(
    entity: PendingServerRequestEntity,
    stackCount: Int,
    armDelayMs: Long,
    onMinimize: () -> Unit,
    onCopyText: (String) -> Unit,
    onRespond: (choice: String, reason: String?) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current
    val reducedMotion = LocalReducedMotion.current
    val view = LocalView.current
    val hapticsEnabled = LocalDiaktorHapticsEnabled.current

    val parsed = remember(entity.payloadJson) { parseApprovalCardModel(entity) }
    var showReasonInput by remember(entity.requestId) { mutableStateOf(false) }
    var denialReason by remember(entity.requestId) { mutableStateOf("") }
    var commandExpanded by remember(entity.requestId) { mutableStateOf(false) }
    var commandHasOverflow by remember(entity.requestId) { mutableStateOf(false) }
    var pendingAlwaysChoice by remember(entity.requestId) { mutableStateOf<String?>(null) }

    // 700ms arming delay so a late thumb tap in the composer zone never accidentally approves a command.
    var armed by remember(entity.requestId) { mutableStateOf(armDelayMs <= 0L) }
    val armProgress = remember(entity.requestId) { Animatable(if (armDelayMs > 0L) 0f else 1f) }
    LaunchedEffect(entity.requestId, armDelayMs) {
        if (armDelayMs > 0L) {
            armed = false
            if (reducedMotion) {
                armProgress.snapTo(0.35f)
                delay(armDelayMs)
                armProgress.snapTo(1f)
            } else {
                armProgress.snapTo(0f)
                armProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = armDelayMs.toInt(), easing = LinearEasing),
                )
            }
            armed = true
        } else {
            armProgress.snapTo(1f)
            armed = true
        }
    }

    pendingAlwaysChoice?.let { alwaysChoice ->
        AlertDialog(
            onDismissRequest = { pendingAlwaysChoice = null },
            title = { Text("Always allow this command?") },
            text = {
                Text(
                    "Hermes will run similar commands in future sessions without asking again."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        DiaktorHaptics.confirm(view, hapticsEnabled)
                        pendingAlwaysChoice = null
                        onRespond(alwaysChoice, null)
                    },
                    modifier = Modifier.testTag("approval_confirm_always_button"),
                ) {
                    Text("Always allow")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingAlwaysChoice = null }) {
                    Text("Cancel")
                }
            },
        )
    }

    Surface(
        color = cs.surfaceContainerHigh,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, cs.outlineVariant),
        shadowElevation = 4.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("lane_a_approval_card"),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // 3dp top warn accent bar that sweeps across during the 700ms arming window
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(hermesColors.warn.copy(alpha = 0.22f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(armProgress.value.coerceIn(0f, 1f))
                        .height(3.dp)
                        .background(hermesColors.warn),
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Shield,
                        contentDescription = null,
                        tint = hermesColors.warn,
                    )
                    Text(
                        text = "Approval Required",
                        style = MaterialTheme.typography.titleSmall,
                        color = cs.onSurface,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!parsed.toolName.isNullOrBlank()) {
                        Surface(
                            color = cs.surfaceContainer,
                            shape = MaterialTheme.shapes.extraSmall,
                        ) {
                            Text(
                                text = parsed.toolName,
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.primary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    if (stackCount > 1) {
                        Text(
                            text = "1 of $stackCount",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        onClick = {
                            DiaktorHaptics.tick(view, hapticsEnabled)
                            onMinimize()
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .semantics { contentDescription = "Minimize approval to read chat" }
                            .testTag("lane_a_minimize_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.KeyboardArrowDown,
                            contentDescription = null,
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (parsed.description.isNotBlank()) {
                        Text(
                            text = parsed.description,
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurface,
                        )
                    }

                    if (parsed.detailBoxText.isNotBlank()) {
                        // Wrap command text instead of horizontal scrolling so dangerous flags (--force, rm -rf)
                        // are never hidden off-screen!
                        Surface(
                            color = cs.surfaceContainerLowest,
                            shape = MaterialTheme.shapes.small,
                            border = BorderStroke(1.dp, cs.outlineVariant),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = "$ ${parsed.detailBoxText}",
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = com.hermes.android.ui.theme.HermesMono),
                                        color = cs.onSurface,
                                        maxLines = if (commandExpanded) Int.MAX_VALUE else 4,
                                        overflow = TextOverflow.Ellipsis,
                                        onTextLayout = { layout ->
                                            if (!commandExpanded) {
                                                commandHasOverflow = layout.hasVisualOverflow
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                    IconButton(
                                        onClick = {
                                            DiaktorHaptics.tick(view, hapticsEnabled)
                                            onCopyText(parsed.detailBoxText)
                                        },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("approval_copy_command_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.ContentCopy,
                                            contentDescription = "Copy command",
                                            tint = cs.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                                if (commandHasOverflow || commandExpanded) {
                                    TextButton(
                                        onClick = { commandExpanded = !commandExpanded },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                    ) {
                                        Text(if (commandExpanded) "Collapse" else "Show full command")
                                    }
                                }
                            }
                        }
                    }

                    if (parsed.kind == ApprovalKind.ACCESS || parsed.kind == ApprovalKind.NETWORK) {
                        if (!showReasonInput) {
                            TextButton(
                                onClick = { showReasonInput = true },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text("Add reason (optional)")
                            }
                        } else {
                            OutlinedTextField(
                                value = denialReason,
                                onValueChange = { denialReason = it },
                                singleLine = true,
                                placeholder = { Text("Reason for denial") },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }

                // 320dp-safe centered FlowRow action bar: every button >= 48dp height, never squished!
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    maxItemsInEachRow = 2,
                ) {
                    for (choice in parsed.choices) {
                        val label = formatChoiceLabel(choice)
                        val normalized = choice.lowercase()
                        val tag = "approval_choice_$normalized"
                        when {
                            normalized in setOf("deny", "no", "reject") -> {
                                OutlinedButton(
                                    onClick = {
                                        if (!armed) return@OutlinedButton
                                        DiaktorHaptics.reject(view, hapticsEnabled)
                                        onRespond(choice, denialReason.takeIf { it.isNotBlank() })
                                    },
                                    enabled = armed,
                                    border = BorderStroke(1.dp, if (armed) cs.error else cs.outlineVariant),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag(tag),
                                ) {
                                    Text(label, color = if (armed) cs.error else cs.onSurfaceVariant)
                                }
                            }
                            normalized in setOf("once", "allow_once", "approve") -> {
                                Button(
                                    onClick = {
                                        if (!armed) return@Button
                                        DiaktorHaptics.confirm(view, hapticsEnabled)
                                        onRespond(choice, null)
                                    },
                                    enabled = armed,
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag(tag),
                                ) {
                                    Text(label)
                                }
                            }
                            normalized in setOf("session", "allow_session") -> {
                                FilledTonalButton(
                                    onClick = {
                                        if (!armed) return@FilledTonalButton
                                        DiaktorHaptics.confirm(view, hapticsEnabled)
                                        onRespond(choice, null)
                                    },
                                    enabled = armed,
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag(tag),
                                ) {
                                    Text(label)
                                }
                            }
                            normalized in ALWAYS_CHOICES -> {
                                OutlinedButton(
                                    onClick = {
                                        if (!armed) return@OutlinedButton
                                        DiaktorHaptics.tick(view, hapticsEnabled)
                                        pendingAlwaysChoice = choice
                                    },
                                    enabled = armed,
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag(tag),
                                ) {
                                    Text(label, color = cs.onSurfaceVariant)
                                }
                            }
                            else -> {
                                OutlinedButton(
                                    onClick = {
                                        if (!armed) return@OutlinedButton
                                        DiaktorHaptics.confirm(view, hapticsEnabled)
                                        onRespond(choice, null)
                                    },
                                    enabled = armed,
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag(tag),
                                ) {
                                    Text(label, color = cs.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

internal data class ClarifyCardModel(
    val questions: List<ClarifyQuestion>,
    val prelockedAnswers: Map<String, String?> = emptyMap(),
)

internal fun parseClarifyCardModel(entity: PendingServerRequestEntity): ClarifyCardModel {
    val asServerReq = runCatching {
        HermesJson.decodeFromString(ServerRequestPayload.Clarify.serializer(), entity.payloadJson)
    }.getOrNull()
    if (asServerReq != null && asServerReq.questions.isNotEmpty()) {
        return ClarifyCardModel(
            questions = asServerReq.questions,
            prelockedAnswers = asServerReq.answers.orEmpty(),
        )
    }

    val asCanonical = runCatching {
        HermesJson.decodeFromString(CanonicalPendingPrompt.serializer(), entity.payloadJson)
    }.getOrNull()
    if (asCanonical != null) {
        val batchQuestions = asCanonical.questions?.takeIf { it.isNotEmpty() }
        if (batchQuestions != null) {
            return ClarifyCardModel(
                questions = batchQuestions,
                prelockedAnswers = asCanonical.answers.orEmpty(),
            )
        }
        return ClarifyCardModel(
            questions = listOf(
                ClarifyQuestion(
                    qid = asCanonical.promptId.ifBlank { entity.requestId },
                    question = asCanonical.question?.takeIf { it.isNotBlank() }
                        ?: asCanonical.description?.takeIf { it.isNotBlank() }
                        ?: "Please clarify how to proceed.",
                    choices = asCanonical.choices.takeIf { it.isNotEmpty() },
                    multiSelect = asCanonical.multiSelect == true,
                )
            ),
            prelockedAnswers = asCanonical.answers.orEmpty(),
        )
    }

    return ClarifyCardModel(
        questions = listOf(
            ClarifyQuestion(
                qid = entity.requestId,
                question = "Please clarify how to proceed.",
                choices = null,
                multiSelect = false,
            )
        ),
    )
}

@Composable
private fun ClarifyCard(
    entity: PendingServerRequestEntity,
    stackCount: Int,
    armDelayMs: Long,
    onMinimize: () -> Unit,
    onSubmit: (String) -> Unit,
    onSubmitBatch: (Map<String, String?>) -> Unit,
    onLockAnswer: (questionId: String, answer: String?) -> Unit = { _, _ -> },
    onCancel: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val view = LocalView.current
    val hapticsEnabled = LocalDiaktorHapticsEnabled.current
    val model = remember(entity.payloadJson) { parseClarifyCardModel(entity) }
    val questions = model.questions
    val isBatch = questions.size > 1

    var currentIndex by rememberSaveable(entity.requestId) { mutableIntStateOf(0) }
    val safeIndex = currentIndex.coerceIn(0, (questions.size - 1).coerceAtLeast(0))
    val question = questions.getOrNull(safeIndex)
    val qid = question?.qid ?: entity.requestId
    val choices = question?.choices.orEmpty()
    val multiSelect = question?.multiSelect == true

    val lockedAnswers = remember(entity.requestId) {
        mutableStateMapOf<String, String?>().apply {
            putAll(model.prelockedAnswers)
        }
    }
    // Preserve exact multi-select choices per qid so options containing commas never split incorrectly.
    val multiSelectionsByQid = remember(entity.requestId) {
        mutableStateMapOf<String, Set<String>>()
    }
    val customDraftByQid = remember(entity.requestId) {
        mutableStateMapOf<String, String>()
    }
    var selectedSingle by remember(entity.requestId, qid) {
        mutableStateOf(
            lockedAnswers[qid]?.takeIf { it in choices }.orEmpty()
        )
    }
    val selectedMulti = remember(entity.requestId, qid) {
        mutableStateListOf<String>().apply {
            if (multiSelect) {
                val structured = multiSelectionsByQid[qid]
                if (structured != null) {
                    addAll(choices.filter { it in structured })
                } else {
                    val existing = lockedAnswers[qid].orEmpty()
                    if (existing.isNotBlank()) {
                        // Greedy exact match against known choices first, falling back to comma split.
                        val matched = choices.filter { choice -> existing == choice || existing.contains(choice) }
                        if (matched.isNotEmpty()) {
                            addAll(matched)
                        } else {
                            choices.filter { it in existing.split(",").map(String::trim) }.forEach(::add)
                        }
                    }
                }
            }
        }
    }
    var customAnswer by remember(entity.requestId, qid) {
        mutableStateOf(
            customDraftByQid[qid]
                ?: lockedAnswers[qid]?.takeIf { it.isNotBlank() && it !in choices && !multiSelect }.orEmpty()
        )
    }

    val clarifyReducedMotion = LocalReducedMotion.current
    var armed by remember(entity.requestId) { mutableStateOf(armDelayMs <= 0L) }
    val clarifyArmProgress = remember(entity.requestId) { Animatable(if (armDelayMs > 0L) 0f else 1f) }
    LaunchedEffect(entity.requestId, armDelayMs) {
        if (armDelayMs > 0L) {
            armed = false
            if (clarifyReducedMotion) {
                clarifyArmProgress.snapTo(0.35f)
                delay(armDelayMs)
                clarifyArmProgress.snapTo(1f)
            } else {
                clarifyArmProgress.snapTo(0f)
                clarifyArmProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = armDelayMs.toInt(), easing = LinearEasing),
                )
            }
            armed = true
        } else {
            clarifyArmProgress.snapTo(1f)
            armed = true
        }
    }

    fun currentAnswerForQuestion(): String = when {
        customAnswer.isNotBlank() -> customAnswer.trim()
        multiSelect && selectedMulti.isNotEmpty() -> selectedMulti.joinToString(", ")
        selectedSingle.isNotBlank() -> selectedSingle
        else -> ""
    }

    fun commitAnswerAndAdvance(answer: String?) {
        lockedAnswers[qid] = answer
        if (multiSelect) {
            multiSelectionsByQid[qid] = selectedMulti.toSet()
        }
        customDraftByQid[qid] = customAnswer
        if (!isBatch) {
            if (answer == null) {
                DiaktorHaptics.reject(view, hapticsEnabled)
                onCancel()
            } else {
                DiaktorHaptics.confirm(view, hapticsEnabled)
                onSubmit(answer)
            }
            return
        }
        onLockAnswer(qid, answer)
        if (safeIndex < questions.lastIndex) {
            DiaktorHaptics.tick(view, hapticsEnabled)
            currentIndex = safeIndex + 1
        } else {
            DiaktorHaptics.confirm(view, hapticsEnabled)
            val fullMap = linkedMapOf<String, String?>()
            for (q in questions) {
                fullMap[q.qid] = lockedAnswers[q.qid]
            }
            onSubmitBatch(fullMap)
        }
    }

    Surface(
        color = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, cs.outlineVariant),
        shadowElevation = 4.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("lane_a_clarify_card"),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (!armed) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(cs.primary.copy(alpha = 0.2f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(clarifyArmProgress.value.coerceIn(0f, 1f))
                            .height(3.dp)
                            .background(cs.primary),
                    )
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Clarification · Q ${safeIndex + 1}/${questions.size.coerceAtLeast(1)}",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = cs.primary,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = {
                        DiaktorHaptics.tick(view, hapticsEnabled)
                        onMinimize()
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .semantics { contentDescription = "Minimize question to read chat" }
                        .testTag("lane_a_minimize_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.KeyboardArrowDown,
                        contentDescription = null,
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
                TextButton(
                    onClick = {
                        if (armed) {
                            DiaktorHaptics.reject(view, hapticsEnabled)
                            onCancel()
                        }
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("lane_a_clarify_cancel"),
                ) {
                    Text(if (isBatch) "Cancel" else "Skip")
                }
            }

            AnimatedContent(
                targetState = safeIndex,
                transitionSpec = {
                    if (clarifyReducedMotion) {
                        fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                    } else if (targetState > initialState) {
                        (slideInHorizontally(tween(180, easing = FastOutSlowInEasing)) { it / 4 } + fadeIn(tween(150))) togetherWith
                            (slideOutHorizontally(tween(150, easing = FastOutSlowInEasing)) { -it / 4 } + fadeOut(tween(110)))
                    } else {
                        (slideInHorizontally(tween(180, easing = FastOutSlowInEasing)) { -it / 4 } + fadeIn(tween(150))) togetherWith
                            (slideOutHorizontally(tween(150, easing = FastOutSlowInEasing)) { it / 4 } + fadeOut(tween(110)))
                    }
                },
                label = "clarify_batch_question_step",
            ) { animIdx ->
                val stepQ = questions.getOrNull(animIdx) ?: question
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stepQ?.question ?: "Please clarify how to proceed.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = cs.onSurface,
                        modifier = Modifier.testTag("lane_a_clarify_question_text"),
                    )

                    val stepChoices = stepQ?.choices.orEmpty()
                    val stepMulti = stepQ?.multiSelect == true
                    for ((choiceIdx, opt) in stepChoices.withIndex()) {
                        val isSelected = if (stepMulti) opt in selectedMulti else selectedSingle == opt
                        Surface(
                            color = if (isSelected) cs.primaryContainer else cs.surfaceContainer,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) cs.primary else cs.outlineVariant.copy(alpha = 0.65f),
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    if (!armed) return@clickable
                                    if (stepMulti) {
                                        DiaktorHaptics.tick(view, hapticsEnabled)
                                        if (opt in selectedMulti) selectedMulti.remove(opt) else selectedMulti.add(opt)
                                    } else {
                                        selectedSingle = opt
                                        customAnswer = ""
                                        commitAnswerAndAdvance(opt)
                                    }
                                }
                                .testTag("lane_a_clarify_choice_$choiceIdx"),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (stepMulti) {
                                    Checkbox(
                                        checked = opt in selectedMulti,
                                        onCheckedChange = { checked ->
                                            if (!armed) return@Checkbox
                                            DiaktorHaptics.tick(view, hapticsEnabled)
                                            if (checked) selectedMulti.add(opt) else selectedMulti.remove(opt)
                                        },
                                    )
                                } else {
                                    RadioButton(
                                        selected = selectedSingle == opt,
                                        onClick = {
                                            if (!armed) return@RadioButton
                                            selectedSingle = opt
                                            customAnswer = ""
                                            commitAnswerAndAdvance(opt)
                                        },
                                    )
                                }
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = opt,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (isSelected) cs.onPrimaryContainer else cs.onSurface,
                                )
                            }
                        }
                    }
                }
            }

            OutlinedTextField(
                value = customAnswer,
                onValueChange = { customAnswer = it },
                singleLine = false,
                maxLines = 3,
                shape = RoundedCornerShape(16.dp),
                placeholder = {
                    Text(if (choices.isEmpty()) "Type your answer…" else "Or type a custom answer…")
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("lane_a_clarify_custom_input"),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (isBatch && safeIndex > 0) {
                        TextButton(
                            onClick = {
                                DiaktorHaptics.tick(view, hapticsEnabled)
                                currentIndex = safeIndex - 1
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("lane_a_clarify_prev"),
                        ) {
                            Text("Back")
                        }
                    }
                    if (isBatch) {
                        TextButton(
                            onClick = {
                                if (armed) commitAnswerAndAdvance(null)
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("lane_a_clarify_skip_question"),
                        ) {
                            Text("Skip Q")
                        }
                    } else if (stackCount > 1) {
                        Text(
                            text = "1 of $stackCount",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }

                val pendingAnswer = currentAnswerForQuestion()
                Button(
                    onClick = {
                        if (!armed) return@Button
                        if (pendingAnswer.isNotEmpty()) {
                            commitAnswerAndAdvance(pendingAnswer)
                        }
                    },
                    enabled = armed && pendingAnswer.isNotEmpty(),
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("lane_a_clarify_submit"),
                ) {
                    Text(
                        when {
                            isBatch && safeIndex < questions.lastIndex -> "Next"
                            isBatch -> "Submit All"
                            else -> "Lock Answer"
                        }
                    )
                }
            }
            }
        }
    }
}

private data class ApprovalCardUiModel(
    val kind: ApprovalKind,
    val toolName: String?,
    val description: String,
    val detailBoxText: String,
    val choices: List<String>,
)

private fun parseApprovalCardModel(entity: PendingServerRequestEntity): ApprovalCardUiModel {
    val asServerReq = runCatching {
        HermesJson.decodeFromString(ServerRequestPayload.Approval.serializer(), entity.payloadJson)
    }.getOrNull()
    if (asServerReq != null) {
        val detail = when (asServerReq.kind) {
            ApprovalKind.ACCESS -> listOfNotNull(asServerReq.path, asServerReq.access?.name, asServerReq.risk).joinToString(" · ")
            ApprovalKind.NETWORK -> listOfNotNull(asServerReq.host, asServerReq.label, asServerReq.risk).joinToString(" · ")
            else -> asServerReq.command
        }
        return ApprovalCardUiModel(
            kind = asServerReq.kind ?: ApprovalKind.COMMAND,
            toolName = asServerReq.toolName,
            description = asServerReq.description,
            detailBoxText = detail,
            choices = asServerReq.choices.ifEmpty { listOf("deny", "once", "session", "always") },
        )
    }

    val asCanonical = runCatching {
        HermesJson.decodeFromString(CanonicalPendingPrompt.serializer(), entity.payloadJson)
    }.getOrNull()
    return ApprovalCardUiModel(
        kind = ApprovalKind.COMMAND,
        toolName = asCanonical?.kind,
        description = asCanonical?.description ?: "Confirm action to continue.",
        detailBoxText = asCanonical?.command.orEmpty(),
        choices = asCanonical?.choices?.ifEmpty { listOf("deny", "once", "session", "always") }
            ?: listOf("deny", "once", "session", "always"),
    )
}

private fun formatChoiceLabel(raw: String): String = when (val normalized = raw.lowercase()) {
    "deny", "no", "reject" -> "Deny"
    "once", "allow_once", "approve" -> "Allow Once"
    "session", "allow_session" -> "Session"
    in ALWAYS_CHOICES -> "Always"
    else -> raw.replace('_', ' ').replaceFirstChar { it.uppercaseChar() }
}
