package com.daex.android.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.daex.android.framework.Message
import com.daex.android.framework.cards.ActionCard
import com.daex.android.ui.theme.DaexTheme
import com.daex.android.ui.theme.DesignTokens
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.m3.markdownColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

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

@Suppress("FunctionNaming")
@Composable
private fun CopyAction(onCopy: () -> Unit) {
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(COPIED_RESET_MS)
            copied = false
        }
    }
    MessageAction(
        text = if (copied) "copied" else "copy",
        active = copied,
        onClick = {
            onCopy()
            copied = true
        }
    )
}

@Suppress("FunctionNaming")
@Composable
private fun MessageImagePreview(imagePath: String) {
    val bitmap by produceState<Bitmap?>(initialValue = null, imagePath) {
        value = withContext(Dispatchers.IO) {
            val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
            runCatching { BitmapFactory.decodeFile(imagePath, opts) }.getOrNull()
        }
    }
    bitmap?.let { bmp ->
        Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = "attached image",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .padding(bottom = 8.dp)
                .size(width = IMAGE_PREVIEW_W_DP.dp, height = IMAGE_PREVIEW_H_DP.dp)
                .clip(RoundedCornerShape(IMAGE_PREVIEW_CORNER_DP.dp))
        )
    }
}

/** Icarus's colour is only for Icarus, also where he is the one who asks. */
@Composable
private fun speakerColor(speaker: String?, other: Color): Color =
    if (speaker == DesignTokens.Words.ICARUS) DaexTheme.colors.icarus else other

@Suppress("FunctionNaming", "LongParameterList", "LongMethod", "CyclomaticComplexMethod")
@Composable
fun MessageLine(
    message: Message,
    isLastModel: Boolean = false,
    isGenerating: Boolean = false,
    tokenSpeed: Double = 0.0,
    /** Answers one of the message's cards; null where they are only shown. */
    onCard: ((card: ActionCard, accept: Boolean) -> Unit)? = null,
    /** Picks another choice on a card that informs. */
    onChoose: ((card: ActionCard) -> Unit)? = null,
    isSpeaking: Boolean = false,
    onSpeak: (() -> Unit)? = null,
    onTogglePin: (() -> Unit)? = null,
    onCopy: (() -> Unit)? = null,
    onRetry: (() -> Unit)? = null,
    onEdit: (() -> Unit)? = null,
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
            message.imagePath?.let { path -> MessageImagePreview(path) }
            BasicText(
                text = message.content,
                style = DaexTheme.typography.body1.copy(color = tones.soft, fontSize = 15.sp, lineHeight = 22.sp)
            )
            if (onCopy != null || onEdit != null || onTogglePin != null) {
                DisableSelection {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        if (onCopy != null) CopyAction(onCopy)
                        if (onEdit != null) MessageAction(text = "edit", active = false, onClick = onEdit)
                        if (onTogglePin != null) {
                            MessageAction(
                                text = if (message.isPinned) "pinned" else "pin",
                                active = message.isPinned,
                                onClick = onTogglePin
                            )
                        }
                    }
                }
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
            if (isLive && message.thoughtContent.isNullOrEmpty() && !message.toolStatus.isNullOrEmpty()) {
                WorkLineText(workLineText(message.toolStatus), DaexTheme.colors.icarus)
            }
        }

        val showActions = !isLive && message.content.isNotEmpty() &&
            (onCopy != null || onRetry != null || onSpeak != null || onTogglePin != null)
        if (showActions) {
            DisableSelection {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (onCopy != null) CopyAction(onCopy)
                    if (onRetry != null) MessageAction(text = "retry", active = false, onClick = onRetry)
                    if (onSpeak != null) {
                        MessageAction(
                            text = if (isSpeaking) "stop" else "listen",
                            active = isSpeaking,
                            onClick = onSpeak
                        )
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
        }

        val isFresh = remember(message.id) { System.currentTimeMillis() - message.timestamp < FRESH_MS }
        message.cards.forEach { card ->
            if (card.state == ActionCard.State.SHOWN) {
                InfoCardView(card, isFresh, onOpen = { onCard?.invoke(it, true) }, onChoose = { onChoose?.invoke(it) })
            } else {
                ActionCardView(card, isFresh) { edited, accept -> onCard?.invoke(edited, accept) }
            }
        }

        if (isLastModel && tokenSpeed > 0) {
            BasicText(
                text = if (isGenerating) "$tokenSpeed tok/s · writing" else "$tokenSpeed tok/s",
                style = DaexTheme.typography.mono.copy(color = tones.meta, fontSize = 11.sp),
                modifier = Modifier.padding(top = 6.dp)
            )
        }
    }
}

/** A message this recent has just been written, not opened again: its cards may move. */
private const val FRESH_MS = 30_000L
private const val COPIED_RESET_MS = 1_500L
private const val IMAGE_PREVIEW_W_DP = 160
private const val IMAGE_PREVIEW_H_DP = 120
private const val IMAGE_PREVIEW_CORNER_DP = 12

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
        DisableSelection {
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
