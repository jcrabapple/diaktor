package com.hermes.android.ui.shell

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Tune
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
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hermes.android.R
import com.hermes.android.database.entity.ProfileEntity
import com.hermes.android.database.entity.ServerEntity
import com.hermes.android.database.entity.SessionEntity
import com.hermes.android.protocol.model.ProjectTreeNode
import com.hermes.android.protocol.model.Room
import com.hermes.android.protocol.ws.ConnectionState
import com.hermes.android.ui.components.DiaktorHaptics
import com.hermes.android.ui.components.LocalDiaktorHapticsEnabled
import com.hermes.android.ui.controlplane.BotAvatarEncoder
import com.hermes.android.ui.state.ProjectsUiState
import com.hermes.android.ui.state.WorkspaceDestination
import com.hermes.android.ui.theme.LocalHermesColors
import com.hermes.android.ui.theme.LocalReducedMotion
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private enum class DrawerTab { CHATS, BOTS, TOOLS }
private enum class SessionFilter { ALL, RUNNING, NEEDS_YOU, ARCHIVED }

internal enum class SessionSubtitleKind {
    RUNNING,
    UNREAD,
    DRAFT,
    PREVIEW,
}

internal data class SessionDrawerDisplayText(
    val title: String,
    val subtitle: String?,
    val subtitleKind: SessionSubtitleKind?,
)

private val WHITESPACE_RUN_REGEX = Regex("\\s+")

private fun normalizeSessionSnippet(text: String): String =
    text.trim().replace(WHITESPACE_RUN_REGEX, " ")

private fun stripTrailingEllipsis(text: String): String =
    text.trim().removeSuffix("...").removeSuffix("…").trimEnd()

