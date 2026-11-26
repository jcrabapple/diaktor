package com.hermes.android.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hermes.android.data.db.MessageEntity
import com.hermes.android.ui.theme.CodeBackground
import com.hermes.android.ui.theme.CodeComment
import com.hermes.android.ui.theme.CodeFunction
import com.hermes.android.ui.theme.CodeKeyword
import com.hermes.android.ui.theme.CodeNumber
import com.hermes.android.ui.theme.CodeOperator
import com.hermes.android.ui.theme.CodeString
import com.hermes.android.ui.theme.CodeTextColor
import com.hermes.android.ui.theme.CodeType
import com.hermes.android.ui.theme.HermesColors
import dev.jeziellago.compose.markdowntext.MarkdownText
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun MessageBubble(
    message: MessageEntity,
    isUser: Boolean,
    isStreaming: Boolean = false
) {
    val context = LocalContext.current
    var showCopyButton by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }

    val bubbleColor = if (isUser) HermesColors.userBubble() else HermesColors.assistantBubble()
    val onBubbleColor = if (isUser) HermesColors.onUserBubble() else HermesColors.onAssistantBubble()

    val timeFormat = remember { SimpleDateFormat("h:mm a", Locale.getDefault()) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 3.dp),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(if (isUser) 0.85f else 0.9f),
            horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
        ) {
            Surface(
                shape = if (isUser)
                    RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 6.dp)
                else
                    RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 6.dp, bottomEnd = 20.dp),
                color = bubbleColor,
                tonalElevation = if (isUser) 3.dp else 1.dp,
                modifier = Modifier.animateContentSize()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    if (isUser) {
                        Text(
                            text = message.content,
                            color = onBubbleColor,
                            style = MaterialTheme.typography.bodyLarge
                        )
                    } else {
                        RichMessageContent(message.content)
                    }

                    // Streaming cursor
                    if (isStreaming) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "▋",
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.alpha(0.7f)
                        )
                    }
                }
            }

            // Timestamp + copy button row
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
            ) {
                Text(
                    text = timeFormat.format(Date(message.timestamp)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                )
                if (!isUser && message.content.isNotBlank()) {
                    AnimatedVisibility(
                        visible = showCopyButton || copied,
                        enter = fadeIn(),
                        exit = fadeOut()
                    ) {
                        IconButton(
                            onClick = {
                                copyToClipboard(context, message.content)
                                copied = true
                            },
                            modifier = Modifier.size(20.dp)
                        ) {
                            Icon(
                                imageVector = if (copied) Icons.Filled.Check else Icons.Filled.ContentCopy,
                                contentDescription = if (copied) "Copied" else "Copy",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RichMessageContent(content: String) {
    val segments = remember(content) { parseContentSegments(content) }

    Column {
        segments.forEach { segment ->
            when (segment) {
                is ContentSegment.Text -> {
                    MarkdownText(
                        markdown = segment.text,
                        modifier = Modifier.padding(vertical = 2.dp)
                    )
                }
                is ContentSegment.Code -> {
                    CodeBlock(
                        code = segment.code,
                        language = segment.language
                    )
                }
            }
        }
    }
}

private sealed class ContentSegment {
    data class Text(val text: String) : ContentSegment()
    data class Code(val code: String, val language: String?) : ContentSegment()
}

private fun parseContentSegments(content: String): List<ContentSegment> {
    val segments = mutableListOf<ContentSegment>()
    val regex = Regex("```(\\w*)\\n([\\s\\S]*?)```")
    var lastEnd = 0

    regex.findAll(content).forEach { match ->
        if (match.range.first > lastEnd) {
            val text = content.substring(lastEnd, match.range.first)
            if (text.isNotBlank()) {
                segments.add(ContentSegment.Text(text))
            }
        }

        val language = match.groupValues[1].ifBlank { null }
        val code = match.groupValues[2]
        segments.add(ContentSegment.Code(code.trimEnd(), language))

        lastEnd = match.range.last + 1
    }

    if (lastEnd < content.length) {
        val text = content.substring(lastEnd)
        if (text.isNotBlank()) {
            segments.add(ContentSegment.Text(text))
        }
    }

    if (segments.isEmpty()) {
        segments.add(ContentSegment.Text(content))
    }

    return segments
}

private fun copyToClipboard(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip = ClipData.newPlainText("message", text)
    clipboard.setPrimaryClip(clip)
}
