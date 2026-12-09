package com.hermes.android.ui.dock

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hermes.android.protocol.model.SessionAccountUsage
import com.hermes.android.ui.components.DiaktorHaptics
import com.hermes.android.ui.components.ExpressiveBottomSheet
import com.hermes.android.ui.components.LocalDiaktorHapticsEnabled
import com.hermes.android.ui.state.ModelChoiceItem
import java.util.Locale

private val THINKING_LEVELS = listOf(
    "Default" to null,
    "Off" to "none",
    "Low" to "low",
    "Medium" to "medium",
    "High" to "high",
    "Max" to "xhigh",
)

internal fun formatReasoningEffortLabel(wire: String?): String? = when (wire?.trim()?.lowercase(Locale.US)) {
    null, "" -> null
    "none", "off" -> "Off"
    "minimal" -> "Minimal"
    "low" -> "Low"
    "medium" -> "Medium"
    "high" -> "High"
    "xhigh", "max" -> "Max"
    else -> wire.trim().replaceFirstChar { it.uppercase() }
}

private const val SCOPE_YOURS = "__yours__"
private const val SCOPE_ALL = "__all__"

/**
 * Ranked fuzzy match score for model search:
 * 4 = prefix match, 3 = word-start match, 2 = substring match, 1 = compact subsequence match
 * (so queries like `"op55"` match `"Opus 5.5"`), 0 = no match.
 */
internal fun scoreModelSearchMatch(item: ModelChoiceItem, rawQuery: String): Int {
    val q = rawQuery.trim().lowercase(Locale.US)
    if (q.isEmpty()) return 1
    val fields = listOf(
        item.displayName.lowercase(Locale.US),
        item.modelId.lowercase(Locale.US),
        item.providerLabel.lowercase(Locale.US),
    )
    var best = 0
    for (field in fields) {
        if (field.startsWith(q)) return 4
        val words = field.split(' ', '-', '_', '/', '.')
        if (words.any { it.startsWith(q) }) best = maxOf(best, 3)
        else if (field.contains(q)) best = maxOf(best, 2)
        else if (isCompactSubsequence(q, field)) best = maxOf(best, 1)
    }
    return best
}

private fun isCompactSubsequence(query: String, target: String): Boolean {
    val compactQ = query.filter { it.isLetterOrDigit() }
    if (compactQ.length < 2) return false
    var qi = 0
    for (ch in target) {
        if (!ch.isLetterOrDigit()) continue
        if (ch == compactQ[qi]) {
            qi++
            if (qi == compactQ.length) return true
        }
    }
    return false
}

