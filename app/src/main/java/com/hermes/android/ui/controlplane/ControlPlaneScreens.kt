package com.hermes.android.ui.controlplane

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hermes.android.protocol.model.CronJobSummary
import com.hermes.android.protocol.model.McpServerSummary
import com.hermes.android.protocol.model.MemoryStatusResponse
import com.hermes.android.protocol.model.MessagingPlatformSummary
import com.hermes.android.protocol.model.PluginSummary
import com.hermes.android.protocol.model.SkillSummary
import com.hermes.android.protocol.model.SkinPayload
import com.hermes.android.protocol.model.StarmapGraphResponse
import com.hermes.android.protocol.model.UsageAnalyticsResponse
import com.hermes.android.protocol.model.WebhooksListResponse
import com.hermes.android.push.FlavorPushTransport
import com.hermes.android.ui.state.WorkspaceDestination
import com.hermes.android.ui.theme.BuiltinSkins
import com.hermes.android.ui.theme.LocalHermesColors
import com.hermes.android.ui.theme.ThemePolarity
import com.hermes.android.ui.theme.ThemeSource
import java.util.Locale

data class ControlPlaneUiState(
    val starmap: StarmapGraphResponse = StarmapGraphResponse(),
    val cronJobs: List<CronJobSummary> = emptyList(),
    val skills: List<SkillSummary> = emptyList(),
    val mcpServers: List<McpServerSummary> = emptyList(),
    val plugins: List<PluginSummary> = emptyList(),
    val memoryStatus: MemoryStatusResponse = MemoryStatusResponse(),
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
private fun ControlPlaneTopBar(
    title: String,
    searchQuery: String? = null,
    onSearchChange: ((String) -> Unit)? = null,
    onRefresh: (() -> Unit)? = null,
    onBack: () -> Unit,
    testTagPrefix: String,
) {
    val cs = MaterialTheme.colorScheme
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
                IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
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
                        )
                    }
                }
                if (onRefresh != null) {
                    IconButton(
                        onClick = onRefresh,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("${testTagPrefix}_refresh"),
                    ) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Refresh $title")
                    }
                }
            }
        }
        if (searchOpen && onSearchChange != null) {
            OutlinedTextField(
                value = searchQuery.orEmpty(),
                onValueChange = onSearchChange,
                singleLine = true,
                placeholder = { Text("Filter $title…") },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .testTag("${testTagPrefix}_search_input"),
            )
        }
        HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
    }
}

// ── 1. Cron Jobs ────────────────────────────────────────────────────────────

@Composable
fun CronJobsScreen(
    jobs: List<CronJobSummary>,
    isLoading: Boolean,
    onRefresh: () -> Unit,
    onCronAction: (jobId: String, action: String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current
    var query by remember { mutableStateOf("") }
    val filtered = remember(jobs, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) jobs else jobs.filter {
            it.name.lowercase().contains(q) || it.schedule.lowercase().contains(q) || it.prompt.lowercase().contains(q)
        }
    }

    Column(modifier = modifier.fillMaxSize().background(cs.background).testTag("cron_screen")) {
        ControlPlaneTopBar(
            title = "Cron Jobs",
            searchQuery = query,
            onSearchChange = { query = it },
            onRefresh = onRefresh,
            onBack = onBack,
            testTagPrefix = "cron",
        )
        if (filtered.isEmpty()) {
            EmptySurfaceNote(if (isLoading) "Loading scheduled jobs…" else "No scheduled cron jobs found.")
        } else {
            LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
                items(filtered, key = { it.id.ifBlank { it.name } }) { job ->
                    val isPaused = job.paused || !job.enabled || job.state.equals("paused", ignoreCase = true)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                            .testTag("cron_row_${job.id}"),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = job.name.ifBlank { job.id },
                                    style = MaterialTheme.typography.titleSmall,
                                    color = cs.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${job.schedule.ifBlank { "manual" }} · ${job.lastStatus ?: job.state}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (job.lastError.isNullOrBlank()) cs.onSurfaceVariant else cs.error,
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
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
                                Switch(
                                    checked = !isPaused,
                                    onCheckedChange = { enable ->
                                        onCronAction(job.id, if (enable) "resume" else "pause")
                                    },
                                    modifier = Modifier.testTag("cron_toggle_${job.id}"),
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
                    }
                    HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
                }
            }
        }
    }
}

