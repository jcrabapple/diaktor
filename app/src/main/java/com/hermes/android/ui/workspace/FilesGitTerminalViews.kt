package com.hermes.android.ui.workspace

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hermes.android.protocol.model.GitStatusResponse
import com.hermes.android.protocol.model.RollbackCheckpoint
import com.hermes.android.protocol.model.WorkspaceFileEntry
import com.hermes.android.ui.state.RollbackUiState
import com.hermes.android.ui.theme.LocalHermesColors

enum class FilesGitTab {
    FILES,
    GIT,
    CHECKPOINTS,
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
    rollbackState: RollbackUiState = RollbackUiState(),
    onRefreshRollbacks: (() -> Unit)? = null,
    onOpenRollbackDiff: ((String) -> Unit)? = null,
    onRestoreRollback: ((checkpointId: String, restoreConversation: Boolean) -> Unit)? = null,
    onDismissRollbackDiff: (() -> Unit)? = null,
    gitBranches: List<String> = emptyList(),
    gitActionBusy: Boolean = false,
    gitActionMessage: String? = null,
    onGitStage: ((String) -> Unit)? = null,
    onGitUnstage: ((String) -> Unit)? = null,
    onGitRevert: ((String) -> Unit)? = null,
    onGitCommit: ((message: String, push: Boolean) -> Unit)? = null,
    onGitPush: (() -> Unit)? = null,
    onGitCreatePr: (() -> Unit)? = null,
    onGitSwitchBranch: ((String) -> Unit)? = null,
    onWriteFile: ((path: String, content: String) -> Unit)? = null,
    onCreateFolder: ((path: String) -> Unit)? = null,
    onDeletePath: ((path: String, recursive: Boolean) -> Unit)? = null,
    onUploadFile: ((targetDir: String) -> Unit)? = null,
    onSetSessionCwd: ((String) -> Unit)? = null,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current
    var selectedTab by remember { mutableStateOf(FilesGitTab.FILES) }
    var diffFullHeight by remember { mutableStateOf(true) }
    var pendingRestoreCheckpoint by remember { mutableStateOf<RollbackCheckpoint?>(null) }
    var restoreConversationChecked by remember { mutableStateOf(false) }
    var commitDialogOpen by remember { mutableStateOf(false) }
    var commitMessageDraft by remember { mutableStateOf("") }
    var pendingDiscardFile by remember { mutableStateOf<String?>(null) }
    var branchMenuOpen by remember { mutableStateOf(false) }
    var createFolderDialogOpen by remember { mutableStateOf(false) }
    var newFolderNameDraft by remember { mutableStateOf("") }
    var createFileDialogOpen by remember { mutableStateOf(false) }
    var newFileNameDraft by remember { mutableStateOf("") }
    var newFileBodyDraft by remember { mutableStateOf("") }
    var pendingDeleteEntry by remember { mutableStateOf<WorkspaceFileEntry?>(null) }
    var isEditingPreviewFile by remember(state.previewFilePath) { mutableStateOf(false) }
    var previewEditDraft by remember(state.previewFilePath, state.previewFileContent) {
        mutableStateOf(state.previewFileContent.orEmpty())
    }
    val hasRollbackDiff = rollbackState.activeDiffCheckpointId != null && rollbackState.activeDiffContent != null
    val hasActiveOverlay = hasRollbackDiff ||
        (state.activeDiffPath != null && state.activeDiffContent != null) ||
        (state.previewFilePath != null && state.previewFileContent != null)
    val parentPath = remember(state.currentPath) { parentDirectoryPath(state.currentPath) }

    BackHandler(enabled = hasActiveOverlay || (selectedTab == FilesGitTab.FILES && parentPath != null)) {
        when {
            hasRollbackDiff -> onDismissRollbackDiff?.invoke()
            hasActiveOverlay -> onDismissDiffOrPreview()
            selectedTab == FilesGitTab.FILES && parentPath != null -> onOpenDirectory(parentPath)
        }
    }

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

