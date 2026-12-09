package com.hermes.android.ui.rooms

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hermes.android.database.entity.ProfileEntity
import com.hermes.android.protocol.model.RoomAttachmentBytes
import com.hermes.android.protocol.model.RoomAttachmentManifestItem
import com.hermes.android.protocol.model.RoomEvent
import com.hermes.android.protocol.model.RoomMember
import com.hermes.android.protocol.model.RoomMemberActivity
import com.hermes.android.protocol.model.RoomPendingAction
import com.hermes.android.ui.chat.MarkdownContent
import com.hermes.android.ui.components.DiaktorHaptics
import com.hermes.android.ui.components.LocalDiaktorHapticsEnabled
import com.hermes.android.ui.state.GroupRoomHelpers
import com.hermes.android.ui.state.GroupRoomsUiState
import com.hermes.android.ui.theme.LocalHermesColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.launch
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

private val ROOM_MEMBER_PALETTE = listOf(
    Color(0xFF3B82F6),
    Color(0xFFF59E0B),
    Color(0xFF8B5CF6),
    Color(0xFF06B6D4),
    Color(0xFF10B981),
    Color(0xFFEC4899),
)

private fun memberAccentColor(key: String): Color =
    ROOM_MEMBER_PALETTE[abs(key.hashCode()) % ROOM_MEMBER_PALETTE.size]

