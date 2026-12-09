package com.hermes.android.ui.shell

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.CallSplit
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hermes.android.data.repository.ThinkingVerbosity
import com.hermes.android.data.repository.ToolCallLayout
import com.hermes.android.data.repository.ToolCallVerbosity
import com.hermes.android.database.entity.TimelineItemEntity
import com.hermes.android.protocol.client.DownloadedHostFile
import com.hermes.android.protocol.ws.ConnectionState
import com.hermes.android.ui.chat.AgentReactionBadgesRow
import com.hermes.android.ui.chat.HostMediaAttachmentStrip
import com.hermes.android.ui.chat.HostMediaExtractor
import com.hermes.android.ui.chat.MarkdownContent
import com.hermes.android.ui.chat.MessageQuickReactionBar
import com.hermes.android.ui.chat.splitInlineThinking
import com.hermes.android.ui.state.GoneSessionRescue
import com.hermes.android.ui.state.QuickReactionPreset
import com.hermes.android.ui.components.DiaktorHaptics
import com.hermes.android.ui.components.DitheredDiaktorLogo
import com.hermes.android.ui.components.ExpressiveBottomSheet
import com.hermes.android.ui.components.LocalDiaktorHapticsEnabled
import com.hermes.android.ui.theme.HermesMono
import com.hermes.android.ui.theme.LocalFlatNoGlow
import com.hermes.android.ui.theme.LocalHermesBranding
import com.hermes.android.ui.theme.LocalHermesColors
import com.hermes.android.ui.theme.LocalReadingPreferences
import com.hermes.android.ui.theme.LocalReducedMotion
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun ConnectionStatusStrip(
    connectionState: ConnectionState,
    serverName: String,
    hasPairedHost: Boolean = true,
    suppressInitialConnectBanner: Boolean = false,
    onRetry: () -> Unit,
    onOpenPairing: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val hermesColors = LocalHermesColors.current
    val cs = MaterialTheme.colorScheme

    if (
        suppressInitialConnectBanner &&
        connectionState !is ConnectionState.AuthRevoked &&
        !(connectionState is ConnectionState.Reconnecting && connectionState.attempt >= 2)
    ) {
        return
    }

    if (!hasPairedHost && connectionState is ConnectionState.Disconnected && onOpenPairing != null) {
        Surface(
            color = cs.primaryContainer,
            modifier = modifier
                .fillMaxWidth()
                .testTag("connection_unpaired_banner"),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "No Hermes host paired yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onPrimaryContainer,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = onOpenPairing,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("banner_pair_host_button"),
                ) {
                    Text("Pair Host", color = cs.onPrimaryContainer)
                }
            }
        }
        return
    }

    when (connectionState) {
        is ConnectionState.Connected -> Unit
        is ConnectionState.Connecting,
        is ConnectionState.ProbingEndpoints -> {
            Surface(
                color = cs.surfaceContainerHigh,
                modifier = modifier
                    .fillMaxWidth()
                    .testTag("connection_connecting_banner"),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 36.dp)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = cs.primary,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = "Connecting to ${serverName.ifBlank { "Hermes" }}…",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        is ConnectionState.Reconnecting -> {
            Surface(
                color = hermesColors.warnContainer,
                modifier = modifier
                    .fillMaxWidth()
                    .testTag("connection_reconnecting_banner"),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Reconnecting to ${serverName.ifBlank { "Hermes" }}… (attempt ${connectionState.attempt})",
                        style = MaterialTheme.typography.bodySmall,
                        color = hermesColors.onWarnContainer,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = onRetry,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("Retry", color = hermesColors.onWarnContainer)
                    }
                }
            }
        }
        is ConnectionState.Disconnected,
        is ConnectionState.AuthRevoked -> {
            Surface(
                color = cs.errorContainer,
                modifier = modifier
                    .fillMaxWidth()
                    .testTag("connection_offline_banner"),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = if (connectionState is ConnectionState.AuthRevoked) {
                            "Device revoked. Re-pair host to resume."
                        } else {
                            "Offline: showing cached history. Sends wait for connection."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onErrorContainer,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = if (connectionState is ConnectionState.AuthRevoked && onOpenPairing != null) {
                            onOpenPairing
                        } else {
                            onRetry
                        },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            text = if (connectionState is ConnectionState.AuthRevoked) "Re-Pair" else "Retry",
                            color = cs.onErrorContainer,
                        )
                    }
                }
            }
        }
        else -> Unit
    }
}

private sealed interface GroupedTimelineRow {
    val key: String

    data class SingleItem(val item: TimelineItemEntity) : GroupedTimelineRow {
        override val key: String get() = item.itemId
    }

    data class ToolBurst(
        override val key: String,
        val tools: List<TimelineItemEntity>,
    ) : GroupedTimelineRow
}

private fun groupTimelineItems(
    items: List<TimelineItemEntity>,
    thinkingVerbosity: ThinkingVerbosity = ThinkingVerbosity.SUMMARY,
    toolCallVerbosity: ToolCallVerbosity = ToolCallVerbosity.COMPACT,
    toolCallLayout: ToolCallLayout = ToolCallLayout.COLLAPSED_GROUP,
    agentScreenOwnerIds: Set<String> = emptySet(),
    agentScreenMergedUpdateIds: Set<String> = emptySet(),
): List<GroupedTimelineRow> {
    val visible = items.filter { item ->
        if (item.itemId in agentScreenMergedUpdateIds) return@filter false
        if (item.itemId in agentScreenOwnerIds) return@filter true
        val isTool = item.itemKind == "tool_call" || item.role == "tool"
        val isReasoning = item.itemKind == "reasoning"
        when {
            isTool && toolCallVerbosity == ToolCallVerbosity.OFF -> false
            isReasoning && thinkingVerbosity == ThinkingVerbosity.OFF -> false
            else -> true
        }
    }
    val result = mutableListOf<GroupedTimelineRow>()
    var i = 0
    while (i < visible.size) {
        val item = visible[i]
        val isAgentScreenOwner = item.itemId in agentScreenOwnerIds
        val isTool = !isAgentScreenOwner && (item.itemKind == "tool_call" || item.role == "tool")
        if (isTool && toolCallLayout == ToolCallLayout.COLLAPSED_GROUP) {
            val burst = mutableListOf<TimelineItemEntity>()
            while (i < visible.size) {
                val cur = visible[i]
                val curIsScreen = cur.itemId in agentScreenOwnerIds
                if (!curIsScreen && (cur.itemKind == "tool_call" || cur.role == "tool")) {
                    burst.add(cur)
                    i++
                } else {
                    break
                }
            }
            result.add(GroupedTimelineRow.ToolBurst(key = "tools:${burst.first().itemId}", tools = burst))
        } else {
            result.add(GroupedTimelineRow.SingleItem(item))
            i++
        }
    }
    return result
}

