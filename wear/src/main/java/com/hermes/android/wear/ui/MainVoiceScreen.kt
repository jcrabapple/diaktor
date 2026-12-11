package com.hermes.android.wear.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.ExperimentalWearFoundationApi
import androidx.wear.compose.foundation.HierarchicalFocusCoordinator
import androidx.wear.compose.foundation.lazy.AutoCenteringParams
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.foundation.rememberActiveFocusRequester
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults
import androidx.wear.compose.foundation.rotary.rotaryScrollable
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import androidx.wear.compose.material.Vignette
import androidx.wear.compose.material.VignettePosition
import androidx.wear.compose.material.scrollAway
import com.hermes.android.audio.VoicePhase
import com.hermes.android.protocol.ws.ConnectionState
import com.hermes.android.wear.data.WearVoiceProfile
import com.hermes.android.wear.ui.theme.LocalReducedMotion
import com.hermes.android.wear.ui.theme.LocalWearPalette
import com.hermes.android.wear.ui.theme.LocalWearTypography
import com.hermes.android.wear.ui.theme.WearIcons
import com.hermes.android.wear.ui.theme.WearSpacing
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Crown Chronometer Main Voice Screen (`docs/creative/DIRECTION-wear.md` §6.1, `WAVE8_WEAR_SPEC.md` §5.1 `D12`).
 */
