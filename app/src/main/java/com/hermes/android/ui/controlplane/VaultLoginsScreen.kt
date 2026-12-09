package com.hermes.android.ui.controlplane

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hermes.android.protocol.model.LoginIdentifier
import com.hermes.android.protocol.model.VaultLogin
import com.hermes.android.protocol.model.VaultOrigin
import com.hermes.android.ui.state.VaultUiState

/**
 * Saved Logins management screen backed by the Hermes gateway vault (`vault.list` / `vault.add` / `vault.remove`).
 *
 * Security invariants:
 * - Secrets (password, TOTP key) live strictly in ephemeral composition memory while the Add Login
 *   sheet is open and are scrubbed on save, dismiss, or gateway/profile switch.
 * - Read-only entries from external password managers (`onepassword`, `bitwarden`, `browser`)
 *   display their backend badge without a Remove action.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaultLoginsScreen(
    serverId: String?,
    serverName: String,
    profileName: String,
    isOnline: Boolean,
    vaultState: VaultUiState,
    onRefresh: () -> Unit,
    onAddLogin: (
        site: String,
        label: String,
        identifierType: LoginIdentifier,
        identifier: String,
        password: String,
        otpSecret: String?,
        onSuccess: () -> Unit,
    ) -> Unit,
    onRemoveLogin: (VaultLogin) -> Unit,
    onClearError: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    var addSheetOpen by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<VaultLogin?>(null) }

    // Ephemeral Add-Login form state — intentionally NOT rememberSaveable so secrets never enter Bundle state.
    var siteInput by remember { mutableStateOf("") }
    var labelInput by remember { mutableStateOf("") }
    var identifierType by remember { mutableStateOf(LoginIdentifier.EMAIL) }
    var identifierInput by remember { mutableStateOf("") }
    var passwordInput by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var otpInput by remember { mutableStateOf("") }
    var otpVisible by remember { mutableStateOf(false) }
    var formValidationError by remember { mutableStateOf<String?>(null) }

    fun clearFormSecrets() {
        siteInput = ""
        labelInput = ""
        identifierType = LoginIdentifier.EMAIL
        identifierInput = ""
        passwordInput = ""
        passwordVisible = false
        otpInput = ""
        otpVisible = false
        formValidationError = null
    }

    // Clear secrets and refresh whenever the target gateway or profile changes.
    LaunchedEffect(serverId, profileName, isOnline) {
        clearFormSecrets()
        addSheetOpen = false
        pendingDelete = null
        if (isOnline && serverId != null) {
            onRefresh()
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("vault_back_button")) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Saved Logins",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "$serverName · $profileName",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(
                onClick = onRefresh,
                enabled = isOnline && !vaultState.isLoading,
                modifier = Modifier.testTag("vault_refresh_button"),
            ) {
                Icon(Icons.Outlined.Refresh, contentDescription = "Refresh saved logins")
            }
            IconButton(
                onClick = {
                    onClearError()
                    clearFormSecrets()
                    addSheetOpen = true
                },
                enabled = isOnline && !vaultState.isSaving,
                modifier = Modifier.testTag("vault_add_button"),
            ) {
                Icon(Icons.Outlined.Add, contentDescription = "Add login")
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("vault_logins_list"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!isOnline) {
                item(key = "vault_offline") {
                    Surface(
                        color = cs.surfaceContainer,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "Gateway offline",
                                style = MaterialTheme.typography.titleSmall,
                                color = cs.onSurface,
                            )
                            Text(
                                text = "Connect to $serverName to view or manage logins stored in this profile's vault.",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            vaultState.errorMessage?.let { err ->
                item(key = "vault_error") {
                    Surface(
                        color = cs.errorContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onErrorContainer,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            }

            vaultState.statusMessage?.let { status ->
                item(key = "vault_status") {
                    Surface(
                        color = cs.secondaryContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = status,
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSecondaryContainer,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            }

            if (vaultState.isLoading && vaultState.logins.isEmpty()) {
                item(key = "vault_loading") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 36.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                            Text(
                                text = "Loading saved logins…",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else if (isOnline && vaultState.logins.isEmpty()) {
                item(key = "vault_empty") {
                    Surface(
                        color = cs.surfaceContainer,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Key,
                                contentDescription = null,
                                tint = cs.primary,
                                modifier = Modifier.size(24.dp),
                            )
                            Text(
                                text = "No saved logins yet",
                                style = MaterialTheme.typography.titleSmall,
                                color = cs.onSurface,
                            )
                            Text(
                                text = "Add website logins to this profile's Hermes vault so your agent can sign in without asking for your password in chat. Passwords stay on the gateway and are never sent back to Diaktor.",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                            )
                            Button(
                                onClick = {
                                    onClearError()
                                    clearFormSecrets()
                                    addSheetOpen = true
                                },
                                modifier = Modifier.testTag("vault_empty_add_button"),
                            ) {
                                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.size(6.dp))
                                Text("Add login")
                            }
                        }
                    }
                }
            } else {
                items(
                    items = vaultState.logins,
                    key = { "${it.backend}:${it.id}" },
                ) { login ->
                    VaultLoginRow(
                        login = login,
                        isRemoving = vaultState.removingId == login.id,
                        onRequestRemove = { pendingDelete = login },
                    )
                }
            }

            item(key = "vault_footer_note") {
                Text(
                    text = "Passwords are write-only and encrypted on your Hermes gateway. Logins synced from an external password manager are read-only here.",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                )
            }
        }
    }

    if (addSheetOpen) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val normalizedOrigin = remember(siteInput) { VaultOrigin.origin(siteInput) }
        val defaultHostLabel = remember(normalizedOrigin) { normalizedOrigin?.let(VaultOrigin::host).orEmpty() }

        ModalBottomSheet(
            onDismissRequest = {
                if (!vaultState.isSaving) {
                    clearFormSecrets()
                    addSheetOpen = false
                }
            },
            sheetState = sheetState,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Outlined.Lock, contentDescription = null, tint = cs.primary)
                    Text(
                        text = "Add Saved Login",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = cs.onSurface,
                    )
                }
                Text(
                    text = "Saves directly to $serverName ($profileName). Credentials are never stored on this device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )

                OutlinedTextField(
                    value = siteInput,
                    onValueChange = {
                        siteInput = it
                        formValidationError = null
                    },
                    label = { Text("Website or origin") },
                    placeholder = { Text("example.com or https://app.example.com") },
                    supportingText = {
                        when {
                            siteInput.isBlank() -> Text("Host or URL; defaults to https://")
                            normalizedOrigin != null -> Text("Origin: $normalizedOrigin")
                            else -> Text("Enter a valid host or URL", color = cs.error)
                        }
                    },
                    isError = siteInput.isNotBlank() && normalizedOrigin == null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Next,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vault_site_input"),
                )

                OutlinedTextField(
                    value = labelInput,
                    onValueChange = { labelInput = it },
                    label = { Text("Name (optional)") },
                    placeholder = { Text(defaultHostLabel.ifBlank { "Site name" }) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vault_label_input"),
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Signs in with",
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.onSurfaceVariant,
                    )
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        LoginIdentifier.entries.forEachIndexed { idx, option ->
                            SegmentedButton(
                                selected = identifierType == option,
                                onClick = { identifierType = option },
                                shape = SegmentedButtonDefaults.itemShape(idx, LoginIdentifier.entries.size),
                                modifier = Modifier.heightIn(min = 44.dp),
                            ) {
                                Text(option.label, maxLines = 1)
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = identifierInput,
                    onValueChange = {
                        identifierInput = it
                        formValidationError = null
                    },
                    label = { Text(identifierType.label) },
                    placeholder = {
                        Text(
                            when (identifierType) {
                                LoginIdentifier.EMAIL -> "you@example.com"
                                LoginIdentifier.USERNAME -> "username"
                                LoginIdentifier.PHONE -> "+1 555 0100"
                            },
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = when (identifierType) {
                            LoginIdentifier.EMAIL -> KeyboardType.Email
                            LoginIdentifier.PHONE -> KeyboardType.Phone
                            LoginIdentifier.USERNAME -> KeyboardType.Text
                        },
                        imeAction = ImeAction.Next,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vault_identifier_input"),
                )

                OutlinedTextField(
                    value = passwordInput,
                    onValueChange = {
                        passwordInput = it
                        formValidationError = null
                    },
                    label = { Text("Password") },
                    singleLine = true,
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { passwordVisible = !passwordVisible }) {
                            Icon(
                                imageVector = if (passwordVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                contentDescription = if (passwordVisible) "Hide password" else "Show password",
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Next,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vault_password_input"),
                )

                OutlinedTextField(
                    value = otpInput,
                    onValueChange = { otpInput = it },
                    label = { Text("2FA / TOTP secret (optional)") },
                    placeholder = { Text("Base32 key or otpauth://totp/...") },
                    singleLine = true,
                    visualTransformation = if (otpVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { otpVisible = !otpVisible }) {
                            Icon(
                                imageVector = if (otpVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                contentDescription = if (otpVisible) "Hide 2FA secret" else "Show 2FA secret",
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vault_otp_input"),
                )

                (formValidationError ?: vaultState.errorMessage)?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.error,
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            clearFormSecrets()
                            addSheetOpen = false
                        },
                        enabled = !vaultState.isSaving,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Cancel")
                    }
                    Button(
                        onClick = {
                            val origin = VaultOrigin.origin(siteInput)
                            val account = identifierInput.trim()
                            when {
                                origin == null -> formValidationError = "Enter a valid website address."
                                account.isEmpty() -> formValidationError = "Enter an account ${identifierType.label.lowercase()}."
                                passwordInput.isEmpty() -> formValidationError = "Enter a password."
                                else -> {
                                    val resolvedLabel = VaultOrigin.singleLineLabel(labelInput)
                                        .ifBlank { VaultOrigin.host(origin) }
                                    val otp = otpInput.trim().takeIf { it.isNotEmpty() }
                                    onAddLogin(
                                        origin,
                                        resolvedLabel,
                                        identifierType,
                                        account,
                                        passwordInput,
                                        otp,
                                    ) {
                                        clearFormSecrets()
                                        addSheetOpen = false
                                    }
                                }
                            }
                        },
                        enabled = !vaultState.isSaving,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("vault_save_button"),
                    ) {
                        if (vaultState.isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = cs.onPrimary,
                            )
                        } else {
                            Text("Save login")
                        }
                    }
                }
            }
        }
    }

    pendingDelete?.let { login ->
        val cleanName = VaultOrigin.singleLineLabel(login.label)
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Remove saved login?") },
            text = {
                Text("Remove \"$cleanName\" from this profile's gateway vault? This cannot be undone.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDelete = null
                        onRemoveLogin(login)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = cs.error,
                        contentColor = cs.onError,
                    ),
                ) {
                    Text("Remove")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun VaultLoginRow(
    login: VaultLogin,
    isRemoving: Boolean,
    onRequestRemove: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val siteText = remember(login.origin) { login.origin?.let(VaultOrigin::site) }
    val detailLine = remember(siteText, login.identifier) {
        listOfNotNull(siteText, login.identifier).joinToString(" · ")
    }
    Surface(
        color = cs.surfaceContainer,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("vault_login_row_${login.id}"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = if (login.removable) 6.dp else 14.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = VaultOrigin.singleLineLabel(login.label),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (login.hasOtp) {
                        Surface(
                            color = cs.primaryContainer,
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Text(
                                text = "2FA",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = com.hermes.android.ui.theme.HermesMono,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = cs.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                            )
                        }
                    }
                    if (!login.removable) {
                        Surface(
                            color = cs.surfaceContainerHighest,
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Text(
                                text = login.backend,
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
                if (detailLine.isNotEmpty()) {
                    Text(
                        text = detailLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (login.removable) {
                if (isRemoving) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .padding(12.dp)
                            .size(18.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    IconButton(
                        onClick = onRequestRemove,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("vault_remove_${login.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Delete,
                            contentDescription = "Remove ${VaultOrigin.singleLineLabel(login.label)}",
                            tint = cs.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