/**
 * Bubble-less Instrument Deck timeline (`docs/DESIGN.md` §2) elevated with Track A polish:
 * - Rich Markdown prose + syntax-highlighted code cards + 1-tap Copy on BOTH user & agent messages
 * - Native inline partial text selection + dedicated Select Text sheet for long replies
 * - Configurable Thinking verbosity (`Off` / `Summary` / `Full`), Tool verbosity (`Off` / `Compact` / `Detailed`),
 *   and Tool layout (`Collapsed` burst pill vs. `Individual lines`)
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun InstrumentDeckTimeline(
    items: List<TimelineItemEntity>,
    activeModel: String,
    activeProfile: String,
    horizontalPadding: Dp,
    onStarterPrompt: (String) -> Unit,
    onStartVoice: () -> Unit,
    onCopyText: (String) -> Unit = {},
    onReadAloud: ((String) -> Unit)? = null,
    onBranchMessage: ((TimelineItemEntity) -> Unit)? = null,
    onEditSentMessage: ((item: TimelineItemEntity, editedText: String) -> Unit)? = null,
    onRegenerateMessage: ((TimelineItemEntity) -> Unit)? = null,
    outboundStatusBySubmissionId: Map<String, String> = emptyMap(),
    onCheckUndelivered: ((TimelineItemEntity) -> Unit)? = null,
    onResendUndelivered: ((TimelineItemEntity) -> Unit)? = null,
    onEditUndelivered: ((TimelineItemEntity) -> Unit)? = null,
    thinkingVerbosity: ThinkingVerbosity = ThinkingVerbosity.SUMMARY,
    toolCallVerbosity: ToolCallVerbosity = ToolCallVerbosity.COMPACT,
    toolCallLayout: ToolCallLayout = ToolCallLayout.COLLAPSED_GROUP,
    toolCallsExpandedByDefault: Boolean = false,
    searchQuery: String = "",
    activeSearchItemId: String? = null,
    activeSearchScrollToken: Int = 0,
    isHistoryLoading: Boolean = false,
    unreadDividerItemId: String? = null,
    onAddPassageComment: ((quote: String, sourceLabel: String, note: String) -> Unit)? = null,
    onExplainPassage: ((quote: String) -> Unit)? = null,
    onAskAsidePassage: ((quote: String, question: String) -> Unit)? = null,
    reactionsByMessageId: Map<String, List<String>> = emptyMap(),
    userReactionsByMessageId: Map<String, Set<String>> = emptyMap(),
    onReactMessage: ((messageId: String, preset: QuickReactionPreset) -> Unit)? = null,
    onDownloadHostMedia: (suspend (String) -> Result<DownloadedHostFile>)? = null,
    interactiveCardsEnabled: Boolean = true,
    answeredAgentScreenCallIds: Set<String> = emptySet(),
    gatewayPluginCards: List<com.hermes.android.protocol.model.GatewayPluginCardRequest> = emptyList(),
    onAgentScreenAction: ((toolCallId: String, surfaceId: String, payload: kotlinx.serialization.json.JsonObject, gatewayRequestId: String?) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val branding = LocalHermesBranding.current
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current
    var inspectedTool by remember { mutableStateOf<TimelineItemEntity?>(null) }
    var selectTextSheetState by remember { mutableStateOf<Pair<String, String>?>(null) }
    var editingSentItem by remember { mutableStateOf<TimelineItemEntity?>(null) }
    var editingSentDraft by remember { mutableStateOf("") }
    var pendingRegenerateItem by remember { mutableStateOf<TimelineItemEntity?>(null) }
    val visibleItems = remember(items) {
        items.filterIndexed { idx, item ->
            !com.hermes.android.protocol.model.SmartStartSeedBuilder.isHiddenSeedContent(
                displayKind = item.displayKind,
                content = item.content,
                role = item.role,
                isFirstMessage = idx == 0,
            )
        }
    }

    if (visibleItems.isEmpty()) {
        if (isHistoryLoading) {
            TimelineLoadingSkeleton(
                horizontalPadding = horizontalPadding,
                modifier = modifier,
            )
            return
        }
        val flatNoGlow = LocalFlatNoGlow.current
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(horizontal = horizontalPadding),
            contentAlignment = Alignment.Center,
        ) {
            // Subtle atmospheric radial glow behind the Hermes wing emblem (respects Flat / No-Glow mode)
            if (!flatNoGlow) {
                Box(
                    modifier = Modifier
                        .size(260.dp)
                        .background(
                            Brush.radialGradient(
                                colors = listOf(
                                    cs.primary.copy(alpha = 0.14f),
                                    cs.tertiary.copy(alpha = 0.05f),
                                    Color.Transparent,
                                ),
                            ),
                        ),
                )
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.widthIn(max = 520.dp),
            ) {
                DitheredDiaktorLogo(
                    size = 88.dp,
                )
                Text(
                    text = "Diaktor",
                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = cs.onBackground,
                )
                Text(
                    text = if (activeProfile.isNotBlank()) "Hermes · $activeProfile" else "Hermes",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
                Surface(
                    color = cs.surfaceContainer,
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, cs.outlineVariant),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(cs.primary),
                        )
                        Text(
                            text = activeModel,
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StarterChip("/skills") { onStarterPrompt("/skills") }
                    StarterChip("Status check") { onStarterPrompt("Give me a quick status check.") }
                    StarterChip("Start Voice") { onStartVoice() }
                }
            }
        }
        return
    }

    val toolItems = remember(visibleItems) {
        visibleItems.filter { it.itemKind == "tool_call" || it.role == "tool" }
    }
    val agentScreens = remember(toolItems, answeredAgentScreenCallIds, interactiveCardsEnabled) {
        if (interactiveCardsEnabled) {
            com.hermes.android.ui.chat.collectTimelineAgentScreens(toolItems, answeredAgentScreenCallIds)
        } else {
            emptyMap()
        }
    }
    val agentScreenMergedUpdateIds = remember(toolItems, agentScreens, interactiveCardsEnabled) {
        if (!interactiveCardsEnabled || agentScreens.isEmpty()) {
            emptySet()
        } else {
            toolItems.mapNotNull { item ->
                if (item.itemId in agentScreens) return@mapNotNull null
                val screen = com.hermes.android.protocol.model.AgentScreen.fromArgsJson(item.toolName, item.toolArgsJson)
                if (screen != null && screen.layoutProblem == null) item.itemId else null
            }.toSet()
        }
    }
    val grouped = remember(visibleItems, thinkingVerbosity, toolCallVerbosity, toolCallLayout, agentScreens, agentScreenMergedUpdateIds) {
        groupTimelineItems(
            items = visibleItems,
            thinkingVerbosity = thinkingVerbosity,
            toolCallVerbosity = toolCallVerbosity,
            toolCallLayout = toolCallLayout,
            agentScreenOwnerIds = agentScreens.keys,
            agentScreenMergedUpdateIds = agentScreenMergedUpdateIds,
        )
    }
    val listState = rememberLazyListState()
    val scrollScope = rememberCoroutineScope()
    val timelineView = LocalView.current
    val timelineHapticsEnabled = LocalDiaktorHapticsEnabled.current

    val density = LocalDensity.current
    val nearBottomThresholdPx = remember(density) { with(density) { 48.dp.roundToPx() } }

    // Smart auto-scroll follow controller: never fights the user's thumb when scrolling up,
    // stays pinned to live streaming growth at the bottom, and shows a floating Jump / "New reply" pill.
    var pinnedToBottom by remember { mutableStateOf(true) }
    var hasUnreadReplyBelow by remember { mutableStateOf(false) }
    var lastSeenAssistantId by remember { mutableStateOf<String?>(null) }
    var lastSeenAssistantChars by remember { mutableIntStateOf(0) }

    val isNearBottom by remember(grouped.size, nearBottomThresholdPx) {
        derivedStateOf {
            if (grouped.isEmpty()) return@derivedStateOf true
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull() ?: return@derivedStateOf true
            val atLastItem = lastVisible.index >= grouped.lastIndex
            val hiddenBelowPx = (lastVisible.offset + lastVisible.size) - info.viewportEndOffset
            atLastItem && hiddenBelowPx <= nearBottomThresholdPx
        }
    }

    LaunchedEffect(listState.isScrollInProgress, isNearBottom) {
        if (listState.isScrollInProgress && !isNearBottom) {
            pinnedToBottom = false
        } else if (isNearBottom) {
            pinnedToBottom = true
            hasUnreadReplyBelow = false
        }
    }

    val lastUserId = remember(items) {
        items.lastOrNull { it.role == "user" }?.itemId
    }
    var seenUserId by remember { mutableStateOf(lastUserId) }
    val lastAssistantChars = remember(items) {
        val lastAssistant = items.lastOrNull { it.role == "assistant" && it.itemKind != "reasoning" }
        lastAssistant?.content?.trim()?.length ?: 0
    }
    val lastAssistantId = remember(items) {
        items.lastOrNull { it.role == "assistant" && it.itemKind != "reasoning" }?.itemId
    }

    LaunchedEffect(grouped.size, lastUserId, lastAssistantId, lastAssistantChars) {
        if (grouped.isEmpty()) {
            lastSeenAssistantId = null
            lastSeenAssistantChars = 0
            hasUnreadReplyBelow = false
            return@LaunchedEffect
        }
        val userSentNewMessage = lastUserId != null && lastUserId != seenUserId
        if (userSentNewMessage) {
            seenUserId = lastUserId
            pinnedToBottom = true
            hasUnreadReplyBelow = false
        }
        val assistantGrew = when {
            lastAssistantId == null || lastAssistantChars <= 0 -> false
            lastSeenAssistantId == null -> false
            lastAssistantId != lastSeenAssistantId -> true
            else -> lastAssistantChars > lastSeenAssistantChars
        }
        if (pinnedToBottom) {
            lastSeenAssistantId = lastAssistantId
            lastSeenAssistantChars = lastAssistantChars
            hasUnreadReplyBelow = false
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()
            val atLastItem = lastVisible != null && lastVisible.index >= grouped.lastIndex
            if (atLastItem && !userSentNewMessage) {
                val hiddenBelowPx = (lastVisible!!.offset + lastVisible.size) - info.viewportEndOffset
                if (hiddenBelowPx > 0) {
                    listState.scrollBy(hiddenBelowPx.toFloat())
                }
            } else {
                listState.scrollToItem(grouped.lastIndex, Int.MAX_VALUE)
            }
        } else if (assistantGrew) {
            hasUnreadReplyBelow = true
        }
    }

    // Open-at-unread: when entering an unread chat, jump directly to the first unread message
    // with the "New messages" divider visible instead of skipping past it to the bottom.
    var jumpedToUnread by remember(unreadDividerItemId) { mutableStateOf(false) }
    val unreadRowIndex = remember(grouped, unreadDividerItemId) {
        val targetId = unreadDividerItemId ?: return@remember -1
        grouped.indexOfFirst { row ->
            when (row) {
                is GroupedTimelineRow.SingleItem -> row.item.itemId == targetId
                is GroupedTimelineRow.ToolBurst -> row.tools.any { it.itemId == targetId }
            }
        }
    }
    LaunchedEffect(unreadRowIndex) {
        if (unreadRowIndex >= 0 && !jumpedToUnread) {
            jumpedToUnread = true
            pinnedToBottom = false
            listState.scrollToItem(unreadRowIndex)
        }
    }

    // In-chat search match jump: scroll smoothly to the grouped row holding the active search hit.
    LaunchedEffect(activeSearchItemId, activeSearchScrollToken, grouped.size) {
        val targetId = activeSearchItemId ?: return@LaunchedEffect
        val idx = grouped.indexOfFirst { row ->
            when (row) {
                is GroupedTimelineRow.SingleItem -> row.item.itemId == targetId
                is GroupedTimelineRow.ToolBurst -> row.tools.any { it.itemId == targetId }
            }
        }
        if (idx >= 0) {
            pinnedToBottom = false
            listState.animateScrollToItem(idx)
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .testTag("timeline_list"),
            contentPadding = PaddingValues(
                start = horizontalPadding,
                end = horizontalPadding,
                top = 18.dp,
                bottom = 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            items(
                items = grouped,
                key = { it.key },
                contentType = { row ->
                    when (row) {
                        is GroupedTimelineRow.ToolBurst -> "tool_burst"
                        is GroupedTimelineRow.SingleItem -> {
                            val item = row.item
                            when {
                                item.itemKind == "tool_call" || item.role == "tool" -> "tool_call"
                                item.itemKind == "reasoning" -> "reasoning"
                                item.role == "user" -> "user"
                                else -> "assistant"
                            }
                        }
                    }
                },
            ) { row ->
                val showUnreadDivider = unreadDividerItemId != null && when (row) {
                    is GroupedTimelineRow.SingleItem -> row.item.itemId == unreadDividerItemId
                    is GroupedTimelineRow.ToolBurst -> row.tools.any { it.itemId == unreadDividerItemId }
                }
                if (showUnreadDivider) {
                    UnreadWatermarkDivider()
                    Spacer(Modifier.height(10.dp))
                }
                when (row) {
                    is GroupedTimelineRow.ToolBurst -> {
                        GroupedToolBurstPill(
                            tools = row.tools,
                            toolPrefix = branding.toolPrefix,
                            detailed = toolCallVerbosity == ToolCallVerbosity.DETAILED,
                            defaultExpanded = toolCallsExpandedByDefault,
                            accentColor = hermesColors.toolAccent,
                            okColor = hermesColors.ok,
                            onInspectTool = { inspectedTool = it },
                        )
                    }
                    is GroupedTimelineRow.SingleItem -> {
                        val item = row.item
                        val screenView = agentScreens[item.itemId]
                        when {
                            screenView != null -> {
                                com.hermes.android.ui.chat.AgentScreenCard(
                                    cardKey = screenView.ownerItem.itemId,
                                    screen = screenView.screen,
                                    allowsInput = screenView.allowsInput && onAgentScreenAction != null,
                                    isGatewayPluginCard = false,
                                    askedEarlier = screenView.askedEarlier,
                                    isRunning = screenView.latestItem.status == "streaming",
                                    onAction = { surfaceId, payload ->
                                        onAgentScreenAction?.invoke(
                                            screenView.latestItem.toolCallId ?: screenView.latestItem.itemId,
                                            surfaceId,
                                            payload,
                                            null,
                                        )
                                    },
                                )
                            }
                            item.itemKind == "tool_call" || item.role == "tool" -> {
                                ToolTelemetryRow(
                                    toolPrefix = branding.toolPrefix,
                                    toolName = item.toolName ?: "tool",
                                    summary = item.toolResultSummary ?: item.content,
                                    argsPreview = item.toolArgsJson,
                                    detailed = toolCallVerbosity == ToolCallVerbosity.DETAILED || toolCallsExpandedByDefault,
                                    isRunning = item.status == "streaming",
                                    accentColor = hermesColors.toolAccent,
                                    okColor = hermesColors.ok,
                                    onClick = { inspectedTool = item },
                                )
                            }
                            item.itemKind == "reasoning" -> {
                                CollapsibleReasoningPill(
                                    reasoningText = item.content,
                                    isStreaming = item.status == "streaming",
                                    defaultExpanded = thinkingVerbosity == ThinkingVerbosity.FULL,
                                )
                            }
                            item.role == "user" -> {
                                UserMessageBubble(
                                    item = item,
                                    deliveryStatus = item.submissionId?.let { outboundStatusBySubmissionId[it] },
                                    searchQuery = searchQuery,
                                    isActiveSearchMatch = item.itemId == activeSearchItemId,
                                    onDownloadHostMedia = onDownloadHostMedia,
                                    onCopyText = onCopyText,
                                    agentReactions = reactionsByMessageId[item.itemId].orEmpty(),
                                    onCheckDelivery = if (onCheckUndelivered != null) { { onCheckUndelivered(item) } } else null,
                                    onResend = if (onResendUndelivered != null) { { onResendUndelivered(item) } } else null,
                                    onEditUndelivered = if (onEditUndelivered != null) { { onEditUndelivered(item) } } else null,
                                    onEditSent = if (onEditSentMessage != null) {
                                        {
                                            editingSentItem = item
                                            editingSentDraft = item.content
                                        }
                                    } else null,
                                )
                            }
                            else -> {
                                AssistantMessageBlock(
                                    item = item,
                                    responseLabel = if (activeProfile.isNotBlank()) "Hermes ($activeProfile)" else "Hermes",
                                    thinkingVerbosity = thinkingVerbosity,
                                    searchQuery = searchQuery,
                                    isActiveSearchMatch = item.itemId == activeSearchItemId,
                                    isLatestAssistant = item.itemId == lastAssistantId,
                                    selectedReactions = userReactionsByMessageId[item.itemId].orEmpty(),
                                    onReact = if (onReactMessage != null) { preset -> onReactMessage(item.itemId, preset) } else null,
                                    onDownloadHostMedia = onDownloadHostMedia,
                                    onCopyText = onCopyText,
                                    onSelectText = { body -> selectTextSheetState = body to "Assistant reply" },
                                    onReadAloud = onReadAloud,
                                    onBranchMessage = onBranchMessage,
                                    onRegenerateMessage = if (onRegenerateMessage != null) {
                                        { pendingRegenerateItem = item }
                                    } else null,
                                )
                            }
                        }
                    }
                }
            }
            if (interactiveCardsEnabled && gatewayPluginCards.isNotEmpty()) {
                items(
                    items = gatewayPluginCards,
                    key = { "gateway_card:${it.requestId}" },
                    contentType = { "gateway_agent_screen" },
                ) { card ->
                    com.hermes.android.ui.chat.AgentScreenCard(
                        cardKey = "gw:${card.requestId}",
                        screen = card.screen,
                        allowsInput = card.requestId !in answeredAgentScreenCallIds && onAgentScreenAction != null,
                        isGatewayPluginCard = true,
                        isRunning = true,
                        onAction = { surfaceId, payload ->
                            onAgentScreenAction?.invoke(
                                card.requestId,
                                surfaceId,
                                payload,
                                card.requestId,
                            )
                        },
                    )
                }
            }
        }

        // Optional non-interactive horizontal Reading Ruler overlay across the chat viewport.
        val readingPrefs = LocalReadingPreferences.current.normalized()
        if (readingPrefs.readingRuler) {
            val rulerLineColor = cs.primary.copy(alpha = 0.55f)
            val rulerBandColor = cs.primary.copy(alpha = 0.08f)
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("chat_reading_ruler"),
            ) {
                val centerY = size.height * readingPrefs.readingRulerPosition
                val bandHalfHeight = 14.dp.toPx()
                drawRect(
                    color = rulerBandColor,
                    topLeft = androidx.compose.ui.geometry.Offset(0f, (centerY - bandHalfHeight).coerceAtLeast(0f)),
                    size = androidx.compose.ui.geometry.Size(size.width, bandHalfHeight * 2f),
                )
                drawLine(
                    color = rulerLineColor,
                    start = androidx.compose.ui.geometry.Offset(0f, centerY),
                    end = androidx.compose.ui.geometry.Offset(size.width, centerY),
                    strokeWidth = 1.5.dp.toPx(),
                )
            }
        }

        // TalkBack-friendly completion-only live region: announces turn completion without reading response text.
        val anyStreaming = remember(items) { items.any { it.status == "streaming" } }
        var wasStreaming by remember { mutableStateOf(anyStreaming) }
        var completionAnnouncement by remember { mutableStateOf("") }
        LaunchedEffect(anyStreaming, readingPrefs.announceCompletionOnly) {
            if (anyStreaming) {
                wasStreaming = true
            } else if (wasStreaming) {
                wasStreaming = false
                if (readingPrefs.announceCompletionOnly) {
                    completionAnnouncement = "Response activity ended"
                }
            }
        }
        if (readingPrefs.announceCompletionOnly && completionAnnouncement.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(1.dp)
                    .semantics {
                        liveRegion = LiveRegionMode.Polite
                        contentDescription = completionAnnouncement
                    }
                    .testTag("chat_completion_announcer"),
            )
        }

        // Floating Jump-to-Bottom / "New reply" pill (48dp touch target, Tokyo Night accent when unread)
        AnimatedVisibility(
            visible = !isNearBottom && grouped.isNotEmpty(),
            enter = fadeIn(tween(150)) + slideInVertically(tween(180)) { it / 3 },
            exit = fadeOut(tween(120)) + slideOutVertically(tween(150)) { it / 3 },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 14.dp, bottom = 12.dp),
        ) {
            Surface(
                color = if (hasUnreadReplyBelow) cs.primary else cs.surfaceContainerHighest,
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(
                    1.dp,
                    if (hasUnreadReplyBelow) cs.primary else cs.outlineVariant,
                ),
                shadowElevation = 4.dp,
                modifier = Modifier
                    .heightIn(min = 44.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .clickable {
                        DiaktorHaptics.tick(timelineView, timelineHapticsEnabled)
                        pinnedToBottom = true
                        hasUnreadReplyBelow = false
                        lastSeenAssistantId = lastAssistantId
                        lastSeenAssistantChars = lastAssistantChars
                        scrollScope.launch {
                            if (grouped.isNotEmpty()) {
                                listState.animateScrollToItem(grouped.lastIndex, Int.MAX_VALUE)
                            }
                        }
                    }
                    .animateContentSize()
                    .semantics {
                        contentDescription = if (hasUnreadReplyBelow) "Jump to new reply" else "Scroll to bottom"
                    }
                    .testTag("timeline_jump_to_bottom"),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(
                        horizontal = if (hasUnreadReplyBelow) 14.dp else 11.dp,
                        vertical = 10.dp,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ArrowDownward,
                        contentDescription = null,
                        tint = if (hasUnreadReplyBelow) cs.onPrimary else cs.onSurface,
                        modifier = Modifier.size(18.dp),
                    )
                    if (hasUnreadReplyBelow) {
                        Text(
                            text = "New reply",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = cs.onPrimary,
                        )
                    }
                }
            }
        }
    }

    // Priority 5: Edit & Resend sent user message with explicit turn-truncation confirmation
    editingSentItem?.let { target ->
        AlertDialog(
            onDismissRequest = { editingSentItem = null },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
            title = { Text("Edit & Resend?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Editing and resending rewinds conversation turns from this message onward.",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = editingSentDraft,
                        onValueChange = { editingSentDraft = it },
                        minLines = 2,
                        maxLines = 8,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("timeline_edit_sent_input"),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val next = editingSentDraft.trim()
                        editingSentItem = null
                        if (next.isNotEmpty()) onEditSentMessage?.invoke(target, next)
                    },
                    enabled = editingSentDraft.isNotBlank(),
                    modifier = Modifier.testTag("timeline_edit_sent_confirm"),
                ) { Text("Rewind & Resend") }
            },
            dismissButton = {
                TextButton(onClick = { editingSentItem = null }) { Text("Cancel") }
            },
        )
    }

    // Priority 5: Regenerate assistant reply with explicit truncation confirmation
    pendingRegenerateItem?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingRegenerateItem = null },
            title = { Text("Regenerate response?") },
            text = {
                Text(
                    "Regenerating rewinds the conversation to the preceding prompt and replaces this reply and any later turns."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingRegenerateItem = null
                        onRegenerateMessage?.invoke(target)
                    },
                    modifier = Modifier.testTag("timeline_regenerate_confirm"),
                ) { Text("Regenerate") }
            },
            dismissButton = {
                TextButton(onClick = { pendingRegenerateItem = null }) { Text("Cancel") }
            },
        )
    }

    inspectedTool?.let { tool ->
        ExpressiveBottomSheet(
            onDismissRequest = { inspectedTool = null },
            containerColor = cs.surfaceContainerLow,
        ) {
            ToolPayloadSheetContent(
                tool = tool,
                onCopy = onCopyText,
                onSelectPassage = if (onAddPassageComment != null || onExplainPassage != null || onAskAsidePassage != null) {
                    { text ->
                        val label = "Tool: ${tool.toolName ?: "output"}"
                        inspectedTool = null
                        selectTextSheetState = text to label
                    }
                } else null,
            )
        }
    }

    selectTextSheetState?.let { (selectableBody, sourceLabel) ->
        var selectionValue by remember(selectableBody) { mutableStateOf(TextFieldValue(selectableBody)) }
        var actionPromptDraft by remember(selectableBody) { mutableStateOf("") }
        val selectedSpan = remember(selectionValue) {
            val sel = selectionValue.selection
            if (sel.collapsed) {
                selectableBody.trim()
            } else {
                val start = minOf(sel.start, sel.end).coerceIn(0, selectionValue.text.length)
                val end = maxOf(sel.start, sel.end).coerceIn(start, selectionValue.text.length)
                selectionValue.text.substring(start, end).trim().ifBlank { selectableBody.trim() }
            }
        }
        val hasPassageActions = onAddPassageComment != null || onExplainPassage != null || onAskAsidePassage != null

        ExpressiveBottomSheet(
            onDismissRequest = { selectTextSheetState = null },
            containerColor = cs.surfaceContainerLow,
            modifier = Modifier.testTag("select_text_sheet"),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Select Passage",
                            style = MaterialTheme.typography.titleMedium,
                            color = cs.onSurface,
                        )
                        Text(
                            text = if (selectionValue.selection.collapsed) {
                                "Highlight a span to quote, explain, or ask aside (/btw)"
                            } else {
                                "Selected ${selectedSpan.length} chars from $sourceLabel"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    TextButton(
                        onClick = {
                            onCopyText(selectedSpan)
                            selectTextSheetState = null
                        },
                    ) {
                        Text(if (selectionValue.selection.collapsed) "Copy All" else "Copy")
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
                Surface(
                    color = cs.surfaceContainer,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, cs.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(14.dp),
                    ) {
                        BasicTextField(
                            value = selectionValue,
                            onValueChange = { updated ->
                                // Read-only text selection: preserve original text while updating selection handles.
                                selectionValue = updated.copy(text = selectableBody)
                            },
                            readOnly = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = cs.onSurface),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("select_text_field"),
                        )
                    }
                }
                if (hasPassageActions) {
                    OutlinedTextField(
                        value = actionPromptDraft,
                        onValueChange = { actionPromptDraft = it },
                        singleLine = true,
                        placeholder = { Text("Optional comment or /btw question…") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("select_text_note_input"),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (onAddPassageComment != null) {
                            OutlinedButton(
                                onClick = {
                                    onAddPassageComment(selectedSpan, sourceLabel, actionPromptDraft.trim())
                                    selectTextSheetState = null
                                },
                                modifier = Modifier
                                    .heightIn(min = 44.dp)
                                    .testTag("passage_action_comment"),
                            ) {
                                Text("Comment")
                            }
                        }
                        if (onExplainPassage != null) {
                            OutlinedButton(
                                onClick = {
                                    onExplainPassage(selectedSpan)
                                    selectTextSheetState = null
                                },
                                modifier = Modifier
                                    .heightIn(min = 44.dp)
                                    .testTag("passage_action_explain"),
                            ) {
                                Text("Explain")
                            }
                        }
                        if (onAskAsidePassage != null) {
                            Button(
                                onClick = {
                                    val q = actionPromptDraft.trim().ifBlank { "Explain this briefly on the side." }
                                    onAskAsidePassage(selectedSpan, q)
                                    selectTextSheetState = null
                                },
                                modifier = Modifier
                                    .heightIn(min = 44.dp)
                                    .testTag("passage_action_btw"),
                            ) {
                                Text("Ask Aside (/btw)")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UserMessageBubble(
    item: TimelineItemEntity,
    deliveryStatus: String? = null,
    searchQuery: String = "",
    isActiveSearchMatch: Boolean = false,
    agentReactions: List<String> = emptyList(),
    onDownloadHostMedia: (suspend (String) -> Result<DownloadedHostFile>)? = null,
    onCopyText: (String) -> Unit,
    onCheckDelivery: (() -> Unit)? = null,
    onResend: (() -> Unit)? = null,
    onEditUndelivered: (() -> Unit)? = null,
    onEditSent: (() -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current
    var copied by remember { mutableStateOf(false) }
    val mediaDirectives = remember(item.content) { HostMediaExtractor.extract(item.content) }
    val proseContent = remember(item.content, mediaDirectives) {
        if (mediaDirectives.isEmpty()) item.content else HostMediaExtractor.strip(item.content)
    }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1_800L)
            copied = false
        }
    }

    val isFailed = deliveryStatus == "failed"
    val isPending = deliveryStatus == "queued"
    val isServerQueued = deliveryStatus == "server_queued"

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Surface(
            color = if (isFailed || isPending) cs.surfaceContainerHigh else cs.primaryContainer,
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 6.dp),
            border = BorderStroke(
                1.dp,
                when {
                    isFailed -> cs.error.copy(alpha = 0.6f)
                    isPending -> hermesColors.warn.copy(alpha = 0.6f)
                    else -> cs.outlineVariant.copy(alpha = 0.85f)
                },
            ),
            shadowElevation = 0.dp,
            modifier = Modifier
                .widthIn(max = 520.dp)
                .testTag("user_message_bubble"),
        ) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                if (item.itemKind == "voice_transcript") {
                    Text(
                        text = "VOICE",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.primary,
                    )
                    Spacer(Modifier.height(2.dp))
                }
                if (proseContent.isNotBlank()) {
                    MarkdownContent(
                        text = proseContent,
                        onCopyCode = onCopyText,
                        textColor = if (isFailed || isPending) cs.onSurface else cs.onPrimaryContainer,
                        secondaryTextColor = if (isFailed || isPending) cs.onSurfaceVariant else cs.onPrimaryContainer.copy(alpha = 0.82f),
                        inlineCodeBg = cs.primary.copy(alpha = 0.16f),
                        inlineCodeFg = if (isFailed || isPending) cs.onSurface else cs.onPrimaryContainer,
                        linkColor = if (isFailed || isPending) cs.primary else cs.onPrimaryContainer,
                        selectable = true,
                        searchHighlightQuery = searchQuery,
                        isActiveSearchMatch = isActiveSearchMatch,
                    )
                }
                if (mediaDirectives.isNotEmpty()) {
                    if (proseContent.isNotBlank()) Spacer(Modifier.height(8.dp))
                    HostMediaAttachmentStrip(
                        directives = mediaDirectives,
                        onDownloadHostMedia = onDownloadHostMedia,
                    )
                }
            }
        }
        if (isServerQueued) {
            Text(
                text = "Queued for next turn",
                style = MaterialTheme.typography.labelSmall,
                color = cs.onSurfaceVariant,
                modifier = Modifier.testTag("user_delivery_server_queued"),
            )
        }
        if (isFailed || isPending) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.testTag("user_delivery_actions"),
            ) {
                Text(
                    text = if (isFailed) "Not delivered" else "May not have arrived",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isFailed) cs.error else hermesColors.warn,
                )
                if (isPending && onCheckDelivery != null) {
                    Surface(
                        color = cs.surfaceContainerHighest,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(onClick = onCheckDelivery)
                            .testTag("delivery_check_chip"),
                    ) {
                        Text(
                            text = "Check",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurface,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
                if (onResend != null) {
                    Surface(
                        color = cs.surfaceContainerHighest,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(onClick = onResend)
                            .testTag("delivery_resend_chip"),
                    ) {
                        Text(
                            text = "Resend",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurface,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
                if (isFailed && onEditUndelivered != null) {
                    Surface(
                        color = cs.surfaceContainerHighest,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(onClick = onEditUndelivered)
                            .testTag("delivery_edit_chip"),
                    ) {
                        Text(
                            text = "Edit",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurface,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!isFailed && !isPending && onEditSent != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onEditSent)
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                        .testTag("user_message_edit_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Edit,
                        contentDescription = "Edit and resend message",
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = "Edit",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
            val userView = LocalView.current
            val userHapticsEnabled = LocalDiaktorHapticsEnabled.current
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        DiaktorHaptics.tick(userView, userHapticsEnabled)
                        onCopyText(item.content)
                        copied = true
                    }
                    .padding(horizontal = 6.dp, vertical = 3.dp)
                    .testTag("user_message_copy_button"),
            ) {
                Icon(
                    imageVector = if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                    contentDescription = "Copy message",
                    tint = if (copied) cs.primary else cs.onSurfaceVariant,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = if (copied) "Copied" else "Copy",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (copied) cs.primary else cs.onSurfaceVariant,
                )
            }
        }
        AgentReactionBadgesRow(emojis = agentReactions)
    }
}

@Composable
private fun AssistantMessageBlock(
    item: TimelineItemEntity,
    responseLabel: String,
    thinkingVerbosity: ThinkingVerbosity,
    searchQuery: String = "",
    isActiveSearchMatch: Boolean = false,
    isLatestAssistant: Boolean = false,
    selectedReactions: Set<String> = emptySet(),
    onReact: ((QuickReactionPreset) -> Unit)? = null,
    onDownloadHostMedia: (suspend (String) -> Result<DownloadedHostFile>)? = null,
    onCopyText: (String) -> Unit,
    onSelectText: (String) -> Unit,
    onReadAloud: ((String) -> Unit)?,
    onBranchMessage: ((TimelineItemEntity) -> Unit)?,
    onRegenerateMessage: (() -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    val reducedMotion = LocalReducedMotion.current
    val view = LocalView.current
    val hapticsEnabled = LocalDiaktorHapticsEnabled.current
    val isStreaming = item.status == "streaming"
    val (inlineThink, cleanBody) = remember(item.content) { splitInlineThinking(item.content) }
    val mediaDirectives = remember(cleanBody) { HostMediaExtractor.extract(cleanBody) }
    val proseBody = remember(cleanBody, mediaDirectives) {
        if (mediaDirectives.isEmpty()) cleanBody else HostMediaExtractor.strip(cleanBody)
    }
    var copiedMessage by remember { mutableStateOf(false) }

    LaunchedEffect(copiedMessage) {
        if (copiedMessage) {
            delay(1_800L)
            copiedMessage = false
        }
    }

    val streamingPulseAlpha = if (isStreaming && !reducedMotion) {
        val pulse = rememberInfiniteTransition(label = "assistant_stream_pulse")
        pulse.animateFloat(
            initialValue = 0.35f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 750, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "assistant_stream_alpha",
        ).value
    } else if (isStreaming) {
        0.9f
    } else {
        0.35f
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                color = cs.primaryContainer,
                shape = CircleShape,
                border = BorderStroke(
                    width = if (isStreaming) 1.5.dp else 1.dp,
                    color = cs.primary.copy(alpha = streamingPulseAlpha),
                ),
                modifier = Modifier.size(24.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = responseLabel.ifBlank { "H" }.take(1).uppercase(),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = cs.onPrimaryContainer,
                    )
                }
            }
            Text(
                text = responseLabel,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = cs.onSurface,
            )
            if (isStreaming) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(cs.primary.copy(alpha = streamingPulseAlpha)),
                )
            }
            if (item.itemKind == "voice_transcript") {
                Text(
                    text = "SPOKEN",
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant,
                )
            }
            if (item.interrupted) {
                Text(
                    text = "STOPPED",
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.error,
                )
            }
        }

            if (!inlineThink.isNullOrBlank() && thinkingVerbosity != ThinkingVerbosity.OFF) {
                CollapsibleReasoningPill(
                    reasoningText = inlineThink,
                    isStreaming = isStreaming,
                    defaultExpanded = thinkingVerbosity == ThinkingVerbosity.FULL,
                )
            }

            if (proseBody.isNotBlank()) {
                MarkdownContent(
                    text = proseBody,
                    onCopyCode = onCopyText,
                    selectable = true,
                    searchHighlightQuery = searchQuery,
                    isActiveSearchMatch = isActiveSearchMatch,
                )
            }

            if (mediaDirectives.isNotEmpty()) {
                HostMediaAttachmentStrip(
                    directives = mediaDirectives,
                    onDownloadHostMedia = onDownloadHostMedia,
                )
            }

            // Message action footer for committed responses (Select Text, Branch, Read Aloud, Copy)
            val copyableBody = proseBody.ifBlank { cleanBody }
            if (!isStreaming && copyableBody.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.End,
                ) {
                    IconButton(
                        onClick = { onSelectText(copyableBody) },
                        modifier = Modifier
                            .size(36.dp)
                            .testTag("message_select_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.SelectAll,
                            contentDescription = "Select part of response",
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    if (onRegenerateMessage != null) {
                        IconButton(
                            onClick = onRegenerateMessage,
                            modifier = Modifier
                                .size(36.dp)
                                .testTag("message_regenerate_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = "Regenerate response",
                                tint = cs.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    if (onBranchMessage != null) {
                        IconButton(
                            onClick = { onBranchMessage(item) },
                            modifier = Modifier
                                .size(36.dp)
                                .testTag("message_branch_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.CallSplit,
                                contentDescription = "Branch into new chat",
                                tint = cs.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    if (onReadAloud != null) {
                        IconButton(
                            onClick = { onReadAloud(copyableBody) },
                            modifier = Modifier
                                .size(36.dp)
                                .testTag("message_speak_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.VolumeUp,
                                contentDescription = "Read response aloud",
                                tint = cs.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            DiaktorHaptics.tick(view, hapticsEnabled)
                            onCopyText(copyableBody)
                            copiedMessage = true
                        },
                        modifier = Modifier
                            .size(36.dp)
                            .testTag("message_copy_button"),
                    ) {
                        Icon(
                            imageVector = if (copiedMessage) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                            contentDescription = "Copy response",
                            tint = if (copiedMessage) cs.primary else cs.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                if (isLatestAssistant && onReact != null) {
                    MessageQuickReactionBar(
                        selectedEmojis = selectedReactions,
                        onReact = onReact,
                    )
                }
            }
            HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant.copy(alpha = 0.5f))
    }
}

@Composable
private fun CollapsibleReasoningPill(
    reasoningText: String,
    isStreaming: Boolean,
    defaultExpanded: Boolean = false,
) {
    val cs = MaterialTheme.colorScheme
    val reducedMotion = LocalReducedMotion.current
    val view = LocalView.current
    val hapticsEnabled = LocalDiaktorHapticsEnabled.current
    var expanded by rememberSaveable(defaultExpanded) { mutableStateOf(defaultExpanded) }
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = if (reducedMotion) tween(0) else tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "reasoning_chevron_rotation",
    )

    // Hermes Desktop v1.0 rounded "Thought ... Show" bar (flat hairline divider when expanded, no card-in-card)
    Surface(
        color = cs.surfaceContainer,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("reasoning_disclosure"),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable {
                        DiaktorHaptics.tick(view, hapticsEnabled)
                        expanded = !expanded
                    }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Psychology,
                    contentDescription = null,
                    tint = if (isStreaming) cs.primary else cs.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = if (isStreaming) "Thinking…" else "Thought",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = if (expanded) "Hide" else "Show",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                    color = cs.onSurfaceVariant,
                )
                Icon(
                    imageVector = Icons.Outlined.ChevronRight,
                    contentDescription = if (expanded) "Collapse reasoning" else "Expand reasoning",
                    tint = cs.onSurfaceVariant,
                    modifier = Modifier
                        .size(16.dp)
                        .graphicsLayer { rotationZ = chevronRotation },
                )
            }
            AnimatedVisibility(
                visible = expanded,
                enter = if (reducedMotion) {
                    fadeIn(tween(80))
                } else {
                    expandVertically(
                        animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
                        expandFrom = Alignment.Top,
                    ) + fadeIn(tween(durationMillis = 220, easing = FastOutSlowInEasing))
                },
                exit = if (reducedMotion) {
                    fadeOut(tween(80))
                } else {
                    shrinkVertically(
                        animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
                        shrinkTowards = Alignment.Top,
                    ) + fadeOut(tween(durationMillis = 190, easing = FastOutSlowInEasing))
                },
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant.copy(alpha = 0.7f))
                    SelectionContainer {
                        Text(
                            text = reasoningText,
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupedToolBurstPill(
    tools: List<TimelineItemEntity>,
    toolPrefix: String,
    detailed: Boolean,
    defaultExpanded: Boolean = false,
    accentColor: androidx.compose.ui.graphics.Color,
    okColor: androidx.compose.ui.graphics.Color,
    onInspectTool: (TimelineItemEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val view = LocalView.current
    val hapticsEnabled = LocalDiaktorHapticsEnabled.current
    val reducedMotion = LocalReducedMotion.current

    val runningTools = remember(tools) { tools.filter { it.status == "streaming" } }
    val hasRunning = runningTools.isNotEmpty()
    val burstId = tools.firstOrNull()?.itemId

    var userExpandedOverride by rememberSaveable(burstId, defaultExpanded) {
        mutableStateOf<Boolean?>(null)
    }
    var autoExpandedForLive by remember(burstId) {
        mutableStateOf(hasRunning)
    }

    // Keep the drawer open while tools are actively running and hold a settle grace
    // (~850ms) once finished so back-to-back tools never flap closed/open mid-turn.
    LaunchedEffect(hasRunning, tools.size, reducedMotion) {
        if (hasRunning) {
            autoExpandedForLive = true
        } else if (autoExpandedForLive) {
            if (!reducedMotion) {
                delay(850L)
            }
            autoExpandedForLive = false
        }
    }

    val expanded = userExpandedOverride ?: (defaultExpanded || autoExpandedForLive)
    val count = tools.size
    val activeToolName = runningTools.lastOrNull()?.toolName?.takeIf { it.isNotBlank() }
    val label = when {
        hasRunning && count == 1 -> "Running ${activeToolName ?: "tool"}…"
        hasRunning -> "Running ${activeToolName ?: "tool"} ($count)…"
        count == 1 -> "Ran ${tools.first().toolName ?: "tool"}"
        else -> "Ran $count tools"
    }

    val pillBorderColor by animateColorAsState(
        targetValue = if (hasRunning) accentColor.copy(alpha = 0.55f) else cs.outlineVariant,
        animationSpec = tween(if (reducedMotion) 0 else 180, easing = FastOutSlowInEasing),
        label = "tool_pill_border",
    )
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = tween(durationMillis = if (reducedMotion) 0 else 160, easing = FastOutSlowInEasing),
        label = "tool_pill_chevron",
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("grouped_tool_pill"),
    ) {
        Surface(
            color = cs.surfaceContainer,
            shape = RoundedCornerShape(999.dp),
            border = BorderStroke(1.dp, pillBorderColor),
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .clickable {
                    DiaktorHaptics.tick(view, hapticsEnabled)
                    userExpandedOverride = !expanded
                },
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier.size(16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (hasRunning) {
                        CircularProgressIndicator(
                            strokeWidth = 1.75.dp,
                            color = accentColor,
                            modifier = Modifier.size(14.dp),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.Terminal,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(
                    imageVector = Icons.Outlined.ChevronRight,
                    contentDescription = if (expanded) "Collapse tools" else "Expand tools",
                    tint = cs.onSurfaceVariant,
                    modifier = Modifier
                        .size(16.dp)
                        .graphicsLayer { rotationZ = chevronRotation },
                )
            }
        }

        // Crisp single-curve expand/collapse with zero nested spring animations.
        AnimatedVisibility(
            visible = expanded,
            enter = if (reducedMotion) {
                fadeIn(tween(0))
            } else {
                expandVertically(
                    animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing),
                    expandFrom = Alignment.Top,
                ) + fadeIn(tween(durationMillis = 140, easing = FastOutSlowInEasing))
            },
            exit = if (reducedMotion) {
                fadeOut(tween(0))
            } else {
                shrinkVertically(
                    animationSpec = tween(durationMillis = 140, easing = FastOutSlowInEasing),
                    shrinkTowards = Alignment.Top,
                ) + fadeOut(tween(durationMillis = 120, easing = FastOutSlowInEasing))
            },
        ) {
            Column(
                modifier = Modifier.padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (tool in tools) {
                    ToolTelemetryRow(
                        toolPrefix = toolPrefix,
                        toolName = tool.toolName ?: "tool",
                        summary = tool.toolResultSummary ?: tool.content,
                        argsPreview = tool.toolArgsJson,
                        detailed = detailed,
                        isRunning = tool.status == "streaming",
                        accentColor = accentColor,
                        okColor = okColor,
                        onClick = { onInspectTool(tool) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ToolPayloadSheetContent(
    tool: TimelineItemEntity,
    onCopy: (String) -> Unit,
    onSelectPassage: ((String) -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Outlined.Build, contentDescription = null, tint = cs.primary)
                Text(
                    text = tool.toolName ?: "Tool Call",
                    style = MaterialTheme.typography.titleMedium,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                val outText = (tool.toolResultSummary ?: tool.content).trim()
                if (onSelectPassage != null && outText.isNotBlank()) {
                    TextButton(onClick = { onSelectPassage(outText) }) {
                        Text("Quote / Ask")
                    }
                }
                TextButton(
                    onClick = {
                        val dump = buildString {
                            appendLine("Tool: ${tool.toolName ?: "tool"}")
                            tool.toolArgsJson?.takeIf { it.isNotBlank() }?.let { appendLine("Args:\n$it") }
                            val out = tool.toolResultSummary ?: tool.content
                            if (out.isNotBlank()) appendLine("Output:\n$out")
                        }
                        onCopy(dump)
                    },
                ) {
                    Text("Copy All")
                }
            }
        }

        val payloadView = LocalView.current
        val payloadHapticsEnabled = LocalDiaktorHapticsEnabled.current
        val hermesColors = LocalHermesColors.current

        tool.toolArgsJson?.takeIf { it.isNotBlank() }?.let { args ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("ARGUMENTS", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                IconButton(
                    onClick = {
                        DiaktorHaptics.tick(payloadView, payloadHapticsEnabled)
                        onCopy(args)
                    },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy arguments", tint = cs.onSurfaceVariant, modifier = Modifier.size(15.dp))
                }
            }
            Surface(
                color = cs.surfaceContainerHigh,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, cs.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                SelectionContainer {
                    Text(
                        text = args,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = HermesMono),
                        color = cs.onSurface,
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(10.dp),
                    )
                }
            }
        }

        val result = (tool.toolResultSummary ?: tool.content).trim()
        if (result.isNotBlank()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("RESULT", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                IconButton(
                    onClick = {
                        DiaktorHaptics.tick(payloadView, payloadHapticsEnabled)
                        onCopy(result)
                    },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy result", tint = cs.onSurfaceVariant, modifier = Modifier.size(15.dp))
                }
            }
            Surface(
                color = cs.surfaceContainerHigh,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, cs.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                SelectionContainer {
                    Text(
                        text = result,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = HermesMono),
                        color = cs.onSurface,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }
        }

        tool.inlineDiff?.takeIf { it.isNotBlank() }?.let { diff ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("DIFF", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                IconButton(
                    onClick = {
                        DiaktorHaptics.tick(payloadView, payloadHapticsEnabled)
                        onCopy(diff)
                    },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy diff", tint = cs.onSurfaceVariant, modifier = Modifier.size(15.dp))
                }
            }
            Surface(
                color = cs.surfaceContainerHigh,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, cs.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                SelectionContainer {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(vertical = 8.dp),
                    ) {
                        for (line in diff.lines()) {
                            val isHeader = line.startsWith("@@") || line.startsWith("diff ")
                            val isAdded = line.startsWith("+") && !line.startsWith("+++")
                            val isRemoved = line.startsWith("-") && !line.startsWith("---")
                            val lineBg = when {
                                isAdded -> hermesColors.diffAddedBg
                                isRemoved -> hermesColors.diffRemovedBg
                                else -> Color.Transparent
                            }
                            val lineFg = when {
                                isAdded -> hermesColors.diffAddedFg
                                isRemoved -> hermesColors.diffRemovedFg
                                isHeader -> cs.primary
                                else -> cs.onSurface
                            }
                            Text(
                                text = line,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = HermesMono),
                                color = lineFg,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(lineBg)
                                    .padding(horizontal = 10.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Live Working Status Card pinned directly above the composer while Hermes is executing a turn or tool
 * (inspired by Kyllene's `working.jpg`).
 */
