package com.hermes.android.ui.controlplane

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hermes.android.ui.theme.LocalHermesColors
import java.net.URI
import java.util.Locale

enum class DiagnosticStepStatus {
    PENDING,
    CHECKING,
    PASSED,
    WARNING,
    FAILED,
    SKIPPED,
}

data class DiagnosticStep(
    val id: String,
    val title: String,
    val status: DiagnosticStepStatus = DiagnosticStepStatus.PENDING,
    val detail: String = "",
    val fixHint: String? = null,
)

data class ConnectionDiagnosticsState(
    val isRunning: Boolean = false,
    val targetUrl: String = "",
    val steps: List<DiagnosticStep> = defaultSteps(),
) {
    companion object {
        fun defaultSteps(): List<DiagnosticStep> = listOf(
            DiagnosticStep(id = "server", title = "1. Server reachable"),
            DiagnosticStep(id = "auth", title = "2. Sign-in & device token"),
            DiagnosticStep(id = "live", title = "3. Live gateway socket"),
        )
    }
}

/**
 * Produces plain-English, address-aware troubleshooting guidance for Server / Auth / Live failures
 * across localhost, Tailscale (`100.64-127.x.x` / `*.ts.net`), private LAN, HTTPS, and reverse proxies.
 */
fun buildConnectionFixHint(stageId: String, rawUrl: String, errorDetail: String): String {
    val lower = errorDetail.lowercase(Locale.US)
    val host = runCatching { URI(rawUrl.trim()).host.orEmpty().lowercase(Locale.US) }.getOrDefault("")
    val isLoopback = host == "localhost" || host == "127.0.0.1" || host == "::1"
    val isTailscale = host.endsWith(".ts.net") || isTailscaleIpv4(host)
    val isPrivateLan = host.startsWith("192.168.") || host.startsWith("10.") || isRfc1918ClassB(host)
    val isHttp = rawUrl.trim().startsWith("http://", ignoreCase = true)

    return when (stageId) {
        "server" -> when {
            isLoopback -> "localhost points to your phone itself. Enter your server's Tailscale address or LAN IP instead."
            lower.contains("cleartext") || lower.contains("insecure") || (isHttp && !isPrivateLan && !isTailscale) ->
                "Public hosts require https://. For private LAN or Tailscale http:// addresses, re-pair with LAN opt-in enabled."
            lower.contains("ssl") || lower.contains("cert") || lower.contains("handshake") || lower.contains("pin") ->
                "TLS certificate verification failed. If using a self-signed cert, re-pair so Diaktor pins the host's SPKI fingerprint."
            isPrivateLan && (
                lower.contains("eperm") ||
                lower.contains("operation not permitted") ||
                lower.contains("permission denied") ||
                lower.contains("local network")
            ) ->
                "Android 16+ may be blocking Local Network access for Diaktor. Enable Local Network permission in Android App Settings → Permissions."
            isTailscale ->
                "Make sure Tailscale is connected on both your phone and server, and that `hermes dashboard` is listening on your tailnet."
            isPrivateLan ->
                "Confirm your phone is on the same Wi-Fi network as your server, `hermes dashboard` is bound to 0.0.0.0 (not 127.0.0.1), and Android Local Network access is allowed."
            else ->
                "Verify the host URL is reachable from this phone and `hermes dashboard` is running."
        }
        "auth" -> when {
            lower.contains("4401") || lower.contains("401") || lower.contains("unauthorized") || lower.contains("token") || lower.contains("revoked") ->
                "Device authentication was rejected (401/4401). Re-pair with a fresh QR code or dashboard login."
            lower.contains("4403") || lower.contains("403") || lower.contains("forbidden") ->
                "Access was denied (403/4403). Check if a reverse proxy, Cloudflare Access policy, or paired profile scope is blocking `/api/` requests."
            else ->
                "Sign-in check failed. Re-pair this host from Pairing if the server credentials changed."
        }
        "live" -> when {
            lower.contains("4401") ->
                "WebSocket rejected with 4401 (invalid or expired device token). Re-pair this host from Pairing."
            lower.contains("4403") ->
                "WebSocket rejected with 4403 (forbidden origin, reverse proxy, or profile scope). Check your proxy headers and paired profile scope."
            lower.contains("404") ->
                "Your Hermes server is reachable but lacks the mobile gateway WebSocket route (`/api/ws`). Run `hermes update` on the host."
            lower.contains("upgrade") || lower.contains("101") || lower.contains("proxy") ->
                "HTTP works but WebSocket upgrade failed. Ensure your reverse proxy (Nginx/Caddy/Cloudflare) forwards `Upgrade` and `Connection: upgrade` headers for `/api/ws`."
            else ->
                "Tap Check or verify that a firewall/VPN isn't interrupting WebSocket connections."
        }
        else -> "Check server reachability and try again."
    }
}

