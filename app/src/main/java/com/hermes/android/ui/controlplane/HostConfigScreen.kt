package com.hermes.android.ui.controlplane

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.hermes.android.protocol.model.ConfigSchemaField
import com.hermes.android.protocol.model.EnvVarRow
import com.hermes.android.ui.components.ExpressiveCardGroup
import com.hermes.android.ui.components.ExpressiveGroupItemSurface
import com.hermes.android.ui.components.ExpressiveSegmentedPillRow
import com.hermes.android.ui.components.ExpressiveSwitch
import com.hermes.android.ui.state.HostConfigUiState
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull

private enum class HostConfigTab(val label: String) {
    SCHEMA("Schema"),
    YAML("Raw YAML"),
    ENV("Env & Keys"),
}

/**
 * Priority 7: Searchable Host Config Schema, Raw `config.yaml` editor (behind confirmation),
 * and per-profile `.env` / provider API key management.
 */
@Composable
fun HostConfigScreen(
    state: HostConfigUiState,
    activeProfileName: String,
    onRefresh: () -> Unit,
    onUpdateConfigField: (path: String, value: JsonElement) -> Unit,
    onSaveRawYaml: (yaml: String) -> Unit,
    onSaveEnvVar: (key: String, value: String) -> Unit,
    onDeleteEnvVar: (key: String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    var tabIndex by rememberSaveable { mutableIntStateOf(0) }
    val activeTab = HostConfigTab.entries[tabIndex.coerceIn(0, HostConfigTab.entries.lastIndex)]
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var selectedCategory by rememberSaveable { mutableStateOf<String?>(null) }

    var yamlDraft by remember(state.rawYaml) { mutableStateOf(state.rawYaml) }
    var confirmYamlSave by remember { mutableStateOf(false) }

    var editingEnvKey by remember { mutableStateOf<String?>(null) }
    var envKeyDraft by remember { mutableStateOf("") }
    var envValueDraft by remember { mutableStateOf("") }
    var envDialogOpen by remember { mutableStateOf(false) }

    val categories = remember(state.schema) {
        val ordered = state.schema.categoryOrder
        val present = state.schema.fields.map { it.category }.distinct()
        (ordered.filter { it in present } + present.filterNot { it in ordered }).distinct()
    }

    val filteredFields = remember(state.schema.fields, searchQuery, selectedCategory) {
        val q = searchQuery.trim().lowercase()
        state.schema.fields.filter { f ->
            (selectedCategory == null || f.category.equals(selectedCategory, ignoreCase = true)) && (
                q.isEmpty() ||
                    f.effectiveKey.lowercase().contains(q) ||
                    f.label.lowercase().contains(q) ||
                    f.description.lowercase().contains(q) ||
                    f.category.lowercase().contains(q)
                )
        }
    }

    val filteredEnv = remember(state.envVars, searchQuery) {
        val q = searchQuery.trim().lowercase()
        state.envVars.filter { row ->
            q.isEmpty() ||
                row.key.lowercase().contains(q) ||
                row.label.lowercase().contains(q) ||
                row.category.lowercase().contains(q)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(cs.background)
            .testTag("host_config_screen"),
    ) {
        ControlPlaneTopBar(
            title = "Host Config · $activeProfileName",
            onRefresh = onRefresh,
            onBack = onBack,
            testTagPrefix = "host_config",
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ExpressiveSegmentedPillRow(
                items = HostConfigTab.entries,
                selectedItem = activeTab,
                onSelect = { tabIndex = it.ordinal },
                labelOf = { it.label },
                itemTag = { "host_config_tab_${it.name.lowercase()}" },
            )

            if (activeTab != HostConfigTab.YAML) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp),
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, tint = cs.onSurfaceVariant) },
                    placeholder = {
                        Text(if (activeTab == HostConfigTab.SCHEMA) "Search config keys, model, tools…" else "Search env vars & API keys…")
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("host_config_search"),
                )
            }

            state.statusMessage?.takeIf { it.isNotBlank() }?.let { msg ->
                Text(msg, style = MaterialTheme.typography.labelMedium, color = cs.primary)
            }
            state.error?.takeIf { it.isNotBlank() }?.let { err ->
                Text(err, style = MaterialTheme.typography.labelMedium, color = cs.error)
            }
        }

        when (activeTab) {
            HostConfigTab.SCHEMA -> {
                if (categories.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = selectedCategory == null,
                            onClick = { selectedCategory = null },
                            label = { Text("All") },
                        )
                        categories.forEach { cat ->
                            FilterChip(
                                selected = selectedCategory == cat,
                                onClick = { selectedCategory = if (selectedCategory == cat) null else cat },
                                label = { Text(cat.replace('_', ' ').replaceFirstChar { it.uppercase() }) },
                            )
                        }
                    }
                }
                if (filteredFields.isEmpty()) {
                    EmptySurfaceNote(if (state.isLoading) "Loading host config schema…" else "No matching config fields.")
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(filteredFields, key = { it.effectiveKey }) { field ->
                            SchemaFieldCard(
                                field = field,
                                currentValue = resolveNestedJson(state.configValues, field.effectiveKey),
                                onSaveValue = { v -> onUpdateConfigField(field.effectiveKey, v) },
                            )
                        }
                    }
                }
            }

            HostConfigTab.YAML -> {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Direct `config.yaml` edit — validated on save. Keep secret tokens in Env & Keys.",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = yamlDraft,
                        onValueChange = { yamlDraft = it },
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = com.hermes.android.ui.theme.HermesMono),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .testTag("host_config_raw_yaml_input"),
                    )
                    Button(
                        onClick = { confirmYamlSave = true },
                        enabled = !state.isSaving && yamlDraft.isNotBlank(),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("host_config_raw_yaml_save"),
                    ) {
                        Text("Save config.yaml")
                    }
                }
            }

            HostConfigTab.ENV -> {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            editingEnvKey = null
                            envKeyDraft = ""
                            envValueDraft = ""
                            envDialogOpen = true
                        },
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 46.dp)
                            .testTag("host_config_add_env_button"),
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(6.dp))
                        Text("Set Environment Variable / API Key")
                    }

                    if (filteredEnv.isEmpty()) {
                        EmptySurfaceNote(if (state.isLoading) "Loading environment variables…" else "No matching environment variables.")
                    } else {
                        LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            item(key = "env_group") {
                                ExpressiveCardGroup {
                                    filteredEnv.forEach { row ->
                                        EnvVarRowItem(
                                            row = row,
                                            onEdit = {
                                                editingEnvKey = row.key
                                                envKeyDraft = row.key
                                                envValueDraft = ""
                                                envDialogOpen = true
                                            },
                                            onDelete = { onDeleteEnvVar(row.key) },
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

    if (confirmYamlSave) {
        AlertDialog(
            onDismissRequest = { confirmYamlSave = false },
            title = { Text("Overwrite config.yaml?") },
            text = { Text("Saving raw YAML replaces your host's configuration for profile '$activeProfileName'.") },
            confirmButton = {
                Button(
                    onClick = {
                        confirmYamlSave = false
                        onSaveRawYaml(yamlDraft)
                    },
                    modifier = Modifier.testTag("host_config_confirm_raw_save"),
                ) {
                    Text("Save YAML")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmYamlSave = false }) { Text("Cancel") }
            },
        )
    }

    if (envDialogOpen) {
        AlertDialog(
            onDismissRequest = {
                envValueDraft = ""
                envDialogOpen = false
            },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
            title = { Text(if (editingEnvKey != null) "Update $editingEnvKey" else "Set Environment Variable") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = envKeyDraft,
                        onValueChange = { envKeyDraft = it.uppercase() },
                        enabled = editingEnvKey == null,
                        singleLine = true,
                        label = { Text("Key (e.g. OPENROUTER_API_KEY)") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("host_config_env_key_input"),
                    )
                    OutlinedTextField(
                        value = envValueDraft,
                        onValueChange = { envValueDraft = it },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        label = { Text("Secret / Value") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("host_config_env_value_input"),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val k = envKeyDraft.trim()
                        val v = envValueDraft
                        envValueDraft = ""
                        envDialogOpen = false
                        if (k.isNotEmpty() && v.isNotEmpty()) {
                            onSaveEnvVar(k, v)
                        }
                    },
                    enabled = envKeyDraft.isNotBlank() && envValueDraft.isNotEmpty(),
                    modifier = Modifier.testTag("host_config_env_save_button"),
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        envValueDraft = ""
                        envDialogOpen = false
                    },
                ) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun SchemaFieldCard(
    field: ConfigSchemaField,
    currentValue: JsonElement?,
    onSaveValue: (JsonElement) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val prim = currentValue as? JsonPrimitive
    val boolVal = prim?.booleanOrNull ?: (field.default as? JsonPrimitive)?.booleanOrNull
    val isStructuredType = currentValue is kotlinx.serialization.json.JsonArray ||
        currentValue is JsonObject ||
        field.type.equals("array", ignoreCase = true) ||
        field.type.equals("list", ignoreCase = true) ||
        field.type.equals("object", ignoreCase = true) ||
        field.type.equals("dict", ignoreCase = true)
    val strVal = when {
        isStructuredType -> (currentValue ?: field.default)?.toString().orEmpty()
        else -> prim?.contentOrNull ?: (field.default as? JsonPrimitive)?.contentOrNull.orEmpty()
    }
    var textDraft by remember(field.effectiveKey, strVal) { mutableStateOf(strVal) }
    var parseError by remember(field.effectiveKey, strVal) { mutableStateOf<String?>(null) }

    Surface(
        color = cs.surfaceContainer,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("host_config_field_${field.effectiveKey}"),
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
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = field.label.ifBlank { field.effectiveKey },
                        style = MaterialTheme.typography.titleSmall,
                        color = cs.onSurface,
                    )
                    Text(
                        text = field.effectiveKey,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = com.hermes.android.ui.theme.HermesMono),
                        color = cs.onSurfaceVariant,
                    )
                }
                if (field.type.equals("boolean", ignoreCase = true) || field.type.equals("bool", ignoreCase = true)) {
                    ExpressiveSwitch(
                        checked = boolVal == true,
                        onCheckedChange = { onSaveValue(JsonPrimitive(it)) },
                    )
                }
            }
            if (field.description.isNotBlank()) {
                Text(field.description, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
            if (field.options.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    field.options.forEach { opt ->
                        FilterChip(
                            selected = strVal.equals(opt, ignoreCase = true),
                            onClick = { onSaveValue(JsonPrimitive(opt)) },
                            label = { Text(opt) },
                        )
                    }
                }
            } else if (!field.type.equals("boolean", ignoreCase = true) && !field.type.equals("bool", ignoreCase = true)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = textDraft,
                        onValueChange = {
                            textDraft = it
                            parseError = null
                        },
                        singleLine = !isStructuredType,
                        maxLines = if (isStructuredType) 5 else 1,
                        isError = parseError != null,
                        supportingText = parseError?.let { err -> { Text(err) } },
                        textStyle = if (isStructuredType) {
                            MaterialTheme.typography.bodySmall.copy(fontFamily = com.hermes.android.ui.theme.HermesMono)
                        } else {
                            MaterialTheme.typography.bodyMedium
                        },
                        visualTransformation = if (field.isSecret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = {
                            val trimmed = textDraft.trim()
                            val typed: JsonElement? = when {
                                isStructuredType -> runCatching {
                                    com.hermes.android.protocol.HermesJson.parseToJsonElement(trimmed)
                                }.onFailure {
                                    parseError = "Enter valid JSON (${field.type})"
                                }.getOrNull()
                                field.type.equals("integer", ignoreCase = true) || field.type.equals("int", ignoreCase = true) -> {
                                    trimmed.toLongOrNull()?.let(::JsonPrimitive) ?: run {
                                        parseError = "Enter a valid whole number"
                                        null
                                    }
                                }
                                field.type.equals("number", ignoreCase = true) || field.type.equals("float", ignoreCase = true) -> {
                                    trimmed.toDoubleOrNull()?.let(::JsonPrimitive) ?: run {
                                        parseError = "Enter a valid number"
                                        null
                                    }
                                }
                                else -> JsonPrimitive(if (field.isSecret) textDraft else trimmed)
                            }
                            if (typed != null) {
                                parseError = null
                                onSaveValue(typed)
                            }
                        },
                        enabled = textDraft != strVal,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("Save")
                    }
                }
            }
        }
    }
}

@Composable
private fun EnvVarRowItem(
    row: EnvVarRow,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    ExpressiveGroupItemSurface {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp)
                .testTag("host_config_env_${row.key}"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Key,
                contentDescription = null,
                tint = if (row.isSet) cs.primary else cs.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = row.key,
                    style = MaterialTheme.typography.titleSmall.copy(fontFamily = com.hermes.android.ui.theme.HermesMono),
                    color = cs.onSurface,
                )
                Text(
                    text = if (row.isSet) {
                        row.masked.ifBlank { "Configured (redacted)" }
                    } else {
                        row.label.ifBlank { "Not set" }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
            }
            TextButton(onClick = onEdit, modifier = Modifier.heightIn(min = 44.dp)) {
                Text(if (row.isSet) "Rotate" else "Set")
            }
            if (row.isSet) {
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(44.dp),
                ) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete ${row.key}", tint = cs.error)
                }
            }
        }
    }
}

internal fun resolveNestedJson(root: JsonObject, dotPath: String): JsonElement? {
    val parts = dotPath.split('.').filter { it.isNotBlank() }
    if (parts.isEmpty()) return null
    var cur: JsonElement = root
    for (part in parts) {
        val obj = cur as? JsonObject ?: return null
        cur = obj[part] ?: return null
    }
    return cur
}

internal fun buildNestedConfigPatch(dotPath: String, value: JsonElement): JsonObject {
    val parts = dotPath.split('.').filter { it.isNotBlank() }
    if (parts.isEmpty()) return JsonObject(emptyMap())
    var acc: JsonElement = value
    for (part in parts.asReversed()) {
        acc = buildJsonObject { put(part, acc) }
    }
    return acc as JsonObject
}
