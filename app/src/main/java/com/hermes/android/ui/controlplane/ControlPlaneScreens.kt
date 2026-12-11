package com.hermes.android.ui.controlplane

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.vector.ImageVector
import com.hermes.android.BuildConfig
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import com.hermes.android.data.repository.ThinkingVerbosity
import com.hermes.android.data.repository.ToolCallLayout
import com.hermes.android.data.repository.ToolCallVerbosity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hermes.android.protocol.model.CronJobSummary
import com.hermes.android.protocol.model.HubSkillSummary
import com.hermes.android.protocol.model.KanbanBoardSummary
import com.hermes.android.protocol.model.KanbanColumnGroup
import com.hermes.android.protocol.model.KanbanTaskDetailResponse
import com.hermes.android.protocol.model.McpServerSummary
import com.hermes.android.protocol.model.MemoryStatusResponse
import com.hermes.android.protocol.model.MessagingPlatformSummary
import com.hermes.android.protocol.model.PluginSummary
import com.hermes.android.protocol.model.SkillSummary
import com.hermes.android.protocol.model.SkinPayload
import com.hermes.android.protocol.model.StarmapGraphResponse
import com.hermes.android.protocol.model.StarmapMemoryCard
import com.hermes.android.protocol.model.UsageAnalyticsResponse
import com.hermes.android.protocol.model.WebhooksListResponse
import com.hermes.android.push.FlavorPushTransport
import com.hermes.android.ui.chat.MarkdownContent
import com.hermes.android.ui.state.WorkspaceDestination
import com.hermes.android.ui.theme.BuiltinSkins
import com.hermes.android.ui.theme.HermesMono
import com.hermes.android.ui.theme.LocalHermesColors
import com.hermes.android.ui.theme.LocalReducedMotion
import com.hermes.android.ui.theme.ReadingBodyFont
import com.hermes.android.ui.theme.ReadingPreferences
import com.hermes.android.ui.theme.ReadingWidthMode
import com.hermes.android.ui.theme.ThemePolarity
import com.hermes.android.ui.theme.ThemeSource
import com.hermes.android.ui.theme.UiDesignStyle
import kotlin.math.roundToInt
import com.hermes.android.ui.components.DiaktorHaptics
import com.hermes.android.ui.components.DiaktorPullToRefreshBox
import com.hermes.android.ui.components.ExpressiveCardGroup
import com.hermes.android.ui.components.ExpressiveGroupItemSurface
import com.hermes.android.ui.components.ExpressiveNavigationRow
import com.hermes.android.ui.components.ExpressiveSegmentedPillRow
import com.hermes.android.ui.components.ExpressiveSwitch
import com.hermes.android.ui.components.ExpressiveToggleRow
import com.hermes.android.ui.components.LocalDiaktorHapticsEnabled
import com.hermes.android.ui.components.ThemeSwatchCard
import java.util.Locale

data class KanbanUiState(
    val boards: List<KanbanBoardSummary> = emptyList(),
    val activeBoardSlug: String = "default",
    val columns: List<KanbanColumnGroup> = emptyList(),
    val assignees: List<String> = emptyList(),
    val includeArchived: Boolean = false,
    val selectedTaskDetail: KanbanTaskDetailResponse? = null,
    val selectedTaskId: String? = null,
    val isLoadingTaskDetail: Boolean = false,
    val isLoading: Boolean = false,
    val statusBanner: String? = null,
) {
    val allTasks: List<com.hermes.android.protocol.model.KanbanTaskSummary>
        get() = columns.flatMap { it.tasks }
    val attentionCount: Int
        get() = allTasks.count { it.status == "blocked" || it.status == "review" }
    val runningCount: Int
        get() = allTasks.count { it.status == "running" }
    val queuedCount: Int
        get() = allTasks.count { it.status in setOf("ready", "todo", "scheduled", "triage") }
}

data class ControlPlaneUiState(
    val starmap: StarmapGraphResponse = StarmapGraphResponse(),
    val kanban: KanbanUiState = KanbanUiState(),
    val cronJobs: List<CronJobSummary> = emptyList(),
    val skills: List<SkillSummary> = emptyList(),
    val mcpServers: List<McpServerSummary> = emptyList(),
    val plugins: List<PluginSummary> = emptyList(),
    val memoryStatus: MemoryStatusResponse = MemoryStatusResponse(),
    val memoryCards: List<StarmapMemoryCard> = emptyList(),
    val selectedSkillName: String? = null,
    val selectedSkillContent: String? = null,
    val isLoadingSkillContent: Boolean = false,
    val isSavingSkillContent: Boolean = false,
    val skillHubResults: List<HubSkillSummary> = emptyList(),
    val skillHubQuery: String = "",
    val isSearchingSkillHub: Boolean = false,
    val hostLogLines: List<String> = emptyList(),
    val hostLogFile: String = "agent",
    val hostLogLevel: String = "ALL",
    val messagingPlatforms: List<MessagingPlatformSummary> = emptyList(),
    val webhooks: WebhooksListResponse = WebhooksListResponse(),
    val analytics: UsageAnalyticsResponse = UsageAnalyticsResponse(),
    val analyticsDays: Int = 30,
    val pushEndpoint: String = "",
    val pushStatusMessage: String? = null,
    val isLoading: Boolean = false,
    val statusBanner: String? = null,
)

