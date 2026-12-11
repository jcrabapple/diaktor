package com.hermes.android.wear.ui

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.ExperimentalWearFoundationApi
import androidx.wear.compose.foundation.HierarchicalFocusCoordinator
import androidx.wear.compose.foundation.lazy.AutoCenteringParams
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.foundation.rememberActiveFocusRequester
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults
import androidx.wear.compose.foundation.rotary.rotaryScrollable
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import androidx.wear.compose.material.scrollAway
import com.hermes.android.security.wear.WearHandoffConstants
import com.hermes.android.security.wear.WearHostHintPayload
import com.hermes.android.wear.ui.theme.HermesMono
import com.hermes.android.wear.ui.theme.LocalWearPalette
import com.hermes.android.wear.ui.theme.LocalWearTypography
import com.hermes.android.wear.ui.theme.WearIcons
import com.hermes.android.wear.ui.theme.WearSpacing
import java.util.Locale

/**
 * Wear OS Pairing / Onboarding Screen (`WAVE8_WEAR_SPEC.md` §2.3 `D7`, `docs/creative/DIRECTION-wear.md` §6.3):
 * - State A: Waiting for phone Data Layer handoff (`"On phone: Diaktor → Send to Watch"` + non-secret host hint pill).
 * - State B: Standalone manual pair-code entry pre-populated with `https://hermesapi.snakepit.us`.
 */
