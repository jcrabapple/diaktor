package com.hermes.android.ui.shell

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material.icons.outlined.ViewKanban
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hermes.android.R
import com.hermes.android.database.entity.ProfileEntity
import com.hermes.android.database.entity.ServerEntity
import com.hermes.android.database.entity.SessionEntity
import com.hermes.android.protocol.ws.ConnectionState
import com.hermes.android.ui.state.WorkspaceDestination
import com.hermes.android.ui.theme.LocalHermesColors
import kotlin.math.abs

private enum class DrawerTab { CHATS, BOTS, TOOLS }
private enum class SessionFilter { ALL, RUNNING, NEEDS_YOU, ARCHIVED }

private val BOT_AVATAR_PALETTE = listOf(
    Color(0xFF3B82F6), // Cobalt
    Color(0xFFF59E0B), // Amber
    Color(0xFF8B5CF6), // Violet
    Color(0xFF06B6D4), // Cyan
    Color(0xFF10B981), // Emerald
    Color(0xFFEC4899), // Rose
)

/**
 * Redesigned Diaktor Sidebar / Navigation Drawer (inspired by Kyllene's `sidebar.jpg` & `bots.jpg`):
 * - Brand header with Diaktor wing badge, live host health dot, and Settings icon
 * - Segmented `[ Chats ] | [ Bots ]` switcher
 * - `Chats`: Pill search, 2×3 quick-destination tiles, `All | Running | Needs you` filters, rich session rows
 * - `Bots`: Triage banner for pending approvals + 2-column Bot Cards grid
 * - Pinned bottom `+ New chat` pill button + Workspace Hub button
 */
