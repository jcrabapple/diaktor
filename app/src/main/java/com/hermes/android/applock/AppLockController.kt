package com.hermes.android.applock

import android.app.Activity
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider

/**
 * System authentication bridge using Android's framework [BiometricPrompt] (API 29+) and
 * [KeyguardManager] device-credential fallback (API 28).
 *
 * Prompts only follow an explicit user tap; cancellation never auto-loops.
 * Coordinates [WindowManager.LayoutParams.FLAG_SECURE] with Lane B Privacy Curtain via
 * [externalSecureWindowActive] so neither feature clears the other's flag.
 */
class AppLockController(
    private val activity: ComponentActivity,
) {
    val session: AppLockSession = ViewModelProvider(activity)[AppLockSession::class.java]
    private val keyguard: KeyguardManager? = activity.getSystemService(KeyguardManager::class.java)
    private var biometricCancellation: CancellationSignal? = null
    private var biometricRequest: AppLockAuthRequest? = null
    private var externalSecureWindowActive: Boolean = false
    private var receiverRegistered: Boolean = false

    private val credentialLauncher =
        activity.activityResultRegistry.register(
            "diaktor_app_lock_device_credential",
            activity,
            ActivityResultContracts.StartActivityForResult(),
        ) { result ->
            val request = session.credentialRequest
            session.credentialRequest = null
            if (request != null) complete(request, result.resultCode == Activity.RESULT_OK)
        }

    private val screenOffReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == Intent.ACTION_SCREEN_OFF) {
                    session.screenOff()
                    biometricCancellation?.cancel()
                }
            }
        }

    init {
        updateSecureWindow()
        runCatching {
            ContextCompat.registerReceiver(
                activity,
                screenOffReceiver,
                IntentFilter(Intent.ACTION_SCREEN_OFF),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            receiverRegistered = true
        }
    }

    private fun isDeviceSecure(): Boolean = keyguard?.isDeviceSecure == true

    fun setExternalSecureWindow(active: Boolean) {
        externalSecureWindowActive = active
        updateSecureWindow()
    }

    fun resume() {
        session.resume(SystemClock.elapsedRealtime(), isDeviceSecure())
        updateSecureWindow()
    }

    fun pause() {
        session.pause()
    }

    fun stop() {
        session.stop(SystemClock.elapsedRealtime(), activity.isChangingConfigurations)
    }

    fun destroy() {
        if (receiverRegistered) {
            runCatching { activity.unregisterReceiver(screenOffReceiver) }
            receiverRegistered = false
        }
        biometricRequest?.let { complete(it, false) }
        biometricCancellation?.cancel()
    }

    fun updateSecureWindow() {
        val shouldSecure = session.policy.enabled || externalSecureWindowActive
        if (shouldSecure) {
            activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    fun authenticate(action: AppLockAuthAction) {
        if (!activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) ||
            session.credentialRequest != null
        ) {
            return
        }
        val request = session.beginAuthentication(action, isDeviceSecure()) ?: return
        val subtitle = when (action) {
            AppLockAuthAction.UNLOCK -> "Verify your identity to unlock Diaktor"
            AppLockAuthAction.ENABLE -> "Confirm your identity to turn on App Lock"
            AppLockAuthAction.DISABLE -> "Confirm your identity to turn off App Lock"
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                authenticateModern(request, subtitle)
            } else {
                @Suppress("DEPRECATION")
                val intent = keyguard?.createConfirmDeviceCredentialIntent("Diaktor App Lock", subtitle)
                if (intent == null) {
                    complete(request, false)
                } else {
                    session.credentialRequest = request
                    credentialLauncher.launch(intent)
                }
            }
        } catch (_: Exception) {
            session.credentialRequest = null
            complete(request, false)
        }
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
    @Suppress("DEPRECATION")
    private fun authenticateModern(
        request: AppLockAuthRequest,
        subtitle: String,
    ) {
        val builder = BiometricPrompt.Builder(activity)
            .setTitle("Diaktor App Lock")
            .setSubtitle(subtitle)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.BIOMETRIC_WEAK or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL,
            )
        } else {
            builder.setDeviceCredentialAllowed(true)
        }
        val cancellation = CancellationSignal()
        biometricCancellation = cancellation
        biometricRequest = request
        builder.build().authenticate(
            cancellation,
            activity.mainExecutor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    complete(request, true)
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    val userCancelled = errorCode == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED ||
                        errorCode == BiometricPrompt.BIOMETRIC_ERROR_CANCELED
                    val msg = if (userCancelled) {
                        "Authentication cancelled."
                    } else {
                        errString.toString().trim().ifBlank { "Authentication failed." }
                    }
                    complete(request, false, msg)
                }
            },
        )
    }

    private fun complete(
        request: AppLockAuthRequest,
        success: Boolean,
        failureMessage: String? = null,
    ) {
        session.completeAuthentication(
            request = request,
            success = success,
            secure = isDeviceSecure(),
            nowMs = SystemClock.elapsedRealtime(),
            failureMessage = failureMessage,
        )
        if (biometricRequest == request) {
            biometricRequest = null
            biometricCancellation = null
        }
        updateSecureWindow()
    }
}
