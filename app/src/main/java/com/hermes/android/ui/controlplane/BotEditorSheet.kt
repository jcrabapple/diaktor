package com.hermes.android.ui.controlplane

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hermes.android.ui.components.ExpressiveBottomSheet
import com.hermes.android.ui.state.BotEditorUiState
import java.io.ByteArrayOutputStream
import kotlin.math.min

/**
 * Center-crops and scales arbitrary image bytes into a 256×256 PNG data URL suitable for
 * `profiles.set_asset` (`asset = "avatar"`).
 */
object BotAvatarEncoder {
    fun encodeSquareAvatarDataUrl(rawBytes: ByteArray, sizePx: Int = 256): String? = runCatching {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, boundsOpts)
        var sample = 1
        val minDim = min(boundsOpts.outWidth, boundsOpts.outHeight)
        if (minDim > 0) {
            while (minDim / (sample * 2) >= sizePx * 2) {
                sample *= 2
            }
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        val rawDecoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts) ?: return null
        val orientation = runCatching {
            android.media.ExifInterface(java.io.ByteArrayInputStream(rawBytes))
                .getAttributeInt(
                    android.media.ExifInterface.TAG_ORIENTATION,
                    android.media.ExifInterface.ORIENTATION_NORMAL,
                )
        }.getOrDefault(android.media.ExifInterface.ORIENTATION_NORMAL)
        val matrix = android.graphics.Matrix().apply {
            when (orientation) {
                android.media.ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
                android.media.ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
                android.media.ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
                android.media.ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f, 1f)
                android.media.ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f, -1f)
            }
        }
        val decoded = if (!matrix.isIdentity) {
            val rotated = Bitmap.createBitmap(rawDecoded, 0, 0, rawDecoded.width, rawDecoded.height, matrix, true)
            if (rotated !== rawDecoded) rawDecoded.recycle()
            rotated
        } else {
            rawDecoded
        }
        val cropSide = min(decoded.width, decoded.height).coerceAtLeast(1)
        val x = ((decoded.width - cropSide) / 2).coerceAtLeast(0)
        val y = ((decoded.height - cropSide) / 2).coerceAtLeast(0)
        val square = Bitmap.createBitmap(decoded, x, y, cropSide, cropSide)
        val scaled = if (cropSide == sizePx) square else Bitmap.createScaledBitmap(square, sizePx, sizePx, true)
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.PNG, 92, out)
        if (scaled !== square) scaled.recycle()
        if (square !== decoded) square.recycle()
        decoded.recycle()
        "data:image/png;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }.getOrNull()

    fun decodeDataUrlBitmap(dataUrl: String?): Bitmap? {
        val raw = dataUrl?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val b64 = raw.substringAfter("base64,", missingDelimiterValue = raw)
        return runCatching {
            val bytes = Base64.decode(b64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }.getOrNull()
    }
}

