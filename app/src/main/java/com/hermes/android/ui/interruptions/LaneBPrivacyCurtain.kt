package com.hermes.android.ui.interruptions

import android.app.Activity
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hermes.android.data.repository.GatewaySessionCoordinator
import com.hermes.android.protocol.model.ServerRequestPayload
import com.hermes.android.ui.theme.LocalHermesColors
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Lane B Full-Screen Privacy Curtain (`docs/DESIGN.md` §7.2):
 * - Takes absolute Z-order priority over Chat, Workspace Hub, Voice Stage, and Lane A `CardStack`.
 * - Atomically applies `WindowManager.LayoutParams.FLAG_SECURE` on mount and clears it on teardown.
 * - Invokes [onCurtainLifecycle] (`enter` -> mute mic + `audioStreamEnd: true`; `exit` -> restore mic).
 * - Copies secret input into a mutable [CharArray] that is immediately overwritten with `\u0000`
 *   upon submit or cancel.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LaneBPrivacyCurtainOverlay(
    prompt: GatewaySessionCoordinator.VolatileLaneBPrompt,
    onCurtainLifecycle: (active: Boolean) -> Unit,
    onFlagSecureChanged: ((Boolean) -> Unit)? = null,
    onSubmitSecret: (requestId: String, secretChars: CharArray) -> Unit,
    onCancel: (requestId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val view = LocalView.current
    val appLockController = com.hermes.android.applock.LocalAppLockController.current
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current

    var secretValue by remember(prompt.requestId) { mutableStateOf("") }
    var identifierValue by remember(prompt.requestId) { mutableStateOf("") }
    var revealSecret by remember(prompt.requestId) { mutableStateOf(false) }

    DisposableEffect(prompt.requestId) {
        val window = (view.context as? Activity)?.window
        appLockController?.setExternalSecureWindow(true)
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onFlagSecureChanged?.invoke(true)
        onCurtainLifecycle(true)

        onDispose {
            secretValue = ""
            identifierValue = ""
            appLockController?.setExternalSecureWindow(false)
            if (appLockController?.session?.policy?.enabled != true) {
                window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
            onFlagSecureChanged?.invoke(false)
            onCurtainLifecycle(false)
        }
    }

    val payload = prompt.payload
    val titleText = when (payload) {
        is ServerRequestPayload.Sudo -> "Sudo Password Required"
        is ServerRequestPayload.Secret -> "Secret Value Required"
        is ServerRequestPayload.VaultUnlockPrompt -> "Unlock ${payload.displayName}"
        is ServerRequestPayload.VaultSaveLogin -> "Save Login for ${payload.site}"
        is ServerRequestPayload.VaultCode -> "Verification / 2FA Code"
        else -> "Protected Credential Required"
    }
    val subtitleText = when (payload) {
        is ServerRequestPayload.Sudo -> payload.command
        is ServerRequestPayload.Secret -> "${payload.envVar}: ${payload.prompt}"
        is ServerRequestPayload.VaultUnlockPrompt -> "Backend: ${payload.backend}"
        is ServerRequestPayload.VaultSaveLogin -> "Origin: ${payload.origin}"
        is ServerRequestPayload.VaultCode -> listOfNotNull(payload.site, payload.hint).joinToString(" · ")
        else -> "Input is masked and never persisted to disk."
    }

    val stageInk = Color(0xFFF2F4F8)
    val stageMuted = Color(0xFFA7B0BE)
    val stageAccent = Color(0xFF7AA2F7)
    val stageBorder = Color(0xFF2D3340)
    val stageWarnBorder = Color(0xFFE0AF68)
    var subtitleExpanded by remember(prompt.requestId) { mutableStateOf(false) }

    val darkFieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = stageInk,
        unfocusedTextColor = stageInk,
        cursorColor = stageAccent,
        focusedBorderColor = stageAccent,
        unfocusedBorderColor = stageBorder,
        focusedLabelColor = stageAccent,
        unfocusedLabelColor = stageMuted,
        focusedTrailingIconColor = stageInk,
        unfocusedTrailingIconColor = stageMuted,
        focusedContainerColor = Color(0xFF0E1118),
        unfocusedContainerColor = Color(0xFF0E1118),
    )

    BackHandler {
        secretValue = ""
        identifierValue = ""
        onCancel(prompt.requestId)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(hermesColors.privacyCurtainScrim)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(16.dp)
            .testTag("lane_b_privacy_curtain"),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            color = Color(0xFF141820),
            shape = MaterialTheme.shapes.large,
            border = BorderStroke(1.dp, stageWarnBorder),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Security Status Banner
                Surface(
                    color = Color(0xFF2B2214),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("privacy_curtain_status_banner"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = null,
                            tint = stageWarnBorder,
                        )
                        Text(
                            text = "Privacy Curtain · Mic Muted · Screen Capture Blocked",
                            style = MaterialTheme.typography.labelSmall,
                            color = stageInk,
                        )
                    }
                }

                Text(
                    text = titleText,
                    style = MaterialTheme.typography.titleMedium,
                    color = stageInk,
                )

                if (subtitleText.isNotBlank()) {
                    Surface(
                        color = Color(0xFF0B0D12),
                        shape = MaterialTheme.shapes.small,
                        border = BorderStroke(1.dp, stageBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { subtitleExpanded = !subtitleExpanded },
                    ) {
                        Text(
                            text = subtitleText,
                            style = MaterialTheme.typography.bodySmall,
                            color = stageInk,
                            maxLines = if (subtitleExpanded) Int.MAX_VALUE else 4,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }

                if (payload is ServerRequestPayload.VaultSaveLogin) {
                    OutlinedTextField(
                        value = identifierValue,
                        onValueChange = { identifierValue = it },
                        singleLine = true,
                        label = { Text("Identifier / Username") },
                        colors = darkFieldColors,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("lane_b_identifier_input"),
                    )
                }

                OutlinedTextField(
                    value = secretValue,
                    onValueChange = { secretValue = it },
                    singleLine = true,
                    label = {
                        Text(
                            if (payload is ServerRequestPayload.VaultCode) "Verification Code" else "Secret / Password"
                        )
                    },
                    colors = darkFieldColors,
                    visualTransformation = if (revealSecret) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(
                        autoCorrectEnabled = false,
                        keyboardType = if (payload is ServerRequestPayload.VaultCode) {
                            KeyboardType.NumberPassword
                        } else {
                            KeyboardType.Password
                        },
                    ),
                    trailingIcon = {
                        IconButton(
                            onClick = { revealSecret = !revealSecret },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                imageVector = if (revealSecret) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                contentDescription = if (revealSecret) "Hide secret" else "Show secret",
                                tint = stageInk,
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("lane_b_secret_input"),
                )

                Spacer(Modifier.height(4.dp))

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            secretValue = ""
                            identifierValue = ""
                            onCancel(prompt.requestId)
                        },
                        border = BorderStroke(1.dp, stageBorder),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = stageInk),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("lane_b_cancel_button"),
                    ) {
                        Text("Skip / Cancel")
                    }

                    Button(
                        onClick = {
                            val rawPayload = if (payload is ServerRequestPayload.VaultSaveLogin) {
                                buildJsonObject {
                                    put("identifier", identifierValue)
                                    put("password", secretValue)
                                }.toString()
                            } else {
                                secretValue
                            }
                            val chars = rawPayload.toCharArray()
                            secretValue = ""
                            identifierValue = ""
                            onSubmitSecret(prompt.requestId, chars)
                        },
                        enabled = secretValue.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = stageAccent,
                            contentColor = Color(0xFF0B0D12),
                            disabledContainerColor = stageBorder,
                            disabledContentColor = stageMuted,
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("lane_b_submit_button"),
                    ) {
                        Text("Submit Securely")
                    }
                }
            }
        }
    }
}