@Composable
fun LiveWorkingStatusCard(
    activeToolName: String?,
    activeToolSummary: String?,
    onStopGenerating: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    var elapsedSeconds by remember { mutableLongStateOf(0L) }

    LaunchedEffect(Unit) {
        val start = System.currentTimeMillis()
        while (true) {
            elapsedSeconds = ((System.currentTimeMillis() - start) / 1000L).coerceAtLeast(0L)
            delay(1_000L)
        }
    }

    val elapsedLabel = String.format(Locale.US, "%d:%02d", elapsedSeconds / 60, elapsedSeconds % 60)
    val headline = humanWorkingToolVerb(activeToolName)

    Surface(
        color = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, cs.primary.copy(alpha = 0.45f)),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .testTag("live_working_status_card"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    color = cs.primary,
                    modifier = Modifier.size(18.dp),
                )
                val workingReducedMotion = LocalReducedMotion.current
                AnimatedContent(
                    targetState = headline to activeToolSummary.orEmpty(),
                    transitionSpec = {
                        if (workingReducedMotion) {
                            fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                        } else {
                            (slideInVertically(tween(180, easing = FastOutSlowInEasing)) { it / 2 } + fadeIn(tween(150))) togetherWith
                                (slideOutVertically(tween(140, easing = FastOutSlowInEasing)) { -it / 2 } + fadeOut(tween(110)))
                        }
                    },
                    modifier = Modifier.weight(1f),
                    label = "live_working_status_text",
                ) { (animHeadline, animSummary) ->
                    Column {
                        Text(
                            text = animHeadline,
                            style = MaterialTheme.typography.labelLarge,
                            color = cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (animSummary.isNotBlank()) {
                            Text(
                                text = animSummary,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = HermesMono),
                                color = cs.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                Text(
                    text = elapsedLabel,
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = HermesMono),
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.clearAndSetSemantics {},
                )
                IconButton(
                    onClick = onStopGenerating,
                    modifier = Modifier
                        .size(48.dp)
                        .semantics { contentDescription = "Stop current task" }
                        .testTag("working_card_stop_button"),
                ) {
                    Surface(
                        color = cs.errorContainer,
                        shape = CircleShape,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.Stop,
                                contentDescription = null,
                                tint = cs.onErrorContainer,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
            LinearProgressIndicator(
                color = cs.primary,
                trackColor = cs.surfaceContainerHighest,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 6.dp)
                    .height(3.dp)
                    .clip(RoundedCornerShape(999.dp)),
            )
        }
    }
}

private fun humanWorkingToolVerb(toolName: String?): String {
    val raw = toolName?.trim().orEmpty()
    if (raw.isEmpty()) return "Hermes is working…"
    val key = raw.lowercase(Locale.US)
    return when {
        key.contains("terminal") || key.contains("bash") || key.contains("shell") || key.contains("exec") ->
            "Running command"
        key.contains("read_file") || key == "read" -> "Reading a file"
        key.contains("write_file") || key.contains("edit") || key.contains("patch") -> "Editing a file"
        key.contains("search_files") || key.contains("grep") || key.contains("find") -> "Searching files"
        key.contains("web_search") || key.contains("search_web") -> "Searching the web"
        key.contains("web_extract") || key.contains("browser") || key.contains("fetch") -> "Browsing page"
        key.contains("delegate") || key.contains("subagent") -> "Running subagent"
        key.contains("memory") -> "Updating memory"
        key.contains("cron") || key.contains("schedule") -> "Managing schedule"
        key.contains("skill") -> "Using skill"
        else -> "Running ${raw.replace('_', ' ')}"
    }
}

@Composable
private fun StarterChip(label: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        color = cs.surfaceContainer,
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = cs.onSurface,
            )
        }
    }
}