        // Active Shadow Checkpoint Diff overlay
        if (rollbackState.activeDiffCheckpointId != null && rollbackState.activeDiffContent != null) {
            UnifiedDiffSheet(
                filePath = rollbackState.activeDiffTitle ?: rollbackState.activeDiffCheckpointId,
                rawDiff = rollbackState.activeDiffContent,
                softWrap = softWrapDiffs,
                expandedFullHeight = diffFullHeight,
                onToggleSoftWrap = onToggleSoftWrap,
                onToggleHeightDetent = { diffFullHeight = !diffFullHeight },
                onCopy = onCopyText,
                onClose = { onDismissRollbackDiff?.invoke() },
                modifier = Modifier
                    .weight(1f)
                    .padding(8.dp),
            )
            return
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
            var confirmDiscardEdits by remember(state.previewFilePath) { mutableStateOf(false) }
            var discardAndClosePreview by remember(state.previewFilePath) { mutableStateOf(false) }
            val hasUnsavedEdits = isEditingPreviewFile && previewEditDraft != state.previewFileContent

            if (confirmDiscardEdits) {
                AlertDialog(
                    onDismissRequest = { confirmDiscardEdits = false },
                    title = { Text("Discard unsaved edits?") },
                    text = { Text("Your changes to ${state.previewFilePath.substringAfterLast('/')} have not been saved.") },
                    confirmButton = {
                        Button(
                            onClick = {
                                confirmDiscardEdits = false
                                isEditingPreviewFile = false
                                previewEditDraft = state.previewFileContent
                                if (discardAndClosePreview) {
                                    discardAndClosePreview = false
                                    onDismissDiffOrPreview()
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = cs.error,
                                contentColor = cs.onError,
                            ),
                            modifier = Modifier.testTag("file_preview_discard_confirm"),
                        ) { Text("Discard") }
                    },
                    dismissButton = {
                        TextButton(onClick = {
                            confirmDiscardEdits = false
                            discardAndClosePreview = false
                        }) { Text("Keep editing") }
                    },
                )
            }

            androidx.activity.compose.BackHandler(enabled = isEditingPreviewFile) {
                if (hasUnsavedEdits) {
                    discardAndClosePreview = false
                    confirmDiscardEdits = true
                } else {
                    isEditingPreviewFile = false
                    previewEditDraft = state.previewFileContent
                }
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .imePadding()
                    .padding(12.dp)
                    .testTag("file_preview_panel"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!gitActionMessage.isNullOrBlank()) {
                    Text(
                        text = gitActionMessage,
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.primary,
                    )
                }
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
                    if (onWriteFile != null) {
                        if (isEditingPreviewFile) {
                            TextButton(
                                onClick = {
                                    if (hasUnsavedEdits) {
                                        discardAndClosePreview = false
                                        confirmDiscardEdits = true
                                    } else {
                                        isEditingPreviewFile = false
                                        previewEditDraft = state.previewFileContent
                                    }
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("file_preview_cancel_edit_button"),
                            ) { Text("Cancel") }
                            Button(
                                onClick = {
                                    onWriteFile(state.previewFilePath, previewEditDraft)
                                    isEditingPreviewFile = false
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("file_preview_save_button"),
                            ) { Text("Save") }
                        } else {
                            IconButton(
                                onClick = {
                                    previewEditDraft = state.previewFileContent
                                    isEditingPreviewFile = true
                                },
                                modifier = Modifier.size(48.dp).testTag("file_preview_edit_button"),
                            ) {
                                Icon(Icons.Outlined.Edit, contentDescription = "Edit file", tint = cs.primary)
                            }
                        }
                    }
                    IconButton(
                        onClick = { onCopyText(if (isEditingPreviewFile) previewEditDraft else state.previewFileContent) },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy file content", tint = cs.onSurfaceVariant)
                    }
                    IconButton(
                        onClick = {
                            if (hasUnsavedEdits) {
                                discardAndClosePreview = true
                                confirmDiscardEdits = true
                            } else {
                                isEditingPreviewFile = false
                                onDismissDiffOrPreview()
                            }
                        },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Close preview", tint = cs.onSurface)
                    }
                }
                if (isEditingPreviewFile) {
                    OutlinedTextField(
                        value = previewEditDraft,
                        onValueChange = { previewEditDraft = it },
                        textStyle = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = com.hermes.android.ui.theme.HermesMono,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .testTag("file_preview_editor_input"),
                    )
                } else {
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
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = com.hermes.android.ui.theme.HermesMono,
                            ),
                            color = cs.onSurface,
                            modifier = Modifier
                                .verticalScroll(rememberScrollState())
                                .padding(10.dp),
                        )
                    }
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
                shape = SegmentedButtonDefaults.itemShape(0, 3),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("files_git_tab_files"),
            ) {
                Text("Files", maxLines = 1)
            }
            SegmentedButton(
                selected = selectedTab == FilesGitTab.GIT,
                onClick = { selectedTab = FilesGitTab.GIT },
                shape = SegmentedButtonDefaults.itemShape(1, 3),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("files_git_tab_git"),
            ) {
                Text("Git (${state.gitStatus.files.size})", maxLines = 1)
            }
            SegmentedButton(
                selected = selectedTab == FilesGitTab.CHECKPOINTS,
                onClick = {
                    selectedTab = FilesGitTab.CHECKPOINTS
                    onRefreshRollbacks?.invoke()
                },
                shape = SegmentedButtonDefaults.itemShape(2, 3),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("files_git_tab_checkpoints"),
            ) {
                Text("Rollback (${rollbackState.checkpoints.size})", maxLines = 1)
            }
        }

