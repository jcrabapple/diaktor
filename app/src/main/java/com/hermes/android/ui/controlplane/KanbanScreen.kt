package com.hermes.android.ui.controlplane

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.PriorityHigh
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hermes.android.protocol.model.KanbanTaskDetailResponse
import com.hermes.android.protocol.model.KanbanTaskSummary
import com.hermes.android.ui.chat.MarkdownContent
import com.hermes.android.ui.theme.LocalHermesColors
import kotlin.math.abs

private enum class KanbanViewMode { LIST, BOARD }

private val KANBAN_AVATAR_PALETTE = listOf(
    Color(0xFF3B82F6),
    Color(0xFFF59E0B),
    Color(0xFF8B5CF6),
    Color(0xFF06B6D4),
    Color(0xFF10B981),
    Color(0xFFEC4899),
)

// Mirrors Hermes `kanban_workflow.DEFAULT_WORKFLOW.manual` + archive
private val ALLOWED_MANUAL_MOVES: Map<String, List<String>> = mapOf(
    "triage" to listOf("todo", "ready", "archived"),
    "todo" to listOf("triage", "ready", "archived"),
    "scheduled" to listOf("triage", "todo", "ready", "archived"),
    "ready" to listOf("triage", "todo", "blocked", "done", "archived"),
    "running" to listOf("ready", "blocked", "done", "archived"),
    "blocked" to listOf("triage", "todo", "ready", "done", "archived"),
    "review" to listOf("triage", "todo", "ready", "done", "archived"),
    "done" to listOf("triage", "todo", "ready", "archived"),
    "archived" to listOf("triage", "todo", "ready"),
)