@Composable
internal fun ControlPlaneTopBar(
    title: String,
    searchQuery: String? = null,
    onSearchChange: ((String) -> Unit)? = null,
    onRefresh: (() -> Unit)? = null,
    onBack: () -> Unit,
    testTagPrefix: String,
) {
    val cs = MaterialTheme.colorScheme
    val reducedMotion = LocalReducedMotion.current
    val view = androidx.compose.ui.platform.LocalView.current
    val hapticsEnabled = LocalDiaktorHapticsEnabled.current
    var searchOpen by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxWidth().background(cs.surfaceContainerLow)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                IconButton(
                    onClick = {
                        DiaktorHaptics.tick(view, hapticsEnabled)
                        onBack()
                    },
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "Back",
                        tint = cs.onSurface,
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onSearchChange != null) {
                    IconButton(
                        onClick = {
                            DiaktorHaptics.tick(view, hapticsEnabled)
                            searchOpen = !searchOpen
                            if (!searchOpen) onSearchChange("")
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("${testTagPrefix}_search_toggle"),
                    ) {
                        Icon(
                            imageVector = if (searchOpen) Icons.Outlined.Close else Icons.Outlined.Search,
                            contentDescription = if (searchOpen) "Close search" else "Search $title",
                            tint = cs.onSurfaceVariant,
                        )
                    }
                }
                if (onRefresh != null) {
                    IconButton(
                        onClick = {
                            DiaktorHaptics.tick(view, hapticsEnabled)
                            onRefresh()
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("${testTagPrefix}_refresh"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Refresh $title",
                            tint = cs.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = searchOpen && onSearchChange != null,
            enter = if (reducedMotion) fadeIn(tween(0)) else expandVertically(tween(170, easing = FastOutSlowInEasing)) + fadeIn(tween(140)),
            exit = if (reducedMotion) fadeOut(tween(0)) else shrinkVertically(tween(150, easing = FastOutSlowInEasing)) + fadeOut(tween(110)),
        ) {
            if (onSearchChange != null) {
                val searchFocusRequester = remember { FocusRequester() }
                LaunchedEffect(searchOpen) {
                    if (searchOpen) runCatching { searchFocusRequester.requestFocus() }
                }
                OutlinedTextField(
                    value = searchQuery.orEmpty(),
                    onValueChange = onSearchChange,
                    singleLine = true,
                    placeholder = { Text("Filter $title…") },
                    trailingIcon = if (!searchQuery.isNullOrEmpty()) {
                        {
                            IconButton(
                                onClick = {
                                    DiaktorHaptics.tick(view, hapticsEnabled)
                                    onSearchChange("")
                                },
                            ) {
                                Icon(Icons.Outlined.Close, contentDescription = "Clear filter")
                            }
                        }
                    } else null,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .focusRequester(searchFocusRequester)
                        .testTag("${testTagPrefix}_search_input"),
                )
            }
        }
        HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
    }
}

// ── 1. Cron Jobs ────────────────────────────────────────────────────────────

@Composable
fun CronJobsScreen(
    jobs: List<CronJobSummary>,
    isLoading: Boolean,
    statusBanner: String? = null,
    onRefresh: () -> Unit,
    onCronAction: (jobId: String, action: String) -> Unit,
    onCreateCronJob: ((name: String, schedule: String, prompt: String, deliver: String) -> Unit)? = null,
    onUpdateCronJob: ((jobId: String, name: String, schedule: String, prompt: String, deliver: String) -> Unit)? = null,
    onDeleteCronJob: ((jobId: String) -> Unit)? = null,
    cronRuns: List<com.hermes.android.ui.state.CronRunEntry> = emptyList(),
    isLoadingRuns: Boolean = false,
    onRefreshRuns: (() -> Unit)? = null,
    onAskAboutCronRun: ((com.hermes.android.ui.state.CronRunEntry) -> Unit)? = null,
    onContinueCronRun: ((com.hermes.android.ui.state.CronRunEntry) -> Unit)? = null,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current
    var query by remember { mutableStateOf("") }
    var activeTab by rememberSaveable { mutableIntStateOf(0) } // 0 = Jobs, 1 = Runs Inbox
    var failuresOnly by rememberSaveable { mutableStateOf(false) }
    var selectedJobFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var editorOpen by remember { mutableStateOf(false) }
    var editingJob by remember { mutableStateOf<CronJobSummary?>(null) }
    var pendingDeleteJob by remember { mutableStateOf<CronJobSummary?>(null) }
    val filtered = remember(jobs, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) jobs else jobs.filter {
            it.name.lowercase().contains(q) ||
                it.displaySchedule.lowercase().contains(q) ||
                CronExpressionFormatter.format(it.displaySchedule).lowercase().contains(q) ||
                it.prompt.lowercase().contains(q)
        }
    }
    val unreadRunCount = remember(cronRuns) { cronRuns.count { it.unread } }
    val distinctRunJobs = remember(cronRuns) { cronRuns.map { it.jobName }.filter { it.isNotBlank() }.distinct() }
    val filteredRuns = remember(cronRuns, query, failuresOnly, selectedJobFilter) {
        val q = query.trim().lowercase()
        cronRuns.filter { run ->
            val matchesFail = !failuresOnly || run.isError
            val matchesJob = selectedJobFilter == null || run.jobName.equals(selectedJobFilter, ignoreCase = true)
            val matchesQuery = q.isEmpty() ||
                run.jobName.lowercase().contains(q) ||
                run.title.lowercase().contains(q) ||
                run.preview.lowercase().contains(q)
            matchesFail && matchesJob && matchesQuery
        }
    }
    val groupedRuns = remember(filteredRuns) {
        filteredRuns.groupBy { it.dayBucket }
    }

    Column(modifier = modifier.fillMaxSize().background(cs.background).testTag("cron_screen")) {
        ControlPlaneTopBar(
            title = "Scheduled Jobs",
            searchQuery = query,
            onSearchChange = { query = it },
            onRefresh = {
                onRefresh()
                onRefreshRuns?.invoke()
            },
            onBack = onBack,
            testTagPrefix = "cron",
        )
        if (!statusBanner.isNullOrBlank()) {
            ControlPlaneStatusBanner(statusBanner)
        }
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
        ) {
            SegmentedButton(
                selected = activeTab == 0,
                onClick = { activeTab = 0 },
                shape = SegmentedButtonDefaults.itemShape(0, 2),
                modifier = Modifier
                    .heightIn(min = 44.dp)
                    .testTag("cron_tab_jobs"),
            ) {
                Text("Jobs (${jobs.size})", maxLines = 1)
            }
            SegmentedButton(
                selected = activeTab == 1,
                onClick = {
                    activeTab = 1
                    onRefreshRuns?.invoke()
                },
                shape = SegmentedButtonDefaults.itemShape(1, 2),
                modifier = Modifier
                    .heightIn(min = 44.dp)
                    .testTag("cron_tab_runs"),
            ) {
                val runsLabel = if (unreadRunCount > 0) "Runs Inbox · $unreadRunCount" else "Runs Inbox"
                Text(runsLabel, maxLines = 1)
            }
        }
        if (activeTab == 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = !failuresOnly && selectedJobFilter == null,
                    onClick = {
                        failuresOnly = false
                        selectedJobFilter = null
                    },
                    label = { Text("All (${cronRuns.size})") },
                )
                FilterChip(
                    selected = failuresOnly,
                    onClick = { failuresOnly = !failuresOnly },
                    label = { Text("Failures (${cronRuns.count { it.isError }})") },
                    modifier = Modifier.testTag("cron_runs_filter_failures"),
                )
                for (jobName in distinctRunJobs) {
                    FilterChip(
                        selected = selectedJobFilter == jobName,
                        onClick = {
                            selectedJobFilter = if (selectedJobFilter == jobName) null else jobName
                        },
                        label = { Text(jobName, maxLines = 1) },
                    )
                }
            }
            if (isLoadingRuns && cronRuns.isEmpty()) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            DiaktorPullToRefreshBox(
                isLoading = isLoadingRuns,
                onRefresh = { onRefreshRuns?.invoke() ?: onRefresh() },
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) {
            if (filteredRuns.isEmpty()) {
                EmptySurfaceNote(
                    message = if (isLoadingRuns) "Loading cron run history…"
                    else if (failuresOnly) "No failed cron runs found."
                    else "No cron runs recorded yet.",
                    actionLabel = if (!isLoadingRuns && failuresOnly) "Show all runs" else null,
                    onAction = if (!isLoadingRuns && failuresOnly) { { failuresOnly = false } } else null,
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("cron_runs_list"),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    groupedRuns.forEach { (dayLabel, dayRuns) ->
                        item(key = "day_hdr_$dayLabel") {
                            Text(
                                text = dayLabel.uppercase(),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = cs.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp, start = 4.dp),
                            )
                        }
                        items(dayRuns, key = { it.sessionId }) { run ->
                            Surface(
                                color = cs.surfaceContainer,
                                shape = RoundedCornerShape(16.dp),
                                border = BorderStroke(
                                    1.dp,
                                    when {
                                        run.isError -> cs.error.copy(alpha = 0.55f)
                                        run.unread -> hermesColors.warn.copy(alpha = 0.5f)
                                        else -> cs.outlineVariant
                                    },
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("cron_run_row_${run.sessionId}"),
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        if (run.unread) {
                                            Box(
                                                modifier = Modifier
                                                    .size(8.dp)
                                                    .clip(CircleShape)
                                                    .background(hermesColors.warn),
                                            )
                                        }
                                        Text(
                                            text = run.title.ifBlank { run.jobName },
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = cs.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Surface(
                                            color = (if (run.isError) cs.error else hermesColors.ok).copy(alpha = 0.14f),
                                            shape = RoundedCornerShape(999.dp),
                                        ) {
                                            Text(
                                                text = if (run.isError) "Failed" else "Done",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (run.isError) cs.error else hermesColors.ok,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                            )
                                        }
                                    }
                                    if (run.preview.isNotBlank()) {
                                        Text(
                                            text = run.preview,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = cs.onSurfaceVariant,
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        if (onAskAboutCronRun != null) {
                                            OutlinedButton(
                                                onClick = { onAskAboutCronRun(run) },
                                                modifier = Modifier
                                                    .heightIn(min = 42.dp)
                                                    .testTag("cron_run_ask_${run.sessionId}"),
                                            ) {
                                                Text("Ask about this")
                                            }
                                        }
                                        if (onContinueCronRun != null) {
                                            Button(
                                                onClick = { onContinueCronRun(run) },
                                                modifier = Modifier
                                                    .heightIn(min = 42.dp)
                                                    .testTag("cron_run_continue_${run.sessionId}"),
                                            ) {
                                                Text("Continue its chat")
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
            return
        }
        if (onCreateCronJob != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${jobs.size} scheduled job${if (jobs.size == 1) "" else "s"}",
                    style = MaterialTheme.typography.labelMedium,
                    color = cs.onSurfaceVariant,
                )
                Button(
                    onClick = {
                        editingJob = null
                        editorOpen = true
                    },
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .heightIn(min = 42.dp)
                        .testTag("cron_new_job_button"),
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("New Job")
                }
            }
        }
        if (isLoading && jobs.isEmpty()) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        DiaktorPullToRefreshBox(
            isLoading = isLoading,
            onRefresh = onRefresh,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
        if (filtered.isEmpty()) {
            EmptySurfaceNote(
                message = if (isLoading) "Loading scheduled jobs…" else "No scheduled cron jobs found.",
                actionLabel = if (!isLoading && onCreateCronJob != null) "Create Job" else null,
                onAction = if (!isLoading && onCreateCronJob != null) {
                    {
                        editingJob = null
                        editorOpen = true
                    }
                } else null,
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(filtered, key = { it.id.ifBlank { it.name } }) { job ->
                    val isPaused = job.isPausedEffective
                    val hasError = !job.lastError.isNullOrBlank()
                    val statusColor = when {
                        hasError -> cs.error
                        isPaused -> cs.onSurfaceVariant
                        else -> hermesColors.ok
                    }
                    Surface(
                        color = cs.surfaceContainer,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, if (hasError) cs.error.copy(alpha = 0.5f) else cs.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("cron_row_${job.id}"),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = job.name.ifBlank { job.id },
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = cs.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Surface(
                                    color = statusColor.copy(alpha = 0.14f),
                                    shape = RoundedCornerShape(999.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(6.dp)
                                                .clip(CircleShape)
                                                .background(statusColor),
                                        )
                                        Text(
                                            text = if (isPaused) "Paused" else job.effectiveStatus.replaceFirstChar { it.uppercase() },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = statusColor,
                                        )
                                    }
                                }
                            }

                            // Human schedule + optional raw cron expression
                            val rawExpr = job.rawScheduleExpr ?: job.displaySchedule
                            val humanSchedule = CronExpressionFormatter.format(rawExpr)
                                .ifBlank { job.displaySchedule.ifBlank { "Manual schedule" } }
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = humanSchedule,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurface,
                                )
                                val metaParts = buildList {
                                    if (rawExpr.isNotBlank() && rawExpr != humanSchedule) add(rawExpr)
                                    job.effectiveNextRun?.let { add("Next: ${it.take(16).replace('T', ' ')}") }
                                    job.profile?.takeIf { it.isNotBlank() }?.let { add("Profile: $it") }
                                }
                                if (metaParts.isNotEmpty()) {
                                    Text(
                                        text = metaParts.joinToString(" · "),
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = HermesMono),
                                        color = cs.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }

                            if (job.prompt.isNotBlank()) {
                                Text(
                                    text = job.prompt,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            if (!job.lastError.isNullOrBlank()) {
                                Text(
                                    text = "Last error: ${job.lastError}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cs.error,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.End,
                            ) {
                                if (onUpdateCronJob != null) {
                                    IconButton(
                                        onClick = {
                                            editingJob = job
                                            editorOpen = true
                                        },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("cron_edit_${job.id}"),
                                    ) {
                                        Icon(
                                            Icons.Outlined.Edit,
                                            contentDescription = "Edit ${job.name}",
                                            tint = cs.onSurfaceVariant,
                                        )
                                    }
                                }
                                if (onDeleteCronJob != null) {
                                    IconButton(
                                        onClick = { pendingDeleteJob = job },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("cron_delete_${job.id}"),
                                    ) {
                                        Icon(
                                            Icons.Outlined.Delete,
                                            contentDescription = "Delete ${job.name}",
                                            tint = cs.error,
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { onCronAction(job.id, "trigger") },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("cron_trigger_${job.id}"),
                                ) {
                                    Icon(
                                        Icons.Outlined.PlayArrow,
                                        contentDescription = "Run ${job.name} now",
                                        tint = hermesColors.ok,
                                    )
                                }
                                ExpressiveSwitch(
                                    checked = !isPaused,
                                    onCheckedChange = { enable ->
                                        onCronAction(job.id, if (enable) "resume" else "pause")
                                    },
                                    modifier = Modifier.testTag("cron_toggle_${job.id}"),
                                )
                            }
                        }
                    }
                }
            }
        }
        }
    }

    if (editorOpen) {
        CronJobEditorModalSheet(
            initialJob = editingJob,
            onSave = { name, schedule, prompt, deliver ->
                val target = editingJob
                editorOpen = false
                editingJob = null
                if (target == null) {
                    onCreateCronJob?.invoke(name, schedule, prompt, deliver)
                } else {
                    onUpdateCronJob?.invoke(target.id, name, schedule, prompt, deliver)
                }
            },
            onDismiss = {
                editorOpen = false
                editingJob = null
            },
        )
    }

    pendingDeleteJob?.let { victim ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pendingDeleteJob = null },
            title = { Text("Delete scheduled job?") },
            text = { Text("Remove \"${victim.name.ifBlank { victim.id }}\" from Hermes?") },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDeleteJob = null
                        onDeleteCronJob?.invoke(victim.id)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = cs.error,
                        contentColor = cs.onError,
                    ),
                    modifier = Modifier.testTag("cron_delete_confirm_button"),
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { pendingDeleteJob = null }) {
                    Text("Cancel")
                }
            },
        )
    }
}

// ── 2. Skills, MCP & Plugins ────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SkillsMcpPluginsScreen(
    skills: List<SkillSummary>,
    mcpServers: List<McpServerSummary>,
    plugins: List<PluginSummary>,
    isLoading: Boolean,
    statusBanner: String? = null,
    selectedSkillName: String? = null,
    selectedSkillContent: String? = null,
    isLoadingSkillContent: Boolean = false,
    isSavingSkillContent: Boolean = false,
    skillHubResults: List<HubSkillSummary> = emptyList(),
    isSearchingSkillHub: Boolean = false,
    onRefresh: () -> Unit,
    onToggleSkill: (name: String, enabled: Boolean) -> Unit,
    onLockSkill: (name: String, locked: Boolean) -> Unit,
    onOpenSkillDetail: ((name: String) -> Unit)? = null,
    onSaveSkillContent: ((name: String, content: String) -> Unit)? = null,
    onDismissSkillDetail: (() -> Unit)? = null,
    onSearchSkillHub: ((query: String) -> Unit)? = null,
    onInstallHubSkill: ((identifier: String) -> Unit)? = null,
    onToggleMcp: (name: String, enabled: Boolean) -> Unit,
    onTestMcp: (name: String) -> Unit,
    onTogglePlugin: (name: String, enabled: Boolean) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current
    var selectedTab by remember { mutableIntStateOf(0) }
    var selectedCategory by remember { mutableStateOf("All") }
    var query by remember { mutableStateOf("") }
    var hubQuery by remember { mutableStateOf("") }
    val tabs = listOf(
        "Skills (${skills.size})",
        "MCP (${mcpServers.size})",
        "Plugins (${plugins.size})",
        "Hub",
    )
    val categories = remember(skills) {
        listOf("All") + skills.map { it.category.ifBlank { "general" } }.distinct().sorted()
    }

    Column(modifier = modifier.fillMaxSize().background(cs.background).testTag("skills_mcp_screen")) {
        ControlPlaneTopBar(
            title = "Skills, MCP & Plugins",
            searchQuery = query,
            onSearchChange = { query = it },
            onRefresh = onRefresh,
            onBack = onBack,
            testTagPrefix = "skills_mcp",
        )
        if (!statusBanner.isNullOrBlank()) {
            ControlPlaneStatusBanner(statusBanner)
        }
        if (isLoading && skills.isEmpty() && mcpServers.isEmpty() && plugins.isEmpty()) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            tabs.forEachIndexed { idx, label ->
                SegmentedButton(
                    selected = selectedTab == idx,
                    onClick = { selectedTab = idx },
                    shape = SegmentedButtonDefaults.itemShape(idx, tabs.size),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("skills_mcp_tab_$idx"),
                ) {
                    Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        DiaktorPullToRefreshBox(
            isLoading = isLoading,
            onRefresh = onRefresh,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
        Column(modifier = Modifier.fillMaxSize()) {
        val q = query.trim().lowercase()
        when (selectedTab) {
            0 -> {
                if (categories.size > 2) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (cat in categories) {
                            FilterChip(
                                selected = selectedCategory == cat,
                                onClick = { selectedCategory = cat },
                                label = { Text(cat, maxLines = 1) },
                            )
                        }
                    }
                }
                val filtered = skills.filter { skill ->
                    val catOk = selectedCategory == "All" || skill.category.ifBlank { "general" } == selectedCategory
                    val qOk = q.isEmpty() ||
                        skill.name.lowercase().contains(q) ||
                        skill.description.lowercase().contains(q) ||
                        skill.category.lowercase().contains(q)
                    catOk && qOk
                }
                if (filtered.isEmpty()) {
                    EmptySurfaceNote(if (isLoading) "Loading skills…" else "No skills found.")
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(filtered, key = { it.name }) { skill ->
                            Surface(
                                color = cs.surfaceContainer,
                                shape = RoundedCornerShape(16.dp),
                                border = BorderStroke(1.dp, cs.outlineVariant),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .then(
                                        if (onOpenSkillDetail != null) {
                                            Modifier.clickable { onOpenSkillDetail(skill.name) }
                                        } else Modifier
                                    )
                                    .testTag("skill_row_${skill.name}"),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = skill.name,
                                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                                color = cs.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = "${skill.category.ifBlank { "general" }} · ${skill.effectiveSource} · ${skill.usage} uses",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = cs.onSurfaceVariant,
                                            )
                                        }
                                        IconButton(
                                            onClick = { onLockSkill(skill.name, !skill.locked) },
                                            modifier = Modifier
                                                .size(48.dp)
                                                .testTag("skill_lock_${skill.name}"),
                                        ) {
                                            Icon(
                                                imageVector = if (skill.locked) Icons.Outlined.Lock else Icons.Outlined.LockOpen,
                                                contentDescription = if (skill.locked) "Unlock ${skill.name}" else "Lock ${skill.name}",
                                                tint = if (skill.locked) cs.primary else cs.onSurfaceVariant,
                                            )
                                        }
                                        Switch(
                                            checked = skill.enabled,
                                            onCheckedChange = { onToggleSkill(skill.name, it) },
                                            modifier = Modifier.testTag("skill_toggle_${skill.name}"),
                                        )
                                    }
                                    if (skill.description.isNotBlank()) {
                                        Text(
                                            text = skill.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = cs.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            1 -> {
                val filtered = mcpServers.filter { q.isEmpty() || it.name.lowercase().contains(q) }
                if (filtered.isEmpty()) {
                    EmptySurfaceNote(if (isLoading) "Loading MCP servers…" else "No MCP servers configured.")
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(filtered, key = { it.name }) { server ->
                            Surface(
                                color = cs.surfaceContainer,
                                shape = RoundedCornerShape(16.dp),
                                border = BorderStroke(1.dp, cs.outlineVariant),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("mcp_row_${server.name}"),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Text(
                                                    text = server.name,
                                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                                    color = cs.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Surface(
                                                    color = cs.surfaceContainerHighest,
                                                    shape = RoundedCornerShape(999.dp),
                                                ) {
                                                    Text(
                                                        text = server.transport.uppercase(),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = cs.primary,
                                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                                    )
                                                }
                                            }
                                            val subtitle = buildList {
                                                add(server.url ?: server.command ?: "configured")
                                                server.toolCount?.let { add("$it tools") }
                                                if (server.isPluginOwned) add("plugin: ${server.plugin ?: "managed"}")
                                            }.joinToString(" · ")
                                            Text(
                                                text = subtitle,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = cs.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        OutlinedButton(
                                            onClick = { onTestMcp(server.name) },
                                            shape = RoundedCornerShape(999.dp),
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("mcp_test_${server.name}"),
                                        ) {
                                            Text("Test")
                                        }
                                        ExpressiveSwitch(
                                            checked = server.enabled,
                                            onCheckedChange = { onToggleMcp(server.name, it) },
                                            modifier = Modifier.testTag("mcp_toggle_${server.name}"),
                                        )
                                    }
                                    server.error?.takeIf { it.isNotBlank() }?.let { errMsg ->
                                        Text(
                                            text = errMsg,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = cs.error,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            2 -> {
                val filtered = plugins.filter {
                    q.isEmpty() ||
                        it.name.lowercase().contains(q) ||
                        it.effectiveTitle.lowercase().contains(q) ||
                        it.description.lowercase().contains(q)
                }
                if (filtered.isEmpty()) {
                    EmptySurfaceNote(if (isLoading) "Loading plugins…" else "No agent or dashboard plugins installed.")
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(filtered, key = { it.name }) { plugin ->
                            val enabled = plugin.isEnabled
                            Surface(
                                color = cs.surfaceContainer,
                                shape = RoundedCornerShape(16.dp),
                                border = BorderStroke(1.dp, cs.outlineVariant),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("plugin_row_${plugin.name}"),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Text(
                                                    text = plugin.effectiveTitle,
                                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                                    color = cs.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f, fill = false),
                                                )
                                                plugin.version?.takeIf { it.isNotBlank() }?.let { ver ->
                                                    Text(
                                                        text = "v$ver",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = cs.onSurfaceVariant,
                                                    )
                                                }
                                            }
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                val statusColor = if (enabled) hermesColors.ok else cs.onSurfaceVariant
                                                Text(
                                                    text = plugin.statusLabel.replaceFirstChar { it.uppercase() },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = statusColor,
                                                )
                                                plugin.source?.takeIf { it.isNotBlank() }?.let { src ->
                                                    Text(
                                                        text = "· $src",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = cs.onSurfaceVariant,
                                                    )
                                                }
                                            }
                                        }
                                        ExpressiveSwitch(
                                            checked = enabled,
                                            onCheckedChange = { onTogglePlugin(plugin.name, it) },
                                            modifier = Modifier.testTag("plugin_toggle_${plugin.name}"),
                                        )
                                    }
                                    if (plugin.description.isNotBlank()) {
                                        Text(
                                            text = plugin.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = cs.onSurfaceVariant,
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            3 -> {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .testTag("skills_hub_tab"),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = hubQuery,
                            onValueChange = { hubQuery = it },
                            singleLine = true,
                            placeholder = { Text("Search Hermes Skills Hub…") },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("skills_hub_search_input"),
                        )
                        Button(
                            onClick = { onSearchSkillHub?.invoke(hubQuery.trim()) },
                            enabled = !isSearchingSkillHub && onSearchSkillHub != null,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("skills_hub_search_button"),
                        ) {
                            Text("Search")
                        }
                    }
                    if (isSearchingSkillHub) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    if (skillHubResults.isEmpty()) {
                        EmptySurfaceNote(
                            if (isSearchingSkillHub) "Searching Skills Hub…"
                            else "Search community skills and install directly onto your Hermes host."
                        )
                    } else {
                        val installedNames = remember(skills) { skills.map { it.name.lowercase() }.toSet() }
                        LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(skillHubResults, key = { it.effectiveIdentifier }) { hubSkill ->
                                val alreadyInstalled = hubSkill.name.lowercase() in installedNames
                                Surface(
                                    color = cs.surfaceContainer,
                                    shape = RoundedCornerShape(16.dp),
                                    border = BorderStroke(1.dp, cs.outlineVariant),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("hub_skill_row_${hubSkill.effectiveIdentifier}"),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = hubSkill.name,
                                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                                    color = cs.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                val meta = listOfNotNull(
                                                    hubSkill.source?.takeIf { it.isNotBlank() },
                                                    hubSkill.category?.takeIf { it.isNotBlank() },
                                                    hubSkill.trustLevel?.takeIf { it.isNotBlank() },
                                                ).joinToString(" · ")
                                                if (meta.isNotBlank()) {
                                                    Text(
                                                        text = meta,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = cs.onSurfaceVariant,
                                                    )
                                                }
                                            }
                                            Button(
                                                onClick = { onInstallHubSkill?.invoke(hubSkill.effectiveIdentifier) },
                                                enabled = !alreadyInstalled && onInstallHubSkill != null,
                                                shape = RoundedCornerShape(999.dp),
                                                modifier = Modifier
                                                    .heightIn(min = 40.dp)
                                                    .testTag("skills_hub_install_${hubSkill.effectiveIdentifier}"),
                                            ) {
                                                Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.size(4.dp))
                                                Text(if (alreadyInstalled) "Installed" else "Install")
                                            }
                                        }
                                        if (hubSkill.description.isNotBlank()) {
                                            Text(
                                                text = hubSkill.description,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = cs.onSurfaceVariant,
                                                maxLines = 3,
                                                overflow = TextOverflow.Ellipsis,
                                            )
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
        }
    }

    if (selectedSkillName != null && onDismissSkillDetail != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val matchedSkill = skills.firstOrNull { it.name == selectedSkillName }
        val isLocked = matchedSkill?.locked == true
        var editMode by remember(selectedSkillName) { mutableStateOf(false) }
        var editedContent by remember(selectedSkillName, selectedSkillContent) {
            mutableStateOf(selectedSkillContent.orEmpty())
        }
        ModalBottomSheet(
            onDismissRequest = onDismissSkillDetail,
            sheetState = sheetState,
            containerColor = cs.surfaceContainerLow,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            modifier = Modifier.testTag("skill_detail_sheet"),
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = selectedSkillName,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = cs.onSurface,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!isLoadingSkillContent && onSaveSkillContent != null) {
                        OutlinedButton(
                            onClick = { editMode = !editMode },
                            enabled = !isLocked,
                            modifier = Modifier
                                .heightIn(min = 40.dp)
                                .testTag("skill_detail_edit_toggle"),
                        ) {
                            Text(if (editMode) "Preview" else "Edit")
                        }
                    }
                }
                if (isLocked) {
                    Text(
                        text = "This skill is locked. Unlock it first to edit SKILL.md.",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                    )
                }
                if (isLoadingSkillContent) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                        Text("Loading SKILL.md…", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    }
                } else if (editMode) {
                    OutlinedTextField(
                        value = editedContent,
                        onValueChange = { editedContent = it },
                        minLines = 10,
                        maxLines = 22,
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = HermesMono),
                        label = { Text("SKILL.md") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("skill_detail_editor_input"),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        Button(
                            onClick = {
                                onSaveSkillContent?.invoke(selectedSkillName, editedContent)
                                editMode = false
                            },
                            enabled = !isSavingSkillContent && !isLocked,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("skill_detail_save_button"),
                        ) {
                            Text(if (isSavingSkillContent) "Saving…" else "Save SKILL.md")
                        }
                    }
                } else {
                    MarkdownContent(
                        text = selectedSkillContent.orEmpty().ifBlank { "No SKILL.md content available." },
                        onCopyCode = {},
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

// ── 3. Memory ───────────────────────────────────────────────────────────────

@Composable
fun MemoryScreen(
    status: MemoryStatusResponse,
    memoryCards: List<StarmapMemoryCard> = emptyList(),
    isLoading: Boolean = false,
    statusBanner: String? = null,
    onRefresh: () -> Unit,
    onSelectProvider: (String) -> Unit,
    onResetMemory: (target: String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current
    var confirmReset by remember { mutableStateOf(false) }
    var fileFilter by remember { mutableIntStateOf(0) } // 0 = All, 1 = MEMORY.md, 2 = USER.md
    var expandedCardKey by remember { mutableStateOf<String?>(null) }

    val memFileCount = remember(memoryCards) { memoryCards.count { it.source.equals("memory", ignoreCase = true) } }
    val userFileCount = remember(memoryCards) { memoryCards.count { !it.source.equals("memory", ignoreCase = true) } }
    val visibleCards = remember(memoryCards, fileFilter) {
        when (fileFilter) {
            1 -> memoryCards.filter { it.source.equals("memory", ignoreCase = true) }
            2 -> memoryCards.filter { !it.source.equals("memory", ignoreCase = true) }
            else -> memoryCards
        }
    }

    Column(modifier = modifier.fillMaxSize().background(cs.background).testTag("memory_screen")) {
        ControlPlaneTopBar(
            title = "Memory",
            onRefresh = onRefresh,
            onBack = onBack,
            testTagPrefix = "memory",
        )
        if (!statusBanner.isNullOrBlank()) {
            ControlPlaneStatusBanner(statusBanner)
        }
        if (isLoading && memoryCards.isEmpty() && status.providers.isEmpty()) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        DiaktorPullToRefreshBox(
            isLoading = isLoading,
            onRefresh = onRefresh,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "builtin_files") {
                val memBytes = status.builtinFiles["memory"] ?: 0L
                val userBytes = status.builtinFiles["user"] ?: 0L
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("BUILTIN MEMORY FILES", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Surface(
                            color = cs.surfaceContainer,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, if (fileFilter == 1) cs.primary else cs.outlineVariant),
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { fileFilter = if (fileFilter == 1) 0 else 1 },
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Description,
                                        contentDescription = null,
                                        tint = cs.primary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = "MEMORY.md",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                        color = cs.onSurface,
                                    )
                                }
                                Text(
                                    text = "${formatBytes(memBytes)} · $memFileCount entries",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cs.onSurfaceVariant,
                                )
                            }
                        }
                        Surface(
                            color = cs.surfaceContainer,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, if (fileFilter == 2) cs.primary else cs.outlineVariant),
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { fileFilter = if (fileFilter == 2) 0 else 2 },
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Description,
                                        contentDescription = null,
                                        tint = hermesColors.ok,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = "USER.md",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                        color = cs.onSurface,
                                    )
                                }
                                Text(
                                    text = "${formatBytes(userBytes)} · $userFileCount entries",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cs.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    Text(
                        text = "Active provider: ${status.active.ifBlank { "builtin (MEMORY.md & USER.md)" }}",
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.primary,
                    )
                }
            }

            if (memoryCards.isNotEmpty()) {
                item(key = "memory_entries_header") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = when (fileFilter) {
                                1 -> "MEMORY.md ENTRIES ($memFileCount)"
                                2 -> "USER.md ENTRIES ($userFileCount)"
                                else -> "SAVED MEMORIES (${memoryCards.size})"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                        )
                        if (fileFilter != 0) {
                            Text(
                                text = "Show all",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.primary,
                                modifier = Modifier.clickable { fileFilter = 0 },
                            )
                        }
                    }
                }

                items(visibleCards, key = { "${it.source}:${it.fingerprint}:${it.title}" }) { card ->
                    val cardKey = "${card.source}:${card.fingerprint}:${card.title}"
                    val isExpanded = expandedCardKey == cardKey
                    val fileBadge = if (card.source.equals("memory", ignoreCase = true)) "MEMORY.md" else "USER.md"
                    Surface(
                        color = cs.surfaceContainer,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { expandedCardKey = if (isExpanded) null else cardKey }
                            .testTag("memory_entry_${card.fingerprint.ifBlank { card.title }}"),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = card.title.ifBlank { fileBadge },
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = cs.onSurface,
                                    maxLines = if (isExpanded) 4 else 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Surface(
                                    color = cs.surfaceContainerHighest,
                                    shape = RoundedCornerShape(999.dp),
                                ) {
                                    Text(
                                        text = fileBadge,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = cs.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                    )
                                }
                            }
                            if (card.body.isNotBlank()) {
                                Text(
                                    text = card.body,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant,
                                    maxLines = if (isExpanded) Int.MAX_VALUE else 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            item(key = "providers_header") {
                Text("PROVIDERS", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
            }

            items(status.providers, key = { it.name }) { provider ->
                val isActive = status.active.equals(provider.name, ignoreCase = true)
                val ready = provider.isReady
                Surface(
                    color = if (isActive) cs.primaryContainer else cs.surfaceContainer,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, if (isActive) cs.primary else cs.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(enabled = ready) { onSelectProvider(provider.name) }
                        .testTag("memory_provider_${provider.name}"),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = provider.displayName?.takeIf { it.isNotBlank() } ?: provider.name,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = if (isActive) cs.onPrimaryContainer else cs.onSurface,
                            )
                            if (provider.description.isNotBlank()) {
                                Text(
                                    text = provider.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isActive) cs.onPrimaryContainer.copy(alpha = 0.85f) else cs.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = when {
                                    ready -> "Ready"
                                    provider.available -> "Available (not configured)"
                                    else -> "Not installed"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isActive) cs.onPrimaryContainer else cs.onSurfaceVariant,
                            )
                        }
                        if (isActive) {
                            Text("ACTIVE", style = MaterialTheme.typography.labelSmall, color = cs.onPrimaryContainer)
                        }
                    }
                }
            }

            item(key = "reset_section") {
                OutlinedButton(
                    onClick = { confirmReset = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("memory_reset_request"),
                ) {
                    Text("Reset Builtin Memory Files…", color = cs.error)
                }
            }
        }
        }
        if (confirmReset) {
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { confirmReset = false },
                title = { Text("Reset builtin memory?") },
                text = {
                    Text(
                        "This permanently wipes both MEMORY.md and USER.md for this profile on your Hermes host. This action cannot be undone."
                    )
                },
                confirmButton = {
                    androidx.compose.material3.TextButton(
                        onClick = {
                            confirmReset = false
                            onResetMemory("all")
                        },
                        modifier = Modifier.testTag("memory_reset_confirm"),
                    ) {
                        Text("Reset Memory", color = cs.error)
                    }
                },
                dismissButton = {
                    androidx.compose.material3.TextButton(onClick = { confirmReset = false }) {
                        Text("Cancel")
                    }
                },
            )
        }
    }
}

// ── 4. Messaging Connectors & Webhooks ──────────────────────────────────────

@Composable
fun ConnectorsAndWebhooksScreen(
    platforms: List<MessagingPlatformSummary>,
    webhooks: WebhooksListResponse,
    isLoading: Boolean,
    onRefresh: () -> Unit,
    onToggleWebhook: (name: String, enabled: Boolean) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current
    var selectedTab by remember { mutableIntStateOf(0) }

    Column(modifier = modifier.fillMaxSize().background(cs.background).testTag("connectors_screen")) {
        ControlPlaneTopBar(
            title = "Connectors & Webhooks",
            onRefresh = onRefresh,
            onBack = onBack,
            testTagPrefix = "connectors",
        )
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            listOf("Messaging (${platforms.size})", "Webhooks (${webhooks.subscriptions.size})").forEachIndexed { idx, label ->
                SegmentedButton(
                    selected = selectedTab == idx,
                    onClick = { selectedTab = idx },
                    shape = SegmentedButtonDefaults.itemShape(idx, 2),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("connectors_tab_$idx"),
                ) {
                    Text(label)
                }
            }
        }

        DiaktorPullToRefreshBox(
            isLoading = isLoading,
            onRefresh = onRefresh,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
        if (selectedTab == 0) {
            if (platforms.isEmpty()) {
                EmptySurfaceNote(if (isLoading) "Loading messaging connectors…" else "No messaging platforms configured.")
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(platforms, key = { it.id.ifBlank { it.name } }) { platform ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .padding(horizontal = 16.dp, vertical = 10.dp)
                                .testTag("platform_row_${platform.id}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            platform.connected -> hermesColors.ok
                                            platform.configured -> hermesColors.warn
                                            else -> cs.outlineVariant
                                        }
                                    ),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = platform.name.ifBlank { platform.id },
                                    style = MaterialTheme.typography.titleSmall,
                                    color = cs.onSurface,
                                )
                                Text(
                                    text = platform.status
                                        ?: if (platform.connected) "Connected" else if (platform.configured) "Configured" else "Not configured",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cs.onSurfaceVariant,
                                )
                            }
                        }
                        HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
                    }
                }
            }
        } else {
            if (webhooks.subscriptions.isEmpty()) {
                EmptySurfaceNote(if (isLoading) "Loading webhooks…" else "No webhook subscriptions configured.")
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(webhooks.subscriptions, key = { it.name }) { route ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .padding(horizontal = 16.dp, vertical = 10.dp)
                                .testTag("webhook_row_${route.name}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(route.name, style = MaterialTheme.typography.titleSmall, color = cs.onSurface)
                                Text(
                                    text = "${route.deliver} · ${route.events.joinToString(", ").ifBlank { "all events" }}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            ExpressiveSwitch(
                                checked = route.enabled,
                                onCheckedChange = { onToggleWebhook(route.name, it) },
                                modifier = Modifier.testTag("webhook_toggle_${route.name}"),
                            )
                        }
                        HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
                    }
                }
            }
        }
        }
    }
}

// ── 5. Usage Analytics & Billing ────────────────────────────────────────────

@Composable
fun AnalyticsScreen(
    analytics: UsageAnalyticsResponse,
    selectedDays: Int,
    onSelectDays: (Int) -> Unit,
    onRefresh: () -> Unit,
    onBack: () -> Unit,
    accountUsage: com.hermes.android.protocol.model.SessionAccountUsage? = null,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val totals = analytics.totals
    val totalTokens = totals.inputTokens + totals.outputTokens
    val totalCost = if (totals.actualCost > 0.0) totals.actualCost else totals.estimatedCost
    val maxModelTokens = analytics.byModel.maxOfOrNull { it.inputTokens + it.outputTokens }?.coerceAtLeast(1L) ?: 1L

    Column(modifier = modifier.fillMaxSize().background(cs.background).testTag("analytics_screen")) {
        ControlPlaneTopBar(
            title = "Usage & Billing",
            onRefresh = onRefresh,
            onBack = onBack,
            testTagPrefix = "analytics",
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(7, 30, 90).forEach { days ->
                FilterChip(
                    selected = selectedDays == days,
                    onClick = { onSelectDays(days) },
                    label = { Text("${days}d") },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("analytics_days_$days"),
                )
            }
        }

        DiaktorPullToRefreshBox(
            onRefresh = onRefresh,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "summary_card") {
                Surface(
                    color = cs.surfaceContainer,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, cs.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = String.format(Locale.US, "$%.4f", totalCost),
                            style = MaterialTheme.typography.headlineSmall,
                            color = cs.primary,
                            modifier = Modifier.testTag("analytics_total_cost"),
                        )
                        Text(
                            text = "${formatTokenCount(totalTokens)} tokens · ${totals.apiCalls} API calls · ${totals.toolCalls} tool calls",
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }
            }

            accountUsage?.takeIf { u ->
                u.lines.isNotEmpty() || u.nousLines.isNotEmpty() || u.nousUsage != null
            }?.let { usage ->
                item(key = "provider_quota_card") {
                    Surface(
                        color = cs.surfaceContainer,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("analytics_quota_card"),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "PROVIDER QUOTA & PLAN",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.primary,
                            )
                            val nous = usage.nousUsage
                            if (nous != null) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = nous.planName.orEmpty().ifBlank { "Nous Plan" },
                                        style = MaterialTheme.typography.titleSmall,
                                        color = cs.onSurface,
                                    )
                                    nous.renewsDisplay?.takeIf { it.isNotBlank() }?.let { renews ->
                                        Text(renews, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                                    }
                                }
                                nous.planBar?.let { bar ->
                                    val usedPct = if (bar.totalUsd > 0.0) (bar.spentUsd / bar.totalUsd) * 100.0 else 0.0
                                    LinearProgressIndicator(
                                        progress = { (usedPct / 100.0).toFloat().coerceIn(0f, 1f) },
                                        modifier = Modifier.fillMaxWidth().height(6.dp),
                                    )
                                    Text(
                                        text = String.format(
                                            Locale.US,
                                            "Plan: %.0f%% used · $%.2f / $%.2f",
                                            usedPct,
                                            bar.spentUsd,
                                            bar.totalUsd,
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = cs.onSurfaceVariant,
                                    )
                                }
                                nous.topupBar?.let { topup ->
                                    val topupPct = if (topup.totalUsd > 0.0) (topup.spentUsd / topup.totalUsd) * 100.0 else 0.0
                                    LinearProgressIndicator(
                                        progress = { (topupPct / 100.0).toFloat().coerceIn(0f, 1f) },
                                        modifier = Modifier.fillMaxWidth().height(6.dp),
                                    )
                                    Text(
                                        text = String.format(
                                            Locale.US,
                                            "Top-up: $%.2f remaining",
                                            topup.remainingUsd,
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = cs.onSurfaceVariant,
                                    )
                                }
                            }
                            (usage.lines + usage.nousLines).forEach { line ->
                                Text(
                                    text = line,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurface,
                                )
                            }
                        }
                    }
                }
            }

            item(key = "models_header") {
                Text("BY MODEL", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
            }

            items(analytics.byModel, key = { it.model }) { row ->
                val rowTokens = row.inputTokens + row.outputTokens
                val fraction = (rowTokens.toFloat() / maxModelTokens.toFloat()).coerceIn(0.02f, 1f)
                val cost = if (row.actualCost > 0.0) row.actualCost else row.estimatedCost
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .testTag("analytics_model_${row.model}"),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            text = row.model.ifBlank { "unknown" },
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = String.format(Locale.US, "%s · $%.4f", formatTokenCount(rowTokens), cost),
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier.fillMaxWidth().height(6.dp),
                    )
                }
            }
        }
        }
    }
}