@Composable
fun SessionAndBotRosterContent(
    activeServer: ServerEntity?,
    profiles: List<ProfileEntity>,
    activeProfileName: String,
    sessions: List<SessionEntity>,
    activeSessionId: String?,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onNewChat: () -> Unit,
    onSelectSession: (String) -> Unit,
    onOpenBotChat: (ProfileEntity) -> Unit,
    onOpenPairing: () -> Unit,
    onOpenSettings: () -> Unit,
    connectionState: ConnectionState = ConnectionState.Disconnected,
    onNavigateWorkspace: ((WorkspaceDestination) -> Unit)? = null,
    onOpenWorkspaceHub: (() -> Unit)? = null,
    onArchiveSession: ((sessionId: String, archived: Boolean) -> Unit)? = null,
    onPinSession: ((sessionId: String, pinned: Boolean) -> Unit)? = null,
    onDeleteSession: ((sessionId: String) -> Unit)? = null,
    draftSessionIds: Set<String> = emptySet(),
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current
    var activeTab by remember { mutableStateOf(DrawerTab.CHATS) }
    var sessionFilter by remember { mutableStateOf(SessionFilter.ALL) }
    var pendingDeleteSession by remember { mutableStateOf<SessionEntity?>(null) }
    var undoArchiveEntry by remember { mutableStateOf<Triple<String, String, Boolean>?>(null) }

    LaunchedEffect(undoArchiveEntry) {
        if (undoArchiveEntry != null) {
            kotlinx.coroutines.delay(5_000L)
            undoArchiveEntry = null
        }
    }

    val handleArchiveWithUndo: ((sessionId: String, archived: Boolean) -> Unit)? = onArchiveSession?.let { cb ->
        { sid, archived ->
            val title = sessions.firstOrNull { it.sessionId == sid }?.title?.ifBlank { "Chat" } ?: "Chat"
            cb(sid, archived)
            undoArchiveEntry = Triple(sid, title, archived)
        }
    }

    val healthColor = when (connectionState) {
        is ConnectionState.Connected -> hermesColors.ok
        is ConnectionState.Connecting,
        is ConnectionState.Reconnecting,
        is ConnectionState.ProbingEndpoints -> hermesColors.warn
        else -> cs.error
    }

    val visibleSessions = remember(sessions) {
        sessions.filterNot { s ->
            val isCronSession = s.source.equals("cron", ignoreCase = true) ||
                s.source?.startsWith("cron:", ignoreCase = true) == true
            val isEmptyOffline = com.hermes.android.database.LocalSessionIds.isOfflinePlaceholder(s.sessionId) &&
                s.messageCount == 0 &&
                s.preview.isBlank()
            isCronSession || isEmptyOffline
        }
    }
    val attentionBots = remember(profiles) { profiles.filter { it.openRequestCount > 0 } }
    val totalNeedsYou = profiles.sumOf { it.openRequestCount } + visibleSessions.count { !it.isArchived && it.unread }
    val runningSessionsCount = visibleSessions.count { !it.isArchived && it.isRunning }
    val archivedSessionsCount = visibleSessions.count { it.isArchived }

    val filteredSessions = remember(visibleSessions, searchQuery, sessionFilter) {
        visibleSessions.filter { session ->
            val matchesQuery = searchQuery.isBlank() ||
                session.title.contains(searchQuery, ignoreCase = true) ||
                session.preview.contains(searchQuery, ignoreCase = true)
            val matchesFilter = when (sessionFilter) {
                SessionFilter.ALL -> !session.isArchived
                SessionFilter.RUNNING -> !session.isArchived && session.isRunning
                SessionFilter.NEEDS_YOU -> !session.isArchived && (session.unread || session.isRunning)
                SessionFilter.ARCHIVED -> session.isArchived
            }
            matchesQuery && matchesFilter
        }
    }

    Column(
        modifier = modifier
            .fillMaxHeight()
            .background(cs.surfaceContainerLow)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        // 1. Brand Header: Diaktor wing emblem + Host switcher + Settings gear
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                color = cs.surfaceContainerHighest,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.6f)),
                modifier = Modifier.size(38.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_launcher_foreground),
                        contentDescription = "Diaktor",
                        modifier = Modifier.size(38.dp),
                    )
                }
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onOpenPairing)
                    .padding(vertical = 2.dp),
            ) {
                Text(
                    text = "Diaktor",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = cs.onSurface,
                    maxLines = 1,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(healthColor),
                    )
                    Text(
                        text = activeServer?.serverName?.ifBlank { "Hermes" } ?: "Pair a host",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Icon(
                        imageVector = Icons.Outlined.KeyboardArrowDown,
                        contentDescription = "Switch host",
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier
                    .size(44.dp)
                    .testTag("drawer_settings_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Settings,
                    contentDescription = "Settings",
                    tint = cs.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        // 2. Segmented [ Chats | Bots | Tools ] Pill Switcher
        Surface(
            color = cs.surfaceContainer,
            shape = RoundedCornerShape(999.dp),
            border = BorderStroke(1.dp, cs.outlineVariant),
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
                .testTag("drawer_mode_switcher"),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                DrawerSegmentTab(
                    label = "Chats",
                    selected = activeTab == DrawerTab.CHATS,
                    onClick = { activeTab = DrawerTab.CHATS },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("drawer_tab_chats"),
                )
                if (profiles.isNotEmpty()) {
                    val botsLabel = if (totalNeedsYou > 0) "Bots · $totalNeedsYou" else "Bots"
                    DrawerSegmentTab(
                        label = botsLabel,
                        selected = activeTab == DrawerTab.BOTS,
                        onClick = { activeTab = DrawerTab.BOTS },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("drawer_tab_bots"),
                    )
                }
                if (onNavigateWorkspace != null) {
                    DrawerSegmentTab(
                        label = "Tools",
                        selected = activeTab == DrawerTab.TOOLS,
                        onClick = { activeTab = DrawerTab.TOOLS },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("drawer_tab_tools"),
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        // 3. Body Content
        when {
            activeTab == DrawerTab.BOTS && profiles.isNotEmpty() -> {
                BotsTabBody(
                    profiles = profiles,
                    activeProfileName = activeProfileName,
                    onOpenBotChat = onOpenBotChat,
                    modifier = Modifier.weight(1f),
                )
            }
            activeTab == DrawerTab.TOOLS && onNavigateWorkspace != null -> {
                ToolsTabBody(
                    onNavigateWorkspace = onNavigateWorkspace,
                    modifier = Modifier.weight(1f),
                )
            }
            else -> {
                ChatsTabBody(
                    activeProfileName = activeProfileName,
                    searchQuery = searchQuery,
                    onSearchQueryChange = onSearchQueryChange,
                    sessionFilter = sessionFilter,
                    onSelectFilter = { sessionFilter = it },
                    runningCount = runningSessionsCount,
                    needsYouCount = totalNeedsYou,
                    archivedCount = archivedSessionsCount,
                    attentionBots = attentionBots,
                    onOpenBotChat = onOpenBotChat,
                    sessions = filteredSessions,
                    activeSessionId = activeSessionId,
                    onSelectSession = onSelectSession,
                    onArchiveSession = handleArchiveWithUndo,
                    onPinSession = onPinSession,
                    onRequestDeleteSession = if (onDeleteSession != null) { s -> pendingDeleteSession = s } else null,
                    onNavigateWorkspace = onNavigateWorkspace,
                    draftSessionIds = draftSessionIds,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        val toDelete = pendingDeleteSession
        if (toDelete != null && onDeleteSession != null) {
            AlertDialog(
                onDismissRequest = { pendingDeleteSession = null },
                title = { Text("Delete chat?") },
                text = {
                    Text(
                        "Permanently delete \"${toDelete.title.ifBlank { "Untitled Chat" }}\"? This cannot be undone."
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            val id = toDelete.sessionId
                            pendingDeleteSession = null
                            onDeleteSession(id)
                        },
                        modifier = Modifier.testTag("confirm_delete_session_button"),
                    ) {
                        Text("Delete", color = cs.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { pendingDeleteSession = null }) {
                        Text("Cancel")
                    }
                },
                modifier = Modifier.testTag("delete_session_dialog"),
            )
        }

        val undoEntry = undoArchiveEntry
        if (undoEntry != null && onArchiveSession != null) {
            val (undoSid, undoTitle, wasArchived) = undoEntry
            Surface(
                color = cs.inverseSurface,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .testTag("drawer_undo_banner"),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = if (wasArchived) "Archived \"$undoTitle\"" else "Restored \"$undoTitle\"",
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.inverseOnSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = {
                            undoArchiveEntry = null
                            onArchiveSession(undoSid, !wasArchived)
                        },
                        modifier = Modifier.testTag("drawer_undo_button"),
                    ) {
                        Text("Undo", color = cs.inversePrimary)
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // 4. Pinned Bottom Action Bar: Full-width primary "+ New chat" pill
        Button(
            onClick = onNewChat,
            shape = RoundedCornerShape(999.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = cs.primary,
                contentColor = cs.onPrimary,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("drawer_new_chat_button"),
        ) {
            Icon(
                imageVector = Icons.Outlined.Edit,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "New chat",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            )
        }
    }
}

@Composable
private fun DrawerSegmentTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        color = if (selected) cs.surfaceContainerHighest else Color.Transparent,
        shape = RoundedCornerShape(999.dp),
        modifier = modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                ),
                color = if (selected) cs.onSurface else cs.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatsTabBody(
    activeProfileName: String,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    sessionFilter: SessionFilter,
    onSelectFilter: (SessionFilter) -> Unit,
    runningCount: Int,
    needsYouCount: Int,
    archivedCount: Int,
    attentionBots: List<ProfileEntity> = emptyList(),
    onOpenBotChat: ((ProfileEntity) -> Unit)? = null,
    sessions: List<SessionEntity>,
    activeSessionId: String?,
    onSelectSession: (String) -> Unit,
    onArchiveSession: ((sessionId: String, archived: Boolean) -> Unit)?,
    onPinSession: ((sessionId: String, pinned: Boolean) -> Unit)? = null,
    onRequestDeleteSession: ((SessionEntity) -> Unit)?,
    onNavigateWorkspace: ((WorkspaceDestination) -> Unit)?,
    draftSessionIds: Set<String> = emptySet(),
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Sleek Pill Search Field
        Surface(
            color = cs.surfaceContainer,
            shape = RoundedCornerShape(999.dp),
            border = BorderStroke(1.dp, cs.outlineVariant),
            modifier = Modifier
                .fillMaxWidth()
                .height(42.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                    tint = cs.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = "Search chats",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = onSearchQueryChange,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodySmall.copy(color = cs.onSurface),
                        cursorBrush = SolidColor(cs.primary),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (searchQuery.isNotEmpty()) {
                    IconButton(
                        onClick = { onSearchQueryChange("") },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Clear search",
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }

        // Compact primary top-level shortcuts (Home & Kanban); full control plane lives in the Tools tab
        if (onNavigateWorkspace != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                QuickDestTile(
                    icon = Icons.Outlined.Home,
                    label = "Home",
                    onClick = { onNavigateWorkspace(WorkspaceDestination.HOME) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("drawer_tile_HOME"),
                )
                QuickDestTile(
                    icon = Icons.Outlined.ViewKanban,
                    label = "Kanban",
                    onClick = { onNavigateWorkspace(WorkspaceDestination.KANBAN) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("drawer_tile_KANBAN"),
                )
            }
        }

        // Live Status Filter Pills (All | Running | Needs you)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FilterStatusChip(
                label = "All",
                count = null,
                selected = sessionFilter == SessionFilter.ALL,
                onClick = { onSelectFilter(SessionFilter.ALL) },
            )
            FilterStatusChip(
                label = "Running",
                count = runningCount.takeIf { it > 0 },
                selected = sessionFilter == SessionFilter.RUNNING,
                onClick = { onSelectFilter(SessionFilter.RUNNING) },
            )
            FilterStatusChip(
                label = "Needs you",
                count = needsYouCount.takeIf { it > 0 },
                selected = sessionFilter == SessionFilter.NEEDS_YOU,
                onClick = { onSelectFilter(SessionFilter.NEEDS_YOU) },
            )
            if (archivedCount > 0 || sessionFilter == SessionFilter.ARCHIVED) {
                FilterStatusChip(
                    label = "Archived",
                    count = archivedCount.takeIf { it > 0 },
                    selected = sessionFilter == SessionFilter.ARCHIVED,
                    onClick = { onSelectFilter(SessionFilter.ARCHIVED) },
                    modifier = Modifier.testTag("drawer_filter_archived"),
                )
            }
        }

        // Session List (with top "Needs You" priority section + smart collapsible Pinned section)
        val showNeedsYouBucket = searchQuery.isBlank() && sessionFilter == SessionFilter.ALL
        val needsYouSessions = remember(sessions, showNeedsYouBucket) {
            if (showNeedsYouBucket) sessions.filter { it.unread && !it.isArchived } else emptyList()
        }
        val needsYouIds = remember(needsYouSessions) { needsYouSessions.map { it.sessionId }.toSet() }
        val hasNeedsYouSection = showNeedsYouBucket && (attentionBots.isNotEmpty() || needsYouSessions.isNotEmpty())

        if (sessions.isEmpty() && !hasNeedsYouSection) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = when {
                        searchQuery.isNotBlank() -> "No matching chats."
                        sessionFilter == SessionFilter.ARCHIVED -> "No archived chats."
                        else -> "No conversations yet on $activeProfileName."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
            }
        } else {
            var pinnedCollapsed by remember { mutableStateOf(false) }
            val remainingSessions = remember(sessions, needsYouIds) {
                if (needsYouIds.isEmpty()) sessions else sessions.filterNot { it.sessionId in needsYouIds }
            }
            val pinnedSessions = remember(remainingSessions, searchQuery) {
                if (searchQuery.isNotBlank()) emptyList() else remainingSessions.filter { it.isPinned }
            }
            val visiblePinned = remember(pinnedSessions, pinnedCollapsed, activeSessionId) {
                if (!pinnedCollapsed) {
                    pinnedSessions
                } else {
                    pinnedSessions.filter { s ->
                        s.sessionId == activeSessionId || s.isRunning || s.unread
                    }
                }
            }
            val regularSessions = remember(remainingSessions, searchQuery) {
                if (searchQuery.isNotBlank()) remainingSessions else remainingSessions.filterNot { it.isPinned }
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (hasNeedsYouSection) {
                    item(key = "hdr_needs_you") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                                .testTag("drawer_needs_you_section"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(hermesColors.warn),
                            )
                            Text(
                                text = "NEEDS YOU · ${attentionBots.sumOf { it.openRequestCount } + needsYouSessions.size}",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = hermesColors.warn,
                            )
                        }
                    }
                    items(attentionBots, key = { "needs_bot:${it.name}" }) { bot ->
                        Surface(
                            color = hermesColors.warnContainer,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, hermesColors.warn.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onOpenBotChat?.invoke(bot) }
                                .testTag("drawer_needs_you_bot_${bot.name}"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Shield,
                                    contentDescription = null,
                                    tint = hermesColors.warn,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = bot.displayName.ifBlank { bot.name },
                                    style = MaterialTheme.typography.labelLarge,
                                    color = hermesColors.onWarnContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = "${bot.openRequestCount} waiting",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = hermesColors.warn,
                                )
                            }
                        }
                    }
                    items(needsYouSessions, key = { "needs_sess:${it.profileName}:${it.sessionId}" }) { session ->
                        SessionDrawerRow(
                            session = session,
                            selected = session.sessionId == activeSessionId,
                            hasDraft = session.sessionId in draftSessionIds,
                            onSelectSession = onSelectSession,
                            onArchiveSession = onArchiveSession,
                            onPinSession = onPinSession,
                            onRequestDeleteSession = onRequestDeleteSession,
                        )
                    }
                }
                if (pinnedSessions.isNotEmpty()) {
                    item(key = "hdr_pinned_sessions") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { pinnedCollapsed = !pinnedCollapsed }
                                .padding(horizontal = 6.dp, vertical = 6.dp)
                                .testTag("drawer_pinned_header"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "PINNED · ${pinnedSessions.size}",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = cs.onSurfaceVariant,
                            )
                            Icon(
                                imageVector = if (pinnedCollapsed) Icons.Outlined.ChevronRight else Icons.Outlined.KeyboardArrowDown,
                                contentDescription = if (pinnedCollapsed) "Expand pinned chats" else "Collapse pinned chats",
                                tint = cs.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    items(visiblePinned, key = { "pin:${it.profileName}:${it.sessionId}" }) { session ->
                        SessionDrawerRow(
                            session = session,
                            selected = session.sessionId == activeSessionId,
                            hasDraft = session.sessionId in draftSessionIds,
                            onSelectSession = onSelectSession,
                            onArchiveSession = onArchiveSession,
                            onPinSession = onPinSession,
                            onRequestDeleteSession = onRequestDeleteSession,
                        )
                    }
                }
                items(regularSessions, key = { "${it.profileName}:${it.sessionId}" }) { session ->
                    SessionDrawerRow(
                        session = session,
                        selected = session.sessionId == activeSessionId,
                        hasDraft = session.sessionId in draftSessionIds,
                        onSelectSession = onSelectSession,
                        onArchiveSession = onArchiveSession,
                        onPinSession = onPinSession,
                        onRequestDeleteSession = onRequestDeleteSession,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun SessionDrawerRow(
    session: SessionEntity,
    selected: Boolean,
    hasDraft: Boolean = false,
    onSelectSession: (String) -> Unit,
    onArchiveSession: ((sessionId: String, archived: Boolean) -> Unit)?,
    onPinSession: ((sessionId: String, pinned: Boolean) -> Unit)? = null,
    onRequestDeleteSession: ((SessionEntity) -> Unit)?,
) {
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current
    var menuExpanded by remember(session.sessionId) { mutableStateOf(false) }
    val hasActions = onArchiveSession != null || onPinSession != null || onRequestDeleteSession != null
    val activeAttention = session.isRunning || session.unread

    val rowSurface: @Composable () -> Unit = {
        Surface(
            color = if (selected) cs.surfaceContainerHigh else cs.surfaceContainerLow,
            shape = RoundedCornerShape(12.dp),
            border = if (selected) BorderStroke(1.dp, cs.outlineVariant) else null,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .clip(RoundedCornerShape(12.dp))
                .combinedClickable(
                    onClick = { onSelectSession(session.sessionId) },
                    onLongClick = if (hasActions) { { menuExpanded = true } } else null,
                )
                .testTag("drawer_session_row_${session.sessionId}"),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = if (hasActions) 4.dp else 10.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Status icon circle
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                session.isRunning -> cs.primary.copy(alpha = 0.16f)
                                session.unread -> hermesColors.warnContainer
                                else -> cs.surfaceContainerHighest
                            }
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (session.isRunning) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = cs.primary,
                            modifier = Modifier.size(14.dp),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.Chat,
                            contentDescription = null,
                            tint = when {
                                session.unread -> hermesColors.warn
                                selected -> cs.primary
                                else -> cs.onSurfaceVariant
                            },
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = session.title.ifBlank { "Untitled Chat" },
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = if (selected || activeAttention) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val subtitle = when {
                        session.isRunning -> "Running"
                        session.unread -> "New reply"
                        hasDraft -> "Draft"
                        session.preview.isNotBlank() -> session.preview
                        else -> null
                    }
                    if (subtitle != null) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = when {
                                session.isRunning -> cs.primary
                                session.unread -> hermesColors.warn
                                hasDraft -> cs.tertiary
                                else -> cs.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Text(
                    text = formatRelativeAge(session.lastActiveAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant,
                )
                if (hasActions) {
                    Box {
                        IconButton(
                            onClick = { menuExpanded = true },
                            modifier = Modifier
                                .size(32.dp)
                                .testTag("session_row_menu_${session.sessionId}"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.MoreVert,
                                contentDescription = "Chat options",
                                tint = cs.onSurfaceVariant,
                                modifier = Modifier.size(17.dp),
                            )
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                        ) {
                            if (onPinSession != null) {
                                DropdownMenuItem(
                                    text = { Text(if (session.isPinned) "Unpin" else "Pin") },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Outlined.PushPin,
                                            contentDescription = null,
                                        )
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        onPinSession(session.sessionId, !session.isPinned)
                                    },
                                    modifier = Modifier.testTag("session_action_pin_${session.sessionId}"),
                                )
                            }
                            if (onArchiveSession != null) {
                                DropdownMenuItem(
                                    text = { Text(if (session.isArchived) "Unarchive" else "Archive") },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = if (session.isArchived) {
                                                Icons.Outlined.Unarchive
                                            } else {
                                                Icons.Outlined.Archive
                                            },
                                            contentDescription = null,
                                        )
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        onArchiveSession(session.sessionId, !session.isArchived)
                                    },
                                    modifier = Modifier.testTag("session_action_archive_${session.sessionId}"),
                                )
                            }
                            if (onRequestDeleteSession != null) {
                                DropdownMenuItem(
                                    text = { Text("Delete", color = cs.error) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Outlined.DeleteOutline,
                                            contentDescription = null,
                                            tint = cs.error,
                                        )
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        onRequestDeleteSession(session)
                                    },
                                    modifier = Modifier.testTag("session_action_delete_${session.sessionId}"),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (onPinSession != null || onArchiveSession != null) {
        val dismissState = rememberSwipeToDismissBoxState(
            confirmValueChange = { target ->
                when (target) {
                    SwipeToDismissBoxValue.StartToEnd -> {
                        onPinSession?.invoke(session.sessionId, !session.isPinned)
                        false
                    }
                    SwipeToDismissBoxValue.EndToStart -> {
                        onArchiveSession?.invoke(session.sessionId, !session.isArchived)
                        false
                    }
                    SwipeToDismissBoxValue.Settled -> false
                }
            }
        )
        SwipeToDismissBox(
            state = dismissState,
            enableDismissFromStartToEnd = onPinSession != null,
            enableDismissFromEndToStart = onArchiveSession != null,
            backgroundContent = {
                val direction = dismissState.dismissDirection
                val bgColor = when (direction) {
                    SwipeToDismissBoxValue.StartToEnd -> cs.primaryContainer
                    SwipeToDismissBoxValue.EndToStart -> cs.secondaryContainer
                    SwipeToDismissBoxValue.Settled -> Color.Transparent
                }
                val align = if (direction == SwipeToDismissBoxValue.StartToEnd) Alignment.CenterStart else Alignment.CenterEnd
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(bgColor)
                        .padding(horizontal = 16.dp),
                    contentAlignment = align,
                ) {
                    when (direction) {
                        SwipeToDismissBoxValue.StartToEnd -> Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.PushPin,
                                contentDescription = null,
                                tint = cs.onPrimaryContainer,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = if (session.isPinned) "Unpin" else "Pin",
                                style = MaterialTheme.typography.labelMedium,
                                color = cs.onPrimaryContainer,
                            )
                        }
                        SwipeToDismissBoxValue.EndToStart -> Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = if (session.isArchived) "Unarchive" else "Archive",
                                style = MaterialTheme.typography.labelMedium,
                                color = cs.onSecondaryContainer,
                            )
                            Icon(
                                imageVector = if (session.isArchived) Icons.Outlined.Unarchive else Icons.Outlined.Archive,
                                contentDescription = null,
                                tint = cs.onSecondaryContainer,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        SwipeToDismissBoxValue.Settled -> Unit
                    }
                }
            },
            content = { rowSurface() },
        )
    } else {
        rowSurface()
    }
}

@Composable
private fun BotsTabBody(
    profiles: List<ProfileEntity>,
    activeProfileName: String,
    onOpenBotChat: (ProfileEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current
    val attentionBot = profiles.firstOrNull { it.openRequestCount > 0 }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .testTag("bot_roster_section"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Triage banner if any bot needs approval/attention
        if (attentionBot != null) {
            Surface(
                color = hermesColors.warnContainer,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, hermesColors.warn.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onOpenBotChat(attentionBot) },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Shield,
                        contentDescription = null,
                        tint = hermesColors.warn,
                        modifier = Modifier.size(22.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${attentionBot.displayName.ifBlank { attentionBot.name }} needs you",
                            style = MaterialTheme.typography.labelLarge,
                            color = hermesColors.onWarnContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${attentionBot.openRequestCount} pending approval",
                            style = MaterialTheme.typography.labelSmall,
                            color = hermesColors.onWarnContainer.copy(alpha = 0.8f),
                        )
                    }
                    Surface(
                        color = cs.onSurface,
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(
                            text = "Review",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = cs.surface,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
            }
        }

        Text(
            text = "BOTS & PROFILES",
            style = MaterialTheme.typography.labelSmall,
            color = cs.onSurfaceVariant,
        )

        // 2-column Bot Cards grid
        val rows = profiles.chunked(2)
        for (pair in rows) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (profile in pair) {
                    BotProfileCard(
                        profile = profile,
                        isSelected = profile.name == activeProfileName,
                        onClick = { onOpenBotChat(profile) },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (pair.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun BotProfileCard(
    profile: ProfileEntity,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current
    val avatarColor = BOT_AVATAR_PALETTE[abs(profile.name.hashCode()) % BOT_AVATAR_PALETTE.size]
    val nowMs = System.currentTimeMillis()
    val isWorking = !profile.workerSessionId.isNullOrBlank() &&
        profile.updatedAt > 0L &&
        (nowMs - profile.updatedAt) in -60_000L..180_000L
    val needsApproval = profile.openRequestCount > 0

    Surface(
        color = if (isSelected) cs.surfaceContainerHigh else cs.surfaceContainer,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, if (isSelected) cs.primary else cs.outlineVariant),
        modifier = modifier
            .heightIn(min = 108.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("bot_roster_row_${profile.name}"),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(avatarColor),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = profile.displayName.ifBlank { profile.name }.take(1).uppercase(),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                    )
                }
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                needsApproval -> hermesColors.warn
                                isWorking -> cs.primary
                                isSelected -> hermesColors.ok
                                else -> cs.outlineVariant
                            }
                        ),
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = profile.displayName.ifBlank { profile.name },
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val statusLabel = when {
                    needsApproval -> "Needs approval"
                    isWorking -> "Working…"
                    !profile.model.isNullOrBlank() -> profile.model!!.substringAfterLast('/')
                    else -> "Bot Chat"
                }
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = when {
                        needsApproval -> hermesColors.warn
                        isWorking -> cs.primary
                        else -> cs.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ToolsTabBody(
    onNavigateWorkspace: (WorkspaceDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val sections = remember {
        listOf(
            "OVERVIEW" to listOf(
                Triple(WorkspaceDestination.HOME, Icons.Outlined.Home, "Now board & active bots"),
                Triple(WorkspaceDestination.KANBAN, Icons.Outlined.ViewKanban, "Tasks & agent board"),
            ),
            "PROFILE & AUTOMATION" to listOf(
                Triple(WorkspaceDestination.CRON, Icons.Outlined.Schedule, "Scheduled jobs & runs"),
                Triple(WorkspaceDestination.SKILLS_MCP, Icons.Outlined.Extension, "Skills, MCP & plugins"),
                Triple(WorkspaceDestination.MEMORY, Icons.Outlined.Memory, "MEMORY.md, USER.md & providers"),
                Triple(WorkspaceDestination.STARMAP, Icons.Outlined.Hub, "Skills & memory graph"),
            ),
            "SYSTEM & INSIGHTS" to listOf(
                Triple(WorkspaceDestination.ANALYTICS, Icons.Outlined.BarChart, "Token usage & billing"),
                Triple(WorkspaceDestination.LOGS, Icons.Outlined.Description, "Agent & gateway logs"),
                Triple(WorkspaceDestination.CONNECTORS, Icons.Outlined.Link, "Messaging & webhooks"),
                Triple(WorkspaceDestination.SETTINGS, Icons.Outlined.Settings, "Theme, skins & hosts"),
            ),
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .testTag("drawer_tools_section"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        for ((sectionTitle, items) in sections) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = sectionTitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                Surface(
                    color = cs.surfaceContainer,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, cs.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        items.forEachIndexed { idx, (dest, icon, subtitle) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 50.dp)
                                    .clickable { onNavigateWorkspace(dest) }
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                                    .testTag("drawer_tile_${dest.name}"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    tint = cs.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = dest.title,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = cs.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = subtitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = cs.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Outlined.ChevronRight,
                                    contentDescription = null,
                                    tint = cs.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            if (idx < items.lastIndex) {
                                HorizontalDivider(
                                    thickness = 0.5.dp,
                                    color = cs.outlineVariant.copy(alpha = 0.5f),
                                    modifier = Modifier.padding(start = 40.dp, end = 12.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickDestTile(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        color = cs.surfaceContainer,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = cs.primary,
                modifier = Modifier.size(17.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun FilterStatusChip(
    label: String,
    count: Int?,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        color = if (selected) cs.onSurface else cs.surfaceContainer,
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, if (selected) cs.onSurface else cs.outlineVariant),
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                ),
                color = if (selected) cs.surface else cs.onSurface,
            )
            if (count != null) {
                Text(
                    text = count.toString(),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = if (selected) cs.surface else cs.primary,
                )
            }
        }
    }
}

private fun formatRelativeAge(timestampMs: Long): String {
    if (timestampMs <= 0L) return ""
    val diffSec = ((System.currentTimeMillis() - timestampMs) / 1_000L).coerceAtLeast(0L)
    return when {
        diffSec < 60L -> "now"
        diffSec < 3_600L -> "${diffSec / 60L}m"
        diffSec < 86_400L -> "${diffSec / 3_600L}h"
        else -> "${diffSec / 86_400L}d"
    }
}
