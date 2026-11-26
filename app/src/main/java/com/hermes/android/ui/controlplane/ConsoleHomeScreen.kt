package com.hermes.android.ui.controlplane

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.ViewKanban
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hermes.android.database.entity.ProfileEntity
import com.hermes.android.database.entity.SessionEntity
import com.hermes.android.protocol.model.CronJobSummary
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
 * Live Console Home Overview (inspired by xP3ta/hermes-console's `home.png`):
 * - `Now` card: live running chats, pending approvals, or running Kanban tasks with 1-tap View
 * - `Bots` card: every profile with status dot & quick jump into its chat
 * - 2-column Bento row: live `Kanban` counts + next `Cron` job
 * - Pinned `+ New chat` action
 */
@Composable
fun ConsoleHomeScreen(
    serverName: String,
    isOnline: Boolean,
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
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val hermesColors = LocalHermesColors.current

    val runningSessions = sessions.filter { !it.isArchived && it.isRunning }
    val activeRunningCount = runningSessions.size + kanban.runningCount
    val nextCron = cronJobs.firstOrNull { !it.isPausedEffective } ?: cronJobs.firstOrNull()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(cs.background)
            .testTag("console_home_screen"),
    ) {
        // Header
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
                IconButton(onClick = onBack, modifier = Modifier.size(44.dp)) {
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
                                .background(if (isOnline) hermesColors.ok else cs.error),
                        )
                        Text(
                            text = "${if (isOnline) "online" else "offline"} · $serverName · $activeProfileName",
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
                    .size(44.dp)
                    .testTag("console_home_refresh"),
            ) {
                Icon(Icons.Outlined.Refresh, contentDescription = "Refresh Home", tint = cs.onSurfaceVariant)
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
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
                            ?: sessions.firstOrNull { !it.isArchived && !it.sessionId.startsWith("local-") }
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
                        modifier = Modifier.fillMaxWidth(),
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

                            profiles.take(5).forEachIndexed { idx, profile ->
                                val avatarColor = HOME_AVATAR_PALETTE[abs(profile.name.hashCode()) % HOME_AVATAR_PALETTE.size]
                                val working = isProfileWorking(profile)
                                val needsYou = profile.openRequestCount > 0
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { onOpenBotChat(profile) }
                                        .padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .background(avatarColor),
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
                                            text = profile.displayName.ifBlank { profile.name },
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = cs.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = when {
                                                needsYou -> "● ${profile.openRequestCount} needs approval"
                                                working -> "● Working"
                                                !profile.model.isNullOrBlank() -> profile.model!!.substringAfterLast('/')
                                                else -> "Ready"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = when {
                                                needsYou -> hermesColors.warn
                                                working -> cs.primary
                                                else -> cs.onSurfaceVariant
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                if (idx < profiles.take(5).lastIndex) {
                                    HorizontalDivider(thickness = 0.5.dp, color = cs.outlineVariant.copy(alpha = 0.5f))
                                }
                            }
                        }
                    }
                }
            }

            // 3. 2-Column Bento Row: Kanban & Cron
            item(key = "bento_row") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // Kanban Bento Card
                    Surface(
                        color = cs.surfaceContainer,
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier
                            .weight(1f)
                            .height(148.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .clickable { onOpenDestination(WorkspaceDestination.KANBAN) }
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
                            .height(148.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .clickable { onOpenDestination(WorkspaceDestination.CRON) }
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

            item(key = "new_chat_cta") {
                Button(
                    onClick = onNewChat,
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("console_home_new_chat_button"),
                ) {
                    Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("New Chat", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold))
                }
            }

            item(key = "home_spacer") { Spacer(Modifier.height(12.dp)) }
        }
    }
}