@OptIn(ExperimentalWearFoundationApi::class)
@Composable
fun MainVoiceScreen(
    uiState: WearUiState,
    isTopMost: Boolean,
    onToggleProfile: () -> Unit,
    onSelectProfile: (WearVoiceProfile) -> Unit,
    onTapVoiceRing: () -> Unit,
    onToggleMute: () -> Unit,
    onStopVoice: () -> Unit,
    onResumeMicFromPrivacyCurtain: () -> Unit,
    onStartNewChat: () -> Unit,
    onRequestUnpair: () -> Unit,
    onCancelUnpair: () -> Unit,
    onConfirmUnpair: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalWearPalette.current
    val typeScale = LocalWearTypography.current
    val haptics = LocalHapticFeedback.current
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val isLargeRound = screenWidthDp >= 210

    val horizontalPad = if (isLargeRound) 10.dp else 8.dp
    val topClearance = if (isLargeRound) 28.dp else 26.dp
    val bottomClearance = if (isLargeRound) 24.dp else 22.dp
    val chordMaxPillWidth = if (isLargeRound) 156.dp else 132.dp
    val captionMaxWidth = if (isLargeRound) 188.dp else 164.dp
    val ringDiameter = if (isLargeRound) 104.dp else 88.dp
    val stopButtonSize = if (isLargeRound) 52.dp else 48.dp

    val listState = rememberScalingLazyListState(initialCenterItemIndex = 0)

    LaunchedEffect(uiState.activeProfile) {
        if (listState.centerItemIndex > 0) {
            runCatching { listState.scrollToItem(0) }
        }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background),
        timeText = {
            TimeText(modifier = Modifier.scrollAway(listState))
        },
        vignette = {
            Vignette(vignettePosition = VignettePosition.TopAndBottom)
        },
        positionIndicator = {
            PositionIndicator(scalingLazyListState = listState)
        },
    ) {
        HierarchicalFocusCoordinator(requiresFocus = { isTopMost && !uiState.showUnpairConfirm }) {
            val focusRequester = rememberActiveFocusRequester()
            ScalingLazyColumn(
                state = listState,
                autoCentering = AutoCenteringParams(itemIndex = 0, itemOffset = 0),
                contentPadding = PaddingValues(
                    start = horizontalPad,
                    end = horizontalPad,
                    top = topClearance,
                    bottom = bottomClearance,
                ),
                verticalArrangement = Arrangement.spacedBy(WearSpacing.sm),
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxSize()
                    .rotaryScrollable(
                        behavior = RotaryScrollableDefaults.behavior(scrollableState = listState),
                        focusRequester = focusRequester,
                    )
                    .testTag("wear_transcript_list"),
            ) {
                // 0: Connection & audio route micro-strip + 2-way profile pill
                item(key = "header_profile") {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        StatusAndRouteMicroStrip(
                            connectionState = uiState.connectionState,
                            routeLabel = uiState.audioRouteBadge.shortLabel,
                        )
                        TwoWayProfilePill(
                            activeProfile = uiState.activeProfile,
                            isLocked = uiState.isProfileLocked,
                            maxWidth = chordMaxPillWidth,
                            onToggle = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onToggleProfile()
                            },
                            onSelect = { target ->
                                if (target != uiState.activeProfile) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelectProfile(target)
                                }
                            },
                        )
                    }
                }

                // 1: Chronometer 24-tick voice state ring + active tool badge
                item(key = "chronometer_ring") {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        ChronometerVoiceRing(
                            voicePhase = uiState.voiceState.phase,
                            isAuthRevoked = uiState.isAuthRevoked,
                            userSpeakingNow = uiState.voiceState.userSpeakingNow,
                            inputRms = uiState.voiceState.inputRms,
                            outputRms = uiState.voiceState.outputRms,
                            diameter = ringDiameter,
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onTapVoiceRing()
                            },
                        )

                        val activeTool = uiState.voiceState.activeTools.firstOrNull()
                        if (!activeTool.isNullOrBlank()) {
                            Text(
                                text = "┊ $activeTool",
                                style = typeScale.wearMonoLabel,
                                color = palette.thinking,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                // 2: Bubble-less live caption stream + transport action row
                item(key = "live_caption_and_controls") {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(WearSpacing.sm),
                    ) {
                        LiveCaptionStream(
                            uiState = uiState,
                            maxWidth = captionMaxWidth,
                            onResumeMic = onResumeMicFromPrivacyCurtain,
                        )

                        TransportControlsRow(
                            isActive = uiState.voiceState.isActive,
                            isMuted = uiState.voiceState.isMuted,
                            stopSize = stopButtonSize,
                            onToggleMute = onToggleMute,
                            onStopVoice = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onStopVoice()
                            },
                        )
                    }
                }

                // 3..N: Active profile transcript turns
                if (uiState.transcriptTurns.isEmpty()) {
                    item(key = "empty_transcript_hint") {
                        Text(
                            text = "Tap the ring to start a ${uiState.activeProfile.displayLabel} turn.",
                            style = typeScale.wearBody,
                            color = palette.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .widthIn(max = captionMaxWidth)
                                .padding(vertical = 4.dp),
                        )
                    }
                } else {
                    items(
                        items = uiState.transcriptTurns,
                        key = { it.id },
                    ) { turn ->
                        TranscriptTurnItem(
                            turn = turn,
                            maxWidth = captionMaxWidth,
                        )
                    }
                }

                // Footer action chips: New Chat & Host & Unpair
                item(key = "footer_new_chat") {
                    WearActionChip(
                        label = "New Chat",
                        backgroundColor = palette.surfaceContainer,
                        borderColor = palette.outlineOnContainer,
                        contentColor = palette.onSurface,
                        maxWidth = chordMaxPillWidth,
                        onClick = onStartNewChat,
                        modifier = Modifier.testTag("wear_new_chat_button"),
                    )
                }

                item(key = "footer_unpair") {
                    WearActionChip(
                        label = "Host & Unpair",
                        backgroundColor = palette.errorContainer,
                        borderColor = palette.error,
                        contentColor = palette.onErrorContainer,
                        maxWidth = chordMaxPillWidth,
                        onClick = onRequestUnpair,
                        modifier = Modifier.testTag("wear_unpair_button"),
                    )
                }
            }
        }

        if (uiState.showUnpairConfirm) {
            UnpairConfirmationOverlay(
                serverName = uiState.pairedHost?.serverName ?: "Hermes",
                ownsDistinctDeviceId = uiState.pairedHost?.ownsDistinctDeviceId == true,
                onCancel = onCancelUnpair,
                onConfirm = onConfirmUnpair,
            )
        }
    }
}

