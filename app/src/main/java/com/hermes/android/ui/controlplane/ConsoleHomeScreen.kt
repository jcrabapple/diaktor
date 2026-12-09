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
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.ViewKanban
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hermes.android.audio.VoiceSessionState
import com.hermes.android.database.entity.ProfileEntity
import com.hermes.android.database.entity.SessionEntity
import com.hermes.android.protocol.model.CronJobSummary
import com.hermes.android.ui.components.DiaktorHaptics
import com.hermes.android.ui.components.DiaktorPullToRefreshBox
import com.hermes.android.ui.components.LocalDiaktorHapticsEnabled
import com.hermes.android.ui.state.WorkspaceDestination
import com.hermes.android.ui.theme.LocalHermesColors
import kotlin.math.abs

private val HOME_AVATAR_PALETTE = listOf(
    Color(0xFF3B82F6),
    Color(0xFFF59E0B),
    Color(0xFF8B5CF6),
    Color(0xFF06B6D4),
    Color(0xFF10B981),
    Color(0xFFEC4899),
)

/**
 * Voice-First Console Home Screen:
 * - Prominent Voice Call Hero card at the top (profile selector chips + 1-tap Call Hermes orb & CTA)
 * - Secondary `+ New Text Chat` action right beneath
 * - `Now` live card: running chats, pending approvals, or active Kanban tasks with 1-tap jump
 * - `Bots` roster card: every profile with status, 1-tap chat, and 1-tap direct voice call
 * - 2-column Bento row: live `Kanban` counts + next `Cron` job
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConsoleHomeScreen(
    serverName: String,
    isOnline: Boolean,
    isConnecting: Boolean = false,
    activeProfileName: String,
    profiles: List<ProfileEntity>,
    sessions: List<SessionEntity>,
    kanban: KanbanUiState,
    cronJobs: List<CronJobSummary>,
    pendingApprovalCount: Int,
    onRefresh: () -> Unit,
    onOpenSession: (String) -> Unit,
    onOpenBotChat: (ProfileEntity) -> Unit,
    onOpenDestination: (WorkspaceDestination) -> Unit,
    onNewChat: () -> Unit,
    onBack: () -> Unit,
    selectedVoiceProfileName: String = activeProfileName,
    lockedProfileName: String? = null,
    voiceState: VoiceSessionState = VoiceSessionState(),
    onStartVoice: () -> Unit = {},
    onExpandVoiceStage: () -> Unit = {},
    onSelectProfile: (ProfileEntity) -> Unit = {},
    onCallBot: ((ProfileEntity) -> Unit)? = null,
    onOpenVoiceWizard: (() -> Unit)? = null,
    showInternalHeader: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current
    val view = LocalView.current
    val hapticsEnabled = LocalDiaktorHapticsEnabled.current

    val activeProfileObj = profiles.firstOrNull { it.name == activeProfileName }
    val activeProfileLabel = activeProfileObj?.displayName?.ifBlank { activeProfileName }
        ?: activeProfileName.replaceFirstChar { it.uppercase() }
    val voiceProfileObj = profiles.firstOrNull { it.name == selectedVoiceProfileName }
    val voiceProfileLabel = voiceProfileObj?.displayName?.ifBlank { selectedVoiceProfileName }
        ?: selectedVoiceProfileName.replaceFirstChar { it.uppercase() }
    val runningSessions = sessions.filter { !it.isArchived && it.isRunning }
    val activeRunningCount = runningSessions.size + kanban.runningCount
    val nextCron = cronJobs.firstOrNull { !it.isPausedEffective } ?: cronJobs.firstOrNull()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(cs.background)
            .testTag("console_home_screen"),
    ) {
        if (showInternalHeader) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Back to chat",
                            tint = cs.onSurface,
                        )
                    }
                    Column {
                        Text(
                            text = "DIAKTOR",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = cs.onSurface,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            isOnline -> hermesColors.ok
                                            isConnecting -> cs.onSurfaceVariant
                                            else -> cs.error
                                        }
                                    ),
                            )
                            Text(
                                text = "${when { isOnline -> "online"; isConnecting -> "connecting"; else -> "offline" }} · $serverName · $activeProfileName",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                IconButton(
                    onClick = onRefresh,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("console_home_refresh"),
                ) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "Refresh Home", tint = cs.onSurfaceVariant)
                }
            }
        }

        DiaktorPullToRefreshBox(
            onRefresh = onRefresh,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("console_home_list"),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 0. Prominent Voice Call Hero Card
            item(key = "voice_call_hero") {
                val isLiveCall = voiceState.isActive
                val heroAccent = if (isLiveCall) hermesColors.ok else cs.primary
                Surface(
                    color = cs.surfaceContainerHigh,
                    shape = RoundedCornerShape(24.dp),
                    border = BorderStroke(1.2.dp, heroAccent.copy(alpha = 0.55f)),
                    shadowElevation = 4.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("console_home_voice_hero"),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(
                                        heroAccent.copy(alpha = 0.22f),
                                        cs.secondary.copy(alpha = 0.14f),
                                        cs.surfaceContainer,
                                    )
                                )
                            )
                            .padding(horizontal = 18.dp, vertical = 20.dp),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            // Top pill status
                            Surface(
                                color = heroAccent.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, heroAccent.copy(alpha = 0.35f)),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(heroAccent),
                                    )
                                    Text(
                                        text = if (isLiveCall) {
                                            "LIVE VOICE CALL · ${voiceState.phase.name}"
                                        } else {
                                            "VOICE READY · $voiceProfileLabel"
                                        },
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = cs.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }

                            // Central glowing Voice Call Orb
                            val orbView = LocalView.current
                            val orbHapticsEnabled = LocalDiaktorHapticsEnabled.current
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(92.dp)
                                    .clip(CircleShape)
                                    .background(heroAccent.copy(alpha = 0.14f))
                                    .clickable {
                                        DiaktorHaptics.confirm(orbView, orbHapticsEnabled)
                                        if (isLiveCall) onExpandVoiceStage() else onStartVoice()
                                    }
                                    .testTag("console_home_voice_orb"),
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(72.dp)
                                        .clip(CircleShape)
                                        .background(heroAccent.copy(alpha = 0.24f)),
                                ) {
                                    Surface(
                                        color = heroAccent,
                                        shape = CircleShape,
                                        shadowElevation = 6.dp,
                                        modifier = Modifier.size(56.dp),
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = if (isLiveCall) Icons.Outlined.GraphicEq else Icons.Outlined.Call,
                                                contentDescription = if (isLiveCall) "Open live voice call" else "Call Hermes",
                                                tint = cs.onPrimary,
                                                modifier = Modifier.size(28.dp),
                                            )
                                        }
                                    }
                                }
                            }

                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                val voiceHeroTitle = if (selectedVoiceProfileName.equals("default", ignoreCase = true)) {
                                    if (isLiveCall) "In Call with Hermes" else "Call Hermes"
                                } else {
                                    if (isLiveCall) "In Call with $voiceProfileLabel" else "Call $voiceProfileLabel"
                                }
                                Text(
                                    text = voiceHeroTitle,
                                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                                    color = cs.onSurface,
                                )
                                Text(
                                    text = if (isLiveCall) {
                                        voiceState.assistantCaption.ifBlank { "Tap to return to the live voice stage" }
                                    } else if (selectedVoiceProfileName != activeProfileName) {
                                        "Voice calls use $voiceProfileLabel · text chats stay on $activeProfileLabel"
                                    } else {
                                        "Hands-free voice conversation with Hermes ($voiceProfileLabel)"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            // Wrapping voice profile selector pills (independent of text-chat profile)
                            if (profiles.size > 1 && !isLiveCall) {
                                Text(
                                    text = "Voice call profile",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cs.onSurfaceVariant,
                                )
                                FlowRow(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("home_voice_profile_wrap"),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    for (profile in profiles) {
                                        val selected = profile.name == selectedVoiceProfileName
                                        Surface(
                                            color = if (selected) cs.primaryContainer else cs.surfaceContainer.copy(alpha = 0.85f),
                                            shape = RoundedCornerShape(999.dp),
                                            border = BorderStroke(
                                                width = 1.dp,
                                                color = if (selected) cs.primary else cs.outlineVariant,
                                            ),
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(999.dp))
                                                .clickable {
                                                    DiaktorHaptics.tick(view, hapticsEnabled)
                                                    onSelectProfile(profile)
                                                }
                                                .testTag("home_voice_profile_${profile.name}"),
                                        ) {
                                            Text(
                                                text = profile.displayName.ifBlank { profile.name },
                                                style = MaterialTheme.typography.labelMedium.copy(
                                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                                ),
                                                color = if (selected) cs.onPrimaryContainer else cs.onSurfaceVariant,
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                            )
                                        }
                                    }
                                }
                            }

                            // Primary Full-Width Call CTA + Secondary Text Chat CTA
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Button(
                                    onClick = {
                                        DiaktorHaptics.confirm(view, hapticsEnabled)
                                        if (isLiveCall) onExpandVoiceStage() else onStartVoice()
                                    },
                                    shape = RoundedCornerShape(999.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = heroAccent,
                                        contentColor = cs.onPrimary,
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(52.dp)
                                        .testTag("console_home_start_voice_button"),
                                ) {
                                    Icon(
                                        imageVector = if (isLiveCall) Icons.Outlined.GraphicEq else Icons.Outlined.Call,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = if (isLiveCall) "Return to Voice Call" else "Start Voice Call",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            DiaktorHaptics.click(view, hapticsEnabled)
                                            onNewChat()
                                        },
                                        shape = RoundedCornerShape(999.dp),
                                        border = BorderStroke(1.dp, cs.outlineVariant),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(44.dp)
                                            .testTag("console_home_new_chat_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Edit,
                                            contentDescription = null,
                                            tint = cs.onSurface,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = if (selectedVoiceProfileName != activeProfileName) {
                                                "Text ($activeProfileLabel)"
                                            } else {
                                                "Text chat"
                                            },
                                            style = MaterialTheme.typography.labelLarge,
                                            color = cs.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }

                                    if (onOpenVoiceWizard != null) {
                                        OutlinedButton(
                                            onClick = onOpenVoiceWizard,
                                            shape = RoundedCornerShape(999.dp),
                                            border = BorderStroke(1.dp, cs.primary.copy(alpha = 0.55f)),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(44.dp)
                                                .testTag("console_home_voice_setup_button"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Tune,
                                                contentDescription = null,
                                                tint = cs.primary,
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = "Voice setup",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = cs.primary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 1. "Now" Live Card
            item(key = "now_card") {
                Surface(
                    color = cs.surfaceContainer,
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, cs.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("console_home_now_card"),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(cs.primary.copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Bolt,
                                        contentDescription = null,
                                        tint = cs.primary,
                                        modifier = Modifier.size(15.dp),
                                    )
                                }
                                Text(
                                    text = "Now",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = cs.onSurface,
                                )
                            }
                            Text(
                                text = when {
                                    pendingApprovalCount > 0 -> "$pendingApprovalCount needs approval"
                                    activeRunningCount > 0 -> "$activeRunningCount running"
                                    else -> "All quiet"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = if (pendingApprovalCount > 0) hermesColors.warn else cs.onSurfaceVariant,
                            )
                        }

                        val featuredSession = runningSessions.firstOrNull()
                            ?: sessions.firstOrNull {
                                !it.isArchived &&
                                    !com.hermes.android.database.LocalSessionIds.isOfflinePlaceholder(it.sessionId)
                            }
                        val featuredTask = kanban.allTasks.firstOrNull {
                            it.status == "blocked" || it.status == "review" || it.status == "running"
                        }

                        when {
                            featuredSession != null -> {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = featuredSession.profileName.replaceFirstChar { it.uppercase() },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = cs.onSurfaceVariant,
                                        )
                                        Text(
                                            text = featuredSession.title.ifBlank { "Active Conversation" },
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = cs.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = if (featuredSession.isRunning) {
                                                "● Working…"
                                            } else {
                                                featuredSession.preview.ifBlank { "Ready to continue" }
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (featuredSession.isRunning) cs.primary else cs.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Surface(
                                        color = cs.surfaceContainerHighest,
                                        shape = RoundedCornerShape(999.dp),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .clickable { onOpenSession(featuredSession.sessionId) },
                                    ) {
                                        Text(
                                            text = "View",
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = cs.onSurface,
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                        )
                                    }
                                }
                            }
                            featuredTask != null -> {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = featuredTask.title,
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = cs.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "${featuredTask.status.uppercase()}${featuredTask.assignee?.let { " · @$it" }.orEmpty()}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = cs.primary,
                                        )
                                    }
                                    Surface(
                                        color = cs.surfaceContainerHighest,
                                        shape = RoundedCornerShape(999.dp),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .clickable { onOpenDestination(WorkspaceDestination.KANBAN) },
                                    ) {
                                        Text(
                                            text = "Open",
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = cs.onSurface,
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                        )
                                    }
                                }
                            }
                            else -> {
                                Text(
                                    text = "No active runs right now. Start a chat or queue a Kanban task.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            // 2. "Bots" Roster Card
            if (profiles.isNotEmpty()) {
                item(key = "bots_card") {
                    val nowMs = System.currentTimeMillis()
                    fun isProfileWorking(profile: ProfileEntity): Boolean {
                        val hasRunningSession = sessions.any {
                            !it.isArchived && it.isRunning && it.profileName == profile.name
                        }
                        val hasRunningKanban = kanban.allTasks.any {
                            it.status == "running" && it.assignee.equals(profile.name, ignoreCase = true)
                        }
                        val hasFreshWorker = !profile.workerSessionId.isNullOrBlank() &&
                            profile.updatedAt > 0L &&
                            (nowMs - profile.updatedAt) in -60_000L..180_000L
                        return hasRunningSession || hasRunningKanban || hasFreshWorker
                    }
                    val workingBots = profiles.count { isProfileWorking(it) }
                    Surface(
                        color = cs.surfaceContainer,
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("console_home_bots_card"),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(26.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xFF8B5CF6).copy(alpha = 0.18f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Group,
                                            contentDescription = null,
                                            tint = Color(0xFFA78BFA),
                                            modifier = Modifier.size(15.dp),
                                        )
                                    }
                                    Text(
                                        text = "Bots",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = cs.onSurface,
                                    )
                                }
                                Text(
                                    text = if (workingBots > 0) "$workingBots working" else "${profiles.size} profiles",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = cs.onSurfaceVariant,
                                )
                            }

                            var showAllBots by remember { mutableStateOf(false) }
                            val homeBotView = LocalView.current
                            val homeBotHapticsEnabled = LocalDiaktorHapticsEnabled.current
                            val visibleProfiles = if (showAllBots || profiles.size <= 5) profiles else profiles.take(5)

                            visibleProfiles.forEachIndexed { idx, profile ->
                                val avatarColor = HOME_AVATAR_PALETTE[abs(profile.name.hashCode()) % HOME_AVATAR_PALETTE.size]
                                val working = isProfileWorking(profile)
                                val needsYou = profile.openRequestCount > 0
                                val isLockedOut = !lockedProfileName.isNullOrBlank() &&
                                    !lockedProfileName.equals(profile.name, ignoreCase = true)
                                val isPinnedLock = !lockedProfileName.isNullOrBlank() &&
                                    lockedProfileName.equals(profile.name, ignoreCase = true)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable {
                                            DiaktorHaptics.click(homeBotView, homeBotHapticsEnabled)
                                            onOpenBotChat(profile)
                                        }
                                        .padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .background(if (isLockedOut) avatarColor.copy(alpha = 0.4f) else avatarColor),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = profile.displayName.ifBlank { profile.name }.take(1).uppercase(),
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                            color = Color.White,
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = if (isPinnedLock) {
                                                "${profile.displayName.ifBlank { profile.name }} · Locked"
                                            } else {
                                                profile.displayName.ifBlank { profile.name }
                                            },
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = if (isLockedOut) cs.onSurfaceVariant else cs.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = when {
                                                isLockedOut -> "Profile locked to $lockedProfileName"
                                                needsYou -> "● ${profile.openRequestCount} needs approval"
                                                working -> "● Working"
                                                !profile.model.isNullOrBlank() -> profile.model!!.substringAfterLast('/')
                                                else -> "Ready"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = when {
                                                isLockedOut -> cs.onSurfaceVariant
                                                needsYou -> hermesColors.warn
                                                working -> cs.primary
                                                else -> cs.onSurfaceVariant
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (onCallBot != null) {
                                        Surface(
                                            color = cs.primaryContainer.copy(alpha = 0.7f),
                                            shape = CircleShape,
                                            modifier = Modifier
                                                .size(42.dp)
                                                .clip(CircleShape)
                                                .clickable {
                                                    DiaktorHaptics.confirm(homeBotView, homeBotHapticsEnabled)
                                                    onCallBot(profile)
                                                }
                                                .testTag("home_call_bot_${profile.name}"),
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = Icons.Outlined.Call,
                                                    contentDescription = "Call ${profile.displayName.ifBlank { profile.name }}",
                                                    tint = cs.onPrimaryContainer,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                                if (idx < visibleProfiles.lastIndex) {
                                    HorizontalDivider(thickness = 0.5.dp, color = cs.outlineVariant.copy(alpha = 0.5f))
                                }
                            }
                            if (profiles.size > 5) {
                                TextButton(
                                    onClick = {
                                        DiaktorHaptics.tick(homeBotView, homeBotHapticsEnabled)
                                        showAllBots = !showAllBots
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("console_home_bots_expand_toggle"),
                                ) {
                                    Text(if (showAllBots) "Show fewer" else "View all ${profiles.size} bots")
                                }
                            }
                        }
                    }
                }
            }

            // 3. 2-Column Bento Row: Kanban & Cron (min 148dp + IntrinsicSize.Min so large font scales never clip)
            item(key = "bento_row") {
                val bentoView = LocalView.current
                val bentoHapticsEnabled = LocalDiaktorHapticsEnabled.current
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // Kanban Bento Card
                    Surface(
                        color = cs.surfaceContainer,
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .heightIn(min = 148.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .clickable {
                                DiaktorHaptics.click(bentoView, bentoHapticsEnabled)
                                onOpenDestination(WorkspaceDestination.KANBAN)
                            }
                            .testTag("console_home_kanban_card"),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ViewKanban,
                                    contentDescription = null,
                                    tint = cs.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "Kanban",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = cs.onSurface,
                                )
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "${kanban.allTasks.size}",
                                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                                    color = cs.onSurface,
                                )
                                Text(
                                    text = if (kanban.attentionCount > 0) {
                                        "${kanban.attentionCount} attention · ${kanban.runningCount} active"
                                    } else {
                                        "${kanban.runningCount} active · ${kanban.queuedCount} queued"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (kanban.attentionCount > 0) hermesColors.warn else cs.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    // Cron Bento Card
                    Surface(
                        color = cs.surfaceContainer,
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .heightIn(min = 148.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .clickable {
                                DiaktorHaptics.click(bentoView, bentoHapticsEnabled)
                                onOpenDestination(WorkspaceDestination.CRON)
                            }
                            .testTag("console_home_cron_card"),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Schedule,
                                    contentDescription = null,
                                    tint = hermesColors.warn,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "Cron",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = cs.onSurface,
                                )
                            }
                            if (nextCron != null) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = nextCron.name.ifBlank { nextCron.id },
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = cs.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = nextCron.displaySchedule.ifBlank { "${cronJobs.size} jobs" },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = cs.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "${cronJobs.size}",
                                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                                        color = cs.onSurface,
                                    )
                                    Text(
                                        text = "Scheduled jobs",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = cs.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item(key = "home_spacer") { Spacer(Modifier.height(12.dp)) }
        }
        }
    }
}
