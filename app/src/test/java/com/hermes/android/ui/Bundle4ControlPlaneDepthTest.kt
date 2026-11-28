package com.hermes.android.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.hermes.android.protocol.model.CronJobSummary
import com.hermes.android.protocol.model.HubSkillSummary
import com.hermes.android.protocol.model.SkillSummary
import com.hermes.android.ui.controlplane.CronExpressionFormatter
import com.hermes.android.ui.controlplane.CronJobsScreen
import com.hermes.android.ui.controlplane.HostLogsScreen
import com.hermes.android.ui.controlplane.SkillsMcpPluginsScreen
import com.hermes.android.ui.theme.HermesTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-mdpi")
class Bundle4ControlPlaneDepthTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun cronExpressionFormatterHandlesIntervalsWeekdaysDailyAndDates() {
        assertEquals("Every 15 minutes", CronExpressionFormatter.format("*/15 * * * *"))
        assertEquals("Every hour", CronExpressionFormatter.format("0 * * * *"))
        assertEquals("Every day at midnight", CronExpressionFormatter.format("0 0 * * *"))
        assertEquals("Weekdays at 09:00", CronExpressionFormatter.format("0 9 * * 1-5"))
        assertEquals("Daily at 03:00", CronExpressionFormatter.format("0 3 * * *"))
        assertEquals("Every Monday at 09:00", CronExpressionFormatter.format("0 9 * * 1"))
        assertEquals("On June 15th at 08:00", CronExpressionFormatter.format("0 8 15 6 *"))
        assertEquals("custom expr", CronExpressionFormatter.format("custom expr"))
    }

    @Test
    fun cronJobsScreenCreatesEditsAndDeletesJobsWithPresets() {
        var created: List<String>? = null
        var updated: List<String>? = null
        var deletedId: String? = null
        val job = CronJobSummary(
            id = "j1",
            name = "Morning Brief",
            scheduleDisplay = "0 9 * * 1-5",
            prompt = "Summarize inbox",
            enabled = true,
        )

        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                CronJobsScreen(
                    jobs = listOf(job),
                    isLoading = false,
                    onRefresh = {},
                    onCronAction = { _, _ -> },
                    onCreateCronJob = { n, s, p, d -> created = listOf(n, s, p, d) },
                    onUpdateCronJob = { id, n, s, p, d -> updated = listOf(id, n, s, p, d) },
                    onDeleteCronJob = { deletedId = it },
                    onBack = {},
                )
            }
        }

        // Human-readable schedule displays on the card.
        composeRule.onNodeWithText("Weekdays at 09:00").assertIsDisplayed()

        // Create flow with preset chip.
        composeRule.onNodeWithTag("cron_new_job_button").performClick()
        composeRule.onNodeWithTag("cron_editor_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("cron_editor_name_input").performTextInput("Disk Check")
        composeRule.onNodeWithTag("cron_preset_every_15m").performClick()
        composeRule.onNodeWithTag("cron_editor_prompt_input").performTextInput("Check nvme usage")
        composeRule.onNodeWithTag("cron_editor_save_button").performClick()
        assertEquals(listOf("Disk Check", "*/15 * * * *", "Check nvme usage", "local"), created)

        // Edit flow.
        composeRule.onNodeWithTag("cron_edit_j1").performClick()
        composeRule.onNodeWithTag("cron_editor_name_input").performTextReplacement("Morning Brief v2")
        composeRule.onNodeWithTag("cron_editor_save_button").performClick()
        assertEquals("j1", updated?.get(0))
        assertEquals("Morning Brief v2", updated?.get(1))

        // Delete flow with confirmation dialog.
        composeRule.onNodeWithTag("cron_delete_j1").performClick()
        composeRule.onNodeWithTag("cron_delete_confirm_button").performClick()
        assertEquals("j1", deletedId)
    }

    @Test
    fun skillsScreenSupportsMarkdownEditor() {
        var savedSkill: Pair<String, String>? = null

        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                SkillsMcpPluginsScreen(
                    skills = listOf(SkillSummary(name = "feedecho-dev", category = "dev", enabled = true, locked = false)),
                    mcpServers = emptyList(),
                    plugins = emptyList(),
                    isLoading = false,
                    selectedSkillName = "feedecho-dev",
                    selectedSkillContent = "# Initial Skill",
                    onRefresh = {},
                    onToggleSkill = { _, _ -> },
                    onLockSkill = { _, _ -> },
                    onOpenSkillDetail = {},
                    onSaveSkillContent = { n, c -> savedSkill = n to c },
                    onDismissSkillDetail = {},
                    onToggleMcp = { _, _ -> },
                    onTestMcp = {},
                    onTogglePlugin = { _, _ -> },
                    onBack = {},
                )
            }
        }

        // Switch skill detail sheet to edit mode, update SKILL.md, and save.
        composeRule.onNodeWithTag("skill_detail_edit_toggle").performClick()
        composeRule.onNodeWithTag("skill_detail_editor_input").performTextReplacement("# Updated Skill")
        composeRule.onNodeWithTag("skill_detail_save_button").performClick()
        assertEquals("feedecho-dev" to "# Updated Skill", savedSkill)
    }

    @Test
    fun skillsScreenSupportsSkillsHubSearchAndInstall() {
        var searchedQuery: String? = null
        var installedId: String? = null

        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                SkillsMcpPluginsScreen(
                    skills = listOf(SkillSummary(name = "feedecho-dev", category = "dev", enabled = true)),
                    mcpServers = emptyList(),
                    plugins = emptyList(),
                    isLoading = false,
                    skillHubResults = listOf(
                        HubSkillSummary(
                            name = "docker-ops",
                            identifier = "official/docker-ops",
                            description = "Manage Docker stacks",
                            source = "official",
                        )
                    ),
                    onRefresh = {},
                    onToggleSkill = { _, _ -> },
                    onLockSkill = { _, _ -> },
                    onSearchSkillHub = { searchedQuery = it },
                    onInstallHubSkill = { installedId = it },
                    onToggleMcp = { _, _ -> },
                    onTestMcp = {},
                    onTogglePlugin = { _, _ -> },
                    onBack = {},
                )
            }
        }

        composeRule.onNodeWithTag("skills_mcp_tab_3").performClick()
        composeRule.onNodeWithTag("skills_hub_search_input").performTextInput("docker")
        composeRule.onNodeWithTag("skills_hub_search_button").performClick()
        assertEquals("docker", searchedQuery)

        composeRule.onNodeWithTag("skills_hub_install_official/docker-ops").performClick()
        assertEquals("official/docker-ops", installedId)
    }

    @Test
    fun hostLogsScreenFiltersByFileLevelSearchAndCopiesVisibleLines() {
        var selectedFile = "agent"
        var selectedLevel = "ALL"
        var copiedText = ""

        composeRule.setContent {
            HermesTheme(reducedMotionOverride = true) {
                HostLogsScreen(
                    lines = listOf(
                        "2026-11-28 INFO Agent started",
                        "2026-11-28 WARN Retrying connection",
                        "2026-11-28 ERROR Gateway timeout on tool call",
                    ),
                    selectedFile = selectedFile,
                    selectedLevel = selectedLevel,
                    isLoading = false,
                    onSelectFile = { selectedFile = it },
                    onSelectLevel = { selectedLevel = it },
                    onRefresh = {},
                    onCopyText = { copiedText = it },
                    onBack = {},
                )
            }
        }

        composeRule.onNodeWithTag("logs_file_gateway").performClick()
        assertEquals("gateway", selectedFile)

        composeRule.onNodeWithTag("logs_level_ERROR").performClick()
        assertEquals("ERROR", selectedLevel)

        composeRule.onNodeWithTag("logs_search_input").performTextInput("timeout")
        composeRule.onNodeWithTag("logs_copy_all_button").performClick()
        assertTrue(copiedText.contains("Gateway timeout"))
        assertTrue(!copiedText.contains("Agent started"))
    }
}