@Composable
private fun StatusAndRouteMicroStrip(
    connectionState: ConnectionState,
    routeLabel: String,
) {
    val palette = LocalWearPalette.current
    val typeScale = LocalWearTypography.current
    val dotColor = when (connectionState) {
        is ConnectionState.Connected -> palette.ok
        is ConnectionState.Connecting,
        is ConnectionState.ProbingEndpoints,
        is ConnectionState.Reconnecting,
        -> palette.warn
        is ConnectionState.Disconnected,
        is ConnectionState.AuthRevoked,
        -> palette.error
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(WearSpacing.xs),
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Text(
            text = routeLabel,
            style = typeScale.wearMicro,
            color = palette.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun TwoWayProfilePill(
    activeProfile: WearVoiceProfile,
    isLocked: Boolean,
    maxWidth: Dp,
    onToggle: () -> Unit,
    onSelect: (WearVoiceProfile) -> Unit,
) {
    val palette = LocalWearPalette.current
    val typeScale = LocalWearTypography.current
    val desc = "Active profile: ${activeProfile.displayLabel}"

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .widthIn(min = 120.dp, max = maxWidth)
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(CircleShape)
            .background(palette.surfaceContainerLow)
            .border(WearSpacing.hairline, palette.outline, CircleShape)
            .semantics(mergeDescendants = true) {
                role = Role.Switch
                stateDescription = desc
                contentDescription = desc
                if (isLocked) {
                    disabled()
                }
            }
            .clickable(enabled = !isLocked, onClick = onToggle)
            .padding(3.dp)
            .testTag("wear_profile_toggle"),
    ) {
        WearVoiceProfile.entries.forEach { entry ->
            val selected = entry == activeProfile
            val segmentModifier = Modifier
                .weight(1f)
                .defaultMinSize(minHeight = 42.dp)
                .clip(CircleShape)
                .then(
                    if (selected) {
                        Modifier
                            .background(palette.surfaceContainerHigh)
                            .border(1.5.dp, palette.primary, CircleShape)
                    } else {
                        Modifier
                    }
                )
                .alpha(if (!selected && isLocked) 0.4f else 1f)
                .then(
                    if (!isLocked) {
                        Modifier.clickable { onSelect(entry) }
                    } else {
                        Modifier
                    }
                )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = segmentModifier.padding(horizontal = 6.dp),
            ) {
                Text(
                    text = entry.displayLabel,
                    style = typeScale.wearButton.copy(
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = if (selected) palette.onSurface else palette.onSurfaceVariant,
                    maxLines = 1,
                )
                if (selected && isLocked) {
                    Spacer(modifier = Modifier.width(3.dp))
                    Icon(
                        imageVector = WearIcons.Lock,
                        contentDescription = "Profile locked",
                        tint = palette.secondary,
                        modifier = Modifier.size(12.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ChronometerVoiceRing(
    voicePhase: VoicePhase,
    isAuthRevoked: Boolean,
    userSpeakingNow: Boolean,
    inputRms: Float,
    outputRms: Float,
    diameter: Dp,
    onClick: () -> Unit,
) {
    val palette = LocalWearPalette.current
    val typeScale = LocalWearTypography.current
    val reducedMotion = LocalReducedMotion.current

    val infinite = rememberInfiniteTransition(label = "wear_ring_motion")
    val orbitAngle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = if (reducedMotion) 0f else 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "wear_ring_orbit",
    )
    val breathFraction by infinite.animateFloat(
        initialValue = 0f,
        targetValue = if (reducedMotion) 0f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "wear_ring_breath",
    )

    val ringColor = when {
        isAuthRevoked || voicePhase == VoicePhase.ERROR -> palette.error
        voicePhase == VoicePhase.SPEAKING -> palette.ok
        voicePhase == VoicePhase.THINKING -> palette.thinking
        voicePhase == VoicePhase.LISTENING && userSpeakingNow -> palette.secondary
        voicePhase == VoicePhase.LISTENING -> palette.primary
        voicePhase == VoicePhase.CONNECTING || voicePhase == VoicePhase.ROTATING -> palette.primary
        voicePhase == VoicePhase.MUTED -> palette.outline
        else -> palette.outline
    }

    val ringLabel = when {
        isAuthRevoked -> "RE-PAIR"
        voicePhase == VoicePhase.ERROR -> "RETRY"
        voicePhase == VoicePhase.CONNECTING || voicePhase == VoicePhase.ROTATING -> "SYNC"
        voicePhase == VoicePhase.LISTENING && userSpeakingNow -> "SEND"
        voicePhase == VoicePhase.LISTENING -> "LISTENING"
        voicePhase == VoicePhase.THINKING -> "THINK"
        voicePhase == VoicePhase.SPEAKING -> "SPEAK"
        voicePhase == VoicePhase.MUTED -> "MUTED"
        else -> "TAP"
    }

    val ringSemanticDesc = when {
        isAuthRevoked -> "Session revoked, tap to re-pair"
        voicePhase == VoicePhase.IDLE -> "Voice idle, tap to start listening"
        voicePhase == VoicePhase.ERROR -> "Voice error, tap to retry"
        voicePhase == VoicePhase.LISTENING && userSpeakingNow -> "Listening, tap to send utterance now"
        voicePhase == VoicePhase.LISTENING -> "Listening, tap to mute"
        voicePhase == VoicePhase.SPEAKING || voicePhase == VoicePhase.THINKING -> "Hermes active, tap to interrupt"
        voicePhase == VoicePhase.MUTED -> "Microphone muted, tap to unmute"
        else -> "Connecting voice session"
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(diameter)
            .clip(CircleShape)
            .semantics {
                role = Role.Button
                contentDescription = ringSemanticDesc
            }
            .clickable(onClick = onClick)
            .testTag("wear_voice_state_ring"),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokeBase = when {
                reducedMotion && (voicePhase == VoicePhase.LISTENING || voicePhase == VoicePhase.SPEAKING || voicePhase == VoicePhase.THINKING) -> 4.dp.toPx()
                voicePhase == VoicePhase.SPEAKING || (voicePhase == VoicePhase.LISTENING && userSpeakingNow) -> 3.5.dp.toPx()
                voicePhase == VoicePhase.LISTENING || voicePhase == VoicePhase.THINKING -> 3.dp.toPx()
                else -> 2.dp.toPx()
            }

            val center = Offset(size.width / 2f, size.height / 2f)
            val outerRadius = (size.minDimension / 2f) - 2.dp.toPx()
            val breathOffset = if (!reducedMotion && voicePhase == VoicePhase.LISTENING) {
                (breathFraction - 0.5f) * 2.dp.toPx()
            } else {
                0f
            }
            val mainRadius = outerRadius - 7.dp.toPx() + breathOffset

            // 24 radial chronometer ticks
            val activeRms = when (voicePhase) {
                VoicePhase.SPEAKING -> outputRms.coerceIn(0f, 1f)
                VoicePhase.LISTENING -> inputRms.coerceIn(0f, 1f)
                else -> 0f
            }
            val tickCount = 24
            for (i in 0 until tickCount) {
                val angleRad = (i * (360.0 / tickCount) - 90.0) * (PI / 180.0)
                val waveBoost = if (!reducedMotion && activeRms > 0.01f) {
                    val modulation = 0.5f + 0.5f * sin(angleRad * 3.0).toFloat()
                    activeRms * modulation * 4.5.dp.toPx()
                } else {
                    0f
                }
                val tickInner = outerRadius - 4.5.dp.toPx()
                val tickOuter = (outerRadius + waveBoost).coerceAtMost(size.minDimension / 2f)
                val cosA = cos(angleRad).toFloat()
                val sinA = sin(angleRad).toFloat()
                drawLine(
                    color = ringColor.copy(alpha = if (voicePhase == VoicePhase.IDLE) 0.55f else 0.9f),
                    start = Offset(center.x + tickInner * cosA, center.y + tickInner * sinA),
                    end = Offset(center.x + tickOuter * cosA, center.y + tickOuter * sinA),
                    strokeWidth = if (i % 6 == 0) 2.dp.toPx() else 1.25.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }

            val arcTopLeft = Offset(center.x - mainRadius, center.y - mainRadius)
            val arcSize = Size(mainRadius * 2f, mainRadius * 2f)

            when {
                voicePhase == VoicePhase.MUTED -> {
                    drawCircle(
                        color = ringColor,
                        radius = mainRadius,
                        center = center,
                        style = Stroke(
                            width = strokeBase,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f),
                        ),
                    )
                }
                !reducedMotion && (voicePhase == VoicePhase.CONNECTING || voicePhase == VoicePhase.ROTATING) -> {
                    drawCircle(
                        color = palette.outline.copy(alpha = 0.35f),
                        radius = mainRadius,
                        center = center,
                        style = Stroke(width = 1.5.dp.toPx()),
                    )
                    drawArc(
                        color = ringColor,
                        startAngle = orbitAngle,
                        sweepAngle = 95f,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = strokeBase, cap = StrokeCap.Round),
                    )
                }
                !reducedMotion && voicePhase == VoicePhase.THINKING -> {
                    drawCircle(
                        color = palette.outline.copy(alpha = 0.3f),
                        radius = mainRadius,
                        center = center,
                        style = Stroke(width = 1.5.dp.toPx()),
                    )
                    drawArc(
                        color = ringColor,
                        startAngle = orbitAngle,
                        sweepAngle = 80f,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = strokeBase, cap = StrokeCap.Round),
                    )
                    drawArc(
                        color = ringColor,
                        startAngle = (orbitAngle + 180f) % 360f,
                        sweepAngle = 80f,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = strokeBase, cap = StrokeCap.Round),
                    )
                }
                else -> {
                    drawCircle(
                        color = ringColor,
                        radius = mainRadius,
                        center = center,
                        style = Stroke(width = strokeBase),
                    )
                }
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            val centerIcon = when {
                isAuthRevoked || voicePhase == VoicePhase.ERROR -> WearIcons.ErrorOutline
                voicePhase == VoicePhase.MUTED -> WearIcons.MicOff
                else -> WearIcons.Mic
            }
            val iconTint = when {
                isAuthRevoked || voicePhase == VoicePhase.ERROR -> palette.error
                voicePhase == VoicePhase.MUTED -> palette.onSurfaceVariant
                voicePhase == VoicePhase.SPEAKING -> palette.ok
                voicePhase == VoicePhase.THINKING -> palette.thinking
                voicePhase == VoicePhase.LISTENING -> palette.secondary
                else -> palette.onSurface
            }
            Icon(
                imageVector = centerIcon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = ringLabel,
                style = typeScale.wearMicro,
                color = if (voicePhase == VoicePhase.LISTENING && !userSpeakingNow) {
                    palette.secondary
                } else {
                    palette.onSurface
                },
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun LiveCaptionStream(
    uiState: WearUiState,
    maxWidth: Dp,
    onResumeMic: () -> Unit,
) {
    val palette = LocalWearPalette.current
    val typeScale = LocalWearTypography.current
    val vState = uiState.voiceState

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .widthIn(max = maxWidth)
            .semantics {
                liveRegion = LiveRegionMode.Polite
            }
            .testTag("wear_live_caption"),
    ) {
        if (vState.privacyCurtainActive || !uiState.deferredBannerMessage.isNullOrBlank()) {
            val bannerText = uiState.deferredBannerMessage ?: "Secret required on phone/desktop"
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.warnContainer)
                    .border(WearSpacing.hairline, palette.warn, RoundedCornerShape(12.dp))
                    .padding(8.dp),
            ) {
                Text(
                    text = bannerText,
                    style = typeScale.wearBody,
                    color = palette.onSurface,
                    textAlign = TextAlign.Center,
                )
                if (vState.privacyCurtainActive) {
                    WearActionChip(
                        label = "Resume Mic",
                        backgroundColor = palette.surfaceContainer,
                        borderColor = palette.warn,
                        contentColor = palette.onSurface,
                        maxWidth = maxWidth,
                        onClick = onResumeMic,
                        modifier = Modifier.testTag("wear_resume_mic_button"),
                    )
                }
            }
        } else {
            val userText = vState.userCaption.trim()
            val assistantText = vState.assistantCaption.trim()

            if (userText.isNotEmpty() && (vState.userSpeakingNow || assistantText.isEmpty())) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "YOU ",
                        style = typeScale.wearMicro,
                        color = palette.onSurfaceVariant,
                    )
                    Text(
                        text = userText,
                        style = typeScale.wearBody,
                        color = palette.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (assistantText.isNotEmpty()) {
                val barColor = if (vState.phase == VoicePhase.SPEAKING) palette.ok else palette.primary
                Row(
                    verticalAlignment = Alignment.Top,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Box(
                        modifier = Modifier
                            .width(WearSpacing.accentRule)
                            .height(36.dp)
                            .background(barColor),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = assistantText,
                        style = typeScale.wearCaption,
                        color = palette.onSurface,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else if (!vState.errorMessage.isNullOrBlank()) {
                Text(
                    text = vState.errorMessage!!,
                    style = typeScale.wearBody,
                    color = palette.error,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            } else if (userText.isEmpty()) {
                Text(
                    text = if (uiState.isAuthRevoked) {
                        "Host revoked token — tap ring to re-pair"
                    } else {
                        "${uiState.pairedHost?.serverName ?: "Hermes"} · ${uiState.activeProfile.displayLabel}"
                    },
                    style = typeScale.wearMonoLabel,
                    color = if (uiState.isAuthRevoked) palette.error else palette.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun TransportControlsRow(
    isActive: Boolean,
    isMuted: Boolean,
    stopSize: Dp,
    onToggleMute: () -> Unit,
    onStopVoice: () -> Unit,
) {
    val palette = LocalWearPalette.current
    Row(
        horizontalArrangement = Arrangement.spacedBy(WearSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isActive) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(if (isMuted) palette.errorContainer else palette.surfaceContainer)
                    .border(WearSpacing.hairline, palette.outline, CircleShape)
                    .semantics {
                        role = Role.Button
                        contentDescription = if (isMuted) "Unmute microphone" else "Mute microphone"
                    }
                    .clickable(onClick = onToggleMute)
                    .testTag("wear_mute_button"),
            ) {
                Icon(
                    imageVector = if (isMuted) WearIcons.MicOff else WearIcons.Mic,
                    contentDescription = null,
                    tint = if (isMuted) palette.onErrorContainer else palette.onSurface,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                .size(stopSize)
                .clip(CircleShape)
                .background(if (isActive) palette.errorContainer else palette.surfaceContainer)
                .border(
                    WearSpacing.hairline,
                    if (isActive) palette.error else palette.outline,
                    CircleShape,
                )
                .alpha(if (isActive) 1f else 0.72f)
                .semantics {
                    role = Role.Button
                    contentDescription = "Stop voice session"
                }
                .clickable(onClick = onStopVoice)
                .testTag("wear_stop_button"),
        ) {
            Icon(
                imageVector = WearIcons.StopSquare,
                contentDescription = null,
                tint = if (isActive) palette.onErrorContainer else palette.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun TranscriptTurnItem(
    turn: WearTranscriptTurn,
    maxWidth: Dp,
) {
    val palette = LocalWearPalette.current
    val typeScale = LocalWearTypography.current
    when (turn.role) {
        WearTurnRole.USER -> {
            Column(
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier
                    .widthIn(max = maxWidth)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.surfaceContainer)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                Text(
                    text = "YOU",
                    style = typeScale.wearMicro,
                    color = palette.onSurfaceVariant,
                )
                Text(
                    text = turn.text,
                    style = typeScale.wearBody,
                    color = palette.onSurface,
                )
            }
        }

        WearTurnRole.ASSISTANT -> {
            Row(
                modifier = Modifier
                    .widthIn(max = maxWidth)
                    .fillMaxWidth()
                    .background(palette.background)
                    .padding(vertical = 4.dp),
            ) {
                Box(
                    modifier = Modifier
                        .width(WearSpacing.accentRule)
                        .height(28.dp)
                        .background(palette.primary),
                )
                Column(
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.padding(start = 8.dp),
                ) {
                    Text(
                        text = "HERMES",
                        style = typeScale.wearMicro,
                        color = palette.secondary,
                    )
                    Text(
                        text = turn.text,
                        style = typeScale.wearBody,
                        color = palette.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
internal fun WearActionChip(
    label: String,
    backgroundColor: androidx.compose.ui.graphics.Color,
    borderColor: androidx.compose.ui.graphics.Color,
    contentColor: androidx.compose.ui.graphics.Color,
    maxWidth: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val typeScale = LocalWearTypography.current
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .widthIn(min = 112.dp, max = maxWidth)
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(CircleShape)
            .background(backgroundColor)
            .border(WearSpacing.hairline, borderColor, CircleShape)
            .alpha(if (enabled) 1f else 0.45f)
            .semantics {
                role = Role.Button
                contentDescription = label
                if (!enabled) disabled()
            }
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(
            text = label,
            style = typeScale.wearButton,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun UnpairConfirmationOverlay(
    serverName: String,
    ownsDistinctDeviceId: Boolean,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    val palette = LocalWearPalette.current
    val typeScale = LocalWearTypography.current
    val isLargeRound = LocalConfiguration.current.screenWidthDp >= 210
    val rowMaxWidth = if (isLargeRound) 188.dp else 160.dp

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .padding(horizontal = 12.dp, vertical = 20.dp),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Unpair $serverName?",
                style = typeScale.wearTitle,
                color = palette.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 2,
            )
            Text(
                text = if (ownsDistinctDeviceId) {
                    "Revokes watch token & clears Keystore."
                } else {
                    "Clears watch copy without revoking phone."
                },
                style = typeScale.wearBody,
                color = palette.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = rowMaxWidth),
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(WearSpacing.sm),
                modifier = Modifier.widthIn(max = rowMaxWidth),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(CircleShape)
                        .background(palette.surfaceContainer)
                        .border(WearSpacing.hairline, palette.outlineOnContainer, CircleShape)
                        .clickable(onClick = onCancel)
                        .testTag("wear_unpair_cancel_button"),
                ) {
                    Text("Cancel", style = typeScale.wearButton, color = palette.onSurface, maxLines = 1)
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(CircleShape)
                        .background(palette.errorContainer)
                        .border(WearSpacing.hairline, palette.error, CircleShape)
                        .clickable(onClick = onConfirm)
                        .testTag("wear_unpair_confirm_button"),
                ) {
                    Text("Unpair", style = typeScale.wearButton, color = palette.onErrorContainer, maxLines = 1)
                }
            }
        }
    }
}
