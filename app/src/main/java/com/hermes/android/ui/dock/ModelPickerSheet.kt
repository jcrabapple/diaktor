package com.hermes.android.ui.dock

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hermes.android.ui.state.ModelChoiceItem

private val THINKING_LEVELS = listOf(
    "Off" to null,
    "Low" to "low",
    "Medium" to "medium",
    "High" to "high",
    "Max" to "xhigh",
)

/**
 * Per-chat Model & Thinking Picker Bottom Sheet (inspired by Kyllene's `models.jpg`):
 * - Thinking effort chips (`Off`, `Low`, `Medium`, `High`, `Max`)
 * - Search + provider filter chips
 * - Starred & provider model list with 1-tap selection and starring
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelPickerBottomSheet(
    activeModel: String,
    activeProvider: String?,
    activeReasoningWire: String?,
    models: List<ModelChoiceItem>,
    starredModels: Set<String>,
    isLoading: Boolean,
    onSelectModel: (model: String, provider: String?) -> Unit,
    onSelectReasoning: (label: String?, wire: String?) -> Unit,
    onToggleStar: (modelId: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var searchQuery by remember { mutableStateOf("") }
    var selectedProvider by remember { mutableStateOf<String?>(null) }

    val providers = remember(models) {
        models.mapNotNull { it.providerLabel.takeIf { p -> p.isNotBlank() } }.distinct()
    }

    val filtered = remember(models, searchQuery, selectedProvider) {
        models.filter { item ->
            val matchesProvider = selectedProvider == null || item.providerLabel.equals(selectedProvider, ignoreCase = true)
            val matchesQuery = searchQuery.isBlank() ||
                item.modelId.contains(searchQuery, ignoreCase = true) ||
                item.displayName.contains(searchQuery, ignoreCase = true) ||
                item.providerLabel.contains(searchQuery, ignoreCase = true)
            matchesProvider && matchesQuery
        }
    }

    val starredList = remember(filtered, starredModels) {
        filtered.filter { it.modelId in starredModels }
    }
    val remainingList = remember(filtered, starredModels) {
        filtered.filterNot { it.modelId in starredModels }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = cs.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
                .testTag("model_picker_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Model",
                    style = MaterialTheme.typography.titleLarge,
                    color = cs.onSurface,
                )
                Text(
                    text = "For this chat",
                    style = MaterialTheme.typography.labelMedium,
                    color = cs.onSurfaceVariant,
                )
            }

            // Thinking effort selector chips
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Thinking",
                    style = MaterialTheme.typography.labelMedium,
                    color = cs.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for ((label, wire) in THINKING_LEVELS) {
                        val selected = activeReasoningWire.equals(wire, ignoreCase = true) ||
                            (wire == null && activeReasoningWire.isNullOrBlank())
                        Surface(
                            color = if (selected) cs.onSurface else cs.surfaceContainerHigh,
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, if (selected) cs.onSurface else cs.outlineVariant),
                            modifier = Modifier
                                .heightIn(min = 38.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .clickable {
                                    onSelectReasoning(if (wire == null) null else label, wire)
                                }
                                .testTag("thinking_chip_${label.lowercase()}"),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    ),
                                    color = if (selected) cs.surface else cs.onSurface,
                                )
                            }
                        }
                    }
                }
            }

            // Search bar
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                singleLine = true,
                placeholder = { Text("Search models or providers…") },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("model_picker_search"),
            )

            // Provider filter chips
            if (providers.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ProviderFilterChip(
                        label = "All",
                        selected = selectedProvider == null,
                        onClick = { selectedProvider = null },
                    )
                    for (prov in providers) {
                        ProviderFilterChip(
                            label = prov,
                            selected = selectedProvider.equals(prov, ignoreCase = true),
                            onClick = { selectedProvider = prov },
                        )
                    }
                }
            }

            if (isLoading && models.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp))
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 340.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (starredList.isNotEmpty()) {
                        item(key = "hdr_starred") {
                            Text(
                                text = "STARRED",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp, bottom = 2.dp),
                            )
                        }
                        items(starredList, key = { "star:${it.providerId}:${it.modelId}" }) { item ->
                            ModelOptionRow(
                                item = item,
                                isSelected = item.modelId == activeModel &&
                                    (activeProvider.isNullOrBlank() || item.providerId.equals(activeProvider, ignoreCase = true)),
                                isStarred = true,
                                onSelect = {
                                    onSelectModel(item.modelId, item.providerId.ifBlank { null })
                                    onDismiss()
                                },
                                onToggleStar = { onToggleStar(item.modelId) },
                            )
                        }
                    }

                    if (remainingList.isNotEmpty()) {
                        item(key = "hdr_models") {
                            Text(
                                text = if (starredList.isNotEmpty()) "ALL MODELS" else "MODELS",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant,
                                modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
                            )
                        }
                        items(remainingList, key = { "all:${it.providerId}:${it.modelId}" }) { item ->
                            ModelOptionRow(
                                item = item,
                                isSelected = item.modelId == activeModel &&
                                    (activeProvider.isNullOrBlank() || item.providerId.equals(activeProvider, ignoreCase = true)),
                                isStarred = false,
                                onSelect = {
                                    onSelectModel(item.modelId, item.providerId.ifBlank { null })
                                    onDismiss()
                                },
                                onToggleStar = { onToggleStar(item.modelId) },
                            )
                        }
                    }

                    if (filtered.isEmpty()) {
                        item(key = "empty") {
                            Text(
                                text = "No matching models found.",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProviderFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        color = if (selected) cs.onSurface else cs.surfaceContainerHigh,
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, if (selected) cs.onSurface else cs.outlineVariant),
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) cs.surface else cs.onSurface,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
        )
    }
}

@Composable
private fun ModelOptionRow(
    item: ModelChoiceItem,
    isSelected: Boolean,
    isStarred: Boolean,
    onSelect: () -> Unit,
    onToggleStar: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        color = if (isSelected) cs.primaryContainer.copy(alpha = 0.45f) else cs.surfaceContainer,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, if (isSelected) cs.primary else cs.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onSelect)
            .testTag("model_option_${item.modelId}"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(cs.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = item.displayName.take(1).uppercase(),
                    style = MaterialTheme.typography.labelMedium,
                    color = cs.onSurface,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.displayName,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (item.providerLabel.isNotBlank()) {
                    Text(
                        text = item.providerLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (isSelected) {
                Icon(
                    imageVector = Icons.Outlined.Check,
                    contentDescription = "Selected model",
                    tint = cs.primary,
                    modifier = Modifier.size(18.dp),
                )
            }
            IconButton(
                onClick = onToggleStar,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    imageVector = if (isStarred) Icons.Filled.Star else Icons.Outlined.StarBorder,
                    contentDescription = if (isStarred) "Unstar model" else "Star model",
                    tint = if (isStarred) cs.primary else cs.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