        if (selectedTab == FilesGitTab.FILES) {
            val breadcrumbs = remember(state.currentPath) { buildPathBreadcrumbs(state.currentPath) }
            val breadcrumbScroll = rememberScrollState()
            LaunchedEffect(state.currentPath) {
                breadcrumbScroll.scrollTo(breadcrumbScroll.maxValue)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(breadcrumbScroll)
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                breadcrumbs.forEachIndexed { idx, (label, path) ->
                    if (idx > 0) {
                        Icon(
                            imageVector = Icons.Outlined.ChevronRight,
                            contentDescription = null,
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                    val isLast = idx == breadcrumbs.lastIndex
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isLast) cs.onSurface else cs.primary,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(enabled = !isLast) { onOpenDirectory(path) }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                    )
                }
            }
            if (!gitActionMessage.isNullOrBlank()) {
                Text(
                    text = gitActionMessage,
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.primary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                )
            }
            if (onCreateFolder != null || onWriteFile != null || onUploadFile != null || onSetSessionCwd != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (onCreateFolder != null) {
                        FilterChip(
                            selected = false,
                            onClick = {
                                newFolderNameDraft = ""
                                createFolderDialogOpen = true
                            },
                            leadingIcon = { Icon(Icons.Outlined.CreateNewFolder, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text("New Folder") },
                            modifier = Modifier.testTag("files_action_mkdir"),
                        )
                    }
                    if (onWriteFile != null) {
                        FilterChip(
                            selected = false,
                            onClick = {
                                newFileNameDraft = ""
                                newFileBodyDraft = ""
                                createFileDialogOpen = true
                            },
                            leadingIcon = { Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text("New File") },
                            modifier = Modifier.testTag("files_action_new_file"),
                        )
                    }
                    if (onUploadFile != null) {
                        FilterChip(
                            selected = false,
                            onClick = { onUploadFile(state.currentPath) },
                            leadingIcon = { Icon(Icons.Outlined.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text("Upload") },
                            modifier = Modifier.testTag("files_action_upload"),
                        )
                    }
                    if (onSetSessionCwd != null) {
                        FilterChip(
                            selected = false,
                            onClick = { onSetSessionCwd(state.currentPath) },
                            label = { Text("Use as CWD") },
                            modifier = Modifier.testTag("files_action_set_cwd"),
                        )
                    }
                }
            }
            com.hermes.android.ui.components.DiaktorPullToRefreshBox(
                onRefresh = onRefresh,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) {
            if (state.entries.isEmpty() && parentPath == null) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("No files in this directory.", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    if (parentPath != null) {
                        item(key = "__parent_dir__") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clickable { onOpenDirectory(parentPath) }
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                                    .testTag("file_row_parent"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ArrowUpward,
                                    contentDescription = "Parent folder",
                                    tint = cs.primary,
                                )
                                Text(
                                    text = "..",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = cs.primary,
                                )
                            }
                            HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
                        }
                    }
                    if (state.entries.isEmpty()) {
                        item(key = "__empty_dir__") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 32.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "No files in this directory.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant,
                                )
                            }
                        }
                    }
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
                            if (onDeletePath != null) {
                                IconButton(
                                    onClick = { pendingDeleteEntry = entry },
                                    modifier = Modifier
                                        .size(36.dp)
                                        .testTag("file_delete_${entry.name}"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteOutline,
                                        contentDescription = "Delete ${entry.name}",
                                        tint = cs.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                        HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
                    }
                }
            }
            }
        } else if (selectedTab == FilesGitTab.GIT) {
            // Git tab
            if (gitActionBusy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            if (!gitActionMessage.isNullOrBlank()) {
                Surface(
                    color = cs.secondaryContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = gitActionMessage,
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box {
                    Surface(
                        color = cs.primaryContainer,
                        shape = MaterialTheme.shapes.extraSmall,
                        modifier = Modifier
                            .clip(MaterialTheme.shapes.extraSmall)
                            .clickable(enabled = gitBranches.isNotEmpty() && onGitSwitchBranch != null) {
                                branchMenuOpen = true
                            }
                            .testTag("git_branch_selector"),
                    ) {
                        Text(
                            text = state.gitStatus.branch.ifBlank { "detached" },
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        )
                    }
                    DropdownMenu(expanded = branchMenuOpen, onDismissRequest = { branchMenuOpen = false }) {
                        gitBranches.forEach { br ->
                            DropdownMenuItem(
                                text = { Text(br) },
                                onClick = {
                                    branchMenuOpen = false
                                    onGitSwitchBranch?.invoke(br)
                                },
                                modifier = Modifier.testTag("git_branch_option_$br"),
                            )
                        }
                    }
                }
                if (state.gitStatus.ahead > 0 || state.gitStatus.behind > 0) {
                    Text(
                        text = "+${state.gitStatus.ahead} / -${state.gitStatus.behind}",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                    )
                }
                if (onGitCommit != null) {
                    OutlinedButton(
                        onClick = { commitDialogOpen = true },
                        enabled = !gitActionBusy && state.gitStatus.files.isNotEmpty(),
                        modifier = Modifier
                            .heightIn(min = 38.dp)
                            .testTag("git_commit_button"),
                    ) { Text("Commit") }
                }
                if (onGitPush != null) {
                    OutlinedButton(
                        onClick = onGitPush,
                        enabled = !gitActionBusy,
                        modifier = Modifier
                            .heightIn(min = 38.dp)
                            .testTag("git_push_button"),
                    ) { Text("Push") }
                }
                if (onGitCreatePr != null) {
                    OutlinedButton(
                        onClick = onGitCreatePr,
                        enabled = !gitActionBusy,
                        modifier = Modifier
                            .heightIn(min = 38.dp)
                            .testTag("git_create_pr_button"),
                    ) { Text("Create PR") }
                }
            }
            if (state.gitStatus.files.isEmpty()) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text("Working tree clean.", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
            } else {
                LazyColumn(modifier = Modifier.weight(1f)) {
                    items(state.gitStatus.files, key = { it.path }) { change ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenGitFileDiff(change.path) }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .testTag("git_file_row_${change.path}"),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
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
                            if (onGitStage != null || onGitUnstage != null || onGitRevert != null) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                                ) {
                                    if (onGitStage != null) {
                                        TextButton(
                                            onClick = { onGitStage(change.path) },
                                            enabled = !gitActionBusy,
                                            modifier = Modifier.testTag("git_stage_${change.path}"),
                                        ) { Text("Stage") }
                                    }
                                    if (onGitUnstage != null) {
                                        TextButton(
                                            onClick = { onGitUnstage(change.path) },
                                            enabled = !gitActionBusy,
                                            modifier = Modifier.testTag("git_unstage_${change.path}"),
                                        ) { Text("Unstage") }
                                    }
                                    if (onGitRevert != null) {
                                        TextButton(
                                            onClick = { pendingDiscardFile = change.path },
                                            enabled = !gitActionBusy,
                                            colors = ButtonDefaults.textButtonColors(contentColor = cs.error),
                                            modifier = Modifier.testTag("git_discard_${change.path}"),
                                        ) { Text("Discard") }
                                    }
                                }
                            }
                        }
                        HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
                    }
                }
            }
        } else {
            // Shadow Checkpoints / File Rollback tab (`rollback.list`, `rollback.diff`, `rollback.restore`)
            if (rollbackState.isLoading || rollbackState.isRestoring) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            rollbackState.statusMessage?.takeIf { it.isNotBlank() }?.let { msg ->
                Surface(
                    color = cs.secondaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }
            }
            if (rollbackState.checkpoints.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (rollbackState.isLoading) {
                            "Loading shadow checkpoints…"
                        } else {
                            "No shadow checkpoints recorded for this session yet."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .testTag("rollback_checkpoints_list"),
                ) {
                    items(rollbackState.checkpoints, key = { it.effectiveId }) { cp ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                .testTag("rollback_row_${cp.effectiveId}"),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = cp.effectiveTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = cs.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = "${cp.effectiveFileCount} file${if (cp.effectiveFileCount == 1) "" else "s"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cs.primary,
                                )
                            }
                            cp.createdAtText?.let { ts ->
                                Text(
                                    text = ts,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cs.onSurfaceVariant,
                                )
                            }
                            if (cp.files.isNotEmpty()) {
                                Text(
                                    text = cp.files.take(3).joinToString(", ") + if (cp.files.size > 3) " +${cp.files.size - 3}" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { onOpenRollbackDiff?.invoke(cp.effectiveId) },
                                    modifier = Modifier
                                        .heightIn(min = 44.dp)
                                        .testTag("rollback_diff_${cp.effectiveId}"),
                                ) {
                                    Text("Preview Diff")
                                }
                                Button(
                                    onClick = {
                                        restoreConversationChecked = false
                                        pendingRestoreCheckpoint = cp
                                    },
                                    enabled = !rollbackState.isRestoring,
                                    modifier = Modifier
                                        .heightIn(min = 44.dp)
                                        .testTag("rollback_restore_${cp.effectiveId}"),
                                ) {
                                    Text("Restore")
                                }
                            }
                        }
                        HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
                    }
                }
            }
        }
    }

    if (commitDialogOpen && onGitCommit != null) {
        AlertDialog(
            onDismissRequest = { commitDialogOpen = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
            title = { Text("Commit Changes") },
            text = {
                OutlinedTextField(
                    value = commitMessageDraft,
                    onValueChange = { commitMessageDraft = it },
                    label = { Text("Commit message") },
                    minLines = 2,
                    maxLines = 5,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("git_commit_message_input"),
                )
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = {
                            val msg = commitMessageDraft.trim()
                            commitDialogOpen = false
                            commitMessageDraft = ""
                            if (msg.isNotEmpty()) onGitCommit(msg, false)
                        },
                        enabled = commitMessageDraft.isNotBlank(),
                        modifier = Modifier.testTag("git_commit_only_confirm"),
                    ) { Text("Commit") }
                    Button(
                        onClick = {
                            val msg = commitMessageDraft.trim()
                            commitDialogOpen = false
                            commitMessageDraft = ""
                            if (msg.isNotEmpty()) onGitCommit(msg, true)
                        },
                        enabled = commitMessageDraft.isNotBlank(),
                        modifier = Modifier.testTag("git_commit_push_confirm"),
                    ) { Text("Commit & Push") }
                }
            },
            dismissButton = {
                TextButton(onClick = { commitDialogOpen = false }) { Text("Cancel") }
            },
        )
    }

    pendingDiscardFile?.let { file ->
        AlertDialog(
            onDismissRequest = { pendingDiscardFile = null },
            title = { Text("Discard changes?") },
            text = { Text("Permanently revert local changes to \"$file\"?") },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDiscardFile = null
                        onGitRevert?.invoke(file)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = cs.error, contentColor = cs.onError),
                    modifier = Modifier.testTag("git_discard_confirm"),
                ) { Text("Discard") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDiscardFile = null }) { Text("Cancel") }
            },
        )
    }

    if (createFolderDialogOpen && onCreateFolder != null) {
        AlertDialog(
            onDismissRequest = { createFolderDialogOpen = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
            title = { Text("New Folder") },
            text = {
                OutlinedTextField(
                    value = newFolderNameDraft,
                    onValueChange = { newFolderNameDraft = it },
                    singleLine = true,
                    label = { Text("Folder name") },
                    modifier = Modifier.fillMaxWidth().testTag("files_mkdir_input"),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val name = newFolderNameDraft.trim()
                        createFolderDialogOpen = false
                        if (name.isNotEmpty()) {
                            val base = state.currentPath.trim().trimEnd('/')
                            val full = if (base.isBlank() || base == ".") name else "$base/$name"
                            onCreateFolder(full)
                        }
                    },
                    enabled = newFolderNameDraft.isNotBlank(),
                    modifier = Modifier.testTag("files_mkdir_confirm"),
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { createFolderDialogOpen = false }) { Text("Cancel") }
            },
        )
    }

    if (createFileDialogOpen && onWriteFile != null) {
        AlertDialog(
            onDismissRequest = { createFileDialogOpen = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
            title = { Text("New Text File") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newFileNameDraft,
                        onValueChange = { newFileNameDraft = it },
                        singleLine = true,
                        label = { Text("File name") },
                        modifier = Modifier.fillMaxWidth().testTag("files_new_file_name_input"),
                    )
                    OutlinedTextField(
                        value = newFileBodyDraft,
                        onValueChange = { newFileBodyDraft = it },
                        minLines = 3,
                        maxLines = 8,
                        label = { Text("Content") },
                        modifier = Modifier.fillMaxWidth().testTag("files_new_file_content_input"),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val name = newFileNameDraft.trim()
                        val body = newFileBodyDraft
                        createFileDialogOpen = false
                        if (name.isNotEmpty()) {
                            val base = state.currentPath.trim().trimEnd('/')
                            val full = if (base.isBlank() || base == ".") name else "$base/$name"
                            onWriteFile(full, body)
                        }
                    },
                    enabled = newFileNameDraft.isNotBlank(),
                    modifier = Modifier.testTag("files_new_file_confirm"),
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { createFileDialogOpen = false }) { Text("Cancel") }
            },
        )
    }

    pendingDeleteEntry?.let { entry ->
        AlertDialog(
            onDismissRequest = { pendingDeleteEntry = null },
            title = { Text("Delete ${if (entry.isDir) "folder" else "file"}?") },
            text = { Text("Permanently delete \"${entry.path}\" on the Hermes host?") },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDeleteEntry = null
                        onDeletePath?.invoke(entry.path, entry.isDir)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = cs.error, contentColor = cs.onError),
                    modifier = Modifier.testTag("files_delete_confirm"),
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteEntry = null }) { Text("Cancel") }
            },
        )
    }

    pendingRestoreCheckpoint?.let { cp ->
        AlertDialog(
            onDismissRequest = { pendingRestoreCheckpoint = null },
            title = { Text("Restore checkpoint?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Roll back workspace files to \"${cp.effectiveTitle}\" (${cp.effectiveFileCount} file${if (cp.effectiveFileCount == 1) "" else "s"})?",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { restoreConversationChecked = !restoreConversationChecked },
                    ) {
                        Checkbox(
                            checked = restoreConversationChecked,
                            onCheckedChange = { restoreConversationChecked = it },
                        )
                        Text(
                            text = "Also rewind chat turns to this checkpoint",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val id = cp.effectiveId
                        val rewindChat = restoreConversationChecked
                        pendingRestoreCheckpoint = null
                        onRestoreRollback?.invoke(id, rewindChat)
                    },
                    modifier = Modifier.testTag("confirm_rollback_restore_button"),
                ) {
                    Text("Restore Files")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRestoreCheckpoint = null }) {
                    Text("Cancel")
                }
            },
        )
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