// ── 2. Skills, MCP & Plugins ────────────────────────────────────────────────

@Composable
fun SkillsMcpPluginsScreen(
    skills: List<SkillSummary>,
    mcpServers: List<McpServerSummary>,
    plugins: List<PluginSummary>,
    isLoading: Boolean,
    onRefresh: () -> Unit,
    onToggleSkill: (name: String, enabled: Boolean) -> Unit,
    onLockSkill: (name: String, locked: Boolean) -> Unit,
    onToggleMcp: (name: String, enabled: Boolean) -> Unit,
    onTestMcp: (name: String) -> Unit,
    onTogglePlugin: (name: String, enabled: Boolean) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    var selectedTab by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    val tabs = listOf("Skills (${skills.size})", "MCP (${mcpServers.size})", "Plugins (${plugins.size})")

    Column(modifier = modifier.fillMaxSize().background(cs.background).testTag("skills_mcp_screen")) {
        ControlPlaneTopBar(
            title = "Skills, MCP & Plugins",
            searchQuery = query,
            onSearchChange = { query = it },
            onRefresh = onRefresh,
            onBack = onBack,
            testTagPrefix = "skills_mcp",
        )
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

        val q = query.trim().lowercase()
        when (selectedTab) {
            0 -> {
                val filtered = skills.filter { q.isEmpty() || it.name.lowercase().contains(q) || it.category.lowercase().contains(q) }
                if (filtered.isEmpty()) {
                    EmptySurfaceNote(if (isLoading) "Loading skills…" else "No skills found.")
                } else {
                    LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        items(filtered, key = { it.name }) { skill ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 56.dp)
                                    .padding(horizontal = 16.dp, vertical = 10.dp)
                                    .testTag("skill_row_${skill.name}"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = skill.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = cs.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${skill.category} · ${skill.provenance} · ${skill.usage} uses",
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
                            HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
                        }
                    }
                }
            }
            1 -> {
                val filtered = mcpServers.filter { q.isEmpty() || it.name.lowercase().contains(q) }
                if (filtered.isEmpty()) {
                    EmptySurfaceNote(if (isLoading) "Loading MCP servers…" else "No MCP servers configured.")
                } else {
                    LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        items(filtered, key = { it.name }) { server ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 56.dp)
                                    .padding(horizontal = 16.dp, vertical = 10.dp)
                                    .testTag("mcp_row_${server.name}"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = server.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = cs.onSurface,
                                    )
                                    Text(
                                        text = "${server.transport.uppercase()} · ${server.url ?: server.command ?: "configured"}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = cs.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                OutlinedButton(
                                    onClick = { onTestMcp(server.name) },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("mcp_test_${server.name}"),
                                ) {
                                    Text("Test")
                                }
                                Switch(
                                    checked = server.enabled,
                                    onCheckedChange = { onToggleMcp(server.name, it) },
                                    modifier = Modifier.testTag("mcp_toggle_${server.name}"),
                                )
                            }
                            HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
                        }
                    }
                }
            }
            else -> {
                val filtered = plugins.filter { q.isEmpty() || it.name.lowercase().contains(q) }
                if (filtered.isEmpty()) {
                    EmptySurfaceNote(if (isLoading) "Loading plugins…" else "No agent or dashboard plugins installed.")
                } else {
                    LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        items(filtered, key = { it.name }) { plugin ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 56.dp)
                                    .padding(horizontal = 16.dp, vertical = 10.dp)
                                    .testTag("plugin_row_${plugin.name}"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = plugin.displayName?.takeIf { it.isNotBlank() } ?: plugin.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = cs.onSurface,
                                    )
                                    Text(
                                        text = plugin.description.ifBlank { plugin.version ?: "Plugin" },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = cs.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Switch(
                                    checked = plugin.enabled,
                                    onCheckedChange = { onTogglePlugin(plugin.name, it) },
                                    modifier = Modifier.testTag("plugin_toggle_${plugin.name}"),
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

// ── 3. Memory ───────────────────────────────────────────────────────────────

@Composable
fun MemoryScreen(
    status: MemoryStatusResponse,
    onRefresh: () -> Unit,
    onSelectProvider: (String) -> Unit,
    onResetMemory: (target: String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    var confirmReset by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxSize().background(cs.background).testTag("memory_screen")) {
        ControlPlaneTopBar(
            title = "Memory",
            onRefresh = onRefresh,
            onBack = onBack,
            testTagPrefix = "memory",
        )
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "builtin_files") {
                Surface(
                    color = cs.surfaceContainer,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, cs.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text("BUILTIN MEMORY FILES", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                        val memBytes = status.builtinFiles["memory"] ?: 0L
                        val userBytes = status.builtinFiles["user"] ?: 0L
                        Text(
                            text = "MEMORY.md: ${formatBytes(memBytes)}  ·  USER.md: ${formatBytes(userBytes)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurface,
                        )
                        Text(
                            text = "Active provider: ${status.active.ifBlank { "builtin" }}",
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.primary,
                        )
                    }
                }
            }

            item(key = "providers_header") {
                Text("PROVIDERS", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
            }

            items(status.providers, key = { it.name }) { provider ->
                val isActive = status.active.equals(provider.name, ignoreCase = true)
                Surface(
                    color = if (isActive) cs.primaryContainer else cs.surfaceContainer,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, if (isActive) cs.primary else cs.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .clip(MaterialTheme.shapes.medium)
                        .clickable(enabled = provider.ready) { onSelectProvider(provider.name) }
                        .testTag("memory_provider_${provider.name}"),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = provider.displayName?.takeIf { it.isNotBlank() } ?: provider.name,
                                style = MaterialTheme.typography.titleSmall,
                                color = if (isActive) cs.onPrimaryContainer else cs.onSurface,
                            )
                            Text(
                                text = if (provider.ready) "Ready" else "Not configured",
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
                if (!confirmReset) {
                    OutlinedButton(
                        onClick = { confirmReset = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("memory_reset_request"),
                    ) {
                        Text("Reset Builtin Memory Files…", color = cs.error)
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { confirmReset = false },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) {
                            Text("Cancel")
                        }
                        Button(
                            onClick = {
                                confirmReset = false
                                onResetMemory("all")
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = cs.errorContainer,
                                contentColor = cs.onErrorContainer,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("memory_reset_confirm"),
                        ) {
                            Text("Confirm Reset")
                        }
                    }
                }
            }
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

        if (selectedTab == 0) {
            if (platforms.isEmpty()) {
                EmptySurfaceNote(if (isLoading) "Loading messaging connectors…" else "No messaging platforms configured.")
            } else {
                LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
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
                LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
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
                            Switch(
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

// ── 5. Usage Analytics & Billing ────────────────────────────────────────────

@Composable
fun AnalyticsScreen(
    analytics: UsageAnalyticsResponse,
    selectedDays: Int,
    onSelectDays: (Int) -> Unit,
    onRefresh: () -> Unit,
    onBack: () -> Unit,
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

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp),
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

// ── 6. Global Searchable Settings (Appearance, Encrypted Push, Host & Jumps) ──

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
    onRegisterPushEndpoint: (String) -> Unit,
    onRequestUnifiedPushDistributor: () -> Unit,
    onOpenDestination: (WorkspaceDestination) -> Unit,
    onOpenPairing: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    var searchQuery by remember { mutableStateOf("") }
    var endpointDraft by remember(pushEndpoint) { mutableStateOf(pushEndpoint) }
    val q = searchQuery.trim().lowercase()

    val showAppearance = q.isEmpty() || listOf("theme", "skin", "dark", "light", "wallpaper", "color", "appearance").any { it.contains(q) || q.contains(it) }
    val showPush = q.isEmpty() || listOf("push", "unifiedpush", "fcm", "notification", "alert", "encrypt", "e2ee").any { it.contains(q) || q.contains(it) }
    val showHost = q.isEmpty() || listOf("pair", "host", "server", "qr", "tailscale", "lan", "security").any { it.contains(q) || q.contains(it) }

    val matchingControlSurfaces = remember(q) {
        WorkspaceDestination.entries.filter { dest ->
            dest != WorkspaceDestination.SETTINGS && dest != WorkspaceDestination.PAIRING && (
                q.isEmpty() || dest.title.lowercase().contains(q) || dest.subtitle.lowercase().contains(q)
            )
        }
    }

    Column(modifier = modifier.fillMaxSize().background(cs.background).testTag("settings_screen")) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .background(cs.surfaceContainerLow)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
            }
            Text("Settings", style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
        }
        HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            singleLine = true,
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            placeholder = { Text("Search settings, push, skins, cron, MCP…") },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .testTag("settings_global_search"),
        )

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (showAppearance) {
                item(key = "appearance") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("APPEARANCE & SKIN", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            SegmentedButton(
                                selected = themeSource == ThemeSource.SYNC_WITH_SERVER,
                                onClick = { onSelectThemeSource(ThemeSource.SYNC_WITH_SERVER) },
                                shape = SegmentedButtonDefaults.itemShape(0, 2),
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) { Text("Hermes Skin") }
                            SegmentedButton(
                                selected = themeSource == ThemeSource.SYSTEM_WALLPAPER,
                                onClick = { onSelectThemeSource(ThemeSource.SYSTEM_WALLPAPER) },
                                shape = SegmentedButtonDefaults.itemShape(1, 2),
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) { Text("System Wallpaper") }
                        }
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            val polarities = listOf(
                                ThemePolarity.SYSTEM to "Auto",
                                ThemePolarity.DARK to "Dark",
                                ThemePolarity.LIGHT to "Light",
                            )
                            polarities.forEachIndexed { idx, (pol, label) ->
                                SegmentedButton(
                                    selected = themePolarity == pol,
                                    onClick = { onSelectThemePolarity(pol) },
                                    shape = SegmentedButtonDefaults.itemShape(idx, polarities.size),
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) { Text(label) }
                            }
                        }
                        BuiltinSkins.all.chunked(3).forEach { rowSkins ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                for (skin in rowSkins) {
                                    val selected = activeSkin.name == skin.name
                                    Surface(
                                        color = if (selected) cs.primaryContainer else cs.surfaceContainer,
                                        shape = MaterialTheme.shapes.small,
                                        border = BorderStroke(1.dp, if (selected) cs.primary else cs.outlineVariant),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .clip(MaterialTheme.shapes.small)
                                            .clickable { onSelectPreviewSkin(skin) },
                                    ) {
                                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
                                            Text(
                                                text = skin.name,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (selected) cs.onPrimaryContainer else cs.onSurface,
                                                maxLines = 1,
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

            if (showPush) {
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
            }

            if (q.isNotEmpty() && matchingControlSurfaces.isNotEmpty()) {
                item(key = "jump_header") {
                    Text("JUMP TO SURFACE", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                }
                items(matchingControlSurfaces, key = { it.name }) { dest ->
                    Surface(
                        color = cs.surfaceContainer,
                        shape = MaterialTheme.shapes.small,
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .clip(MaterialTheme.shapes.small)
                            .clickable { onOpenDestination(dest) }
                            .testTag("settings_jump_${dest.name}"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column {
                                Text(dest.title, style = MaterialTheme.typography.titleSmall, color = cs.onSurface)
                                Text(dest.subtitle, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                            }
                            Text("GO", style = MaterialTheme.typography.labelMedium, color = cs.primary)
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun EmptySurfaceNote(message: String) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = cs.onSurfaceVariant,
        )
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
