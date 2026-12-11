package com.hermes.android

import android.Manifest
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.lifecycle.ViewModelProvider
import com.hermes.android.applock.AppLockController
import com.hermes.android.applock.AppLockHost
import com.hermes.android.audio.VoicePhase
import com.hermes.android.protocol.model.DecryptedPushPayload
import com.hermes.android.push.NotificationActionRegistry
import com.hermes.android.audio.VoiceSessionState
import com.hermes.android.audio.chained.DeviceLockGate
import com.hermes.android.audio.chained.VadSpeedPreset
import com.hermes.android.audio.chained.VoiceInputMode
import com.hermes.android.audio.dictation.DictationPhase
import com.hermes.android.audio.service.HermesVoiceService
import com.hermes.android.data.repository.SettingsRepository
import com.hermes.android.os.DiaktorLaunchIntents
import com.hermes.android.os.DiaktorLauncherWidget
import com.hermes.android.os.DiaktorShortcuts
import com.hermes.android.os.ShortcutSessionCandidate
import com.hermes.android.push.FlavorPushTransport
import com.hermes.android.push.HermesPushProcessor
import com.hermes.android.service.ApprovalWatchShortService
import com.hermes.android.ui.shell.InstrumentDeckShell
import com.hermes.android.ui.state.HermesShellViewModel
import com.hermes.android.ui.state.HermesShellViewModelFactory
import com.hermes.android.ui.state.LiveDockState
import com.hermes.android.ui.theme.HermesTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private lateinit var shellViewModel: HermesShellViewModel
    private lateinit var appLockController: AppLockController
    private val pendingVoiceLaunchPermissionRequest = MutableStateFlow(false)
    private val pendingLockedLaunchIntent = MutableStateFlow<Intent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        appLockController = AppLockController(this)

        val app = application as HermesApplication
        val appContext = applicationContext
        shellViewModel = ViewModelProvider(
            this,
            HermesShellViewModelFactory(
                store = app.databaseStore,
                credentialStore = app.credentialStore,
                restClient = app.restClient,
                gatewayClient = app.gatewayClient,
                settingsRepository = app.settingsRepository,
                onPrivacyCurtainChanged = { active ->
                    val action = if (active) {
                        HermesVoiceService.ACTION_ENTER_PRIVACY_CURTAIN
                    } else {
                        HermesVoiceService.ACTION_EXIT_PRIVACY_CURTAIN
                    }
                    runCatching {
                        appContext.startService(Intent(appContext, HermesVoiceService::class.java).setAction(action))
                    }
                },
                draftStore = app.draftStore,
                slashUsageStore = app.slashUsageStore,
                profileLockStore = app.profileLockStore,
                serverTransportAuthStore = app.serverTransportAuthStore,
                onBackgroundApprovalArrived = { requestId, profileName, sessionId, title, preview ->
                    HermesPushProcessor.postNotification(
                        context = appContext,
                        payload = DecryptedPushPayload(
                            kind = "approval",
                            promptId = requestId,
                            sessionId = sessionId.orEmpty(),
                            profile = profileName,
                            title = title,
                            preview = preview,
                        ),
                        serverId = shellViewModel.uiState.value.activeServer?.serverId,
                    )
                },
                onBackgroundReplyArrived = { profileName, sessionId, title, preview ->
                    HermesPushProcessor.postChatReplyNotification(
                        context = appContext,
                        profileName = profileName,
                        sessionId = sessionId,
                        title = title,
                        preview = preview,
                        serverId = shellViewModel.uiState.value.activeServer?.serverId,
                    )
                },
                onBackgroundLiveTurnUpdate = { active, title, statusText, progress, sessionId, profileName ->
                    if (active) {
                        com.hermes.android.push.Android16LiveUpdateNotifier.postLiveTurnUpdate(
                            context = appContext,
                            title = title,
                            statusText = statusText,
                            progressPercent = progress,
                            sessionId = sessionId,
                            profileName = profileName,
                        )
                    } else {
                        com.hermes.android.push.Android16LiveUpdateNotifier.cancelLiveTurnUpdate(appContext)
                    }
                },
            ),
        )[HermesShellViewModel::class.java]

        // Receive rich-content image pastes from Gboard / Samsung Keyboard clipboard strips.
        ViewCompat.setOnReceiveContentListener(window.decorView, arrayOf("image/*")) { _, payload ->
            val split = payload.partition { item -> item.uri != null }
            val uriPayload = split.first
            val remaining = split.second
            if (uriPayload != null) {
                val clip = uriPayload.clip
                val uris = (0 until clip.itemCount).mapNotNull { idx -> clip.getItemAt(idx).uri }
                if (uris.isNotEmpty()) {
                    importAttachmentsFromUris(uris, requireImage = true, successLabel = "Pasted image to composer")
                }
            }
            remaining
        }

        val deviceLockGate = DeviceLockGate(appContext)
        val boundViewModel = shellViewModel
        app.voiceSessionController.spokenTranscriptInterceptor = { transcript ->
            boundViewModel.handleSpokenVoiceTranscript(
                transcript = transcript,
                isDeviceLocked = deviceLockGate.isDeviceLocked() ||
                    (::appLockController.isInitialized && appLockController.session.policy.blocked),
            )
        }
        app.onVoiceSessionAttachedListener = { profile, runtimeSid, storedSid ->
            boundViewModel.onVoiceSessionAttached(
                profileName = profile,
                runtimeSessionId = runtimeSid,
                storedSessionId = storedSid,
            )
        }

        if (DiaktorLaunchIntents.shouldConsumeInitialLaunchIntent(
                savedInstanceStatePresent = savedInstanceState != null,
                intentFlags = intent?.flags ?: 0,
            )
        ) {
            dispatchOrQueueLaunchIntent(intent)
        }

        setContent {
            val uiState by shellViewModel.uiState.collectAsState()
            val settings by app.settingsRepository.settings.collectAsState(
                initial = SettingsRepository.Settings(baseUrl = "", selectedModel = "hermes-agent")
            )
            val scope = rememberCoroutineScope()
            var pendingVoiceCallProfile by androidx.compose.runtime.remember {
                androidx.compose.runtime.mutableStateOf<Pair<String, String>?>(null)
            }
            var pendingDictationPermission by androidx.compose.runtime.remember {
                androidx.compose.runtime.mutableStateOf(false)
            }

            fun startComposerDictation() {
                app.readAloudController.stop()
                shellViewModel.beginDictationDraftTracking()
                app.composerDictationController.start(
                    onPartial = { partial -> shellViewModel.applyDictationPartial(partial) },
                    onFinal = { finalText -> shellViewModel.finishDictationTranscript(finalText) },
                    onCancelled = { shellViewModel.cancelDictationTranscript() },
                )
            }

            val micPermissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission(),
            ) { granted ->
                val target = pendingVoiceCallProfile
                val wantsDictation = pendingDictationPermission
                pendingVoiceCallProfile = null
                pendingDictationPermission = false
                if (granted) {
                    if (wantsDictation) {
                        startComposerDictation()
                    } else {
                        startLiveVoiceForeground(
                            overrideProfileName = target?.first,
                            overrideDisplayName = target?.second,
                        )
                    }
                }
            }

            val photoPickerLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 10),
            ) { uris ->
                if (uris.isNotEmpty()) {
                    importAttachmentsFromUris(uris, requireImage = true, successLabel = null)
                }
            }

            val filePickerLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenMultipleDocuments(),
            ) { uris ->
                if (uris.isNotEmpty()) {
                    importAttachmentsFromUris(uris, requireImage = false, successLabel = null)
                }
            }

            // Tier 2 SAF Launchers: mTLS .p12/.pfx cert import & passphrase-encrypted backup export/import
            var pendingExportPassphrase by remember { mutableStateOf<String?>(null) }
            var pendingCertImportBytes by remember { mutableStateOf<Pair<ByteArray, String>?>(null) }
            var pendingBackupImportBytes by remember { mutableStateOf<ByteArray?>(null) }
            var pendingBackupDiffPreview by remember {
                mutableStateOf<com.hermes.android.security.EncryptedBackupCodec.BackupDiffPreview?>(null)
            }
            var backupImportError by remember { mutableStateOf<String?>(null) }
            var canUndoBackupRestore by remember { mutableStateOf(false) }

            val exportBackupLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.CreateDocument("application/octet-stream"),
            ) { uri ->
                val pass = pendingExportPassphrase
                pendingExportPassphrase = null
                if (uri != null && !pass.isNullOrBlank()) {
                    scope.launch(Dispatchers.IO) {
                        val encrypted = shellViewModel.exportEncryptedBackup(pass)
                        encrypted.onSuccess { bytes ->
                            runCatching {
                                contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                            }.onFailure { err ->
                                withContext(Dispatchers.Main) {
                                    Toast.makeText(applicationContext, "Backup export failed: ${err.message}", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    }
                }
            }

            val importBackupLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument(),
            ) { uri ->
                if (uri != null) {
                    scope.launch(Dispatchers.IO) {
                        val res = readBoundedUriBytes(uri, maxBytes = 10 * 1024 * 1024)
                        res.onSuccess { bytes ->
                            if (bytes.isNotEmpty()) {
                                withContext(Dispatchers.Main) {
                                    backupImportError = null
                                    pendingBackupImportBytes = bytes
                                }
                            }
                        }.onFailure { err ->
                            withContext(Dispatchers.Main) {
                                Toast.makeText(applicationContext, err.message ?: "Could not read backup file", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
            }

            val importClientCertLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument(),
            ) { uri ->
                if (uri != null) {
                    scope.launch(Dispatchers.IO) {
                        val label = resolveSafDisplayName(uri, fallback = "client.p12")
                        val res = readBoundedUriBytes(uri, maxBytes = 10 * 1024 * 1024)
                        res.onSuccess { bytes ->
                            if (bytes.isNotEmpty()) {
                                withContext(Dispatchers.Main) {
                                    pendingCertImportBytes = bytes to label
                                }
                            }
                        }.onFailure { err ->
                            withContext(Dispatchers.Main) {
                                Toast.makeText(applicationContext, err.message ?: "Could not read certificate file", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
            }

            // Priority 3: Bot Avatar image picker (256px square center-crop PNG)
            val botAvatarPickerLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.PickVisualMedia(),
            ) { uri ->
                val targetProfile = shellViewModel.uiState.value.parity.botEditor.profileName
                if (uri != null && targetProfile.isNotBlank()) {
                    scope.launch(Dispatchers.IO) {
                        val res = readBoundedUriBytes(uri, maxBytes = 15 * 1024 * 1024)
                        res.onSuccess { bytes ->
                            if (bytes.isNotEmpty()) {
                                shellViewModel.uploadBotAvatar(targetProfile, bytes)
                            }
                        }.onFailure { err ->
                            withContext(Dispatchers.Main) {
                                Toast.makeText(applicationContext, err.message ?: "Image too large", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
            }

            // Priority 6: Managed Workspace File Upload picker (`POST /api/files/upload-stream`)
            var pendingWorkspaceUploadDir by rememberSaveable { mutableStateOf(".") }
            val workspaceUploadLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument(),
            ) { uri ->
                val targetDir = pendingWorkspaceUploadDir
                if (uri != null) {
                    scope.launch(Dispatchers.IO) {
                        val mime = runCatching { contentResolver.getType(uri) }.getOrNull() ?: "application/octet-stream"
                        val name = resolveSafDisplayName(uri, fallback = "upload.bin")
                        val res = readBoundedUriBytes(uri, maxBytes = 25 * 1024 * 1024)
                        res.onSuccess { bytes ->
                            shellViewModel.uploadWorkspaceFile(targetDir, name, bytes, mime)
                        }.onFailure { err ->
                            withContext(Dispatchers.Main) {
                                Toast.makeText(applicationContext, err.message ?: "Upload file exceeds 25 MB limit", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
            }

            fun toggleComposerDictation() {
                val phase = app.composerDictationController.state.value.phase
                when (phase) {
                    DictationPhase.LISTENING -> app.composerDictationController.finishAndTranscribe()
                    DictationPhase.TRANSCRIBING -> app.composerDictationController.cancel()
                    else -> {
                        if (hasRecordAudioPermission()) {
                            startComposerDictation()
                        } else {
                            pendingDictationPermission = true
                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    }
                }
            }

            fun requestAndStartVoice(profileName: String? = null, displayName: String? = null) {
                if (hasRecordAudioPermission()) {
                    startLiveVoiceForeground(
                        overrideProfileName = profileName,
                        overrideDisplayName = displayName,
                    )
                } else {
                    pendingVoiceCallProfile = if (profileName != null) {
                        profileName to (displayName ?: profileName)
                    } else null
                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            }

            LaunchedEffect(settings.notifyChatTurnEnd, settings.cronNotificationMode) {
                com.hermes.android.push.NotificationPreferencesStore.setChatTurnEndEnabled(
                    this@MainActivity,
                    settings.notifyChatTurnEnd,
                )
                com.hermes.android.push.NotificationPreferencesStore.setCronNotificationMode(
                    this@MainActivity,
                    settings.cronNotificationMode,
                )
            }

            LaunchedEffect(uiState.servers) {
                shellViewModel.refreshTransportAuthSummary()
                if (uiState.servers.isNotEmpty() && uiState.connectionState is com.hermes.android.protocol.ws.ConnectionState.Disconnected) {
                    shellViewModel.retryConnection()
                }
            }

            LaunchedEffect(uiState.activeProfileName, uiState.preferredVoiceProfile, uiState.voiceState.isActive) {
                if (!uiState.voiceState.isActive) {
                    app.activeVoiceProfile = uiState.effectiveVoiceProfileName
                }
            }

            // Keep Direct Share targets, launcher long-press shortcuts, and Home-Screen Widget
            // synchronized with the latest non-archived sessions for the active profile.
            // Skip cold-start pre-load emissions (activeServer == null), deduplicate by top-3
            // (sessionId, title), and run off the main thread.
            val activeServerId = uiState.activeServer?.serverId
            val shortcutProfileDisplay = uiState.activeProfile?.displayName?.takeIf { it.isNotBlank() }
                ?: uiState.activeProfileName
            val topShortcutSessions = remember(uiState.sessions) {
                DiaktorShortcuts.selectRecentShortcutSessions(
                    sessions = uiState.sessions.map { session ->
                        ShortcutSessionCandidate(
                            sessionId = session.sessionId,
                            title = session.title,
                            profileName = session.profileName,
                            isArchived = session.isArchived,
                            isHidden = session.isHidden,
                            lastActiveAt = session.lastActiveAt,
                        )
                    },
                    maxCount = DiaktorLauncherWidget.MAX_RECENT_SESSIONS,
                )
            }
            val topShortcutKey = remember(topShortcutSessions) {
                topShortcutSessions.map { it.sessionId to it.title }
            }
            LaunchedEffect(activeServerId, uiState.activeProfileName, shortcutProfileDisplay, topShortcutKey) {
                if (activeServerId == null) return@LaunchedEffect
                withContext(Dispatchers.IO) {
                    DiaktorShortcuts.publishRecentChats(
                        context = appContext,
                        profileDisplayName = shortcutProfileDisplay,
                        profileName = uiState.activeProfileName,
                        sessions = topShortcutSessions,
                    )
                }
            }

            // Launch intents and shortcut voice permission prompts are held until App Lock is unlocked.
            val appLockBlocked = appLockController.session.policy.blocked
            val queuedLaunchIntent by pendingLockedLaunchIntent.collectAsState()
            val needsLaunchVoicePerm by pendingVoiceLaunchPermissionRequest.collectAsState()
            LaunchedEffect(appLockBlocked, queuedLaunchIntent) {
                if (!appLockBlocked && queuedLaunchIntent != null) {
                    val toHandle = queuedLaunchIntent
                    pendingLockedLaunchIntent.value = null
                    handleLaunchIntent(toHandle)
                }
            }
            LaunchedEffect(appLockBlocked, needsLaunchVoicePerm) {
                if (!appLockBlocked && needsLaunchVoicePerm) {
                    pendingVoiceLaunchPermissionRequest.value = false
                    requestAndStartVoice()
                }
            }

            LaunchedEffect(
                settings.voiceEnginePreference,
                settings.voiceInputMode,
                settings.voiceVadSpeed,
                settings.voiceEarconsEnabled,
            ) {
                app.voiceSessionController.preferChainedDirectly = (settings.voiceEnginePreference == "chained_stream")
                runCatching { VoiceInputMode.valueOf(settings.voiceInputMode) }.getOrNull()?.let { mode ->
                    if (app.voiceSessionController.state.value.inputMode != mode) {
                        app.voiceSessionController.setInputMode(mode)
                    }
                }
                runCatching { VadSpeedPreset.valueOf(settings.voiceVadSpeed) }.getOrNull()?.let { speed ->
                    if (app.voiceSessionController.state.value.vadSpeed != speed) {
                        app.voiceSessionController.setVadSpeed(speed)
                    }
                }
                if (app.voiceSessionController.state.value.earconsEnabled != settings.voiceEarconsEnabled) {
                    app.voiceSessionController.setEarconsEnabled(settings.voiceEarconsEnabled)
                }
            }

            LaunchedEffect(Unit) {
                app.voiceSessionController.state.collect { voiceState ->
                    shellViewModel.updateVoiceState(voiceState)
                }
            }

            LaunchedEffect(Unit) {
                app.composerDictationController.state.collect { dictState ->
                    shellViewModel.updateDictationState(dictState)
                }
            }

            LaunchedEffect(Unit) {
                app.readAloudController.state.collect { raState ->
                    shellViewModel.updateReadAloudState(raState)
                }
            }

            HermesTheme(
                skin = uiState.activeSkin,
                themeSource = settings.themeSource,
                polarity = settings.themePolarity,
                pureBlackOled = settings.pureBlackOled,
                flatNoGlow = settings.flatNoGlow,
                uiDesignStyle = settings.uiDesignStyle,
                hapticsEnabled = settings.hapticsEnabled,
                readingPreferences = settings.readingPreferences,
                forceDarkStatusBarIcons = uiState.dockState == LiveDockState.FULL_VOICE_STAGE ||
                    uiState.activeLaneBPrompt != null,
            ) {
                AppLockHost(
                    controller = appLockController,
                    onExit = { moveTaskToBack(true) },
                ) {
                InstrumentDeckShell(
                    state = uiState,
                    themeSource = settings.themeSource,
                    themePolarity = settings.themePolarity,
                    onDraftChange = shellViewModel::updateComposerDraft,
                    onSendDraft = shellViewModel::sendCurrentDraft,
                    onStopGenerating = shellViewModel::stopCurrentGeneration,
                    onSearchQueryChange = shellViewModel::updateSessionSearchQuery,
                    onNewChat = { shellViewModel.createNewChat() },
                    onSelectSession = shellViewModel::selectSession,
                    onOpenBotChat = shellViewModel::openCanonicalBotChat,
                    onRetryConnection = shellViewModel::retryConnection,
                    onContinueGoneSession = shellViewModel::continueGoneSessionInNewChat,
                    onDismissGoneSession = shellViewModel::dismissGoneSessionRescue,
                    onRespondLaneAApproval = shellViewModel::respondToLaneAApproval,
                    onRespondLaneAClarify = { id, ans -> shellViewModel.respondToLaneAClarify(id, ans) },
                    onRespondLaneAClarifyBatch = { id, answers ->
                        shellViewModel.respondToLaneAClarify(
                            requestId = id,
                            answerText = answers.values.filterNotNull().joinToString("\n"),
                            answersByQid = answers,
                        )
                    },
                    onCancelLaneAClarify = { id -> shellViewModel.cancelLaneAClarify(id) },
                    onLaneBCurtainLifecycle = { active -> dispatchVoiceCurtainIntent(active) },
                    onSubmitLaneBSecret = shellViewModel::submitLaneBSecret,
                    onCancelLaneBSecret = shellViewModel::cancelLaneBSecret,
                    onStartVoice = {
                        val voiceProfile = uiState.effectiveVoiceProfileName
                        val voiceDisplay = uiState.effectiveVoiceProfile?.displayName?.ifBlank { voiceProfile } ?: voiceProfile
                        requestAndStartVoice(
                            profileName = voiceProfile,
                            displayName = voiceDisplay,
                        )
                    },
                    onSelectProfileOnHome = shellViewModel::selectProfileOnHome,
                    onCallBot = { profile ->
                        requestAndStartVoice(
                            profileName = profile.name,
                            displayName = profile.displayName.ifBlank { profile.name },
                        )
                    },
                    onOpenVoiceWizard = shellViewModel::openVoiceProfileWizard,
                    onDismissVoiceWizard = shellViewModel::dismissVoiceProfileWizard,
                    onSelectVoiceEngine = shellViewModel::selectVoiceEngine,
                    onTestGeminiLive = { shellViewModel.validateGeminiLiveSetup() },
                    onSelectExistingVoiceProfile = shellViewModel::selectExistingVoiceProfile,
                    onRefreshVoiceDiagnostics = { shellViewModel.refreshVoiceSetupDiagnostics() },
                    onCreateVoiceProfile = shellViewModel::createRecommendedVoiceProfile,
                    onStartVoiceWithProfileName = { createdName ->
                        requestAndStartVoice(
                            profileName = createdName,
                            displayName = createdName.replaceFirstChar { it.uppercase() },
                        )
                    },
                    onInterruptSpeaking = { app.voiceSessionController.interruptSpeaking() },
                    onSendVoiceNow = { app.voiceSessionController.sendCurrentUtteranceNow() },
                    onBeginPushToTalk = { app.voiceSessionController.beginPushToTalk() },
                    onEndPushToTalk = { app.voiceSessionController.endPushToTalk() },
                    onSelectVoiceInputMode = { mode ->
                        app.voiceSessionController.setInputMode(mode)
                        scope.launch { app.settingsRepository.setVoiceInputMode(mode.name) }
                    },
                    onSelectVoiceVadSpeed = { speed ->
                        app.voiceSessionController.setVadSpeed(speed)
                        scope.launch { app.settingsRepository.setVoiceVadSpeed(speed.name) }
                    },
                    onToggleVoiceEarcons = {
                        val next = !app.voiceSessionController.state.value.earconsEnabled
                        app.voiceSessionController.setEarconsEnabled(next)
                        scope.launch { app.settingsRepository.setVoiceEarconsEnabled(next) }
                    },
                    thinkingVerbosity = settings.thinkingVerbosity,
                    toolCallVerbosity = settings.toolCallVerbosity,
                    toolCallLayout = settings.toolCallLayout,
                    toolCallsExpandedByDefault = settings.toolCallsExpandedByDefault,
                    onSelectThinkingVerbosity = { verbosity ->
                        scope.launch { app.settingsRepository.setThinkingVerbosity(verbosity) }
                    },
                    onSelectToolCallVerbosity = { verbosity ->
                        scope.launch { app.settingsRepository.setToolCallVerbosity(verbosity) }
                    },
                    onSelectToolCallLayout = { layout ->
                        scope.launch { app.settingsRepository.setToolCallLayout(layout) }
                    },
                    onSelectToolCallsExpandedByDefault = { expanded ->
                        scope.launch { app.settingsRepository.setToolCallsExpandedByDefault(expanded) }
                    },
                    onToggleDictation = { toggleComposerDictation() },
                    onToggleReadAloudPause = { app.readAloudController.togglePauseResume() },
                    onStopReadAloud = { app.readAloudController.stop() },
                    onRunConnectionDiagnostics = shellViewModel::runConnectionDiagnostics,
                    onCheckUndelivered = shellViewModel::checkUndeliveredPrompt,
                    onResendUndelivered = shellViewModel::resendUndeliveredPrompt,
                    onEditUndelivered = shellViewModel::editUndeliveredPrompt,
                    onExpandVoiceStage = { shellViewModel.setDockState(LiveDockState.FULL_VOICE_STAGE) },
                    onCollapseVoiceStage = { shellViewModel.setDockState(LiveDockState.ACTIVE_MINI_BAR) },
                    onToggleMute = {
                        startService(
                            Intent(this, HermesVoiceService::class.java)
                                .setAction(HermesVoiceService.ACTION_TOGGLE_MUTE)
                        )
                    },
                    onEndVoice = {
                        shellViewModel.setDockState(LiveDockState.TEXT_COMPOSER)
                        startService(
                            Intent(this, HermesVoiceService::class.java)
                                .setAction(HermesVoiceService.ACTION_STOP_VOICE)
                        )
                    },
                    onToggleInlineVoiceKeyboard = shellViewModel::toggleInlineVoiceKeyboard,
                    onSelectAudioRoute = { routeId ->
                        app.voiceSessionController.selectAudioRoute(routeId)
                    },
                    onOpenWorkspaceHub = shellViewModel::openWorkspaceHub,
                    onNavigateWorkspace = shellViewModel::navigateToWorkspace,
                    onNavigateBackWorkspace = shellViewModel::navigateBackWorkspace,
                    onToggleRightContextPane = shellViewModel::toggleRightContextPane,
                    onSelectContextPaneTab = shellViewModel::selectContextPaneTab,
                    onSelectThemeSource = { src ->
                        scope.launch { app.settingsRepository.setThemeSource(src) }
                    },
                    onSelectThemePolarity = { pol ->
                        scope.launch { app.settingsRepository.setThemePolarity(pol) }
                    },
                    onSelectPreviewSkin = shellViewModel::previewSkin,
                    pureBlackOled = settings.pureBlackOled,
                    flatNoGlow = settings.flatNoGlow,
                    uiDesignStyle = settings.uiDesignStyle,
                    hapticsEnabled = settings.hapticsEnabled,
                    onTogglePureBlackOled = { enabled ->
                        scope.launch { app.settingsRepository.setPureBlackOled(enabled) }
                    },
                    onToggleFlatNoGlow = { enabled ->
                        scope.launch { app.settingsRepository.setFlatNoGlow(enabled) }
                    },
                    onSelectUiDesignStyle = { style ->
                        scope.launch { app.settingsRepository.setUiDesignStyle(style) }
                    },
                    onToggleHapticsEnabled = { enabled ->
                        scope.launch { app.settingsRepository.setHapticsEnabled(enabled) }
                    },
                    hideComposerMic = settings.hideComposerMic,
                    onToggleHideComposerMic = { enabled ->
                        scope.launch { app.settingsRepository.setHideComposerMic(enabled) }
                    },
                    notifyChatTurnEnd = settings.notifyChatTurnEnd,
                    cronNotificationMode = settings.cronNotificationMode,
                    onToggleNotifyChatTurnEnd = { enabled ->
                        com.hermes.android.push.NotificationPreferencesStore.setChatTurnEndEnabled(this, enabled)
                        scope.launch { app.settingsRepository.setNotifyChatTurnEnd(enabled) }
                    },
                    onSelectCronNotificationMode = { mode ->
                        com.hermes.android.push.NotificationPreferencesStore.setCronNotificationMode(this, mode)
                        scope.launch { app.settingsRepository.setCronNotificationMode(mode) }
                    },
                    onPairHost = shellViewModel::pairHost,
                    onLoginWithPassword = shellViewModel::loginWithPassword,
                    onClosePairing = {
                        shellViewModel.setPairingVisible(false)
                        shellViewModel.navigateToWorkspace(com.hermes.android.ui.state.WorkspaceDestination.HOME)
                    },
                    onSelectCompletion = shellViewModel::selectCompletionItem,
                    onRemoveAttachment = shellViewModel::removeAttachmentChip,
                    onQueuePrompt = shellViewModel::queueCurrentDraft,
                    onRefreshCommandCenter = shellViewModel::refreshCommandCenter,
                    onSelectSubagent = shellViewModel::selectSubagentForTail,
                    onSteerSubagent = shellViewModel::steerSubagent,
                    onInterruptSubagent = shellViewModel::interruptSubagent,
                    onKillProcess = shellViewModel::killBackgroundProcess,
                    onRefreshFilesAndGit = shellViewModel::refreshFilesAndGit,
                    onOpenWorkspaceFile = shellViewModel::openWorkspaceFile,
                    onOpenGitFileDiff = shellViewModel::openGitFileDiff,
                    onOpenArtifact = shellViewModel::openArtifact,
                    onDismissDiffOrPreview = shellViewModel::dismissFilePreviewOrDiff,
                    onToggleSoftWrapDiffs = shellViewModel::toggleSoftWrapDiffs,
                    onCopyText = { text ->
                        app.clipboardManager.setPrimaryClip(ClipData.newPlainText("Hermes", text))
                    },
                    onRefreshStarmap = shellViewModel::refreshStarmap,
                    onRefreshCron = shellViewModel::refreshCronJobs,
                    onCronAction = shellViewModel::triggerCronAction,
                    onRefreshSkillsMcp = shellViewModel::refreshSkillsMcpPlugins,
                    onToggleSkill = shellViewModel::toggleSkill,
                    onLockSkill = shellViewModel::lockSkill,
                    onToggleMcp = shellViewModel::toggleMcpServer,
                    onTestMcp = shellViewModel::testMcpServer,
                    onTogglePlugin = shellViewModel::togglePlugin,
                    onRefreshMemory = shellViewModel::refreshMemoryStatus,
                    onSelectMemoryProvider = shellViewModel::selectMemoryProvider,
                    onResetMemory = shellViewModel::resetMemory,
                    onRefreshConnectors = shellViewModel::refreshConnectorsAndWebhooks,
                    onToggleWebhook = shellViewModel::toggleWebhook,
                    onRefreshAnalytics = shellViewModel::refreshAnalytics,
                    onRegisterPushEndpoint = { endpoint ->
                        scope.launch {
                            val result = app.syncPushRegistrationIfPaired(endpoint)
                            val msg = result.getOrElse { err -> "Registration failed: ${err.message}" }
                            shellViewModel.updatePushRegistrationStatus(endpoint, msg)
                        }
                    },
                    onRequestUnifiedPushDistributor = {
                        val dispatched = FlavorPushTransport.requestDistributorRegistration(this)
                        val statusMsg = if (dispatched) {
                            "Requested ${FlavorPushTransport.DISPLAY_NAME} distributor registration"
                        } else {
                            "No ${FlavorPushTransport.DISPLAY_NAME} distributor found on this device"
                        }
                        shellViewModel.updatePushRegistrationStatus(
                            uiState.controlPlane.pushEndpoint,
                            statusMsg,
                        )
                    },
                    onDismissVoiceBanner = shellViewModel::dismissVoiceDisconnectedBanner,
                    onOpenModelPicker = shellViewModel::openModelPicker,
                    onDismissModelPicker = shellViewModel::dismissModelPicker,
                    onSelectModel = shellViewModel::selectModelForChat,
                    onSelectReasoning = shellViewModel::selectReasoningForChat,
                    onToggleStarModel = shellViewModel::toggleStarModel,
                    onReadAloud = { body ->
                        val title = uiState.activeSession?.title?.ifBlank { "Hermes Reply" } ?: "Hermes Reply"
                        app.speakMessageAloud(body, title = title)
                    },
                    onBranchMessage = shellViewModel::branchFromMessage,
                    onArchiveSession = shellViewModel::archiveSession,
                    onPinSession = shellViewModel::pinSession,
                    onDeleteSession = { sid -> shellViewModel.deleteSession(sid, openNewChatIfActive = true) },
                    onCompressSession = { shellViewModel.compressActiveSession() },
                    onOpenUsageModal = shellViewModel::openUsageModal,
                    onDismissUsageModal = shellViewModel::dismissUsageModal,
                    onRefreshUsageModal = shellViewModel::refreshSessionUsage,
                    onDismissChatActionBanner = shellViewModel::dismissChatActionBanner,
                    onDrawerOpened = {
                        shellViewModel.refreshRecentSessionsForActiveProfile()
                        shellViewModel.refreshGroupRooms()
                        shellViewModel.refreshProjects()
                    },
                    onOpenSkillDetail = shellViewModel::openSkillDetail,
                    onDismissSkillDetail = shellViewModel::dismissSkillDetail,
                    onRefreshHome = shellViewModel::refreshHomeOverview,
                    onRefreshKanban = { shellViewModel.refreshKanban() },
                    onSelectKanbanBoard = shellViewModel::selectKanbanBoard,
                    onToggleKanbanArchived = shellViewModel::toggleKanbanArchived,
                    onOpenKanbanTask = shellViewModel::openKanbanTask,
                    onDismissKanbanTask = shellViewModel::dismissKanbanTask,
                    onCreateKanbanTask = shellViewModel::createKanbanTask,
                    onMoveKanbanTaskStatus = shellViewModel::moveKanbanTaskStatus,
                    onReassignKanbanTask = shellViewModel::reassignKanbanTask,
                    onAddKanbanComment = shellViewModel::addKanbanComment,
                    onReclaimKanbanTask = shellViewModel::reclaimKanbanTask,
                    onDeleteKanbanTask = shellViewModel::deleteKanbanTask,
                    onDownloadHostMedia = shellViewModel::downloadHostMedia,
                    onPickPhotos = {
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    onPickFiles = {
                        filePickerLauncher.launch(arrayOf("*/*"))
                    },
                    onPasteClipboardImage = {
                        pasteImageFromClipboard()
                    },
                    onRetryPendingMessage = shellViewModel::retryPendingMessage,
                    onDiscardPendingMessage = shellViewModel::discardPendingMessage,
                    onMovePendingToNewChat = shellViewModel::movePendingMessageToNewChat,
                    onSetLockedProfile = shellViewModel::setLockedProfile,
                    onCreateCronJob = shellViewModel::createCronJob,
                    onUpdateCronJob = shellViewModel::updateCronJob,
                    onDeleteCronJob = shellViewModel::deleteCronJob,
                    onSaveSkillContent = shellViewModel::saveSkillContent,
                    onSearchSkillHub = shellViewModel::searchSkillsHub,
                    onInstallHubSkill = shellViewModel::installHubSkill,
                    onRefreshHostLogs = shellViewModel::refreshHostLogs,
                    onToggleSmartStart = shellViewModel::setSmartStartEnabled,
                    onChangeSmartStartInstruction = shellViewModel::setSmartStartInstruction,
                    onToggleSmartReplies = shellViewModel::setSmartRepliesEnabled,
                    onInstallSmartRepliesPlugin = shellViewModel::installSmartRepliesPlugin,
                    onUseSmartReply = shellViewModel::useSmartReply,
                    onDismissSmartReply = shellViewModel::dismissSmartReply,
                    onAddPassageComment = shellViewModel::addPassageComment,
                    onRemovePassageComment = shellViewModel::removePassageComment,
                    onClearPassageComments = shellViewModel::clearPassageComments,
                    onExplainPassage = shellViewModel::explainPassage,
                    onAskAsidePassage = shellViewModel::askAsideBtw,
                    onDismissAsideCard = shellViewModel::dismissAsideCard,
                    onDismissBackgroundTask = shellViewModel::dismissBackgroundTask,
                    onUpdateSessionControl = shellViewModel::updateSessionControl,
                    onRefreshRollbacks = shellViewModel::refreshRollbackCheckpoints,
                    onOpenRollbackDiff = shellViewModel::openRollbackDiff,
                    onRestoreRollback = shellViewModel::restoreRollbackCheckpoint,
                    onDismissRollbackDiff = shellViewModel::dismissRollbackDiff,
                    onRefreshCronRuns = shellViewModel::refreshCronRuns,
                    onAskAboutCronRun = shellViewModel::askAboutCronRun,
                    onContinueCronRun = shellViewModel::continueCronRunChat,
                    onReactMessage = shellViewModel::reactToAssistantMessage,
                    onSaveCloudflareAccess = shellViewModel::saveCloudflareAccess,
                    onImportClientCert = {
                        importClientCertLauncher.launch(arrayOf("application/x-pkcs12", "application/octet-stream", "*/*"))
                    },
                    onClearTransportAuth = shellViewModel::clearServerTransportAuth,
                    onExportEncryptedBackup = { pass ->
                        pendingExportPassphrase = pass
                        exportBackupLauncher.launch("diaktor-backup.diaktor")
                    },
                    onImportEncryptedBackup = {
                        importBackupLauncher.launch(arrayOf("application/octet-stream", "application/json", "*/*"))
                    },
                    canUndoBackupRestore = canUndoBackupRestore,
                    onUndoBackupRestore = {
                        scope.launch {
                            shellViewModel.undoLastBackupRestore()
                            canUndoBackupRestore = shellViewModel.hasUndoableBackupRestore()
                        }
                    },
                    onRefreshVaultLogins = shellViewModel::refreshVaultLogins,
                    onAddVaultLogin = shellViewModel::addVaultLogin,
                    onRemoveVaultLogin = shellViewModel::removeVaultLogin,
                    onClearVaultError = shellViewModel::clearVaultError,
                    onToggleInteractiveCards = shellViewModel::setInteractiveCardsEnabled,
                    onAgentScreenAction = shellViewModel::submitAgentScreenAction,
                    onOpenGroupRoom = shellViewModel::openGroupRoom,
                    onOpenCreateGroupRoom = shellViewModel::openCreateGroupRoomSheet,
                    onDismissCreateGroupRoom = shellViewModel::dismissCreateGroupRoomSheet,
                    onCreateGroupRoom = shellViewModel::createGroupRoom,
                    onGroupDraftChange = shellViewModel::updateGroupComposerDraft,
                    onSendGroupMessage = shellViewModel::sendGroupMessage,
                    onRetryPendingGroupSend = shellViewModel::retryPendingGroupSend,
                    onDismissPendingGroupSend = shellViewModel::dismissPendingGroupSend,
                    onRemoveGroupAttachment = shellViewModel::removeGroupAttachment,
                    onStopGroupRoom = shellViewModel::stopGroupRoom,
                    onContinueGroupDiscussion = shellViewModel::continueGroupDiscussion,
                    onApproveGroupTask = shellViewModel::approveGroupTask,
                    onRetryGroupTask = shellViewModel::retryGroupTask,
                    onDiscardGroupTask = shellViewModel::discardGroupTask,
                    onOpenGroupRoomSettings = shellViewModel::openGroupRoomSettings,
                    onDismissGroupRoomSettings = shellViewModel::dismissGroupRoomSettings,
                    onRenameGroupRoom = shellViewModel::renameGroupRoom,
                    onUpdateGroupRoomContext = shellViewModel::updateGroupRoomContext,
                    onDisbandGroupRoom = shellViewModel::disbandGroupRoom,
                    onDownloadGroupAttachment = shellViewModel::downloadGroupAttachment,
                    parityActions = remember(shellViewModel, botAvatarPickerLauncher, workspaceUploadLauncher) {
                        buildParityRoadmapActions(
                            onPickBotAvatar = {
                                botAvatarPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            onUploadWorkspaceFile = { targetDir ->
                                pendingWorkspaceUploadDir = targetDir
                                workspaceUploadLauncher.launch(arrayOf("*/*"))
                            },
                        )
                    },
                )

                // Dialog: Passphrase prompt for imported PKCS#12 client certificate
                pendingCertImportBytes?.let { (certBytes, label) ->
                    var certPass by remember { mutableStateOf("") }
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { pendingCertImportBytes = null },
                        title = { androidx.compose.material3.Text("Unlock Client Certificate") },
                        text = {
                            androidx.compose.foundation.layout.Column(
                                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)
                            ) {
                                androidx.compose.material3.Text("File: $label")
                                androidx.compose.material3.OutlinedTextField(
                                    value = certPass,
                                    onValueChange = { certPass = it },
                                    singleLine = true,
                                    label = { androidx.compose.material3.Text("Certificate passphrase (optional)") },
                                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                                )
                            }
                        },
                        confirmButton = {
                            androidx.compose.material3.Button(
                                onClick = {
                                    val p = certPass
                                    pendingCertImportBytes = null
                                    shellViewModel.saveClientCertificate(certBytes, p, label)
                                }
                            ) {
                                androidx.compose.material3.Text("Import")
                            }
                        },
                        dismissButton = {
                            androidx.compose.material3.TextButton(onClick = { pendingCertImportBytes = null }) {
                                androidx.compose.material3.Text("Cancel")
                            }
                        },
                    )
                }

                // Dialog: Passphrase prompt to decrypt imported backup & compute diff preview
                pendingBackupImportBytes?.let { encBytes ->
                    var importPass by remember { mutableStateOf("") }
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = {
                            pendingBackupImportBytes = null
                            backupImportError = null
                        },
                        title = { androidx.compose.material3.Text("Decrypt Backup") },
                        text = {
                            androidx.compose.foundation.layout.Column(
                                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)
                            ) {
                                androidx.compose.material3.OutlinedTextField(
                                    value = importPass,
                                    onValueChange = {
                                        importPass = it
                                        backupImportError = null
                                    },
                                    singleLine = true,
                                    label = { androidx.compose.material3.Text("Backup passphrase") },
                                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                                )
                                backupImportError?.let { err ->
                                    androidx.compose.material3.Text(
                                        text = err,
                                        color = androidx.compose.material3.MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        },
                        confirmButton = {
                            androidx.compose.material3.Button(
                                onClick = {
                                    val pass = importPass
                                    scope.launch {
                                        val res = shellViewModel.previewEncryptedBackup(encBytes, pass)
                                        res.onSuccess { preview ->
                                            pendingBackupImportBytes = null
                                            backupImportError = null
                                            pendingBackupDiffPreview = preview
                                        }.onFailure { err ->
                                            backupImportError = err.message ?: "Wrong passphrase or corrupted backup."
                                        }
                                    }
                                },
                                enabled = importPass.isNotEmpty(),
                            ) {
                                androidx.compose.material3.Text("Preview Changes")
                            }
                        },
                        dismissButton = {
                            androidx.compose.material3.TextButton(
                                onClick = {
                                    pendingBackupImportBytes = null
                                    backupImportError = null
                                }
                            ) {
                                androidx.compose.material3.Text("Cancel")
                            }
                        },
                    )
                }

                // Dialog: Pre-Restore Diff Preview
                pendingBackupDiffPreview?.let { preview ->
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { pendingBackupDiffPreview = null },
                        title = { androidx.compose.material3.Text("Review Backup Restore") },
                        text = {
                            androidx.compose.foundation.layout.Column(
                                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)
                            ) {
                                if (preview.serversToAdd.isNotEmpty()) {
                                    androidx.compose.material3.Text("Servers to add: ${preview.serversToAdd.joinToString(", ")}")
                                }
                                if (preview.serversToUpdate.isNotEmpty()) {
                                    androidx.compose.material3.Text("Servers to update: ${preview.serversToUpdate.joinToString(", ")}")
                                }
                                if (preview.changedSettings.isNotEmpty()) {
                                    androidx.compose.material3.Text("Settings changes:\n• " + preview.changedSettings.joinToString("\n• "))
                                } else if (preview.serversToAdd.isEmpty() && preview.serversToUpdate.isEmpty()) {
                                    androidx.compose.material3.Text("Backup matches your current settings.")
                                }
                                androidx.compose.material3.Text(
                                    text = "Note: Device tokens are excluded for security; re-pair restored hosts if needed.",
                                    style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                                )
                            }
                        },
                        confirmButton = {
                            androidx.compose.material3.Button(
                                onClick = {
                                    val payload = preview.payload
                                    pendingBackupDiffPreview = null
                                    scope.launch {
                                        shellViewModel.applyEncryptedBackup(payload)
                                        canUndoBackupRestore = shellViewModel.hasUndoableBackupRestore()
                                    }
                                }
                            ) {
                                androidx.compose.material3.Text("Restore")
                            }
                        },
                        dismissButton = {
                            androidx.compose.material3.TextButton(onClick = { pendingBackupDiffPreview = null }) {
                                androidx.compose.material3.Text("Cancel")
                            }
                        },
                    )
                }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        ApprovalWatchShortService.stop(this)
        if (::shellViewModel.isInitialized) {
            shellViewModel.onAppForegrounded()
        }
    }

    override fun onResume() {
        super.onResume()
        NotificationActionRegistry.isAppInForeground = true
        if (::appLockController.isInitialized) {
            appLockController.resume()
        }
    }

    override fun onPause() {
        NotificationActionRegistry.isAppInForeground = false
        if (::appLockController.isInitialized) {
            appLockController.pause()
        }
        super.onPause()
    }

    override fun onStop() {
        super.onStop()
        if (::appLockController.isInitialized) {
            appLockController.stop()
        }
        val app = application as HermesApplication
        app.appScope.launch {
            runCatching { app.databaseStore.onLifecyclePause() }
        }
        if (::shellViewModel.isInitialized) {
            shellViewModel.onAppBackgrounded()
            val st = shellViewModel.uiState.value
            if (!st.voiceState.isActive && (st.isGenerating || st.pendingLaneARequests.isNotEmpty())) {
                val summary = if (st.pendingLaneARequests.isNotEmpty()) {
                    "${st.pendingLaneARequests.size} pending approval(s) in ${st.activeProfileName}"
                } else {
                    "Hermes run active in ${st.activeProfileName}"
                }
                ApprovalWatchShortService.start(this, summary)
            }
        }
    }

    override fun onDestroy() {
        if (::appLockController.isInitialized) {
            appLockController.destroy()
        }
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        dispatchOrQueueLaunchIntent(intent)
    }

    private fun dispatchOrQueueLaunchIntent(intent: Intent?) {
        if (intent == null) return
        if (::appLockController.isInitialized && appLockController.session.policy.blocked) {
            pendingLockedLaunchIntent.value = Intent(intent)
            clearConsumedLaunchIntent()
            return
        }
        handleLaunchIntent(intent)
    }

    private fun clearConsumedLaunchIntent() {
        setIntent(Intent(this, MainActivity::class.java))
    }

    private fun handleLaunchIntent(intent: Intent?) {
        val app = application as HermesApplication
        when (intent?.action) {
            DiaktorLaunchIntents.ACTION_OPEN_SHARED_DRAFT -> {
                clearConsumedLaunchIntent()
                app.consumeSharedDraft()?.let { shared ->
                    shellViewModel.applySharedDraft(shared)
                }
                return
            }
            DiaktorLaunchIntents.ACTION_LAUNCH_NEW_CHAT -> {
                clearConsumedLaunchIntent()
                shellViewModel.createNewChat(carryDraft = null)
                return
            }
            DiaktorLaunchIntents.ACTION_OPEN_SESSION -> {
                val profile = intent.getStringExtra(DiaktorLaunchIntents.EXTRA_PROFILE_NAME)
                val sessionId = intent.getStringExtra(DiaktorLaunchIntents.EXTRA_SESSION_ID)
                clearConsumedLaunchIntent()
                if (!profile.isNullOrBlank() || !sessionId.isNullOrBlank()) {
                    shellViewModel.openNotificationTarget(profile, sessionId)
                }
                return
            }
            DiaktorLaunchIntents.ACTION_START_VOICE_STAGE -> {
                clearConsumedLaunchIntent()
                val micGranted = hasRecordAudioPermission()
                shellViewModel.handleVoiceShortcutLaunch(micPermissionGranted = micGranted)
                if (micGranted) {
                    startLiveVoiceForeground()
                } else {
                    pendingVoiceLaunchPermissionRequest.value = true
                }
                return
            }
        }
        val pushProfile = intent?.getStringExtra(HermesPushProcessor.EXTRA_PROFILE)
        val pushSession = intent?.getStringExtra(HermesPushProcessor.EXTRA_SESSION_ID)
        if (!pushProfile.isNullOrBlank() || !pushSession.isNullOrBlank()) {
            clearConsumedLaunchIntent()
            shellViewModel.openNotificationTarget(pushProfile, pushSession)
        }
    }

    private fun hasRecordAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun pasteImageFromClipboard() {
        val app = application as HermesApplication
        val clip = app.clipboardManager.primaryClip
        val uris = if (clip != null) {
            (0 until clip.itemCount).mapNotNull { idx -> clip.getItemAt(idx).uri }
        } else {
            emptyList()
        }
        if (uris.isEmpty()) {
            Toast.makeText(this, "No image found on clipboard", Toast.LENGTH_SHORT).show()
            return
        }
        importAttachmentsFromUris(uris, requireImage = true, successLabel = "Pasted image to composer")
    }

    private fun importAttachmentsFromUris(
        uris: List<Uri>,
        requireImage: Boolean,
        successLabel: String?,
    ) {
        val app = application as HermesApplication
        app.appScope.launch(Dispatchers.IO) {
            val imported = mutableListOf<com.hermes.android.os.SharedAttachment>()
            var lastError: String? = null
            for (uri in uris.take(com.hermes.android.os.SharePayloadExtractor.MAX_SHARED_FILES)) {
                app.pastedImageStore.importUri(uri, requireImage = requireImage)
                    .onSuccess { imported += it }
                    .onFailure { err -> lastError = err.message }
            }
            withContext(Dispatchers.Main) {
                if (imported.isNotEmpty() && ::shellViewModel.isInitialized) {
                    shellViewModel.attachLocalFiles(imported, bannerMessage = successLabel)
                } else if (!lastError.isNullOrBlank()) {
                    Toast.makeText(applicationContext, lastError, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun startLiveVoiceForeground(
        overrideProfileName: String? = null,
        overrideDisplayName: String? = null,
    ) {
        val app = application as HermesApplication
        val st = shellViewModel.uiState.value
        val profileName = overrideProfileName ?: st.effectiveVoiceProfileName
        val displayName = overrideDisplayName
            ?: st.effectiveVoiceProfile?.displayName?.ifBlank { profileName }
            ?: "Hermes Voice"
        val isAlreadyActive = app.voiceSessionController.state.value.isActive
        if (!isAlreadyActive) {
            app.prepareNewVoiceCall(profileName)
            shellViewModel.prepareForNewVoiceCall(profileName)
        }
        app.ensureVoiceRuntimeAttached()
        shellViewModel.dismissVoiceDisconnectedBanner()
        shellViewModel.setDockState(LiveDockState.FULL_VOICE_STAGE)
        val startIntent = Intent(this, HermesVoiceService::class.java).apply {
            action = HermesVoiceService.ACTION_START_VOICE
            putExtra(HermesVoiceService.EXTRA_SESSION_ID, app.activeVoiceSessionId)
            putExtra(HermesVoiceService.EXTRA_DISPLAY_NAME, displayName)
        }
        ContextCompat.startForegroundService(this, startIntent)
    }

    private fun dispatchVoiceCurtainIntent(active: Boolean) {
        if (!::shellViewModel.isInitialized) return
        if (!shellViewModel.uiState.value.voiceState.isActive) return
        val action = if (active) {
            HermesVoiceService.ACTION_ENTER_PRIVACY_CURTAIN
        } else {
            HermesVoiceService.ACTION_EXIT_PRIVACY_CURTAIN
        }
        runCatching {
            startService(Intent(this, HermesVoiceService::class.java).setAction(action))
        }
    }

    private fun buildParityRoadmapActions(
        onPickBotAvatar: () -> Unit,
        onUploadWorkspaceFile: (targetDir: String) -> Unit,
    ): com.hermes.android.ui.state.ParityRoadmapActions = com.hermes.android.ui.state.ParityRoadmapActions(
        onCreateBot = shellViewModel::openCreateBotEditor,
        onEditBot = shellViewModel::openEditBotEditor,
        onDismissBotEditor = shellViewModel::closeBotEditor,
        onSaveBotEditor = shellViewModel::saveBotEditor,
        onPickBotAvatar = onPickBotAvatar,
        onRemoveBotAvatar = {
            val target = shellViewModel.uiState.value.parity.botEditor.profileName
            if (target.isNotBlank()) shellViewModel.removeBotAvatar(target)
        },
        onDeleteBotProfile = shellViewModel::deleteBotProfile,
        onStartFreshBotChat = shellViewModel::startFreshBotChat,
        onSelectProjectFilter = shellViewModel::selectProjectFilter,
        onCreateProject = shellViewModel::createProject,
        onRenameProject = shellViewModel::renameProject,
        onDeleteProject = shellViewModel::deleteProject,
        onMoveSessionWorkspace = shellViewModel::moveSessionToWorkspace,
        onEditQueuedPrompt = shellViewModel::editQueuedPrompt,
        onSteerQueuedPrompt = shellViewModel::steerQueuedPrompt,
        onEditSentMessage = shellViewModel::editAndResendSentMessage,
        onRegenerateMessage = shellViewModel::regenerateFromMessage,
        onGitStage = shellViewModel::gitStageFile,
        onGitUnstage = shellViewModel::gitUnstageFile,
        onGitRevert = shellViewModel::gitRevertFile,
        onGitCommit = shellViewModel::gitCommit,
        onGitPush = shellViewModel::gitPush,
        onGitCreatePr = shellViewModel::gitCreatePr,
        onGitSwitchBranch = shellViewModel::gitSwitchBranch,
        onWriteWorkspaceFile = shellViewModel::writeWorkspaceFile,
        onCreateWorkspaceFolder = shellViewModel::createWorkspaceDirectory,
        onDeleteWorkspacePath = shellViewModel::deleteWorkspacePath,
        onUploadWorkspaceFile = onUploadWorkspaceFile,
        onSetSessionCwd = shellViewModel::setActiveSessionCwd,
        onRefreshHostConfig = shellViewModel::refreshHostConfig,
        onUpdateHostConfigField = shellViewModel::updateHostConfigField,
        onSaveHostConfigRawYaml = shellViewModel::saveHostConfigRawYaml,
        onSaveHostEnvVar = shellViewModel::saveHostEnvVar,
        onDeleteHostEnvVar = shellViewModel::deleteHostEnvVar,
        onToggleFastMode = shellViewModel::setFastMode,
        onLockClarifyAnswer = shellViewModel::lockLaneAClarifyAnswer,
        onDismissGatewayNotice = shellViewModel::dismissGatewayNotice,
        onToggleShortAnswers = shellViewModel::setShortAnswersEnabled,
        onUpdateReadingPreferences = shellViewModel::updateReadingPreferences,
        onResetReadingPreferences = shellViewModel::resetReadingPreferences,
        onSaveCustomTheme = shellViewModel::saveCustomTheme,
        onDeleteCustomTheme = shellViewModel::deleteCustomTheme,
        onRefreshWatches = {
            shellViewModel.refreshConnectedWatches(this)
        },
        onSendWatchHandoff = { nodeId, watchName, optionalPairCode ->
            shellViewModel.sendWatchPairHandoff(
                context = this,
                nodeId = nodeId,
                watchName = watchName,
                optionalPairCode = optionalPairCode,
            )
        },
        onLoginWithOidc = { url, providerHint, allowLan ->
            shellViewModel.loginWithOidcLoopback(
                endpointUrl = url,
                providerHint = providerHint,
                allowInsecureLan = allowLan,
                launchBrowser = { authUrl ->
                    com.hermes.android.security.OidcLoopbackAuth.launchCustomTab(this, authUrl)
                },
            )
        },
    )

    private fun resolveSafDisplayName(uri: Uri, fallback: String): String {
        val queried = runCatching {
            contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else null
            }
        }.getOrNull()
        val raw = queried?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: fallback
        return com.hermes.android.os.SharePayloadExtractor.sanitizeFileName(raw).ifBlank { fallback }
    }

    private fun readBoundedUriBytes(uri: Uri, maxBytes: Int): Result<ByteArray> = runCatching {
        val stream = contentResolver.openInputStream(uri)
            ?: throw java.io.IOException("Unable to open selected file")
        stream.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0L
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                total += read
                if (total > maxBytes) {
                    val mb = maxBytes / (1024 * 1024)
                    throw IllegalArgumentException("Selected file exceeds $mb MB limit")
                }
                out.write(buf, 0, read)
            }
            out.toByteArray()
        }
    }
}