@Composable
fun GroupRoomScreen(
    state: GroupRoomsUiState,
    onBack: () -> Unit,
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit,
    onRetryPendingSend: () -> Unit,
    onDismissPendingSend: () -> Unit,
    onRemoveAttachment: (String) -> Unit,
    onPickPhotos: () -> Unit,
    onPickFiles: () -> Unit,
    onStopRoom: () -> Unit,
    onContinueDiscussion: (String) -> Unit,
    onApproveTask: (RoomPendingAction, String) -> Unit,
    onRetryTask: (RoomPendingAction) -> Unit,
    onDiscardTask: (RoomPendingAction) -> Unit,
    onOpenSettings: () -> Unit,
    onDismissSettings: () -> Unit,
    onRenameRoom: (String) -> Unit,
    onUpdateContext: (purpose: String, notes: String, routing: String, leadMemberId: String?) -> Unit,
    onDisbandRoom: () -> Unit,
    onDownloadAttachment: (eventId: String, attachmentId: String) -> Unit,
    onCopyText: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current
    val room = state.activeRoom
    val driverStatus = state.activeRoomState?.driverStatus
    val context = state.activeRoomState?.context
    val members = room?.members.orEmpty()
    val listState = rememberLazyListState()
    var pendingDiscardAction by remember { mutableStateOf<RoomPendingAction?>(null) }

    val visibleEvents = remember(state.activeRoomEvents) {
        state.activeRoomEvents.filter { ev ->
            ev.kind in setOf(
                "message.user",
                "message.member",
                "room.activity",
                "room.continued",
                "room.renamed",
                "room.context_set",
                "room.stop_requested",
                "room.disbanded",
                "turn.failed",
                "turn.cancelled",
                "turn.deferred",
                "member.unavailable",
            )
        }
    }

    LaunchedEffect(visibleEvents.size) {
        if (visibleEvents.isNotEmpty()) {
            val layout = listState.layoutInfo
            val lastVisible = layout.visibleItemsInfo.lastOrNull()?.index ?: 0
            val isNearBottom = layout.totalItemsCount <= 1 || lastVisible >= (visibleEvents.lastIndex - 2)
            if (isNearBottom) {
                listState.animateScrollToItem(visibleEvents.lastIndex)
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(cs.background)
            .testTag("group_room_screen"),
    ) {
        // Top App Bar
        Surface(
            color = cs.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("group_room_back"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Back",
                            tint = cs.onSurface,
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = room?.name ?: "Group Room",
                            style = MaterialTheme.typography.titleMedium,
                            color = cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val subtitle = buildString {
                            append("${members.size} bots")
                            if (driverStatus?.working == true) append(" · Working")
                            else if (driverStatus?.blocked == true) append(" · Waiting on you")
                        }
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (driverStatus?.blocked == true) hermesColors.warn else cs.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    if ((driverStatus?.working == true || driverStatus?.running == true || state.isStopping) &&
                        state.canUseMethod("groups.stop")
                    ) {
                        IconButton(
                            onClick = onStopRoom,
                            enabled = !state.isStopping,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("group_room_stop"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Stop,
                                contentDescription = "Stop room",
                                tint = cs.error,
                            )
                        }
                    }
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("group_room_settings"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Settings,
                            contentDescription = "Room settings",
                            tint = cs.onSurfaceVariant,
                        )
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
            }
        }

        // Member Activity Pill Strip
        if (members.isNotEmpty()) {
            RoomMemberStrip(
                members = members,
                leadMemberId = context?.leadMemberId,
                activities = driverStatus?.memberActivity.orEmpty(),
                events = state.activeRoomEvents,
            )
        }

        // Driver / Error / Purpose Banners
        if (state.isDriverUnavailable) {
            Surface(
                color = hermesColors.warnContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Group driver is unavailable on the gateway right now. History remains readable.",
                    style = MaterialTheme.typography.labelSmall,
                    color = hermesColors.onWarnContainer,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
        state.activeRoomError?.takeIf { it.isNotBlank() }?.let { err ->
            Surface(
                color = cs.errorContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = err,
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onErrorContainer,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
        driverStatus?.lastError?.takeIf { it.isNotBlank() }?.let { lastErr ->
            Surface(
                color = cs.errorContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = lastErr,
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onErrorContainer,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
        context?.purpose?.takeIf { it.isNotBlank() }?.let { purpose ->
            Surface(
                color = cs.surfaceContainer,
                border = BorderStroke(1.dp, cs.outlineVariant),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    text = purpose,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                )
            }
        }

        // Timeline
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (state.isLoadingActiveRoom && visibleEvents.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp))
                }
            } else if (visibleEvents.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Groups,
                            contentDescription = null,
                            tint = cs.primary,
                            modifier = Modifier.size(36.dp),
                        )
                        Text(
                            text = room?.name ?: "Group Room",
                            style = MaterialTheme.typography.titleMedium,
                            color = cs.onSurface,
                        )
                        Text(
                            text = "Start a multi-bot thread below. Use @handle to address a specific bot or @everyone.",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }
            } else {
                val roomScrollScope = rememberCoroutineScope()
                val roomView = LocalView.current
                val roomHapticsEnabled = LocalDiaktorHapticsEnabled.current
                val isNearBottom by remember(visibleEvents.size) {
                    derivedStateOf {
                        if (visibleEvents.isEmpty()) true
                        else {
                            val layout = listState.layoutInfo
                            val lastVisible = layout.visibleItemsInfo.lastOrNull()?.index ?: 0
                            layout.totalItemsCount <= 1 || lastVisible >= (visibleEvents.lastIndex - 1)
                        }
                    }
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item { Spacer(Modifier.height(4.dp)) }
                    items(visibleEvents, key = { it.eventId }) { ev ->
                        RoomTimelineItem(
                            event = ev,
                            members = members,
                            downloadedAttachments = state.downloadedAttachments,
                            downloadingAttachmentIds = state.downloadingAttachmentIds,
                            canDownloadAttachments = state.canUseMethod("groups.attachment.download"),
                            onDownloadAttachment = onDownloadAttachment,
                            onCopyText = onCopyText,
                        )
                    }
                    item { Spacer(Modifier.height(6.dp)) }
                }
                androidx.compose.animation.AnimatedVisibility(
                    visible = !isNearBottom && visibleEvents.isNotEmpty(),
                    enter = fadeIn() + slideInVertically { it / 3 },
                    exit = fadeOut() + slideOutVertically { it / 3 },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 14.dp, bottom = 12.dp),
                ) {
                    Surface(
                        color = cs.surfaceContainerHighest,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        shadowElevation = 4.dp,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .clickable {
                                DiaktorHaptics.tick(roomView, roomHapticsEnabled)
                                roomScrollScope.launch {
                                    if (visibleEvents.isNotEmpty()) {
                                        listState.animateScrollToItem(visibleEvents.lastIndex)
                                    }
                                }
                            }
                            .testTag("group_room_jump_to_bottom"),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.ArrowDownward,
                                contentDescription = "Scroll to latest message",
                                tint = cs.onSurface,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }

        // Discussion Cap Banner (`room.activity` bounded -> Continue)
        val boundedDiscussionId = remember(state.activeRoomEvents) {
            GroupRoomHelpers.latestBoundedDiscussionEventId(state.activeRoomEvents)
        }
        if (boundedDiscussionId != null && state.canUseMethod("groups.continue")) {
            Surface(
                color = hermesColors.warnContainer,
                border = BorderStroke(1.dp, hermesColors.warn.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .testTag("group_room_continue_banner"),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Discussion reached its round limit.",
                        style = MaterialTheme.typography.labelMedium,
                        color = hermesColors.onWarnContainer,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = { onContinueDiscussion(boundedDiscussionId) },
                        modifier = Modifier.heightIn(min = 40.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Continue")
                    }
                }
            }
        }

        // Pending Actions (`driver_status.pending_actions`: approval / retry / discard)
        if (state.pendingActions.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                state.pendingActions.take(3).forEach { action ->
                    RoomPendingActionCard(
                        action = action,
                        members = members,
                        canApprove = state.canUseMethod("groups.approve"),
                        canRetry = state.canUseMethod("groups.retry"),
                        canDiscard = state.canUseMethod("groups.discard"),
                        onApprove = { choice -> onApproveTask(action, choice) },
                        onRetry = { onRetryTask(action) },
                        onRequestDiscard = { pendingDiscardAction = action },
                    )
                }
            }
        }

        // Idempotent Retry Banner for unconfirmed Send
        if (state.pendingSendIntent != null || !state.sendError.isNullOrBlank()) {
            Surface(
                color = cs.errorContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = state.sendError ?: "Message delivery unconfirmed.",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onErrorContainer,
                        modifier = Modifier.weight(1f),
                    )
                    if (state.pendingSendIntent != null) {
                        TextButton(onClick = onRetryPendingSend, enabled = !state.isSending) {
                            Text("Retry")
                        }
                        TextButton(onClick = onDismissPendingSend, enabled = !state.isSending) {
                            Text("Edit")
                        }
                    }
                }
            }
        }

        // `@mention` Autocomplete Popover
        val mentionQuery = GroupRoomHelpers.activeMentionQuery(state.composerDraft)
        if (mentionQuery != null && members.isNotEmpty()) {
            val queryLower = mentionQuery.lowercase()
            val showEveryone = "everyone".startsWith(queryLower) || "all".startsWith(queryLower)
            val matchingMembers = members.filter { m ->
                queryLower.isEmpty() ||
                    m.effectiveHandle.lowercase().contains(queryLower) ||
                    m.effectiveLabel.lowercase().contains(queryLower)
            }
            if (showEveryone || matchingMembers.isNotEmpty()) {
                Surface(
                    color = cs.surfaceContainerHigh,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, cs.outlineVariant),
                    shadowElevation = 4.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                        .testTag("group_room_mention_popover"),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 200.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = 4.dp),
                    ) {
                        if (showEveryone) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 44.dp)
                                    .clickable {
                                        onDraftChange(GroupRoomHelpers.applyMentionPick(state.composerDraft, "everyone"))
                                    }
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                                    .testTag("group_room_mention_item_everyone"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Groups,
                                    contentDescription = null,
                                    tint = cs.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "@everyone",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = cs.onSurface,
                                )
                                Text(
                                    text = "All bots in room",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cs.onSurfaceVariant,
                                )
                            }
                        }
                        matchingMembers.forEach { member ->
                            val color = memberAccentColor(member.profile ?: member.effectiveId)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 44.dp)
                                    .clickable {
                                        onDraftChange(
                                            GroupRoomHelpers.applyMentionPick(state.composerDraft, member.effectiveHandle)
                                        )
                                    }
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                                    .testTag("group_room_mention_item_${member.effectiveHandle}"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(color),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = member.effectiveLabel.take(1).uppercase(),
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = com.hermes.android.ui.theme.SkinToColorScheme.bestOnColor(color),
                                    )
                                }
                                Text(
                                    text = "@${member.effectiveHandle}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = cs.onSurface,
                                )
                                Text(
                                    text = member.effectiveLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Composer
        Surface(
            color = cs.surfaceContainerHigh,
            shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
            border = BorderStroke(1.dp, cs.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = GroupRoomHelpers.describeWhoAnswers(state.composerDraft, state.activeRoomState),
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (state.attachments.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        state.attachments.forEach { chip ->
                            Surface(
                                color = cs.surfaceContainerHighest,
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, cs.outlineVariant),
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = chip.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = cs.onSurface,
                                        maxLines = 1,
                                    )
                                    IconButton(
                                        onClick = { onRemoveAttachment(chip.id) },
                                        modifier = Modifier.size(36.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Close,
                                            contentDescription = "Remove attachment",
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                val composerView = LocalView.current
                val composerHapticsEnabled = LocalDiaktorHapticsEnabled.current
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (state.canUseMethod("groups.attachment.upload")) {
                        IconButton(
                            onClick = {
                                DiaktorHaptics.tick(composerView, composerHapticsEnabled)
                                onPickPhotos()
                            },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Image,
                                contentDescription = "Attach photo",
                                tint = cs.onSurfaceVariant,
                            )
                        }
                        IconButton(
                            onClick = {
                                DiaktorHaptics.tick(composerView, composerHapticsEnabled)
                                onPickFiles()
                            },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.AttachFile,
                                contentDescription = "Attach file",
                                tint = cs.onSurfaceVariant,
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 44.dp, max = 140.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(cs.surfaceContainer)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (state.composerDraft.isEmpty()) {
                            Text(
                                text = "Message room (@mention a bot)…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = cs.onSurfaceVariant,
                            )
                        }
                        BasicTextField(
                            value = state.composerDraft,
                            onValueChange = onDraftChange,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = cs.onSurface),
                            cursorBrush = SolidColor(cs.primary),
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("group_room_composer_input"),
                        )
                    }
                    val canSend = (state.composerDraft.isNotBlank() || state.attachments.isNotEmpty()) && !state.isSending
                    IconButton(
                        onClick = {
                            DiaktorHaptics.click(composerView, composerHapticsEnabled)
                            onSend()
                        },
                        enabled = canSend,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(if (canSend) cs.primary else cs.surfaceContainerHighest)
                            .testTag("group_room_send"),
                    ) {
                        if (state.isSending) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = cs.onPrimary,
                                modifier = Modifier.size(18.dp),
                            )
                        } else {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.Send,
                                contentDescription = "Send to room",
                                tint = if (canSend) cs.onPrimary else cs.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }

    // Confirm Discard dialog (side effects are not undone)
    pendingDiscardAction?.let { action ->
        val memberLabel = members.firstOrNull { it.effectiveId == action.memberId }?.effectiveLabel
            ?: action.memberId.ifBlank { "bot" }
        AlertDialog(
            onDismissRequest = { pendingDiscardAction = null },
            title = { Text("Discard pending turn?") },
            text = { Text("Discard $memberLabel's pending turn (${action.taskId})? Any side effects already completed cannot be undone.") },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDiscardAction = null
                        onDiscardTask(action)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = cs.error, contentColor = cs.onError),
                ) {
                    Text("Discard")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDiscardAction = null }) {
                    Text("Cancel")
                }
            },
        )
    }

    if (state.roomSettingsSheetOpen && room != null) {
        GroupRoomSettingsSheet(
            roomName = room.name,
            members = members,
            context = context,
            canRename = state.canUseMethod("groups.rename"),
            canSetContext = state.canUseMethod("groups.context"),
            canDisband = state.canUseMethod("groups.disband"),
            isBusy = state.isUpdatingRoom,
            onDismiss = onDismissSettings,
            onRename = onRenameRoom,
            onUpdateContext = onUpdateContext,
            onDisband = onDisbandRoom,
        )
    }
}

