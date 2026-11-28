package com.hermes.android.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * Keeps the screen awake strictly while [enabled] is true AND the hosting lifecycle is at least
 * `RESUMED`, restoring the prior `keepScreenOn` state cleanly on pause or disposal.
 */
@Composable
fun KeepScreenAwakeEffect(enabled: Boolean) {
    val view = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    if (!enabled) return

    DisposableEffect(view, lifecycle) {
        val previous = view.keepScreenOn
        fun sync() {
            view.keepScreenOn = previous || lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        val observer = LifecycleEventObserver { _, _ -> sync() }
        lifecycle.addObserver(observer)
        sync()
        onDispose {
            lifecycle.removeObserver(observer)
            view.keepScreenOn = previous
        }
    }
}
