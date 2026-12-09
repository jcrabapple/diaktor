package com.hermes.android.ui.dock

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CallEnd
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.ClosedCaptionDisabled
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hermes.android.audio.VoicePhase
import com.hermes.android.audio.VoiceSessionState
import com.hermes.android.audio.chained.VadSpeedPreset
import com.hermes.android.audio.chained.VoiceInputMode
import com.hermes.android.audio.dictation.DictationPhase
import com.hermes.android.audio.dictation.DictationState
import com.hermes.android.audio.readaloud.ReadAloudPhase
import com.hermes.android.audio.readaloud.ReadAloudState
import com.hermes.android.audio.routing.AudioRouteType
import com.hermes.android.protocol.model.CompletionItem
import com.hermes.android.ui.state.LiveDockState
import com.hermes.android.ui.components.DiaktorHaptics
import com.hermes.android.ui.components.LocalDiaktorHapticsEnabled
import com.hermes.android.ui.theme.LocalFlatNoGlow
import com.hermes.android.ui.theme.LocalHermesBranding
import com.hermes.android.ui.theme.LocalHermesColors
import com.hermes.android.ui.theme.LocalReducedMotion
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.delay

/**
 * State 1 & State 2 of the 3-State Morphing Bottom Live Dock (`docs/DESIGN.md` §6),
 * mounted OUTSIDE `NavHost` and Workspace Hub overlays so Voice never drops across navigation.
 */