internal fun resolveSessionDrawerDisplayText(
    title: String,
    preview: String,
    isRunning: Boolean,
    unread: Boolean,
    hasDraft: Boolean,
): SessionDrawerDisplayText {
    val cleanTitle = normalizeSessionSnippet(title)
    val cleanPreview = normalizeSessionSnippet(preview)
    val titleCore = stripTrailingEllipsis(cleanTitle)
    val previewCore = stripTrailingEllipsis(cleanPreview)
    val titleHadEllipsis = cleanTitle.endsWith("...") || cleanTitle.endsWith("…")
    val previewHadEllipsis = cleanPreview.endsWith("...") || cleanPreview.endsWith("…")

    val previewExtendsTitle = cleanTitle.isNotEmpty() &&
        cleanPreview.isNotEmpty() &&
        titleCore.isNotEmpty() &&
        previewCore.startsWith(titleCore, ignoreCase = true) &&
        (titleHadEllipsis || titleCore.length >= 16 || previewCore.length <= titleCore.length + 3)

    val titleExtendsPreview = cleanTitle.isNotEmpty() &&
        cleanPreview.isNotEmpty() &&
        previewCore.isNotEmpty() &&
        titleCore.startsWith(previewCore, ignoreCase = true) &&
        (previewHadEllipsis || previewCore.length >= 16 || titleCore.length <= previewCore.length + 3)

    val isPreviewRedundant = cleanPreview.isEmpty() ||
        cleanTitle.isEmpty() ||
        titleCore.equals(previewCore, ignoreCase = true) ||
        previewExtendsTitle ||
        titleExtendsPreview

    val displayTitle = when {
        cleanTitle.isEmpty() -> cleanPreview.ifEmpty { "Untitled Chat" }
        previewExtendsTitle && cleanPreview.length > cleanTitle.length -> cleanPreview
        titleCore.equals(previewCore, ignoreCase = true) && titleHadEllipsis && !previewHadEllipsis -> cleanPreview
        else -> cleanTitle
    }

    val (subtitle, subtitleKind) = when {
        isRunning -> "Running" to SessionSubtitleKind.RUNNING
        unread -> "New reply" to SessionSubtitleKind.UNREAD
        hasDraft -> "Draft" to SessionSubtitleKind.DRAFT
        !isPreviewRedundant -> cleanPreview to SessionSubtitleKind.PREVIEW
        else -> null to null
    }

    return SessionDrawerDisplayText(
        title = displayTitle,
        subtitle = subtitle,
        subtitleKind = subtitleKind,
    )
}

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
    onNewVoiceChat: (() -> Unit)? = null,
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
    groupRooms: List<Room> = emptyList(),
    activeGroupRoomId: String? = null,
    groupRoomsSupported: Boolean = true,
    onOpenGroupRoom: ((String) -> Unit)? = null,
    onCreateGroupRoom: (() -> Unit)? = null,
    botAvatarCache: Map<String, String> = emptyMap(),
    onCreateBot: (() -> Unit)? = null,
    onEditBot: ((String) -> Unit)? = null,
    onStartFreshBotChat: ((ProfileEntity) -> Unit)? = null,
    projectsState: ProjectsUiState = ProjectsUiState(),
    onSelectProjectFilter: ((String?) -> Unit)? = null,
    onCreateProject: ((name: String, primaryPath: String?, description: String?) -> Unit)? = null,
    onRenameProject: ((projectId: String, newName: String) -> Unit)? = null,
    onDeleteProject: ((projectId: String) -> Unit)? = null,
    onMoveSessionWorkspace: ((sessionId: String, cwd: String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current
    var activeTab by remember { mutableStateOf(DrawerTab.CHATS) }
    var sessionFilter by remember { mutableStateOf(SessionFilter.ALL) }
    var pendingDeleteSession by remember { mutableStateOf<SessionEntity?>(null) }
    var pendingMoveSession by remember { mutableStateOf<SessionEntity?>(null) }
    var createProjectDialogOpen by remember { mutableStateOf(false) }
    var editingProject by remember { mutableStateOf<ProjectTreeNode?>(null) }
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

    val filteredSessions = remember(
        visibleSessions,
        searchQuery,
        sessionFilter,
        projectsState.selectedProjectId,
        projectsState.scopedSessionIds,
        projectsState.isLoading,
    ) {
        val scopedIds = projectsState.scopedSessionIds
        val projectSelected = projectsState.selectedProjectId != null
        visibleSessions.filter { session ->
            val matchesProject = !projectSelected ||
                (projectsState.isLoading && scopedIds.isEmpty()) ||
                session.sessionId in scopedIds
            val matchesQuery = searchQuery.isBlank() ||
                session.title.contains(searchQuery, ignoreCase = true) ||
                session.preview.contains(searchQuery, ignoreCase = true)
            val matchesFilter = when (sessionFilter) {
                SessionFilter.ALL -> !session.isArchived
                SessionFilter.RUNNING -> !session.isArchived && session.isRunning
                SessionFilter.NEEDS_YOU -> !session.isArchived && (session.unread || session.isRunning)
                SessionFilter.ARCHIVED -> session.isArchived
            }
            matchesProject && matchesQuery && matchesFilter
        }
    }

    Column(
        modifier = modifier
            .fillMaxHeight()
            .background(cs.surfaceContainerLow)
            .padding(horizontal = 16.dp, vertical = 16.dp),
    ) {
        // 1. Brand Header: Hermes Desktop v1.0 blue wing badge + Host status + Settings gear
        val connectionLabel = when (connectionState) {
            is ConnectionState.Connected -> "Connected"
            is ConnectionState.Connecting,
            is ConnectionState.ProbingEndpoints -> "Connecting"
            is ConnectionState.Reconnecting -> "Reconnecting"
            is ConnectionState.AuthRevoked -> "Revoked"
            else -> "Offline"
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                color = Color(0xFF1A1B26),
                shape = RoundedCornerShape(11.dp),
                border = BorderStroke(1.dp, cs.outlineVariant),
                modifier = Modifier.size(38.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_launcher_background),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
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
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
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
                        text = buildString {
                            append(activeServer?.serverName?.ifBlank { "Private server" } ?: "Pair a host")
                            if (activeServer != null) {
                                append(" · ")
                                append(connectionLabel)
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (connectionState is ConnectionState.Connected) healthColor else cs.onSurfaceVariant,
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

        Spacer(Modifier.height(10.dp))

        // 2. Top "New Text Chat" & "New Voice Chat" buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                color = cs.surfaceContainerHigh,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, cs.outlineVariant),
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onNewChat)
                    .testTag("drawer_new_chat_button"),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Edit,
                        contentDescription = null,
                        tint = cs.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "New Text Chat",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Surface(
                color = cs.primary.copy(alpha = 0.14f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, cs.primary.copy(alpha = 0.35f)),
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(enabled = onNewVoiceChat != null) { onNewVoiceChat?.invoke() }
                    .testTag("drawer_new_voice_chat_button"),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Mic,
                        contentDescription = null,
                        tint = cs.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "New Voice Chat",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // 3. Segmented [ Chats | Agents | Tools ] Switcher
        Surface(
            color = cs.surfaceContainer,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, cs.outlineVariant),
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
                .testTag("drawer_mode_switcher"),
        ) {
            val tabView = LocalView.current
            val tabHapticsEnabled = LocalDiaktorHapticsEnabled.current
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                DrawerSegmentTab(
                    label = "Chats",
                    selected = activeTab == DrawerTab.CHATS,
                    onClick = {
                        if (activeTab != DrawerTab.CHATS) DiaktorHaptics.tick(tabView, tabHapticsEnabled)
                        activeTab = DrawerTab.CHATS
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("drawer_tab_chats"),
                )
                if (profiles.isNotEmpty() || onCreateBot != null) {
                    val badgeCount = if (totalNeedsYou > 0) totalNeedsYou else profiles.size
                    DrawerSegmentTab(
                        label = "Agents",
                        badgeCount = badgeCount.takeIf { it > 0 },
                        badgeIsAlert = totalNeedsYou > 0,
                        selected = activeTab == DrawerTab.BOTS,
                        onClick = {
                            if (activeTab != DrawerTab.BOTS) DiaktorHaptics.tick(tabView, tabHapticsEnabled)
                            activeTab = DrawerTab.BOTS
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("drawer_tab_bots"),
                    )
                }
                if (onNavigateWorkspace != null) {
                    DrawerSegmentTab(
                        label = "Tools",
                        selected = activeTab == DrawerTab.TOOLS,
                        onClick = {
                            if (activeTab != DrawerTab.TOOLS) DiaktorHaptics.tick(tabView, tabHapticsEnabled)
                            activeTab = DrawerTab.TOOLS
                        },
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
            activeTab == DrawerTab.BOTS && (profiles.isNotEmpty() || onCreateBot != null) -> {
                BotsTabBody(
                    profiles = profiles,
                    activeProfileName = activeProfileName,
                    botAvatarCache = botAvatarCache,
                    onOpenBotChat = onOpenBotChat,
                    onCreateBot = onCreateBot,
                    onEditBot = onEditBot,
                    onStartFreshBotChat = onStartFreshBotChat,
                    groupRooms = groupRooms,
                    activeGroupRoomId = activeGroupRoomId,
                    groupRoomsSupported = groupRoomsSupported,
                    onOpenGroupRoom = onOpenGroupRoom,
                    onCreateGroupRoom = onCreateGroupRoom,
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
                    onRequestMoveSession = if (onMoveSessionWorkspace != null) { s -> pendingMoveSession = s } else null,
                    projectsState = projectsState,
                    onSelectProjectFilter = onSelectProjectFilter,
                    onRequestCreateProject = if (onCreateProject != null) { { createProjectDialogOpen = true } } else null,
                    onRequestEditProject = if (onRenameProject != null || onDeleteProject != null) { p -> editingProject = p } else null,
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

        // Priority 4: Move session to another project / workspace directory
        pendingMoveSession?.let { moveTarget ->
            var cwdDraft by remember(moveTarget.sessionId) { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { pendingMoveSession = null },
                properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                title = { Text("Move chat to Project / Folder") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Select a project folder or enter an absolute workspace path on your Hermes host.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        val projectPaths = projectsState.projects.mapNotNull { p ->
                            p.path?.takeIf { it.isNotBlank() }?.let { p.label to it }
                        }
                        if (projectPaths.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                projectPaths.forEach { (label, path) ->
                                    FilterStatusChip(
                                        label = label,
                                        count = null,
                                        selected = cwdDraft == path,
                                        onClick = { cwdDraft = path },
                                    )
                                }
                            }
                        }
                        OutlinedTextField(
                            value = cwdDraft,
                            onValueChange = { cwdDraft = it },
                            singleLine = true,
                            label = { Text("Workspace path (cwd)") },
                            placeholder = { Text("/home/user/projects/my-app") },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("move_session_cwd_input"),
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val sid = moveTarget.sessionId
                            val dest = cwdDraft.trim()
                            pendingMoveSession = null
                            if (dest.isNotEmpty()) onMoveSessionWorkspace?.invoke(sid, dest)
                        },
                        enabled = cwdDraft.isNotBlank(),
                        modifier = Modifier.testTag("move_session_confirm_button"),
                    ) { Text("Move") }
                },
                dismissButton = {
                    TextButton(onClick = { pendingMoveSession = null }) { Text("Cancel") }
                },
            )
        }

        // Priority 4: Create Project dialog
        if (createProjectDialogOpen && onCreateProject != null) {
            var projName by remember { mutableStateOf("") }
            var projPath by remember { mutableStateOf("") }
            var projDesc by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { createProjectDialogOpen = false },
                properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                title = { Text("New Project") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = projName,
                            onValueChange = { projName = it },
                            singleLine = true,
                            label = { Text("Project name") },
                            placeholder = { Text("e.g. Hermes Android") },
                            modifier = Modifier.fillMaxWidth().testTag("project_create_name_input"),
                        )
                        OutlinedTextField(
                            value = projPath,
                            onValueChange = { projPath = it },
                            singleLine = true,
                            label = { Text("Primary folder (optional)") },
                            placeholder = { Text("/home/user/projects/app") },
                            modifier = Modifier.fillMaxWidth().testTag("project_create_path_input"),
                        )
                        OutlinedTextField(
                            value = projDesc,
                            onValueChange = { projDesc = it },
                            singleLine = true,
                            label = { Text("Description (optional)") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val n = projName.trim()
                            val p = projPath.trim().ifBlank { null }
                            val d = projDesc.trim().ifBlank { null }
                            createProjectDialogOpen = false
                            if (n.isNotEmpty()) onCreateProject(n, p, d)
                        },
                        enabled = projName.isNotBlank(),
                        modifier = Modifier.testTag("project_create_confirm_button"),
                    ) { Text("Create") }
                },
                dismissButton = {
                    TextButton(onClick = { createProjectDialogOpen = false }) { Text("Cancel") }
                },
            )
        }

        // Priority 4: Rename / Delete Project dialog (long-press project chip)
        editingProject?.let { proj ->
            var renameDraft by remember(proj.id) { mutableStateOf(proj.label) }
            AlertDialog(
                onDismissRequest = { editingProject = null },
                properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                title = { Text("Manage Project") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = renameDraft,
                            onValueChange = { renameDraft = it },
                            singleLine = true,
                            label = { Text("Project name") },
                            modifier = Modifier.fillMaxWidth().testTag("project_rename_input"),
                        )
                        proj.path?.takeIf { it.isNotBlank() }?.let { projPath ->
                            Text(projPath, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                        }
                    }
                },
                confirmButton = {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (onDeleteProject != null && !proj.isNoProject) {
                            TextButton(
                                onClick = {
                                    val id = proj.id
                                    editingProject = null
                                    onDeleteProject(id)
                                },
                                modifier = Modifier.testTag("project_delete_button"),
                            ) { Text("Delete", color = cs.error) }
                        }
                        Button(
                            onClick = {
                                val id = proj.id
                                val next = renameDraft.trim()
                                editingProject = null
                                if (next.isNotEmpty()) onRenameProject?.invoke(id, next)
                            },
                            enabled = renameDraft.isNotBlank(),
                            modifier = Modifier.testTag("project_rename_save_button"),
                        ) { Text("Save") }
                    }
                },
                dismissButton = {
                    TextButton(onClick = { editingProject = null }) { Text("Cancel") }
                },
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
    }
}

@Composable
private fun DrawerSegmentTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    badgeCount: Int? = null,
    badgeIsAlert: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        color = if (selected) cs.surfaceContainerHighest else Color.Transparent,
        shape = RoundedCornerShape(9.dp),
        modifier = modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(9.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
            modifier = Modifier.padding(horizontal = 6.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                ),
                color = if (selected) cs.onSurface else cs.onSurfaceVariant,
                maxLines = 1,
            )
            if (badgeCount != null && badgeCount > 0) {
                Surface(
                    color = if (badgeIsAlert) cs.error else cs.primary,
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Text(
                        text = badgeCount.toString(),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = if (badgeIsAlert) cs.onError else cs.onPrimary,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
            }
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
    onRequestMoveSession: ((SessionEntity) -> Unit)? = null,
    projectsState: ProjectsUiState = ProjectsUiState(),
    onSelectProjectFilter: ((String?) -> Unit)? = null,
    onRequestCreateProject: (() -> Unit)? = null,
    onRequestEditProject: ((ProjectTreeNode) -> Unit)? = null,
    onNavigateWorkspace: ((WorkspaceDestination) -> Unit)?,
    draftSessionIds: Set<String> = emptySet(),
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current
    val reducedMotion = LocalReducedMotion.current
    val searchView = LocalView.current
    val searchHapticsEnabled = LocalDiaktorHapticsEnabled.current

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Sleek Pill Search Field + compact inline Home button (frees an entire 54dp vertical row)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Surface(
                color = cs.surfaceContainer,
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, cs.outlineVariant),
                modifier = Modifier
                    .weight(1f)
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
                            onClick = {
                                DiaktorHaptics.tick(searchView, searchHapticsEnabled)
                                onSearchQueryChange("")
                            },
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
            if (onNavigateWorkspace != null) {
                Surface(
                    color = cs.surfaceContainer,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, cs.outlineVariant),
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .clickable {
                            DiaktorHaptics.click(searchView, searchHapticsEnabled)
                            onNavigateWorkspace(WorkspaceDestination.HOME)
                        }
                        .testTag("drawer_tile_HOME"),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.Home,
                            contentDescription = "Home",
                            tint = cs.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }

        // Priority 4: Horizontal Project Filter Chips (All + host projects + New)
        if (onSelectProjectFilter != null && (projectsState.projects.isNotEmpty() || onRequestCreateProject != null)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .testTag("drawer_projects_row"),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterStatusChip(
                    label = "All Projects",
                    count = null,
                    selected = projectsState.selectedProjectId == null,
                    onClick = { onSelectProjectFilter(null) },
                    modifier = Modifier.testTag("project_chip_all"),
                )
                projectsState.projects.forEach { proj ->
                    Surface(
                        color = if (projectsState.selectedProjectId == proj.id) cs.primaryContainer else cs.surfaceContainer,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(
                            1.dp,
                            if (projectsState.selectedProjectId == proj.id) cs.primary else cs.outlineVariant,
                        ),
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .combinedClickable(
                                onClick = {
                                    onSelectProjectFilter(if (projectsState.selectedProjectId == proj.id) null else proj.id)
                                },
                                onLongClick = { onRequestEditProject?.invoke(proj) },
                            )
                            .testTag("project_chip_${proj.id}"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Folder,
                                contentDescription = null,
                                tint = if (projectsState.selectedProjectId == proj.id) cs.onPrimaryContainer else cs.primary,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = proj.label,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = if (projectsState.selectedProjectId == proj.id) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                color = if (projectsState.selectedProjectId == proj.id) cs.onPrimaryContainer else cs.onSurface,
                                maxLines = 1,
                            )
                            if (proj.sessionCount > 0) {
                                Text(
                                    text = proj.sessionCount.toString(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cs.primary,
                                )
                            }
                        }
                    }
                }
                if (onRequestCreateProject != null) {
                    Surface(
                        color = cs.surfaceContainerHigh,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(onClick = onRequestCreateProject)
                            .testTag("project_chip_new"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(Icons.Outlined.CreateNewFolder, contentDescription = null, tint = cs.primary, modifier = Modifier.size(13.dp))
                            Text("New", style = MaterialTheme.typography.labelSmall, color = cs.onSurface)
                        }
                    }
                }
            }
        }

        // Live Status Filter Pills (All | Running | Needs you) — hidden when everything is idle to keep chats high
        val showStatusFilters = runningCount > 0 || needsYouCount > 0 || archivedCount > 0 || sessionFilter != SessionFilter.ALL
        AnimatedVisibility(
            visible = showStatusFilters,
            enter = if (reducedMotion) fadeIn(tween(0)) else expandVertically(tween(160, easing = FastOutSlowInEasing)) + fadeIn(tween(130)),
            exit = if (reducedMotion) fadeOut(tween(0)) else shrinkVertically(tween(140, easing = FastOutSlowInEasing)) + fadeOut(tween(100)),
        ) {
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
                    onClick = {
                        DiaktorHaptics.tick(searchView, searchHapticsEnabled)
                        onSelectFilter(SessionFilter.ALL)
                    },
                )
                FilterStatusChip(
                    label = "Running",
                    count = runningCount.takeIf { it > 0 },
                    selected = sessionFilter == SessionFilter.RUNNING,
                    onClick = {
                        DiaktorHaptics.tick(searchView, searchHapticsEnabled)
                        onSelectFilter(SessionFilter.RUNNING)
                    },
                )
                FilterStatusChip(
                    label = "Needs you",
                    count = needsYouCount.takeIf { it > 0 },
                    selected = sessionFilter == SessionFilter.NEEDS_YOU,
                    onClick = {
                        DiaktorHaptics.tick(searchView, searchHapticsEnabled)
                        onSelectFilter(SessionFilter.NEEDS_YOU)
                    },
                )
                if (archivedCount > 0 || sessionFilter == SessionFilter.ARCHIVED) {
                    FilterStatusChip(
                        label = "Archived",
                        count = archivedCount.takeIf { it > 0 },
                        selected = sessionFilter == SessionFilter.ARCHIVED,
                        onClick = {
                            DiaktorHaptics.tick(searchView, searchHapticsEnabled)
                            onSelectFilter(SessionFilter.ARCHIVED)
                        },
                        modifier = Modifier.testTag("drawer_filter_archived"),
                    )
                }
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
                verticalArrangement = Arrangement.spacedBy(6.dp),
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
                            onRequestMoveSession = onRequestMoveSession,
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
                            onRequestMoveSession = onRequestMoveSession,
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
                        onRequestMoveSession = onRequestMoveSession,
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
    onRequestMoveSession: ((SessionEntity) -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current
    var menuExpanded by remember(session.sessionId) { mutableStateOf(false) }
    val hasActions = onArchiveSession != null || onPinSession != null || onRequestDeleteSession != null || onRequestMoveSession != null
    val activeAttention = session.isRunning || session.unread

    val rowView = LocalView.current
    val rowHapticsEnabled = LocalDiaktorHapticsEnabled.current
    val rowSurface: @Composable () -> Unit = {
        Surface(
            color = if (selected) cs.primaryContainer.copy(alpha = 0.55f) else cs.surfaceContainerLow,
            shape = RoundedCornerShape(12.dp),
            border = when {
                selected -> BorderStroke(1.dp, cs.primary.copy(alpha = 0.45f))
                session.isRunning -> BorderStroke(1.dp, cs.primary.copy(alpha = 0.30f))
                else -> null
            },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 58.dp)
                .clip(RoundedCornerShape(12.dp))
                .combinedClickable(
                    onClick = {
                        DiaktorHaptics.click(rowView, rowHapticsEnabled)
                        onSelectSession(session.sessionId)
                    },
                    onLongClick = if (hasActions) {
                        {
                            DiaktorHaptics.tick(rowView, rowHapticsEnabled)
                            menuExpanded = true
                        }
                    } else null,
                )
                .testTag("drawer_session_row_${session.sessionId}"),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = if (hasActions) 2.dp else 12.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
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
                val display = remember(
                    session.title,
                    session.preview,
                    session.isRunning,
                    session.unread,
                    hasDraft,
                ) {
                    resolveSessionDrawerDisplayText(
                        title = session.title,
                        preview = session.preview,
                        isRunning = session.isRunning,
                        unread = session.unread,
                        hasDraft = hasDraft,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = display.title,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = if (selected || activeAttention) FontWeight.SemiBold else FontWeight.Normal,
                            lineHeight = if (display.subtitle == null) 19.sp else MaterialTheme.typography.bodyMedium.lineHeight,
                        ),
                        color = cs.onSurface,
                        maxLines = if (display.subtitle == null) 2 else 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (display.subtitle != null) {
                        Text(
                            text = display.subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = when (display.subtitleKind) {
                                SessionSubtitleKind.RUNNING -> cs.primary
                                SessionSubtitleKind.UNREAD -> hermesColors.warn
                                SessionSubtitleKind.DRAFT -> cs.tertiary
                                SessionSubtitleKind.PREVIEW, null -> cs.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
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
                                    .size(48.dp)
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
                                if (onRequestMoveSession != null) {
                                    DropdownMenuItem(
                                        text = { Text("Move to Project…") },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Outlined.DriveFileMove,
                                                contentDescription = null,
                                            )
                                        },
                                        onClick = {
                                            menuExpanded = false
                                            onRequestMoveSession(session)
                                        },
                                        modifier = Modifier.testTag("session_action_move_${session.sessionId}"),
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
    }

    if (onPinSession != null || onArchiveSession != null) {
        val dismissState = rememberSwipeToDismissBoxState(
            confirmValueChange = { target ->
                when (target) {
                    SwipeToDismissBoxValue.StartToEnd -> {
                        DiaktorHaptics.tick(rowView, rowHapticsEnabled)
                        onPinSession?.invoke(session.sessionId, !session.isPinned)
                        false
                    }
                    SwipeToDismissBoxValue.EndToStart -> {
                        DiaktorHaptics.tick(rowView, rowHapticsEnabled)
                        onArchiveSession?.invoke(session.sessionId, !session.isArchived)
                        false
                    }
                    SwipeToDismissBoxValue.Settled -> false
                }
            }
        )
        LaunchedEffect(dismissState.targetValue) {
            if (dismissState.targetValue != SwipeToDismissBoxValue.Settled) {
                DiaktorHaptics.tick(rowView, rowHapticsEnabled)
            }
        }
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
                        .fillMaxHeight()
                        .heightIn(min = 58.dp)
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
    botAvatarCache: Map<String, String> = emptyMap(),
    onOpenBotChat: (ProfileEntity) -> Unit,
    onCreateBot: (() -> Unit)? = null,
    onEditBot: ((String) -> Unit)? = null,
    onStartFreshBotChat: ((ProfileEntity) -> Unit)? = null,
    groupRooms: List<Room> = emptyList(),
    activeGroupRoomId: String? = null,
    groupRoomsSupported: Boolean = true,
    onOpenGroupRoom: ((String) -> Unit)? = null,
    onCreateGroupRoom: (() -> Unit)? = null,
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

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "BOTS & PROFILES",
                style = MaterialTheme.typography.labelSmall,
                color = cs.onSurfaceVariant,
            )
            if (onCreateBot != null) {
                Surface(
                    color = cs.primaryContainer,
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .heightIn(min = 44.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .clickable(onClick = onCreateBot)
                        .testTag("drawer_create_bot_button"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = null,
                            tint = cs.onPrimaryContainer,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "New Bot",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = cs.onPrimaryContainer,
                        )
                    }
                }
            }
        }

        // 2-column Bot Cards grid
        val rows = profiles.chunked(2)
        for (pair in rows) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                for (profile in pair) {
                    BotProfileCard(
                        profile = profile,
                        isSelected = profile.name == activeProfileName,
                        avatarDataUrl = botAvatarCache[profile.name],
                        onClick = { onOpenBotChat(profile) },
                        onEdit = if (onEditBot != null) { { onEditBot(profile.name) } } else null,
                        onStartFresh = if (onStartFreshBotChat != null) { { onStartFreshBotChat(profile) } } else null,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (pair.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }

        if (groupRoomsSupported && (groupRooms.isNotEmpty() || (profiles.size >= 2 && onCreateGroupRoom != null))) {
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "GROUP ROOMS",
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant,
                )
                if (profiles.size >= 2 && onCreateGroupRoom != null) {
                    Surface(
                        color = cs.primaryContainer,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .heightIn(min = 44.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(onClick = onCreateGroupRoom)
                            .testTag("drawer_new_group_room_button"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Add,
                                contentDescription = null,
                                tint = cs.onPrimaryContainer,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "New Room",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = cs.onPrimaryContainer,
                            )
                        }
                    }
                }
            }
            if (groupRooms.isEmpty()) {
                Surface(
                    color = cs.surfaceContainer,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, cs.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "No group rooms yet. Start one with 2 to 6 bots.",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            } else {
                groupRooms.forEach { room ->
                    val isSelected = room.roomId == activeGroupRoomId
                    Surface(
                        color = if (isSelected) cs.surfaceContainerHigh else cs.surfaceContainer,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, if (isSelected) cs.primary else cs.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onOpenGroupRoom?.invoke(room.roomId) }
                            .testTag("drawer_group_room_row_${room.roomId}"),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(cs.secondaryContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Groups,
                                    contentDescription = null,
                                    tint = cs.onSecondaryContainer,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = room.name,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = cs.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = room.members.joinToString(", ") { "@${it.effectiveHandle}" },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = "${room.members.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.primary,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BotProfileCard(
    profile: ProfileEntity,
    isSelected: Boolean,
    avatarDataUrl: String? = null,
    onClick: () -> Unit,
    onEdit: (() -> Unit)? = null,
    onStartFresh: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current
    val avatarColor = BOT_AVATAR_PALETTE[abs(profile.name.hashCode()) % BOT_AVATAR_PALETTE.size]
    val avatarBitmap = produceState<android.graphics.Bitmap?>(initialValue = null, key1 = avatarDataUrl) {
        value = if (avatarDataUrl.isNullOrBlank()) {
            null
        } else {
            withContext(Dispatchers.Default) {
                BotAvatarEncoder.decodeDataUrlBitmap(avatarDataUrl)
            }
        }
    }.value
    var menuOpen by remember(profile.name) { mutableStateOf(false) }
    val nowMs by produceState(initialValue = System.currentTimeMillis(), key1 = profile.workerSessionId) {
        while (!profile.workerSessionId.isNullOrBlank()) {
            delay(15_000L)
            value = System.currentTimeMillis()
        }
    }
    val isWorking = !profile.workerSessionId.isNullOrBlank() &&
        profile.updatedAt > 0L &&
        (nowMs - profile.updatedAt) in -60_000L..180_000L
    val needsApproval = profile.openRequestCount > 0

    Surface(
        color = Color.Transparent,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(
            width = if (isSelected) 1.25.dp else 1.dp,
            color = when {
                isSelected -> cs.primary.copy(alpha = 0.85f)
                isWorking -> cs.primary.copy(alpha = 0.45f)
                else -> cs.outlineVariant.copy(alpha = 0.85f)
            },
        ),
        modifier = modifier
            .heightIn(min = 116.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                Brush.linearGradient(
                    colors = if (isSelected) {
                        listOf(
                            cs.primaryContainer.copy(alpha = 0.65f),
                            cs.surfaceContainerHigh,
                        )
                    } else {
                        listOf(
                            cs.surfaceContainer,
                            cs.surfaceContainerHigh.copy(alpha = 0.65f),
                        )
                    },
                ),
            )
            .clickable(onClick = onClick)
            .testTag("bot_roster_row_${profile.name}"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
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
                    if (avatarBitmap != null) {
                        Image(
                            bitmap = avatarBitmap.asImageBitmap(),
                            contentDescription = "${profile.name} avatar",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)),
                        )
                    } else {
                        Text(
                            text = profile.displayName.ifBlank { profile.name }.take(1).uppercase(),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = com.hermes.android.ui.theme.SkinToColorScheme.bestOnColor(avatarColor),
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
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
                    if (onEdit != null || onStartFresh != null) {
                        Box {
                            IconButton(
                                onClick = { menuOpen = true },
                                modifier = Modifier
                                    .size(44.dp)
                                    .testTag("bot_card_menu_${profile.name}"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.MoreVert,
                                    contentDescription = "Bot options",
                                    tint = cs.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                if (onEdit != null) {
                                    DropdownMenuItem(
                                        text = { Text("Edit bot & SOUL") },
                                        leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                                        onClick = {
                                            menuOpen = false
                                            onEdit()
                                        },
                                        modifier = Modifier.testTag("bot_card_edit_${profile.name}"),
                                    )
                                }
                                if (onStartFresh != null) {
                                    DropdownMenuItem(
                                        text = { Text("Start fresh chat") },
                                        leadingIcon = { Icon(Icons.Outlined.Refresh, contentDescription = null) },
                                        onClick = {
                                            menuOpen = false
                                            onStartFresh()
                                        },
                                        modifier = Modifier.testTag("bot_card_fresh_${profile.name}"),
                                    )
                                }
                            }
                        }
                    }
                }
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
                Triple(WorkspaceDestination.HOST_CONFIG, Icons.Outlined.Tune, "Host config.yaml & API keys"),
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