/**
 * Mobile-first Hermes Kanban Board (inspired by xP3ta/hermes-console's List + Board views):
 * - Top pill bar: Back, tappable Board switcher, and `[ + | ↻ ]`
 * - Segmented `[ List | Board ]` mode switcher + Assignee/Archive filter
 * - Semantic mobile grouping: NEEDS YOUR ATTENTION, WORKING NOW, QUEUED, DONE (+ ARCHIVED)
 * - Horizontal peeking columns in Board mode; rich Task Detail & Create Task bottom sheets
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KanbanScreen(
    state: KanbanUiState,
    availableProfiles: List<String>,
    onRefresh: () -> Unit,
    onSelectBoard: (String) -> Unit,
    onToggleArchived: () -> Unit,
    onOpenTask: (String) -> Unit,
    onDismissTask: () -> Unit,
    onCreateTask: (title: String, body: String?, assignee: String?, priority: Int, triage: Boolean) -> Unit,
    onMoveTaskStatus: (taskId: String, newStatus: String) -> Unit,
    onReassignTask: (taskId: String, assignee: String?) -> Unit,
    onAddComment: (taskId: String, body: String) -> Unit,
    onReclaimTask: (taskId: String) -> Unit,
    onDeleteTask: (taskId: String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    var viewMode by remember { mutableStateOf(KanbanViewMode.LIST) }
    var boardMenuOpen by remember { mutableStateOf(false) }
    var filterMenuOpen by remember { mutableStateOf(false) }
    var selectedAssignee by remember { mutableStateOf<String?>(null) }
    var showCreateSheet by remember { mutableStateOf(false) }
    var doneExpanded by remember { mutableStateOf(false) }

    val allAssignees = remember(state.assignees, availableProfiles) {
        (state.assignees + availableProfiles).filter { it.isNotBlank() }.distinct().sorted()
    }
    val activeBoardTitle = remember(state.boards, state.activeBoardSlug) {
        state.boards.firstOrNull { it.slug == state.activeBoardSlug }?.effectiveName
            ?: state.activeBoardSlug.ifBlank { "Kanban" }.replaceFirstChar { it.uppercase() }
    }

    val filteredTasks = remember(state.columns, selectedAssignee) {
        state.allTasks.filter { t ->
            selectedAssignee == null || t.assignee.equals(selectedAssignee, ignoreCase = true)
        }
    }

    val attentionTasks = remember(filteredTasks) {
        filteredTasks.filter { it.status == "blocked" || it.status == "review" }
    }
    val workingTasks = remember(filteredTasks) {
        filteredTasks.filter { it.status == "running" }
    }
    val queuedTasks = remember(filteredTasks) {
        filteredTasks.filter { it.status in setOf("ready", "todo", "scheduled", "triage") }
    }
    val doneTasks = remember(filteredTasks) {
        filteredTasks.filter { it.status == "done" }
    }
    val archivedTasks = remember(filteredTasks) {
        filteredTasks.filter { it.status == "archived" }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(cs.background)
            .testTag("kanban_screen"),
    ) {
        // 1. Pill Header Bar (inspired by Console's tactile pill top bar, 48dp accessible hit targets)
        val kanbanView = androidx.compose.ui.platform.LocalView.current
        val kanbanHapticsEnabled = com.hermes.android.ui.components.LocalDiaktorHapticsEnabled.current
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Surface(
                color = cs.surfaceContainerHigh,
                shape = CircleShape,
                border = BorderStroke(1.dp, cs.outlineVariant),
                modifier = Modifier.size(48.dp),
            ) {
                IconButton(
                    onClick = {
                        com.hermes.android.ui.components.DiaktorHaptics.tick(kanbanView, kanbanHapticsEnabled)
                        onBack()
                    },
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "Back",
                        tint = cs.onSurface,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            // Center Board Switcher Pill
            Box {
                Surface(
                    color = cs.surfaceContainerHigh,
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, cs.outlineVariant),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .clickable {
                            com.hermes.android.ui.components.DiaktorHaptics.tick(kanbanView, kanbanHapticsEnabled)
                            boardMenuOpen = true
                        }
                        .testTag("kanban_board_switcher"),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        Text(
                            text = activeBoardTitle.uppercase(),
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (state.boards.size > 1) {
                            Icon(
                                imageVector = Icons.Outlined.KeyboardArrowDown,
                                contentDescription = "Switch board",
                                tint = cs.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
                DropdownMenu(
                    expanded = boardMenuOpen,
                    onDismissRequest = { boardMenuOpen = false },
                ) {
                    val boardsToShow = state.boards.ifEmpty {
                        listOf(com.hermes.android.protocol.model.KanbanBoardSummary(slug = state.activeBoardSlug, name = activeBoardTitle))
                    }
                    for (b in boardsToShow) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "${b.effectiveName} (${b.total})",
                                    fontWeight = if (b.slug == state.activeBoardSlug) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            },
                            onClick = {
                                com.hermes.android.ui.components.DiaktorHaptics.click(kanbanView, kanbanHapticsEnabled)
                                boardMenuOpen = false
                                onSelectBoard(b.slug)
                            },
                        )
                    }
                }
            }

            // Right Action Pill: [ + | ↻ ]
            Surface(
                color = cs.surfaceContainerHigh,
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, cs.outlineVariant),
                modifier = Modifier.height(48.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = {
                            com.hermes.android.ui.components.DiaktorHaptics.click(kanbanView, kanbanHapticsEnabled)
                            showCreateSheet = true
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("kanban_add_task_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = "New task",
                            tint = cs.onSurface,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(
                        onClick = {
                            com.hermes.android.ui.components.DiaktorHaptics.tick(kanbanView, kanbanHapticsEnabled)
                            onRefresh()
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("kanban_refresh_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Refresh Kanban",
                            tint = cs.onSurface,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }
            }
        }

        // 2. Mode Switcher [ List | Board ] + Filter Pill
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                color = cs.surfaceContainer,
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, cs.outlineVariant),
                modifier = Modifier
                    .weight(1f)
                    .height(42.dp)
                    .testTag("kanban_mode_switcher"),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    KanbanSegmentPill(
                        label = "List",
                        selected = viewMode == KanbanViewMode.LIST,
                        onClick = { viewMode = KanbanViewMode.LIST },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("kanban_tab_list"),
                    )
                    KanbanSegmentPill(
                        label = "Board",
                        selected = viewMode == KanbanViewMode.BOARD,
                        onClick = { viewMode = KanbanViewMode.BOARD },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("kanban_tab_board"),
                    )
                }
            }

            Box {
                val filterActive = selectedAssignee != null || state.includeArchived
                Surface(
                    color = if (filterActive) cs.primaryContainer else cs.surfaceContainerHigh,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, if (filterActive) cs.primary else cs.outlineVariant),
                    modifier = Modifier.size(42.dp),
                ) {
                    IconButton(
                        onClick = { filterMenuOpen = true },
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("kanban_filter_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FilterList,
                            contentDescription = "Filter tasks",
                            tint = if (filterActive) cs.onPrimaryContainer else cs.onSurface,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }
                DropdownMenu(
                    expanded = filterMenuOpen,
                    onDismissRequest = { filterMenuOpen = false },
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "All assignees",
                                fontWeight = if (selectedAssignee == null) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        },
                        onClick = {
                            selectedAssignee = null
                            filterMenuOpen = false
                        },
                    )
                    for (assignee in allAssignees) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "@$assignee",
                                    fontWeight = if (selectedAssignee == assignee) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            },
                            onClick = {
                                selectedAssignee = assignee
                                filterMenuOpen = false
                            },
                        )
                    }
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text(if (state.includeArchived) "Hide archived" else "Show archived") },
                        onClick = {
                            filterMenuOpen = false
                            onToggleArchived()
                        },
                    )
                }
            }
        }

        if (selectedAssignee != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = true,
                    onClick = { selectedAssignee = null },
                    label = { Text("Assignee: @$selectedAssignee ×") },
                )
            }
        }

        if (!state.statusBanner.isNullOrBlank()) {
            Surface(
                color = cs.secondaryContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
                    .testTag("kanban_status_banner"),
            ) {
                Text(
                    text = state.statusBanner,
                    style = MaterialTheme.typography.labelMedium,
                    color = cs.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }

        if (state.isLoading && state.allTasks.isEmpty()) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
        }

        // 3. Body: Mobile-First List View OR Horizontal Peeking Board View
        com.hermes.android.ui.components.DiaktorPullToRefreshBox(
            isLoading = state.isLoading,
            onRefresh = onRefresh,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
        if (filteredTasks.isEmpty() && !state.isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "No tasks on $activeBoardTitle yet.",
                        style = MaterialTheme.typography.titleSmall,
                        color = cs.onSurface,
                    )
                    Text(
                        text = "Tap + above to assign work to your Hermes agents.",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                    Button(
                        onClick = { showCreateSheet = true },
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Create Task")
                    }
                }
            }
        } else if (viewMode == KanbanViewMode.LIST) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("kanban_list_view"),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (attentionTasks.isNotEmpty()) {
                    item(key = "sec_attention") {
                        KanbanGroupedSectionCard(
                            header = "NEEDS YOUR ATTENTION",
                            tasks = attentionTasks,
                            onTaskClick = onOpenTask,
                        )
                    }
                }
                if (workingTasks.isNotEmpty()) {
                    item(key = "sec_working") {
                        KanbanGroupedSectionCard(
                            header = "WORKING NOW",
                            tasks = workingTasks,
                            onTaskClick = onOpenTask,
                        )
                    }
                }
                if (queuedTasks.isNotEmpty()) {
                    item(key = "sec_queued") {
                        KanbanGroupedSectionCard(
                            header = "QUEUED",
                            tasks = queuedTasks,
                            onTaskClick = onOpenTask,
                        )
                    }
                }
                if (doneTasks.isNotEmpty()) {
                    item(key = "sec_done") {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { doneExpanded = !doneExpanded }
                                    .padding(horizontal = 4.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "DONE",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = cs.onSurfaceVariant,
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = doneTasks.size.toString(),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = cs.onSurfaceVariant,
                                    )
                                    Icon(
                                        imageVector = if (doneExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                        contentDescription = "Toggle done tasks",
                                        tint = cs.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                            AnimatedVisibility(visible = doneExpanded) {
                                KanbanTaskGroupSurface(
                                    tasks = doneTasks,
                                    onTaskClick = onOpenTask,
                                )
                            }
                        }
                    }
                }
                if (archivedTasks.isNotEmpty()) {
                    item(key = "sec_archived") {
                        KanbanGroupedSectionCard(
                            header = "ARCHIVED",
                            tasks = archivedTasks,
                            onTaskClick = onOpenTask,
                        )
                    }
                }
                item(key = "bottom_pad") { Spacer(Modifier.height(12.dp)) }
            }
        } else {
            // Board View: Horizontal side-by-side lanes peeking the next column on mobile!
            val boardLanes = remember(attentionTasks, workingTasks, queuedTasks, doneTasks, archivedTasks) {
                buildList {
                    add("NEEDS YOUR ATTENTION" to attentionTasks)
                    add("WORKING NOW" to workingTasks)
                    add("QUEUED" to queuedTasks)
                    add("DONE" to doneTasks)
                    if (archivedTasks.isNotEmpty()) add("ARCHIVED" to archivedTasks)
                }
            }
            LazyRow(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("kanban_board_view"),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(boardLanes, key = { it.first }) { (laneTitle, laneTasks) ->
                    Column(
                        modifier = Modifier
                            .width(276.dp)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = laneTitle,
                                style = MaterialTheme.typography.labelMedium,
                                color = cs.onSurfaceVariant,
                            )
                            Text(
                                text = laneTasks.size.toString(),
                                style = MaterialTheme.typography.labelMedium,
                                color = cs.onSurfaceVariant,
                            )
                        }
                        if (laneTasks.isEmpty()) {
                            Surface(
                                color = cs.surfaceContainer.copy(alpha = 0.5f),
                                shape = RoundedCornerShape(16.dp),
                                border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.5f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = "Empty",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant,
                                    modifier = Modifier.padding(16.dp),
                                )
                            }
                        } else {
                            LazyColumn(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                items(laneTasks, key = { it.id }) { task ->
                                    Surface(
                                        color = cs.surfaceContainer,
                                        shape = RoundedCornerShape(16.dp),
                                        border = BorderStroke(1.dp, cs.outlineVariant),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(16.dp))
                                            .clickable { onOpenTask(task.id) }
                                            .testTag("kanban_board_card_${task.id}"),
                                    ) {
                                        KanbanTaskRowContent(task = task)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        }
    }

    // Task Detail Bottom Sheet
    val detail = state.selectedTaskDetail
    if (state.selectedTaskId != null && detail?.task != null) {
        KanbanTaskDetailSheet(
            detail = detail,
            isLoading = state.isLoadingTaskDetail,
            assignees = allAssignees,
            onMoveStatus = { st -> onMoveTaskStatus(detail.task!!.id, st) },
            onReassign = { assignee -> onReassignTask(detail.task!!.id, assignee) },
            onAddComment = { text -> onAddComment(detail.task!!.id, text) },
            onReclaim = { onReclaimTask(detail.task!!.id) },
            onDelete = { onDeleteTask(detail.task!!.id) },
            onDismiss = onDismissTask,
        )
    }

    // Create Task Bottom Sheet
    if (showCreateSheet) {
        KanbanCreateTaskSheet(
            assignees = allAssignees,
            onCreate = { title, body, assignee, priority, triage ->
                showCreateSheet = false
                onCreateTask(title, body, assignee, priority, triage)
            },
            onDismiss = { showCreateSheet = false },
        )
    }
}

@Composable
private fun KanbanSegmentPill(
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
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                ),
                color = if (selected) cs.onSurface else cs.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun KanbanGroupedSectionCard(
    header: String,
    tasks: List<KanbanTaskSummary>,
    onTaskClick: (String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = header,
                style = MaterialTheme.typography.labelMedium,
                color = cs.onSurfaceVariant,
            )
            Text(
                text = tasks.size.toString(),
                style = MaterialTheme.typography.labelMedium,
                color = cs.onSurfaceVariant,
            )
        }
        KanbanTaskGroupSurface(tasks = tasks, onTaskClick = onTaskClick)
    }
}

@Composable
private fun KanbanTaskGroupSurface(
    tasks: List<KanbanTaskSummary>,
    onTaskClick: (String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        color = cs.surfaceContainer,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            tasks.forEachIndexed { idx, task ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onTaskClick(task.id) }
                        .testTag("kanban_task_${task.id}"),
                ) {
                    KanbanTaskRowContent(task = task)
                }
                if (idx < tasks.lastIndex) {
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = cs.outlineVariant.copy(alpha = 0.6f),
                        modifier = Modifier.padding(horizontal = 14.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun KanbanTaskRowContent(task: KanbanTaskSummary) {
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current
    val isUrgent = task.priority >= 2 || (task.warnings?.count ?: 0) > 0

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = task.title.ifBlank { task.id },
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = cs.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (isUrgent) {
                Icon(
                    imageVector = Icons.Outlined.PriorityHigh,
                    contentDescription = "High priority",
                    tint = cs.error,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        if (!task.latestSummary.isNullOrBlank()) {
            Text(
                text = task.latestSummary.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // Bottom metadata row: [Avatar @assignee]   [Status / Progress / Age]
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f, fill = false),
            ) {
                val assignee = task.assignee?.takeIf { it.isNotBlank() }
                if (assignee != null) {
                    val avatarColor = KANBAN_AVATAR_PALETTE[abs(assignee.hashCode()) % KANBAN_AVATAR_PALETTE.size]
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(avatarColor),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = assignee.take(1).uppercase(),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = Color.White,
                        )
                    }
                    Text(
                        text = "@$assignee",
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    Text(
                        text = "Unassigned",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant.copy(alpha = 0.7f),
                    )
                }
                if (task.commentCount > 0) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ChatBubbleOutline,
                            contentDescription = null,
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = task.commentCount.toString(),
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }
            }

            // Right badge: progress ("2 of 5 steps"), attention status ("Blocked"/"Review"), or relative age
            val progress = task.progress
            val rightText: String
            val rightColor: Color
            when {
                task.status == "blocked" -> {
                    rightText = "Blocked"
                    rightColor = cs.error
                }
                task.status == "review" -> {
                    rightText = "Review"
                    rightColor = hermesColors.warn
                }
                progress != null && progress.total > 0 -> {
                    rightText = "${progress.done} of ${progress.total} steps"
                    rightColor = if (task.status == "running") cs.primary else cs.onSurfaceVariant
                }
                task.status == "running" -> {
                    rightText = "Running"
                    rightColor = cs.primary
                }
                task.status == "done" -> {
                    rightText = "Done"
                    rightColor = hermesColors.ok
                }
                else -> {
                    rightText = formatEpochAge(task.createdAt)
                        .ifBlank { task.status.replaceFirstChar { it.uppercase() } }
                    rightColor = cs.onSurfaceVariant
                }
            }
            Text(
                text = rightText,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (task.status == "blocked" || task.status == "review") FontWeight.SemiBold else FontWeight.Normal,
                ),
                color = rightColor,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun KanbanTaskDetailSheet(
    detail: KanbanTaskDetailResponse,
    isLoading: Boolean,
    assignees: List<String>,
    onMoveStatus: (String) -> Unit,
    onReassign: (String?) -> Unit,
    onAddComment: (String) -> Unit,
    onReclaim: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val task = detail.task ?: return
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var commentDraft by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }
    val validMoves = ALLOWED_MANUAL_MOVES[task.status] ?: listOf("todo", "ready", "done", "archived")

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = cs.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        modifier = Modifier.testTag("kanban_task_detail_sheet"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Header + Status pill + Delete
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = task.title.ifBlank { task.id },
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = cs.onSurface,
                    )
                    Text(
                        text = "${task.status.uppercase()} · Priority ${task.priority}${task.assignee?.let { " · @$it" }.orEmpty()}",
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.primary,
                    )
                }
                if (isLoading) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                }
                IconButton(
                    onClick = { confirmDelete = true },
                    modifier = Modifier.testTag("kanban_detail_delete_button"),
                ) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete task", tint = cs.error)
                }
            }

            // 1-Tap Move Status Row
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("MOVE TO", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (dst in validMoves) {
                        FilterChip(
                            selected = false,
                            onClick = { onMoveStatus(dst) },
                            label = { Text(dst.replaceFirstChar { it.uppercase() }) },
                            modifier = Modifier.testTag("kanban_move_$dst"),
                        )
                    }
                    if (task.status == "running") {
                        OutlinedButton(
                            onClick = onReclaim,
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Icon(Icons.Outlined.Replay, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Reclaim")
                        }
                    }
                }
            }

            // Quick Assignee Switcher
            if (assignees.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("ASSIGNEE", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        FilterChip(
                            selected = task.assignee.isNullOrBlank(),
                            onClick = { onReassign(null) },
                            label = { Text("Unassigned") },
                        )
                        for (a in assignees) {
                            FilterChip(
                                selected = task.assignee.equals(a, ignoreCase = true),
                                onClick = { onReassign(a) },
                                label = { Text("@$a") },
                            )
                        }
                    }
                }
            }

            // Failure callout if present
            task.lastFailureError?.takeIf { it.isNotBlank() }?.let { failErr ->
                Surface(
                    color = cs.errorContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = failErr,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onErrorContainer,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            // Description / Body
            if (!task.body.isNullOrBlank()) {
                Surface(
                    color = cs.surfaceContainer,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, cs.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("DESCRIPTION", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                        MarkdownContent(text = task.body.orEmpty(), onCopyCode = {})
                    }
                }
            }

            // Latest Summary / Result
            val summary = task.latestSummary?.takeIf { it.isNotBlank() } ?: task.result?.takeIf { it.isNotBlank() }
            if (summary != null) {
                Surface(
                    color = cs.surfaceContainer,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, cs.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("LATEST SUMMARY", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                        MarkdownContent(text = summary, onCopyCode = {})
                    }
                }
            }

            // Comments Thread + Add Comment
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "COMMENTS (${detail.comments.size})",
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant,
                )
                for (c in detail.comments) {
                    Surface(
                        color = cs.surfaceContainer,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = "${c.author.ifBlank { "user" }} · ${formatEpochAge(c.createdAt)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.primary,
                            )
                            Text(text = c.body, style = MaterialTheme.typography.bodySmall, color = cs.onSurface)
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = commentDraft,
                        onValueChange = { commentDraft = it },
                        placeholder = { Text("Add a note or instruction…") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("kanban_comment_input"),
                    )
                    IconButton(
                        onClick = {
                            if (commentDraft.isNotBlank()) {
                                val text = commentDraft
                                commentDraft = ""
                                onAddComment(text)
                            }
                        },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.Send,
                            contentDescription = "Send comment",
                            tint = cs.primary,
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete task?") },
            text = { Text("Permanently delete \"${task.title.ifBlank { task.id }}\"?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        onDelete()
                    },
                ) { Text("Delete", color = cs.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Cancel") }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun KanbanCreateTaskSheet(
    assignees: List<String>,
    onCreate: (title: String, body: String?, assignee: String?, priority: Int, triage: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var selectedAssignee by remember { mutableStateOf<String?>(assignees.firstOrNull()) }
    var priority by remember { mutableIntStateOf(0) }
    var startInTriage by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = cs.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        modifier = Modifier.testTag("kanban_create_task_sheet"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "New Kanban Task",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                color = cs.onSurface,
            )
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Title") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("kanban_create_title_input"),
            )
            OutlinedTextField(
                value = body,
                onValueChange = { body = it },
                label = { Text("Instructions / details (optional)") },
                minLines = 3,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth(),
            )
            if (assignees.isNotEmpty()) {
                Text("ASSIGN TO", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FilterChip(
                        selected = selectedAssignee == null,
                        onClick = { selectedAssignee = null },
                        label = { Text("Unassigned") },
                    )
                    for (a in assignees) {
                        FilterChip(
                            selected = selectedAssignee == a,
                            onClick = { selectedAssignee = a },
                            label = { Text("@$a") },
                        )
                    }
                }
            }
            Text("PRIORITY", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0 to "Normal", 1 to "High", 2 to "Urgent").forEach { (p, label) ->
                    FilterChip(
                        selected = priority == p,
                        onClick = { priority = p },
                        label = { Text(label) },
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Start in Triage", style = MaterialTheme.typography.bodyMedium, color = cs.onSurface)
                    Text(
                        text = "Hold before dispatching to an agent",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                    )
                }
                com.hermes.android.ui.components.ExpressiveSwitch(
                    checked = startInTriage,
                    onCheckedChange = { startInTriage = it },
                )
            }
            val createView = androidx.compose.ui.platform.LocalView.current
            val createHapticsEnabled = com.hermes.android.ui.components.LocalDiaktorHapticsEnabled.current
            Button(
                onClick = {
                    com.hermes.android.ui.components.DiaktorHaptics.confirm(createView, createHapticsEnabled)
                    onCreate(title, body, selectedAssignee, priority, startInTriage)
                },
                enabled = title.isNotBlank(),
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("kanban_create_submit_button"),
            ) {
                Text("Create Task", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold))
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

private fun formatEpochAge(epochSecOrMs: Long?): String {
    if (epochSecOrMs == null || epochSecOrMs <= 0L) return ""
    val ms = if (epochSecOrMs > 1_000_000_000_000L) epochSecOrMs else epochSecOrMs * 1000L
    val diffSec = ((System.currentTimeMillis() - ms) / 1000L).coerceAtLeast(0L)
    return when {
        diffSec < 60L -> "now"
        diffSec < 3_600L -> "${diffSec / 60L}m ago"
        diffSec < 86_400L -> "${diffSec / 3_600L}h ago"
        else -> "${diffSec / 86_400L}d ago"
    }
}
