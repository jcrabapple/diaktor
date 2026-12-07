package com.hermes.android.ui

import android.graphics.Bitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.hermes.android.database.entity.ProfileEntity
import com.hermes.android.database.entity.SessionEntity
import com.hermes.android.database.entity.TimelineItemEntity
import com.hermes.android.os.DiaktorAssistantOverlay
import com.hermes.android.protocol.model.ConfigSchemaField
import com.hermes.android.protocol.model.ConfigSchemaResponse
import com.hermes.android.protocol.model.EnvVarRow
import com.hermes.android.protocol.model.GitChangedFile
import com.hermes.android.protocol.model.GitStatusResponse
import com.hermes.android.protocol.model.NotificationShowPayload
import com.hermes.android.protocol.model.NousUsageBar
import com.hermes.android.protocol.model.NousUsageDollars
import com.hermes.android.protocol.model.ProjectTreeNode
import com.hermes.android.protocol.model.SessionAccountUsage
import com.hermes.android.protocol.model.WorkspaceFileEntry
import com.hermes.android.push.Android16LiveUpdateNotifier
import com.hermes.android.security.OidcLoopbackAuth
import com.hermes.android.ui.controlplane.BotAvatarEncoder
import com.hermes.android.ui.controlplane.BotEditorBottomSheet
import com.hermes.android.ui.controlplane.HostConfigScreen
import com.hermes.android.ui.controlplane.buildNestedConfigPatch
import com.hermes.android.ui.controlplane.resolveNestedJson
import com.hermes.android.ui.dock.ModelPickerBottomSheet
import com.hermes.android.ui.pairing.PairingMode
import com.hermes.android.ui.pairing.PairingScreen
import com.hermes.android.ui.shell.InstrumentDeckShell
import com.hermes.android.ui.shell.InstrumentDeckTimeline
import com.hermes.android.ui.shell.PendingMessagesModalSheet
import com.hermes.android.ui.shell.SessionAndBotRosterContent
import com.hermes.android.ui.state.BotEditorUiState
import com.hermes.android.ui.state.HermesShellUiState
import com.hermes.android.ui.state.HostConfigUiState
import com.hermes.android.ui.state.ModelChoiceItem
import com.hermes.android.ui.state.ParityRoadmapUiState
import com.hermes.android.ui.state.PendingMessageEntry
import com.hermes.android.ui.state.ProjectsUiState
import com.hermes.android.ui.theme.HermesTheme
import com.hermes.android.ui.workspace.FilesAndGitScreen
import com.hermes.android.ui.workspace.FilesGitUiState
import java.io.ByteArrayOutputStream
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-mdpi")
class ParityRoadmapUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun p3_botEditorSheetSavesProfileAndAvatarEncoderProducesSquarePngDataUrl() {
        val rawBmp = Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888)
        val out = ByteArrayOutputStream()
        rawBmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        val encoded = BotAvatarEncoder.encodeSquareAvatarDataUrl(out.toByteArray(), sizePx = 128)
        assertNotNull(encoded)
        assertTrue(encoded!!.startsWith("data:image/png;base64,"))
        val decoded = BotAvatarEncoder.decodeDataUrlBitmap(encoded)
        assertNotNull(decoded)
        assertEquals(128, decoded!!.width)
        assertEquals(128, decoded.height)

        var savedName = ""
        var savedSoul = ""
        var savedClone: String? = null
        composeRule.setContent {
            HermesTheme {
                BotEditorBottomSheet(
                    state = BotEditorUiState(isOpen = true, isCreateMode = true),
                    existingProfileNames = listOf("default", "coder"),
                    onDismiss = {},
                    onSave = { name, _, soul, _, _, clone ->
                        savedName = name
                        savedSoul = soul
                        savedClone = clone
                    },
                    onPickAvatar = {},
                    onRemoveAvatar = {},
                    onDeleteProfile = {},
                )
            }
        }
        composeRule.onNodeWithTag("bot_editor_name_input").performTextInput("ops-bot")
        composeRule.onNodeWithTag("bot_editor_clone_coder").performClick()
        composeRule.onNodeWithTag("bot_editor_soul_input").performTextInput("# Ops\nKeep deploys safe.")
        composeRule.onNodeWithTag("bot_editor_save_button").performClick()

        assertEquals("ops-bot", savedName)
        assertEquals("coder", savedClone)
        assertTrue(savedSoul.contains("Keep deploys safe."))
    }

    @Test
    fun p4_drawerShowsProjectChipsAndFiltersSessions() {
        var selectedProject: String? = null
        var createdProjectName = ""
        val sessions = listOf(
            SessionEntity(
                serverId = "s1",
                profileName = "default",
                sessionId = "sess-a",
                title = "Alpha Chat",
                lastActiveAt = System.currentTimeMillis(),
            ),
            SessionEntity(
                serverId = "s1",
                profileName = "default",
                sessionId = "sess-b",
                title = "Beta Chat",
                lastActiveAt = System.currentTimeMillis(),
            ),
        )
        composeRule.setContent {
            HermesTheme {
                SessionAndBotRosterContent(
                    activeServer = null,
                    profiles = listOf(ProfileEntity(serverId = "s1", name = "default", displayName = "Default")),
                    activeProfileName = "default",
                    sessions = sessions,
                    activeSessionId = "sess-a",
                    searchQuery = "",
                    onSearchQueryChange = {},
                    onNewChat = {},
                    onSelectSession = {},
                    onOpenBotChat = {},
                    onOpenPairing = {},
                    onOpenSettings = {},
                    projectsState = ProjectsUiState(
                        projects = listOf(ProjectTreeNode(id = "proj-1", label = "Mobile", sessionCount = 1)),
                        selectedProjectId = "proj-1",
                        scopedSessionIds = setOf("sess-a"),
                    ),
                    onSelectProjectFilter = { selectedProject = it },
                    onCreateProject = { name, _, _ -> createdProjectName = name },
                )
            }
        }

        composeRule.onNodeWithTag("drawer_projects_row").assertIsDisplayed()
        composeRule.onNodeWithTag("project_chip_proj-1").assertIsDisplayed()
        composeRule.onNodeWithTag("drawer_session_row_sess-a").assertIsDisplayed()
        composeRule.onNodeWithTag("project_chip_all").performClick()
        assertEquals(null, selectedProject)

        composeRule.onNodeWithTag("project_chip_new").performClick()
        composeRule.onNodeWithTag("project_create_name_input").performTextInput("Backend")
        composeRule.onNodeWithTag("project_create_confirm_button").performClick()
        assertEquals("Backend", createdProjectName)
    }

    @Test
    fun p5_queuedPromptEditSteerAndTimelineEditRegenerateConfirmations() {
        var editedKey = ""
        var editedText = ""
        var steeredKey = ""
        composeRule.setContent {
            HermesTheme {
                PendingMessagesModalSheet(
                    entries = listOf(
                        PendingMessageEntry(
                            idempotencyKey = "adm-1",
                            sessionId = "sess-1",
                            profileName = "default",
                            text = "Initial prompt",
                            status = "queued",
                        )
                    ),
                    onRetry = {},
                    onDiscard = {},
                    onStartNewConversation = {},
                    onEditQueued = { k, t ->
                        editedKey = k
                        editedText = t
                    },
                    onSteerQueued = { steeredKey = it },
                    onDismiss = {},
                )
            }
        }
        composeRule.onNodeWithTag("pending_steer_adm-1").performClick()
        assertEquals("adm-1", steeredKey)

        composeRule.onNodeWithTag("pending_edit_adm-1").performClick()
        composeRule.onNodeWithTag("pending_edit_input").performTextInput(" updated")
        composeRule.onNodeWithTag("pending_edit_save_button").performClick()
        assertEquals("adm-1", editedKey)
        assertTrue(editedText.contains("updated"))
    }

    @Test
    fun p5_timelineRegenerateShowsTruncationConfirmation() {
        var regeneratedId = ""
        val items = listOf(
            TimelineItemEntity(serverId = "s1", profileName = "default", sessionId = "sess-1", itemId = "10", role = "user", content = "Hello", createdAt = 1L),
            TimelineItemEntity(serverId = "s1", profileName = "default", sessionId = "sess-1", itemId = "11", role = "assistant", content = "Hi there!", createdAt = 2L),
        )
        composeRule.setContent {
            HermesTheme {
                InstrumentDeckTimeline(
                    items = items,
                    activeModel = "gpt-5",
                    activeProfile = "Default",
                    horizontalPadding = 16.dp,
                    onStarterPrompt = {},
                    onStartVoice = {},
                    onEditSentMessage = { _, _ -> },
                    onRegenerateMessage = { regeneratedId = it.itemId },
                )
            }
        }
        composeRule.onNodeWithTag("user_message_edit_button").assertIsDisplayed()
        composeRule.onNodeWithTag("message_regenerate_button").performClick()
        composeRule.onNodeWithTag("timeline_regenerate_confirm").performClick()
        assertEquals("11", regeneratedId)
    }

    @Test
    fun p6_filesAndGitWriteActionsRenderAndConfirm() {
        var stagedFile = ""
        var committedMessage = ""
        var committedPush = false
        var createdDir = ""
        composeRule.setContent {
            HermesTheme {
                FilesAndGitScreen(
                    state = FilesGitUiState(
                        currentPath = "src",
                        entries = listOf(WorkspaceFileEntry(name = "Main.kt", path = "src/Main.kt", isDir = false, size = 512)),
                        gitStatus = GitStatusResponse(
                            branch = "main",
                            files = listOf(GitChangedFile(path = "src/Main.kt", status = "M", additions = 3, deletions = 1)),
                        ),
                    ),
                    softWrapDiffs = true,
                    onRefresh = {},
                    onOpenDirectory = {},
                    onOpenFile = {},
                    onOpenGitFileDiff = {},
                    onToggleSoftWrap = {},
                    onCopyText = {},
                    onDismissDiffOrPreview = {},
                    gitBranches = listOf("main", "feat/parity"),
                    onGitStage = { stagedFile = it },
                    onGitUnstage = {},
                    onGitRevert = {},
                    onGitCommit = { msg, push ->
                        committedMessage = msg
                        committedPush = push
                    },
                    onGitPush = {},
                    onGitCreatePr = {},
                    onGitSwitchBranch = {},
                    onCreateFolder = { createdDir = it },
                    onWriteFile = { _, _ -> },
                    onDeletePath = { _, _ -> },
                )
            }
        }

        // Create folder in Files tab
        composeRule.onNodeWithTag("files_action_mkdir").performClick()
        composeRule.onNodeWithTag("files_mkdir_input").performTextInput("utils")
        composeRule.onNodeWithTag("files_mkdir_confirm").performClick()
        assertEquals("src/utils", createdDir)

        // Stage & Commit in Git tab
        composeRule.onNodeWithTag("files_git_tab_git").performClick()
        composeRule.onNodeWithTag("git_stage_src/Main.kt").performClick()
        assertEquals("src/Main.kt", stagedFile)

        composeRule.onNodeWithTag("git_commit_button").performClick()
        composeRule.onNodeWithTag("git_commit_message_input").performTextInput("feat: parity")
        composeRule.onNodeWithTag("git_commit_push_confirm").performClick()
        assertEquals("feat: parity", committedMessage)
        assertTrue(committedPush)
    }

    @Test
    fun p7_hostConfigSchemaRawYamlAndEnvEditorWorkSafely() {
        val patch = buildNestedConfigPatch("agent.max_turns", JsonPrimitive(42))
        assertEquals(JsonPrimitive(42), resolveNestedJson(patch, "agent.max_turns"))

        var savedYaml = ""
        var savedEnvKey = ""
        var savedEnvVal = ""
        composeRule.setContent {
            HermesTheme {
                HostConfigScreen(
                    state = HostConfigUiState(
                        schema = ConfigSchemaResponse(
                            fields = listOf(
                                ConfigSchemaField(
                                    key = "agent.fast_mode",
                                    label = "Fast Mode",
                                    type = "boolean",
                                    category = "agent",
                                )
                            ),
                            categoryOrder = listOf("agent"),
                        ),
                        configValues = buildJsonObject { put("agent", buildJsonObject { put("fast_mode", false) }) },
                        rawYaml = "model:\n  default: claude-sonnet-4-6\n",
                        envVars = listOf(EnvVarRow(key = "OPENROUTER_API_KEY", isSet = true, masked = "sk-or-***")),
                    ),
                    activeProfileName = "default",
                    onRefresh = {},
                    onUpdateConfigField = { _, _ -> },
                    onSaveRawYaml = { savedYaml = it },
                    onSaveEnvVar = { k, v ->
                        savedEnvKey = k
                        savedEnvVal = v
                    },
                    onDeleteEnvVar = {},
                    onBack = {},
                )
            }
        }
        composeRule.onNodeWithTag("host_config_field_agent.fast_mode").assertIsDisplayed()

        // Raw YAML tab requires confirmation dialog before overwrite
        composeRule.onNodeWithTag("host_config_tab_yaml").performClick()
        composeRule.onNodeWithTag("host_config_raw_yaml_save").performClick()
        composeRule.onNodeWithTag("host_config_confirm_raw_save").performClick()
        assertTrue(savedYaml.contains("claude-sonnet-4-6"))

        // Env tab displays masked key and saves new env var
        composeRule.onNodeWithTag("host_config_tab_env").performClick()
        composeRule.onNodeWithTag("host_config_env_OPENROUTER_API_KEY").assertIsDisplayed()
        composeRule.onNodeWithTag("host_config_add_env_button").performClick()
        composeRule.onNodeWithTag("host_config_env_key_input").performTextInput("TAVILY_API_KEY")
        composeRule.onNodeWithTag("host_config_env_value_input").performTextInput("tvly-secret-123")
        composeRule.onNodeWithTag("host_config_env_save_button").performClick()
        assertEquals("TAVILY_API_KEY", savedEnvKey)
        assertEquals("tvly-secret-123", savedEnvVal)
    }

    @Test
    fun p8_modelPickerFastToggleAndQuotaBarsRender() {
        var fastToggledTo = false
        composeRule.setContent {
            HermesTheme {
                ModelPickerBottomSheet(
                    activeModel = "claude-sonnet-4-6",
                    activeProvider = "nous",
                    activeReasoningWire = "medium",
                    models = listOf(ModelChoiceItem("claude-sonnet-4-6", "Claude Sonnet 4.6", "nous", "Nous")),
                    starredModels = emptySet(),
                    isLoading = false,
                    onSelectModel = { _, _ -> },
                    onSelectReasoning = { _, _ -> },
                    onToggleStar = {},
                    fastModeEnabled = false,
                    onToggleFastMode = { fastToggledTo = it },
                    accountUsage = SessionAccountUsage(
                        lines = listOf("Active provider: Nous"),
                        nousUsage = NousUsageDollars(
                            planName = "Nous Pro",
                            renewsDisplay = "Renews in 12d",
                            planBar = NousUsageBar(spentUsd = 10.0, totalUsd = 50.0, remainingUsd = 40.0),
                        ),
                    ),
                    onDismiss = {},
                )
            }
        }
        composeRule.onNodeWithTag("model_picker_quota_card").assertIsDisplayed()
        composeRule.onNodeWithText("Nous Pro").assertIsDisplayed()
        composeRule.onNodeWithTag("model_picker_fast_toggle").performClick()
        assertTrue(fastToggledTo)
    }

    @Test
    fun p9_oidcPkceSessionAndGatewayNoticeBannerWork() {
        val pkce = OidcLoopbackAuth.generatePkceSession()
        assertTrue(pkce.codeVerifier.length >= 40)
        assertTrue(pkce.codeChallenge.length >= 40)
        assertFalse(pkce.codeChallenge.contains('='))
        val url = OidcLoopbackAuth.buildAuthorizeUrl(
            hostOrigin = "https://hermes.nousresearch.com",
            redirectUri = "http://127.0.0.1:41234/callback",
            pkce = pkce,
            providerHint = "nous",
        )
        assertTrue(url.contains("code_challenge_method=S256"))
        assertTrue(url.contains("provider=nous"))
        val parsed = OidcLoopbackAuth.parseCallbackQuery("GET /callback?code=abc123&state=${pkce.state} HTTP/1.1")
        assertEquals("abc123", parsed.code)
        assertEquals(pkce.state, parsed.state)

        var dismissedKey = ""
        composeRule.setContent {
            HermesTheme {
                InstrumentDeckShell(
                    state = HermesShellUiState(
                        activeWorkspaceDestination = null,
                        parity = ParityRoadmapUiState(
                            gatewayNotices = mapOf(
                                "update" to NotificationShowPayload(
                                    text = "Hermes host restarting in 30s",
                                    level = "warn",
                                    key = "update",
                                )
                            )
                        ),
                    ),
                    themeSource = com.hermes.android.ui.theme.ThemeSource.SYNC_WITH_SERVER,
                    themePolarity = com.hermes.android.ui.theme.ThemePolarity.DARK,
                    onSelectSession = {},
                    onOpenBotChat = {},
                    onNewChat = {},
                    onSearchQueryChange = {},
                    onDraftChange = {},
                    onSendDraft = {},
                    onStopGenerating = {},
                    onStartVoice = {},
                    onCollapseVoiceStage = {},
                    onExpandVoiceStage = {},
                    onEndVoice = {},
                    onToggleMute = {},
                    onToggleInlineVoiceKeyboard = {},
                    onSelectAudioRoute = {},
                    onRetryConnection = {},
                    onRespondLaneAApproval = { _, _, _ -> },
                    onRespondLaneAClarify = { _, _ -> },
                    onCancelLaneAClarify = {},
                    onLaneBCurtainLifecycle = {},
                    onLaneBFlagSecureChanged = {},
                    onSubmitLaneBSecret = { _, _ -> },
                    onCancelLaneBSecret = {},
                    onContinueGoneSession = {},
                    onDismissGoneSession = {},
                    onOpenWorkspaceHub = {},
                    onNavigateWorkspace = {},
                    onToggleRightContextPane = {},
                    onSelectContextPaneTab = {},
                    onSelectThemeSource = {},
                    onSelectThemePolarity = {},
                    onSelectPreviewSkin = {},
                    onPairHost = { _, _, _, _, _ -> error("unused") },
                    onClosePairing = {},
                    parityActions = com.hermes.android.ui.state.ParityRoadmapActions(
                        onDismissGatewayNotice = { dismissedKey = it },
                    ),
                )
            }
        }
        composeRule.onNodeWithTag("gateway_notice_update").assertIsDisplayed()
        composeRule.onNodeWithTag("gateway_notice_dismiss_update").performClick()
        assertEquals("update", dismissedKey)
    }

    @Test
    fun p9_pairingScreenShowsOidcButtonAndHermesCloudPreset() {
        composeRule.setContent {
            HermesTheme {
                PairingScreen(
                    onPairHost = { _, _, _, _, _ -> error("unused") },
                    onLoginWithOidc = { _, _, _ -> error("unused") },
                    onDone = {},
                    initialMode = PairingMode.PASSWORD_LOGIN,
                )
            }
        }
        composeRule.onNodeWithTag("pairing_oidc_browser_button").assertIsDisplayed()
        composeRule.onNodeWithTag("pairing_cloud_preset_nous-cloud").assertIsDisplayed()
    }

    @Test
    fun p10_digitalAssistantOverlayAndLiveUpdateNotificationWork() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val notif = Android16LiveUpdateNotifier.buildLiveTurnNotification(
            context = ctx,
            title = "Refactor auth",
            statusText = "Running pytest…",
            progressPercent = 60,
            sessionId = "sess-1",
            profileName = "default",
        )
        assertNotNull(notif)

        var voiceStarted = false
        var quickSent = ""
        composeRule.setContent {
            HermesTheme {
                DiaktorAssistantOverlay(
                    onStartVoice = { voiceStarted = true },
                    onSendQuickPrompt = { quickSent = it },
                    onDismiss = {},
                )
            }
        }
        composeRule.onNodeWithTag("assistant_start_voice").performClick()
        assertTrue(voiceStarted)

        composeRule.onNodeWithTag("assistant_quick_prompt_input").performTextInput("Summarize today's deploys")
        composeRule.onNodeWithTag("assistant_send_prompt").performClick()
        assertEquals("Summarize today's deploys", quickSent)
    }

    @Test
    fun auditRegressions_mermaidEscapingTexMathOidcBackupAndLiveUpdates() {
        // 1. Mermaid HTML uses JSON-escaped string (immune to `${...}` & `</script>` breakout) and DOM APIs
        val evilMermaid = "graph TD\nA[\${alert(1)}] --> B[</script><img src=x>]"
        val mermaidHtml = com.hermes.android.ui.chat.buildIsolatedPreviewHtml(
            kind = com.hermes.android.ui.chat.RichPreviewKind.MERMAID,
            source = evilMermaid,
            bgHex = "#101218",
            surfaceHex = "#181C24",
            fgHex = "#E6EDF3",
            mutedHex = "#8B949E",
            accentHex = "#7AA2F7",
            borderHex = "#30363D",
        )
        assertFalse("Must not use raw template literal for Mermaid source", mermaidHtml.contains("const raw = `"))
        assertFalse("Must not contain unescaped </script> inside JS string", mermaidHtml.contains("B[</script>"))
        assertTrue("Must disable RTCPeerConnection", mermaidHtml.contains("RTCPeerConnection"))

        // 2. SVG CSP omits script-src 'unsafe-inline'
        val svgHtml = com.hermes.android.ui.chat.buildIsolatedPreviewHtml(
            kind = com.hermes.android.ui.chat.RichPreviewKind.SVG,
            source = "<svg><circle r='10'/></svg>",
            bgHex = "#101218",
            surfaceHex = "#181C24",
            fgHex = "#E6EDF3",
            mutedHex = "#8B949E",
            accentHex = "#7AA2F7",
            borderHex = "#30363D",
        )
        assertFalse("SVG CSP must not allow script-src", svgHtml.contains("script-src"))

        // 3. TexMathRenderer preserves \inf and \top without corrupting prefix macros, and handles malformed \frac
        val mathOut = com.hermes.android.ui.chat.TexMathRenderer.renderUnicode("""\inf_x \top \in \to \frac{1} + \frac{a}{b}""")
        assertTrue("Expected \\inf preserved, got: $mathOut", mathOut.contains("\\inf"))
        assertTrue("Expected \\top preserved, got: $mathOut", mathOut.contains("\\top"))
        assertTrue("Expected \\in -> ∈, got: $mathOut", mathOut.contains("∈"))
        assertTrue("Expected \\to -> →, got: $mathOut", mathOut.contains("→"))
        assertTrue("Expected second valid \\frac expanded, got: $mathOut", mathOut.contains("a/b"))

        // 4. OIDC rejects non-http(s) authorize schemes and tolerates malformed percent-encoding
        var rejectedScheme = false
        try {
            OidcLoopbackAuth.buildAuthorizeUrl(
                hostOrigin = "javascript://evil.com",
                redirectUri = "http://127.0.0.1:12345/callback",
                pkce = OidcLoopbackAuth.generatePkceSession(),
            )
        } catch (_: IllegalArgumentException) {
            rejectedScheme = true
        }
        assertTrue("Non-HTTP(S) authorize URL must be rejected", rejectedScheme)
        val badPct = OidcLoopbackAuth.parseCallbackQuery("GET /callback?code=ok&error=%ZZbad HTTP/1.1")
        assertEquals("ok", badPct.code)

        // 5. EncryptedBackupCodec round-trips modelPresets & starredModels and rejects unknown KDF
        val backup = com.hermes.android.security.EncryptedBackupCodec.DiaktorBackupPayload(
            settings = com.hermes.android.security.EncryptedBackupCodec.BackupSettingsSnapshot(
                modelPresets = mapOf("claude-sonnet" to com.hermes.android.ui.state.ModelPreset("high", true)),
                starredModels = setOf("claude-sonnet", "gpt-5"),
            )
        )
        val enc = com.hermes.android.security.EncryptedBackupCodec.encrypt(backup, "strong-passphrase")
        val dec = com.hermes.android.security.EncryptedBackupCodec.decrypt(enc, "strong-passphrase").getOrThrow()
        assertEquals(backup.settings.modelPresets, dec.settings.modelPresets)
        assertEquals(backup.settings.starredModels, dec.settings.starredModels)
        val badKdfBytes = String(enc).replace("PBKDF2WithHmacSHA256", "PBKDF2WithHmacSHA1").toByteArray()
        assertTrue("Mismatched KDF must be rejected", com.hermes.android.security.EncryptedBackupCodec.decrypt(badKdfBytes, "strong-passphrase").isFailure)

        // 6. Live Update notification redacts bearer tokens & uses v2 silent default channel
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val notif = Android16LiveUpdateNotifier.buildLiveTurnNotification(
            context = ctx,
            title = "Deploy with sk-secret1234567890abcdef123456",
            statusText = "Bearer eyJhbGciOiJIUzI1NiJ9.payload.sig",
            progressPercent = null,
            sessionId = "sess-42",
            profileName = "ops",
        )
        val extras = notif.extras
        assertFalse(extras.getCharSequence(android.app.Notification.EXTRA_TEXT).toString().contains("eyJhbGci"))
        assertEquals("hermes_live_turns_v2", Android16LiveUpdateNotifier.CHANNEL_ID_LIVE_TURNS)
    }
}