internal fun parentDirectoryPath(currentPath: String): String? {
    val trimmed = currentPath.trim().trimEnd('/')
    if (trimmed.isEmpty() || trimmed == ".") return null
    val isAbsolute = currentPath.trim().startsWith("/")
    val cleaned = trimmed.removePrefix("./").trimStart('/')
    if (cleaned.isEmpty()) return null
    val lastSlash = cleaned.lastIndexOf('/')
    return if (lastSlash < 0) {
        if (isAbsolute) "/" else "."
    } else {
        val parent = cleaned.substring(0, lastSlash)
        if (isAbsolute) "/$parent" else parent
    }
}

internal fun buildPathBreadcrumbs(currentPath: String): List<Pair<String, String>> {
    val raw = currentPath.trim()
    val isAbsolute = raw.startsWith("/")
    val root = if (isAbsolute) ("/" to "/") else ("Workspace" to ".")
    val cleaned = raw.trimEnd('/').removePrefix("./").trimStart('/')
    if (cleaned.isEmpty() || cleaned == ".") return listOf(root)
    val segments = cleaned.split('/').filter { it.isNotEmpty() && it != "." }
    val out = mutableListOf(root)
    var acc = ""
    for (seg in segments) {
        acc = if (acc.isEmpty()) {
            if (isAbsolute) "/$seg" else seg
        } else {
            "$acc/$seg"
        }
        out += seg to acc
    }
    return out
}