/**
 * Full Bot / Profile CRUD, `SOUL.md`, default model/provider, clone, and 256px avatar editor sheet
 * (Priority 3 of the Peer-Client Parity Roadmap).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BotEditorBottomSheet(
    state: BotEditorUiState,
    existingProfileNames: List<String>,
    onDismiss: () -> Unit,
    onSave: (
        name: String,
        description: String,
        soulMarkdown: String,
        model: String,
        provider: String,
        cloneFrom: String?,
    ) -> Unit,
    onPickAvatar: () -> Unit,
    onRemoveAvatar: () -> Unit,
    onDeleteProfile: (String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var nameDraft by remember(state.isOpen, state.profileName, state.isCreateMode) { mutableStateOf(state.profileName) }
    var descDraft by remember(state.isOpen, state.description) { mutableStateOf(state.description) }
    var soulDraft by remember(state.isOpen, state.soulMarkdown) { mutableStateOf(state.soulMarkdown) }
    var modelDraft by remember(state.isOpen, state.model) { mutableStateOf(state.model) }
    var providerDraft by remember(state.isOpen, state.provider) { mutableStateOf(state.provider) }
    var cloneFromDraft by remember(state.isOpen, state.cloneFrom) { mutableStateOf(state.cloneFrom) }
    var confirmDelete by remember(state.isOpen, state.profileName) { mutableStateOf(false) }
    val inputsEnabled = !state.isLoading && !state.isSaving

    val avatarBitmap = remember(state.avatarDataUrl) {
        BotAvatarEncoder.decodeDataUrlBitmap(state.avatarDataUrl)
    }

    ExpressiveBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = cs.surfaceContainerLow,
        modifier = Modifier.testTag("bot_editor_sheet"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 620.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (state.isCreateMode) "Create Bot Profile" else "Edit Bot · ${state.profileName}",
                    style = MaterialTheme.typography.titleLarge,
                    color = cs.onSurface,
                )
                if (state.isLoading || state.isSaving) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                }
            }

            if (!state.error.isNullOrBlank()) {
                Surface(
                    color = cs.errorContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = state.error,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onErrorContainer,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }

            // 256px Square Avatar preview & actions (edit mode)
            if (!state.isCreateMode) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Surface(
                        color = cs.primaryContainer,
                        shape = CircleShape,
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier.size(64.dp),
                    ) {
                        if (avatarBitmap != null) {
                            Image(
                                bitmap = avatarBitmap.asImageBitmap(),
                                contentDescription = "Bot avatar",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(CircleShape),
                            )
                        } else {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Outlined.SmartToy,
                                    contentDescription = null,
                                    tint = cs.onPrimaryContainer,
                                    modifier = Modifier.size(28.dp),
                                )
                            }
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        OutlinedButton(
                            onClick = onPickAvatar,
                            modifier = Modifier
                                .heightIn(min = 44.dp)
                                .testTag("bot_editor_pick_avatar"),
                        ) {
                            Icon(Icons.Outlined.PhotoCamera, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(6.dp))
                            Text("Avatar")
                        }
                        if (!state.avatarDataUrl.isNullOrBlank()) {
                            TextButton(
                                onClick = onRemoveAvatar,
                                modifier = Modifier
                                    .heightIn(min = 44.dp)
                                    .testTag("bot_editor_remove_avatar"),
                            ) {
                                Text("Remove")
                            }
                        }
                    }
                }
            }

            if (state.isCreateMode) {
                OutlinedTextField(
                    value = nameDraft,
                    onValueChange = { nameDraft = it },
                    singleLine = true,
                    label = { Text("Bot name (slug)") },
                    placeholder = { Text("e.g. coder, research, ops") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("bot_editor_name_input"),
                )

                if (existingProfileNames.isNotEmpty()) {
                    Text(
                        text = "CLONE FROM (OPTIONAL)",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = cloneFromDraft == null,
                            onClick = { cloneFromDraft = null },
                            label = { Text("Fresh") },
                        )
                        existingProfileNames.forEach { existing ->
                            FilterChip(
                                selected = cloneFromDraft == existing,
                                onClick = {
                                    cloneFromDraft = existing
                                    // Avoid overwriting cloned bot's model/provider unless user explicitly fills them.
                                    if (modelDraft == state.model) modelDraft = ""
                                    if (providerDraft == state.provider) providerDraft = ""
                                },
                                label = { Text(existing) },
                                modifier = Modifier.testTag("bot_editor_clone_$existing"),
                            )
                        }
                    }
                }
            }

            OutlinedTextField(
                value = descDraft,
                onValueChange = { descDraft = it },
                enabled = inputsEnabled,
                singleLine = true,
                label = { Text("Description / Role") },
                placeholder = { Text("What this bot specializes in") },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("bot_editor_description_input"),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = modelDraft,
                    onValueChange = { modelDraft = it },
                    enabled = inputsEnabled,
                    singleLine = true,
                    label = { Text("Default model") },
                    placeholder = { Text("claude-sonnet-4-6") },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("bot_editor_model_input"),
                )
                OutlinedTextField(
                    value = providerDraft,
                    onValueChange = { providerDraft = it },
                    enabled = inputsEnabled,
                    singleLine = true,
                    label = { Text("Provider") },
                    placeholder = { Text("openrouter") },
                    modifier = Modifier
                        .weight(0.7f)
                        .testTag("bot_editor_provider_input"),
                )
            }

            OutlinedTextField(
                value = soulDraft,
                onValueChange = { soulDraft = it },
                enabled = inputsEnabled,
                minLines = 5,
                maxLines = 12,
                label = { Text("SOUL.md (persona & instructions)") },
                placeholder = { Text("# Persona\nWrite this bot's voice, boundaries, and defaults…") },
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = com.hermes.android.ui.theme.HermesMono),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("bot_editor_soul_input"),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!state.isCreateMode && !state.profileName.equals("default", ignoreCase = true)) {
                    TextButton(
                        onClick = { confirmDelete = true },
                        colors = ButtonDefaults.textButtonColors(contentColor = cs.error),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("bot_editor_delete_button"),
                    ) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(4.dp))
                        Text("Delete")
                    }
                } else {
                    Spacer(Modifier.height(1.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("Cancel")
                    }
                    Button(
                        onClick = {
                            onSave(
                                nameDraft.trim(),
                                descDraft.trim(),
                                soulDraft,
                                modelDraft.trim(),
                                providerDraft.trim(),
                                cloneFromDraft,
                            )
                        },
                        enabled = inputsEnabled && (!state.isCreateMode || nameDraft.trim().isNotEmpty()),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("bot_editor_save_button"),
                    ) {
                        Text(if (state.isCreateMode) "Create Bot" else "Save Changes")
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete bot '${state.profileName}'?") },
            text = {
                Text("This permanently deletes the profile directory, SOUL.md, and config on your Hermes host.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDelete = false
                        onDeleteProfile(state.profileName)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = cs.error, contentColor = cs.onError),
                    modifier = Modifier.testTag("bot_editor_confirm_delete"),
                ) {
                    Text("Delete Bot")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}
