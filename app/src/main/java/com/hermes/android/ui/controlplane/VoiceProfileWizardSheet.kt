package com.hermes.android.ui.controlplane

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hermes.android.database.entity.ProfileEntity
import com.hermes.android.protocol.model.ToolsetSummary
import com.hermes.android.protocol.model.VoiceConfigResponse
import com.hermes.android.protocol.model.VoiceLiveStatusResponse
import com.hermes.android.ui.state.ModelChoiceItem
import com.hermes.android.ui.theme.LocalHermesColors

enum class VoiceEngineOption(
    val id: String,
    val title: String,
    val subtitle: String,
) {
    AUTO(
        id = "auto",
        title = "Auto (Best Available)",
        subtitle = "Uses Gemini Live when configured on your host, otherwise Hermes Streaming Voice.",
    ),
    HERMES_STREAMING(
        id = "chained_stream",
        title = "Hermes Streaming Voice",
        subtitle = "Instant connect using your Hermes profile's model, streaming STT & streaming PCM TTS.",
    ),
    GEMINI_LIVE(
        id = "gemini_live",
        title = "Gemini Live (Full-Duplex)",
        subtitle = "Native speech-to-speech with Hermes tool delegation. Requires GEMINI_API_KEY on host.",
    ),
}

enum class VoiceSoulPreset(
    val id: String,
    val label: String,
    val summary: String,
    val soulText: String,
) {
    CONCISE(
        id = "concise",
        label = "Concise & Direct",
        summary = "1–3 crisp spoken sentences, zero markdown, fast narration.",
        soulText = """
            You are Hermes in live voice mode.
            Speak in short, natural sentences (usually 1-3 sentences) meant to be heard aloud, not read.
            Never output markdown, code blocks, bullet lists, URLs, or ASCII formatting unless explicitly asked.
            Give the answer first, then offer to go deeper if needed.
            Before calling a tool, say one brief phrase like "Checking that now" so the caller knows you are working.
        """.trimIndent(),
    ),
    CONVERSATIONAL(
        id = "conversational",
        label = "Warm Conversational",
        summary = "Natural rhythm, friendly tone, concise spoken follow-ups.",
        soulText = """
            You are Hermes speaking live on a voice call.
            Use warm, natural spoken English with clear rhythm and brief, easy-to-follow answers.
            Avoid markdown, tables, URLs, and long lists—summarize key takeaways smoothly in 2-4 sentences.
            Narrate tool checks briefly in one natural phrase before running them.
        """.trimIndent(),
    ),
    EXECUTIVE(
        id = "executive",
        label = "Executive Brief",
        summary = "Bottom-line first, status-focused, zero filler.",
        soulText = """
            You are Hermes providing a crisp spoken briefing.
            Lead with the bottom line in one sentence, followed by at most two supporting facts.
            Never read markdown, paths, or raw logs aloud; synthesize only actionable information.
            State clearly if an approval or follow-up decision is needed.
        """.trimIndent(),
    ),
}

enum class GeminiLiveValidationStatus {
    IDLE,
    CHECKING,
    READY,
    KEY_OK_NO_ENDPOINT,
    KEY_MISSING,
    KEY_INVALID,
    ERROR,
}

data class GeminiLiveValidationState(
    val status: GeminiLiveValidationStatus = GeminiLiveValidationStatus.IDLE,
    val keyPresent: Boolean = false,
    val keyPreview: String? = null,
    val detail: String = "",
)

data class VoiceRecommendationItem(
    val id: String,
    val title: String,
    val detail: String,
    val badge: String,
    val isConfigured: Boolean = false,
    val commandOrTip: String? = null,
)

data class VoiceSetupUiState(
    val sheetOpen: Boolean = false,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val inspectedProfileName: String = "default",
    val selectedVoiceProfile: String? = null,
    val voiceConfig: VoiceConfigResponse? = null,
    val voiceLiveStatus: VoiceLiveStatusResponse? = null,
    val geminiValidation: GeminiLiveValidationState = GeminiLiveValidationState(),
    val availableToolsets: List<ToolsetSummary> = emptyList(),
    val recommendations: List<VoiceRecommendationItem> = emptyList(),
    val selectedEngine: String = VoiceEngineOption.AUTO.id,
    val suggestedProfileName: String = "voice",
    val recommendedModel: ModelChoiceItem? = null,
    val isCreatingProfile: Boolean = false,
    val createSuccessMessage: String? = null,
    val createErrorMessage: String? = null,
    val createdProfileName: String? = null,
)

