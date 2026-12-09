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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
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
import java.util.Locale

/**
 * Active-Session Workspace Inspector (phone counterpart to [TabletRightContextPane]).
 * Strictly scoped to tools attached to the currently open chat session (`Command Center`,
 * `Files & Git`, `Artifacts & Diffs`, `Terminal Output`, plus live session context/usage).
 * Top-level / profile-wide control-plane screens live in the left sidebar's `Tools` tab.
 * Mounted inside the content stage so State 2 `ActiveLiveDock` stays continuously pinned below it.
 */
@Composable
fun WorkspaceHubOverlay(
    onSelectDestination: (WorkspaceDestination) -> Unit,
    onDismiss: () -> Unit,
    sessionTitle: String = "Active Session",
    profileName: String = "default",
    activeModelLabel: String = "",
    contextUsedTokens: Long = 0L,
    contextMaxTokens: Long = 0L,
    activeSubagentCount: Int = 0,
    artifactCount: Int = 0,
    terminalStreamCount: Int = 0,
    onOpenUsageModal: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val sessionDestinations = listOf(
        WorkspaceDestination.COMMAND_CENTER,
        WorkspaceDestination.FILES_GIT,
        WorkspaceDestination.ARTIFACTS,
        WorkspaceDestination.TERMINAL,
    )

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
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f).padding(start = 4.dp)) {
                    Text(
                        text = "Session Workspace",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${sessionTitle.ifBlank { "New Chat" }} · $profileName",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Close Session Workspace",
                        tint = cs.onSurface,
                    )
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = cs.outlineVariant)

            LazyColumn(
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.weight(1f),
            ) {
                // 1. Live Session Context & Usage Summary Card
                if (contextMaxTokens > 0L || activeModelLabel.isNotBlank() || onOpenUsageModal != null) {
                    item(key = "session_context_summary") {
                        val ratio = if (contextMaxTokens > 0L) {
                            (contextUsedTokens.toFloat() / contextMaxTokens.toFloat()).coerceIn(0f, 1f)
                        } else {
                            0f
                        }
                        val pct = (ratio * 100f).toInt()
                        val barColor = when {
                            ratio >= 0.85f -> cs.error
                            ratio >= 0.65f -> cs.tertiary
                            else -> cs.primary
                        }
                        Surface(
                            color = cs.surfaceContainer,
                            shape = RoundedCornerShape(18.dp),
                            border = BorderStroke(1.dp, cs.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .then(
                                    if (onOpenUsageModal != null) {
                                        Modifier.clickable {
                                            onDismiss()
                                            onOpenUsageModal()
                                        }
                                    } else {
                                        Modifier
                                    }
                                )
                                .testTag("session_workspace_usage_card"),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.BarChart,
                                            contentDescription = null,
                                            tint = cs.primary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Text(
                                            text = "Context & Usage",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = cs.onSurface,
                                        )
                                    }
                                    if (onOpenUsageModal != null) {
                                        Icon(
                                            imageVector = Icons.Outlined.ChevronRight,
                                            contentDescription = null,
                                            tint = cs.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                                if (activeModelLabel.isNotBlank()) {
                                    Text(
                                        text = activeModelLabel.substringAfterLast('/'),
                                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = com.hermes.android.ui.theme.HermesMono),
                                        color = cs.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (contextMaxTokens > 0L) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = "${formatCompactCtx(contextUsedTokens)} / ${formatCompactCtx(contextMaxTokens)} tokens",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = com.hermes.android.ui.theme.HermesMono),
                                            color = cs.onSurfaceVariant,
                                        )
                                        Text(
                                            text = "$pct%",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = com.hermes.android.ui.theme.HermesMono,
                                                fontWeight = FontWeight.SemiBold,
                                            ),
                                            color = barColor,
                                        )
                                    }
                                    LinearProgressIndicator(
                                        progress = { ratio },
                                        color = barColor,
                                        trackColor = cs.surfaceContainerHighest,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(4.dp)
                                            .clip(RoundedCornerShape(999.dp)),
                                    )
                                }
                            }
                        }
                    }
                }

                // 2. Active-Session Tools
                item(key = "session_tools_group") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "IN THIS SESSION",
                            style = MaterialTheme.typography.labelSmall,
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
                                sessionDestinations.forEachIndexed { idx, dest ->
                                    val liveBadge = when (dest) {
                                        WorkspaceDestination.COMMAND_CENTER -> activeSubagentCount.takeIf { it > 0 }?.toString()
                                        WorkspaceDestination.ARTIFACTS -> artifactCount.takeIf { it > 0 }?.toString()
                                        WorkspaceDestination.TERMINAL -> terminalStreamCount.takeIf { it > 0 }?.toString()
                                        else -> null
                                    }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 58.dp)
                                            .clickable { onSelectDestination(dest) }
                                            .padding(horizontal = 14.dp, vertical = 10.dp)
                                            .testTag("hub_tile_${dest.name}"),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Icon(
                                            imageVector = sessionDestinationIcon(dest),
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
                                        if (liveBadge != null) {
                                            Surface(
                                                color = cs.primaryContainer,
                                                shape = RoundedCornerShape(999.dp),
                                            ) {
                                                Text(
                                                    text = liveBadge,
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                                    color = cs.onPrimaryContainer,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                                )
                                            }
                                        }
                                        Icon(
                                            imageVector = Icons.Outlined.ChevronRight,
                                            contentDescription = null,
                                            tint = cs.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    if (idx < sessionDestinations.lastIndex) {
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

                item(key = "session_scope_hint") {
                    Text(
                        text = "Top-level boards, cron jobs, skills, memory, and settings live in the left menu under Tools.",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 6.dp),
                    )
                }
            }
        }
    }
}

private fun sessionDestinationIcon(dest: WorkspaceDestination): ImageVector = when (dest) {
    WorkspaceDestination.COMMAND_CENTER -> Icons.Outlined.SmartToy
    WorkspaceDestination.FILES_GIT -> Icons.Outlined.Folder
    WorkspaceDestination.ARTIFACTS -> Icons.Outlined.Description
    WorkspaceDestination.TERMINAL -> Icons.Outlined.Terminal
    else -> Icons.Outlined.Folder
}

private fun formatCompactCtx(tokens: Long): String = when {
    tokens >= 1_000_000L -> String.format(Locale.US, "%.1fM", tokens / 1_000_000.0)
    tokens >= 1_000L -> String.format(Locale.US, "%.1fk", tokens / 1_000.0)
    else -> tokens.toString()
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
                .verticalScroll(rememberScrollState())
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
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = cs.onSurface)
            }
            Text("Settings", style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
        }
        HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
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
                                text = BuiltinSkins.displayLabel(skin.name),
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