// ── 6. Segmented Settings Index & Searchable Sub-Pages ────────────────────────

enum class SettingsCategory(val title: String) {
    CONNECTION("Connection"),
    APPEARANCE("Appearance"),
    CHAT("Chat Display"),
    VOICE("Voice & Profile"),
    SECURITY("Security & Lock"),
    NOTIFICATIONS("Notifications & Push"),
    ABOUT("About Diaktor"),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchableSettingsScreen(
    themeSource: ThemeSource,
    themePolarity: ThemePolarity,
    activeSkin: SkinPayload,
    pushEndpoint: String,
    pushStatusMessage: String?,
    onSelectThemeSource: (ThemeSource) -> Unit,
    onSelectThemePolarity: (ThemePolarity) -> Unit,
    onSelectPreviewSkin: (SkinPayload) -> Unit,
    pureBlackOled: Boolean = false,
    flatNoGlow: Boolean = false,
    uiDesignStyle: UiDesignStyle = UiDesignStyle.AUTO,
    hapticsEnabled: Boolean = true,
    onTogglePureBlackOled: (Boolean) -> Unit = {},
    onToggleFlatNoGlow: (Boolean) -> Unit = {},
    onSelectUiDesignStyle: (UiDesignStyle) -> Unit = {},
    onToggleHapticsEnabled: (Boolean) -> Unit = {},
    hideComposerMic: Boolean = false,
    onToggleHideComposerMic: (Boolean) -> Unit = {},
    notifyChatTurnEnd: Boolean = true,
    cronNotificationMode: com.hermes.android.data.repository.CronNotificationMode = com.hermes.android.data.repository.CronNotificationMode.OFF,
    onToggleNotifyChatTurnEnd: (Boolean) -> Unit = {},
    onSelectCronNotificationMode: (com.hermes.android.data.repository.CronNotificationMode) -> Unit = {},
    onRegisterPushEndpoint: (String) -> Unit,
    onRequestUnifiedPushDistributor: () -> Unit,
    onOpenDestination: (WorkspaceDestination) -> Unit,
    onOpenPairing: () -> Unit,
    onBack: () -> Unit,
    thinkingVerbosity: ThinkingVerbosity = ThinkingVerbosity.SUMMARY,
    toolCallVerbosity: ToolCallVerbosity = ToolCallVerbosity.COMPACT,
    toolCallLayout: ToolCallLayout = ToolCallLayout.COLLAPSED_GROUP,
    toolCallsExpandedByDefault: Boolean = false,
    onSelectThinkingVerbosity: (ThinkingVerbosity) -> Unit = {},
    onSelectToolCallVerbosity: (ToolCallVerbosity) -> Unit = {},
    onSelectToolCallLayout: (ToolCallLayout) -> Unit = {},
    onSelectToolCallsExpandedByDefault: (Boolean) -> Unit = {},
    connectionDiagnostics: ConnectionDiagnosticsState = ConnectionDiagnosticsState(),
    onRunConnectionDiagnostics: () -> Unit = {},
    serverName: String = "Hermes",
    isOnline: Boolean = false,
    voiceEngineLabel: String = "Auto",
    voiceProfileName: String = "default",
    onOpenVoiceWizard: (() -> Unit)? = null,
    profiles: List<com.hermes.android.database.entity.ProfileEntity> = emptyList(),
    lockedProfileName: String? = null,
    onSetLockedProfile: (String?) -> Unit = {},
    smartStartEnabled: Boolean = false,
    smartStartInstruction: String = com.hermes.android.protocol.model.SmartStartSeedBuilder.DEFAULT_INSTRUCTION,
    onToggleSmartStart: (Boolean) -> Unit = {},
    onChangeSmartStartInstruction: (String) -> Unit = {},
    shortAnswersEnabled: Boolean = false,
    onToggleShortAnswers: (Boolean) -> Unit = {},
    readingPreferences: ReadingPreferences = ReadingPreferences.DEFAULT,
    onUpdateReadingPreferences: (ReadingPreferences) -> Unit = {},
    onResetReadingPreferences: () -> Unit = {},
    customThemes: List<com.hermes.android.ui.theme.CustomTheme> = emptyList(),
    onSaveCustomTheme: (com.hermes.android.ui.theme.CustomTheme) -> Unit = {},
    onDeleteCustomTheme: (String) -> Unit = {},
    smartRepliesEnabled: Boolean = true,
    smartRepliesPluginStatus: com.hermes.android.ui.state.SmartRepliesPluginStatus = com.hermes.android.ui.state.SmartRepliesPluginStatus.UNKNOWN,
    smartRepliesStatusNote: String? = null,
    onToggleSmartReplies: (Boolean) -> Unit = {},
    onInstallSmartRepliesPlugin: (() -> Unit)? = null,
    transportAuthSummary: com.hermes.android.ui.state.ServerTransportAuthSummary = com.hermes.android.ui.state.ServerTransportAuthSummary(),
    onSaveCloudflareAccess: ((clientId: String, clientSecret: String) -> Unit)? = null,
    onImportClientCert: (() -> Unit)? = null,
    onClearTransportAuth: (() -> Unit)? = null,
    onExportEncryptedBackup: ((passphrase: String) -> Unit)? = null,
    onImportEncryptedBackup: (() -> Unit)? = null,
    canUndoBackupRestore: Boolean = false,
    onUndoBackupRestore: (() -> Unit)? = null,
    interactiveCardsEnabled: Boolean = true,
    onToggleInteractiveCards: (Boolean) -> Unit = {},
    wearCompanion: com.hermes.android.wear.WearCompanionUiState = com.hermes.android.wear.WearCompanionUiState(),
    onRefreshWatches: () -> Unit = {},
    onSendWatchHandoff: ((nodeId: String, watchName: String, optionalPairCode: String?) -> Unit)? = null,
    initialCategory: SettingsCategory? = null,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val appLockController = com.hermes.android.applock.LocalAppLockController.current
    val appLockPolicy = appLockController?.session?.policy
    val appLockEnabled = appLockPolicy?.enabled == true
    val appLockTimeoutMs = appLockPolicy?.timeoutMs ?: com.hermes.android.applock.AppLockPolicy.DEFAULT_TIMEOUT_MS
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by rememberSaveable { mutableStateOf(initialCategory) }
    var endpointDraft by remember(pushEndpoint) { mutableStateOf(pushEndpoint) }
    val q = searchQuery.trim().lowercase()

    BackHandler(enabled = selectedCategory != null) {
        selectedCategory = null
    }

    val searching = q.isNotEmpty()
    val showIndex = !searching && selectedCategory == null
    val queryTerms = remember(q) { q.split(Regex("\\s+")).filter { it.isNotEmpty() } }
    fun matchesKeywords(keywords: List<String>): Boolean =
        searching && queryTerms.isNotEmpty() && queryTerms.all { term -> keywords.any { kw -> kw.contains(term) } }

    val showChatDisplay = selectedCategory == SettingsCategory.CHAT || matchesKeywords(
        listOf(
            "chat", "thinking", "reasoning", "tool", "tools", "verbose", "verbosity",
            "collapse", "collapsed", "expand", "expanded", "lines", "individual", "markdown", "display",
            "smart", "start", "instruction", "reply", "replies", "suggest", "suggested", "next", "prompt",
            "interactive", "cards", "a2ui", "screens", "plugin",
            "short", "answers", "concise", "reading", "typography", "font", "serif", "sans",
            "line", "height", "paragraph", "gap", "spacing", "width", "code", "ligatures", "wrap",
            "outline", "heading", "headings", "jump", "section", "focus", "ruler",
            "table", "pinned", "column", "striped", "rows", "hairlines", "reader", "announce", "completion", "talkback",
        )
    )
    val showAppearance = selectedCategory == SettingsCategory.APPEARANCE || matchesKeywords(
        listOf(
            "theme", "skin", "dark", "light", "wallpaper", "color", "appearance",
            "tokyo", "catppuccin", "nord", "dracula", "gruvbox", "oled", "amoled", "black", "flat", "glow",
            "contrast", "high", "obsidian", "cobalt", "amber", "emerald", "hc",
            "style", "expressive", "one", "ui", "samsung", "haptic", "haptics", "vibration",
            "custom", "editor", "palette", "fix", "compare",
        )
    )
    val showNotificationCategories = selectedCategory == SettingsCategory.NOTIFICATIONS || matchesKeywords(
        listOf(
            "notification", "notifications", "alert", "reply", "replies", "shade",
            "quiet", "mute", "scheduled", "category", "categories", "channel",
        )
    )
    val showEncryptedPush = selectedCategory == SettingsCategory.NOTIFICATIONS || matchesKeywords(
        listOf(
            "push", "unifiedpush", "fcm", "notification", "notifications", "alert", "encrypt", "e2ee", "endpoint",
        )
    )
    val showPush = showNotificationCategories || showEncryptedPush
    val showHost = selectedCategory == SettingsCategory.CONNECTION || matchesKeywords(
        listOf(
            "pair", "host", "server", "qr", "tailscale", "lan", "check", "connection", "diagnostics", "websocket",
            "mtls", "certificate", "cert", "p12", "pfx", "cloudflare", "access", "header", "watch", "wear", "pixel",
        )
    )
    val showVoice = selectedCategory == SettingsCategory.VOICE || matchesKeywords(
        listOf(
            "voice", "gemini", "live", "stt", "tts", "mic", "wizard", "call", "dictation", "composer", "hide",
        )
    )
    val showSecurity = selectedCategory == SettingsCategory.SECURITY || matchesKeywords(
        listOf(
            "security", "lock", "biometric", "fingerprint", "pin", "privacy", "secure", "timeout", "profile",
            "backup", "restore", "export", "import", "encrypted", "passphrase",
            "vault", "saved", "logins", "passwords", "credentials", "2fa", "totp",
        )
    )
    val showAbout = selectedCategory == SettingsCategory.ABOUT || matchesKeywords(
        listOf(
            "about", "version", "diaktor", "keystore",
        )
    )

    val matchingControlSurfaces = remember(q) {
        WorkspaceDestination.entries.filter { dest ->
            dest != WorkspaceDestination.SETTINGS && dest != WorkspaceDestination.PAIRING && (
                q.isEmpty() || dest.title.lowercase().contains(q) || dest.subtitle.lowercase().contains(q)
            )
        }
    }
    val hasSearchMatches = !searching ||
        showChatDisplay || showAppearance || showPush || showHost || showVoice || showSecurity || showAbout ||
        matchingControlSurfaces.isNotEmpty()

    val polarityLabel = when (themePolarity) {
        ThemePolarity.SYSTEM -> "Auto"
        ThemePolarity.DARK -> "Dark"
        ThemePolarity.LIGHT -> "Light"
    }
    val appearanceSummary = buildString {
        if (themeSource == ThemeSource.SYSTEM_WALLPAPER) {
            append("System Wallpaper · $polarityLabel")
        } else {
            append("${BuiltinSkins.displayLabel(activeSkin.name)} · $polarityLabel")
        }
        if (pureBlackOled) append(" · OLED")
        if (flatNoGlow) append(" · Flat")
        append(" · ${uiDesignStyle.resolve().label}")
    }
    val chatSummary = "${thinkingVerbosity.label} thinking · ${toolCallVerbosity.label} tools"
    val connectionSummary = "${if (isOnline) "Connected" else "Offline"} · ${serverName.ifBlank { "Hermes" }}"
    val voiceSummary = "$voiceEngineLabel · $voiceProfileName"
    val securitySummary = buildString {
        append(
            if (appLockEnabled) {
                "App Lock (${com.hermes.android.applock.AppLockPolicy.timeoutLabel(appLockTimeoutMs)})"
            } else {
                "App Lock off"
            }
        )
        append(" · ")
        append(if (!lockedProfileName.isNullOrBlank()) "Locked: $lockedProfileName" else "Profile unlocked")
    }
    val pushSummary = buildString {
        append(if (notifyChatTurnEnd) "Chat replies On" else "Chat replies Off")
        append(" · Cron: ${cronNotificationMode.label}")
    }
    val aboutSummary = "v${BuildConfig.VERSION_NAME} · Native Hermes Client"

    Column(modifier = modifier.fillMaxSize().background(cs.background).testTag("settings_screen")) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .background(cs.surfaceContainerLow)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = {
                    if (selectedCategory != null) selectedCategory = null else onBack()
                },
                modifier = Modifier
                    .size(48.dp)
                    .testTag("settings_back_button"),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "Back",
                    tint = cs.onSurface,
                )
            }
            Text(
                text = selectedCategory?.title ?: "Settings",
                style = MaterialTheme.typography.titleMedium,
                color = cs.onSurface,
            )
        }
        HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)

        if (selectedCategory == null) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                singleLine = true,
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, tint = cs.onSurfaceVariant) },
                trailingIcon = if (searchQuery.isNotEmpty()) {
                    {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Outlined.Close, contentDescription = "Clear search", tint = cs.onSurfaceVariant)
                        }
                    }
                } else null,
                placeholder = { Text("Search settings, push, skins, cron, MCP…") },
                shape = RoundedCornerShape(28.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .testTag("settings_global_search"),
            )
        } else {
            Spacer(Modifier.height(10.dp))
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .testTag("settings_list"),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (showIndex) {
                item(key = "segmented_index") {
                    val rows: List<Triple<SettingsCategory, ImageVector, String>> = listOf(
                        Triple(SettingsCategory.CONNECTION, Icons.Outlined.Dns, connectionSummary),
                        Triple(SettingsCategory.APPEARANCE, Icons.Outlined.Palette, appearanceSummary),
                        Triple(SettingsCategory.CHAT, Icons.AutoMirrored.Outlined.Chat, chatSummary),
                        Triple(SettingsCategory.VOICE, Icons.Outlined.GraphicEq, voiceSummary),
                        Triple(SettingsCategory.SECURITY, Icons.Outlined.Lock, securitySummary),
                        Triple(SettingsCategory.NOTIFICATIONS, Icons.Outlined.Notifications, pushSummary),
                        Triple(SettingsCategory.ABOUT, Icons.Outlined.Info, aboutSummary),
                    )
                    ExpressiveCardGroup(
                        modifier = Modifier.testTag("settings_segmented_index"),
                    ) {
                        rows.forEach { (category, icon, summary) ->
                            ExpressiveNavigationRow(
                                icon = icon,
                                title = category.title,
                                subtitle = summary,
                                onClick = { selectedCategory = category },
                                modifier = Modifier.testTag("settings_category_${category.name}"),
                            )
                        }
                    }
                }
            }
            if (searching && !hasSearchMatches) {
                item(key = "settings_search_empty") {
                    Surface(
                        color = cs.surfaceContainer,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_search_empty"),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "No settings match \"${searchQuery.trim()}\"",
                                style = MaterialTheme.typography.titleSmall,
                                color = cs.onSurface,
                            )
                            Text(
                                text = "Try searching for theme, voice, push, smart start, or cron.",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                            )
                            OutlinedButton(
                                onClick = { searchQuery = "" },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text("Clear search")
                            }
                        }
                    }
                }
            }
            if (showChatDisplay) {
                item(key = "chat_display") {
                    Surface(
                        color = cs.surfaceContainer,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_chat_display_section"),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = "CHAT DISPLAY (THINKING & TOOLS)",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant,
                            )

                            // Thinking Verbosity
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "Thinking & Reasoning",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = cs.onSurface,
                                )
                                Text(
                                    text = thinkingVerbosity.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant,
                                )
                                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                    ThinkingVerbosity.entries.forEachIndexed { idx, opt ->
                                        SegmentedButton(
                                            selected = thinkingVerbosity == opt,
                                            onClick = { onSelectThinkingVerbosity(opt) },
                                            shape = SegmentedButtonDefaults.itemShape(idx, ThinkingVerbosity.entries.size),
                                            modifier = Modifier
                                                .heightIn(min = 44.dp)
                                                .testTag("settings_thinking_${opt.name}"),
                                        ) {
                                            Text(opt.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }

                            HorizontalDivider(thickness = 0.5.dp, color = cs.outlineVariant)

                            // Tool Call Verbosity
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "Tool Call Verbosity",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = cs.onSurface,
                                )
                                Text(
                                    text = toolCallVerbosity.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant,
                                )
                                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                    ToolCallVerbosity.entries.forEachIndexed { idx, opt ->
                                        SegmentedButton(
                                            selected = toolCallVerbosity == opt,
                                            onClick = { onSelectToolCallVerbosity(opt) },
                                            shape = SegmentedButtonDefaults.itemShape(idx, ToolCallVerbosity.entries.size),
                                            modifier = Modifier
                                                .heightIn(min = 44.dp)
                                                .testTag("settings_tool_verbosity_${opt.name}"),
                                        ) {
                                            Text(opt.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }

                            if (toolCallVerbosity != ToolCallVerbosity.OFF) {
                                HorizontalDivider(thickness = 0.5.dp, color = cs.outlineVariant)

                                // Tool Call Layout (Collapsed vs Individual Lines)
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = "Tool Call Layout",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = cs.onSurface,
                                    )
                                    Text(
                                        text = toolCallLayout.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cs.onSurfaceVariant,
                                    )
                                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                        ToolCallLayout.entries.forEachIndexed { idx, opt ->
                                            SegmentedButton(
                                                selected = toolCallLayout == opt,
                                                onClick = { onSelectToolCallLayout(opt) },
                                                shape = SegmentedButtonDefaults.itemShape(idx, ToolCallLayout.entries.size),
                                                modifier = Modifier
                                                    .heightIn(min = 44.dp)
                                                    .testTag("settings_tool_layout_${opt.name}"),
                                            ) {
                                                Text(opt.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                }

                                HorizontalDivider(thickness = 0.5.dp, color = cs.outlineVariant)

                                // Default Tool Call State (Collapsed vs Expanded)
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = "Tool Calls by Default",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = cs.onSurface,
                                    )
                                    Text(
                                        text = if (toolCallsExpandedByDefault) {
                                            "Start with tool calls expanded in the chat timeline"
                                        } else {
                                            "Start with tool calls collapsed; tap to expand"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cs.onSurfaceVariant,
                                    )
                                    val defaultStates = listOf(false to "Collapsed", true to "Expanded")
                                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                        defaultStates.forEachIndexed { idx, (isExpanded, label) ->
                                            SegmentedButton(
                                                selected = toolCallsExpandedByDefault == isExpanded,
                                                onClick = { onSelectToolCallsExpandedByDefault(isExpanded) },
                                                shape = SegmentedButtonDefaults.itemShape(idx, defaultStates.size),
                                                modifier = Modifier
                                                    .heightIn(min = 44.dp)
                                                    .testTag(
                                                        if (isExpanded) {
                                                            "settings_tool_default_expanded"
                                                        } else {
                                                            "settings_tool_default_collapsed"
                                                        }
                                                    ),
                                            ) {
                                                Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                item(key = "smart_start_settings") {
                    var instructionDraft by rememberSaveable { mutableStateOf(smartStartInstruction) }
                    var lastPersistedInstruction by remember { mutableStateOf(smartStartInstruction) }
                    LaunchedEffect(smartStartInstruction) {
                        if (smartStartInstruction != lastPersistedInstruction) {
                            lastPersistedInstruction = smartStartInstruction
                            instructionDraft = smartStartInstruction
                        }
                    }
                    LaunchedEffect(instructionDraft) {
                        if (instructionDraft != lastPersistedInstruction) {
                            kotlinx.coroutines.delay(350L)
                            lastPersistedInstruction = instructionDraft
                            onChangeSmartStartInstruction(instructionDraft)
                        }
                    }
                    Surface(
                        color = cs.surfaceContainer,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_smart_start_section"),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "SMART START",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = "Smart Start",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = cs.onSurface,
                                    )
                                    Text(
                                        text = "Automatically sends a hidden standing instruction at the start of every new chat so Hermes tailors replies for your phone.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cs.onSurfaceVariant,
                                    )
                                }
                                ExpressiveSwitch(
                                    checked = smartStartEnabled,
                                    onCheckedChange = onToggleSmartStart,
                                    modifier = Modifier.testTag("settings_smart_start_toggle"),
                                )
                            }
                            if (smartStartEnabled) {
                                OutlinedTextField(
                                    value = instructionDraft,
                                    onValueChange = { next ->
                                        instructionDraft = next
                                    },
                                    minLines = 2,
                                    maxLines = 6,
                                    label = { Text("Standing instruction") },
                                    placeholder = { Text(com.hermes.android.protocol.model.SmartStartSeedBuilder.DEFAULT_INSTRUCTION) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("settings_smart_start_input"),
                                )
                                val presets = listOf(
                                    "Concise for phone" to "I'm on my phone: keep replies concise and easy to scan.",
                                    "Direct & brief" to "Be direct, skip preamble, and lead with the answer.",
                                    "Bullets & action" to "Prefer short bullet points and clear next steps.",
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    presets.forEach { (label, prompt) ->
                                        FilterChip(
                                            selected = instructionDraft.trim() == prompt,
                                            onClick = {
                                                instructionDraft = prompt
                                                lastPersistedInstruction = prompt
                                                onChangeSmartStartInstruction(prompt)
                                            },
                                            label = { Text(label) },
                                            modifier = Modifier.testTag("settings_smart_start_preset_${label.lowercase().replace(' ', '_')}"),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                item(key = "short_answers_settings") {
                    Surface(
                        color = cs.surfaceContainer,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_short_answers_section"),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "SHORT ANSWERS",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = "Short answers",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = cs.onSurface,
                                    )
                                    Text(
                                        text = "Ask Hermes for brief, direct replies on future messages. Takes effect immediately without changing Smart Start.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cs.onSurfaceVariant,
                                    )
                                }
                                ExpressiveSwitch(
                                    checked = shortAnswersEnabled,
                                    onCheckedChange = onToggleShortAnswers,
                                    modifier = Modifier.testTag("settings_short_answers_toggle"),
                                )
                            }
                        }
                    }
                }
                item(key = "reading_typography_settings") {
                    val reading = readingPreferences.normalized()
                    Surface(
                        color = cs.surfaceContainer,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_reading_typography_section"),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "READING & TYPOGRAPHY",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cs.onSurfaceVariant,
                                )
                                OutlinedButton(
                                    onClick = onResetReadingPreferences,
                                    enabled = !reading.isDefault,
                                    modifier = Modifier.testTag("settings_reading_reset_button"),
                                ) {
                                    Text("Reset reading")
                                }
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "Body font",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = cs.onSurface,
                                )
                                ExpressiveSegmentedPillRow(
                                    items = ReadingBodyFont.entries,
                                    selectedItem = reading.bodyFont,
                                    onSelect = { onUpdateReadingPreferences(reading.copy(bodyFont = it)) },
                                    labelOf = { it.label },
                                    itemTag = { "settings_reading_font_${it.name}" },
                                )
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text("Text size", style = MaterialTheme.typography.titleSmall, color = cs.onSurface)
                                    Text(
                                        text = "${(reading.textScale * 100).roundToInt()}%",
                                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = HermesMono),
                                        color = cs.primary,
                                    )
                                }
                                Slider(
                                    value = reading.textScale,
                                    onValueChange = { onUpdateReadingPreferences(reading.copy(textScale = (it * 20f).roundToInt() / 20f)) },
                                    valueRange = 0.85f..1.50f,
                                    steps = 12,
                                    modifier = Modifier.testTag("settings_reading_text_scale_slider"),
                                )
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text("Line height", style = MaterialTheme.typography.titleSmall, color = cs.onSurface)
                                    Text(
                                        text = String.format(java.util.Locale.US, "%.2f×", reading.lineHeightMultiplier),
                                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = HermesMono),
                                        color = cs.primary,
                                    )
                                }
                                Slider(
                                    value = reading.lineHeightMultiplier,
                                    onValueChange = { onUpdateReadingPreferences(reading.copy(lineHeightMultiplier = (it * 20f).roundToInt() / 20f)) },
                                    valueRange = 1.25f..2.00f,
                                    steps = 14,
                                    modifier = Modifier.testTag("settings_reading_line_height_slider"),
                                )
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text("Paragraph gap", style = MaterialTheme.typography.titleSmall, color = cs.onSurface)
                                    Text(
                                        text = "${reading.paragraphGapDp} dp",
                                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = HermesMono),
                                        color = cs.primary,
                                    )
                                }
                                Slider(
                                    value = reading.paragraphGapDp.toFloat(),
                                    onValueChange = { onUpdateReadingPreferences(reading.copy(paragraphGapDp = it.roundToInt())) },
                                    valueRange = 6f..20f,
                                    steps = 13,
                                    modifier = Modifier.testTag("settings_reading_paragraph_gap_slider"),
                                )
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "Reading width (tablets & landscape)",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = cs.onSurface,
                                )
                                ExpressiveSegmentedPillRow(
                                    items = ReadingWidthMode.entries,
                                    selectedItem = reading.readingWidth,
                                    onSelect = { onUpdateReadingPreferences(reading.copy(readingWidth = it)) },
                                    labelOf = { it.label },
                                    itemTag = { "settings_reading_width_${it.name}" },
                                )
                            }
                            ExpressiveToggleRow(
                                title = "Wide text spacing",
                                subtitle = "Apply WCAG 1.4.12 increased letter spacing to prose for easier scanning.",
                                checked = reading.wideTextSpacing,
                                onCheckedChange = { onUpdateReadingPreferences(reading.copy(wideTextSpacing = it)) },
                                switchModifier = Modifier.testTag("settings_reading_wide_spacing_toggle"),
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text("Code block size", style = MaterialTheme.typography.titleSmall, color = cs.onSurface)
                                    Text(
                                        text = "${(reading.codeTextScale * 100).roundToInt()}%",
                                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = HermesMono),
                                        color = cs.primary,
                                    )
                                }
                                Slider(
                                    value = reading.codeTextScale,
                                    onValueChange = { onUpdateReadingPreferences(reading.copy(codeTextScale = (it * 20f).roundToInt() / 20f)) },
                                    valueRange = 0.80f..1.25f,
                                    steps = 8,
                                    modifier = Modifier.testTag("settings_reading_code_scale_slider"),
                                )
                            }
                            ExpressiveToggleRow(
                                title = "Code ligatures",
                                subtitle = "Render programming ligatures in JetBrains Mono code blocks.",
                                checked = reading.codeLigatures,
                                onCheckedChange = { onUpdateReadingPreferences(reading.copy(codeLigatures = it)) },
                                switchModifier = Modifier.testTag("settings_reading_code_ligatures_toggle"),
                            )
                            ExpressiveToggleRow(
                                title = "Wrap long code lines",
                                subtitle = "Wrap code blocks instead of scrolling horizontally.",
                                checked = reading.wrapCodeLines,
                                onCheckedChange = { onUpdateReadingPreferences(reading.copy(wrapCodeLines = it)) },
                                switchModifier = Modifier.testTag("settings_reading_wrap_code_toggle"),
                            )
                            ExpressiveToggleRow(
                                title = "Heading navigation",
                                subtitle = "Show a collapsible Jump to section outline on replies with multiple headings.",
                                checked = reading.headingNavigation,
                                onCheckedChange = { onUpdateReadingPreferences(reading.copy(headingNavigation = it)) },
                                switchModifier = Modifier.testTag("settings_reading_heading_nav_toggle"),
                            )
                            ExpressiveToggleRow(
                                title = "Paragraph focus",
                                subtitle = "Tap or step through one paragraph at a time while dimming surrounding text.",
                                checked = reading.paragraphFocus,
                                onCheckedChange = { onUpdateReadingPreferences(reading.copy(paragraphFocus = it)) },
                                switchModifier = Modifier.testTag("settings_reading_paragraph_focus_toggle"),
                            )
                            ExpressiveToggleRow(
                                title = "Reading ruler",
                                subtitle = "Overlay a subtle horizontal reading guide across the chat.",
                                checked = reading.readingRuler,
                                onCheckedChange = { onUpdateReadingPreferences(reading.copy(readingRuler = it)) },
                                switchModifier = Modifier.testTag("settings_reading_ruler_toggle"),
                            )
                            if (reading.readingRuler) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text("Ruler position", style = MaterialTheme.typography.titleSmall, color = cs.onSurface)
                                        Text(
                                            text = "${(reading.readingRulerPosition * 100).roundToInt()}%",
                                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = HermesMono),
                                            color = cs.primary,
                                        )
                                    }
                                    Slider(
                                        value = reading.readingRulerPosition,
                                        onValueChange = { onUpdateReadingPreferences(reading.copy(readingRulerPosition = (it * 20f).roundToInt() / 20f)) },
                                        valueRange = 0.05f..0.95f,
                                        steps = 17,
                                        modifier = Modifier.testTag("settings_reading_ruler_position_slider"),
                                    )
                                }
                            }
                            ExpressiveToggleRow(
                                title = "Pin first table column",
                                subtitle = "Keep the first column fixed when horizontally scrolling wide tables.",
                                checked = reading.tablePinnedFirstColumn,
                                onCheckedChange = { onUpdateReadingPreferences(reading.copy(tablePinnedFirstColumn = it)) },
                                switchModifier = Modifier.testTag("settings_reading_table_pin_toggle"),
                            )
                            ExpressiveToggleRow(
                                title = "Striped table rows",
                                subtitle = "Alternate subtle row shading for easier table scanning.",
                                checked = reading.tableStripedRows,
                                onCheckedChange = { onUpdateReadingPreferences(reading.copy(tableStripedRows = it)) },
                                switchModifier = Modifier.testTag("settings_reading_table_stripes_toggle"),
                            )
                            ExpressiveToggleRow(
                                title = "Table row hairlines",
                                subtitle = "Show horizontal divider lines between table rows.",
                                checked = reading.tableRowLines,
                                onCheckedChange = { onUpdateReadingPreferences(reading.copy(tableRowLines = it)) },
                                switchModifier = Modifier.testTag("settings_reading_table_lines_toggle"),
                            )
                            ExpressiveToggleRow(
                                title = "Completion-only announcement",
                                subtitle = "Announce via TalkBack when a reply finishes without reading the response text.",
                                checked = reading.announceCompletionOnly,
                                onCheckedChange = { onUpdateReadingPreferences(reading.copy(announceCompletionOnly = it)) },
                                switchModifier = Modifier.testTag("settings_reading_announce_completion_toggle"),
                            )
                        }
                    }
                }
                item(key = "smart_replies_settings") {
                    Surface(
                        color = cs.surfaceContainer,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_smart_replies_section"),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "SMART REPLIES",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = "Smart Replies",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = cs.onSurface,
                                    )
                                    Text(
                                        text = "Suggests a likely follow-up reply as a chip above an empty composer after Hermes responds. Tap to fill without auto-sending.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cs.onSurfaceVariant,
                                    )
                                }
                                ExpressiveSwitch(
                                    checked = smartRepliesEnabled,
                                    onCheckedChange = onToggleSmartReplies,
                                    modifier = Modifier.testTag("settings_smart_replies_toggle"),
                                )
                            }
                            if (smartRepliesEnabled) {
                                val statusLine = smartRepliesStatusNote ?: when (smartRepliesPluginStatus) {
                                    com.hermes.android.ui.state.SmartRepliesPluginStatus.READY ->
                                        "Next Prompt plugin is active on your Hermes host."
                                    com.hermes.android.ui.state.SmartRepliesPluginStatus.NOT_INSTALLED ->
                                        "Requires the Next Prompt plugin on your Hermes host."
                                    com.hermes.android.ui.state.SmartRepliesPluginStatus.INSTALLING ->
                                        "Installing Next Prompt plugin on your Hermes host…"
                                    com.hermes.android.ui.state.SmartRepliesPluginStatus.NEEDS_RESTART ->
                                        "Plugin installed — restart your Hermes gateway to activate Smart Replies."
                                    com.hermes.android.ui.state.SmartRepliesPluginStatus.UNKNOWN ->
                                        "Uses the Hermes Next Prompt plugin when installed on your host."
                                }
                                Text(
                                    text = statusLine,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (smartRepliesPluginStatus == com.hermes.android.ui.state.SmartRepliesPluginStatus.READY) {
                                        cs.primary
                                    } else {
                                        cs.onSurfaceVariant
                                    },
                                    modifier = Modifier.testTag("settings_smart_replies_status"),
                                )
                                if (smartRepliesPluginStatus == com.hermes.android.ui.state.SmartRepliesPluginStatus.NOT_INSTALLED &&
                                    onInstallSmartRepliesPlugin != null
                                ) {
                                    OutlinedButton(
                                        onClick = onInstallSmartRepliesPlugin,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 44.dp)
                                            .testTag("settings_smart_replies_install_button"),
                                    ) {
                                        Text("Install Next Prompt Plugin")
                                    }
                                }
                            }
                        }
                    }
                }
                item(key = "interactive_agent_cards_settings") {
                    Surface(
                        color = cs.surfaceContainer,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_interactive_cards_section"),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "INTERACTIVE AGENT CARDS (A2UI)",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = "Render interactive cards in chat",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = cs.onSurface,
                                    )
                                    Text(
                                        text = "Displays A2UI buttons, forms, code blocks, diff cards, and quick approvals from Hermes & gateway plugins inline in the timeline.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cs.onSurfaceVariant,
                                    )
                                }
                                ExpressiveSwitch(
                                    checked = interactiveCardsEnabled,
                                    onCheckedChange = onToggleInteractiveCards,
                                    modifier = Modifier.testTag("settings_interactive_cards_toggle"),
                                )
                            }
                        }
                    }
                }
            }

            if (showAppearance) {
                item(key = "appearance") {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.testTag("settings_appearance_section"),
                    ) {
                        Text("APPEARANCE & SKIN", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                        ExpressiveSegmentedPillRow(
                            items = listOf(ThemeSource.SYNC_WITH_SERVER, ThemeSource.SYSTEM_WALLPAPER),
                            selectedItem = themeSource,
                            onSelect = onSelectThemeSource,
                            labelOf = { src ->
                                if (src == ThemeSource.SYNC_WITH_SERVER) "Hermes Skin" else "System Wallpaper"
                            },
                        )
                        ExpressiveSegmentedPillRow(
                            items = listOf(ThemePolarity.SYSTEM, ThemePolarity.DARK, ThemePolarity.LIGHT),
                            selectedItem = themePolarity,
                            onSelect = onSelectThemePolarity,
                            labelOf = { pol ->
                                when (pol) {
                                    ThemePolarity.SYSTEM -> "Auto"
                                    ThemePolarity.DARK -> "Dark"
                                    ThemePolarity.LIGHT -> "Light"
                                }
                            },
                        )
                    }
                }
                item(key = "appearance_themes") {
                    val isDarkPreview = when (themePolarity) {
                        ThemePolarity.DARK -> true
                        ThemePolarity.LIGHT -> false
                        ThemePolarity.SYSTEM -> androidx.compose.foundation.isSystemInDarkTheme()
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "THEMES",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                        )
                        BuiltinSkins.all.chunked(3).forEach { rowSkins ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                for (skin in rowSkins) {
                                    val selected = activeSkin.name.equals(skin.name, ignoreCase = true)
                                    ThemeSwatchCard(
                                        skin = skin,
                                        selected = selected,
                                        isDarkPreview = isDarkPreview,
                                        onClick = { onSelectPreviewSkin(skin) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("settings_skin_${skin.name}"),
                                    )
                                }
                                repeat(3 - rowSkins.size) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
                item(key = "appearance_ui_style") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "UI STYLE & FEEL",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                        )
                        ExpressiveSegmentedPillRow(
                            items = UiDesignStyle.entries,
                            selectedItem = uiDesignStyle,
                            onSelect = onSelectUiDesignStyle,
                            labelOf = { it.label },
                            itemTag = { "settings_ui_style_${it.name}" },
                        )
                        Text(
                            text = if (uiDesignStyle == UiDesignStyle.AUTO) {
                                "Auto → ${uiDesignStyle.resolve().label} (${uiDesignStyle.subtitle})"
                            } else {
                                uiDesignStyle.subtitle
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }
                item(key = "appearance_toggles") {
                    ExpressiveCardGroup {
                        ExpressiveToggleRow(
                            title = "Pure-Black OLED Backdrop",
                            subtitle = "Use a true #000000 canvas in Dark mode for OLED screens.",
                            checked = pureBlackOled,
                            onCheckedChange = onTogglePureBlackOled,
                            switchModifier = Modifier.testTag("settings_pure_black_oled_toggle"),
                        )
                        ExpressiveToggleRow(
                            title = "Flat / No-Glow Surfaces",
                            subtitle = "Turn off luminous ring glow and halo bloom for a flatter aesthetic.",
                            checked = flatNoGlow,
                            onCheckedChange = onToggleFlatNoGlow,
                            switchModifier = Modifier.testTag("settings_flat_no_glow_toggle"),
                        )
                        ExpressiveToggleRow(
                            title = "Tactile Haptics",
                            subtitle = "Subtle haptic ticks on switches, pills, send actions, and swipes.",
                            checked = hapticsEnabled,
                            onCheckedChange = onToggleHapticsEnabled,
                            switchModifier = Modifier.testTag("settings_haptics_toggle"),
                        )
                    }
                }
                item(key = "custom_themes_section") {
                    CustomThemesSection(
                        customThemes = customThemes,
                        activeSkinName = activeSkin.name,
                        onSelectSkin = { themeId ->
                            customThemes.firstOrNull { it.id == themeId }?.let {
                                onSelectPreviewSkin(it.toSkinPayload())
                            }
                        },
                        onSaveCustomTheme = onSaveCustomTheme,
                        onDeleteCustomTheme = onDeleteCustomTheme,
                    )
                }
            }

            if (showNotificationCategories) {
                item(key = "notification_categories") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "NOTIFICATION CATEGORIES",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                        )
                        ExpressiveCardGroup(
                            modifier = Modifier.testTag("settings_notification_categories_card"),
                        ) {
                            ExpressiveToggleRow(
                                title = "Live Chat Replies",
                                subtitle = "Notify when a live chat finishes replying in the background (never triggered by cron jobs).",
                                checked = notifyChatTurnEnd,
                                onCheckedChange = onToggleNotifyChatTurnEnd,
                                switchModifier = Modifier.testTag("settings_notify_chat_replies_toggle"),
                            )
                            ExpressiveGroupItemSurface {
                                Column(
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = "Scheduled Cron Runs",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = cs.onSurface,
                                    )
                                    Text(
                                        text = cronNotificationMode.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cs.onSurfaceVariant,
                                    )
                                    ExpressiveSegmentedPillRow(
                                        items = com.hermes.android.data.repository.CronNotificationMode.entries,
                                        selectedItem = cronNotificationMode,
                                        onSelect = onSelectCronNotificationMode,
                                        labelOf = { it.label },
                                        itemTag = { "settings_cron_notify_${it.name}" },
                                    )
                                }
                            }
                        }
                    }
                }
                item(key = "notification_shade_privacy") {
                    Surface(
                        color = cs.surfaceContainer,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_shade_actions_card"),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "SHADE ACTIONS & LOCKSCREEN PRIVACY",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant,
                            )
                            Text(
                                text = if (appLockEnabled) {
                                    "Inline Reply and Allow Once / Deny actions are paused while App Lock is enabled, and notification previews are redacted."
                                } else {
                                    "Active: tap Allow Once / Deny on approval alerts or reply inline directly from the Android notification shade."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            if (showEncryptedPush) {
                item(key = "encrypted_push") {
                    Surface(
                        color = cs.surfaceContainer,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier.fillMaxWidth().testTag("settings_push_section"),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "ENCRYPTED PUSH (${FlavorPushTransport.DISPLAY_NAME})",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant,
                            )
                            Text(
                                text = "Payloads are end-to-end encrypted (RFC 8291 P-256 aes128gcm) before leaving your Hermes host.",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                            )
                            OutlinedTextField(
                                value = endpointDraft,
                                onValueChange = { endpointDraft = it },
                                singleLine = true,
                                label = { Text("Push Endpoint URL / Token") },
                                placeholder = { Text("https://ntfy.sh/up_...") },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("settings_push_endpoint_input"),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(
                                    onClick = onRequestUnifiedPushDistributor,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("settings_push_auto_register"),
                                ) {
                                    Text("Auto-Detect")
                                }
                                Button(
                                    onClick = { onRegisterPushEndpoint(endpointDraft.trim()) },
                                    enabled = endpointDraft.isNotBlank(),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("settings_push_save"),
                                ) {
                                    Text("Register E2EE")
                                }
                            }
                            if (!pushStatusMessage.isNullOrBlank()) {
                                Text(
                                    text = pushStatusMessage,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cs.primary,
                                    modifier = Modifier.testTag("settings_push_status"),
                                )
                            }
                        }
                    }
                }
            }

            if (showHost) {
                item(key = "connection_diagnostics") {
                    ConnectionDiagnosticsCard(
                        diagnostics = connectionDiagnostics,
                        onRunCheck = onRunConnectionDiagnostics,
                    )
                }
                item(key = "host_pairing") {
                    Surface(
                        color = cs.surfaceContainer,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .clip(MaterialTheme.shapes.medium)
                            .clickable(onClick = onOpenPairing)
                            .testTag("settings_open_pairing"),
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column {
                                Text("Pair Hermes Host", style = MaterialTheme.typography.titleSmall, color = cs.onSurface)
                                Text("Scan QR code or enter manual host & pair code", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                            }
                            Text("OPEN", style = MaterialTheme.typography.labelMedium, color = cs.primary)
                        }
                    }
                }
                if (wearCompanion.isSupported && onSendWatchHandoff != null) {
                    item(key = "wear_watch_handoff") {
                        com.hermes.android.ui.pairing.SendToWatchCardSection(
                            serverName = serverName,
                            wearCompanion = wearCompanion,
                            onRefreshWatches = onRefreshWatches,
                            onSendWatchHandoff = onSendWatchHandoff,
                        )
                    }
                }
                item(key = "transport_auth_mtls_cf") {
                    var cfDialogOpen by remember { mutableStateOf(false) }
                    var cfClientIdDraft by remember { mutableStateOf("") }
                    var cfClientSecretDraft by remember { mutableStateOf("") }

                    Surface(
                        color = cs.surfaceContainer,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_transport_auth_card"),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "MTLS & CLOUDFLARE ACCESS",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant,
                            )
                            Text(
                                text = "Attach per-server PKCS#12 (.p12/.pfx) client certificates or Cloudflare Access service tokens to REST calls and /api/ws upgrades.",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                            )
                            Text(
                                text = "Cloudflare Access: " + if (transportAuthSummary.hasCloudflareAccess) {
                                    "Configured (${transportAuthSummary.cfClientIdPreview.ifBlank { "active" }})"
                                } else {
                                    "Not configured"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = if (transportAuthSummary.hasCloudflareAccess) cs.primary else cs.onSurface,
                            )
                            Text(
                                text = "Client Certificate (mTLS): " + if (transportAuthSummary.hasClientCert) {
                                    transportAuthSummary.clientCertLabel.ifBlank { "Imported" }
                                } else {
                                    "Not configured"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = if (transportAuthSummary.hasClientCert) cs.primary else cs.onSurface,
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (onSaveCloudflareAccess != null) {
                                    OutlinedButton(
                                        onClick = { cfDialogOpen = true },
                                        modifier = Modifier
                                            .heightIn(min = 44.dp)
                                            .testTag("settings_cf_access_button"),
                                    ) {
                                        Text("Cloudflare Access")
                                    }
                                }
                                if (onImportClientCert != null) {
                                    OutlinedButton(
                                        onClick = onImportClientCert,
                                        modifier = Modifier
                                            .heightIn(min = 44.dp)
                                            .testTag("settings_mtls_import_button"),
                                    ) {
                                        Text("Import .p12 Cert")
                                    }
                                }
                                if ((transportAuthSummary.hasCloudflareAccess || transportAuthSummary.hasClientCert) &&
                                    onClearTransportAuth != null
                                ) {
                                    OutlinedButton(
                                        onClick = onClearTransportAuth,
                                        modifier = Modifier.heightIn(min = 44.dp),
                                    ) {
                                        Text("Clear", color = cs.error)
                                    }
                                }
                            }
                        }
                    }

                    if (cfDialogOpen && onSaveCloudflareAccess != null) {
                        androidx.compose.material3.AlertDialog(
                            onDismissRequest = { cfDialogOpen = false },
                            title = { Text("Cloudflare Access Service Token") },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = "Applied as CF-Access-Client-Id and CF-Access-Client-Secret on REST and /api/ws for $serverName.",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                    OutlinedTextField(
                                        value = cfClientIdDraft,
                                        onValueChange = { cfClientIdDraft = it },
                                        singleLine = true,
                                        label = { Text("CF-Access-Client-Id") },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    OutlinedTextField(
                                        value = cfClientSecretDraft,
                                        onValueChange = { cfClientSecretDraft = it },
                                        singleLine = true,
                                        label = { Text("CF-Access-Client-Secret") },
                                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            },
                            confirmButton = {
                                Button(
                                    onClick = {
                                        onSaveCloudflareAccess(cfClientIdDraft.trim(), cfClientSecretDraft.trim())
                                        cfClientSecretDraft = ""
                                        cfDialogOpen = false
                                    },
                                    enabled = cfClientIdDraft.isNotBlank() && cfClientSecretDraft.isNotBlank(),
                                ) {
                                    Text("Save")
                                }
                            },
                            dismissButton = {
                                androidx.compose.material3.TextButton(onClick = { cfDialogOpen = false }) {
                                    Text("Cancel")
                                }
                            },
                        )
                    }
                }
            }

            if (showVoice) {
                item(key = "voice_settings") {
                    Surface(
                        color = cs.surfaceContainer,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_voice_section"),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "VOICE & DEDICATED PROFILE",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant,
                            )
                            Text(
                                text = "Engine: $voiceEngineLabel",
                                style = MaterialTheme.typography.titleSmall,
                                color = cs.onSurface,
                            )
                            Text(
                                text = "Voice profile: $voiceProfileName (independent of text chats)",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                            )
                            if (onOpenVoiceWizard != null) {
                                Button(
                                    onClick = onOpenVoiceWizard,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("settings_open_voice_wizard"),
                                ) {
                                    Text("Open Voice Setup Wizard")
                                }
                            }
                            HorizontalDivider(thickness = 0.5.dp, color = cs.outlineVariant)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = "Hide composer mic button",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = cs.onSurface,
                                    )
                                    Text(
                                        text = "Frees horizontal room for the model & thinking pill on narrow screens.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cs.onSurfaceVariant,
                                    )
                                }
                                ExpressiveSwitch(
                                    checked = hideComposerMic,
                                    onCheckedChange = onToggleHideComposerMic,
                                    modifier = Modifier.testTag("settings_hide_composer_mic_toggle"),
                                )
                            }
                        }
                    }
                }
            }

            if (showSecurity) {
                item(key = "app_lock_settings") {
                    Surface(
                        color = cs.surfaceContainer,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_security_section"),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = "APP LOCK & PRIVACY",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = "Require biometrics or screen lock",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = cs.onSurface,
                                    )
                                    Text(
                                        text = "Locks Diaktor when backgrounded or screen turns off, blocks screenshots/recents (FLAG_SECURE), and hides inline notification replies.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cs.onSurfaceVariant,
                                    )
                                }
                                ExpressiveSwitch(
                                    checked = appLockEnabled,
                                    enabled = appLockController != null &&
                                        appLockController.session.pendingAuth == null &&
                                        appLockController.session.credentialRequest == null,
                                    onCheckedChange = { wantEnabled ->
                                        appLockController?.authenticate(
                                            if (wantEnabled) {
                                                com.hermes.android.applock.AppLockAuthAction.ENABLE
                                            } else {
                                                com.hermes.android.applock.AppLockAuthAction.DISABLE
                                            }
                                        )
                                    },
                                    modifier = Modifier.testTag("settings_app_lock_toggle"),
                                )
                            }
                            appLockController?.session?.errorMessage?.let { err ->
                                Text(
                                    text = err,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.error,
                                )
                            }
                            if (appLockController != null && !appLockController.session.deviceSecure) {
                                val ctx = androidx.compose.ui.platform.LocalContext.current
                                androidx.compose.material3.TextButton(
                                    onClick = {
                                        runCatching {
                                            ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS))
                                        }
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text("Open Android Security Settings")
                                }
                            }
                            if (appLockEnabled) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = "Re-lock timeout",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = cs.onSurface,
                                    )
                                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                        val timeouts = com.hermes.android.applock.AppLockPolicy.TIMEOUTS
                                        timeouts.forEachIndexed { idx, ms ->
                                            val shortLabel = when (ms) {
                                                0L -> "Now"
                                                30_000L -> "30s"
                                                60_000L -> "1m"
                                                300_000L -> "5m"
                                                else -> "${ms / 1000L}s"
                                            }
                                            SegmentedButton(
                                                selected = appLockTimeoutMs == ms,
                                                onClick = { appLockController?.session?.changeTimeout(ms) },
                                                shape = SegmentedButtonDefaults.itemShape(idx, timeouts.size),
                                                modifier = Modifier
                                                    .heightIn(min = 44.dp)
                                                    .testTag("settings_app_lock_timeout_$ms"),
                                            ) {
                                                Text(shortLabel, maxLines = 1)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                item(key = "profile_lock_settings") {
                    Surface(
                        color = cs.surfaceContainer,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_profile_lock_section"),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "PROFILE LOCK (TEXT CHATS)",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant,
                            )
                            Text(
                                text = "Pin text chats and notification deep-links to one profile. Your Home screen voice call profile remains independent.",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                FilterChip(
                                    selected = lockedProfileName.isNullOrBlank(),
                                    onClick = { onSetLockedProfile(null) },
                                    label = { Text("Unlocked") },
                                    modifier = Modifier.testTag("settings_profile_lock_off"),
                                )
                                profiles.forEach { profile ->
                                    val isSelected = lockedProfileName.equals(profile.name, ignoreCase = true)
                                    FilterChip(
                                        selected = isSelected,
                                        onClick = { onSetLockedProfile(profile.name) },
                                        label = { Text(profile.displayName.ifBlank { profile.name }) },
                                        modifier = Modifier.testTag("settings_profile_lock_${profile.name}"),
                                    )
                                }
                            }
                        }
                    }
                }
                item(key = "vault_saved_logins") {
                    Surface(
                        color = cs.surfaceContainer,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_vault_logins_card"),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "GATEWAY VAULT",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant,
                            )
                            Text(
                                text = "Manage website logins stored in your active profile's Hermes credential vault (add logins with optional 2FA secrets or remove local entries).",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                            )
                            OutlinedButton(
                                onClick = { onOpenDestination(WorkspaceDestination.VAULT_LOGINS) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 44.dp)
                                    .testTag("settings_open_vault_logins_button"),
                            ) {
                                Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.size(8.dp))
                                Text("Manage Saved Logins")
                            }
                        }
                    }
                }
                item(key = "encrypted_backup_restore") {
                    var exportDialogOpen by remember { mutableStateOf(false) }
                    var exportPassphrase by remember { mutableStateOf("") }
                    var exportConfirm by remember { mutableStateOf("") }

                    Surface(
                        color = cs.surfaceContainer,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_encrypted_backup_card"),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "ENCRYPTED BACKUP & RESTORE",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant,
                            )
                            Text(
                                text = "Export or restore server URLs, SPKI pins, and client preferences protected with a passphrase (PBKDF2 + AES-256-GCM). Bearer tokens and private keys are always excluded.",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (onExportEncryptedBackup != null) {
                                    Button(
                                        onClick = { exportDialogOpen = true },
                                        modifier = Modifier
                                            .heightIn(min = 44.dp)
                                            .testTag("settings_backup_export_button"),
                                    ) {
                                        Text("Export Backup")
                                    }
                                }
                                if (onImportEncryptedBackup != null) {
                                    OutlinedButton(
                                        onClick = onImportEncryptedBackup,
                                        modifier = Modifier
                                            .heightIn(min = 44.dp)
                                            .testTag("settings_backup_import_button"),
                                    ) {
                                        Text("Import Backup")
                                    }
                                }
                                if (canUndoBackupRestore && onUndoBackupRestore != null) {
                                    OutlinedButton(
                                        onClick = onUndoBackupRestore,
                                        modifier = Modifier
                                            .heightIn(min = 44.dp)
                                            .testTag("settings_backup_undo_button"),
                                    ) {
                                        Text("Undo Restore")
                                    }
                                }
                            }
                        }
                    }

                    if (exportDialogOpen && onExportEncryptedBackup != null) {
                        val validPass = exportPassphrase.length >= 6 && exportPassphrase == exportConfirm
                        androidx.compose.material3.AlertDialog(
                            onDismissRequest = {
                                exportDialogOpen = false
                                exportPassphrase = ""
                                exportConfirm = ""
                            },
                            title = { Text("Encrypt Backup") },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = "Choose a passphrase (at least 6 characters). You will need it to restore this backup.",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                    OutlinedTextField(
                                        value = exportPassphrase,
                                        onValueChange = { exportPassphrase = it },
                                        singleLine = true,
                                        label = { Text("Passphrase") },
                                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    OutlinedTextField(
                                        value = exportConfirm,
                                        onValueChange = { exportConfirm = it },
                                        singleLine = true,
                                        label = { Text("Confirm Passphrase") },
                                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            },
                            confirmButton = {
                                Button(
                                    onClick = {
                                        val pass = exportPassphrase
                                        exportPassphrase = ""
                                        exportConfirm = ""
                                        exportDialogOpen = false
                                        onExportEncryptedBackup(pass)
                                    },
                                    enabled = validPass,
                                ) {
                                    Text("Choose File & Export")
                                }
                            },
                            dismissButton = {
                                androidx.compose.material3.TextButton(
                                    onClick = {
                                        exportDialogOpen = false
                                        exportPassphrase = ""
                                        exportConfirm = ""
                                    }
                                ) {
                                    Text("Cancel")
                                }
                            },
                        )
                    }
                }
            }

            if (showAbout) {
                item(key = "about_diaktor") {
                    Surface(
                        color = cs.surfaceContainer,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_about_section"),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text("DIAKTOR", style = MaterialTheme.typography.labelSmall, color = cs.primary)
                            Text(
                                text = "Version ${BuildConfig.VERSION_NAME}",
                                style = MaterialTheme.typography.titleMedium,
                                color = cs.onSurface,
                            )
                            Text(
                                text = "Native Android companion for Hermes Agent with hardware-backed Keystore tokens, E2EE push, and decoupled voice/text profiles.",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            if (q.isNotEmpty() && matchingControlSurfaces.isNotEmpty()) {
                item(key = "jump_header") {
                    Text("JUMP TO SURFACE", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                }
                item(key = "jump_group") {
                    ExpressiveCardGroup {
                        matchingControlSurfaces.forEach { dest ->
                            ExpressiveNavigationRow(
                                icon = Icons.Outlined.Dns,
                                title = dest.title,
                                subtitle = dest.subtitle,
                                onClick = { onOpenDestination(dest) },
                                modifier = Modifier.testTag("settings_jump_${dest.name}"),
                            )
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun ControlPlaneStatusBanner(message: String) {
    val cs = MaterialTheme.colorScheme
    val isError = message.contains("error", ignoreCase = true) ||
        message.contains("failed", ignoreCase = true)
    Surface(
        color = if (isError) cs.errorContainer else cs.secondaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("control_plane_status_banner"),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.labelMedium,
            color = if (isError) cs.onErrorContainer else cs.onSecondaryContainer,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun EmptySurfaceNote(
    message: String,
    icon: ImageVector = Icons.Outlined.Info,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                color = cs.surfaceContainer,
                shape = CircleShape,
                border = BorderStroke(1.dp, cs.outlineVariant),
                modifier = Modifier.size(40.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = cs.onSurfaceVariant,
            )
            if (!actionLabel.isNullOrBlank() && onAction != null) {
                OutlinedButton(
                    onClick = onAction,
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.heightIn(min = 44.dp),
                ) {
                    Text(actionLabel)
                }
            }
        }
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_048_576L -> String.format(Locale.US, "%.1f MB", bytes / 1_048_576.0)
    bytes >= 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    else -> "$bytes B"
}

private fun formatTokenCount(tokens: Long): String = when {
    tokens >= 1_000_000L -> String.format(Locale.US, "%.2fM", tokens / 1_000_000.0)
    tokens >= 1_000L -> String.format(Locale.US, "%.1fK", tokens / 1_000.0)
    else -> tokens.toString()
}
