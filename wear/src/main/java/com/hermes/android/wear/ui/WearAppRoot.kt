package com.hermes.android.wear.ui

import android.view.Window
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import com.hermes.android.audio.VoicePhase
import com.hermes.android.wear.data.WearVoiceProfile
import com.hermes.android.wear.ui.theme.LocalWearPalette
import com.hermes.android.wear.ui.theme.WearHermesTheme

@Composable
fun WearAppRoot(
    uiState: WearUiState,
    onToggleProfile: () -> Unit,
    onSelectProfile: (WearVoiceProfile) -> Unit,
    onTapVoiceRing: () -> Unit,
    onToggleMute: () -> Unit,
    onStopVoice: () -> Unit,
    onResumeMicFromPrivacyCurtain: () -> Unit,
    onStartNewChat: () -> Unit,
    onRequestUnpair: () -> Unit,
    onCancelUnpair: () -> Unit,
    onConfirmUnpair: () -> Unit,
    onRespondApproval: (Boolean) -> Unit,
    onAcceptHostOverwrite: () -> Unit,
    onDeclineHostOverwrite: () -> Unit,
    onPairManually: (hostUrl: String, pairCode: String, spkiSha256: String?, allowInsecureLan: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    window: Window? = null,
    reducedMotionOverride: Boolean? = null,
) {
    val keepScreenAwake = when (uiState.voiceState.phase) {
        VoicePhase.CONNECTING,
        VoicePhase.LISTENING,
        VoicePhase.THINKING,
        VoicePhase.SPEAKING,
        -> true
        else -> false
    }

    DisposableEffect(window, keepScreenAwake) {
        if (window != null) {
            if (keepScreenAwake) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    WearHermesTheme(reducedMotionOverride = reducedMotionOverride) {
        val palette = LocalWearPalette.current
        val hasModalOverlay = uiState.pendingApproval != null ||
            uiState.stagedOverwritePrompt != null ||
            uiState.showUnpairConfirm

        Box(
            modifier = modifier
                .fillMaxSize()
                .background(palette.background),
        ) {
            if (!uiState.isPaired) {
                WearPairingScreen(
                    hostHint = uiState.hostHint,
                    isBusy = uiState.manualPairingBusy,
                    errorMessage = uiState.manualPairingError,
                    isTopMost = !hasModalOverlay,
                    onSubmitPair = onPairManually,
                )
            } else {
                MainVoiceScreen(
                    uiState = uiState,
                    isTopMost = !hasModalOverlay,
                    onToggleProfile = onToggleProfile,
                    onSelectProfile = onSelectProfile,
                    onTapVoiceRing = onTapVoiceRing,
                    onToggleMute = onToggleMute,
                    onStopVoice = onStopVoice,
                    onResumeMicFromPrivacyCurtain = onResumeMicFromPrivacyCurtain,
                    onStartNewChat = onStartNewChat,
                    onRequestUnpair = onRequestUnpair,
                    onCancelUnpair = onCancelUnpair,
                    onConfirmUnpair = onConfirmUnpair,
                )
            }

            val pendingApproval = uiState.pendingApproval
            val overwritePrompt = uiState.stagedOverwritePrompt
            if (pendingApproval != null) {
                ApprovalOverlay(
                    approval = pendingApproval,
                    showSpokenHint = uiState.voiceState.isActive && !uiState.isDeviceLocked,
                    onAllow = { onRespondApproval(true) },
                    onDeny = { onRespondApproval(false) },
                )
            } else if (overwritePrompt != null) {
                HostOverwriteConsentOverlay(
                    prompt = overwritePrompt,
                    onAccept = onAcceptHostOverwrite,
                    onDecline = onDeclineHostOverwrite,
                )
            }
        }
    }
}
