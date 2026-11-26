package com.hermes.android.ui.workspace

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hermes.android.protocol.model.GitStatusResponse
import com.hermes.android.protocol.model.WorkspaceFileEntry
import com.hermes.android.ui.theme.LocalHermesColors

enum class FilesGitTab {
    FILES,
    GIT,
}

data class FilesGitUiState(
    val currentPath: String = ".",
    val entries: List<WorkspaceFileEntry> = emptyList(),
    val previewFilePath: String? = null,
    val previewFileContent: String? = null,
    val gitStatus: GitStatusResponse = GitStatusResponse(),
    val activeDiffPath: String? = null,
    val activeDiffContent: String? = null,
)

data class TerminalStreamEntry(
    val processId: String,
    val output: String,
    val isClosed: Boolean = false,
)

/**
 * Session-attached Files & Git Workspace view (`docs/DESIGN.md` §5.1, §8.3).
 */
@Composable
fun FilesAndGitScreen(
    state: FilesGitUiState,
    softWrapDiffs: Boolean,
    showHeader: Boolean = true,
    onRefresh: () -> Unit,
    onOpenDirectory: (String) -> Unit,
    onOpenFile: (String) -> Unit,
    onOpenGitFileDiff: (String) -> Unit,
    onToggleSoftWrap: () -> Unit,
    onCopyText: (String) -> Unit,
    onDismissDiffOrPreview: () -> Unit,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current
    var selectedTab by remember { mutableStateOf(FilesGitTab.FILES) }
    var diffFullHeight by remember { mutableStateOf(true) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(cs.background)
            .testTag("files_git_screen"),
    ) {
        if (showHeader) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .background(cs.surfaceContainerLow)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (onBack != null) {
                        IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = "Back",
                                tint = cs.onSurface,
                            )
                        }
                    }
                    Text(
                        text = "Files & Git",
                        style = MaterialTheme.typography.titleMedium,
                        color = cs.onSurface,
                        modifier = Modifier.padding(start = if (onBack == null) 12.dp else 0.dp),
                    )
                }
                IconButton(onClick = onRefresh, modifier = Modifier.size(48.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = "Refresh files and git",
                        tint = cs.onSurfaceVariant,
                    )
                }
            }
            HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
        }

        // Active Unified Diff Sheet overlay
        if (state.activeDiffPath != null && state.activeDiffContent != null) {
            UnifiedDiffSheet(
                filePath = state.activeDiffPath,
                rawDiff = state.activeDiffContent,
                softWrap = softWrapDiffs,
                expandedFullHeight = diffFullHeight,
                onToggleSoftWrap = onToggleSoftWrap,
                onToggleHeightDetent = { diffFullHeight = !diffFullHeight },
                onCopy = onCopyText,
                onClose = onDismissDiffOrPreview,
                modifier = Modifier
                    .weight(1f)
                    .padding(8.dp),
            )
            return
        }

        // File content preview overlay
        if (state.previewFilePath != null && state.previewFileContent != null) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(12.dp)
                    .testTag("file_preview_panel"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = formatPathStartEllipsis(state.previewFilePath),
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { onCopyText(state.previewFileContent) }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy file content", tint = cs.onSurfaceVariant)
                    }
                    IconButton(onClick = onDismissDiffOrPreview, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Close preview", tint = cs.onSurface)
                    }
                }
                Surface(
                    color = cs.surfaceContainerLowest,
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(1.dp, cs.outlineVariant),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    Text(
                        text = state.previewFileContent,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurface,
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(10.dp),
                    )
                }
            }
            return
        }

        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            SegmentedButton(
                selected = selectedTab == FilesGitTab.FILES,
                onClick = { selectedTab = FilesGitTab.FILES },
                shape = SegmentedButtonDefaults.itemShape(0, 2),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("files_git_tab_files"),
            ) {
                Text("Files")
            }
            SegmentedButton(
                selected = selectedTab == FilesGitTab.GIT,
                onClick = { selectedTab = FilesGitTab.GIT },
                shape = SegmentedButtonDefaults.itemShape(1, 2),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("files_git_tab_git"),
            ) {
                Text("Git (${state.gitStatus.files.size})")
            }
        }

        if (selectedTab == FilesGitTab.FILES) {
            Text(
                text = formatPathStartEllipsis(state.currentPath),
                style = MaterialTheme.typography.labelSmall,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
            if (state.entries.isEmpty()) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text("No files in this directory.", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
            } else {
                LazyColumn(modifier = Modifier.weight(1f)) {
                    items(state.entries, key = { it.path }) { entry ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clickable {
                                    if (entry.isDir) onOpenDirectory(entry.path) else onOpenFile(entry.path)
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .testTag("file_row_${entry.name}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = if (entry.isDir) Icons.Outlined.Folder else Icons.Outlined.Description,
                                contentDescription = null,
                                tint = if (entry.isDir) cs.primary else cs.onSurfaceVariant,
                            )
                            Text(
                                text = entry.name,
                                style = MaterialTheme.typography.bodyMedium,
                                color = cs.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (!entry.isDir) {
                                Text(
                                    text = formatBytes(entry.size),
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
            // Git tab
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    color = cs.primaryContainer,
                    shape = MaterialTheme.shapes.extraSmall,
                ) {
                    Text(
                        text = state.gitStatus.branch.ifBlank { "detached" },
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
                if (state.gitStatus.ahead > 0 || state.gitStatus.behind > 0) {
                    Text(
                        text = "+${state.gitStatus.ahead} / -${state.gitStatus.behind}",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
            if (state.gitStatus.files.isEmpty()) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text("Working tree clean.", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
            } else {
                LazyColumn(modifier = Modifier.weight(1f)) {
                    items(state.gitStatus.files, key = { it.path }) { change ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clickable { onOpenGitFileDiff(change.path) }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .testTag("git_file_row_${change.path}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Surface(
                                color = cs.surfaceContainerHigh,
                                shape = MaterialTheme.shapes.extraSmall,
                            ) {
                                Text(
                                    text = change.status,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cs.primary,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                            Text(
                                text = formatPathStartEllipsis(change.path),
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "+${change.additions}",
                                style = MaterialTheme.typography.labelSmall,
                                color = hermesColors.ok,
                            )
                            Text(
                                text = "-${change.deletions}",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.error,
                            )
                        }
                        HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
                    }
                }
            }
        }
    }
}

/**
 * Live Terminal Output Stream viewer (`agent.terminal.output` / `terminal.close`).
 */
@Composable
fun TerminalOutputScreen(
    streams: List<TerminalStreamEntry>,
    onCopy: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    var followOutput by remember { mutableStateOf(true) }
    val activeStream = streams.lastOrNull()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(cs.background)
            .testTag("terminal_output_screen"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .background(cs.surfaceContainerLow)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = cs.onSurface)
                }
                Text("Terminal Output", style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                FilterChip(
                    selected = followOutput,
                    onClick = { followOutput = !followOutput },
                    label = { Text("Follow") },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
                if (activeStream != null) {
                    IconButton(onClick = { onCopy(activeStream.output) }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy terminal output", tint = cs.onSurfaceVariant)
                    }
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)

        if (activeStream == null) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    text = "No active terminal output streams in this session.",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
            }
        } else {
            val scrollState = rememberScrollState()
            LaunchedEffect(activeStream.output, followOutput) {
                if (followOutput) scrollState.scrollTo(scrollState.maxValue)
            }
            Column(modifier = Modifier.weight(1f).padding(12.dp)) {
                Text(
                    text = "PROCESS ${activeStream.processId} · ${if (activeStream.isClosed) "EXITED" else "LIVE"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.primary,
                )
                Spacer(Modifier.height(6.dp))
                Surface(
                    color = cs.surfaceContainerLowest,
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(1.dp, cs.outlineVariant),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    Text(
                        text = activeStream.output,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurface,
                        modifier = Modifier
                            .verticalScroll(scrollState)
                            .padding(10.dp)
                            .testTag("terminal_stream_text"),
                    )
                }
            }
        }
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_048_576L -> "${bytes / 1_048_576L} MB"
    bytes >= 1_024L -> "${bytes / 1_024L} KB"
    else -> "$bytes B"
}