/**
 * Per-chat Model & Thinking Picker Bottom Sheet:
 * - Thinking effort chips (`Default`, `Off`, `Low`, `Medium`, `High`, `Max`)
 * - Opens on `Yours` when models are starred (zero-jank starring keeps scope locked while browsing `All`)
 * - Ranked fuzzy search (`"op55"` -> `"Opus 5.5"`) + provider filter chips
 * - Long-press or star icon toggles starred state with haptic feedback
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
    defaultReasoningEffort: String? = null,
    fastModeEnabled: Boolean = false,
    onToggleFastMode: ((Boolean) -> Unit)? = null,
    accountUsage: SessionAccountUsage? = null,
) {
    val cs = MaterialTheme.colorScheme
    val view = LocalView.current
    val hapticsEnabled = LocalDiaktorHapticsEnabled.current
    var searchQuery by remember { mutableStateOf("") }
    // Lock chosen scope on first interaction so starring a model in "All" never yanks you to "Yours".
    var userChosenScope by remember { mutableStateOf<String?>(null) }
    val hasStarred = starredModels.isNotEmpty()
    val effectiveScope = userChosenScope ?: if (hasStarred) SCOPE_YOURS else SCOPE_ALL

    val providers = remember(models) {
        models.mapNotNull { it.providerLabel.takeIf { p -> p.isNotBlank() } }.distinct()
    }

    val searching = searchQuery.isNotBlank()
    val filtered = remember(models, searchQuery, effectiveScope, starredModels) {
        val scoped = when {
            searching -> models
            effectiveScope == SCOPE_YOURS -> models.filter { it.modelId in starredModels }
            effectiveScope == SCOPE_ALL -> models
            else -> models.filter { it.providerLabel.equals(effectiveScope, ignoreCase = true) }
        }
        if (!searching) {
            scoped
        } else {
            scoped
                .mapNotNull { item ->
                    val score = scoreModelSearchMatch(item, searchQuery)
                    if (score > 0) item to score else null
                }
                .sortedByDescending { it.second }
                .map { it.first }
        }
    }

    val starredList = remember(filtered, starredModels) {
        filtered.filter { it.modelId in starredModels }
    }
    val remainingList = remember(filtered, starredModels) {
        filtered.filterNot { it.modelId in starredModels }
    }
    val thinkingScrollState = rememberScrollState()
    LaunchedEffect(activeReasoningWire) {
        val activeIdx = THINKING_LEVELS.indexOfFirst { (_, wire) ->
            activeReasoningWire.equals(wire, ignoreCase = true) ||
                (wire == null && activeReasoningWire.isNullOrBlank())
        }
        if (activeIdx >= 4) {
            thinkingScrollState.animateScrollTo(thinkingScrollState.maxValue)
        }
    }

    fun toggleStarKeepingScope(modelId: String) {
        if (userChosenScope == null) {
            userChosenScope = effectiveScope
        }
        onToggleStar(modelId)
    }

    ExpressiveBottomSheet(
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
                val defaultEffortLabel = formatReasoningEffortLabel(defaultReasoningEffort)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Thinking",
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.onSurfaceVariant,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (defaultEffortLabel != null) {
                            Text(
                                text = "Hermes default: $defaultEffortLabel",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant,
                            )
                        } else if (activeReasoningWire.isNullOrBlank()) {
                            Text(
                                text = "Using Hermes default",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant,
                            )
                        }
                        if (onToggleFastMode != null) {
                            Surface(
                                color = if (fastModeEnabled) cs.primaryContainer else cs.surfaceContainerHigh,
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, if (fastModeEnabled) cs.primary else cs.outlineVariant),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable {
                                        DiaktorHaptics.toggle(view, !fastModeEnabled, hapticsEnabled)
                                        onToggleFastMode(!fastModeEnabled)
                                    }
                                    .testTag("model_picker_fast_toggle"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Bolt,
                                        contentDescription = null,
                                        tint = if (fastModeEnabled) cs.onPrimaryContainer else cs.onSurfaceVariant,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = if (fastModeEnabled) "Fast ON" else "Fast",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = if (fastModeEnabled) cs.onPrimaryContainer else cs.onSurface,
                                    )
                                }
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(thinkingScrollState),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for ((label, wire) in THINKING_LEVELS) {
                        val selected = when {
                            wire == null -> activeReasoningWire.isNullOrBlank()
                            wire == "none" -> activeReasoningWire.equals("none", ignoreCase = true) ||
                                activeReasoningWire.equals("off", ignoreCase = true)
                            wire == "xhigh" -> activeReasoningWire.equals("xhigh", ignoreCase = true) ||
                                activeReasoningWire.equals("max", ignoreCase = true)
                            else -> activeReasoningWire.equals(wire, ignoreCase = true)
                        }
                        Surface(
                            color = if (selected) cs.onSurface else cs.surfaceContainerHigh,
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, if (selected) cs.onSurface else cs.outlineVariant),
                            modifier = Modifier
                                .heightIn(min = 38.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .clickable {
                                    DiaktorHaptics.tick(view, hapticsEnabled)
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

            // Priority 8: Live provider quota & spend bars (`session.account_usage`)
            accountUsage?.takeIf { u ->
                u.lines.isNotEmpty() || u.nousLines.isNotEmpty() || u.nousUsage != null
            }?.let { usage ->
                Surface(
                    color = cs.surfaceContainer,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, cs.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("model_picker_quota_card"),
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val nous = usage.nousUsage
                        if (nous != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = nous.planName.orEmpty().ifBlank { "Account Quota" },
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = cs.onSurface,
                                )
                                nous.renewsDisplay?.takeIf { it.isNotBlank() }?.let { renews ->
                                    Text(renews, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                                }
                            }
                            nous.planBar?.let { bar ->
                                val usedPct = if (bar.totalUsd > 0.0) (bar.spentUsd / bar.totalUsd) * 100.0 else 0.0
                                val frac = (usedPct / 100.0).toFloat().coerceIn(0f, 1f)
                                LinearProgressIndicator(
                                    progress = { frac },
                                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(999.dp)),
                                )
                                Text(
                                    text = "Plan ${usedPct.toInt()}% used · $${String.format(Locale.US, "%.2f", bar.remainingUsd)} remaining",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cs.onSurfaceVariant,
                                )
                            }
                        }
                        (usage.lines + usage.nousLines).take(3).forEach { line ->
                            Text(
                                text = line,
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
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
                trailingIcon = if (searchQuery.isNotEmpty()) {
                    {
                        IconButton(
                            onClick = {
                                DiaktorHaptics.tick(view, hapticsEnabled)
                                searchQuery = ""
                            },
                            modifier = Modifier.testTag("model_picker_search_clear"),
                        ) {
                            Icon(Icons.Outlined.Close, contentDescription = "Clear search")
                        }
                    }
                } else null,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("model_picker_search"),
            )

            // Scope & provider filter chips (Yours | All | Providers)
            if (providers.isNotEmpty() || hasStarred) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (hasStarred) {
                        ProviderFilterChip(
                            label = "Yours",
                            selected = !searching && effectiveScope == SCOPE_YOURS,
                            onClick = { userChosenScope = SCOPE_YOURS },
                        )
                    }
                    ProviderFilterChip(
                        label = "All",
                        selected = !searching && effectiveScope == SCOPE_ALL,
                        onClick = { userChosenScope = SCOPE_ALL },
                    )
                    for (prov in providers) {
                        ProviderFilterChip(
                            label = prov,
                            selected = !searching && effectiveScope.equals(prov, ignoreCase = true),
                            onClick = { userChosenScope = prov },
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
                                    DiaktorHaptics.click(view, hapticsEnabled)
                                    onSelectModel(item.modelId, item.providerId.ifBlank { null })
                                    onDismiss()
                                },
                                onToggleStar = {
                                    DiaktorHaptics.tick(view, hapticsEnabled)
                                    toggleStarKeepingScope(item.modelId)
                                },
                            )
                        }
                    }

                    if (!searching && effectiveScope == SCOPE_YOURS && models.size > starredList.size) {
                        item(key = "browse_all_models") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { userChosenScope = SCOPE_ALL }
                                    .padding(horizontal = 10.dp, vertical = 10.dp)
                                    .testTag("model_picker_browse_all"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "All models",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = cs.primary,
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = models.size.toString(),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = cs.onSurfaceVariant,
                                    )
                                    Icon(
                                        imageVector = Icons.Outlined.ChevronRight,
                                        contentDescription = null,
                                        tint = cs.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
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
                                    DiaktorHaptics.click(view, hapticsEnabled)
                                    onSelectModel(item.modelId, item.providerId.ifBlank { null })
                                    onDismiss()
                                },
                                onToggleStar = {
                                    DiaktorHaptics.tick(view, hapticsEnabled)
                                    toggleStarKeepingScope(item.modelId)
                                },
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

@OptIn(ExperimentalFoundationApi::class)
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
            .combinedClickable(
                onClick = onSelect,
                onLongClick = onToggleStar,
            )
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
