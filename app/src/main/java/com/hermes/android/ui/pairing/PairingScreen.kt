package com.hermes.android.ui.pairing

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FlashlightOff
import androidx.compose.material.icons.outlined.FlashlightOn
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.hermes.android.protocol.client.PairOutcome
import com.hermes.android.protocol.model.MobilePairResponse
import com.hermes.android.protocol.pairing.ParsedPairUri
import com.hermes.android.protocol.security.LanSecurityPolicy
import com.hermes.android.ui.controlplane.buildConnectionFixHint
import java.util.concurrent.Executors
import kotlinx.coroutines.launch

enum class PairingMode {
    SCAN_QR,
    MANUAL_ENTRY,
    PASSWORD_LOGIN,
}

enum class CleartextClassification {
    HTTPS_OR_EMPTY,
    PRIVATE_LAN_OR_TAILSCALE_HTTP,
    PUBLIC_HTTP_BLOCKED,
}

fun classifyPairingUrl(rawUrl: String): CleartextClassification {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty() || trimmed.startsWith("https://", ignoreCase = true)) {
        return CleartextClassification.HTTPS_OR_EMPTY
    }
    if (!trimmed.startsWith("http://", ignoreCase = true)) {
        return CleartextClassification.HTTPS_OR_EMPTY
    }
    val allowedWithOptIn = runCatching {
        LanSecurityPolicy.validateUrl(trimmed, allowInsecureLan = true, allowLoopbackCleartext = false)
    }.isSuccess
    return if (allowedWithOptIn) {
        CleartextClassification.PRIVATE_LAN_OR_TAILSCALE_HTTP
    } else {
        CleartextClassification.PUBLIC_HTTP_BLOCKED
    }
}

/**
 * Device Pairing Screen (`docs/DESIGN.md` §9):
 * - 2-segment `Scan QR` (`CameraX` + `zxing-cpp`, zero Play Services ML Kit) | `Manual Entry`.
 * - Enforces explicit per-connection `allowInsecureLan` opt-in for RFC1918/Tailscale `http://`
 *   and hard-blocks public `http://`.
 * - Shows SPKI SHA-256 certificate trust dialog before pairing pinned self-signed hosts.
 */