private fun isTailscaleIpv4(host: String): Boolean {
    val parts = host.split('.')
    if (parts.size != 4) return false
    val a = parts[0].toIntOrNull() ?: return false
    val b = parts[1].toIntOrNull() ?: return false
    return a == 100 && b in 64..127
}

private fun isRfc1918ClassB(host: String): Boolean {
    val parts = host.split('.')
    if (parts.size != 4) return false
    val a = parts[0].toIntOrNull() ?: return false
    val b = parts[1].toIntOrNull() ?: return false
    return a == 172 && b in 16..31
}

/**
 * 3-Stage visual Connection Diagnostics stepper (`Server → Sign-in → Live`) with inline address-aware FixHints.
 */
@Composable
fun ConnectionDiagnosticsCard(
    diagnostics: ConnectionDiagnosticsState,
    onRunCheck: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current

    Surface(
        color = cs.surfaceContainer,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .testTag("connection_diagnostics_card"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "CONNECTION DIAGNOSTICS",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                    )
                    if (diagnostics.targetUrl.isNotBlank()) {
                        Text(
                            text = diagnostics.targetUrl,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = com.hermes.android.ui.theme.HermesMono),
                            color = cs.primary,
                            maxLines = 1,
                        )
                    }
                }
                Button(
                    onClick = onRunCheck,
                    enabled = !diagnostics.isRunning,
                    modifier = Modifier
                        .heightIn(min = 44.dp)
                        .testTag("run_connection_diagnostics_button"),
                ) {
                    Text(if (diagnostics.isRunning) "Checking…" else "Check")
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                diagnostics.steps.forEachIndexed { idx, step ->
                    val isLast = idx == diagnostics.steps.lastIndex
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.width(30.dp),
                        ) {
                            DiagnosticStatusDisc(step.status)
                            if (!isLast) {
                                Box(
                                    modifier = Modifier
                                        .width(2.dp)
                                        .height(if (step.fixHint != null) 46.dp else 20.dp)
                                        .background(cs.outlineVariant),
                                )
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(bottom = if (isLast) 0.dp else 10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = step.title,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = cs.onSurface,
                            )
                            if (step.detail.isNotBlank()) {
                                Text(
                                    text = step.detail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = when (step.status) {
                                        DiagnosticStepStatus.FAILED -> cs.error
                                        DiagnosticStepStatus.WARNING -> hermesColors.warn
                                        DiagnosticStepStatus.PASSED -> hermesColors.ok
                                        else -> cs.onSurfaceVariant
                                    },
                                )
                            }
                            if (!step.fixHint.isNullOrBlank()) {
                                Surface(
                                    color = cs.surfaceContainerLowest,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, cs.outlineVariant),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 2.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.Top,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Lightbulb,
                                            contentDescription = null,
                                            tint = hermesColors.warn,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Text(
                                            text = step.fixHint,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = cs.onSurfaceVariant,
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
}

@Composable
private fun DiagnosticStatusDisc(status: DiagnosticStepStatus) {
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current
    val bg = when (status) {
        DiagnosticStepStatus.PASSED -> hermesColors.ok.copy(alpha = 0.18f)
        DiagnosticStepStatus.WARNING -> hermesColors.warnContainer
        DiagnosticStepStatus.FAILED -> cs.errorContainer
        DiagnosticStepStatus.CHECKING -> cs.primaryContainer
        DiagnosticStepStatus.PENDING, DiagnosticStepStatus.SKIPPED -> cs.surfaceContainerHighest
    }
    Box(
        modifier = Modifier
            .size(26.dp)
            .clip(CircleShape)
            .background(bg),
        contentAlignment = Alignment.Center,
    ) {
        when (status) {
            DiagnosticStepStatus.CHECKING -> CircularProgressIndicator(
                strokeWidth = 2.dp,
                color = cs.primary,
                modifier = Modifier.size(14.dp),
            )
            DiagnosticStepStatus.PASSED -> Icon(
                imageVector = Icons.Outlined.Check,
                contentDescription = "Passed",
                tint = hermesColors.ok,
                modifier = Modifier.size(15.dp),
            )
            DiagnosticStepStatus.WARNING -> Icon(
                imageVector = Icons.Outlined.Lightbulb,
                contentDescription = "Warning",
                tint = hermesColors.warn,
                modifier = Modifier.size(14.dp),
            )
            DiagnosticStepStatus.FAILED -> Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = "Failed",
                tint = cs.onErrorContainer,
                modifier = Modifier.size(15.dp),
            )
            DiagnosticStepStatus.SKIPPED -> Icon(
                imageVector = Icons.Outlined.Remove,
                contentDescription = "Skipped",
                tint = cs.onSurfaceVariant,
                modifier = Modifier.size(14.dp),
            )
            DiagnosticStepStatus.PENDING -> Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(cs.outlineVariant),
            )
        }
    }
}