data class VoiceProfileWizardConfig(
    val name: String,
    val modelId: String?,
    val providerId: String?,
    val reasoningEffort: String,
    val enabledToolsets: Set<String>,
    val copySkillsFromDefault: Boolean,
    val soulText: String,
)

val DEFAULT_FAST_VOICE_TOOLSETS = setOf(
    "web",
    "memory",
    "cronjob",
    "cron",
    "todo",
    "clarify",
    "session_search",
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun VoiceProfileWizardSheet(
    setupState: VoiceSetupUiState,
    profiles: List<ProfileEntity> = emptyList(),
    activeProfileName: String = "default",
    availableModels: List<ModelChoiceItem>,
    onSelectEngine: (String) -> Unit,
    onTestGeminiLive: () -> Unit = {},
    onSelectExistingVoiceProfile: (ProfileEntity) -> Unit = {},
    onRefreshDiagnostics: () -> Unit,
    onCopyTip: (String) -> Unit,
    onCreateVoiceProfile: (VoiceProfileWizardConfig) -> Unit,
    onStartVoiceWithCreatedProfile: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var profileName by remember(setupState.suggestedProfileName) {
        mutableStateOf(setupState.suggestedProfileName)
    }
    var selectedModelId by remember(setupState.recommendedModel?.modelId, availableModels) {
        mutableStateOf(
            setupState.recommendedModel?.modelId
                ?: availableModels.firstOrNull()?.modelId
                ?: ""
        )
    }
    var selectedProviderId by remember(setupState.recommendedModel?.providerId, availableModels) {
        mutableStateOf(
            setupState.recommendedModel?.providerId
                ?: availableModels.firstOrNull()?.providerId
                ?: ""
        )
    }
    var reasoningEffort by remember { mutableStateOf("low") }
    var copySkills by remember { mutableStateOf(false) }
    var selectedSoulPreset by remember { mutableStateOf(VoiceSoulPreset.CONCISE) }
    var customSoulText by remember(selectedSoulPreset) { mutableStateOf(selectedSoulPreset.soulText) }
    var showSoulEditor by remember { mutableStateOf(false) }

    val hostToolsets = setupState.availableToolsets
    var enabledToolsets by remember(hostToolsets) {
        mutableStateOf(
            if (hostToolsets.isNotEmpty()) {
                hostToolsets
                    .filter { it.name.lowercase() in DEFAULT_FAST_VOICE_TOOLSETS }
                    .map { it.name }
                    .toSet()
                    .ifEmpty { hostToolsets.take(3).map { it.name }.toSet() }
            } else {
                setOf("web", "memory", "todo")
            }
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = cs.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        modifier = Modifier.testTag("voice_profile_wizard_sheet"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(cs.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Tune,
                            contentDescription = null,
                            tint = cs.onPrimaryContainer,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Column {
                        Text(
                            text = "Voice Setup & Fast Profile",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = cs.onSurface,
                        )
                        Text(
                            text = "Inspect Hermes voice stack & create a low-latency profile",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    IconButton(
                        onClick = onRefreshDiagnostics,
                        modifier = Modifier.testTag("voice_wizard_refresh"),
                    ) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Refresh voice diagnostics", tint = cs.onSurfaceVariant)
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("voice_wizard_close"),
                    ) {
                        Icon(Icons.Outlined.Close, contentDescription = "Close", tint = cs.onSurfaceVariant)
                    }
                }
            }

            if (setupState.isLoading) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text(
                        text = "Inspecting your Hermes host voice configuration…",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            }

            if (!setupState.errorMessage.isNullOrBlank()) {
                Surface(
                    color = cs.errorContainer.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text(
                        text = setupState.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onErrorContainer,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            // ── Section 1: Voice Engine Choice ───────────────────────────────────────
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "VOICE ENGINE",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = cs.primary,
                )
                VoiceEngineOption.entries.forEach { option ->
                    val selected = setupState.selectedEngine == option.id
                    Surface(
                        color = if (selected) cs.primaryContainer.copy(alpha = 0.45f) else cs.surfaceContainer,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(
                            width = if (selected) 1.5.dp else 1.dp,
                            color = if (selected) cs.primary else cs.outlineVariant,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { onSelectEngine(option.id) }
                            .testTag("voice_engine_option_${option.id}"),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = if (selected) Icons.Outlined.CheckCircle else Icons.Outlined.GraphicEq,
                                contentDescription = null,
                                tint = if (selected) cs.primary else cs.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = option.title,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = cs.onSurface,
                                )
                                Text(
                                    text = option.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                // Gemini Live Key & Endpoint Live Validation Card (shown when Gemini Live is chosen)
                if (setupState.selectedEngine == VoiceEngineOption.GEMINI_LIVE.id) {
                    val gv = setupState.geminiValidation
                    val borderColor = when (gv.status) {
                        GeminiLiveValidationStatus.READY -> hermesColors.ok.copy(alpha = 0.65f)
                        GeminiLiveValidationStatus.KEY_OK_NO_ENDPOINT -> hermesColors.warn.copy(alpha = 0.65f)
                        GeminiLiveValidationStatus.KEY_MISSING,
                        GeminiLiveValidationStatus.KEY_INVALID,
                        GeminiLiveValidationStatus.ERROR -> cs.error.copy(alpha = 0.65f)
                        else -> cs.outlineVariant
                    }
                    val statusBadge = when (gv.status) {
                        GeminiLiveValidationStatus.IDLE -> "Not tested"
                        GeminiLiveValidationStatus.CHECKING -> "Testing…"
                        GeminiLiveValidationStatus.READY -> "Verified"
                        GeminiLiveValidationStatus.KEY_OK_NO_ENDPOINT -> "Key OK · Server N/A"
                        GeminiLiveValidationStatus.KEY_MISSING -> "Key Missing"
                        GeminiLiveValidationStatus.KEY_INVALID -> "Key Invalid"
                        GeminiLiveValidationStatus.ERROR -> "Test Failed"
                    }
                    val badgeColor = when (gv.status) {
                        GeminiLiveValidationStatus.READY -> hermesColors.ok
                        GeminiLiveValidationStatus.KEY_OK_NO_ENDPOINT -> hermesColors.warn
                        GeminiLiveValidationStatus.KEY_MISSING,
                        GeminiLiveValidationStatus.KEY_INVALID,
                        GeminiLiveValidationStatus.ERROR -> cs.error
                        else -> cs.primary
                    }
                    Surface(
                        color = cs.surfaceContainer,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.2.dp, borderColor),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("voice_gemini_validation_card"),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    if (gv.status == GeminiLiveValidationStatus.CHECKING) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    } else {
                                        Icon(
                                            imageVector = if (gv.status == GeminiLiveValidationStatus.READY) {
                                                Icons.Outlined.CheckCircle
                                            } else {
                                                Icons.Outlined.Info
                                            },
                                            contentDescription = null,
                                            tint = badgeColor,
                                            modifier = Modifier.size(17.dp),
                                        )
                                    }
                                    Text(
                                        text = "Gemini Live Key Check (${setupState.inspectedProfileName})",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = cs.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Surface(
                                    color = badgeColor.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(999.dp),
                                ) {
                                    Text(
                                        text = statusBadge,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = badgeColor,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    )
                                }
                            }
                            if (gv.detail.isNotBlank()) {
                                Text(
                                    text = gv.detail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant,
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                OutlinedButton(
                                    onClick = onTestGeminiLive,
                                    enabled = gv.status != GeminiLiveValidationStatus.CHECKING,
                                    shape = RoundedCornerShape(999.dp),
                                    modifier = Modifier
                                        .height(36.dp)
                                        .testTag("voice_gemini_retest_button"),
                                ) {
                                    Text(
                                        text = if (gv.status == GeminiLiveValidationStatus.CHECKING) "Testing…" else "Test Gemini Live",
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                }
                                if (gv.status == GeminiLiveValidationStatus.KEY_MISSING) {
                                    OutlinedButton(
                                        onClick = { onCopyTip("hermes env set GEMINI_API_KEY <your-key>") },
                                        shape = RoundedCornerShape(999.dp),
                                        modifier = Modifier.height(36.dp),
                                    ) {
                                        Text("Copy set-key cmd", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // ── Section 2: Host Voice Stack & Recommendations ────────────────────────
            if (setupState.recommendations.isNotEmpty() || setupState.voiceConfig != null) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "YOUR HERMES HOST & RECOMMENDATIONS",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = cs.primary,
                    )
                    // Compact live status strip for STT / TTS / Live
                    setupState.voiceConfig?.let { cfg ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            HostVoiceStatusBadge(
                                label = "STT",
                                value = cfg.stt.provider?.ifBlank { "default" } ?: "not set",
                                detail = cfg.stt.model ?: cfg.stt.mode,
                                ok = !cfg.stt.provider.isNullOrBlank(),
                                modifier = Modifier.weight(1f),
                            )
                            HostVoiceStatusBadge(
                                label = "TTS",
                                value = cfg.tts.provider?.ifBlank { "default" } ?: "not set",
                                detail = cfg.tts.voice ?: cfg.tts.model ?: cfg.tts.mode,
                                ok = !cfg.tts.provider.isNullOrBlank(),
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    setupState.recommendations.forEach { rec ->
                        Surface(
                            color = cs.surfaceContainer,
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(
                                1.dp,
                                if (rec.isConfigured) hermesColors.ok.copy(alpha = 0.45f) else cs.outlineVariant,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("voice_rec_${rec.id}"),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Icon(
                                            imageVector = if (rec.isConfigured) Icons.Outlined.CheckCircle else Icons.Outlined.Info,
                                            contentDescription = null,
                                            tint = if (rec.isConfigured) hermesColors.ok else cs.primary,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Text(
                                            text = rec.title,
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = cs.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Surface(
                                        color = if (rec.isConfigured) {
                                            hermesColors.ok.copy(alpha = 0.16f)
                                        } else {
                                            cs.secondaryContainer
                                        },
                                        shape = RoundedCornerShape(999.dp),
                                    ) {
                                        Text(
                                            text = rec.badge,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (rec.isConfigured) hermesColors.ok else cs.onSecondaryContainer,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                        )
                                    }
                                }
                                Text(
                                    text = rec.detail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant,
                                )
                                if (!rec.commandOrTip.isNullOrBlank()) {
                                    Surface(
                                        color = cs.surfaceContainerHighest,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable { onCopyTip(rec.commandOrTip) },
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Text(
                                                text = rec.commandOrTip,
                                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = com.hermes.android.ui.theme.HermesMono),
                                                color = cs.onSurface,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Icon(
                                                imageVector = Icons.Outlined.ContentCopy,
                                                contentDescription = "Copy tip",
                                                tint = cs.onSurfaceVariant,
                                                modifier = Modifier.size(14.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.6f))

            // ── Section 2b: Choose Existing Profile for Voice ────────────────────────
            if (profiles.isNotEmpty()) {
                val chosenProfileName = setupState.selectedVoiceProfile
                    ?.takeIf { candidate -> profiles.any { it.name == candidate } }
                    ?: activeProfileName
                val chosenProfile = profiles.firstOrNull { it.name == chosenProfileName } ?: profiles.first()
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "USE AN EXISTING PROFILE FOR VOICE",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = cs.primary,
                        )
                        Text(
                            text = "Pick any existing Hermes profile (such as a custom voice or Home Assistant profile) to use for calls.",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        profiles.forEach { profile ->
                            val selected = profile.name == chosenProfile.name
                            val display = profile.displayName.ifBlank { profile.name }
                            val modelShort = profile.model?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
                            Surface(
                                color = if (selected) cs.primaryContainer else cs.surfaceContainer,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) cs.primary else cs.outlineVariant,
                                ),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onSelectExistingVoiceProfile(profile) }
                                    .testTag("voice_wizard_existing_profile_${profile.name}"),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                ) {
                                    if (selected) {
                                        Icon(
                                            imageVector = Icons.Outlined.CheckCircle,
                                            contentDescription = null,
                                            tint = cs.onPrimaryContainer,
                                            modifier = Modifier.size(15.dp),
                                        )
                                    }
                                    Column {
                                        Text(
                                            text = display,
                                            style = MaterialTheme.typography.labelLarge.copy(
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                            ),
                                            color = if (selected) cs.onPrimaryContainer else cs.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (modelShort != null) {
                                            Text(
                                                text = modelShort,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (selected) {
                                                    cs.onPrimaryContainer.copy(alpha = 0.8f)
                                                } else {
                                                    cs.onSurfaceVariant
                                                },
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = { onStartVoiceWithCreatedProfile(chosenProfile.name) },
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, cs.primary.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .testTag("voice_wizard_call_selected_profile_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Call,
                            contentDescription = null,
                            tint = cs.primary,
                            modifier = Modifier.size(17.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Start Voice Call with ${chosenProfile.displayName.ifBlank { chosenProfile.name }}",
                            color = cs.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.6f))

            // ── Section 3: Guided "Create Recommended Voice Profile" Wizard ──────────
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Bolt,
                        contentDescription = null,
                        tint = cs.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Column {
                        Text(
                            text = "CREATE RECOMMENDED VOICE PROFILE",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = cs.primary,
                        )
                        Text(
                            text = "Fast model, low thinking, lean toolset & spoken SOUL.md — editable anytime in Hermes.",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }

                // Profile Name
                OutlinedTextField(
                    value = profileName,
                    onValueChange = { raw ->
                        profileName = raw.lowercase().filter { it.isLetterOrDigit() || it == '-' || it == '_' }
                    },
                    label = { Text("Profile name") },
                    placeholder = { Text("voice") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("voice_wizard_profile_name"),
                )

                // Fast Model Picker (horizontal chips from authenticated Hermes models)
                if (availableModels.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Fast model",
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.onSurface,
                        )
                        val prioritizedModels = remember(availableModels, setupState.recommendedModel) {
                            val rec = setupState.recommendedModel
                            buildList {
                                if (rec != null) add(rec)
                                availableModels.forEach { m ->
                                    if (none { it.modelId == m.modelId }) add(m)
                                }
                            }.take(10)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            prioritizedModels.forEach { model ->
                                val selected = model.modelId == selectedModelId
                                val isRecommended = model.modelId == setupState.recommendedModel?.modelId
                                val shortLabel = model.displayName.substringAfterLast('/').ifBlank { model.modelId }
                                Surface(
                                    color = if (selected) cs.primaryContainer else cs.surfaceContainer,
                                    shape = RoundedCornerShape(999.dp),
                                    border = BorderStroke(1.dp, if (selected) cs.primary else cs.outlineVariant),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .clickable {
                                            selectedModelId = model.modelId
                                            selectedProviderId = model.providerId
                                        }
                                        .testTag("voice_wizard_model_${model.modelId}"),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                    ) {
                                        if (isRecommended) {
                                            Icon(
                                                imageVector = Icons.Outlined.AutoAwesome,
                                                contentDescription = null,
                                                tint = if (selected) cs.onPrimaryContainer else cs.primary,
                                                modifier = Modifier.size(13.dp),
                                            )
                                        }
                                        Text(
                                            text = if (isRecommended) "$shortLabel (Fast)" else shortLabel,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (selected) cs.onPrimaryContainer else cs.onSurface,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Thinking Effort Chips
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Thinking effort (lower = faster spoken replies)",
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.onSurface,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(
                            "none" to "Minimal",
                            "low" to "Low (Rec)",
                            "medium" to "Medium",
                        ).forEach { (wire, label) ->
                            val selected = reasoningEffort == wire
                            Surface(
                                color = if (selected) cs.primaryContainer else cs.surfaceContainer,
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, if (selected) cs.primary else cs.outlineVariant),
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable { reasoningEffort = wire }
                                    .testTag("voice_wizard_effort_$wire"),
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(vertical = 8.dp),
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        ),
                                        color = if (selected) cs.onPrimaryContainer else cs.onSurface,
                                    )
                                }
                            }
                        }
                    }
                }

                // Lean Toolset Toggles
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Lean voice toolset (${enabledToolsets.size} selected)",
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.onSurface,
                    )
                    val displayToolsets = if (hostToolsets.isNotEmpty()) {
                        hostToolsets
                    } else {
                        listOf(
                            ToolsetSummary(name = "web", label = "Web"),
                            ToolsetSummary(name = "memory", label = "Memory"),
                            ToolsetSummary(name = "todo", label = "Todo"),
                            ToolsetSummary(name = "cronjob", label = "Cron"),
                            ToolsetSummary(name = "terminal", label = "Terminal"),
                            ToolsetSummary(name = "file", label = "Files"),
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        displayToolsets.take(14).forEach { ts ->
                            val enabled = ts.name in enabledToolsets
                            val chipLabel = ts.label.ifBlank { ts.name.replace('_', ' ').replaceFirstChar { it.uppercase() } }
                            Surface(
                                color = if (enabled) cs.primaryContainer else cs.surfaceContainer,
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, if (enabled) cs.primary else cs.outlineVariant),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable {
                                        enabledToolsets = if (enabled) {
                                            enabledToolsets - ts.name
                                        } else {
                                            enabledToolsets + ts.name
                                        }
                                    }
                                    .testTag("voice_wizard_toolset_${ts.name}"),
                            ) {
                                Text(
                                    text = if (enabled) "✓ $chipLabel" else chipLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (enabled) cs.onPrimaryContainer else cs.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }
                }

                // Skills Toggle
                Surface(
                    color = cs.surfaceContainer,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, cs.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (copySkills) "Copy skills from default" else "Lean skills (Fastest prompt)",
                                style = MaterialTheme.typography.titleSmall,
                                color = cs.onSurface,
                            )
                            Text(
                                text = if (copySkills) {
                                    "Includes all default skills (slower first-token latency)"
                                } else {
                                    "Starts clean without heavy skill prompts; add any skill later"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Switch(
                            checked = !copySkills,
                            onCheckedChange = { lean -> copySkills = !lean },
                            modifier = Modifier.testTag("voice_wizard_lean_skills_switch"),
                        )
                    }
                }

                // Voice Persona (SOUL.md) Preset
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Spoken style (SOUL.md)",
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.onSurface,
                        )
                        Text(
                            text = if (showSoulEditor) "Hide prompt" else "Customize",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = cs.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { showSoulEditor = !showSoulEditor }
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        VoiceSoulPreset.entries.forEach { preset ->
                            val selected = selectedSoulPreset == preset
                            Surface(
                                color = if (selected) cs.primaryContainer else cs.surfaceContainer,
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, if (selected) cs.primary else cs.outlineVariant),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable {
                                        selectedSoulPreset = preset
                                        customSoulText = preset.soulText
                                    }
                                    .testTag("voice_wizard_soul_${preset.id}"),
                            ) {
                                Text(
                                    text = preset.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) cs.onPrimaryContainer else cs.onSurface,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                )
                            }
                        }
                    }
                    if (showSoulEditor) {
                        OutlinedTextField(
                            value = customSoulText,
                            onValueChange = { customSoulText = it },
                            minLines = 3,
                            maxLines = 6,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                // Error / Success Banner
                if (!setupState.createErrorMessage.isNullOrBlank()) {
                    Surface(
                        color = cs.errorContainer,
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text(
                            text = setupState.createErrorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onErrorContainer,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }

                if (!setupState.createSuccessMessage.isNullOrBlank()) {
                    Surface(
                        color = hermesColors.ok.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, hermesColors.ok.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = setupState.createSuccessMessage,
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                color = cs.onSurface,
                            )
                            val created = setupState.createdProfileName
                            if (!created.isNullOrBlank()) {
                                Button(
                                    onClick = { onStartVoiceWithCreatedProfile(created) },
                                    shape = RoundedCornerShape(999.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = hermesColors.ok,
                                        contentColor = cs.onPrimary,
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(46.dp)
                                        .testTag("voice_wizard_call_created_button"),
                                ) {
                                    Icon(Icons.Outlined.Call, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Start Voice Call with $created")
                                }
                            }
                        }
                    }
                }

                // Primary Create CTA
                Button(
                    onClick = {
                        onCreateVoiceProfile(
                            VoiceProfileWizardConfig(
                                name = profileName.trim().ifBlank { "voice" },
                                modelId = selectedModelId.ifBlank { null },
                                providerId = selectedProviderId.ifBlank { null },
                                reasoningEffort = reasoningEffort,
                                enabledToolsets = enabledToolsets,
                                copySkillsFromDefault = copySkills,
                                soulText = customSoulText.trim(),
                            )
                        )
                    },
                    enabled = !setupState.isCreatingProfile && profileName.isNotBlank(),
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("voice_wizard_create_button"),
                ) {
                    if (setupState.isCreatingProfile) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = cs.onPrimary,
                        )
                        Spacer(Modifier.width(10.dp))
                        Text("Creating voice profile…")
                    } else {
                        Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Create & Select Fast Voice Profile")
                    }
                }

                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp),
                ) {
                    Text("Done")
                }
            }
        }
    }
}

@Composable
private fun HostVoiceStatusBadge(
    label: String,
    value: String,
    detail: String,
    ok: Boolean,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current
    Surface(
        color = cs.surfaceContainer,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, if (ok) hermesColors.ok.copy(alpha = 0.4f) else cs.outlineVariant),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(if (ok) hermesColors.ok else cs.error),
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant,
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (detail.isNotBlank()) {
                Text(
                    text = detail,
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