@Composable
fun PairingScreen(
    onPairHost: suspend (url: String, code: String, deviceName: String, spki: String?, allowLan: Boolean) -> PairOutcome,
    onDone: () -> Unit,
    onLoginWithPassword: (suspend (url: String, username: String, password: String, deviceName: String, allowLan: Boolean) -> PairOutcome)? = null,
    onLoginWithOidc: (suspend (url: String, providerHint: String?, allowLan: Boolean) -> PairOutcome)? = null,
    wearCompanion: com.hermes.android.wear.WearCompanionUiState = com.hermes.android.wear.WearCompanionUiState(),
    onRefreshWatches: () -> Unit = {},
    onSendWatchHandoff: ((nodeId: String, watchName: String, optionalPairCode: String?) -> Unit)? = null,
    initialMode: PairingMode = PairingMode.MANUAL_ENTRY,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()

    var mode by remember { mutableStateOf(initialMode) }
    var hostUrl by remember { mutableStateOf("") }
    var pairCode by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var deviceName by remember { mutableStateOf(Build.MODEL?.takeIf { it.isNotBlank() } ?: "Android Device") }
    var allowInsecureLan by remember { mutableStateOf(false) }
    var spkiPin by remember { mutableStateOf<String?>(null) }

    var pendingSpkiTrust by remember { mutableStateOf<ParsedPairUri?>(null) }
    var pairingInFlight by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var infoMessage by remember { mutableStateOf<String?>(null) }
    var qrResetToken by remember { mutableIntStateOf(0) }
    var pairedSuccess by remember { mutableStateOf<MobilePairResponse?>(null) }

    val lifecycleOwner = LocalLifecycleOwner.current
    var cameraGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                cameraGranted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.CAMERA,
                ) == PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        cameraGranted = granted
    }

    fun formatFailureMessage(url: String, rawMessage: String): String {
        val trimmed = rawMessage.trim().ifBlank { "Unable to reach host." }
        val hint = buildConnectionFixHint("server", url, trimmed)
        return if (hint.isNotBlank() && !trimmed.contains(hint, ignoreCase = true)) {
            "$trimmed\n$hint"
        } else {
            trimmed
        }
    }

    fun executePair(
        url: String,
        code: String,
        devName: String,
        spki: String?,
        insecureLan: Boolean,
    ) {
        if (pairingInFlight) return
        pairingInFlight = true
        errorMessage = null
        infoMessage = null
        scope.launch {
            val outcome = onPairHost(url, code, devName, spki, insecureLan)
            pairingInFlight = false
            when (outcome) {
                is PairOutcome.Success -> pairedSuccess = outcome.response
                is PairOutcome.InvalidOrExpiredCode -> {
                    errorMessage = "Invalid or expired pair code."
                    qrResetToken++
                }
                is PairOutcome.RateLimited -> {
                    errorMessage = "Too many pairing attempts. Retry in ${outcome.retryAfterSeconds}s."
                    qrResetToken++
                }
                is PairOutcome.Failure -> {
                    errorMessage = formatFailureMessage(url, outcome.message)
                    qrResetToken++
                }
            }
        }
    }

    fun executePasswordLogin(
        url: String,
        user: String,
        pass: String,
        devName: String,
        insecureLan: Boolean,
    ) {
        val handler = onLoginWithPassword ?: return
        if (pairingInFlight) return
        pairingInFlight = true
        errorMessage = null
        infoMessage = null
        scope.launch {
            val outcome = handler(url, user, pass, devName, insecureLan)
            pairingInFlight = false
            when (outcome) {
                is PairOutcome.Success -> {
                    password = ""
                    pairedSuccess = outcome.response
                }
                is PairOutcome.InvalidOrExpiredCode -> errorMessage = "Invalid username or password."
                is PairOutcome.RateLimited -> errorMessage =
                    "Too many login attempts. Retry in ${outcome.retryAfterSeconds}s."
                is PairOutcome.Failure -> errorMessage = formatFailureMessage(url, outcome.message)
            }
        }
    }

    // Self-Signed SPKI Certificate Pinning Dialog
    pendingSpkiTrust?.let { parsed ->
        val formattedPin = parsed.spkiSha256.orEmpty().chunked(4).joinToString(" ")
        AlertDialog(
            onDismissRequest = {
                pendingSpkiTrust = null
                qrResetToken++
            },
            title = { Text("Trust Self-Signed Certificate?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Host: ${parsed.primaryUrl}", style = MaterialTheme.typography.bodySmall)
                    Text("SHA-256 SPKI Fingerprint:", style = MaterialTheme.typography.labelSmall)
                    Text(formattedPin, style = MaterialTheme.typography.bodySmall, color = cs.primary)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingSpkiTrust = null
                        val isHttp = parsed.primaryUrl.startsWith("http://", ignoreCase = true)
                        executePair(
                            url = parsed.primaryUrl,
                            code = parsed.pairCode,
                            devName = deviceName,
                            spki = parsed.spkiSha256,
                            insecureLan = isHttp && classifyPairingUrl(parsed.primaryUrl) == CleartextClassification.PRIVATE_LAN_OR_TAILSCALE_HTTP,
                        )
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Trust Certificate")
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = {
                        pendingSpkiTrust = null
                        qrResetToken++
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Cancel")
                }
            },
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
            .testTag("pairing_screen"),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Connect to Hermes Host", style = MaterialTheme.typography.headlineSmall, color = cs.onBackground)
        Text(
            text = "Scan a QR code, enter a pair code, or sign in with your dashboard username and password.",
            style = MaterialTheme.typography.bodyMedium,
            color = cs.onSurfaceVariant,
        )

        // Paired Confirmation Card
        pairedSuccess?.let { response ->
            Surface(
                color = cs.surfaceContainerHigh,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, cs.primary),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("pairing_success_card"),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("Paired with ${response.serverName}", style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
                    Text(
                        text = "Scope: ${if (response.profileScope == "host") "All profiles" else response.profileScope}",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        response.endpoints.forEach { ep ->
                            Surface(
                                color = cs.primaryContainer,
                                shape = MaterialTheme.shapes.extraSmall,
                            ) {
                                Text(
                                    text = ep.kind.raw.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cs.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                    if (wearCompanion.isSupported && onSendWatchHandoff != null) {
                        SendToWatchCardSection(
                            serverName = response.serverName,
                            wearCompanion = wearCompanion,
                            onRefreshWatches = onRefreshWatches,
                            onSendWatchHandoff = onSendWatchHandoff,
                        )
                    }
                    Button(
                        onClick = onDone,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                    ) {
                        Text("Open Chat")
                    }
                }
            }
            return
        }

        // Mode Switcher (48dp height, 3-segment: Scan QR | Pair Code | Login)
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            SegmentedButton(
                selected = mode == PairingMode.SCAN_QR,
                onClick = {
                    mode = PairingMode.SCAN_QR
                    errorMessage = null
                    infoMessage = null
                    if (!cameraGranted) {
                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                    }
                },
                shape = SegmentedButtonDefaults.itemShape(0, 3),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("pairing_tab_qr"),
            ) {
                Text("Scan QR", maxLines = 1)
            }
            SegmentedButton(
                selected = mode == PairingMode.MANUAL_ENTRY,
                onClick = {
                    mode = PairingMode.MANUAL_ENTRY
                    errorMessage = null
                },
                shape = SegmentedButtonDefaults.itemShape(1, 3),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("pairing_tab_manual"),
            ) {
                Text("Pair Code", maxLines = 1)
            }
            SegmentedButton(
                selected = mode == PairingMode.PASSWORD_LOGIN,
                onClick = {
                    mode = PairingMode.PASSWORD_LOGIN
                    errorMessage = null
                },
                shape = SegmentedButtonDefaults.itemShape(2, 3),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("pairing_tab_login"),
            ) {
                Text("Login", maxLines = 1)
            }
        }

        if (mode == PairingMode.SCAN_QR) {
            val pairView = androidx.compose.ui.platform.LocalView.current
            val pairHapticsEnabled = com.hermes.android.ui.components.LocalDiaktorHapticsEnabled.current
            if (cameraGranted) {
                QrScannerViewfinder(
                    resetToken = qrResetToken,
                    onPairUriDecoded = { parsed ->
                        com.hermes.android.ui.components.DiaktorHaptics.confirm(pairView, pairHapticsEnabled)
                        hostUrl = parsed.primaryUrl
                        pairCode = parsed.pairCode
                        spkiPin = parsed.spkiSha256
                        if (!parsed.spkiSha256.isNullOrBlank()) {
                            pendingSpkiTrust = parsed
                        } else {
                            val urlClass = classifyPairingUrl(parsed.primaryUrl)
                            if (urlClass == CleartextClassification.HTTPS_OR_EMPTY) {
                                executePair(parsed.primaryUrl, parsed.pairCode, deviceName, null, false)
                            } else {
                                // Switch to manual so user explicitly confirms LAN cleartext opt-in.
                                infoMessage = if (urlClass == CleartextClassification.PRIVATE_LAN_OR_TAILSCALE_HTTP) {
                                    "This QR code uses unencrypted HTTP on your local/Tailscale network. Check the box below to confirm and pair."
                                } else {
                                    "Plain HTTP is blocked for public hosts. Update the URL to https:// to pair."
                                }
                                mode = PairingMode.MANUAL_ENTRY
                            }
                        }
                    },
                    onInvalidQr = { msg ->
                        com.hermes.android.ui.components.DiaktorHaptics.reject(pairView, pairHapticsEnabled)
                        errorMessage = msg
                        qrResetToken++
                    },
                    onSwitchToManual = { mode = PairingMode.MANUAL_ENTRY },
                )
            } else {
                Surface(
                    color = cs.surfaceContainer,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, cs.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("Camera permission is needed to scan a pairing QR code.", style = MaterialTheme.typography.bodyMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    val intent = Intent(
                                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        Uri.fromParts("package", context.packageName, null),
                                    )
                                    runCatching { context.startActivity(intent) }
                                },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text("Open App Settings")
                            }
                            OutlinedButton(
                                onClick = { mode = PairingMode.MANUAL_ENTRY },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text("Enter Code Manually")
                            }
                        }
                    }
                }
            }
            if (pairingInFlight) {
                Surface(
                    color = cs.surfaceContainerHigh,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, cs.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                        Text(
                            text = "Pairing with host…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurface,
                        )
                    }
                }
            }
            errorMessage?.let { err ->
                Surface(
                    color = cs.errorContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onErrorContainer,
                        modifier = Modifier
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                            .testTag("pairing_error_text"),
                    )
                }
            }
        } else {
            val isPasswordMode = mode == PairingMode.PASSWORD_LOGIN
            val urlClass = classifyPairingUrl(hostUrl)
            val credentialsReady = if (isPasswordMode) {
                username.isNotBlank() && password.isNotBlank() && onLoginWithPassword != null
            } else {
                pairCode.isNotBlank()
            }
            val canSubmit = hostUrl.isNotBlank() &&
                credentialsReady &&
                !pairingInFlight &&
                when (urlClass) {
                    CleartextClassification.HTTPS_OR_EMPTY -> true
                    CleartextClassification.PRIVATE_LAN_OR_TAILSCALE_HTTP -> allowInsecureLan
                    CleartextClassification.PUBLIC_HTTP_BLOCKED -> false
                }
            val submitForm: () -> Unit = {
                if (canSubmit) {
                    val insecureLan = urlClass == CleartextClassification.PRIVATE_LAN_OR_TAILSCALE_HTTP && allowInsecureLan
                    if (isPasswordMode) {
                        executePasswordLogin(
                            url = hostUrl,
                            user = username,
                            pass = password,
                            devName = deviceName,
                            insecureLan = insecureLan,
                        )
                    } else {
                        executePair(
                            url = hostUrl,
                            code = pairCode,
                            devName = deviceName,
                            spki = spkiPin,
                            insecureLan = insecureLan,
                        )
                    }
                }
            }

            infoMessage?.let { info ->
                Surface(
                    color = cs.secondaryContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = info,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    )
                }
            }

            OutlinedTextField(
                value = hostUrl,
                onValueChange = {
                    hostUrl = it
                    errorMessage = null
                },
                label = { Text("Host URL") },
                placeholder = { Text("https://node.tailnet.ts.net") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Next,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("pairing_host_url_input"),
            )

            // Cleartext Guardrail (`docs/DESIGN.md` §9)
            when (urlClass) {
                CleartextClassification.PUBLIC_HTTP_BLOCKED -> {
                    Text(
                        text = "Plain HTTP is blocked for public hosts. Use https:// or Tailscale Serve.",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.error,
                        modifier = Modifier.testTag("pairing_public_http_error"),
                    )
                }
                CleartextClassification.PRIVATE_LAN_OR_TAILSCALE_HTTP -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(MaterialTheme.shapes.small)
                            .clickable { allowInsecureLan = !allowInsecureLan }
                            .testTag("pairing_allow_lan_row"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = allowInsecureLan,
                            onCheckedChange = { allowInsecureLan = it },
                            modifier = Modifier.testTag("pairing_allow_lan_checkbox"),
                        )
                        Text(
                            text = "Allow unencrypted HTTP on this local/Tailscale address only",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurface,
                        )
                    }
                }
                CleartextClassification.HTTPS_OR_EMPTY -> Unit
            }

            if (isPasswordMode) {
                OutlinedTextField(
                    value = username,
                    onValueChange = {
                        username = it
                        errorMessage = null
                    },
                    label = { Text("Dashboard Username") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Next,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pairing_username_input"),
                )

                OutlinedTextField(
                    value = password,
                    onValueChange = {
                        password = it
                        errorMessage = null
                    },
                    label = { Text("Dashboard Password") },
                    singleLine = true,
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { submitForm() }),
                    trailingIcon = {
                        IconButton(
                            onClick = { passwordVisible = !passwordVisible },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("pairing_password_visibility_toggle"),
                        ) {
                            Icon(
                                imageVector = if (passwordVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                contentDescription = if (passwordVisible) "Hide password" else "Show password",
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pairing_password_input"),
                )
            } else {
                OutlinedTextField(
                    value = pairCode,
                    onValueChange = {
                        pairCode = it.uppercase()
                        errorMessage = null
                    },
                    label = { Text("Pair Code") },
                    placeholder = { Text("ABCD-EFGH") },
                    textStyle = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = com.hermes.android.ui.theme.HermesMono,
                        letterSpacing = androidx.compose.ui.unit.TextUnit(1.2f, androidx.compose.ui.unit.TextUnitType.Sp),
                    ),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        autoCorrectEnabled = false,
                        capitalization = KeyboardCapitalization.Characters,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { submitForm() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pairing_code_input"),
                )
            }

            OutlinedTextField(
                value = deviceName,
                onValueChange = { deviceName = it },
                label = { Text("Device Name") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submitForm() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("pairing_device_name_input"),
            )

            errorMessage?.let { err ->
                Surface(
                    color = cs.errorContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onErrorContainer,
                        modifier = Modifier
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                            .testTag("pairing_error_text"),
                    )
                }
            }

            Button(
                onClick = submitForm,
                enabled = canSubmit,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("pairing_submit_button"),
            ) {
                if (pairingInFlight) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                } else {
                    Text(if (isPasswordMode) "Sign In" else "Pair Device")
                }
            }

            // Priority 9: Custom Tabs OIDC PKCE ("Sign in via Browser / Nous") & Hermes Cloud preset
            if (onLoginWithOidc != null) {
                var activeOidcJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
                val oidcAllowed = hostUrl.isNotBlank() &&
                    urlClass != CleartextClassification.PUBLIC_HTTP_BLOCKED &&
                    (urlClass != CleartextClassification.PRIVATE_LAN_OR_TAILSCALE_HTTP || allowInsecureLan)
                if (activeOidcJob?.isActive == true) {
                    OutlinedButton(
                        onClick = {
                            activeOidcJob?.cancel()
                            activeOidcJob = null
                            pairingInFlight = false
                            infoMessage = null
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("pairing_oidc_cancel_button"),
                    ) {
                        Text("Cancel Browser Sign-In")
                    }
                } else {
                    OutlinedButton(
                        onClick = {
                            if (pairingInFlight) return@OutlinedButton
                            pairingInFlight = true
                            errorMessage = null
                            infoMessage = "Opening browser for secure PKCE sign-in…"
                            activeOidcJob = scope.launch {
                                try {
                                    val outcome = onLoginWithOidc(
                                        hostUrl.trim(),
                                        null,
                                        allowInsecureLan,
                                    )
                                    when (outcome) {
                                        is PairOutcome.Success -> pairedSuccess = outcome.response
                                        is PairOutcome.InvalidOrExpiredCode -> errorMessage = "Browser sign-in was rejected."
                                        is PairOutcome.RateLimited -> errorMessage = "Too many attempts. Retry in ${outcome.retryAfterSeconds}s."
                                        is PairOutcome.Failure -> errorMessage = formatFailureMessage(hostUrl, outcome.message)
                                    }
                                } finally {
                                    pairingInFlight = false
                                    infoMessage = null
                                    activeOidcJob = null
                                }
                            }
                        },
                        enabled = !pairingInFlight && oidcAllowed,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("pairing_oidc_browser_button"),
                    ) {
                        Text("Sign in via Browser (SSO / Nous)")
                    }
                }

                com.hermes.android.security.OidcLoopbackAuth.HERMES_CLOUD_PRESETS.forEach { preset ->
                    TextButton(
                        onClick = {
                            hostUrl = preset.url
                            mode = PairingMode.PASSWORD_LOGIN
                            errorMessage = null
                            infoMessage = preset.description
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("pairing_cloud_preset_${preset.id}"),
                    ) {
                        Text("Use ${preset.label}")
                    }
                }
            }
        }
    }
}

@Composable
private fun QrScannerViewfinder(
    resetToken: Int,
    onPairUriDecoded: (ParsedPairUri) -> Unit,
    onInvalidQr: (String) -> Unit,
    onSwitchToManual: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val cs = MaterialTheme.colorScheme

    var torchEnabled by remember { mutableStateOf(false) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val latestOnDecoded = androidx.compose.runtime.rememberUpdatedState(onPairUriDecoded)
    val latestOnInvalid = androidx.compose.runtime.rememberUpdatedState(onInvalidQr)
    val analyzer = remember {
        HermesQrAnalyzer(
            onPairUriDecoded = { latestOnDecoded.value(it) },
            onInvalidQr = { latestOnInvalid.value(it) },
        )
    }

    LaunchedEffect(resetToken) {
        if (resetToken > 0) {
            analyzer.resetDebounce()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            analysisExecutor.shutdown()
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = 280.dp)
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(MaterialTheme.shapes.large)
                .background(cs.surfaceContainerLowest)
                .border(2.dp, cs.primary, MaterialTheme.shapes.large),
        ) {
            AndroidView(
                factory = { ctx ->
                    val previewView = PreviewView(ctx)
                    val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                    cameraProviderFuture.addListener(
                        {
                            runCatching {
                                val provider = cameraProviderFuture.get()
                                val preview = Preview.Builder().build().also {
                                    it.surfaceProvider = previewView.surfaceProvider
                                }
                                val analysis = ImageAnalysis.Builder()
                                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                    .build()
                                    .also { it.setAnalyzer(analysisExecutor, analyzer) }

                                provider.unbindAll()
                                boundCamera = provider.bindToLifecycle(
                                    lifecycleOwner,
                                    CameraSelector.DEFAULT_BACK_CAMERA,
                                    preview,
                                    analysis,
                                )
                            }
                        },
                        ContextCompat.getMainExecutor(ctx),
                    )
                    previewView
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
        Text(
            text = "Point your camera at the Hermes pairing QR code",
            style = MaterialTheme.typography.labelMedium,
            color = cs.onSurfaceVariant,
        )

        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = {
                    val next = !torchEnabled
                    torchEnabled = next
                    boundCamera?.cameraControl?.enableTorch(next)
                },
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Icon(
                    imageVector = if (torchEnabled) Icons.Outlined.FlashlightOn else Icons.Outlined.FlashlightOff,
                    contentDescription = if (torchEnabled) "Turn off torch" else "Turn on torch",
                )
            }
            TextButton(
                onClick = onSwitchToManual,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("Switch to Manual Code")
            }
        }
    }
}