@Composable
fun BottomLiveDockBar(
    dockState: LiveDockState,
    draft: String,
    isGenerating: Boolean,
    queuedPromptCount: Int,
    activeModelLabel: String,
    reasoningEffort: String? = null,
    reasoningEffortWire: String? = null,
    contextUsedTokens: Long = 0L,
    contextMaxTokens: Long = 0L,
    attachments: List<ComposerAttachmentChip> = emptyList(),
    slashCompletions: List<CompletionItem> = ComposerTriggerDetector.defaultBuiltinSlashItems,
    pathCompletions: List<CompletionItem> = emptyList(),
    voiceState: VoiceSessionState,
    dictationState: DictationState = DictationState(),
    readAloudState: ReadAloudState = ReadAloudState(),
    inlineKeyboardOpen: Boolean,
    hideComposerMic: Boolean = false,
    onDraftChange: (String) -> Unit,
    onSelectCompletion: (CompletionItem) -> Unit = {},
    onRemoveAttachment: (String) -> Unit = {},
    onOpenModelPicker: (() -> Unit)? = null,
    onOpenUsageModal: (() -> Unit)? = null,
    onSend: () -> Unit,
    onQueuePrompt: () -> Unit = onSend,
    onStopGenerating: () -> Unit,
    onInsertSlash: () -> Unit,
    onInsertAtRef: () -> Unit = {},
    onPickPhotos: (() -> Unit)? = null,
    onPickFiles: (() -> Unit)? = null,
    onPasteClipboardImage: (() -> Unit)? = null,
    onToggleDictation: (() -> Unit)? = null,
    onToggleReadAloudPause: (() -> Unit)? = null,
    onStopReadAloud: (() -> Unit)? = null,
    onStartVoice: () -> Unit,
    onExpandVoiceStage: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleInlineKeyboard: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = LocalReducedMotion.current
    val expandEnter = if (reducedMotion) fadeIn(tween(0)) else expandVertically(tween(180, easing = FastOutSlowInEasing)) + fadeIn(tween(150))
    val shrinkExit = if (reducedMotion) fadeOut(tween(0)) else shrinkVertically(tween(160, easing = FastOutSlowInEasing)) + fadeOut(tween(120))

    AnimatedContent(
        targetState = dockState,
        transitionSpec = {
            if (reducedMotion) {
                fadeIn(tween(0)) togetherWith fadeOut(tween(0))
            } else {
                (slideInVertically(tween(200, easing = FastOutSlowInEasing)) { it / 4 } + fadeIn(tween(160))) togetherWith
                    (slideOutVertically(tween(160, easing = FastOutSlowInEasing)) { it / 4 } + fadeOut(tween(120)))
            }
        },
        label = "bottom_live_dock_morph",
    ) { activeDockState ->
        when (activeDockState) {
            LiveDockState.TEXT_COMPOSER -> {
                Column(modifier = modifier.fillMaxWidth()) {
                    AnimatedVisibility(
                        visible = readAloudState.isActive && onToggleReadAloudPause != null && onStopReadAloud != null,
                        enter = expandEnter,
                        exit = shrinkExit,
                    ) {
                        if (onToggleReadAloudPause != null && onStopReadAloud != null) {
                            ReadAloudMiniBar(
                                state = readAloudState,
                                onTogglePause = onToggleReadAloudPause,
                                onStop = onStopReadAloud,
                            )
                        }
                    }

                    val trigger = ComposerTriggerDetector.detect(draft)
                    var lastTrigger by remember { mutableStateOf<ActiveComposerTrigger?>(trigger) }
                    if (trigger != null) lastTrigger = trigger
                    AnimatedVisibility(
                        visible = trigger != null,
                        enter = expandEnter,
                        exit = shrinkExit,
                    ) {
                        val shownTrigger = trigger ?: lastTrigger
                        if (shownTrigger != null) {
                            val items = when (shownTrigger) {
                                is ActiveComposerTrigger.Slash -> slashCompletions
                                is ActiveComposerTrigger.AtRef -> pathCompletions
                            }
                            ComposerCompletionPopover(
                                trigger = shownTrigger,
                                items = items,
                                onSelect = onSelectCompletion,
                            )
                        }
                    }

                    if (contextMaxTokens > 0L) {
                        ContextWindowProgressBar(
                            usedTokens = contextUsedTokens,
                            maxTokens = contextMaxTokens,
                            onClick = onOpenUsageModal,
                        )
                    }

                    TextReadyComposerDock(
                        draft = draft,
                        isGenerating = isGenerating,
                        queuedPromptCount = queuedPromptCount,
                        activeModelLabel = activeModelLabel,
                        reasoningEffort = reasoningEffort,
                        reasoningEffortWire = reasoningEffortWire,
                        attachments = attachments,
                        dictationState = dictationState,
                        onDraftChange = onDraftChange,
                        onRemoveAttachment = onRemoveAttachment,
                        onOpenModelPicker = onOpenModelPicker,
                        onSend = onSend,
                        onQueuePrompt = onQueuePrompt,
                        onStopGenerating = onStopGenerating,
                        onInsertSlash = onInsertSlash,
                        onInsertAtRef = onInsertAtRef,
                        onPickPhotos = onPickPhotos,
                        onPickFiles = onPickFiles,
                        onPasteClipboardImage = onPasteClipboardImage,
                        onToggleDictation = onToggleDictation,
                        hideComposerMic = hideComposerMic,
                        onStartVoice = onStartVoice,
                    )
                }
            }
            LiveDockState.ACTIVE_MINI_BAR -> {
                Column(modifier = modifier.fillMaxWidth()) {
                    AnimatedVisibility(
                        visible = inlineKeyboardOpen,
                        enter = expandEnter,
                        exit = shrinkExit,
                    ) {
                        InlineVoiceTextBar(
                            draft = draft,
                            onDraftChange = onDraftChange,
                            onSend = onSend,
                        )
                    }
                    ActiveLiveMiniDock(
                        voiceState = voiceState,
                        onExpandStage = onExpandVoiceStage,
                        onToggleMute = onToggleMute,
                        onToggleKeyboard = onToggleInlineKeyboard,
                    )
                }
            }
            LiveDockState.FULL_VOICE_STAGE -> Box(modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
fun ReadAloudMiniBar(
    state: ReadAloudState,
    onTogglePause: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    KeepScreenAwake(state.phase == ReadAloudPhase.PLAYING)
    Surface(
        color = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, cs.primary.copy(alpha = 0.45f)),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .testTag("read_aloud_mini_bar"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (state.phase == ReadAloudPhase.LOADING) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    color = cs.primary,
                    modifier = Modifier.size(16.dp),
                )
            } else {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.VolumeUp,
                    contentDescription = null,
                    tint = cs.primary,
                    modifier = Modifier.size(18.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = state.title.ifBlank { "Reading aloud" },
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = when (state.phase) {
                        ReadAloudPhase.LOADING -> "Preparing audio…"
                        ReadAloudPhase.PAUSED -> "Paused"
                        ReadAloudPhase.PLAYING -> if (state.chunkCount > 1) "Part ${state.chunkIndex} of ${state.chunkCount}" else "Playing"
                        else -> ""
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            IconButton(
                onClick = onTogglePause,
                modifier = Modifier
                    .size(44.dp)
                    .testTag("read_aloud_pause_resume_button"),
            ) {
                Icon(
                    imageVector = if (state.phase == ReadAloudPhase.PAUSED) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                    contentDescription = if (state.phase == ReadAloudPhase.PAUSED) "Resume reading aloud" else "Pause reading aloud",
                    tint = cs.onSurface,
                    modifier = Modifier.size(20.dp),
                )
            }
            IconButton(
                onClick = onStop,
                modifier = Modifier
                    .size(44.dp)
                    .testTag("read_aloud_stop_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "Stop reading aloud",
                    tint = cs.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun TextReadyComposerDock(
    draft: String,
    isGenerating: Boolean,
    queuedPromptCount: Int,
    activeModelLabel: String,
    reasoningEffort: String?,
    reasoningEffortWire: String?,
    attachments: List<ComposerAttachmentChip>,
    dictationState: DictationState = DictationState(),
    onDraftChange: (String) -> Unit,
    onRemoveAttachment: (String) -> Unit,
    onOpenModelPicker: (() -> Unit)? = null,
    onSend: () -> Unit,
    onQueuePrompt: () -> Unit,
    onStopGenerating: () -> Unit,
    onInsertSlash: () -> Unit,
    onInsertAtRef: () -> Unit,
    onPickPhotos: (() -> Unit)? = null,
    onPickFiles: (() -> Unit)? = null,
    onPasteClipboardImage: (() -> Unit)? = null,
    onToggleDictation: (() -> Unit)? = null,
    hideComposerMic: Boolean = false,
    onStartVoice: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val branding = LocalHermesBranding.current
    val flatNoGlow = LocalFlatNoGlow.current
    var actionMenuOpen by remember { mutableStateOf(false) }

    val shortModelLabel = activeModelLabel.substringAfterLast('/').ifBlank { activeModelLabel }
    val modelPillText = buildString {
        append(shortModelLabel)
        if (!reasoningEffort.isNullOrBlank()) {
            append(" · ")
            append(reasoningEffort)
            val isCanonicalAlias = reasoningEffortWire.equals(reasoningEffort, ignoreCase = true) ||
                (reasoningEffort.equals("Off", ignoreCase = true) && reasoningEffortWire.equals("none", ignoreCase = true)) ||
                (reasoningEffort.equals("Max", ignoreCase = true) && reasoningEffortWire.equals("xhigh", ignoreCase = true))
            if (!reasoningEffortWire.isNullOrBlank() && !isCanonicalAlias) {
                append(" (clamped: $reasoningEffortWire)")
            }
        }
    }

    val reducedMotion = LocalReducedMotion.current
    val nousGradientColors = remember {
        listOf(
            Color(0xFF4F8CFF), // Nous blue
            Color(0xFF8B5CF6), // Violet bridge
            Color(0xFFFF8C42), // Nous warm orange
        )
    }
    val arcProgress = if (isGenerating && !reducedMotion && !flatNoGlow) {
        val transition = rememberInfiniteTransition(label = "nous_composer_arc")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2800, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "nous_arc_phase",
        ).value
    } else {
        0f
    }

    // Hermes Desktop v1.0 floating composer surface with subtle Nous gradient hairline & active arc border.
    val composerShape = RoundedCornerShape(22.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Surface(
            color = cs.surfaceContainerHigh,
            shape = composerShape,
            border = if (isGenerating && !flatNoGlow) {
                BorderStroke(
                    width = 1.5.dp,
                    brush = Brush.sweepGradient(
                        0f to Color.Transparent,
                        (0.15f + arcProgress * 0.5f).coerceIn(0.05f, 0.90f) to Color(0xFF4F8CFF),
                        (0.32f + arcProgress * 0.5f).coerceIn(0.10f, 0.95f) to Color(0xFF8B5CF6),
                        (0.48f + arcProgress * 0.5f).coerceIn(0.15f, 0.99f) to Color(0xFFFF8C42),
                        1f to Color.Transparent,
                    ),
                )
            } else {
                BorderStroke(1.dp, cs.outlineVariant)
            },
            shadowElevation = if (flatNoGlow) 0.dp else 3.dp,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("text_composer_dock"),
        ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
            val wrapModelPill = maxWidth < 360.dp || fontScale >= 1.15f
            val hasSendableContent = draft.isNotBlank() || attachments.any { !it.localPath.isNullOrBlank() }
            val compactModelPill = !wrapModelPill && isGenerating && hasSendableContent

            Column(modifier = Modifier.fillMaxWidth()) {
            // Optional attachment chips / queued prompts strip above input
            if (queuedPromptCount > 0 || attachments.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(start = 14.dp, end = 14.dp, top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (queuedPromptCount > 0) {
                        Surface(
                            color = cs.secondaryContainer,
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.testTag("composer_queued_pill"),
                        ) {
                            Text(
                                text = "$queuedPromptCount queued",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                    for (chip in attachments) {
                        val isLocalImage = chip.kind == "image" && !chip.localPath.isNullOrBlank()
                        if (isLocalImage) {
                            ComposerImageAttachmentThumbnail(
                                chip = chip,
                                onRemove = { onRemoveAttachment(chip.id) },
                            )
                        } else {
                            Surface(
                                color = if (chip.kind == "ref") cs.tertiaryContainer else cs.surfaceContainer,
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, cs.outlineVariant),
                                modifier = Modifier.testTag("attachment_chip_${chip.id}"),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(start = 10.dp, end = 2.dp),
                                ) {
                                    Text(
                                        text = chip.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (chip.kind == "ref") cs.onTertiaryContainer else cs.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.widthIn(max = 180.dp),
                                    )
                                    IconButton(
                                        onClick = { onRemoveAttachment(chip.id) },
                                        modifier = Modifier.size(40.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Close,
                                            contentDescription = "Remove ${chip.label}",
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Row 1: Spacious full-width text input
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 8.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (draft.isEmpty()) {
                    Text(
                        text = if (isGenerating) "Add to this task…" else "Message Hermes…",
                        style = MaterialTheme.typography.bodyLarge,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = draft,
                    onValueChange = onDraftChange,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = cs.onSurface),
                    cursorBrush = SolidColor(cs.primary),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    maxLines = 6,
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = if (isGenerating) "Add to this task" else "Message Hermes" }
                        .testTag("composer_input"),
                )
            }

            // Adaptive narrow-width / enlarged-text model pill row so fixed action targets never clip the label.
            if (wrapModelPill && modelPillText.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 4.dp)
                        .testTag("composer_model_pill_wrapped_row"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ComposerModelPillChip(
                        modelPillText = modelPillText,
                        compact = false,
                        onOpenModelPicker = onOpenModelPicker,
                    )
                }
            }

            // Row 2: Clean bottom toolbar — [ + ] [ ✨ Model · Thinking ▾ ]      [ Dictate ] [ Voice / Send / Stop ]
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 10.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // Attach / Slash menu (+)
                Box {
                    val attachView = LocalView.current
                    val attachHapticsEnabled = LocalDiaktorHapticsEnabled.current
                    IconButton(
                        onClick = {
                            DiaktorHaptics.tick(attachView, attachHapticsEnabled)
                            actionMenuOpen = true
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("composer_attach_button"),
                    ) {
                        Surface(
                            color = cs.surfaceContainerHighest,
                            shape = CircleShape,
                            modifier = Modifier.size(36.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Outlined.Add,
                                    contentDescription = "Attach or insert command",
                                    tint = cs.onSurface,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                    DropdownMenu(
                        expanded = actionMenuOpen,
                        onDismissRequest = { actionMenuOpen = false },
                    ) {
                        if (onPickPhotos != null) {
                            DropdownMenuItem(
                                text = { Text("Attach photo") },
                                onClick = {
                                    actionMenuOpen = false
                                    onPickPhotos()
                                },
                                modifier = Modifier.testTag("composer_menu_attach_photo"),
                            )
                        }
                        if (onPickFiles != null) {
                            DropdownMenuItem(
                                text = { Text("Attach file") },
                                onClick = {
                                    actionMenuOpen = false
                                    onPickFiles()
                                },
                                modifier = Modifier.testTag("composer_menu_attach_file"),
                            )
                        }
                        if (onPasteClipboardImage != null) {
                            DropdownMenuItem(
                                text = { Text("Paste image from clipboard") },
                                onClick = {
                                    actionMenuOpen = false
                                    onPasteClipboardImage()
                                },
                                modifier = Modifier.testTag("composer_menu_paste_image"),
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Insert / command") },
                            onClick = {
                                actionMenuOpen = false
                                onInsertSlash()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Insert @ file/context ref") },
                            onClick = {
                                actionMenuOpen = false
                                onInsertAtRef()
                            },
                        )
                    }
                }

                // Center slot: inline Model & Thinking pill on normal widths, or flexible spacer when wrapped.
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (!wrapModelPill && modelPillText.isNotBlank()) {
                        ComposerModelPillChip(
                            modelPillText = modelPillText,
                            compact = compactModelPill,
                            onOpenModelPicker = onOpenModelPicker,
                        )
                    }
                }

                // Inline composer dictation button (separate from full-duplex Live Voice calls)
                val dictationBusy = dictationState.phase == DictationPhase.LISTENING ||
                    dictationState.phase == DictationPhase.TRANSCRIBING
                if (onToggleDictation != null && (!hideComposerMic || dictationBusy) && !(isGenerating && hasSendableContent)) {
                    val isListening = dictationState.phase == DictationPhase.LISTENING
                    val isTranscribing = dictationState.phase == DictationPhase.TRANSCRIBING
                    IconButton(
                        onClick = onToggleDictation,
                        modifier = Modifier
                            .size(48.dp)
                            .semantics {
                                contentDescription = when {
                                    isListening -> "Stop dictating"
                                    isTranscribing -> "Transcribing dictation"
                                    else -> "Dictate message"
                                }
                            }
                            .testTag("composer_dictation_button"),
                    ) {
                        Surface(
                            color = when {
                                isListening -> cs.primary
                                isTranscribing -> cs.primaryContainer
                                else -> cs.surfaceContainerHighest
                            },
                            shape = CircleShape,
                            border = if (isListening) BorderStroke((1.5f + dictationState.audioLevel * 2.5f).dp, cs.tertiary) else null,
                            modifier = Modifier.size(36.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                if (isTranscribing) {
                                    CircularProgressIndicator(
                                        strokeWidth = 2.dp,
                                        color = cs.primary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (isListening) Icons.Outlined.Stop else Icons.Outlined.Mic,
                                        contentDescription = null,
                                        tint = if (isListening) cs.onPrimary else cs.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                // Secondary contextual right-side action (Queue mid-turn, or quick Voice trigger while composing)
                val primaryView = androidx.compose.ui.platform.LocalView.current
                val hapticsEnabled = LocalDiaktorHapticsEnabled.current
                if (isGenerating && hasSendableContent) {
                    Surface(
                        color = cs.secondaryContainer,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .height(38.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable {
                                DiaktorHaptics.tick(primaryView, hapticsEnabled)
                                onQueuePrompt()
                            }
                            .testTag("composer_queue_button"),
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp)) {
                            Text("Queue", style = MaterialTheme.typography.labelMedium, color = cs.onSecondaryContainer)
                        }
                    }
                } else if (!isGenerating && hasSendableContent) {
                    IconButton(
                        onClick = onStartVoice,
                        modifier = Modifier
                            .size(48.dp)
                            .semantics { contentDescription = "Start Live Voice" }
                            .testTag("live_waveform_pill"),
                    ) {
                        Surface(
                            color = cs.surfaceContainerHighest,
                            shape = CircleShape,
                            modifier = Modifier.size(36.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Outlined.GraphicEq,
                                    contentDescription = null,
                                    tint = cs.onSurfaceVariant,
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                        }
                    }
                }

                // Expressive morphing primary action button (Voice circle -> Send squircle -> Stop rounded square)
                val primaryMode = when {
                    isGenerating && !hasSendableContent -> PrimaryComposerMode.STOP
                    hasSendableContent -> PrimaryComposerMode.SEND
                    else -> PrimaryComposerMode.VOICE
                }
                val primaryCorner by animateDpAsState(
                    targetValue = when (primaryMode) {
                        PrimaryComposerMode.VOICE -> 20.dp
                        PrimaryComposerMode.SEND -> 13.dp
                        PrimaryComposerMode.STOP -> 10.dp
                    },
                    animationSpec = spring(dampingRatio = 0.72f, stiffness = 550f),
                    label = "composer_primary_corner",
                )
                val primaryContainerColor by animateColorAsState(
                    targetValue = when (primaryMode) {
                        PrimaryComposerMode.VOICE -> cs.primaryContainer
                        PrimaryComposerMode.SEND -> cs.primary
                        PrimaryComposerMode.STOP -> cs.errorContainer
                    },
                    animationSpec = tween(160),
                    label = "composer_primary_bg",
                )
                val primaryContentColor by animateColorAsState(
                    targetValue = when (primaryMode) {
                        PrimaryComposerMode.VOICE -> cs.onPrimaryContainer
                        PrimaryComposerMode.SEND -> cs.onPrimary
                        PrimaryComposerMode.STOP -> cs.onErrorContainer
                    },
                    animationSpec = tween(160),
                    label = "composer_primary_fg",
                )
                val primaryTag = when (primaryMode) {
                    PrimaryComposerMode.STOP -> "composer_stop_button"
                    PrimaryComposerMode.SEND -> "composer_send_button"
                    PrimaryComposerMode.VOICE -> "live_waveform_pill"
                }
                val primaryDesc = when (primaryMode) {
                    PrimaryComposerMode.STOP -> "Stop generating"
                    PrimaryComposerMode.SEND -> if (isGenerating) "Steer active turn" else "Send message"
                    PrimaryComposerMode.VOICE -> "Start Gemini Live voice"
                }
                IconButton(
                    onClick = {
                        when (primaryMode) {
                            PrimaryComposerMode.STOP -> {
                                DiaktorHaptics.reject(primaryView, hapticsEnabled)
                                onStopGenerating()
                            }
                            PrimaryComposerMode.SEND -> {
                                DiaktorHaptics.confirm(primaryView, hapticsEnabled)
                                onSend()
                            }
                            PrimaryComposerMode.VOICE -> {
                                DiaktorHaptics.click(primaryView, hapticsEnabled)
                                onStartVoice()
                            }
                        }
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .semantics { contentDescription = primaryDesc }
                        .testTag(primaryTag),
                ) {
                    Surface(
                        color = primaryContainerColor,
                        shape = RoundedCornerShape(primaryCorner),
                        modifier = Modifier.size(38.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            AnimatedContent(
                                targetState = primaryMode,
                                transitionSpec = { fadeIn(tween(110)) togetherWith fadeOut(tween(90)) },
                                label = "composer_primary_glyph",
                            ) { mode ->
                                val icon = when (mode) {
                                    PrimaryComposerMode.STOP -> Icons.Outlined.Stop
                                    PrimaryComposerMode.SEND -> Icons.Outlined.ArrowUpward
                                    PrimaryComposerMode.VOICE -> Icons.Outlined.GraphicEq
                                }
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    tint = primaryContentColor,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }
            }
        }
        }
        // Signature Hermes Desktop v1.0 Nous gradient hairline along the bottom edge of the composer
        if (!flatNoGlow && !isGenerating) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .height(1.5.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(Color.Transparent) + nousGradientColors.map { it.copy(alpha = 0.72f) } + listOf(Color.Transparent),
                        ),
                    ),
            )
        }
    }
}

private enum class PrimaryComposerMode {
    VOICE,
    SEND,
    STOP,
}

@Composable
private fun ComposerModelPillChip(
    modelPillText: String,
    compact: Boolean,
    onOpenModelPicker: (() -> Unit)?,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        color = cs.surfaceContainerHighest,
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = Modifier
            .heightIn(min = 36.dp)
            .clip(RoundedCornerShape(999.dp))
            .then(
                if (onOpenModelPicker != null) {
                    Modifier.clickable(onClick = onOpenModelPicker)
                } else {
                    Modifier
                }
            )
            .testTag("composer_model_pill"),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.padding(
                horizontal = if (compact) 10.dp else 11.dp,
                vertical = 7.dp,
            ),
        ) {
            Icon(
                imageVector = Icons.Outlined.AutoAwesome,
                contentDescription = if (compact) "Model: $modelPillText" else null,
                tint = cs.primary,
                modifier = Modifier.size(14.dp),
            )
            if (!compact) {
                Text(
                    text = modelPillText,
                    style = MaterialTheme.typography.labelMedium,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (onOpenModelPicker != null) {
                    Icon(
                        imageVector = Icons.Outlined.KeyboardArrowDown,
                        contentDescription = "Choose model and thinking level",
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun InlineVoiceTextBar(
    draft: String,
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val view = LocalView.current
    val hapticsEnabled = LocalDiaktorHapticsEnabled.current
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }
    Surface(
        color = cs.surfaceContainer,
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("inline_voice_keyboard_bar"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(modifier = Modifier.weight(1f)) {
                if (draft.isEmpty()) {
                    Text(
                        text = "Type silently without ending voice…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = draft,
                    onValueChange = onDraftChange,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = cs.onSurface),
                    cursorBrush = SolidColor(cs.primary),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Send,
                    ),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (draft.isNotBlank()) {
                                DiaktorHaptics.click(view, hapticsEnabled)
                                onSend()
                            }
                        },
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .semantics { contentDescription = "Type silently without ending voice" },
                )
            }
            IconButton(
                onClick = {
                    DiaktorHaptics.click(view, hapticsEnabled)
                    onSend()
                },
                enabled = draft.isNotBlank(),
                modifier = Modifier.size(48.dp),
            ) {
                Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = "Send typed message", tint = cs.primary)
            }
        }
    }
}

@Composable
private fun ActiveLiveMiniDock(
    voiceState: VoiceSessionState,
    onExpandStage: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleKeyboard: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current

    val ringColor = when {
        voiceState.privacyCurtainActive || voiceState.isMuted -> cs.outline
        voiceState.phase == VoicePhase.SPEAKING -> hermesColors.ok
        voiceState.phase == VoicePhase.THINKING -> cs.tertiary
        else -> cs.primary
    }
    val statusWord = when {
        voiceState.privacyCurtainActive -> "CURTAIN · MUTED"
        voiceState.isMuted -> "MUTED"
        voiceState.phase == VoicePhase.SPEAKING -> "SPEAKING"
        voiceState.phase == VoicePhase.THINKING -> "THINKING"
        voiceState.phase == VoicePhase.ROTATING -> "ROTATING"
        else -> "LISTENING"
    }
    val routeBadge = when (voiceState.activeRoute.type) {
        AudioRouteType.BLE_HEADSET, AudioRouteType.BLUETOOTH_SCO -> "BT"
        AudioRouteType.WIRED_HEADSET -> "HDST"
        AudioRouteType.EARPIECE -> "EAR"
        AudioRouteType.SPEAKER -> "SPK"
    }
    val caption = voiceState.assistantCaption.ifBlank {
        voiceState.userCaption.ifBlank { "Tap to open Voice Stage" }
    }

    Surface(
        color = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        border = BorderStroke(1.dp, if (voiceState.isMuted) cs.outlineVariant else cs.primary),
        shadowElevation = 4.dp,
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .testTag("active_live_dock"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(
                onClick = onExpandStage,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("dock_expand_button"),
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .border(2.dp, ringColor, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.KeyboardArrowUp,
                        contentDescription = "Expand voice stage",
                        tint = ringColor,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clickable(onClick = onExpandStage),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = "LIVE · $statusWord · $routeBadge",
                    style = MaterialTheme.typography.labelSmall,
                    color = ringColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                // No liveRegion during active open-mic voice so TalkBack never speaks into the mic.
                Text(
                    text = caption,
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Surface(
                color = if (voiceState.isMuted) cs.errorContainer else cs.surfaceContainerHighest,
                shape = CircleShape,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onToggleMute)
                    .semantics {
                        contentDescription = if (voiceState.isMuted) "Unmute microphone" else "Mute microphone"
                    }
                    .testTag("dock_mute_button"),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (voiceState.isMuted) Icons.Outlined.MicOff else Icons.Outlined.Mic,
                        contentDescription = null,
                        tint = if (voiceState.isMuted) cs.onErrorContainer else cs.onSurface,
                    )
                }
            }

            IconButton(
                onClick = onToggleKeyboard,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("dock_keyboard_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Keyboard,
                    contentDescription = "Type message while on voice",
                    tint = cs.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun KeepScreenAwake(on: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, on) {
        if (!on) return@DisposableEffect onDispose {}
        val prior = view.keepScreenOn
        view.keepScreenOn = true
        onDispose {
            view.keepScreenOn = prior
        }
    }
}

/**
 * State 3: Always dark-first Full-Screen Voice Stage (`docs/DESIGN.md` §6.3).
 * Primary transport controls enforce `>= 56.dp` (Mute `72.dp`) for eyes-free / vehicle safety.
 */
@Composable
fun FullScreenVoiceStage(
    sessionTitle: String,
    profileName: String,
    voiceState: VoiceSessionState,
    needsManualConnectButton: Boolean,
    laneASlot: (@Composable () -> Unit)?,
    onCollapseToMiniBar: () -> Unit,
    onSelectAudioRoute: (String) -> Unit,
    onConnectNow: () -> Unit,
    onToggleMute: () -> Unit,
    onEndVoice: () -> Unit,
    onSwitchToType: () -> Unit,
    onInterruptSpeaking: () -> Unit = {},
    onSendVoiceNow: () -> Unit = {},
    onBeginPushToTalk: () -> Unit = {},
    onEndPushToTalk: () -> Unit = {},
    onSelectInputMode: (VoiceInputMode) -> Unit = {},
    onSelectVadSpeed: (VadSpeedPreset) -> Unit = {},
    onToggleEarcons: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val hermesColors = LocalHermesColors.current
    val cs = MaterialTheme.colorScheme
    val reducedMotion = LocalReducedMotion.current

    KeepScreenAwake(voiceState.isActive)

    var routeMenuOpen by remember { mutableStateOf(false) }
    var captionsVisible by rememberSaveable { mutableStateOf(true) }
    var elapsedSeconds by remember { mutableLongStateOf(0L) }
    val captionScroll = rememberScrollState()

    LaunchedEffect(voiceState.assistantCaption, voiceState.userCaption, captionsVisible) {
        if (captionsVisible) {
            captionScroll.scrollTo(captionScroll.maxValue)
        }
    }

    LaunchedEffect(voiceState.startedAtMs) {
        val start = voiceState.startedAtMs ?: return@LaunchedEffect
        while (true) {
            elapsedSeconds = ((System.currentTimeMillis() - start) / 1000L).coerceAtLeast(0L)
            delay(1_000L)
        }
    }

    val elapsedText = String.format(Locale.US, "%02d:%02d", elapsedSeconds / 60, elapsedSeconds % 60)
    val stageInk = Color(0xFFF2F4F8)
    val stageMuted = Color(0xFFA7B0BE)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(hermesColors.voiceStageBg)
            .pointerInput(Unit) { detectTapGestures { } }
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("full_voice_stage"),
        contentAlignment = Alignment.TopCenter,
    ) {
        val compactStage = maxHeight < 640.dp
        val ringSize = if (compactStage) 144.dp else 188.dp
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 560.dp)
                .padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // 1. Top Strip (56dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconButton(
                    onClick = onCollapseToMiniBar,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("voice_stage_collapse_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.KeyboardArrowDown,
                        contentDescription = "Collapse to mini bar",
                        tint = stageInk,
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = sessionTitle.ifBlank { "Hermes Voice" },
                        style = MaterialTheme.typography.titleMedium,
                        color = stageInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = buildString {
                            append(profileName)
                            if (voiceState.streamingAudioActive) {
                                append(" · Streaming")
                            } else if (voiceState.chainedMode) {
                                append(" · Hermes Voice")
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = stageMuted,
                        maxLines = 1,
                    )
                }

                Box {
                    IconButton(
                        onClick = { routeMenuOpen = true },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("voice_stage_route_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.VolumeUp,
                            contentDescription = "Audio route: ${voiceState.activeRoute.label}",
                            tint = stageInk,
                        )
                    }
                    DropdownMenu(
                        expanded = routeMenuOpen,
                        onDismissRequest = { routeMenuOpen = false },
                    ) {
                        voiceState.availableRoutes.forEach { route ->
                            DropdownMenuItem(
                                text = {
                                    Text(if (route.isSelected) "✓ ${route.label}" else route.label)
                                },
                                onClick = {
                                    routeMenuOpen = false
                                    onSelectAudioRoute(route.id)
                                },
                            )
                        }
                    }
                }

                IconButton(
                    onClick = { captionsVisible = !captionsVisible },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("voice_stage_captions_toggle"),
                ) {
                    Icon(
                        imageVector = if (captionsVisible) Icons.Outlined.ClosedCaption else Icons.Outlined.ClosedCaptionDisabled,
                        contentDescription = if (captionsVisible) "Hide captions" else "Show captions",
                        tint = if (captionsVisible) stageInk else stageMuted,
                    )
                }

                Text(
                    text = elapsedText,
                    style = MaterialTheme.typography.labelMedium,
                    color = stageInk,
                    modifier = Modifier.testTag("voice_stage_timer"),
                )
            }

            Spacer(Modifier.height(if (compactStage) 8.dp else 16.dp))

            // 2. Spatial Voice Ring (or manual Tap to Connect fallback for shortcut launch)
            if (needsManualConnectButton) {
                Button(
                    onClick = onConnectNow,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = hermesColors.voiceStagePrimary,
                        contentColor = Color(0xFF0B0D12),
                    ),
                    modifier = Modifier
                        .height(72.dp)
                        .testTag("voice_stage_tap_to_connect"),
                ) {
                    Text("Tap to Connect Voice", style = MaterialTheme.typography.titleMedium)
                }
            } else {
                val activeAmplitude = when {
                    voiceState.isMuted -> 0f
                    voiceState.phase == VoicePhase.SPEAKING -> voiceState.outputRms
                    else -> voiceState.inputRms
                }
                val isPttMode = voiceState.chainedMode && voiceState.inputMode == VoiceInputMode.PUSH_TO_TALK
                val canTapInterrupt = voiceState.phase == VoicePhase.SPEAKING ||
                    (voiceState.chainedMode && voiceState.phase == VoicePhase.THINKING)
                val ringAccent = when {
                    voiceState.isMuted -> stageMuted
                    voiceState.isPushToTalkPressed -> Color(0xFF7DCFFF) // Tokyo Night cyan active PTT
                    voiceState.phase == VoicePhase.THINKING -> Color(0xFFBB9AF7) // Tokyo Night violet thinking
                    voiceState.phase == VoicePhase.SPEAKING -> hermesColors.ok // Luminous mint speaking
                    else -> hermesColors.voiceStagePrimary // Tokyo Night neon blue listening
                }
                val secondaryRingAccent = when (voiceState.phase) {
                    VoicePhase.THINKING -> Color(0xFF7AA2F7)
                    VoicePhase.SPEAKING -> Color(0xFF7DCFFF)
                    else -> Color(0xFFBB9AF7)
                }
                val stageView = LocalView.current
                val stageHapticsEnabled = LocalDiaktorHapticsEnabled.current
                val currentBeginPushToTalk by rememberUpdatedState(onBeginPushToTalk)
                val currentEndPushToTalk by rememberUpdatedState(onEndPushToTalk)
                val ringInteractionModifier = when {
                    isPttMode -> Modifier.pointerInput(stageHapticsEnabled) {
                        detectTapGestures(
                            onPress = {
                                DiaktorHaptics.click(stageView, stageHapticsEnabled)
                                currentBeginPushToTalk()
                                try {
                                    tryAwaitRelease()
                                } finally {
                                    DiaktorHaptics.tick(stageView, stageHapticsEnabled)
                                    currentEndPushToTalk()
                                }
                            }
                        )
                    }
                    canTapInterrupt -> Modifier.clickable {
                        DiaktorHaptics.tick(stageView, stageHapticsEnabled)
                        onInterruptSpeaking()
                    }
                    else -> Modifier
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(ringSize)
                            .clip(CircleShape)
                            .then(ringInteractionModifier)
                            .testTag("voice_stage_interactive_ring"),
                    ) {
                        SpatialVoiceRing(
                            amplitude = if (reducedMotion) 0f else sqrt((activeAmplitude * 4f).coerceIn(0f, 1f)),
                            phase = voiceState.phase,
                            isActive = !voiceState.isMuted && voiceState.phase != VoicePhase.IDLE,
                            reducedMotion = reducedMotion,
                            ringColor = ringAccent,
                            secondaryColor = secondaryRingAccent,
                            modifier = Modifier
                                .size(ringSize)
                                .semantics {
                                    contentDescription = when {
                                        isPttMode -> "Hold to talk"
                                        canTapInterrupt -> "Tap to interrupt Hermes"
                                        else -> "Voice activity indicator: ${voiceState.phase.name}"
                                    }
                                },
                        )
                    }
                    val showSendNow = voiceState.chainedMode &&
                        !isPttMode &&
                        voiceState.phase == VoicePhase.LISTENING &&
                        voiceState.userSpeakingNow
                    val ringHint = when {
                        isPttMode && voiceState.isPushToTalkPressed -> "Speaking… release to send"
                        isPttMode -> "Hold orb to speak"
                        canTapInterrupt -> "Tap orb to interrupt"
                        showSendNow -> "Hearing you…"
                        voiceState.chainedMode && voiceState.phase == VoicePhase.LISTENING && !voiceState.isMuted ->
                            "Just talk · say \"stop\" to end"
                        else -> null
                    }
                    if (ringHint != null || showSendNow) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (ringHint != null) {
                                Surface(
                                    color = if (canTapInterrupt && !isPttMode) {
                                        hermesColors.ok.copy(alpha = 0.16f)
                                    } else {
                                        hermesColors.voiceStageSurface
                                    },
                                    shape = RoundedCornerShape(999.dp),
                                    border = BorderStroke(
                                        1.dp,
                                        if (canTapInterrupt && !isPttMode) hermesColors.ok.copy(alpha = 0.5f) else stageMuted.copy(alpha = 0.35f),
                                    ),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .then(if (canTapInterrupt && !isPttMode) Modifier.clickable(onClick = onInterruptSpeaking) else Modifier)
                                        .testTag("voice_stage_ring_hint"),
                                ) {
                                    Text(
                                        text = ringHint,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = stageInk,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                    )
                                }
                            }
                            if (showSendNow) {
                                Surface(
                                    color = hermesColors.voiceStagePrimary,
                                    shape = RoundedCornerShape(999.dp),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .clickable(onClick = onSendVoiceNow)
                                        .testTag("voice_stage_send_now_button"),
                                ) {
                                    Text(
                                        text = "Send now",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = Color(0xFF0B0D12),
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 3. Delegation & Tool Activity Strip (centered below the orb so tools never shift the orb)
            if (voiceState.activeTools.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 36.dp)
                        .testTag("voice_stage_active_tools_strip"),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        for (tool in voiceState.activeTools) {
                            Surface(
                                color = hermesColors.voiceStageSurface,
                                shape = MaterialTheme.shapes.small,
                                border = BorderStroke(1.dp, hermesColors.voiceStagePrimary),
                            ) {
                                Text(
                                    text = tool,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = hermesColors.voiceStagePrimary,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(if (compactStage) 8.dp else 16.dp))

            // 4. Dual Live Captions (toggleable; bottom-anchored so newest words never clip;
            // no liveRegion during open-mic listening so TalkBack never talks into the mic).
            if (captionsVisible) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clipToBounds()
                        .verticalScroll(captionScroll),
                    verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.Bottom),
                ) {
                    val showPrevReply = voiceState.userSpeakingNow &&
                        voiceState.previousAssistantCaption.isNotBlank() &&
                        voiceState.previousAssistantCaption != voiceState.assistantCaption
                    if (showPrevReply) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = profileName.uppercase(Locale.US).ifBlank { "HERMES" },
                                style = MaterialTheme.typography.labelSmall,
                                color = stageMuted.copy(alpha = 0.65f),
                            )
                            Text(
                                text = voiceState.previousAssistantCaption.takeLast(240),
                                style = MaterialTheme.typography.bodyMedium,
                                color = stageMuted.copy(alpha = 0.72f),
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    if (voiceState.userCaption.isNotBlank()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(hermesColors.voiceStageSurface, MaterialTheme.shapes.medium)
                                .padding(12.dp),
                        ) {
                            Text(
                                text = "YOU",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (voiceState.userSpeakingNow) hermesColors.voiceStagePrimary else stageMuted,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = voiceState.userCaption,
                                style = if (voiceState.userSpeakingNow) {
                                    MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                                } else {
                                    MaterialTheme.typography.bodyMedium
                                },
                                color = if (voiceState.userSpeakingNow) stageInk else stageMuted,
                            )
                        }
                    }

                    Text(
                        text = voiceState.assistantCaption.ifBlank {
                            when {
                                voiceState.isMuted -> "Microphone muted"
                                voiceState.phase == VoicePhase.IDLE || voiceState.phase == VoicePhase.CONNECTING -> "Connecting…"
                                else -> "Listening…"
                            }
                        },
                        style = MaterialTheme.typography.titleLarge,
                        color = stageInk,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else {
                Spacer(Modifier.weight(1f))
            }

            // 5. Optional Lane A Interlock Slot (height-bounded so bottom transport bar can never clip)
            if (laneASlot != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = if (compactStage) 200.dp else 280.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    laneASlot()
                }
            }

            // 5b. Compact Input Mode & Turn-Taking Speed Controls (for Hermes Chained Voice)
            if (voiceState.chainedMode) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val nextInputMode = if (voiceState.inputMode == VoiceInputMode.HANDS_FREE) {
                        VoiceInputMode.PUSH_TO_TALK
                    } else {
                        VoiceInputMode.HANDS_FREE
                    }
                    Surface(
                        color = hermesColors.voiceStageSurface,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, hermesColors.voiceStagePrimary.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable { onSelectInputMode(nextInputMode) }
                            .testTag("voice_stage_input_mode_toggle"),
                    ) {
                        Text(
                            text = voiceState.inputMode.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = stageInk,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }

                    if (voiceState.inputMode == VoiceInputMode.HANDS_FREE) {
                        val nextSpeed = when (voiceState.vadSpeed) {
                            VadSpeedPreset.FAST -> VadSpeedPreset.BALANCED
                            VadSpeedPreset.BALANCED -> VadSpeedPreset.THOUGHTFUL
                            VadSpeedPreset.THOUGHTFUL -> VadSpeedPreset.FAST
                        }
                        Surface(
                            color = hermesColors.voiceStageSurface,
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, stageMuted.copy(alpha = 0.35f)),
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { onSelectVadSpeed(nextSpeed) }
                                .testTag("voice_stage_vad_speed_toggle"),
                        ) {
                            Text(
                                text = "Pace: ${voiceState.vadSpeed.label}",
                                style = MaterialTheme.typography.labelMedium,
                                color = stageMuted,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }

                    Surface(
                        color = hermesColors.voiceStageSurface,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(
                            1.dp,
                            if (voiceState.earconsEnabled) hermesColors.voiceStagePrimary.copy(alpha = 0.35f) else stageMuted.copy(alpha = 0.25f),
                        ),
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(onClick = onToggleEarcons)
                            .testTag("voice_stage_earcons_toggle"),
                    ) {
                        Text(
                            text = if (voiceState.earconsEnabled) "Chimes: On" else "Chimes: Off",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (voiceState.earconsEnabled) stageInk else stageMuted,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }
            }

            // 6. Bottom Transport Bar (56dp Type, 72dp Mute, 56dp End)
            val transportView = LocalView.current
            val transportHapticsEnabled = LocalDiaktorHapticsEnabled.current
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(96.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                Surface(
                    color = hermesColors.voiceStageSurface,
                    shape = CircleShape,
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .clickable {
                            DiaktorHaptics.tick(transportView, transportHapticsEnabled)
                            onSwitchToType()
                        }
                        .semantics { contentDescription = "Switch to typing" }
                        .testTag("voice_stage_type_button"),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Keyboard, contentDescription = null, tint = stageInk)
                    }
                }

                Surface(
                    color = if (voiceState.isMuted) cs.errorContainer else hermesColors.voiceStagePrimary,
                    shape = CircleShape,
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .clickable {
                            DiaktorHaptics.toggle(transportView, !voiceState.isMuted, transportHapticsEnabled)
                            onToggleMute()
                        }
                        .semantics {
                            contentDescription = if (voiceState.isMuted) "Unmute microphone" else "Mute microphone"
                        }
                        .testTag("voice_stage_mute_button"),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (voiceState.isMuted) Icons.Outlined.MicOff else Icons.Outlined.Mic,
                            contentDescription = null,
                            tint = if (voiceState.isMuted) cs.onErrorContainer else Color(0xFF0B0D12),
                            modifier = Modifier.size(32.dp),
                        )
                    }
                }

                Surface(
                    color = cs.errorContainer,
                    shape = CircleShape,
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .clickable {
                            DiaktorHaptics.reject(transportView, transportHapticsEnabled)
                            onEndVoice()
                        }
                        .semantics { contentDescription = "End voice session" }
                        .testTag("voice_stage_end_button"),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.CallEnd, contentDescription = null, tint = cs.onErrorContainer)
                    }
                }
            }
        }
    }
}

@Composable
private fun SpatialVoiceRing(
    amplitude: Float,
    phase: VoicePhase,
    isActive: Boolean,
    reducedMotion: Boolean,
    ringColor: Color,
    secondaryColor: Color,
    modifier: Modifier = Modifier,
) {
    val flatNoGlow = LocalFlatNoGlow.current
    val smoothedAmplitude by animateFloatAsState(
        targetValue = if (reducedMotion) 0f else amplitude.coerceIn(0f, 1f),
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "voice_ring_amplitude",
    )

    val animateMotion = !reducedMotion && isActive
    val effectiveBreath: Float
    val effectiveOrbit: Float
    if (animateMotion) {
        val infiniteTransition = rememberInfiniteTransition(label = "voice_ring_motion")
        val breathPhase by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "voice_ring_breath",
        )
        val orbitAngle by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2600, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "voice_ring_orbit",
        )
        effectiveBreath = breathPhase
        effectiveOrbit = orbitAngle
    } else {
        effectiveBreath = 0f
        effectiveOrbit = 0f
    }

    Canvas(modifier = modifier) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val baseRadius = size.minDimension * 0.31f
        val breathOffset = effectiveBreath * 4.dp.toPx()
        val dynamicRadius = baseRadius + breathOffset + (smoothedAmplitude * size.minDimension * 0.11f)
        val strokeWidth = if (isActive) 3.5.dp.toPx() else 2.dp.toPx()

        if (!flatNoGlow) {
            // 1. Soft Tokyo Night luminous core aura
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        ringColor.copy(alpha = if (isActive) 0.24f + smoothedAmplitude * 0.18f else 0.08f),
                        secondaryColor.copy(alpha = if (isActive) 0.10f else 0.03f),
                        Color.Transparent,
                    ),
                    center = center,
                    radius = dynamicRadius + 24.dp.toPx(),
                ),
                radius = dynamicRadius + 24.dp.toPx(),
                center = center,
            )

            // 2. Outer harmonic halo ring
            drawCircle(
                color = secondaryColor.copy(alpha = if (isActive) 0.22f + effectiveBreath * 0.14f else 0.12f),
                radius = dynamicRadius + 12.dp.toPx(),
                center = center,
                style = Stroke(width = 1.5.dp.toPx()),
            )
        }

        // 3. Inner primary voice ring
        drawCircle(
            color = ringColor,
            radius = dynamicRadius,
            center = center,
            style = Stroke(width = strokeWidth),
        )

        // 4. Orbital sweep arc while Hermes is thinking or connecting
        if (isActive && (phase == VoicePhase.THINKING || phase == VoicePhase.CONNECTING || phase == VoicePhase.ROTATING)) {
            val arcRadius = dynamicRadius + 6.dp.toPx()
            drawArc(
                color = secondaryColor.copy(alpha = 0.85f),
                startAngle = effectiveOrbit,
                sweepAngle = 95f,
                useCenter = false,
                topLeft = Offset(center.x - arcRadius, center.y - arcRadius),
                size = Size(arcRadius * 2f, arcRadius * 2f),
                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round),
            )
            drawArc(
                color = ringColor.copy(alpha = 0.65f),
                startAngle = (effectiveOrbit + 180f) % 360f,
                sweepAngle = 60f,
                useCenter = false,
                topLeft = Offset(center.x - arcRadius, center.y - arcRadius),
                size = Size(arcRadius * 2f, arcRadius * 2f),
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
            )
        }

        // 5. 24 radial acoustic instrument tick marks around the dial
        val tickCount = 24
        for (i in 0 until tickCount) {
            val angleRad = Math.toRadians((i * 360.0) / tickCount)
            val waveMod = if (phase == VoicePhase.SPEAKING) {
                (0.5f + 0.5f * sin(angleRad * 3.0 + Math.toRadians(effectiveOrbit.toDouble())).toFloat()) * smoothedAmplitude
            } else {
                smoothedAmplitude
            }
            val tickLen = (if (i % 3 == 0) 10.dp else 5.dp).toPx() * (1f + waveMod * 0.85f)
            val inner = dynamicRadius + 15.dp.toPx()
            val outer = inner + tickLen
            val start = Offset(
                x = center.x + (cos(angleRad) * inner).toFloat(),
                y = center.y + (sin(angleRad) * inner).toFloat(),
            )
            val end = Offset(
                x = center.x + (cos(angleRad) * outer).toFloat(),
                y = center.y + (sin(angleRad) * outer).toFloat(),
            )
            drawLine(
                color = (if (i % 6 == 0) secondaryColor else ringColor).copy(
                    alpha = if (i % 3 == 0) 0.85f else 0.42f,
                ),
                start = start,
                end = end,
                strokeWidth = 1.6.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
    }
}

@Composable
private fun ComposerImageAttachmentThumbnail(
    chip: ComposerAttachmentChip,
    onRemove: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val localPath = chip.localPath
    var thumbnail by remember(localPath) {
        mutableStateOf<ImageBitmap?>(localPath?.let { com.hermes.android.ui.chat.HostMediaCache.getBitmap(it) })
    }
    LaunchedEffect(localPath) {
        if (localPath.isNullOrBlank() || thumbnail != null) return@LaunchedEffect
        val decoded = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            com.hermes.android.ui.chat.HostMediaCache.decodeDownsampledFile(
                file = java.io.File(localPath),
                maxDimPx = 192,
            )
        }
        if (decoded != null) {
            com.hermes.android.ui.chat.HostMediaCache.putBitmap(localPath, decoded)
            thumbnail = decoded
        }
    }

    Surface(
        color = cs.surfaceContainer,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = Modifier.testTag("attachment_chip_${chip.id}"),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(start = 6.dp, top = 4.dp, bottom = 4.dp, end = 2.dp),
        ) {
            val bmp = thumbnail
            if (bmp != null) {
                Image(
                    bitmap = bmp,
                    contentDescription = chip.label,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp)),
                )
            }
            Text(
                text = chip.label,
                style = MaterialTheme.typography.labelSmall,
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 140.dp),
            )
            IconButton(
                onClick = onRemove,
                modifier = Modifier.size(40.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "Remove ${chip.label}",
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}