@Composable
private fun ToolTelemetryRow(
    toolPrefix: String,
    toolName: String,
    summary: String,
    argsPreview: String? = null,
    detailed: Boolean = false,
    isRunning: Boolean,
    accentColor: androidx.compose.ui.graphics.Color,
    okColor: androidx.compose.ui.graphics.Color = accentColor,
    onClick: () -> Unit = {},
) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(cs.surfaceContainer, RoundedCornerShape(12.dp))
            .border(1.dp, cs.outlineVariant, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .testTag("tool_telemetry_row"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier.size(16.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (isRunning) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = accentColor,
                        modifier = Modifier.size(14.dp),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Outlined.CheckCircle,
                        contentDescription = null,
                        tint = okColor,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
            Text(
                text = toolPrefix,
                style = MaterialTheme.typography.labelMedium,
                color = accentColor,
            )
            Text(
                text = toolName,
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = HermesMono),
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!detailed && summary.isNotBlank()) {
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            if (isRunning) {
                Text(
                    text = "RUN",
                    style = MaterialTheme.typography.labelSmall,
                    color = accentColor,
                )
            }
        }
        if (detailed) {
            val cleanArgs = argsPreview?.trim().orEmpty()
            if (cleanArgs.isNotEmpty() && cleanArgs != "{}") {
                Text(
                    text = "Args: ${cleanArgs.take(240)}",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = HermesMono),
                    color = cs.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (summary.isNotBlank()) {
                Text(
                    text = summary.take(360),
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurface,
                    maxLines = 5,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Gone-Session Draft Rescue card (`docs/DESIGN.md` §10):
 * Preserves the user's draft inside the composer while letting them move straight into a new session.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GoneSessionDraftRescueCard(
    rescue: GoneSessionRescue,
    onContinueInNewSession: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val hermesColors = LocalHermesColors.current
    val cs = MaterialTheme.colorScheme

    Surface(
        color = hermesColors.warnContainer,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag("gone_session_rescue_card"),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Session ended on server (${rescue.reason})",
                style = MaterialTheme.typography.titleSmall,
                color = hermesColors.onWarnContainer,
            )
            Text(
                text = "Your draft is preserved below.",
                style = MaterialTheme.typography.bodySmall,
                color = hermesColors.onWarnContainer,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onContinueInNewSession,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Continue in New Session")
                }
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Dismiss", color = hermesColors.onWarnContainer)
                }
            }
        }
    }
}

@Composable
private fun UnreadWatermarkDivider() {
    val hermesColors = LocalHermesColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .testTag("unread_watermark_divider"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            thickness = 1.dp,
            color = hermesColors.warn.copy(alpha = 0.55f),
        )
        Surface(
            color = hermesColors.warnContainer,
            shape = RoundedCornerShape(999.dp),
        ) {
            Text(
                text = "New messages",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = hermesColors.onWarnContainer,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
            )
        }
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            thickness = 1.dp,
            color = hermesColors.warn.copy(alpha = 0.55f),
        )
    }
}

