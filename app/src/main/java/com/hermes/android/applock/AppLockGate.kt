package com.hermes.android.applock

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

val LocalAppLockController = staticCompositionLocalOf<AppLockController?> { null }

@Composable
fun AppLockHost(
    controller: AppLockController,
    onExit: () -> Unit,
    content: @Composable () -> Unit,
) {
    val session = controller.session
    SideEffect { controller.updateSecureWindow() }
    CompositionLocalProvider(LocalAppLockController provides controller) {
        AppLockGate(
            blocked = session.policy.blocked,
            retainContent = session.hasOpened,
            content = content,
        ) {
            BackHandler(onBack = onExit)
            val context = LocalContext.current
            val cs = MaterialTheme.colorScheme
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(cs.background)
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            ) {
                Surface(
                    color = cs.primaryContainer,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, cs.primary.copy(alpha = 0.4f)),
                    modifier = Modifier.size(72.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = null,
                            tint = cs.onPrimaryContainer,
                            modifier = Modifier.size(32.dp),
                        )
                    }
                }
                Text(
                    text = "Diaktor is locked",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = cs.onSurface,
                )
                Text(
                    text = "Use your device biometrics or screen lock to access your Hermes conversations.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                session.errorMessage?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.error,
                        textAlign = TextAlign.Center,
                    )
                }
                if (!session.deviceSecure) {
                    Text(
                        text = "No Android screen lock is configured on this device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.error,
                        textAlign = TextAlign.Center,
                    )
                    TextButton(
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
                            }
                        },
                    ) {
                        Text("Open Android Security Settings")
                    }
                }
                Button(
                    enabled = session.deviceSecure && session.pendingAuth == null && session.credentialRequest == null,
                    onClick = { controller.authenticate(AppLockAuthAction.UNLOCK) },
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = cs.primary,
                        contentColor = cs.onPrimary,
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("app_lock_unlock_button"),
                ) {
                    Text("Unlock Diaktor", modifier = Modifier.padding(horizontal = 16.dp))
                }
            }
        }
    }
}

/**
 * Cold starts never compose private content while [blocked] and ![retainContent].
 * Later locks retain UI state without placing descendants so nothing draws, receives input,
 * or leaks accessibility semantics while locked.
 */
@Composable
fun AppLockGate(
    blocked: Boolean,
    retainContent: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
    lockContent: @Composable () -> Unit,
) {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(blocked) {
        if (blocked) {
            focus.clearFocus(force = true)
            keyboard?.hide()
        }
    }
    Box(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (retainContent || !blocked) {
            Box(
                Modifier
                    .fillMaxSize()
                    .then(if (blocked) Modifier.clearAndSetSemantics {} else Modifier)
                    .onPreviewKeyEvent { blocked }
                    .layout { measurable, constraints ->
                        val placeable = measurable.measure(constraints)
                        layout(placeable.width, placeable.height) {
                            if (!blocked) placeable.placeRelative(0, 0)
                        }
                    },
            ) {
                content()
            }
        }
        if (blocked) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .testTag("app_lock_gate"),
            ) {
                lockContent()
            }
        }
    }
}