@Composable
private fun RoomMemberStrip(
    members: List<RoomMember>,
    leadMemberId: String?,
    activities: List<RoomMemberActivity>,
    events: List<RoomEvent>,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(cs.surfaceContainerLow)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        members.forEach { member ->
            val id = member.effectiveId
            val color = memberAccentColor(member.profile ?: id)
            val act = activities.firstOrNull { it.memberId == id }
            val outcome = if (act == null) GroupRoomHelpers.memberOutcomeLabel(member, events) else null
            val isLead = !leadMemberId.isNullOrBlank() && (leadMemberId == id || leadMemberId == member.profile)
            val statusText = when {
                act?.status == "running" && !act.tool.isNullOrBlank() -> act.tool!!
                act?.status == "running" -> "Replying…"
                act?.status == "queued" -> "Queued"
                act?.status == "stopping" -> "Stopping"
                outcome != null -> outcome
                else -> null
            }
            Surface(
                color = if (act?.status == "running") cs.primaryContainer else cs.surfaceContainer,
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, if (act?.status == "running") cs.primary else cs.outlineVariant),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(color),
                    )
                    Text(
                        text = buildString {
                            if (isLead) append("★ ")
                            append("@${member.effectiveHandle}")
                            if (!statusText.isNullOrBlank()) append(" · $statusText")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (act?.status == "running") cs.onPrimaryContainer else cs.onSurface,
                        maxLines = 1,
                    )
                }
            }
        }
    }
    HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
}

