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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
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
 * 2-column Phone Workspace Hub overlay (`docs/DESIGN.md` §5.1):
 * Safe at `320.dp` width (`(320 - 24 - 8) / 2 = 144.dp` per tile, `72.dp` height) and mounted
 * inside the content stage so State 2 `ActiveLiveDock` stays continuously pinned below it.
 */
@Composable
fun WorkspaceHubOverlay(
    onSelectDestination: (WorkspaceDestination) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val destinations = WorkspaceDestination.entries.filter { it != WorkspaceDestination.PAIRING }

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
                    text = "Workspace Hub",
                    style = MaterialTheme.typography.titleMedium,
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
            HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)

            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                items(destinations, key = { it.name }) { dest ->
                    Surface(
                        color = cs.surfaceContainer,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 72.dp)
                            .clip(MaterialTheme.shapes.medium)
                            .clickable { onSelectDestination(dest) }
                            .testTag("hub_tile_${dest.name}"),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = dest.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = cs.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = dest.subtitle,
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
