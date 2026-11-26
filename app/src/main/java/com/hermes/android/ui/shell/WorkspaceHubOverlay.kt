package com.hermes.android.ui.shell

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.ViewKanban
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hermes.android.protocol.model.SkinPayload
import com.hermes.android.ui.state.ContextPaneState
import com.hermes.android.ui.state.ContextPaneTab
import com.hermes.android.ui.state.WorkspaceDestination
import com.hermes.android.ui.theme.BuiltinSkins
import com.hermes.android.ui.theme.ThemePolarity
import com.hermes.android.ui.theme.ThemeSource

/**
 * Searchable, categorized Tools & Workspace Hub (inspired by xP3ta/hermes-console's `tools.png`),
 * mounted inside the content stage so State 2 `ActiveLiveDock` stays continuously pinned below it.
 */
@Composable
fun WorkspaceHubOverlay(
    onSelectDestination: (WorkspaceDestination) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    var query by remember { mutableStateOf("") }
    val q = query.trim().lowercase()

    val sections = remember {
        listOf(
            "Overview" to listOf(
                WorkspaceDestination.HOME,
                WorkspaceDestination.KANBAN,
                WorkspaceDestination.COMMAND_CENTER,
            ),
            "Profile & Capabilities" to listOf(
                WorkspaceDestination.SKILLS_MCP,
                WorkspaceDestination.MEMORY,
                WorkspaceDestination.CRON,
                WorkspaceDestination.STARMAP,
                WorkspaceDestination.ANALYTICS,
                WorkspaceDestination.CONNECTORS,
            ),
            "Workspace & System" to listOf(
                WorkspaceDestination.FILES_GIT,
                WorkspaceDestination.ARTIFACTS,
                WorkspaceDestination.TERMINAL,
                WorkspaceDestination.SETTINGS,
            ),
        )
    }

    Surface(
        color = cs.background,
        modifier = modifier
            .fillMaxSize()
            .testTag("workspace_hub_overlay"),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .background(cs.surfaceContainerLow)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Tools & Workspaces",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = cs.onSurface,
                    modifier = Modifier.padding(start = 8.dp),
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Outlined.Close, contentDescription = "Close Workspace Hub")
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = cs.outlineVariant)

            // Pill Search Bar (inspired by Console's Tools screen)
            Surface(
                color = cs.surfaceContainer,
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, cs.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .height(44.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp),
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
                        if (query.isEmpty()) {
                            Text(
                                text = "Search tools & workspaces…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = cs.onSurfaceVariant,
                            )
                        }
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = cs.onSurface),
                            cursorBrush = SolidColor(cs.primary),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (query.isNotEmpty()) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Clear",
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier
                                .size(16.dp)
                                .clickable { query = "" },
                        )
                    }
                }
            }

            LazyColumn(
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.weight(1f),
            ) {
                for ((sectionTitle, itemsInSection) in sections) {
                    val filtered = itemsInSection.filter { dest ->
                        q.isEmpty() ||
                            dest.title.lowercase().contains(q) ||
                            dest.subtitle.lowercase().contains(q)
                    }
                    if (filtered.isEmpty()) continue
                    item(key = "sec_$sectionTitle") {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = sectionTitle,
                                style = MaterialTheme.typography.labelMedium,
                                color = cs.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                            Surface(
                                color = cs.surfaceContainer,
                                shape = RoundedCornerShape(18.dp),
                                border = BorderStroke(1.dp, cs.outlineVariant),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    filtered.forEachIndexed { idx, dest ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 56.dp)
                                                .clickable { onSelectDestination(dest) }
                                                .padding(horizontal = 14.dp, vertical = 10.dp)
                                                .testTag("hub_tile_${dest.name}"),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            Icon(
                                                imageVector = destinationIcon(dest),
                                                contentDescription = null,
                                                tint = cs.primary,
                                                modifier = Modifier.size(20.dp),
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = dest.title,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = cs.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    text = dest.subtitle,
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
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                        if (idx < filtered.lastIndex) {
                                            HorizontalDivider(
                                                thickness = 0.5.dp,
                                                color = cs.outlineVariant.copy(alpha = 0.6f),
                                                modifier = Modifier.padding(start = 46.dp, end = 14.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                item(key = "hub_bottom_pad") { Spacer(Modifier.height(12.dp)) }
            }
        }
    }
}

private fun destinationIcon(dest: WorkspaceDestination): ImageVector = when (dest) {
    WorkspaceDestination.HOME -> Icons.Outlined.Home
    WorkspaceDestination.KANBAN -> Icons.Outlined.ViewKanban
    WorkspaceDestination.COMMAND_CENTER -> Icons.Outlined.SmartToy
    WorkspaceDestination.FILES_GIT -> Icons.Outlined.Folder
    WorkspaceDestination.ARTIFACTS -> Icons.Outlined.Description
    WorkspaceDestination.TERMINAL -> Icons.Outlined.Terminal
    WorkspaceDestination.STARMAP -> Icons.Outlined.Hub
    WorkspaceDestination.CRON -> Icons.Outlined.Schedule
    WorkspaceDestination.SKILLS_MCP -> Icons.Outlined.Extension
    WorkspaceDestination.MEMORY -> Icons.Outlined.Memory
    WorkspaceDestination.CONNECTORS -> Icons.Outlined.Link
    WorkspaceDestination.ANALYTICS -> Icons.Outlined.BarChart
    WorkspaceDestination.SETTINGS, WorkspaceDestination.PAIRING -> Icons.Outlined.Settings
}

/**
 * Tablet Right Context Pane (`docs/DESIGN.md` §5.2):
 * Reads [ContextPaneState] hosted above the collapse conditional so toggling visibility never
 * drops live subagent or terminal streams.
 */
@Composable
fun TabletRightContextPane(
    state: ContextPaneState,
    onSelectTab: (ContextPaneTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(cs.surfaceContainerLow)
            .testTag("tablet_right_context_pane"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (tab in ContextPaneTab.entries) {
                val selected = state.selectedTab == tab
                Surface(
                    color = if (selected) cs.primaryContainer else cs.surfaceContainerLow,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(MaterialTheme.shapes.small)
                        .clickable { onSelectTab(tab) }
                        .testTag("context_tab_${tab.name}"),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) cs.onPrimaryContainer else cs.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when (state.selectedTab) {
                ContextPaneTab.AGENTS -> {
                    Text(
                        text = "Active subagents: ${state.activeSubagentCount}",
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.primary,
                    )
                    if (state.liveStreamLines.isEmpty()) {
                        Text(
                            text = "No active subagents or background processes in this session.",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    } else {
                        for (line in state.liveStreamLines) {
                            Text(
                                text = line,
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurface,
                                modifier = Modifier.testTag("context_stream_line"),
                            )
                        }
                    }
                }
                ContextPaneTab.FILES -> {
                    Text(
                        text = state.selectedArtifactPath ?: "Workspace files and unified diffs appear here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
                ContextPaneTab.MAP -> {
                    Text(
                        text = "No skills or memories mapped yet for this profile.",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/**
 * Wave 4 Settings surface (`ThemeSource`, `ThemePolarity`, live skin switcher, Host Pairing link).
 */
@Composable
fun SettingsDestinationView(
    themeSource: ThemeSource,
    themePolarity: ThemePolarity,
    activeSkin: SkinPayload,
    onSelectThemeSource: (ThemeSource) -> Unit,
    onSelectThemePolarity: (ThemePolarity) -> Unit,
    onSelectPreviewSkin: (SkinPayload) -> Unit,
    onOpenPairing: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(cs.background)
            .testTag("settings_view"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .background(cs.surfaceContainerLow)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp)) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
            }
            Text("Settings", style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
        }
        HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Theme Source", style = MaterialTheme.typography.titleSmall, color = cs.onSurface)
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = themeSource == ThemeSource.SYNC_WITH_SERVER,
                    onClick = { onSelectThemeSource(ThemeSource.SYNC_WITH_SERVER) },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Server Skin")
                }
                SegmentedButton(
                    selected = themeSource == ThemeSource.SYSTEM_WALLPAPER,
                    onClick = { onSelectThemeSource(ThemeSource.SYSTEM_WALLPAPER) },
                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Wallpaper")
                }
            }

            Text("Polarity", style = MaterialTheme.typography.titleSmall, color = cs.onSurface)
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                ThemePolarity.entries.forEachIndexed { idx, pol ->
                    SegmentedButton(
                        selected = themePolarity == pol,
                        onClick = { onSelectThemePolarity(pol) },
                        shape = SegmentedButtonDefaults.itemShape(idx, ThemePolarity.entries.size),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(pol.name.lowercase().replaceFirstChar { it.uppercaseChar() })
                    }
                }
            }

            Text("Built-in Skin Preview (${activeSkin.name})", style = MaterialTheme.typography.titleSmall, color = cs.onSurface)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                BuiltinSkins.all.take(4).forEach { skin ->
                    val selected = skin.name == activeSkin.name
                    Surface(
                        color = if (selected) cs.primaryContainer else cs.surfaceContainer,
                        shape = MaterialTheme.shapes.small,
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(MaterialTheme.shapes.small)
                            .clickable { onSelectPreviewSkin(skin) },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = skin.name,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) cs.onPrimaryContainer else cs.onSurface,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
            Surface(
                color = cs.surfaceContainer,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, cs.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .clickable(onClick = onOpenPairing),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column {
                        Text("Pair / Switch Hermes Host", style = MaterialTheme.typography.titleSmall, color = cs.onSurface)
                        Text("Scan QR code or enter manual host URL", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    }
                    Text("Open", style = MaterialTheme.typography.labelLarge, color = cs.primary)
                }
            }
        }
    }
}
