package com.hermes.android.applock

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel

enum class AppLockAuthAction { UNLOCK, ENABLE, DISABLE }

data class AppLockAuthRequest(
    val action: AppLockAuthAction,
    val generation: Long,
    val id: Long,
)

/**
 * Activity-retained authorization session; a new process always starts locked when App Lock is on,
 * regardless of saved-instance state.
 */
class AppLockSession(
    application: Application,
) : AndroidViewModel(application) {
    private val store = AppLockStore(application)
    private val initial = store.read()

    var policy by mutableStateOf(AppLockPolicy().configure(initial.enabled, initial.timeoutMs))
        private set
    var hasOpened by mutableStateOf(!initial.enabled)
        private set
    var pendingAuth by mutableStateOf<AppLockAuthRequest?>(null)
        private set
    var credentialRequest by mutableStateOf<AppLockAuthRequest?>(null)
    var errorMessage by mutableStateOf<String?>(null)
        private set
    var deviceSecure by mutableStateOf(false)
        private set

    private var resumed = false
    private var nextRequestId = 0L

    fun resume(
        nowMs: Long,
        secure: Boolean,
    ) {
        resumed = true
        deviceSecure = secure
        if (!secure && policy.enabled) {
            pendingAuth = null
            policy = policy.screenOff()
        }
        if (pendingAuth == null) {
            policy = policy.foreground(nowMs, secure)
        }
        if (!policy.blocked) hasOpened = true
    }

    fun pause() {
        resumed = false
        policy = policy.cover()
    }

    fun stop(
        nowMs: Long,
        changingConfigurations: Boolean,
    ) {
        if (changingConfigurations) return
        policy = if (pendingAuth != null && policy.enabled) {
            // Track time away if authentication is cancelled, without expiring its own ticket.
            policy.copy(covered = true, backgroundAt = policy.backgroundAt ?: nowMs)
        } else {
            policy.background(nowMs)
        }
    }

    fun screenOff() {
        pendingAuth = null
        errorMessage = null
        policy = policy.screenOff()
    }

    fun beginAuthentication(
        action: AppLockAuthAction,
        secure: Boolean,
    ): AppLockAuthRequest? {
        deviceSecure = secure
        if (!resumed || pendingAuth != null) return null
        if (!secure) {
            errorMessage = "Set a screen lock (PIN, pattern, or biometrics) in Android Security settings first."
            return null
        }
        errorMessage = null
        return AppLockAuthRequest(action, policy.generation, ++nextRequestId).also { pendingAuth = it }
    }

    fun completeAuthentication(
        request: AppLockAuthRequest,
        success: Boolean,
        secure: Boolean,
        nowMs: Long,
        failureMessage: String? = null,
    ) {
        if (pendingAuth != request || request.generation != policy.generation) return
        pendingAuth = null
        deviceSecure = secure
        if (!success || !secure) {
            errorMessage = if (secure) {
                failureMessage?.takeIf { it.isNotBlank() } ?: "Authentication cancelled."
            } else {
                "Device screen lock is not set."
            }
            if (resumed) policy = policy.foreground(nowMs, secure)
            return
        }
        val nextEnabled = when (request.action) {
            AppLockAuthAction.ENABLE -> true
            AppLockAuthAction.DISABLE -> false
            AppLockAuthAction.UNLOCK -> policy.enabled
        }
        if (request.action != AppLockAuthAction.UNLOCK && !store.save(AppLockSettings(nextEnabled, policy.timeoutMs))) {
            errorMessage = "Could not save App Lock setting."
            policy = policy.screenOff()
            return
        }
        policy = policy.configure(nextEnabled, policy.timeoutMs).let { it.authenticated(it.generation) }
        if (resumed) policy = policy.foreground(nowMs, secure)
        if (!policy.blocked) hasOpened = true
    }

    fun changeTimeout(timeoutMs: Long) {
        if (policy.blocked || pendingAuth != null || timeoutMs !in AppLockPolicy.TIMEOUTS) return
        if (store.save(AppLockSettings(policy.enabled, timeoutMs))) {
            policy = policy.configure(policy.enabled, timeoutMs)
            errorMessage = null
        } else {
            errorMessage = "Could not save lock timeout."
        }
    }
}
