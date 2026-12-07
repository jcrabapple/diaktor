package com.hermes.android.os

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hermes.android.HermesApplication
import com.hermes.android.MainActivity
import com.hermes.android.ui.theme.HermesTheme

/**
 * Priority 10: Android Digital Assistant (`VoiceInteractionService`) allowing Diaktor to be set as
 * the device's default assist app (power-button hold or corner swipe) to launch directly into a
 * lightweight edge-glow overlay card or Gemini Live voice call.
 */
class DiaktorVoiceInteractionService : VoiceInteractionService()

class DiaktorVoiceInteractionSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = DiaktorVoiceInteractionSession(this)
}

class DiaktorVoiceInteractionSession(
    private val serviceContext: Context,
) : VoiceInteractionSession(serviceContext) {
    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        val intent = Intent(serviceContext, DiaktorAssistantActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        runCatching { startAssistantActivity(intent) }
            .onFailure { runCatching { serviceContext.startActivity(intent) } }
        finish()
    }
}

/**
 * Lightweight edge-glow Digital Assistant overlay activity invoked via `ACTION_ASSIST` or
 * [DiaktorVoiceInteractionSession], routing straight to Gemini Live voice or quick chat.
 */
class DiaktorAssistantActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            HermesTheme {
                DiaktorAssistantOverlay(
                    onStartVoice = {
                        val voiceIntent = Intent(this, MainActivity::class.java).apply {
                            action = DiaktorLaunchIntents.ACTION_START_VOICE_STAGE
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        }
                        startActivity(voiceIntent)
                        finish()
                    },
                    onSendQuickPrompt = { prompt ->
                        (application as? HermesApplication)?.stageSharedDraft(
                            SharedDraft(text = prompt, attachments = emptyList())
                        )
                        startActivity(DiaktorLaunchIntents.openSharedDraftIntent(this))
                        finish()
                    },
                    onDismiss = { finish() },
                )
            }
        }
    }
}

@Composable
fun DiaktorAssistantOverlay(
    onStartVoice: () -> Unit,
    onSendQuickPrompt: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var quickPrompt by remember { mutableStateOf("") }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.42f))
            .clickable(onClick = onDismiss)
            .testTag("diaktor_assistant_overlay"),
        contentAlignment = Alignment.BottomCenter,
    ) {
        // Subtle luminous bottom edge-glow framing the assistant card
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            cs.primary.copy(alpha = 0.22f),
                            cs.tertiary.copy(alpha = 0.28f),
                        )
                    )
                )
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 16.dp),
        ) {
            Surface(
                color = cs.surfaceContainerHigh,
                shape = RoundedCornerShape(28.dp),
                border = BorderStroke(1.5.dp, cs.primary.copy(alpha = 0.65f)),
                shadowElevation = 8.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = false) {}
                    .testTag("diaktor_assistant_card"),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Ask Hermes",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = cs.onSurface,
                        )
                        IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Outlined.Close, contentDescription = "Close assistant", tint = cs.onSurfaceVariant)
                        }
                    }

                    Button(
                        onClick = onStartVoice,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                            .testTag("assistant_start_voice"),
                    ) {
                        Icon(Icons.Outlined.GraphicEq, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.size(8.dp))
                        Text("Start Gemini Live Voice")
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = quickPrompt,
                            onValueChange = { quickPrompt = it },
                            singleLine = true,
                            shape = RoundedCornerShape(20.dp),
                            placeholder = { Text("Quick prompt for Hermes…") },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("assistant_quick_prompt_input"),
                        )
                        IconButton(
                            onClick = {
                                val text = quickPrompt.trim()
                                if (text.isNotEmpty()) onSendQuickPrompt(text)
                            },
                            enabled = quickPrompt.isNotBlank(),
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("assistant_send_prompt"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.Send,
                                contentDescription = "Send prompt",
                                tint = if (quickPrompt.isNotBlank()) cs.primary else cs.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}
