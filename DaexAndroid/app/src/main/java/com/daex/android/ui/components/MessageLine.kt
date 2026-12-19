package com.daex.android.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.daex.android.domain.PermissionRequest
import com.daex.android.framework.Message
import com.daex.android.ui.theme.DaexTheme
import com.daex.android.ui.theme.DesignTokens
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.m3.markdownColor

// The conversation follows the desktop TUI (DAEX-Desk/design/tokens.json): speaker labels in a
// narrow mono column instead of bubbles, three tones instead of a colour per speaker (you are
// soft, Icarus is white, work and system lines are dim), and the scheme's icarus colour only for
// his name, his live line and the caret.

@Composable
private fun MessageAction(text: String, active: Boolean, onClick: () -> Unit) {
    BasicText(
        text = text,
        style = DaexTheme.typography.mono.copy(
            color = if (active) DaexTheme.colors.tones.soft else DaexTheme.colors.tones.hint,
            fontSize = 11.sp
        ),
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp)
    )
}

/** Icarus's colour is only for Icarus, also where he is the one who asks. */
@Composable
private fun speakerColor(speaker: String?, other: Color): Color =
    if (speaker == DesignTokens.Words.ICARUS) DaexTheme.colors.icarus else other

@Composable
fun MessageLine(
    message: Message,
    isLastModel: Boolean = false,
    isGenerating: Boolean = false,
    tokenSpeed: Double = 0.0,
    activePermission: PermissionRequest? = null,
    isSpeaking: Boolean = false,
    onSpeak: (() -> Unit)? = null,
    onTogglePin: (() -> Unit)? = null,
    /** Who says it, when it's neither you nor Icarus (the desktop's other agents). */
    speaker: String? = null
) {
    val tones = DaexTheme.colors.tones

    if (message.role == "system") {
        WorkLines(listOf(message))
        return
    }

    if (message.role == "user") {
        SpeakerRow(label = speaker ?: DesignTokens.Words.YOU, labelColor = speakerColor(speaker, tones.soft)) {
            BasicText(
                text = message.content,
                style = DaexTheme.typography.body1.copy(color = tones.soft, fontSize = 15.sp, lineHeight = 22.sp)
            )
            if (onTogglePin != null) {
                MessageAction(
                    text = if (message.isPinned) "pinned" else "pin",
                    active = message.isPinned,
                    onClick = onTogglePin
                )
            }
        }
        return
    }

    val isLive = isGenerating && isLastModel
    SpeakerRow(
        label = speaker ?: DesignTokens.Words.ICARUS,
        labelColor = if (speaker == null) DaexTheme.colors.icarus else tones.soft
    ) {
        if (!message.thoughtContent.isNullOrEmpty()) {
            ThoughtLine(message = message, isLive = isLive)
        }

        if (message.content.isEmpty() && isLive) {
            if (message.thoughtContent.isNullOrEmpty()) {
                if (!message.toolStatus.isNullOrEmpty()) {
                    WorkLineText(workLineText(message.toolStatus), DaexTheme.colors.icarus)
                } else {
                    BlinkingCaret()
                }
            }
        } else if (message.content.isNotEmpty()) {
            Markdown(
                content = message.content,
                colors = markdownColor(text = tones.white),
                modifier = Modifier.fillMaxWidth()
            )
        }

        if ((onSpeak != null || onTogglePin != null) && message.content.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                if (onSpeak != null) {
                    MessageAction(text = if (isSpeaking) "stop" else "listen", active = isSpeaking, onClick = onSpeak)
                }
                if (onTogglePin != null) {
                    MessageAction(
                        text = if (message.isPinned) "pinned" else "pin",
                        active = message.isPinned,
                        onClick = onTogglePin
                    )
                }
            }
        }

        activePermission?.let { PermissionRequestCard(it) }

        if (isLastModel && tokenSpeed > 0) {
            BasicText(
                text = if (isGenerating) "$tokenSpeed tok/s · writing" else "$tokenSpeed tok/s",
                style = DaexTheme.typography.mono.copy(color = tones.meta, fontSize = 11.sp),
                modifier = Modifier.padding(top = 6.dp)
            )
        }
    }
}

/** The model's reasoning: one dim line ("thinking" while live), expandable to the full text. */
@Composable
private fun ThoughtLine(message: Message, isLive: Boolean) {
    var isExpanded by remember { mutableStateOf(false) }
    val tones = DaexTheme.colors.tones
    val header = when {
        isLive && !message.toolStatus.isNullOrEmpty() -> workLineText(message.toolStatus)
        isLive && message.content.isEmpty() -> DesignTokens.Words.THINKING
        else -> "thought it through"
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .clickable { isExpanded = !isExpanded }
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            WorkLineText(
                text = header,
                color = if (isLive && message.content.isEmpty()) DaexTheme.colors.icarus else tones.dim,
                modifier = Modifier.weight(1f, fill = false)
            )
            BasicText(
                text = if (isExpanded) "  less" else "  more",
                style = DaexTheme.typography.mono.copy(color = tones.hint, fontSize = 11.sp)
            )
        }
        AnimatedVisibility(visible = isExpanded) {
            BasicText(
                text = message.thoughtContent.orEmpty(),
                style = DaexTheme.typography.body2.copy(color = tones.dim, fontSize = 13.sp, lineHeight = 19.sp),
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}

@Composable
private fun BlinkingCaret() {
    val transition = rememberInfiniteTransition(label = "caret")
    val alpha by transition.animateFloat(
        initialValue = 1f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = keyframes {
                durationMillis = 1000
                1f at 0
                1f at 499
                0f at 500
                0f at 999
            },
            repeatMode = RepeatMode.Restart
        ),
        label = "caret_alpha"
    )
    BasicText(
        text = "▊",
        style = DaexTheme.typography.body1.copy(color = DaexTheme.colors.icarus, fontSize = 14.sp),
        modifier = Modifier.alpha(alpha)
    )
}

@Composable
private fun PermissionRequestCard(request: PermissionRequest) {
    val tones = DaexTheme.colors.tones
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp)
            .clip(RoundedCornerShape(10.dp))
            .border(1.dp, tones.faint, RoundedCornerShape(10.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        BasicText(
            text = "wants to use ${request.toolName}",
            style = DaexTheme.typography.mono.copy(color = DaexTheme.colors.warning, fontSize = 12.sp)
        )
        BasicText(
            text = request.description,
            style = DaexTheme.typography.body2.copy(color = tones.body, fontSize = 13.sp, lineHeight = 18.sp)
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PermissionButton(text = "deny", emphasised = false, modifier = Modifier.weight(1f)) {
                request.callback.complete(false)
            }
            PermissionButton(text = "allow", emphasised = true, modifier = Modifier.weight(1f)) {
                request.callback.complete(true)
            }
        }
    }
}

@Composable
private fun PermissionButton(text: String, emphasised: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val tones = DaexTheme.colors.tones
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (emphasised) DaexTheme.colors.surfaceVariant else Color.Transparent)
            .border(1.dp, if (emphasised) DaexTheme.colors.primary else tones.faint, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        BasicText(
            text = text,
            style = DaexTheme.typography.mono.copy(
                color = if (emphasised) tones.white else tones.soft,
                fontSize = 12.sp
            )
        )
    }
}