@Composable
private fun TimelineLoadingSkeleton(
    horizontalPadding: Dp,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val reducedMotion = LocalReducedMotion.current
    val pulseAlpha = if (!reducedMotion) {
        val transition = rememberInfiniteTransition(label = "timeline_skeleton_pulse")
        transition.animateFloat(
            initialValue = 0.45f,
            targetValue = 0.90f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 850, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "timeline_skeleton_alpha",
        ).value
    } else {
        0.75f
    }
    Column(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer { alpha = pulseAlpha }
            .padding(horizontal = horizontalPadding, vertical = 18.dp)
            .testTag("timeline_loading_skeleton"),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        // Right-aligned user bubble placeholder
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Surface(
                color = cs.surfaceContainerHigh,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth(0.58f)
                    .height(44.dp),
            ) {}
        }
        // Left-aligned assistant prose placeholder
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(
                color = cs.surfaceContainer,
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier
                    .fillMaxWidth(0.28f)
                    .height(14.dp),
            ) {}
            Surface(
                color = cs.surfaceContainerHigh,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .fillMaxWidth(0.92f)
                    .height(16.dp),
            ) {}
            Surface(
                color = cs.surfaceContainerHigh,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .fillMaxWidth(0.76f)
                    .height(16.dp),
            ) {}
        }
        // Second turn placeholder
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Surface(
                color = cs.surfaceContainerHigh,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth(0.42f)
                    .height(38.dp),
            ) {}
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(
                color = cs.surfaceContainerHigh,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .fillMaxWidth(0.84f)
                    .height(16.dp),
            ) {}
            Surface(
                color = cs.surfaceContainerHigh,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .fillMaxWidth(0.60f)
                    .height(16.dp),
            ) {}
        }
    }
}