@OptIn(ExperimentalWearFoundationApi::class)
@Composable
fun WearPairingScreen(
    hostHint: WearHostHintPayload?,
    isBusy: Boolean,
    errorMessage: String?,
    isTopMost: Boolean,
    onSubmitPair: (hostUrl: String, pairCode: String, spkiSha256: String?, allowInsecureLan: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    startInManualMode: Boolean = false,
) {
    val palette = LocalWearPalette.current
    val typeScale = LocalWearTypography.current
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val isLargeRound = screenWidthDp >= 210
    val horizontalPad = if (isLargeRound) 12.dp else 8.dp
    val fieldMaxWidth = if (isLargeRound) 192.dp else 164.dp
    val chordMaxWidth = if (isLargeRound) 156.dp else 132.dp

    var manualMode by rememberSaveable { mutableStateOf(startInManualMode) }
    var hostUrl by rememberSaveable { mutableStateOf(WearHandoffConstants.PRESET_HOST_URL) }
    var spkiPin by rememberSaveable { mutableStateOf<String?>(null) }
    var pairCode by rememberSaveable { mutableStateOf("") }
    var allowInsecureLan by rememberSaveable { mutableStateOf(false) }

    val cleartextState = remember(hostUrl) { classifyWearPairingUrl(hostUrl) }
    val listState = rememberScalingLazyListState(initialCenterItemIndex = 0)

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            .testTag("wear_pairing_screen"),
        timeText = {
            TimeText(modifier = Modifier.scrollAway(listState))
        },
        positionIndicator = {
            PositionIndicator(scalingLazyListState = listState)
        },
    ) {
        HierarchicalFocusCoordinator(requiresFocus = { isTopMost }) {
            val focusRequester = rememberActiveFocusRequester()
            ScalingLazyColumn(
                state = listState,
                autoCentering = AutoCenteringParams(itemIndex = 0, itemOffset = 0),
                contentPadding = PaddingValues(
                    start = horizontalPad,
                    end = horizontalPad,
                    top = if (isLargeRound) 28.dp else 26.dp,
                    bottom = if (isLargeRound) 24.dp else 22.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(WearSpacing.sm),
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxSize()
                    .rotaryScrollable(
                        behavior = RotaryScrollableDefaults.behavior(scrollableState = listState),
                        focusRequester = focusRequester,
                    ),
            ) {
                if (!manualMode) {
                    // State A: Waiting for Phone Handoff
                    item(key = "handoff_ring") {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.size(64.dp),
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                drawCircle(
                                    color = palette.primary,
                                    style = Stroke(
                                        width = 2.5.dp.toPx(),
                                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f),
                                    ),
                                )
                            }
                            Icon(
                                imageVector = WearIcons.WatchLink,
                                contentDescription = "Waiting for phone handoff",
                                tint = palette.secondary,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }

                    item(key = "handoff_copy") {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "Connect Watch",
                                style = typeScale.wearTitle,
                                color = palette.onSurface,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                text = "On phone: Diaktor → Send to Watch",
                                style = typeScale.wearBody,
                                color = palette.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.widthIn(max = 152.dp),
                            )
                        }
                    }

                    if (hostHint != null) {
                        item(key = "host_hint_pill") {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .widthIn(max = fieldMaxWidth)
                                    .clip(CircleShape)
                                    .background(palette.okContainer)
                                    .border(WearSpacing.hairline, palette.ok, CircleShape)
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                                    .testTag("wear_host_hint_pill"),
                            ) {
                                Text(
                                    text = "Host ready: ${hostHint.serverName}",
                                    style = typeScale.wearMonoLabel,
                                    color = palette.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    item(key = "pair_manually_cta") {
                        WearActionChip(
                            label = "Pair Manually",
                            backgroundColor = palette.surfaceContainer,
                            borderColor = palette.primary,
                            contentColor = palette.onSurface,
                            maxWidth = chordMaxWidth,
                            onClick = {
                                if (hostHint != null && hostUrl == WearHandoffConstants.PRESET_HOST_URL) {
                                    hostUrl = hostHint.primaryUrl
                                    spkiPin = hostHint.spkiSha256
                                    allowInsecureLan = hostHint.allowInsecureLan
                                }
                                manualMode = true
                            },
                            modifier = Modifier.testTag("wear_pair_manually_button"),
                        )
                    }
                } else {
                    // State B: Manual Pair-Code Entry
                    item(key = "manual_header") {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "Manual Pair",
                                style = typeScale.wearTitle,
                                color = palette.onSurface,
                            )
                            Text(
                                text = "Run hermes mobile pair",
                                style = typeScale.wearMonoLabel,
                                color = palette.onSurfaceVariant,
                            )
                        }
                    }

                    item(key = "manual_url_field") {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            BasicTextField(
                                value = hostUrl,
                                onValueChange = {
                                    hostUrl = it
                                    if (!it.equals(hostHint?.primaryUrl, ignoreCase = true)) {
                                        spkiPin = null
                                    }
                                },
                                singleLine = true,
                                textStyle = typeScale.wearMonoBody.copy(color = palette.onSurface),
                                cursorBrush = SolidColor(palette.primary),
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Uri,
                                    autoCorrectEnabled = false,
                                    imeAction = ImeAction.Next,
                                ),
                                modifier = Modifier
                                    .widthIn(max = fieldMaxWidth)
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clip(RoundedCornerShape(WearSpacing.cardRadius))
                                    .background(palette.surfaceContainer)
                                    .border(
                                        WearSpacing.hairline,
                                        palette.outlineOnContainer,
                                        RoundedCornerShape(WearSpacing.cardRadius),
                                    )
                                    .padding(horizontal = 10.dp, vertical = 12.dp)
                                    .testTag("wear_pair_url_input"),
                                decorationBox = { innerTextField ->
                                    Box(contentAlignment = Alignment.CenterStart) {
                                        if (hostUrl.isEmpty()) {
                                            Text(
                                                text = WearHandoffConstants.PRESET_HOST_URL,
                                                style = typeScale.wearMonoBody,
                                                color = palette.onSurfaceVariant,
                                            )
                                        }
                                        innerTextField()
                                    }
                                },
                            )

                            if (hostUrl.trim() != WearHandoffConstants.PRESET_HOST_URL) {
                                WearActionChip(
                                    label = "Use snakepit.us",
                                    backgroundColor = palette.surfaceContainerLow,
                                    borderColor = palette.outline,
                                    contentColor = palette.secondary,
                                    maxWidth = chordMaxWidth,
                                    onClick = {
                                        hostUrl = WearHandoffConstants.PRESET_HOST_URL
                                        spkiPin = null
                                        allowInsecureLan = false
                                    },
                                    modifier = Modifier.testTag("wear_pair_preset_reset_button"),
                                )
                            }
                        }
                    }

                    item(key = "manual_code_field") {
                        BasicTextField(
                            value = pairCode,
                            onValueChange = { pairCode = it.uppercase(Locale.US) },
                            singleLine = true,
                            textStyle = typeScale.wearMonoBody.copy(
                                fontFamily = HermesMono,
                                fontSize = 15.sp,
                                letterSpacing = 1.2.sp,
                                color = palette.onSurface,
                                textAlign = TextAlign.Center,
                            ),
                            cursorBrush = SolidColor(palette.primary),
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Characters,
                                keyboardType = KeyboardType.Ascii,
                                autoCorrectEnabled = false,
                                imeAction = ImeAction.Done,
                            ),
                            modifier = Modifier
                                .widthIn(max = fieldMaxWidth)
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .clip(RoundedCornerShape(WearSpacing.cardRadius))
                                .background(palette.surfaceContainer)
                                .border(
                                    WearSpacing.hairline,
                                    palette.outlineOnContainer,
                                    RoundedCornerShape(WearSpacing.cardRadius),
                                )
                                .padding(horizontal = 10.dp, vertical = 12.dp)
                                .testTag("wear_pair_code_input"),
                            decorationBox = { innerTextField ->
                                Box(contentAlignment = Alignment.Center) {
                                    if (pairCode.isEmpty()) {
                                        Text(
                                            text = "ABCD-EFGH",
                                            style = typeScale.wearMonoBody.copy(
                                                fontSize = 15.sp,
                                                letterSpacing = 1.2.sp,
                                            ),
                                            color = palette.onSurfaceVariant,
                                        )
                                    }
                                    innerTextField()
                                }
                            },
                        )
                    }

                    if (cleartextState == WearCleartextState.PRIVATE_LAN_HTTP_ALLOWED_WITH_OPT_IN) {
                        item(key = "manual_lan_toggle") {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier
                                    .widthIn(max = fieldMaxWidth)
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clip(CircleShape)
                                    .background(if (allowInsecureLan) palette.surfaceContainerHigh else palette.surfaceContainer)
                                    .border(
                                        WearSpacing.hairline,
                                        if (allowInsecureLan) palette.primary else palette.outlineOnContainer,
                                        CircleShape,
                                    )
                                    .semantics {
                                        role = Role.Switch
                                        contentDescription = "Allow local HTTP"
                                    }
                                    .clickable { allowInsecureLan = !allowInsecureLan }
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                                    .testTag("wear_pair_allow_lan_toggle"),
                            ) {
                                Text(
                                    text = "Allow local HTTP",
                                    style = typeScale.wearButton,
                                    color = palette.onSurface,
                                    maxLines = 1,
                                )
                                Text(
                                    text = if (allowInsecureLan) "ON" else "OFF",
                                    style = typeScale.wearMonoLabel,
                                    color = if (allowInsecureLan) palette.secondary else palette.onSurfaceVariant,
                                )
                            }
                        }
                    } else if (cleartextState == WearCleartextState.PUBLIC_HTTP_BLOCKED) {
                        item(key = "manual_public_http_error") {
                            Text(
                                text = "Use https:// for public hosts",
                                style = typeScale.wearBody,
                                color = palette.error,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .widthIn(max = fieldMaxWidth)
                                    .testTag("wear_pair_public_http_error"),
                            )
                        }
                    }

                    if (!errorMessage.isNullOrBlank()) {
                        item(key = "manual_error_banner") {
                            val isRateLimit = errorMessage.startsWith("Retry in", ignoreCase = true)
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .widthIn(max = fieldMaxWidth)
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isRateLimit) palette.warnContainer else palette.errorContainer)
                                    .border(
                                        WearSpacing.hairline,
                                        if (isRateLimit) palette.warn else palette.error,
                                        RoundedCornerShape(12.dp),
                                    )
                                    .padding(8.dp)
                                    .testTag("wear_pair_error_banner"),
                            ) {
                                Text(
                                    text = errorMessage,
                                    style = typeScale.wearBody,
                                    color = if (isRateLimit) palette.onSurface else palette.onErrorContainer,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }

                    item(key = "manual_submit") {
                        val canSubmit = !isBusy &&
                            hostUrl.isNotBlank() &&
                            pairCode.isNotBlank() &&
                            cleartextState != WearCleartextState.PUBLIC_HTTP_BLOCKED &&
                            (cleartextState != WearCleartextState.PRIVATE_LAN_HTTP_ALLOWED_WITH_OPT_IN || allowInsecureLan)

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .widthIn(min = 120.dp, max = chordMaxWidth)
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .clip(CircleShape)
                                .background(if (canSubmit || isBusy) palette.primary else palette.surfaceContainer)
                                .border(
                                    WearSpacing.hairline,
                                    if (canSubmit || isBusy) palette.primary else palette.outline,
                                    CircleShape,
                                )
                                .semantics {
                                    role = Role.Button
                                    contentDescription = "Pair Watch"
                                }
                                .clickable(enabled = canSubmit) {
                                    onSubmitPair(
                                        hostUrl.trim(),
                                        pairCode.trim(),
                                        spkiPin,
                                        cleartextState == WearCleartextState.PRIVATE_LAN_HTTP_ALLOWED_WITH_OPT_IN && allowInsecureLan,
                                    )
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                .testTag("wear_pair_submit_button"),
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(
                                    indicatorColor = palette.onPrimary,
                                    trackColor = palette.onPrimary.copy(alpha = 0.25f),
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                            }
                            Text(
                                text = "Pair Watch",
                                style = typeScale.wearButton.copy(fontWeight = FontWeight.SemiBold),
                                color = if (canSubmit || isBusy) palette.onPrimary else palette.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }

                    item(key = "manual_back_to_handoff") {
                        WearActionChip(
                            label = "Phone Handoff",
                            backgroundColor = palette.surfaceContainerLow,
                            borderColor = palette.outline,
                            contentColor = palette.onSurfaceVariant,
                            maxWidth = chordMaxWidth,
                            onClick = { manualMode = false },
                        )
                    }
                }
            }
        }
    }
}
