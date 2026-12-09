package com.hermes.android.ui.controlplane

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.hermes.android.ui.theme.CustomColorRole
import com.hermes.android.ui.theme.CustomTheme
import com.hermes.android.ui.theme.CustomThemeContrastEngine
import com.hermes.android.ui.theme.CustomThemePalette
import com.hermes.android.ui.theme.HermesMono
import java.util.Locale
import java.util.UUID

@Composable
fun CustomThemesSection(
    customThemes: List<CustomTheme>,
    activeSkinName: String?,
    onSelectSkin: (String) -> Unit,
    onSaveCustomTheme: (CustomTheme) -> Unit,
    onDeleteCustomTheme: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    var editingTheme by remember { mutableStateOf<CustomTheme?>(null) }

    Surface(
        color = cs.surfaceContainer,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .testTag("settings_custom_themes_section"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "MY THEMES",
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant,
                )
                OutlinedButton(
                    onClick = {
                        editingTheme = CustomTheme(
                            id = "custom:${UUID.randomUUID().toString().take(8)}",
                            name = "My Theme ${customThemes.size + 1}",
                            palette = CustomThemePalette.CALM_DARK,
                        )
                    },
                    modifier = Modifier.testTag("settings_custom_theme_new_button"),
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text("New theme", modifier = Modifier.padding(start = 6.dp))
                }
            }
            if (customThemes.isEmpty()) {
                Text(
                    text = "Create a custom theme with live contrast checking and one-tap WCAG AA remediation.",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (theme in customThemes) {
                        val selected = activeSkinName == theme.id
                        val bg = CustomThemeContrastEngine.parseHexColor(theme.palette.background) ?: cs.background
                        val accent = CustomThemeContrastEngine.parseHexColor(theme.palette.accent) ?: cs.primary
                        val text = CustomThemeContrastEngine.parseHexColor(theme.palette.text) ?: cs.onBackground
                        Surface(
                            color = if (selected) cs.primaryContainer.copy(alpha = 0.35f) else cs.surfaceContainerLow,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, if (selected) cs.primary else cs.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onSelectSkin(theme.id) }
                                .testTag("custom_theme_row_${theme.id}"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(bg)
                                        .border(1.5.dp, accent, CircleShape),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "Aa",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = text,
                                    )
                                }
                                Text(
                                    text = theme.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = cs.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = { editingTheme = theme },
                                    modifier = Modifier.testTag("custom_theme_edit_${theme.id}"),
                                ) {
                                    Icon(Icons.Outlined.Edit, contentDescription = "Edit ${theme.name}", tint = cs.onSurfaceVariant)
                                }
                                IconButton(
                                    onClick = { onDeleteCustomTheme(theme.id) },
                                    modifier = Modifier.testTag("custom_theme_delete_${theme.id}"),
                                ) {
                                    Icon(Icons.Outlined.Delete, contentDescription = "Delete ${theme.name}", tint = cs.error)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    editingTheme?.let { draftTheme ->
        CustomThemeEditorDialog(
            initialTheme = draftTheme,
            onDismiss = { editingTheme = null },
            onSave = { saved ->
                onSaveCustomTheme(saved)
                editingTheme = null
            },
        )
    }
}

@Composable
fun CustomThemeEditorDialog(
    initialTheme: CustomTheme,
    onDismiss: () -> Unit,
    onSave: (CustomTheme) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var name by remember(initialTheme.id) { mutableStateOf(initialTheme.name) }
    var palette by remember(initialTheme.id) { mutableStateOf(initialTheme.palette) }
    var holdingCompare by remember { mutableStateOf(false) }

    val worst = remember(palette) { CustomThemeContrastEngine.worstPair(palette) }
    val failing = remember(palette) { CustomThemeContrastEngine.failingPairs(palette) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            color = cs.background,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, cs.outlineVariant),
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp)
                .testTag("custom_theme_editor_dialog"),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(cs.surfaceContainer)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Custom Theme Editor",
                        style = MaterialTheme.typography.titleMedium,
                        color = cs.onSurface,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onDismiss) { Text("Cancel") }
                        Button(
                            onClick = {
                                val cleanName = name.trim().ifBlank { "Custom Theme" }
                                onSave(initialTheme.copy(name = cleanName, palette = palette))
                            },
                            modifier = Modifier.testTag("custom_theme_save_button"),
                        ) { Text("Save") }
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Theme name") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("custom_theme_name_input"),
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = palette == CustomThemePalette.DEFAULT_DARK,
                            onClick = { palette = CustomThemePalette.DEFAULT_DARK },
                            label = { Text("Nous Dark") },
                        )
                        FilterChip(
                            selected = palette == CustomThemePalette.CALM_DARK,
                            onClick = { palette = CustomThemePalette.CALM_DARK },
                            label = { Text("Calm Dark") },
                        )
                    }

                    // Live preview card + Hold-to-Compare toggle
                    val previewBg = if (holdingCompare) cs.background else (CustomThemeContrastEngine.parseHexColor(palette.background) ?: cs.background)
                    val previewSurf = if (holdingCompare) cs.surfaceContainer else (CustomThemeContrastEngine.parseHexColor(palette.surface) ?: cs.surfaceContainer)
                    val previewText = if (holdingCompare) cs.onBackground else (CustomThemeContrastEngine.parseHexColor(palette.text) ?: cs.onBackground)
                    val previewSec = if (holdingCompare) cs.onSurfaceVariant else (CustomThemeContrastEngine.parseHexColor(palette.secondary) ?: cs.onSurfaceVariant)
                    val previewHead = if (holdingCompare) cs.onBackground else (CustomThemeContrastEngine.parseHexColor(palette.heading) ?: previewText)
                    val previewLink = if (holdingCompare) cs.primary else (CustomThemeContrastEngine.parseHexColor(palette.link) ?: cs.primary)
                    val previewCode = if (holdingCompare) cs.tertiary else (CustomThemeContrastEngine.parseHexColor(palette.inlineCode) ?: cs.tertiary)
                    val previewErr = if (holdingCompare) cs.error else (CustomThemeContrastEngine.parseHexColor(palette.error) ?: cs.error)

                    Surface(
                        color = previewBg,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("custom_theme_live_preview"),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = if (holdingCompare) "Active theme (comparing)" else "Live preview",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = previewHead,
                                )
                                Surface(
                                    color = previewSurf,
                                    shape = RoundedCornerShape(999.dp),
                                    border = BorderStroke(1.dp, previewSec.copy(alpha = 0.4f)),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .pointerInput(Unit) {
                                            detectTapGestures(
                                                onPress = {
                                                    holdingCompare = true
                                                    tryAwaitRelease()
                                                    holdingCompare = false
                                                },
                                            )
                                        }
                                        .testTag("custom_theme_compare_button"),
                                ) {
                                    Text(
                                        text = "Hold to compare",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = previewText,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    )
                                }
                            }
                            Surface(
                                color = previewSurf,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text("Body prose and secondary metadata.", style = MaterialTheme.typography.bodySmall, color = previewText)
                                    Text("Secondary caption", style = MaterialTheme.typography.labelSmall, color = previewSec)
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Text("Link text", style = MaterialTheme.typography.labelSmall, color = previewLink)
                                        Text("inline_code()", style = MaterialTheme.typography.labelSmall.copy(fontFamily = HermesMono), color = previewCode)
                                        Text("Error", style = MaterialTheme.typography.labelSmall, color = previewErr)
                                    }
                                }
                            }
                        }
                    }

                    // Live worst-pair contrast readout + Fix All button
                    Surface(
                        color = cs.surfaceContainer,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, if (failing.isNotEmpty()) cs.error else cs.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("custom_theme_contrast_readout"),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(
                                modifier = Modifier.weight(1f).padding(end = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = if (failing.isNotEmpty()) {
                                        "${failing.size} contrast checks below AA"
                                    } else {
                                        "Lowest contrast"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (failing.isNotEmpty()) cs.error else cs.onSurfaceVariant,
                                )
                                Text(
                                    text = worst?.let {
                                        String.format(
                                            Locale.US,
                                            "%.2f:1 · %s / %s · %s",
                                            it.ratio,
                                            it.fgRole.label,
                                            it.bgRole.label,
                                            it.level,
                                        )
                                    } ?: "Contrast unavailable",
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = HermesMono),
                                    color = cs.onSurface,
                                )
                            }
                            if (failing.isNotEmpty()) {
                                Button(
                                    onClick = { palette = CustomThemeContrastEngine.fixAll(palette) },
                                    modifier = Modifier.testTag("custom_theme_fix_all_button"),
                                ) {
                                    Text("Fix all")
                                }
                            }
                        }
                    }

                    // Semantic color role editors
                    for (role in CustomColorRole.entries) {
                        val hex = palette.hexFor(role)
                        val parsed = CustomThemeContrastEngine.parseHexColor(hex)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(parsed ?: Color.Transparent)
                                    .border(1.dp, cs.outline, CircleShape),
                            )
                            Text(
                                text = role.label,
                                style = MaterialTheme.typography.bodyMedium,
                                color = cs.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = hex,
                                onValueChange = { palette = palette.withRole(role, it) },
                                singleLine = true,
                                isError = parsed == null,
                                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = HermesMono),
                                modifier = Modifier
                                    .size(width = 128.dp, height = 52.dp)
                                    .testTag("custom_theme_role_${role.name}"),
                            )
                        }
                    }
                }
            }
        }
    }
}
