package com.hermes.android.applock

/**
 * Pure monotonic-time App Lock policy.
 *
 * Security invariants:
 * - Unlock authorization is never persisted; process death always starts locked when [enabled].
 * - Clock skew (`elapsed < 0`) fails closed (revokes unlock).
 * - [screenOff] immediately revokes unlock and bumps [generation] so in-flight auth callbacks for
 *   an older generation cannot unlock a newly locked state.
 */
data class AppLockPolicy(
    val enabled: Boolean = false,
    val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    val unlocked: Boolean = false,
    val covered: Boolean = false,
    val backgroundAt: Long? = null,
    val generation: Long = 0L,
) {
    val blocked: Boolean
        get() = enabled && (!unlocked || covered)

    fun configure(
        enabled: Boolean,
        timeoutMs: Long,
    ): AppLockPolicy {
        val timeout = timeoutMs.takeIf { it in TIMEOUTS } ?: DEFAULT_TIMEOUT_MS
        if (enabled == this.enabled) return copy(timeoutMs = timeout)
        return AppLockPolicy(
            enabled = enabled,
            timeoutMs = timeout,
            generation = generation + 1,
        )
    }

    fun cover(): AppLockPolicy = if (enabled) copy(covered = true) else this

    fun background(nowMs: Long): AppLockPolicy {
        if (!enabled) return this
        val next = copy(covered = true, backgroundAt = backgroundAt ?: nowMs)
        return if (timeoutMs == 0L) {
            next.copy(unlocked = false, generation = generation + 1)
        } else {
            next
        }
    }

    fun foreground(
        nowMs: Long,
        deviceSecure: Boolean,
    ): AppLockPolicy {
        if (!enabled) return this
        val elapsed = backgroundAt?.let { nowMs - it }
        val expired = elapsed != null && (elapsed < 0L || elapsed >= timeoutMs)
        val revoke = !deviceSecure || expired
        return copy(
            covered = false,
            backgroundAt = null,
            unlocked = unlocked && !revoke,
            generation = if (revoke) generation + 1 else generation,
        )
    }

    fun screenOff(): AppLockPolicy =
        if (enabled) copy(unlocked = false, covered = true, generation = generation + 1) else this

    fun authenticated(expectedGeneration: Long): AppLockPolicy =
        if (enabled && expectedGeneration == generation) {
            copy(unlocked = true, backgroundAt = null)
        } else {
            this
        }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 30_000L
        val TIMEOUTS = listOf(0L, 30_000L, 60_000L, 300_000L)

        fun timeoutLabel(timeoutMs: Long): String = when (timeoutMs) {
            0L -> "Immediately"
            30_000L -> "30 seconds"
            60_000L -> "1 minute"
            300_000L -> "5 minutes"
            else -> "${timeoutMs / 1000L}s"
        }
    }
}