@Composable
private fun RoomPendingActionCard(
    action: RoomPendingAction,
    members: List<RoomMember>,
    canApprove: Boolean,
    canRetry: Boolean,
    canDiscard: Boolean,
    onApprove: (String) -> Unit,
    onRetry: () -> Unit,
    onRequestDiscard: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current
    val memberLabel = members.firstOrNull { it.effectiveId == action.memberId }?.effectiveLabel
        ?: action.memberId.ifBlank { "Bot" }
    Surface(
        color = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, hermesColors.warn.copy(alpha = 0.6f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("group_room_pending_action_${action.taskId}"),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = if (action.kind == "approval") Icons.Outlined.Shield else Icons.Outlined.WarningAmber,
                    contentDescription = null,
                    tint = hermesColors.warn,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = if (action.kind == "approval") "$memberLabel needs approval" else "$memberLabel turn needs attention",
                    style = MaterialTheme.typography.labelLarge,
                    color = cs.onSurface,
                    modifier = Modifier.weight(1f),
                )
            }
            action.description?.takeIf { it.isNotBlank() }?.let { desc ->
                Text(text = desc, style = MaterialTheme.typography.bodySmall, color = cs.onSurface)
            }
            action.command?.takeIf { it.isNotBlank() }?.let { cmd ->
                Surface(
                    color = cs.surfaceContainer,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, cs.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = cmd,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurface,
                        modifier = Modifier.padding(8.dp),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                if (action.kind == "approval" && canApprove && action.requestId != null) {
                    val allowOnce = action.choices.isEmpty() || "once" in action.choices
                    val allowDeny = action.choices.isEmpty() || "deny" in action.choices
                    if (allowDeny) {
                        OutlinedButton(
                            onClick = { onApprove("deny") },
                            modifier = Modifier.heightIn(min = 44.dp),
                        ) {
                            Text("Deny")
                        }
                    }
                    if (allowOnce) {
                        Button(
                            onClick = { onApprove("once") },
                            modifier = Modifier.heightIn(min = 44.dp),
                        ) {
                            Text("Allow once")
                        }
                    }
                } else {
                    if (canDiscard) {
                        OutlinedButton(
                            onClick = onRequestDiscard,
                            modifier = Modifier.heightIn(min = 44.dp),
                        ) {
                            Text("Discard")
                        }
                    }
                    if (canRetry) {
                        Button(
                            onClick = onRetry,
                            modifier = Modifier.heightIn(min = 44.dp),
                        ) {
                            Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Retry")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RoomTimelineItem(
    event: RoomEvent,
    members: List<RoomMember>,
    downloadedAttachments: Map<String, RoomAttachmentBytes>,
    downloadingAttachmentIds: Set<String>,
    canDownloadAttachments: Boolean,
    onDownloadAttachment: (eventId: String, attachmentId: String) -> Unit,
    onCopyText: (String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current
    val timeLabel = remember(event.createdAt) {
        if (event.createdAt <= 0.0) ""
        else SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date((event.createdAt * 1000.0).toLong()))
    }

    when (event.kind) {
        "message.user" -> {
            val text = event.payload["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val attachments = GroupRoomHelpers.extractAttachmentsFromPayload(event.payload)
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Surface(
                    color = cs.surfaceContainerHigh,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, cs.outlineVariant),
                    modifier = Modifier.widthIn(max = 560.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (text.isNotBlank()) {
                            Text(
                                text = text,
                                style = MaterialTheme.typography.bodyLarge,
                                color = cs.onSurface,
                            )
                        }
                        if (attachments.isNotEmpty()) {
                            RoomAttachmentsRow(
                                eventId = event.eventId,
                                attachments = attachments,
                                downloadedAttachments = downloadedAttachments,
                                downloadingAttachmentIds = downloadingAttachmentIds,
                                canDownload = canDownloadAttachments,
                                onDownload = onDownloadAttachment,
                            )
                        }
                    }
                }
                if (timeLabel.isNotEmpty()) {
                    Text(
                        text = "You · $timeLabel",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
        }
        "message.member" -> {
            val text = event.payload["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val attachments = GroupRoomHelpers.extractAttachmentsFromPayload(event.payload)
            val member = members.firstOrNull {
                it.effectiveId == event.actor.id || (!event.actor.profile.isNullOrBlank() && it.profile == event.actor.profile)
            }
            val label = event.actor.displayName?.takeIf { it.isNotBlank() }
                ?: member?.effectiveLabel
                ?: event.actor.profile
                ?: event.actor.id
            val handle = member?.effectiveHandle ?: event.actor.profile ?: event.actor.id
            val color = memberAccentColor(event.actor.profile ?: event.actor.id)

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(color),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label.take(1).uppercase(),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = com.hermes.android.ui.theme.SkinToColorScheme.bestOnColor(color),
                        )
                    }
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = cs.onSurface,
                    )
                    Text(
                        text = "@$handle",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                    )
                    Spacer(Modifier.weight(1f))
                    if (timeLabel.isNotEmpty()) {
                        Text(
                            text = timeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }
                // Inert Markdown rendering: host MEDIA: / directive cards stay inert in multi-bot rooms.
                if (text.isNotBlank()) {
                    MarkdownContent(
                        text = text,
                        onCopyCode = onCopyText,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 32.dp),
                    )
                }
                if (attachments.isNotEmpty()) {
                    Box(modifier = Modifier.padding(start = 32.dp)) {
                        RoomAttachmentsRow(
                            eventId = event.eventId,
                            attachments = attachments,
                            downloadedAttachments = downloadedAttachments,
                            downloadingAttachmentIds = downloadingAttachmentIds,
                            canDownload = canDownloadAttachments,
                            onDownload = onDownloadAttachment,
                        )
                    }
                }
            }
        }
        else -> {
            val notice = when (event.kind) {
                "room.stop_requested" -> "Stop requested"
                "room.continued" -> "Discussion continued"
                "room.renamed" -> "Room renamed to ${event.payload["name"]?.jsonPrimitive?.contentOrNull.orEmpty()}"
                "room.context_set" -> "Room settings updated"
                "room.disbanded" -> "Room disbanded"
                "room.activity" -> {
                    val st = event.payload["status"]?.jsonPrimitive?.contentOrNull
                    if (st == "bounded") "Discussion paused at round cap" else return
                }
                "turn.failed" -> {
                    val err = event.payload["error"]?.jsonPrimitive?.contentOrNull ?: "Turn failed"
                    "Bot turn failed: $err"
                }
                "turn.deferred" -> {
                    val reason = event.payload["reason"]?.jsonPrimitive?.contentOrNull ?: "unavailable"
                    "Bot turn deferred ($reason)"
                }
                "turn.cancelled" -> "Bot turn stopped"
                "member.unavailable" -> "Member unreachable"
                else -> event.kind
            }
            val isError = event.kind == "turn.failed" || event.kind == "member.unavailable"
            Surface(
                color = if (isError) cs.errorContainer else cs.surfaceContainer,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = if (timeLabel.isNotEmpty()) "$notice · $timeLabel" else notice,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isError) cs.onErrorContainer else cs.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun RoomAttachmentsRow(
    eventId: String,
    attachments: List<RoomAttachmentManifestItem>,
    downloadedAttachments: Map<String, RoomAttachmentBytes>,
    downloadingAttachmentIds: Set<String>,
    canDownload: Boolean,
    onDownload: (eventId: String, attachmentId: String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        attachments.forEach { item ->
            val key = "$eventId:${item.attachmentId}"
            val downloaded = downloadedAttachments[key]
            val loading = key in downloadingAttachmentIds
            if (downloaded != null && item.kind == "image") {
                val bitmap by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(
                    initialValue = null,
                    key1 = downloaded.dataBase64,
                ) {
                    value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                        runCatching {
                            val raw = Base64.decode(downloaded.dataBase64, Base64.DEFAULT)
                            BitmapFactory.decodeByteArray(raw, 0, raw.size)?.asImageBitmap()
                        }.getOrNull()
                    }
                }
                val decodedBitmap = bitmap
                if (decodedBitmap != null) {
                    Image(
                        bitmap = decodedBitmap,
                        contentDescription = item.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .clip(RoundedCornerShape(10.dp)),
                    )
                    return@forEach
                }
            }
            Surface(
                color = cs.surfaceContainer,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, cs.outlineVariant),
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(enabled = canDownload && !loading) {
                        onDownload(eventId, item.attachmentId)
                    },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (loading) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                    } else {
                        Icon(
                            imageVector = if (downloaded != null) Icons.Outlined.Check else Icons.Outlined.Download,
                            contentDescription = null,
                            tint = cs.primary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${(item.size / 1024L).coerceAtLeast(1L)} KB",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateGroupRoomSheet(
    profiles: List<ProfileEntity>,
    seatableProfiles: List<String>?,
    isCreating: Boolean,
    errorMessage: String?,
    onDismiss: () -> Unit,
    onCreate: (
        name: String,
        memberProfiles: List<String>,
        handlesByProfile: Map<String, String>,
        purpose: String,
        routing: String,
        leadProfile: String?,
    ) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val availableProfiles = remember(profiles, seatableProfiles) {
        if (seatableProfiles.isNullOrEmpty()) profiles
        else profiles.filter { it.name in seatableProfiles }
    }
    var roomName by remember { mutableStateOf("") }
    var purpose by remember { mutableStateOf("") }
    var selectedProfiles by remember {
        mutableStateOf(availableProfiles.take(2).map { it.name })
    }
    var routing by remember { mutableStateOf("everyone") }
    var leadProfile by remember { mutableStateOf(selectedProfiles.firstOrNull()) }

    LaunchedEffect(availableProfiles) {
        val validNames = availableProfiles.mapTo(HashSet()) { it.name }
        val filtered = selectedProfiles.filter { it in validNames }
        selectedProfiles = if (filtered.isEmpty() && availableProfiles.isNotEmpty()) {
            availableProfiles.take(2).map { it.name }
        } else {
            filtered
        }
        if (leadProfile !in selectedProfiles) {
            leadProfile = selectedProfiles.firstOrNull()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .testTag("create_group_room_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "New Group Room",
                style = MaterialTheme.typography.titleLarge,
                color = cs.onSurface,
            )
            OutlinedTextField(
                value = roomName,
                onValueChange = { roomName = it },
                label = { Text("Room name") },
                placeholder = { Text("e.g. Architecture Council") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("create_room_name_input"),
            )
            OutlinedTextField(
                value = purpose,
                onValueChange = { purpose = it },
                label = { Text("Purpose (optional)") },
                placeholder = { Text("Shared context all bots see") },
                maxLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                text = "SELECT 2 TO 6 BOTS (${selectedProfiles.size} SELECTED)",
                style = MaterialTheme.typography.labelSmall,
                color = cs.onSurfaceVariant,
            )
            availableProfiles.forEach { profile ->
                val checked = profile.name in selectedProfiles
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            selectedProfiles = if (checked) {
                                selectedProfiles - profile.name
                            } else if (selectedProfiles.size < 6) {
                                selectedProfiles + profile.name
                            } else {
                                selectedProfiles
                            }
                            if (leadProfile !in selectedProfiles) {
                                leadProfile = selectedProfiles.firstOrNull()
                            }
                        }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Checkbox(
                        checked = checked,
                        onCheckedChange = null,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = profile.displayName.ifBlank { profile.name },
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurface,
                        )
                        Text(
                            text = "@${profile.name}",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }
            }
            Text(
                text = "DEFAULT ROUTING",
                style = MaterialTheme.typography.labelSmall,
                color = cs.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("everyone" to "Everyone", "lead" to "Lead bot", "auto" to "Auto").forEach { (mode, label) ->
                    val selected = routing == mode
                    Surface(
                        color = if (selected) cs.primaryContainer else cs.surfaceContainer,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, if (selected) cs.primary else cs.outlineVariant),
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable { routing = mode },
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) cs.onPrimaryContainer else cs.onSurface,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        )
                    }
                }
            }
            if (routing == "lead" && selectedProfiles.isNotEmpty()) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    selectedProfiles.forEach { p ->
                        val isLead = leadProfile == p
                        Surface(
                            color = if (isLead) cs.secondaryContainer else cs.surfaceContainer,
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, if (isLead) cs.secondary else cs.outlineVariant),
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { leadProfile = p },
                        ) {
                            Text(
                                text = "@$p",
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }
            errorMessage?.takeIf { it.isNotBlank() }?.let { err ->
                Text(text = err, style = MaterialTheme.typography.bodySmall, color = cs.error)
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
            ) {
                TextButton(onClick = onDismiss, enabled = !isCreating) {
                    Text("Cancel")
                }
                Button(
                    onClick = {
                        onCreate(
                            roomName,
                            selectedProfiles,
                            selectedProfiles.associateWith { it },
                            purpose,
                            routing,
                            leadProfile,
                        )
                    },
                    enabled = !isCreating && roomName.isNotBlank() && selectedProfiles.size in 2..6,
                    modifier = Modifier.testTag("create_room_submit"),
                ) {
                    if (isCreating) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text("Create Room")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GroupRoomSettingsSheet(
    roomName: String,
    members: List<RoomMember>,
    context: com.hermes.android.protocol.model.RoomContext?,
    canRename: Boolean,
    canSetContext: Boolean,
    canDisband: Boolean,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onRename: (String) -> Unit,
    onUpdateContext: (purpose: String, notes: String, routing: String, leadMemberId: String?) -> Unit,
    onDisband: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var editedName by remember(roomName) { mutableStateOf(roomName) }
    var purpose by remember(context) { mutableStateOf(context?.purpose.orEmpty()) }
    var notes by remember(context) { mutableStateOf(context?.notes.orEmpty()) }
    var routing by remember(context) { mutableStateOf(context?.routing ?: "everyone") }
    var leadId by remember(context, members) {
        mutableStateOf(context?.leadMemberId?.takeIf { it.isNotBlank() } ?: members.firstOrNull()?.effectiveId)
    }
    var confirmDisband by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(text = "Room Settings", style = MaterialTheme.typography.titleLarge)
            if (canRename) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = editedName,
                        onValueChange = { editedName = it },
                        label = { Text("Room name") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = { onRename(editedName) },
                        enabled = !isBusy && editedName.isNotBlank() && editedName.trim() != roomName,
                    ) {
                        Text("Rename")
                    }
                }
            }
            if (canSetContext) {
                OutlinedTextField(
                    value = purpose,
                    onValueChange = { purpose = it },
                    label = { Text("Purpose") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Shared notes") },
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(text = "ROUTING", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("everyone" to "Everyone", "lead" to "Lead", "auto" to "Auto").forEach { (mode, label) ->
                        val selected = routing == mode
                        Surface(
                            color = if (selected) cs.primaryContainer else cs.surfaceContainer,
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, if (selected) cs.primary else cs.outlineVariant),
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { routing = mode },
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
                if (routing == "lead" && members.isNotEmpty()) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        members.forEach { m ->
                            val isLead = leadId == m.effectiveId
                            Surface(
                                color = if (isLead) cs.secondaryContainer else cs.surfaceContainer,
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, if (isLead) cs.secondary else cs.outlineVariant),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable { leadId = m.effectiveId },
                            ) {
                                Text(
                                    text = "@${m.effectiveHandle}",
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }
                }
                Button(
                    onClick = { onUpdateContext(purpose, notes, routing, leadId) },
                    enabled = !isBusy,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Save Context & Routing")
                }
            }
            if (canDisband) {
                HorizontalDivider()
                OutlinedButton(
                    onClick = { confirmDisband = true },
                    enabled = !isBusy,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = cs.error),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                ) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Disband Group Room")
                }
            } else {
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    if (confirmDisband) {
        AlertDialog(
            onDismissRequest = { confirmDisband = false },
            title = { Text("Disband \"$roomName\"?") },
            text = { Text("This stops all room work and permanently tombstones this group room.") },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDisband = false
                        onDisband()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = cs.error, contentColor = cs.onError),
                ) {
                    Text("Disband")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDisband = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}
