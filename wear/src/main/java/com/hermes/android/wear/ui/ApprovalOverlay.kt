package com.hermes.android.wear.ui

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.ExperimentalWearFoundationApi
import androidx.wear.compose.foundation.HierarchicalFocusCoordinator
import androidx.wear.compose.foundation.lazy.AutoCenteringParams
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.foundation.rememberActiveFocusRequester
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults
import androidx.wear.compose.foundation.rotary.rotaryScrollable
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import androidx.wear.compose.material.scrollAway
import com.hermes.android.wear.data.StagedOverwritePrompt
import com.hermes.android.wear.ui.theme.LocalWearPalette
import com.hermes.android.wear.ui.theme.LocalWearTypography
import com.hermes.android.wear.ui.theme.WearIcons
import com.hermes.android.wear.ui.theme.WearSpacing
import com.hermes.android.wear.voice.WearPendingApproval

/**
 * Full-screen modal Server Approval Overlay (`WAVE8_WEAR_SPEC.md` §5.2 `D13`, `docs/creative/DIRECTION-wear.md` §6.2).
 *
 * Settles `"once"` / `"allow_once"` (Allow) or `"deny"` (Deny) — never `"always"`.
 */
@OptIn(ExperimentalWearFoundationApi::class)
@Composable
fun ApprovalOverlay(
    approval: WearPendingApproval,
    showSpokenHint: Boolean,
    onAllow: () -> Unit,
    onDeny: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalWearPalette.current
    val typeScale = LocalWearTypography.current
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val isLargeRound = screenWidthDp >= 210
    val horizontalPad = if (isLargeRound) 12.dp else 8.dp
    val buttonRowMaxWidth = if (isLargeRound) 196.dp else 168.dp
    val commandMaxWidth = if (isLargeRound) 196.dp else 168.dp

    val listState = rememberScalingLazyListState(initialCenterItemIndex = 0)

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            .testTag("wear_approval_overlay"),
        timeText = {
            TimeText(modifier = Modifier.scrollAway(listState))
        },
        positionIndicator = {
            PositionIndicator(scalingLazyListState = listState)
        },
    ) {
        HierarchicalFocusCoordinator(requiresFocus = { true }) {
            val focusRequester = rememberActiveFocusRequester()
            ScalingLazyColumn(
                state = listState,
                autoCentering = AutoCenteringParams(itemIndex = 0, itemOffset = 0),
                contentPadding = PaddingValues(
                    start = horizontalPad,
                    end = horizontalPad,
                    top = if (isLargeRound) 26.dp else 24.dp,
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
                item(key = "approval_header") {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        // 3dp amber interlock rule
                        Box(
                            modifier = Modifier
                                .width(56.dp)
                                .height(3.dp)
                                .clip(CircleShape)
                                .background(palette.warn),
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = WearIcons.Shield,
                                contentDescription = null,
                                tint = palette.warn,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "APPROVE",
                                style = typeScale.wearMonoLabel,
                                color = palette.warn,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(palette.warnContainer)
                                .border(WearSpacing.hairline, palette.warn, CircleShape)
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = approval.toolName,
                                style = typeScale.wearMonoLabel,
                                color = palette.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                item(key = "approval_command_box") {
                    Box(
                        modifier = Modifier
                            .widthIn(max = commandMaxWidth)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(WearSpacing.cardRadius))
                            .background(palette.surfaceContainer)
                            .border(
                                WearSpacing.hairline,
                                palette.outlineOnContainer,
                                RoundedCornerShape(WearSpacing.cardRadius),
                            )
                            .padding(10.dp),
                    ) {
                        Text(
                            text = approval.commandOrSummary,
                            style = typeScale.wearMonoBody,
                            color = palette.onSurface,
                        )
                    }
                }

                item(key = "approval_actions") {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(WearSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .widthIn(max = buttonRowMaxWidth)
                            .fillMaxWidth(),
                    ) {
                        // Deny (`wear_approval_no_button`)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .clip(CircleShape)
                                .background(palette.errorContainer)
                                .border(WearSpacing.hairline, palette.error, CircleShape)
                                .semantics {
                                    role = Role.Button
                                    contentDescription = "Deny tool request"
                                }
                                .clickable(onClick = onDeny)
                                .padding(horizontal = 6.dp)
                                .testTag("wear_approval_no_button"),
                        ) {
                            Icon(
                                imageVector = WearIcons.Close,
                                contentDescription = null,
                                tint = palette.onErrorContainer,
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = "Deny",
                                style = typeScale.wearButton,
                                color = palette.onErrorContainer,
                                maxLines = 1,
                            )
                        }

                        // Allow (`wear_approval_yes_button`) -> settles "once", never "always"
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .clip(CircleShape)
                                .background(palette.ok)
                                .semantics {
                                    role = Role.Button
                                    contentDescription = "Allow tool request once"
                                }
                                .clickable(onClick = onAllow)
                                .padding(horizontal = 6.dp)
                                .testTag("wear_approval_yes_button"),
                        ) {
                            Icon(
                                imageVector = WearIcons.Check,
                                contentDescription = null,
                                tint = palette.onOk,
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = "Allow",
                                style = typeScale.wearButton.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.onOk,
                                maxLines = 1,
                            )
                        }
                    }
                }

                if (showSpokenHint) {
                    item(key = "approval_spoken_hint") {
                        Text(
                            text = "Say \"Allow once\" or \"Deny\"",
                            style = typeScale.wearMicro,
                            color = palette.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Overwrite consent modal when an already-paired watch receives a new phone Data Layer handoff
 * (`WAVE8_WEAR_SPEC.md` §2.2.5.4 `D6.5`, `docs/creative/DIRECTION-wear.md` §6.2).
 */
@Composable
fun HostOverwriteConsentOverlay(
    prompt: StagedOverwritePrompt,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalWearPalette.current
    val typeScale = LocalWearTypography.current
    val isLargeRound = LocalConfiguration.current.screenWidthDp >= 210
    val rowMaxWidth = if (isLargeRound) 192.dp else 164.dp

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            .padding(horizontal = 12.dp, vertical = 20.dp)
            .testTag("wear_overwrite_consent_overlay"),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "REPLACE HOST?",
                style = typeScale.wearMonoLabel,
                color = palette.primary,
            )
            Text(
                text = "Switch from ${prompt.existingServerName} to ${prompt.incomingServerName}?",
                style = typeScale.wearBody,
                color = palette.onSurface,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = rowMaxWidth),
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(WearSpacing.sm),
                modifier = Modifier
                    .widthIn(max = rowMaxWidth)
                    .fillMaxWidth(),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(CircleShape)
                        .background(palette.errorContainer)
                        .border(WearSpacing.hairline, palette.error, CircleShape)
                        .clickable(onClick = onDecline)
                        .testTag("wear_overwrite_decline_button"),
                ) {
                    Text("Keep", style = typeScale.wearButton, color = palette.onErrorContainer, maxLines = 1)
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(CircleShape)
                        .background(palette.primary)
                        .clickable(onClick = onAccept)
                        .testTag("wear_overwrite_accept_button"),
                ) {
                    Text(
                        text = "Replace",
                        style = typeScale.wearButton.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.onPrimary,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
