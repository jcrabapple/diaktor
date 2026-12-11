package com.hermes.android.wear

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.hermes.android.wear.data.WearVoiceProfile
import com.hermes.android.wear.ui.WearAppRoot
import com.hermes.android.wear.ui.WearVoiceViewModel

class WearMainActivity : ComponentActivity() {

    private val wearApp: WearHermesApplication
        get() = application as WearHermesApplication

    private val viewModel: WearVoiceViewModel by viewModels {
        WearVoiceViewModel.Factory {
            WearVoiceViewModel(
                preferencesStore = wearApp.preferencesStore,
                credentialStore = wearApp.credentialStore,
                transportAuthStore = wearApp.serverTransportAuthStore,
                restClient = wearApp.restClient,
                gatewayClient = wearApp.gatewayClient,
                voiceSessionController = wearApp.voiceSessionController,
                turnRunner = wearApp.chainedTurnRunner,
                approvalCoordinator = wearApp.approvalCoordinator,
                handoffReceiver = wearApp.handoffReceiver,
                routeBadgeFlow = wearApp.audioOutputObserver.routeBadge,
                isDeviceLockedProvider = { wearApp.deviceLockGate.isDeviceLocked() },
                onStartForegroundVoiceService = { displayName, sessionTag ->
                    wearApp.startWearVoiceForegroundService(displayName, sessionTag)
                },
                onStopForegroundVoiceService = {
                    wearApp.stopWearVoiceForegroundService()
                },
                onRequestSurfaceRefresh = {
                    WearSurfaceRefreshRequester.requestRefreshAll(wearApp)
                },
            ).also { vm ->
                wearApp.onCompletedTurnCallback = vm::appendCompletedTurn
            }
        }
    }

    private var pendingAutoStartToken by mutableIntStateOf(0)
    private var pendingLaunchProfile by mutableStateOf<WearVoiceProfile?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        consumeLaunchIntent(intent)

        setContent {
            val uiState by viewModel.uiState.collectAsState()
            val hasRecordAudioPermission = {
                ContextCompat.checkSelfPermission(
                    this@WearMainActivity,
                    Manifest.permission.RECORD_AUDIO,
                ) == PackageManager.PERMISSION_GRANTED
            }

            val permissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission(),
            ) { granted ->
                if (granted && viewModel.uiState.value.isPaired) {
                    val requested = pendingLaunchProfile
                    pendingLaunchProfile = null
                    viewModel.startVoiceSession(targetProfile = requested)
                }
            }

            LaunchedEffect(pendingAutoStartToken, uiState.preferencesLoaded, uiState.isPaired) {
                if (pendingAutoStartToken > 0 && uiState.preferencesLoaded) {
                    val requested = pendingLaunchProfile
                    pendingAutoStartToken = 0
                    if (uiState.isPaired) {
                        if (hasRecordAudioPermission()) {
                            pendingLaunchProfile = null
                            viewModel.startVoiceSession(targetProfile = requested)
                        } else {
                            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    } else if (requested != null) {
                        pendingLaunchProfile = null
                        viewModel.selectProfile(requested)
                    }
                }
            }

            WearAppRoot(
                uiState = uiState,
                window = window,
                onToggleProfile = viewModel::toggleProfile,
                onSelectProfile = viewModel::selectProfile,
                onTapVoiceRing = {
                    viewModel.onStateRingTapped(
                        hasAudioPermission = hasRecordAudioPermission(),
                        onRequestAudioPermission = {
                            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        },
                    )
                },
                onToggleMute = viewModel::toggleMute,
                onStopVoice = viewModel::stopVoiceSession,
                onResumeMicFromPrivacyCurtain = viewModel::exitPrivacyCurtain,
                onStartNewChat = viewModel::startNewChat,
                onRequestUnpair = { viewModel.setShowUnpairConfirm(true) },
                onCancelUnpair = { viewModel.setShowUnpairConfirm(false) },
                onConfirmUnpair = { viewModel.confirmUnpair() },
                onRespondApproval = viewModel::respondApproval,
                onAcceptHostOverwrite = viewModel::acceptStagedHostOverwrite,
                onDeclineHostOverwrite = viewModel::declineStagedHostOverwrite,
                onPairManually = viewModel::pairManually,
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeLaunchIntent(intent)
    }

    private fun consumeLaunchIntent(incoming: Intent?) {
        if (incoming == null) return
        val extraProfileRaw = incoming.getStringExtra(WearLaunchIntents.EXTRA_PROFILE)
        val hasExplicitVoiceLaunch = incoming.action == WearLaunchIntents.ACTION_START_WATCH_VOICE ||
            !extraProfileRaw.isNullOrBlank()
        if (hasExplicitVoiceLaunch) {
            pendingLaunchProfile = extraProfileRaw?.takeIf { it.isNotBlank() }
                ?.let(WearVoiceProfile::fromWireOrDefault)
            pendingAutoStartToken += 1
        }
    }
}
